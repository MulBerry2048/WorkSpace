package com.workspace.timetable.domain.timetable

import com.workspace.timetable.domain.time.TimeFormats

/**
 * 一节课的时间段（纯值对象，脱离 Entity 存在）。
 *
 * @param indexNum 第几节（1 起，连续）
 * @param startMinute 本节开始「当天第几分钟」
 * @param endMinute 本节结束「当天第几分钟」；必须晚于开始
 */
data class PeriodSchedule(
    val indexNum: Int,
    val startMinute: Int,
    val endMinute: Int,
)

/**
 * 时间表 → 每节起止时刻换算（**唯一实现**）。
 *
 * 依据 03 §9.1「第 N 节是几点到几点」：读节次表按节次号匹配；
 * **节次表为空时**按「首节 08:00 起、每节时长加课间累加」现算，不落库。
 *
 * 依据 15 §5.8 常量：默认 8 节、每节 45 分钟、课间 10 分钟、首节 08:00；
 * 节数上限 20；时长范围 30~90、步长 5。
 *
 * 依据 15 §9 第 3 条硬约束：重算步长必须是「每节时长 + 10 分钟间隔」，
 * 只加时长会让第 2 节紧贴第 1 节结束、课间间隔被吃掉。
 */
object TimetableTimes {

    /** 首节默认开始时刻：08:00（15 §5.8）。 */
    const val DEFAULT_FIRST_START_MINUTE: Int = 8 * 60

    /** 默认每节时长：45 分钟（15 §5.8）。 */
    const val DEFAULT_PERIOD_DURATION_MIN: Int = 45

    /** 默认课间休息：10 分钟（15 §5.8；15 §9 第 17 条：界面上**不可改**课间）。 */
    const val DEFAULT_BREAK_MIN: Int = 10

    /** 每天节数上限（15 §5.8：节数上限 20；03 §2.1 读取侧夹到 30，编辑上限 20）。 */
    const val MAX_PERIOD_COUNT: Int = 20

    /** 单节时长合法区间（03 §2.1：30~90，步长 5）。 */
    private val DURATION_RANGE = 30..90

    /**
     * 解析出一张时间表的逐节时刻。
     *
     * 节次表**非空**时以表内时间为准（不重算：用户手工排的时间优先）；
     * 为空时按 [periodCount] 现算兜底。
     *
     * @param periods 表内节次行（可空）
     * @param periodCount 时间表声明的每天节数
     * @param periodDurationMin 每节时长（分钟）
     * @param breakMin 课间休息（分钟）
     * @return 按节次号升序的逐节时刻
     */
    fun resolve(
        periods: List<PeriodSchedule>,
        periodCount: Int,
        periodDurationMin: Int,
        breakMin: Int,
    ): List<PeriodSchedule> {
        if (periods.isNotEmpty()) {
            return periods.sortedBy { it.indexNum }
        }
        val count = periodCount.coerceIn(0, MAX_PERIOD_COUNT)
        if (count <= 0) return emptyList()
        val duration = periodDurationMin.coerceIn(DURATION_RANGE)
        val gap = breakMin.coerceAtLeast(0)
        val step = duration + gap
        var start = DEFAULT_FIRST_START_MINUTE
        return (1..count).map { idx ->
            val row = PeriodSchedule(indexNum = idx, startMinute = start, endMinute = start + duration)
            start += step
            row
        }
    }

    /** 取第 [indexNum] 节的开始时刻（当天第几分钟）；取不到返回 null。 */
    fun startOf(periods: List<PeriodSchedule>, indexNum: Int): Int? =
        periods.firstOrNull { it.indexNum == indexNum }?.startMinute

    /** 取第 [indexNum] 节的结束时刻（当天第几分钟）；取不到返回 null。 */
    fun endOf(periods: List<PeriodSchedule>, indexNum: Int): Int? =
        periods.firstOrNull { it.indexNum == indexNum }?.endMinute

    /**
     * 课表设置的摘要文案（03 §9.2）：行数 + 首行开始 + 末行结束，形如 `13 节 · 08:00–18:45`。
     *
     * 节次为空时返回空串（调用方按「无节次」处理，不造文案）。
     */
    fun summaryText(periods: List<PeriodSchedule>): String {
        if (periods.isEmpty()) return ""
        val sorted = periods.sortedBy { it.indexNum }
        val first = sorted.first()
        val last = sorted.last()
        return "${sorted.size} 节 · ${TimeFormats.formatTime(first.startMinute)}–${TimeFormats.formatTime(last.endMinute)}"
    }
}
