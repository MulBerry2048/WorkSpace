package com.workspace.timetable.ui.screens.course.logic

import com.workspace.timetable.ui.screens.course.model.CourseRow

/**
 * 保存时的冲突检测（13 §5.9 第 5 步）。
 *
 * 四条件同时成立才算冲突：
 *  1. 同一天；
 *  2. 节次区间相交（相邻**不算**：第 2 节结束 / 第 3 节开始合法）；
 *  3. 周次位掩码有交集（单双周不重叠不算冲突）；
 *  4. 对方未软删、且不在排除集合里（同组兄弟行 + 自己）。
 *
 * 命中多门时**只报 id 最小那一门**（13 §7「多条天同时冲突」）。
 */
object ConflictFinder {

    /**
     * @param candidate 本次要保存的形态（星期取待保存的某一天、节次与周次取表单当前值）。
     * @param all 同一课表内的全部课程（可含已软删）。
     * @param excludeIds 需要排除的行 id：自己 + 本次编辑记下的同组兄弟行。
     * @return 冲突对方；无冲突返回 null。
     */
    fun find(
        candidate: CourseRow,
        all: List<CourseRow>,
        excludeIds: Set<Long>,
    ): CourseRow? = all.asSequence()
        .filterNot { it.isDeleted }
        .filterNot { it.id in excludeIds }
        .filter { it.dayOfWeek == candidate.dayOfWeek }
        .filter { overlaps(candidate.startPeriod, candidate.endPeriod, it.startPeriod, it.endPeriod) }
        .filter { WeekBits.intersects(candidate.weekBits, it.weekBits) }
        .minByOrNull { it.id }

    /**
     * 对「多选星期」逐天检测，返回第一门冲突（按天的升序 + 课程 id 升序）。
     *
     * 保存时星期可多选、每天各写一行（13 §5.9 第 7 步），因此要逐天查；
     * 只要任一天冲突就拦下整次保存。
     */
    fun findForDays(
        template: CourseRow,
        days: Collection<Int>,
        all: List<CourseRow>,
        excludeIds: Set<Long>,
    ): CourseRow? {
        for (day in days.sorted()) {
            val hit = find(template.copy(dayOfWeek = day), all, excludeIds)
            if (hit != null) return hit
        }
        return null
    }

    /** 节次区间是否相交；相邻不算（[aStart, aEnd] 与 [bStart, bEnd] 闭合区间若不重叠即不冲突）。 */
    fun overlaps(aStart: Int, aEnd: Int, bStart: Int, bEnd: Int): Boolean =
        aStart <= bEnd && bStart <= aEnd
}
