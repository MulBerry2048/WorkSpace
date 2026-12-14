package com.workspace.timetable.domain.stats

import com.workspace.timetable.domain.time.WeekMath
import com.workspace.timetable.domain.week.WeekBits
import java.time.LocalDate
import java.time.ZoneId

/**
 * 统计周期四档（40 §4.4）。
 *
 * 起点：
 * - [WEEK]：今天所在自然周首日，首日按「每周起始日」设置；「自开始使用」另算；
 * - [MONTH]：本月 1 日；
 * - [YEAR]：1 月 1 日；
 * - [ALL]：待办 / 课程 / 交付物三者最早创建时刻所在日期，都没有时为今天。
 *
 * 终点：全部为「今天」。
 */
enum class StatsPeriod {
    WEEK,
    MONTH,
    YEAR,
    ALL,
    ;

    /** 周期起点（[ALL] 需要外部传入最早创建日，故本方法对 [ALL] 返回今天）。 */
    fun startOf(today: LocalDate, weekStartDay: Int): LocalDate = when (this) {
        WEEK -> WeekMath.anchorOf(today, weekStartDay)
        MONTH -> today.withDayOfMonth(1)
        YEAR -> today.withDayOfYear(1)
        ALL -> today
    }

    /** 周期终点：一律是今天。 */
    fun endOf(today: LocalDate): LocalDate = today
}

/** 统计用待办行（只取参与口径的列）。 */
data class StatsTodoRow(
    val id: Long,
    val done: Boolean,
    val doneAt: Long?,
    val deletedAt: Long?,
    val createdAt: Long,
)

/** 统计用课程行。 */
data class StatsCourseRow(
    val id: Long,
    val scheduleId: Long,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weekBits: Int,
    val deletedAt: Long?,
    val createdAt: Long,
)

/** 统计用交付物行。 */
data class StatsDeliverableRow(
    val id: Long,
    val done: Boolean,
    val doneAt: Long?,
)

/**
 * 统计聚合的全部原始输入（一次取齐，聚合是纯计算）。
 *
 * @param scheduleTimetableId 课表 id → 时间表 id 的映射（算单节分钟用）
 * @param periodMinutesByTimetable 时间表 id → 单节分钟数
 */
data class StatsRawInput(
    val todos: List<StatsTodoRow>,
    val courses: List<StatsCourseRow>,
    val deliverables: List<StatsDeliverableRow>,
    val currentScheduleId: Long,
    val semesterWeeks: Int,
    val weekStartDate: LocalDate,
    val weekStartDay: Int,
    val periodMinutesByTimetable: Map<Long, Int>,
    val scheduleTimetableId: Map<Long, Long>,
)

/** 六项聚合结果。 */
data class StatsResult(
    val completedTodos: Int,
    val completedPeriods: Int,
    val openTodos: Int,
    val completedTenthHours: Int,
    val completedDeliverables: Int,
    val courseCount: Int,
) {
    /** 第 4 项显示文案：内部按 0.1 小时存，显示时除以 10 保留 1 位小数（40 §4.2）。 */
    val completedHoursText: String get() = formatTenths(completedTenthHours)

    companion object {
        fun formatTenths(tenths: Int): String {
            val whole = tenths / 10
            val frac = tenths % 10
            return "$whole.$frac"
        }
    }
}

/**
 * 统计卡时段聚合（**唯一实现**）。
 *
 * 依据 40 §4.3 六项口径与 40 §4.4 周期起止，逐项实现：
 * 1. 已完成待办 —— 受周期限制，只计完成时刻落在周期内（首日 00:00 起、末日次日 00:00 止，左闭右开）；
 * 2. 已完成课时 —— 受周期限制，逐日判定；循环终点取「周期末日」与「今天」中较早者，未来日期不计；
 * 3. 未完成待办 —— **不受**周期限制（含逾期）；
 * 4. 完成课时时长 —— 第 2 项节数 × 单节分钟（取不到按 45），总分钟 ÷ 6 得 0.1 小时单位；
 * 5. 已完成交付物 —— 受周期限制；
 * 6. 课程数量 —— **当前课表**未软删门数，不受周期限制。
 *
 * 40 §7 第 5 条与第 6 条：第 3、6 项不随周期变化；第 2 与第 4 项是两个独立指标。
 */
object StatsCalculator {

    /** 单节分钟取不到时的兜底值（40 §4.3 第 4 项：取不到按 45 分钟）。 */
    const val DEFAULT_PERIOD_MINUTES: Int = 45

    /**
     * 聚合六项。
     *
     * @param allStartDate 「自开始使用」档的起点；由调用方按数据最早创建时刻算好传入，
     *   传 null 时按今天（40 §4.4：三者都没有时为今天）
     */
    fun compute(
        input: StatsRawInput,
        period: StatsPeriod,
        today: LocalDate,
        allStartDate: LocalDate? = null,
    ): StatsResult {
        val startDate = when (period) {
            StatsPeriod.ALL -> allStartDate ?: today
            else -> period.startOf(today, input.weekStartDay)
        }
        val endDate = period.endOf(today)
        val zone = ZoneId.systemDefault()
        val rangeStartMs = startDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val rangeEndMs = endDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        // ── 1 已完成待办：完成时刻落在 [rangeStart, rangeEnd) ──
        val completedTodos = input.todos.count { row ->
            row.deletedAt == null && row.done &&
                row.doneAt != null && row.doneAt >= rangeStartMs && row.doneAt < rangeEndMs
        }

        // ── 3 未完成待办：不受周期限制，含逾期 ──
        val openTodos = input.todos.count { it.deletedAt == null && !it.done }

        // ── 5 已完成交付物：完成时刻落在周期内 ──
        val completedDeliverables = input.deliverables.count { row ->
            row.done && row.doneAt != null && row.doneAt >= rangeStartMs && row.doneAt < rangeEndMs
        }

        // ── 6 课程数量：只数当前课表、未软删 ──
        val courseCount = input.courses.count {
            it.scheduleId == input.currentScheduleId && it.deletedAt == null
        }

        // ── 2 已完成课时与 4 课时时长 ──
        // 循环终点取「周期末日」与「今天」中较早者，未来日期不计
        val loopEnd = if (endDate.isAfter(today)) today else endDate
        var completedPeriods = 0
        var totalMinutes = 0
        if (!loopEnd.isBefore(startDate)) {
            val anchor = WeekMath.anchorOf(input.weekStartDate, input.weekStartDay)
            val activeCourses = input.courses.filter { it.deletedAt == null }

            var day = startDate
            while (!day.isAfter(loopEnd)) {
                val weekIndex = WeekMath.weekIndexOf(anchor, day)
                val inSemester = input.semesterWeeks <= 0 || weekIndex in 1..input.semesterWeeks
                if (inSemester) {
                    for (course in activeCourses) {
                        if (course.dayOfWeek != day.dayOfWeek.value) continue
                        if (!WeekBits.contains(course.weekBits, weekIndex)) continue
                        val span = (course.endPeriod - course.startPeriod + 1).coerceAtLeast(1)
                        completedPeriods += span
                        val minutes = courseMinutes(input, course)
                        totalMinutes += span * minutes
                    }
                }
                day = day.plusDays(1)
            }
        }
        // 总分钟 ÷ 6 → 0.1 小时单位，四舍五入
        val tenthHours = (totalMinutes + 3) / 6

        return StatsResult(
            completedTodos = completedTodos,
            completedPeriods = completedPeriods,
            openTodos = openTodos,
            completedTenthHours = tenthHours,
            completedDeliverables = completedDeliverables,
            courseCount = courseCount,
        )
    }

    /** 该课程所属时间表的单节分钟数；取不到按 45。 */
    private fun courseMinutes(input: StatsRawInput, course: StatsCourseRow): Int {
        val timetableId = input.scheduleTimetableId[course.scheduleId] ?: return DEFAULT_PERIOD_MINUTES
        return input.periodMinutesByTimetable[timetableId] ?: DEFAULT_PERIOD_MINUTES
    }

    /**
     * 「自开始使用」起点（40 §4.4）：待办、课程、交付物三者最早创建时刻所在日期；
     * 三者都没有时为今天。**不是**安装时间。
     */
    fun earliestStartDate(input: StatsRawInput, today: LocalDate): LocalDate {
        val candidates = mutableListOf<Long>()
        input.todos.minOfOrNull { it.createdAt }?.let { candidates += it }
        input.courses.minOfOrNull { it.createdAt }?.let { candidates += it }
        val min = candidates.minOrNull() ?: return today
        return java.time.Instant.ofEpochMilli(min).atZone(ZoneId.systemDefault()).toLocalDate()
    }
}
