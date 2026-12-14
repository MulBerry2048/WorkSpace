package com.workspace.timetable.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 空态（01 术语表「空态」/ 05 §8.1 / 04 §7.3）。
 *
 * 术语边界（01 §术语表）：空态 = 数据为空时的占位内容，**必须说明「为什么空」并给一个可点的下一步**。
 * 这一条是本组件的 contract：[reason] 与 [actionLabel] 都是必填（不可为 null），
 * 只有「说明」没有「下一步」的空态不合格。
 *
 * 逐项依据 05 §8.1 / 04 §7.3：
 * - 图标 64dp，极窄屏（<320dp）48dp；颜色 `--color-text-tertiary` + **40% 不透明**；
 * - 图标与标题间距 12dp；
 * - 标题 14/20/400 `--color-text-secondary` 居中，最多 2 行；
 * - 副标题 12/16 `--color-text-tertiary` 居中，最多 2 行，**距标题 2dp**；
 * - 动作按钮 14/600 `--color-primary`，**距上文 16dp**，左右内边距 8dp、上下 2dp、圆角 4dp；
 * - 上下留白 32dp，屏高 <600dp 时 20dp；
 * - **出现条件：必须在「已确认 0 条」之后；加载中不显示空态**（05 §0 约定 4）——
 *   调用方不得在 loading 时渲染本组件；
 * - 整体高度允许超过 200dp 并交给滚动容器承载，**不得裁切动作按钮**（04 §7.3）。
 *
 * 关于「为什么空」：[reason] 是「为什么没有内容」的说明（如「这张课表还没有课程」是标题，
 * reason 是「添加第一门课，之后就能在课表里看到它」）。标题与说明实测各最多 2 行。
 *
 * @param title 标题（说明「空的是什么」）。
 * @param reason **必填**：说明「为什么空」。
 * @param actionLabel **必填**：可点的下一步文案（如「添加课程」）。
 * @param onAction 下一步动作。
 * @param glyph 空态图标（04 §7.3：全项目空态只用矢量图标，**不使用位图或插画**）。
 */
@Composable
fun EmptyState(
    title: String,
    reason: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: Glyph = Glyph.Info,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
) {
    val metrics = rememberScreenMetrics()
    val iconSize = metrics.m.emptyIconSize(
        Tokens.Dim.emptyIconSize,
        Tokens.Dim.emptyIconSizeNarrow,
    )
    val vertical = metrics.m.emptyVerticalPadding(metrics.screenHeightDp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            // 内容可能超过 200dp，交给滚动容器，不裁切按钮（04 §7.3）
            .verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(horizontal = Tokens.Dim.pagePadding, vertical = vertical),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // 图标 64dp（窄屏 48dp），三级色 40% 不透明，纯装饰不朗读
        GlyphIcon(
            glyph = glyph,
            size = iconSize,
            tint = Tokens.Color.textTertiary.copy(alpha = 0.4f),
            contentDescription = null,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            style = Tokens.Type.body,
            color = Tokens.Color.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Tokens.Dim.space1))
        // 「为什么空」
        Text(
            text = reason,
            style = Tokens.Type.caption,
            color = Tokens.Color.textTertiary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Tokens.Dim.space5))
        // 下一步（必填）
        Text(
            text = actionLabel,
            style = Tokens.Type.body,
            color = Tokens.Color.primary,
            fontWeight = androidx.compose.ui.text.font.FontWeight.W600,
            modifier = Modifier
                .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                .clickable(role = Role.Button, onClick = onAction)
                .padding(horizontal = Tokens.Dim.space3, vertical = Tokens.Dim.space1),
        )
        if (secondaryActionLabel != null && onSecondaryAction != null) {
            Spacer(Modifier.height(Tokens.Dim.space2))
            Text(
                text = secondaryActionLabel,
                style = Tokens.Type.body,
                color = Tokens.Color.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                    .clickable(role = Role.Button, onClick = onSecondaryAction)
                    .padding(horizontal = Tokens.Dim.space3, vertical = Tokens.Dim.space1),
            )
        }
    }
}

/**
 * 错误态（01 术语表「错误态」/ 05 §8.2）。
 *
 * 术语边界（01 §术语表）：错误态 = 读取或写入失败时的提示，**必须给出重试或降级路径，
 * 不允许只显示一句报错**。因此 [retryLabel] 与 [degradedLabel] 至少要给一个，二者都为空
 * 属于契约违规（本组件在那种情况下仍会渲染标题与正文，但**不构成合法的错误态**）。
 *
 * 05 §8.2「必须」两条：
 * 1. 错误态必须给出可恢复的出口（重试、从备份恢复、回上一步**至少一条**）——
 *    只有一句「读取失败」时用户只能杀进程，而杀进程不会让数据库恢复；
 * 2. 读库失败时**不能停在骨架屏**（永远转不完的骨架比直接说失败更让人不知所措）。
 *
 * 版式（05 §8.2 形态一·课表页整块替换）：标题 16/600 居中；正文 12/二级色 居中；
 * 主按钮「重试」主色实心、高 48dp、圆角 12dp；文字按钮（降级路径）主色 14sp。
 *
 * @param title 标题（如「课程表读取失败」）。
 * @param message 正文（说明可能原因，如「数据可能已损坏，可尝试重试或从备份恢复」）。
 * @param retryLabel 重试按钮文案（主路径）。
 * @param onRetry 重试动作。
 * @param degradedLabel 降级路径文案（如「从备份恢复」），`null` 表示没有。
 * @param onDegraded 降级动作。
 */
@Composable
fun ErrorState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    retryLabel: String? = "重试",
    onRetry: (() -> Unit)? = null,
    degradedLabel: String? = null,
    onDegraded: (() -> Unit)? = null,
    glyph: Glyph = Glyph.Info,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Dim.space6, vertical = Tokens.Dim.space8),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GlyphIcon(
            glyph = glyph,
            size = Tokens.Dim.iconLg,
            tint = Tokens.Color.danger,
            contentDescription = null,
        )
        Spacer(Modifier.height(Tokens.Dim.space4))
        Text(
            text = title,
            style = Tokens.Type.title,
            color = Tokens.Color.textPrimary,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Tokens.Dim.space3))
        Text(
            text = message,
            style = Tokens.Type.caption,
            color = Tokens.Color.textSecondary,
            textAlign = TextAlign.Center,
        )
        if (retryLabel != null && onRetry != null) {
            Spacer(Modifier.height(Tokens.Dim.space6))
            // 主按钮：主色实心、高 48dp、圆角 12dp（05 §8.2）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.touchMin)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
                    .background(Tokens.Color.primary)
                    .clickable(role = Role.Button, onClick = onRetry),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = retryLabel,
                    style = Tokens.Type.body,
                    color = Tokens.Color.onAccent,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.W600,
                )
            }
        }
        if (degradedLabel != null && onDegraded != null) {
            Spacer(Modifier.height(Tokens.Dim.space3))
            // 降级路径：文字按钮，主色 14sp
            Text(
                text = degradedLabel,
                style = Tokens.Type.body,
                color = Tokens.Color.primary,
                modifier = Modifier
                    .heightIn(min = Tokens.Dim.touchMin)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                    .clickable(role = Role.Button, onClick = onDegraded)
                    .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space3),
            )
        }
    }
}

/**
 * 卡片内加载失败（05 §8.2 形态三「卡片内容加载失败」）。
 *
 * 规范：「加载失败，点击重试」`--color-danger`，**卡片外壳保留**，内部一行 56dp 居中，整行可点重试。
 *
 * @param message 文案，默认「加载失败，点击重试」。
 * @param onRetry 点击重试。
 */
@Composable
fun CardLoadFailedRow(
    modifier: Modifier = Modifier,
    message: String = "加载失败，点击重试",
    onRetry: () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin)
            .clickable(role = Role.Button, onClick = onRetry),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            style = Tokens.Type.body,
            color = Tokens.Color.danger,
        )
    }
}

/**
 * 内联约束提示条（05 §9.4）。
 *
 * 逐项：纯文字行，**无背景、无边框**；可带 16dp 图标；最小高 32dp；内边距左右 16dp、上下 8dp；
 * 文字 12/16，最多 3 行，`--color-text-tertiary`；警示变体文字与图标转 `--color-warning`；
 * 可带一条操作链接（同字号、**500 字重**、主色，不得用 600）；
 * **空文案时不渲染任何东西，不留空白行**。
 *
 * @param text 文案。空串时本组件不渲染任何内容。
 * @param warning 是否警示变体。
 * @param actionLabel 操作链接文案。
 * @param onAction 操作链接点击。
 */
@Composable
fun InlineHint(
    text: String,
    modifier: Modifier = Modifier,
    warning: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    // 空文案不渲染任何东西，不留空白行（05 §9.4 必须）
    if (text.isEmpty()) return

    val color = if (warning) Tokens.Color.warning else Tokens.Color.textTertiary

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 32.dp)
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (warning) {
            GlyphIcon(glyph = Glyph.Info, size = Tokens.Dim.iconSm, tint = color, contentDescription = null)
            Spacer(Modifier.width(Tokens.Dim.space3))
        }
        Text(
            text = text,
            style = Tokens.Type.caption,
            color = color,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.width(Tokens.Dim.space3))
            Text(
                text = actionLabel,
                style = Tokens.Type.caption,
                color = Tokens.Color.primary,
                // 同字号、500 字重、主色（不得用 600）
                fontWeight = androidx.compose.ui.text.font.FontWeight.W500,
                maxLines = 1,
                modifier = Modifier.clickable(role = Role.Button, onClick = onAction),
            )
        }
    }
}

/**
 * 底部动作条 / 提示条（05 §9.1、§9.2）。
 *
 * 通道对照（05 §9.1）：
 * - 带「撤销」的动作条：5000ms 窗口（撤销类）；
 * - 纯告知动作条：3000ms（失败类、导入导出结果、权限提示、复制结果）。
 *
 * 视觉（05 §9.2）：宽满宽减左右各 16dp；圆角 8dp；底色 `--color-text-primary` **92% 不透明**；
 * 文字色 `--color-bg-page`（与底色互为反色）；文字 14/20/400；内边距左右 12dp、上下 8dp；
 * 动作按钮 14/500、`--color-primary-soft` 底、左右 4dp 上下 2dp、圆角 4dp。
 *
 * 两条「必须」：
 * 1. 撤销文字必须写成**动作按钮**，不得写进正文（正文里的「· 撤销」是点不动的死字）；
 * 2. 撤销窗口 5 秒、失败提示 3 秒，按文案类型区分。
 *
 * 计时口径（05 §9.2 必须）：以「文案 + 是否可撤销 + 目标 id」三者共同作为重启依据，
 * 不得只看文案——连续删两条同类型条目时文案相同，只看文案会让第二条的撤销窗口不足 5 秒。
 * 因此 [restartKey] 由调用方传入（一般用被操作对象的 id）。
 *
 * 注意：**不得用系统 Toast**（05 §11 第 7 条：部分定制系统会裁到屏幕外，且不跟随深色主题）。
 * 本组件是自绘的。
 *
 * @param message 正文。
 * @param modifier 修饰符。
 * @param actionLabel 动作按钮文案（如「撤销」）。`null` 表示纯告知。
 * @param onAction 动作回调。
 * @param restartKey 计时重启依据（目标 id）。`null` 时只看文案。
 */
@Composable
fun SnackBar(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    restartKey: Any? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space2)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            // 底色 = 主文字色 92% 不透明（05 §9.2）
            .background(Tokens.Color.textPrimary.copy(alpha = 0.92f))
            .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = message,
            style = Tokens.Type.body,
            // 文字色 = 页面底（与底色互为反色，05 §9.2）
            color = Tokens.Color.bgPage,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.width(Tokens.Dim.space3))
            // 撤销必须写成动作按钮，不得写进正文（05 §11 第 25 条）
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                    .background(Tokens.Color.primarySoft)
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = Tokens.Dim.space2, vertical = Tokens.Dim.space1),
            ) {
                Text(
                    text = actionLabel,
                    style = Tokens.Type.body,
                    color = Tokens.Color.primary,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.W500,
                )
            }
        }
    }
}

/**
 * 提示条停留时长（05 §9.1 / §9.2）。
 *
 * 撤销类 5000ms、失败类 3000ms；**不得把失败做成 5 秒**（拖沓），
 * **不得把撤销做成 3 秒**（来不及点）。
 */
enum class SnackBarDurationMs(val millis: Long) {
    /** 可撤销的动作条：5000ms。 */
    Undoable(5000L),

    /** 纯告知：3000ms。 */
    Informational(3000L),
}

/**
 * 底部动作条的语义包装：按「是否可撤销」自动选停留时长（05 §9.2）。
 *
 * @param message 正文。
 * @param onDismiss 到时回调。
 * @param undoLabel 撤销按钮文案；非 null 表示可撤销（5000ms）。
 * @param onUndo 撤销回调。
 */
@Composable
fun SnackBarHost(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    undoLabel: String? = null,
    onUndo: (() -> Unit)? = null,
    restartKey: Any? = null,
) {
    val duration = if (undoLabel != null) SnackBarDurationMs.Undoable else SnackBarDurationMs.Informational
    androidx.compose.runtime.LaunchedEffect(message, undoLabel, restartKey) {
        kotlinx.coroutines.delay(duration.millis)
        onDismiss()
    }
    SnackBar(
        message = message,
        modifier = modifier,
        actionLabel = undoLabel,
        onAction = onUndo,
        restartKey = restartKey,
    )
}

/**
 * 骨架块（04 §9 第 1 条无关；形态见 10 §4「加载中」：灰块色 `--color-skeleton`，圆角 4dp）。
 *
 * 用于「读库中」占位。**加载中不显示空态**（05 §0 约定 4），所以骨架块与 [EmptyState] 互斥。
 *
 * @param width 宽（默认撑满）。
 * @param height 高。
 */
@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp.Unspecified,
    height: androidx.compose.ui.unit.Dp = 12.dp,
    radius: androidx.compose.ui.unit.Dp = Tokens.Dim.radiusXs,
) {
    Box(
        modifier = modifier
            .then(
                if (width != androidx.compose.ui.unit.Dp.Unspecified) Modifier.width(width) else Modifier.fillMaxWidth(),
            )
            .height(height)
            .clip(RoundedCornerShape(radius))
            .background(Tokens.Color.skeleton),
    )
}
