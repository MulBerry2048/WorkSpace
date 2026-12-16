package com.workspace.timetable.domain.repository.impl

import com.workspace.timetable.data.db.dao.DeliverableDao
import com.workspace.timetable.data.db.dao.ProjectDao
import com.workspace.timetable.data.db.dao.TodoDao
import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.DeliverableOwnerType
import com.workspace.timetable.data.db.entity.ProjectItemEntity
import com.workspace.timetable.data.db.entity.ProjectItemType
import com.workspace.timetable.data.db.entity.TodoEntity
import com.workspace.timetable.domain.repository.TodoRepository
import com.workspace.timetable.domain.repository.TransactionRunner
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [TodoRepository] 的实现。仓储实现属 data 侧（见 [TimetableRepositoryImpl] 的说明）。
 */
@Singleton
class TodoRepositoryImpl @Inject constructor(
    private val todoDao: TodoDao,
    private val deliverableDao: DeliverableDao,
    private val projectDao: ProjectDao,
    private val tx: TransactionRunner,
    private val clock: () -> Long,
) : TodoRepository {


    /** 依据 03 §6.4 第 6 行「取某天待办，未完成在前、再按排序位、再按创建时刻」。 */
    override suspend fun getDayTodos(date: String): List<TodoEntity> = todoDao.getDayTodos(date)

    /** 依据 03 §6.4「取某天未完成待办」。 */
    override suspend fun getDayUndoneTodos(date: String): List<TodoEntity> =
        todoDao.getDayUndoneTodos(date)

    /**
     * 依据 03 §6.4 / 02 §2.6：逾期未完成条数（底部导航角标）。
     *
     * 直接复用 DAO 的同名 Flow，**不在仓储层再包一层 map**：
     * 多一层 map 会让 Room 的失效通知变成两次派发，角标会闪一下。
     */
    override fun observeOverdueCount(today: String): Flow<Int> = todoDao.observeOverdueCount(today)

    /** 缺陷 D41：跨页数据变更信号，直接委托 DAO（不在仓储层 map，理由同 [observeOverdueCount]）。 */
    override fun observeAllTodos(): Flow<List<TodoEntity>> = todoDao.observeAllTodos()

    /** 依据 03 §6.4 第 7 行。 */
    override suspend fun getTodo(id: Long): TodoEntity? = todoDao.getTodo(id)

    /** 依据 03 §6.4 第 8 行。 */
    override suspend fun getTodosByProject(projectId: Long): List<TodoEntity> =
        todoDao.getTodosByProject(projectId)

    /** 依据 03 §6.4 第 12 行「含软删行」。 */
    override suspend fun getAllTodos(): List<TodoEntity> = todoDao.getAllTodos()

    /** 依据 03 §6.4 第 14 行。 */
    override suspend fun softDeleteTodo(id: Long, deletedAt: Long) =
        todoDao.softDeleteTodo(id, deletedAt)

    /** 依据 03 §6.4 第 15 行。 */
    override suspend fun restoreTodo(id: Long) = todoDao.restoreTodo(id)

    /** 依据 03 §6.4 第 16 行。 */
    override suspend fun deleteTodo(id: Long) = todoDao.deleteTodo(id)

    /** 依据 03 §6.4 第 17 行。 */
    override suspend fun countDoneTodos(): Int = todoDao.countDoneTodos()

    /** 依据 03 §6.4 第 18 行「不区分是否软删」。 */
    override suspend fun purgeAllDoneTodos(): Int = todoDao.purgeAllDoneTodos()

    /** 依据 03 §6.4 第 25 行；宽限 60 秒由调用方传。 */
    override suspend fun purgeSoftDeletedTodos(before: Long): Int =
        todoDao.purgeSoftDeletedTodos(before)

    /** 依据 03 §6.4 第 20 行。 */
    override suspend fun setDone(id: Long, done: Boolean, doneAt: Long?) =
        todoDao.updateDone(id, done, doneAt)

    /** 依据 03 §6.4 第 19 行。 */
    override suspend fun earliestCreatedAt(): Long? = todoDao.earliestCreatedAt()

    /**
     * 依据 03 §7.3「保存一条待办」第 4 步与 03 §7.1 第 1 行，**单事务**：
     * ① 整行写 todo → ② 清空该待办的交付物 → ③ 逐条写交付物（归属 id 覆盖为最终主键）
     * → ④ 工程页来源补写「工程 + 待办 + 待办 id」关联。
     */
    override suspend fun saveTodoWithDeliverables(
        todo: TodoEntity,
        deliverables: List<DeliverableEntity>,
        linkProjectId: Long,
    ): Long = tx.inTransaction {
        val todoId = todoDao.upsertTodo(todo.copy(id = todo.id))
        deliverableDao.deleteByOwner(DeliverableOwnerType.TODO, todoId)
        if (deliverables.isNotEmpty()) {
            deliverableDao.upsertAll(
                deliverables.map {
                    it.copy(id = 0L, ownerType = DeliverableOwnerType.TODO, ownerId = todoId)
                },
            )
        }
        if (linkProjectId > 0L) {
            projectDao.upsertItem(
                ProjectItemEntity(
                    projectId = linkProjectId,
                    itemType = ProjectItemType.TODO,
                    itemId = todoId,
                    createdAt = clock(),
                ),
            )
        }
        todoId
    }
}
