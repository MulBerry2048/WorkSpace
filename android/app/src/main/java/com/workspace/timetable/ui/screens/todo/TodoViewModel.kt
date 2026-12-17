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
                    // **当前卡必须先算**：它决定布局形态（两块 / 三块），
                    // 而 A 条比例的口径随形态切换（D39，见 seedSplitterRatios）。
                    // 修复前它排在 layout 之后，等于「先定比例口径、后定形态」。
                    val card = currentCardOf(rows, courses, plans, viewDate)
                    _state.value = _state.value.copy(currentCard = card)
                    val layout = seedSplitterRatios(
                        resetTimelineIfDefaultChanged(settings),
                        settings,
                    )
                    _state.value = _state.value.copy(
                        loading = false,
                        error = false,
                        agenda = agenda,
                        completed = completed,
                        allTodos = allTodos,
                        completedExpanded = completedExpandedMemory,
                        settings = settings,
                        layout = layout,
                        currentCard = card,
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
     * 把设置里的分割条比例播种进 [TodoLayoutState]（D39 修复）。
     *
     * ## 修复前为什么「拖完退出再进就复位」
     *
     * `onSplitterRelease` 确实把比例写进了 `todo.splitterRatio(B)`，读也读得回来
     * ——`loadSettings()` 把它读到 `settings.splitterRatio`。但**渲染从不读那个字段**：
     * `NarrowBody` 用的是 `state.layout.timelineRatio / listRatio`，而这两个字段
     * 只在拖动回调里被写，**进页时没有任何播种点**，永远停在 data class 默认值
     * （0.65 / 0.55）。于是「拖到 0.4 → 退出 → 重进 → 又是 0.55」。
     *
     * 现在进页时按 settings 播种，两个量的口径与 `onSplitterRelease` 的写入口径**必须对称**：
     *
     * | settings 字段 | 含义 | 播种到 |
     * |---|---|---|
     * | `splitterRatio`（A）| 三块时 = 上区占比 = 1 − 时间轴；两块时 = 列表占比 | 三块 → `timelineRatio = 1 − v`；两块 → `listRatio = v` |
     * | `splitterRatioB` | 时间轴占可用高比例 | `timelineRatio` |
     *
     * ## 为什么每次 reload 都播种，而不是只在进页播一次
     *
     * `reload()` 也会被「数据已恢复」事件触发。但那时用户的拖动值已经在内存
     * （`layout`）里、且与 settings 一致（松手即落库），重播不会改变任何值；
     * 反过来，若只在进页播一次，那么「在设置页改了比例 → 回待办页」这条路
     * 就不会反映到布局上（`reload` 是那条路唯一的汇合点）。
     * 播种是**幂等的纯函数**，代价只有两次浮点赋值。
     */
    private fun seedSplitterRatios(
        layout: TodoLayoutState,
        settings: TodoPageSettings,
    ): TodoLayoutState {
        val hasCard = _state.value.currentCard != null
        return if (hasCard) {
            // 三块：时间轴的唯一权威是 `splitterRatioB`；列表是剩余量，不受 A 影响。
            // （A 条在 `onSplitterRelease` 里写的是「1 − 时间轴占比」，
            //   这里换回来就能对称复原；但若 B 有值，以 B 为准——它是直接量。）
            layout.copy(
                timelineRatio = TodoLayoutMath.clampTimelineRatio(settings.splitterRatioB),
            )
        } else {
            // 两块：A 就是列表占比
            layout.copy(
                listRatio = TodoLayoutMath.clampListRatio(settings.splitterRatio),
            )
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

    /**
     * 分割条开始拖动：置 `draggingSplitter`。
     *
     * 这个字段修复前**定义了但从未被写入**（全工程只有 `TodoLayoutState` 的声明处），
     * 所以渲染层无法区分「拖动中」与「已松手」。D39 的两处依赖它：
     * 1. 拖动中**不得**插值（必须 1:1 跟手）；
     * 2. 松手后的复位过渡只在非拖动时启动。
     */
    fun onSplitterDragStart(kind: TodoLayoutState.SplitterKind) {
        _state.value = _state.value.copy(layout = _state.value.layout.copy(draggingSplitter = kind))
    }

    /**
     * 分割条 A 的拖动：**分两种布局，控制量不同**（D39 修复）。
     *
     * ## 修复前错在哪
     *
     * 修复前只有一个分支，无条件写 `timelineRatio`：
     * ```kotlin
     * val next = timelineRatioFromSplitterA(ratioForSplitterA(layout.timelineRatio) + delta)
     * layout.copy(timelineRatio = next)      // ← 两块布局时也走这里
     * ```
     * 但两块布局的渲染读的是 **`listRatio`**（`TodoScreen.NarrowBody`：
     * `card == null` → `TodoLayoutMath.twoBlock(listRatio = state.layout.listRatio)`）。
     * 于是**两块布局下拖 A 完全没反应**：改的是没人读的 `timelineRatio`。
     * 这正是「分割条 A 在两块布局下无反应」的成因。
     *
     * ## 两种布局各自的量（30 §2.1 / §3.3 第 22 条）
     *
     * | 布局 | 拖 A 改谁 | 方向 |
     * |---|---|---|
     * | 两块（无当前卡）| `listRatio` | 向下拖 = 列表变大 |
     * | 三块（有当前卡）| `timelineRatio` | 向下拖 = 时间轴变小（= 列表变大）|
     *
     * **方向为什么要换号**：`detectVerticalDragGestures` 的 `dragAmount` 向下为正。
     * 两块的 `listRatio` 就是「列表占比」，向下拖列表变大 → 直接加。
     * 三块里 A 条位于列表下方，它的「上区」是列表、「下区」是（当前卡 + 时间轴），
     * 向下拖是把 A 往下推 = 列表变大 = **时间轴占比变小**；而 A 传入的是
     * `1 − timelineRatio`（上区占比），所以要 `+delta` 到上区、再取 `1 −` 换回。
     *
     * @param deltaRatio 手指位移折算出的比例增量（**已按容器真实高度换算**，向下为正）
     */
    fun onDragSplitterA(deltaRatio: Double) {
        val layout = _state.value.layout
        val hasCard = _state.value.currentCard != null
        _state.value = if (hasCard) {
            // 三块：A 的「上区」= 列表 = 1 − 时间轴占比，加完再换回时间轴占比
            val nextTimeline = TodoLayoutMath.timelineRatioFromSplitterA(
                TodoLayoutMath.clampSplitterARatio(
                    TodoLayoutMath.ratioForSplitterA(layout.timelineRatio) + deltaRatio,
                ),
            )
            _state.value.copy(layout = layout.copy(timelineRatio = nextTimeline))
        } else {
            // 两块：A 直接就是列表占比
            _state.value.copy(
                layout = layout.copy(
                    listRatio = TodoLayoutMath.clampListRatio(layout.listRatio + deltaRatio),
                ),
            )
        }
    }

    /**
     * 分割条 B 的拖动：**只在三块布局存在**，它直接改时间轴占比。
     *
     * 两块布局下 B 条根本不渲染（`NarrowBody` 里 `if (card != null)` 才加），
     * 所以这里不需要分支；若真被调到，写 `timelineRatio` 也不会被两块布局读到，
     * 属无害但无意义的写入——保留单分支是为了让「B = 时间轴」这条语义不含糊。
     *
     * 方向：B 条在（当前卡）与时间轴之间，**向下拖 = 时间轴变小**。
     * 但 `dragAmount` 向下为正、`timelineRatio` 是时间轴占比，
     * 所以这里要**取负**。修复前是直接 `+ deltaRatio`，导致
     * **向下拖时间轴反而变大**（方向反了）。
     */
    fun onDragSplitterB(deltaRatio: Double) {
        val layout = _state.value.layout
        val next = TodoLayoutMath.clampTimelineRatio(layout.timelineRatio - deltaRatio)
        _state.value = _state.value.copy(layout = layout.copy(timelineRatio = next))
    }

    /**
     * 松手才落库（第 9 节第 57 条 / 30 §6.1 的写入时机表）。
     *
     * ## 三块布局必须**两个键一起写**（D39 修复的关键点）
     *
     * 三块布局里 A 与 B 拖的是**同一个量**（时间轴占比），只是 A 的角度是「上区占比」。
     * 修复前 A 只写 `TODO_SPLITTER_RATIO = 1 − timeline`、B 只写
     * `TODO_SPLITTER_RATIO_B = timeline`，而进页播种读的是键 B——
     * **结论：拖 A 的值永远读不回来**（实测拖 A 后落库 0.3903，重进仍是 0.65 的位置）。
     *
     * 现在三块布局下**无论拖 A 还是 B，两个键都写、且写的是同一件事的两种表达**：
     * - `TODO_SPLITTER_RATIO   = 1 − timeline`（上区占比，A 的口径）
     * - `TODO_SPLITTER_RATIO_B = timeline`（时间轴占比，B 的口径）
     *
     * 这样两键始终自洽，播种时读哪个都对，也就不再依赖「上次拖的是哪条」。
     *
     * ## 两块布局
     *
     * 只有 A 存在，它拖的是 `listRatio`，写进 `TODO_SPLITTER_RATIO`。
     * 修复前无条件按「A = 1 − timelineRatio」写，而两块渲染读 `listRatio`
     * ——写入值与渲染值不是同一个量，重进必然复位。
     */
    fun onSplitterRelease(kind: TodoLayoutState.SplitterKind) {
        val layout = _state.value.layout
        val hasCard = _state.value.currentCard != null
        // 先清「拖动中」标志：渲染层据此启动复位过渡（D39）
        _state.value = _state.value.copy(
            layout = _state.value.layout.copy(draggingSplitter = null),
        )
        viewModelScope.launch {
            if (hasCard) {
                // 三块：两键同写，保持自洽
                port.putSetting(
                    TodoSettingKeys.TODO_SPLITTER_RATIO,
                    String.format(java.util.Locale.US, "%.4f", 1.0 - layout.timelineRatio),
                )
                port.putSetting(
                    TodoSettingKeys.TODO_SPLITTER_RATIO_B,
                    String.format(java.util.Locale.US, "%.4f", layout.timelineRatio),
                )
            } else {
                when (kind) {
                    // 两块：A 就是列表占比
                    TodoLayoutState.SplitterKind.A ->
                        port.putSetting(
                            TodoSettingKeys.TODO_SPLITTER_RATIO,
                            String.format(java.util.Locale.US, "%.4f", layout.listRatio),
                        )
                    // B 在两块布局不渲染；真被调到就记时间轴占比，不污染 A 的键
                    TodoLayoutState.SplitterKind.B ->
                        port.putSetting(
                            TodoSettingKeys.TODO_SPLITTER_RATIO_B,
                            String.format(java.util.Locale.US, "%.4f", layout.timelineRatio),
                        )
                }
            }
        }
    }

    /** 双击分割条：回默认值（A→0.45 / B→0.65，30 §3.3 第 150 行）。 */
    fun onDoubleTapSplitter(kind: TodoLayoutState.SplitterKind) {
        val layout = _state.value.layout
        val hasCard = _state.value.currentCard != null
        _state.value = when (kind) {
            TodoLayoutState.SplitterKind.A ->
                if (hasCard) {
                    // 三块：双击 A 复位到「上区 0.45」→ 时间轴占比 0.55
                    _state.value.copy(
                        layout = layout.copy(
                            timelineRatio = TodoLayoutMath.timelineRatioFromSplitterA(
                                TodoLayoutMath.DOUBLE_TAP_RATIO_A,
                            ),
                        ),
                    )
                } else {
                    // 两块：双击 A 复位到列表占比 0.45（不夹，直接就是目标值）
                    _state.value.copy(
                        layout = layout.copy(listRatio = TodoLayoutMath.DOUBLE_TAP_RATIO_A),
                    )
                }

            TodoLayoutState.SplitterKind.B ->
                _state.value.copy(
                    layout = layout.copy(timelineRatio = TodoLayoutMath.DOUBLE_TAP_RATIO_B),
                )
        }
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

    /**
     * 点日期标签：**弹簧**滚到该天并居中，同时把跨度切回 24 小时/屏
     * （D53，原项目 `TodoScreen.kt:1941-2001`）。
     *
     * ## 原项目为什么这么写（逐条照搬的口径）
     *
     * 原项目注释记录了一个真实 bug 与它的修法（用户 m46140 第 ① 条「时间轴放大后
     * 点击日期不能正确回到该日，会往一个日期快速跳过去」）：
     *
     * 最初的做法是「一边把 span 从当前值插值到 24h、一边把 scroll 从当前值插值到目标」。
     * 两个量**不同坐标系**——目标 scroll 是按 24h/屏算出来的，而起始 scroll 是按当时的
     * 放大比例算出来的；动画中间某一帧把两者线性相加，等于「拿 A 坐标系的位移去配
     * B 坐标系的天宽」，画面会在前段先朝错误方向窜一下再回来。
     *
     * 现在的口径（原项目 `I-10`「缩放与定位：先换算、再一次落位」）：
     * ① 先把当前**视野中心的小时**记下来（唯一在缩放前后不变的东西）；
     * ② 切到 24h/屏后，用同一个小时反算出新坐标系下的起始 scroll；
     * ③ 从起点弹簧动画到终点——**动画期间天宽恒定**，不存在两套坐标系相加减。
     *
     * ## 本工程与原项目的两处差异（有意为之）
     *
     * 1. **起点换算**：原项目用 `TimelineZoom.hourAt` + `scrollToShowHour`；本工程的
     *    `TimelineZoom` 只有 `scrollToHours`（左缘小时），所以这里用
     *    `左缘小时 + 半屏小时` 得到视野中心小时，再用 `doubleTapScroll` 反算——
     *    语义等价（都是「同一个时刻在屏幕上保持不动」），且不新增未验证的换算函数。
     * 2. **弹簧参数**：原项目是 `DampingRatioNoBouncy + StiffnessMediumLow`。
     *    本工程的 `Tokens.Motion` 没有对应令牌，这里沿用同一组常量值（无回弹、中低刚度），
     *    并在下方常量里写明出处，避免以后有人以为是随手取的。
     *
     * @param viewportWidth 时间轴视口宽（px）。由调用点传入——本类不持有布局尺寸。
     * @param dayOffsetFromOrigin 目标日相对画布原点的天数。
     */
    suspend fun jumpToDateWithSpring(viewportWidth: Double, dayOffsetFromOrigin: Double) {
        if (viewportWidth <= 0.0 || viewportWidth.isNaN() || viewportWidth.isInfinite()) return
        val layout = _state.value.layout
        val fromSpan = TimelineZoom.clampSpan(layout.spanHours)
        val toSpan = TimelineZoom.MAX_SPAN_HOURS
        val fromPph = TimelineZoom.pxPerHour(viewportWidth, fromSpan)
        val toPph = TimelineZoom.pxPerHour(viewportWidth, toSpan)
        if (fromPph <= 0.0 || toPph <= 0.0) return

        // ① 视野中心时刻（缩放前后唯一不变量）
        val centerHours = TimelineZoom.scrollToHours(layout.scrollPx, viewportWidth, fromSpan) +
            fromSpan / 2.0
        // ② 切到 24h/屏后，同一个中心时刻对应的起始 scroll
        val startScroll = centerHours * toPph - viewportWidth / 2.0
        // ③ 目标：该天 12:00 落在视口正中
        val toScroll = TimelineZoom.dateLabelScroll(viewportWidth, dayOffsetFromOrigin)

        // 先切跨度：一旦切了，下面每帧都用同一个 `toPph`，天宽恒定。
        _state.value = _state.value.copy(layout = layout.copy(spanHours = toSpan))
        val controller = androidx.compose.animation.core.Animatable(0f)
        controller.animateTo(
            targetValue = 1f,
            animationSpec = androidx.compose.animation.core.spring(
                dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
            ),
        ) {
            val scroll = startScroll + (toScroll - startScroll) * value
            _state.value = _state.value.copy(
                layout = _state.value.layout.copy(scrollPx = scroll),
            )
        }
        // 落位到精确终点：动画收尾的浮点残差会让「该天居中」差几个像素。
        _state.value = _state.value.copy(
            layout = _state.value.layout.copy(scrollPx = toScroll),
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
