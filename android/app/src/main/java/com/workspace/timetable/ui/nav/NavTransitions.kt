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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally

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

    // ══════════════════════════════════════════════════════════════════════════
    // 主标签页之间的横移（2026-12-18 新增，**用户明确覆盖了 02 §8 第 3 条**）
    // ══════════════════════════════════════════════════════════════════════════
    //
    // ## 为什么与文档冲突还要做
    //
    // 02 §8 第 3 条写「四个主标签页之间无转场（直接切换）」，注释还专门强调
    // 「无转场必须显式覆盖，否则滑入会像在翻两个互不相干的界面」。
    //
    // 但用户在原话里要求：
    //   「在导航切换四个页面的时候需要横移动画（设计要领先，充分运用平滑速度曲线，
    //     做到观感舒适，不闪屏，不卡顿，多动画之间衔接不突兀）」
    //
    // 用户指令优先于文档。这里保留原注释说明冲突来源，避免下次有人「按文档改回去」。
    //
    // ## 设计：为什么是「横移 + 方向」而不是「淡入淡出」
    //
    // 四个 Tab 在底栏是**有固定左右顺序**的（课程表 → 计划 → 待办 → 用户）。
    // 用户从「计划」点到「待办」时，直觉是「往右翻一页」；
    // 点回「课程表」时是「往左退回」。所以位移方向必须**跟着 Tab 顺序**，
    // 而不是永远同一个方向 —— 后者会让人觉得「怎么又从头开始了」。
    //
    // ## 时长与曲线：为什么进场比出场长
    //
    // | 层 | 时长 | 曲线 | 理由 |
    // |---|---|---|---|
    // | 进场（新页） | 280ms | `easeDecelerate` | 末尾渐停，落位稳 |
    // | 出场（旧页） | 220ms | `easeStandard` | 略微提前离场，避免两页等速对撞 |
    //
    // 进场比出场长 60ms 是刻意的：旧页先让开、新页再落位，
    // 视觉上是「新的推走旧的」，而不是「两页同时挪」——后者在中点会短暂重叠成双影。
    //
    // ## 位移量：0.18 屏宽，不是整屏
    //
    // 整屏横移（1.0）在 360dp 屏上是 360dp 的位移，配上 280ms 会明显「糊」。
    // 0.18 屏宽（约 65dp）足以表达「翻页」的方向感，又不会让内容大面积扫过。
    // 这是 iOS/Android 原生 Tab 切换的常见量级（Material 的 shared axis 约 30%，
    // 但那是**同层级内容**切换；Tab 之间还叠了淡入，取更小的位移更稳）。
    //
    // 淡入淡出**必须同时存在**：只靠位移、不叠透明度的话，两页在半程重叠时
    // 内部文字会互相干扰（同一位置两段文字，糊成一片）。
    private const val TAB_SLIDE_FRACTION = 0.18f

    /**
     * 进场的不透明度在**前 40%** 就走完，之后一直是实心。
     *
     * ## 为什么不是「整段都在淡入」
     *
     * 第一版把 fadeIn 铺满整个 280ms，装机实测（截图）发现：
     * 半程时**两页都只有约 50% 不透明度**，课程表的色块透过计划页的卡片能看见 ——
     * 用户说的「闪」和「糊」正是这个。
     *
     * 现在进场页在 112ms（40%）时已完全不透明，之后与新页重叠的只是**出场页的残影**，
     * 而残影本来就在往侧面移出视口，不会干扰阅读。
     */
    private const val TAB_ENTER_FADE_MS = 112

    /**
     * 出场页的不透明度**只降到 0.35，不降到 0**。
     *
     * ## 为什么保留残影
     *
     * 出场页如果完全淡到透明，视觉上会变成「一页凭空消失、一页凭空出现」，
     * 位移的方向感就没了。留 35% 的残影，用户能看到它「被推走」。
     *
     * 35% 这个值的选择：再高（>50%）在新页背景上会明显透色；
     * 再低（<20%）就只剩一个模糊的轮廓，反而像渲染错误。
     */
    private const val TAB_EXIT_MIN_ALPHA = 0.35f

    /** Tab 进场的位移方向：`+1` = 从右侧进入（往左翻），`-1` = 从左侧进入（往右退回）。 */
    fun tabEnter(fromRight: Boolean): EnterTransition =
        slideInHorizontally(
            animationSpec = tween(durationMillis = TAB_ENTER_MS, easing = EASE_DECELERATE),
            initialOffsetX = { fullWidth ->
                if (fromRight) (fullWidth * TAB_SLIDE_FRACTION).toInt()
                else -(fullWidth * TAB_SLIDE_FRACTION).toInt()
            },
        ) + fadeIn(
            // 前 TAB_ENTER_FADE_MS 就从 0 到 1，之后恒为 1
            animationSpec = tween(
                durationMillis = TAB_ENTER_FADE_MS,
                easing = EASE_DECELERATE,
            ),
        )

    /** Tab 出场：朝**与进场相反**的方向让开，并降到最后 35% 的残影。 */
    fun tabExit(toLeft: Boolean): ExitTransition =
        slideOutHorizontally(
            animationSpec = tween(durationMillis = TAB_EXIT_MS, easing = EASE_STANDARD),
            targetOffsetX = { fullWidth ->
                if (toLeft) -(fullWidth * TAB_SLIDE_FRACTION).toInt()
                else (fullWidth * TAB_SLIDE_FRACTION).toInt()
            },
        ) + fadeOut(
            // `targetAlpha` 让残影停在这里而不是淡到 0
            animationSpec = tween(
                durationMillis = TAB_EXIT_MS,
                easing = EASE_STANDARD,
            ),
            targetAlpha = TAB_EXIT_MIN_ALPHA,
        )

    /**
     * Tab 进场 280ms。
     *
     * 比 `--duration-base`（240ms）略长：位移跨了 18% 屏宽，240ms 会让末尾显得急停；
     * 280ms 配 `easeDecelerate` 的尾巴更平顺。
     */
    const val TAB_ENTER_MS: Int = 280

    /** Tab 出场 220ms：比进场短 60ms，让旧页先让开、新页再落位。 */
    const val TAB_EXIT_MS: Int = 220
}
