package com.workspace.timetable.ui.screens.timetable.logic

/**
 * 周次位掩码（`course.weekBits`）的解析与文案生成（12 §6.1、§7）。
 *
 * 口径：**第 N 周 = 第 N−1 位**（位 0 表示第 1 周）。
 *
 * 文案规则（12 §6.1 逐条）：
 * - 取第 1~学期周数 位为真的周号；
 * - 连续区间压成「起-止」，不连续用逗号连接；
 * - 整体包成「第 … 周」；
 * - 全 0 时输出「未设置周次」。
 *
 * **不得**输出「单周 / 双周」字样（12 §7：浮层里没有单双周标记，那两个词只出现在
 * 导入导出的周次列解析里）。
 */
object WeekBits {

    /** 学期周数的夹取区间（10 §2.4：1~30）。 */
    private const val MIN_WEEKS = 1
    private const val MAX_WEEKS = 30

    /** 第 [week] 周（1 起）是否命中掩码。 */
    fun contains(week: Int, bits: Int): Boolean {
        if (week < 1) return false
        val shift = week - 1
        if (shift > 30) return false
        return (bits shr shift) and 1 == 1
    }

    /** 把掩码展开成命中周号的升序列表，只保留 1~[semesterWeeks] 范围内的。 */
    fun weeksOf(bits: Int, semesterWeeks: Int): List<Int> {
        val total = semesterWeeks.coerceIn(MIN_WEEKS, MAX_WEEKS)
        val out = ArrayList<Int>(total)
        for (w in 1..total) if (contains(w, bits)) out.add(w)
        return out
    }

    /**
     * 掩码 → 「第 … 周」文案。
     *
     * 连续区间压成「起-止」；单周写单个数；不连续用英文逗号连接（12 §7 示例
     * 「第 1,3,5,7,9,11,13,15,17,19 周」用的就是半角逗号）。
     */
    fun describe(bits: Int, semesterWeeks: Int): String {
        val weeks = weeksOf(bits, semesterWeeks)
        if (weeks.isEmpty()) return "未设置周次"
        val parts = ArrayList<String>()
        var runStart = weeks[0]
        var prev = weeks[0]
        for (i in 1 until weeks.size) {
            val w = weeks[i]
            if (w == prev + 1) {
                prev = w
                continue
            }
            parts.add(rangeText(runStart, prev))
            runStart = w
            prev = w
        }
        parts.add(rangeText(runStart, prev))
        return "第 " + parts.joinToString(",") + " 周"
    }

    private fun rangeText(from: Int, to: Int): String =
        if (from == to) from.toString() else "$from-$to"
}
