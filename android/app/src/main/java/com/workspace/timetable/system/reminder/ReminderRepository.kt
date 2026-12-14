package com.workspace.timetable.system.reminder

import android.content.Context
import android.util.Log
import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.CourseExceptionEntity
import com.workspace.timetable.data.db.entity.PlanInstanceEntity
import com.workspace.timetable.data.db.entity.PlanRuleEntity
import com.workspace.timetable.data.db.entity.ReminderRegistryEntity
import com.workspace.timetable.data.db.entity.ReminderTargetType
import com.workspace.timetable.data.db.entity.SettingKeys
import com.workspace.timetable.data.db.entity.TodoEntity
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.domain.plan.PlanInstanceOverride
import com.workspace.timetable.domain.plan.PlanRuleSpec
import com.workspace.timetable.domain.plan.RecurrenceExpander
import com.workspace.timetable.domain.plan.InstanceStatus
import com.workspace.timetable.domain.reminder.CourseReminderSource
import com.workspace.timetable.domain.reminder.CourseWeekException
import com.workspace.timetable.domain.reminder.PlanReminderSource
import com.workspace.timetable.domain.reminder.ReminderDraft
import com.workspace.timetable.domain.reminder.ReminderDraftFactory
import com.workspace.timetable.domain.reminder.ReminderTargetKind
import com.workspace.timetable.domain.reminder.TodoReminderSource
import com.workspace.timetable.domain.repository.PlanRepository
import com.workspace.timetable.domain.repository.ReminderRegistryRepository
import com.workspace.timetable.domain.repository.SettingsRepository
import com.workspace.timetable.domain.repository.TimetableConfigRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.repository.TodoRepository
import com.workspace.timetable.domain.time.TimeFormats
import com.workspace.timetable.domain.timetable.PeriodSchedule
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 提醒门面：把三类业务数据翻译成注册表行，再交给调度器注册闹钟（50 §1 / §3.1）。
 *
 * ### 职责边界（50 §1 表格）
 * - 本类只读业务表、写注册表，**不直接碰系统闹钟**（那是 [ReminderScheduler] 的活）；
 * - 到点发通知由 [ReminderReceiver] 负责。
 *
 * ### 重排幂等（50 §2.4）
 * 重排是「先删旧行、再插新行」，因此天然幂等：同一目标重复重排多次，注册表里仍只有一份。
 *
 * ### 全量重排顺序（50 §10 第 11 条，**不得颠倒**）
 * **必须先逐条取消系统闹钟，再清空注册表**。行删掉之后再也构造不出同一个闹钟句柄，
 * 系统里的闹钟会永久留下（幽灵闹钟），比「提醒不响」更难排查。
 */
@Singleton
class ReminderRepository @Inject constructor(
    private val context: Context,
    private val registry: ReminderRegistryRepository,
    private val timetableRepository: TimetableRepository,
    private val configRepository: TimetableConfigRepository,
    private val planRepository: PlanRepository,
    private val todoRepository: TodoRepository,
    private val settingsRepository: SettingsRepository,
    private val settings: SettingsStore,
    private val scheduler: ReminderScheduler,
) {

    // ───────────────────────────────────────────── 读设置（50 §6.1 兜底值）

    /** 提醒总开关；缺失视为开启（50 §6.1）。 */
    suspend fun isMasterEnabled(): Boolean = settingsRepository.reminderMaster()

    /** 延后间隔分钟数；读不到或 ≤ 0 用 15 分钟兜底（50 §3.2 第 6 步）。 */
    suspend fun snoozeIntervalMinutes(): Int = settingsRepository.reminderSnoozeInterval()

    /** 注册表单行查询（到点接收器用，50 §3.2 第 3 步）。 */
    suspend fun getById(id: Long): ReminderRegistryEntity? = registry.getById(id)

    /** 写「已触发时刻」（50 §3.2 第 9 步）。 */
    suspend fun markFired(id: Long, firedAt: Long) = registry.markFired(id, firedAt)

    /** 回收「已触发且已触发早于截止时刻」的行（50 §3.2 第 9 步、§4.1 保留 24 小时）。 */
    suspend fun purgeFiredBefore(before: Long): Int = registry.purgeFiredBefore(before)

    /** 页面「已注册 N 条」（03 §9.1：已触发时刻为空的行计数）。 */
    suspend fun pendingCount(): Int = registry.countPending()

    /** 精确闹钟是否可用（权限每次现查，50 §2.6）。 */
    fun canScheduleExact(): Boolean = scheduler.canScheduleExact()

    // ───────────────────────────────────────────── 全量重排

    /**
     * 全量重排（50 §3.1 的完整流程 / §2.3 全量重排定义）。
     *
     * 顺序：取消并清空整张注册表（清空前**先逐条取消系统闹钟**）→ 按当前数据重算
     * → 入库 → 注册。返回本次注册成功的条数。
     *
     * @param reason 原因标记（appStart / systemBroadcast / dataImported / dataRestored / dailyMaintenance…）
     */
    suspend fun rescheduleAll(reason: String): Int {
        Log.i(TAG, "全量重排开始，原因=$reason")
        // ① 先逐条取消系统闹钟，再清空注册表（顺序不得反）
        cancelAllAlarms()
        registry.deleteAll()

        // ② 总开关为关 → 清空后直接结束（50 §3.1 第 3 步语义）
        if (!isMasterEnabled()) {
            Log.i(TAG, "提醒总开关为关，注册表已清空，注册 0 条")
            return 0
        }

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val now = System.currentTimeMillis()
        // 50 §3.1 第 4 步：全局「开始后不响铃」默认值只读一次
        val globalNoRing = settingsRepository.reminderNoRingAfterStart()

        val drafts = mutableListOf<ReminderDraft>()
        drafts += buildAllCourseDrafts(today, now, zone, globalNoRing)
        drafts += buildAllPlanDrafts(today, now, zone, globalNoRing)
        drafts += buildAllTodoDrafts(today, now, zone, globalNoRing)

        val registered = persistAndSchedule(drafts)
        Log.i(TAG, "全量重排完成，原因=$reason，候选 ${drafts.size} 条，注册 $registered 条")
        return registered
    }

    // ───────────────────────────────────────────── 单目标重排

    /** 重排一条课程（50 §2.3 单目标重排）。 */
    suspend fun rescheduleCourse(courseId: Long): Int {
        val drafts = buildCourseDrafts(courseId)
        return replaceTarget(ReminderTargetType.COURSE, courseId, drafts)
    }

    /** 重排一个计划系列（50 §2.3 单目标重排）。 */
    suspend fun reschedulePlan(planId: Long): Int {
        val drafts = buildPlanDrafts(planId)
        return replaceTarget(ReminderTargetType.PLAN, planId, drafts)
    }

    /** 重排一条待办（50 §2.3 单目标重排）。 */
    suspend fun rescheduleTodo(todoId: Long): Int {
        val drafts = buildTodoDrafts(todoId)
        return replaceTarget(ReminderTargetType.TODO, todoId, drafts)
    }

    /** 取消全部系统闹钟（恢复 / 清空数据前必须先调，50 §8 末行、51 §3.2 第 11 步）。 */
    suspend fun cancelAllAlarms() {
        registry.getAll().forEach { row -> scheduler.cancel(row) }
    }

    // ───────────────────────────────────────────── 内部：取数与造行

    private suspend fun buildAllCourseDrafts(
        today: LocalDate,
        now: Long,
        zone: ZoneId,
        globalNoRing: Boolean,
    ): List<ReminderDraft> {
        // 50 §3.1 第 6 步：按当前课表装载课程
        val currentTimetableId = settings.currentTimetableId()
        val timetable = timetableRepository.getTimetable(currentTimetableId)
            ?: timetableRepository.getAllTimetablesSnapshot().firstOrNull()
            ?: return emptyList()
        val schedules = timetableRepository.getSchedulesByTimetable(timetable.id)
        val periods = configRepository.getPeriods(timetable.id)
            .associate { it.indexNum to (TimeFormats.parseTime(it.startTime) ?: -1) }
            .filterValues { it >= 0 }
        val holidays = configRepository.getHolidayDates(timetable.id)
        val startDate = settingsRepository.timetableStartDate(timetable.id)
        val weekStartDay = settingsRepository.timetableWeekStartDay(timetable.id)

        val out = mutableListOf<ReminderDraft>()
        for (schedule in schedules) {
            val exceptions = configRepository.getExceptions(schedule.id)
                .groupBy { it.courseId }
            val courses = timetableRepository.getCourses(schedule.id)
            for (course in courses) {
                out += ReminderDraftFactory.buildCourseDrafts(
                    source = course.toSource(
                        semesterWeeks = schedule.semesterWeeks,
                        timetableId = timetable.id,
                        startDate = startDate,
                        weekStartDay = weekStartDay,
                        periodStartMinutes = periods,
                        holidayDates = holidays,
                        exceptions = exceptions[course.id].orEmpty(),
                    ),
                    today = today,
                    nowMillis = now,
                    zone = zone,
                    globalNoRingAfterStart = globalNoRing,
                )
            }
        }
        return out
    }

    private suspend fun buildAllPlanDrafts(
        today: LocalDate,
        now: Long,
        zone: ZoneId,
        globalNoRing: Boolean,
    ): List<ReminderDraft> {
        // 50 §3.1：计划只排未结束系列
        val rules = planRepository.getActiveRules(today)
        val out = mutableListOf<ReminderDraft>()
        val windowEnd = today.plusDays(ReminderDraftFactory.WINDOW_DAYS.toLong())
        for (rule in rules) {
            val instances = planRepository.getInstances(rule.id)
            val spec = rule.toSpec()
            val occurrences = RecurrenceExpander.expand(
                rule = spec,
                from = today,
                to = windowEnd,
                overrides = instances.mapNotNull { it.toOverride() },
            )
            out += ReminderDraftFactory.buildPlanDrafts(
                source = rule.toReminderSource(),
                occurrences = occurrences,
                nowMillis = now,
                zone = zone,
                globalNoRingAfterStart = globalNoRing,
            )
        }
        return out
    }

    private suspend fun buildAllTodoDrafts(
        today: LocalDate,
        now: Long,
        zone: ZoneId,
        globalNoRing: Boolean,
    ): List<ReminderDraft> {
        // 50 §3.1：待办只排未完成未删
        val out = mutableListOf<ReminderDraft>()
        val windowEnd = today.plusDays(ReminderDraftFactory.WINDOW_DAYS.toLong())
        var day = today
        while (!day.isAfter(windowEnd)) {
            val dateText = TimeFormats.formatDate(day)
            for (todo in todoRepository.getDayTodos(dateText)) {
                ReminderDraftFactory.buildTodoDraft(
                    source = todo.toReminderSource(),
                    today = today,
                    nowMillis = now,
                    zone = zone,
                    globalNoRingAfterStart = globalNoRing,
                )?.let { out += it }
            }
            day = day.plusDays(1)
        }
        return out
    }

    private suspend fun buildCourseDrafts(courseId: Long): List<ReminderDraft> {
        val course = timetableRepository.getCourse(courseId) ?: return emptyList()
        if (course.deletedAt != null) return emptyList()
        val schedule = timetableRepository.getSchedule(course.scheduleId) ?: return emptyList()
        val timetableId = schedule.timetableId
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val periods = configRepository.getPeriods(timetableId)
            .associate { it.indexNum to (TimeFormats.parseTime(it.startTime) ?: -1) }
            .filterValues { it >= 0 }
        return ReminderDraftFactory.buildCourseDrafts(
            source = course.toSource(
                semesterWeeks = schedule.semesterWeeks,
                timetableId = timetableId,
                startDate = settingsRepository.timetableStartDate(timetableId),
                weekStartDay = settingsRepository.timetableWeekStartDay(timetableId),
                periodStartMinutes = periods,
                holidayDates = configRepository.getHolidayDates(timetableId),
                exceptions = configRepository.getExceptions(course.scheduleId)
                    .filter { it.courseId == courseId },
            ),
            today = today,
            nowMillis = System.currentTimeMillis(),
            zone = zone,
            globalNoRingAfterStart = settingsRepository.reminderNoRingAfterStart(),
        )
    }

    private suspend fun buildPlanDrafts(planId: Long): List<ReminderDraft> {
        val rule = planRepository.getRule(planId) ?: return emptyList()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val instances = planRepository.getInstances(planId)
        val occurrences = RecurrenceExpander.expand(
            rule = rule.toSpec(),
            from = today,
            to = today.plusDays(ReminderDraftFactory.WINDOW_DAYS.toLong()),
            overrides = instances.mapNotNull { it.toOverride() },
        )
        return ReminderDraftFactory.buildPlanDrafts(
            source = rule.toReminderSource(),
            occurrences = occurrences,
            nowMillis = System.currentTimeMillis(),
            zone = zone,
            globalNoRingAfterStart = settingsRepository.reminderNoRingAfterStart(),
        )
    }

    private suspend fun buildTodoDrafts(todoId: Long): List<ReminderDraft> {
        val todo = todoRepository.getTodo(todoId) ?: return emptyList()
        val zone = ZoneId.systemDefault()
        val draft = ReminderDraftFactory.buildTodoDraft(
            source = todo.toReminderSource(),
            today = LocalDate.now(zone),
            nowMillis = System.currentTimeMillis(),
            zone = zone,
            globalNoRingAfterStart = settingsRepository.reminderNoRingAfterStart(),
        )
        return listOfNotNull(draft)
    }

    // ───────────────────────────────────────────── 内部：入库与注册

    /** 单目标替换：删旧行（先取消闹钟）→ 插新行 → 注册。 */
    private suspend fun replaceTarget(
        targetType: String,
        targetId: Long,
        drafts: List<ReminderDraft>,
    ): Int {
        // 先取消该系统目标的旧闹钟，再删行（顺序不得反，50 §10 第 11 条）
        registry.getByTarget(targetType, targetId).forEach { row -> scheduler.cancel(row) }
        registry.deleteByTarget(targetType, targetId)
        if (!isMasterEnabled()) return 0
        return persistAndSchedule(drafts)
    }

    /** 批量入库（插入后回读拿 id）并逐条注册闹钟。 */
    private suspend fun persistAndSchedule(drafts: List<ReminderDraft>): Int {
        if (drafts.isEmpty()) return 0
        var registered = 0
        for (draft in drafts) {
            // 50 §3.1 第 9 步：插入后按返回的行 id 重新读出，得到带 id 的行
            val rowId = registry.insert(draft.toEntity())
            if (rowId <= 0L) continue
            val row = registry.getById(rowId) ?: continue
            // 50 §3.1 第 10 步：注册结果分精确 / 降级窗口 / 跳过三种
            if (scheduler.schedule(row) != ReminderScheduler.RegisterResult.SKIPPED) registered++
        }
        return registered
    }

    companion object {
        private const val TAG = "ReminderRepository"

        /** 重排原因标记（50 §2.3）。 */
        const val REASON_APP_START: String = "appStart"
        const val REASON_DAILY_MAINTENANCE: String = "dailyMaintenance"
        const val REASON_DATA_IMPORTED: String = "dataImported"
        const val REASON_DATA_RESTORED: String = "dataRestored"
        const val REASON_TIMETABLE_SWITCHED: String = "timetableSwitched"
    }
}

// ───────────────────────────────────────────── 实体 → domain 源快照的映射

/** 课程实体 → 课程提醒源（03 §2.3 → 50 §6.1）。 */
internal fun CourseEntity.toSource(
    semesterWeeks: Int,
    timetableId: Long,
    startDate: String?,
    weekStartDay: Int,
    periodStartMinutes: Map<Int, Int>,
    holidayDates: Set<String>,
    exceptions: List<CourseExceptionEntity>,
): CourseReminderSource = CourseReminderSource(
    courseId = id,
    name = name,
    location = location,
    dayOfWeek = dayOfWeek,
    startPeriod = startPeriod,
    remindMode = remindMode,
    remindAheadMin = remindAheadMin,
    remindVibrate = remindVibrate,
    remindRing = remindRing,
    afterStartPolicy = afterStartPolicy,
    weekBits = weekBits,
    deletedAt = deletedAt,
    semesterWeeks = semesterWeeks,
    timetableId = timetableId,
    startDate = startDate,
    weekStartDay = weekStartDay,
    periodStartMinutes = periodStartMinutes,
    holidayDates = holidayDates,
    exceptionsByWeek = exceptions.associate { ex ->
        ex.weekIndex to CourseWeekException(
            skipped = ex.skipped,
            dayOfWeek = ex.dayOfWeek,
            startPeriod = ex.startPeriod,
        )
    },
)

/** 待办实体 → 待办提醒源（03 §2.8 → 50 §6.1）。 */
internal fun TodoEntity.toReminderSource(): TodoReminderSource = TodoReminderSource(
    todoId = id,
    title = title,
    place = place,
    ownerDate = ownerDate,
    startAt = startAt,
    remindMode = remindMode,
    remindAheadMin = remindAheadMin,
    remindVibrate = remindVibrate,
    remindRing = remindRing,
    afterStartPolicy = afterStartPolicy,
    done = done,
    deletedAt = deletedAt,
)

/** 计划规则实体 → 计划提醒源（03 §2.4 → 50 §6.1）。 */
internal fun PlanRuleEntity.toReminderSource(): PlanReminderSource = PlanReminderSource(
    ruleId = id,
    title = title,
    location = location,
    remindEnabled = remindEnabled,
    remindAheadMin = remindAheadMin,
    remindVibrate = remindVibrate,
    remindRing = remindRing,
    afterStartPolicy = afterStartPolicy,
    startTime = startTime,
)

/** 计划规则实体 → 展开器规格（03 §2.4）。 */
internal fun PlanRuleEntity.toSpec(): PlanRuleSpec = PlanRuleSpec(
    ruleId = id,
    title = title,
    freq = freq,
    interval = interval,
    byDay = byDay,
    monthDay = monthDay,
    yearMonth = yearMonth,
    missingDayPolicy = missingDayPolicy,
    startDate = startDate,
    endDate = endDate,
    startTime = startTime,
    durationMin = durationMin,
)

/** 计划例外实体 → 展开器覆盖（03 §2.5）。 */
internal fun PlanInstanceEntity.toOverride(): PlanInstanceOverride? {
    val date = TimeFormats.parseDate(occurrenceDate) ?: return null
    return PlanInstanceOverride(
        occurrenceDate = date,
        status = InstanceStatus.fromRaw(status),
        overrideTitle = overrideTitle,
        overrideStart = overrideStart,
    )
}

/** domain 草稿 → 注册表实体（03 §2.11 逐字段）。 */
internal fun ReminderDraft.toEntity(): ReminderRegistryEntity = ReminderRegistryEntity(
    targetType = targetType.raw,
    targetId = targetId,
    fireAt = fireAt,
    wakeGroupKey = wakeGroupKey,
    title = title,
    body = body,
    channel = channel,
    routeUri = routeUri,
    alarmRequestCode = alarmRequestCode,
    occurrenceAt = occurrenceAt,
    vibrate = vibrate,
    ring = ring,
    afterStartPolicy = afterStartPolicy,
)
