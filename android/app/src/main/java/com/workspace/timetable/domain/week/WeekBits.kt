package com.workspace.timetable.domain.week

/**
 * 周次位掩码的集合运算、裁剪、文本压缩与解析（**全项目唯一实现**）。
 *
 * 依据 03 §5.4「单双周与重复规则的存法」：
 * - 周次不是三列而是单个 32 位整数位掩码，第 N 周对应第 N−1 位（最低位为第 1 周）；
 * - 解析期上限 30 位；入库必须裁到该课表学期周数；
 * - 交集判定冲突：两位掩码按位与不为 0 才可能冲突。
 *
 * 依据 52 §4.2 第 5/9 列：压缩成区间、单双周推导；
 * 依据 52 §4.9：导入周次语法（全周 / 单周 / 双周 / 区间 / 后缀单双周 / 全角逗号）。
 */
object WeekBits {

    /** 空掩码（一周都不上）。 */
    const val EMPTY: Int = 0

    /** 位掩码最大周数：第 N 周对应左移 N−1 位（03 §5.4、50 §4.5）。 */
    const val MAX_WEEKS: Int = 30

    /** 学期周数合法区间（52 §4.1）。 */
    private const val MIN_SEMESTER_WEEKS = 1

    /** 由周次集合构造位掩码；越界周次被忽略。 */
    fun ofWeeks(weeks: Collection<Int>): Int {
        var bits = 0
        for (w in weeks) {
            if (w in 1..MAX_WEEKS) bits = bits or (1 shl (w - 1))
        }
        return bits
    }

    /** 前 [count] 周全选的掩码；count ≤ 0 或 > 30 时夹取。 */
    fun fullMask(count: Int): Int {
        val n = count.coerceIn(0, MAX_WEEKS)
        if (n >= MAX_WEEKS) return (1 shl MAX_WEEKS) - 1
        if (n <= 0) return EMPTY
        return (1 shl n) - 1
    }

    /** 单周（第 1、3、5… 周）掩码，前 [upTo] 周范围内。 */
    fun oddMask(upTo: Int = MAX_WEEKS): Int = oddMask() and fullMask(upTo)

    /** 单周掩码的完整 30 位版本。 */
    fun oddMask(): Int {
        var bits = 0
        var w = 1
        while (w <= MAX_WEEKS) {
            bits = bits or (1 shl (w - 1))
            w += 2
        }
        return bits
    }

    /** 双周（第 2、4、6… 周）掩码，前 [upTo] 周范围内。 */
    fun evenMask(upTo: Int = MAX_WEEKS): Int = evenMask() and fullMask(upTo)

    /** 双周掩码的完整 30 位版本。 */
    fun evenMask(): Int {
        var bits = 0
        var w = 2
        while (w <= MAX_WEEKS) {
            bits = bits or (1 shl (w - 1))
            w += 2
        }
        return bits
    }

    /** 第 [week] 周是否命中。越界周次不命中。 */
    fun contains(bits: Int, week: Int): Boolean {
        if (week !in 1..MAX_WEEKS) return false
        return (bits and (1 shl (week - 1))) != 0
    }

    /** 掩码命中的周次升序列表。 */
    fun toWeeks(bits: Int): List<Int> =
        (1..MAX_WEEKS).filter { contains(bits, it) }

    /** 交集。 */
    fun and(a: Int, b: Int): Int = a and b

    /** 并集。 */
    fun or(a: Int, b: Int): Int = a or b

    /** 差集（a 去掉 b 命中的周）。 */
    fun minus(a: Int, b: Int): Int = a and b.inv()

    /** 是否有交集（冲突判据的一半）。 */
    fun intersects(a: Int, b: Int): Boolean = (a and b) != 0

    /**
     * 裁到学期周数（03 §5.4：入库上限必须裁到该课表的学期周数）。
     *
     * 学期周数 ≤ 0 时视为「不限周数」，只夹到 30 位；
     * 大于 30 时按 30 位算。
     */
    fun clipTo(bits: Int, semesterWeeks: Int): Int {
        if (semesterWeeks <= 0) return bits and fullMask(MAX_WEEKS)
        val n = semesterWeeks.coerceIn(MIN_SEMESTER_WEEKS, MAX_WEEKS)
        return bits and fullMask(n)
    }

    /**
     * 压缩成区间文本（52 §4.2 第 5 列）：相邻周合并成「起-止」，单独一周写单个数。
     *
     * 例：命中 1、2、3、5、6 → `1-3,5-6`；命中 1、3、5 → `1,3,5`；空掩码 → 空串。
     */
    fun compactText(bits: Int): String {
        val weeks = toWeeks(bits)
        if (weeks.isEmpty()) return ""
        val parts = mutableListOf<String>()
        var runStart = weeks[0]
        var runEnd = weeks[0]
        for (i in 1 until weeks.size) {
            if (weeks[i] == runEnd + 1) {
                runEnd = weeks[i]
            } else {
                parts += if (runStart == runEnd) "$runStart" else "$runStart-$runEnd"
                runStart = weeks[i]
                runEnd = weeks[i]
            }
        }
        parts += if (runStart == runEnd) "$runStart" else "$runStart-$runEnd"
        return parts.joinToString(",")
    }

    /**
     * 单双周标签（52 §4.2 第 9 列推导规则，逐条对上）：
     * - 掩码为 0 → `全周`
     * - 命中的周全是奇数且命中数 > 1 → `单周`
     * - 命中的周全是偶数且命中数 > 1 → `双周`
     * - 其余（含只命中一周、奇偶混合）→ `全周`
     */
    fun parityLabel(bits: Int): String {
        val weeks = toWeeks(bits)
        if (weeks.isEmpty()) return "全周"
        if (weeks.size <= 1) return "全周"
        val allOdd = weeks.all { it % 2 == 1 }
        if (allOdd) return "单周"
        val allEven = weeks.all { it % 2 == 0 }
        if (allEven) return "双周"
        return "全周"
    }

    /**
     * 解析导入周次语法（52 §4.9）。
     *
     * 支持：空 → 失败；`全周`/`全部` → 30 位满掩码；`单周`/`双周`；
     * 逗号分隔多段（半角或全角）；单段 `起-止`（也接受 `~` 与 `—`）；
     * 末尾带 `单周`/`双周` 后缀（先解析主体再按位与）。
     *
     * 解析结果掩码为 0 也判失败。
     */
    fun parse(text: String?): Int? {
        if (text == null) return null
        var raw = text.trim()
        if (raw.isEmpty()) return null

        // 后缀单双周（含「后缀单独成串」的情形）
        var paritySuffix: String? = null
        if (raw.length > 2 && raw.endsWith("单周")) {
            paritySuffix = "单周"
            raw = raw.dropLast(2).trim()
        } else if (raw.length > 2 && raw.endsWith("双周")) {
            paritySuffix = "双周"
            raw = raw.dropLast(2).trim()
        }
        if (raw.isEmpty()) return null

        var bits: Int = when (raw) {
            "全周", "全部" -> fullMask(MAX_WEEKS)
            "单周" -> oddMask()
            "双周" -> evenMask()
            else -> {
                // 逗号分隔多段（半角 + 全角都接受）
                val segments = raw.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
                if (segments.isEmpty()) return null
                var acc = 0
                for (seg in segments) {
                    val segBits = parseSegment(seg) ?: return null
                    acc = acc or segBits
                }
                acc
            }
        }

        when (paritySuffix) {
            "单周" -> bits = bits and oddMask()
            "双周" -> bits = bits and evenMask()
        }

        return if (bits == 0) null else bits
    }

    /** 解析单段：`起-止` 闭区间或单个整数。越界一律失败。 */
    private fun parseSegment(seg: String): Int? {
        // 三种区间符：半角连字符、波浪号、破折号
        val rangeMatch = Regex("^(\\d{1,2})\\s*[-~—]\\s*(\\d{1,2})$").matchEntire(seg)
        if (rangeMatch != null) {
            val from = rangeMatch.groupValues[1].toIntOrNull() ?: return null
            val to = rangeMatch.groupValues[2].toIntOrNull() ?: return null
            if (from < 1 || to > MAX_WEEKS || from > to) return null
            var acc = 0
            for (w in from..to) acc = acc or (1 shl (w - 1))
            return acc
        }
        val single = seg.toIntOrNull()
        if (single != null) {
            if (single !in 1..MAX_WEEKS) return null
            return 1 shl (single - 1)
        }
        return null
    }
}
