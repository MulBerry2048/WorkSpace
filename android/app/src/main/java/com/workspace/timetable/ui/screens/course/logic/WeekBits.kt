package com.workspace.timetable.ui.screens.course.logic

/**
 * 周次位掩码工具。
 *
 * **唯一真相是「周次集合」**（13 §9 第 5 条）：第 w 周对应 bit `(w - 1)`，w 从 1 起。
 * 不得退回「起周~止周 + 全/单/双」三态——那套表达不了 1/3/7/9 这种不规则集合，
 * 且只要动一下控件就会把 1,3,5,7 压平成 1-7。
 *
 * 有效周号范围 1…30（学期周数上限，14 §3.1 第 7 项）；越界周号一律丢弃。
 */
object WeekBits {

    /** 学期周数上限 30，对应 bit 0…29。 */
    const val MAX_WEEKS = 30

    /** 把周号集合压成位掩码；越界周号丢弃。 */
    fun of(weeks: Iterable<Int>): Long {
        var bits = 0L
        for (w in weeks) {
            if (w in 1..MAX_WEEKS) bits = bits or (1L shl (w - 1))
        }
        return bits
    }

    /** 位掩码还原成升序周号列表。 */
    fun toList(bits: Long): List<Int> {
        val out = ArrayList<Int>(MAX_WEEKS)
        for (w in 1..MAX_WEEKS) {
            if (bits and (1L shl (w - 1)) != 0L) out += w
        }
        return out
    }

    /** 翻转某一周（异或该位）；越界周号不处理，原样返回。 */
    fun toggle(bits: Long, week: Int): Long {
        if (week !in 1..MAX_WEEKS) return bits
        return bits xor (1L shl (week - 1))
    }

    /** 是否选中某一周。 */
    fun has(bits: Long, week: Int): Boolean =
        week in 1..MAX_WEEKS && (bits and (1L shl (week - 1)) != 0L)

    /** 1…weeks 全选。 */
    fun allOf(weeks: Int): Long = of(1..weeks.coerceIn(1, MAX_WEEKS))

    /** 清空。 */
    fun clear(): Long = 0L

    /** 两个集合是否有交集（冲突判定用，13 §5.9 第 5 步）。 */
    fun intersects(a: Long, b: Long): Boolean = (a and b) != 0L

    /**
     * 按学期周数裁剪掉高位周。
     *
     * 14 §7 记录了原实现的一个真缺口：把学期周数改小后，`course.weekBits` 一个都不改，
     * 第 11…19 周的选择在库里还在；只有在这门课被重新打开并保存时才会被按 1…10 重写。
     * 本函数就是那次重写的裁剪动作——调用点只在「保存课程」路径上，读路径不裁剪。
     */
    fun truncate(bits: Long, weeks: Int): Long {
        val limit = weeks.coerceIn(1, MAX_WEEKS)
        return bits and ((1L shl limit) - 1L)
    }

    /** 已选周数。 */
    fun count(bits: Long): Int = java.lang.Long.bitCount(bits and ((1L shl MAX_WEEKS) - 1L))

    /**
     * 周次摘要文案，形如「第 1-3,5 周」；空集返回「未选择周次」（13 §3 周次摘要）。
     *
     * 连续 ≥2 周压成 `a-b`（半角连字符，与文档原文一致）；单周只写数字。
     */
    fun summary(bits: Long): String {
        val weeks = toList(bits)
        if (weeks.isEmpty()) return "未选择周次"

        val parts = ArrayList<String>()
        var runStart = weeks[0]
        var prev = weeks[0]
        for (i in 1..weeks.size) {
            val cur = if (i < weeks.size) weeks[i] else Int.MIN_VALUE
            if (cur == prev + 1) {
                prev = cur
                continue
            }
            parts += if (prev > runStart) "$runStart-$prev" else "$runStart"
            if (i < weeks.size) {
                runStart = cur
                prev = cur
            }
        }
        return "第 " + parts.joinToString(",") + " 周"
    }
}
