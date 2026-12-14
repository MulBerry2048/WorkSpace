package com.workspace.timetable.system.reminder

import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.CourseExceptionEntity
import com.workspace.timetable.data.db.entity.PlanInstanceEntity
import com.workspace.timetable.data.db.entity.PlanRuleEntity
import com.workspace.timetable.data.db.entity.TodoEntity
import com.workspace.timetable.domain.plan.InstanceStatus
import com.workspace.timetable.domain.plan.PlanInstanceOverride
import com.workspace.timetable.domain.plan.PlanRuleSpec
import com.workspace.timetable.domain.plan.RecurrenceExpander
import com.workspace.timetable.domain.reminder.CourseReminderSource
import com.workspace.timetable.domain.reminder.CourseWeekException
import com.workspace.timetable.domain.reminder.PlanReminderSource
import com.workspace.timetable.domain.reminder.ReminderDraft
import com.workspace.timetable.domain.reminder.ReminderDraftFactory
import com.workspace.timetable.domain.reminder.TodoReminderSource
import com.workspace.timetable.domain.repository.PlanRepository
import com.workspace.timetable.domain.repository.SettingsRepository
import com.workspace.timetable.domain.repository.TimetableConfigRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.repository.TodoRepository
import com.workspace.timetable.domain.time.TimeFormats
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * **读侧服务**：从业务表取数，算出全部候选提醒草稿（不写任何表）。
 *
 * ### 拆分的由来
 * 总组长的判据：**一个类的构造器依赖超过 5 个类型，就说明它承担了多个职责**。
 * 原 `ReminderRepository` 有 9 个构造参数，把「读业务数据 + 造时刻 + 写注册表 + 注册闹钟」
 * 全塞在一个类里。现按**读 / 写**拆成两个服务：
 * - 本类 = 读侧：只依赖 5 个 Repository，**零写操作**、**零 Android 依赖**（除时区）；
 * - [ReminderWriteService] = 写侧：只依赖注册表仓库与调度器。
 *
 * ### 依赖（5 个，全部是 domain 层 Repository 抽象）
 * `TimetableRepository` / `TimetableConfigRepository` / `PlanRepository` /
 * `TodoRepository` / `SettingsRepository` —— 都是接口，本类不认识 DAO、不认识 Entity 之外的 data 类型。
 *
 * ### 为什么不直接依赖 DAO
 * 若依赖 DAO，本类就无法脱离 Android 编译，且「课程按日期取」这类换算会与
 * `TimetableRepository.coursesOnDate` 出现第二份实现。
 */
@Singleton
class ReminderSourceService @Inject constructor(
    private val timetableRepository: TimetableRepository,
    private val configRepository: TimetableConfigRepository,
    private val planRepository: PlanRepository,
    private val todoRepository: TodoRepository,
    private val settingsRepository: SettingsRepository,
) {

    /** 一次重排所需的全部上下文，读设置只读一次（50 §3.1 第 4 步）。 */
    data class Context(
        val today: LocalDate,
        val nowMillis: Long,
        val zone: ZoneId,
        val globalNoRingAfterStart: Boolean,
    )

    /** 取本次重排的上下文。 */
    suspend fun context(): Context {
        val zone = ZoneId.systemDefault()
        return Context(
            today = LocalDate.now(zone),
            nowMillis = System.currentTimeMillis(),
            zone = zone,
            // 50 §3.1 第 4 步：全局「开始后不响铃」只读一次
            globalNoRingAfterStart = settingsRepository.reminderNoRingAfterStart(),
        )
    }

    // ───────────────────────────────────────────── 三类全量

    /** 全部课程提醒草稿（当前时间表下的全部课表）。 */
    suspend fun allCourseDrafts(ctx: Context): List<ReminderDraft> {
        val currentId = settingsRepository.currentTimetableId()
        val timetable = timetableRepository.getTimetable(currentId)
            ?: timetableRepository.getAllTimetablesSnapshot().firstOrNull()
            ?: return emptyList()
        val periods = periodStartMinutes(timetable.id)
        val holidays = configRepository.getHolidayDates(timetable.id)
        val startDate = settingsRepository.timetableStartDate(timetable.id)
        val weekStartDay = settingsRepository.timetableWeekStartDay(timetable.id)

        val out = mutableListOf<ReminderDraft>()
        for (schedule in timetableRepository.getSchedulesByTimetable(timetable.id)) {
            val exceptions = configRepository.getExceptions(schedule.id).groupBy { it.courseId }
            for (course in timetableRepository.getCourses(schedule.id)) {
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
                    today = ctx.today,
                    nowMillis = ctx.nowMillis,
                    zone = ctx.zone,
                    globalNoRingAfterStart = ctx.globalNoRingAfterStart,
                )
            }
        }
        return out
    }

    /** 全部计划提醒草稿（只排未结束系列）。 */
    suspend fun allPlanDrafts(ctx: Context): List<ReminderDraft> {
        val windowEnd = ctx.today.plusDays(ReminderDraftFactory.WINDOW_DAYS.toLong())
        val out = mutableListOf<ReminderDraft>()
        for (rule in planRepository.getActiveRules(ctx.today)) {
            val occurrences = RecurrenceExpander.expand(
                rule = rule.toSpec(),
                from = ctx.today,
                to = windowEnd,
                overrides = planRepository.getInstances(rule.id).mapNotNull { it.toOverride() },
            )
            out += ReminderDraftFactory.buildPlanDrafts(
                source = rule.toReminderSource(),
                occurrences = occurrences,
                nowMillis = ctx.nowMillis,
                zone = ctx.zone,
                globalNoRingAfterStart = ctx.globalNoRingAfterStart,
            )
        }
        return out
    }

    /** 全部待办提醒草稿（窗口内逐日取未完成未删）。 */
    suspend fun allTodoDrafts(ctx: Context): List<ReminderDraft> {
        val windowEnd = ctx.today.plusDays(ReminderDraftFactory.WINDOW_DAYS.toLong())
        val out = mutableListOf<ReminderDraft>()
        var day = ctx.today
        while (!day.isAfter(windowEnd)) {
            for (todo in todoRepository.getDayTodos(TimeFormats.formatDate(day))) {
                ReminderDraftFactory.buildTodoDraft(
                    source = todo.toReminderSource(),
                    today = ctx.today,
                    nowMillis = ctx.nowMillis,
                    zone = ctx.zone,
                    globalNoRingAfterStart = ctx.globalNoRingAfterStart,
                )?.let { out += it }
            }
            day = day.plusDays(1)
        }
        return out
    }

    // ───────────────────────────────────────────── 单目标

    /** 单条课程草稿。 */
    suspend fun courseDrafts(courseId: Long, ctx: Context): List<ReminderDraft> {
        val course = timetableRepository.getCourse(courseId) ?: return emptyList()
        if (course.deletedAt != null) return emptyList()
        val schedule = timetableRepository.getSchedule(course.scheduleId) ?: return emptyList()
        return ReminderDraftFactory.buildCourseDrafts(
            source = course.toSource(
                semesterWeeks = schedule.semesterWeeks,
                timetableId = schedule.timetableId,
                startDate = settingsRepository.timetableStartDate(schedule.timetableId),
                weekStartDay = settingsRepository.timetableWeekStartDay(schedule.timetableId),
                periodStartMinutes = periodStartMinutes(schedule.timetableId),
                holidayDates = configRepository.getHolidayDates(schedule.timetableId),
                exceptions = configRepository.getExceptions(course.scheduleId)
                    .filter { it.courseId == courseId },
            ),
            today = ctx.today,
            nowMillis = ctx.nowMillis,
            zone = ctx.zone,
            globalNoRingAfterStart = ctx.globalNoRingAfterStart,
        )
    }

    /** 单条计划草稿。 */
    suspend fun planDrafts(planId: Long, ctx: Context): List<ReminderDraft> {
        val rule = planRepository.getRule(planId) ?: return emptyList()
        val occurrences = RecurrenceExpander.expand(
            rule = rule.toSpec(),
            from = ctx.today,
            to = ctx.today.plusDays(ReminderDraftFactory.WINDOW_DAYS.toLong()),
            overrides = planRepository.getInstances(planId).mapNotNull { it.toOverride() },
        )
        return ReminderDraftFactory.buildPlanDrafts(
            source = rule.toReminderSource(),
            occurrences = occurrences,
            nowMillis = ctx.nowMillis,
            zone = ctx.zone,
            globalNoRingAfterStart = ctx.globalNoRingAfterStart,
        )
    }

    /** 单条待办草稿。 */
    suspend fun todoDrafts(todoId: Long, ctx: Context): List<ReminderDraft> {
        val todo = todoRepository.getTodo(todoId) ?: return emptyList()
        return listOfNotNull(
            ReminderDraftFactory.buildTodoDraft(
                source = todo.toReminderSource(),
                today = ctx.today,
                nowMillis = ctx.nowMillis,
                zone = ctx.zone,
                globalNoRingAfterStart = ctx.globalNoRingAfterStart,
            ),
        )
    }

    /** 逐节开始时刻：节次号 → 当天第几分钟；解析失败的行丢弃（50 §7）。 */
    private suspend fun periodStartMinutes(timetableId: Long): Map<Int, Int> =
        configRepository.getPeriods(timetableId)
            .associate { it.indexNum to (TimeFormats.parseTime(it.startTime) ?: -1) }
            .filterValues { it >= 0 }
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
