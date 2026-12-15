package com.workspace.timetable.ui.screens.todo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.workspace.timetable.data.db.entity.TodoEntity
import com.workspace.timetable.domain.event.DataRestoredEvent
import com.workspace.timetable.ui.screens.todo.data.CourseRowEntity
import com.workspace.timetable.ui.screens.todo.data.PlanRowEntity
import com.workspace.timetable.ui.screens.todo.data.TodoDataPort
import com.workspace.timetable.ui.screens.todo.logic.AgendaBuilder
import com.workspace.timetable.ui.screens.todo.logic.AgendaItem
import com.workspace.timetable.ui.screens.todo.logic.TimelineZoom
import com.workspace.timetable.ui.screens.todo.logic.TodoBadge
import com.workspace.timetable.ui.screens.todo.logic.TodoLayoutMath
import com.workspace.timetable.ui.screens.todo.logic.TodoSettingKeys
import com.workspace.timetable.ui.screens.todo.logic.TodoSortMode
import com.workspace.timetable.ui.screens.todo.logic.TodoTimeText
import com.workspace.timetable.ui.screens.todo.logic.TodoToggle
import com.workspace.timetable.ui.screens.todo.logic.TodoViewDate
import com.workspace.timetable.ui.screens.todo.state.CurrentEventCard
import com.workspace.timetable.ui.screens.todo.state.TodoLayoutState
import com.workspace.timetable.ui.screens.todo.state.TodoPageSettings
import com.workspace.timetable.ui.screens.todo.state.TodoToast
import com.workspace.timetable.ui.screens.todo.state.TodoUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate

/**
 * 待办页（TodoRoute）的 ViewModel。
 *
 * ## 视图日期三层来源（00_索引.md §8 硬指令，顺序不许反）
 *
 * ① 路由参数 `viewDate` → ② 会话记忆 → ③ 今天，实现在 [TodoViewDate.resolve]，
 * 本类只负责在 `init` 时调一次，并把结果写进**进程内会话记忆** [sessionViewDate]。
 *
 * 之后视图日期只由三种来源改变（30 号文档第 9 节第 59 条）：
 * 用户操作（选日期 / 拖时间轴换天）、页签重击、进入时携带。**不做与路由参数的双向同步**。
 *
 * ## 并发闸门（第 9 节第 49、50 条）
 *
 * 整页重算用 [reloadMutex] 串行化，且闸门在 init 之前创建（属性按源码顺序初始化）。
 */
class TodoViewModel(
    private val port: TodoDataPort,
    /** 路由参数 viewDate（空串 = 沿用会话记忆或今天）。必须是 val：init 之后的路径还要读它。 */
    private val routeViewDate: String,
    /**
     * 「数据已恢复」事件流（43 §6.5 / §8.3 L471：待办页订阅该事件后重查列表与日期轴）。
     *
     * **必须传**：默认值 `null` 只给 `@Preview` / 单测用；装配侧（[TodoRouteEntry]）
     * 传真实 `EventBus.dataRestored`。传 null 时本页就退化成「只在进页时读一次」，
     * 正是这次要修掉的行为，所以装配侧漏传要在代码 review 时能一眼看出——
     * 这也是为什么它排在路由参数之后、默认 `null` 而不是空 `flow`。
     */
    private val dataRestored: StateFlow<DataRestoredEvent?>? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val nowProvider: () -> LocalDate = { LocalDate.now() },
) : ViewModel() {

    /** 串行闸门必须在任何重算之前创建。 */
    private val reloadMutex = Mutex()

    private val _state = MutableStateFlow(TodoUiState())
    val state: StateFlow<TodoUiState> = _state.asStateFlow()

    /** 撤销单序号计时键（连续删两条不互相截短）。 */
    private val undoTracker = com.workspace.timetable.ui.screens.todo.logic.UndoTicketTracker()

    private var toastJob: Job? = null
    private var completedExpandedMemory: Boolean = true

    /**
     * 本次进入解算出的视图日期（三层来源）。
     *
     * 会话记忆是进程级单例：用伴生对象保存，存活边界 = 进程（30 号文档第 9 节 §7）。
     */
    private fun resolveInitialViewDate(): String {
        val today = TodoViewDate.format(nowProvider())
        val resolved = TodoViewDate.resolve(routeViewDate, sessionViewDate, today)
        sessionViewDate = resolved
        return resolved
    }

    init {
        val viewDate = resolveInitialViewDate()
        val today = TodoViewDate.format(nowProvider())
        _state.value = _state.value.copy(viewDate = viewDate, today = today)
        // **基线必须在 reload() 之前取**：reload() 只是发起一个异步读库，并不等待。
        // 若把它放在 reload() 之后取，这段时间里发生的恢复会被误记为「已处理」，
        // 于是那一次恢复被静默吃掉——正是本次要修掉的那类缺陷。
        val baselineSeq = dataRestored?.value?.seq ?: 0L
        reload()
        observeBadge()
        observeDataRestored(baselineSeq)
    }

    /**
     * 订阅「数据已恢复」（43 §6.5 L471）。
     *
     * ## 三条必须写对的点
     *
     * 1. **订阅即得当前值**：`EventBus.dataRestored` 是 `StateFlow`，收集时先收到
     *    「最近一次恢复」。断点在这里——若只靠 `replay = 0` 的广播流，
     *    「在数据管理页恢复 → 切回待办页」这条路会因为待办页的收集协程没在跑而**丢事件**，
     *    回来仍是旧列表，比不修更糟。
     * 2. **去重靠序号**：订阅时拿到的那次与真发射的那次序号相同，只刷一次。
     *    [baselineSeq] 是「进页那一刻」的序号，表示进页的 `reload()` 已经把
     *    那之前的恢复读进来了；只有更大的序号才需要再刷。
     * 3. **整页重查**：列表、已完成分组、日期轴（`layout`）、当前有事项卡、
     *    角标全部由 [reload] 一次重算——43 §6.5 要的正是「列表与日期轴按新数据重绘」，
     *    不能只换列表而把时间轴的跨度/落点留在旧数据上。
     */
    private fun observeDataRestored(baselineSeq: Long) {
        val flow = dataRestored ?: return
        var handledSeq: Long = baselineSeq
        viewModelScope.launch {
            flow.collect { event ->
                if (event == null || event.seq <= handledSeq) return@collect
                handledSeq = event.seq
                // 可 grep 的日志：验收时要能区分「事件触发重查」与「重进页面重新装载」。
                // 前者发生在**用户还停在数据管理页时**，后者发生在切回本页之后，时间戳差几秒。
                android.util.Log.i(
                    TAG,
                    "数据已恢复 seq=$handledSeq mode=${event.mode} → 重查列表与日期轴",
                )
                reload()
            }
        }
    }

    // ═════════════════════════════ 重算 ═════════════════════════════════════

    /** 整页重算（串行闸门 + 读失败置错误标记）。 */
    fun reload() {
        viewModelScope.launch {
            reloadMutex.withLock {
                _state.value = _state.value.copy(loading = true)
                try {
                    val settings = loadSettings()
                    val viewDate = _state.value.viewDate
                    val rows = port.getDayTodos(viewDate)
                    // 工程名映射（副标题）：待办挂长期工程时，议程行副行显示工程名
                    // （30 §3.4 / AgendaItem.TodoRow.subtitle 优先取 projectName）。
                    // 修复前 `toAgendaRow` 里硬编码 `projectName = null`，副标题永远不显示。
                    val projectNames: Map<Long, String> = runCatching {
                        port.getAllProjects().associate { it.id to it.name }
                    }.getOrDefault(emptyMap())
                    val allTodos = rows.map { it.toAgendaRow(projectNames) }
                    // 课程块：数据源未接通时返回空表（见 TodoDataPort.getDayCourses 注释）
                    val courses = if (settings.showCourseBlock) {
                        runCatching { port.getDayCourses(viewDate) }.getOrDefault(emptyList())
                            .map { it.toAgendaRow() }
                    } else {
                        emptyList()
                    }
                    // 日程块（D11 接线）：重复计划规则在**视图日期当天**的展开实例。
                    // 修复前这里硬编码 `plans = emptyList()`，导致「06:30 晨跑」这类日程
                    // 既不进时间轴也不进议程（原项目有、新工程没有 = 功能缺失）。
                    //
                    // 展开与例外叠加全部在端口层完成（`getDayPlanOccurrences`），
                    // 本层只做 实体 → 议程行 的映射。
                    val plans = runCatching { port.getDayPlanOccurrences(viewDate) }
                        .getOrDefault(emptyList())
                        .map { it.toAgendaRow() }
                    val agenda = AgendaBuilder.agenda(
                        todos = allTodos,
                        courses = courses,
                        plans = plans,
                        showDone = settings.showDone,
                        autoCollapse = settings.autoCollapse,
                    )
                    val completed = AgendaBuilder.completedGroup(
                        allTodos, settings.showDone, settings.autoCollapse,
                    )
                    val layout = resetTimelineIfDefaultChanged(settings)
                    _state.value = _state.value.copy(
                        loading = false,
                        error = false,
                        agenda = agenda,
                        completed = completed,
                        allTodos = allTodos,
                        completedExpanded = completedExpandedMemory,
                        settings = settings,
                        layout = layout,
                        currentCard = currentCardOf(rows, courses, plans, viewDate),
                    )
                } catch (e: Exception) {
                    // 第 9 节第 50 条：读库失败必须置错误标记并可重试，异常不得冒出去闪退
                    _state.value = _state.value.copy(loading = false, error = true)
                }
            }
        }
    }

    /** 订阅底栏角标（未完成且已逾期）。 */
    private fun observeBadge() {
        viewModelScope.launch {
            port.observeOverdueCount(_state.value.today).collect { count ->
                _state.value = _state.value.copy(badgeCount = count)
            }
        }
    }

    private suspend fun loadSettings(): TodoPageSettings {
        val map = port.settingsSnapshot()
        return TodoPageSettings(
            sortMode = TodoSortMode.fromStored(map[TodoSettingKeys.TODO_DEFAULT_SORT]),
            showDone = TodoSettingKeys.bool(map, TodoSettingKeys.TODO_SHOW_DONE),
            autoCollapse = TodoSettingKeys.bool(map, TodoSettingKeys.TODO_AUTO_COLLAPSE),
            defaultTimelineHours = TodoSettingKeys.timelineHoursFromStored(
                map[TodoSettingKeys.TODO_DEFAULT_TIMELINE_HOURS],
            ),
            showNowLine = TodoSettingKeys.bool(map, TodoSettingKeys.TODO_SHOW_NOW_LINE),
            showCourseBlock = TodoSettingKeys.bool(map, TodoSettingKeys.TODO_SHOW_COURSE_BLOCK),
            splitterRatio = TodoSettingKeys.double(map, TodoSettingKeys.TODO_SPLITTER_RATIO, 0.55),
            splitterRatioB = TodoSettingKeys.double(map, TodoSettingKeys.TODO_SPLITTER_RATIO_B, 0.65),
            eventMinHeight = TodoSettingKeys.double(map, TodoSettingKeys.TODO_EVENT_MIN_HEIGHT, 40.0),
            timelineTickMinutes = TodoSettingKeys.int(map, TodoSettingKeys.UI_TIMELINE_TICK, 30),
        )
    }

    /**
     * 默认一屏时长只决定「每次进入」的初始密度，
     * 且必须用「设置值是否真的变了」作为重置条件（第 9 节第 60 条），
     * 不得用「页面实例是否首次组合」。
     */
    private fun resetTimelineIfDefaultChanged(settings: TodoPageSettings): TodoLayoutState {
        val layout = _state.value.layout
        return if (layout.appliedDefaultHours != settings.defaultTimelineHours) {
            layout.copy(
                spanHours = TimelineZoom.clampSpan(settings.defaultTimelineHours.toDouble()),
                appliedDefaultHours = settings.defaultTimelineHours,
            )
        } else {
            layout
        }
    }

    /**
     * 待办实体 → 议程行。
     *
     * @param projectNames 工程 id → 名称。副标题优先取工程名
     *   （`AgendaItem.TodoRow.subtitle`：有工程名显示工程名，否则显示地点，都无则不显示）。
     *   修复前这里硬编码 `projectName = null`，导致「期末复习推进」缺副标题「期末复习」。
     */
    private fun TodoEntity.toAgendaRow(projectNames: Map<Long, String>): AgendaItem.TodoRow =
        AgendaItem.TodoRow(
            id = id,
            title = title,
            note = note,
            place = place,
            projectName = projectId?.let { projectNames[it] },
            startAt = startAt,
            endAt = endAt,
            done = done,
            doneAt = doneAt,
            sortIndex = sortIndex,
        )

    private fun CourseRowEntity.toAgendaRow(): AgendaItem.CourseRow = AgendaItem.CourseRow(
        courseId = courseId,
        name = name,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        location = location,
        colorKey = colorKey,
    )

    /** 计划发生（端口投影）→ 议程「日程」行。字段一一对应，无信息损失。 */
    private fun PlanRowEntity.toAgendaRow(): AgendaItem.PlanRow = AgendaItem.PlanRow(
        planId = planId,
        title = title,
        location = location,
        colorKey = colorKey,
        startMinute = startMinute,
        durationMin = durationMin,
    )

    /**
     * 当前有事项卡：只在「视图日期 = 今天」时出现（第 9 节第 53 条）。
     *
     * 区间判据：开始 ≤ 此刻 < 结束。待办优先（它更可操作），没有待办时再看课程。
     * 「是否今天」只判定**一次**，不在循环里反复判。
     */
    private fun currentCardOf(
        rows: List<TodoEntity>,
        courses: List<AgendaItem.CourseRow>,
        plans: List<AgendaItem.PlanRow>,
        viewDate: String,
    ): CurrentEventCard? {
        val today = _state.value.today
        if (viewDate != today) return null
        val nowMinute = nowMinuteOfDay() ?: return null

        val todoHit = rows.firstOrNull { row ->
            if (row.done) return@firstOrNull false
            val start = TodoTimeText.parseMinuteOfDay(row.startAt) ?: return@firstOrNull false
            val end = TodoTimeText.parseMinuteOfDay(row.endAt) ?: return@firstOrNull false
            start <= nowMinute && nowMinute < end
        }
        if (todoHit != null) {
            val end = TodoTimeText.parseMinuteOfDay(todoHit.endAt)
            return CurrentEventCard(
                title = todoHit.title,
                rangeText = TodoTimeText.cardRangeText(todoHit.startAt, todoHit.endAt),
                remainingText = TodoTimeText.remainingText(nowMinute, end),
                remainingUrgent = TodoTimeText.remainingIsUrgent(nowMinute, end),
                kind = com.workspace.timetable.ui.screens.todo.logic.AgendaKind.TODO,
                targetId = todoHit.id,
                colorKey = "blue",
            )
        }

        // 日程优先于课程：日程是用户自己排的事、更可操作（与原项目 06:30 晨跑的表现一致）。
        val planHit = plans.firstOrNull { plan ->
            plan.startMinute <= nowMinute && nowMinute < plan.endMinute
        }
        if (planHit != null) {
            return CurrentEventCard(
                title = planHit.title,
                rangeText = TodoTimeText.cardRangeText(
                    TodoTimeText.formatMinutes(planHit.startMinute),
                    TodoTimeText.formatMinutes(planHit.endMinute),
                ),
                remainingText = TodoTimeText.remainingText(nowMinute, planHit.endMinute),
                remainingUrgent = TodoTimeText.remainingIsUrgent(nowMinute, planHit.endMinute),
                kind = com.workspace.timetable.ui.screens.todo.logic.AgendaKind.PLAN,
                targetId = planHit.planId,
                colorKey = planHit.colorKey,
            )
        }

        val courseHit = courses.firstOrNull { course ->
            val start = com.workspace.timetable.ui.screens.todo.logic.AgendaSort.periodStartMinute(
                course.startPeriod,
            )
            val end = com.workspace.timetable.ui.screens.todo.logic.AgendaSort.periodEndMinute(
                course.startPeriod, course.endPeriod,
            )
            start <= nowMinute && nowMinute < end
        } ?: return null
        val startMinute = com.workspace.timetable.ui.screens.todo.logic.AgendaSort.periodStartMinute(
            courseHit.startPeriod,
        )
        val endMinute = com.workspace.timetable.ui.screens.todo.logic.AgendaSort.periodEndMinute(
            courseHit.startPeriod, courseHit.endPeriod,
        )
        return CurrentEventCard(
            title = courseHit.name,
            rangeText = TodoTimeText.cardRangeText(
                TodoTimeText.formatMinutes(startMinute),
                TodoTimeText.formatMinutes(endMinute),
            ),
            remainingText = TodoTimeText.remainingText(nowMinute, endMinute),
            remainingUrgent = TodoTimeText.remainingIsUrgent(nowMinute, endMinute),
            kind = com.workspace.timetable.ui.screens.todo.logic.AgendaKind.COURSE,
            targetId = courseHit.courseId,
            colorKey = courseHit.colorKey,
        )
    }

    private fun nowMinuteOfDay(): Int? {
        val calendar = java.util.Calendar.getInstance()
        calendar.timeInMillis = clock()
        val hour = calendar.get(java.util.Calendar.HOUR_OF_DAY)
        val minute = calendar.get(java.util.Calendar.MINUTE)
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    // ═════════════════════════════ 日期 ═════════════════════════════════════

    /** 用户选日期（日历对话框）。 */
    fun onSelectDate(date: String) {
        val normalized = TodoViewDate.parse(date)?.let { TodoViewDate.format(it) } ?: return
        sessionViewDate = normalized
        _state.value = _state.value.copy(
            viewDate = normalized,
            layout = _state.value.layout.copy(calendarOpen = false),
            allTodos = emptyList(),
            agenda = emptyList(),
            completed = emptyList(),
        )
        reload()
    }

    /** 回到今天。 */
    fun onBackToToday() {
        onSelectDate(_state.value.today)
    }

    /**
     * 页签重击（再点已选中的「待办」）。
     *
     * 30 号文档第 9 节第 58 条：**回顶 + 视图日期重置为今天，但分割比例保留不动**。
     */
    fun onTabReselect() {
        sessionViewDate = _state.value.today
        _state.value = _state.value.copy(
            viewDate = TodoViewDate.onTabReselect(_state.value.today),
            listScrollToTopSignal = _state.value.listScrollToTopSignal + 1,
            layout = _state.value.layout.copy(
                // 时间轴滚回最左：把今天摆到视口左缘（24 小时/屏时即 0:00）
                scrollPx = 0.0,
                originDayOffset = 0.0,
                // 分割比例保留：timelineRatio / listRatio 一律不动
            ),
        )
        reload()
    }

    /** 打开 / 关闭日历对话框。 */
    fun setCalendarOpen(open: Boolean) {
        _state.value = _state.value.copy(layout = _state.value.layout.copy(calendarOpen = open))
    }

    /** 长按某行打开菜单（30 号文档 §3.11）。 */
    fun onLongPressRow(row: AgendaItem.TodoRow) {
        _state.value = _state.value.copy(longPressRow = row)
    }

    fun onDismissLongPress() {
        _state.value = _state.value.copy(longPressRow = null)
    }

    /** 长按菜单「标记完成 / 未完成」：改完即关菜单。 */
    fun onLongPressMarkDone() {
        val row = _state.value.longPressRow ?: return
        _state.value = _state.value.copy(longPressRow = null)
        onToggleDone(row)
    }

    /** 长按菜单「复制到明天」：复制完即关菜单。 */
    fun onLongPressCopyToTomorrow() {
        val row = _state.value.longPressRow ?: return
        _state.value = _state.value.copy(longPressRow = null)
        onCopyToTomorrow(row)
    }

    /** 长按菜单「删除」：删完即关菜单。 */
    fun onLongPressDelete() {
        val row = _state.value.longPressRow ?: return
        _state.value = _state.value.copy(longPressRow = null)
        onDelete(row)
    }

    /** 点议程里的课程行：打开只读详情浮层。 */
    fun onOpenCourseSheet(row: AgendaItem.CourseRow) {
        _state.value = _state.value.copy(courseSheet = row)
    }

    fun onDismissCourseSheet() {
        _state.value = _state.value.copy(courseSheet = null)
    }

    // ═════════════════════════════ 勾选 / 删除 / 撤销 ═════════════════════

    /**
     * 点勾选框：**先改界面再落库**（乐观更新），落库预算 500ms。
     *
     * 连点两次各自提交一次目标值，以最后一次为准；失败按失败回滚 + 3 秒提示。
     */
    fun onToggleDone(row: AgendaItem.TodoRow) {
        val currentRendered = _state.value.effectiveDone(row)
        val target = TodoToggle.nextTarget(currentRendered)
        _state.value = _state.value.copy(pendingDone = _state.value.pendingDone + (row.id to target))
        viewModelScope.launch {
            val ok = try {
                val doneAt = if (target) clock() else null
                port.updateDone(row.id, target, doneAt)
                true
            } catch (e: Exception) {
                false
            }
            if (ok) {
                // 落库成功：撤掉待确认值，让库里的值接管
                _state.value = _state.value.copy(pendingDone = _state.value.pendingDone - row.id)
                reload()
            } else {
                _state.value = _state.value.copy(
                    pendingDone = _state.value.pendingDone - row.id,
                )
                showToast(TodoToggle.toastText(TodoToggle.ToastKind.FAILURE), undoable = false)
            }
        }
    }

    /** 软删待办并弹 5 秒撤销条。 */
    fun onDelete(row: AgendaItem.TodoRow) {
        viewModelScope.launch {
            try {
                port.softDelete(row.id, clock())
                val ticket = undoTracker.issue(row.id)
                _state.value = _state.value.copy(
                    toast = TodoToast(
                        seq = ticket.seq,
                        text = TodoToggle.toastText(TodoToggle.ToastKind.UNDO),
                        undoable = true,
                        targetTodoId = row.id,
                    ),
                )
                scheduleToastExpiry(ticket.seq, TodoToggle.UNDO_DURATION_MS)
                reload()
            } catch (e: Exception) {
                showToast(TodoToggle.toastText(TodoToggle.ToastKind.FAILURE), undoable = false)
            }
        }
    }

    /** 点撤销：恢复该待办。 */
    fun onUndoDelete() {
        val toast = _state.value.toast ?: return
        if (!toast.undoable) return
        val ticket = undoTracker.consume(toast.seq) ?: return
        viewModelScope.launch {
            try {
                port.restore(ticket.todoId)
                _state.value = _state.value.copy(toast = null)
                toastJob?.cancel()
                reload()
            } catch (e: Exception) {
                showToast(TodoToggle.toastText(TodoToggle.ToastKind.FAILURE), undoable = false)
            }
        }
    }

    /** 复制到明天。 */
    fun onCopyToTomorrow(row: AgendaItem.TodoRow) {
        viewModelScope.launch {
            try {
                val tomorrow = TodoViewDate.format(nowProvider().plusDays(1))
                port.copyToDate(row.id, tomorrow)
                reload()
            } catch (e: Exception) {
                showToast(TodoToggle.toastText(TodoToggle.ToastKind.FAILURE), undoable = false)
            }
        }
    }

    private fun showToast(text: String, undoable: Boolean) {
        val seq = (_state.value.toast?.seq ?: 0L) + 1L
        _state.value = _state.value.copy(
            toast = TodoToast(seq = seq, text = text, undoable = undoable),
        )
        scheduleToastExpiry(seq, if (undoable) TodoToggle.UNDO_DURATION_MS else TodoToggle.FAILURE_DURATION_MS)
    }

    /** 到点只关「序号匹配」的那一条（第 9 节第 45 条）。 */
    private fun scheduleToastExpiry(seq: Long, durationMs: Long) {
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(durationMs)
            val current = _state.value.toast
            if (current != null && current.seq == seq) {
                undoTracker.expire(seq)
                _state.value = _state.value.copy(toast = null)
            }
        }
    }

    /** 底部快捷菜单「标记完成」。 */
    fun onMarkDone(row: AgendaItem.TodoRow) = onToggleDone(row)

    // ═════════════════════════════ 分组与分割条 ═════════════════════════════

    /** 点「已完成（N）」分组头：展开 / 收起，记忆到进程内（换天不重置）。 */
    fun onToggleCompletedGroup() {
        completedExpandedMemory = !completedExpandedMemory
        _state.value = _state.value.copy(completedExpanded = completedExpandedMemory)
    }

    /** 拖动分割条 A（三块布局传 1−时间轴占比，回调再换回）。 */
    fun onDragSplitterA(deltaRatio: Double) {
        val layout = _state.value.layout
        val next = TodoLayoutMath.timelineRatioFromSplitterA(
            TodoLayoutMath.clampTimelineRatio(
                TodoLayoutMath.ratioForSplitterA(layout.timelineRatio) + deltaRatio,
            ),
        )
        _state.value = _state.value.copy(layout = layout.copy(timelineRatio = next))
    }

    /** 拖动分割条 B（直接改时间轴占比）。 */
    fun onDragSplitterB(deltaRatio: Double) {
        val layout = _state.value.layout
        val next = TodoLayoutMath.clampTimelineRatio(layout.timelineRatio + deltaRatio)
        _state.value = _state.value.copy(layout = layout.copy(timelineRatio = next))
    }

    /** 松手才落库（第 9 节第 57 条）。 */
    fun onSplitterRelease(kind: TodoLayoutState.SplitterKind) {
        val layout = _state.value.layout
        viewModelScope.launch {
            when (kind) {
                TodoLayoutState.SplitterKind.A ->
                    port.putSetting(
                        TodoSettingKeys.TODO_SPLITTER_RATIO,
                        String.format(java.util.Locale.US, "%.2f", 1.0 - layout.timelineRatio),
                    )
                TodoLayoutState.SplitterKind.B ->
                    port.putSetting(
                        TodoSettingKeys.TODO_SPLITTER_RATIO_B,
                        String.format(java.util.Locale.US, "%.2f", layout.timelineRatio),
                    )
            }
        }
    }

    /** 双击分割条：回默认值。 */
    fun onDoubleTapSplitter(kind: TodoLayoutState.SplitterKind) {
        val layout = _state.value.layout
        val next = when (kind) {
            TodoLayoutState.SplitterKind.A -> TodoLayoutMath.DOUBLE_TAP_RATIO_A
            TodoLayoutState.SplitterKind.B -> TodoLayoutMath.DOUBLE_TAP_RATIO_B
        }
        _state.value = _state.value.copy(layout = layout.copy(timelineRatio = next))
        onSplitterRelease(kind)
    }

    // ═════════════════════════════ 时间轴 ═══════════════════════════════════

    /** 缩放提交（夹到 1~24 小时/屏，丢弃非有限值）。 */
    fun onSpanChange(spanHours: Double) {
        val clamped = TimelineZoom.clampSpan(spanHours)
        _state.value = _state.value.copy(layout = _state.value.layout.copy(spanHours = clamped))
    }

    /** 横向滚动提交（丢弃非有限值）。 */
    fun onScrollChange(scrollPx: Double) {
        if (scrollPx.isNaN() || scrollPx.isInfinite()) return
        _state.value = _state.value.copy(layout = _state.value.layout.copy(scrollPx = scrollPx))
    }

    /** 双击空白：跨度回 24 小时并复位落点（「是否今天」由调用点判定一次后传入）。 */
    /**
     * 双击时间轴：跳到「已知时刻并居中」（30 号文档 §5.3）。
     *
     * - 视图日期 = 今天 → 跳到**此刻**并居中；
     * - 否则 → 跳到 0:00。
     *
     * 「是不是今天」由**调用点**一次性判定后传入（第 9 节第 9 条：不要在函数里再判一次，
     * 否则同一帧内两处判定可能不一致）。
     *
     * 落点用**当前缩放跨度**算，不用 `MAX_SPAN_HOURS`——双击不该顺手把缩放重置掉。
     */
    fun onDoubleTapTimeline(viewportWidth: Double, viewDateIsToday: Boolean) {
        val span = _state.value.layout.spanHours
        val nowMinute = if (viewDateIsToday) nowMinuteOfDay()?.toDouble() ?: 0.0 else 0.0
        val scroll = TimelineZoom.doubleTapScroll(
            viewportWidth = viewportWidth,
            spanHours = span,
            dayOffsetFromOrigin = _state.value.layout.originDayOffset,
            minuteOfDay = nowMinute,
        )
        _state.value = _state.value.copy(
            layout = _state.value.layout.copy(scrollPx = scroll),
        )
    }

    /** 时间轴设置弹层。 */
    fun setTimelineSheetOpen(open: Boolean) {
        _state.value = _state.value.copy(layout = _state.value.layout.copy(timelineSheetOpen = open))
    }

    /** 弹层「显示课程」开关：立刻写设置并重算（不做乐观翻转，写后 reload 用新值）。 */
    fun onToggleShowCourseBlock(enabled: Boolean) {
        viewModelScope.launch {
            port.putSetting(TodoSettingKeys.TODO_SHOW_COURSE_BLOCK, if (enabled) "true" else "false")
            reload()
        }
    }

    /**
     * 弹层「显示当前时间红线」开关：**先改本地状态**（红线立刻出现/消失），再异步写设置。
     *
     * 与课程开关不同：红线是纯渲染层效果，不涉及数据装载，因此不需要 reload；
     * 写库失败只弹提示条，不回滚界面（32 号文档第 9 节第 24 条同一口径）。
     */
    fun onToggleShowNowLineLocal(enabled: Boolean) {
        _state.value = _state.value.copy(
            settings = _state.value.settings.copy(showNowLine = enabled),
        )
        viewModelScope.launch {
            val ok = runCatching {
                port.putSetting(TodoSettingKeys.TODO_SHOW_NOW_LINE, if (enabled) "true" else "false")
            }.getOrDefault(false)
            if (!ok) showToast(TodoToggle.toastText(TodoToggle.ToastKind.FAILURE), undoable = false)
        }
    }

    /** 滑块松手才写库。 */
    fun onEventMinHeightCommit(value: Double) {
        viewModelScope.launch {
            port.putSetting(TodoSettingKeys.TODO_EVENT_MIN_HEIGHT, value.toInt().toString())
        }
    }

    // ═════════════════════════════ 角标 / 其它 ══════════════════════════════

    /** 当前角标数（未完成且已逾期）。底栏取这个数。 */
    val badgeCount: Int get() = _state.value.badgeCount

    companion object {
        /**
         * 会话记忆的视图日期（进程级单例，存活边界 = 进程）。
         *
         * 30 号文档 §7「进程被杀」行：视图日期回到默认（今天）。
         * 本字段为进程内静态，进程死亡即清空，符合该口径。
         */
        @Volatile
        var sessionViewDate: String? = null
            private set

        /** 日志 tag（验收取证用：能 grep 出「事件触发重查」）。 */
        private const val TAG = "TodoViewModel"
    }
}
