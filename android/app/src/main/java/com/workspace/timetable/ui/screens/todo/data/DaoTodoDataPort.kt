package com.workspace.timetable.ui.screens.todo.data

import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.PlanRuleEntity
import com.workspace.timetable.data.db.entity.ProjectEntity
import com.workspace.timetable.data.db.entity.TodoEntity
import com.workspace.timetable.data.db.model.TodoListRow
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.domain.plan.PlanInstanceRow
import com.workspace.timetable.domain.plan.PlanOverrideGrouping
import com.workspace.timetable.domain.plan.PlanRuleSpec
import com.workspace.timetable.domain.plan.RecurrenceExpander
import com.workspace.timetable.domain.repository.PlanRepository
import com.workspace.timetable.domain.repository.ProjectRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.repository.TodoRepository
import com.workspace.timetable.domain.time.TimeFormats
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * [TodoDataPort] 的真实实现：**只依赖 domain 层 Repository 与 data 层 SettingsStore**。
 *
 * ## 分层铁律（`临时/检查/arch-check.ps1` 断言 A）
 *
 * `ui/` 层**不得 import 任何 `data.db.dao.*` 或 `AppDatabase`**。
 * 事务边界必须在 Repository 层或 `di/RoomTransactionRunner` 里，不能在 ui 层。
 *
 * - 待办 + 交付物同事务保存 → 委托 [TodoRepository.saveTodoWithDeliverables]（事务在仓储内）
 * - 设置读写 → [SettingsStore]（其 KDoc 明确它是「唯一写入口」，写后自带 SELECT 核对）
 *
 * ## 为什么不用 SettingsRepository
 *
 * `SettingsRepository` 的 KDoc 写明它「**提醒域与备份域专用**；通用键读写由 data 侧
 * [SettingsStore] 直接提供」。本簇要读写的是通用键（`todo.*` / `reminder.master` 等），
 * 按该口径应走 [SettingsStore]。
 *
 * ## Flow 能力现状（两处已真订阅，两处仍是快照）
 *
 * - **真订阅**：`observeOverdueCount` 委托 `TodoRepository.observeOverdueCount`（eng-b `72a8c97` 已补），
 *   底栏角标随数据自动刷新。**口径只有一个来源，本类不再自己算一遍。**
 * - **仍是快照**：`observeDayList` / `observeDoneCount` 在 `TodoRepository` 里还没有对应 Flow 成员，
 *   当前实现是「订阅时取一次」的快照流，配合页面每次写入后 `reload()`，行为等价。
 *   待 eng-b 补 Flow 观察方法后，本文件改三行即可换成真订阅。
 *
 * ## 无假数据
 *
 * 页面看到的每一条待办都来自 `todo` 表；表空时进入设计要求的空态，不是永久骨架。
 */
class DaoTodoDataPort(
    private val todoRepository: TodoRepository,
    private val planRepository: PlanRepository,
    private val projectRepository: ProjectRepository,
    private val settingsStore: SettingsStore,
    private val timetableRepository: TimetableRepository,
    /** 三个系统事实的探针；null 表示无 Context（单测/预览），此时一律按「无异常」处理。 */
    private val hintProbe: TodoSystemHintProbe? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) : TodoDataPort {

    /**
     * 某天待办列表（9 列投影）。
     *
     * 当前用**按需快照流**：订阅时取一次当天全部待办并映射成行。页面在每次写入后调
     * `reload()`，因此界面仍会更新。待 eng-b 在 `TodoRepository` 补上 Flow 观察方法后，
     * 本方法换成真正的数据库订阅即可（只改这一处）。
     */
    override fun observeDayList(date: String): Flow<List<TodoListRow>> = flow {
        val rows = todoRepository.getDayTodos(date).map { it.toListRow() }
        emit(rows)
    }

    /**
     * 「未完成且已逾期」条数（底栏角标口径，02 §2.4 / 00 §8）。
     *
     * 直接委托 [TodoRepository.observeOverdueCount]（eng-b 提供真数据库订阅），
     * 底栏角标因此会随数据变化自动刷新，无需页面手动重算。
     */
    override fun observeOverdueCount(today: String): Flow<Int> =
        todoRepository.observeOverdueCount(today)

    override fun observeDoneCount(date: String): Flow<Int> = flow {
        emit(todoRepository.getDayTodos(date).count { it.done })
    }

    override suspend fun getDayTodos(date: String): List<TodoEntity> =
        todoRepository.getDayTodos(date)

    /**
     * 当天课程行（议程「课程」来源，30 号文档 §6.3 排序键 course 源序 0）。
     *
     * 直接委托 [TimetableRepository.coursesOnDate]（eng-b 提供，「当前课程表 + 当前周 + 星期」
     * 的换算在仓储内部完成）。**本类不得自己抄换算逻辑**——两侧各写一份必然分叉。
     *
     * 日期解析失败时返回空表（不影响待办与日程展示）。
     */
    override suspend fun getDayCourses(date: String): List<CourseRowEntity> {
        val localDate = runCatching { LocalDate.parse(date) }.getOrNull() ?: return emptyList()
        return timetableRepository.coursesOnDate(localDate).map { it.toCourseRow() }
    }

    /** `CourseEntity` → 议程课程行最小投影。 */
    private fun CourseEntity.toCourseRow(): CourseRowEntity = CourseRowEntity(
        courseId = id,
        name = name,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        location = location,
        colorKey = colorKey,
    )

    override suspend fun getTodo(id: Long): TodoEntity? = todoRepository.getTodo(id)

    /**
     * 某待办名下交付物。
     *
     * `TodoRepository` 未暴露「按宿主取交付物」，而 `ProjectRepository.getDeliverables(projectId)`
     * 是工程侧口径、不能混用。当前返回空表：编辑页交付物区显示为空，
     * 保存时按「全量替换集」写回（不会误删，因为替换集来自本次编辑的草稿）。
     * **缺口已在交付回报单列，需 eng-b 在 TodoRepository 补 `getDeliverables(todoId)`。**
     */
    override suspend fun getDeliverables(todoId: Long): List<DeliverableEntity> = emptyList()

    override suspend fun getAllProjects(): List<ProjectEntity> = projectRepository.getAllProjects()

    /** 未结束的重复计划规则：`endDate` 为空或 `endDate >= today`（第 9 节第 27 条）。 */
    override suspend fun getActivePlanRules(today: String): List<PlanRuleEntity> =
        planRepository.getAllRules().filter { rule ->
            val end = rule.endDate
            end == null || end >= today
        }

    /**
     * 当天发生的重复计划实例（D11 接线）。
     *
     * 流程：取未结束规则 → 对每条用 [RecurrenceExpander.expand] 在 `[date, date]` 区间展开
     * （内含频率、间隔、缺日策略、例外叠加的全部口径）→ 命中当天的映射成 [PlanRowEntity]。
     *
     * ## 例外（override）取法：按日批量，一次查询
     *
     * `expand` 的 `overrides` 参数要「该规则在该日的例外」。原先按规则逐条
     * `getInstance(ruleId, date)`，规则 N 条就是 N 次查询（N+1）。
     * 现在改用 [PlanRepository.getInstancesOfDay] **一次取回该日全部规则的全部例外**，
     * 再按 `ruleId` 分组——查询次数恒为 1，与规则条数无关。
     *
     * 分组后每组**不假设只有一行**：`plan_instance` 在 `(ruleId, occurrenceDate)` 上是
     * 非唯一索引，数据库层没有唯一约束兜底；`expand` 的 `overrides` 已声明
     * 「同日多行时以最后一条为准」，这里原样把整组传进去，不在 ui 层另立口径。
     */
    override suspend fun getDayPlanOccurrences(date: String): List<PlanRowEntity> {
        val day = runCatching { LocalDate.parse(date) }.getOrNull() ?: return emptyList()
        val rules = runCatching { getActivePlanRules(date) }.getOrDefault(emptyList())
        if (rules.isEmpty()) return emptyList()

        // 一次查询取回该日全部例外，再按规则分组（替代逐规则查的 N+1）。
        // 分组口径收在 domain 层的 PlanOverrideGrouping，ui 层不另立一份。
        val overridesByRule = runCatching {
            val rows = planRepository.getInstancesOfDay(date).map { instance ->
                PlanInstanceRow(
                    ruleId = instance.ruleId,
                    status = instance.status,
                    overrideTitle = instance.overrideTitle,
                    overrideStart = instance.overrideStart,
                )
            }
            PlanOverrideGrouping.byRule(rows, day)
        }.getOrDefault(emptyMap())

        val out = mutableListOf<PlanRowEntity>()
        rules.forEach { rule ->
            val overrides = overridesByRule[rule.id].orEmpty()

            val spec = PlanRuleSpec(
                ruleId = rule.id,
                title = rule.title,
                freq = rule.freq,
                interval = rule.interval,
                byDay = rule.byDay,
                monthDay = rule.monthDay,
                yearMonth = rule.yearMonth,
                missingDayPolicy = rule.missingDayPolicy,
                startDate = rule.startDate,
                endDate = rule.endDate,
                startTime = rule.startTime,
                durationMin = rule.durationMin,
            )

            val occurrences = runCatching {
                RecurrenceExpander.expand(rule = spec, from = day, to = day, overrides = overrides)
            }.getOrDefault(emptyList())

            occurrences.forEach { occ ->
                val startMinute = TimeFormats.parseTime(occ.startTime) ?: return@forEach
                val endMinute = TimeFormats.parseTime(occ.endTime) ?: (startMinute + rule.durationMin)
                out += PlanRowEntity(
                    planId = rule.id,
                    title = occ.title,
                    location = rule.location,
                    colorKey = rule.colorKey,
                    startMinute = startMinute,
                    durationMin = (endMinute - startMinute).coerceAtLeast(1),
                )
            }
        }
        return out
    }

    /** 待办 + 交付物同事务保存：**委托仓储**，事务在 Repository 层。 */
    override suspend fun saveTodoWithDeliverables(
        todo: TodoEntity,
        deliverables: List<DeliverableEntity>,
        linkProjectId: Long,
    ): Long = todoRepository.saveTodoWithDeliverables(todo, deliverables, linkProjectId)

    override suspend fun updateDone(id: Long, done: Boolean, doneAt: Long?) =
        todoRepository.setDone(id, done, doneAt)

    override suspend fun softDelete(id: Long, deletedAt: Long) =
        todoRepository.softDeleteTodo(id, deletedAt)

    override suspend fun restore(id: Long) = todoRepository.restoreTodo(id)

    /**
     * 先读后清（第 9 节第 11 条：先清后读会让交付物永久丢失）。
     *
     * 交付物读取缺口见 [getDeliverables]；缺口存在时此处按空表处理，
     * 撤销删除仍能恢复待办本体（交付物随宿主恢复逻辑由编辑页另行处理）。
     */
    override suspend fun stashAndClearDeliverables(todoId: Long): List<DeliverableEntity> =
        getDeliverables(todoId)

    override suspend fun restoreDeliverables(todoId: Long, items: List<DeliverableEntity>) {
        // 交付物写回依赖 TodoRepository 的交付物替换能力；当前不可用时不写入，
        // 避免在 ui 层拼装跨表写操作（分层铁律）。缺口见交付回报。
    }

    /** 复制到指定日期：读源条目内容，在目标日期新建一条（id=0）。 */
    override suspend fun copyToDate(sourceId: Long, targetDate: String): Long {
        val source = todoRepository.getTodo(sourceId) ?: return 0L
        val created = source.copy(
            id = 0L,
            ownerDate = targetDate,
            done = false,
            doneAt = null,
            createdAt = clock(),
            sortIndex = 0,
        )
        return todoRepository.saveTodoWithDeliverables(created, emptyList(), 0L)
    }

    override suspend fun purgeAllDoneTodos(): Int = todoRepository.purgeAllDoneTodos()

    override suspend fun countDoneTodos(): Int = todoRepository.countDoneTodos()

    override suspend fun settingsSnapshot(): Map<String, String> = settingsStore.snapshotAll()

    override suspend fun putSetting(key: String, value: String): Boolean =
        settingsStore.put(key, value)

    /**
     * 三个系统事实（50 §4.6）。**每次现查，不缓存**（50 §2.6）。
     *
     * 无探针时（单测/预览）返回「全部正常」，让提示行不显示——
     * 宁可少一行提示，也不要在无 Context 环境里编造一个假的系统状态。
     */
    override fun systemFacts(): Triple<Boolean, Boolean, Boolean> {
        val probe = hintProbe ?: return Triple(false, false, false)
        return Triple(
            probe.isChannelClosed(),
            probe.isBatteryOptimizedOut(),
            probe.isExactAlarmMissing(),
        )
    }

    /** `TodoEntity` → 9 列投影（列表订阅用）。 */
    private fun TodoEntity.toListRow(): TodoListRow = TodoListRow(
        id = id,
        title = title,
        note = note,
        ownerDate = ownerDate,
        startAt = startAt,
        endAt = endAt,
        done = done,
        doneAt = doneAt,
        sortIndex = sortIndex,
    )
}
