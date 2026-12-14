package com.workspace.timetable

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

/**
 * 单 Activity 容器（02 §6：单 Activity + 单顶启动模式 + 深链自解析）。
 *
 * 回调职责（深链解析链路归 ui/nav，实现细节归 eng-g）：
 *  - 冷启动：从 [getIntent] 取 workspace:// 地址
 *  - 热启动：onNewIntent 覆盖（singleTop 下再次点通知不会重建 Activity）
 * 骨架阶段只挂 Compose 内容；导航外壳装配完成后，此处 setContent 的内容
 * 由 ui/nav 提供的 WorkspaceApp() 接管。
 */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PlaceholderScreen() }
    }
}

/**
 * 骨架占位屏。仅用于证明进程可启动、Compose 可渲染；
 * ui/nav 的 WorkspaceApp() 就位后由它替换。
 */
@Composable
private fun PlaceholderScreen() {
    Text(text = "WorkSpace")
}
