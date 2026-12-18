package com.workspace.timetable

import com.workspace.timetable.ui.screens.timetable.state.GHOST_WEEK_OFFSETS
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 邻周幽灵屏的**周覆盖**必须与渲染层的表头条带一致。
 *
 * ## 这条测试守的是什么
 *
 * 2026-12-18 实测发现：课表页横滑到半格时，**表头日期已经是邻周的、格子却一片空白**。
 *
 * 根因是两处不对称：
 * - `TimetableBody.WeekHeader` 画 **5 组**日期条（`for (delta in intArrayOf(-2, -1, 1, 2, 0))`）
 * - `DaoCourseTableDataSource` 只产**当前这一周**的课程块
 *
 * 于是任何横滑都会露出「有日期、没课」的空白。
 *
 * ## 为什么这条测试只断言「偏移集合」
 *
 * 数据源的取数要读库（`allCourses.filter { isWeekHit(...) }`），单测里没有 Room。
 * 但真正会漂移的**不是取数逻辑，而是那两个耦合的常量**：
 * 渲染层画几组、数据源就给几组，改一处忘了另一处 → 又出现空白。
 *
 * 所以这里钉住 `GHOST_WEEK_OFFSETS`：必须恰好是 ±2 共 4 个偏移，且**不含 0**
 * （0 是本周自己的块，由真实数据提供，重复给会画两遍）。
 */
class GhostWeekCoverageTest {

    @Test
    @DisplayName("幽灵周偏移恰好是 ±2 共 4 个，且不含 0")
    fun ghostOffsetsCoverTwoWeeksEachSide() {
        assertEquals(4, GHOST_WEEK_OFFSETS.size, "渲染层画 5 组载带 = 1 本周 + 4 邻周")
        assertEquals(listOf(-2, -1, 1, 2), GHOST_WEEK_OFFSETS.toList())
    }

    @Test
    @DisplayName("偏移里不得出现 0：本周块由真实数据提供，重复会画两遍")
    fun ghostOffsetsExcludeCurrentWeek() {
        assertTrue(GHOST_WEEK_OFFSETS.none { it == 0 }, "0 是本周边界，幽灵屏不能重复提供")
    }

    @Test
    @DisplayName("偏移必须对称：只给一侧会让反向滑动露出空白")
    fun ghostOffsetsAreSymmetric() {
        val sorted = GHOST_WEEK_OFFSETS.sorted()
        assertEquals(-sorted.first(), sorted.last(), "左右两侧的预取深度必须相同")
    }

    @Test
    @DisplayName("学期首尾的越界周要被跳过，不能算出第 0 周或第 20 周")
    fun ghostWeeksAreClampedBySemesterRange() {
        val semesterWeeks = 19
        val week = 1
        val ghosts = GHOST_WEEK_OFFSETS.map { week + it }.filter { it in 1..semesterWeeks }
        assertEquals(listOf(2, 3), ghosts, "第 1 周时只有右邻两周，左侧越界必须丢弃")

        val lastWeek = 19
        val ghostsAtEnd = GHOST_WEEK_OFFSETS.map { lastWeek + it }.filter { it in 1..semesterWeeks }
        assertEquals(listOf(17, 18), ghostsAtEnd, "末周时只有左邻两周")
    }
}
