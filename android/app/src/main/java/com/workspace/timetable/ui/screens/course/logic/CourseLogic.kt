package com.workspace.timetable.ui.screens.course.logic

import com.workspace.timetable.ui.screens.course.model.CourseRow

/**
 * 保存作用范围（13 §1.2）。
 *
 * | 模式 | 实际作用范围 |
 * |---|---|
 * | 新建 | 恒 [ALL_WEEKS]，路由带来的 scope 被强制覆盖 |
 * | 复制 | 恒 [ALL_WEEKS]（复制走新增路径） |
 * | 编辑 | 等于路由 scope；空串时等于 [ALL_WEEKS] |
 */
object Scope {

    const val THIS_WEEK = "thisWeek"
    const val ALL_WEEKS = "allWeeks"

    /**
     * 由路由的 `scope` 与是否编辑态算出真实作用范围。
     *
     * 大小写严格匹配，不自动转小写去「猜用户意思」（02 §7.2）；
     * 非法值落回 [ALL_WEEKS]。
     */
    fun resolve(rawScope: String, isEdit: Boolean): String {
        if (!isEdit) return ALL_WEEKS
        return if (rawScope.trim() == THIS_WEEK) THIS_WEEK else ALL_WEEKS
    }
}

/** 编辑态 / 复制态判定（13 §1.1）。 */
object EditMode {

    /** `isEdit = (courseId > 0) || (mode == "edit")`，两者是「或」的关系。 */
    fun isEdit(courseId: Long, mode: String): Boolean = courseId > 0L || mode.trim() == "edit"

    /** `isCopyMode = !isEdit && sourceCourseId > 0`。 */
    fun isCopy(isEdit: Boolean, sourceCourseId: Long): Boolean = !isEdit && sourceCourseId > 0L

    /** 顶栏标题三态（13 §3）。 */
    fun title(isEdit: Boolean, isCopy: Boolean): String = when {
        isEdit -> "编辑课程"
        isCopy -> "复制课程"
        else -> "添加课程"
    }
}

/** 「本周」取值（13 §9 第 2 条）。 */
object WeekContext {

    /**
     * 路由 `weekOfContext` 优先；为 0（或负数）时取课表当前周；两者都非法回落 1。
     *
     * 必须取**打开详情那一刻**的周，不得取保存那一刻的库当前周——跨周日会写错周次。
     */
    fun resolve(routeWeek: Int, currentWeek: Int): Int {
        if (routeWeek > 0) return routeWeek
        if (currentWeek > 0) return currentWeek
        return 1
    }
}

/** 字符串硬截断（13 §3、§7：输入即截断，第 N+1 个字符起打不进去）。 */
object TextLimits {

    fun truncate(text: String, max: Int): String =
        if (text.length <= max) text else text.substring(0, max)
}

/** 课表设置页的取值收敛（14 §7、§9 第 25/27 条）。 */
object SettingsBounds {

    /** 一天课程节数：显示按 1…30 收敛，下拉只提供 1…20（14 §3.1 第 6 项）。 */
    fun periodCount(raw: Int): Int = raw.coerceIn(1, CourseSecDefaults.SETTINGS_PERIOD_COUNT_MAX)

    /** 一天课程节数的显示值：历史数据可能是 1…30（14 §7）。 */
    fun periodCountDisplay(raw: Int): Int = raw.coerceIn(1, CourseSecDefaults.PERIOD_COUNT_FALLBACK_MAX)

    /** 学期周数收敛 1…30。 */
    fun semesterWeeks(raw: Int): Int = raw.coerceIn(
        CourseSecDefaults.SEMESTER_WEEKS_MIN,
        CourseSecDefaults.SEMESTER_WEEKS_MAX,
    )

    /** 当前周收敛到 1…学期周数（14 §9 第 9 条：不留「当前周 20 / 学期 16 周」的非法组合）。 */
    fun currentWeek(raw: Int, semesterWeeks: Int): Int =
        raw.coerceIn(1, semesterWeeks(semesterWeeks))

    /** 格子不透明度：先向下取到 5 的倍数，再收进 40…100（14 §3.1 第 23 项）。 */
    fun opacity(raw: Int): Int {
        val snapped = (raw / CourseSecDefaults.GRID_OPACITY_STEP) * CourseSecDefaults.GRID_OPACITY_STEP
        return snapped.coerceIn(CourseSecDefaults.GRID_OPACITY_MIN, CourseSecDefaults.GRID_OPACITY_MAX)
    }

    /** 切周方式：未知值收敛 `seamless`（14 §9 第 25 条）。 */
    fun weekSwitchMode(raw: String?): String =
        if (raw?.trim() == "paged") "paged" else "seamless"

    /** 横竖手势：未知值收敛 `separate`（14 §9 第 25 条）。 */
    fun gestureAxes(raw: String?): String =
        if (raw?.trim() == "together") "together" else "separate"

    /**
     * 文字颜色档位收敛成 0…2。
     *
     * 3 = 「自定义」，该档**禁用不可点、不落库**（14 §9 第 29 条）；
     * 历史数据里的 3 按「自动」= 2 处理，与课表页收敛口径一致。
     */
    fun textColorOption(raw: Int): Int = raw.coerceIn(0, 2)

    /** 课程格子高度 40…80。 */
    fun gridHeight(raw: Int): Int = raw.coerceIn(CourseSecDefaults.GRID_HEIGHT_MIN, CourseSecDefaults.GRID_HEIGHT_MAX)

    /** 格子圆角 0…16。 */
    fun gridRadius(raw: Int): Int = raw.coerceIn(CourseSecDefaults.GRID_RADIUS_MIN, CourseSecDefaults.GRID_RADIUS_MAX)

    /** 文字大小 11…16。 */
    fun gridTextSize(raw: Int): Int = raw.coerceIn(CourseSecDefaults.GRID_TEXT_SIZE_MIN, CourseSecDefaults.GRID_TEXT_SIZE_MAX)

    /** 每周起始日：1 = 周一，7 = 周日；非法落 1。 */
    fun weekStartDay(raw: Int): Int = if (raw == 7) 7 else 1

    /** 「固定上课时长」开关：缺省按开（15 §6.1）。 */
    fun fixedDuration(raw: String?): Boolean = raw?.trim()?.lowercase() != "false"

    /** 布尔设置的写入值统一为字符串 `true` / `false`（14 §9 第 19 条：两页判据必须统一）。 */
    fun boolText(value: Boolean): String = if (value) "true" else "false"
}

/**
 * 减节数保护（14 §3.1 第 6 项、§5.2、§9 第 10/23 条）。
 *
 * 只在「改小且存在结束节 > 新节数的未删除课程」时才弹确认；改大不弹。
 * 造成的后果是「课程不可见但数据保留」，**绝不删数据**。
 */
object ReducePeriods {

    /** 受影响统计。 */
    data class Impact(
        val count: Int = 0,
        val minStart: Int = 0,
        val maxEnd: Int = 0,
    ) {
        val hasImpact: Boolean get() = count > 0
    }

    fun inspect(courses: List<CourseRow>, newPeriodCount: Int): Impact {
        val affected = courses.filter { !it.isDeleted && it.endPeriod > newPeriodCount }
        if (affected.isEmpty()) return Impact()
        return Impact(
            count = affected.size,
            minStart = affected.minOf { it.startPeriod },
            maxEnd = affected.maxOf { it.endPeriod },
        )
    }

    /** 确认框正文（文案原文见 14 §5.2）；起止相同时写「第 A 节」。 */
    fun confirmText(impact: Impact): String {
        val range = if (impact.maxEnd > impact.minStart) {
            "第 ${impact.minStart}~${impact.maxEnd} 节"
        } else {
            "第 ${impact.minStart} 节"
        }
        return "有 ${impact.count} 门课程在$range，减少节数后它们将不可见，仍要减少？"
    }
}
