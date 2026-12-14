package com.workspace.timetable.domain.course

import com.workspace.timetable.domain.week.WeekBits

/**
 * 一门课在某一格上的定位快照（冲突检测的输入）。
 *
 * 只用纯字段，不引用任何 Entity / DAO，因此本包可以在无 Android 依赖的环境下单测
 * （03 §4.2 的「冲突检测纯函数」就是这一层）。
 *
 * @param courseId 课程主键；新建态传 0，编辑态传真实主键（用于排除自己）
 * @param scheduleId 所属课表主键；冲突只在同一课表内判定
 * @param dayOfWeek 星期 1..7（ISO：1 = 周一）
 * @param startPeriod 起始节次（含）
 * @param endPeriod 结束节次（含）
 * @param weekBits 周次位掩码（03 §5.4）
 * @param deletedAt 软删时刻；非空表示不参与冲突判定（03 §7.4）
 */
data class CourseSlot(
    val courseId: Long,
    val scheduleId: Long,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val weekBits: Int,
    val deletedAt: Long? = null,
)

/**
 * 课程冲突检测（**唯一实现**）。
 *
 * 依据 13 §4.4「冲突态」与 13 §5.9 第 5 条、03 §4.2 第一行：
 * 三条同时成立才算冲突 ——
 * 1. 同一天（`dayOfWeek` 相同）；
 * 2. 节次闭区间相交（判据：`aStart ≤ bEnd && bStart ≤ aEnd`）；
 * 3. 周次位掩码按位与不为 0（单双周不同频不冲突）。
 *
 * 三条附加口径：
 * - 相邻节次不算冲突（第 1-2 节与第 3-4 节可共存）；
 * - 只在**同一课表内、未软删**的课程中找；
 * - 排除自己（按 [CourseSlot.courseId] 且 id 大于 0 时才算「自己」）。
 *
 * 13 §9 第 352 行：同类多条冲突只报第一门，按课程 id 升序取第一。
 */
object ConflictDetector {

    /**
     * 在 [existing] 里找出与 [candidate] 冲突的第一门课（按课程 id 升序）。
     *
     * @return 冲突的对方课程；无冲突返回 null
     */
    fun findFirst(existing: List<CourseSlot>, candidate: CourseSlot): CourseSlot? =
        findAll(existing, candidate).firstOrNull()

    /** 在 [existing] 里找出与 [candidate] 冲突的全部课程（按课程 id 升序）。 */
    fun findAll(existing: List<CourseSlot>, candidate: CourseSlot): List<CourseSlot> =
        existing
            .asSequence()
            .filter { it.scheduleId == candidate.scheduleId }
            .filter { it.deletedAt == null }
            .filter { !(candidate.courseId > 0 && it.courseId == candidate.courseId) }
            .filter { conflicts(it, candidate) }
            .sortedBy { it.courseId }
            .toList()

    /**
     * 两条课程位是否冲突（三条同时成立）。
     *
     * 供上层自行组织过滤时复用；**不得**另写一份判据。
     */
    fun conflicts(a: CourseSlot, b: CourseSlot): Boolean {
        if (a.dayOfWeek != b.dayOfWeek) return false
        if (!rangesOverlap(a.startPeriod, a.endPeriod, b.startPeriod, b.endPeriod)) return false
        return WeekBits.intersects(a.weekBits, b.weekBits)
    }

    /**
     * 闭区间相交判据（03 §4.2 第二行逐字要求）：
     * 「开始不晚于对方结束且对方开始不晚于结束」。
     *
     * 因此第 1-2 节与第 3-4 节不相交（2 < 3），第 1-2 与第 2-3 相交（共用第 2 节）。
     */
    fun rangesOverlap(aStart: Int, aEnd: Int, bStart: Int, bEnd: Int): Boolean =
        aStart <= bEnd && bStart <= aEnd
}
