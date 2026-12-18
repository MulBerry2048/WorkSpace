package com.workspace.timetable

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 分割条拖动的**方向约定**。
 *
 * ## 用户定义（唯一权威）
 *
 * > 「向上拖动应该是挤压上部的空间」
 *
 * 即：**手指往上走 → 上面那块变小 → 下面那块变大**。
 * 分割条像一根真实的横杆被手指带着走，杆上方空间被挤掉。
 *
 * ## 两个独立约定（我在这里混淆过）
 *
 * | 约定 | 含义 | 来源 |
 * |---|---|---|
 * | A. 分割条跟手 | 手指往上，杆往上移 | 物理直觉，必然成立 |
 * | B. 哪侧空间变大 | 杆**上方**变小、下方变大 | **只能问用户** |
 *
 * A 成立**推不出** B。我上一轮就是因为「量到杆向上移了」就认定方向正确，
 * 结果把 B 判断反了。用户这次把 B 说清了。
 *
 * ## 符号链（实测）
 *
 * ```
 * 向上拖 → dragAmount = −5.0（屏幕坐标增量）
 *        → delta = dragAmount / containerHeightPx = 负
 *        → 上区比例 + delta = 变小   ✓ 符合用户定义
 * ```
 *
 * 所以 `Splitter` 里**不取负**。
 */
class SplitterDirectionTest {

    /**
     * 复刻 `Splitter` 传给 `onDrag` 的换算：**直接相除，不取负**。
     */
    private fun deltaSentDownstream(dragAmountPx: Float, containerHeightPx: Float): Float =
        dragAmountPx / containerHeightPx

    /** 复刻计划页的消费方式：`splitRatio + delta`，`splitRatio` 是上区 weight。 */
    private fun splitRatioAfter(
        ratio: Float,
        dragAmountPx: Float,
        containerHeightPx: Float,
    ): Float = (ratio + deltaSentDownstream(dragAmountPx, containerHeightPx)).coerceIn(0.20f, 0.85f)

    /** 真机实测的可用高（计划页分栏态，可滚区 1791px）。 */
    private val height = 1791f

    // ── 用户定义的直接翻译 ──────────────────────────────────────────────

    @Test
    @DisplayName("向上拖 → 挤压上区 → 上区比例变小（用户原话的直接断言）")
    fun dragUpSqueezesTopSection() {
        val before = 0.55f
        val after = splitRatioAfter(before, dragAmountPx = -200f, containerHeightPx = height)
        assertTrue(after < before, "向上拖必须压缩上区（实测 $before → $after）")
    }

    @Test
    @DisplayName("向下拖 → 扩张上区 → 上区比例变大")
    fun dragDownExpandsTopSection() {
        val before = 0.55f
        val after = splitRatioAfter(before, dragAmountPx = 200f, containerHeightPx = height)
        assertTrue(after > before, "向下拖必须扩张上区（实测 $before → $after）")
    }

    @Test
    @DisplayName("符号链：dragAmount 的符号被原样传给下游（不翻转）")
    fun signIsPassedThroughUnchanged() {
        // 向下拖 = dragAmount 为正 → delta 为正 → 上区变大
        assertEquals(1f, deltaSentDownstream(1000f, 1000f), 1e-6f, "向下为正应保持为正")
        // 向上拖 = dragAmount 为负 → delta 为负 → 上区变小（挤压）
        assertEquals(-1f, deltaSentDownstream(-1000f, 1000f), 1e-6f, "向上为负应保持为负")
    }

    // ── 跟手与对称 ──────────────────────────────────────────────────────

    @Test
    @DisplayName("1:1 跟手：拖过的比例 = 位移 / 可用高，不乘阻尼")
    fun followsFingerOneToOne() {
        val delta = deltaSentDownstream(179.1f, height)
        assertEquals(0.1f, delta, 1e-4f, "必须是 1:1，不得乘任何阻尼系数（11 §3.1）")
    }

    @Test
    @DisplayName("方向对称：向上拖 N 与向下拖 N 的增量大小相等、符号相反")
    fun directionIsSymmetric() {
        val up = splitRatioAfter(0.55f, -200f, height) - 0.55f
        val down = splitRatioAfter(0.55f, 200f, height) - 0.55f
        assertEquals(up, -down, 1e-6f, "两方向增量必须互为相反数")
    }

    @Test
    @DisplayName("待办 B 条：下方是时间轴，向上拖挤压上方卡片 → 时间轴变大")
    fun todoSplitterBGrowsTimelineWhenDraggingUp() {
        // B 条上方是「当前卡」，下方是时间轴。
        // 向上拖 = 挤压上方 = 时间轴变大。timelineRatio 是时间轴占比。
        val timelineBefore = 0.35f
        fun timelineAfter(dragAmount: Float) =
            (timelineBefore - deltaSentDownstream(dragAmount, height)).coerceIn(0f, 1f)

        assertTrue(
            timelineAfter(-200f) > timelineBefore,
            "向上拖 → 挤压上方卡片 → 时间轴变大",
        )
        assertTrue(
            timelineAfter(200f) < timelineBefore,
            "向下拖 → 挤压时间轴 → 时间轴变小",
        )
    }

    @Test
    @DisplayName("容器高为 0 时调用点必须守卫（否则除零得 Infinity）")
    fun zeroHeightMustBeGuardedByCaller() {
        // Splitter 内部写的是 `if (containerHeightPx > 0f)`，故除零不会发生。
        // 这里钉住「万一算了会是什么」——提醒后来者不许删那个守卫。
        assertTrue(deltaSentDownstream(100f, 0f).isInfinite(), "除零会得 Infinity，故守卫不可删")
    }
}

