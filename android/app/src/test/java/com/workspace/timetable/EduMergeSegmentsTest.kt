package com.workspace.timetable.system.edu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 教务课拆段合并单测（D70）。
 *
 * 用**真实抓到的拆段数据**（`gzpyp` 2026-2027-1）作主用例：
 *
 * | 课程 | 星期 | 节次 | 周次 |
 * |---|---|---|---|
 * | 职业生涯发展与就业指导 | 二 | 3-4 | 2-3 |
 * | 职业生涯发展与就业指导 | 二 | 3-4 | 4,6 |
 */
class EduMergeSegmentsTest {

    private fun seg(
        name: String = "职业生涯发展与就业指导",
        teacher: String = "王丽娜",
        location: String = "6307",
        day: Int = 2,
        start: Int = 3,
        end: Int = 4,
        weeks: List<Int> = listOf(2, 3),
    ) = EduMergeSegments.Segment(name, teacher, location, day, start, end, weeks)

    @Test
    @DisplayName("真实数据：同一门课两段周次合并成一条，周次取并集升序")
    fun mergesRealSplitSegments() {
        val merged = EduMergeSegments.merge(
            listOf(
                seg(weeks = listOf(2, 3)),
                seg(weeks = listOf(4, 6)),
            ),
        )
        assertEquals(1, merged.size, "两段应合成 1 条")
        assertEquals(listOf(2, 3, 4, 6), merged[0].weeks)
        assertEquals("职业生涯发展与就业指导", merged[0].name)
        assertEquals("王丽娜", merged[0].teacher)
        assertEquals("6307", merged[0].location)
    }

    @Test
    @DisplayName("真实数据：数据思维两段（11-13 / 14-18）合并成 11-18")
    fun mergesDataThinking() {
        val merged = EduMergeSegments.merge(
            listOf(
                seg(name = "数据思维", teacher = "刘希", location = "15514 数据运营实训室",
                    day = 3, start = 3, end = 4, weeks = listOf(11, 12, 13)),
                seg(name = "数据思维", teacher = "刘希", location = "15514 数据运营实训室",
                    day = 3, start = 3, end = 4, weeks = listOf(14, 15, 16, 17, 18)),
            ),
        )
        assertEquals(1, merged.size)
        assertEquals((11..18).toList(), merged[0].weeks)
    }

    @Test
    @DisplayName("教师不进分组键：首条教师为空时取组内第一个非空值")
    fun takesFirstNonBlankTeacher() {
        val merged = EduMergeSegments.merge(
            listOf(
                seg(teacher = "", weeks = listOf(1)),
                seg(teacher = "王丽娜", weeks = listOf(2)),
            ),
        )
        assertEquals(1, merged.size)
        assertEquals("王丽娜", merged[0].teacher, "教师取组内第一个非空值")
    }

    @Test
    @DisplayName("地点不同 → 不合并（地点在五元组里）")
    fun differentLocationDoesNotMerge() {
        val merged = EduMergeSegments.merge(
            listOf(
                seg(location = "6307", weeks = listOf(1)),
                seg(location = "6403", weeks = listOf(2)),
            ),
        )
        assertEquals(2, merged.size, "地点不同是两门课的两个上课地点，不能合")
    }

    @Test
    @DisplayName("节次不同 → 不合并")
    fun differentPeriodsDoNotMerge() {
        val merged = EduMergeSegments.merge(
            listOf(
                seg(start = 1, end = 2, weeks = listOf(1)),
                seg(start = 3, end = 4, weeks = listOf(2)),
            ),
        )
        assertEquals(2, merged.size)
    }

    @Test
    @DisplayName("星期不同 → 不合并")
    fun differentDayDoesNotMerge() {
        val merged = EduMergeSegments.merge(
            listOf(
                seg(day = 2, weeks = listOf(1)),
                seg(day = 4, weeks = listOf(2)),
            ),
        )
        assertEquals(2, merged.size)
    }

    @Test
    @DisplayName("课名不同 → 不合并")
    fun differentNameDoesNotMerge() {
        val merged = EduMergeSegments.merge(
            listOf(
                seg(name = "高等数学", weeks = listOf(1)),
                seg(name = "线性代数", weeks = listOf(2)),
            ),
        )
        assertEquals(2, merged.size)
    }

    @Test
    @DisplayName("周次并集要去重：两段有重叠周时不能重复计入")
    fun weeksUnionDeduplicates() {
        val merged = EduMergeSegments.merge(
            listOf(
                seg(weeks = listOf(1, 2, 3)),
                seg(weeks = listOf(3, 4, 5)),
            ),
        )
        assertEquals(1, merged.size)
        assertEquals(listOf(1, 2, 3, 4, 5), merged[0].weeks, "重叠的第 3 周只能出现一次")
    }

    @Test
    @DisplayName("排序：星期 → 起始节次 → 课名 升序")
    fun sortsByDayThenStartThenName() {
        val merged = EduMergeSegments.merge(
            listOf(
                seg(name = "C", day = 3, start = 1, end = 2, weeks = listOf(1)),
                seg(name = "B", day = 1, start = 9, end = 10, weeks = listOf(1)),
                seg(name = "A", day = 1, start = 3, end = 4, weeks = listOf(1)),
                seg(name = "A2", day = 1, start = 3, end = 4, weeks = listOf(2)),
            ),
        )
        assertEquals(
            listOf("A", "A2", "B", "C"),
            merged.map { it.name },
            "应按 星期(1 先) → 起始节次(3 先于 9) → 课名 排序",
        )
    }

    @Test
    @DisplayName("单条输入原样返回")
    fun singleSegmentUnchanged() {
        val one = seg()
        val merged = EduMergeSegments.merge(listOf(one))
        assertEquals(1, merged.size)
        assertEquals(one.name, merged[0].name)
        assertEquals(one.weeks, merged[0].weeks)
    }

    @Test
    @DisplayName("空输入 → 空输出")
    fun emptyInput() {
        assertTrue(EduMergeSegments.merge(emptyList()).isEmpty())
    }
}
