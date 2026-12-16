package com.workspace.timetable.domain.repository.impl

import com.workspace.timetable.data.db.dao.DeliverableDao
import com.workspace.timetable.data.db.dao.ProjectDao
import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.DeliverableOwnerType
import com.workspace.timetable.data.db.entity.ProjectEntity
import com.workspace.timetable.data.db.entity.ProjectItemEntity
import com.workspace.timetable.data.db.model.ProjectProgress
import com.workspace.timetable.domain.repository.ProjectRepository
import com.workspace.timetable.domain.repository.TransactionRunner
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [ProjectRepository] 的实现。仓储实现属 data 侧（见 [TimetableRepositoryImpl] 的说明）。
 */
@Singleton
class ProjectRepositoryImpl @Inject constructor(
    private val projectDao: ProjectDao,
    private val deliverableDao: DeliverableDao,
    private val tx: TransactionRunner,
    private val clock: () -> Long,
) : ProjectRepository {

    /** 依据 03 §6.3 第 1 行。 */
    override fun observeActiveProjects(): Flow<List<ProjectEntity>> =
        projectDao.observeActiveProjects()

    /** 依据 03 §6.3 第 2 行。 */
    override fun observeAllProjects(): Flow<List<ProjectEntity>> = projectDao.observeAllProjects()

    /** 缺陷 D41：跨页数据变更信号，直接委托 DAO。 */
    override fun observeAllItems(): Flow<List<ProjectItemEntity>> = projectDao.observeAllItems()

    /** 依据 03 §6.3 第 3 行。 */
    override suspend fun getProject(id: Long): ProjectEntity? = projectDao.getProject(id)

    /** 依据 03 §6.3 第 4 行。 */
    override suspend fun getAllProjects(): List<ProjectEntity> = projectDao.getAllProjects()

    /** 依据 03 §6.3 第 5 行。 */
    override suspend fun upsertProject(project: ProjectEntity): Long =
        projectDao.upsertProject(project)

    /** 依据 03 §2.6「同表内不允许同名工程（写入前查全表判重）」。 */
    override suspend fun countByName(name: String, excludeId: Long): Int =
        projectDao.countByName(name, excludeId)

    /** 依据 03 §6.3 第 7 行。 */
    override suspend fun getItems(projectId: Long): List<ProjectItemEntity> =
        projectDao.getItems(projectId)

    /** 依据 03 §6.3 第 12 行。 */
    override suspend fun getAllItems(): List<ProjectItemEntity> = projectDao.getAllItems()

    /** 依据 03 §6.3 第 10 行「按三元组主键幂等」。 */
    override suspend fun linkItem(projectId: Long, itemType: String, itemId: Long) {
        projectDao.upsertItem(
            ProjectItemEntity(
                projectId = projectId,
                itemType = itemType,
                itemId = itemId,
                createdAt = clock(),
            ),
        )
    }

    /** 依据 03 §6.3 第 11 行。 */
    override suspend fun unlinkItem(projectId: Long, itemType: String, itemId: Long) {
        projectDao.deleteItem(projectId, itemType, itemId)
    }

    /** 依据 03 §6.3 第 16 行「同一读事务内取分子与两半分母并相加」。 */
    override suspend fun getProgress(projectId: Long): ProjectProgress =
        projectDao.getProgress(projectId)

    /** 依据 23 §6.2「手动值不影响自动」：只改手动进度字段。 */
    override suspend fun setManualProgress(projectId: Long, manualProgress: Int?) {
        // 23 §6.2 越界规则：写入前夹到 0 到 100
        projectDao.updateManualProgress(projectId, manualProgress?.coerceIn(0, 100))
    }

    /**
     * 依据 23 §6.2「全局开关的作用面」：批量把「按条目自动计算」改成同一值，
     * **不改** `manualProgress`。DAO 内已是单事务（03 §7.2「批量改写工程的自动进度开关」）。
     */
    override suspend fun setAutoProgressForAll(auto: Boolean): Int = tx.inTransaction {
        val before = projectDao.getAllProjects()
        projectDao.setAutoProgressForAll(auto)
        before.count { it.autoProgressFromItems != auto }
    }

    /** 依据 03 §6.5「取某归属的全部交付物，创建时刻升序」。 */
    override suspend fun getDeliverables(projectId: Long): List<DeliverableEntity> =
        deliverableDao.getByOwner(DeliverableOwnerType.PROJECT, projectId)

    /**
     * 依据 03 §3.1 L467/L468/L471 + 03 §10 第 23 条（L1103）+ 23 §9 第 3 条（L574）：
     * 删工程 = **显式删该工程交付物 → 删工程行**，两步在一个事务里。
     *
     * **为什么顺序是这个**：交付物无外键，删工程行不会带走它；若先删工程，就再也查不到
     * 该清理哪些交付物（`ownerId` 已无对应工程，只能靠全表扫描猜）。
     *
     * **为什么只需两步**（这里修正了一个我一开始多写的步骤）：
     * `project_item.itemType` 只允许 `todo` / `plan` / `deliverable` 三值
     * （`ProjectItemType` 常量，03 §2.9 / §10.6 第 77 条），**没有 `project`**。
     * 因此不存在「别的工程把本工程当作一项挂上」这种关联，不需要清反向引用。
     * 而 `project_item.projectId = 本工程` 的行由外键**级联删除**（03 §3.1 L468），
     * `todo.projectId` 由外键**置空**、待办保留（03 §3.1 L467 + §10 第 23 条「删工程**不得**删待办」）。
     */
    override suspend fun deleteProject(projectId: Long): Int = tx.inTransaction {
        if (projectId <= 0L) return@inTransaction 0

        // ① 显式删该工程的交付物（无外键，不删就是孤儿行，仍被导出与「自开始使用」统计）
        val deliverables = deliverableDao.getByOwner(DeliverableOwnerType.PROJECT, projectId)
        deliverableDao.deleteByOwner(DeliverableOwnerType.PROJECT, projectId)

        // ② 删工程行：project_item 级联删除、todo.projectId 置空（待办保留，即脱钩）
        projectDao.deleteProject(projectId)

        deliverables.size
    }

    /** 依据 03 §6.5 upsert 语义：按主键存在则更新、不存在则插入。 */
    override suspend fun upsertDeliverable(deliverable: DeliverableEntity): Long =
        deliverableDao.upsert(deliverable)

    /** 依据 03 §6.5「按主键删一件交付物」。 */
    override suspend fun deleteDeliverable(deliverableId: Long) {
        if (deliverableId <= 0L) return
        deliverableDao.deleteById(deliverableId)
    }
}
