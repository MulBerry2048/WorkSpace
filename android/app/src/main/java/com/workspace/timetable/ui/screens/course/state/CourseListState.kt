package com.workspace.timetable.ui.screens.course.state

import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults

/**
 * 16 第一部分：课程清单页状态。
 *
 * 搜索与两枚筛选胶囊（星期 / 颜色）是**与**关系；星期组可折叠；折叠状态只存内存。
 */
data class CourseListState(
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    val all: List<CourseRowUi> = emptyList(),
    /** 搜索词（课程名 / 教室 / 教师，不区分大小写包含）。 */
    val keyword: String = "",
    /** 星期筛选：0 = 不筛（**不是**周日，16 §9 第 1 条）。 */
    val filterDay: Int = 0,
    /** 颜色筛选：空串 = 不筛。 */
    val filterColor: String = "",
    /** 折叠的组 key（dayOfWeek）；只存内存，退页即恢复全展开。 */
    val collapsedGroups: Set<Int> = emptySet(),
    /** 打开中的下拉：`week` / `color` / null。同一时刻只允许一个（16 §4.7）。 */
    val openDropdown: String? = null,
    /** 长按待删的课程 id；null = 无。 */
    val pendingDeleteId: Long? = null,
    /** 5 秒撤销窗口。 */
    val undoToastVisible: Boolean = false,
    val toast: String? = null,
) {
    /** 筛选是否生效（决定「重置」是否出现、页尾统计用哪套文案）。 */
    val hasFilter: Boolean get() = filterDay != 0 || filterColor.isNotBlank()

    /** 是否处于「有搜索或筛选」状态。 */
    val filtered: Boolean get() = hasFilter || keyword.isNotBlank()

    /** 过滤结果：搜索与筛选取交集。 */
    val visible: List<CourseRowUi>
        get() = all.filter { row ->
            com.workspace.timetable.ui.screens.course.logic.CourseFilter.matchesKeyword(
                row.name, row.location, row.teacher, keyword,
            ) &&
                com.workspace.timetable.ui.screens.course.logic.CourseFilter.matchesDay(row.dayOfWeek, filterDay) &&
                com.workspace.timetable.ui.screens.course.logic.CourseFilter.matchesColor(row.colorKey, filterColor)
        }

    /** 按星期分组，组顺序 1…7 升序，「未分组」排最后（16 §6.1）。 */
    val groups: List<CourseGroupUi>
        get() = visible
            .groupBy { if (it.dayOfWeek in 1..7) it.dayOfWeek else 0 }
            .toSortedMap(compareBy { if (it == 0) Int.MAX_VALUE else it })
            .map { (day, rows) ->
                CourseGroupUi(
                    dayOfWeek = day,
                    rows = rows.sortedWith(compareBy({ it.startPeriod }, { it.name })),
                    collapsed = day in collapsedGroups,
                )
            }

    /** 全空：0 门（工具区整块隐藏，16 §4.3）。 */
    val isAllEmpty: Boolean get() = !loading && !loadFailed && all.isEmpty()

    /** 筛选后 0 条：工具区保留、**禁止出现「添加课程」按钮**（16 §9 第 6 条）。 */
    val isFilterEmpty: Boolean get() = !loading && !loadFailed && all.isNotEmpty() && visible.isEmpty()

    val totalCount: Int get() = all.size
    val hitCount: Int get() = visible.size
    val dayCount: Int get() = visible.map { it.dayOfWeek }.distinct().size

    val footerText: String
        get() = com.workspace.timetable.ui.screens.course.logic.CourseListText.footer(
            total = totalCount,
            hits = hitCount,
            days = dayCount,
            filtered = filtered,
        )

    val weekCapsuleText: String
        get() = com.workspace.timetable.ui.screens.course.logic.CourseListText.weekLabel(filterDay)

    val colorCapsuleText: String
        get() = if (filterColor.isBlank()) {
            "全部颜色"
        } else {
            com.workspace.timetable.ui.screens.course.model.colorLabel(filterColor)
        }

    /** 达 500 门上限：按钮转禁用色且点击无反应（16 §7）。 */
    val addEnabled: Boolean get() = all.size < CourseSecDefaults.COURSE_COUNT_MAX
}

/** 课程清单的一行。 */
data class CourseRowUi(
    val id: Long,
    val name: String,
    val location: String,
    val teacher: String,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val colorKey: String,
) {
    /** 副行；无节次数据时为空串，此时行降为单行（16 §7）。 */
    val subtitle: String
        get() = com.workspace.timetable.ui.screens.course.logic.CourseListText.subtitle(
            start = startPeriod,
            end = endPeriod,
            location = location,
            teacher = teacher,
        )

    val hasSubtitle: Boolean get() = subtitle.isNotEmpty()
}

/** 一个可折叠的星期组。 */
data class CourseGroupUi(
    val dayOfWeek: Int,
    val rows: List<CourseRowUi>,
    val collapsed: Boolean,
) {
    val title: String
        get() = com.workspace.timetable.ui.screens.course.logic.CourseListText.groupTitle(dayOfWeek, rows.size)
}

/**
 * 16 第二部分：节假日页状态。
 *
 * 按年份分组、年份标题吸顶不可折叠；上限 30 天；名称上限 20 字。
 */
data class HolidayListState(
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    val rows: List<HolidayRowUi> = emptyList(),
    /** 选日期面板是否打开（两级浮层的第一级）。 */
    val datePickerOpen: Boolean = false,
    /** 已选日期（进入填名称层）；null = 未选。 */
    val pickedDate: String? = null,
    val nameDraft: String = "",
    /** 删除确认目标 id。 */
    val deleteTargetId: Long? = null,
    val toast: String? = null,
) {
    val count: Int get() = rows.size

    val atLimit: Boolean get() = count >= CourseSecDefaults.HOLIDAY_MAX

    val isAllEmpty: Boolean get() = !loading && !loadFailed && rows.isEmpty()

    /** 顶栏「新建」：读取失败不可点；达上限仍可点（点了只出提示）。 */
    val createClickable: Boolean get() = !loadFailed && !loading

    /** 达上限时转禁用色。 */
    val createTinted: Boolean get() = atLimit

    /** 按年份分组，年份升序；组内按日期升序。 */
    val groups: List<HolidayYearGroupUi>
        get() = rows
            .groupBy { it.year }
            .toSortedMap()
            .map { (year, list) -> HolidayYearGroupUi(year = year, rows = list.sortedBy { it.date }) }

    val footerText: String get() = com.workspace.timetable.ui.screens.course.logic.HolidayText.footer(count)

    val deleteTargetName: String
        get() = com.workspace.timetable.ui.screens.course.logic.HolidayText.nameOrFallback(
            rows.firstOrNull { it.id == deleteTargetId }?.name.orEmpty(),
        )

    /** 名称达 20 字时出现「20/20」计数（16 §3）。 */
    val showNameCount: Boolean get() = nameDraft.length >= CourseSecDefaults.HOLIDAY_NAME_MAX

    val confirmEnabled: Boolean get() = nameDraft.trim().isNotEmpty()
}

/** 节假日的一行。 */
data class HolidayRowUi(
    val id: Long,
    val date: String,
    val name: String,
) {
    val year: Int get() = date.take(4).toIntOrNull() ?: 0
    val monthText: String
        get() = com.workspace.timetable.ui.screens.course.logic.HolidayText.dateParts(date).first
    val dayText: String
        get() = com.workspace.timetable.ui.screens.course.logic.HolidayText.dateParts(date).second
    val nameText: String
        get() = com.workspace.timetable.ui.screens.course.logic.HolidayText.nameOrFallback(name)
    val nameMissing: Boolean get() = name.isBlank()
}

/** 一个年份组。 */
data class HolidayYearGroupUi(
    val year: Int,
    val rows: List<HolidayRowUi>,
) {
    val title: String
        get() = com.workspace.timetable.ui.screens.course.logic.HolidayText.yearTitle(year, rows.size)
}
