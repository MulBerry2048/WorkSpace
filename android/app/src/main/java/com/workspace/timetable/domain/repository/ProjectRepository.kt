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
}
