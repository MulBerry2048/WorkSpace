package com.workspace.timetable.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/**
 * 屏幕宽度分档（05 §0 约定 8 / 04 §8.1）。
 *
 * 极窄判据统一为屏宽 < 320dp（含 320dp 边界取「窄」）。这里的档位只解决「要不要换成窄屏内边距 /
 * 要不要隐藏副标题 / 胶囊要不要取消最小宽」这类问题，**不承担导航形态判定**——
 * 导航三态（矮底栏 / 导航轨 / 标准底栏）的先高后宽判据归 ui/nav，不在本文件。
 */
enum class ScreenWidthTier {
    /** 屏宽 < 320dp：左右内边距 16→12、空态图标 64→48、头像 64→56、胶囊取消最小宽 72。 */
    ExtraNarrow,

    /** 屏宽 320~359dp：对话框取 0.92×屏宽、抽屉取 0.82×屏宽、分段控件文字降 12sp。 */
    Narrow,

    /** 屏宽 360~599dp：全项目基准形态。 */
    Regular,

    /** 屏宽 ≥ 600dp：导航轨、对话框 480dp、节次列 48dp、内容限宽 840dp。 */
    Medium,
    ;

    /** 是否需要窄屏内边距（16 → 12）。 */
    val isNarrowPadding: Boolean get() = this == ExtraNarrow

    companion object {
        /** 极窄 / 窄 / 常规 / 中 的宽度阈值（04 §8.1）。 */
        const val EXTRA_NARROW_MAX_DP: Int = 320
        const val NARROW_MAX_DP: Int = 360

        /** 按屏宽（dp 值）求档位。 */
        fun of(widthDp: Int): ScreenWidthTier = when {
            widthDp < EXTRA_NARROW_MAX_DP -> ExtraNarrow
            widthDp < NARROW_MAX_DP -> Narrow
            widthDp < 600 -> Regular
            else -> Medium
        }
    }
}

/**
 * 大字号分档（05 §0 约定 9：统一为系统 fontScale ≥ 1.25 触发；数据管理页用 1.3）。
 *
 * 只影响「行高要不要升档 / 输入框要不要抬高 / 胶囊要不要变 36 / 课程块地点行要不要隐藏」这些
 * 尺寸自适应，**不改变字号本身**——字号永远跟随系统（04 §8.2）。
 */
enum class FontScaleTier {
    /** 基准 1.0×。 */
    Normal,

    /** fontScale ≥ 1.25：输入框 56→60、设置行 56→64、带说明 72→88、课程块地点行隐藏。 */
    Large,

    /** fontScale ≥ 1.3：胶囊 32→36、节次行标改单行时间、分段控件文字降 12sp。 */
    ExtraLarge,
    ;

    /** 是否达到大字号分支（≥1.25）。 */
    val isLarge: Boolean get() = this != Normal

    /** 是否达到 1.3 分支。 */
    val isExtraLarge: Boolean get() = this == ExtraLarge

    companion object {
        fun of(fontScale: Float): FontScaleTier = when {
            fontScale >= 1.3f -> ExtraLarge
            fontScale >= 1.25f -> Large
            else -> Normal
        }
    }
}

/**
 * 自适应尺寸解算器：把「令牌 + 屏宽档 + 字号档」合成页面要的具体 dp。
 *
 * 存在的理由：令牌表给的是**基准值**，而 04 §8.1/§8.2 规定了若干档位换算（极窄屏内边距 16→12、
 * 大字号下胶囊 32→36 等）。这些换算规则集中在这里，页面就不必各写一遍 `if (屏宽 < 320)`，
 * 也避免同一规则在两页算出两个值。
 *
 * 用法：`val m = rememberMetrics()`（见同包 `rememberMetrics`），然后 `m.pagePadding`。
 *
 * @param widthTier 当前屏宽档。
 * @param fontScaleTier 当前字号档。
 */
data class Metrics(
    val widthTier: ScreenWidthTier,
    val fontScaleTier: FontScaleTier,
) {
    // ── 内边距 ──────────────────────────────────────────────────────────

    /**
     * 页面左右内边距：基准 `--page-padding` 16dp，极窄屏退到 12dp（04 §1.2 / §8.1）。
     *
     * 注意这是**需要读取令牌**的值，因此不在 data class 里直接给常量，而由 @Composable
     * 扩展属性 `Metrics.pagePadding` 求值。此处只定义「是否走窄档」。
     */
    val narrowPadding: Boolean get() = widthTier.isNarrowPadding

    // ── 控件尺寸自适应 ──────────────────────────────────────────────────

    /**
     * 单行输入框高：基准 `--field-height` 56dp；字体 ≥1.25× 时抬到 60dp（04 §8.2 / §4.3）。
     */
    fun fieldHeight(base: Dp): Dp = if (fontScaleTier.isLarge) 60.dp else base

    /**
     * 胶囊高度：基准 `--pill-height` 32dp；字体 ≥1.3× 时 36dp（04 §8.2 / 05 §5.5「只有两档」）。
     */
    fun pillHeight(base: Dp): Dp = if (fontScaleTier.isExtraLarge) 36.dp else base

    /**
     * 设置行 / 列表行最小高：基准 `--listrow-min` 56dp；字体 ≥1.25× 时 64dp（05 §10.3）。
     */
    fun listRowMinHeight(base: Dp): Dp = if (fontScaleTier.isLarge) 64.dp else base

    /**
     * 两行列表行高：基准 `--listrow-height-2line` 72dp；字体 ≥1.25× 时 88dp（05 §10.3）。
     */
    fun listRow2LineHeight(base: Dp): Dp = if (fontScaleTier.isLarge) 88.dp else base

    /** 设置行左右内边距：基准 16dp，极窄屏 12dp。 */
    fun rowHorizontalPadding(base: Dp): Dp = if (narrowPadding) 12.dp else base

    /** 空态图标尺寸：基准 `--empty-icon-size` 64dp，极窄屏 `--empty-icon-size-narrow` 48dp。 */
    fun emptyIconSize(wide: Dp, narrow: Dp): Dp = if (narrowPadding) narrow else wide

    /** 头像尺寸：基准 `--avatar-size` 64dp，极窄屏 `--avatar-size-narrow` 56dp。 */
    fun avatarSize(wide: Dp, narrow: Dp): Dp = if (narrowPadding) narrow else wide

    /**
     * 胶囊最小宽：基准 `--pill-min-width` 72dp；紧凑档与极窄屏**取消**此下限（05 §5.5）。
     */
    fun pillMinWidth(base: Dp): Dp = if (narrowPadding) Dp.Unspecified else base

    /**
     * 对话框宽：≥600dp 屏取 480dp；<360dp 屏取屏宽 × 0.92；其余取 `--dialog-width` 320dp
     * （04 §4.5 / 05 §3.2）。屏宽以 dp 值传入，避免本类依赖窗口测量。
     */
    fun dialogWidth(base: Dp, screenWidthDp: Int): Dp = when {
        widthTier == ScreenWidthTier.Medium -> 480.dp
        screenWidthDp < 360 -> (screenWidthDp * 0.92f).dp
        else -> base
    }

    /**
     * 底部弹层最大高：`屏高 × 0.88`（04 §9 第 7 条：令牌初值 0，**必须**由运行时覆盖）。
     * 下限 96dp（05 §3.2：给滚动容器不受限的高度约束会直接崩溃）。
     *
     * @param screenHeightDp 当前屏高 dp。
     */
    fun sheetMaxHeight(screenHeightDp: Int): Dp = maxOf((screenHeightDp * 0.88f).dp, 96.dp)

    /**
     * 居中浮层宽：min(屏宽 − 32dp, 320dp)，不小于 200dp（05 §3.2）。
     */
    fun centerOverlayWidth(screenWidthDp: Int): Dp =
        maxOf(minOf((screenWidthDp - 32).dp, 320.dp), 200.dp)

    /**
     * 锚定浮层宽：min(屏宽 − 32dp, 400dp)，不小于 240dp（05 §3.2）。无遮罩。
     */
    fun anchoredOverlayWidth(screenWidthDp: Int): Dp =
        maxOf(minOf((screenWidthDp - 32).dp, 400.dp), 240.dp)

    /** 抽屉宽：≥600dp 取 320dp；<360dp 取屏宽 × 0.82；其余 300dp（05 §3.2）。 */
    fun drawerWidth(screenWidthDp: Int): Dp = when {
        widthTier == ScreenWidthTier.Medium -> 320.dp
        screenWidthDp < 360 -> (screenWidthDp * 0.82f).dp
        else -> 300.dp
    }

    /** 空态上下留白：屏高 ≥600dp 时 32dp，否则 20dp（04 §7.3 / 05 §8.1）。 */
    fun emptyVerticalPadding(screenHeightDp: Int): Dp = if (screenHeightDp >= 600) 32.dp else 20.dp

    /**
     * 内容区是否限宽：屏宽 ≥ `--content-max-width` 840dp 时居中限宽，不再拉满
     * （05 §6.4「只做限宽不做放大」）。返回 [Dp.Unspecified] 表示不限宽。
     */
    fun contentMaxWidth(screenWidthDp: Int): Dp =
        if (screenWidthDp >= 840) 840.dp else Dp.Unspecified
}

/**
 * 触感档位（04 §6.4 / 05 §9.3：五档，时长 + 振幅）。
 *
 * 只描述**档位语义与数值**，实际发震在 platform 侧实现（`Vibrator`），且必须受
 * 「振动反馈」总开关控制、无马达时静默跳过（05 §9.3 两条必须）。
 */
enum class HapticTier(val durationMs: Long, val amplitude: Int) {
    /** 轻：14ms / 120。勾选待办、通用轻点反馈。 */
    Light(14L, 120),

    /** 逐格：28ms / 160。拖动滑块逐格切周（连续触发，振幅取中间档）。 */
    Tick(28L, 160),

    /** 中：22ms / 190。长按成立进入拖拽待命。 */
    Medium(22L, 190),

    /** 重：34ms / 255。拖拽待命成立、需要明确确认的动作。 */
    Heavy(34L, 255),

    /** 底栏：45ms / 255。点底栏任意页签（单次，最重）。 */
    Navigation(45L, 255),
}

/**
 * 屏幕度量快照。由 `rememberMetrics()` 提供，包含分档与常见的派生尺寸。
 *
 * @param widthTier 屏宽档。
 * @param fontScaleTier 字号档。
 * @param screenWidthDp 屏宽 dp 值。
 * @param screenHeightDp 屏高 dp 值。
 */
data class ScreenMetrics(
    val widthTier: ScreenWidthTier,
    val fontScaleTier: FontScaleTier,
    val screenWidthDp: Int,
    val screenHeightDp: Int,
) {
    /** 自适应尺寸解算入口。 */
    val m: Metrics get() = Metrics(widthTier, fontScaleTier)
}

/** 便捷：把 Dp 转成 Compose 的 [DpSize]（用于固定框尺寸，如勾选框、色点）。 */
fun squareDp(size: Dp): DpSize = DpSize(size, size)

/**
 * 读取当前屏幕度量（屏宽档 / 字号档 / 屏宽高）。
 *
 * 订阅了 `LocalConfiguration` 与 `LocalDensity`，因此旋转、分屏、折叠屏展开、系统字号变化时
 * 会重算并触发重组（04 §8.3「旋转时令牌的 3 个运行时值会自动重算」）。
 *
 * 用法：`val metrics = rememberScreenMetrics()` 然后 `metrics.widthTier` / `metrics.m.dialogWidth(...)`。
 */
@Composable
fun rememberScreenMetrics(): ScreenMetrics {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    return remember(configuration.screenWidthDp, configuration.screenHeightDp, density.fontScale) {
        ScreenMetrics(
            widthTier = ScreenWidthTier.of(configuration.screenWidthDp),
            fontScaleTier = FontScaleTier.of(density.fontScale),
            screenWidthDp = configuration.screenWidthDp,
            screenHeightDp = configuration.screenHeightDp,
        )
    }
}

/** 非 @Composable 的等价物：给 Preview、纯函数与测试用。 */
fun screenMetricsOf(screenWidthDp: Int, screenHeightDp: Int, fontScale: Float): ScreenMetrics =
    ScreenMetrics(
        widthTier = ScreenWidthTier.of(screenWidthDp),
        fontScaleTier = FontScaleTier.of(fontScale),
        screenWidthDp = screenWidthDp,
        screenHeightDp = screenHeightDp,
    )
