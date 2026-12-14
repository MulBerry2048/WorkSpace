package com.workspace.timetable.ui.screens.todo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.TodoEntity
import com.workspace.timetable.ui.screens.todo.data.TodoDataPort
import com.workspace.timetable.ui.screens.todo.logic.DeliverableRules
import com.workspace.timetable.ui.screens.todo.logic.PlanSummary
import com.workspace.timetable.ui.screens.todo.logic.RemindAheadSteps
import com.workspace.timetable.ui.screens.todo.logic.TodoTimeText
import com.workspace.timetable.ui.screens.todo.logic.TodoViewDate
import com.workspace.timetable.ui.screens.todo.state.BasicFields
import com.workspace.timetable.ui.screens.todo.state.DeliverableDraft
import com.workspace.timetable.ui.screens.todo.state.EditOverlays
import com.workspace.timetable.ui.screens.todo.state.NoteFields
import com.workspace.timetable.ui.screens.todo.state.OwnerCandidate
import com.workspace.timetable.ui.screens.todo.state.OwnerFields
import com.workspace.timetable.ui.screens.todo.state.OwnerKind
import com.workspace.timetable.ui.screens.todo.state.PlanCandidate
import com.workspace.timetable.ui.screens.todo.state.ReminderFields
import com.workspace.timetable.ui.screens.todo.state.TimeEnd
import com.workspace.timetable.ui.screens.todo.state.TimeFields
import com.workspace.timetable.ui.screens.todo.state.TodoEditUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 待办编辑页（TodoEditRoute）的 ViewModel。
 *
 * ## 路由参数消费（02 §3 参数行 11a–11d）
 *
 * - `todoId` > 0 = 编辑态（11a，**要消费**）
 * - `mode`：`create` / `edit`（11b）。编辑态判定以 `todoId > 0` 为准，
 *   两者矛盾（mode=edit 但 todoId=0）时按新建处理（02 §7.2）
 * - `defaultDate`：空串或解析失败 = 今天（11c，**要消费**）
 * - `ownerProjectId`：新建时自动挂该工程（11d，**要消费**）
 *
 * ## 保存（31 号文档 §5.1 / 第 9 节第 10、15、34 条）
 *
 * - 所属日期：开始开关开 → 开始日期；关 → **原所属日期**（编辑态）→ 路由默认日期 → 今天
 * - 待办 + 交付物**同事务**保存；从工程页新建时补写 `project_item`
 * - 保存必须防重入
 */
class TodoEditViewModel(
    private val port: TodoDataPort,
    private val route: TodoEditParams,
    private val clock: () -> Long = System::currentTimeMillis,
    private val nowProvider: () -> LocalDate = { LocalDate.now() },
) : ViewModel() {

    private val _state = MutableStateFlow(TodoEditUiState())
    val state: StateFlow<TodoEditUiState> = _state.asStateFlow()

    /** 退出信号（页面侧消费一次后返回上一页）。 */
    private val _exit = MutableStateFlow(false)
    val exit: StateFlow<Boolean> = _exit.asStateFlow()

    /** 编辑态原值（用于沿用 createdAt / sortIndex / doneAt / 原所属日期）。 */
    private var original: TodoEntity? = null

    private var undoTodoId: Long = 0L
    private var undoStash: List<DeliverableEntity> = emptyList()

    init {
        val editing = route.todoId > 0L
        val defaultDate = resolveDefaultDate(route.defaultDate)
        val today = TodoViewDate.format(nowProvider())
        _state.value = _state.value.copy(
            editing = editing,
            loading = editing,
            times = TimeFields(
                startDate = defaultDate,
                endDate = defaultDate,
                startEnabled = false,
                endEnabled = false,
            ),
        )
        loadCandidates()
        if (editing) loadExisting(route.todoId) else initNew(defaultDate, route.ownerProjectId)
        // today 只用于兜底（resolveDefaultDate 已处理）
        @Suppress("UNUSED_VARIABLE") val unusedToday = today
    }

    /** 11c：`defaultDate` 空串或解析失败 = 今天。 */
    private fun resolveDefaultDate(raw: String): String {
        TodoViewDate.parse(raw)?.let { return TodoViewDate.format(it) }
        return TodoViewDate.format(nowProvider())
    }

    private fun loadCandidates() {
        viewModelScope.launch {
            val projects = runCatching { port.getAllProjects() }.getOrDefault(emptyList())
            val plans = runCatching {
                port.getActivePlanRules(TodoViewDate.format(nowProvider()))
            }.getOrDefault(emptyList())
            _state.value = _state.value.copy(
                projectCandidates = projects.map { OwnerCandidate(it.id, it.name) },
                planCandidates = plans.map {
                    PlanCandidate(
                        id = it.id,
                        title = it.title,
                        subtitle = PlanSummary.line(
                            freq = it.freq,
                            byDay = parseByDay(it.byDay),
                            monthDay = it.monthDay ?: 0,
                            yearMonth = it.yearMonth ?: 0,
                            startTime = it.startTime,
                        ),
                    )
                },
            )
        }
    }

    private fun parseByDay(raw: String): List<Int> =
        raw.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }

    /** 新建态初始化：11d 的 `ownerProjectId` 命中某工程时，所属 = 长期工程并选中它。 */
    private fun initNew(defaultDate: String, ownerProjectId: Long) {
        _state.value = _state.value.copy(
            loading = false,
            times = _state.value.times.copy(startDate = defaultDate, endDate = defaultDate),
        )
        if (ownerProjectId <= 0L) return
        viewModelScope.launch {
            val match = runCatching {
                port.getAllProjects().firstOrNull { it.id == ownerProjectId }
            }.getOrNull() ?: return@launch
            _state.value = _state.value.copy(
                owner = OwnerFields(kind = OwnerKind.PROJECT, projectId = match.id),
            )
        }
    }

    /** 编辑态回填（31 号文档 §6.4）。 */
    private fun loadExisting(id: Long) {
        viewModelScope.launch {
            val entity = runCatching { port.getTodo(id) }.getOrNull()
            if (entity == null) {
                // 该 id 查不到：退化为新建空表单，底部无删除行
                _state.value = _state.value.copy(loading = false, editing = false, notFound = true)
                return@launch
            }
            original = entity
            val deliverables = runCatching { port.getDeliverables(id) }.getOrDefault(emptyList())
            val startTime = TodoTimeText.formatTime(entity.startAt)
            val endTime = TodoTimeText.formatTime(entity.endAt)
            val ownerDate = TodoViewDate.parse(entity.ownerDate)?.let { TodoViewDate.format(it) }
                ?: TodoViewDate.format(nowProvider())
            _state.value = _state.value.copy(
                loading = false,
                editing = true,
                completedBanner = entity.done,
                basic = BasicFields(title = entity.title, place = entity.place.orEmpty()),
                times = TimeFields(
                    startEnabled = startTime != null,
                    endEnabled = endTime != null,
                    startDate = ownerDate,
                    startTime = startTime,
                    endDate = ownerDate,
                    endTime = endTime,
                ),
                deliverables = deliverables.map {
                    DeliverableDraft(
                        id = it.id,
                        title = it.title,
                        kind = it.kind ?: DeliverableRules.KIND_START,
                        done = it.done,
                    )
                },
                reminder = ReminderFields(
                    aheadMinutes = RemindAheadSteps.minutesFromStored(
                        entity.remindMode, entity.remindAheadMin,
                    ),
                    vibrate = entity.remindVibrate,
                    ring = entity.remindRing,
                    afterStart = mapAfterStartFromStored(entity.afterStartPolicy),
                ),
                note = NoteFields(text = entity.note.orEmpty()),
            )
            applyOwnerFromEntity(entity)
        }
    }

    /** `CONTINUE / VIBRATE_ONLY / SILENT` ↔ 界面三档 `REMIND / VIBRATE_ONLY / NONE`。 */
    private fun mapAfterStartFromStored(raw: String): String = when (raw) {
        "CONTINUE" -> "REMIND"
        "SILENT" -> "NONE"
        else -> "VIBRATE_ONLY"
    }

    private fun mapAfterStartToStored(ui: String): String = when (ui) {
        "REMIND" -> "CONTINUE"
        "NONE" -> "SILENT"
        else -> "VIBRATE_ONLY"
    }

    /** 归属回填：id 在候选里找不到时显示「无」并出现归属失效提示（第 9 节第 36 条）。 */
    private fun applyOwnerFromEntity(entity: TodoEntity) {
        viewModelScope.launch {
            val projects = _state.value.projectCandidates
            val plans = _state.value.planCandidates
            val projectId = entity.projectId
            val planId = entity.planRuleId
            when {
                projectId != null && projects.any { it.id == projectId } ->
                    _state.value = _state.value.copy(
                        owner = OwnerFields(OwnerKind.PROJECT, projectId = projectId),
                    )
                planId != null && plans.any { it.id == planId } ->
                    _state.value = _state.value.copy(
                        owner = OwnerFields(OwnerKind.PLAN, planId = planId),
                    )
                projectId != null || planId != null ->
                    _state.value = _state.value.copy(
                        owner = OwnerFields(OwnerKind.NONE),
                        ownerInvalidated = true,
                    )
                else -> _state.value = _state.value.copy(owner = OwnerFields(OwnerKind.NONE))
            }
        }
    }

    // ═════════════════════════ 卡 1：标题 / 地点 ═══════════════════════════

    fun onTitleChange(value: String) {
        val clipped = value.take(BasicFields.MAX_TITLE) // 第 61 个字符起被丢弃，不报错
        _state.value = _state.value.copy(
            basic = _state.value.basic.copy(title = clipped),
            dirty = true,
        )
    }

    fun onPlaceChange(value: String) {
        val clipped = value.take(BasicFields.MAX_PLACE)
        _state.value = _state.value.copy(
            basic = _state.value.basic.copy(place = clipped),
            dirty = true,
        )
    }

    // ═════════════════════════ 卡 2：开始 / 结束 ═══════════════════════════

    fun onToggleStartEnabled(enabled: Boolean) {
        val times = _state.value.times
        _state.value = _state.value.copy(
            // 关 → 清空开始时刻，日期保留（31 §3.4 关键约束）
            times = times.copy(startEnabled = enabled, startTime = if (enabled) times.startTime else null, shifted = false),
            dirty = true,
        )
        revalidateTimes()
    }

    fun onToggleEndEnabled(enabled: Boolean) {
        val times = _state.value.times
        val startDate = TodoViewDate.parse(times.startDate)
        val endDate = TodoViewDate.parse(times.endDate)
        val syncedEndDate = if (
            enabled && startDate != null && endDate != null && endDate.isBefore(startDate)
        ) {
            times.startDate // 结束日期早于开始日期时同步为开始日期
        } else {
            times.endDate
        }
        _state.value = _state.value.copy(
            times = times.copy(
                endEnabled = enabled,
                endTime = if (enabled) times.endTime else null,
                endDate = syncedEndDate,
                shifted = false,
            ),
            dirty = true,
        )
        revalidateTimes()
    }

    fun onPickStartDate(date: String) {
        val normalized = TodoViewDate.parse(date)?.let { TodoViewDate.format(it) } ?: return
        val times = _state.value.times
        val endDate = TodoViewDate.parse(times.endDate)
        val newStart = TodoViewDate.parse(normalized)
        val syncedEnd = if (
            endDate != null && newStart != null && endDate.isBefore(newStart)
        ) {
            normalized // 若结束日期早于新开始日期，结束日期同步
        } else {
            times.endDate
        }
        _state.value = _state.value.copy(
            times = times.copy(startDate = normalized, endDate = syncedEnd, shifted = false),
            overlays = _state.value.overlays.copy(datePickerFor = null),
            dirty = true,
        )
        revalidateTimes()
    }

    fun onPickEndDate(date: String) {
        val normalized = TodoViewDate.parse(date)?.let { TodoViewDate.format(it) } ?: return
        _state.value = _state.value.copy(
            times = _state.value.times.copy(endDate = normalized, shifted = false),
            overlays = _state.value.overlays.copy(datePickerFor = null),
            dirty = true,
        )
        revalidateTimes()
    }

    /**
     * 选开始时刻：若因此导致结束不晚于开始，自动把结束 +1 小时并标记顺延（不拦保存）。
     */
    fun onPickStartTime(hour: Int, minute: Int) {
        val value = TodoTimeText.formatMinutes(hour * 60 + minute)
        val times = _state.value.times
        val startMinute = hour * 60 + minute
        val endMinute = TodoTimeText.parseMinuteOfDay(times.endTime)
        val shifted = endMinute != null && endMinute <= startMinute
        val newEnd = if (shifted && times.endEnabled) {
            TodoTimeText.formatMinutes((startMinute + 60) % 1440) // 只按时间算术，可能回绕
        } else {
            times.endTime
        }
        _state.value = _state.value.copy(
            times = times.copy(startTime = value, endTime = newEnd, shifted = shifted),
            overlays = _state.value.overlays.copy(timePickerFor = null),
            dirty = true,
        )
        revalidateTimes()
    }

    fun onPickEndTime(hour: Int, minute: Int) {
        val value = TodoTimeText.formatMinutes(hour * 60 + minute)
        _state.value = _state.value.copy(
            times = _state.value.times.copy(endTime = value, shifted = false),
            overlays = _state.value.overlays.copy(timePickerFor = null),
            dirty = true,
        )
        revalidateTimes()
    }

    /** 倒挂判定：两端开关都开、两端时刻都有值、结束 < 开始。 */
    private fun revalidateTimes() {
        val times = _state.value.times
        val inverted = isInverted(times)
        _state.value = _state.value.copy(times = times.copy(inverted = inverted))
    }

    private fun isInverted(times: TimeFields): Boolean {
        if (!times.startEnabled || !times.endEnabled) return false
        val start = TodoTimeText.parseMinuteOfDay(times.startTime) ?: return false
        val end = TodoTimeText.parseMinuteOfDay(times.endTime) ?: return false
        return end < start
    }

    // ═════════════════════════ 卡 3：所属 ══════════════════════════════════

    fun onSelectOwnerNone() {
        _state.value = _state.value.copy(
            owner = OwnerFields(OwnerKind.NONE),
            ownerInvalidated = false,
            dirty = true,
        )
    }

    fun onSelectOwnerProject() {
        val candidates = _state.value.projectCandidates
        if (candidates.isEmpty()) return // 无工程时该行禁用
        val current = _state.value.owner
        val keep = current.projectId?.takeIf { id -> candidates.any { it.id == id } }
        _state.value = _state.value.copy(
            owner = OwnerFields(OwnerKind.PROJECT, projectId = keep ?: candidates.first().id),
            ownerInvalidated = false,
            dirty = true,
        )
    }

    fun onSelectOwnerPlan() {
        val candidates = _state.value.planCandidates
        if (candidates.isEmpty()) return
        val current = _state.value.owner
        val keep = current.planId?.takeIf { id -> candidates.any { it.id == id } }
        _state.value = _state.value.copy(
            owner = OwnerFields(OwnerKind.PLAN, planId = keep ?: candidates.first().id),
            ownerInvalidated = false,
            dirty = true,
        )
    }

    fun onPickProject(id: Long) {
        _state.value = _state.value.copy(
            owner = OwnerFields(OwnerKind.PROJECT, projectId = id),
            dirty = true,
        )
    }

    fun onPickPlan(id: Long) {
        _state.value = _state.value.copy(
            owner = OwnerFields(OwnerKind.PLAN, planId = id),
            dirty = true,
        )
    }

    // ═════════════════════════ 卡 4：交付物 ════════════════════════════════

    fun onOpenAddDeliverable() {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(
                addDeliverable = true,
                newDeliverableName = "",
                newDeliverableKind = DeliverableRules.KIND_START,
            ),
        )
    }

    fun onDeliverableNameChange(value: String) {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(
                newDeliverableName = value.take(DeliverableRules.MAX_NAME_LENGTH),
            ),
        )
    }

    fun onDeliverableKindChange(kind: String) {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(newDeliverableKind = kind),
        )
    }

    /** 添加：按类型插入对应组末尾（开始组在前、结束组在后）；只写内存。 */
    fun onConfirmAddDeliverable() {
        val overlays = _state.value.overlays
        if (DeliverableRules.isBlankName(overlays.newDeliverableName)) return // 空名：按钮本应置灰
        val draft = DeliverableDraft(
            id = 0L,
            title = overlays.newDeliverableName.trim(),
            kind = overlays.newDeliverableKind,
        )
        val next = DeliverableRules.insertByKind(
            existing = _state.value.deliverables,
            kindOf = { it.kind },
            newItem = draft,
            newKind = draft.kind,
        )
        _state.value = _state.value.copy(
            deliverables = next,
            overlays = overlays.copy(addDeliverable = false, newDeliverableName = ""),
            dirty = true,
        )
    }

    fun onCancelAddDeliverable() {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(addDeliverable = false),
        )
    }

    /** 勾选交付物：只改内存草稿（按**下标**定位，不用 id）。 */
    fun onToggleDeliverable(index: Int) {
        val list = _state.value.deliverables.toMutableList()
        if (index !in list.indices) return
        list[index] = list[index].copy(done = !list[index].done)
        _state.value = _state.value.copy(deliverables = list, dirty = true)
    }

    /** 点删除块：id = 0 直接删；id > 0 弹确认。 */
    fun onRequestDeleteDeliverable(index: Int) {
        val item = _state.value.deliverables.getOrNull(index) ?: return
        if (item.needsConfirm) {
            _state.value = _state.value.copy(
                overlays = _state.value.overlays.copy(confirmDeleteDeliverableIndex = index),
            )
        } else {
            removeDeliverableAt(index)
        }
    }

    fun onConfirmDeleteDeliverable() {
        val index = _state.value.overlays.confirmDeleteDeliverableIndex ?: return
        removeDeliverableAt(index)
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(confirmDeleteDeliverableIndex = null),
        )
    }

    fun onCancelDeleteDeliverable() {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(confirmDeleteDeliverableIndex = null),
        )
    }

    private fun removeDeliverableAt(index: Int) {
        val list = _state.value.deliverables.toMutableList()
        if (index !in list.indices) return
        list.removeAt(index)
        _state.value = _state.value.copy(deliverables = list, dirty = true)
    }

    // ═════════════════════════ 卡 5：提醒 ══════════════════════════════════

    fun onOpenRemindPicker() {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(remindPicker = true),
        )
    }

    /** 选档位：立刻写入并关闭；选「不提醒」等于关闭提醒。 */
    fun onPickRemindAhead(minutes: Int) {
        _state.value = _state.value.copy(
            reminder = _state.value.reminder.copy(aheadMinutes = minutes),
            overlays = _state.value.overlays.copy(remindPicker = false),
            dirty = true,
        )
    }

    fun onCloseRemindPicker() {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(remindPicker = false),
        )
    }

    fun onToggleVibrate(enabled: Boolean) {
        _state.value = _state.value.copy(
            reminder = _state.value.reminder.copy(vibrate = enabled),
            dirty = true,
        )
    }

    fun onToggleRing(enabled: Boolean) {
        _state.value = _state.value.copy(
            reminder = _state.value.reminder.copy(ring = enabled),
            dirty = true,
        )
    }

    fun onPickAfterStart(value: String) {
        _state.value = _state.value.copy(
            reminder = _state.value.reminder.copy(afterStart = value),
            dirty = true,
        )
    }

    // ═════════════════════════ 卡 6：备注 ══════════════════════════════════

    fun onNoteChange(value: String) {
        _state.value = _state.value.copy(
            note = _state.value.note.copy(text = value.take(NoteFields.MAX_NOTE)),
            dirty = true,
        )
    }

    fun onNoteFocusChange(focused: Boolean) {
        _state.value = _state.value.copy(note = _state.value.note.copy(focused = focused))
    }

    // ═════════════════════════ 浮层开合 ════════════════════════════════════

    fun onOpenDatePicker(end: TimeEnd) {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(datePickerFor = end),
        )
    }

    fun onOpenTimePicker(end: TimeEnd) {
        val times = _state.value.times
        val raw = if (end == TimeEnd.START) times.startTime else times.endTime
        val minute = TodoTimeText.parseMinuteOfDay(raw) ?: (8 * 60 + 30) // 无值定位到 08:30
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(
                timePickerFor = end,
                wheelHour = minute / 60,
                wheelMinute = minute % 60,
            ),
        )
    }

    fun onCloseOverlay() {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(
                datePickerFor = null,
                timePickerFor = null,
                remindPicker = false,
                addDeliverable = false,
                confirmDeleteDeliverableIndex = null,
            ),
        )
    }

    /** 时间滚轮拖动：只改暂存值，未点「保存」不写回。 */
    fun onWheelChange(hour: Int, minute: Int) {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(wheelHour = hour, wheelMinute = minute),
        )
    }

    /** 点「保存」：写回时刻并关闭弹层。 */
    fun onConfirmWheel() {
        val overlays = _state.value.overlays
        val end = overlays.timePickerFor ?: return
        if (end == TimeEnd.START) {
            onPickStartTime(overlays.wheelHour, overlays.wheelMinute)
        } else {
            onPickEndTime(overlays.wheelHour, overlays.wheelMinute)
        }
    }

    // ═════════════════════════ 完成态 / 返回 / 删除 / 保存 ═════════════════

    /** 标记为未完成：只改完成态、**不关闭页面**，并标记有改动。 */
    fun onMarkUndone() {
        val id = route.todoId
        if (id <= 0L) return
        viewModelScope.launch {
            val ok = runCatching { port.updateDone(id, false, null) }.isSuccess
            if (ok) {
                _state.value = _state.value.copy(completedBanner = false, dirty = true)
            } else {
                showToast("操作失败，请重试")
            }
        }
    }

    /** 点 ✕ / 返回键：有改动弹确认，无改动直接退出。 */
    fun onRequestClose() {
        if (_state.value.dirty) {
            _state.value = _state.value.copy(
                overlays = _state.value.overlays.copy(discardConfirm = true),
            )
        } else {
            _exit.value = true
        }
    }

    fun onDiscardChanges() {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(discardConfirm = false),
        )
        _exit.value = true
    }

    fun onDismissDiscardConfirm() {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(discardConfirm = false),
        )
    }

    fun onSaveAndReturn() {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(discardConfirm = false),
        )
        save()
    }

    /** 保存（防重入）。 */
    fun save() {
        val current = _state.value
        if (!current.canSave || current.saving) return // 防重入：保存中后续点击不再提交
        _state.value = current.copy(saving = true)
        viewModelScope.launch {
            val ok = runCatching { persist() }.isSuccess
            if (ok) {
                _state.value = _state.value.copy(saving = false)
                _exit.value = true
            } else {
                _state.value = _state.value.copy(saving = false)
                showToast("保存失败，请重试")
            }
        }
    }

    private suspend fun persist() {
        val current = _state.value
        val now = clock()
        val entity = buildEntity(current, now)
        val drafts = current.deliverables.map {
            DeliverableEntity(
                id = 0L,
                ownerType = DeliverableRules.OWNER_TYPE_TODO,
                ownerId = 0L,
                title = it.title,
                kind = it.kind,
                done = it.done,
                doneAt = if (it.done) now else null,
                createdAt = now,
            )
        }
        // 从工程页新建时补写工程关联（第 9 节第 34 条）
        val linkProjectId = if (!current.editing && current.owner.kind == OwnerKind.PROJECT) {
            current.owner.projectId ?: 0L
        } else {
            0L
        }
        port.saveTodoWithDeliverables(entity, drafts, linkProjectId)
    }

    /**
     * §5.1 字段组装。
     *
     * 所属日期优先级：开始开关开 → 开始日期；关 → **原所属日期**（编辑态）→ 路由默认日期 → 今天。
     * 第 9 节第 9 条：编辑态**不得**在开始开关关闭时回落到今天或路由默认日期。
     */
    private fun buildEntity(state: TodoEditUiState, now: Long): TodoEntity {
        val prev = original
        val ownerDate = when {
            state.times.startEnabled -> state.times.startDate
            prev != null -> prev.ownerDate
            else -> resolveDefaultDate(route.defaultDate)
        }
        val reminder = state.reminder
        val noteText = state.note.text.trim()
        val placeText = state.basic.place.trim()
        return TodoEntity(
            id = prev?.id ?: 0L,
            title = state.basic.title.trim(),
            note = noteText.ifEmpty { null },
            ownerDate = ownerDate,
            startAt = if (state.times.startEnabled) state.times.startTime else null,
            endAt = if (state.times.endEnabled) state.times.endTime else null,
            done = prev?.done ?: false,
            doneAt = prev?.doneAt, // 编辑态沿用原值：不得因改标题被清空
            place = placeText.ifEmpty { null },
            projectId = if (state.owner.kind == OwnerKind.PROJECT) state.owner.projectId else null,
            planRuleId = if (state.owner.kind == OwnerKind.PLAN) state.owner.planId else null,
            remindMode = RemindAheadSteps.modeStoredValue(reminder.aheadMinutes),
            remindAheadMin = if (reminder.enabled) reminder.aheadMinutes else 0,
            remindVibrate = reminder.vibrate,
            remindRing = reminder.ring,
            afterStartPolicy = mapAfterStartToStored(reminder.afterStart),
            deletedAt = null,
            sortIndex = prev?.sortIndex ?: 0,
            createdAt = prev?.createdAt ?: now,
        )
    }

    /** 删除待办：先暂存交付物再清空、软删，**停留本页**给 5 秒撤销窗口。 */
    fun onRequestDeleteTodo() {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(confirmDeleteTodo = true),
        )
    }

    fun onCancelDeleteTodo() {
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(confirmDeleteTodo = false),
        )
    }

    fun onConfirmDeleteTodo() {
        val id = route.todoId
        if (id <= 0L) return
        _state.value = _state.value.copy(
            overlays = _state.value.overlays.copy(confirmDeleteTodo = false),
        )
        viewModelScope.launch {
            try {
                undoStash = port.stashAndClearDeliverables(id) // 先读后清
                port.softDelete(id, clock())
                undoTodoId = id
                _state.value = _state.value.copy(deliverables = emptyList(), undoBarVisible = true)
                delay(5_000L)
                if (_state.value.undoBarVisible) {
                    _state.value = _state.value.copy(undoBarVisible = false)
                    _exit.value = true
                }
            } catch (e: Exception) {
                showToast("删除失败，请重试")
            }
        }
    }

    /** 撤销删除：恢复待办并把暂存的交付物原样写回，随后退出。 */
    fun onUndoDelete() {
        if (undoTodoId <= 0L) return
        viewModelScope.launch {
            try {
                port.restore(undoTodoId)
                port.restoreDeliverables(undoTodoId, undoStash)
                _state.value = _state.value.copy(undoBarVisible = false)
                _exit.value = true
            } catch (e: Exception) {
                showToast("撤销失败，请重试")
            }
        }
    }

    private fun showToast(text: String) {
        _state.value = _state.value.copy(toast = text)
        viewModelScope.launch {
            delay(3_000L)
            if (_state.value.toast == text) {
                _state.value = _state.value.copy(toast = null)
            }
        }
    }

    /** 页面侧消费一次退出信号后调用，避免重复返回。 */
    fun consumeExit() {
        _exit.value = false
    }
}

/**
 * 待办编辑页路由参数（02 §3 参数行 11a–11d）。
 *
 * 与 `TodoEditRoute` 字段一一对应；页面不直接依赖 nav 类，装配侧做一次映射。
 */
data class TodoEditParams(
    val todoId: Long = 0L,
    val mode: String = "create",
    val defaultDate: String = "",
    val ownerProjectId: Long = 0L,
)
