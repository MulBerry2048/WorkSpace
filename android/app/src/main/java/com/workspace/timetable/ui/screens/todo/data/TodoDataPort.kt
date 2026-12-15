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
 * 页面只依赖本接口，装配侧决定实现：
 * - **当前实现**：[DaoTodoDataPort]（真实 DAO，`ui/screens/todo/data/`），页面直连数据库；
 * - 若日后 eng-b-domain 的 `TodoRepository` 契约覆盖更全，可另写一个实现替换，页面不用改。
 *
 * **工程内没有 Todo 侧的假数据分支**：列表里的每一条都来自 `todo` 表。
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

    /**
     * 取某天的课程行（议程「课程」来源，30 号文档 §6.3 排序键 course 源序 0）。
     *
     * 返回 [CourseRowEntity] 最小投影；**取不到时返回空表**（不影响待办与日程展示）。
     *
     * ⚠ 课程按「课程表 + 当前周 + 星期」装载，属于 eng-b-domain 的 `TimetableRepository` 职责。
     * 在它提供「按日期取课」的查询之前，本端口的默认实现返回空表，
     * 页面因此只显示待办与日程行（**不是渲染失败**，是课程块数据源尚未接通）。
     * 缺口已在交付回报里单列。
     */
    suspend fun getDayCourses(date: String): List<CourseRowEntity>

    /** 取单条待办（编辑态回填）。 */
    suspend fun getTodo(id: Long): TodoEntity?

    /** 取某待办名下全部交付物。 */
    suspend fun getDeliverables(todoId: Long): List<DeliverableEntity>

    /** 全部工程（「长期工程」候选）。 */
    suspend fun getAllProjects(): List<ProjectEntity>

    /** 未结束的重复计划规则（「重复计划日程」候选，第 9 节第 27 条）。 */
    suspend fun getActivePlanRules(today: String): List<PlanRuleEntity>

    /**
     * **当天**发生的重复计划实例（D11 接线：06:30 晨跑这类日程要进时间轴与议程）。
     *
     * 与 [getActivePlanRules] 的区别：那个返回**规则**（用于「重复计划日程」候选列表与编辑页），
     * 这个返回**某一天展开后的实例**（用于待办页时间轴与议程）。
     *
     * ## 为什么在这里而不是在 ViewModel 里直接调 `RecurrenceExpander`
     *
     * 展开需要「规则 + 该日例外」两样数据。例外必须走仓储查询，
     * 而 `ui/` 层不得 import `data.db.dao.*`（分层铁律），所以取数放端口、展开也放端口，
     * ViewModel 只拿到成品 `PlanRow` 列表。
     *
     * ## 例外怎么取（口径决定见报告）
     *
     * 时间轴只显示**视图日期那一天**，所以只需要「该规则在**该日**的例外」——
     * [com.workspace.timetable.domain.repository.PlanRepository.getInstance] 单条足够，
     * **不改 `PlanRepository`**（不动共用模块）。
     *
     * ⚠ 当前按日逐条取（每条规则 1 次查询）。规则数增多后需批量接口
     * （`getInstancesBetween(ruleIds, from, to)`），本轮不做。
     */
    suspend fun getDayPlanOccurrences(date: String): List<PlanRowEntity>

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

    /**
     * 三个「系统事实」——渠道是否被关闭 / 是否已免电池优化 / 精确闹钟是否缺失。
     *
     * 设置页据此生成权限行下方那**一行**提示（50 §4.6）。三条互斥，
     * 优先级与文案由 `TodoSettingsLogic.pickSystemHint` 决定（已断言覆盖），
     * 端口只负责取事实。**每次调用都现查，不缓存**（50 §2.6）。
     *
     * 返回 `Triple(渠道被关闭, 已免电池优化, 精确闹钟缺失)`。
     */
    fun systemFacts(): Triple<Boolean, Boolean, Boolean>
}

/**
 * 议程「课程」行的最小投影（30 号文档 §3.5 只读行 / §6.3 排序）。
 *
 * 不直接暴露 `CourseEntity`：页面只需要渲染字段，暴露整表会把 schema 变更传导到 UI。
 */
data class CourseRowEntity(
    val courseId: Long,
    val name: String,
    val startPeriod: Int,
    val endPeriod: Int,
    val location: String?,
    val colorKey: String,
)

/**
 * 议程「日程」行的最小投影（计划规则的一次发生）。
 */
data class PlanRowEntity(
    val planId: Long,
    val title: String,
    val location: String?,
    val colorKey: String,
    val startMinute: Int,
    val durationMin: Int,
)
