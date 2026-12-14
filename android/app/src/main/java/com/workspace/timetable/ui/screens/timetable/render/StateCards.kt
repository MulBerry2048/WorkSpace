package com.workspace.timetable.ui.screens.timetable.render

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 课表页的两种「整区替换」状态：空态卡与错误卡（10 §4）。
 *
 * 文案**逐字**取自 10 §3 控件清单与 §4 状态定义，不许自造。
 *
 * 为什么页内私有实现：`ui/common` 目前没有 EmptyState / ErrorState 控件
 * （只有 TopBar / Icons / LayoutMetrics），按任务书 D5 口径先在页内实现并标注
 * 「待替换为 ui/common」，不擅自改 ui/common。
 *
 * **不改 ui/common**，缺口已上报 eng-lead 转 eng-c-design。
 */
@Composable
internal fun TimetableEmptyCard(
    modifier: Modifier = Modifier,
    onAddCourse: () -> Unit,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.78f)
                .padding(Tokens.Dim.space6),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4),
        ) {
            // 空态图标：令牌 `emptyIconSize`（64dp，04 §7.3），色 `colorTextDisabled`（10 §4）
            GlyphIcon(
                glyph = Glyph.ChevronDown,
                size = Tokens.Dim.emptyIconSize,
                tint = Tokens.Color.textDisabled,
            )
            Text(
                text = TEXT_EMPTY_TITLE,
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = TEXT_EMPTY_BODY,
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
                textAlign = TextAlign.Center,
            )
            // 主色胶囊按钮「添加课程」：视觉高 40dp，热区外扩到 48dp（04 §4.2）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.touchMin)
                    .semantics { contentDescription = TEXT_EMPTY_ACTION }
                    .clickable(onClick = onAddCourse)
                    .padding(vertical = Tokens.Dim.space2),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(Tokens.Dim.dialogButtonHeight)
                        .background(Tokens.Color.primary, RoundedCornerShape(Tokens.Dim.radiusMd)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = TEXT_EMPTY_ACTION,
                        style = Tokens.Type.bodyMedium,
                        color = Tokens.Color.onAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 错误卡（10 §4「读取失败」）：**必须给重试或降级路径**，不许只显示一句报错。
 *
 * 两条出路：主色实心「重试」（高 48dp、圆角 12dp）+ 文字按钮「从备份恢复」（主色 14sp）。
 */
@Composable
internal fun TimetableErrorCard(
    modifier: Modifier = Modifier,
    onRetry: () -> Unit,
    onRestoreFromBackup: () -> Unit,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.Dim.pagePadding)
                .padding(vertical = Tokens.Dim.space6),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4),
        ) {
            Text(
                text = TEXT_ERROR_TITLE,
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = TEXT_ERROR_BODY,
                style = Tokens.Type.caption,
                color = Tokens.Color.textSecondary,
                textAlign = TextAlign.Center,
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.touchMin)
                    .background(Tokens.Color.primary, RoundedCornerShape(Tokens.Dim.radiusMd))
                    .clickable(onClick = onRetry),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = TEXT_ERROR_RETRY,
                    style = Tokens.Type.bodyMedium,
                    color = Tokens.Color.onAccent,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.touchMin)
                    .clickable(onClick = onRestoreFromBackup),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = TEXT_ERROR_RESTORE,
                    style = Tokens.Type.body,
                    color = Tokens.Color.primary,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 节数溢出提示条（10 §2.1 第 2 块）：`N 门课程超出节数范围`，
 * 警告色文字 + 该色 12% 不透明度底，左右内边距 16dp、上下 4dp。
 */
@Composable
internal fun OverflowBanner(
    text: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Tokens.Color.warning.copy(alpha = 0.12f))
            .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = Tokens.Type.caption,
            color = Tokens.Color.warning,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 中央无课提示（10 §2.8 第 7 层）：文案「本周无课，点「回到本周」」，
 * 弱文字色、`fontCaption` 12sp、居中。
 */
@Composable
internal fun CenterEmptyHint(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = TEXT_CENTER_EMPTY,
            style = Tokens.Type.caption,
            color = Tokens.Color.textTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

// ═══ 文案（10 §3 / §4 / §2.8 逐字，不得自造）═════════════════════════════
internal const val TEXT_EMPTY_TITLE: String = "还没有课程"
internal const val TEXT_EMPTY_BODY: String = "添加第一门课，之后就能在课表里看到它"
internal const val TEXT_EMPTY_ACTION: String = "添加课程"
internal const val TEXT_ERROR_TITLE: String = "课程表读取失败"
internal const val TEXT_ERROR_BODY: String = "数据可能已损坏，可尝试重试或从备份恢复"
internal const val TEXT_ERROR_RETRY: String = "重试"
internal const val TEXT_ERROR_RESTORE: String = "从备份恢复"
internal const val TEXT_CENTER_EMPTY: String = "本周无课，点「回到本周」"
