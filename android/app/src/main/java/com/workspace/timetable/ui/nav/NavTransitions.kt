package com.workspace.timetable.ui.nav

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically

/**
 * 页面切换转场（02 §8）。
 *
 * | 转场 | 入场 | 出场 | 时长与缓动 |
 * |---|---|---|---|
 * | 二级页进入（默认） | 从底部整屏滑入 + 淡入 | 被覆盖的页面同时淡出 | 入场 240ms 减速；出场 160ms 加速 |
 * | 二级页返回（默认） | 被返回到的页面滑入 + 淡入 | 当前页向下滑出 + 淡出 | 与进入互为镜像 |
 * | 计划编辑页 / 工程详情页 | 纯淡入，不做位移 | 纯淡出 | 240ms 标准曲线 |
 * | 四个主标签页之间 | **无转场**（直接切换） | 无 | 0ms |
 *
 * ## 为什么这里写的是毫秒常量而不是读 `Tokens.Motion`
 *
 * `NavHost` 的 `enterTransition` / `exitTransition` 参数类型是
 * `AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition?`，
 * **不是 `@Composable` lambda**，因此里面不能读 `Tokens.Motion.durationBaseMs`
 * （那是 `@Composable @ReadOnlyComposable` getter，在非组合上下文调用会编译失败）。
 *
 * 所以这几个时长以常量落在这里，值与 `04 §1.4` 的令牌**完全相同**
 * （`--duration-instant` 80 / `--duration-fast` 160 / `--duration-base` 240），
 * 并逐条标注令牌名，便于后续审计「转场时长是否与令牌一致」。
 *
 * ## 四条要求（02 §8 末尾）
 *
 * 1. 只有计划编辑页与工程详情页走纯淡入淡出，其余二级页保持默认「从下往上推」。
 * 2. 淡入必须用**定时曲线，不得用弹簧动画**：弹簧在 0 到 1 之间有过冲，
 *    白底页面会像闪一下。
 * 3. 一级页必须**显式覆盖成无转场**，否则滑入会像在翻两个互不相干的界面。
 * 4. 「切换课表动画」三档只作用于切换课表那一瞬间，**不影响导航转场**。
 */
object NavTransitions {

    /** `--duration-base` 240ms：二级页入场、弹层入场、表头箭头旋转。 */
    const val BASE_MS: Int = 240

    /** `--duration-fast` 160ms：顶栏图标淡变、弹层退场、下拉退场。 */
    const val FAST_MS: Int = 160

    /** `--ease-standard` `cubic-bezier(0.2, 0, 0, 1)`：起步快、收尾稳。 */
    private val EASE_STANDARD: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** `--ease-decelerate` `cubic-bezier(0, 0, 0, 1)`：入场，末尾渐渐停止。 */
    private val EASE_DECELERATE: Easing = CubicBezierEasing(0f, 0f, 0f, 1f)

    /** `--ease-accelerate` `cubic-bezier(0.3, 0, 1, 1)`：退场，开头渐渐收。 */
    private val EASE_ACCELERATE: Easing = CubicBezierEasing(0.3f, 0f, 1f, 1f)

    /** 整屏滑入的位移比例（从底部整屏滑入 = 1.0 个自身高度）。 */
    private const val SLIDE_FULL = 1.0f

    /**
     * 纯淡入，240ms 标准曲线。
     *
     * 用于计划编辑页 / 工程详情页的进入，以及默认推入转场的淡入部分。
     * **用 tween 而不是 spring**——见上面第 2 条要求。
     */
    fun fadeInBase(): EnterTransition = fadeIn(
        animationSpec = tween(durationMillis = BASE_MS, easing = EASE_STANDARD),
    )

    /** 纯淡出，240ms 标准曲线。 */
    fun fadeOutBase(): ExitTransition = fadeOut(
        animationSpec = tween(durationMillis = BASE_MS, easing = EASE_STANDARD),
    )

    /** 二级页默认入场：从屏幕底部整屏滑入 + 淡入，240ms 减速曲线（先快后慢）。 */
    fun pushEnter(): EnterTransition =
        slideInVertically(
            animationSpec = tween(durationMillis = BASE_MS, easing = EASE_DECELERATE),
            initialOffsetY = { fullHeight -> (fullHeight * SLIDE_FULL).toInt() },
        ) + fadeIn(
            animationSpec = tween(durationMillis = BASE_MS, easing = EASE_DECELERATE),
        )

    /** 被覆盖页面的出场：同时淡出，160ms 加速曲线（先慢后快）。 */
    fun pushExit(): ExitTransition = fadeOut(
        animationSpec = tween(durationMillis = FAST_MS, easing = EASE_ACCELERATE),
    )

    /** 二级页返回时的入场（被返回到的页面滑入 + 淡入），240ms。 */
    fun popEnter(): EnterTransition =
        slideInVertically(
            animationSpec = tween(durationMillis = BASE_MS, easing = EASE_DECELERATE),
            initialOffsetY = { fullHeight -> -(fullHeight * SLIDE_FULL).toInt() },
        ) + fadeIn(
            animationSpec = tween(durationMillis = BASE_MS, easing = EASE_DECELERATE),
        )

    /** 当前页向下滑出 + 淡出，160ms 加速曲线。 */
    fun popExit(): ExitTransition =
        slideOutVertically(
            animationSpec = tween(durationMillis = FAST_MS, easing = EASE_ACCELERATE),
            targetOffsetY = { fullHeight -> (fullHeight * SLIDE_FULL).toInt() },
        ) + fadeOut(
            animationSpec = tween(durationMillis = FAST_MS, easing = EASE_ACCELERATE),
        )

    /** 主标签页之间**无转场**（02 §8 第 3 条要求，必须显式覆盖）。 */
    fun noneEnter(): EnterTransition = EnterTransition.None

    /** 主标签页之间无出场。 */
    fun noneExit(): ExitTransition = ExitTransition.None
}
