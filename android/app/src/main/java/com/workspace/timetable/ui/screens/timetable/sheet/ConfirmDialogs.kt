package com.workspace.timetable.ui.screens.timetable.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.screens.timetable.logic.CourseDetailLogic
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 浮层之上的第二层确认框（12 §2.4 / §3.3）。
 *
 * 两种用途共用同一个外壳，但**遮罩可点性不同**：
 * - 删除确认：**点遮罩不关闭**（破坏性确认态，12 §2.4）
 * - 放弃修改：点遮罩不关闭（同样处于「已输入内容」的保护态）
 *
 * 按钮区右对齐、间距 4dp、左次要右主要；按钮高 40dp、最小宽 64dp、左右内边距 16dp。
 */
@Composable
internal fun ConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    cancelText: String,
    destructive: Boolean,
    dialogWidth: Dp,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    // 遮罩 32% / 56%（令牌 colorBgScrim），点遮罩不关闭
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgScrim),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(dialogWidth)
                .background(
                    Tokens.Color.bgSurface,
                    RoundedCornerShape(Tokens.Dim.radiusLg),
                )
                // 内边距 24dp（04 §4.4 对话框）
                .padding(Tokens.Dim.space7),
        ) {
            Text(
                text = title,
                style = Tokens.Type.dialogTitle,
                color = Tokens.Color.textPrimary,
                // 最多 2 行，超出截断（12 §2.4）
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Tokens.Dim.space4))
            Text(
                text = body,
                style = Tokens.Type.body,
                color = Tokens.Color.textSecondary,
            )
            Spacer(Modifier.height(Tokens.Dim.space7))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DialogTextButton(
                    text = cancelText,
                    color = Tokens.Color.textSecondary,
                    onClick = onCancel,
                )
                Spacer(Modifier.width(Tokens.Dim.space2))
                DialogTextButton(
                    text = confirmText,
                    color = if (destructive) Tokens.Color.danger else Tokens.Color.primary,
                    onClick = onConfirm,
                )
            }
        }
    }
}

/** 对话框按钮：高 40dp（令牌 `dialogButtonHeight`）、最小宽 64dp、左右内边距 16dp（12 §2.4）。 */
@Composable
private fun DialogTextButton(
    text: String,
    color: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(Tokens.Dim.dialogButtonHeight)
            // 最小宽 64dp：12 §2.4 与 04 §4.3 同值，令牌未单列
            .widthIn(min = DIALOG_BUTTON_MIN_WIDTH)
            .clickable(onClick = onClick)
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space2),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = Tokens.Type.bodyMedium,
            color = color,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 删除确认对话框（12 §3.3 第 6 行 + §2.4）：标题「删除「{课程名}」？」，
 * 正文随作用范围变化，左「取消」右「删除」（危险色）。
 */
@Composable
internal fun DeleteConfirmDialog(
    courseName: String,
    scope: CourseDetailLogic.Scope,
    dialogWidth: Dp,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    ConfirmDialog(
        title = CourseDetailLogic.deleteConfirmTitle(courseName),
        body = CourseDetailLogic.deleteConfirmBody(scope),
        confirmText = CourseDetailLogic.TEXT_DELETE,
        cancelText = CourseDetailLogic.TEXT_CANCEL,
        destructive = true,
        dialogWidth = dialogWidth,
        onConfirm = onConfirm,
        onCancel = onCancel,
    )
}

/**
 * 「放弃修改？」确认框（★ 00 §8 必须补齐②：未保存备注脏标志的落地形态）。
 *
 * 只在「备注有未保存改动 + 按返回键」时出现；点「继续编辑」回到浮层继续改。
 */
@Composable
internal fun DiscardNoteDialog(
    dialogWidth: Dp,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    ConfirmDialog(
        title = CourseDetailLogic.TEXT_DISCARD_TITLE,
        body = CourseDetailLogic.TEXT_DISCARD_BODY,
        confirmText = CourseDetailLogic.TEXT_DISCARD_CONFIRM,
        cancelText = CourseDetailLogic.TEXT_DISCARD_CANCEL,
        destructive = true,
        dialogWidth = dialogWidth,
        onConfirm = onConfirm,
        onCancel = onCancel,
    )
}

/**
 * 对话框宽度（12 §2.4 / 04 §4.5）：三档。
 *
 * | 屏宽 | 宽 |
 * |---|---|
 * | ≥ 600dp | 480dp |
 * | < 360dp | 屏宽 × 0.92 |
 * | 其余 | 320dp（令牌 `dialogWidth`） |
 *
 * 480dp 档不在令牌里（`dialogWidth` 只有 320dp），用 `dialogWidth + statusbarOffset`
 * 之外的方式表达会引入魔法数，故这里按 04 §4.5 原文显式给出并注明来源。
 */
internal fun dialogWidthFor(screenWidthDp: Float): Dp = when {
    screenWidthDp >= 600f -> WIDE_DIALOG_WIDTH
    screenWidthDp < 360f -> (screenWidthDp * 0.92f).dp
    else -> Tokens.Dim.dialogWidth
}

/** 宽屏对话框宽 480dp（04 §4.5 居中对话框第三档，令牌未单列）。 */
private val WIDE_DIALOG_WIDTH: Dp = 480.dp

/** 对话框按钮最小宽 64dp（12 §2.4 / 04 §4.3，令牌未单列）。 */
private val DIALOG_BUTTON_MIN_WIDTH: Dp = 64.dp
