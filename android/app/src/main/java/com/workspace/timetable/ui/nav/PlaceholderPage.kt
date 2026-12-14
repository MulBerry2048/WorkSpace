package com.workspace.timetable.ui.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 23 个路由的**临时占位页**。
 *
 * ## 这不是最终形态，是「让整树在页面成员交付前也能编译并通过装机验收」的手段
 *
 * 每个占位页显示三行文字：路由类名 / 中文页名 / 待实现归属，并（二级页）带一枚
 * 返回箭头。这样装进模拟器后能一眼看出「导航跑通了、只是页面还没来」，
 * 也能让页面成员按归属一眼找到自己的替换点。
 *
 * ## 替换方式
 *
 * 页面成员交付真实页面后，由 `ui/nav` 的 owner（eng-g-nav）在
 * [ScreenBindings] 里把对应的 `Placeholder*Page` 换成真实 composable。
 * **只有 ScreenBindings.kt 需要改，本文件整体删除即可。**
 *
 * ## 验收口径
 *
 * 占位页是临时骨架，验收阶段必须**全部清零**——23 个路由一个不许还剩「待实现」。
 * 清单见 `临时/契约/placeholder-audit.md`。
 *
 * @param routeName 路由类名，如 `CourseEditRoute`。
 * @param pageName 中文页名，如「课程编辑页」。
 * @param owner 归属成员，如 `eng-d2`。
 * @param showBackArrow 是否显示返回箭头。**只有二级页显示**；主标签页没有返回箭头
 *   （02 §5.1：顶栏返回箭头只存在于 19 个二级页）。
 * @param onBack 返回箭头点击回调；二级页一律「出栈一层」。
 */
@Composable
fun PlaceholderPage(
    routeName: String,
    pageName: String,
    owner: String,
    showBackArrow: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        if (showBackArrow) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp) // 顶栏高度 56dp（04 §1.2 --topbar-height、05 §6.1）
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp) // 左侧槽位恒留 48dp（05 §6.1）
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.ArrowBack,
                        contentDescription = "返回",
                        modifier = Modifier.size(24.dp), // 顶栏图标 24dp
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = pageName + "（占位）",
                    fontSize = 16.sp, // 二级页标题 16sp / 24sp / 600（05 §6.1）
                    textAlign = TextAlign.Start,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(TokensBridge.divider),
            )
        }
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 24.dp),
            ) {
                Text(text = routeName, fontSize = 20.sp, textAlign = TextAlign.Center)
                Text(text = pageName, fontSize = 16.sp, textAlign = TextAlign.Center)
                Text(text = "待 $owner 实现", fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

/**
 * 占位页用到的两个颜色兜底。
 *
 * 为什么不在占位页里直接写 `Color(0x...)`：`ui/` 下不得出现颜色字面量，唯一例外是
 * `ui/tokens/Tokens.kt`。占位页要能在**不套 WorkspaceTheme** 的情况下也渲染
 * （装机冒烟时 MainActivity 可能还没接主题），所以这里优先取 [com.workspace.timetable.ui.tokens.Tokens]
 * 的当前值（未套主题时它的 CompositionLocal 默认就是亮色），不另造色值。
 */
private object TokensBridge {
    val divider: androidx.compose.ui.graphics.Color
        @Composable get() = com.workspace.timetable.ui.tokens.Tokens.Color.divider
}
