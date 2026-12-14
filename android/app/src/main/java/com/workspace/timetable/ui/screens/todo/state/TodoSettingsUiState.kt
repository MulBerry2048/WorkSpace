package com.workspace.timetable.ui.screens.todo.state

import com.workspace.timetable.ui.screens.todo.logic.TodoSettingKeys
import com.workspace.timetable.ui.screens.todo.logic.TodoSettingsLogic
import com.workspace.timetable.ui.screens.todo.logic.TodoSortMode

/**
 * 待办设置页（TodoSettingsRoute）的 UI 状态。
 *
 * 依据 32_待办设置.md：
 * - 三张卡：提醒（5 行）/ 待办列表（4 行）/ 时间轴（3 行）
 * - 每一项改动**即时落库**，本页没有「保存」「取消」按钮
 * - 读设置失败时全部项回落出厂默认，并在顶部显示「设置已重置为默认」横幅
 *
 * 映射与判定逻辑全在 [TodoSettingsLogic]（纯逻辑，可被断言覆盖）；本文件只装状态。
 */
data class TodoSettingsUiState(
    /** 读设置失败（顶部横幅）。 */
    val loadFailed: Boolean = false,
    val reminder: ReminderSettings = ReminderSettings(),
    val list: ListSettings = ListSettings(),
    val timeline: TimelineSettings = TimelineSettings(),
    /** 通知权限三态。 */
    val permission: NotificationPermissionState = NotificationPermissionState(),
    /** 三条系统事实提示（互斥，只显示一条）。 */
    val systemHint: TodoSettingsLogic.SystemHint? = null,
    /** 已完成待办条数（进入本页读一次快照，不随列表实时刷新）。 */
    val doneCount: Int = 0,
    /** 底部一次性提示条（5 秒）。 */
    val toast: String? = null,
    /** 默认排序下拉是否展开。 */
    val sortMenuOpen: Boolean = false,
    /** 清除已完成确认框是否打开。 */
    val clearConfirmOpen: Boolean = false,
) {
    /** 清除已完成行是否可点：条数 > 0（条数为 0 时整行禁用）。 */
    val clearEnabled: Boolean get() = TodoSettingsLogic.clearEnabled(doneCount)

    /** 清除确认框标题：`清除 N 条已完成待办？`。 */
    val clearConfirmTitle: String get() = TodoSettingsLogic.clearConfirmTitle(doneCount)
}

/** 卡 1 提醒（5 行）。默认值与出厂种子逐项一致。 */
data class ReminderSettings(
    val masterEnabled: Boolean = true,
    val noRingAfterStart: Boolean = true,
    val defaultRemindAhead: Int = 15,
    val snoozeInterval: Int = 15,
) {
    /** 后三行是否可点：总开关打开时。关时置灰不可点、**不清值、不塌陷**。 */
    val childrenEnabled: Boolean get() = masterEnabled
}

/** 卡 2 待办列表（4 行）。 */
data class ListSettings(
    val sortMode: TodoSortMode = TodoSortMode.CREATED,
    val showDone: Boolean = true,
    val autoCollapse: Boolean = true,
)

/** 卡 3 时间轴（3 行）。 */
data class TimelineSettings(
    val defaultTimelineHours: Int = 24,
    val showNowLine: Boolean = true,
    val showCourseBlock: Boolean = true,
)

/** 通知权限三态 + 是否已申请过。 */
data class NotificationPermissionState(
    val status: TodoSettingsLogic.PermissionStatus = TodoSettingsLogic.PermissionStatus.NOT_ASKED,
    val asked: Boolean = false,
) {
    /** 被拒时只显示那一条，不显示三条系统事实提示。 */
    val showDeniedHint: Boolean get() = TodoSettingsLogic.showDeniedHint(status)
}

/** 从设置映射解出本页状态（读失败时回落出厂默认）。 */
object TodoSettingsMapper {

    fun fromMap(map: Map<String, String>): TodoSettingsUiState {
        val reminder = TodoSettingsLogic.reminder(map)
        val list = TodoSettingsLogic.list(map)
        val timeline = TodoSettingsLogic.timeline(map)
        return TodoSettingsUiState(
            loadFailed = false,
            reminder = ReminderSettings(
                masterEnabled = reminder.masterEnabled,
                noRingAfterStart = reminder.noRingAfterStart,
                defaultRemindAhead = reminder.defaultRemindAhead,
                snoozeInterval = reminder.snoozeInterval,
            ),
            list = ListSettings(
                sortMode = list.sortMode,
                showDone = list.showDone,
                autoCollapse = list.autoCollapse,
            ),
            timeline = TimelineSettings(
                defaultTimelineHours = timeline.defaultTimelineHours,
                showNowLine = timeline.showNowLine,
                showCourseBlock = timeline.showCourseBlock,
            ),
        )
    }

    /**
     * 读设置失败：全部项回落**出厂默认值**（与种子逐项一致）。
     *
     * 32 号文档第 9 节第 1 条：两套数不一致时，「重装一次」与「读库失败一次」会看到不同界面。
     */
    fun failed(): TodoSettingsUiState = TodoSettingsUiState(loadFailed = true)

    /** 本页读写的 10 个键（供装配侧与核对用）。 */
    val pageKeys: List<String> get() = TodoSettingKeys.PAGE_KEYS
}
