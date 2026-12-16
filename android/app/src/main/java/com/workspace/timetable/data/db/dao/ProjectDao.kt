package com.workspace.timetable.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.workspace.timetable.data.db.entity.ProjectEntity
import com.workspace.timetable.data.db.entity.ProjectItemEntity
import com.workspace.timetable.data.db.model.ProjectProgress
import kotlinx.coroutines.flow.Flow

/**
 * 工程 DAO：长期工程与工程关联。（03 §6.3）
 *
 * ### 进度口径（03 §4.2 / §6.3，算错比不算更糟）
 * - 分子 = 已关联、未软删、已完成的待办数
 * - 分母 = 已关联且未软删的待办数 + 已关联的计划系列数
 * - **交付物两侧都不进**
 * - 空工程返回 (0,0)，页面显示破折号而不是 0%
 *
 * ### 两套关系互不同步
 * `todo.projectId` 是「唯一归属」，`project_item`（itemType=todo）是「工程侧引用」。
 * 两套都实现，否则「工程里新建的待办保存后消失」（03 §3.3 / §10.2 第 24 条）。
 *
 * 父表（project）一律 `@Upsert`，**禁用 REPLACE**：REPLACE 会先删工程行，
 * 级联把 project_item 静默删光，并把 todo.projectId 置空。
 */
@Dao
interface ProjectDao {

    // ───────────────────────────────────────────── 工程

    /** 订阅进行中的工程（归档时刻为空），创建时刻降序。（Flow 实时） */
    @Query("SELECT * FROM project WHERE archivedAt IS NULL ORDER BY createdAt DESC")
    fun observeActiveProjects(): Flow<List<ProjectEntity>>

    /** 订阅全部工程（含已归档），创建时刻降序。（Flow 实时） */
    @Query("SELECT * FROM project ORDER BY createdAt DESC")
    fun observeAllProjects(): Flow<List<ProjectEntity>>

    /** 取单个工程（一次性）。 */
    @Query("SELECT * FROM project WHERE id = :id")
    suspend fun getProject(id: Long): ProjectEntity?

    /** 取全部工程（统计与批量改写用），无显式排序。 */
    @Query("SELECT * FROM project")
    suspend fun getAllProjects(): List<ProjectEntity>

    /** 整行写入工程。父表用 @Upsert。 */
    @Upsert
    suspend fun upsertProject(project: ProjectEntity): Long

    /** 批量整行写入工程（恢复与批量改写用）。 */
    @Upsert
    suspend fun upsertProjects(projects: List<ProjectEntity>)

    /** 按主键删工程；关联行由级联删除，**待办的 projectId 自动置空**（脱钩，不删待办）。 */
    @Query("DELETE FROM project WHERE id = :id")
    suspend fun deleteProject(id: Long)

    /** 物理清空整张工程表。 */
    @Query("DELETE FROM project")
    suspend fun deleteAllProjects()

    /** 按名判重（同表内不允许同名工程）；新建前查全表。 */
    @Query("SELECT COUNT(*) FROM project WHERE name = :name AND id != :excludeId")
    suspend fun countByName(name: String, excludeId: Long = 0L): Int

    /** 只改手动进度（**不得动自动进度开关**，反之亦然；03 §10.2 第 36 条）。 */
    @Query("UPDATE project SET manualProgress = :manualProgress WHERE id = :id")
    suspend fun updateManualProgress(id: Long, manualProgress: Int?)

    /** 只改自动进度开关。 */
    @Query("UPDATE project SET autoProgressFromItems = :auto WHERE id = :id")
    suspend fun updateAutoProgress(id: Long, auto: Boolean)

    /**
     * 批量改写全部工程的自动进度开关（仅改该字段，逐条整行写入）。
     *
     * **调用前必须先向用户确认「共 N 个工程」**：该方法逐条写全部工程且不回滚，
     * 挂在开关上静默执行会把所有工程的持久化字段无声翻掉（03 §10.2 第 35 条）。
     */
    @Transaction
    suspend fun setAutoProgressForAll(auto: Boolean) {
        getAllProjects().forEach { project ->
            upsertProject(project.copy(autoProgressFromItems = auto))
        }
    }

    // ───────────────────────────────────────────── 工程关联

    /** 取某工程的全部关联行，无显式排序。 */
    @Query("SELECT * FROM project_item WHERE projectId = :projectId")
    suspend fun getItems(projectId: Long): List<ProjectItemEntity>

    /** 订阅某工程的全部关联行。（Flow 实时） */
    @Query("SELECT * FROM project_item WHERE projectId = :projectId")
    fun observeItems(projectId: Long): Flow<List<ProjectItemEntity>>

    /** 反查某个项被哪些工程引用。 */
    @Query("SELECT * FROM project_item WHERE itemType = :itemType AND itemId = :itemId")
    suspend fun getProjectsReferencing(itemType: String, itemId: Long): List<ProjectItemEntity>

    /** 写入关联行（按三元组主键幂等：重复加入工程不会产生第二行）。 */
    @Upsert
    suspend fun upsertItem(item: ProjectItemEntity)

    /** 批量写入关联行（恢复用）。 */
    @Upsert
    suspend fun upsertItems(items: List<ProjectItemEntity>)

    /** 删一条关联（三元组同时相等）。 */
    @Query(
        """
        DELETE FROM project_item
        WHERE projectId = :projectId AND itemType = :itemType AND itemId = :itemId
        """,
    )
    suspend fun deleteItem(projectId: Long, itemType: String, itemId: Long)

    /** 清空某工程全部关联。 */
    @Query("DELETE FROM project_item WHERE projectId = :projectId")
    suspend fun deleteItemsOfProject(projectId: Long)

    /** 取全部关联行（时间轴聚合工程名用），无显式排序。 */
    @Query("SELECT * FROM project_item")
    suspend fun getAllItems(): List<ProjectItemEntity>

    /**
     * 订阅**全部**关联行（缺陷 D41 场景③的变更信号源）。
     *
     * 与 [observeItems] 的区别：那个按工程订阅，服务于「工程详情页」；这个不按工程过滤，
     * 服务于「任何工程关联变化都要感知」的跨页刷新（计划页/工程详情的进度）。
     *
     * 关联行变化 = 某个待办被加入/移出工程；而**待办被勾选完成**不改关联行，
     * 只改 `todo.done`，所以调用方还必须同时订阅 `TodoDao.observeAllTodosForSignal`。
     */
    @Query("SELECT * FROM project_item")
    fun observeAllItems(): Flow<List<ProjectItemEntity>>

    /** 物理清空整张关联表。 */
    @Query("DELETE FROM project_item")
    suspend fun deleteAllItems()

    // ───────────────────────────────────────────── 进度（三条计数）

    /**
     * 数「已关联、未软删、已完成」的待办数（进度的分子）。
     *
     * itemType 用小写字面量 'todo'，与落库口径一致（03 §2.9 / §10.6 第 77 条）。
     */
    @Query(
        """
        SELECT COUNT(*) FROM project_item pi
        INNER JOIN todo t ON t.id = pi.itemId
        WHERE pi.projectId = :projectId
          AND pi.itemType = 'todo'
          AND t.deletedAt IS NULL
          AND t.done = 1
        """,
    )
    suspend fun countDoneTodos(projectId: Long): Int

    /** 数「已关联且未软删」的待办数（分母的一半）。 */
    @Query(
        """
        SELECT COUNT(*) FROM project_item pi
        INNER JOIN todo t ON t.id = pi.itemId
        WHERE pi.projectId = :projectId
          AND pi.itemType = 'todo'
          AND t.deletedAt IS NULL
        """,
    )
    suspend fun countActiveTodos(projectId: Long): Int

    /** 数「已关联的计划系列」数（分母的另一半）。 */
    @Query(
        """
        SELECT COUNT(*) FROM project_item
        WHERE projectId = :projectId AND itemType = 'plan'
        """,
    )
    suspend fun countLinkedPlans(projectId: Long): Int

    /**
     * 取工程进度：同一读事务内取分子与两半分母并相加。
     *
     * 分母对分子错的进度条比没有进度条更坏；空工程返回 (0,0)，页面显示破折号。
     */
    @Transaction
    suspend fun getProgress(projectId: Long): ProjectProgress {
        val done = countDoneTodos(projectId)
        val todoTotal = countActiveTodos(projectId)
        val planTotal = countLinkedPlans(projectId)
        return ProjectProgress(doneCount = done, totalCount = todoTotal + planTotal)
    }

    // ───────────────────────────────────────────── 组合事务

    /**
     * 恢复工程分项（覆盖语义，单事务）。
     *
     * 顺序（03 §7.1）：逐个工程先清空关联 → 删工程 → 写工程 → 写关联。
     * 先删父行会让关联行被级联清空，快照拿到空列表。
     */
    @Transaction
    suspend fun restoreProjectSection(
        projects: List<ProjectEntity>,
        items: List<ProjectItemEntity>,
    ) {
        deleteAllItems()
        deleteAllProjects()
        if (projects.isNotEmpty()) upsertProjects(projects)
        if (items.isNotEmpty()) upsertItems(items)
    }
}
