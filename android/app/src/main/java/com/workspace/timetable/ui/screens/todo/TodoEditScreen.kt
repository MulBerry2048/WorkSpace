package com.workspace.timetable.ui.screens.todo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import com.workspace.timetable.ui.screens.todo.logic.DeliverableRules
import com.workspace.timetable.ui.screens.todo.logic.RemindAheadSteps
import com.workspace.timetable.ui.screens.todo.state.DeliverableDraft
import com.workspace.timetable.ui.screens.todo.state.OwnerKind
import com.workspace.timetable.ui.screens.todo.state.TimeEnd
import com.workspace.timetable.ui.screens.todo.state.TodoEditUiState
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 待办编辑页（TodoEditRoute）。
 *
 * 六张卡：标题/地点、开始/结束、所属、交付物、提醒、备注 + 底部删除行（仅编辑模式）。
 * 顶栏左侧必须是 ✕ 而不是 ‹（31 号文档第 9 节第 32 条：✕ 的语义是「关闭表单」）。
 *
 * @param onExit 退出到上一页（保存成功 / 放弃修改 / 删除完成 / 撤销删除）
 */
@Composable
fun TodoEditScreen(
    viewModel: TodoEditViewModel,
    onExit: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val exit by viewModel.exit.collectAsStateWithLifecycle()

    LaunchedEffect(exit) {
        if (exit) {
            viewModel.consumeExit()
            onExit()
        }
    }

    // D38：系统返回键 / 返回手势必须与顶栏 ✕ 走同一条拦截（31 §9 第 33 条）。
    // 修复前本页**没有 `BackHandler`**：填了半屏待办手滑返回，内容直接丢失，
    // 而顶栏 ✕ 是会弹「放弃未保存的修改？」的——两条路径不一致。
    // 直接复用 `onRequestClose()`：它自己判 `dirty`，脏就弹三选一确认框，不脏才退出。
    // `enabled` 用 `state.dirty`：无改动时把返回交还给系统，行为与平时一致。
    androidx.activity.compose.BackHandler(enabled = state.dirty) {
        viewModel.onRequestClose()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage)
            // 状态栏让位（D14）：必须排在顶栏与滚动容器**之前**（40 §9 第 19 条）。
            //
            // 缺陷现象（eng-g-nav 早前实测）：修复前「保存」按钮 bounds 是
            // `[960,50][1036,105]`，整体落在状态栏（128px）区域内，点击被系统吞掉。
            // 修复后 bounds = `[960,178][1036,233]`，已在状态栏之下、可正常点。
            // 同簇的 `TodoScreen`（主页面）是同一缺陷，已在本次一并修。
            .statusBarsPadding(),
    ) {
        EditTopBar(
            title = state.title,
            canSave = state.canSave,
            onClose = viewModel::onRequestClose,
            onSave = viewModel::save,
        )

        if (state.completedBanner) {
            CompletedBanner(onMarkUndone = viewModel::onMarkUndone)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Tokens.Dim.space4),
        ) {
            Spacer(Modifier.height(Tokens.Dim.space3))
            BasicCard(state, viewModel)
            Spacer(Modifier.height(Tokens.Dim.gapCard))
            TimeCard(state, viewModel)
            Spacer(Modifier.height(Tokens.Dim.gapCard))
            OwnerCard(state, viewModel)
            Spacer(Modifier.height(Tokens.Dim.gapCard))
            DeliverableCard(state, viewModel)
            Spacer(Modifier.height(Tokens.Dim.gapCard))
            ReminderCard(state, viewModel)
            Spacer(Modifier.height(Tokens.Dim.gapCard))
            NoteCard(state, viewModel)
            if (state.editing) {
                Spacer(Modifier.height(Tokens.Dim.space3))
                DeleteTodoRow(onClick = viewModel::onRequestDeleteTodo)
            }
            Spacer(Modifier.height(Tokens.Dim.space6))
        }
    }

    TodoEditOverlays(
        state = state,
        viewModel = viewModel,
    )
}

/**
 * 六类浮层的挂载点（§3.3–§3.9）。
 *
 * 单独成函数而不是铺在主体里：主体负责表单，这里负责二级交互，
 * 两者生命周期独立（浮层开合不应引起表单重组重建）。
 */
@Composable
private fun TodoEditOverlays(state: TodoEditUiState, viewModel: TodoEditViewModel) {
    val overlays = state.overlays

    // 日期选择
    overlays.datePickerFor?.let { end ->
        TodoEditDatePicker(
            anchorDate = if (end == TimeEnd.START) state.times.startDate else state.times.endDate,
            today = state.times.startDate.ifEmpty { "" },
            title = "选择${timeEndLabel(end)}日期",
            onPick = { date ->
                if (end == TimeEnd.START) viewModel.onPickStartDate(date) else viewModel.onPickEndDate(date)
            },
            onDismiss = viewModel::onCloseOverlay,
        )
    }

    // 时间滚轮
    overlays.timePickerFor?.let {
        TodoEditTimePicker(
            hour = overlays.wheelHour,
            minute = overlays.wheelMinute,
            onWheelChange = viewModel::onWheelChange,
            onConfirm = viewModel::onConfirmWheel,
            onDismiss = viewModel::onCloseOverlay,
        )
    }

    // 提醒档位
    if (overlays.remindPicker) {
        TodoEditRemindPicker(
            selectedMinutes = state.reminder.aheadMinutes,
            onPick = viewModel::onPickRemindAhead,
            onDismiss = viewModel::onCloseRemindPicker,
        )
    }

    // 添加交付物
    if (overlays.addDeliverable) {
        TodoEditAddDeliverable(
            overlays = overlays,
            onNameChange = viewModel::onDeliverableNameChange,
            onKindChange = viewModel::onDeliverableKindChange,
            onConfirm = viewModel::onConfirmAddDeliverable,
            onCancel = viewModel::onCancelAddDeliverable,
        )
    }

    // 删除交付物确认（仅 id > 0 才弹）
    overlays.confirmDeleteDeliverableIndex?.let { index ->
        val draft = state.deliverables.getOrNull(index)
        TodoEditConfirmDialog(
            title = "删除这条交付物？",
            message = draft?.title,
            confirmText = "删除",
            confirmIsDanger = true,
            onConfirm = viewModel::onConfirmDeleteDeliverable,
            onCancel = viewModel::onCancelDeleteDeliverable,
        )
    }

    // 删除待办确认
    if (overlays.confirmDeleteTodo) {
        TodoEditConfirmDialog(
            title = "删除这条待办？",
            message = "删除后 5 秒内可撤销。",
            confirmText = "删除",
            confirmIsDanger = true,
            onConfirm = viewModel::onConfirmDeleteTodo,
            onCancel = viewModel::onCancelDeleteTodo,
        )
    }

    // 放弃未保存修改（三选一：保存 / 不保存 / 取消）
    if (overlays.discardConfirm) {
        TodoEditConfirmDialog(
            title = "放弃未保存的修改？",
            message = null,
            confirmText = "不保存",
            confirmIsDanger = true,
            onConfirm = viewModel::onDiscardChanges,
            onCancel = viewModel::onDismissDiscardConfirm,
            extraAction = "保存" to viewModel::onSaveAndReturn,
        )
    }

    // 删除后的撤销条
    if (state.undoBarVisible) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            TodoEditUndoBar(text = "已删除待办", onUndo = viewModel::onUndoDelete)
        }
    }
}

/** 顶栏：✕ + 居中标题 + 保存（可保存主色 / 不可保存禁用色）。 */
@Composable
private fun EditTopBar(
    title: String,
    canSave: Boolean,
    onClose: () -> Unit,
    onSave: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.topbarHeight)
                .padding(horizontal = Tokens.Dim.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(Tokens.Dim.touchMin)
                    .clip(CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                GlyphIcon(
                    glyph = Glyph.Close,
                    size = Tokens.Dim.iconMd,
                    tint = Tokens.Color.icon,
                    contentDescription = "关闭表单",
                )
            }
            Text(
                text = title,
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Box(
                modifier = Modifier
                    .heightIn(min = Tokens.Dim.touchMin)
                    .padding(horizontal = Tokens.Dim.space4)
                    .clickable(enabled = canSave, onClick = onSave),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "保存",
                    style = Tokens.Type.bodyMedium,
                    color = if (canSave) Tokens.Color.primary else Tokens.Color.textDisabled,
                    maxLines = 1,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.borderWidth)
                .background(Tokens.Color.divider),
        )
    }
}

/** 已完成灰条（仅编辑模式且该条已完成）：44dp + 1dp 分隔线。 */
@Composable
private fun CompletedBanner(onMarkUndone: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(Tokens.Color.bgSubtle)
                .padding(horizontal = Tokens.Dim.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "已完成",
                style = Tokens.Type.captionXs,
                color = Tokens.Color.textSecondary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "标记为未完成",
                style = Tokens.Type.captionXs,
                color = Tokens.Color.primary,
                modifier = Modifier
                    .clickable(onClick = onMarkUndone)
                    .padding(vertical = Tokens.Dim.space2),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.borderWidth)
                .background(Tokens.Color.divider),
        )
    }
}

/** 卡片外壳：左右 16dp 外边距、圆角 12dp、白底、1dp 描边、卡内左右 16dp。 */
@Composable
private fun EditCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.bgSurface)
            .border(Tokens.Dim.borderWidth, Tokens.Color.divider, RoundedCornerShape(Tokens.Dim.radiusMd))
            .padding(horizontal = Tokens.Dim.space4),
    ) {
        content()
    }
}

/** 卡内行间分割线：左右各缩进 16dp。 */
@Composable
private fun InnerDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(Tokens.Dim.borderWidth)
            .background(Tokens.Color.divider),
    )
}

// ═════════════════════════════ 卡 1：标题 / 地点 ═════════════════════════

@Composable
private fun BasicCard(state: TodoEditUiState, vm: TodoEditViewModel) {
    // 地点行键盘「完成」要清焦点、收键盘（D38，31 §6）。
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    EditCard {
        BasicTextField(
            value = state.basic.title,
            onValueChange = vm::onTitleChange,
            textStyle = Tokens.Type.body.merge(
                androidx.compose.ui.text.TextStyle(color = Tokens.Color.textPrimary),
            ),
            cursorBrush = SolidColor(Tokens.Color.primary),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.fieldHeight)
                .padding(vertical = Tokens.Dim.space3),
            decorationBox = { inner ->
                Box {
                    if (state.basic.title.isEmpty()) {
                        Text(
                            text = "要做什么",
                            style = Tokens.Type.body,
                            color = Tokens.Color.textTertiary,
                        )
                    }
                    inner()
                }
            },
        )
        InnerDivider()
        BasicTextField(
            value = state.basic.place,
            onValueChange = vm::onPlaceChange,
            textStyle = Tokens.Type.captionXs.merge(
                androidx.compose.ui.text.TextStyle(color = Tokens.Color.textPrimary),
            ),
            cursorBrush = SolidColor(Tokens.Color.primary),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            // D38：键盘「完成」必须清焦点、收键盘（31 §6 / 31 号文档 L108、L326）。
            // 修复前这里是 `{}`——地点输完按「完成」，键盘弹着不动、光标还在闪，
            // 看上去像没生效。原项目同一行是 `focusManager.clearFocus()`
            // （`TodoEditScreen.kt:374 + :397`）。用 `LocalFocusManager` 而不是自己存
            // `onFocusChanged` 的结果：那个对象不是稳定状态，存下来只会越用越乱。
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.fieldHeight)
                .padding(vertical = Tokens.Dim.space3),
            decorationBox = { inner ->
                Box {
                    if (state.basic.place.isEmpty()) {
                        Text(
                            text = "地点（选填）",
                            style = Tokens.Type.captionXs,
                            color = Tokens.Color.textTertiary,
                        )
                    }
                    inner()
                }
            },
        )
    }
}

// ═════════════════════════════ 卡 2：开始 / 结束 ═════════════════════════

@Composable
private fun TimeCard(state: TodoEditUiState, vm: TodoEditViewModel) {
    EditCard {
        TimeSegment(
            label = "开始",
            closedHint = "无开始时间",
            enabled = state.times.startEnabled,
            dateLabel = state.times.startDateLabel,
            timeLabel = state.times.startTimeLabel,
            onToggle = vm::onToggleStartEnabled,
            onDateClick = { vm.onOpenDatePicker(TimeEnd.START) },
            onTimeClick = { vm.onOpenTimePicker(TimeEnd.START) },
        )
        InnerDivider()
        TimeSegment(
            label = "结束",
            closedHint = "不设结束",
            enabled = state.times.endEnabled,
            dateLabel = state.times.endDateLabel,
            timeLabel = state.times.endTimeLabel,
            onToggle = vm::onToggleEndEnabled,
            onDateClick = { vm.onOpenDatePicker(TimeEnd.END) },
            onTimeClick = { vm.onOpenTimePicker(TimeEnd.END) },
        )
        if (state.times.shifted) {
            Text(
                text = "结束时间已顺延 1 小时",
                style = Tokens.Type.micro,
                color = Tokens.Color.warning,
                modifier = Modifier.padding(bottom = Tokens.Dim.space2),
            )
        }
        if (state.times.inverted) {
            Text(
                text = "结束时间不能早于开始时间",
                style = Tokens.Type.micro,
                color = Tokens.Color.danger,
                modifier = Modifier.padding(bottom = Tokens.Dim.space2),
            )
        }
    }
}

/**
 * 一段（开始 / 结束）。
 *
 * 开关关闭时两个胶囊**真的变灰不可点，但行仍在位、行高不变**（不塌陷），
 * 关闭态文案必须是「不设」。
 */
@Composable
private fun TimeSegment(
    label: String,
    closedHint: String,
    enabled: Boolean,
    dateLabel: String,
    timeLabel: String,
    onToggle: (Boolean) -> Unit,
    onDateClick: () -> Unit,
    onTimeClick: () -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = Tokens.Dim.space2)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = label, style = Tokens.Type.captionXs, color = Tokens.Color.textPrimary)
            if (!enabled) {
                Spacer(Modifier.width(Tokens.Dim.space2))
                Text(
                    text = closedHint,
                    style = Tokens.Type.micro,
                    color = Tokens.Color.textTertiary,
                )
            }
            Spacer(Modifier.weight(1f))
            TodoSwitch(checked = enabled, onCheckedChange = onToggle)
        }
        Spacer(Modifier.height(Tokens.Dim.space2))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TimeCapsule(
                text = dateLabel,
                enabled = enabled,
                width = Tokens.Dim.chipDateWidth,
                onClick = onDateClick,
            )
            Spacer(Modifier.width(Tokens.Dim.space2))
            TimeCapsule(
                text = timeLabel,
                enabled = enabled,
                width = Tokens.Dim.chipTimeWidth,
                onClick = onTimeClick,
            )
        }
    }
}

/** 胶囊：高 32dp、圆角 8dp、底色 bgSubtle；关闭态转禁用色。 */
@Composable
private fun TimeCapsule(text: String, enabled: Boolean, width: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(width)
            .height(Tokens.Dim.capsuleHeight)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .background(Tokens.Color.bgSubtle)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = Tokens.Type.captionXs,
            color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 开关：轨道 40×22dp、圆点 18dp、热区 48dp。定义在 TodoComponents.kt，三页共用。 */

// ═════════════════════════════ 卡 3：所属 ═════════════════════════════════

@Composable
private fun OwnerCard(state: TodoEditUiState, vm: TodoEditViewModel) {
    EditCard {
        Spacer(Modifier.height(Tokens.Dim.space2))
        Text(text = "所属", style = Tokens.Type.captionXs, color = Tokens.Color.textPrimary)
        Spacer(Modifier.height(Tokens.Dim.space2))
        Row(modifier = Modifier.fillMaxWidth()) {
            OwnerOption(
                label = "无",
                selected = state.owner.kind == OwnerKind.NONE,
                enabled = true,
                modifier = Modifier.weight(1f),
                onClick = vm::onSelectOwnerNone,
            )
            OwnerOption(
                label = "长期工程",
                selected = state.owner.kind == OwnerKind.PROJECT,
                enabled = state.projectCandidates.isNotEmpty(),
                modifier = Modifier.weight(1f),
                onClick = vm::onSelectOwnerProject,
            )
            OwnerOption(
                label = "重复计划日程",
                selected = state.owner.kind == OwnerKind.PLAN,
                enabled = state.planCandidates.isNotEmpty(),
                modifier = Modifier.weight(1f),
                onClick = vm::onSelectOwnerPlan,
            )
        }
        if (state.ownerInvalidated) {
            Text(
                text = "原归属项已被删除，保存后归属将变为「无」",
                style = Tokens.Type.micro,
                color = Tokens.Color.warning,
                modifier = Modifier.padding(top = Tokens.Dim.space1),
            )
        }
        when (state.owner.kind) {
            OwnerKind.PROJECT -> state.projectCandidates.forEach { candidate ->
                CandidateRow(
                    title = candidate.name,
                    selected = state.owner.projectId == candidate.id,
                    onClick = { vm.onPickProject(candidate.id) },
                )
            }
            OwnerKind.PLAN -> state.planCandidates.forEach { candidate ->
                CandidateRow(
                    title = candidate.title,
                    subtitle = candidate.subtitle,
                    selected = state.owner.planId == candidate.id,
                    onClick = { vm.onPickPlan(candidate.id) },
                )
            }
            OwnerKind.NONE -> Unit
        }
        Spacer(Modifier.height(Tokens.Dim.space2))
    }
}

@Composable
private fun OwnerOption(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .heightIn(min = Tokens.Dim.touchMin)
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .then(
                    if (selected) {
                        Modifier.background(Tokens.Color.primary)
                    } else {
                        Modifier.border(Tokens.Dim.borderWidth, Tokens.Color.border, CircleShape)
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(Tokens.Color.onAccent),
                )
            }
        }
        Spacer(Modifier.width(Tokens.Dim.space2))
        Text(
            text = label,
            style = Tokens.Type.captionXxs,
            color = when {
                !enabled -> Tokens.Color.textDisabled
                selected -> Tokens.Color.primary
                else -> Tokens.Color.textPrimary
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun CandidateRow(
    title: String,
    subtitle: String? = null,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = Tokens.Type.captionXs,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = Tokens.Type.micro,
                    color = Tokens.Color.textTertiary,
                    maxLines = 1,
                )
            }
        }
        if (selected) {
            GlyphIcon(
                glyph = Glyph.Check,
                size = Tokens.Dim.iconSm,
                tint = Tokens.Color.primary,
                contentDescription = null,
            )
        }
    }
}

// ═════════════════════════════ 卡 4：交付物 ═══════════════════════════════

@Composable
private fun DeliverableCard(state: TodoEditUiState, vm: TodoEditViewModel) {
    EditCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.touchMin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "交付物",
                style = Tokens.Type.captionXs,
                color = Tokens.Color.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Row(
                modifier = Modifier.clickable(onClick = vm::onOpenAddDeliverable),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlyphIcon(
                    glyph = Glyph.Plus,
                    size = Tokens.Dim.iconSm,
                    tint = Tokens.Color.primary,
                    contentDescription = null,
                )
                Spacer(Modifier.width(Tokens.Dim.space1))
                Text(text = "添加", style = Tokens.Type.captionXs, color = Tokens.Color.primary)
            }
        }
        // 0 条时只显示标题行与「添加」，不显示空态卡片
        state.deliverables.forEachIndexed { index, draft ->
            InnerDivider()
            DeliverableRow(
                draft = draft,
                onToggle = { vm.onToggleDeliverable(index) },
                onDelete = { vm.onRequestDeleteDeliverable(index) },
            )
        }
        Spacer(Modifier.height(Tokens.Dim.space2))
    }
}

/** 交付物行：勾选框 + 标题 + 类型标签 + 左滑删除（此处用行尾删除按钮表达同一入口）。 */
@Composable
private fun DeliverableRow(
    draft: DeliverableDraft,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TodoCheckBox(checked = draft.done, onToggle = onToggle)
        Text(
            text = draft.title,
            style = Tokens.Type.captionXs,
            color = if (draft.done) Tokens.Color.textTertiary else Tokens.Color.textPrimary,
            textDecoration = if (draft.done) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(Tokens.Dim.space2))
        DeliverableKindTag(kind = draft.kind)
        Spacer(Modifier.width(Tokens.Dim.space1))
        TodoIconHit(
            glyph = Glyph.Trash,
            contentDescription = "删除这条交付物",
            onClick = onDelete,
            tint = Tokens.Color.danger,
            size = Tokens.Dim.iconSm,
        )
    }
}

/** 类型标签：高 20dp、圆角 8dp、11sp；开始类主色浅底，结束类灰底。 */
@Composable
private fun DeliverableKindTag(kind: String) {
    val isEnd = kind == DeliverableRules.KIND_END
    Box(
        modifier = Modifier
            .height(20.dp)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .background(if (isEnd) Tokens.Color.bgSubtle else Tokens.Color.primarySoft)
            .padding(horizontal = Tokens.Dim.space2),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = DeliverableRules.kindLabel(kind),
            style = Tokens.Type.micro,
            color = if (isEnd) Tokens.Color.textSecondary else Tokens.Color.primary,
            maxLines = 1,
        )
    }
}

// ═════════════════════════════ 卡 5：提醒 ═════════════════════════════════

@Composable
private fun ReminderCard(state: TodoEditUiState, vm: TodoEditViewModel) {
    val reminder = state.reminder
    val enabled = reminder.enabled
    EditCard {
        // 提前行：即使当前是「不提醒」也必须可点（第 9 节第 20 条）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(onClick = vm::onOpenRemindPicker),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "提前",
                style = Tokens.Type.captionXs,
                color = Tokens.Color.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = reminder.aheadLabel,
                style = Tokens.Type.captionXs,
                color = if (enabled) Tokens.Color.textSecondary else Tokens.Color.textDisabled,
            )
            Spacer(Modifier.width(Tokens.Dim.space1))
            GlyphIcon(
                glyph = Glyph.ChevronRight,
                size = Tokens.Dim.iconSm,
                tint = Tokens.Color.textTertiary,
                contentDescription = null,
            )
        }
        InnerDivider()
        ReminderSwitchRow(
            title = "震动提醒",
            subtitle = reminder.vibrateSubtitle,
            checked = reminder.vibrate,
            enabled = enabled,
            onCheckedChange = vm::onToggleVibrate,
        )
        InnerDivider()
        ReminderSwitchRow(
            title = "闹铃提醒",
            subtitle = reminder.ringSubtitle,
            checked = reminder.ring,
            enabled = enabled,
            onCheckedChange = vm::onToggleRing,
        )
        InnerDivider()
        // 「开始后」三档分段
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "开始后",
                style = Tokens.Type.captionXs,
                color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
                modifier = Modifier.width(56.dp),
            )
            Row(
                modifier = Modifier
                    .height(Tokens.Dim.capsuleHeight)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                    .background(Tokens.Color.bgSubtle),
            ) {
                RemindAheadSteps.AFTER_START_OPTIONS.forEach { (value, label) ->
                    val selected = reminder.afterStart == value
                    Box(
                        modifier = Modifier
                            .height(Tokens.Dim.capsuleHeight)
                            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                            .background(if (selected) Tokens.Color.bgSurface else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable(enabled = enabled) { vm.onPickAfterStart(value) }
                            .padding(horizontal = Tokens.Dim.space2),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = Tokens.Type.captionXxs,
                            color = when {
                                !enabled -> Tokens.Color.textDisabled
                                selected -> Tokens.Color.primary
                                else -> Tokens.Color.textSecondary
                            },
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        // 附注行（不拦保存）
        val hint = RemindAheadSteps.hintLine(
            aheadMinutes = reminder.aheadMinutes,
            vibrate = reminder.vibrate,
            ring = reminder.ring,
            hasStartTime = state.times.startEnabled && state.times.startTime != null,
        )
        hint?.let {
            Text(
                text = it,
                style = Tokens.Type.micro,
                color = Tokens.Color.warning,
                modifier = Modifier.padding(bottom = Tokens.Dim.space2),
            )
        }
        Spacer(Modifier.height(Tokens.Dim.space2))
    }
}

/** 提醒渠道开关行：行最小高 72dp；提醒关闭时整行 40% 透明且不可点（不清值、不塌陷）。 */
@Composable
private fun ReminderSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .padding(vertical = Tokens.Dim.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = Tokens.Dim.space2),
        ) {
            Text(
                text = title,
                style = Tokens.Type.captionXs,
                color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
            )
            Text(
                text = subtitle,
                style = Tokens.Type.micro,
                color = if (enabled) Tokens.Color.textTertiary else Tokens.Color.textDisabled.copy(alpha = 0.4f),
                maxLines = 2,
            )
        }
        TodoSwitch(
            checked = checked,
            onCheckedChange = { if (enabled) onCheckedChange(it) },
        )
    }
}

// ═════════════════════════════ 卡 6：备注 ═════════════════════════════════

@Composable
private fun NoteCard(state: TodoEditUiState, vm: TodoEditViewModel) {
    EditCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "备注（选填）",
                style = Tokens.Type.micro,
                color = Tokens.Color.textTertiary,
                modifier = Modifier.weight(1f),
            )
            // 字数计数仅在聚焦时显示；达到上限转危险色
            if (state.note.focused) {
                Text(
                    text = state.note.countText,
                    style = Tokens.Type.micro,
                    color = if (state.note.countAtLimit) Tokens.Color.danger else Tokens.Color.textTertiary,
                )
            }
        }
        BasicTextField(
            value = state.note.text,
            onValueChange = vm::onNoteChange,
            textStyle = Tokens.Type.body.merge(
                androidx.compose.ui.text.TextStyle(color = Tokens.Color.textPrimary),
            ),
            cursorBrush = SolidColor(Tokens.Color.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Default),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.fieldHeightMultiline)
                .padding(vertical = Tokens.Dim.space2),
            decorationBox = { inner ->
                Box {
                    if (state.note.text.isEmpty()) {
                        Text(
                            text = "补充说明（选填）",
                            style = Tokens.Type.body,
                            color = Tokens.Color.textTertiary,
                        )
                    }
                    inner()
                }
            },
        )
        Spacer(Modifier.height(Tokens.Dim.space2))
    }
}

/** 底部删除行（仅编辑模式）：上方 1dp 分隔线 + 满宽 48dp 危险色文字。 */
@Composable
private fun DeleteTodoRow(onClick: () -> Unit) {
    Column {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.borderWidth)
                .background(Tokens.Color.divider),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "删除待办",
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.danger,
            )
        }
    }
}
