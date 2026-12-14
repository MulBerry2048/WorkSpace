package com.workspace.timetable.ui.screens.timetable.logic

import kotlin.math.abs

/**
 * 一节课的时间（自 00:00 起的分钟数，避免再引入日期类型）。
 *
 * `indexNum` 是**节次序号**（1 起），不是列表下标：删过中间一节后节次号可能不连续（1、2、4、5），
 * 而网格永远是连续等高行（10 §2.8 末段）。
 */
data class PeriodTime(
    val indexNum: Int,
    val startMinuteOfDay: Int,
    val endMinuteOfDay: Int,
)

/**
 * 节次时间与当前时间红线的纯计算（10 §2.7 / §2.8 / §9 第 13 条）。
 *
 * 两条硬约束：
 * 1. **优先查逐节时间表**（`period` 表），查不到才回落线性推算（08:00 起、45 分钟一节、5 分钟课间）。
 * 2. 红线纵向定位必须**分段**：节内线性、课间与午休贴上一节下沿。
 *    **不得**用 24 小时线性映射（会把 09:35 画到第 6 节），
 *    **不得**用「首节到末节一个全局线性式」（假定一天连续排，12:00 会偏约 2 行，午休课表尤甚）。
 */
object PeriodMath {

    /** 线性回落的基准起点：第 1 节 = 08:00。 */
    const val FALLBACK_FIRST_START_MINUTE: Int = 8 * 60

    /** 线性回落的默认单节时长（分钟）。 */
    const val FALLBACK_PERIOD_MINUTES: Int = 45

    /** 线性回落的默认课间（分钟）。 */
    const val FALLBACK_BREAK_MINUTES: Int = 5

    /** 节次轴内的文字必须锁死系统字体缩放为 1 倍（10 §2.7、§9 第 9 条）。 */
    const val PERIOD_AXIS_FONT_SCALE: Float = 1f

    /** 系统字体缩放到此值即退化为「只画开始时间」（10 §2.7）。 */
    const val LARGE_FONT_SCALE: Float = 1.25f

    /** 实际行高低于此值时退化为「只画开始时间」（10 §2.7）。 */
    const val MIN_ROW_HEIGHT_FOR_TWO_TIME_ROWS: Float = 48f

    /** 极窄屏断点（10 §2.7：W ≤ 320dp 隐藏两行时间）。 */
    const val NARROW_SCREEN_DP: Float = 320f

    /** 第 n 节开始的分钟数（线性回落）。 */
    fun fallbackStartMinute(
        indexNum: Int,
        periodMinutes: Int = FALLBACK_PERIOD_MINUTES,
        breakMinutes: Int = FALLBACK_BREAK_MINUTES,
    ): Int {
        val n = indexNum.coerceAtLeast(1)
        val step = (periodMinutes.coerceAtLeast(1) + breakMinutes.coerceAtLeast(0))
        return FALLBACK_FIRST_START_MINUTE + (n - 1) * step
    }

    /** 第 n 节结束的分钟数（线性回落）：开始 + 单节时长。 */
    fun fallbackEndMinute(
        indexNum: Int,
        periodMinutes: Int = FALLBACK_PERIOD_MINUTES,
        breakMinutes: Int = FALLBACK_BREAK_MINUTES,
    ): Int = fallbackStartMinute(indexNum, periodMinutes, breakMinutes) +
        periodMinutes.coerceAtLeast(1)

    /**
     * 取某一节的时间：先查 [table]（按 `indexNum` 命中），命中就用表里的值；
     * 查不到才回落到线性推算（10 §2.7「节次时间取值顺序」）。
     */
    fun resolve(
        indexNum: Int,
        table: List<PeriodTime>,
        periodMinutes: Int = FALLBACK_PERIOD_MINUTES,
        breakMinutes: Int = FALLBACK_BREAK_MINUTES,
    ): PeriodTime {
        val hit = table.firstOrNull { it.indexNum == indexNum }
        if (hit != null) return hit
        return PeriodTime(
            indexNum = indexNum,
            startMinuteOfDay = fallbackStartMinute(indexNum, periodMinutes, breakMinutes),
            endMinuteOfDay = fallbackEndMinute(indexNum, periodMinutes, breakMinutes),
        )
    }

    /** 分钟数 → `HH:mm`（24 小时制，超过 24 点也照实输出，10 §7「时段为 25 点以后」）。 */
    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val m = minuteOfDay.coerceAtLeast(0)
        val hh = m / 60
        val mm = m % 60
        return "${pad2(hh)}:${pad2(mm)}"
    }

    private fun pad2(v: Int): String = if (v < 10) "0$v" else v.toString()

    /**
     * 当前时间红线的行坐标（10 §2.8 表格，逐情形照抄）。
     *
     * | 情形 | 行坐标 |
     * |---|---|
     * | 现在早于第 1 节开始 | 0 |
     * | 现在落在第 i 节内（i 从 0 计行） | i + (现在 − 本节开始) ÷ (本节结束 − 本节开始) |
     * | 现在落在第 i 节结束后、第 i+1 节开始前（课间或午休） | i + 1（贴上一节下沿） |
     * | 现在晚于最后一节结束 | P |
     * | 节次时间表为空（老数据） | (现在 − 08:00) ÷ (单节时长 + 课间)，夹在 0~P |
     *
     * 行号用**列表下标**（按节次序号排序后的位置），不是节次号。
     */
    fun nowLineRow(
        nowMinuteOfDay: Int,
        table: List<PeriodTime>,
        periodCount: Int,
        periodMinutes: Int = FALLBACK_PERIOD_MINUTES,
        breakMinutes: Int = FALLBACK_BREAK_MINUTES,
    ): Float {
        val p = periodCount.coerceAtLeast(1)
        if (table.isEmpty()) {
            val step = (periodMinutes.coerceAtLeast(1) + breakMinutes.coerceAtLeast(0))
            val raw = (nowMinuteOfDay - FALLBACK_FIRST_START_MINUTE).toFloat() / step.toFloat()
            return raw.coerceIn(0f, p.toFloat())
        }
        // 按节次序号排序后的位置即「行号」（10 §2.8：不得用节次号）
        val rows = table.sortedBy { it.indexNum }
        if (nowMinuteOfDay < rows.first().startMinuteOfDay) return 0f
        rows.forEachIndexed { i, row ->
            val start = row.startMinuteOfDay
            val end = row.endMinuteOfDay
            if (nowMinuteOfDay < start) {
                // 落在上一节结束与本节开始之间（课间 / 午休）→ 贴上一节下沿
                return (i.coerceAtLeast(0)).toFloat()
            }
            if (nowMinuteOfDay <= end) {
                val span = (end - start).coerceAtLeast(1)
                val frac = (nowMinuteOfDay - start).toFloat() / span.toFloat()
                return i + frac
            }
        }
        return p.toFloat()
    }

    /** 红线是否该画：行坐标必须在 0~P 之间且有限（10 §2.8 第 9 层）。 */
    fun shouldDrawNowLine(row: Float, periodCount: Int): Boolean {
        if (!row.isFinite()) return false
        val p = periodCount.coerceAtLeast(1)
        return row >= 0f && row <= p.toFloat()
    }

    /**
     * 节次轴画几行时间（10 §2.7 退化规则表）。
     *
     * | 条件 | 形态 |
     * |---|---|
     * | W ≤ 320dp | 0 行（只留节次号） |
     * | 关闭「行标显示上课时间」 | 0 行 |
     * | 系统字体缩放 ≥ 1.25 | 1 行（只画开始时间） |
     * | 实际行高 < 48dp | 1 行（只画开始时间） |
     * | 其余 | 2 行（开始 + 结束） |
     *
     * @return 时间行数：0 / 1 / 2
     */
    fun showTimeLines(
        screenWidthDp: Float,
        showPeriodTime: Boolean,
        fontScale: Float,
        actualRowHeightDp: Float,
    ): Int = when {
        screenWidthDp <= NARROW_SCREEN_DP -> 0
        !showPeriodTime -> 0
        fontScale >= LARGE_FONT_SCALE -> 1
        actualRowHeightDp < MIN_ROW_HEIGHT_FOR_TWO_TIME_ROWS -> 1
        else -> 2
    }

    /**
     * 节次轴某格的第 2 行文字（开始时间），与 [showTimeLines] 配套。
     * 退化到 1 行时就用它，退化到 0 行时返回 null。
     */
    fun startTimeText(
        indexNum: Int,
        table: List<PeriodTime>,
        periodMinutes: Int = FALLBACK_PERIOD_MINUTES,
        breakMinutes: Int = FALLBACK_BREAK_MINUTES,
    ): String = formatMinuteOfDay(
        resolve(indexNum, table, periodMinutes, breakMinutes).startMinuteOfDay,
    )

    /**
     * 节次轴某格的第 3 行文字（结束时间）。只在 [showTimeLines] 返回 2 时有意义。
     */
    fun endTimeText(
        indexNum: Int,
        table: List<PeriodTime>,
        periodMinutes: Int = FALLBACK_PERIOD_MINUTES,
        breakMinutes: Int = FALLBACK_BREAK_MINUTES,
    ): String = formatMinuteOfDay(
        resolve(indexNum, table, periodMinutes, breakMinutes).endMinuteOfDay,
    )

    /**
     * 「节次值」文案：`第 {起}-{止} 节 · {起} – {止}`（12 §3.4 逐字模板）。
     *
     * 注意 12 §6.1：**浮层的节次时刻仍只走线性推算**，不读 period 表。
     * 因此这里保留 `table` 参数以便将来同源，但当前浮层调用点会传空表。
     */
    fun periodRangeText(
        startPeriod: Int,
        endPeriod: Int,
        table: List<PeriodTime>,
        periodMinutes: Int = FALLBACK_PERIOD_MINUTES,
        breakMinutes: Int = FALLBACK_BREAK_MINUTES,
    ): String {
        val startText = startTimeText(startPeriod, table, periodMinutes, breakMinutes)
        val endText = endTimeText(endPeriod, table, periodMinutes, breakMinutes)
        return "第 $startPeriod-$endPeriod 节 · $startText – $endText"
    }

    /** 两分钟数之差（分钟），用于测试与调试。 */
    fun minutesBetween(fromMinuteOfDay: Int, toMinuteOfDay: Int): Int =
        abs(toMinuteOfDay - fromMinuteOfDay)
}
