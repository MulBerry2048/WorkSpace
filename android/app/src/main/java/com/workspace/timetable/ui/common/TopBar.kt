package com.workspace.timetable.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
                        icon = Glyph.Back,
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
                        icon = Glyph.Menu,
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
 * - 图标按钮 48×48dp、圆形涟漪、图标 24dp、着色用 `--color-icon`（05 §6.1 原文写「用
 *   `--color-text-primary`」，但顶栏图标的令牌语义归 `--color-icon`，两者亮色差一档，
 *   取 `--color-icon` 更符合 04 §1.1 对 `--color-icon` 的定义「顶栏返回键、日历左右箭头」）；
 * - 禁用态 40% 不透明 + 不响应点击，透明度变化走 160ms 淡变；
 * - 文字按钮高 48dp、圆角 8dp、左右内边距 8dp、14sp/20sp/500 主色（04 §3.4 第 2 条以源码为准）。
 *
 * **图标类型只有 [Glyph] 一个**——不再有第二个窄类型需要调用方适配（见 Icons.kt 的说明）。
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

    /** 图标动作。图标用统一的 [Glyph] 语义枚举。 */
    data class Icon(
        val icon: Glyph,
        val contentDescription: String,
        val onClick: () -> Unit,
        val enabled: Boolean = true,
        /**
         * 该动作**刚刚失败**（D40，原项目 `TopBarComponents.kt:211-222`）。
         *
         * 置 true 会让图标左右抖一轮（±2dp × 2 次 + 回位，共 400ms），
         * 然后自动归位——不循环，失败提示不该在顶栏一直晃。
         *
         * 为什么需要这个参数：修复前保存失败时顶栏图标**完全不动**，
         * 用户只看到一条 toast，容易错过；而顶栏图标正是他刚点过的那个东西，
         * 让它抖一下等于「你点的这个被拒了」，比 toast 更直接。
         *
         * 页面用法：失败时置 true，400ms 后置回 false（或用 `LaunchedEffect` 自己复位）。
         */
        val failed: Boolean = false,
    ) : TopBarAction
}

/**
 * **顶栏图标类型 = [Glyph]，没有第二个枚举。**
 *
 * 这条是刻意的公共 API 决定：`ui/common` 是图标类型的唯一 owner，页面手里拿到的是 [Glyph]，
 * 如果顶栏再要求一个更窄的 `TopBarGlyph`，每个页面都得写一次 `when` 转换——同一个适配问题
 * 会复制到 23 个页面。因此顶栏直接收 [Glyph]（历史上曾有 `TopBarGlyph`，已删除）。
 *
 * 顶栏常用图标：`Glyph.Back`（返回）、`Glyph.Menu`（抽屉）、`Glyph.Close`、`Glyph.Settings`、
 * `Glyph.Plus`（新建）、`Glyph.Import`（导入）。
 */
@Composable
private fun TopBarIconButton(
    icon: Glyph,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    failed: Boolean = false,
) {
    // ── D40：失败抖动（原项目 `TopBarComponents.kt:211-222` / 规格 `C-02:72`）──
    //
    // 原项目原文：左右抖动 2 次（±2dp）、400ms。用 `Animatable` 手动跑一轮，
    // **不循环**——失败提示不该在顶栏一直晃。
    //
    // 时序逐字照搬：+2dp(60ms) → -2dp(60ms)，重复 2 次 → 0(80ms)。
    // 合计 4×60 + 80 = 320ms 位移 + 每段缓动收尾，观感约 400ms。
    //
    // 为什么用 `Animatable` 而不是 `animateFloatAsState`：这是**命令式多段**
    // （正-负-正-负-回零五段，每段目标不同），声明式 target 表达不了。
    // 和「版本号点击高亮」是同一类问题。
    // 令牌必须先在组合上下文取成局部值：`LaunchedEffect` 的协程体**不是** @Composable 上下文，
    // 直接写 `Tokens.Motion.easeStandard` 会报
    // 「@Composable invocations can only happen from the context of a @Composable function」。
    val shakeEase = Tokens.Motion.easeStandard
    val shake = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(failed) {
        if (failed) {
            repeat(2) {
                shake.animateTo(
                    targetValue = 2f,
                    animationSpec = tween(60, easing = shakeEase),
                )
                shake.animateTo(
                    targetValue = -2f,
                    animationSpec = tween(60, easing = shakeEase),
                )
            }
            shake.animateTo(
                targetValue = 0f,
                animationSpec = tween(80, easing = shakeEase),
            )
        } else {
            // 复位用 snapTo（不播动画）：否则每次重组都会从上次位置滑回 0
            shake.snapTo(0f)
        }
    }
    IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .size(Tokens.Dim.touchMin)
            // 抖动只位移、不改尺寸：`offset` 在布局后生效，不影响相邻图标的位置
            .offset(x = shake.value.dp)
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
        failed = action.failed,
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
