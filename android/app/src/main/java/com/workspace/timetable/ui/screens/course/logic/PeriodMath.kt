package com.workspace.timetable.ui.screens.course.logic

/**
 * 节次时刻运算：`HH:mm` 解析 / 格式化、固定时长重算、相邻冲突判定。
 *
 * 规则来源：15 §3.4、§5、§9 第 3/4/13/15 条。要点：
 *  - 重算步长是「每节时长 + 课间」，不是只加时长，否则课间被吃掉（§9 第 3 条）。
 *  - 冲突是**相邻比较**，且「后一节开始 == 前一节结束」**不算**冲突（§9 第 4 条）。
 *  - 23:59 之后的溢出计入冲突，避免静默产出一条假时间（§9 第 15 条）。
 */
object PeriodMath {

    /** 一个节次的起止时刻，`HH:mm`。 */
    data class Slot(val start: String, val end: String)

    /** 一天的分钟数；23:59 = 1439。超出即视为跨天溢出。 */
    const val MINUTES_PER_DAY = 24 * 60

    /** 严格的 `HH:mm`：两位时 + 两位分，时 0…23、分 0…59。非法返回 null，**不抛异常**。 */
    fun parseMinutes(text: String): Int? {
        val v = text.trim()
        if (v.length != 5) return null
        if (v[2] != ':') return null
        val h = v.substring(0, 2).toIntOrNull() ?: return null
        val m = v.substring(3, 5).toIntOrNull() ?: return null
        if (v[0] !in '0'..'9' || v[1] !in '0'..'9' || v[3] !in '0'..'9' || v[4] !in '0'..'9') return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    /** 分钟数格式化成 `HH:mm`；超出一天的值截到 23:59（15 §7「时刻跨天」）。 */
    fun formatMinutes(minutes: Int): String {
        val m = minutes.coerceIn(0, MINUTES_PER_DAY - 1)
        return "${(m / 60).toString().padStart(2, '0')}:${(m % 60).toString().padStart(2, '0')}"
    }

    /**
     * 按固定时长逐节重算：第 i 节开始 = 首节开始 + i × (时长 + 课间)。
     *
     * @param firstStartMin 第 1 节的开始时刻（分钟）。取不到时调用方传 08:00 = 480。
     * @param durationMin 每节时长 30…90。
     * @param breakMin 课间，恒 10（15 §9 第 17 条：界面不提供输入）。
     * @param count 节数，1…20。
     */
    fun rebuildFixed(
        firstStartMin: Int,
        durationMin: Int,
        breakMin: Int,
        count: Int,
    ): List<Slot> {
        val n = count.coerceAtLeast(0)
        val step = durationMin + breakMin
        return (0 until n).map { i ->
            val start = firstStartMin + i * step
            Slot(formatMinutes(start), formatMinutes(start + durationMin))
        }
    }

    /**
     * 冲突行下标（0 基）。判定三条件：
     *  1. 任一行时刻解析失败；
     *  2. 任一行结束不晚于开始（含相等）；
     *  3. 相邻两节：后一节开始 **早于** 前一节结束。
     *
     * 返回的下标升序去重。
     */
    fun conflictIndices(slots: List<Slot>): List<Int> {
        val bad = sortedSetOf<Int>()
        val mins = ArrayList<Pair<Int, Int>?>(slots.size)
        for (s in slots) {
            val a = parseMinutes(s.start)
            val b = parseMinutes(s.end)
            mins += if (a == null || b == null) null else a to b
        }
        for (i in slots.indices) {
            val r = mins[i] ?: run { bad += i; null } ?: continue
            if (r.second <= r.first) bad += i
        }
        for (i in 1 until slots.size) {
            val prev = mins[i - 1] ?: continue
            val cur = mins[i] ?: continue
            if (cur.first < prev.second) bad += i
        }
        return bad.toList()
    }

    /** 吸底说明条文案（15 §2.4）：有节次写末节结束时刻，0 节只写「共 0 节」。 */
    fun footerText(slots: List<Slot>): String {
        if (slots.isEmpty()) return "共 0 节"
        val last = slots.last().end
        return "共 ${slots.size} 节，最后一节 $last 结束"
    }

    /** 节次区间文案：「第 3 节」/「第 3-4 节」（课程清单副行用，16 §3）。 */
    fun rangeText(start: Int, end: Int): String =
        if (end > start) "第 $start-$end 节" else "第 $start 节"
}
