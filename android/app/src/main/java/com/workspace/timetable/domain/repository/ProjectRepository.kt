package com.workspace.timetable.domain.repository

import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.ProjectEntity
import com.workspace.timetable.data.db.entity.ProjectItemEntity
import com.workspace.timetable.data.db.model.ProjectProgress
import kotlinx.coroutines.flow.Flow

/**
 * 长程工程数据仓库抽象。
 *
 * 依据 03 §6.3「工程 DAO」与 03 §4.2「工程进度：分子 = 已完成且未软删的待办数；
 * 分母 = 未软删待办数 + 计划系列数；交付物两侧都不进」。
 */
interface ProjectRepository {

    /** 订阅进行中的工程（归档时刻为空），创建时刻降序。（03 §6.3 第 1 行） */
    fun observeActiveProjects(): Flow<List<ProjectEntity>>

    /** 订阅全部工程（含已归档）。（03 §6.3 第 2 行） */
    fun observeAllProjects(): Flow<List<ProjectEntity>>

    /**
     * 订阅**全部**工程关联行（缺陷 D41：跨页数据变更信号）。
     *
     * 不服务渲染，只服务「工程关联变化 → 计划页/工程详情进度要跟着变」。
     * 注意：**待办被勾选完成不改关联行**（只改 `todo.done`），所以信号源
     * 还必须同时包含 `TodoRepository.observeAllTodos()`，两者由装配侧合并。
     */
    fun observeAllItems(): Flow<List<ProjectItemEntity>>

    /** 取单个工程。（03 §6.3 第 3 行） */
    suspend fun getProject(id: Long): ProjectEntity?

    /** 取全部工程（统计与批量改写用）。（03 §6.3 第 4 行） */
    suspend fun getAllProjects(): List<ProjectEntity>

    /** 整行写入工程。（03 §6.3 第 5 行） */
    suspend fun upsertProject(project: ProjectEntity): Long

    /** 数同名工程（排除给定 id），用于 03 §2.6「同表内不允许同名工程」。 */
    suspend fun countByName(name: String, excludeId: Long = 0L): Int

    /** 取某工程的全部关联行。（03 §6.3 第 7 行） */
    suspend fun getItems(projectId: Long): List<ProjectItemEntity>

    /** 取全部关联行（时间轴聚合工程名用）。（03 §6.3 第 12 行） */
    suspend fun getAllItems(): List<ProjectItemEntity>

    /** 写入关联行（按三元组主键幂等）。（03 §6.3 第 10 行） */
    suspend fun linkItem(projectId: Long, itemType: String, itemId: Long)

    /** 删一条关联。（03 §6.3 第 11 行） */
    suspend fun unlinkItem(projectId: Long, itemType: String, itemId: Long)

    /**
     * 取工程进度（**同一读事务内**取分子与两半分母，03 §6.3 第 16 行）。
     *
     * 口径逐条照 03 §4.2 与 23 §6.2：
     * 分子 = 关联行里类型为待办、待办未软删、已完成的条数；
     * 分母 = （关联行里类型为待办、未软删的条数）+（关联行里类型为计划的条数）；
     * 交付物两边都不进。
     */
    suspend fun getProgress(projectId: Long): ProjectProgress

    /** 只改手动进度（不动「按条目自动计算」字段）。（23 §6.2 互斥与保留规则） */
    suspend fun setManualProgress(projectId: Long, manualProgress: Int?)

    /**
     * 批量改写全部工程的「按条目自动计算」（23 §6.2「全局开关的作用面」）。
     *
     * 硬约束：**不改变** `manualProgress` 字段；且调用方**必须先向用户确认**
     * （23 §7 第 5 条：不得挂在开关切换回调上静默执行）。
     *
     * @return 被改写的工程数
     */
    suspend fun setAutoProgressForAll(auto: Boolean): Int

    /** 取某工程全部交付物。（03 §6.5） */
    suspend fun getDeliverables(projectId: Long): List<DeliverableEntity>

    /**
     * 删除工程（**硬删除 + 显式清理交付物**）。
     *
     * ### 规格依据（逐条贴原文，不靠直觉）
     * - **03 §3.1 L468**：`project_item.projectId` → 「**级联删除** | 删工程 → 该工程全部关联行删除；
     *   撤销删工程必须凭快照重建这些行」
     * - **03 §3.1 L467**：`todo.projectId` → 「**置空（不删子行）** | 删工程 → 待办保留，
     *   `projectId` 变 null，即「脱钩」而不是被删」
     * - **03 §10 第 23 条 L1103**：「删工程**不得**删待办，必须删该工程的交付物｜待办外键是置空所以
     *   自动脱钩；交付物没有外键，不显式删会留下孤儿行仍被导出与统计」
     * - **03 §3.1 L471**：`deliverable` 「无外键 | 删归属行**不会**自动删交付物，**必须由仓库按归属类型
     *   显式清理**，否则留下孤儿行仍被导出与统计」
     * - **23 §9 第 3 条 L574**：「交付物必须显式删除，不能指望外键……删工程时若不显式按归属清空交付物，
     *   会留下孤儿行——它们会被交付物导出与「自开始使用」起点统计算进去」
     *
     * ### 因此三步都要做（顺序不可反）
     * 1. **显式删该工程的交付物**（`ownerType = "project"` + `ownerId = id`）—— 无外键，不删就是孤儿；
     * 2. **删工程行** —— `project_item` 关联行由外键级联自动清空，`todo.projectId` 由外键自动置空；
     * 3. 关联表的「反向」引用（`project_item` 里 `itemType = "project"` 的行指向被删项）由 DAO 侧清理。
     *
     * 全部在同一事务内完成：中途失败不能留下「工程没了但交付物还在」的半截状态。
     *
     * @return 显式删掉的交付物件数（便于调用方做撤销快照的核对）
     */
    suspend fun deleteProject(projectId: Long): Int

    /**
     * 新增或更新一件工程交付物（03 §6.5 upsert 语义）。
     *
     * 交付物表的归属类型与归属 id 只是普通列、**没有外键**（03 §3.1 L471），
     * 因此写入前必须保证归属行存在，否则会写出孤儿行。
     *
     * @return 交付物主键（新插入时是自增 id）
     */
    suspend fun upsertDeliverable(deliverable: DeliverableEntity): Long

    /** 删除一件工程交付物（按主键）。（03 §6.5、23 §5「交付物可删除」） */
    suspend fun deleteDeliverable(deliverableId: Long)
}
