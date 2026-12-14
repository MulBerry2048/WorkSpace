package com.workspace.timetable.ui.screens.todo.data

import com.workspace.timetable.data.db.dao.DeliverableDao
import com.workspace.timetable.data.db.dao.PlanDao
import com.workspace.timetable.data.db.dao.ProjectDao
import com.workspace.timetable.data.db.dao.SettingDao
import com.workspace.timetable.data.db.dao.TodoDao
import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.DeliverableOwnerType
import com.workspace.timetable.data.db.entity.PlanRuleEntity
import com.workspace.timetable.data.db.entity.ProjectEntity
import com.workspace.timetable.data.db.entity.ProjectItemEntity
import com.workspace.timetable.data.db.entity.ProjectItemType
import com.workspace.timetable.data.db.entity.TodoEntity
import com.workspace.timetable.data.db.model.TodoListRow
import kotlinx.coroutines.flow.Flow

/**
 * [TodoDataPort] 的真实实现：直接组合各 DAO。
 *
 * **没有假数据**。di/ 层就位后把它换成 Hilt 注入即可，页面侧不用改一行。
 *
 * 事务边界说明：Room 的 `@Transaction` 只能挂在 DAO 抽象方法上，
 * 跨 DAO 的事务需要一个带 `withTransaction` 的数据库句柄。这里通过
 * [transactionRunner] 注入（DataModule 提供 `db.withTransaction { ... }`），
 * 未注入时退化为「顺序执行」——**退化为顺序执行时仍保证先写待办再写交付物**，
 * 但调用方必须在回报里标注「事务未启用」，不能当成已满足 31 号文档第 9 节第 10 条。
 */
class DaoTodoDataPort(
    private val todoDao: TodoDao,
    private val deliverableDao: DeliverableDao,
    private val projectDao: ProjectDao,
    private val planDao: PlanDao,
    private val settingDao: SettingDao,
    private val clock: () -> Long = System::currentTimeMillis,
    /**
     * 由 DataModule 注入 `db::withTransaction`；null 表示事务未启用（退化顺序执行）。
     * 用可空函数类型而不是带默认 lambda，避免在默认参数里调用 suspend 函数。
     */
    private val transactionRunner: ((suspend () -> Unit) -> Unit)? = null,
) : TodoDataPort {

    /** 事务是否真正启用（false 时调用方须在回报里标注）。 */
    val transactionEnabled: Boolean get() = transactionRunner != null

    override fun observeDayList(date: String): Flow<List<TodoListRow>> =
        todoDao.observeDayList(date)

    override fun observeOverdueCount(today: String): Flow<Int> =
        todoDao.observeOverdueCount(today)

    override fun observeDoneCount(date: String): Flow<Int> =
        todoDao.observeDoneCount(date)

    override suspend fun getDayTodos(date: String): List<TodoEntity> =
        todoDao.getDayTodos(date)

    override suspend fun getTodo(id: Long): TodoEntity? = todoDao.getTodo(id)

    override suspend fun getDeliverables(todoId: Long): List<DeliverableEntity> =
        deliverableDao.getByOwner(DeliverableOwnerType.TODO, todoId)

    override suspend fun getAllProjects(): List<ProjectEntity> = projectDao.getAllProjects()

    /**
     * 未结束的规则：`endDate` 为空或 `endDate >= today`。
     *
     * 第 9 节第 27 条：结束日已过的系列不得出现在候选里。
     * 注意备份链路保持全量（[PlanDao.getAllRules]），本方法只服务候选列表。
     */
    override suspend fun getActivePlanRules(today: String): List<PlanRuleEntity> =
        planDao.getAllRules().filter { rule ->
            val end = rule.endDate
            end == null || end >= today
        }

    /**
     * 待办 + 交付物同事务保存 + 工程关联补写。
     *
     * 顺序（不可换）：
     * 1. `@Upsert` 写待办，拿到真实主键；
     * 2. 清空该待办名下旧交付物；
     * 3. 用真实主键回填 ownerId 后批量写入新交付物；
     * 4. linkProjectId != 0 时补写 `project_item`（itemType=todo）。
     *
     * **必须用 Upsert 而不是 REPLACE**：REPLACE 会先删父行，级联把交付物静默删光。
     */
    override suspend fun saveTodoWithDeliverables(
        todo: TodoEntity,
        deliverables: List<DeliverableEntity>,
        linkProjectId: Long,
    ): Long {
        var newId = 0L
        val body: suspend () -> Unit = {
            val now = clock()
            newId = todoDao.upsertTodo(todo)
            val ownerId = if (newId > 0L) newId else todo.id
            deliverableDao.deleteByOwner(DeliverableOwnerType.TODO, ownerId)
            if (deliverables.isNotEmpty()) {
                deliverableDao.upsertAll(
                    deliverables.map {
                        it.copy(
                            id = 0L,
                            ownerType = DeliverableOwnerType.TODO,
                            ownerId = ownerId,
                            createdAt = now,
                        )
                    },
                )
            }
            if (linkProjectId > 0L && ownerId > 0L) {
                projectDao.upsertItem(
                    ProjectItemEntity(
                        projectId = linkProjectId,
                        itemType = ProjectItemType.TODO,
                        itemId = ownerId,
                        createdAt = now,
                    ),
                )
            }
        }
        val runner = transactionRunner
        if (runner != null) runner(body) else body()
        return if (newId > 0L) newId else todo.id
    }

    override suspend fun updateDone(id: Long, done: Boolean, doneAt: Long?) =
        todoDao.updateDone(id, done, doneAt)

    override suspend fun softDelete(id: Long, deletedAt: Long) =
        todoDao.softDeleteTodo(id, deletedAt)

    override suspend fun restore(id: Long) = todoDao.restoreTodo(id)

    /** 先读后清：先清后读会让交付物永久丢失（第 9 节第 11 条）。 */
    override suspend fun stashAndClearDeliverables(todoId: Long): List<DeliverableEntity> {
        val stash = deliverableDao.getByOwner(DeliverableOwnerType.TODO, todoId)
        deliverableDao.deleteByOwner(DeliverableOwnerType.TODO, todoId)
        return stash
    }

    override suspend fun restoreDeliverables(todoId: Long, items: List<DeliverableEntity>) {
        if (items.isEmpty()) return
        deliverableDao.upsertAll(items.map { it.copy(ownerType = DeliverableOwnerType.TODO, ownerId = todoId) })
    }

    /** 复制到明天：读出源条目的内容，在目标日期新建一条（id=0）。 */
    override suspend fun copyToDate(sourceId: Long, targetDate: String): Long {
        val source = todoDao.getTodo(sourceId) ?: return 0L
        val created = source.copy(
            id = 0L,
            ownerDate = targetDate,
            done = false,
            doneAt = null,
            deletedAt = null,
            createdAt = clock(),
            sortIndex = 0,
        )
        return todoDao.upsertTodo(created)
    }

    override suspend fun purgeAllDoneTodos(): Int = todoDao.purgeAllDoneTodos()

    override suspend fun countDoneTodos(): Int = todoDao.countDoneTodos()

    override suspend fun settingsSnapshot(): Map<String, String> =
        settingDao.getAll().associate { it.key to it.value }

    override suspend fun putSetting(key: String, value: String): Boolean =
        settingDao.putAndVerify(key, value, clock())
}
