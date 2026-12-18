package com.workspace.timetable

import com.workspace.timetable.ui.screens.timetable.logic.HeaderSlotMath
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 「回到本周」按钮的显隐判据：**系统本周占视口的比例 < 50%** 时显示。
 *
 * ## 这条测试守的是用户的一句原话
 *
 * > 「假设说本周是 15 周，那么在显示 14 周半格的时候，就要出现回到本周按钮，
 * > 在开始显示 16 周半格的时候就要出现回到本周按钮，也就是在 15 周占比
 * > 小于 50% 的时候，就要出现回到本周按钮。」
 *
 * ### 旧判据为什么被推翻
 *
 * 旧实现是「本周与视口有**任何** 1px 交集就算可见 → 按钮 alpha 归 0（完全隐藏）」。
 * 于是拖到「14 周半格」时第 15 周还占着半屏 → 判定可见 → 按钮消失。
 * 用户报的「14 周和 15 周两周都没显示回到本周」就是它。
 *
 * 语义反了：用户正在看 14 周（占 50% 以上）时，恰恰最需要「回本周」的入口。
 *
 * ### 为什么 50% 这个数字特别重要
 *
 * 它必须与 [WeekPagerMath.roundHalfTowardZero]（半屏归当前周、不翻周）用**同一条线**。
 * 否则会出现「标题已经写第 14 周、按钮却还没出现」的自相矛盾中间态。
 */
class BackToWeekVisibilityTest {

    /** 测试用几何：节次轴宽任意，一周宽 1000px。 */
    private val axisPx = 100f
    private val weekPx = 1000f

    private fun coverage(
        systemWeek: Int,
        baseWeek: Int,
        translationPx: Float,
    ): Float = HeaderSlotMath.systemWeekCoverage(
        systemWeek = systemWeek,
        baseWeek = baseWeek,
        weekPx = weekPx,
        translationPx = translationPx,
        axisPx = axisPx,
    )

    // ── 几何境界 ────────────────────────────────────────────────────────

    @Test
    @DisplayName("正对齐本周时覆盖率 = 1（整屏都是本周）")
    fun alignedOnSystemWeekCoversWholeViewport() {
        assertEquals(1f, coverage(systemWeek = 15, baseWeek = 15, translationPx = 0f), 0.0001f)
    }

    @Test
    @DisplayName("横滑半屏时覆盖率 = 0.5（本周还剩一半在视口里）")
    fun halfScrolledCoversHalf() {
        // 向左滑半屏 → 本周左移半屏，还剩右半屏在视口
        assertEquals(0.5f, coverage(systemWeek = 15, baseWeek = 15, translationPx = -500f), 0.0001f)
        assertEquals(0.5f, coverage(systemWeek = 15, baseWeek = 15, translationPx = 500f), 0.0001f)
    }

    @Test
    @DisplayName("本周完全滑出视口时覆盖率 = 0")
    fun fullyScrolledAwayCoversNothing() {
        assertEquals(0f, coverage(systemWeek = 15, baseWeek = 15, translationPx = -1000f), 0.0001f)
        assertEquals(0f, coverage(systemWeek = 15, baseWeek = 15, translationPx = 1000f), 0.0001f)
    }

    @Test
    @DisplayName("斜率是线性的：滑过 1/4 屏 → 覆盖率 0.75")
    fun coverageIsLinearInTranslation() {
        assertEquals(0.75f, coverage(15, 15, -250f), 0.0001f)
        assertEquals(0.25f, coverage(15, 15, -750f), 0.0001f)
    }

    // ── 用户明确点名的两个场景 ────────────────────────────────────────────

    @Test
    @DisplayName("「显示 14 周半格」→ 第 15 周只占一半 → 按钮必须出现")
    fun at14HalfWeekButtonAppears() {
        // 基准周 15、向左滑半屏：本周（15）还占右半屏 = 50%
        // 用户要的是「占比小于 50% 就出现」，恰好 50% 按「占多数」处理（不出现），
        // 稍微再滑一点点就该出现：
        val justPastHalf = coverage(systemWeek = 15, baseWeek = 15, translationPx = -520f)
        assertTrue(justPastHalf < 0.5f, "滑过一半后本周占比不足 50%")
        assertTrue(
            HeaderSlotMath.backButtonVisibleOnCoverage(justPastHalf),
            "此时按钮应**直接出现**（不是淡入）",
        )
    }

    @Test
    @DisplayName("「开始显示 16 周半格」→ 本周占比已低于一半 → 按钮出现")
    fun at16HalfWeekButtonAppears() {
        val coverageValue = coverage(systemWeek = 15, baseWeek = 15, translationPx = 520f)
        assertTrue(coverageValue < 0.5f)
        assertTrue(HeaderSlotMath.backButtonVisibleOnCoverage(coverageValue))
    }

    @Test
    @DisplayName("本周占多数时按钮不可见（终态二值：要么有要么没有）")
    fun buttonInvisibleWhenSystemWeekDominant() {
        // 用户对终态的要求：「不是减淡，我要直接消失」——
        // 即不能出现「0.45 的半透明蓝盘」这种既非有也非无的含糊态。
        assertFalse(
            HeaderSlotMath.backButtonVisibleOnCoverage(1f),
            "本周占满时按钮必须不可见",
        )
        assertFalse(HeaderSlotMath.backButtonVisibleOnCoverage(0.9f))
        assertFalse(HeaderSlotMath.backButtonVisibleOnCoverage(0.5f))
        assertTrue(HeaderSlotMath.backButtonVisibleOnCoverage(0.4999f))
    }

    @Test
    @DisplayName("淡化的是**过程**不是**终态**：可见性仍是布尔，过渡交给 animateFloatAsState")
    fun visibilityStaysBinaryWhileTransitionIsAnimated() {
        // 用户第 3 轮要求「出现和消失的过程能淡入淡出」，与第 2 轮
        // 「不是减淡，要直接消失」并不矛盾：
        // - 第 2 轮否掉的是**终态含糊**（0.45 的可见蓝盘）；
        // - 第 3 轮要的是**过程补间**（0↔1 之间要有过渡帧）。
        //
        // 所以 `backButtonVisibleOnCoverage` 必须保持二值 —— 补间在渲染层做
        // （`WeekHeaderModule` 里 `targetValue = if (visible) 1f else 0f`）。
        // 若这个函数将来返回 Float 中间值，就会退回到被否掉的第 2 轮语义。
        val samples = listOf(0f, 0.1f, 0.49f, 0.5f, 0.7f, 1f)
        val results = samples.map { HeaderSlotMath.backButtonVisibleOnCoverage(it) }
        // 只允许两种取值（true/false），不存在第三态
        assertEquals(2, results.toSet().size, "可见性结果只能有两种取值")
        assertTrue(results.all { it == true || it == false })
    }

    @Test
    @DisplayName("50% 是分界线本身：≥0.5 消失，<0.5 出现")
    fun boundaryAtExactlyFiftyPercent() {
        assertTrue(HeaderSlotMath.backButtonVisibleOnCoverage(0.4999f), "不足一半 → 出现")
        assertFalse(
            HeaderSlotMath.backButtonVisibleOnCoverage(0.5f),
            "恰好一半按「占多数」处理，与 roundHalfTowardZero 同一条线",
        )
        assertFalse(HeaderSlotMath.backButtonVisibleOnCoverage(0.5001f))
    }

    @Test
    @DisplayName("旧的 alpha 函数保留但不再是渲染依据（记录 0.45 这个历史决策）")
    fun legacyAlphaStillDocumentsDimmingChoice() {
        // 渲染层已改用 backButtonVisibleOnCoverage；这个函数只为兼容/记录
        assertEquals(1f, HeaderSlotMath.backButtonTargetAlpha(0.3f))
        assertEquals(
            HeaderSlotMath.BACK_ALPHA_WHILE_SYSTEM_WEEK_DOMINANT,
            HeaderSlotMath.backButtonTargetAlpha(0.8f),
        )
    }

    // ── 数值健壮性 ──────────────────────────────────────────────────────

    @Test
    @DisplayName("覆盖率恒在 0..1，不因荒谬位移越界")
    fun coverageIsClampedToUnitRange() {
        val extremeLeft = coverage(15, 15, -99_999f)
        val extremeRight = coverage(15, 15, 99_999f)
        assertTrue(extremeLeft in 0f..1f, "极大负位移不能算出负覆盖率")
        assertTrue(extremeRight in 0f..1f)
        assertEquals(0f, extremeLeft, 0.0001f)
        assertEquals(0f, extremeRight, 0.0001f)
    }

    @Test
    @DisplayName("非法几何（weekPx=0 / NaN 位移）返回 0，不产生 NaN")
    fun invalidGeometryYieldsZero() {
        assertEquals(
            0f,
            HeaderSlotMath.systemWeekCoverage(15, 15, weekPx = 0f, translationPx = 0f, axisPx = axisPx),
        )
        assertEquals(
            0f,
            HeaderSlotMath.systemWeekCoverage(15, 15, weekPx = Float.NaN, translationPx = 0f, axisPx = axisPx),
        )
        assertEquals(
            0f,
            HeaderSlotMath.systemWeekCoverage(15, 15, weekPx, translationPx = Float.NaN, axisPx = axisPx),
        )
    }

    @Test
    @DisplayName("systemWeekVisible 的语义仍是「有任何交集」（老调用点不受影响）")
    fun legacyVisibilityStillMeansAnyOverlap() {
        // 只看 1px 露出：应算可见，但覆盖率接近 0 → 按钮全亮
        assertTrue(
            HeaderSlotMath.systemWeekVisible(15, 15, weekPx, translationPx = -999f, axisPx = axisPx),
        )
        assertLessThan(coverage(15, 15, -999f), 0.01f)
        // 完全移出：不可见
        assertFalse(
            HeaderSlotMath.systemWeekVisible(15, 15, weekPx, translationPx = -1000f, axisPx = axisPx),
        )
    }

    private fun assertLessThan(actual: Float, bound: Float) {
        assertTrue(actual < bound, "期望 $actual < $bound")
    }
}
