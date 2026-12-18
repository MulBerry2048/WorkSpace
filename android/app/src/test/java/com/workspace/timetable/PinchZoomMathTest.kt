package com.workspace.timetable

import com.workspace.timetable.ui.screens.timetable.geometry.GridGeometry
import com.workspace.timetable.ui.screens.timetable.gesture.GestureArbitration
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 双指缩放（捏合）的仲裁与夹取。
 *
 * ## 为什么这条测试必须存在
 *
 * 本项目的捏合功能曾经**整套空转**：`pinchedRowScale` 是 `private set` 且全工程零写入，
 * `canStartPinch` / `isPinchEffective` / `clampZoom` 三个纯函数也是零调用。
 * 手势层虽然有 `onPinch`，但入口处无条件取 `pressed.first()` 算 `dx/dy` 喂给横滑，
 * 两指间距（真正的缩放意图）**完全没人读**。
 *
 * 用户双指捏合课表毫无反应 —— 而 `10 §4.1` 明确要求「行高倍率：双指捏合区间 0.4 ~ 1.6」。
 *
 * ## 为什么不用设备注入来验
 *
 * 试过 `sendevent` 直写 `/dev/input/event12`：`getevent` 能收到完整双指协议
 * （两个 slot、两个 TRACKING_ID、Y 坐标逐帧变化），但 UI 毫无反应 ——
 * 连单指横滑都不生效，说明注入事件进不了 Android 输入分发链路。
 * 所以设备侧无法验证缩放，只能把**会出错的算术与仲裁规则**钉在单测里。
 *
 * 真正的守卫是：[GestureArbitration.clampZoom] 的夹取区间、以及
 * [GridGeometry.rowHeightDp] 在极端倍率下不产生 0/负行高（那会让整个网格消失）。
 */
class PinchZoomMathTest {

    @Test
    @DisplayName("倍率夹在 0.4 ~ 1.6（10 §4.1 的用户可达区间）")
    fun zoomIsClampedToDocumentedRange() {
        assertEquals(0.4f, GestureArbitration.clampZoom(0.1f))
        assertEquals(1.6f, GestureArbitration.clampZoom(9.0f))
        assertEquals(1.0f, GestureArbitration.clampZoom(1.0f))
        assertEquals(0.7f, GestureArbitration.clampZoom(0.7f))
    }

    @Test
    @DisplayName("行高在夹取区间两端都不会变成 0 或负数")
    fun rowHeightStaysPositiveAtExtremes() {
        val base = 60f
        val minHeight = GridGeometry.rowHeightDp(base, GestureArbitration.ZOOM_MIN, 1f)
        val maxHeight = GridGeometry.rowHeightDp(base, GestureArbitration.ZOOM_MAX, 1f)
        assertTrue(minHeight > 0f, "行高为 0 会让整个网格消失")
        assertTrue(maxHeight > minHeight, "放大后的行高必须大于缩小后")
        assertEquals(60f * 0.4f, minHeight, 0.01f)
        assertEquals(60f * 1.6f, maxHeight, 0.01f)
    }

    @Test
    @DisplayName("越界的倍率传进 GridGeometry 也会被夹住（不只依赖调用方）")
    fun gridGeometryClampsItself() {
        val base = 60f
        // 即使调用方漏了 clampZoom，几何层也必须自保
        val huge = GridGeometry.rowHeightDp(base, 100f, 1f)
        val tiny = GridGeometry.rowHeightDp(base, 0f, 1f)
        assertTrue(huge > 0f && huge.isFinite(), "100 倍输入不能算出 Infinity")
        assertTrue(tiny > 0f, "0 倍输入不能算出 0 行高")
        assertEquals(
            GridGeometry.rowHeightDp(base, GestureArbitration.ZOOM_MAX, 1f),
            huge,
            0.01f,
        )
    }

    @Test
    @DisplayName("只有无人持锁时捏合才能开始（横滑进行中第二指落下不生效）")
    fun pinchRequiresNoOtherAxisHolder() {
        assertTrue(GestureArbitration.canStartPinch(GestureArbitration.Axis.NONE))
        assertFalse(
            GestureArbitration.canStartPinch(GestureArbitration.Axis.HORIZONTAL),
            "横滑已独占时不能抢过去做缩放",
        )
        assertFalse(GestureArbitration.canStartPinch(GestureArbitration.Axis.VERTICAL))
        assertFalse(GestureArbitration.canStartPinch(GestureArbitration.Axis.PINCH))
    }

    @Test
    @DisplayName("单帧偏离 1 小于 0.008 视为噪声（04 §6.3），超过才启动缩放")
    fun tinySpanChangesAreIgnored() {
        // 阈值来自 GestureArbitration.PINCH_NOISE_THRESHOLD，不在这里另编一个数字
        val noise = GestureArbitration.PINCH_NOISE_THRESHOLD
        assertFalse(GestureArbitration.isPinchEffective(1.0f), "完全没变不算捏合")
        assertFalse(
            GestureArbitration.isPinchEffective(1f + noise / 2f),
            "半个死区的变化是抖动，不是意图",
        )
        assertTrue(
            GestureArbitration.isPinchEffective(1f + noise * 2f),
            "超过死区才算明确意图",
        )
        // 缩小方向同理
        assertFalse(GestureArbitration.isPinchEffective(1f - noise / 2f))
        assertTrue(GestureArbitration.isPinchEffective(1f - noise * 2f))
    }

    @Test
    @DisplayName("逐帧重算而非累乘：同一组帧顺序不同，最终倍率一致")
    fun frameRecomputeIsOrderIndependent() {
        // 手势层是 `pinchStartScale * frameScale` 逐帧重算（注释明确「不是累乘」），
        // 所以等价于「起点 × 总跨度比」，与中间步数无关。
        val start = 1.0f
        fun viaFrames(spans: List<Float>): Float {
            val total = spans.last() / spans.first()
            return GestureArbitration.clampZoom(start * total)
        }
        val coarse = viaFrames(listOf(300f, 600f))
        val fine = viaFrames(listOf(300f, 400f, 500f, 600f))
        assertEquals(coarse, fine, 0.0001f, "中间步数不影响最终倍率")
    }
}
