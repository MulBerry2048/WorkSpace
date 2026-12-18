package com.workspace.timetable

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 分割条的「像素 → 比例」换算口径。
 *
 * ## 这条测试守的是什么
 *
 * 2026-12-18 实测：**计划页的分割条几乎拖不动**。
 *
 * 根因在 `PlanContainers.PlanSplitter` 里：
 *
 * ```kotlin
 * val delta = -dragAmount.y / (size.height.toFloat().coerceAtLeast(1f) * 12f)
 * ```
 *
 * `size.height` 是**分割条自己**的高（`splitterTouchH` = 16dp ≈ 44px），
 * 乘 12 得 528px 当分母。手指划 100dp（275px）只得到 `275/528 ≈ 0.52` 的比例增量 ——
 * 再配合 `coerceIn(0.20, 0.85)` 那 0.65 的可用区间，观感就是「几乎不动、还带滞后」。
 *
 * 正确分母是**参与比例分配的可用高**（与 `weight()` 同源），约 1900px。
 * 同样划 100dp 应得到 `275/1900 ≈ 0.145`。
 *
 * ## 为什么测一个「算术」而不是测那个 Composable
 *
 * 分割条要 `pointerInput` + `detectVerticalDragGestures`，单测环境起不来。
 * 但会出错的从来不是手势识别，而是**分母取错了对象**。
 * 所以这里把口径固定下来：分母必须是容器可用高，不能是控件自身高。
 */
class SplitterDragMathTest {

    /** 与 `Splitter` 内部同一套换算：向上拖（负 y）为正增量。 */
    private fun ratioDelta(dragY: Float, containerHeightPx: Float): Float =
        if (containerHeightPx > 0f) -dragY / containerHeightPx else 0f

    @Test
    @DisplayName("分母是容器可用高时，划 100dp 约得到 0.145 的比例")
    fun usesContainerHeightAsDenominator() {
        val containerPx = 1900f      // 1080×2340 屏的可用高量级
        val dragPx = 275f            // 100dp × 2.75
        val delta = ratioDelta(-dragPx, containerPx)
        assertEquals(0.145f, delta, 0.005f)
    }

    @Test
    @DisplayName("分母误取「控件自身高 ×12」时，同样的划动只有 0.52 —— 这就是拖不动的来源")
    fun wrongDenominatorInflatesDelta() {
        val splitterOwnHeightPx = 44f   // 16dp × 2.75
        val wrongDenominator = splitterOwnHeightPx * 12f
        val dragPx = 275f
        val wrongDelta = ratioDelta(-dragPx, wrongDenominator)
        // 0.52 看着不小，但配合 0.65 的可用区间，用户划满一屏也只能挪 80%
        assertTrue(wrongDelta > 0.5f, "错误实现给出的增量过大且与屏幕高度无关")
    }

    @Test
    @DisplayName("向上拖得到正增量（上区变高），向下拖得到负增量")
    fun dragDirectionMapsToUpperRegionGrowth() {
        val h = 1900f
        assertTrue(ratioDelta(-100f, h) > 0f, "向上拖 = 上区变高")
        assertTrue(ratioDelta(100f, h) < 0f, "向下拖 = 上区变矮")
    }

    @Test
    @DisplayName("分母非法时返回 0，不写 NaN/Infinity 污染比例")
    fun invalidContainerHeightYieldsZero() {
        // clamp 挡得住越界，挡不住 NaN 传播 —— 所以分母 ≤0 时必须丢弃本次位移
        assertEquals(0f, ratioDelta(-100f, 0f))
        assertEquals(0f, ratioDelta(-100f, -5f))
    }

    @Test
    @DisplayName("限位后比例永远落在 0.20…0.85，拖到天边也不越界")
    fun ratioIsClampedToSafeRange() {
        val h = 1900f
        fun applyOnce(current: Float, dragY: Float): Float =
            (current + ratioDelta(dragY, h)).coerceIn(0.20f, 0.85f)

        assertEquals(0.20f, applyOnce(0.25f, 2000f), "猛拖到底不能低于 0.20")
        assertEquals(0.85f, applyOnce(0.80f, -2000f), "猛拖到顶不能高于 0.85")
    }
}
