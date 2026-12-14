package com.workspace.timetable.ui.screens.profile

import android.content.Context
import android.content.res.Configuration
import com.workspace.timetable.ui.tokens.AppearanceRuntime
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 外观三项「立即生效」的**真实实现**（替换原先的 `NoOpAppearanceApplier`）。
 *
 * ============================================================================
 * 它做的事只有一件：把界面侧的写入转给 [AppearanceRuntime]
 * ============================================================================
 * 本工程的主题/字号/振动三项状态**只有一处真相源**：[AppearanceRuntime]
 * （`ui/tokens/`）。外观页通过本类写入，`MainActivity` 订阅同一个 `StateFlow`
 * 求值渲染——一次写入、两处生效，不存在第二套状态。
 *
 * 修复前这里绑定的是 `NoOpAppearanceApplier`：三个方法全是 `Unit`，
 * 于是外观页写库成功（`app.themeMode=dark` 可查）但界面完全不动、冷启动也不动。
 * 那处注释还写着「这是一处已知限制……要等下次重组」——实际上**等下次重组也不会变**，
 * 因为没有任何人读那个值。这正是「空壳实现被绑定、真实现没接上」的第 4、5 例。
 *
 * ## 三个方法各自的规格依据
 *
 * | 方法 | 语义 | 依据 |
 * |---|---|---|
 * | [applyTheme] | 三档 `follow_system` / `light` / `dark`，**当帧换色** | 42 §5.1 第 3 步、§9 第 1、2 条 |
 * | [applyFontFollowSystem] | 开 → 系统字体缩放作用于全应用；关 → 锁 1.0×，**只改字体系数不改密度** | 42 §5.2、§9 第 5 条 |
 * | [applyVibration] | 全局触觉反馈总闸：关 → 所有发震点一次都不发 | 42 §5.3、§6.1「四项写入的附带动作」 |
 *
 * 三者的写入顺序都由 [AppearanceRuntime] 内部保证「先同步缓存 + 状态流，再异步写库」，
 * 本类不重复实现顺序（顺序写两处迟早会有一处反过来，表现为闪一帧旧主题）。
 *
 * ## 为什么用 `@Binds` 而不是 `@Provides`
 *
 * 本类带 `@Inject constructor(@ApplicationContext …)`，是可注入的具体类型，
 * `@Binds` 能把接口直接指向它，且比 `@Provides` 少一层手写返回——
 * 后者容易在改名时漏改（原 NoOp 绑定正是 `@Provides` 手写的）。
 */
@Singleton
class RuntimeAppearanceApplier @Inject constructor(
    private val runtime: AppearanceRuntime,
) : AppearanceApplier {

    /**
     * 切换主题三档，**当帧换色**（42 §5.1 第 3 步）。
     *
     * 不认识的值按「跟随系统」处理（42 §8），不抛异常——抛异常会让界面停在旧主题，
     * 而用户看到的是「点了没反应」。
     */
    override fun applyTheme(storage: String) {
        runtime.applyTheme(storage)
    }

    /**
     * 字号跟随系统开关（42 §5.2）。
     *
     * 关闭时**只把字体缩放系数锁 1.0，不改密度**（42 §9 第 5 条）：
     * 改密度会让所有 dp 尺寸一起变，等于换了台设备。真正的锁 1.0 在
     * `WorkspaceTheme` 里完成（它持有 `LocalDensity`），本类只推进状态。
     */
    override fun applyFontFollowSystem(enabled: Boolean) {
        runtime.applyFontFollowSystem(enabled)
    }

    /**
     * 振动反馈总闸（42 §5.3）。
     *
     * 语义按规格逐字：开 → 底栏点击、列表长按等处的触觉反馈生效；
     * 关 → **立即关闭全部触觉反馈**，底栏点击仍有视觉按下态、只是不震。
     *
     * 本类只推进这个「总闸」的值，**不在这里发震**：规格要求它由各个发震点读取
     * （`View.performHapticFeedback` 没有系统级总闸，只能在调用点判）。
     * 消费侧读 [AppearanceRuntime.vibrationEnabled]。
     */
    override fun applyVibration(enabled: Boolean) {
        runtime.applyVibration(enabled)
    }
}

/**
 * 系统深浅色 / 窄屏屏宽探针的**真实实现**（替换原先的 `NoOpAppearanceSystemProbe`）。
 *
 * ============================================================================
 * 为什么必须是真的
 * ============================================================================
 * 外观页「深浅色模式」行在 `follow_system` 档要显示**系统当前值**：
 * 「跟随系统（当前浅色）」或「跟随系统（当前深色）」（42 §3.2 档 1、§4.2 派生值）。
 * 原 NoOp 恒返回 `false` → 系统深色时页面仍写「当前浅色」，与用户眼前所见直接矛盾。
 * 同一探针还负责屏宽判据（42 §2.5 页脚省 `Workspace ` 前缀），恒 `false` 会让窄屏漏省前缀。
 *
 * ## 取法
 *
 * 读 `resources.configuration`（与 `isSystemInDarkTheme()` 同一个 `uiMode` 来源），
 * `uiMode and UI_MODE_NIGHT_MASK == UI_MODE_NIGHT_YES` 即深色。
 * 屏宽用 `screenWidthDp < 320`——判据逐字来自 42 §2.5「屏宽 <320dp」。
 *
 * ## 为什么 `isSystemInDark()` 是同步的
 *
 * 接口签名是同步的（外观页在 `LaunchedEffect` 里读一次用于文案）。
 * `Configuration` 是内存里的值，读它不产生 IO，因此不需要 `suspend`。
 */
@Singleton
class ContextAppearanceSystemProbe @Inject constructor(
    @ApplicationContext private val context: Context,
) : AppearanceSystemProbe {

    override fun isSystemInDark(): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    override fun isNarrowScreen(): Boolean =
        context.resources.configuration.screenWidthDp < NARROW_SCREEN_WIDTH_DP

    private companion object {
        /** 窄屏判据：屏宽 <320dp（42 §2.5 页脚省 `WorkSpace ` 前缀）。 */
        const val NARROW_SCREEN_WIDTH_DP = 320
    }
}
