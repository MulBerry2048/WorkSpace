package com.workspace.timetable

import com.workspace.timetable.domain.plan.PlanInstanceRow
import com.workspace.timetable.domain.plan.PlanOverrideGrouping
import com.workspace.timetable.domain.plan.PlanRuleSpec
import com.workspace.timetable.domain.plan.RecurrenceExpander
import java.time.LocalDate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 「某日全部规则的例外按规则分组」断言（技术债 2：N+1 → 按日批量）。
 *
 * 钉住三件事：
 * 1. **多规则同日**：一次取回的行按 `ruleId` 正确分流，不同规则的覆盖值互不串味；
 * 2. **同规则同日多行**：不在分组层去重（`plan_instance` 在 `(ruleId, occurrenceDate)`
 *    上只是非唯一索引，数据库没有唯一约束兜底），「以最后一条为准」由展开器负责；
 * 3. **无例外的规则不出现**：分组结果里不含该规则，调用方 `.orEmpty()` 即为空覆盖。
 *
 * 方法名一律 ASCII（Windows + GBK 下中文反引号方法名会让 JUnit5 装载失败，
 * 详见 `AppInfoVersionTest` 的类注释）。
 */
class PlanOverrideGroupingTest {

    private val day: LocalDate = LocalDate.of(2026, 12, 14)

    private fun row(
        ruleId: Long,
        status: String = "RESCHEDULED",
        overrideTitle: String? = null,
        overrideStart: String? = null,
    ): PlanInstanceRow = PlanInstanceRow(
        ruleId = ruleId,
        status = status,
        overrideTitle = overrideTitle,
        overrideStart = overrideStart,
    )

    private fun spec(ruleId: Long, title: String, startTime: String = "09:00"): PlanRuleSpec =
        PlanRuleSpec(
            ruleId = ruleId,
            title = title,
            freq = "DAILY",
            interval = 1,
            byDay = "",
            monthDay = null,
            yearMonth = null,
            missingDayPolicy = "LAST_DAY",
            startDate = "2026-12-01",
            endDate = null,
            startTime = startTime,
            durationMin = 60,
        )

    @Test
    @DisplayName("多规则同日：各自分组，覆盖值不串味")
    fun multipleRulesSameDay_groupedSeparately() {
        val rows = listOf(
            row(ruleId = 1L, overrideTitle = "晨跑·改", overrideStart = "07:00"),
            row(ruleId = 2L, overrideTitle = "周会·改", overrideStart = "20:00"),
        )

        val grouped = PlanOverrideGrouping.byRule(rows, day)

        assertEquals(setOf(1L, 2L), grouped.keys, "两条规则都应出现在分组里")
        assertEquals(1, grouped.getValue(1L).size)
        assertEquals(1, grouped.getValue(2L).size)
        assertEquals("晨跑·改", grouped.getValue(1L).single().overrideTitle)
        assertEquals("07:00", grouped.getValue(1L).single().overrideStart)
        assertEquals("周会·改", grouped.getValue(2L).single().overrideTitle, "规则 2 不得拿到规则 1 的覆盖值")
        assertEquals("20:00", grouped.getValue(2L).single().overrideStart)
    }

    @Test
    @DisplayName("同规则同日多行：分组保留全部行，不在这里去重")
    fun sameRuleSameDayMultipleRows_preservesAll() {
        val rows = listOf(
            row(ruleId = 1L, overrideTitle = "第一次", overrideStart = "07:00"),
            row(ruleId = 1L, overrideTitle = "第二次", overrideStart = "19:00"),
        )

        val grouped = PlanOverrideGrouping.byRule(rows, day)

        assertEquals(1, grouped.keys.size)
        assertEquals(2, grouped.getValue(1L).size, "分组层不得去重：去重会让展开器的「以最后一条为准」失去输入")
        assertEquals(listOf("第一次", "第二次"), grouped.getValue(1L).map { it.overrideTitle })
    }

    @Test
    @DisplayName("无例外的规则不出现在分组结果里（调用方 orEmpty 即为空覆盖）")
    fun ruleWithoutInstance_absentFromGrouping() {
        val grouped = PlanOverrideGrouping.byRule(listOf(row(ruleId = 1L)), day)
        assertTrue(2L !in grouped.keys)
        assertTrue(grouped[2L].orEmpty().isEmpty())
    }

    @Test
    @DisplayName("空输入 → 空 Map（该日没有任何例外）")
    fun emptyInput_returnsEmptyMap() {
        assertTrue(PlanOverrideGrouping.byRule(emptyList(), day).isEmpty())
    }

    @Test
    @DisplayName("状态串被原样识别：SKIPPED 仍是丢弃态，未知串回落 NORMAL")
    fun statusIsParsedPerRow() {
        val rows = listOf(
            row(ruleId = 1L, status = "SKIPPED"),
            row(ruleId = 2L, status = "不认识的串"),
        )

        val grouped = PlanOverrideGrouping.byRule(rows, day)

        assertTrue(grouped.getValue(1L).single().status.discards, "SKIPPED 必须是丢弃态")
        assertEquals(
            "NORMAL",
            grouped.getValue(2L).single().status.raw,
            "未知状态串按 NORMAL 处理（03 §10.6 文档级不一致以代码为准）",
        )
    }

    @Test
    @DisplayName("分组结果直接喂给展开器：多规则同日各自的覆盖都生效")
    fun groupingFeedsExpanderPerRule() {
        val rows = listOf(
            row(ruleId = 1L, overrideTitle = "晨跑·改", overrideStart = "07:00"),
            row(ruleId = 2L, overrideTitle = "周会·改", overrideStart = "20:00"),
        )
        val grouped = PlanOverrideGrouping.byRule(rows, day)

        val first = RecurrenceExpander.expand(
            rule = spec(1L, "晨跑"),
            from = day,
            to = day,
            overrides = grouped[1L].orEmpty(),
        )
        val second = RecurrenceExpander.expand(
            rule = spec(2L, "周会", "19:00"),
            from = day,
            to = day,
            overrides = grouped[2L].orEmpty(),
        )

        assertEquals(1, first.size)
        assertEquals("晨跑·改", first.single().title, "规则 1 用自己那条覆盖")
        assertEquals("07:00", first.single().startTime)
        assertEquals(1, second.size)
        assertEquals("周会·改", second.single().title, "规则 2 用自己那条覆盖，不得被规则 1 串味")
        assertEquals("20:00", second.single().startTime)
    }

    @Test
    @DisplayName("同规则同日多行喂给展开器：以最后一条为准（展开器的既有口径）")
    fun sameRuleMultipleRows_expanderTakesLast() {
        val rows = listOf(
            row(ruleId = 1L, overrideTitle = "第一次", overrideStart = "07:00"),
            row(ruleId = 1L, overrideTitle = "第二次", overrideStart = "19:00"),
        )
        val grouped = PlanOverrideGrouping.byRule(rows, day)

        val occ = RecurrenceExpander.expand(
            rule = spec(1L, "晨跑"),
            from = day,
            to = day,
            overrides = grouped[1L].orEmpty(),
        )

        assertEquals(1, occ.size, "同一天同一个规则只产生一次发生（不是两次）")
        assertEquals("第二次", occ.single().title, "同日多行时以最后一条为准")
        assertEquals("19:00", occ.single().startTime)
    }
}
