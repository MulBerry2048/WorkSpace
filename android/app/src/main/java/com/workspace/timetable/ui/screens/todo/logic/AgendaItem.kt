package com.workspace.timetable.ui.screens.todo.logic

/**
 * 议程行模型（30_待办页.md §3.5 / §6.3）。
 *
 * 四类来源：当天课程、当天待办（只含未完成）、当天命中的重复日程，
 * 以及列表侧的已完成待办（分组区或混排）。
 */
sealed interface AgendaItem {
    /** 行标识键（三级排序键的最后一级）。 */
    val rowKey: String

    /** 排序用开始时刻（原始串，解析交给 TodoTimeText）。 */
    val startTimeRaw: String?

    val kind: AgendaKind

    /** 待办行：可勾选、可左滑删除、可点进编辑。 */
    data class TodoRow(
        val id: Long,
        val title: String,
        val note: String?,
        val place: String?,
        val projectName: String?,
        val startAt: String?,
        val endAt: String?,
        val done: Boolean,
        val doneAt: Long?,
        val sortIndex: Int,
    ) : AgendaItem {
        override val rowKey: String get() = "t:$id"
        override val startTimeRaw: String? get() = startAt
        override val kind: AgendaKind get() = AgendaKind.TODO

        /** 副行：有长期工程名时显示工程名，否则显示地点；两者都无则不显示该行。 */
        val subtitle: String? get() {
            val project = projectName?.trim().orEmpty()
            if (project.isNotEmpty()) return project
            val spot = place?.trim().orEmpty()
            return spot.ifEmpty { null }
        }

        /** 右侧时间文本（§3.6 五种组合）。 */
        val sideTime: String? get() = TodoTimeText.sideText(startAt, endAt)
    }

    /** 只读课程行：没有勾选框、没有左滑删除。 */
    data class CourseRow(
        val courseId: Long,
        val name: String,
        val startPeriod: Int,
        val endPeriod: Int,
        val location: String?,
        val colorKey: String,
    ) : AgendaItem {
        override val rowKey: String get() = "c:$courseId"
        override val kind: AgendaKind get() = AgendaKind.COURSE

        /** 课程分钟数由节次换算。 */
        override val startTimeRaw: String
            get() = TodoTimeText.formatMinutes(AgendaSort.periodStartMinute(startPeriod))

        val endTime: String get() = TodoTimeText.formatMinutes(
            AgendaSort.periodEndMinute(startPeriod, endPeriod),
        )

        val subtitle: String get() = AgendaSort.courseSubtitle(startPeriod, endPeriod, location)

        val sideTime: String get() = "$startTimeRaw–$endTime"
    }

    /**
     * 只读日程行：来自未结束的重复计划规则。
     *
     * ### 为什么 `rowKey` 必须带上开始分钟（同日多次发生）
     *
     * 一条重复规则**同一天可以发生两次**（如上午一次、下午一次）。键若只用 `planId`，
     * 两行的 `rowKey` 相同 → `LazyColumn` 的 `key` 冲突，表现为丢行、
     * 或滚动/重组时状态错位（勾选态、折叠态跑到错误的行上）。
     *
     * 键取「规则 id + 当天精确开始分钟」：
     * - **能区分同日多次**：两次发生的 `startMinute` 必然不同（同一分钟开始两次则是同一时刻，
     *   视觉上也合并成一格，不构成两行）；
     * - **不用下标**：`itemsIndexed` 的下标做 key 会在列表重排（改时间、增删行）时
     *   把状态错挂到别的行上，任务书明确禁止；
     * - **跨日不冲突**：`rowKey` 只在「同一天的议程列表」内比较，
     *   列表本身按单个日期装载，日期不进键也不会与别的日期撞。
     */
    data class PlanRow(
        val planId: Long,
        val title: String,
        val location: String?,
        val colorKey: String,
        val startMinute: Int,
        val durationMin: Int,
    ) : AgendaItem {
        override val rowKey: String get() = "p:$planId@$startMinute"
        override val kind: AgendaKind get() = AgendaKind.PLAN
        override val startTimeRaw: String get() = TodoTimeText.formatMinutes(startMinute)

        val endMinute: Int get() = startMinute + durationMin

        /** 日程副行只显示地点；无地点则不显示该行。 */
        val subtitle: String? get() = location?.trim()?.ifEmpty { null }

        val sideTime: String
            get() = "${TodoTimeText.formatMinutes(startMinute)}–${TodoTimeText.formatMinutes(endMinute)}"
    }
}

/**
 * 议程聚合与排序（30_待办页.md §6.3 与第 9 节第 1、2、3 条）：
 * - 议程**只装未完成待办**；已完成只由已完成区渲染，不得两处各出现一次
 * - 排序三级键：分钟数 → 来源次序 → 行标识键
 * - 自动折叠关闭时画「未完成 + 已完成」并集，按同一套三级键排序（不得靠「议程是否为空」决定分支）
 */
object AgendaBuilder {

    /**
     * 组装议程区（不含已完成分组）。
     *
     * @param showDone 显示已完成开关（关 → 已完成条目不展示，数据不删）
     * @param autoCollapse 已完成自动折叠开关（关 → 已完成与未完成混排；开 → 由调用方另起已完成区分组）
     */
    fun agenda(
        todos: List<AgendaItem.TodoRow>,
        courses: List<AgendaItem.CourseRow>,
        plans: List<AgendaItem.PlanRow>,
        showDone: Boolean,
        autoCollapse: Boolean,
    ): List<AgendaItem> {
        val pending = todos.filter { !it.done }
        val done = if (showDone) todos.filter { it.done } else emptyList()

        // 自动折叠开：议程只装未完成，已完成交给分组区
        // 自动折叠关：已完成与未完成混排（并集），排序同一套三级键
        val todoPart: List<AgendaItem> = if (autoCollapse) pending else pending + done

        return (todoPart + courses + plans).sortedWith(comparator())
    }

    /** 已完成分组区（仅在「自动折叠开 + 显示已完成开」时有内容）。 */
    fun completedGroup(
        todos: List<AgendaItem.TodoRow>,
        showDone: Boolean,
        autoCollapse: Boolean,
    ): List<AgendaItem.TodoRow> {
        if (!showDone || !autoCollapse) return emptyList()
        return todos.filter { it.done }.sortedWith(comparatorForTodo())
    }

    /** 「已完成（N）」的 N：仅当自动折叠开且显示已完成开时才非 0。 */
    fun completedCount(
        todos: List<AgendaItem.TodoRow>,
        showDone: Boolean,
        autoCollapse: Boolean,
    ): Int = completedGroup(todos, showDone, autoCollapse).size

    /**
     * 空态判定：**必须同时看「议程」「未完成」「已完成」三者，三者全空才算空**
     * （第 9 节第 3 条：只看前两者会让「刚勾完当天最后一条」进入空态）。
     */
    fun isEmpty(
        agendaItems: List<AgendaItem>,
        allTodos: List<AgendaItem.TodoRow>,
    ): Boolean = agendaItems.isEmpty() && allTodos.isEmpty()

    private fun comparator(): Comparator<AgendaItem> = Comparator { a, b ->
        val byMinute = TodoTimeText.sortMinute(a.startTimeRaw)
            .compareTo(TodoTimeText.sortMinute(b.startTimeRaw))
        if (byMinute != 0) return@Comparator byMinute
        val bySource = AgendaSort.sourceOrder(a.kind).compareTo(AgendaSort.sourceOrder(b.kind))
        if (bySource != 0) return@Comparator bySource
        a.rowKey.compareTo(b.rowKey)
    }

    private fun comparatorForTodo(): Comparator<AgendaItem.TodoRow> = Comparator { a, b ->
        val byMinute = TodoTimeText.sortMinute(a.startAt).compareTo(TodoTimeText.sortMinute(b.startAt))
        if (byMinute != 0) return@Comparator byMinute
        a.rowKey.compareTo(b.rowKey)
    }

    /**
     * 按 32_待办设置.md §3.4 的「待办页的实际排法」排序待办列表：
     * - CREATED：按 `sortIndex` 升序（新建的插在最前）
     * - DUE：按结束时刻解析后的分钟数升序；无结束时刻或解析失败排最末；同一时刻再按开始时刻升序
     * - DATE：先按所属日期，同一天再按开始时刻解析后的分钟数升序
     *
     * 注意 agenda() 用的是「开始时刻」三级键（30 号文档 §6.3 的议程口径），
     * 与本函数是两套口径，调用方按「设置排序是否生效」选择，不得混用。
     */
    fun sortTodos(
        todos: List<AgendaItem.TodoRow>,
        mode: TodoSortMode,
        ownerDateOf: (AgendaItem.TodoRow) -> String = { "" },
    ): List<AgendaItem.TodoRow> = when (mode) {
        TodoSortMode.CREATED -> todos.sortedWith(compareBy({ it.sortIndex }, { it.id }))
        TodoSortMode.DUE -> todos.sortedWith(
            compareBy(
                { TodoTimeText.sortMinute(it.endAt) },
                { TodoTimeText.sortMinute(it.startAt) },
                { it.id },
            ),
        )
        TodoSortMode.DATE -> todos.sortedWith(
            compareBy(
                { ownerDateOf(it) },
                { TodoTimeText.sortMinute(it.startAt) },
                { it.id },
            ),
        )
    }
}
