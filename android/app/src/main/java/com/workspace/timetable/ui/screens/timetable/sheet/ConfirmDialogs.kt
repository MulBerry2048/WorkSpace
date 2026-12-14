package com.workspace.timetable.ui.screens.timetable.sheet

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.common.ConfirmDialog
import com.workspace.timetable.ui.screens.timetable.logic.CourseDetailLogic

/**
 * 课表页的两种确认框（12 §2.4 / §3.3）。
 *
 * **统一走 `ui/common` 的 [ConfirmDialog]**，不再页内自造外壳：
 * eng-lead 明确要求「`confirmVerb` 无默认值，强制写动词，不许写『确定』」（05 §0 约定 5）。
 * 自造的外壳会绕过这条强制，所以这里只做「把业务语义翻译成一次 Common 调用」。
 *
 * 两种用途：
 * 1. **删除确认**（12 §3.3 第 6 行）：标题「删除「{课程名}」？」，正文随作用范围变化。
 *    破坏性态（危险色动词）+ 点遮罩不关闭（由 `ConfirmDialog` 的 `dangerous = true` 承担）。
 * 2. **放弃修改确认**（★ 00 §8 必须补齐②）：「备注有未保存改动 + 按返回键」时出现。
 */
@Composable
internal fun DeleteConfirmDialog(
    courseName: String,
    scope: CourseDetailLogic.Scope,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    ConfirmDialog(
        title = CourseDetailLogic.deleteConfirmTitle(courseName),
        body = CourseDetailLogic.deleteConfirmBody(scope),
        // 动词必须是「删除」，不许写「确定」（05 §0 约定 5）
        confirmVerb = CourseDetailLogic.TEXT_DELETE,
        onConfirm = onConfirm,
        onCancel = onCancel,
        dangerous = true,
        cancelText = CourseDetailLogic.TEXT_CANCEL,
    )
}

/** 「放弃修改？」确认框（★ 00 §8 必须补齐②：未保存备注脏标志的落地形态）。 */
@Composable
internal fun DiscardNoteDialog(
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    ConfirmDialog(
        title = CourseDetailLogic.TEXT_DISCARD_TITLE,
        body = CourseDetailLogic.TEXT_DISCARD_BODY,
        // 动词「放弃」而不是「确定」（05 §0 约定 5）
        confirmVerb = CourseDetailLogic.TEXT_DISCARD_CONFIRM,
        onConfirm = onConfirm,
        onCancel = onCancel,
        dangerous = true,
        cancelText = CourseDetailLogic.TEXT_DISCARD_CANCEL_EDIT,
    )
}

/**
 * 浮层最大高度：直接取运行时令牌（`RuntimeDims.sheetMaxHeight` = 屏高 × 0.88，下限 96dp）。
 *
 * 保留这个函数是为了让调用点不必知道 `RuntimeDims` 的存在；它**不产生任何数值**。
 */
@Composable
internal fun sheetMaxHeightOf(dimsHeight: Dp): Dp = dimsHeight
