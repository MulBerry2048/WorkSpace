package com.workspace.timetable

import com.workspace.timetable.ui.screens.course.logic.ThisWeekExceptionPlan
import com.workspace.timetable.ui.screens.course.logic.ThisWeekExceptionPlan.Existing
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 「仅本周编辑」遇到该周已有例外时的落库决策断言（D8）。
 *
 * 钉住 13 §6.2（`skipped=false`，已存在则覆盖）与 03 §7.3（先查例外主键再整行写入，skipped 为假）：
 * **编辑即恢复**——该周此前被「仅本周删除」标成不上，用户再做「仅本周编辑」时
 * 必须把 `skipped` 翻成 false 并写新位置，否则用户看到的是「改了节次却什么都没变」。
 *
 * 方法名一律 ASCII（Windows + GBK 下中文反引号方法名会让 JUnit5 装载失败，
 * 详见 `AppInfoVersionTest` 的类注释）。
 */
class ThisWeekExceptionPlanTest {

    @Test
    @DisplayName("该周已 skipped=true → 编辑后 skipped=false 且复用原主键（编辑即恢复）")
    fun editAfterDelete_flipsSkippedToFalse_reusingRowId() {
        val plan = ThisWeekExceptionPlan.decide(Existing.SKIPPED, existingId = 42L)
        assertFalse(plan.skipped, "「仅本周删除」后做「仅本周编辑」必须把 skipped 翻成 false")
        assertEquals(42L, plan.reuseId, "必须复用旧行主键（同课程同周只有一条例外）")
    }

    @Test
    @DisplayName("该周已有位置例外 → 覆盖成新位置，skipped 仍为 false")
    fun editOverPositionException_overwritesKeepingSkippedFalse() {
        val plan = ThisWeekExceptionPlan.decide(Existing.POSITION, existingId = 7L)
        assertFalse(plan.skipped)
        assertEquals(7L, plan.reuseId)
    }

    @Test
    @DisplayName("该周无例外行 → 新建，skipped=false，不指定主键")
    fun editWithNoException_createsNewRow() {
        val plan = ThisWeekExceptionPlan.decide(Existing.NONE, existingId = 0L)
        assertFalse(plan.skipped)
        assertEquals(0L, plan.reuseId, "新建行必须让 Room 自增主键")
    }

    @Test
    @DisplayName("三种现状落库后 skipped 一律为 false（编辑从不留下「本周不上」）")
    fun everyExistingState_endsWithSkippedFalse() {
        listOf(Existing.NONE, Existing.POSITION, Existing.SKIPPED).forEach { state ->
            assertFalse(
                ThisWeekExceptionPlan.decide(state, existingId = 1L).skipped,
                "现状 $state 下编辑后不得保留 skipped=true（13 §6.2 写入值恒为 false）",
            )
        }
    }

    @Test
    @DisplayName("classify：null → NONE，false → POSITION，true → SKIPPED")
    fun classify_mapsThreeStates() {
        assertEquals(Existing.NONE, ThisWeekExceptionPlan.classify(null, null))
        assertEquals(Existing.POSITION, ThisWeekExceptionPlan.classify(false, 3L))
        assertEquals(Existing.SKIPPED, ThisWeekExceptionPlan.classify(true, 3L))
    }

    @Test
    @DisplayName("isHiddenThisWeek 只认 skipped=true（与 CourseWeekFilter 同源）")
    fun isHiddenThisWeek_onlyWhenSkipped() {
        assertTrue(ThisWeekExceptionPlan.isHiddenThisWeek(true))
        assertFalse(ThisWeekExceptionPlan.isHiddenThisWeek(false))
        assertFalse(ThisWeekExceptionPlan.isHiddenThisWeek(null))
    }

    @Test
    @DisplayName("完整路径：删（skipped=true）→ 编辑 → 该周重新出现且位置为新值")
    fun deleteThenEdit_pathEndsVisibleWithNewPosition() {
        // 第 1 步：仅本周删除写入 skipped=true
        val afterDelete = ThisWeekExceptionPlan.classify(exceptionSkipped = true, exceptionId = 11L)
        assertEquals(Existing.SKIPPED, afterDelete)
        assertTrue(ThisWeekExceptionPlan.isHiddenThisWeek(true))

        // 第 2 步：仅本周编辑 → 计划
        val plan = ThisWeekExceptionPlan.decide(afterDelete, existingId = 11L)
        assertFalse(plan.skipped, "编辑后该周必须重新可见")
        assertEquals(11L, plan.reuseId)

        // 第 3 步：落库后的状态分类回到 POSITION，该周不再隐藏
        assertFalse(ThisWeekExceptionPlan.isHiddenThisWeek(plan.skipped))
        assertEquals(
            Existing.POSITION,
            ThisWeekExceptionPlan.classify(plan.skipped, plan.reuseId),
        )
    }
}
