package com.workspace.timetable.domain.repository.impl

import com.workspace.timetable.data.db.dao.DeliverableDao
import com.workspace.timetable.data.db.dao.PlanDao
import com.workspace.timetable.data.db.dao.ProjectDao
import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.DeliverableOwnerType
import com.workspace.timetable.data.db.entity.PlanInstanceEntity
import com.workspace.timetable.data.db.entity.PlanRuleEntity
import com.workspace.timetable.data.db.entity.ProjectItemEntity
import com.workspace.timetable.data.db.entity.ProjectItemType
import com.workspace.timetable.domain.repository.PlanRepository
import com.workspace.timetable.domain.repository.TransactionRunner
import com.workspace.timetable.domain.time.TimeFormats
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [PlanRepository] 的实现。仓储实现属 data 侧（见 [TimetableRepositoryImpl] 的说明）。
 */
@Singleton
class PlanRepositoryImpl @Inject constructor(
    private val planDao: PlanDao,
    private val deliverableDao: DeliverableDao,
    private val projectDao: ProjectDao,
    private val tx: TransactionRunner,
    private val clock: () -> Long,
) : PlanRepository {

    /** 依据 03 §6.2 第 1 行。 */
    override fun observeRules(): Flow<List<PlanRuleEntity>> = planDao.observeRules()

    /** 依据 03 §6.2 第 3 行。 */
    override suspend fun getRule(id: Long): PlanRuleEntity? = planDao.getRule(id)

    /** 依据 03 §6.2 第 4 行：**不得过滤已结束**。 */
    override suspend fun getAllRules(): List<PlanRuleEntity> = planDao.getAllRules()

    /**
     * 依据 03 §9.1「计划系列是否已结束」：`endDate` 非空且早于今天 → 已结束；
     * `endDate` 为空 → 不限结束。
     */
    override suspend fun getActiveRules(today: LocalDate): List<PlanRuleEntity> =
        planDao.getAllRules().filter { rule ->
            val end = rule.endDate?.let { TimeFormats.parseDate(it) }
            end == null || !end.isBefore(today)
        }

    /** 依据 03 §6.2 第 5 行。 */
    override suspend fun upsertRule(rule: PlanRuleEntity): Long = planDao.upsertRule(rule)

    /** 依据 03 §6.2 第 7 行。 */
    override suspend fun getInstances(ruleId: Long): List<PlanInstanceEntity> =
        planDao.getInstances(ruleId)

    /** 依据 03 §6.2 第 8 行。 */
    override suspend fun getInstance(ruleId: Long, occurrenceDate: String): PlanInstanceEntity? =
        planDao.getInstance(ruleId, occurrenceDate)

    /** 依据 03 §6.2 第 11 行。 */
    override suspend fun upsertInstance(instance: PlanInstanceEntity): Long =
        planDao.upsertInstance(instance)

    /** 依据 03 §6.2 第 13 行。 */
    override suspend fun getAllInstances(): List<PlanInstanceEntity> = planDao.getAllInstances()

    /**
     * 某一日全部规则的例外（一次查询，替代 N+1 逐规则查）。
     *
     * 日期格式非法时直接返回空表：SQL 是字符串等值比较，非法串查不到任何行，
     * 返回空表与「没有例外」在调用方语义上一致，不需要额外抛错。
     */
    override suspend fun getInstancesOfDay(date: String): List<PlanInstanceEntity> {
        if (date.isBlank()) return emptyList()
        return planDao.getInstancesOfDay(date)
    }

    /**
     * 依据 03 §3.1 L466 + §9 L950 + §10 第 21 条（L1101）：删规则 = **硬删除**，
     * 例外由 `plan_instance.ruleId` 外键**级联删除**；交付物无外键，必须**显式清理**。
     *
     * 顺序：先显式删交付物，再删规则行。
     * 理由同 `deleteProject`：交付物无外键，若先删规则就再也查不到该清哪些交付物。
     *
     * **本方法不负责快照**：03 §9 L950 要求「删除前必须先把规则与其全部例外抓成快照」，
     * 那是调用方（撤销栈所在的 ViewModel）的职责，放进仓储会让它承担 UI 职责。
     * 但本方法把「显式删掉的交付物件数」返回，便于调用方核对快照是否完整。
     */
    override suspend fun deleteRule(ruleId: Long): Int = tx.inTransaction {
        if (ruleId <= 0L) return@inTransaction 0

        // ① 显式删该规则的交付物（无外键，不删就是孤儿行）
        val deliverables = deliverableDao.getByOwner(DeliverableOwnerType.PLAN, ruleId)
        deliverableDao.deleteByOwner(DeliverableOwnerType.PLAN, ruleId)

        // ② 清「其它工程把本计划当作一项挂上」的关联行（project_item 无外键，03 §3.1 L472）
        projectDao.getProjectsReferencing(ProjectItemType.PLAN, ruleId).forEach { item ->
            projectDao.deleteItem(item.projectId, item.itemType, item.itemId)
        }

        // ③ 删规则行：plan_instance 由外键级联删除（03 §3.1 L466）
        planDao.deleteRule(ruleId)

        deliverables.size
    }

    /**
     * 依据 03 §6.2「按规则 id 删全部例外」/ §7.3 第 5 步：**真删，不是改状态**。
     *
     * 与「写 `status = RESET`」的区别：重置留行，后续展开时该日期可能重新生成实例，
     * 用户会看到「删掉的又回来了」；真删才符合「我把它删了」的预期。
     */
    override suspend fun deleteInstancesOfRule(ruleId: Long) {
        if (ruleId <= 0L) return
        planDao.deleteInstancesOfRule(ruleId)
    }

    /**
     * 依据 03 §7.3「保存一条计划（系列或全部实例）」第 5–8 步，**单事务**：
     * ① 覆盖时先删该规则全部例外；② 整行写规则；
     * ③ 从工程页进入则写「工程 + 计划 + 规则 id」关联（幂等 upsert）；
     * ④ 按归属整组覆盖交付物（先清空再逐条写，归属 id 覆盖为规则最终主键）。
     *
     * 03 §7.1 第 4 列：不原子会让「规则写了一半、交付物还是旧的」成为中间态。
     */
    override suspend fun savePlan(
        rule: PlanRuleEntity,
        deliverables: List<DeliverableEntity>,
        overwriteAllInstances: Boolean,
        linkProjectId: Long,
    ): Long = tx.inTransaction {
        // ① 覆盖语义：先把该规则的例外清空
        if (overwriteAllInstances && rule.id != 0L) {
            planDao.deleteInstancesOfRule(rule.id)
        }
        // ② 整行写规则（新建态 id = 0，由库分配）
        val ruleId = planDao.upsertRule(rule)

        // ③ 工程关联（03 §7.3 第 7 步：幂等，用三元组主键）
        if (linkProjectId > 0L) {
            projectDao.upsertItem(
                ProjectItemEntity(
                    projectId = linkProjectId,
                    itemType = ProjectItemType.PLAN,
                    itemId = ruleId,
                    createdAt = clock(),
                ),
            )
        }

        // ④ 整组覆盖交付物（03 §7.2「保存交付物（计划编辑页整组覆盖）」）
        deliverableDao.deleteByOwner(DeliverableOwnerType.PLAN, ruleId)
        if (deliverables.isNotEmpty()) {
            deliverableDao.upsertAll(
                deliverables.map {
                    it.copy(id = 0L, ownerType = DeliverableOwnerType.PLAN, ownerId = ruleId)
                },
            )
        }
        ruleId
    }

    /**
     * 依据 03 §7.3 末段「保存一条计划（仅这一次）」：**只写一条 plan_instance**，
     * 规则模板一个字段都不动。
     *
     * 依据 03 §4.2 第 4 条：同一（规则, 发生日）只有一条例外——先按该日查旧行拿主键再覆盖。
     */
    override suspend fun saveInstanceOnly(
        ruleId: Long,
        occurrenceDate: String,
        occurrenceIndex: Int,
        status: String,
        overrideTitle: String?,
        overrideStart: String?,
        overrideEnd: String?,
    ): Long = tx.inTransaction {
        val existing = planDao.getInstance(ruleId, occurrenceDate)
        planDao.upsertInstance(
            PlanInstanceEntity(
                id = existing?.id ?: 0L,
                ruleId = ruleId,
                occurrenceDate = occurrenceDate,
                occurrenceIndex = occurrenceIndex,
                overrideTitle = overrideTitle,
                overrideStart = overrideStart,
                overrideEnd = overrideEnd,
                status = status,
            ),
        )
    }
}
