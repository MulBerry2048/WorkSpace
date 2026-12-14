package com.workspace.timetable.ui.tokens

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 外观三项（主题 / 字号跟随系统 / 振动反馈）的**应用级唯一可变状态源**。
 *
 * ============================================================================
 * 这个类解决什么问题
 * ============================================================================
 * 修复前的事实链：
 * - `MainActivity` 调用 `WorkspaceTheme { }`，**不传参**，于是 `darkTheme` 取了默认值
 *   `isSystemInDarkTheme()` → 三档里只有「跟随系统」碰巧正确；
 * - 外观页选「始终深色」写库成功（`app.themeMode=dark` 可查），但**没有任何人把该值
 *   喂给 `WorkspaceTheme`**，界面因此完全不动，冷启动也不动。
 *
 * 本类把「用户选了什么」提升成三个 `StateFlow`，并同时维护 42 §6.3 的三级来源：
 *
 * | 层级 | 来源 | 时点 | 作用 |
 * |---|---|---|---|
 * | 1 | 同步缓存（`theme_cache`） | 冷启动第一帧之前 | 在窗口创建前定下首帧主题，避免闪白再跳变 |
 * | 2 | 设置表（Room） | 启动后异步一次 | 真相源，纠正缓存 |
 * | 3 | 用户在本页改 | 拨动/选档当帧 | **先写缓存 + 状态流，再异步写库**（42 §9 第 2 条） |
 *
 * 顺序不能反：反过来会先读库再刷界面，中间闪一帧旧主题。
 *
 * ============================================================================
 * 为什么是 `StateFlow` 而不是全局可变单例 / 静态字段
 * ============================================================================
 * 1. `StateFlow` 天生「订阅即得当前值」，Compose 侧 `collectAsState()` 立刻拿到首帧值；
 * 2. 状态归 Hilt 图的 `@Singleton` 持有，单测可独立 new 一个实例，不会跨用例串味；
 * 3. 求值仍由 [ThemeEvaluation] 的**纯函数**完成，本类只存「用户选了什么」这个原值，
 *    不存「该不该深色」这个派生量——派生量随系统配置变化，存下来必然过期。
 *
 * ============================================================================
 * 同步缓存的键名（42 §6.1「四项写入的附带动作」）
 * ============================================================================
 * `theme_cache` 里的 `theme_mode` / `font_follow_system` / `vibration_enabled`。
 * 用 `commit()` 而不是 `apply()`：要求当场落地，否则进程被立刻杀掉时缓存还是旧值，
 * 下次冷启动首帧会跳回旧主题（正是「闪一下旧色」）。
 *
 * 缓存在这里**不是存储，是主题的缓存投影**，随时可由设置表重建（42 §6.3 末段）。
 */
@Singleton
class AppearanceRuntime @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    // ───────────────────────────────────────────── 状态

    private val _themeMode = MutableStateFlow(ThemeEvaluation.FOLLOW_SYSTEM)

    /**
     * 主题档位存储值（`app.themeMode` 的进程内镜像）。
     *
     * 存**存储值**而不是 `Boolean`：`follow_system` 档要随系统深浅色变化重新求值，
     * 把求值结果存下来会在系统切换后变成过期值（42 §3.2 档 1「系统深浅色变化时页面当场重绘」）。
     */
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _fontFollowSystem = MutableStateFlow(true)

    /** 字号是否跟随系统（`ui.fontFollowSystem` 的进程内镜像）。 */
    val fontFollowSystem: StateFlow<Boolean> = _fontFollowSystem.asStateFlow()

    private val _vibrationEnabled = MutableStateFlow(true)

    /** 振动反馈总开关（`app.vibration` 的进程内镜像）。底栏/列表/课表页读它决定发不发震。 */
    val vibrationEnabled: StateFlow<Boolean> = _vibrationEnabled.asStateFlow()

    private val _systemUiModeTick = MutableStateFlow(0)

    /**
     * 「系统深浅色变了」的递增信号（42 §3.2 档 1）。
     *
     * `isSystemInDarkTheme()` 读的是 `LocalConfiguration.uiMode`。Activity 未声明
     * `android:configChanges="uiMode"` 时系统会重建 Activity、重组自然发生；
     * 但部分宿主（`ComponentActivity` + `enableEdgeToEdge()`）上实测可能不重建，
     * 于是「跟随系统」档会停在旧值。把配置变化显式转成一个递增计数：
     * 组合里读它，`follow_system` 分支就会重新求值一次。
     *
     * 与 `MainActivity.onConfigurationChanged` 配对。
     */
    val systemUiModeTick: StateFlow<Int> = _systemUiModeTick.asStateFlow()

    // ───────────────────────────────────────────── 第一级：冷启动同步灌初值

    /**
     * 冷启动灌初值（**必须在 `setContent` 之前调用**）。
     *
     * 只读同步缓存，不碰数据库：数据库是异步的，等它就来不及定首帧主题了（42 §6.3）。
     * 缓存缺失时回落出厂默认：主题跟随系统、字号跟随、振动开（`data/db/AppSeed.kt` 种子值）。
     */
    fun seedFromCache() {
        val sp = cache()
        _themeMode.value = ThemeEvaluation.normalize(sp.getString(KEY_THEME_MODE, null))
        _fontFollowSystem.value = sp.getBoolean(KEY_FONT_FOLLOW_SYSTEM, true)
        _vibrationEnabled.value = sp.getBoolean(KEY_VIBRATION_ENABLED, true)
    }

    // ───────────────────────────────────────────── 第二级：库纠正缓存

    /**
     * 启动后异步用**设置表（库）**纠正一次缓存与进程内状态（42 §6.3 层级 2）。
     *
     * 只纠正、不写库：库是真相源，这里是被纠正的一方。
     * 与缓存值相同时 `MutableStateFlow` 不会触发多余重组（值相等不发射）。
     *
     * @param themeStorage 库里 `app.themeMode` 的原始值（可能为 null）
     * @param fontFollow 库里 `ui.fontFollowSystem`
     * @param vibration 库里 `app.vibration`
     */
    fun correctFromSettings(
        themeStorage: String?,
        fontFollow: Boolean,
        vibration: Boolean,
    ) {
        val normalized = ThemeEvaluation.normalize(themeStorage)
        if (_themeMode.value != normalized || cache().getString(KEY_THEME_MODE, null) != normalized) {
            _themeMode.value = normalized
            cache().edit().putString(KEY_THEME_MODE, normalized).commit()
        }
        if (_fontFollowSystem.value != fontFollow) {
            _fontFollowSystem.value = fontFollow
            cache().edit().putBoolean(KEY_FONT_FOLLOW_SYSTEM, fontFollow).commit()
        }
        if (_vibrationEnabled.value != vibration) {
            _vibrationEnabled.value = vibration
            cache().edit().putBoolean(KEY_VIBRATION_ENABLED, vibration).commit()
        }
    }

    // ───────────────────────────────────────────── 第三级：用户改动立刻生效

    /**
     * 切换主题三档，**当帧换色**（42 §5.1 第 3 步：先写同步缓存并更新状态流，再异步写库）。
     *
     * 不认识的值按「跟随系统」处理（42 §8），不抛异常。
     *
     * @param storage `follow_system` / `light` / `dark`
     */
    fun applyTheme(storage: String) {
        val normalized = ThemeEvaluation.normalize(storage)
        cache().edit().putString(KEY_THEME_MODE, normalized).commit()
        _themeMode.value = normalized
    }

    /**
     * 字号跟随系统开关，拨动即生效（42 §5.2）。
     *
     * 关闭时**只把字体缩放系数锁 1.0，不改密度**（42 §9 第 5 条）——
     * 改密度会让所有 dp 尺寸一起变，等于换了台设备。求值在 [WorkspaceTheme] 内完成。
     */
    fun applyFontFollowSystem(enabled: Boolean) {
        cache().edit().putBoolean(KEY_FONT_FOLLOW_SYSTEM, enabled).commit()
        _fontFollowSystem.value = enabled
    }

    /**
     * 振动反馈总开关，拨动即生效（42 §5.3）。
     *
     * 语义（42 §5.3 逐字）：开 → 底栏点击、列表长按等处的触觉反馈生效；
     * 关 → **立即关闭全部触觉反馈**，底栏点击仍有视觉按下态、只是不震。
     * 本类只持有这个「总闸」的值；真正发震在 `system/haptic/Haptics.kt`，
     * 由调用点把 `vibrationEnabled.value` 传进 `vibrate(..., enabled)`：
     * `View.performHapticFeedback` 没有系统级总闸，只能在调用点判。
     */
    fun applyVibration(enabled: Boolean) {
        cache().edit().putBoolean(KEY_VIBRATION_ENABLED, enabled).commit()
        _vibrationEnabled.value = enabled
    }

    /** `MainActivity.onConfigurationChanged` 调用：让「跟随系统」档重新求值。 */
    fun notifySystemUiModeChanged() {
        _systemUiModeTick.value = _systemUiModeTick.value + 1
    }

    private fun cache() = context.applicationContext
        .getSharedPreferences(CACHE_NAME, Context.MODE_PRIVATE)

    companion object {
        /** 同步缓存文件名（42 §6.3 / §6.1 统一口径）。 */
        const val CACHE_NAME: String = "theme_cache"

        const val KEY_THEME_MODE: String = "theme_mode"
        const val KEY_FONT_FOLLOW_SYSTEM: String = "font_follow_system"
        const val KEY_VIBRATION_ENABLED: String = "vibration_enabled"
    }
}
