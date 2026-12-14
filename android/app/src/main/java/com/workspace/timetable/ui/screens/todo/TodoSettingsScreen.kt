package com.workspace.timetable.ui.screens.todo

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import com.workspace.timetable.ui.screens.todo.logic.TodoSettingKeys
import com.workspace.timetable.ui.screens.todo.logic.TodoSortMode
import com.workspace.timetable.ui.screens.todo.state.PermissionStatus
import com.workspace.timetable.ui.screens.todo.state.SystemHint
import com.workspace.timetable.ui.screens.todo.state.TodoSettingsUiState
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 待办设置页（TodoSettingsRoute）。
 *
 * 三张卡：提醒（5 行）/ 待办列表（4 行）/ 时间轴（3 行）；每一项改动即时落库，**没有保存按钮**。
 *
 * 关键约束（32_待办设置.md 第 9 节）：
 * - 第 7 条：条数为 0 时「清除已完成待办」显示**禁用态**，不得只把回调置空
 * - 第 11 条：通知权限行是**跳转行不是开关**，值按系统事实显示三态、三色
 * - 第 15 条：三条系统事实提示**互斥只显示一条**，优先级渠道 → 白名单 → 精确闹钟
 * - 第 20、21、22 条：本页**不得**出现分割比滑块、顶栏存为默认、刻度显示间隔
 *
 * `from` 参数**声明不消费**：三个入口页面内容完全一致。
 */
@Composable
fun TodoSettingsScreen(
    viewModel: TodoSettingsViewModel,
    onBack: () -> Unit,
    onOpenSystemNotificationSettings: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage),
    ) {
        SettingsTopBar(onBack = onBack)
        state.toast?.let { SettingsToast(it) }
        if (state.loadFailed) {
            Text(
                text = "设置已重置为默认",
                style = Tokens.Type.captionXs,
                color = Tokens.Color.warning,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space1),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Tokens.Dim.space4),
        ) {
            Spacer(Modifier.height(Tokens.Dim.space4))
            ReminderSection(state, viewModel, onOpenSystemNotificationSettings)
            Spacer(Modifier.height(20.dp))
            ListSection(state, viewModel)
            Spacer(Modifier.height(20.dp))
            TimelineSection(state, viewModel)
            Spacer(Modifier.height(Tokens.Dim.space6))
        }
    }

    if (state.sortMenuOpen) {
        SortMenuSheet(
            current = state.list.sortMode,
            onPick = viewModel::onPickSort,
            onDismiss = viewModel::onCloseSortMenu,
        )
    }
    if (state.clearConfirmOpen) {
        ClearDoneConfirm(
            title = state.clearConfirmTitle,
            onConfirm = viewModel::onConfirmClearDone,
            onCancel = viewModel::onCancelClearDone,
        )
    }
}

/** 二级页顶栏：‹ + 居中标题，**右侧无任何动作控件**（第 21 条）。 */
@Composable
private fun SettingsTopBar(onBack: () -> Unit) {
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
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                GlyphIcon(
                    glyph = Glyph.Back,
                    size = Tokens.Dim.iconMd,
                    tint = Tokens.Color.icon,
                    contentDescription = "返回",
                )
            }
            Text(
                text = "待办设置",
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Spacer(Modifier.width(Tokens.Dim.touchMin))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.borderWidth)
                .background(Tokens.Color.divider),
        )
    }
}

/** 卡标题：12sp 中等、三级文字色，在容器外。 */
@Composable
private fun CardTitle(text: String) {
    Text(
        text = text,
        style = Tokens.Type.micro,
        color = Tokens.Color.textTertiary,
        modifier = Modifier.padding(start = 2.dp, bottom = Tokens.Dim.space1),
    )
}

/** 卡片容器：满宽减左右外边距、圆角 12dp、白底、**无描边**。 */
@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.bgSurface)
            .padding(horizontal = Tokens.Dim.space4),
    ) {
        content()
    }
}

@Composable
private fun RowDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(Tokens.Dim.borderWidth)
            .background(Tokens.Color.divider),
    )
}

// ═════════════════════════ 卡 1 提醒（5 行）═══════════════════════════════

@Composable
private fun ReminderSection(
    state: TodoSettingsUiState,
    vm: TodoSettingsViewModel,
    onOpenSystemNotificationSettings: () -> Unit,
) {
    val reminder = state.reminder
    CardTitle("提醒")
    SettingsCard {
        // 第 1 行：提醒总开关
        SettingSwitchRow(
            title = "提醒总开关",
            subtitle = null,
            checked = reminder.masterEnabled,
            enabled = true,
            onCheckedChange = vm::onToggleMaster,
        )
        RowDivider()
        // 第 2 行：开始之后不响铃提醒（全局）
        SettingSwitchRow(
            title = "开始之后不响铃提醒（全局）",
            subtitle = "所有课程、计划、待办统一生效",
            checked = reminder.noRingAfterStart,
            enabled = reminder.childrenEnabled,
            onCheckedChange = vm::onToggleNoRingAfterStart,
        )
        RowDivider()
        // 第 3 行：默认提前提醒时间（四档）
        CapsuleRow(
            title = "默认提前提醒时间",
            subtitle = "只影响新建待办；计划日程的默认提醒在计划日程设置里，两者互不影响",
            options = TodoSettingKeys.REMIND_AHEAD_STEPS.map { it to TodoSettingKeys.remindAheadLabel(it) },
            selectedValue = reminder.defaultRemindAhead,
            enabled = reminder.childrenEnabled,
            onPick = vm::onPickRemindAhead,
        )
        RowDivider()
        // 第 4 行：延后提醒间隔（四档）
        CapsuleRow(
            title = "延后提醒间隔",
            subtitle = null,
            options = TodoSettingKeys.SNOOZE_STEPS.map { it to TodoSettingKeys.snoozeLabel(it) },
            selectedValue = reminder.snoozeInterval,
            enabled = reminder.childrenEnabled,
            onPick = vm::onPickSnooze,
        )
        RowDivider()
        // 第 5 行：通知权限（跳转行，不是开关）
        PermissionRow(
            status = state.permission.status,
            onClick = {
                vm.onPermissionRowClick()
                onOpenSystemNotificationSettings()
            },
        )
        // 被拒提示与三条系统事实提示互斥
        when {
            state.permission.showDeniedHint -> HintLine(
                text = "提醒不会响，点此去系统设置开启",
                warning = true,
                onClick = onOpenSystemNotificationSettings,
            )
            state.systemHint != null -> HintLine(
                text = state.systemHint.text,
                warning = state.systemHint.isWarning,
                onClick = onOpenSystemNotificationSettings,
            )
        }
        Spacer(Modifier.height(Tokens.Dim.space2))
    }
}

/** 设置项行 + 开关：行最小高 56dp（带说明 72dp）。 */
@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = if (subtitle != null) 72.dp else 56.dp)
            .padding(vertical = Tokens.Dim.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = Tokens.Dim.space2)) {
            Text(
                text = title,
                style = Tokens.Type.captionXs,
                color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textTertiary,
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = Tokens.Type.captionXxs,
                    color = Tokens.Color.textTertiary,
                    maxLines = 2,
                )
            }
        }
        TodoSwitch(
            checked = checked,
            onCheckedChange = { if (enabled) onCheckedChange(it) },
        )
    }
}

/** 标题 + 可选说明 + 四档胶囊（禁用时整组不可点，不清值不塌陷）。 */
@Composable
private fun CapsuleRow(
    title: String,
    subtitle: String?,
    options: List<Pair<Int, String>>,
    selectedValue: Int,
    enabled: Boolean,
    onPick: (Int) -> Unit,
) {
    Column(modifier = Modifier.padding(vertical = Tokens.Dim.space2)) {
        Text(
            text = title,
            style = Tokens.Type.captionXs,
            color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
        )
        subtitle?.let {
            Text(
                text = it,
                style = Tokens.Type.captionXxs,
                color = Tokens.Color.textTertiary,
                maxLines = 2,
            )
        }
        Spacer(Modifier.height(Tokens.Dim.space2))
        Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space1)) {
            options.forEach { (value, label) ->
                val selected = value == selectedValue
                Box(
                    modifier = Modifier
                        .height(Tokens.Dim.capsuleHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .background(
                            when {
                                !enabled -> Tokens.Color.bgSubtle
                                selected -> Tokens.Color.primary
                                else -> Tokens.Color.bgSubtle
                            },
                        )
                        .clickable(enabled = enabled) { onPick(value) }
                        .padding(horizontal = Tokens.Dim.space3),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = Tokens.Type.captionXxs,
                        color = when {
                            !enabled -> Tokens.Color.textDisabled
                            selected -> Tokens.Color.onAccent
                            else -> Tokens.Color.textSecondary
                        },
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 通知权限行：值三态三色 + 箭头（跳转行不是开关）。 */
@Composable
private fun PermissionRow(status: PermissionStatus, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "通知权限",
            style = Tokens.Type.captionXs,
            color = Tokens.Color.textPrimary,
            modifier = Modifier.weight(1f),
        )
        val (label, color) = when (status) {
            PermissionStatus.GRANTED -> "已授予" to Tokens.Color.success
            PermissionStatus.DENIED -> "被拒" to Tokens.Color.danger
            PermissionStatus.NOT_ASKED -> "未申请" to Tokens.Color.textTertiary
        }
        Text(text = label, style = Tokens.Type.captionXxs, color = color, maxLines = 1)
        Spacer(Modifier.width(Tokens.Dim.space1))
        GlyphIcon(
            glyph = Glyph.ChevronRight,
            size = Tokens.Dim.iconSm,
            tint = Tokens.Color.textTertiary,
            contentDescription = null,
        )
    }
}

/** 只读提示行：12sp，整行可点跳系统设置。 */
@Composable
private fun HintLine(text: String, warning: Boolean, onClick: () -> Unit) {
    Text(
        text = text,
        style = Tokens.Type.captionXxs,
        color = if (warning) Tokens.Color.warning else Tokens.Color.textTertiary,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Tokens.Dim.space1),
    )
}

// ═════════════════════════ 卡 2 待办列表（4 行）═══════════════════════════

@Composable
private fun ListSection(state: TodoSettingsUiState, vm: TodoSettingsViewModel) {
    val list = state.list
    CardTitle("待办列表")
    SettingsCard {
        // 第 1 行：默认排序（就地展开 ▾，不是跳页 ›）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(onClick = vm::onOpenSortMenu),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "默认排序",
                style = Tokens.Type.captionXs,
                color = Tokens.Color.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = list.sortMode.label,
                style = Tokens.Type.captionXxs,
                color = Tokens.Color.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(Tokens.Dim.space1))
            GlyphIcon(
                glyph = Glyph.ChevronDownSmall,
                size = Tokens.Dim.iconSm,
                tint = Tokens.Color.textTertiary,
                contentDescription = null,
            )
        }
        RowDivider()
        SettingSwitchRow(
            title = "显示已完成",
            subtitle = null,
            checked = list.showDone,
            enabled = true,
            onCheckedChange = vm::onToggleShowDone,
        )
        RowDivider()
        SettingSwitchRow(
            title = "已完成自动折叠",
            subtitle = null,
            checked = list.autoCollapse,
            enabled = true,
            onCheckedChange = vm::onToggleAutoCollapse,
        )
        RowDivider()
        // 第 4 行：清除已完成待办（条数 = 0 时整行禁用）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clickable(enabled = state.clearEnabled, onClick = vm::onRequestClearDone),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "清除已完成待办",
                style = Tokens.Type.captionXs,
                color = if (state.clearEnabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${state.doneCount} 条",
                style = Tokens.Type.captionXxs,
                color = if (state.clearEnabled) Tokens.Color.textTertiary else Tokens.Color.textDisabled,
                maxLines = 1,
            )
            Spacer(Modifier.width(Tokens.Dim.space1))
            // 箭头仍画但不响应
            GlyphIcon(
                glyph = Glyph.ChevronRight,
                size = Tokens.Dim.iconSm,
                tint = if (state.clearEnabled) Tokens.Color.textTertiary else Tokens.Color.textDisabled,
                contentDescription = null,
            )
        }
        Spacer(Modifier.height(Tokens.Dim.space2))
    }
}

// ═════════════════════════ 卡 3 时间轴（3 行）═════════════════════════════

@Composable
private fun TimelineSection(state: TodoSettingsUiState, vm: TodoSettingsViewModel) {
    val timeline = state.timeline
    CardTitle("时间轴")
    SettingsCard {
        CapsuleRow(
            title = "默认一屏时长",
            subtitle = null,
            options = TodoSettingKeys.TIMELINE_HOURS_STEPS.map {
                it to TodoSettingKeys.timelineHoursLabel(it)
            },
            selectedValue = timeline.defaultTimelineHours,
            enabled = true,
            onPick = vm::onPickTimelineHours,
        )
        RowDivider()
        SettingSwitchRow(
            title = "显示当前时间红线",
            subtitle = null,
            checked = timeline.showNowLine,
            enabled = true,
            onCheckedChange = vm::onToggleShowNowLine,
        )
        RowDivider()
        SettingSwitchRow(
            title = "时间轴显示课程块",
            subtitle = null,
            checked = timeline.showCourseBlock,
            enabled = true,
            onCheckedChange = vm::onToggleShowCourseBlock,
        )
        Spacer(Modifier.height(Tokens.Dim.space2))
    }
}

// ═════════════════════════ 浮层 ═══════════════════════════════════════════

/** 默认排序下拉：三行菜单，选中项主色。 */
@Composable
private fun SortMenuSheet(
    current: TodoSortMode,
    onPick: (TodoSortMode) -> Unit,
    onDismiss: () -> Unit,
) {
    // 朴素实现：底部弹层承载（锚定下拉的位置计算依赖上层布局，见回报「控件缺口」）
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgScrim)
            .clickable(onClick = onDismiss),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = Tokens.Dim.menuMaxHeight)
                .background(Tokens.Color.bgSurface)
                .clickable(enabled = false) { },
        ) {
            TodoSortMode.entries.forEach { mode ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clickable { onPick(mode) }
                        .padding(horizontal = Tokens.Dim.space4),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = mode.label,
                        style = Tokens.Type.captionXs,
                        color = if (mode == current) Tokens.Color.primary else Tokens.Color.textPrimary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 清除已完成确认框：标题含具体条数 + 「此操作不可撤销」+ 取消/清除。 */
@Composable
private fun ClearDoneConfirm(title: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgScrim)
            .clickable(onClick = onCancel),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(Tokens.Dim.dialogWidth)
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space4)
                .clickable(enabled = false) { },
        ) {
            Text(
                text = title,
                style = Tokens.Type.dialogTitle,
                color = Tokens.Color.textPrimary,
            )
            Spacer(Modifier.height(Tokens.Dim.space2))
            Text(
                text = "此操作不可撤销。",
                style = Tokens.Type.captionXs,
                color = Tokens.Color.textSecondary,
            )
            Spacer(Modifier.height(Tokens.Dim.space4))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Box(
                    modifier = Modifier
                        .height(Tokens.Dim.dialogButtonHeight)
                        .clickable(onClick = onCancel)
                        .padding(horizontal = Tokens.Dim.space3),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "取消", style = Tokens.Type.captionXs, color = Tokens.Color.textSecondary)
                }
                Box(
                    modifier = Modifier
                        .height(Tokens.Dim.dialogButtonHeight)
                        .clickable(onClick = onConfirm)
                        .padding(horizontal = Tokens.Dim.space3),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "清除", style = Tokens.Type.captionXs, color = Tokens.Color.danger)
                }
            }
        }
    }
}

/** 一次性提示条（5 秒）。 */
@Composable
private fun SettingsToast(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space2)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .background(Tokens.Color.bgPressed)
            .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space2),
    ) {
        Text(text = text, style = Tokens.Type.captionXs, color = Tokens.Color.onAccent)
    }
}

/** 三条系统事实提示的优先级选择（供装配侧或测试调用）。 */
fun pickSystemHint(
    channelClosed: Boolean,
    batteryOptimizedOut: Boolean,
    exactAlarmMissing: Boolean,
): SystemHint? = when {
    channelClosed -> SystemHint.CHANNEL_CLOSED
    batteryOptimizedOut -> SystemHint.BATTERY_OPTIMIZATION
    exactAlarmMissing -> SystemHint.EXACT_ALARM
    else -> null
}
