package com.workspace.timetable.ui.screens.plan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.LocalDate

/**
 * ============================================================================
 * 【假数据位置 · 显式标注】D5 接线说明
 * ============================================================================
 *
 * 本文件是计划簇（20/21/22/23）唯一的**数据入口**。真实现应由 `eng-b-domain` 的
 * `PlanRepository` / `TodoRepository` / `SettingsRepository` 提供，但本任务开工时
 * 契约 `临时/契约/data-api.md` 与上述仓库均**尚未就位**（`data/` 下只有三份 Entity，
 * `domain/` 目录不存在）。
 *
 * 因此按任务书 D5 的许可：「契约未就位时用假数据跑通并在回报里显式标注假数据位置」，
 * 这里给出 [PlanDataPort] 接口 + [FakePlanData] 内存实现。
 *
 * **假数据只在本文件内，共一处**，四个页面只依赖 [PlanDataPort]。
 * 数据层就位后，替换 [PlanData] 的 delegate 即可，页面代码零改动：
 *
 * ```kotlin
 * // 接线时唯一要改的一行（本文件底部）
 * internal object PlanData : PlanDataPort by FakePlanData   // ← 换成 ... by RealPlanData(...)
 * ```
 *
 * **写入口径（与任务书「改设置一律 INSERT OR REPLACE + 紧跟 SELECT 核对，不许 UPDATE」对齐）**：
 * [PlanDataPort.putSetting] 的假实现同样走「整体替换 + 立刻回读核对」，回读不一致即抛
 * [IllegalStateException]。真实现里的 SettingsDao 必须用 `@Insert(onConflict = REPLACE)`，
 * 不得用 `@Update`。
 *
 * **不改别的模块**：本文件不写数据库、不碰 `data/`、不碰 `domain/`、不碰 `di/`。
 */

/** 工程关联的条目类型存值（23 §5.5 / 源码依据 `Entities.kt` 的三种常量）。 */
internal object ItemType {
    const val TODO = "todo"
    const val PLAN = "plan"
}

/** 交付物归属类型存值（21 §5.7.5 `ownerType = "plan"`；23 §6.1 `归属类型 = 工程`）。 */
internal object OwnerType {
    const val PLAN = "plan"
    const val PROJECT = "project"
}

/** 计划页与计划设置页用到的全部设置键（22 §6.1 逐字）。 */
internal object PlanKeys {
    const val DEFAULT_DURATION = "plan.defaultDuration"
    const val DEFAULT_REMIND_AHEAD = "plan.defaultRemindAhead"
    const val DEFAULT_REPEAT = "plan.defaultRepeat"
    const val SHOW_LOCATION = "plan.showLocation"
    const val DEFAULT_SORT = "plan.defaultSort"
    const val SHOW_PROGRESS = "plan.showProgress"
    const val AUTO_PROGRESS = "plan.autoProgress"

    /** 三个「无读取点、只进快照」的键，保留但本簇不消费（22 §6.1）。 */
    const val FALL_ON_SELECTED_DAY = "plan.fallOnSelectedDay"
    const val OVERLAP_SIDE_BY_SIDE = "plan.overlapSideBySide"
    const val ALL_DAY_TOP = "plan.allDayTop"

    /** 计划页上下分栏比例键（20 §2.2：按页面区分，与待办页不同键）。 */
    const val PLAN_SPLIT_RATIO = "plan.split.ratio"

    /** 默认模板快照键（22 §6.5）。本页无入口，恒不存在。 */
    const val DEFAULT_TEMPLATE = "defaultTemp.P-18"

    /** 出厂默认值（22 §6.1 / §6.2：种子表与代码兜底必须同值）。 */
    val FACTORY: Map<String, String> = mapOf(
        DEFAULT_DURATION to "60",
        DEFAULT_REMIND_AHEAD to "15",
        DEFAULT_REPEAT to "NONE",
        FALL_ON_SELECTED_DAY to "false",
        OVERLAP_SIDE_BY_SIDE to "true",
        ALL_DAY_TOP to "true",
        SHOW_LOCATION to "true",
        DEFAULT_SORT to "DEADLINE",
        SHOW_PROGRESS to "true",
        AUTO_PROGRESS to "true",
    )
}

/** 工程排序三档存值（22 §5.8.5）。 */
internal object ProjectSort {
    const val DEADLINE = "DEADLINE"
    const val PROGRESS = "PROGRESS"
    const val CREATED = "CREATED"
}

/**
 * 计划簇的数据端口。
 *
 * 方法名按文档的「本页动作」逐条对应（20 §6.3 / 21 §6.2 / 22 §6.4 / 23 §6.3），
 * 每个写方法都注明它对应哪条写入，便于接线时逐条替换。
 */
internal interface PlanDataPort {

    // ────────────────────────────────────────────── 设置表（22 §6.7 读写契约）

    /** 读一个键；不存在返回 null。 */
    fun getSetting(key: String): String?

    /**
     * 写一个键：**整体替换 + 立刻回读核对**。
     *
     * 与现值相同则直接返回、不写、不发事件（22 §5.2 第 3 步）。
     * @return 是否真的发生了写入
     */
    fun putSetting(key: String, value: String): Boolean

    /** 把 `plan.*` 前缀下的键写回出厂值（设置首页「恢复默认计划设置」复用，本簇只读不写）。 */
    fun resetPlanSettings()

    // ────────────────────────────────────────────── 计划规则

    /** 全部计划规则，按创建时间升序；**不做结束过滤**（20 §6.1）。 */
    fun allPlans(): List<PlanRowModel>

    /** 按 id 取一条；不存在返回 null。 */
    fun loadPlan(id: Long): PlanRowModel?

    /** 新建：`plan_rule` 插一行，返回自增 id（21 §5.7.5）。 */
    fun insertPlan(row: PlanRowModel): Long

    /** 整系列覆盖：主键非 0 时走更新（21 §5.7.5 编辑·整系列）。 */
    fun updatePlan(row: PlanRowModel)

    /** 硬删规则整行，连带例外实例（20 §5.3）。 */
    fun deletePlan(id: Long)

    /** 该规则在 `plan_instance` 的已有行数，供「全部实例」二次确认（21 §5.7.2 必须查库现数）。 */
    fun planInstanceCount(planId: Long): Int

    /** 删掉该规则的全部例外（21 §5.7.5 全部实例分支）。 */
    fun deletePlanInstances(planId: Long)

    /** 写一条例外（仅这一次）；同「规则 id + 发生日期」复用已有行（21 §6.3）。 */
    fun upsertPlanInstance(
        planId: Long,
        occurrenceDate: String,
        title: String,
        startTime: String,
        endTime: String,
    )

    /**
     * 拆分系列（此后全部，21 §5.7.5）：旧规则截止日收到拆分点前一天，
     * 新规则从拆分点开始、主键为 0 由库自增，拆分点之后的例外被截断。
     * @return 新规则 id
     */
    fun splitSeries(oldPlanId: Long, splitDate: String, template: PlanRowModel): Long

    /** 七色使用次数（随机色结算用，21 §5.7.4：只取一次库快照，不订阅）。 */
    fun planColorUsage(): Map<String, Int>

    // ────────────────────────────────────────────── 交付物

    /** 按归属取交付物，按创建时间升序（23 §6.1）。 */
    fun deliverablesOf(ownerType: String, ownerId: Long): List<DeliverableModel>

    /** 整组覆盖（21 §5.6 / §5.7.5：先清空该归属名下全部行再按界面顺序写入）。 */
    fun replaceDeliverables(ownerType: String, ownerId: Long, items: List<DeliverableModel>)

    /** 单条切换完成态（23 §5.4）。 */
    fun toggleDeliverable(id: Long, done: Boolean)

    /** 交付物分组计数（20 §6.1：只产出计数 > 0 的项）。 */
    fun deliverableCounts(ownerType: String): Map<Long, Int>

    // ────────────────────────────────────────────── 工程

    /** 全部工程（含已归档，20 §6.1）。 */
    fun allProjects(): List<ProjectRowModel>

    /** 按 id 取一个工程；不存在返回 null（23 §7）。 */
    fun loadProject(id: Long): ProjectRowModel?

    /** 新建工程，字段默认值见 20 §5.4；返回自增 id。 */
    fun createProject(name: String, colorKey: String): Long

    /** 改名（23 §5.1）。 */
    fun renameProject(id: Long, name: String)

    /** 设/清截止日（23 §5.2）：空串即清除。 */
    fun setProjectDeadline(id: Long, date: String)

    /** 写手动进度，夹到 0..100；**不动**「按条目自动计算」字段（23 §6.2）。 */
    fun setProjectManualPercent(id: Long, percent: Int)

    /** 改单个工程的进度计算方式（23 §6.2 判定字段是每个工程自己的）。 */
    fun setProjectAutoProgress(id: Long, auto: Boolean)

    /** 全局批量改写：把全部工程的「按条目自动计算」改成同一值，不动手动进度（22 §6.4）。 */
    fun setAllProjectsAutoProgress(auto: Boolean)

    /** 工程数（含已归档，22 §6.3 / 23 §6.2：与批量改写同口径）。 */
    fun projectCount(): Int

    /** 删工程：先清交付物、再删工程行（20 §5.6 固定顺序）。 */
    fun deleteProject(id: Long)

    // ────────────────────────────────────────────── 工程关联（多对多）

    /** 幂等 upsert（三元组主键，23 §5.5 / §9-1）。 */
    fun linkItem(projectId: Long, itemType: String, itemId: Long)

    /** 删一条关联行（左滑移除，只解除关联不删对象，23 §5.7）。 */
    fun unlinkItem(projectId: Long, itemType: String, itemId: Long)

    /** 已关联的待办 id 集合。 */
    fun linkedIds(projectId: Long, itemType: String): Set<Long>

    /** 工程的待办行（已过滤软删，23 §6.1）。 */
    fun projectTodos(projectId: Long): List<ProjectTodoModel>

    /** 工程的计划行（**不做结束过滤**：已经挂上的照样显示，23 §6.1）。 */
    fun projectPlans(projectId: Long): List<PlanRowModel>

    // ────────────────────────────────────────────── 待办

    /** 全部未软删待办，供「添加已有项」候选（23 §5.6）。 */
    fun allTodos(): List<ProjectTodoModel>

    /** 勾选待办（23 §5.3）。 */
    fun toggleTodo(id: Long, done: Boolean)

    // ────────────────────────────────────────────── 变更通知

    /** 数据版本号；任何写入都自增，页面以它为重组依据。 */
    val version: Int
}

/**
 * 内存假实现。**这是本任务唯一一处假数据**，接线时整体替换。
 *
 * 数据量刻意给足，使 20/21/22/23 四页的每条分支都能被看到：
 * 计划 5 条（含已结束、含交付物、含每周/每月/每年各一）、工程 3 个（含手动进度、含逾期）。
 */
internal object FakePlanData : PlanDataPort {

    private val settings = LinkedHashMap<String, String>(PlanKeys.FACTORY)

    /** 规则表。前三列之外全部按 21 §4.1 的默认值起手。 */
    private val plans = mutableListOf(
        PlanRowModel(
            id = 1L, title = "晨跑", colorKey = "teal", freq = PlanFmt.FREQ_DAILY,
            interval = 1, byDay = "", monthDay = null, yearMonth = null,
            missingDayPolicy = PlanFmt.POLICY_LAST_DAY,
            startDate = today().minusDays(20).toString(), startTime = "06:30",
            endDate = "", durationMin = 30, location = "操场", note = "",
            remindEnabled = true, remindAheadMin = 10, remindVibrate = true,
            remindRing = false, afterStartPolicy = PlanFmt.AFTER_SILENT,
            noRingAfterStart = false, deliverableCount = 0, createdAt = 1_000L,
        ),
        PlanRowModel(
            id = 2L, title = "周会", colorKey = "blue", freq = PlanFmt.FREQ_WEEKLY,
            interval = 1, byDay = "1,3", monthDay = null, yearMonth = null,
            missingDayPolicy = PlanFmt.POLICY_LAST_DAY,
            startDate = today().minusDays(60).toString(), startTime = "19:00",
            endDate = "", durationMin = 60, location = "三教 201", note = "带周报",
            remindEnabled = true, remindAheadMin = 15, remindVibrate = true,
            remindRing = true, afterStartPolicy = PlanFmt.AFTER_VIBRATE_ONLY,
            noRingAfterStart = false, deliverableCount = 2, createdAt = 2_000L,
        ),
        PlanRowModel(
            id = 3L, title = "房租", colorKey = "orange", freq = PlanFmt.FREQ_MONTHLY,
            interval = 1, byDay = "", monthDay = 15, yearMonth = null,
            missingDayPolicy = PlanFmt.POLICY_LAST_DAY,
            startDate = today().minusDays(90).toString(), startTime = "10:00",
            endDate = "", durationMin = 30, location = "", note = "",
            remindEnabled = false, remindAheadMin = -1, remindVibrate = true,
            remindRing = true, afterStartPolicy = PlanFmt.AFTER_VIBRATE_ONLY,
            noRingAfterStart = false, deliverableCount = 0, createdAt = 3_000L,
        ),
        PlanRowModel(
            id = 4L, title = "年度体检", colorKey = "purple", freq = PlanFmt.FREQ_YEARLY,
            interval = 1, byDay = "", monthDay = 2, yearMonth = 3,
            missingDayPolicy = PlanFmt.POLICY_LAST_DAY,
            startDate = today().minusDays(300).toString(), startTime = "09:00",
            endDate = "", durationMin = 120, location = "市一院", note = "",
            remindEnabled = true, remindAheadMin = 1440, remindVibrate = true,
            remindRing = true, afterStartPolicy = PlanFmt.AFTER_VIBRATE_ONLY,
            noRingAfterStart = false, deliverableCount = 1, createdAt = 4_000L,
        ),
        // 已结束系列：截止日是昨天，用来验 20 §3.6 的「已结束」分组
        PlanRowModel(
            id = 5L, title = "旧项目复盘", colorKey = "red", freq = PlanFmt.FREQ_WEEKLY,
            interval = 1, byDay = "5", monthDay = null, yearMonth = null,
            missingDayPolicy = PlanFmt.POLICY_LAST_DAY,
            startDate = today().minusDays(120).toString(), startTime = "16:00",
            endDate = today().minusDays(1).toString(), durationMin = 60, location = "",
            note = "", remindEnabled = false, remindAheadMin = -1, remindVibrate = true,
            remindRing = true, afterStartPolicy = PlanFmt.AFTER_VIBRATE_ONLY,
            noRingAfterStart = false, deliverableCount = 0, createdAt = 5_000L,
        ),
        // 不重复：用来验 20 §3.5 的「不重复」副行与 21 §3.4「子规则区整段不渲染」
        PlanRowModel(
            id = 6L, title = "答辩", colorKey = "green", freq = PlanFmt.FREQ_NONE,
            interval = 1, byDay = "", monthDay = null, yearMonth = null,
            missingDayPolicy = PlanFmt.POLICY_LAST_DAY,
            startDate = today().plusDays(10).toString(), startTime = "14:00",
            endDate = today().plusDays(10).toString(), durationMin = 90, location = "报告厅",
            note = "", remindEnabled = true, remindAheadMin = 60, remindVibrate = true,
            remindRing = true, afterStartPolicy = PlanFmt.AFTER_CONTINUE,
            noRingAfterStart = false, deliverableCount = 3, createdAt = 6_000L,
        ),
    )

    private val planInstances = mutableListOf<Triple<Long, String, String>>()

    private val deliverables = mutableListOf(
        DeliverableModel(1L, "周报文档", PlanFmt.DELIVERABLE_START, false, 10L).let { it to 2L },
        DeliverableModel(2L, "会议纪要", PlanFmt.DELIVERABLE_END, true, 11L).let { it to 2L },
        DeliverableModel(3L, "体检报告", PlanFmt.DELIVERABLE_END, false, 12L).let { it to 4L },
        DeliverableModel(4L, "PPT 定稿", PlanFmt.DELIVERABLE_START, true, 13L).let { it to 6L },
        DeliverableModel(5L, "演讲稿", PlanFmt.DELIVERABLE_START, false, 14L).let { it to 6L },
        DeliverableModel(6L, "答辩海报", PlanFmt.DELIVERABLE_END, false, 15L).let { it to 6L },
        DeliverableModel(7L, "合同签署", PlanFmt.DELIVERABLE_END, false, 16L).let { it to 1L },
    )

    private val todos = mutableListOf(
        ProjectTodoModel(1L, "整理需求清单", false, "09:00", "线上"),
        ProjectTodoModel(2L, "写周报", false, "", ""),
        ProjectTodoModel(3L, "买打印纸", true, "", "文具店"),
        ProjectTodoModel(4L, "预约体检", false, "08:30", ""),
        ProjectTodoModel(5L, "复盘会议", true, "16:00", "会议室"),
    )

    private val projects = mutableListOf(
        ProjectRowModel(
            id = 1L, name = "毕业设计", colorKey = "blue", deadline = today().plusDays(30).toString(),
            manualPercent = null, autoProgress = true, archived = false, createdAt = 1_000L,
            doneCount = 1, totalCount = 3,
        ),
        ProjectRowModel(
            id = 2L, name = "课程改革", colorKey = "purple", deadline = today().minusDays(5).toString(),
            manualPercent = null, autoProgress = true, archived = false, createdAt = 2_000L,
            doneCount = 0, totalCount = 2,
        ),
        ProjectRowModel(
            id = 3L, name = "个人博客", colorKey = "teal", deadline = "",
            manualPercent = 40, autoProgress = false, archived = false, createdAt = 3_000L,
            doneCount = 0, totalCount = 0,
        ),
    )

    /** 关联表：projectId → (type → ids)。 */
    private val links = mutableMapOf<Long, MutableMap<String, MutableSet<Long>>>(
        1L to mutableMapOf(
            ItemType.TODO to mutableSetOf(1L, 2L),
            ItemType.PLAN to mutableSetOf(2L, 6L),
        ),
        2L to mutableMapOf(
            ItemType.TODO to mutableSetOf(4L),
            ItemType.PLAN to mutableSetOf(3L),
        ),
    )

    private var nextId = 100L

    override var version: Int by mutableStateOf(0)
        private set

    private fun bump() {
        version += 1
        recomputeProjectCounters()
    }

    /** 分子分母按当前关联关系**现算**，不缓存（23 §9-4）。 */
    private fun recomputeProjectCounters() {
        for (i in projects.indices) {
            val p = projects[i]
            val linked = links[p.id]
            val todoIds = linked?.get(ItemType.TODO)?.toSet() ?: emptySet()
            val planIds = linked?.get(ItemType.PLAN)?.toSet() ?: emptySet()
            val liveTodos = todos.filter { it.id in todoIds }
            val done = liveTodos.count { it.done }
            val total = liveTodos.size + planIds.size
            projects[i] = p.copy(doneCount = done, totalCount = total)
        }
    }

    init {
        recomputeProjectCounters()
    }

    // ────────────────────────────────────────────── 设置

    override fun getSetting(key: String): String? = settings[key]

    override fun putSetting(key: String, value: String): Boolean {
        // 22 §5.2 第 3 步：先比较旧值，相同则不写不发事件。
        if (settings[key] == value) return false
        // INSERT OR REPLACE 语义（不是 UPDATE）：整行替换，键不存在也能写进去。
        settings[key] = value
        // 紧跟 SELECT 核对：回读不一致即暴露，不静默带病运行。
        check(settings[key] == value) { "设置写入核对失败：$key 期望 $value 实际 ${settings[key]}" }
        bump()
        return true
    }

    override fun resetPlanSettings() {
        for ((k, v) in PlanKeys.FACTORY) {
            if (k.startsWith("plan.")) settings[k] = v
        }
        bump()
    }

    // ────────────────────────────────────────────── 计划

    override fun allPlans(): List<PlanRowModel> = plans.sortedBy { it.createdAt }

    override fun loadPlan(id: Long): PlanRowModel? = plans.firstOrNull { it.id == id }

    override fun insertPlan(row: PlanRowModel): Long {
        val id = nextId++
        plans += row.copy(id = id)
        bump()
        return id
    }

    override fun updatePlan(row: PlanRowModel) {
        val idx = plans.indexOfFirst { it.id == row.id }
        if (idx >= 0) plans[idx] = row else plans += row
        bump()
    }

    override fun deletePlan(id: Long) {
        plans.removeAll { it.id == id }
        planInstances.removeAll { it.first == id }
        deliverables.removeAll { it.second == id }
        for (m in links.values) {
            m[ItemType.PLAN]?.remove(id)
        }
        bump()
    }

    override fun planInstanceCount(planId: Long): Int = planInstances.count { it.first == planId }

    override fun deletePlanInstances(planId: Long) {
        planInstances.removeAll { it.first == planId }
        bump()
    }

    override fun upsertPlanInstance(
        planId: Long,
        occurrenceDate: String,
        title: String,
        startTime: String,
        endTime: String,
    ) {
        // 同「规则 id + 发生日期」复用已有行（21 §6.3 唯一索引约束）。
        val idx = planInstances.indexOfFirst { it.first == planId && it.second == occurrenceDate }
        val entry = Triple(planId, occurrenceDate, "$title|$startTime|$endTime")
        if (idx >= 0) planInstances[idx] = entry else planInstances += entry
        bump()
    }

    override fun splitSeries(oldPlanId: Long, splitDate: String, template: PlanRowModel): Long {
        val old = plans.firstOrNull { it.id == oldPlanId } ?: return insertPlan(template)
        val split = PlanFmt.parseDate(splitDate)
        // 旧规则截止到拆分点前一天；同一个日期不得同时属于两段（21 §5.7.5）。
        val newEnd = split?.minusDays(1)?.toString() ?: old.endDate
        updatePlan(old.copy(endDate = newEnd))
        planInstances.removeAll { it.first == oldPlanId && (PlanFmt.parseDate(it.second)?.let { d -> split != null && !d.isBefore(split) } == true) }
        return insertPlan(template.copy(id = 0L, startDate = splitDate, endDate = old.endDate))
    }

    override fun planColorUsage(): Map<String, Int> {
        val usage = mutableMapOf<String, Int>()
        for (key in com.workspace.timetable.ui.tokens.Course.contentKeys) usage[key] = 0
        for (p in plans) {
            val k = com.workspace.timetable.ui.tokens.Course.renderKey(p.colorKey)
            usage[k] = (usage[k] ?: 0) + 1
        }
        return usage
    }

    // ────────────────────────────────────────────── 交付物

    override fun deliverablesOf(ownerType: String, ownerId: Long): List<DeliverableModel> =
        if (ownerType == OwnerType.PLAN) {
            deliverables.filter { it.second == ownerId }.map { it.first }.sortedBy { it.createdAt }
        } else {
            deliverables.filter { it.second == PROJECT_OWNER_MARK && it.first.id == ownerId }
                .map { it.first }
        }

    override fun replaceDeliverables(ownerType: String, ownerId: Long, items: List<DeliverableModel>) {
        if (ownerId <= 0L) return // 规则 id 无效时跳过写入，不产生孤儿行（21 §7）
        if (ownerType == OwnerType.PLAN) {
            deliverables.removeAll { it.second == ownerId }
            deliverables += items.mapIndexed { i, d -> d.copy(id = nextId++) to ownerId }
        }
        bump()
    }

    override fun toggleDeliverable(id: Long, done: Boolean) {
        val idx = deliverables.indexOfFirst { it.first.id == id }
        if (idx >= 0) deliverables[idx] = deliverables[idx].first.copy(done = done) to deliverables[idx].second
        bump()
    }

    override fun deliverableCounts(ownerType: String): Map<Long, Int> {
        if (ownerType != OwnerType.PLAN) return emptyMap()
        return deliverables.groupingBy { it.second }.eachCount().filterValues { it > 0 }
    }

    // ────────────────────────────────────────────── 工程

    override fun allProjects(): List<ProjectRowModel> = projects.toList()

    override fun loadProject(id: Long): ProjectRowModel? = projects.firstOrNull { it.id == id }

    override fun createProject(name: String, colorKey: String): Long {
        val id = nextId++
        projects += ProjectRowModel(
            id = id, name = name, colorKey = colorKey, deadline = "",
            manualPercent = null, autoProgress = true, archived = false,
            createdAt = System.currentTimeMillis(), doneCount = 0, totalCount = 0,
        )
        bump()
        return id
    }

    override fun renameProject(id: Long, name: String) {
        val idx = projects.indexOfFirst { it.id == id }
        if (idx >= 0) projects[idx] = projects[idx].copy(name = name)
        bump()
    }

    override fun setProjectDeadline(id: Long, date: String) {
        val idx = projects.indexOfFirst { it.id == id }
        if (idx >= 0) projects[idx] = projects[idx].copy(deadline = date)
        bump()
    }

    override fun setProjectManualPercent(id: Long, percent: Int) {
        val idx = projects.indexOfFirst { it.id == id }
        // 只改手动进度字段，不动「按条目自动计算」（23 §6.2）。
        if (idx >= 0) projects[idx] = projects[idx].copy(manualPercent = percent.coerceIn(0, 100))
        bump()
    }

    override fun setProjectAutoProgress(id: Long, auto: Boolean) {
        val idx = projects.indexOfFirst { it.id == id }
        if (idx >= 0) projects[idx] = projects[idx].copy(autoProgress = auto)
        bump()
    }

    override fun setAllProjectsAutoProgress(auto: Boolean) {
        for (i in projects.indices) projects[i] = projects[i].copy(autoProgress = auto)
        bump()
    }

    override fun projectCount(): Int = projects.size

    override fun deleteProject(id: Long) {
        // 固定顺序：先清交付物、再删工程行（20 §5.6）。
        deliverables.removeAll { it.second == PROJECT_OWNER_MARK && it.first.id == id }
        projects.removeAll { it.id == id }
        links.remove(id)
        bump()
    }

    // ────────────────────────────────────────────── 关联

    private fun bucket(projectId: Long): MutableMap<String, MutableSet<Long>> =
        links.getOrPut(projectId) { mutableMapOf() }

    override fun linkItem(projectId: Long, itemType: String, itemId: Long) {
        bucket(projectId).getOrPut(itemType) { mutableSetOf() }.add(itemId)
        bump()
    }

    override fun unlinkItem(projectId: Long, itemType: String, itemId: Long) {
        bucket(projectId)[itemType]?.remove(itemId)
        bump()
    }

    override fun linkedIds(projectId: Long, itemType: String): Set<Long> =
        links[projectId]?.get(itemType)?.toSet() ?: emptySet()

    override fun projectTodos(projectId: Long): List<ProjectTodoModel> {
        val ids = linkedIds(projectId, ItemType.TODO)
        // 未完成在前、已完成在后（23 §5.3 渲染顺序）。
        return todos.filter { it.id in ids }.sortedBy { if (it.done) 1 else 0 }
    }

    override fun projectPlans(projectId: Long): List<PlanRowModel> {
        val ids = linkedIds(projectId, ItemType.PLAN)
        // 不做结束过滤：已经挂上的照样显示（23 §6.1）。
        return plans.filter { it.id in ids }.sortedBy { it.createdAt }
    }

    // ────────────────────────────────────────────── 待办

    override fun allTodos(): List<ProjectTodoModel> = todos.toList()

    override fun toggleTodo(id: Long, done: Boolean) {
        val idx = todos.indexOfFirst { it.id == id }
        if (idx >= 0) todos[idx] = todos[idx].copy(done = done)
        bump()
    }

    /** 当前日期。抽成函数便于将来注入时钟。 */
    private fun today(): LocalDate = LocalDate.now()
}

/** 工程交付物在假实现里的归属标记（真实现按 `ownerType = "project" + ownerId` 查）。 */
private const val PROJECT_OWNER_MARK = -1L

/**
 * 页面唯一入口。四个页面只引用它，接线时只改这一行的 delegate。
 */
internal object PlanData : PlanDataPort by FakePlanData {
    /** 便于回报里核对「数据来自假数据」。 */
    const val IS_FAKE = true
}
