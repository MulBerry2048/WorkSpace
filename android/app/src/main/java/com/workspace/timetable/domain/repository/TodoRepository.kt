package com.workspace.timetable.domain.repository

import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.TodoEntity
import kotlinx.coroutines.flow.Flow

/**
 * 待办数据仓库抽象。
 *
 * 依据 03 §6.4「待办 DAO」与 §7.1「保存待办并整组覆盖其交付物」「恢复待办分项」；
 * 依据 03 §4.2「一条待办的 projectId 与 planRuleId 至多一个非空」。
 */
interface TodoRepository {

    /** 取某天的待办整行（软删为空）。（03 §6.4 第 6 行） */
    suspend fun getDayTodos(date: String): List<TodoEntity>

    /** 取某天未完成的待办（软删为空）。（03 §6.4） */
    suspend fun getDayUndoneTodos(date: String): List<TodoEntity>

    /**
     * 订阅**逾期未完成**待办条数（底部导航待办角标用，02 §2.6 / G4）。
     *
     * 口径（03 §6.4）：`done = 0` 且 `deletedAt IS NULL` 且 `ownerDate <= today`。
     *
     * @param today 今天的文本日期 `yyyy-MM-dd`；**保持与 DAO 一致的 String 类型**
     *   （库里 `ownerDate` 是文本日期，传 `LocalDate` 会引入一层不必要的转换与格式风险）
     */
    fun observeOverdueCount(today: String): Flow<Int>

    /** 取单条待办整行。（03 §6.4 第 7 行） */
    suspend fun getTodo(id: Long): TodoEntity?

    /** 取某工程下的待办（软删为空）。（03 §6.4 第 8 行） */
    suspend fun getTodosByProject(projectId: Long): List<TodoEntity>

    /** 取全部待办（备份与统计用，**含软删行**）。（03 §6.4 第 12 行） */
    suspend fun getAllTodos(): List<TodoEntity>

    /**
     * 订阅**全部**待办（缺陷 D41：跨页数据变更信号）。
     *
     * 不服务任何页面的列表渲染，只服务「别的页改了待办 → 计划页/工程详情的
     * 进度要跟着变」这条跨页刷新。与 [observeOverdueCount] 的区别：
     * 那个按逾期口径过滤、只给角标用；这个不筛任何条件，任何一行变化都会发射。
     *
     * 含软删行：软删也是数据变化（工程分母要跟着变）。
     */
    fun observeAllTodos(): Flow<List<TodoEntity>>

    /** 软删待办。（03 §6.4 第 14 行） */
    suspend fun softDeleteTodo(id: Long, deletedAt: Long)

    /** 撤销软删。（03 §6.4 第 15 行） */
    suspend fun restoreTodo(id: Long)

    /** 物理删待办。（03 §6.4 第 16 行） */
    suspend fun deleteTodo(id: Long)

    /** 数全部已完成且未软删的条数。（03 §6.4 第 17 行） */
    suspend fun countDoneTodos(): Int

    /** 物理删除全部已完成待办（不区分是否软删），返回删除条数。（03 §6.4 第 18 行） */
    suspend fun purgeAllDoneTodos(): Int

    /** 物理删除软删时刻早于截止时刻的待办，返回删除行数。（03 §6.4 第 25 行，宽限 60 秒） */
    suspend fun purgeSoftDeletedTodos(before: Long): Int

    /** 只改已完成标志与完成时刻。（03 §6.4 第 20 行） */
    suspend fun setDone(id: Long, done: Boolean, doneAt: Long?)

    /** 取最早的创建时刻作为「自开始使用」起点（含软删行）。（03 §6.4 第 19 行） */
    suspend fun earliestCreatedAt(): Long?

    /**
     * 保存一条待办（**单事务**，03 §7.1 第 1 行「保存待办并整组覆盖其交付物」）。
     *
     * 时序照 03 §7.3「保存一条待办」：
     * ① 整行写 `todo`；
     * ② 按归属类型为待办清空该待办的交付物；
     * ③ 逐条写交付物（归属 id 一律覆盖为待办最终主键）；
     * ④ 若从工程页新建 → 补写「工程 + 待办 + 待办 id」关联（03 §7.3 第 6 步）。
     *
     * 不原子时的后果（03 §7.1 原文）：交付物那步失败时待办已落库，用户重试会因新建态主键
     * 为 0 再插一条，库里出现两条一样的待办。
     *
     * @param linkProjectId 从工程页进入时的工程 id；0 表示不在工程页
     * @return 待办最终主键
     */
    suspend fun saveTodoWithDeliverables(
        todo: TodoEntity,
        deliverables: List<DeliverableEntity> = emptyList(),
        linkProjectId: Long = 0L,
    ): Long
}
