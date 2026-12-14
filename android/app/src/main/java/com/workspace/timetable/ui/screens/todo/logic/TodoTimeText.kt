package com.workspace.timetable.ui.screens.todo.logic

/**
 * 时间串解析与展示文本的唯一实现。
 *
 * 依据 30_待办页.md：
 * - §6.4 时间串解析口径（唯一实现，供「列表右侧时间显示」「议程排序」「时间轴定位」三处共用）
 * - §3.6 右侧时间文本五种组合
 * - §3.4 当前事项卡的时间文本与剩余时间
 * - 第 9 节第 4、5 条：排序键必须用解析后的分钟数，不得直接比较时间字符串
 */
object TodoTimeText {

    /** §6.4：解析成「相对当天 0:00 的分钟数」；无效返回 null。 */
    fun parseMinuteOfDay(raw: String?): Int? {
        if (raw == null) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        // 历史 ISO 串（含日期与 T）：先取 T 之后那一段
        val timePart = if (trimmed.contains('T')) {
            trimmed.substringAfter('T', missingDelimiterValue = "")
        } else {
            trimmed
        }
        if (timePart.isEmpty()) return null

        val pieces = timePart.split(':')
        if (pieces.size < 2) return null // 只有日期没有时刻 → 无效

        val hour = pieces[0].trim().toIntOrNull() ?: return null
        val minute = pieces[1].trim().toIntOrNull() ?: return null
        if (hour !in 0..23) return null
        if (minute !in 0..59) return null
        // 秒（第三段）一律不计入
        return hour * 60 + minute
    }

    /** 排序用分钟数：解析失败按「无时间」处理并排最末（用无穷大代替）。 */
    fun sortMinute(raw: String?): Int = parseMinuteOfDay(raw) ?: Int.MAX_VALUE

    /** 规整成 `HH:mm`；无效返回 null。 */
    fun formatTime(raw: String?): String? {
        val minutes = parseMinuteOfDay(raw) ?: return null
        return formatMinutes(minutes)
    }

    fun formatMinutes(minutes: Int): String {
        val hour = minutes / 60
        val minute = minutes % 60
        return "${pad2(hour)}:${pad2(minute)}"
    }

    private fun pad2(value: Int): String = if (value < 10) "0$value" else value.toString()

    /**
     * §3.6 右侧时间文本五种组合（待办行 / 课程行共用）：
     * 两端都有 `08:00–18:00`；只有开始 `08:00`；只有结束 `–18:00`（前导短横线）；
     * 都没有 → null（不显示时间文本）；历史 ISO 串取 T 之后。
     */
    fun sideText(startRaw: String?, endRaw: String?): String? {
        val start = formatTime(startRaw)
        val end = formatTime(endRaw)
        return when {
            start != null && end != null -> "$start–$end"
            start != null -> start
            end != null -> "–$end"
            else -> null
        }
    }

    /**
     * §3.4 当前事项卡时间文本：两端 `09:00–10:30`；只有开始 `09:00 开始`；
     * 只有结束 `10:30 结束`；都没有 → null。
     *
     * 注意与 [sideText] 的区别：卡上要把缺失的那一端写成「开始 / 结束」，
     * 不得把绘制边界当成真实区间拼成 `14:30–16:30`（30 号文档第 9 节第 15 条）。
     */
    fun cardRangeText(startRaw: String?, endRaw: String?): String? {
        val start = formatTime(startRaw)
        val end = formatTime(endRaw)
        return when {
            start != null && end != null -> "$start–$end"
            start != null -> "$start 开始"
            end != null -> "$end 结束"
            else -> null
        }
    }

    /** §3.4 剩余时间：`还剩 N 分钟`；剩余 ≤1 分钟为 `即将结束`；终点未知 → null。 */
    fun remainingText(nowMinute: Int?, endMinute: Int?): String? {
        if (nowMinute == null || endMinute == null) return null
        val remain = endMinute - nowMinute
        if (remain <= 1) return "即将结束"
        return "还剩 $remain 分钟"
    }

    /** §3.4 剩余时间是否用红色：判据为「剩余 ≤1 分钟」。 */
    fun remainingIsUrgent(nowMinute: Int?, endMinute: Int?): Boolean {
        if (nowMinute == null || endMinute == null) return false
        return endMinute - nowMinute <= 1
    }
}
