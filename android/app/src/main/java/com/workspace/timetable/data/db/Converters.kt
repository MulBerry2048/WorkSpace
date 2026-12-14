package com.workspace.timetable.data.db

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 查询参数的日期 / 时刻转换工具（03 §5.6）。
 *
 * ### 为什么这里**没有** `@TypeConverter`
 *
 * 03 号文档 §5.6 给了两条硬约束，照抄在此以免后来人"顺手补上"：
 * 1. **不得给「可空整数与整数」这类恒等映射再注册转换器**——会被判为重复转换而编译失败；
 * 2. **不得把实体字段改成转换器类型**——列类型会从 INTEGER 变成 TEXT，
 *    全部索引与迁移随之失效。
 *
 * 因此库内实体字段一律原始类型（整数 / 文本 / 可空整数 / 可空文本），
 * 本对象只提供**查询参数与派生计算**用的格式化 / 解析 / 换算，不改变任何列类型。
 */
object DateTimeFormats {

    /** 日历日期的落库格式：定长 10 字符，零填充，字典序即时间序。 */
    const val DATE_PATTERN: String = "yyyy-MM-dd"

    /** 时刻的落库格式：定长 5 字符，24 小时制零填充。 */
    const val TIME_PATTERN: String = "HH:mm"

    private fun dateFormat(): SimpleDateFormat = SimpleDateFormat(DATE_PATTERN, Locale.US)

    private fun timeFormat(): SimpleDateFormat = SimpleDateFormat(TIME_PATTERN, Locale.US)

    /** 把 epoch 毫秒格式化成 `yyyy-MM-dd`（按设备时区）。 */
    fun formatDate(epochMillis: Long): String = dateFormat().format(Date(epochMillis))

    /** 把 epoch 毫秒格式化成 `HH:mm`（按设备时区）。 */
    fun formatTime(epochMillis: Long): String = timeFormat().format(Date(epochMillis))

    /**
     * 解析 `yyyy-MM-dd`，失败返回 null（**绝不抛异常**：路由参数非法时按「没给」处理）。
     */
    fun parseDateOrNull(text: String?): Long? {
        val raw = text?.trim().orEmpty()
        if (raw.length != DATE_PATTERN.length) return null
        return try {
            dateFormat().apply { isLenient = false }.parse(raw)?.time
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * 解析时刻，兼容「带 T 的日期时间混合串」。
     *
     * 读取侧必须对 `2026-11-30T08:00` 这种串容错（取最后两段作为时与分），
     * 但**写库时不得产生该形态**（03 §5.1）。
     *
     * @return 一天内的分钟数（0~1439），解析失败返回 null
     */
    fun parseMinuteOfDayOrNull(text: String?): Int? {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return null
        // 带 T 的混合串：取最后两段
        val timePart = if (raw.contains('T')) raw.substringAfterLast('T') else raw
        val pieces = timePart.split(':')
        if (pieces.size < 2) return null
        val hour = pieces[0].toIntOrNull() ?: return null
        val minute = pieces[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }

    /** 一天内的分钟数格式化成 `HH:mm`。 */
    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val safe = minuteOfDay.coerceIn(0, 24 * 60 - 1)
        return String.format(Locale.US, "%02d:%02d", safe / 60, safe % 60)
    }

    /**
     * 今天之前 / 当天判断用的「今天的日期串」。
     * 「未完成且已逾期」的判据是 `ownerDate <= today`（字典序即时间序）。
     */
    fun today(now: Long = System.currentTimeMillis()): String = formatDate(now)

    /** 在某日期串上加 N 天，返回新的日期串；解析失败返回原串。 */
    fun plusDays(dateText: String, days: Int): String {
        val base = parseDateOrNull(dateText) ?: return dateText
        val calendar = Calendar.getInstance().apply {
            timeInMillis = base
            add(Calendar.DAY_OF_MONTH, days)
        }
        return formatDate(calendar.timeInMillis)
    }

    /** 两个日期串之间相差的天数；任一解析失败返回 0。 */
    fun daysBetween(fromDate: String, toDate: String): Int {
        val from = parseDateOrNull(fromDate) ?: return 0
        val to = parseDateOrNull(toDate) ?: return 0
        return ((to - from) / 86_400_000L).toInt()
    }
}
