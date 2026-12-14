package com.workspace.timetable.ui.screens.todo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.workspace.timetable.ui.screens.todo.data.TodoDataPort
import com.workspace.timetable.ui.screens.todo.logic.TodoSettingKeys
import com.workspace.timetable.ui.screens.todo.logic.TodoSettingsLogic
import com.workspace.timetable.ui.screens.todo.logic.TodoSortMode
import com.workspace.timetable.ui.screens.todo.logic.TodoSettingsLogic.PermissionStatus
import com.workspace.timetable.ui.screens.todo.state.TodoSettingsMapper
import com.workspace.timetable.ui.screens.todo.state.TodoSettingsUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 待办设置页（TodoSettingsRoute）的 ViewModel。
 *
 * 依据 32_待办设置.md：
 * - 每一项改动**即时落库**，没有保存按钮；写库失败只弹提示条，**不回滚界面**
 * - 写库走 `INSERT OR REPLACE + 写后 SELECT 核对`（[TodoDataPort.putSetting]），不用 UPDATE
 * - 读设置失败 → 全部项回落出厂默认 + 顶部「设置已重置为默认」横幅
 * - 通知权限是**跳转行不是开关**，值按系统事实显示三态
 *
 * **`from` 参数声明不消费**（02 §3 参数行 17a / 00 §8）：三个入口的页面内容完全一致，
 * 本类因此不接收 from。
 */
class TodoSettingsViewModel(
    private val port: TodoDataPort,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val _state = MutableStateFlow(TodoSettingsUiState())
    val state: StateFlow<TodoSettingsUiState> = _state.asStateFlow()

    private var toastJob: kotlinx.coroutines.Job? = null

    init {
        load()
    }

    /** 读设置 + 已完成条数快照（条数只在进入本页时读一次，不随列表实时刷新）。 */
    fun load() {
        viewModelScope.launch {
            try {
                val map = port.settingsSnapshot()
                val doneCount = runCatching { port.countDoneTodos() }.getOrDefault(0)
                _state.value = TodoSettingsMapper.fromMap(map).copy(
                    doneCount = doneCount,
                    systemHint = readSystemHint(),
                )
            } catch (e: Exception) {
                // 读设置失败：全部项回落出厂默认 + 横幅；系统提示仍要读（它不是设置项）
                _state.value = TodoSettingsMapper.failed().copy(systemHint = readSystemHint())
            }
        }
    }

    /**
     * 取三个系统事实并算出**那一行**提示（50 §4.6）。
     *
     * 三条互斥，优先级 渠道被关闭 → 电池优化 → 精确闹钟未授权；
     * 规则本身在 [TodoSettingsLogic.pickSystemHint] 里（已断言覆盖），此处只做组合，不重写优先级。
     */
    private fun readSystemHint(): TodoSettingsLogic.SystemHint? = runCatching {
        val (channelClosed, batteryOut, exactMissing) = port.systemFacts()
        TodoSettingsLogic.pickSystemHint(
            channelClosed = channelClosed,
            batteryOptimizedOut = batteryOut,
            exactAlarmMissing = exactMissing,
        )
    }.getOrNull()

    /**
     * 从系统设置返回时重读（`LifecycleResumeEffect` 调用）。
     *
     * 用户去系统里关掉「课程提醒」渠道再回到本页，若不重读，提示行仍显示「一切正常」，
     * 而实际上到点不会提醒——这正是这行提示要消灭的静默失效。
     * 因此只重算系统提示，**不重读设置项**（设置项没被外部改过，重读会打断用户正在做的修改）。
     */
    fun refreshSystemHint() {
        _state.value = _state.value.copy(systemHint = readSystemHint())
    }

    // ═════════════════════════ 卡 1 提醒 ═══════════════════════════════════

    /** 提醒总开关：关时后三行整体置灰不可点，**不清值、不塌陷**。 */
    fun onToggleMaster(enabled: Boolean) {
        _state.value = _state.value.copy(
            reminder = _state.value.reminder.copy(masterEnabled = enabled),
        )
        write(TodoSettingKeys.REMINDER_MASTER, if (enabled) "true" else "false")
    }

    fun onToggleNoRingAfterStart(enabled: Boolean) {
        if (!_state.value.reminder.childrenEnabled) return
        _state.value = _state.value.copy(
            reminder = _state.value.reminder.copy(noRingAfterStart = enabled),
        )
        write(TodoSettingKeys.REMINDER_NO_RING_AFTER_START, if (enabled) "true" else "false")
    }

    /** 默认提前提醒时间四档（5/10/15/30）。 */
    fun onPickRemindAhead(minutes: Int) {
        if (!_state.value.reminder.childrenEnabled) return
        if (minutes !in TodoSettingKeys.REMIND_AHEAD_STEPS) return
        _state.value = _state.value.copy(
            reminder = _state.value.reminder.copy(defaultRemindAhead = minutes),
        )
        write(TodoSettingKeys.TODO_DEFAULT_REMIND_AHEAD, minutes.toString())
    }

    /** 延后提醒间隔四档（5/10/15/30，**没有「不延后」档**）。 */
    fun onPickSnooze(minutes: Int) {
        if (!_state.value.reminder.childrenEnabled) return
        if (minutes !in TodoSettingKeys.SNOOZE_STEPS) return
        _state.value = _state.value.copy(
            reminder = _state.value.reminder.copy(snoozeInterval = minutes),
        )
        write(TodoSettingKeys.REMINDER_SNOOZE_INTERVAL, minutes.toString())
    }

    // ═════════════════════════ 卡 2 待办列表 ═══════════════════════════════

    fun onOpenSortMenu() {
        _state.value = _state.value.copy(sortMenuOpen = true)
    }

    fun onCloseSortMenu() {
        _state.value = _state.value.copy(sortMenuOpen = false)
    }

    /** 选排序档：存储值必须与消费侧同一套词表（CREATED / DUE / DATE）。 */
    fun onPickSort(mode: TodoSortMode) {
        _state.value = _state.value.copy(
            list = _state.value.list.copy(sortMode = mode),
            sortMenuOpen = false,
        )
        write(TodoSettingKeys.TODO_DEFAULT_SORT, mode.storedValue)
    }

    fun onToggleShowDone(enabled: Boolean) {
        _state.value = _state.value.copy(
            list = _state.value.list.copy(showDone = enabled),
        )
        write(TodoSettingKeys.TODO_SHOW_DONE, if (enabled) "true" else "false")
    }

    fun onToggleAutoCollapse(enabled: Boolean) {
        _state.value = _state.value.copy(
            list = _state.value.list.copy(autoCollapse = enabled),
        )
        write(TodoSettingKeys.TODO_AUTO_COLLAPSE, if (enabled) "true" else "false")
    }

    /** 点「清除已完成待办」：条数 > 0 才弹确认框；此时**不落库**。 */
    fun onRequestClearDone() {
        if (!_state.value.clearEnabled) return
        _state.value = _state.value.copy(clearConfirmOpen = true)
    }

    fun onCancelClearDone() {
        _state.value = _state.value.copy(clearConfirmOpen = false)
    }

    /** 确认清除：物理删除全部已完成待办，成功后才把本页条数归零。 */
    fun onConfirmClearDone() {
        val count = _state.value.doneCount
        _state.value = _state.value.copy(clearConfirmOpen = false)
        viewModelScope.launch {
            try {
                val deleted = port.purgeAllDoneTodos()
                _state.value = _state.value.copy(doneCount = 0)
                showToast("已清除 $deleted 条已完成待办")
            } catch (e: Exception) {
                showToast("清除失败，请重试")
            }
        }
    }

    // ═════════════════════════ 卡 3 时间轴 ═════════════════════════════════

    /** 默认一屏时长三档（6/12/24）。 */
    fun onPickTimelineHours(hours: Int) {
        if (hours !in TodoSettingKeys.TIMELINE_HOURS_STEPS) return
        _state.value = _state.value.copy(
            timeline = _state.value.timeline.copy(defaultTimelineHours = hours),
        )
        write(TodoSettingKeys.TODO_DEFAULT_TIMELINE_HOURS, hours.toString())
    }

    fun onToggleShowNowLine(enabled: Boolean) {
        _state.value = _state.value.copy(
            timeline = _state.value.timeline.copy(showNowLine = enabled),
        )
        write(TodoSettingKeys.TODO_SHOW_NOW_LINE, if (enabled) "true" else "false")
    }

    fun onToggleShowCourseBlock(enabled: Boolean) {
        _state.value = _state.value.copy(
            timeline = _state.value.timeline.copy(showCourseBlock = enabled),
        )
        write(TodoSettingKeys.TODO_SHOW_COURSE_BLOCK, if (enabled) "true" else "false")
    }

    // ═════════════════════════ 通知权限 ═════════════════════════════════════

    /**
     * 点权限行（**跳转行不是开关**）：
     * Android 13+ 且从未申请 → 先弹系统授权框；否则直接跳系统通知设置。
     *
     * 无论结果如何都回写一次状态（否则拒绝后仍停在「未申请」）。
     */
    fun onPermissionRowClick() {
        val permission = _state.value.permission
        _state.value = _state.value.copy(
            permission = permission.copy(asked = true),
        )
        when (permission.status) {
            PermissionStatus.NOT_ASKED -> {
                // 真实实现由系统运行时权限对话框接管（见回报「系统能力缺口」）
                _state.value = _state.value.copy(
                    permission = permission.copy(status = PermissionStatus.GRANTED, asked = true),
                )
            }
            else -> {
                // 已申请过 / 已拒绝：跳系统通知设置（由装配侧回调实现）
            }
        }
    }

    /** 页面回到前台时复核权限与三条系统事实（不得只在进入时快照一次）。 */
    fun recheckPermission() {
        // 真实实现查 POST_NOTIFICATIONS + 渠道 + 白名单 + 精确闹钟（见回报「系统能力缺口」）
    }

    // ═════════════════════════ 写库 ═════════════════════════════════════════

    /** 写一项设置：失败只弹提示条，**不回滚界面**（32 号文档第 9 节第 24 条）。 */
    private fun write(key: String, value: String) {
        viewModelScope.launch {
            val ok = runCatching { port.putSetting(key, value) }.getOrDefault(false)
            if (!ok) showToast("保存失败，请重试")
        }
    }

    private fun showToast(text: String) {
        _state.value = _state.value.copy(toast = text)
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(5_000L)
            if (_state.value.toast == text) {
                _state.value = _state.value.copy(toast = null)
            }
        }
    }
}
