package com.workspace.timetable.domain.repository

import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.PlanInstanceEntity
import com.workspace.timetable.data.db.entity.PlanRuleEntity
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/**
 * 计划数据仓库抽象。
 *
 * 依据 03 §6.2「计划 DAO」逐条落地；事务边界依据 03 §7.1「拆分系列」「撤销删除计划」
 * 「恢复计划分项」三处。
 */
interface PlanRepository {

    /** 订阅全部规则，创建时刻升序。（03 §6.2 第 1 行） */
    fun observeRules(): Flow<List<PlanRuleEntity>>

    /** 取单条规则。（03 §6.2 第 3 行） */
    suspend fun getRule(id: Long): PlanRuleEntity?

    /**
     * 取全部规则（备份 / 统计用）。
     *
     * **不得过滤已结束系列**（03 §6.2 第 4 行、51 §4.3 第 2 条）：用「只取未结束」的口径
     * 会让已结束的计划从备份中消失。
     */
    suspend fun getAllRules(): List<PlanRuleEntity>

    /**
     * 取**未结束**的规则系列（提醒装载与计划列表用）。
     *
     * 判据（03 §9.1「计划系列是否已结束」）：`endDate` 非空且早于今天 → 已结束；
     * `endDate` 为空 → 不限结束。
     */
    suspend fun getActiveRules(today: LocalDate): List<PlanRuleEntity>

    /** 整行写入规则。（03 §6.2 第 5 行） */
    suspend fun upsertRule(rule: PlanRuleEntity): Long

    /** 取某规则的全部例外。（03 §6.2 第 7 行） */
    suspend fun getInstances(ruleId: Long): List<PlanInstanceEntity>

    /** 取某规则某日的例外（只取一条）。（03 §6.2 第 8 行） */
    suspend fun getInstance(ruleId: Long, occurrenceDate: String): PlanInstanceEntity?

    /** 整行写入例外。（03 §6.2 第 11 行） */
    suspend fun upsertInstance(instance: PlanInstanceEntity): Long

    /** 取全部例外（备份用）。（03 §6.2 第 13 行） */
    suspend fun getAllInstances(): List<PlanInstanceEntity>

    /**
     * 取**某一日期在全部规则下**的例外行（一次查询，替代「按规则逐条查」的 N+1）。
     *
     * ### 为什么需要它
     *
     * 时间轴 / 议程要渲染「某一天命中了哪些重复计划」，展开每条规则时都需要它在该日的例外。
     * 原先调用方按规则逐条 `getInstance(ruleId, date)`，规则 N 条就是 N 次查询
     * （`DaoTodoDataPort.getDayPlanOccurrences` 曾如此，见其注释里的性能登记）。
     *
     * 改为本方法后，查询次数恒为 **1 次**，与规则条数无关。
     *
     * ### 与 [getInstance] 的语义差别
     *
     * [getInstance] 带 `LIMIT 1`，返回「该规则该日的一条」；本方法返回该日**全部规则的全部行**，
     * 调用方按 `ruleId` 分组。分组后同一规则可能拿到多行——`plan_instance` 在
     * `(ruleId, occurrenceDate)` 上只有**非唯一**索引，逻辑层靠写入路径保证同日唯一，
     * 数据库层没有唯一约束兜底。因此调用方**不得假设每组只有一行**；
     * `RecurrenceExpander.expand` 的 `overrides` 参数已明确「同日多行时以最后一条为准」。
     *
     * ### 索引与代价
     *
     * `plan_instance` 现有索引是 `(ruleId, occurrenceDate)` 复合索引，前缀为 `ruleId`，
     * 因此**按 `occurrenceDate` 单列查询用不上它**，是整表扫描。这是刻意接受的：
     * 该表**只存例外**（用户手动改过的单次），不存每次发生，量级是「个位到十位」；
     * 为它加单列索引需要改 `@Entity(indices=...)`、升 schema 版本并写迁移，
     * 代价远大于收益。**若将来例外行数上万，再加索引。**
     *
     * @param date `yyyy-MM-dd`；格式非法时返回空表（不抛）
     */
    suspend fun getInstancesOfDay(date: String): List<PlanInstanceEntity>

    /**
     * 删除一条计划规则（**硬删除**，例外随外键级联删除）。
     *
     * ### 规格依据
     * - **03 §3.1 L466**：`plan_instance.ruleId` → 「**级联删除** | 删规则 → 该规则全部例外删除；
     *   因此「删除后 5 秒撤销」必须先快照例外再删」
     * - **03 §9 L950**：`plan_rule` → 「**硬删除（级联删例外）** | 删除前必须先把规则与其全部例外
     *   抓成快照，撤销时先父后子写回；若同主键已存在则放弃写入」
     * - **03 §10 第 21 条 L1101**：「删除规则前必须先快照例外再删｜规则一删，例外被级联带走，
     *   5 秒后撤销只能还原一条没有例外的空规则」
     *
     * ### 谁负责快照
     * **不是本方法**。本方法只做删除；撤销所需的快照由调用方（页面/ViewModel）在调用**之前**抓取
     * （03 §9 L950 明确「删除前必须先抓快照」）。把快照放进仓储会让它承担 UI 的撤销栈职责。
     *
     * ### 交付物怎么办
     * 交付物**无外键**（03 §3.1 L471），删规则**不会**自动清理，本方法**显式按归属清理**
     * （`ownerType = "plan"` + `ownerId = ruleId`），否则留下孤儿行仍被导出与统计。
     *
     * @return 显式删掉的交付物件数（便于调用方核对快照）
     */
    suspend fun deleteRule(ruleId: Long): Int

    /**
     * 删除某规则的全部例外（**真删，不是改状态**）。
     *
     * 与 `upsertInstance(status = RESET)` 的区别（这条是 eng-e 降级实现踩到的语义坑）：
     * - **重置**（写 `RESET`）：行还在，只是状态被改；后续展开时该日期可能重新生成实例 → 用户会看到「删掉的又回来了」；
     * - **删除**（本方法）：行没了，该日期不再有这个例外 → 符合用户「我把它删了」的预期。
     *
     * 依据 03 §6.2「按规则 id 删全部例外」、03 §7.3 第 5 步「先删该规则全部例外再整行写规则」。
     */
    suspend fun deleteInstancesOfRule(ruleId: Long)

    /**
     * 保存一条计划的完整时序（03 §7.3「保存一条计划（系列或全部实例）」第 5–8 步，**原子**）。
     *
     * 第 5 步：若用户选「全部实例」并确认覆盖 → 先删该规则全部例外，再整行写规则；
     * 第 6 步：整行写 `plan_rule`；
     * 第 7 步：若从工程页进来 → 向 `project_item` 写一条「工程 + 计划 + 规则 id」关联（幂等）；
     * 第 8 步：按归属整组覆盖该规则的交付物（先清空再逐条写）。
     *
     * @param rule 规则（新建态 id 为 0）
     * @param deliverables 该规则的交付物（归属 id 会被覆盖为规则最终主键）
     * @param overwriteAllInstances 是否先清空该规则全部例外
     * @param linkProjectId 从工程页进入时的工程 id；0 表示不在工程页
     * @return 规则最终主键
     */
    suspend fun savePlan(
        rule: PlanRuleEntity,
        deliverables: List<DeliverableEntity> = emptyList(),
        overwriteAllInstances: Boolean = false,
        linkProjectId: Long = 0L,
    ): Long

    /**
     * 保存「仅这一次」（03 §7.3 末段，**只写例外**）。
     *
     * 硬约束：**规则模板一个字段都不动**——写例外之后不得再整行覆盖规则，
     * 否则用户把今天这一节课挪到 10:00，整个系列的历史与未来会全部跟着挪。
     *
     * @param status `RESCHEDULED` / `SKIPPED` 等（03 §2.5）
     */
    suspend fun saveInstanceOnly(
        ruleId: Long,
        occurrenceDate: String,
        occurrenceIndex: Int,
        status: String,
        overrideTitle: String? = null,
        overrideStart: String? = null,
        overrideEnd: String? = null,
    ): Long
}
