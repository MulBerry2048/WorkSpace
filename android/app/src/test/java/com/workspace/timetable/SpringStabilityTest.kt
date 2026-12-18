package com.workspace.timetable

import com.workspace.timetable.ui.screens.timetable.gesture.WeekPagerMath
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import kotlin.math.abs

/**
 * 回弹弹簧的数值稳定性。
 *
 * ## 守的是用户报的「在最后一周继续拖动会出现交互错误」
 *
 * ### 现象
 *
 * 到末周（第 19 周）后继续往「更晚」方向拖，松手瞬间**整屏课程与表头全部消失**，
 * 只剩空白网格，月份角格跳到毫无意义的「4 月」。
 *
 * ### 根因（实测日志）
 *
 * `translationPx` 的实际值序列：
 * ```
 * 8222 → -11581 → 16314 → 0
 * ```
 * 一周只有 970.75px，这相当于跑出 8~16 屏。渲染层只画 `weekDelta ∈ {-2..+2}` 五条带，
 * 位移一超出这个范围，五条带全部被平移出视口 → 整屏空白。
 *
 * 数学原因：半隐式欧拉积分 `x'' = -ω²x - 2ζωx'` 的稳定条件是 `ω·dt < 2`。
 * 本项目 `ω ≈ 21`，而旧代码的 `dt` 上限是 `FRAME_DT_MAX_MS = 48ms`：
 * `ω·dt = 1.008` —— 贴着临界值，配合欠阻尼 0.9 自身的超调，
 * 在掉帧/首帧大 dt 时会逐帧累积放大，几帧内冲出十几屏。
 *
 * 修法是两道防线：步长收到 16ms（`ω·dt = 0.336`）+ 位移硬夹到越界上限。
 *
 * ## 为什么这条测试用「模拟积分」而不是调 `CourseTableState`
 *
 * `stepSpringFrame` 要 `pagePx(densityForGeometry)`，那依赖 Compose 的 density。
 * 但会出错的不是状态类，而是**积分公式与步长选择**。所以这里把同一套公式复刻出来，
 * 断言它在各种 dt 下都不发散，并且终点收敛到 0。
 */
class SpringStabilityTest {

    /** 与 `CourseTableState` 里同名常量一致。 */
    private val omega = 21f
    private val zeta = WeekPagerMath.SPRING_DAMPING
    private val pagePx = 970.75f

    /** 收步长后的上限（与 `SPRING_DT_MAX_MS` 一致）。 */
    private val fixedDtMaxMs = 16f

    /**
     * 复刻 `stepSpringFrame` 的积分 + 两道防线。
     *
     * @param dtMsList 每帧的 dt（用来模拟掉帧、首帧大 dt）
     * @return 每帧之后的位移序列
     */
    private fun simulate(
        startPx: Float,
        dtMsList: List<Float>,
        clampToOverscroll: Boolean,
    ): List<Float> {
        var x = startPx
        var v = 0f
        val out = ArrayList<Float>(dtMsList.size)
        for (rawDt in dtMsList) {
            val dt = rawDt.coerceIn(WeekPagerMath.FRAME_DT_MIN_MS, fixedDtMaxMs)
            val dtS = dt / 1000f
            val accel = -omega * omega * x - 2f * zeta * omega * v
            v += accel * dtS
            var next = x + v * dtS
            if (clampToOverscroll) {
                // 末周：只压下界 −0.15 屏（与 clampDragTranslation 同口径）
                val limit = pagePx * WeekPagerMath.OVERSCROLL_SCREEN_RATIO
                val clamped = next.coerceAtLeast(-limit)
                if (clamped != next) v = 0f
                next = clamped
            }
            x = next
            out += x
            if (abs(x) < 1f && abs(v) < 20f) break
        }
        return out
    }

    @Test
    @DisplayName("60fps 正常帧率下回弹单调收敛，不越过 0 太远")
    fun convergesAtNormalFrameRate() {
        val frames = List(40) { 16.7f }
        val seq = simulate(startPx = -145.6f, dtMsList = frames, clampToOverscroll = true)
        assertTrue(seq.isNotEmpty())
        val overshoot = seq.maxOf { abs(it) }
        assertTrue(
            overshoot <= pagePx * WeekPagerMath.OVERSCROLL_SCREEN_RATIO + 1f,
            "超调不得超过越界上限（实测 $overshoot）",
        )
        assertTrue(abs(seq.last()) < 2f, "最终收敛到 0 附近（实测 ${seq.last()}）")
    }

    @Test
    @DisplayName("掉帧（48ms 一帧）时位移不许冲出越界上限")
    fun staysBoundedUnderDroppedFrames() {
        // 掉帧到 48ms 是旧实现发散的真实触发条件
        val frames = List(30) { 48f }
        val seq = simulate(startPx = -145.6f, dtMsList = frames, clampToOverscroll = true)
        val limit = pagePx * WeekPagerMath.OVERSCROLL_SCREEN_RATIO
        val worst = seq.maxOf { abs(it) }
        assertTrue(
            worst <= limit + 1f,
            "掉帧时位移最坏只能到越界上限 $limit，实测 $worst（旧实现会到 16314）",
        )
    }

    @Test
    @DisplayName("首帧 dt 极大（如 500ms 冷启）也不发散")
    fun survivesHugeFirstFrameDt() {
        val frames = listOf(500f) + List(20) { 16f }
        val seq = simulate(startPx = -145.6f, dtMsList = frames, clampToOverscroll = true)
        val limit = pagePx * WeekPagerMath.OVERSCROLL_SCREEN_RATIO
        assertTrue(seq.maxOf { abs(it) } <= limit + 1f, "首帧大 dt 被步长上限截断后仍受夹取保护")
    }

    @Test
    @DisplayName("位移必须始终落在渲染层能覆盖的范围内（±2 周）")
    fun translationStaysWithinRenderableBands() {
        // 这是「整屏空白」的直接判据：渲染层只画 weekDelta ∈ {-2..+2}
        val frames = List(40) { 48f }
        val seq = simulate(startPx = -145.6f, dtMsList = frames, clampToOverscroll = true)
        val twoWeeks = pagePx * 2f
        assertTrue(
            seq.all { abs(it) < twoWeeks },
            "位移必须远小于两周宽（$twoWeeks），否则五条渲染带全部移出视口",
        )
    }

    @Test
    @DisplayName("ω·dt 在收紧后的步长下远离稳定边界 2")
    fun stepSizeKeepsIntegrationStable() {
        val omegaDt = omega * (fixedDtMaxMs / 1000f)
        assertTrue(omegaDt < 1f, "ω·dt = $omegaDt，应显著小于稳定边界 2")
        // 对照：旧的 48ms 上限贴着临界值
        val oldOmegaDt = omega * (WeekPagerMath.FRAME_DT_MAX_MS / 1000f)
        assertTrue(oldOmegaDt > 1f, "旧上限 ω·dt = $oldOmegaDt 已越过 1，是发散的温床")
    }

    @Test
    @DisplayName("阻尼比取自 11 §5.4 的 0.9（欠阻尼但接近临界）")
    fun dampingRatioMatchesSpec() {
        assertEquals(0.9f, zeta, 0.0001f)
    }
}
