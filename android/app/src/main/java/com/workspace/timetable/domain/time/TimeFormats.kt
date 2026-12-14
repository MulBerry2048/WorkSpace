package com.workspace.timetable.domain.time

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 三类时间值的读写格式（**唯一真相源**）。
 *
 * 依据 03 §5.1「三类时间值的存法」：
 * - 日历日期存 `yyyy-MM-dd`，定长 10 字符、零填充，字典序即时间序；
 * - 时刻存 `HH:mm`，定长 5 字符、24 小时制、零填充，永不出现「8:00」；
 * - 瞬时时间点存 epoch 毫秒（本对象不处理，由调用方直接用 Long）。
 *
 * 另按 03 §5.1 末段：读取侧必须对 `2026-11-30T08:00` 这种带 `T` 的串容错
 * （取最后两段作为时与分），但**写库时不得产生该形态**。
 */
object TimeFormats {

    private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")

    /** 解析 `yyyy-MM-dd`；非法（含空、非零填充、越界日期）返回 null，不抛异常。 */
    fun parseDate(text: String?): LocalDate? {
        if (text.isNullOrEmpty() || text.length != 10) return null
        return try {
            // 用 ofPattern 的严格解析：非零填充（2026-1-5）会被拒
            LocalDate.parse(text, DATE)
        } catch (e: Exception) {
            null
        }
    }

    /** 格式化为 `yyyy-MM-dd`（零填充）。 */
    fun formatDate(date: LocalDate): String = date.format(DATE)

    /**
     * 解析时刻为「当天第几分钟」（0..1439）。
     *
     * 合法形态只有 `HH:mm`；按 03 §5.1 额外容忍带 `T` 或空格的日期时间串，
     * 取最后两段作为时与分。解析失败返回 null。
     */
    fun parseTime(text: String?): Int? {
        if (text.isNullOrEmpty()) return null
        // 容错：`2026-11-30T08:00` / `2026-11-30 08:00` → 取最后一段 `08:00`
        val candidate = when {
            text.length == 5 -> text
            text.contains('T') -> text.substringAfterLast('T')
            text.contains(' ') -> text.substringAfterLast(' ')
            else -> return null
        }
        if (candidate.length != 5 || candidate[2] != ':') return null
        val hh = candidate.substring(0, 2).toIntOrNull() ?: return null
        val mm = candidate.substring(3, 5).toIntOrNull() ?: return null
        if (candidate.substring(0, 2).length != 2 || candidate.substring(3, 5).length != 2) return null
        if (hh !in 0..23 || mm !in 0..59) return null
        return hh * 60 + mm
    }

    /** 把「当天第几分钟」格式化为 `HH:mm`；越界按 24 小时回绕（跨零点场景）。 */
    fun formatTime(minuteOfDay: Int): String {
        val wrapped = ((minuteOfDay % 1440) + 1440) % 1440
        return TIME.format(java.time.LocalTime.of(wrapped / 60, wrapped % 60))
    }

    /** 日期 + 时刻 → 当天第几分钟偏移后的完整 local date-time；用于事件开始时刻换算。 */
    fun at(date: LocalDate, minuteOfDay: Int): java.time.LocalDateTime =
        date.atStartOfDay().plusMinutes(minuteOfDay.toLong())
}
