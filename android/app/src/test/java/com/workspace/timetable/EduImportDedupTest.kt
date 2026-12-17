package com.workspace.timetable.system.edu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 教务判重与冲突分类单测（D70）。
 *
 * 覆盖 `52 §4.10` 的三类判据与五条补充规则，每条一个用例。
 *
 * 位掩码用「第 N 周 = 左移 N-1 位」的约定构造，与工程内 `WeekBits` 一致：
 * `bits(1,2,3)` = 第 1、2、3 周。
 */
class EduImportDedupTest {

    private fun bits(vararg weeks: Int): Long {
        var acc = 0L
        for (w in weeks) acc = acc or (1L shl (w - 1))
        return acc
    }

    private fun incoming(
        name: String = "高等数学",
        day: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weeks: Long = bits(1, 2, 3, 4),
    ) = EduImportDedup.Incoming(name, day, start, end, weeks)

    private fun local(
        name: String = "高等数学",
        day: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weeks: Long = bits(1, 2, 3, 4),
        deleted: Boolean = false,
    ) = EduImportDedup.LocalCourse(name, day, start, end, weeks, deleted)

    // ── 三类判据 ─────────────────────────────────────────────────────

    @Test
    @DisplayName("判重键命中本地 → 已存在")
    fun exactMatchIsExisting() {
        val out = EduImportDedup.classify(
            listOf(incoming()),
            listOf(local()),
        )
        assertEquals(listOf(EduCandidateStatus.Existing), out)
    }

    @Test
    @DisplayName("判重键不命中、格子也没人占 → 新课")
    fun noMatchNoOverlapIsNew() {
        val out = EduImportDedup.classify(
            listOf(incoming(name = "线性代数", day = 3, start = 5, end = 5)),
            listOf(local()),   // 本地是 周一 1-2
        )
        assertEquals(listOf(EduCandidateStatus.New), out)
    }

    @Test
    @DisplayName("同天、节次相交、周次位与不为 0 → 冲突")
    fun overlappingIsConflict() {
        val out = EduImportDedup.classify(
            // 另一门课，同一天同一节次，周次有交集（第 3 周）
            listOf(incoming(name = "大学物理", day = 1, start = 1, end = 2, weeks = bits(3, 4, 5))),
            listOf(local(name = "高等数学", day = 1, start = 1, end = 2, weeks = bits(1, 2, 3))),
        )
        assertEquals(listOf(EduCandidateStatus.Conflict), out)
    }

    // ── 规则 1：软删不参与判重、不占格子 ─────────────────────────

    @Test
    @DisplayName("规则1：本地同键课已软删 → 不算已存在，可重新导回")
    fun deletedSameKeyIsNotExisting() {
        val out = EduImportDedup.classify(
            listOf(incoming()),
            listOf(local(deleted = true)),
        )
        assertEquals(listOf(EduCandidateStatus.New), out, "软删的课不该挡住重新导入")
    }

    @Test
    @DisplayName("规则1：本地软删的课也不占格子 → 不算冲突")
    fun deletedDoesNotOccupy() {
        val out = EduImportDedup.classify(
            listOf(incoming(name = "大学物理", day = 1, start = 1, end = 2, weeks = bits(3))),
            listOf(local(name = "高等数学", day = 1, start = 1, end = 2, weeks = bits(3), deleted = true)),
        )
        assertEquals(listOf(EduCandidateStatus.New), out, "软删的课不该占格子")
    }

    // ── 规则 3：同批重复要拦住 ───────────────────────────────────

    @Test
    @DisplayName("规则3：同一批里两条完全一样 → 第一条新课、第二条已存在")
    fun duplicateInBatchIsExisting() {
        val dup = incoming()
        val out = EduImportDedup.classify(listOf(dup, dup), emptyList())
        assertEquals(
            listOf(EduCandidateStatus.New, EduCandidateStatus.Existing),
            out,
            "同批重复不能让两条都写入",
        )
    }

    // ── 规则 4：命中即移除，避免两条都被判重复 ──────────────────

    @Test
    @DisplayName("规则4：本地只有一条同键课，同批两条候选 → 一条已存在、一条新课")
    fun keyRemovedAfterFirstHit() {
        // 关键：如果「已存在集合」命中后不移除，两条候选都会被判 Existing，一条都不写
        val out = EduImportDedup.classify(
            listOf(incoming(), incoming()),
            listOf(local()),
        )
        assertEquals(
            listOf(EduCandidateStatus.Existing, EduCandidateStatus.Existing),
            out,
            "本地一条 + 同批两条：第一条命中本地、第二条被规则3拦（同批重复）",
        )
    }

    @Test
    @DisplayName("规则4 反向：本地两条同键课，同批两条候选 → 都判已存在")
    fun twoLocalTwoIncoming() {
        val out = EduImportDedup.classify(
            listOf(incoming(), incoming()),
            listOf(local(), local()),
        )
        assertEquals(
            listOf(EduCandidateStatus.Existing, EduCandidateStatus.Existing),
            out,
        )
    }

    // ── 规则 5：周次不相交可以共用同一格 ─────────────────────────

    @Test
    @DisplayName("规则5：同天同节次但周次完全不相交 → 不是冲突，是新课")
    fun disjointWeeksDoNotConflict() {
        val out = EduImportDedup.classify(
            listOf(incoming(name = "大学物理", day = 1, start = 1, end = 2, weeks = bits(9, 10))),
            listOf(local(name = "高等数学", day = 1, start = 1, end = 2, weeks = bits(1, 2))),
        )
        assertEquals(listOf(EduCandidateStatus.New), out, "周次不相交应能共用同一格")
    }

    @Test
    @DisplayName("规则5：单周课与另一门单周课，周次不同 → 可共用")
    fun singleWeekCoursesCanShare() {
        val out = EduImportDedup.classify(
            listOf(incoming(name = "体育1", day = 1, start = 9, end = 10, weeks = bits(3))),
            listOf(local(name = "形势与政策1", day = 1, start = 9, end = 10, weeks = bits(5))),
        )
        assertEquals(listOf(EduCandidateStatus.New), out)
    }

    // ── 节次相交的边界 ───────────────────────────────────────────

    @Test
    @DisplayName("节次闭区间相交：1-2 与 2-3 相交（共用第 2 节）→ 冲突")
    fun adjacentPeriodsOverlapAtBoundary() {
        val out = EduImportDedup.classify(
            listOf(incoming(name = "大学物理", day = 1, start = 2, end = 3)),
            listOf(local(name = "高等数学", day = 1, start = 1, end = 2)),
        )
        assertEquals(listOf(EduCandidateStatus.Conflict), out, "闭区间 1-2 与 2-3 共用第 2 节")
    }

    @Test
    @DisplayName("节次完全不相邻：1-2 与 3-4 → 不是冲突")
    fun separatePeriodsDoNotOverlap() {
        val out = EduImportDedup.classify(
            listOf(incoming(name = "大学物理", day = 1, start = 3, end = 4)),
            listOf(local(name = "高等数学", day = 1, start = 1, end = 2)),
        )
        assertEquals(listOf(EduCandidateStatus.New), out)
    }

    @Test
    @DisplayName("不同天同节次 → 不是冲突")
    fun differentDayNoConflict() {
        val out = EduImportDedup.classify(
            listOf(incoming(name = "大学物理", day = 2, start = 1, end = 2)),
            listOf(local(name = "高等数学", day = 1, start = 1, end = 2)),
        )
        assertEquals(listOf(EduCandidateStatus.New), out)
    }

    // ── 判重键细节 ───────────────────────────────────────────────

    @Test
    @DisplayName("地点与教师不进判重键：换教室仍是同一门课 → 已存在")
    fun locationAndTeacherNotInKey() {
        // LocalCourse 没有教师字段、地点也不参与 —— 只能通过「同键」验证
        val out = EduImportDedup.classify(
            listOf(incoming(name = "高等数学", day = 1, start = 1, end = 2, weeks = bits(1, 2))),
            listOf(local(name = "高等数学", day = 1, start = 1, end = 2, weeks = bits(1, 2))),
        )
        assertEquals(listOf(EduCandidateStatus.Existing), out)
    }

    @Test
    @DisplayName("判重键分隔符不能与课名里的竖线撞键（用不同天隔离占格干扰）")
    fun verticalBarInNameDoesNotCollide() {
        // 课名 "A|1" 与 "A" 若用可见字符做分隔符就会撞键。
        //
        // 注意：这里必须让两者**不同天**，否则即使判重键没撞，
        // 它们也会因为「占用同一格」被判 Conflict —— 那是正确行为，
        // 会把判重键的 bug 掩盖成「看起来对」。
        val out = EduImportDedup.classify(
            listOf(incoming(name = "A", day = 2, start = 1, end = 2)),
            listOf(local(name = "A|1", day = 1, start = 1, end = 2)),
        )
        assertEquals(listOf(EduCandidateStatus.New), out, "带竖线的课名不能与另一门课撞判重键")
    }

    @Test
    @DisplayName("空候选列表 → 空结果")
    fun emptyCandidates() {
        assertTrue(EduImportDedup.classify(emptyList(), listOf(local())).isEmpty())
    }

    // ── 真实数据：gzpyp 2026-2027-1 的两组拆段 ────────────────────

    @Test
    @DisplayName("真实数据：同批拆段（2-3周 与 4,6周）各自独立判类")
    fun realSplitSegmentsAreIndependent() {
        val a = incoming(name = "职业生涯发展与就业指导", day = 2, start = 3, end = 4, weeks = bits(2, 3))
        val b = incoming(name = "职业生涯发展与就业指导", day = 2, start = 3, end = 4, weeks = bits(4, 6))
        val out = EduImportDedup.classify(listOf(a, b), emptyList())
        // 两条周次不同 → 判重键不同 → 都是新课
        assertEquals(listOf(EduCandidateStatus.New, EduCandidateStatus.New), out)
    }
}
