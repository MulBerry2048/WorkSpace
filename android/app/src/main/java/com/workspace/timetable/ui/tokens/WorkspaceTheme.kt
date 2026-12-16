package com.workspace.timetable.ui.tokens

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

/**
 * 全应用唯一的主题入口（**只有这一套注入方式，不许并存第二套**）。
 *
 * 依据：
 * - `04_设计规范.md` §5.1 三档切换（跟随系统 / 始终浅色 / 始终深色）与 §5.2 暗色映射规则；
 * - `04_设计规范.md` §8.2「字号跟随系统」（关闭时只锁字体缩放系数 1.0×，**不改密度**）；
 * - `42_外观设置.md` §3.1 三档存储值 `follow_system` / `light` / `dark`。
 *
 * ## 两个参数**没有默认值**，这是修复 B1 时特意去掉的
 *
 * 修复前的签名是 `darkTheme: Boolean = isSystemInDarkTheme()`，而 `MainActivity` 调用处
 * 写的是 `WorkspaceTheme { WorkspaceApp() }`——**不传参**。于是三档里只有「跟随系统」
 * 碰巧正确：用户选「始终深色」后库里 `app.themeMode=dark` 可查，界面却完全不动，
 * 冷启动也不动。根因不是求值写错，而是「默认值让漏传参数这件事编译期看不出来」。
 *
 * 所以现在两个参数都**必需**：漏传即编译失败，不可能再出现「界面读的是系统的深浅色、
 * 用户选的是库里的档位」这种两套真相。
 *
 * 求值口径（42 §5.1 / §3.2 表）由 [ThemeEvaluation.isDark] 唯一实现，调用方写成：
 *
 * ```kotlin
 * val mode by runtime.themeMode.collectAsState()          // app.themeMode 的进程内镜像
 * WorkspaceTheme(
 *     darkTheme = ThemeEvaluation.isDark(mode, isSystemInDarkTheme()),
 *     fontFollowSystem = fontFollow,
 * ) { WorkspaceApp() }
 * ```
 *
 * 存储值认不出时按 `follow_system` 处理（42 §8「主题存储值是不认识的串」一行：按跟随系统处理和显示）。
 *
 * ## 首帧为什么不会闪白
 *
 * 闪白的成因是「窗口已经显示 → Compose 首帧却是浅色 → 第二帧才切深色」。本文件的做法：
 * 1. `darkTheme` 在**第一次组合之前**就是确定值（默认值 `isSystemInDarkTheme()` 在组合内同步读取
 *    系统配置，不是异步查库、不经过 `LaunchedEffect`）；
 * 2. 令牌集用 `if (darkTheme) Tokens.Dark else Tokens.Light` **同步选出**，没有过渡动画、
 *    没有延迟翻牌、没有「先渲染浅色再切换」的两帧；
 * 3. 状态栏/导航栏图标深浅在同一个 `SideEffect` 里跟随设置，不产生中间态。
 *
 * Compose 还没画第一帧时露出的那层窗口底色由 XML 主题 `windowBackground` 负责，
 * 归 eng-a-core 的 `res/values/themes.xml` + `values-night/themes.xml`；两边色值同源（都来自本令牌集），
 * 因此从「窗口底」过渡到「Compose 首帧」是同一个颜色，肉眼不会看到闪白。
 *
 * ## 字号
 *
 * 只做「跟随系统」（00 §8 已定：字号档位无源码依据，**不得**出现小/标准/大/特大之类档位）。
 * 关闭时把字体缩放系数锁到 1.0，**只锁字号、不改密度**——改密度会让所有 dp 一起变，等于换了台设备
 * （04 §8.2、42 §6 第 5 条）。
 *
 * @param darkTheme 是否使用暗色令牌集。**必需参数**，由 `ThemeEvaluation.isDark(app.themeMode 的当前值, isSystemInDarkTheme())` 求值后传入。
 * @param fontFollowSystem 字号是否跟随系统。**必需参数**。关掉时锁 1.0×。
 * @param content 页面内容。
 */
@Composable
fun WorkspaceTheme(
    darkTheme: Boolean,
    fontFollowSystem: Boolean,
    content: @Composable () -> Unit,
) {
    // ① 同步选令牌：没有动画、没有异步、没有第二帧。这是「首帧不闪白」的关键一步。
    //    `tokens` 必须在 ② 之后定义 —— 它要用运行时尺寸覆盖 `sizes2.sheetMaxHeight`，
    //    见下面的 D50 说明。

    // ② 运行时令牌：依赖屏幕尺寸/窗口，必须在组合期按当前配置算，**不得编译期定死**。
    //    04 §9 第 7 条明写这个坑：--sheet-max-height 初值 0，不复算会把弹层压成 0 高，
    //    屏幕上只剩遮罩，看起来像「弹层没出来」。
    val configuration = LocalConfiguration.current
    val runtimeDims = remember(configuration) {
        RuntimeDims.of(
            screenWidthDp = configuration.screenWidthDp,
            screenHeightDp = configuration.screenHeightDp,
            density = configuration.densityDpi / 160f,
        )
    }

    // ── D50：把运行时尺寸**真正接进令牌**（此前只算不用，弹层恒为 0 高）──
    //
    // 修复前：`val tokens = if (darkTheme) Tokens.Dark else Tokens.Light` 取的是
    // **编译期常量令牌**，而 `SheetShell` 读的是 `Tokens.Dim.sheetMaxHeight`
    // → `Tokens.current.sizes2.sheetMaxHeight`，那个字段的常量初值就是 `0.dp`
    // （04 §9 第 7 条要求的「运行时按屏高 × 0.88 覆盖」从未接上）。
    //
    // 后果：`SheetShell` 的 `.heightIn(max = 0.dp)` 让面板高度恒为 0 ——
    // **所有底部弹层（日期 / 时间 / 提醒 / 交付物 / 确认框）都只剩遮罩、完全不可见**。
    // 实测（临时加日志读出）：修复前该值为 `0.0` dp，屏幕整片灰遮罩、无面板；
    // 修复后为 `686.4` dp，面板正常显示（1080×2340 屏，屏高 780dp × 0.88）。
    //
    // 现在把 `runtimeDims.sheetMaxHeight`（屏高 × 0.88，最小 96dp）写回令牌，
    // 与 `LocalRuntimeDims` 同源，两条读取路径拿到同一个值。
    //
    // 用 `remember` 缓存：`tokens.copy` 每帧都造一个新对象会让整棵子树重组。
    val tokens = remember(darkTheme, runtimeDims) {
        val base = if (darkTheme) Tokens.Dark else Tokens.Light
        base.copy(
            sizes2 = base.sizes2.copy(sheetMaxHeight = runtimeDims.sheetMaxHeight),
        )
    }

    // ③ 字号：跟随系统则原样透传 fontScale；不跟随则锁 1.0（只改字号，不动 density）。
    val systemDensity = LocalDensity.current
    val density = if (fontFollowSystem) {
        systemDensity
    } else {
        Density(density = systemDensity.density, fontScale = 1f)
    }

    // ④ 系统栏图标深浅：深色背景配浅色图标。放在 SideEffect 里，与主题同步、无中间帧。
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    // ⑤ 把令牌注入 CompositionLocal，并把同一套令牌注入 Material3 的三个槽。
    //    这是全应用唯一的注入点：页面里既能用 Tokens.Color.xxx（精细令牌），
    //    也能用 MaterialTheme.colorScheme.xxx（Material 组件内部），两者数值同源、不会打架。
    CompositionLocalProvider(
        Tokens.Local provides tokens,
        LocalRuntimeDims provides runtimeDims,
        LocalDensity provides density,
    ) {
        MaterialTheme(
            colorScheme = tokens.toMaterialColorScheme(darkTheme),
            typography = materialTypography(),
            shapes = tokens.toMaterialShapes(),
            content = content,
        )
    }
}

/**
 * 运行时令牌（04 §8.3 / §9 第 3、4、7 条）：这四项依赖屏幕尺寸或窗口状态，
 * **不能**在编译期定死为令牌表里的占位值。
 *
 * | 令牌 | 令牌表初值 | 运行时算法 | 不复算的后果 |
 * |---|---|---|---|
 * | `--sheet-max-height` | `0dp` | 屏高 × 0.88 | 弹层被压成 0 高，只剩遮罩（04 §9 第 7 条） |
 * | `--weekbar-cell` | `44dp` | `max((屏宽 − 40) / 7, 16)` | 周条格宽与实际列宽不符，日期与网格错位 |
 * | `--timeline-px-per-hour-wide` | `0` | `max(屏宽 / 12, 1)` | 宽屏时间轴刻度算不出像素，刻度尺空白 |
 * | `--statusbar-offset` | `0dp` | **恒 0，不改**（避让由 `statusBarsPadding()` 完成） | 依赖它避让会导致双重留白（04 §9 第 3 条） |
 *
 * 之所以不塞回 [DesignTokens]：令牌表要满足「暗色项数 == 亮色项数」与「194 项恒定」两条硬约束，
 * 运行时值是**同一批令牌的不同求值**，不是第 195 项。
 */
@Immutable
data class RuntimeDims(
    /** 底部弹层最大高 = `屏高 × 0.88`，下限 96dp（05 §3.2）。 */
    val sheetMaxHeight: Dp,
    /** 周条单格宽 = `max((屏宽 − 40) / 7, 16)`（04 §1.2）。 */
    val weekbarCellWidth: Dp,
    /** 宽屏下时间轴每小时像素宽 = `max(屏宽 / 12, 1)`（04 §1.5）。 */
    val timelinePxPerHourWide: Dp,
    /** 状态栏偏移：**恒 0dp**，不要拿它做避让（04 §9 第 3 条）。 */
    val statusbarOffset: Dp,
    /** 当前屏宽 dp，供对话框/浮层/抽屉按档取宽。 */
    val screenWidthDp: Int,
    /** 当前屏高 dp。 */
    val screenHeightDp: Int,
    /** 当前密度（dpi / 160）。 */
    val density: Float,
) {
    companion object {
        /**
         * 按当前屏幕配置求值。**纯函数**，便于在预览与测试里直接构造。
         *
         * @param screenWidthDp 屏宽 dp（`LocalConfiguration.screenWidthDp`）。
         * @param screenHeightDp 屏高 dp（`LocalConfiguration.screenHeightDp`）。
         * @param density 密度（`densityDpi / 160f`），当前四项算法用不到，留给后续按 px 换算的场合。
         */
        fun of(screenWidthDp: Int, screenHeightDp: Int, density: Float = 1f): RuntimeDims {
            val sheet = maxOf((screenHeightDp * 0.88f).dp, 96.dp)
            val cell = maxOf(((screenWidthDp - 40) / 7f).dp, 16.dp)
            val hour = maxOf((screenWidthDp / 12f).dp, 1.dp)
            return RuntimeDims(
                sheetMaxHeight = sheet,
                weekbarCellWidth = cell,
                timelinePxPerHourWide = hour,
                statusbarOffset = 0.dp,
                screenWidthDp = screenWidthDp,
                screenHeightDp = screenHeightDp,
                density = density,
            )
        }
    }
}

/** 运行时令牌的 CompositionLocal。由 [WorkspaceTheme] 注入。 */
val LocalRuntimeDims = staticCompositionLocalOf {
    RuntimeDims.of(screenWidthDp = 360, screenHeightDp = 640)
}

/** 当前运行时令牌（组合内读取）。 */
val runtimeDims: RuntimeDims
    @Composable @ReadOnlyComposable get() = LocalRuntimeDims.current

/**
 * 当前主题下的 Material3 排版槽（由 [WorkspaceTheme] 注入，页面一般**不需要**直接用它）。
 *
 * 单独暴露成 @Composable 只读属性而不是返回一个缓存对象，原因：`Tokens.Type` 的每一项
 * 都随令牌集变化（暗色下字号不变，但令牌集对象会换），缓存会拿到旧实例。
 */
@Composable
@ReadOnlyComposable
private fun materialTypography(): Typography {
    val t = Tokens.Type
    val base = Typography()
    return base.copy(
        displayLarge = t.display,
        displayMedium = t.display,
        displaySmall = t.display,
        headlineLarge = t.titleLg,
        headlineMedium = t.titleLg,
        headlineSmall = t.title,
        titleLarge = t.title,
        titleMedium = t.title,
        titleSmall = t.bodyMedium,
        bodyLarge = t.input,
        bodyMedium = t.body,
        bodySmall = t.caption,
        labelLarge = t.bodyMedium,
        labelMedium = t.caption,
        labelSmall = t.captionXs,
    )
}

/**
 * 令牌 → Material3 [ColorScheme] 的映射。
 *
 * 原则：**Material3 的每个槽都从令牌取，本文件内不出现任何字面色值**。
 * 语义相近的槽映射到同一令牌是刻意的——04 §2.2 只定义了 5 层背景，Material3 的容器层级比它多，
 * 多出来的层必须落到既有令牌上，不能自造第 6 层灰度。
 */
private fun DesignTokens.toMaterialColorScheme(dark: Boolean): ColorScheme {
    val c = colors
    val builder = if (dark) {
        darkColorScheme(
            primary = c.colorPrimary,
            onPrimary = c.colorOnAccent,
            primaryContainer = c.colorPrimarySoft,
            onPrimaryContainer = c.colorPrimary,
            inversePrimary = c.colorPrimary,
            secondary = c.colorPrimary,
            onSecondary = c.colorOnAccent,
            secondaryContainer = c.colorPrimarySoft,
            onSecondaryContainer = c.colorPrimary,
            tertiary = c.colorPrimaryGradientEnd,
            onTertiary = c.colorOnAccent,
            tertiaryContainer = c.colorPrimarySoft,
            onTertiaryContainer = c.colorPrimary,
            background = c.colorBgPage,
            onBackground = c.colorTextPrimary,
            surface = c.colorBgSurface,
            onSurface = c.colorTextPrimary,
            surfaceVariant = c.colorBgSubtle,
            onSurfaceVariant = c.colorTextSecondary,
            surfaceTint = c.colorPrimary,
            inverseSurface = c.colorTextPrimary,
            inverseOnSurface = c.colorBgPage,
            error = c.colorDanger,
            onError = c.colorOnAccent,
            errorContainer = c.colorDangerSoft,
            onErrorContainer = c.colorDanger,
            outline = c.colorBorder,
            outlineVariant = c.colorDivider,
            scrim = c.colorBgScrim,
            surfaceBright = c.colorBgSubtle,
            surfaceDim = c.colorBgPage,
        )
    } else {
        lightColorScheme(
            primary = c.colorPrimary,
            onPrimary = c.colorOnAccent,
            primaryContainer = c.colorPrimarySoft,
            onPrimaryContainer = c.colorPrimary,
            inversePrimary = c.colorPrimary,
            secondary = c.colorPrimary,
            onSecondary = c.colorOnAccent,
            secondaryContainer = c.colorPrimarySoft,
            onSecondaryContainer = c.colorPrimary,
            tertiary = c.colorPrimaryGradientEnd,
            onTertiary = c.colorOnAccent,
            tertiaryContainer = c.colorPrimarySoft,
            onTertiaryContainer = c.colorPrimary,
            background = c.colorBgPage,
            onBackground = c.colorTextPrimary,
            surface = c.colorBgSurface,
            onSurface = c.colorTextPrimary,
            surfaceVariant = c.colorBgSubtle,
            onSurfaceVariant = c.colorTextSecondary,
            surfaceTint = c.colorPrimary,
            inverseSurface = c.colorTextPrimary,
            inverseOnSurface = c.colorBgPage,
            error = c.colorDanger,
            onError = c.colorOnAccent,
            errorContainer = c.colorDangerSoft,
            onErrorContainer = c.colorDanger,
            outline = c.colorBorder,
            outlineVariant = c.colorDivider,
            scrim = c.colorBgScrim,
            surfaceBright = c.colorBgSurface,
            surfaceDim = c.colorBgSubtle,
        )
    }
    // 容器层级：M3 有 5 档 surfaceContainer*，04 §2.2 只定义了 4 层背景，
    // 因此高位容器落到 --color-bg-pressed（L3 按下底），低位落到 surface，不新造灰度。
    return builder.copy(
        surfaceContainer = c.colorBgSurface,
        surfaceContainerLow = c.colorBgSurface,
        surfaceContainerLowest = c.colorBgPage,
        surfaceContainerHigh = c.colorBgSubtle,
        surfaceContainerHighest = c.colorBgPressed,
    )
}

/**
 * 令牌 → Material3 [Shapes] 的映射。
 *
 * 04 §4.6 的圆角阶梯 4 / 8 / 12 / 16 / 20(dp)；Material3 的 extraSmall~extraLarge 依次对到
 * xs/sm/md/lg/xl。全圆角（999dp）不进 Shapes——M3 没有「全圆角」槽，需要的地方直接用
 * `Tokens.Dim.radiusFull`。
 */
private fun DesignTokens.toMaterialShapes(): Shapes = Shapes(
    extraSmall = RoundedCornerShape(sizes1.radiusXs),
    small = RoundedCornerShape(sizes1.radiusSm),
    medium = RoundedCornerShape(sizes1.radiusMd),
    large = RoundedCornerShape(sizes1.radiusLg),
    extraLarge = RoundedCornerShape(sizes1.radiusXl),
)
