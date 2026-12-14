package com.workspace.timetable.ui.screens.timetable.render

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 课表页的两种小尺寸状态条（空态卡与错误卡已改用 `ui/common` 的
 * `EmptyState` / `ErrorState`，本文件只保留这两个**页面专属**的小件）。
 *
 * 之所以保留在页内：节数溢出提示条与中央无课提示都是课表页独有的排版，
 * 不属于通用控件；一旦它们被第二处复用，就应上移到 `ui/common`。
 */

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
 *
 * 出现条件见 `PageStateLogic.showCenterEmptyHint`：非本周 **且** 显示非本周课程为关。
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

// ═══ 文案（10 §2.1 / §2.8 逐字，不得自造）═══════════════════════════════
internal const val TEXT_CENTER_EMPTY: String = "本周无课，点「回到本周」"
