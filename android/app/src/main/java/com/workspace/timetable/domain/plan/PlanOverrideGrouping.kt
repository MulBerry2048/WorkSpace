package com.workspace.timetable.domain.plan

import java.time.LocalDate

/**
 * 某一日的例外行（脱离 `PlanInstanceEntity`，只留展开需要的四列）。
 *
 * 存在的意义：把「按日批量取例外 → 按规则分组 → 变成展开输入」这段**纯逻辑**
 * 从 `ui` 层的 Port 实现里拿出来，既能单测（不依赖 Room / Android），
 * 又不会让 ui 层自己立一份分组口径。
 */
data class PlanInstanceRow(
    val ruleId: Long,
    val status: String,
    val overrideTitle: String? = null,
    val overrideStart: String? = null,
)

/**
 * 该日例外按规则分组（[RecurrenceExpander.expand] 的 `overrides` 入参来源）。
 *
 * ## 为什么需要它（N+1 的收口点）
 *
 * 时间轴要渲染「某天命中了哪些重复计划」，展开每条规则都需要它在该日的例外。
 * 逐规则查库是 N+1；正确做法是 [com.workspace.timetable.domain.repository.PlanRepository.getInstancesOfDay]
 * 一次取回该日全部规则的全部例外，再由本函数分组。
 *
 * ## 分组语义（两条，都有测试钉住）
 *
 * 1. **多规则同日**：不同规则的行落到各自分组，互不串味；
 * 2. **同规则同日多行**：`plan_instance` 在 `(ruleId, occurrenceDate)` 上是**非唯一**索引，
 *    数据库层没有唯一约束兜底，同一规则同一天理论上可以有多行。
 *    本函数**保留全部行、按输入顺序**，不在这里去重也不取最后一条——
 *    「以最后一条为准」是 [RecurrenceExpander.expand] 用 `associateBy` 实现的口径
 *    （后写覆盖先写）。在分组这一层去重会让那条口径失去输入，属于在错误的位置做决定。
 */
object PlanOverrideGrouping {

    /**
     * @param rows 该日的全部例外行（可跨多条规则）
     * @param day 该日
     * @return 规则 id → 该规则的例外列表（顺序与 [rows] 中出现的顺序一致；无例外的规则不在 Map 里）
     */
    fun byRule(rows: List<PlanInstanceRow>, day: LocalDate): Map<Long, List<PlanInstanceOverride>> =
        rows.groupBy { it.ruleId }.mapValues { (_, group) ->
            group.map { row ->
                PlanInstanceOverride(
                    occurrenceDate = day,
                    status = InstanceStatus.fromRaw(row.status),
                    overrideTitle = row.overrideTitle,
                    overrideStart = row.overrideStart,
                )
            }
        }
}
