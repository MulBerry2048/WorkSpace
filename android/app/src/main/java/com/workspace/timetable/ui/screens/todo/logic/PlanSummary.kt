package com.workspace.timetable.ui.screens.todo.logic

/**
 * 计划候选行副行摘要（31_待办编辑.md §3.5 与第 9 节第 28 条）。
 *
 * 要求：必须把「每月 / 每年」的具体日期写出来，并且「不重复」要**单独成一支**。
 * 缺「不重复」支路会让该频率落进「每天」，副行显示成一句与用户所选不符的频率。
 */
object PlanSummary {

    private val WEEK_LABELS = arrayOf("一", "二", "三", "四", "五", "六", "日")

    /**
     * @param freq 规则频率：`NONE` / `WEEKLY` / `MONTHLY` / `YEARLY` / 其它
     * @param byDay 星期集合（1=周一 … 7=周日），仅 WEEKLY 用
     * @param monthDay 每月第几日，仅 MONTHLY / YEARLY 用
     * @param yearMonth 每年第几月，仅 YEARLY 用
     * @param startTime 开始时刻 `HH:mm`
     */
    fun line(
        freq: String?,
        byDay: List<Int>,
        monthDay: Int,
        yearMonth: Int,
        startTime: String?,
    ): String {
        val prefix = when (freq?.trim()) {
            "NONE" -> "不重复"
            "WEEKLY" -> {
                val labels = byDay.sorted().mapNotNull { day ->
                    WEEK_LABELS.getOrNull(day - 1)
                }
                if (labels.isEmpty()) "每周" else "每周" + labels.joinToString("、")
            }
            "MONTHLY" -> "每月 $monthDay 日"
            "YEARLY" -> "每年 $yearMonth 月 $monthDay 日"
            else -> "每天"
        }
        val time = TodoTimeText.formatTime(startTime)
        return if (time == null) prefix else "$prefix $time"
    }
}

/**
 * 待办编辑页的交付物（31_待办编辑.md §3.6 / §6.2）。
 *
 * 关键约束（第 9 节第 13、14 条）：
 * - 行的身份用**列表下标**，不用数据 id：本次会话新加的条目 id 一律为 0，
 *   按下标才能只操作被点的那一条
 * - 交付物删除是否二次确认按「id 是否大于 0」判断：已落库的要确认，本次会话新加的直接删
 */
object DeliverableRules {

    const val KIND_START = "START"
    const val KIND_END = "END"
    const val OWNER_TYPE_TODO = "todo"

    /** 类型标签文案。 */
    fun kindLabel(kind: String?): String = if (kind?.trim() == KIND_END) "结束" else "开始"

    /** 该行是否需要二次确认：id > 0（已落库）才需要。 */
    fun needsConfirmBeforeDelete(id: Long): Boolean = id > 0

    /**
     * 按类型插入到对应组末尾（两组的相对次序保持「开始组在前、结束组在后」）。
     * 返回新列表，不修改入参。
     */
    fun <T> insertByKind(existing: List<T>, kindOf: (T) -> String?, newItem: T, newKind: String): List<T> {
        val startGroup = existing.filter { kindOf(it) != KIND_END }
        val endGroup = existing.filter { kindOf(it) == KIND_END }
        return if (newKind == KIND_END) {
            startGroup + endGroup + newItem
        } else {
            startGroup + newItem + endGroup
        }
    }

    /** 名称去首尾空白后是否为空（仅有空白字符也视为空）。 */
    fun isBlankName(name: String?): Boolean = name?.trim().isNullOrEmpty()

    const val MAX_NAME_LENGTH = 40
}
