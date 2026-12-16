package com.workspace.timetable.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.workspace.timetable.data.db.entity.TodoEntity
import com.workspace.timetable.data.db.model.TodoListRow
import kotlinx.coroutines.flow.Flow

/**
 * 待办 DAO。（03 §6.4）
 *
 * ### 三条硬约束
 * 1. **列表必须用 9 列投影 [TodoListRow]，不得返回整行**：返回整行会让每次勾选重发一遍
 *    列表不渲染的字段，低端机表现为「勾一条、列表抖一下」（03 §10.3 第 45 条）。
 * 2. **「已逾期」与「某天总条数」的软删过滤必须显式带上**，软删行不参与任何计数。
 * 3. **乐观更新回滚必须整行覆盖**，不得只把完成标志取反：只取反会让完成时刻残留，
 *    出现「未完成但已完成时间不为空」的脏数据（03 §10.2 第 17 条）。
 */
@Dao
interface TodoDao {

    // ───────────────────────────────────────────── 列表与计数

    /**
     * 订阅某天的列表投影（只取 9 列）。
     *
     * 排序三级（03 §6.4）：未完成在前（done 升序）→ 排序位升序 → 创建时刻升序。
     */
    @Query(
        """
        SELECT id, title, note, ownerDate, startAt, endAt, done, doneAt, sortIndex
        FROM todo
        WHERE ownerDate = :date AND deletedAt IS NULL
        ORDER BY done ASC, sortIndex ASC, createdAt ASC
        """,
    )
    fun observeDayList(date: String): Flow<List<TodoListRow>>

    /**
     * 订阅「未完成且已逾期」条数。
     *
     * 条件：未完成 + 软删为空 + 所属日期不晚于今天（字典序即时间序）。
     */
    @Query(
        """
        SELECT COUNT(*) FROM todo
        WHERE done = 0 AND deletedAt IS NULL AND ownerDate <= :today
        """,
    )
    fun observeOverdueCount(today: String): Flow<Int>

    /** 订阅某天已完成条数。 */
    @Query(
        """
        SELECT COUNT(*) FROM todo
        WHERE done = 1 AND deletedAt IS NULL AND ownerDate = :date
        """,
    )
    fun observeDoneCount(date: String): Flow<Int>

    /** 订阅某天总条数。 */
    @Query("SELECT COUNT(*) FROM todo WHERE deletedAt IS NULL AND ownerDate = :date")
    fun observeDayCount(date: String): Flow<Int>

    /** 取某天全部待办整行（议程混排与时间轴需要更多列时用）；排序同上。 */
    @Query(
        """
        SELECT * FROM todo
        WHERE ownerDate = :date AND deletedAt IS NULL
        ORDER BY done ASC, sortIndex ASC, createdAt ASC
        """,
    )
    suspend fun getDayTodos(date: String): List<TodoEntity>

    /** 取某天未完成待办（议程混排区用；**已完成不得进议程区**，03 §10.3 第 46 条）。 */
    @Query(
        """
        SELECT * FROM todo
        WHERE ownerDate = :date AND deletedAt IS NULL AND done = 0
        ORDER BY startAt ASC, sortIndex ASC, createdAt ASC
        """,
    )
    suspend fun getDayUndoneTodos(date: String): List<TodoEntity>

    /** 取单条待办整行。 */
    @Query("SELECT * FROM todo WHERE id = :id")
    suspend fun getTodo(id: Long): TodoEntity?

    /** 取某工程下的待办（软删列为空），无显式排序。 */
    @Query("SELECT * FROM todo WHERE projectId = :projectId AND deletedAt IS NULL")
    suspend fun getTodosByProject(projectId: Long): List<TodoEntity>

    /** 取某重复计划下的待办（软删列为空）。 */
    @Query("SELECT * FROM todo WHERE planRuleId = :planRuleId AND deletedAt IS NULL")
    suspend fun getTodosByPlanRule(planRuleId: Long): List<TodoEntity>

    // ───────────────────────────────────────────── 写入

    /** 整行写入待办。todo 的父表是 project，但 todo 自身无子表级联风险。 */
    @Upsert
    suspend fun upsertTodo(todo: TodoEntity): Long

    /** 批量整行写入待办（恢复用）。 */
    @Upsert
    suspend fun upsertTodos(todos: List<TodoEntity>)

    /** 只改待办的工程归属（含改回空）。 */
    @Query("UPDATE todo SET projectId = :projectId WHERE id = :id")
    suspend fun updateProjectId(id: Long, projectId: Long?)

    /** 只改所属重复计划。 */
    @Query("UPDATE todo SET planRuleId = :planRuleId WHERE id = :id")
    suspend fun updatePlanRuleId(id: Long, planRuleId: Long?)

    /** 只改已完成标志与完成时刻（乐观更新用；回滚必须整行覆盖，不走这里）。 */
    @Query("UPDATE todo SET done = :done, doneAt = :doneAt WHERE id = :id")
    suspend fun updateDone(id: Long, done: Boolean, doneAt: Long?)

    /** 只改所属日期（复制到指定日期用）。 */
    @Query("UPDATE todo SET ownerDate = :date WHERE id = :id")
    suspend fun updateOwnerDate(id: Long, date: String)

    /** 软删待办（写软删时刻）。 */
    @Query("UPDATE todo SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun softDeleteTodo(id: Long, deletedAt: Long)

    /** 撤销软删（清空软删时刻）。 */
    @Query("UPDATE todo SET deletedAt = NULL WHERE id = :id")
    suspend fun restoreTodo(id: Long)

    /** 物理删待办。 */
    @Query("DELETE FROM todo WHERE id = :id")
    suspend fun deleteTodo(id: Long)

    // ───────────────────────────────────────────── 清理与统计

    /**
     * 物理删除软删时刻早于截止时刻的待办，返回删除行数。
     * 截止时刻留 60 秒宽限（[TodoEntity.SOFT_DELETE_GRACE_MS]）。
     */
    @Query("DELETE FROM todo WHERE deletedAt IS NOT NULL AND deletedAt < :before")
    suspend fun purgeSoftDeletedTodos(before: Long): Int

    /** 取全部软删待办（调试与撤销窗口用），无显式排序。 */
    @Query("SELECT * FROM todo WHERE deletedAt IS NOT NULL")
    suspend fun getSoftDeletedTodos(): List<TodoEntity>

    /** 取全部待办（备份与统计用，**含软删行**），无显式排序。 */
    @Query("SELECT * FROM todo")
    suspend fun getAllTodos(): List<TodoEntity>

    /**
     * 订阅**全部**待办（缺陷 D41 场景③的变更信号源）。
     *
     * 用途与其它 `observe*` 都不同：不服务于某个页面的渲染，只服务于
     * 「别的页面改了待办 → 计划页/工程详情的进度要跟着变」这条跨页刷新。
     *
     * 为什么不能复用 `observeDayCount` / `observeDoneCount`：那些按日期过滤，
     * 而工程进度的分子分母是「工程关联的全部待办」，跨任意日期。
     *
     * 含软删行：软删也是数据变化，删除同样要刷新进度。
     */
    @Query("SELECT * FROM todo")
    fun observeAllTodos(): Flow<List<TodoEntity>>

    /** 数全部已完成且未软删的条数。 */
    @Query("SELECT COUNT(*) FROM todo WHERE done = 1 AND deletedAt IS NULL")
    suspend fun countDoneTodos(): Int

    /**
     * 物理删除全部已完成待办，返回删除条数。
     *
     * 条件只有「已完成标志为真」，**不区分是否软删**（03 §6.4 明确）。
     */
    @Query("DELETE FROM todo WHERE done = 1")
    suspend fun purgeAllDoneTodos(): Int

    /** 取最早的创建时刻作为「自开始使用」起点（含软删行）；无待办时返回 null。 */
    @Query("SELECT MIN(createdAt) FROM todo")
    suspend fun earliestCreatedAt(): Long?

    /** 物理清空整表。 */
    @Query("DELETE FROM todo")
    suspend fun deleteAllTodos()

    // ───────────────────────────────────────────── 组合事务

    /**
     * 恢复待办分项（覆盖语义，单事务）：物理清空整表后逐条写入。
     *
     * **不动 project 与 deliverable**：顺手删工程会让「只恢复待办」把工程名下的交付物
     * 一起清掉，静默丢数据（03 §10.2 第 29 条）。
     */
    @Transaction
    suspend fun restoreTodoSection(todos: List<TodoEntity>) {
        deleteAllTodos()
        if (todos.isNotEmpty()) upsertTodos(todos)
    }
}
