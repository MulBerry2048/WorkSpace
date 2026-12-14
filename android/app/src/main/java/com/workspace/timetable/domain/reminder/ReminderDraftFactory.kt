package com.workspace.timetable.domain.reminder

import com.workspace.timetable.domain.time.TimeFormats
import com.workspace.timetable.domain.time.WeekMath
import com.workspace.timetable.domain.week.WeekBits
import java.time.LocalDate
import java.time.ZoneId

/**
 * 课程提醒的取数快照（三类提醒里最复杂的一类）。
 *
 * 字段与 03 §2.3 `course` + §2.2 `schedule` + §2.1 `timetable` + §2.13 `period`
 * + §2.14 `course_exception` 逐项对应；纯值对象，无 Android 依赖。
 */
data class CourseReminderSource(
    val courseId: Long,
    val name: String,
    val location: String?,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val remindMode: String,
    val remindAheadMin: Int,
    val remindVibrate: Boolean,
    val remindRing: Boolean,
    val afterStartPolicy: String,
    val weekBits: Int,
    val deletedAt: Long?,
    /** 该课程所属课表的学期周数（03 §2.2；≤0 视为不限周数）。 */
    val semesterWeeks: Int,
    /** 该课表所属时间表 id（用于查节次时间与节假日）。 */
    val timetableId: Long,
    /** 该时间表的开学日 `yyyy-MM-dd`；null 表示不判周次（50 §6.1）。 */
    val startDate: String?,
    /** 该时间表的每周起始日（1 或 7）。 */
    val weekStartDay: Int,
    /** 该时间表的逐节开始时刻：节次号 → 当天第几分钟。缺该节次时该天不产生提醒（50 §7）。 */
    val periodStartMinutes: Map<Int, Int>,
    /** 该时间表的节假日日期集合 `yyyy-MM-dd`。 */
    val holidayDates: Set<String>,
    /** 该课程的单周例外：周次 → 例外。有例外就**不再使用主表星期与节次**（50 §8）。 */
    val exceptionsByWeek: Map<Int, CourseWeekException>,
)

/**
 * 单周例外（03 §2.14）。
 *
 * @param skipped 该周不上（整段跳过）
 * @param dayOfWeek 该周的新星期
 * @param startPeriod 该周的新起始节
 */
data class CourseWeekException(
    val skipped: Boolean,
    val dayOfWeek: Int,
    val startPeriod: Int,
)

/**
 * 待办提醒的取数快照（03 §2.8）。
 */
data class TodoReminderSource(
    val todoId: Long,
    val title: String,
    val place: String?,
    val ownerDate: String,
    val startAt: String?,
    val remindMode: String,
    val remindAheadMin: Int,
    val remindVibrate: Boolean,
    val remindRing: Boolean,
    val afterStartPolicy: String,
    val done: Boolean,
    val deletedAt: Long?,
)

/**
 * 计划提醒的取数快照（03 §2.4 + §2.5）。
 */
data class PlanReminderSource(
    val ruleId: Long,
    val title: String,
    val location: String?,
    val remindEnabled: Boolean,
    val remindAheadMin: Int,
    val remindVibrate: Boolean,
    val remindRing: Boolean,
    val afterStartPolicy: String,
    val startTime: String,
)

/**
 * 一条待注册的提醒（注册表行的内容部分，不含 id）。
 *
 * 字段与 03 §2.11 `reminder_registry` 逐项对应。
 */
data class ReminderDraft(
    val targetType: ReminderTargetKind,
    val targetId: Long,
    val fireAt: Long,
    val wakeGroupKey: Long,
    val title: String,
    val body: String,
    val channel: String,
    val routeUri: String,
    val alarmRequestCode: Int,
    val occurrenceAt: Long,
    val vibrate: Boolean,
    val ring: Boolean,
    val afterStartPolicy: String,
)

/**
 * 三类提醒的生成条件与时刻计算（**唯一实现**）。
 *
 * 依据 50 §2.1 触发时刻公式三行、50 §2.2 提前量档位、50 §3.1 第 7 步逐天扫描、
 * 50 §4.2 标题正文拼装、50 §5.2 深链字符串、50 §7 失败与异常（哪些情况不产生行）。
 *
 * 本对象**不含任何 Android 依赖**，可在纯 JVM 上断言。
 */
object ReminderDraftFactory {

    /** 注册窗口长度：从「今天」起 30 个自然日（含今天与第 30 天）。（50 §4.1） */
    const val WINDOW_DAYS: Int = 30

    /** 正文分隔符：时间 + 空格 + 间隔号 + 空格 + 地点（50 §4.2）。 */
    private const val BODY_SEPARATOR: String = " · "

    /**
     * 生成课程提醒的全部候选行。
     *
     * 依据 50 §3.1 第 7 步逐天扫描 + 50 §7「哪些情况不产生行」逐条：
     * 1. 开学日期存在时按每周起始日归一算周次；不存在时**不判周次**，全部命中的星期都产生；
     * 2. 单周例外标记「本周不上」→ 该天跳过；否则用例外的星期与节次代替主表；
     * 3. 星期不等 → 跳过；
     * 4. 在节假日集合里 → 跳过；
     * 5. 学期周数 > 0 时周次必须落在 1..学期周数；且位掩码该位必须为 1；
     * 6. 取不到该节次的开始时间 → 该天不产生；
     * 7. 造行时丢弃三类：触发时刻不晚于当前毫秒；「开始后不提醒」且触发时刻不早于事件开始；
     *    震动与响铃都关。
     *
     * @param today 今天（本地日期）
     * @param nowMillis 当前毫秒（判「触发时刻已过」用）
     * @param zone 设备当前时区
     * @param globalNoRingAfterStart 全局「开始后不响铃」默认值（50 §3.1 第 4 步只读一次）
     */
    fun buildCourseDrafts(
        source: CourseReminderSource,
        today: LocalDate,
        nowMillis: Long,
        zone: ZoneId,
        globalNoRingAfterStart: Boolean,
    ): List<ReminderDraft> {
        // 50 §3.1 第 5 步：已软删或提醒方式为「不提醒」→ 0 条
        if (source.deletedAt != null) return emptyList()
        val ahead = ReminderAhead.offsetMinutes(source.remindMode, source.remindAheadMin)
            ?: return emptyList()

        val anchor = source.startDate
            ?.let { TimeFormats.parseDate(it) }
            ?.let { WeekMath.anchorOf(it, source.weekStartDay) }

        val effectivePolicy = ReminderPolicy.mergeAfterStartPolicy(
            rowPolicy = source.afterStartPolicy,
            globalNoRingAfterStart = globalNoRingAfterStart,
        )

        val out = mutableListOf<ReminderDraft>()
        var day = today
        var scanned = 0
        while (scanned <= WINDOW_DAYS) {
            val weekIndex = anchor?.let { WeekMath.weekIndexOf(it, day) }
            // ① 单周例外优先：有例外就不再看主表星期与节次（50 §8 末段）
            val exception = weekIndex?.let { source.exceptionsByWeek[it] }
            if (exception?.skipped == true) {
                day = day.plusDays(1); scanned++; continue
            }
            val effectiveDayOfWeek = exception?.dayOfWeek ?: source.dayOfWeek
            val effectiveStartPeriod = exception?.startPeriod ?: source.startPeriod

            // ③ 星期不等 → 跳过
            if (day.dayOfWeek.value != effectiveDayOfWeek) {
                day = day.plusDays(1); scanned++; continue
            }
            // ④ 节假日 → 跳过
            if (TimeFormats.formatDate(day) in source.holidayDates) {
                day = day.plusDays(1); scanned++; continue
            }
            // ⑤ 周次判定：开学日存在且学期周数 > 0 才判；否则全命中（宁可多响）
            if (anchor != null && source.semesterWeeks > 0 && weekIndex != null) {
                if (weekIndex < 1 || weekIndex > source.semesterWeeks) {
                    day = day.plusDays(1); scanned++; continue
                }
                if (!WeekBits.contains(source.weekBits, weekIndex)) {
                    day = day.plusDays(1); scanned++; continue
                }
            } else if (anchor == null) {
                // 开学日缺失：不判周次，但仍要判位掩码为 0（50 §8「周次位掩码为 0 则该课永不产生提醒」）
                if (source.weekBits == 0) {
                    day = day.plusDays(1); scanned++; continue
                }
            } else if (weekIndex != null && !WeekBits.contains(source.weekBits, weekIndex)) {
                day = day.plusDays(1); scanned++; continue
            }

            // ⑥ 取不到该节次的开始时间 → 该天不产生
            val startMinute = source.periodStartMinutes[effectiveStartPeriod]
            if (startMinute == null) {
                day = day.plusDays(1); scanned++; continue
            }

            // ⑦ 事件开始时刻与触发时刻
            val occurrence = ReminderFireTime.compute(day, startMinute, 0, zone)
            val fire = ReminderFireTime.compute(day, startMinute, ahead, zone)
            if (fire.epochMillis <= nowMillis) {
                day = day.plusDays(1); scanned++; continue
            }
            // 震动与响铃都关 → 不注册（50 §7：不注册比注册一条静默闹钟更省电）
            val settled = ReminderPolicy.settleChannels(
                ring = source.remindRing,
                vibrate = source.remindVibrate,
                policy = effectivePolicy,
                fireAt = fire.epochMillis,
                occurrenceAt = occurrence.epochMillis,
            )
            if (settled == null) {
                day = day.plusDays(1); scanned++; continue
            }
            val ring = settled.first
            val vibrate = settled.second

            val channel = ReminderChannels.pick(ReminderTargetKind.COURSE, ring, vibrate)
            out += ReminderDraft(
                targetType = ReminderTargetKind.COURSE,
                targetId = source.courseId,
                fireAt = fire.epochMillis,
                wakeGroupKey = fire.epochMillis / 60_000L * 60_000L,
                title = source.name,
                body = buildBody(fire.localText, source.location),
                channel = channel,
                routeUri = deepLinkCourse(source.courseId, day),
                alarmRequestCode = 0,
                occurrenceAt = occurrence.epochMillis,
                vibrate = vibrate,
                ring = ring,
                afterStartPolicy = effectivePolicy,
            )
            day = day.plusDays(1); scanned++
        }
        return out
    }

    /**
     * 生成待办提醒的候选行（单条待办最多一条）。
     *
     * 依据 50 §2.1 待办行与 50 §7：
     * 未软删、`done` 为假、提醒方式非 NONE、`startAt` 非空且能解析、
     * `ownerDate` 能解析为日期、`ownerDate` 不晚于「今天 + 30 天」。
     */
    fun buildTodoDraft(
        source: TodoReminderSource,
        today: LocalDate,
        nowMillis: Long,
        zone: ZoneId,
        globalNoRingAfterStart: Boolean,
    ): ReminderDraft? {
        if (source.deletedAt != null) return null
        if (source.done) return null
        val ahead = ReminderAhead.offsetMinutes(source.remindMode, source.remindAheadMin) ?: return null
        val ownerDate = TimeFormats.parseDate(source.ownerDate) ?: return null
        val startMinute = TimeFormats.parseTime(source.startAt) ?: return null
        // 窗口：ownerDate 不晚于今天 + 30 天
        if (ownerDate.isAfter(today.plusDays(WINDOW_DAYS.toLong()))) return null

        val occurrence = ReminderFireTime.compute(ownerDate, startMinute, 0, zone)
        val fire = ReminderFireTime.compute(ownerDate, startMinute, ahead, zone)
        if (fire.epochMillis <= nowMillis) return null

        val policy = ReminderPolicy.mergeAfterStartPolicy(
            rowPolicy = source.afterStartPolicy,
            globalNoRingAfterStart = globalNoRingAfterStart,
        )
        val settled = ReminderPolicy.settleChannels(
            ring = source.remindRing,
            vibrate = source.remindVibrate,
            policy = policy,
            fireAt = fire.epochMillis,
            occurrenceAt = occurrence.epochMillis,
        ) ?: return null
        val channel = ReminderChannels.pick(ReminderTargetKind.TODO, settled.first, settled.second)
        return ReminderDraft(
            targetType = ReminderTargetKind.TODO,
            targetId = source.todoId,
            fireAt = fire.epochMillis,
            wakeGroupKey = fire.epochMillis / 60_000L * 60_000L,
            title = source.title,
            body = buildBody(fire.localText, source.place),
            channel = channel,
            routeUri = deepLinkTodo(source.todoId),
            alarmRequestCode = 0,
            occurrenceAt = occurrence.epochMillis,
            vibrate = settled.second,
            ring = settled.first,
            afterStartPolicy = policy,
        )
    }

    /**
     * 生成计划提醒的候选行（每个发生日一条）。
     *
     * 依据 50 §2.1 计划行与 50 §10 第 5 条：**渠道写 `todo`**（计划与待办共用渠道）。
     *
     * @param occurrences 该规则在窗口内的发生（由 `RecurrenceExpander` 展开，例外已在内部消化）
     */
    fun buildPlanDrafts(
        source: PlanReminderSource,
        occurrences: List<com.workspace.timetable.domain.plan.PlanOccurrence>,
        nowMillis: Long,
        zone: ZoneId,
        globalNoRingAfterStart: Boolean,
    ): List<ReminderDraft> {
        val ahead = ReminderAhead.planOffsetMinutes(source.remindEnabled, source.remindAheadMin)
            ?: return emptyList()
        // 50 §7「计划开始时间无法解析 → 整个系列不产生提醒」
        if (TimeFormats.parseTime(source.startTime) == null) return emptyList()

        val policy = ReminderPolicy.mergeAfterStartPolicy(
            rowPolicy = source.afterStartPolicy,
            globalNoRingAfterStart = globalNoRingAfterStart,
        )
        val out = mutableListOf<ReminderDraft>()
        for (occ in occurrences) {
            val startMinute = TimeFormats.parseTime(occ.startTime) ?: continue
            val occurrence = ReminderFireTime.compute(occ.occurrenceDate, startMinute, 0, zone)
            val fire = ReminderFireTime.compute(occ.occurrenceDate, startMinute, ahead, zone)
            if (fire.epochMillis <= nowMillis) continue
            val settled = ReminderPolicy.settleChannels(
                ring = source.remindRing,
                vibrate = source.remindVibrate,
                policy = policy,
                fireAt = fire.epochMillis,
                occurrenceAt = occurrence.epochMillis,
            ) ?: continue
            out += ReminderDraft(
                targetType = ReminderTargetKind.PLAN,
                targetId = source.ruleId,
                fireAt = fire.epochMillis,
                wakeGroupKey = fire.epochMillis / 60_000L * 60_000L,
                // 50 §4.2：标题优先该次的覆盖标题，没有再用计划标题
                title = occ.title.ifBlank { source.title },
                body = buildBody(fire.localText, source.location),
                // 50 §10 第 5 条：计划提醒走 todo 渠道
                channel = ReminderChannels.pick(ReminderTargetKind.PLAN, settled.first, settled.second),
                routeUri = deepLinkPlan(source.ruleId, occ.occurrenceDate),
                alarmRequestCode = 0,
                occurrenceAt = occurrence.epochMillis,
                vibrate = settled.second,
                ring = settled.first,
                afterStartPolicy = policy,
            )
        }
        return out
    }

    /**
     * 正文拼装（50 §4.2）：时间 + 空格 + 间隔号 + 空格 + 地点；
     * **地名为空或全空白时只显示时间**，不显示分隔符。
     */
    fun buildBody(timeText: String, place: String?): String {
        val trimmed = place?.trim()
        return if (trimmed.isNullOrEmpty()) timeText else "$timeText$BODY_SEPARATOR$trimmed"
    }

    /**
     * 课程深链（02 §6 L454 / 50 §5.2）：`workspace://course?courseId=<正整数>&date=<yyyy-MM-dd>`。
     *
     * ### id 非法时返回空串，**不拼一个必然被拒的地址**
     * 解析端（`ui/nav/DeepLinks.kt` L123）对 `courseId <= 0` 一律 `return null`，
     * 而深链是「通知点击回流」的唯一通道（02 §6 L450）。
     * 若这里拼出 `workspace://course?courseId=0&date=...`，用户点通知**什么都不会发生**，
     * 且**连崩溃日志都没有**——比崩溃更难发现。
     *
     * 空串是「无深链」的约定值：通知端见空串就不设 data，改为直接打开 App 主界面，
     * 用户至少能到达应用，而不是「点了没反应」。
     */
    fun deepLinkCourse(courseId: Long, date: LocalDate): String =
        if (courseId <= 0L) {
            ""
        } else {
            "workspace://course?courseId=$courseId&date=${TimeFormats.formatDate(date)}"
        }

    /**
     * 计划深链（02 §6 L455）：`workspace://plan?planId=<正整数>&date=<yyyy-MM-dd>`。
     *
     * ⚠️ **落到「待办页」，不是计划页**（02 §6 L455 明确如此）。
     * 计划项在待办页的时间轴上呈现，用户点计划通知是要看它在时间轴上的位置，
     * 因此 `planId` 本身不进路由，只用于「聚焦该计划」的一次性事件。
     *
     * `planId <= 0` → 返回空串（解析端 L129 会 `return null`，理由同 [deepLinkCourse]）。
     */
    fun deepLinkPlan(planId: Long, date: LocalDate): String =
        if (planId <= 0L) {
            ""
        } else {
            "workspace://plan?planId=$planId&date=${TimeFormats.formatDate(date)}"
        }

    /**
     * 待办深链（02 §6 L456）：`workspace://todo?todoId=<正整数>` → 待办编辑页。
     *
     * `todoId <= 0` → 返回空串（解析端 L138 会 `return null`，理由同 [deepLinkCourse]）。
     */
    fun deepLinkTodo(todoId: Long): String =
        if (todoId <= 0L) "" else "workspace://todo?todoId=$todoId"
}
