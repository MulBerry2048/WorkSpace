package com.workspace.timetable.ui.screens.todo.state

import com.workspace.timetable.ui.screens.todo.logic.DeliverableRules
import com.workspace.timetable.ui.screens.todo.logic.RemindAheadSteps
import com.workspace.timetable.ui.screens.todo.logic.TodoViewDate

/**
 * 待办编辑页（TodoEditRoute）的表单状态。
 *
 * 拆成多个小 state 类而不是一个巨型 data class：31 号文档六张卡 + 六类浮层，
 * 单类参数会远超 40 个的硬约束。
 */
data class TodoEditUiState(
    /** 编辑态判定：todoId > 0 且 mode == edit（02 §7.2）。 */
    val editing: Boolean = false,
    val loading: Boolean = false,
    /** 该条不存在（编辑态查不到）：退化为新建空表单，底部无删除行。 */
    val notFound: Boolean = false,
    /** 是否有未保存改动（决定 ✕ / 返回键是否弹「放弃未保存的修改？」）。 */
    val dirty: Boolean = false,
    /** 正在保存（防重入）。 */
    val saving: Boolean = false,
    /** 已完成灰条（编辑态且该条已完成）。 */
    val completedBanner: Boolean = false,
    val basic: BasicFields = BasicFields(),
    val times: TimeFields = TimeFields(),
    val owner: OwnerFields = OwnerFields(),
    val deliverables: List<DeliverableDraft> = emptyList(),
    val reminder: ReminderFields = ReminderFields(),
    val note: NoteFields = NoteFields(),
    val overlays: EditOverlays = EditOverlays(),
    /** 候选工程 / 计划。 */
    val projectCandidates: List<OwnerCandidate> = emptyList(),
    val planCandidates: List<PlanCandidate> = emptyList(),
    /** 原归属已被删除（编辑态且 id 在候选里找不到）。 */
    val ownerInvalidated: Boolean = false,
    /** 底部提示条。 */
    val toast: String? = null,
    /** 删除后的撤销条（停留本页 5 秒）。 */
    val undoBarVisible: Boolean = false,
) {
    /** 可保存：标题非空（去首尾空白）且时间未倒挂，且不在加载 / 保存中。 */
    val canSave: Boolean
        get() = !loading && !saving &&
            basic.title.trim().isNotEmpty() &&
            !times.inverted

    /** 页面标题：`添加待办` / `编辑待办`。 */
    val title: String get() = if (editing) "编辑待办" else "添加待办"
}

/** 卡 1：标题 / 地点。 */
data class BasicFields(
    val title: String = "",
    val place: String = "",
) {
    companion object {
        const val MAX_TITLE = 60
        const val MAX_PLACE = 40
    }
}

/**
 * 卡 2：开始 / 结束。
 *
 * 两个开关**独立**；任一关闭后胶囊变灰不可点，但**行仍在位、行高不变**（不塌陷）。
 * 关闭态胶囊文案必须是「不设」。
 */
data class TimeFields(
    val startEnabled: Boolean = false,
    val endEnabled: Boolean = false,
    /** 开始日期 `yyyy-MM-dd`。 */
    val startDate: String = "",
    val startTime: String? = null,
    val endDate: String = "",
    val endTime: String? = null,
    /** 结束时刻已顺延（黄字提示，不拦保存）。 */
    val shifted: Boolean = false,
    /** 时间倒挂（红字提示，拦保存）。 */
    val inverted: Boolean = false,
) {
    /** 开始胶囊文案：关闭态「不设」，否则 `11/11 周二`。 */
    val startDateLabel: String
        get() = if (startEnabled) TodoViewDate.capsuleText(startDate) else "不设"

    val endDateLabel: String
        get() = if (endEnabled) TodoViewDate.capsuleText(endDate) else "不设"

    /** 时间胶囊文案：关闭态「不设」；无值「设置时间」；有值 `HH:mm`。 */
    val startTimeLabel: String
        get() = when {
            !startEnabled -> "不设"
            startTime == null -> "设置时间"
            else -> startTime
        }

    val endTimeLabel: String
        get() = when {
            !endEnabled -> "不设"
            endTime == null -> "设置时间"
            else -> endTime
        }
}

/** 卡 3：所属（三选一互斥）。 */
data class OwnerFields(
    val kind: OwnerKind = OwnerKind.NONE,
    val projectId: Long? = null,
    val planId: Long? = null,
)

enum class OwnerKind { NONE, PROJECT, PLAN }

data class OwnerCandidate(val id: Long, val name: String)

data class PlanCandidate(val id: Long, val title: String, val subtitle: String)

/**
 * 卡 4：交付物草稿。
 *
 * 行的身份用**列表下标**（[DeliverableRules]），id = 0 表示本次会话新加。
 */
data class DeliverableDraft(
    val id: Long = 0L,
    val title: String,
    val kind: String,
    val done: Boolean = false,
) {
    /** 删除是否需要二次确认：id > 0（已落库）才需要。 */
    val needsConfirm: Boolean get() = DeliverableRules.needsConfirmBeforeDelete(id)
}

/**
 * 卡 5：提醒。
 *
 * 提醒关闭 = 档位「不提醒」（提前分钟 < 0），**没有独立的总开关**（第 9 节第 19 条）。
 */
data class ReminderFields(
    val aheadMinutes: Int = RemindAheadSteps.DEFAULT_MINUTES,
    val vibrate: Boolean = true,
    val ring: Boolean = true,
    val afterStart: String = RemindAheadSteps.DEFAULT_AFTER_START,
) {
    val enabled: Boolean get() = RemindAheadSteps.reminderEnabled(aheadMinutes)

    val aheadLabel: String get() = RemindAheadSteps.labelFor(aheadMinutes)

    /** 震动行副说明（四支互斥）。 */
    val vibrateSubtitle: String get() = RemindAheadSteps.vibrateSubtitle(aheadMinutes, afterStart)

    /** 闹铃行副说明（两支）。 */
    val ringSubtitle: String get() = RemindAheadSteps.ringSubtitle(afterStart)
}

/** 卡 6：备注。 */
data class NoteFields(
    val text: String = "",
    val focused: Boolean = false,
) {
    val countText: String get() = "${text.length}/500"

    /** 计数转危险色的判据：**大于等于**上限（输入侧已硬截断）。 */
    val countAtLimit: Boolean get() = text.length >= MAX_NOTE

    companion object {
        const val MAX_NOTE = 500
    }
}

/** 六类浮层。 */
data class EditOverlays(
    val datePickerFor: TimeEnd? = null,
    val timePickerFor: TimeEnd? = null,
    val remindPicker: Boolean = false,
    val addDeliverable: Boolean = false,
    val confirmDeleteDeliverableIndex: Int? = null,
    val discardConfirm: Boolean = false,
    val confirmDeleteTodo: Boolean = false,
    /** 时间滚轮暂存值（未点「保存」不写回）。 */
    val wheelHour: Int = 8,
    val wheelMinute: Int = 30,
    /** 添加交付物对话框的输入与类型。 */
    val newDeliverableName: String = "",
    val newDeliverableKind: String = "START",
) {
    /** 添加按钮是否可点：名称为非空（只有空白字符仍视为空）。 */
    val canAddDeliverable: Boolean get() = !DeliverableRules.isBlankName(newDeliverableName)
}

enum class TimeEnd { START, END }
