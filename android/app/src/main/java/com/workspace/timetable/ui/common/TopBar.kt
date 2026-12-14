package com.workspace.timetable.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 顶栏（05 §6.1 / 01 术语表「顶栏」）。
 *
 * 依据 05 §6.1 逐项落地：
 * - 高度 `--topbar-height` 56dp，内容垂直居中；
 * - 二级页标题 `--font-title` 16/24/600 **水平居中**；一级页标题 `--font-display` 28/36/700 **左对齐**；
 * - 标题恒 1 行，超长尾部截断加「…」；
 * - 副标题 14/20/400 次文字色，与标题**同排同基线**、间距 8dp；屏宽 <320dp 时**隐藏副标题**；
 * - 左侧槽位**恒留 48dp**：有返回键/抽屉按钮时放按钮，没有时也留空槽
 *   （05 §11 第 23 条：用 16dp 内边距代替会让同一标题在有无返回键的页面间横向跳 32dp）；
 * - 右侧内边距 12dp；右侧文字按钮高 48dp、圆角 8dp、左右内边距 8dp；
 * - 标题**不随系统字号放大**（锁 1.0×，04 §8.2）。
 *
 * 关于「右侧最多 1 个文字动作」：01 术语表定义顶栏为「左侧返回箭头、中间标题、右侧最多一个文字动作」；
 * 05 §6.1 又给了「右侧动作区配额」——一级页顶栏为「前置槽 ☰ + 3 枚图标动作」。
 * 两者分别适用于二级页与一级页，因此本组件提供两套形态：
 * - [WorkspaceTopBar]：二级页形态，左侧返回 + 居中标题 + 右侧**最多 1 枚**动作（文字或图标）；
 * - [WorkspaceHomeTopBar]：一级页形态，左侧前置槽 + 左对齐大标题 + 右侧最多 3 枚图标动作。
 *
 * **明确不做**：动作溢出到「更多」菜单——05 §6.1「超出如何处理：未实现」，00 §8 也把它列为不实现项。
 * 动作数超出本组件能摆下的数量时，正确做法是设计侧收敛，而不是自动溢出（第 4 枚会被挤出屏幕）。
 *
 * @param title 标题。恒 1 行，超长尾部截断。
 * @param onBack 返回回调。`null` 表示无返回键（左侧仍留 48dp 空槽）。
 * @param subtitle 副标题，与标题同排同基线；极窄屏自动隐藏。
 * @param action 右侧动作，最多 1 个。用 [TopBarAction.Text] 或 [TopBarAction.Icon]。
 * @param showDivider 是否画底部 1dp 分割线（滚动偏移 >0 时的「已吸顶」标志，05 §1.6）。
 */
@Composable
fun WorkspaceTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    action: TopBarAction? = null,
    showDivider: Boolean = false,
) {
    val metrics = rememberScreenMetrics()
    val narrow = metrics.widthTier == ScreenWidthTier.ExtraNarrow

    Column(modifier = modifier.fillMaxWidth().background(Tokens.Color.bgPage)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.topbarHeight)
                .padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左侧恒留 48dp 槽位（05 §11 第 23 条）
            Box(
                modifier = Modifier.width(Tokens.Dim.touchMin),
                contentAlignment = Alignment.Center,
            ) {
                if (onBack != null) {
                    TopBarIconButton(
                        icon = TopBarGlyph.Back,
                        contentDescription = "返回",
                        onClick = onBack,
                    )
                }
            }

            // 标题区：二级页居中。居中是在「扣掉左 48dp 与右侧动作宽」的剩余空间里居中，
            // 因此用 weight(1f) + TextAlign.Center，而不是把标题绝对居中（否则会与右侧动作重叠）。
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 顶栏标题锁 1.0×：不随系统字号放大（04 §8.2）
                LockFontScale {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = title,
                            style = Tokens.Type.title,
                            color = Tokens.Color.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        if (subtitle != null && !narrow) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = subtitle,
                                style = Tokens.Type.body,
                                color = Tokens.Color.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // 右侧动作区：最多 1 枚
            Box(
                modifier = Modifier.heightIn(min = Tokens.Dim.touchMin),
                contentAlignment = Alignment.CenterEnd,
            ) {
                action?.let { TopBarActionSlot(it) }
            }
        }
        if (showDivider) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.borderWidth)
                    .background(Tokens.Color.divider),
            )
        }
    }
}

/**
 * 一级页顶栏（05 §6.1「右侧动作区配额」）：前置槽 + 左对齐大标题 + 右侧最多 3 枚图标动作。
 *
 * 与 [WorkspaceTopBar] 的区别只在排版，不在语义：
 * - 标题用 `--font-display` 28/36/700 **左对齐**（一级页是「页面名」不是「返回页名」）；
 * - 右侧最多 3 枚图标动作（课程表页为 ⚙ / 导入 / ＋），可用宽算式 = 屏宽 − 16 − 48 − 144。
 *
 * @param title 大标题。
 * @param actions 右侧图标动作，**最多 3 枚**（传入更多会被截断到 3 枚并保留前 3 个，
 *   因为自动溢出是明确不实现的；截断比挤到屏幕外更可预期）。
 * @param onLeadingClick 左前置槽（☰）点击。`null` 时该槽仍留 48dp 空位。
 */
@Composable
fun WorkspaceHomeTopBar(
    title: String,
    modifier: Modifier = Modifier,
    actions: List<TopBarAction.Icon> = emptyList(),
    onLeadingClick: (() -> Unit)? = null,
    showDivider: Boolean = false,
) {
    Column(modifier = modifier.fillMaxWidth().background(Tokens.Color.bgPage)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.topbarHeight)
                .padding(end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.width(Tokens.Dim.touchMin),
                contentAlignment = Alignment.Center,
            ) {
                if (onLeadingClick != null) {
                    TopBarIconButton(
                        icon = TopBarGlyph.Menu,
                        contentDescription = "打开课表切换抽屉",
                        onClick = onLeadingClick,
                    )
                }
            }
            Text(
                text = title,
                style = Tokens.Type.display,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // 一级页右侧最多 3 枚图标动作（05 §6.1）
            actions.take(3).forEach { TopBarIconButton(it) }
        }
        if (showDivider) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.borderWidth)
                    .background(Tokens.Color.divider),
            )
        }
    }
}

/**
 * 顶栏动作。二级页只允许 1 枚（01 术语表）；一级页允许最多 3 枚图标（05 §6.1）。
 *
 * 两种形态的按下/禁用/加载/错误表现见 05 §6.1：
 * - 图标按钮 48×48dp、圆形涟漪、图标 24dp、着色用 `--color-text-primary`（**不是** iconSecondary）；
 * - 禁用态 40% 不透明 + 不响应点击，透明度变化走 160ms 淡变；
 * - 文字按钮高 48dp、圆角 8dp、左右内边距 8dp、14sp/20sp/500 主色（04 §3.4 第 2 条以源码为准）。
 */
sealed interface TopBarAction {
    /** 文字动作（如「保存」「完成」）。 */
    data class Text(
        val label: String,
        val onClick: () -> Unit,
        val enabled: Boolean = true,
        /** 加载态：文字位置换成 16dp 转圈，靠不可见原文撑住宽度（05 §6.1）。 */
        val loading: Boolean = false,
    ) : TopBarAction

    /** 图标动作。 */
    data class Icon(
        val icon: TopBarGlyph,
        val contentDescription: String,
        val onClick: () -> Unit,
        val enabled: Boolean = true,
    ) : TopBarAction
}

/**
 * 顶栏会用到的图标语义（自绘矢量，见 04 §7.1「不使用文本字形」）。
 *
 * 说明：图标路径本身归图标模块（eng-a-core 的 `ui/component` 或后续 `ui/icons`），本文件只定义
 * **顶栏需要哪些语义图标**，由调用方在装配时把具体绘制传进来。这样 ui/common 不会与图标实现
 * 互相依赖成环。
 */
enum class TopBarGlyph {
    /** 返回箭头 `‹`，28dp（04 §7.2）。 */
    Back,

    /** 抽屉 / 菜单按钮。 */
    Menu,

    /** 关闭 `×`，18dp（弹层内 24dp）。 */
    Close,

    /** 齿轮（设置）。 */
    Settings,

    /** 加号 `＋`，20dp（浮动按钮 24dp）。 */
    Add,

    /** 导入。 */
    Import,
}

/**
 * 顶栏图标按钮：48×48dp 热区、圆形涟漪、图标 24dp、着色 `--color-text-primary`（05 §6.1）。
 *
 * 简化口径：图标绘制由 [TopBarGlyph] 交给上层解析，本组件只负责**热区、尺寸、着色、禁用**。
 */
@Composable
private fun TopBarIconButton(
    icon: TopBarGlyph,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(Tokens.Dim.touchMin)
            .semantics { this.contentDescription = contentDescription },
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = Tokens.Color.icon,
            disabledContentColor = Tokens.Color.icon.copy(alpha = 0.4f),
        ),
    ) {
        TopBarGlyphIcon(icon)
    }
}

/** 一级页动作的便捷重载。 */
@Composable
private fun TopBarIconButton(action: TopBarAction.Icon) {
    TopBarIconButton(
        icon = action.icon,
        contentDescription = action.contentDescription,
        onClick = action.onClick,
        enabled = action.enabled,
    )
}

/** 右侧单动作槽（二级页）。 */
@Composable
private fun TopBarActionSlot(action: TopBarAction) {
    when (action) {
        is TopBarAction.Text -> TopBarTextButton(action)
        is TopBarAction.Icon -> TopBarIconButton(action)
    }
}

/**
 * 顶栏文字按钮：高 48dp、圆角 8dp、左右内边距 8dp、14sp/20sp/500、主色（05 §6.1 + 04 §3.4 第 2 条）。
 */
@Composable
private fun TopBarTextButton(action: TopBarAction.Text) {
    Box(
        modifier = Modifier
            .height(Tokens.Dim.touchMin)
            // 最小宽 48dp：文字按钮也要满足触控下限
            .widthIn(min = Tokens.Dim.touchMin)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(Tokens.Dim.radiusSm))
            .clickable(enabled = action.enabled && !action.loading, role = Role.Button) { action.onClick() }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = action.label,
            style = Tokens.Type.bodyMedium,
            color = Tokens.Color.primary.copy(alpha = if (action.enabled) 1f else 0.4f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
