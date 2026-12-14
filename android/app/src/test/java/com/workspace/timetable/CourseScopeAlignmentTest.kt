package com.workspace.timetable

import com.workspace.timetable.ui.screens.course.logic.Scope as EditScope
import com.workspace.timetable.ui.screens.timetable.logic.CourseDetailLogic
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 「作用范围」字面量跨层对齐断言（D8 修复的防回归闸门）。
 *
 * ## 这条测试存在的唯一理由
 *
 * D8 的根因不是某一行写错，而是**两处枚举各写各的取值**：
 * - 浮层侧 `CourseDetailLogic.Scope.THIS_WEEK.wire` 曾是 `"this_week"`（下划线）
 * - 编辑侧 `CourseLogic.Scope.THIS_WEEK` 是 `"thisWeek"`（驼峰）
 *
 * 浮层把 `"this_week"` 塞进路由，`Scope.resolve` 拿它跟 `"thisWeek"` 比，**永远不等、恒落 allWeeks**。
 * 结果是用户选「仅本周」改一次节次，整学期那门课都被改了——正是 12 §9.2 明令禁止的反例。
 *
 * 这种「两处实现不一致」靠人记是记不住的（本工程已因此吃过多次亏）。
 * 所以这里把它写成断言：**谁再改单边，测试立刻红。**
 *
 * 方法名一律 ASCII（Windows + GBK 下中文反引号方法名会让 JUnit5 装载失败，
 * 详见 `AppInfoVersionTest` 的类注释）。
 */
class CourseScopeAlignmentTest {

    @Test
    @DisplayName("浮层侧的 wire 与编辑侧的常量必须逐字相等（thisWeek）")
    fun detailScopeThisWeekWire_equalsEditScopeConstant() {
        assertEquals(
            EditScope.THIS_WEEK,
            CourseDetailLogic.Scope.THIS_WEEK.wire,
            "浮层 wire 与编辑页常量不一致时，「仅本周编辑」会恒落 allWeeks，改掉整学期",
        )
    }

    @Test
    @DisplayName("浮层侧的 wire 与编辑侧的常量必须逐字相等（allWeeks）")
    fun detailScopeAllWeeksWire_equalsEditScopeConstant() {
        assertEquals(EditScope.ALL_WEEKS, CourseDetailLogic.Scope.ALL_WEEKS.wire)
    }

    @Test
    @DisplayName("字面量取值本身锁定为驼峰 thisWeek / allWeeks（13 §1.2 口径）")
    fun scopeLiterals_areCamelCase() {
        assertEquals("thisWeek", EditScope.THIS_WEEK)
        assertEquals("allWeeks", EditScope.ALL_WEEKS)
        assertEquals("thisWeek", CourseDetailLogic.Scope.THIS_WEEK.wire)
        assertEquals("allWeeks", CourseDetailLogic.Scope.ALL_WEEKS.wire)
    }

    @Test
    @DisplayName("浮层 wire 经编辑页 resolve 后仍是 thisWeek（端到端不丢作用范围）")
    fun detailWire_survivesEditResolve() {
        val resolved = EditScope.resolve(CourseDetailLogic.Scope.THIS_WEEK.wire, isEdit = true)
        assertEquals(
            EditScope.THIS_WEEK,
            resolved,
            "12 §9.2：作用范围必须从浮层一路传到落库处，链路上任何一环都不得丢弃",
        )
    }

    @Test
    @DisplayName("所有周的 wire 经 resolve 后仍是 allWeeks")
    fun detailAllWeeksWire_survivesEditResolve() {
        assertEquals(
            EditScope.ALL_WEEKS,
            EditScope.resolve(CourseDetailLogic.Scope.ALL_WEEKS.wire, isEdit = true),
        )
    }

    @Test
    @DisplayName("浮层 fromWire 能读回自己发出的 wire（自反）")
    fun fromWire_roundTripsOwnWire() {
        assertEquals(
            CourseDetailLogic.Scope.THIS_WEEK,
            CourseDetailLogic.Scope.fromWire(CourseDetailLogic.Scope.THIS_WEEK.wire),
        )
        assertEquals(
            CourseDetailLogic.Scope.ALL_WEEKS,
            CourseDetailLogic.Scope.fromWire(CourseDetailLogic.Scope.ALL_WEEKS.wire),
        )
    }
}
