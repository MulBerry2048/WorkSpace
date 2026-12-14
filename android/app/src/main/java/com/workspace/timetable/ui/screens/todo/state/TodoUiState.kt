package com.workspace.timetable.ui.screens.todo.state

import com.workspace.timetable.ui.screens.todo.logic.AgendaItem
import com.workspace.timetable.ui.screens.todo.logic.TodoSortMode
import com.workspace.timetable.ui.screens.todo.logic.TodoTimeText

/**
 * 待办页（TodoRoute）的整屏 UI 状态。
 *
 * 用多个小 State 类而不是一个巨型 data class：单类参数 ≤ 40 个是硬约束，
 * 30 号文档一屏的元素远超这个数。
 */
data class TodoUiState(
    /** 视图日期 `yyyy-MM-dd`（三层来源解算后的结果）。 */
    val viewDate: String = "",
    /** 今天 `yyyy-MM-dd`。 */
    val today: String = "",
    /** 正在加载（骨架屏）。 */
    val loading: Boolean = true,
    /** 读库失败（错误态）。 */
    val error: Boolean = false,
    /** 议程区（含已完成混排，按自动折叠开关决定）。 */
    val agenda: List<AgendaItem> = emptyList(),
    /** 已完成分组（自动折叠开且显示已完成开时才有内容）。 */
    val completed: List<AgendaItem.TodoRow> = emptyList(),
    /** 当天全部待办（判空态要同时看它）。 */
    val allTodos: List<AgendaItem.TodoRow> = emptyList(),
    /** 已完成分组是否展开（进程内记忆，换天不重置）。 */
    val completedExpanded: Boolean = true,
    /** 底部导航「待办」角标：未完成且已逾期条数（供底栏取数）。 */
    val badgeCount: Int = 0,
    /** 各设置的当前值。 */
    val settings: TodoPageSettings = TodoPageSettings(),
    /** 布局与时间轴的视图状态。 */
    val layout: TodoLayoutState = TodoLayoutState(),
    /** 当前有事项卡（条件显示）。 */
    val currentCard: CurrentEventCard? = null,
    /** 待确认的勾选值：todoId → 目标值（**优先于库里的值**）。 */
    val pendingDone: Map<Long, Boolean> = emptyMap(),
    /** 提示条。 */
    val toast: TodoToast? = null,
    /** 列表是否滚到顶（页签重击时置一次，页面侧消费）。 */
    val listScrollToTopSignal: Int = 0,
    /** 长按菜单：被长按的那一行（null = 未打开）。 */
    val longPressRow: AgendaItem.TodoRow? = null,
    /** 课程详情浮层：被点的课程行（null = 未打开）。 */
    val courseSheet: AgendaItem.CourseRow? = null,
) {
    /** 顶栏第 2 行日期文字。 */
    val dateText: String get() = com.workspace.timetable.ui.screens.todo.logic.TodoViewDate.dateText(viewDate)

    /** 是否非今天（决定「 · 非今天」后缀与「回到今天」胶囊）。 */
    val isToday: Boolean
        get() = com.workspace.timetable.ui.screens.todo.logic.TodoViewDate.isToday(viewDate, today)

    /** 空态：议程、未完成、已完成三者全空（第 9 节第 3 条）。 */
    val isEmpty: Boolean
        get() = !loading && !error && agenda.isEmpty() && allTodos.isEmpty()

    /** 某一行渲染用的完成态：待确认值优先。 */
    fun effectiveDone(row: AgendaItem.TodoRow): Boolean =
        pendingDone[row.id] ?: row.done

    /** 右侧时间文本（§3.6）。 */
    fun sideTimeOf(row: AgendaItem.TodoRow): String? = TodoTimeText.sideText(row.startAt, row.endAt)
}

/**
 * 待办页读到的 10 个设置项（30 号文档 §6.1）。
 *
 * 默认值与 32_待办设置.md §6.1 / 出厂种子逐项一致。
 */
data class TodoPageSettings(
    val sortMode: TodoSortMode = TodoSortMode.CREATED,
    val showDone: Boolean = true,
    val autoCollapse: Boolean = true,
    val defaultTimelineHours: Int = 24,
    val showNowLine: Boolean = true,
    val showCourseBlock: Boolean = true,
    val splitterRatio: Double = 0.55,
    val splitterRatioB: Double = 0.65,
    val eventMinHeight: Double = 40.0,
    /** 外观设置页的刻度显示间隔（密度下限）。 */
    val timelineTickMinutes: Int = 30,
)

/**
 * 布局与时间轴视图状态。
 *
 * 注意：这里存的都是**用户偏好**（比例、跨度、滚动位置），不是每帧解算结果。
 */
data class TodoLayoutState(
    /** 时间轴占可用高的比例（三块布局）。 */
    val timelineRatio: Double = 0.65,
    /** 列表占比（两块布局）。 */
    val listRatio: Double = 0.55,
    /** 一屏时长（小时），夹在 1~24。 */
    val spanHours: Double = 24.0,
    /** 横向滚动位置（像素，任意实数）。 */
    val scrollPx: Double = 0.0,
    /** 画布原点平移天数（跨天平移用，同帧修正滚动位置）。 */
    val originDayOffset: Double = 0.0,
    /** 本次进入时的默认一屏时长（「设置值是否真的变了」作重置条件，第 9 节第 60 条）。 */
    val appliedDefaultHours: Int = 24,
    /** 时间轴设置弹层是否打开。 */
    val timelineSheetOpen: Boolean = false,
    /** 日历对话框是否打开。 */
    val calendarOpen: Boolean = false,
    /** 正在拖动的分割条（null = 没在拖）。 */
    val draggingSplitter: SplitterKind? = null,
) {
    enum class SplitterKind { A, B }
}

/** 当前有事项卡的内容。 */
data class CurrentEventCard(
    val title: String,
    val rangeText: String?,
    val remainingText: String?,
    val remainingUrgent: Boolean,
    val kind: com.workspace.timetable.ui.screens.todo.logic.AgendaKind,
    val targetId: Long,
    val colorKey: String,
)

/**
 * 底部提示条。
 *
 * @param seq 自增序号：**计时键用序号，不用文案**（第 9 节第 45 条）
 * @param undoable true = 撤销条（5 秒，带「撤销」）；false = 失败提示（3 秒，纯文案）
 */
data class TodoToast(
    val seq: Long,
    val text: String,
    val undoable: Boolean,
    val targetTodoId: Long = 0L,
)
