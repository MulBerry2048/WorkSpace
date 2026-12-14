package com.workspace.timetable

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.workspace.timetable.ui.nav.DeepLinkBus
import com.workspace.timetable.ui.nav.WorkspaceApp
import com.workspace.timetable.ui.tokens.WorkspaceTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * 单 Activity 容器（02 §6：单 Activity + singleTop + 深链自解析）。
 *
 * ### 职责边界（严格，不许扩）
 * 本类**只做三件事**：
 * 1. `enableEdgeToEdge()`：让内容画到系统栏后面，页面自己用 insets 让位；
 * 2. `setContent { WorkspaceTheme { WorkspaceApp() } }`：套主题 + 挂导航外壳；
 * 3. 把 `workspace://` 意图交给深链总线（冷启动与热启动两条入口）。
 *
 * **不得**在这里写 Scaffold、底栏、NavHost、任何页面布局——那归 `ui/nav/` 的 [WorkspaceApp]。
 * **不得**在这里造第二套主题——那归 `ui/tokens/` 的 `WorkspaceTheme`。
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 冷启动入口：意图可能在页面开始收集之前就设进来了，交给总线保留最后一个值
        submitDeepLink(intent)
        setContent {
            WorkspaceTheme {
                WorkspaceApp()
            }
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
