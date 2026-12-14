package com.workspace.timetable

import com.workspace.timetable.ui.screens.timetable.logic.CourseWeekFilter
import com.workspace.timetable.ui.screens.timetable.model.CourseBlock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 「仅本周删除」读取侧的断言（D7）。
 *
 * 钉住 03 §2.14 / 12 §6.3 的叠加语义三条：
 * 1. `skipped = true` → 该周该课**不出现**；
 * 2. `skipped = true` 只影响 `weekIndex` 那一周，别的周照常出现
 *    （调用方按周取数，本函数只认传进来的周）；
 * 3. `skipped = false` → 用例外的星期与节次覆盖主表，不丢块。
 *
 * 方法名一律 ASCII（Windows + GBK 下中文反引号方法名会让 JUnit5 装载失败，
 * 详见 `AppInfoVersionTest` 的类注释）。
 */
class CourseWeekFilterTest {

    private fun block(
        courseId: Long = 1L,
        dayOfWeek: Int = 3,
        startPeriod: Int = 3,
        endPeriod: Int = 4,
    ): CourseBlock = CourseBlock(
        courseId = courseId,
        name = "高等数学",
        location = "教三-201",
        teacher = "张老师",
        dayOfWeek = dayOfWeek,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        weekBits = 0x7FFFF,
        colorKey = "blue",
        note = null,
        isCurrentWeek = true,
        weekNumber = 1,
    )

    @Test
    @DisplayName("skipped=true 的那一周该课整块消失")
    fun skippedException_removesBlockInThatWeek() {
        val out = CourseWeekFilter.apply(
            week = 3,
            blocks = listOf(block()),
            exceptions = listOf(
                CourseWeekFilter.ExceptionRow(
                    courseId = 1L,
                    weekIndex = 3,
                    dayOfWeek = 3,
                    startPeriod = 3,
                    endPeriod = 4,
                    skipped = true,
                ),
            ),
        )
        assertTrue(out.isEmpty(), "第 3 周写了 skipped 例外，课块必须消失，实际剩 ${out.size} 块")
    }

    @Test
    @DisplayName("skipped 例外只影响它自己的周次，读别周时课块仍在原位置")
    fun skippedException_doesNotAffectOtherWeeks() {
        val rows = listOf(
            CourseWeekFilter.ExceptionRow(
                courseId = 1L,
                weekIndex = 3,
                dayOfWeek = 3,
                startPeriod = 3,
                endPeriod = 4,
                skipped = true,
            ),
        )
        val week4 = CourseWeekFilter.apply(week = 4, blocks = listOf(block()), exceptions = rows)
        assertEquals(1, week4.size, "第 4 周没有例外，课块必须仍在")
        assertEquals(3, week4.first().dayOfWeek)
        assertEquals(3, week4.first().startPeriod)
    }

    @Test
    @DisplayName("skipped=false 的例外用例外里的星期与节次覆盖主表")
    fun positionException_overridesMainRow() {
        val out = CourseWeekFilter.apply(
            week = 2,
            blocks = listOf(block()),
            exceptions = listOf(
                CourseWeekFilter.ExceptionRow(
                    courseId = 1L,
                    weekIndex = 2,
                    dayOfWeek = 5,
                    startPeriod = 7,
                    endPeriod = 8,
                    skipped = false,
                ),
            ),
        )
        assertEquals(1, out.size)
        assertEquals(5, out.first().dayOfWeek)
        assertEquals(7, out.first().startPeriod)
        assertEquals(8, out.first().endPeriod)
    }

    @Test
    @DisplayName("没有例外时课块原样返回")
    fun noException_keepsBlock() {
        val out = CourseWeekFilter.apply(week = 1, blocks = listOf(block()), exceptions = emptyList())
        assertEquals(1, out.size)
        assertEquals(3, out.first().dayOfWeek)
    }

    @Test
    @DisplayName("只影响命中的那门课，同周其它课不受牵连")
    fun skippedException_onlyHitsItsOwnCourse() {
        val out = CourseWeekFilter.apply(
            week = 3,
            blocks = listOf(block(courseId = 1L), block(courseId = 2L, dayOfWeek = 1)),
            exceptions = listOf(
                CourseWeekFilter.ExceptionRow(
                    courseId = 1L,
                    weekIndex = 3,
                    dayOfWeek = 3,
                    startPeriod = 3,
                    endPeriod = 4,
                    skipped = true,
                ),
            ),
        )
        assertEquals(1, out.size)
        assertEquals(2L, out.first().courseId)
    }
}
