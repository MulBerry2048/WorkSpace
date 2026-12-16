package com.workspace.timetable.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 浮层进出场动画（D40）。
 *
 * ## 为什么单独一个文件，而不是改各个 `SecBottomSheet` / `SecDialog`
 *
 * `ui/common/Overlays.kt` 与 `CourseUiKit.kt` 都有其他代理在改，直接动那两个文件会
 * 撞车。这里只放**新增的**、可被任意浮层调用的进出场原语，各浮层自己 opt-in。
 *
 * ## 为什么不做「通用 ModalOverlay 宿主」
 *
 * 审计报告 §六 #1 建议「建一个带 `Animatable` 的通用宿主，把 6 处自绘遮罩收口过去」。
 * 本期**没有**这么做，理由三条（写下来是为了让后来的裁决有依据）：
 *
 * 1. **6 处宿主的生命周期不同**：`SecBottomSheet` / `SecDialog` / `PlanSheet` 挂在
 *    `Dialog` 上（窗口由系统管，组合被移除 = 窗口立即消失，没有「播完再摘」的余地）；
 *    而课程详情 / 待办四类浮层是**自绘 `Box`**（组合在页面里，可以「先播退场再摘」）。
 *    统一宿主必须二选一，会把 `Dialog` 那三处降级成「退场播不完」。
 * 2. **`AnimatedVisibility` 就够了**：原项目 `WkAnchoredDropdown` 用的是
 *    `MutableTransitionState`（`PickerComponents.kt:760`），注释专门写了
 *    「用裸 `if (expanded)` 一定会退场丢失」这个坑。`AnimatedVisibility` 内部就是它，
 *    不需要再包一层 `Animatable`。
 * 3. **风险面**：宿主方案要改 6+ 文件、动 `Dialog` 的挂载方式，
 *    而本任务与另外两个代理并行——大面积改公共壳的冲突代价远大于收益。
 *
 * 所以走「逐处 `AnimatedVisibility` + 共用时长/曲线常量」：
 * 改动分散但每处独立可回退，且与 `Dialog` 和自绘 `Box` 两种挂载方式都兼容。
 *
 * ## 两条硬性约束（原项目实测结论）
 *
 * - **遮罩与面板必须读同一个 progress**：否则出现「遮罩已全黑、面板还在半路」。
 *   本文件的 `AnimatedVisibility` 把两者包在**同一个**可见性里，天然同源。
 * - **退场必须播完再摘**：`AnimatedVisibility` 的 `visible=false` 会让它自己
 *   播完退场再移除内容，不需要调用方延迟卸载。
 */

/**
 * 浮层进出场时长（与 `Tokens.Motion` 同值，抽成常量便于浮层统一引用）。
 *
 * 原项目：底部弹层 **240ms**（`WkBottomSheet`）、对话框 **160ms**（`WkDialog`）。
 * 退场 = 入场**倒放**（同一时长）。
 */
object OverlayMotion {
    /** 底部弹层 / 抽屉：240ms（`--duration-base`）。 */
    const val SHEET_MS: Int = 240

    /** 居中对话框 / 浮层：160ms（`--duration-fast`）。 */
    const val DIALOG_MS: Int = 160

    /** 对话框缩放起点（原项目 `WkDialog`：`scale 0.94 → 1`）。 */
    const val DIALOG_SCALE_FROM: Float = 0.94f

    /** 底部弹层上滑的参考高度（dp）：从屏外整块滑入，低估只会「滑到一半才开始播」。 */
    const val SHEET_SLIDE_DP: Int = 240
}

/**
 * 底部弹层容器：**遮罩淡入 + 面板从屏外上滑**，退场严格倒放（240ms 进 / 160ms 出）。
 *
 * 用法（自绘浮层，组合在页面里）：
 * ```
 * BottomSheetOverlay(visible = shown, onScrimClick = { shown = false }) {
 *     // 面板内容（贴底、全宽）
 * }
 * ```
 *
 * @param visible 目标可见性；置 false 后播完退场才真正移除（由 `AnimatedVisibility` 负责）
 * @param onScrimClick 点遮罩关闭
 * @param content 面板内容（贴底、全宽）
 */
@Composable
fun BottomSheetOverlay(
    visible: Boolean,
    onScrimClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val slideFromPx = with(density) { OverlayMotion.SHEET_SLIDE_DP.dp.toPx() }.toInt()
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(
            animationSpec = tween(OverlayMotion.SHEET_MS),
            initialOffsetY = { slideFromPx },
        ) + fadeIn(tween(OverlayMotion.SHEET_MS)),
        exit = slideOutVertically(
            animationSpec = tween(OverlayMotion.DIALOG_MS),
            targetOffsetY = { slideFromPx },
        ) + fadeOut(tween(OverlayMotion.DIALOG_MS)),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            // 遮罩：整块点击关闭（原项目同一行为）
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Tokens.Color.bgScrim)
                    .clickable(onClick = onScrimClick),
            )
            content()
        }
    }
}

/**
 * 居中对话框容器：**遮罩淡入 + 卡片 `scale 0.94 → 1` 同长同曲线**，退场倒放。
 *
 * 原项目 `WkDialog`（`OverlayComponents.kt:487-500`）：
 * `scale 0.94 → 1` 160ms + 同长同曲线 `alpha` 淡入。
 *
 * 注意：本容器把**缩放挂在内容外层**，所以 `content` 里不要再自己写尺寸相关动画。
 */
@Composable
fun DialogOverlay(
    visible: Boolean,
    onScrimClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(OverlayMotion.DIALOG_MS)),
        exit = fadeOut(tween(OverlayMotion.DIALOG_MS)),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Tokens.Color.bgScrim)
                    .clickable(onClick = onScrimClick),
            )
            // 卡片缩放：0.94 → 1，与遮罩同一时长
            val scale by animateFloatAsState(
                targetValue = if (visible) 1f else OverlayMotion.DIALOG_SCALE_FROM,
                animationSpec = tween(OverlayMotion.DIALOG_MS),
                label = "dialog-card-scale",
            )
            Box(Modifier.scale(scale)) {
                content()
            }
        }
    }
}

/**
 * 「入场缩放」修饰符：只用于挂在 `Dialog` 上的浮层（`SecDialog` / `PlanSheet` /
 * `SecBottomSheet`）。
 *
 * `Dialog` 的窗口由系统管理，组合被移除 = 窗口立刻消失，**退场动画没有播放窗口**。
 * 所以这类浮层只补**入场**（原项目 `WkDialog` 的入场也是这一条），
 * 退场保持系统默认——比「硬塞一个播不完的退场」诚实。
 *
 * 实现：首次组合时从 `DIALOG_SCALE_FROM` 推到 1，`tween(160)`。
 */
@Composable
fun Modifier.dialogEnterScale(): Modifier {
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val scale by animateFloatAsState(
        targetValue = if (entered) 1f else OverlayMotion.DIALOG_SCALE_FROM,
        animationSpec = tween(OverlayMotion.DIALOG_MS),
        label = "dialog-enter-scale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(OverlayMotion.DIALOG_MS),
        label = "dialog-enter-alpha",
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
        this.alpha = alpha
    }
}

/**
 * 「入场上滑」修饰符：只用于挂在 `Dialog` 上的底部弹层（`SecBottomSheet` / `PlanSheet`）。
 *
 * 同 [dialogEnterScale] 的理由：`Dialog` 挂载只能补入场。
 * 原项目 `WkBottomSheet` 的入场是「从屏外上移 + 遮罩淡入」，这里补**面板上移**部分。
 */
@Composable
fun Modifier.sheetEnterSlide(): Modifier {
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val density = LocalDensity.current
    val fromPx = with(density) { OverlayMotion.SHEET_SLIDE_DP.dp.toPx() }
    val offsetY by animateFloatAsState(
        targetValue = if (entered) 0f else fromPx,
        animationSpec = tween(OverlayMotion.SHEET_MS),
        label = "sheet-enter-slide",
    )
    return this.graphicsLayer { translationY = offsetY }
}
