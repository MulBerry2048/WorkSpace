package com.workspace.timetable

import com.workspace.timetable.ui.screens.timetable.state.CourseTableState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 冷启动时课表页必须落在「系统本周」，不能永远停在第 1 周。
 *
 * ## 这个 bug 是怎么发现的
 *
 * 往库里灌了 22 门课做实测（开学日 2026-09-07、当天 2026-12-18 → 第 15 周），
 * 冷启动后课表页表头写 **「第 1 周」**、日期行是 **9月7-13日**。
 * 而**同一个库、同一个时刻**，待办页正确显示「2026年12月18日 星期五」。
 *
 * 两个页面给出不同的「今天在第几周」——待办页不走 `syncBaseWeek`，所以它是对的；
 * 错的是课表页。
 *
 * ## 根因
 *
 * `CourseTableState.syncBaseWeek` 初值 `mutableStateOf(1)`；
 * `applyLoaded()` 里原来只有一行
 *
 * ```kotlin
 * this.syncBaseWeek = this.syncBaseWeek.coerceIn(1, this.semesterWeeks)
 * ```
 *
 * 这是「把 1 夹到合法范围」，**不是**「对齐到本周」。`systemWeek` 虽然被正确算成 15，
 * 却只被写进了 `systemWeek` 字段，从未用于初始化视口。用户要横滑 14 次才看得到本周。
 *
 * ## 两半都要测
 *
 * 1. **首帧对齐**：`applyLoaded(systemWeek = 15)` 之后视口在第 15 周。
 *    只测这一半，改成一个「无条件对齐」也能过。
 * 2. **后续重读不劫持视口**：用户滑到第 5 周后再次 `applyLoaded`，
 *    视口必须还在第 5 周。这一半才是真正的护栏 ——
 *    没有它，删一门课触发重读就会把用户从第 5 周拽回第 15 周，
 *    那是**比原缺陷更糟**的行为。
 */
class CourseTableInitialWeekTest {

    private fun state() = CourseTableState()

    @Test
    @DisplayName("冷启动 applyLoaded 后视口对齐到 systemWeek，不停在第 1 周")
    fun firstLoadAlignsToSystemWeek() {
        val s = state()
        assertEquals(1, s.syncBaseWeek, "初始值应为 1（视口还没被对齐过）")

        s.applyLoaded(
            blocks = emptyList(),
            totalCourseCount = 22,
            hasAnyTimetable = true,
            periodCount = 13,
            semesterWeeks = 19,
            currentWeek = 15,
            systemWeek = 15,
            systemWeekday = 5,
        )

        assertEquals(15, s.systemWeek, "systemWeek 应被记录")
        assertEquals(
            15,
            s.syncBaseWeek,
            "冷启动后视口必须在第 15 周（系统本周）。停在 1 就是那个「永远显示第 1 周」的缺陷。",
        )
    }

    @Test
    @DisplayName("systemWeek 超出学期周数时夹到范围内（不越界）")
    fun firstLoadClampsToSemesterWeeks() {
        val s = state()
        s.applyLoaded(
            blocks = emptyList(),
            totalCourseCount = 1,
            hasAnyTimetable = true,
            periodCount = 13,
            semesterWeeks = 10,
            currentWeek = 20,
            systemWeek = 20,
        )
        assertEquals(10, s.syncBaseWeek, "systemWeek=20 但学期只有 10 周 → 夹到 10")
    }

    @Test
    @DisplayName("已有开学时间但今天在开学前：systemWeek=1，视口也停在第 1 周")
    fun beforeTermStartStaysAtWeekOne() {
        val s = state()
        s.applyLoaded(
            blocks = emptyList(),
            totalCourseCount = 0,
            hasAnyTimetable = true,
            periodCount = 13,
            semesterWeeks = 19,
            currentWeek = 1,
            systemWeek = 1,
        )
        assertEquals(1, s.syncBaseWeek)
    }

    @Test
    @DisplayName("用户滑到第 5 周后，重读数据（换周/删课）不得把视口拽回本周")
    fun reloadDoesNotHijackViewport() {
        val s = state()

        // 1) 冷启动：对齐到第 15 周
        s.applyLoaded(
            blocks = emptyList(),
            totalCourseCount = 22,
            hasAnyTimetable = true,
            periodCount = 13,
            semesterWeeks = 19,
            currentWeek = 15,
            systemWeek = 15,
            systemWeekday = 5,
        )
        assertEquals(15, s.syncBaseWeek)

        // 2) 用户横滑 / 点周次胶囊到第 5 周
        s.jumpToWeek(5)
        assertEquals(5, s.syncBaseWeek, "跳到第 5 周后基准周应为 5")

        // 3) 删掉一门课 → 触发重读，systemWeek 仍是 15
        s.applyLoaded(
            blocks = emptyList(),
            totalCourseCount = 21,
            hasAnyTimetable = true,
            periodCount = 13,
            semesterWeeks = 19,
            currentWeek = 15,
            systemWeek = 15,
            systemWeekday = 5,
        )

        assertEquals(
            5,
            s.syncBaseWeek,
            "重读后视口必须仍在第 5 周。若被拽回 15，说明对齐那行没有「只做一次」的守卫，"
                + "这比原缺陷更糟：用户正看着第 5 周，删一门课就被踢回本周。",
        )
    }
}
