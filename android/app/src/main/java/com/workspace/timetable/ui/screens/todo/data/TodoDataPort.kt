package com.workspace.timetable.ui.screens.todo.data

import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.PlanRuleEntity
import com.workspace.timetable.data.db.entity.ProjectEntity
import com.workspace.timetable.data.db.entity.TodoEntity
import com.workspace.timetable.data.db.model.TodoListRow

/**
 * 待办簇的数据端口（三屏共用的唯一数据出入口）。
 *
 * ## 为什么是接口而不是直接注入 DAO
 *
 * `di/` 层尚未落地，页面不能一边等注入一边编不过。这里定义**最小端口**，
 * 由 nav 装配侧（或 eng-a-core 的 DataModule 就位后）提供一个实现即可：
 * - 契约到位后：用 `TodoRepository` 的实现替换；
 * - 契约未到位时：用 [FakeTodoDataPort]（假数据，位置见该类注释）先跑通界面。
 *
 * ## 铁律（31 号文档第 9 节第 10、11 条）
 *
 * 「待办 + 交付物」必须在**一个事务**里保存；本端口只暴露一个
 * [saveTodoWithDeliverables]，不允许页面先存待办再单独替换交付物。
 * 另：父表写入必须用 `@Upsert`（INSERT OR REPLACE 会级联清空子表交付物）。
 */
interface TodoDataPort {

    /** 订阅某天的待办列表（9 列投影）。 */
    fun observeDayList(date: String): kotlinx.coroutines.flow.Flow<List<TodoListRow>>

    /** 订阅「未完成且已逾期」条数（底栏角标口径，02 §2.4）。 */
    fun observeOverdueCount(today: String): kotlinx.coroutines.flow.Flow<Int>

    /** 订阅某天已完成条数。 */
    fun observeDoneCount(date: String): kotlinx.coroutines.flow.Flow<Int>

    /** 取某天全部待办整行（议程与时间轴用）。 */
    suspend fun getDayTodos(date: String): List<TodoEntity>

    /** 取单条待办（编辑态回填）。 */
    suspend fun getTodo(id: Long): TodoEntity?

    /** 取某待办名下全部交付物。 */
    suspend fun getDeliverables(todoId: Long): List<DeliverableEntity>

    /** 全部工程（「长期工程」候选）。 */
    suspend fun getAllProjects(): List<ProjectEntity>

    /** 未结束的重复计划规则（「重复计划日程」候选，第 9 节第 27 条）。 */
    suspend fun getActivePlanRules(today: String): List<PlanRuleEntity>

    /**
     * 待办 + 交付物**同事务**保存，返回待办真实主键。
     *
     * @param todo 待办整行（新建时 id = 0，由库自增回填）
     * @param deliverables 该待办名下交付物的**全量替换集**
     * @param linkProjectId 非 0 时在事务内**补写** `project_item` 关联行
     *   （31 号文档第 9 节第 34 条：只写 todo.projectId 不写关联行，新建待办会在工程页凭空消失）
     */
    suspend fun saveTodoWithDeliverables(
        todo: TodoEntity,
        deliverables: List<DeliverableEntity>,
        linkProjectId: Long,
    ): Long

    /** 只改完成态（乐观更新落库）。 */
    suspend fun updateDone(id: Long, done: Boolean, doneAt: Long?)

    /** 软删待办。 */
    suspend fun softDelete(id: Long, deletedAt: Long)

    /** 撤销软删。 */
    suspend fun restore(id: Long)

    /** 删除前暂存交付物，再清空该待办名下交付物（31 号文档第 9 节第 11 条）。 */
    suspend fun stashAndClearDeliverables(todoId: Long): List<DeliverableEntity>

    /** 撤销删除时把暂存的交付物原样写回。 */
    suspend fun restoreDeliverables(todoId: Long, items: List<DeliverableEntity>)

    /** 复制到明天：在某日期新建一条同内容待办。 */
    suspend fun copyToDate(sourceId: Long, targetDate: String): Long

    /** 物理删除全部已完成待办，返回删除条数（32 号文档 §3.4 清除已完成）。 */
    suspend fun purgeAllDoneTodos(): Int

    /**
     * 已完成且未软删的待办条数（32 号文档 §3.4「清除已完成待办」的值）。
     *
     * 进入本页读一次快照，不随列表实时刷新（第 9 节第 23 条）。
     * 注意 `purgeAllDoneTodos` 的删除条件**不区分软删**，两处口径不同是有意的（03 §6.4）。
     */
    suspend fun countDoneTodos(): Int

    /** 一次性取全部设置键值（设置页快照，读失败要抛异常给页面显示横幅）。 */
    suspend fun settingsSnapshot(): Map<String, String>

    /** 写一项设置（INSERT OR REPLACE + 写后核对，32 号文档 §6.3）。 */
    suspend fun putSetting(key: String, value: String): Boolean
}
