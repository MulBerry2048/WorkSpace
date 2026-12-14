package com.workspace.timetable.ui.screens.course.logic

import com.workspace.timetable.ui.screens.course.model.COURSE_COLORS

/**
 * 时间表列表页的文案与命名规则（15 第一部分）。
 */
object TimetableText {

    /** 副行「N 节课」：节次行数为 0 时按 1 显示，绝不显示「0 节课」（15 §7）。 */
    fun periodCountText(periodRows: Int): String = "${if (periodRows <= 0) 1 else periodRows} 节课"

    /** 在用 / 未用两态文案（15 §4.5），两态互斥。 */
    fun usingText(isUsing: Boolean): String = if (isUsing) "当前课表在用" else "未被使用"

    /**
     * 删除确认正文两套文案（15 §3、§9 第 9 条）：**不得混用**。
     *
     * 引用数为 0 时用户以为「删了不影响课表」；引用数大于 0 时必须写明所有引用它的
     * 课表都将换表，否则时刻全变而用户不知情。
     */
    fun deleteBody(name: String, refCount: Int): String =
        if (refCount <= 0) {
            "删除后不可恢复。"
        } else {
            "「$name」正被 $refCount 张课表使用，删除后这些课表将改用默认时间表。"
        }

    /**
     * 复制时的名称：`原名 副本`，重名依次试 `原名 副本 2` … `原名 副本 9`，
     * 仍冲突则拼时间戳尾数（15 §5 菜单点「复制」）。
     */
    fun copyName(original: String, existingNames: Set<String>, timestampSuffix: String = ""): String {
        val base = "$original 副本"
        if (base !in existingNames) return base
        for (n in 2..9) {
            val candidate = "$base $n"
            if (candidate !in existingNames) return candidate
        }
        val tail = timestampSuffix.ifBlank { System.currentTimeMillis().toString().takeLast(4) }
        return "$base $tail"
    }

    /** 异常空态的补充行（15 §3）。 */
    const val EMPTY_REBUILD_HINT = "默认 8 节，08:00 开始，每节 45 分钟"

    /** 页尾提示（15 §3）：仅当时间表数为 1 时出现。 */
    const val LAST_ONE_HINT = "至少保留一个时间表"
}

/**
 * 节假日页的文案（16 第二部分）。
 */
object HolidayText {

    /** 年份标题「2026 年 （3）」，括号前有一个空格，括号为全角（16 §3）。 */
    fun yearTitle(year: Int, count: Int): String = "$year 年 （$count）"

    /** 日期段：月份两位不补零 + 「 月 」，日补零（16 §2.2）。 */
    fun dateParts(date: String): Pair<String, String> {
        val parts = date.split("-")
        val month = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val day = parts.getOrNull(2)?.toIntOrNull() ?: 0
        return "$month 月" to day.toString().padStart(2, '0')
    }

    /** 填名称面板标题「10 月 01 日」：月份不补零、日补零（16 §3）。 */
    fun nameTitle(date: String): String {
        val (m, d) = dateParts(date)
        return "$m $d 日"
    }

    /** 页尾说明（16 §3）。 */
    fun footer(count: Int): String = "共 $count 天，课表中这些日期将置灰不上课"

    /** 达上限提示（16 §3）。 */
    const val LIMIT_HINT = "已达 30 天上限，如需调整请先删除"

    /** 名称为空的历史数据兜底（16 §7）。 */
    fun nameOrFallback(name: String): String = if (name.isBlank()) "名称缺失" else name

    /** 合计条数上限（16 §1.2）。 */
    val MAX: Int get() = CourseSecDefaults.HOLIDAY_MAX
}

/**
 * 课程清单页的文案与分组（16 第一部分）。
 */
object CourseListText {

    private val WEEK_LABELS = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

    /**
     * 星期文案。**0 是「不筛选」的哨兵，不是周日**（16 §9 第 1 条）：
     * 真实星期是 1…7，7 才是周日；把 0 当周日会让「全部星期」变成「只看周日」。
     */
    fun weekLabel(weekDay: Int): String =
        if (weekDay in 1..7) WEEK_LABELS[weekDay - 1] else "全部星期"

    /** 组标题「周一 （3）」，计数前有一个空格（16 §3）。 */
    fun groupTitle(dayOfWeek: Int, count: Int): String {
        val label = if (dayOfWeek in 1..7) WEEK_LABELS[dayOfWeek - 1] else "未分组"
        return "$label （$count）"
    }

    /**
     * 副行「第 3-4 节 · 教三 401 · 王老师」。
     *
     * 缺项时该段与其分隔符一并去掉，不留空段、不写「未填写」（16 §7）；
     * 无节次数据（起始节为 0 或结束小于起始）时整条副行不显示，且不出现「第 0 节」。
     */
    fun subtitle(start: Int, end: Int, location: String, teacher: String): String {
        if (start <= 0 || end < start) return ""
        val segs = ArrayList<String>(3)
        segs += PeriodMath.rangeText(start, end)
        if (location.isNotBlank()) segs += location.trim()
        if (teacher.isNotBlank()) segs += teacher.trim()
        return segs.joinToString(" · ")
    }

    /** 页尾统计（16 §3）：无搜索无筛选与有搜索或筛选是两套文案。 */
    fun footer(total: Int, hits: Int, days: Int, filtered: Boolean): String =
        if (filtered) {
            "命中 $hits 门 / 共 $total 门，分布在 $days 天"
        } else {
            "共 $total 门课程，分布在 $days 天"
        }

    /** 三套筛选空态文案互不共用（16 §3、§9 第 6 条）。 */
    fun emptyTitle(keyword: String, hasFilter: Boolean): String = when {
        keyword.isNotBlank() -> "没有找到「$keyword」相关的课程"
        hasFilter -> "没有符合条件的课程"
        else -> "这张课表还没有课程"
    }

    fun emptyDesc(keyword: String, hasFilter: Boolean): String = when {
        keyword.isNotBlank() && hasFilter -> "试试换一个关键词，或清除筛选条件"
        keyword.isNotBlank() -> "试试换个关键词，或检查是否有错别字"
        hasFilter -> "试试换一个星期或颜色"
        else -> "点右上角「添加」新建一门课程"
    }

    fun emptyAction(keyword: String, hasFilter: Boolean): String? = when {
        keyword.isNotBlank() && hasFilter -> "清除搜索与筛选"
        keyword.isNotBlank() -> "清除搜索"
        hasFilter -> "清除筛选"
        else -> "添加课程"
    }
}

/**
 * 课程清单 / 导入页的筛选组合逻辑：搜索与筛选是**与**关系，不是或（16 §5）。
 */
object CourseFilter {

    /** 搜索命中：课程名、教室、教师三者任一不区分大小写包含即命中。 */
    fun matchesKeyword(name: String, location: String, teacher: String, keyword: String): Boolean {
        val k = keyword.trim()
        if (k.isEmpty()) return true
        return name.contains(k, ignoreCase = true) ||
            location.contains(k, ignoreCase = true) ||
            teacher.contains(k, ignoreCase = true)
    }

    /** 星期筛选：0 = 不筛（16 §9 第 1 条）。 */
    fun matchesDay(dayOfWeek: Int, filterDay: Int): Boolean = filterDay !in 1..7 || dayOfWeek == filterDay

    /** 颜色筛选：空串 = 不筛；比较前先归一化，灰不会出现在课程色里。 */
    fun matchesColor(colorKey: String, filterColor: String): Boolean {
        if (filterColor.isBlank()) return true
        return com.workspace.timetable.ui.screens.course.model.normalizeCourseColor(colorKey) == filterColor
    }
}

/**
 * 导入页的颜色轮转（17 §6.1）：七色池按导入顺序轮转：蓝、红、橙、紫、绿、青、粉。
 * 来源里带颜色也**不读**。
 */
object ImportColors {

    fun at(index: Int): String = COURSE_COLORS[((index % COURSE_COLORS.size) + COURSE_COLORS.size) % COURSE_COLORS.size]
}
