package com.workspace.timetable.ui.screens.todo.logic

/**
 * 议程排序三级键。依据 30_待办页.md §6.3 与第 9 节第 4、5 条：
 * 开始分钟数升序（无具体时间的排最末，用「无穷大」代替）
 * → 同一时刻按来源次序（课程 0、待办 1、日程 2）→ 按行标识键。
 */
enum class AgendaKind {
    COURSE,
    TODO,
    PLAN,
}

object AgendaSort {

    /** 来源次序：课程 0、待办 1、日程 2。 */
    fun sourceOrder(kind: AgendaKind): Int = when (kind) {
        AgendaKind.COURSE -> 0
        AgendaKind.TODO -> 1
        AgendaKind.PLAN -> 2
    }

    /** 一条议程行的排序输入。 */
    data class Row(
        val kind: AgendaKind,
        val startTimeRaw: String?,
        val rowKey: String,
    ) {
        val minute: Int get() = TodoTimeText.sortMinute(startTimeRaw)
        val source: Int get() = sourceOrder(kind)
    }

    /** 三级键比较器：分钟 → 来源 → 行标识键。 */
    val COMPARATOR: Comparator<Row> = Comparator { a, b ->
        val byMinute = a.minute.compareTo(b.minute)
        if (byMinute != 0) return@Comparator byMinute
        val bySource = a.source.compareTo(b.source)
        if (bySource != 0) return@Comparator bySource
        a.rowKey.compareTo(b.rowKey)
    }

    /** 课程节次换算：第 1 节 08:00（480）开始，每节 45 分钟、节间休息 5 分钟。 */
    fun periodStartMinute(period: Int): Int = 480 + (period - 1) * 50

    /** 课程结束分钟 = 开始 + (结束节次 − 开始节次 + 1) × 45。 */
    fun periodEndMinute(startPeriod: Int, endPeriod: Int): Int =
        periodStartMinute(startPeriod) + (endPeriod - startPeriod + 1) * 45

    /** 课程副行：`第 3–4 节 · 教一-201`（地点为空时只写节次）。 */
    fun courseSubtitle(startPeriod: Int, endPeriod: Int, location: String?): String {
        val periods = "第 $startPeriod–$endPeriod 节"
        val place = location?.trim().orEmpty()
        return if (place.isEmpty()) periods else "$periods · $place"
    }
}
