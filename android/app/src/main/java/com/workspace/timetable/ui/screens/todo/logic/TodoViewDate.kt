package com.workspace.timetable.ui.screens.todo.logic

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * 待办页视图日期的**三层来源**，顺序不许反。
 *
 * 依据 00_索引.md §8 硬指令（「待办页视图日期另有会话记忆这第三层来源」）与
 * 02_信息架构与导航.md §3 参数行 3a、30_待办页.md §1.1 与 §5 交互表：
 *
 * ① 路由参数 `viewDate`（通知深链带进来的 yyyy-MM-dd）
 * ② 会话记忆（进程级单例，存活边界 = 进程）
 * ③ 今天
 *
 * 另外两条必须照做：
 * - 30 号文档第 9 节第 59 条：视图日期只由「进入时携带的日期」「用户操作」「页签重击」三种来源改变，
 *   不得在本页与路由参数之间做双向同步，否则用户拖时间轴换的天留不住。
 * - 第 9 节第 58 条：页签重击要回顶并把视图日期重置为今天，但不得重置分割比例。
 */
object TodoViewDate {

    private val ISO: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
    private val CAPSULE: DateTimeFormatter = DateTimeFormatter.ofPattern("MM/dd", Locale.US)
    private val MONTH_DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy年M月d日", Locale.CHINA)

    private val WEEKDAYS = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    private val WEEKDAYS_FULL = arrayOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")

    /** 解析 `yyyy-MM-dd`；空串、空白、格式错、非法日期一律返回 null。 */
    fun parse(raw: String?): LocalDate? {
        if (raw == null) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            LocalDate.parse(trimmed, ISO)
        } catch (e: DateTimeParseException) {
            null
        }
    }

    fun format(date: LocalDate): String = date.format(ISO)

    /**
     * 三层来源的顺序实现：**参数 → 记忆 → 今天**。
     *
     * @param routeViewDate 路由参数 `viewDate`（空串 = 沿用会话记忆或今天）
     * @param sessionMemory 会话记忆里的视图日期（可为 null）
     * @param today 今天（由调用点传入，便于测试与「同一判据」）
     */
    fun resolve(routeViewDate: String?, sessionMemory: String?, today: String): String {
        parse(routeViewDate)?.let { return format(it) }
        parse(sessionMemory)?.let { return format(it) }
        return today
    }

    /** 页签重击：视图日期重置为今天（分割比例由调用方原样保留）。 */
    fun onTabReselect(today: String): String = today

    /** 顶栏第 2 行日期文字：`2026年11月10日 星期二`；非法日期返回空串。 */
    fun dateText(raw: String?): String {
        val date = parse(raw) ?: return ""
        val weekday = WEEKDAYS_FULL[date.dayOfWeek.value - 1]
        return "${date.format(MONTH_DAY)} $weekday"
    }

    /** 是否今天（供「非今天」后缀、回到今天胶囊、双击落点共用同一判据）。 */
    fun isToday(viewDate: String?, today: String): Boolean {
        val view = parse(viewDate) ?: return false
        val now = parse(today) ?: return false
        return view == now
    }

    /** 日期胶囊文案：`11/11 周二`。 */
    fun capsuleText(raw: String?): String {
        val date = parse(raw) ?: return ""
        val weekday = WEEKDAYS[date.dayOfWeek.value - 1]
        return "${date.format(CAPSULE)} $weekday"
    }

    /** 日历对话框月份标题：`2026 年 11 月`。 */
    fun monthTitle(year: Int, month: Int): String = "$year 年 $month 月"

    /** 月份 ±1，跨年自动进位 / 借位。 */
    fun shiftMonth(year: Int, month: Int, delta: Int): Pair<Int, Int> {
        val base = year * 12 + (month - 1) + delta
        val newYear = Math.floorDiv(base, 12)
        val newMonth = Math.floorMod(base, 12) + 1
        return newYear to newMonth
    }

    /** 某年某月的天数。 */
    fun daysInMonth(year: Int, month: Int): Int =
        java.time.YearMonth.of(year, month).lengthOfMonth()

    /** 判断视图日期相对今天的天数差（供时间轴画布原点平移使用，正数=未来）。 */
    fun daysFromToday(viewDate: String?, today: String): Int {
        val view = parse(viewDate) ?: return 0
        val now = parse(today) ?: return 0
        return java.time.temporal.ChronoUnit.DAYS.between(now, view).toInt()
    }
}
