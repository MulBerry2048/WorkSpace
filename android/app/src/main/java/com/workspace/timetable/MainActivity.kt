package com.workspace.timetable

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.workspace.timetable.ui.nav.DeepLinkBus
import com.workspace.timetable.ui.nav.WorkspaceApp
import com.workspace.timetable.ui.tokens.AppearanceRuntime
import com.workspace.timetable.ui.tokens.ThemeEvaluation
import com.workspace.timetable.ui.tokens.WorkspaceTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * 单 Activity 容器（02 §6：单 Activity + singleTop + 深链自解析）。
 *
 * ### 职责边界（严格，不许扩）
 * 本类**只做四件事**：
 * 1. `enableEdgeToEdge()`：让内容画到系统栏后面，页面自己用 insets 让位；
 * 2. 把「用户选的外观档位」求值后喂给 `WorkspaceTheme`，再挂导航外壳；
 * 3. 把 `workspace://` 意图交给深链总线（冷启动与热启动两条入口）；
 * 4. `onConfigurationChanged` 里通知系统深浅色变化，让「跟随系统」档重新求值。
 *
 * **不得**在这里写 Scaffold、底栏、NavHost、任何页面布局——那归 `ui/nav/` 的 [WorkspaceApp]。
 * **不得**在这里造第二套主题——那归 `ui/tokens/` 的 `WorkspaceTheme`。
 *
 * ### 主题为什么必须在这里读
 *
 * 修复前这里是 `WorkspaceTheme { WorkspaceApp() }`——不传参，于是 `WorkspaceTheme`
 * 取了默认值 `isSystemInDarkTheme()`，**外观页写库的三档档位从来没有参与过渲染**，
 * 表现为「选始终深色，界面不动，冷启动也不动」。
 *
 * 现在由 [AppearanceRuntime]（Hilt `@Singleton`）持有 `app.themeMode` 的进程内镜像，
 * 本类订阅它、用 [ThemeEvaluation.isDark] 求值后传入。三档求值只有那一处实现，
 * 外观页的 `applyTheme` 与这里的渲染读的是同一个 `StateFlow`——一次写入、两处生效。
 *
 * 首帧不闪白：`AppearanceRuntime.seedFromCache()` 在 `App.onCreate` 里**先于**
 * `setContent` 灌好初值，所以 `collectAsState()` 的初始值就是正确档位，
 * 不存在「先渲染浅色、第二帧才切深色」。
 *
 * ### 深链两条入口（02 §6）
 * - **冷启动**：从 [getIntent] 取。
 * - **热启动**：`singleTop` 下再次点通知**不会**重建界面，只写冷启动那一处会表现为
 *   「通知点了没反应」，所以 [onNewIntent] 必须覆盖。
 *
 * 解析失败一律不跳页、绝不抛异常（02 §6 实现约束）。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    /**
     * 外观三项的应用级状态源。
     *
     * 字段注入的理由：Activity 由系统创建，构造器注入不可用；
     * Hilt 在 `super.onCreate()` 之后完成字段注入，而 `setContent` 在那之后调用。
     */
    @Inject
    lateinit var appearanceRuntime: AppearanceRuntime

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 冷启动入口：意图可能在页面开始收集之前就设进来了，交给总线保留最后一个值
        submitDeepLink(intent)
        setContent {
            // app.themeMode 的进程内镜像（初值由 App.onCreate → seedFromCache 灌好）。
            val themeMode by appearanceRuntime.themeMode.collectAsState()
            // ui.fontFollowSystem 的进程内镜像。
            val fontFollowSystem by appearanceRuntime.fontFollowSystem.collectAsState()

            // 「系统深浅色变了」的信号：读进组合，让 follow_system 档重新求值（42 §3.2 档 1）。
            // 不读它的话，部分宿主上调系统深色后界面会停在旧档（isSystemInDarkTheme 不再被重新调用）。
            val uiModeTick by appearanceRuntime.systemUiModeTick.collectAsState()
            val systemInDark = isSystemInDarkTheme()

            // 三档求值（42 §5.1）：follow_system → 系统值；light → false；dark → true。
            // remember 的键包含 uiModeTick，保证系统切换时重新求值而不是复用上一次结果。
            val darkTheme = remember(themeMode, uiModeTick, systemInDark) {
                ThemeEvaluation.isDark(themeMode, systemInDark)
            }

            WorkspaceTheme(
                darkTheme = darkTheme,
                fontFollowSystem = fontFollowSystem,
            ) {
                WorkspaceApp()
            }
        }
    }

    /**
     * 系统深浅色变化的显式信号（42 §3.2 档 1）。
     *
     * Manifest 没有给本 Activity 声明 `android:configChanges="uiMode"`，正常情况下
     * 系统会**重建 Activity**、组合自然重新求值。但在 `ComponentActivity` +
     * `enableEdgeToEdge()` 的宿主上实测存在「系统切成深色、页面仍是浅色」的情况
     * （`isSystemInDarkTheme()` 不被重新读取）。这里把配置变化显式转成一个递增计数，
     * 供组合侧订阅，作为「一定重新求值」的保险。
     *
     * 注意 `super` 必须调用，否则 Activity 自身对配置的处理会缺失。
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::appearanceRuntime.isInitialized) {
            appearanceRuntime.notifySystemUiModeChanged()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // 热启动入口：singleTop 下不会重建 Activity，必须在这里接
        setIntent(intent)
        submitDeepLink(intent)
    }

    /**
     * 把意图投递给深链总线。
     *
     * 只认 `ACTION_VIEW` 且 scheme 为 `workspace` 的意图（02 §6）：
     * MAIN 等其它动作即使带数据也不跳页。这个过滤必须在送进总线之前做，
     * 因为 [DeepLinkBus.offerInput] 明确不再判动作，避免两条判断标准漂移。
     */
    private fun submitDeepLink(intent: Intent?) {
        if (intent == null) return
        if (intent.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        if (!uri.scheme.equals("workspace", ignoreCase = true)) return
        // 只送原始串进去；解析归 DeepLinks，解析失败返回 null 且同样清空通道
        DeepLinkBus.offerInput(uri.toString())
    }
}
