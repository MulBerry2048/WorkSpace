package com.workspace.timetable.ui.screens.plan

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.nav.PlanEditRoute
import com.workspace.timetable.ui.nav.TodoEditRoute
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.launch
import java.time.LocalDate
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon

/**
 * 长期工程页 / 工程详情页（`文档/23_工程详情.md`，`ProjectListRoute`）。
 *
 * ============================================================================
 * 路由参数核对（23 §1 / 02 §3 第 12a–12b 行 / 00 §8）
 * ============================================================================
 * | 参数 | 是否消费 | 依据 |
 * |---|---|---|
 * | `projectId` | **消费**：0 = 无可看工程进空态；> 0 按 id 读快照 | 23 §1 / §7 |
 * | `mode` | **不消费**：声明保留，**恒按详情态渲染** | 00 §8 / 23 §1 |
 *
 * **不新建列表形态**（00 §8 硬指令）：本应用没有独立的工程列表页，
 * 工程集合由计划页下区承担，入口只从计划页的工程卡进来。
 * 因此本函数**不接收** `mode`，也不存在列表分支——收下 `mode` 就等于给它造消费点。
 *
 * ============================================================================
 * 三条贯穿全页的规定（23 §1.1）
 * ============================================================================
 * 1. 进度口径必须与计划页下区工程卡**完全一致**：分母 = 待办数 + 计划数，交付物两边都不进
 * 2. 移除是**解除关联**，绝不删除对象本身，确认文案必须明说
 * 3. 计划条目在工程里是「系列」不是「某一次」，不给勾选框（23 §9-9）
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ProjectDetailScreen(
    projectId: Long = 0L,
    onBack: () -> Unit = {},
    onNavigate: (Any) -> Unit = {},
    /**
     * 「别处改了数据」的信号流（缺陷 D41 场景③，与 `PlanScreen.externalChange` 同构）。
     *
     * 本页的读取全部键控在 `PlanData.version` 上，而「在待办页勾掉一条挂在工程下的
     * 待办」走的是 `todo` 表、**不动** `PlanData.version`，因此停留在本页时进度不更新。
     * 信号一到就 `reloadFromSource()` 重读快照（它内部 `version++` 会重跑下面的读取）。
     *
     * null（预览/单测）退化为原行为。
     */
    externalChange: kotlinx.coroutines.flow.Flow<Unit>? = null,
) {
    // ── 绑真库（一次性；重复组合只比对实例）──────────────────────────────
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    remember(appContext) { PlanData.bindFrom(appContext) }

    // ── 页面状态（23 §4.1）─────────────────────────────────────────────
    var loading by remember { mutableStateOf(true) }
    var project by remember { mutableStateOf<ProjectRowModel?>(null) }
    var todos by remember { mutableStateOf<List<ProjectTodoModel>>(emptyList()) }
    var plans by remember { mutableStateOf<List<PlanRowModel>>(emptyList()) }
    var deliverables by remember { mutableStateOf<List<DeliverableModel>>(emptyList()) }

    var todoCollapsed by remember { mutableStateOf(false) }
    var planCollapsed by remember { mutableStateOf(false) }
    var deliverableCollapsed by remember { mutableStateOf(false) }

    var renaming by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf("") }

    var plusSheetOpen by remember { mutableStateOf(false) }
    var addSheetOpen by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf<PickerTarget?>(null) }

    var todoCandidates by remember { mutableStateOf<List<CandidateModel>>(emptyList()) }
    var planCandidates by remember { mutableStateOf<List<CandidateModel>>(emptyList()) }
    var selectedTodos by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var selectedPlans by remember { mutableStateOf<Set<Long>>(emptySet()) }

    var toast by remember { mutableStateOf<String?>(null) }
    var undoRemove by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var removeTarget by remember { mutableStateOf<Pair<String, Long>?>(null) }

    // ── D40 接线：点进度 → 定位到第一个未完成待办 → 滚过去 → 闪一下 ──
    //
    // 原项目 `ProjectDetailScreen.kt:114-115 / 177-180 / 203-215`：
    //   · 触发点是 `HeaderCard` 的 `onProgressClick`（点**进度条**）；
    //   · 目标是 `firstUndoneId` = `orderedTodos.firstOrNull { !it.done }?.id`
    //     —— 注意是「第一个**未完成**」，不是「第一个」：进度条的语义是
    //     「还有哪些没做完」，已完成的行不该是落点；
    //   · 动作是 `highlightTick += 1` + `firstUndoneRequester.bringIntoView()`。
    //
    // 为什么「点进度条」跳待办是有意义的：进度条是这个工程「完成到哪」的唯一
    // 概览，用户看着 40% 会想知道「那还差哪几件」——点一下直接带到下一个该做的。
    val firstUndoneRequester = remember { BringIntoViewRequester() }
    var highlightTick by remember { mutableStateOf(0) }
    val jumpScope = rememberCoroutineScope()

    val version = PlanData.version
    val today = remember(version) { LocalDate.now() }

    /**
     * 外部数据变更订阅（缺陷 D41 场景③）。
     *
     * 本页「计划页 → 本页 → 返回」这条路径上计划页组合不销毁，所以那边的
     * 进页重读救不了；反之停留在**本页**时，别处勾待办也不会让 `version` 动。
     * 两端由同一条 `externalChange` 信号兜住：一到就重读快照。
     */
    LaunchedEffect(externalChange) {
        val flow = externalChange ?: return@LaunchedEffect
        flow.collect {
            // 不跳过首次发射，理由同 `PlanScreen`（4 路 combine 各自首射都会触发）。
            PlanData.reloadFromSource()
        }
    }

    // ── 折叠态必须在读工程数据**之前**恢复（23 §9-13）────────────────────
    LaunchedEffect(projectId) {
        if (projectId > 0L) {
            todoCollapsed = PlanData.getSetting(projectCollapseKey(projectId, ProjectSection.TODO)) == "true"
            planCollapsed = PlanData.getSetting(projectCollapseKey(projectId, ProjectSection.PLAN)) == "true"
            deliverableCollapsed = PlanData.getSetting(
                projectCollapseKey(projectId, ProjectSection.DELIVERABLE),
            ) == "true"
        }
    }

    // ── 读快照（一次读全，不持续订阅，23 §6.1）──────────────────────────
    LaunchedEffect(projectId, version) {
        if (projectId <= 0L) {
            // id ≤ 0：直接结束加载，保持空工程态（23 §7）
            loading = false
            project = null
            return@LaunchedEffect
        }
        try {
            val row = PlanData.loadProject(projectId)
            project = row
            if (row != null) {
                todos = PlanData.projectTodos(projectId)
                plans = PlanData.projectPlans(projectId)
                deliverables = PlanData.deliverablesOf(OwnerType.PROJECT, projectId)
            }
            loading = false
        } catch (e: Exception) {
            loading = false
            toast = "工程读取失败"
        }
    }

    // 工程查不到：提示「这个工程已被删除」并退回，**只报一次**（23 §9-16）
    var missingReported by remember { mutableStateOf(false) }
    LaunchedEffect(loading, project) {
        if (!loading && project == null && !missingReported) {
            missingReported = true
            toast = "这个工程已被删除"
            onBack()
        }
    }

    // 提示条 5s 自动消失，到点连撤销凭据一起清（23 §9-26）
    LaunchedEffect(toast) {
        if (toast != null) {
            kotlinx.coroutines.delay(5_000)
            toast = null
            undoRemove = null
        }
    }

    BackHandler(enabled = renaming) { renaming = false }

    // ── 派生（23 §4.2）─────────────────────────────────────────────────
    val isManual = project?.isManual == true
    val isComplete = project?.isComplete == true
    val ratio: Float? = if (project == null) {
        null
    } else if (isManual) {
        (project!!.manualPercent ?: 0).coerceIn(0, 100) / 100f
    } else {
        val total = project!!.totalCount
        if (total <= 0) null else project!!.doneCount.toFloat() / total.toFloat()
    }
    val isEmptyProject = todos.isEmpty() && plans.isEmpty() && deliverables.isEmpty()

    /** 是否存在可撤销对象时才显示「撤销」（23 §9-26）。 */
    fun showToast(text: String, undo: Pair<String, Long>? = null) {
        toast = text
        undoRemove = undo
    }

    /**
     * 打开「添加已有项」（23 §5.6）：候选 = 未软删待办 + **未结束**的计划系列，
     * 并过滤掉已关联的 id。读候选抛异常时提示且弹层不打开（23 §7）。
     *
     * 定义在调用点之前：Kotlin 局部函数必须先声明后使用。
     */
    fun openAddSheet() {
        try {
            val linkedTodos = PlanData.linkedIds(projectId, ItemType.TODO)
            val linkedPlans = PlanData.linkedIds(projectId, ItemType.PLAN)
            todoCandidates = PlanData.allTodos()
                .filter { it.id !in linkedTodos }
                .map { CandidateModel(it.id, it.title) }
            planCandidates = PlanData.allPlans()
                .filter { !it.isEnded(today) && it.id !in linkedPlans }
                .map { CandidateModel(it.id, it.title) }
            selectedTodos = emptySet()
            selectedPlans = emptySet()
            addSheetOpen = true
        } catch (e: Exception) {
            showToast("读取失败")
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage)
            .statusBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            // ── 顶栏（23 §3.1）：‹ + 工程名（可点改名）+ ＋ ────────────────
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(TopbarHeight)
                    .background(Tokens.Color.bgSurface)
                    .padding(horizontal = Tokens.Dim.space1),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlanRoundIcon(
                    glyph = Glyph.Back,
                    onClick = {
                        if (renaming) renaming = false else onBack()
                    },
                )
                Spacer(Modifier.width(Tokens.Dim.space1))
                if (renaming) {
                    // 改名态：输入框占满中间，右侧「完成」（23 §3.1）
                    Box(Modifier.weight(1f)) {
                        PlanTextField(
                            value = renameDraft,
                            placeholder = "工程名",
                            onValueChange = { renameDraft = it.take(ProjectNameMax) },
                            maxLength = ProjectNameMax,
                        )
                    }
                    Box(
                        Modifier
                            .heightIn(min = Tokens.Dim.touchMin)
                            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                            .clickable {
                                val next = renameDraft.trim()
                                when {
                                    // 去空格后为空：不写库、保持原名（23 §5.1 4a）
                                    next.isEmpty() -> {
                                        renaming = false
                                        showToast("名称不能为空")
                                    }
                                    project == null -> renaming = false
                                    else -> {
                                        try {
                                            PlanData.renameProject(projectId, next)
                                            renaming = false
                                        } catch (e: Exception) {
                                            renaming = false
                                            showToast("重命名失败，请重试")
                                        }
                                    }
                                }
                            }
                            .padding(horizontal = Tokens.Dim.space3),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "完成", style = Tokens.Type.bodyMedium, color = Tokens.Color.primary)
                    }
                } else {
                    Text(
                        text = project?.name ?: "",
                        style = Tokens.Type.title,
                        color = Tokens.Color.textPrimary,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = project != null) {
                                renameDraft = project?.name ?: ""
                                renaming = true
                            },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // 改名态禁用 ＋（23 §3.1）
                    PlanRoundIcon(glyph = Glyph.Plus, enabled = true, onClick = { plusSheetOpen = true })
                }
            }
            PlanFullDivider()

            // ── 内容 ──────────────────────────────────────────────────────
            if (loading) {
                // 加载态必须先于空态（23 §9-15）：4 条骨架
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(Tokens.Dim.space5),
                    verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space2),
                ) {
                    repeat(4) { index ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(if (index == 0) SkeletonFirst else SkeletonRest)
                                .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
                                .background(Tokens.Color.skeleton),
                        )
                    }
                }
            } else if (project == null) {
                PlanEmptyState(
                    icon = Glyph.List,
                    title = "这个工程还不存在",
                    description = "返回计划日程页点一个工程卡进来",
                )
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Tokens.Dim.space5),
                    verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space6),
                ) {
                    // 头部卡（23 §3.2）
                    ProjectHeaderCard(
                        project = project!!,
                        today = today,
                        isManual = isManual,
                        isComplete = isComplete,
                        ratio = ratio,
                        onDeadlineClick = { pickerOpen = PickerTarget.DEADLINE },
                        // D40：点进度条 → 定位到第一个未完成待办并闪一下。
                        // 没有未完成待办时什么都不做（已完成工程的进度条点了也不该跳）。
                        onProgressClick = {
                            val firstUndoneId = todos.firstOrNull { !it.done }?.id
                            if (firstUndoneId != null) {
                                highlightTick += 1
                                jumpScope.launch { firstUndoneRequester.bringIntoView() }
                            }
                        },
                        onManualPercent = { value ->
                            try {
                                PlanData.setProjectManualPercent(projectId, value)
                            } catch (e: Exception) {
                                showToast("保存失败，请重试")
                            }
                        },
                    )

                    // 空工程卡（23 §3.6，仅三处都空时出现）
                    if (isEmptyProject) {
                        ProjectEmptyCard(
                            onCreateTodo = {
                                onNavigate(TodoEditRoute(mode = "create", ownerProjectId = projectId))
                            },
                            onAddExisting = { openAddSheet() },
                        )
                    }

                    // 三分区（23 §3.4）
                    ProjectSectionBlock(
                        section = ProjectSection.TODO,
                        count = todos.size,
                        collapsed = todoCollapsed,
                        onToggle = {
                            todoCollapsed = !todoCollapsed
                            PlanData.putSetting(
                                projectCollapseKey(projectId, ProjectSection.TODO),
                                todoCollapsed.toString(),
                            )
                        },
                    ) {
                        if (todos.isEmpty()) {
                            PlanCaption(ProjectSection.TODO.emptyText)
                        } else {
                            todos.forEach { item ->
                                // 只有「第一个未完成」那条挂 requester 并接收 tick，
                                // 其余行始终保持 0/不挂（原项目 :214-215 同构）
                                val isJumpTarget = !item.done &&
                                    item.id == todos.firstOrNull { !it.done }?.id
                                TodoRow(
                                    item = item,
                                    onToggle = {
                                        try {
                                            PlanData.toggleTodo(item.id, !item.done)
                                        } catch (e: Exception) {
                                            showToast("保存失败，已恢复")
                                        }
                                    },
                                    onRemove = { removeTarget = ItemType.TODO to item.id },
                                    highlightTick = if (isJumpTarget) highlightTick else 0,
                                    requesterView = if (isJumpTarget) firstUndoneRequester else null,
                                )
                            }
                        }
                    }

                    ProjectSectionBlock(
                        section = ProjectSection.PLAN,
                        count = plans.size,
                        collapsed = planCollapsed,
                        onToggle = {
                            planCollapsed = !planCollapsed
                            PlanData.putSetting(
                                projectCollapseKey(projectId, ProjectSection.PLAN),
                                planCollapsed.toString(),
                            )
                        },
                        onPlus = { onNavigate(PlanEditRoute(mode = "create", ownerProjectId = projectId)) },
                    ) {
                        if (plans.isEmpty()) {
                            PlanCaption(ProjectSection.PLAN.emptyText)
                        } else {
                            plans.forEach { row ->
                                ProjectPlanRow(
                                    row = row,
                                    // 点计划行带 planId 进编辑，不改工程归属（23 §5.5）
                                    onClick = {
                                        onNavigate(PlanEditRoute(planId = row.id, mode = "edit"))
                                    },
                                    onRemove = { removeTarget = ItemType.PLAN to row.id },
                                )
                            }
                        }
                    }

                    ProjectSectionBlock(
                        section = ProjectSection.DELIVERABLE,
                        count = deliverables.size,
                        collapsed = deliverableCollapsed,
                        onToggle = {
                            deliverableCollapsed = !deliverableCollapsed
                            PlanData.putSetting(
                                projectCollapseKey(projectId, ProjectSection.DELIVERABLE),
                                deliverableCollapsed.toString(),
                            )
                        },
                    ) {
                        // 交付物不计入进度：这行提示必须留着（23 §9-10）
                        PlanCaption("交付物不计入进度")
                        if (deliverables.isEmpty()) {
                            PlanCaption(ProjectSection.DELIVERABLE.emptyText)
                        } else {
                            val startItems = deliverables.filter { it.isStart }
                            val endItems = deliverables.filterNot { it.isStart }
                            if (startItems.isNotEmpty()) {
                                DeliverableSubGroup(
                                    title = "开始交付物",
                                    items = startItems,
                                    onToggle = { id, done ->
                                        try {
                                            PlanData.toggleDeliverable(id, done)
                                        } catch (e: Exception) {
                                            showToast("保存失败，已恢复")
                                        }
                                    },
                                )
                            }
                            if (endItems.isNotEmpty()) {
                                DeliverableSubGroup(
                                    title = "结束交付物",
                                    items = endItems,
                                    onToggle = { id, done ->
                                        try {
                                            PlanData.toggleDeliverable(id, done)
                                        } catch (e: Exception) {
                                            showToast("保存失败，已恢复")
                                        }
                                    },
                                )
                            }
                        }
                    }

                    // 末尾留白（23 §2.2）
                    Spacer(Modifier.height(Tokens.Dim.space8))
                }
            }
        }

        // ── 弹层 ──────────────────────────────────────────────────────────
        if (plusSheetOpen) {
            PlanSheet(onDismiss = { plusSheetOpen = false }) {
                Column {
                    Text(
                        text = "添加",
                        style = Tokens.Type.title,
                        color = Tokens.Color.textPrimary,
                        modifier = Modifier.padding(bottom = Tokens.Dim.space3),
                    )
                    PlanSheetRow(
                        text = "新建待办",
                        enabled = true,
                        onClick = {
                            plusSheetOpen = false
                            onNavigate(TodoEditRoute(mode = "create", ownerProjectId = projectId))
                        },
                    )
                    PlanSheetRow(
                        text = "新建计划",
                        enabled = true,
                        onClick = {
                            plusSheetOpen = false
                            onNavigate(PlanEditRoute(mode = "create", ownerProjectId = projectId))
                        },
                    )
                    PlanSheetRow(
                        text = "添加已有项",
                        enabled = true,
                        onClick = {
                            plusSheetOpen = false
                            openAddSheet()
                        },
                    )
                }
            }
        }

        if (addSheetOpen) {
            AddExistingSheet(
                todoCandidates = todoCandidates,
                planCandidates = planCandidates,
                selectedTodos = selectedTodos,
                selectedPlans = selectedPlans,
                onToggleTodo = { id ->
                    selectedTodos = if (id in selectedTodos) selectedTodos - id else selectedTodos + id
                },
                onTogglePlan = { id ->
                    selectedPlans = if (id in selectedPlans) selectedPlans - id else selectedPlans + id
                },
                onCancel = {
                    addSheetOpen = false
                    selectedTodos = emptySet()
                    selectedPlans = emptySet()
                },
                onConfirm = {
                    try {
                        selectedTodos.forEach { PlanData.linkItem(projectId, ItemType.TODO, it) }
                        selectedPlans.forEach { PlanData.linkItem(projectId, ItemType.PLAN, it) }
                        val n = selectedTodos.size + selectedPlans.size
                        addSheetOpen = false
                        selectedTodos = emptySet()
                        selectedPlans = emptySet()
                        showToast("已添加 $n 项")
                    } catch (e: Exception) {
                        // 失败时弹层不关、已勾选不清空（23 §7）
                        showToast("添加失败，请重试")
                    }
                },
            )
        }

        pickerOpen?.let { target ->
            when (target) {
                PickerTarget.DEADLINE -> PlanDatePickerDialog(
                    title = "截止日",
                    initial = PlanFmt.parseDate(project?.deadline ?: "") ?: today,
                    onDismiss = { pickerOpen = null },
                    onPick = { date ->
                        try {
                            PlanData.setProjectDeadline(projectId, PlanFmt.formatDate(date))
                        } catch (e: Exception) {
                            showToast("保存失败，请重试")
                        }
                        pickerOpen = null
                    },
                )
            }
        }

        removeTarget?.let { (type, id) ->
            val name = when (type) {
                ItemType.TODO -> todos.firstOrNull { it.id == id }?.title
                else -> plans.firstOrNull { it.id == id }?.title
            } ?: ""
            PlanConfirmDialog(
                title = "从工程移除「$name」？",
                // 正文必须明说是解除关联、对象仍在（23 §9-11）
                body = if (type == ItemType.TODO) {
                    "只会解除它和这个工程的关联，这条待办仍然保留在待办页，不会被删除。"
                } else {
                    "只会解除它和这个工程的关联，这条重复计划仍然保留在计划日程页，不会被删除。"
                },
                confirmText = "移除",
                danger = true,
                onCancel = { removeTarget = null },
                onConfirm = {
                    removeTarget = null
                    try {
                        PlanData.unlinkItem(projectId, type, id)
                        showToast("已从工程移除", type to id)
                    } catch (e: Exception) {
                        showToast("移除失败，请重试")
                    }
                },
            )
        }

        toast?.let { text ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = Tokens.Dim.space6),
            ) {
                PlanToast(
                    text = text,
                    actionLabel = if (undoRemove != null) "撤销" else null,
                    onAction = {
                        // 撤销就是一次 upsert：不存在则新建，不报错（23 §7）
                        undoRemove?.let { (type, id) ->
                            try {
                                PlanData.linkItem(projectId, type, id)
                            } catch (e: Exception) {
                                // 静默
                            }
                        }
                        undoRemove = null
                        toast = null
                    },
                )
            }
        }
    }
}

// ────────────────────────────────────────────────────────────── 头部卡

/** 头部卡（23 §3.2）：工程名 / 截止日三态 / 进度条 / 读数 / 手动滑块。 */
@Composable
private fun ProjectHeaderCard(
    project: ProjectRowModel,
    today: LocalDate,
    isManual: Boolean,
    isComplete: Boolean,
    ratio: Float?,
    onDeadlineClick: () -> Unit,
    onManualPercent: (Int) -> Unit,
    /**
     * 点进度条的回调（D40，原项目 `ProjectDetailScreen.kt:177-180` 的 `onProgressClick`）。
     *
     * 语义：把用户带到「第一个未完成待办」并闪一下。
     * 进度条是「这个工程完成到哪」的唯一概览，点它等于问「那还差哪几件」。
     */
    onProgressClick: () -> Unit = {},
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.bgSurface)
            .then(
                Modifier.padding(Tokens.Dim.space5),
            ),
        verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
    ) {
        Text(
            text = project.name,
            style = Tokens.Type.titleLg,
            color = Tokens.Color.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        // 截止日三态：无截止显示「不设截止」，逾期转危险色，今天转警告色
        val deadlineText = project.deadlineText(today)
        val deadlineDate = PlanFmt.parseDate(project.deadline)
        val overdue = !isComplete && PlanFmt.overdueDays(deadlineDate, today) != null
        val isToday = !isComplete && deadlineDate?.isEqual(today) == true
        Text(
            text = deadlineText,
            style = Tokens.Type.caption,
            color = when {
                overdue -> Tokens.Color.danger
                isToday -> Tokens.Color.warning
                else -> Tokens.Color.textTertiary
            },
            modifier = Modifier
                .heightIn(min = Tokens.Dim.touchMin)
                .clickable(onClick = onDeadlineClick),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .weight(1f)
                    // D40：整条进度条可点 → 跳到第一个未完成待办。
                    // 热区用 heightIn(min = touchMin)：进度条本身只有几 dp 高，
                    // 不给最小高度的话几乎点不中（原项目 HeaderCard 也是整块可点）。
                    .heightIn(min = Tokens.Dim.touchMin)
                    .clickable(onClick = onProgressClick),
                contentAlignment = Alignment.CenterStart,
            ) {
                PlanProgressBar(ratio = ratio, complete = isComplete)
            }
            if (isComplete) {
                Spacer(Modifier.width(Tokens.Dim.space2))
                GlyphIcon(
                    glyph = Glyph.Check,
                    size = Tokens.Dim.iconSm,
                    tint = Tokens.Color.success,
                    contentDescription = null,
                )
            }
        }
        // 读数行（23 §3.3）：手动只写「N%」，不写分子分母
        Text(
            text = project.detailReadout,
            style = Tokens.Type.caption,
            color = Tokens.Color.textSecondary,
        )
        // 手动进度滑块（23 §3.2 / §6.2）：0..100、步长 5；拖动不写库、松手才写
        if (isManual) {
            ManualProgressSlider(
                value = (project.manualPercent ?: 0).coerceIn(0, 100),
                onCommit = onManualPercent,
            )
        }
    }
}

/**
 * 手动进度滑块（23 §6.2）。
 *
 * 「拖动过程中不写库，松手才写库」——这里用本地状态承接拖动，
 * 只有值变更回调（松手）才回传。步长 5。
 */
@Composable
private fun ManualProgressSlider(value: Int, onCommit: (Int) -> Unit) {
    var local by remember(value) { mutableStateOf(value) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
    ) {
        // 减一档
        StepButton(label = "−", enabled = local > 0) {
            val next = (local - 5).coerceIn(0, 100)
            local = next
            onCommit(next)
        }
        Box(Modifier.weight(1f)) {
            PlanProgressBar(ratio = local / 100f)
        }
        // 加一档
        StepButton(label = "＋", enabled = local < 100) {
            val next = (local + 5).coerceIn(0, 100)
            local = next
            onCommit(next)
        }
        Text(
            text = "$local%",
            style = Tokens.Type.caption,
            color = Tokens.Color.textSecondary,
            modifier = Modifier.width(PercentLabelWidth),
        )
    }
}

@Composable
private fun StepButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = Tokens.Dim.touchMin)
            .width(Tokens.Dim.touchMin)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = Tokens.Type.title,
            color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
        )
    }
}

// ────────────────────────────────────────────────────────────── 三分区

/** 分区标题头 + 折叠体（23 §3.4）：括号计数式，箭头朝下/朝上表达折叠。 */
@Composable
private fun ProjectSectionBlock(
    section: ProjectSection,
    count: Int,
    collapsed: Boolean,
    onToggle: () -> Unit,
    onPlus: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.touchMin)
                .clickable(onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${section.label}（$count）",
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onPlus != null) {
                PlanRoundIcon(
                    glyph = Glyph.Plus,
                    onClick = {
                        // ＋ 只执行新建，不触发折叠（23 §3.7）
                        onPlus()
                    },
                )
            }
            // 展开朝下、折叠朝上：两态做进同一个图标（`Glyph.ChevronDown` 的 `expanded`），
            // 不再用字符 `⌃` / `⌄` 表达朝向。
            GlyphIcon(
                glyph = Glyph.ChevronDown,
                tint = Tokens.Color.iconSecondary,
                contentDescription = if (collapsed) "展开" else "折叠",
                expanded = !collapsed,
            )
        }
        // 折叠态：组内内容整段不渲染，标题头常驻（23 §3.4）
        if (!collapsed) {
            Column(Modifier.fillMaxWidth()) { content() }
        }
    }
}

/** 待办行（23 §3.5）：勾选框 24dp 视觉、48dp 热区；已完成转三级色 + 删除线。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TodoRow(
    item: ProjectTodoModel,
    onToggle: () -> Unit,
    onRemove: () -> Unit,
    /**
     * 每点一次进度条 +1，用来触发一次 1.2s 高亮脉冲（D40，原项目 `ProjectDetailScreen.kt:757-763`）。
     *
     * 原项目的场景：点工程进度条 → 列表滚到该待办行并**闪一下**。
     * 修复前跳过去了但目标行没有任何标记，用户不知道跳到了哪。
     *
     * 用 `Animatable` 而不是 `AnimatedVisibility`：前者只改绘制、不动行高，
     * 列表不会因为出现/消失一个包裹层而跳动（原项目注释明确写了这一条）。
     */
    highlightTick: Int = 0,
    /**
     * 该行的滚动定位锚点（D40，原项目 `ProjectDetailScreen.kt:750/768`）。
     *
     * 只有「第一个未完成待办」那一行会拿到非 null；点进度条时对它调
     * `bringIntoView()`，滚动容器（`verticalScroll`）会把这一行带进视口。
     *
     * 传 null 的行不挂 modifier——避免每行都建 requester 造成无谓开销，
     * 也避免「多行同时要滚动」的歧义。
     */
    requesterView: BringIntoViewRequester? = null,
) {
    // 令牌必须先在组合上下文取成局部值：`LaunchedEffect` 的协程体不是 @Composable 上下文。
    val glowEase = Tokens.Motion.easeStandard
    val glow = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(highlightTick) {
        if (highlightTick > 0) {
            glow.snapTo(1f)
            glow.animateTo(
                targetValue = 0f,
                // 1.2s 单次衰减（原项目 tween(1200, easeStandard)）
                //
                // ⚠ 本行时长**实测过**（D40）：临时改成 6000ms 后，行底色从背景
                // `253,253,255`（B-R=2）精确过渡到 `primarySoft` `238,242,253`（B-R=15），
                // 随后逐帧衰减回背景 —— 机制与像素都证实生效。
                // 1200ms 下峰值窗口只有约 110ms，而单次 `screencap` 耗时 >300ms，
                // 所以「抓不到中间帧」是**测法限制**，不是动画没动。
                animationSpec = tween(1_200, easing = glowEase),
            )
        }
    }
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                // D40：滚动定位锚点（原项目 :768 同构）。
                // 必须在 background 之前挂：bringIntoView 要的是**整行**的边界，
                // 挂在 background 之后语义一样但可读性差。
                .then(
                    if (requesterView != null) {
                        Modifier.bringIntoViewRequester(requesterView)
                    } else {
                        Modifier
                    },
                )
                .background(
                    if (glow.value > 0f) {
                        Tokens.Color.primarySoft.copy(alpha = glow.value)
                    } else {
                        Color.Transparent
                    },
                )
                .heightIn(min = Tokens.Dim.todolineHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(Tokens.Dim.touchMin)
                    .height(Tokens.Dim.touchMin)
                    .clickable(onClick = onToggle),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .width(Tokens.Dim.checkboxSize)
                        .height(Tokens.Dim.checkboxSize)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                        .background(if (item.done) Tokens.Color.primary else Tokens.Color.bgSubtle),
                    contentAlignment = Alignment.Center,
                ) {
                    if (item.done) {
                        GlyphIcon(
                            glyph = Glyph.Check,
                            size = Tokens.Dim.iconSm,
                            tint = Tokens.Color.onAccent,
                            contentDescription = null,
                        )
                    }
                }
            }
            Spacer(Modifier.width(Tokens.Dim.space2))
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = Tokens.Type.bodyMedium,
                    color = if (item.done) Tokens.Color.textTertiary else Tokens.Color.textPrimary,
                    textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 副行：已完成 / 开始时间 / 地点，都无则不渲染（23 §3.5）
                val sub = buildList {
                    if (item.done) add("已完成")
                    if (!item.done && item.startTime.isNotBlank()) add(item.startTime)
                    if (item.location.isNotBlank()) add(item.location)
                }
                if (sub.isNotEmpty()) {
                    Text(
                        text = sub.joinToString(" · "),
                        style = Tokens.Type.caption,
                        color = Tokens.Color.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = "移除",
                style = Tokens.Type.caption,
                color = Tokens.Color.danger,
                modifier = Modifier
                    .heightIn(min = Tokens.Dim.touchMin)
                    .clickable(onClick = onRemove)
                    .padding(horizontal = Tokens.Dim.space2),
            )
        }
    }
}

/** 计划行（23 §3.5）：色条 + 标题 + 副行 + ›，**没有勾选框**（23 §9-9）。 */
@Composable
private fun ProjectPlanRow(
    row: PlanRowModel,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(ProjectPlanBarWidth)
                .height(ProjectPlanBarHeight)
                .clip(CircleShape)
                .background(planColorOf(row.colorKey)),
        )
        Spacer(Modifier.width(Tokens.Dim.space3))
        Column(Modifier.weight(1f)) {
            Text(
                text = row.title,
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // 副行：频率段 + 空格 + 时间；**本页年重复只写到月份**（23 §9-8 已知缺陷）
            val head = PlanFmt.projectFreqSummary(
                freq = row.freq,
                interval = row.interval,
                byDay = row.byDay,
                monthDay = row.monthDay,
                yearMonth = row.yearMonth,
            )
            val sub = if (row.startTime.isBlank()) head else "$head ${row.startTime}"
            Text(
                text = sub,
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        GlyphIcon(glyph = Glyph.ChevronRight, tint = Tokens.Color.iconSecondary, contentDescription = null)
        Text(
            text = "移除",
            style = Tokens.Type.caption,
            color = Tokens.Color.danger,
            modifier = Modifier
                .heightIn(min = Tokens.Dim.touchMin)
                .clickable(onClick = onRemove)
                .padding(horizontal = Tokens.Dim.space2),
        )
    }
}

/** 交付物子组（23 §3.5）：小标题左缩进 48dp，与条目文字严格左对齐。 */
@Composable
private fun DeliverableSubGroup(
    title: String,
    items: List<DeliverableModel>,
    onToggle: (Long, Boolean) -> Unit,
) {
    Column {
        Text(
            text = title,
            style = Tokens.Type.caption.copy(
                fontWeight = androidx.compose.ui.text.font.FontWeight(500),
            ),
            color = Tokens.Color.textTertiary,
            modifier = Modifier
                .fillMaxWidth()
                .height(SubGroupTitleHeight)
                // 左缩进 = 行内边距 16 + 勾选框 24 + 间距 8（23 §9-21）
                .padding(start = SubGroupIndent),
        )
        items.forEach { item ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.todolineHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 交付物行**整行不可点**，只有勾选框可点（23 §9-23）
                Box(
                    Modifier
                        .width(Tokens.Dim.touchMin)
                        .height(Tokens.Dim.touchMin)
                        .clickable { onToggle(item.id, !item.done) },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(Tokens.Dim.checkboxSize)
                            .height(Tokens.Dim.checkboxSize)
                            .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                            .background(if (item.done) Tokens.Color.primary else Tokens.Color.bgSubtle),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (item.done) {
                            GlyphIcon(
                                glyph = Glyph.Check,
                                size = Tokens.Dim.iconSm,
                                tint = Tokens.Color.onAccent,
                                contentDescription = null,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(Tokens.Dim.space2))
                Text(
                    text = item.title,
                    style = Tokens.Type.body,
                    color = if (item.done) Tokens.Color.textTertiary else Tokens.Color.textPrimary,
                    textDecoration = if (item.done) TextDecoration.LineThrough else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ────────────────────────────────────────────────────────────── 空态卡与弹层

/** 空工程卡（23 §3.6）：仅三处都空时出现，主按钮「新建待办」+ 次按钮「添加已有项」。 */
@Composable
private fun ProjectEmptyCard(
    onCreateTodo: () -> Unit,
    onAddExisting: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.bgSurface)
            .padding(Tokens.Dim.space5),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
    ) {
        Text(text = "这个工程还没有内容", style = Tokens.Type.title, color = Tokens.Color.textPrimary)
        PlanCaption("添加待办或计划后，这里会显示完成进度")
        Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3)) {
            Box(
                Modifier
                    .heightIn(min = Tokens.Dim.dialogButtonHeight)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                    .background(Tokens.Color.primary)
                    .clickable(onClick = onCreateTodo)
                    .padding(horizontal = Tokens.Dim.space4),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "新建待办", style = Tokens.Type.bodyMedium, color = Tokens.Color.onAccent)
            }
            Box(
                Modifier
                    .heightIn(min = Tokens.Dim.dialogButtonHeight)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                    .background(Tokens.Color.bgSurface)
                    .clickable(onClick = onAddExisting)
                    .padding(horizontal = Tokens.Dim.space4),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "添加已有项", style = Tokens.Type.bodyMedium, color = Tokens.Color.primary)
            }
        }
    }
}

/** 「添加已有项」弹层（23 §3.8）：两组、多选、底部按钮随选中数变化。 */
@Composable
private fun AddExistingSheet(
    todoCandidates: List<CandidateModel>,
    planCandidates: List<CandidateModel>,
    selectedTodos: Set<Long>,
    selectedPlans: Set<Long>,
    onToggleTodo: (Long) -> Unit,
    onTogglePlan: (Long) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    val total = selectedTodos.size + selectedPlans.size
    PlanSheet(onDismiss = onCancel) {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space2)) {
            Text(text = "添加已有项", style = Tokens.Type.title, color = Tokens.Color.textPrimary)
            if (todoCandidates.isEmpty() && planCandidates.isEmpty()) {
                PlanCaption("没有可添加的条目")
            }
            if (todoCandidates.isNotEmpty()) {
                Text(text = "待办", style = Tokens.Type.caption, color = Tokens.Color.textTertiary)
                todoCandidates.forEach { c ->
                    CandidateRow(
                        candidate = c,
                        selected = c.id in selectedTodos,
                        onClick = { onToggleTodo(c.id) },
                    )
                }
            }
            if (planCandidates.isNotEmpty()) {
                Text(text = "计划日程", style = Tokens.Type.caption, color = Tokens.Color.textTertiary)
                planCandidates.forEach { c ->
                    CandidateRow(
                        candidate = c,
                        selected = c.id in selectedPlans,
                        onClick = { onTogglePlan(c.id) },
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2, Alignment.End),
            ) {
                Box(
                    Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clickable(onClick = onCancel)
                        .padding(horizontal = Tokens.Dim.space4),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "取消", style = Tokens.Type.bodyMedium, color = Tokens.Color.textSecondary)
                }
                Box(
                    Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .clickable(enabled = total > 0, onClick = onConfirm)
                        .padding(horizontal = Tokens.Dim.space4),
                    contentAlignment = Alignment.Center,
                ) {
                    // 未选任何项时「添加」，选了 N 项时「添加 N 项」（23 §3.8）
                    Text(
                        text = if (total == 0) "添加" else "添加 $total 项",
                        style = Tokens.Type.bodyMedium,
                        color = if (total > 0) Tokens.Color.primary else Tokens.Color.textDisabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun CandidateRow(candidate: CandidateModel, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(Tokens.Dim.checkboxSize)
                .height(Tokens.Dim.checkboxSize)
                .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                .background(if (selected) Tokens.Color.primary else Tokens.Color.bgSubtle),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                GlyphIcon(
                    glyph = Glyph.Check,
                    size = Tokens.Dim.iconSm,
                    tint = Tokens.Color.onAccent,
                    contentDescription = null,
                )
            }
        }
        Spacer(Modifier.width(Tokens.Dim.space3))
        Text(
            text = candidate.title,
            style = Tokens.Type.body,
            color = Tokens.Color.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ────────────────────────────────────────────────────────────── 页面内常量

/** 本页唯一的弹层目标（23 §3.2 截止日浮层）。 */
private enum class PickerTarget { DEADLINE }

// 23 号文档明确给出、令牌表无独立项的值
private val TopbarHeight = 56.dp
private val SkeletonFirst = 96.dp
private val SkeletonRest = 72.dp
private val ProjectPlanBarWidth = 3.dp
private val ProjectPlanBarHeight = 40.dp
private val SubGroupTitleHeight = 36.dp
private val SubGroupIndent = 48.dp
private val PercentLabelWidth = 44.dp
private const val ProjectNameMax = 20
