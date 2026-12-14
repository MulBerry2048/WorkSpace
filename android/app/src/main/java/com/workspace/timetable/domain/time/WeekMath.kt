package com.workspace.timetable.domain.time

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 周次锚点与第几周换算（**课表页、时间轴、提醒三处共用同一套算法**）。
 *
 * 依据 03 §9.1「某天的七天日期列 / 当前是第几周」：
 * - 锚点 = 开学日按「每周起始日」归一到所在周的第一天，它是第 1 周第一天；
 * - 第 N 周第一天 = 锚点 + (N−1)×7 天；
 * - 当前周 = 「今天与锚点的天数差整除 7 再加 1」，天数差为负时取第 1 周。
 *
 * 50 §8 硬约束：「每周起始日」设为周日时，三处必须用同一套锚点算法，
 * 否则同一日期会算出两个周号（「课表算第 2 周、提醒算第 1 周」的错周响铃）。
 */
object WeekMath {

    /** 每周起始日：只有 7 表示周日，其余一律按周一（03 §5.4 / 50 §6.1）。 */
    fun normalizeWeekStartDay(raw: Int): Int = if (raw == 7) 7 else 1

    /**
     * 把日期归一到所在周的第一天。
     *
     * @param weekStartDay 1 = 周一 … 7 = 周日；非 7 一律按 1 处理
     */
    fun anchorOf(date: LocalDate, weekStartDay: Int): LocalDate {
        val start = normalizeWeekStartDay(weekStartDay)
        // DayOfWeek 的 value：周一 = 1 … 周日 = 7，与 weekStartDay 同序
        val dow = date.dayOfWeek.value
        val back = (dow - start + 7) % 7
        return date.minusDays(back.toLong())
    }

    /**
     * 某日期是第几周（1 起）。天数差为负时取第 1 周。
     *
     * @param anchor 已归一的第 1 周第一天
     */
    fun weekIndexOf(anchor: LocalDate, date: LocalDate): Int {
        val diff = ChronoUnit.DAYS.between(anchor, date)
        if (diff < 0) return 1
        return (diff / 7).toInt() + 1
    }

    /** 第 [weekIndex] 周的七天日期（从该周第一天起连续 7 天）。 */
    fun daysOfWeek(anchor: LocalDate, weekIndex: Int): List<LocalDate> {
        val start = anchor.plusDays(((weekIndex - 1).coerceAtLeast(0)) * 7L)
        return (0L until 7L).map { start.plusDays(it) }
    }

    /** 第 [weekIndex] 周第一天的日期。 */
    fun firstDayOfWeek(anchor: LocalDate, weekIndex: Int): LocalDate =
        anchor.plusDays(((weekIndex - 1).coerceAtLeast(0)) * 7L)
}
