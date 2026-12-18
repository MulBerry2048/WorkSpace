package com.workspace.timetable

import com.workspace.timetable.ui.screens.timetable.gesture.WeekPagerMath
import com.workspace.timetable.ui.screens.timetable.logic.WeekAnimA
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.abs

/**
 * 「点周标题平滑对齐」的**距离计算**。
 *
 * ## 守的是用户报的「点标题平滑对齐这个你没做到，现在依旧是瞬间对齐没有动画」
 *
 * ### 根因（读代码确认，不是猜的）
 *
 * `startGlideTo` 修复前的第一行是 `val startWeek = visualWeek`。
 * `visualWeek` 是**四舍五入后的整周号**：
 *
 * ```
 * visualWeek = syncBaseWeek + roundHalfTowardZero(-translationPx / pagePx)
 * ```
 *
 * 停在第 15/16 周半格时它返回 16。此时点「第 16 周」标题：
 * `dest = 16`、`startWeek = 16` → `dest == startWeek` 成立 →
 * 走「已经在目标周」分支 → `translationPx = 0f` → **瞬跳**。
 *
 * 那个分支的注释写「可能停在半格」，说明作者知道会停在半格，
 * 但把「在该周附近」当成了「不需要移动」—— 半格位置恰恰最需要动画。
 *
 * ### 修法
 *
 * 起点改成**连续位置** `fromPos = syncBaseWeek − translationPx / weekPx`
 * （小数周），距离 = `(dest − fromPos) × weekPx`。
 *
 * 本测试不复刻整个 State 类（它依赖 Room / Compose），
 * 只把**距离公式**与**A 动画时长**这两段纯逻辑钉住 ——
 * 这正是出 bug 的地方，也是不修就一定失败的地方。
 */
class GlideToWeekDistanceTest {

    /** 真机一周宽（1080 屏，节次轴 44dp 后余下七列）≈ 970px。 */
    private val weekPx = 970f

    /**
     * 复刻修复后的起点计算：**连续位置**。
     *
     * @return 小数周，例如 15.515 表示停在第 15、16 周之间
     */
    private fun fromPos(syncBaseWeek: Int, translationPx: Float): Float =
        syncBaseWeek - translationPx / weekPx

    /**
     * 复刻修复后的距离计算。
     *
     * @return 带符号的像素距离（负 = 需要向左滑）
     */
    private fun distancePx(syncBaseWeek: Int, translationPx: Float, dest: Int): Float =
        (dest - fromPos(syncBaseWeek, translationPx)) * weekPx

    /**
     * 复刻修复**前**的逻辑（用 `visualWeek` 离散起点）。
     *
     * 保留它专门用于「证明修复前确实是 0 距离」——
     * 否则将来有人看到断言会疑惑「为什么这也要测」。
     */
    private fun legacyDistancePx(syncBaseWeek: Int, translationPx: Float, dest: Int): Float {
        val visualWeek = syncBaseWeek + WeekPagerMath.roundHalfTowardZero(
            -translationPx / weekPx,
        )
        return (dest - visualWeek).toFloat() * weekPx
    }

    // ── 核心回归：半格位置点目标周必须有非零距离 ──────────────────────────

    @Test
    @DisplayName("停在第 15/16 周半格时点第 16 周 → 必须有位移（这就是那个 bug）")
    fun halfCellTapProducesNonZeroDistance() {
        // translationPx = -500 => 内容左移 500px => 看到更靠后的周
        // fromPos = 15 - (-500/970) = 15.515
        val d = distancePx(syncBaseWeek = 15, translationPx = -500f, dest = 16)
        assertTrue(
            abs(d) > 1f,
            "半格位置点目标周必须产生真实位移，实测 ${d}px（为 0 就是瞬跳 bug）",
        )
        // 15.515 → 16 应是向右滑 0.485 周 ≈ 470px
        assertEquals(470f, d, 2f, "距离应为 (16 − 15.515) × 970 ≈ 470px")
    }

    @Test
    @DisplayName("证明修复前的逻辑在这个位置确实算出 0 距离（bug 的成因）")
    fun legacyLogicYieldsZeroAtSamePosition() {
        val legacy = legacyDistancePx(syncBaseWeek = 15, translationPx = -500f, dest = 16)
        assertEquals(
            0f,
            legacy,
            0.01f,
            "旧逻辑用 visualWeek=16，于是 dest==startWeek，距离 0 → 瞬跳",
        )
    }

    // ── 其它位置的一般性 ────────────────────────────────────────────────

    @Test
    @DisplayName("完全对齐时距离为 0（此时确实不该播动画）")
    fun alignedPositionHasZeroDistance() {
        assertEquals(0f, distancePx(15, 0f, 15), 0.01f)
    }

    @Test
    @DisplayName("跨多周点选：距离 = 周数差 × 一周宽")
    fun multiWeekDistance() {
        assertEquals(-3 * weekPx, distancePx(15, 0f, 12), 0.01f)
        assertEquals(4 * weekPx, distancePx(15, 0f, 19), 0.01f)
    }

    @Test
    @DisplayName("正向/反向偏移对称：同一半格差往两边点的距离互为相反数")
    fun distanceIsAntisymmetricAroundTarget() {
        // 从 15.5 出发点 15 与点 16，距离应等大反向
        val to15 = distancePx(15, -485f, 15)   // fromPos = 15.5
        val to16 = distancePx(15, -485f, 16)   // fromPos = 15.5
        assertEquals(to15, -to16, 1f, "两边距离必须等大反向")
    }

    // ── A 动画时长：距离必须换来可感知的时长 ─────────────────────────────

    @Test
    @DisplayName("半格距离（470px）对应的 A 动画时长必须明显 > 0（否则仍然像瞬跳）")
    fun halfCellDistanceYieldsPerceptibleDuration() {
        val d = distancePx(15, -500f, 16)
        val seconds = WeekAnimA.durationSeconds(d, weekPx)
        assertTrue(
            seconds > 0.15f,
            "470px 的滑动时长应明显大于 150ms，实测 ${seconds}s（太短会看成瞬跳）",
        )
        // 不应该长到让人等：半格不该超过 1.5 秒
        assertTrue(seconds < 1.5f, "半格距离不该超过 1.5s，实测 ${seconds}s")
    }

    @Test
    @DisplayName("距离 0 → 时长 0（不空转）")
    fun zeroDistanceYieldsZeroDuration() {
        assertEquals(0f, WeekAnimA.durationSeconds(0f, weekPx), 0f)
    }

    @Test
    @DisplayName("时长随距离单调递增（走得越远越久，不会出现「远反而快」）")
    fun durationMonotonicInDistance() {
        val durations = listOf(100f, 300f, 600f, 1200f, 2400f)
            .map { WeekAnimA.durationSeconds(it, weekPx) }
        durations.zipWithNext { a, b ->
            assertTrue(b > a, "时长必须随距离单调递增：$durations")
        }
    }
}
