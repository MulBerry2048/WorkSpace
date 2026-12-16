package com.workspace.timetable.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * 自绘浮层（`Box(fillMaxSize).background(bgScrim)` 这一类）的**进场**动画修饰符。
 *
 * ## 解决的形态
 *
 * 新工程里有一批浮层是这样写的：
 * ```
 * Box(Modifier.fillMaxSize().background(bgScrim).clickable(onDismiss)) {
 *     Column(...) { ... }
 * }
 * ```
 * 它们由上层 `if (xxx != null)` 控制挂载 → 组合一出现就画、一移除就消失，**没有过渡**。
 *
 * 用本修饰符可以最小侵入地补进场：
 * ```
 * Box(Modifier.fillMaxSize().overlayEnter(OverlayEnter.Sheet)) {
 *     ...
 * }
 * ```
 * 盒子内容会从屏外上滑（Sheet）或从 0.94 缩放（Dialog），遮罩同时淡入。
 *
 * ## 为什么必须「遮罩与面板同源」
 *
 * 原项目 `WkBottomSheet` 的注释（`OverlayComponents.kt:196-201`）明确写了
 * 「位移与遮罩读同一个 `progress`」。分开两个动画会出现
 * 「遮罩已经全黑、面板还在半路」的割裂感。这里两者都由**同一次组合**的
 * `shown` 标志驱动、同一时长，天然同源。
 *
 * ## 局限（必须写清）
 *
 * 只补**进场**。这些浮层由 `if` 控制挂载，组合被移除时没有退场播放窗口；
 * 要播退场必须把调用点改成 `AnimatedVisibility(visible = ...)` 结构。
 * 本轮未做，理由见报告。
 */
enum class OverlayEnter {
    /** 底部弹层：从屏外上滑 + 遮罩淡入，240ms。 */
    Sheet,

    /** 居中对话框：卡片 0.94 → 1 缩放 + 遮罩淡入，160ms。 */
    Dialog,
}

/**
 * 给自绘浮层的**根 Box** 加进场动画。
 *
 * @param kind [OverlayEnter.Sheet] 上滑 / [OverlayEnter.Dialog] 缩放
 */
@Composable
fun Modifier.overlayEnter(kind: OverlayEnter = OverlayEnter.Sheet): Modifier {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val density = LocalDensity.current
    val durationMs = when (kind) {
        OverlayEnter.Sheet -> OverlayMotion.SHEET_MS
        OverlayEnter.Dialog -> OverlayMotion.DIALOG_MS
    }
    // 内容位移/缩放
    val fromValue = when (kind) {
        OverlayEnter.Sheet -> with(density) { OverlayMotion.SHEET_SLIDE_DP.dp.toPx() }
        OverlayEnter.Dialog -> 0f
    }
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMs),
        label = "overlay-enter-progress",
    )
    return when (kind) {
        OverlayEnter.Sheet -> this.graphicsLayer {
            translationY = (1f - progress) * fromValue
        }
        OverlayEnter.Dialog -> {
            val s = OverlayMotion.DIALOG_SCALE_FROM +
                (1f - OverlayMotion.DIALOG_SCALE_FROM) * progress
            this.graphicsLayer {
                scaleX = s
                scaleY = s
            }
        }
    }
}

/**
 * 遮罩自身的淡入修饰符：与 [overlayEnter] 同长，用于「根 Box 只负责遮罩色」的写法。
 *
 * 很多自绘浮层把遮罩与面板写在**同一个** `Box` 上（`background(bgScrim)` 在根上、
 * 面板是子元素）。那种情况下用 [overlayEnter] 会把**整块**（含遮罩）一起推上去，
 * 观感是「黑幕也滑进来了」。正确做法是：
 *
 * ```
 * Box(Modifier.fillMaxSize().background(bgScrim).scrimFadeIn().clickable(onDismiss)) {
 *     Column(Modifier.overlayEnter(OverlayEnter.Sheet)) { ... }   // ← 动画只加在面板上
 * }
 * ```
 */
@Composable
fun Modifier.scrimFadeIn(durationMs: Int = OverlayMotion.SHEET_MS): Modifier {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val alpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(durationMs),
        label = "scrim-fade-in",
    )
    return this.graphicsLayer { this.alpha = alpha }
}
