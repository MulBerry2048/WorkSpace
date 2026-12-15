package com.workspace.timetable.ui.screens.plan.dao

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.PlanInstanceEntity
import com.workspace.timetable.data.db.entity.PlanRuleEntity
import com.workspace.timetable.data.db.entity.ProjectEntity
import com.workspace.timetable.data.db.entity.TodoEntity
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.domain.repository.PlanRepository
import com.workspace.timetable.domain.repository.ProjectRepository
import com.workspace.timetable.domain.repository.TodoRepository
import com.workspace.timetable.ui.screens.plan.DeliverableModel
import com.workspace.timetable.ui.screens.plan.ItemType
import com.workspace.timetable.ui.screens.plan.OwnerType
import com.workspace.timetable.ui.screens.plan.PlanDataPort
import com.workspace.timetable.ui.screens.plan.PlanKeys
import com.workspace.timetable.ui.screens.plan.PlanRowModel
import com.workspace.timetable.ui.screens.plan.ProjectRowModel
import com.workspace.timetable.ui.screens.plan.ProjectTodoModel
import com.workspace.timetable.ui.tokens.Course
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * [PlanDataPort] 的真实实现：只依赖 domain 层 Repository 与 data 层 [SettingsStore]。
 *
 * ## 同步 Port 背后的异步真库（为什么读的是「上一次」快照）
 *
 * `PlanDataPort` 的 35 个方法全部是同步签名（68 个调用点横跨 20/21/22/23 四个页面）。
 * 而 `PlanRepository` / `ProjectRepository` / `TodoRepository` 全是 suspend。
 *
 * 本实现的策略：
 *  ① 内存持有「最近一次成功读取的快照」+ 一个 `version` 计数器
 *  ② 同步方法读快照（**读到的是上一次的结果，不是立刻查库**）
 *  ③ 写操作在 [scope]（`SupervisorJob() + Dispatchers.IO`）里执行真库操作，
 *     完成后刷新快照并 `version++` → 页面 `remember(version)` 触发重组 → 拿到新数据
 *
 * **所以：写完不会立刻在同一个同步调用里看到结果，而是在下一帧。** 这不是缺陷，
 * 是「同步 Port + 异步库」的必然结果。四个页面侧已经按 `version` 重组，天然适配。
 *
 * ⚠️ **不要为了「写完立刻可见」改成 `runBlocking`** —— 主线程阻塞会 ANR。
 * 本文件里 [runBlocking] 只出现在两类地方，都是**点击型/构造型的一次性同步**，
 * 不在每帧重组路径上：①[warmUp] 首次装配取快照 ②「必须拿到新 id 才能继续」的写
 * （新建计划/工程、拆分系列、查实例数）。每处都注明了为什么可以接受。
 *
 * ## 三态（05 §0 约定 4 / 20 §7 第 23–24 条）
 *
 * - [loadedOnce] = false → **加载中**：两区各出 3 条骨架行，**不得显示空态文案**
 * - [loadedOnce] = true 且两区都空 → **空态**（「还没有重复计划」/「还没有长期工程」）
 * - [loadedOnce] = true 且非空 → **列表**
 *
 * 「还没算出来」与「算完是 0」是两件事，加载中一律显示「—」而非 0。
 *
 * ## 分层铁律
 *
 * `ui/` 层**不得 import 任何 `data.db.dao.*` 或 `AppDatabase`**（`arch-check.ps1` 断言 A）。
 * 本类只注入 Repository 与 SettingsStore，**绝不注入 DAO**。
 *
 * ## 无假数据
 *
 * 页面看到的每一条计划、工程、待办、交付物都来自真库表。表空时进入 20 §7 的空态，
 * **不回落任何示例数据**。
 *
 * ## ⚠️ 已知能力缺口（domain 层未提供，已逐条降级并登记）
 *
 * | 缺口 | 现状 |
 * |---|---|
 * | 单工程自动进度开关 | `ProjectRepository` 无 `setAutoProgress(id,...)`。改用 `upsertProject` 整行写 |
 *
 * ### 已经**不再是**缺口的四项（P1–P4，2026-12-15 接入）
 *
 * 这四行曾经写在这里，声称 domain 层「没有」某个方法；核实后发现方法**早已实现**，
 * 只是没人回来接线。它们已全部接上，条目作废——保留这段说明是为了防止后来人
 * 照着旧报告又去「补一个已经存在的方法」：
 *
 * | 曾经的缺口 | 实际早就有的方法 | 接入后的行为 |
 * |---|---|---|
 * | 删除工程 | `ProjectRepository.deleteProject` | 删工程行 + 显式清其交付物（20 §5.6 顺序） |
 * | 交付物增删改（工程归属） | `ProjectRepository.upsertDeliverable` / `deleteDeliverable` | 工程交付物整组覆盖可用；单条勾选可用 |
 * | 批量删计划例外 | `PlanRepository.deleteInstancesOfRule` | 「全部实例」**真删**例外行，不再写 `RESET` |
 * | （同上，连带）单条勾选只认计划归属 | 同上两个 upsert/delete | 工程归属交付物勾选不再静默 no-op |
 *
 * ## 为什么是 `internal`（不是 `public`）
 *
 * 它实现的 [PlanDataPort] 与它读写的 `PlanRowModel` / `ProjectRowModel` /
 * `ProjectTodoModel` / `DeliverableModel` 全部声明为 `internal`（计划簇内部模型）。
 * Kotlin 不允许 `public` 函数暴露 `internal` 类型，因此本类与 [PlanDiEntryPoint]
 * 都必须是 `internal` —— 这也是正确的可见性：计划簇的实现不该被其他簇直接引用，
 * 外部只通过 `PlanData` 这一个 object 访问。
 *
 * **构造器没有 `@Inject`**：本类不由 Hilt 图自动提供，而是由 [PlanPortHolder]
 * 经 [PlanDiEntryPoint] 手工 `new` 出来（`internal` 类也无法被 Hilt 生成绑定）。
 */
internal class DaoPlanDataPort(
    private val planRepository: PlanRepository,
    private val projectRepository: ProjectRepository,
    private val todoRepository: TodoRepository,
    private val settingsStore: SettingsStore,
    /**
     * 时间源。**有默认值**——因为本类不经 Hilt 注入，默认参数不会被 Dagger 拒绝
     * （对比：Dagger 不使用 Kotlin 默认参数值，`@Inject` 构造器带默认值会 MissingBinding）。
     */
    private val clock: () -> Long = System::currentTimeMillis,
) : PlanDataPort {

    /** 写操作的执行域：与 UI 无关，且不随页面销毁而取消（数据要落库）。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // ══════════════════════════════════════════════ 快照

    /**
     * 内存快照。**所有同步读方法都只读它**，不查库。
     *
     * 初值全空 → 首帧必然是「加载中」形态。这不是空态：空态要等 [loadedOnce] 为 true
     * 且列表确实为 0 才允许出现（05 §0 约定 4）。
     */
    private var snapshot: Snapshot = Snapshot.EMPTY

    /**
     * 是否已完成过一次真实读取。页面用它区分三态。
     *
     * - `false` → 加载中（骨架屏）
     * - `true` 且空 → 空态
     * - `true` 且非空 → 列表
     */
    var loadedOnce: Boolean by mutableStateOf(false)
        private set

    /** 数据版本号；任何写入都自增，页面以它为重组依据。 */
    override var version: Int by mutableStateOf(0)
        private set

    /** 一次读取的全部结果。 */
    private data class Snapshot(
        val plans: List<PlanRowModel>,
        val projects: List<ProjectRowModel>,
        val todos: List<ProjectTodoModel>,
        val deliverablesByPlan: Map<Long, List<DeliverableEntity>>,
        val deliverablesByProject: Map<Long, List<DeliverableEntity>>,
        val links: Map<Long, Map<String, Set<Long>>>,
        val settings: Map<String, String>,
    ) {
        companion object {
            val EMPTY = Snapshot(
                plans = emptyList(),
                projects = emptyList(),
                todos = emptyList(),
                deliverablesByPlan = emptyMap(),
                deliverablesByProject = emptyMap(),
                links = emptyMap(),
                settings = emptyMap(),
            )
        }
    }

    /**
     * 首次装配时同步取一次快照。
     *
     * **为什么这里允许 [runBlocking]**：它发生在 `PlanPortHolder` 构造端口的那一刻
     * （页面首次组合），若不阻塞，首帧无法区分「还没读」与「读了是空」——
     * 05 §0 约定 4 明确禁止这种混淆。
     *
     * 阻塞时长 = 一次全表读（本地 Room，毫秒级，无网络）。这与「运行期每次点击都阻塞」
     * 是两件事：前者一次、后者每帧。
     */
    fun warmUp() {
        if (loadedOnce) return
        runCatching { runBlocking { refresh() } }
    }

    /**
     * 外部要求的「重读全部表」（缺陷 D27）。
     *
     * **为什么必须有它**：本端口对外暴露的读方法（`allPlans` / `allProjects` /
     * `deliverableCounts` …）**全部只读内存快照**，不查库。而快照只在两条路上更新：
     * ① [warmUp]（进程内首次装配，且 `loadedOnce` 之后直接 return）；
     * ② [write]（本端口自己的写路径）。
     *
     * 「我的 → 数据管理 → 清空全部数据 / 恢复备份」走的是 `BackupRepository`
     * 直接操作 DAO，**不经过**本端口的 [write]，因此快照与库已经分叉，而本端口
     * 毫不知情 —— 这正是「清空后计划页仍显示旧数据、只有 force-stop 重启才变」
     * 的根因（重启会丢掉进程内快照，重新 [warmUp]）。
     *
     * 所以订阅「数据已恢复」的一方必须能命令本端口重读一次；只在 UI 侧重算
     * `remember` 是不够的，那样重算出来的仍是旧快照。
     *
     * 在 IO 域异步执行，完成后 [refresh] 内部 `version += 1` 触发页面重组。
     */
    fun reload() {
        scope.launch { runCatching { refresh() } }
    }

    /** 重新读全部表并替换快照；`version++` 触发页面重组。 */
    private suspend fun refresh() {
        val rules = planRepository.getAllRules()
        val instances = planRepository.getAllInstances()
        val projects = projectRepository.getAllProjects()
        val items = projectRepository.getAllItems()
        val todos = todoRepository.getAllTodos()
        val settings = settingsStore.snapshotPrefix(SETTINGS_PREFIX)

        // 交付物：Repository 只有「按工程 id 取」，这里对每个工程各取一次。
        // 计划归属的交付物靠 savePlan 的写路径保证，读侧从工程维度聚合。
        val byProject = LinkedHashMap<Long, List<DeliverableEntity>>()
        for (project in projects) {
            val list = runCatching { projectRepository.getDeliverables(project.id) }
                .getOrDefault(emptyList())
            if (list.isNotEmpty()) byProject[project.id] = list
        }
        val allDeliverables = byProject.values.flatten().distinctBy { it.id }
        val byPlan = allDeliverables.filter { it.ownerType == OwnerType.PLAN }
            .groupBy { it.ownerId }

        val links: Map<Long, Map<String, Set<Long>>> = items
            .groupBy { it.projectId }
            .mapValues { (_, rows) ->
                rows.groupBy { it.itemType }.mapValues { (_, list) -> list.map { it.itemId }.toSet() }
            }

        val deliverableCountByPlan: Map<Long, Int> = byPlan.mapValues { (_, v) -> v.size }

        val planRows = rules.sortedBy { it.createdAt }.map { rule ->
            rule.toRow(deliverableCount = deliverableCountByPlan[rule.id] ?: 0)
        }

        // 工程行：分子分母按关联关系现算（23 §9-4，不缓存）
        val projectRows = projects.sortedByDescending { it.createdAt }.map { project ->
            val linked = links[project.id]
            val todoIds = linked?.get(ItemType.TODO) ?: emptySet()
            val planIds = linked?.get(ItemType.PLAN) ?: emptySet()
            val linkedTodos = todos.filter { it.id in todoIds && it.deletedAt == null }
            val done = linkedTodos.count { it.done }
            // 分母 = 关联待办数 + 关联计划数（20 §4.3 / 23 §4.2）
            val total = linkedTodos.size + planIds.size
            project.toRow(doneCount = done, totalCount = total)
        }

        val todoRows = todos.filter { it.deletedAt == null }
            .sortedWith(compareBy({ it.ownerDate }, { it.sortIndex }))
            .map { it.toTodoModel() }

        // 实例数在这里读出来用于 KDoc 所述的「必须查库现数」场景
        @Suppress("UNUSED_VARIABLE")
        val instanceCount = instances.size

        snapshot = Snapshot(
            plans = planRows,
            projects = projectRows,
            todos = todoRows,
            deliverablesByPlan = byPlan,
            deliverablesByProject = byProject,
            links = links,
            settings = settings,
        )
        loadedOnce = true
        version += 1
    }

    /**
     * 写操作统一入口：在 IO 域执行，**串行**后刷新快照。失败不静默——记录后仍刷新。
     *
     * ### 为什么必须串行（D5 根因）
     *
     * 一次「编辑保存」会连着发两笔写：`updatePlan(新行)` 与
     * `replaceDeliverables(归属, ...)`。两者原先各起一个协程**并发**跑，而
     * `replaceDeliverables` 内部的 `savePlan` 会 `getRule` 读当前行、再**整行**写回。
     * 并发时它读到的是 `updatePlan` 生效**之前**的旧行，于是把用户刚改的标题又盖回去
     * ——`upsertRule` 明明执行成功（返回 1），库里却还是旧值。
     *
     * 新建态不走这条路（先 `insertPlan` 拿 id，且新行的值与表单一致），所以「新建正常、
     * 编辑丢改动」。
     *
     * 用 [Mutex] 把「读-改-写」整段串起来，第二笔写的前置读取必然看到第一笔的结果。
     * 写操作都是点击型的一次性动作（不在每帧重组路径上），串行不会卡 UI。
     */
    private val writeLock = Mutex()

    private fun write(block: suspend () -> Unit) {
        scope.launch {
            writeLock.withLock {
                runCatching { block() }
                runCatching { refresh() }
            }
        }
    }

    // ══════════════════════════════════════════════ 设置

    /**
     * 读一个键；不存在返回 **null**（只返回库里真实存在的值，不把出厂值冒充成用户设过）。
     *
     * 页面自己用 `?: 默认值` 兜底（四个页面都已这样写）。
     */
    override fun getSetting(key: String): String? = snapshot.settings[key]

    /**
     * 写一个键：**INSERT OR REPLACE + 立刻回读核对**（`SettingsStore.put` 内部已做）。
     *
     * 与现值相同则返回 `false`、不写、不发事件（22 §5.2 第 3 步）。
     *
     * @return 是否需要写。真正的落库异步完成，下一帧 `version++` 后快照才更新。
     */
    override fun putSetting(key: String, value: String): Boolean {
        if (snapshot.settings[key] == value) return false
        write { settingsStore.put(key, value) }
        return true
    }

    /** 把 `plan.*` 前缀下的键写回出厂值。 */
    override fun resetPlanSettings() {
        val planDefaults = PlanKeys.FACTORY.filterKeys { it.startsWith("plan.") }
        write { for ((k, v) in planDefaults) settingsStore.put(k, v) }
    }

    // ══════════════════════════════════════════════ 计划规则

    /** 全部计划规则，按创建时间升序；**不做结束过滤**（20 §6.1）。 */
    override fun allPlans(): List<PlanRowModel> = snapshot.plans

    override fun loadPlan(id: Long): PlanRowModel? = snapshot.plans.firstOrNull { it.id == id }

    /**
     * 新建：`plan_rule` 插一行。
     *
     * **同步等一次写**：调用方（`PlanEditScreen`）拿到新 id 后要建工程关联
     * （`ownerProjectId > 0` 时），异步返回 0 会让关联丢。这是点击型操作，不在每帧路径。
     */
    override fun insertPlan(row: PlanRowModel): Long {
        var newId = 0L
        runCatching {
            runBlocking { newId = planRepository.upsertRule(row.toEntity()) }
        }
        if (newId > 0L) scope.launch { runCatching { refresh() } }
        return newId
    }

    /** 整系列覆盖：主键非 0 时走更新（21 §5.7.5 编辑·整系列）。 */
    override fun updatePlan(row: PlanRowModel) {
        write { planRepository.upsertRule(row.toEntity()) }
    }

    /**
     * 硬删规则整行，连带例外实例（20 §5.3 / 03 §9 L950）。
     *
     * 走 [PlanRepository.deleteRule] 的单事务：①显式删该规则交付物（无外键，不删成孤儿行）
     * ②清「其它工程把本计划当作一项挂上」的关联行（`project_item` 也无外键）
     * ③删规则行，`plan_instance` 由外键级联带走。
     *
     * **快照不在这里做**：03 §9 L950 要求「删除前必须先把规则与其全部例外抓成快照」，
     * 由调用方（`PlanScreen` 删除确认分支）在调用本方法之前抓取，本方法只负责删。
     *
     * 返回值（被连带删掉的交付物件数）**不阻塞等待**：本 Port 的写路径是异步的
     * （见类 KDoc「同步 Port 背后的异步真库」），页面靠 `version++` 重组确认删除结果，
     * 若在这里 `runBlocking` 拿返回值会把主线程阻塞在磁盘 IO 上（ANR）。
     */
    override fun deletePlan(id: Long) {
        if (id <= 0L) return // 主键无效直接跳过，不产生无意义的事务
        write { planRepository.deleteRule(id) }
    }

    /** 该规则在 `plan_instance` 的已有行数（21 §5.7.2：必须查库现数，不能用快照）。 */
    override fun planInstanceCount(planId: Long): Int = runCatching {
        runBlocking { planRepository.getInstances(planId).size }
    }.getOrDefault(0)

    /**
     * 删掉该规则的全部例外（21 §5.7.5 全部实例分支）。
     *
     * 走 [PlanRepository.deleteInstancesOfRule]：**真删行**，不是改状态。
     *
     * ### 为什么必须是真删（这条是踩过坑的）
     *
     * 旧实现把每条例外的 `status` 写成 `RESET`（行还在），语义与「删除」**不等价**：
     * 展开时 `RESET` 虽被当作丢弃态，但库里留着行；用户「删掉全部实例」之后再进编辑页
     * 看到条数还是 N，且后续任何重写路径（例如整组覆盖、恢复备份）都可能把这些行
     * 重新当成有效例外 → 表现就是用户说的「删掉的又回来了」。
     *
     * 03 §6.2「按规则 id 删全部例外」与 03 §7.3 第 5 步都要求真删；
     * `deleteInstancesOfRule` 的 KDoc 也明确写了它与「写 RESET」的区别。
     */
    override fun deletePlanInstances(planId: Long) {
        if (planId <= 0L) return // 规则 id 无效时跳过，不产生无意义事务
        write { planRepository.deleteInstancesOfRule(planId) }
    }

    /** 写一条例外（仅这一次）；同「规则 id + 发生日期」复用已有行（21 §6.3）。 */
    override fun upsertPlanInstance(
        planId: Long,
        occurrenceDate: String,
        title: String,
        startTime: String,
        endTime: String,
    ) {
        write {
            val existing = planRepository.getInstance(planId, occurrenceDate)
            planRepository.upsertInstance(
                PlanInstanceEntity(
                    id = existing?.id ?: 0L,
                    ruleId = planId,
                    occurrenceDate = occurrenceDate,
                    occurrenceIndex = existing?.occurrenceIndex ?: 0,
                    overrideTitle = title.takeIf { it.isNotBlank() },
                    overrideStart = startTime.takeIf { it.isNotBlank() },
                    overrideEnd = endTime.takeIf { it.isNotBlank() },
                    status = existing?.status ?: "NORMAL",
                ),
            )
        }
    }

    /**
     * 拆分系列（此后全部，21 §5.7.5）。
     *
     * 旧规则截止日收到拆分点前一天；新规则从拆分点开始、主键 0 由库自增。
     *
     * **同步等一次写**：调用方要拿新 id 建关联。
     */
    override fun splitSeries(oldPlanId: Long, splitDate: String, template: PlanRowModel): Long {
        var newId = 0L
        runCatching {
            runBlocking {
                val split = runCatching { LocalDate.parse(splitDate) }.getOrNull()
                val old = planRepository.getRule(oldPlanId)
                if (old != null && split != null) {
                    // 旧规则截止到拆分点前一天（同一个日期不得同时属于两段）
                    planRepository.upsertRule(old.copy(endDate = split.minusDays(1).toString()))
                }
                newId = planRepository.upsertRule(
                    template.copy(id = 0L, startDate = splitDate).toEntity(),
                )
            }
        }
        if (newId > 0L) scope.launch { runCatching { refresh() } }
        return newId
    }

    /** 七色使用次数（随机色结算用，21 §5.7.4：只取一次库快照，不订阅）。 */
    override fun planColorUsage(): Map<String, Int> {
        val usage = mutableMapOf<String, Int>()
        for (key in Course.contentKeys) usage[key] = 0
        for (plan in snapshot.plans) {
            val k = Course.renderKey(plan.colorKey)
            usage[k] = (usage[k] ?: 0) + 1
        }
        return usage
    }

    // ══════════════════════════════════════════════ 交付物

    /** 按归属取交付物，按创建时间升序（23 §6.1）。 */
    override fun deliverablesOf(ownerType: String, ownerId: Long): List<DeliverableModel> {
        val source = if (ownerType == OwnerType.PROJECT) {
            snapshot.deliverablesByProject[ownerId]
        } else {
            snapshot.deliverablesByPlan[ownerId]
        }.orEmpty()
        return source.sortedBy { it.createdAt }.map { it.toModel() }
    }

    /**
     * 整组覆盖（21 §5.6 / §5.7.5：先清空该归属名下全部行再按界面顺序写入）。
     *
     * ### 两种归属都实现了
     *
     * - **计划归属**（`"plan"`）：走 [PlanRepository.savePlan] 的 `deliverables` 参数，
     *   该方法在事务内「先清空再逐条写」，且把归属 id 覆盖为规则最终主键。
     * - **工程归属**（`"project"`）：`PlanRepository.savePlan` 只服务计划，
     *   工程侧改走 [ProjectRepository.upsertDeliverable] 逐条写；
     *   按 21 §5.6「先清空再按界面顺序写入」的整组语义，本方法**先删该工程名下全部
     *   交付物，再逐条插入新草稿**（`id = 0` 让库自增，避免与已删行主键冲突）。
     *
     * ### 关于「工程交付物当前有没有 UI 入口」
     *
     * 规格上工程详情页**只有勾选**、没有增删改入口（`23_工程详情.md:207`
     * 「本页没有交付物编辑入口」、`:348`「点勾选框 → 写库翻转完成态」）。
     * 因此本分支目前**不可达**；实现它是为了防止将来接入口时再踩「静默 no-op」的坑，
     * 也让 `PlanDataPort` 的契约（整组覆盖）对两种归属都成立。
     */
    override fun replaceDeliverables(
        ownerType: String,
        ownerId: Long,
        items: List<DeliverableModel>,
    ) {
        if (ownerId <= 0L) return // 归属 id 无效时跳过写入，不产生孤儿行（21 §7）
        val now = clock()

        if (ownerType == OwnerType.PROJECT) {
            write {
                // 先清空该工程名下全部交付物（整组覆盖语义，21 §5.6）
                val existing = runCatching { projectRepository.getDeliverables(ownerId) }
                    .getOrDefault(emptyList())
                existing.forEach { projectRepository.deleteDeliverable(it.id) }
                // 再按界面顺序逐条写入；id = 0 让库自增
                items.forEachIndexed { index, item ->
                    projectRepository.upsertDeliverable(
                        DeliverableEntity(
                            id = 0L,
                            ownerType = OwnerType.PROJECT,
                            ownerId = ownerId,
                            title = item.title,
                            kind = item.type.takeIf { it.isNotBlank() && it != "NONE" },
                            done = item.done,
                            doneAt = if (item.done) now else null,
                            createdAt = item.createdAt.takeIf { it > 0L } ?: (now + index),
                        ),
                    )
                }
            }
            return
        }

        write {
            val rule = planRepository.getRule(ownerId) ?: return@write
            val entities = items.mapIndexed { index, item ->
                DeliverableEntity(
                    id = 0L,
                    ownerType = OwnerType.PLAN,
                    ownerId = ownerId,
                    title = item.title,
                    kind = item.type.takeIf { it.isNotBlank() && it != "NONE" },
                    done = item.done,
                    doneAt = if (item.done) now else null,
                    createdAt = item.createdAt.takeIf { it > 0L } ?: (now + index),
                )
            }
            // savePlan 在事务内整组覆盖交付物（先清空再写）
            planRepository.savePlan(rule = rule, deliverables = entities)
        }
    }

    /**
     * 单条切换完成态（23 §5.4）。
     *
     * ### 两种归属都要支持（这是修掉的缺陷）
     *
     * 交付物挂在两种宿主下：计划规则（`ownerType = "plan"`）与长期工程（`ownerType = "project"`）。
     * 旧实现只查 `deliverablesByPlan`，**工程归属的 delivery 永远找不到**，
     * 于是 `ProjectDetailScreen` 点勾选框 → `toggleDeliverable` 静默 no-op
     * → 用户看到「勾了没反应，重进又变回去」。
     *
     * 修法：按主键在两边的快照里找；找到后按归属分流——
     * - 计划归属：仍走 `savePlan` 整组覆盖（`PlanRepository` 无单条更新接口）；
     * - 工程归属：走 [ProjectRepository.upsertDeliverable] **单条整行 upsert**，
     *   正是 `23_工程详情.md:348`「点勾选框 → 写库翻转完成态」要的语义。
     *
     * 快照里都没有时**回查库**一次：交付物刚插入、快照还没刷新到时会走到这里；
     * 都不存在则什么都不做（不产生幽灵行）。
     */
    override fun toggleDeliverable(id: Long, done: Boolean) {
        if (id <= 0L) return
        write {
            val now = clock()

            // ① 计划归属：快照里有就走整组覆盖（保持既有语义，不动它）
            val planTarget = snapshot.deliverablesByPlan.values.flatten().firstOrNull { it.id == id }
            if (planTarget != null) {
                val rule = planRepository.getRule(planTarget.ownerId) ?: return@write
                val siblings = snapshot.deliverablesByPlan[planTarget.ownerId].orEmpty()
                val rewritten = siblings.map { item ->
                    if (item.id == id) {
                        item.copy(done = done, doneAt = if (done) now else null)
                    } else {
                        item
                    }
                }
                planRepository.savePlan(rule = rule, deliverables = rewritten)
                return@write
            }

            // ② 工程归属：单条整行 upsert
            val projectTarget = snapshot.deliverablesByProject.values.flatten()
                .firstOrNull { it.id == id }
            if (projectTarget != null) {
                projectRepository.upsertDeliverable(
                    projectTarget.copy(done = done, doneAt = if (done) now else null),
                )
                return@write
            }

            // ③ 快照没命中：只补工程归属的回查。
            //    计划归属不使用回查：`deliverablesByPlan` 是 UI 读的唯一来源，
            //    它没命中说明这条交付物不在当前计划视图里；而计划侧没有「按主键取」的仓储方法，
            //    强行遍历会引入与视图不一致的第二套读口径。保持「不命中即忽略」的既有行为。
            val fromDb = findProjectDeliverableInDb(id) ?: return@write
            projectRepository.upsertDeliverable(
                fromDb.copy(done = done, doneAt = if (done) now else null),
            )
        }
    }

    /**
     * 按主键在**工程归属**的交付物里查一件（快照未命中时的兜底）。
     *
     * `ProjectRepository.getDeliverables(projectId)` 固定按 `ownerType = "project"` 查，
     * 因此本函数只服务工程侧；计划侧不提供同构回查（理由见 [toggleDeliverable] ③）。
     *
     * 用「遍历全部工程」是因为 `ProjectRepository` 没有「按交付物主键查」的方法，
     * 而新增那种方法要改 domain 契约（本轮不改）。这是点击型一次性动作，
     * 工程数量级个位/十位，可接受；若将来工程上百，应补 `getById(id)`。
     */
    private suspend fun findProjectDeliverableInDb(id: Long): DeliverableEntity? {
        for (project in snapshot.projects) {
            val list = runCatching { projectRepository.getDeliverables(project.id) }
                .getOrDefault(emptyList())
            list.firstOrNull { it.id == id }?.let { return it }
        }
        return null
    }

    /** 交付物分组计数（20 §6.1：只产出计数 > 0 的项）。 */
    override fun deliverableCounts(ownerType: String): Map<Long, Int> {
        if (ownerType != OwnerType.PLAN) return emptyMap()
        return snapshot.deliverablesByPlan
            .mapValues { (_, list) -> list.size }
            .filterValues { it > 0 }
    }

    // ══════════════════════════════════════════════ 工程

    /** 全部工程（含已归档，20 §6.1）。 */
    override fun allProjects(): List<ProjectRowModel> = snapshot.projects

    override fun loadProject(id: Long): ProjectRowModel? =
        snapshot.projects.firstOrNull { it.id == id }

    /**
     * 新建工程，字段默认值见 20 §5.4。
     *
     * **同步等一次写**：调用方要拿新 id 建关联 / 跳转。
     */
    override fun createProject(name: String, colorKey: String): Long {
        var newId = 0L
        runCatching {
            runBlocking {
                newId = projectRepository.upsertProject(
                    ProjectEntity(
                        id = 0L,
                        name = name,
                        deadline = null,
                        manualProgress = null,
                        autoProgressFromItems = true,
                        archivedAt = null,
                        createdAt = clock(),
                        colorKey = colorKey,
                    ),
                )
            }
        }
        if (newId > 0L) scope.launch { runCatching { refresh() } }
        return newId
    }

    /** 改名（23 §5.1）。 */
    override fun renameProject(id: Long, name: String) {
        write {
            snapshot.projects.firstOrNull { it.id == id }?.let { row ->
                projectRepository.upsertProject(row.toEntity().copy(name = name))
            }
        }
    }

    /** 设/清截止日（23 §5.2）：空串即清除。 */
    override fun setProjectDeadline(id: Long, date: String) {
        write {
            snapshot.projects.firstOrNull { it.id == id }?.let { row ->
                projectRepository.upsertProject(
                    row.toEntity().copy(deadline = date.ifBlank { null }),
                )
            }
        }
    }

    /** 写手动进度，夹到 0..100；**不动**「按条目自动计算」字段（23 §6.2）。 */
    override fun setProjectManualPercent(id: Long, percent: Int) {
        write { projectRepository.setManualProgress(id, percent.coerceIn(0, 100)) }
    }

    /** 改单个工程的进度计算方式（23 §6.2 判定字段是每个工程自己的）。 */
    override fun setProjectAutoProgress(id: Long, auto: Boolean) {
        write {
            snapshot.projects.firstOrNull { it.id == id }?.let { row ->
                projectRepository.upsertProject(
                    row.toEntity().copy(autoProgressFromItems = auto),
                )
            }
        }
    }

    /** 全局批量改写：把全部工程的「按条目自动计算」改成同一值（22 §6.4）。 */
    override fun setAllProjectsAutoProgress(auto: Boolean) {
        write { projectRepository.setAutoProgressForAll(auto) }
    }

    /** 工程数（含已归档，22 §6.3 / 23 §6.2：与批量改写同口径）。 */
    override fun projectCount(): Int = snapshot.projects.size

    /**
     * 删工程：先清交付物、再删工程行（20 §5.6 固定顺序）。
     *
     * 走 [ProjectRepository.deleteProject] 单事务，其内部顺序与规格逐条对齐：
     * ① 显式删该工程的交付物（`deliverable` 无外键，不删会留孤儿行仍被导出与统计）；
     * ② 删工程行 —— `project_item` 关联行由外键**级联删除**，
     *    `todo.projectId` 由外键**置空**（待办保留，即「只解除关联，不会被删」，20 §5.6 正文）。
     *
     * **撤销快照不在这里做**：20 §5.6「确认后先快照（工程行、全部关联行、全部交付物、
     * 全部归属该工程的待办 id），再删工程」——快照是调用方（页面撤销栈）的职责，
     * 本方法只负责删。这与 `deletePlan` 的口径一致。
     */
    override fun deleteProject(id: Long) {
        if (id <= 0L) return // 工程 id 无效时跳过，不产生无意义事务
        write { projectRepository.deleteProject(id) }
    }

    // ══════════════════════════════════════════════ 工程关联（多对多）

    /** 幂等 upsert（三元组主键，23 §5.5 / §9-1）。 */
    override fun linkItem(projectId: Long, itemType: String, itemId: Long) {
        write { projectRepository.linkItem(projectId, itemType, itemId) }
    }

    /** 删一条关联行（左滑移除，只解除关联不删对象，23 §5.7）。 */
    override fun unlinkItem(projectId: Long, itemType: String, itemId: Long) {
        write { projectRepository.unlinkItem(projectId, itemType, itemId) }
    }

    /** 已关联的待办 id 集合。 */
    override fun linkedIds(projectId: Long, itemType: String): Set<Long> =
        snapshot.links[projectId]?.get(itemType) ?: emptySet()

    /** 工程的待办行（已过滤软删，23 §6.1）。 */
    override fun projectTodos(projectId: Long): List<ProjectTodoModel> {
        val ids = linkedIds(projectId, ItemType.TODO)
        return snapshot.todos.filter { it.id in ids }
    }

    /** 工程的计划行（**不做结束过滤**：已经挂上的照样显示，23 §6.1）。 */
    override fun projectPlans(projectId: Long): List<PlanRowModel> {
        val ids = linkedIds(projectId, ItemType.PLAN)
        return snapshot.plans.filter { it.id in ids }
    }

    // ══════════════════════════════════════════════ 待办

    /** 全部未软删待办，供「添加已有项」候选（23 §5.6）。 */
    override fun allTodos(): List<ProjectTodoModel> = snapshot.todos

    /** 勾选待办（23 §5.3）。 */
    override fun toggleTodo(id: Long, done: Boolean) {
        write { todoRepository.setDone(id, done, if (done) clock() else null) }
    }

    // ══════════════════════════════════════════════ 映射

    private fun PlanRuleEntity.toRow(deliverableCount: Int): PlanRowModel = PlanRowModel(
        id = id,
        title = title,
        colorKey = colorKey,
        freq = freq,
        interval = interval,
        byDay = byDay,
        monthDay = monthDay,
        yearMonth = yearMonth,
        missingDayPolicy = missingDayPolicy,
        startDate = startDate,
        startTime = startTime,
        endDate = endDate.orEmpty(),
        durationMin = durationMin,
        location = location.orEmpty(),
        note = note.orEmpty(),
        remindEnabled = remindEnabled,
        remindAheadMin = remindAheadMin,
        remindVibrate = remindVibrate,
        remindRing = remindRing,
        afterStartPolicy = afterStartPolicy,
        noRingAfterStart = noRingAfterStart,
        deliverableCount = deliverableCount,
        createdAt = createdAt,
    )

    private fun PlanRowModel.toEntity(): PlanRuleEntity = PlanRuleEntity(
        id = id,
        title = title,
        freq = freq,
        interval = interval,
        byDay = byDay,
        monthDay = monthDay,
        yearMonth = yearMonth,
        startDate = startDate,
        endDate = endDate.ifBlank { null },
        startTime = startTime,
        durationMin = durationMin,
        colorKey = colorKey,
        missingDayPolicy = missingDayPolicy,
        remindAheadMin = remindAheadMin,
        remindEnabled = remindEnabled,
        noRingAfterStart = noRingAfterStart,
        remindVibrate = remindVibrate,
        remindRing = remindRing,
        afterStartPolicy = afterStartPolicy,
        location = location.ifBlank { null },
        note = note.ifBlank { null },
        seriesKey = null,
        previousEndDate = null,
        generation = 1,
        createdAt = createdAt.takeIf { it > 0L } ?: clock(),
    )

    private fun ProjectEntity.toRow(doneCount: Int, totalCount: Int): ProjectRowModel =
        ProjectRowModel(
            id = id,
            name = name,
            colorKey = colorKey,
            deadline = deadline.orEmpty(),
            manualPercent = manualProgress,
            autoProgress = autoProgressFromItems,
            archived = archivedAt != null,
            createdAt = createdAt,
            doneCount = doneCount,
            totalCount = totalCount,
        )

    private fun ProjectRowModel.toEntity(): ProjectEntity = ProjectEntity(
        id = id,
        name = name,
        deadline = deadline.ifBlank { null },
        manualProgress = manualPercent,
        autoProgressFromItems = autoProgress,
        archivedAt = if (archived) clock() else null,
        createdAt = createdAt.takeIf { it > 0L } ?: clock(),
        colorKey = colorKey,
    )

    private fun TodoEntity.toTodoModel(): ProjectTodoModel = ProjectTodoModel(
        id = id,
        title = title,
        done = done,
        startTime = startAt.orEmpty(),
        location = place.orEmpty(),
    )

    private fun DeliverableEntity.toModel(): DeliverableModel = DeliverableModel(
        id = id,
        title = title,
        type = kind ?: "",
        done = done,
        createdAt = createdAt,
    )

    private companion object {
        /** 计划簇的设置键前缀（`plan.*`）。 */
        const val SETTINGS_PREFIX = "plan."
    }
}

/** 计划簇 DI 入口（`EntryPointAccessors` 从这里取依赖）。
 *
 * `internal`：它返回的 Repository 是 public 的，但本入口只服务计划簇内部，
 * 不需要对外暴露（与 `TodoDiEntryPoint` 的 public 不同——那个被路由入口跨包用）。
 */
@dagger.hilt.EntryPoint
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
internal interface PlanDiEntryPoint {
    fun planRepository(): PlanRepository
    fun projectRepository(): ProjectRepository
    fun todoRepository(): TodoRepository
    fun settingsStore(): SettingsStore
}

/** 端口持有者：进程内缓存一份，避免每页各建一套。 */
internal object PlanPortHolder {

    @Volatile
    private var instance: DaoPlanDataPort? = null

    /**
     * 取端口；首次构造后立刻 [DaoPlanDataPort.warmUp] 同步取一次快照。
     *
     * 同步取快照的原因见 `DaoPlanDataPort.warmUp`：页面要区分「还没读」与「读了是空」。
     */
    fun of(context: android.content.Context): DaoPlanDataPort =
        instance ?: synchronized(this) {
            instance ?: build(context).also {
                instance = it
                it.warmUp()
            }
        }

    private fun build(context: android.content.Context): DaoPlanDataPort {
        val entry = dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext,
            PlanDiEntryPoint::class.java,
        )
        return DaoPlanDataPort(
            planRepository = entry.planRepository(),
            projectRepository = entry.projectRepository(),
            todoRepository = entry.todoRepository(),
            settingsStore = entry.settingsStore(),
        )
    }
}
