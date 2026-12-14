package com.workspace.timetable.ui.screens.todo.state

import com.workspace.timetable.ui.screens.todo.logic.TodoSettingKeys
import com.workspace.timetable.ui.screens.todo.logic.TodoSortMode

/**
 * 待办设置页（TodoSettingsRoute）的 UI 状态。
 *
 * 依据 32_待办设置.md：
 * - 三张卡：提醒（5 行）/ 待办列表（4 行）/ 时间轴（3 行）
 * - 每一项改动**即时落库**，本页没有「保存」「取消」按钮
 * - 读设置失败时全部项回落出厂默认，并在顶部显示「设置已重置为默认」横幅
 */
data class TodoSettingsUiState(
    /** 读设置失败（顶部横幅）。 */
    val loadFailed: Boolean = false,
    val reminder: ReminderSettings = ReminderSettings(),
    val list: ListSettings = ListSettings(),
    val timeline: TimelineSettings = TimelineSettings(),
    /** 通知权限三态。 */
    val permission: NotificationPermissionState = NotificationPermissionState(),
    /** 三条系统事实提示（互斥，只显示一条，优先级：渠道关闭 → 白名单 → 精确闹钟）。 */
    val systemHint: SystemHint? = null,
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
    val clearEnabled: Boolean get() = doneCount > 0

    /** 清除确认框标题：`清除 N 条已完成待办？`。 */
    val clearConfirmTitle: String get() = "清除 $doneCount 条已完成待办？"
}

/** 卡 1 提醒（5 行）。默认值与出厂种子逐项一致。 */
data class ReminderSettings(
    /** `reminder.master`，默认 true。 */
    val masterEnabled: Boolean = true,
    /** `reminder.noRingAfterStart`，默认 true。 */
    val noRingAfterStart: Boolean = true,
    /** `todo.defaultRemindAhead`，默认 15 分钟；四档 5/10/15/30。 */
    val defaultRemindAhead: Int = 15,
    /** `reminder.snoozeInterval`，默认 15 分钟；四档 5/10/15/30。 */
    val snoozeInterval: Int = 15,
) {
    /** 后三行是否可点：总开关打开时。关时置灰不可点、**不清值、不塌陷**。 */
    val childrenEnabled: Boolean get() = masterEnabled
}

/** 卡 2 待办列表（4 行）。 */
data class ListSettings(
    /** `todo.defaultSort`，默认 CREATED。 */
    val sortMode: TodoSortMode = TodoSortMode.CREATED,
    /** `todo.showDone`，默认 true。 */
    val showDone: Boolean = true,
    /** `todo.autoCollapse`，默认 true。 */
    val autoCollapse: Boolean = true,
)

/** 卡 3 时间轴（3 行）。 */
data class TimelineSettings(
    /** `todo.defaultTimelineHours`，默认 24；三档 6/12/24。 */
    val defaultTimelineHours: Int = 24,
    /** `todo.showNowLine`，默认 true。 */
    val showNowLine: Boolean = true,
    /** `todo.showCourseBlock`，默认 true。 */
    val showCourseBlock: Boolean = true,
)

/**
 * 通知权限三态。
 *
 * - `GRANTED` 已授予（成功色）
 * - `DENIED` 被拒（危险色）+ 单独一条更靠前的提示「提醒不会响，点此去系统设置开启」
 * - `NOT_ASKED` 未申请（三级文字色）
 *
 * 「被拒」提示与三条系统事实提示**互斥**。
 */
data class NotificationPermissionState(
    val status: PermissionStatus = PermissionStatus.NOT_ASKED,
    /** 是否已申请过（点击权限行时写 `notification.asked`）。 */
    val asked: Boolean = false,
) {
    /** 被拒时只显示这一条，不显示另外三条。 */
    val showDeniedHint: Boolean get() = status == PermissionStatus.DENIED
}

enum class PermissionStatus { GRANTED, DENIED, NOT_ASKED }

/** 三条系统事实提示（互斥）。 */
enum class SystemHint {
    /** 优先级 1：系统里「课程提醒」或「待办提醒」渠道被关。 */
    CHANNEL_CLOSED,

    /** 优先级 2：本应用未加入电池优化白名单。 */
    BATTERY_OPTIMIZATION,

    /** 优先级 3：精确闹钟权限未授予。 */
    EXACT_ALARM,
    ;

    val text: String
        get() = when (this) {
            CHANNEL_CLOSED -> "系统里「课程提醒」渠道被关闭"
            BATTERY_OPTIMIZATION -> "后台限制可能导致提醒延迟，建议加入电池优化白名单"
            EXACT_ALARM -> "精确提醒未授权，提醒可能偏差 10 分钟左右"
        }

    /** 只有精确闹钟那条用警示色，其余三级文字色。 */
    val isWarning: Boolean get() = this == EXACT_ALARM
}

/** 从设置映射解出本页状态（读失败时回落出厂默认）。 */
object TodoSettingsMapper {

    fun fromMap(map: Map<String, String>): TodoSettingsUiState = TodoSettingsUiState(
        loadFailed = false,
        reminder = ReminderSettings(
            masterEnabled = TodoSettingKeys.bool(map, TodoSettingKeys.REMINDER_MASTER),
            noRingAfterStart = TodoSettingKeys.bool(map, TodoSettingKeys.REMINDER_NO_RING_AFTER_START),
            defaultRemindAhead = TodoSettingKeys.remindAheadFromStored(
                map[TodoSettingKeys.TODO_DEFAULT_REMIND_AHEAD],
            ),
            snoozeInterval = TodoSettingKeys.snoozeFromStored(
                map[TodoSettingKeys.REMINDER_SNOOZE_INTERVAL],
            ),
        ),
        list = ListSettings(
            sortMode = TodoSortMode.fromStored(map[TodoSettingKeys.TODO_DEFAULT_SORT]),
            showDone = TodoSettingKeys.bool(map, TodoSettingKeys.TODO_SHOW_DONE),
            autoCollapse = TodoSettingKeys.bool(map, TodoSettingKeys.TODO_AUTO_COLLAPSE),
        ),
        timeline = TimelineSettings(
            defaultTimelineHours = TodoSettingKeys.timelineHoursFromStored(
                map[TodoSettingKeys.TODO_DEFAULT_TIMELINE_HOURS],
            ),
            showNowLine = TodoSettingKeys.bool(map, TodoSettingKeys.TODO_SHOW_NOW_LINE),
            showCourseBlock = TodoSettingKeys.bool(map, TodoSettingKeys.TODO_SHOW_COURSE_BLOCK),
        ),
    )

    /**
     * 读设置失败：全部项回落**出厂默认值**（与种子逐项一致）。
     *
     * 32 号文档第 9 节第 1 条：两套数不一致时，「重装一次」与「读库失败一次」会看到不同界面。
     */
    fun failed(): TodoSettingsUiState = TodoSettingsUiState(loadFailed = true)
}
