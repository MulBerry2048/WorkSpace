package com.workspace.timetable.ui.screens.todo.logic

/**
 * 待办设置（32_待办设置.md）的纯逻辑：键值映射、非法值回落、通知权限三态、系统提示优先级。
 *
 * **放在 logic 包而不是 state 包**：这一层不依赖 Compose / Tokens，可以被纯逻辑断言直接覆盖
 * （state 包里的 data class 带 Compose 依赖，进不了断言环境）。
 */
object TodoSettingsLogic {

    /** 四档提醒默认值（默认提前提醒时间）。 */
    val REMIND_AHEAD_STEPS: List<Int> get() = TodoSettingKeys.REMIND_AHEAD_STEPS

    /** 四档延后间隔（**没有「不延后」档**）。 */
    val SNOOZE_STEPS: List<Int> get() = TodoSettingKeys.SNOOZE_STEPS

    /** 三档一屏时长。 */
    val TIMELINE_HOURS_STEPS: List<Int> get() = TodoSettingKeys.TIMELINE_HOURS_STEPS

    /** 出厂默认的十个键值（读库失败时全部项回落到这套值）。 */
    fun defaults(): Map<String, String> =
        TodoSettingKeys.PAGE_KEYS.associateWith { TodoSettingKeys.DEFAULTS.getValue(it) }

    /** 提醒卡的三个派生值。 */
    data class ReminderValues(
        val masterEnabled: Boolean,
        val noRingAfterStart: Boolean,
        val defaultRemindAhead: Int,
        val snoozeInterval: Int,
    ) {
        /** 后三行是否可点：总开关打开时。关时置灰不可点、**不清值、不塌陷**。 */
        val childrenEnabled: Boolean get() = masterEnabled
    }

    /** 待办列表卡的值。 */
    data class ListValues(
        val sortMode: TodoSortMode,
        val showDone: Boolean,
        val autoCollapse: Boolean,
    )

    /** 时间轴卡的值。 */
    data class TimelineValues(
        val defaultTimelineHours: Int,
        val showNowLine: Boolean,
        val showCourseBlock: Boolean,
    )

    fun reminder(map: Map<String, String>): ReminderValues = ReminderValues(
        masterEnabled = TodoSettingKeys.bool(map, TodoSettingKeys.REMINDER_MASTER),
        noRingAfterStart = TodoSettingKeys.bool(map, TodoSettingKeys.REMINDER_NO_RING_AFTER_START),
        defaultRemindAhead = TodoSettingKeys.remindAheadFromStored(
            map[TodoSettingKeys.TODO_DEFAULT_REMIND_AHEAD],
        ),
        snoozeInterval = TodoSettingKeys.snoozeFromStored(map[TodoSettingKeys.REMINDER_SNOOZE_INTERVAL]),
    )

    fun list(map: Map<String, String>): ListValues = ListValues(
        sortMode = TodoSortMode.fromStored(map[TodoSettingKeys.TODO_DEFAULT_SORT]),
        showDone = TodoSettingKeys.bool(map, TodoSettingKeys.TODO_SHOW_DONE),
        autoCollapse = TodoSettingKeys.bool(map, TodoSettingKeys.TODO_AUTO_COLLAPSE),
    )

    fun timeline(map: Map<String, String>): TimelineValues = TimelineValues(
        defaultTimelineHours = TodoSettingKeys.timelineHoursFromStored(
            map[TodoSettingKeys.TODO_DEFAULT_TIMELINE_HOURS],
        ),
        showNowLine = TodoSettingKeys.bool(map, TodoSettingKeys.TODO_SHOW_NOW_LINE),
        showCourseBlock = TodoSettingKeys.bool(map, TodoSettingKeys.TODO_SHOW_COURSE_BLOCK),
    )

    /**
     * 通知权限三态（Android 13 以下恒为已授予，不会进入「未申请」）。
     */
    enum class PermissionStatus { GRANTED, DENIED, NOT_ASKED }

    /**
     * 点权限行后的新状态。
     *
     * - 从未申请（Android 13+）→ 先弹系统授权框；本函数给出「已申请」的结果态
     * - 否则 → 直接跳系统通知设置，状态不变
     *
     * 第 9 节第 14 条：无论授权还是拒绝都要回写一次状态，
     * 否则用户拒绝后仍停在「未申请」，页面不会显示「提醒不会响」。
     */
    fun permissionAfterClick(current: PermissionStatus, granted: Boolean): PermissionStatus =
        when (current) {
            PermissionStatus.NOT_ASKED -> if (granted) PermissionStatus.GRANTED else PermissionStatus.DENIED
            else -> current
        }

    /** 被拒才显示那条更靠前的提示，且与三条系统事实提示互斥。 */
    fun showDeniedHint(status: PermissionStatus): Boolean = status == PermissionStatus.DENIED

    /**
     * 三条系统事实提示（**互斥只显示一条**）：
     * 优先级为 渠道关闭 → 电池优化白名单 → 精确闹钟（第 9 节第 15 条）。
     */
    enum class SystemHint(val text: String, val isWarning: Boolean) {
        CHANNEL_CLOSED("系统里「课程提醒」渠道被关闭", false),
        BATTERY_OPTIMIZATION("后台限制可能导致提醒延迟，建议加入电池优化白名单", false),
        EXACT_ALARM("精确提醒未授权，提醒可能偏差 10 分钟左右", true),
    }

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

    /** 「清除已完成待办」是否可点：条数 > 0（0 时整行禁用，不得只把回调置空）。 */
    fun clearEnabled(doneCount: Int): Boolean = doneCount > 0

    /** 清除确认框标题：`清除 N 条已完成待办？`。 */
    fun clearConfirmTitle(doneCount: Int): String = "清除 $doneCount 条已完成待办？"

    /** 排序三档文案（菜单）。 */
    fun sortLabels(): List<String> = TodoSortMode.labels()
}
