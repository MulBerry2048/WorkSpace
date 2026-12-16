package com.workspace.timetable

import com.workspace.timetable.ui.screens.todo.logic.TimelineDayLabelHit
import com.workspace.timetable.ui.screens.todo.logic.TimelineDayLabelHit.Target
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * D35「时间轴日期标签点击跳转」的命中判定边界用例。
 *
 * ## 守的是什么
 *
 * 缺陷本体是「整条交互链路缺失」（点了完全没反应），但**修好链路之后**最容易
 * 复发的是命中区算错——原项目为此刻意修过一轮（第 93 轮），注释逐字记下了
 * 用户原话：「在只有日期的时候边界对于文字的响应是正常的，但是如果遇到了有月份
 * 出现的文字，边界响应的动画就被挡住了」。
 *
 * 根因是命中宽度只取了「X日」的宽度，而屏幕上实际画的是「X日 + 2dp + N月」，
 * 于是 1 日那天右侧那一大截是**点不动的死区**。所以这里把三件事分别钉死：
 *
 * 1. 合成宽度必须被命中区完整覆盖（[点在月份后缀内也算命中]）
 * 2. 标签行以外的点击必须**一律不命中**（[点在标签行之外一律不命中]）
 * 3. hitSlop 容差的两端边界必须落在「命中」一侧（[点在hitSlop边缘仍命中]）
 *
 * ## 坐标口径
 *
 * 全部用像素（density 无关），由 [TimelineDayLabelHit] 直接吃 px 值。
 * 测试里按 density = 2.75 折算原项目常量：
 * `hitSlop = 8dp × 2.75 = 22px`、`标签行高 = 40dp × 0.5 × 2.75 = 55px`。
 * 用真实密度而不是 1.0，是为了让「dp→px 换算漏做」这类错在断言里就露出来。
 */
class TimelineDayLabelHitTest {

    /** 本机 density（Pixel 级）、原项目常量折算成 px。 */
    private val density = 2.75f
    private val hitSlopPx = TimelineDayLabelHit.HIT_SLOP_DP * density  // 22px
    private val rulerHeightPx = 40f * density                          // 110px
    private val labelRowHeightPx = TimelineDayLabelHit.labelRowHeightPx(rulerHeightPx) // 55px

    /** 标签行垂直中点：所有「点在行内」的用例都用它，避免贴着边界。 */
    private val insideRowY = labelRowHeightPx / 2f

    /**
     * 造一个标签。
     *
     * @param leftPx 文字左缘
     * @param dayTextWidthPx 「X日」的宽度
     * @param monthWidthPx 「N月」后缀宽度；传 0 表示该天不是 1 日、没有后缀
     */
    private fun target(
        epochDay: Long,
        leftPx: Float,
        dayTextWidthPx: Float,
        monthWidthPx: Float = 0f,
    ): Target {
        // 合成宽度 = 「X日」+（1 日时）2dp 间距 +「N月」
        val gapPx = if (monthWidthPx > 0f) 2f * density else 0f
        return Target(
            epochDay = epochDay,
            leftPx = leftPx,
            fullWidthPx = dayTextWidthPx + gapPx + monthWidthPx,
        )
    }

    private fun resolve(x: Float, y: Float, targets: List<Target>): Long? =
        TimelineDayLabelHit.resolve(
            offsetX = x,
            offsetY = y,
            labelRowHeightPx = labelRowHeightPx,
            hitSlopPx = hitSlopPx,
            targets = targets,
        )

    // ═══ ① 点在日期文字内 ═══════════════════════════════════════════════════

    @Test
    @DisplayName("点在日期文字内 → 命中该日期")
    fun 点在日期文字内命中() {
        val t = target(epochDay = 20_000L, leftPx = 300f, dayTextWidthPx = 60f)
        // 文字正中间
        assertEquals(20_000L, resolve(x = 330f, y = insideRowY, targets = listOf(t)))
    }

    @Test
    @DisplayName("点在日期文字左右两端之内 → 命中")
    fun 点在日期文字两端之内命中() {
        val t = target(epochDay = 7L, leftPx = 100f, dayTextWidthPx = 60f)
        // 左缘 +1px、右缘 -1px（避开 hitSlop，单测文字本身覆盖范围）
        assertEquals(7L, resolve(x = 101f, y = insideRowY, targets = listOf(t)))
        assertEquals(7L, resolve(x = 159f, y = insideRowY, targets = listOf(t)))
    }

    // ═══ ② 点在「N月」后缀内（原项目第 93 轮的坑）═════════════════════════════

    @Test
    @DisplayName("点在「N月」后缀内 → 仍命中该日期（合成宽度，不是日期宽）")
    fun 点在月份后缀内也算命中() {
        // 1 日：文字「1日」60px + 间距 5.5px + 「11月」80px → 合成宽 145.5px
        val t = target(epochDay = 100L, leftPx = 200f, dayTextWidthPx = 60f, monthWidthPx = 80f)
        val dayTextRightEdge = 200f + 60f
        val fullRightEdge = 200f + t.fullWidthPx

        // 日期文字之后、「N月」仍在的范围：若实现退回用日文字宽，这三点会全部漏判
        assertEquals(100L, resolve(x = dayTextRightEdge + 1f, y = insideRowY, targets = listOf(t)))
        assertEquals(100L, resolve(x = dayTextRightEdge + 30f, y = insideRowY, targets = listOf(t)))
        assertEquals(100L, resolve(x = fullRightEdge - 1f, y = insideRowY, targets = listOf(t)))
    }

    @Test
    @DisplayName("合成宽度必须大于日期文字宽（守住「N月」不被漏算）")
    fun 合成宽度含月份后缀() {
        val onlyDay = target(epochDay = 1L, leftPx = 0f, dayTextWidthPx = 60f)
        val withMonth = target(epochDay = 1L, leftPx = 0f, dayTextWidthPx = 60f, monthWidthPx = 80f)
        assertTrue(
            withMonth.fullWidthPx > onlyDay.fullWidthPx,
            "有「N月」的标签合成宽度必须更大，否则命中区覆盖不到后缀",
        )
        // 差值 = 间距 + 月份宽
        assertEquals(2f * density + 80f, withMonth.fullWidthPx - onlyDay.fullWidthPx, 0.001f)
    }

    // ═══ ③ 点在两者之间的空隙 ═══════════════════════════════════════════════

    @Test
    @DisplayName("点在两个标签之间的空隙（超出 hitSlop）→ 不命中")
    fun 点在标签间空隙不命中() {
        // 标签 A: 100..160，标签 B: 400..460，中间空隙远超 2×hitSlop
        val a = target(epochDay = 1L, leftPx = 100f, dayTextWidthPx = 60f)
        val b = target(epochDay = 2L, leftPx = 400f, dayTextWidthPx = 60f)
        assertNull(resolve(x = 280f, y = insideRowY, targets = listOf(a, b)))
    }

    @Test
    @DisplayName("相邻标签 hitSlop 重叠时，偏左那天优先")
    fun 相邻标签容差重叠时偏左优先() {
        // A: 100..160，右缘 +22 = 182；B: 170..230，左缘 -22 = 148
        // x=170 同时落在两者容差内 → 按给出顺序取 A
        val a = target(epochDay = 10L, leftPx = 100f, dayTextWidthPx = 60f)
        val b = target(epochDay = 20L, leftPx = 170f, dayTextWidthPx = 60f)
        assertEquals(10L, resolve(x = 165f, y = insideRowY, targets = listOf(a, b)))
    }

    // ═══ ④ 点在 hitSlop 边缘 ════════════════════════════════════════════════

    @Test
    @DisplayName("点在 hitSlop 边缘 → 仍命中（闭区间）")
    fun 点在hitSlop边缘仍命中() {
        val t = target(epochDay = 99L, leftPx = 200f, dayTextWidthPx = 60f)

        // 左端：left - hitSlop，边界值算命中（原项目用 >=）
        assertEquals(99L, resolve(x = 200f - hitSlopPx, y = insideRowY, targets = listOf(t)))
        // 右端：left + fullWidth + hitSlop，边界值算命中（原项目用 <=）
        assertEquals(
            99L,
            resolve(x = 200f + t.fullWidthPx + hitSlopPx, y = insideRowY, targets = listOf(t)),
        )
    }

    @Test
    @DisplayName("越过 hitSlop 边缘一点点 → 不命中")
    fun 越过hitSlop边缘不命中() {
        val t = target(epochDay = 99L, leftPx = 200f, dayTextWidthPx = 60f)
        val epsilon = 0.5f
        assertNull(resolve(x = 200f - hitSlopPx - epsilon, y = insideRowY, targets = listOf(t)))
        assertNull(
            resolve(
                x = 200f + t.fullWidthPx + hitSlopPx + epsilon,
                y = insideRowY,
                targets = listOf(t),
            ),
        )
    }

    // ═══ ⑤ 点在标签行之外 ═══════════════════════════════════════════════════

    @Test
    @DisplayName("点在标签行之外（刻度线区）→ 一律不命中")
    fun 点在标签行之外一律不命中() {
        // x 正落在标签文字正中，只有 y 越界 —— 这样漏判只可能是「行判据没生效」
        val t = target(epochDay = 42L, leftPx = 300f, dayTextWidthPx = 60f)
        // 刻度尺下半部（标签行 55px 之下）
        assertNull(resolve(x = 330f, y = labelRowHeightPx + 1f, targets = listOf(t)))
        assertNull(resolve(x = 330f, y = rulerHeightPx, targets = listOf(t)))
        assertNull(resolve(x = 330f, y = 500f, targets = listOf(t)))
    }

    @Test
    @DisplayName("标签行下边界 y == labelRowHeightPx 算命中（原项目用 > 而非 >=）")
    fun 标签行下边界算命中() {
        val t = target(epochDay = 42L, leftPx = 300f, dayTextWidthPx = 60f)
        assertEquals(
            42L,
            resolve(x = 330f, y = labelRowHeightPx, targets = listOf(t)),
            "边界值必须算命中，改 >= 会让标签底缘那一像素变成死区",
        )
    }

    @Test
    @DisplayName("标签行为空 / 标签表为空 → 不命中，不抛异常")
    fun 空标签表不命中() {
        assertNull(resolve(x = 330f, y = insideRowY, targets = emptyList()))
    }

    // ═══ 常量本身（防止有人「顺手」改数）═════════════════════════════════════

    @Test
    @DisplayName("常量对齐原项目：hitSlop 8dp、标签行占刻度尺一半")
    fun 常量对齐原项目() {
        assertEquals(8f, TimelineDayLabelHit.HIT_SLOP_DP, 0.001f)
        assertEquals(0.5f, TimelineDayLabelHit.LABEL_ROW_FRACTION, 0.001f)
        // 新工程 Tokens.Dim.timelineRulerHeight = 40.dp → 标签行 20dp
        assertEquals(20f, TimelineDayLabelHit.labelRowHeightPx(40f), 0.001f)
    }

    // ═══ 绘制与命中共用同一个左缘算式 ═══════════════════════════════════════

    @Test
    @DisplayName("labelLeftPx 与绘制算式一致（天格左缘 + inset）")
    fun 左缘算式与绘制一致() {
        val dayWidth = 300.0
        val scroll = 150.0
        val inset = TimelineDayLabelHit.LABEL_INSET_DP * density
        // 第 2 天：天格左缘 = 2*300 - 150 = 450，文字左缘再 + inset
        assertEquals(
            450f + inset,
            TimelineDayLabelHit.labelLeftPx(
                dayIndex = 2,
                dayWidthPx = dayWidth,
                scrollPx = scroll,
                insetPx = inset,
            ),
            0.001f,
        )
    }

    @Test
    @DisplayName("天数序号为负（画布左侧越界的天）也算得对")
    fun 负天数序号也算得对() {
        val dayWidth = 300.0
        val scroll = 900.0
        // 第 −1 天：天格左缘 = −1×300 − 900 = −1200（已完全滑出左侧）
        assertEquals(
            -1200f,
            TimelineDayLabelHit.labelLeftPx(
                dayIndex = -1,
                dayWidthPx = dayWidth,
                scrollPx = scroll,
                insetPx = 0f,
            ),
            0.001f,
        )
    }
}
