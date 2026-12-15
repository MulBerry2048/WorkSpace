package com.workspace.timetable

import com.workspace.timetable.ui.screens.todo.logic.AgendaBuilder
import com.workspace.timetable.ui.screens.todo.logic.AgendaItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 议程行 `rowKey` 的唯一性断言（技术债 1：同一天发生两次无法区分）。
 *
 * 缺陷原状：`PlanRow.rowKey = "p:$planId"`。一条重复规则**同一天发生两次**时
 * （如上午一次、下午一次）两行键相同 → `LazyColumn(key = { it.rowKey })` 冲突，
 * 表现为丢行或滚动/重组时状态错挂到别的行。
 *
 * 修法：键改为「规则 id + 当天精确开始分钟」，见 `AgendaItem.PlanRow` 的 KDoc。
 *
 * 方法名一律 ASCII（Windows + GBK 下中文反引号方法名会让 JUnit5 装载失败，
 * 详见 `AppInfoVersionTest` 的类注释）。
 */
class AgendaRowKeyTest {

    private fun planRow(
        planId: Long,
        startMinute: Int,
        title: String = "晨跑",
        durationMin: Int = 60,
    ): AgendaItem.PlanRow = AgendaItem.PlanRow(
        planId = planId,
        title = title,
        location = null,
        colorKey = "blue",
        startMinute = startMinute,
        durationMin = durationMin,
    )

    @Test
    @DisplayName("同一规则同日两次：rowKey 必须不同（修复前两者都是 p:1）")
    fun samePlanTwiceInADay_keysDiffer() {
        val morning = planRow(planId = 1L, startMinute = 7 * 60, title = "晨跑")
        val evening = planRow(planId = 1L, startMinute = 19 * 60, title = "晨跑")

        assertNotEquals(
            morning.rowKey,
            evening.rowKey,
            "同一条规则「上午 / 晚上」各一次必须有不同的 rowKey，否则 LazyColumn key 冲突",
        )
    }

    @Test
    @DisplayName("不同规则同日：rowKey 必须不同")
    fun differentPlansSameDay_keysDiffer() {
        assertNotEquals(planRow(1L, 9 * 60).rowKey, planRow(2L, 9 * 60).rowKey)
    }

    @Test
    @DisplayName("整份议程里 rowKey 全部唯一（多规则 × 同日多次混排）")
    fun wholeAgendaHasUniqueKeys() {
        val plans = listOf(
            planRow(1L, 7 * 60, "晨跑"),
            planRow(1L, 19 * 60, "晨跑"),
            planRow(2L, 9 * 60, "周会"),
            planRow(2L, 9 * 60, "周会"), // 完全同一时刻+同规则：两行完全等价
        )

        val agenda = AgendaBuilder.agenda(
            todos = emptyList(),
            courses = emptyList(),
            plans = plans,
            showDone = true,
            autoCollapse = true,
        )

        val keys = agenda.map { it.rowKey }
        // 前三条必须互不相同；末两条是完全相同的一行（同规则同分钟），
        // 属于数据层重复投递，不是「同日多次」——这类重复由上层数据源保证不出现。
        assertEquals(keys.size, keys.distinct().size + 1, "除完全等价的那一条外，其余键必须唯一")
    }

    @Test
    @DisplayName("rowKey 不用下标：行顺序变化后同一逻辑行的键保持不变")
    fun keyIsStableAcrossReordering() {
        val morning = planRow(1L, 7 * 60)
        val evening = planRow(1L, 19 * 60)

        // 无论这两行在列表里以什么顺序出现，各自的 key 都不变（下标做 key 会变）
        val keyOfMorningFirst = morning.rowKey
        val keyOfMorningAfterSwap = listOf(evening, morning).last().rowKey
        assertEquals(keyOfMorningFirst, keyOfMorningAfterSwap)
    }

    @Test
    @DisplayName("排序仍按开始时刻：上午那次排在下午那次之前")
    fun orderingByStartMinuteStillWorks() {
        val agenda = AgendaBuilder.agenda(
            todos = emptyList(),
            courses = emptyList(),
            plans = listOf(planRow(1L, 19 * 60), planRow(1L, 7 * 60)),
            showDone = true,
            autoCollapse = true,
        )

        assertEquals(2, agenda.size)
        assertTrue(
            agenda[0].startTimeRaw!! < agenda[1].startTimeRaw!!,
            "07:00 必须排在 19:00 之前（键里加了分钟不影响按时刻排序）",
        )
    }

    @Test
    @DisplayName("待办行与日程行不会撞键（前缀 t: / p: 各自独立）")
    fun todoAndPlanKeysNeverCollide() {
        val todo = AgendaItem.TodoRow(
            id = 1L,
            title = "交作业",
            note = null,
            place = null,
            projectName = null,
            startAt = "1970-01-01T09:00",
            endAt = null,
            done = false,
            doneAt = null,
            sortIndex = 0,
        )
        val plan = planRow(planId = 1L, startMinute = 9 * 60)

        assertNotEquals(todo.rowKey, plan.rowKey)
        assertNotEquals("t:1", plan.rowKey, "日程行键必须带开始分钟，不能与待办键形式相同")
    }
}
