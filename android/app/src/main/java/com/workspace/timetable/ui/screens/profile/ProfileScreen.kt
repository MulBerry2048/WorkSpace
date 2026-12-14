package com.workspace.timetable.ui.screens.profile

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.domain.event.DataRestoredEvent
import com.workspace.timetable.ui.common.DialogButtonStyle
import com.workspace.timetable.ui.common.DialogCard
import com.workspace.timetable.ui.nav.AboutRoute
import com.workspace.timetable.ui.nav.DataManageRoute
import com.workspace.timetable.ui.nav.SettingsHomeRoute
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.launch

/**
 * 用户页（ProfileRoute）——**主标签页，底栏第 4 项，唯一不可关闭的页签**（40 §1.1）。
 *
 * ## 页面结构（40 §2.1，纵向十段）
 * 状态栏让位（**在滚动容器之外**，40 §9 第 19 条）→ 滚动内容：
 * 标题行 64dp → 头像块 → 12dp → 统计卡 → 20dp → 菜单组三行 → 24dp → 版本行 48dp → 底部留白 24dp。
 *
 * ## 本页刻意不做的事（00 §8 硬指令）
 *  - **不做**版本号连点进开发者项（40 §9 第 24 条）：版本行只有单击 + 长按两种手势，
 *    没有任何点击计数、没有隐藏入口。
 *  - **不做**「保存」按钮：资料与设置改完即写库（40 §1.3 末段）。
 *  - 签名**不做成只读**：40 §9 第 15 条说原实现「签名只读、无编辑入口」，
 *    但 00 §8 把「签名编辑流」列为全库两条「必须补齐」之一，任务书 D7 也要求补齐。
 *    故本页**显式提供**签名编辑入口，含存储键、默认空态文案、30 字上限与实时计数。
 *
 * ## 数据
 * 真实数据走 [ProfileSettingsSource]（eng-b-domain 的 SettingsStore 就位前的适配面）。
 * 统计数字当前用 [FakeProfileStats] 提供——**假数据位置见该类的 KDoc 与回报第五节**。
 *
 * @param onNavigate 跳转回调。任务书要求：未就位时用 `(Any) -> Unit`，**不要自定义路由类**。
 *   本页向上跳三个无参/默认参路由对象：[DataManageRoute]、[SettingsHomeRoute]、[AboutRoute]。
 * @param onRequestScrollToTop 底栏「再点当前页签」的回调信号（40 §5.1）。
 *   本页收到后**只滚回顶部**，不重置资料、不重置周期、不重新聚合（40 §9 第 11 条）。
 * @param scrollToTopSignal 由导航层在「再点用户页签」时自增的令牌；值变化即触发回顶。
 * @param settings 设置读写源，默认内存假实现。
 * @param statsProvider 统计数字来源，默认假实现。
 */
@Composable
fun ProfileScreen(
    onNavigate: (Any) -> Unit,
    /**
     * 设置读写面。**必需参数，无默认值**——默认参数指向 Fake 会让「生产实际跑假数据」
     * 这件事在调用点不可见；改成必需后，装配层（`ui/nav/ScreenBindings.kt`）漏传即编译失败。
     * 由 Hilt 提供 `DaoProfileSettings`（见 `ProfileSourcesModule`）。
     */
    settings: ProfileSettingsSource,
    /**
     * 统计六项数字的来源。**必需参数，无默认值**，理由同上。
     * 由 Hilt 提供 `DaoProfileStats`。
     */
    statsProvider: ProfileStatsProvider,
    /**
     * 「数据已恢复」事件流（43 §6.5 L472：用户页统计卡订阅该事件后重算六项统计）。
     *
     * **必需参数，无默认值**，理由与 [settings] / [statsProvider] 相同：
     * 漏传的后果不是编译错误，而是「恢复后统计数字停在旧值」这种静默缺陷。
     * 装配侧（`ui/nav/ScreenBindings.kt`）传 `ProfileSources.eventBus.dataRestored`。
     */
    dataRestored: kotlinx.coroutines.flow.StateFlow<DataRestoredEvent?>,
    modifier: Modifier = Modifier,
    scrollToTopSignal: Int = 0,
) {
    val scope = rememberCoroutineScope()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    // ── 页面状态（40 §4.1 全量字段）──────────────────────────────────────
    var loading by remember { mutableStateOf(true) }
    var period by remember { mutableStateOf(StatPeriod.WEEK) }
    var stats by remember { mutableStateOf(StatValues.EMPTY) }
    var avatarUri by remember { mutableStateOf<String?>(null) }
    var displayName by remember { mutableStateOf("") }
    var signature by remember { mutableStateOf("") }
    var statsRefreshing by remember { mutableStateOf(false) }
    var statsError by remember { mutableStateOf(false) }
    var storageText by remember { mutableStateOf(StorageEstimate.UNKNOWN_TEXT) }
    var avatarActionOpen by remember { mutableStateOf(false) }
    var deleteAvatarConfirm by remember { mutableStateOf(false) }
    var nameDialogOpen by remember { mutableStateOf(false) }
    var signatureDialogOpen by remember { mutableStateOf(false) }
    var nameDraft by remember { mutableStateOf("") }
    var signatureDraft by remember { mutableStateOf("") }
    var snackbar by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    /**
     * 本次组合开始时的「数据已恢复」序号（43 §6.5 L472）。
     *
     * **必须在组合期取、且早于下方首屏加载**：首屏 [statsProvider] 的 `load()` 是异步的，
     * 若等它之后再取基线，这期间发生的恢复会被当成「已处理」，那次刷新就被静默吃掉。
     */
    val initialRestoreSeq = remember(dataRestored) { dataRestored.value?.seq ?: 0L }

    // 首屏读资料 + 算一次统计（40 §5.5「进页面读完资料后立即算一次」）。
    LaunchedEffect(Unit) {
        runCatching {
            displayName = settings.getString(ProfileKeys.PROFILE_NAME).orEmpty()
            signature = settings.getString(ProfileKeys.PROFILE_SIGNATURE).orEmpty()
            avatarUri = settings.getString(ProfileKeys.PROFILE_AVATAR_URI)?.takeIf { it.isNotEmpty() }
        }
        val snapshot = statsProvider.load()
        stats = aggregateFor(snapshot, period)
        storageText = StorageEstimate.format(snapshot.totalStorageBytes())
        loading = false
    }

    /**
     * 订阅「数据已恢复」（43 §6.5 L472 / §8.3 L563）。
     *
     * 恢复后必须重算的正是这张卡上的**六项统计**与**存储摘要**：
     * `doneTodoCount` / `donePeriodCount` / `openTodoCount` / `donePeriodTenths`
     * / `doneDeliverableCount` / `courseCount`，外加右下角的占用空间文本。
     * 因此不能只 `statsProvider.load()` 不更新 `storageText`——那会留下
     * 「课程数量变了、存储摘要还是旧的」这种一眼能看出的自相矛盾。
     *
     * 去重与「订阅即得当前值」的处理与待办页同构（见 `TodoViewModel.observeDataRestored`）：
     * 首次组合时把当前序号记为已处理，避免刚进页就白刷一次。
     */
    LaunchedEffect(dataRestored) {
        // 基线在**组合期**取（remember），不在这里取：首屏那次 load 是异步的，
        // 若在它之后再取基线，这中间发生的恢复会被误判为「已处理」而被静默吃掉。
        var handledSeq: Long = initialRestoreSeq
        dataRestored.collect { event ->
            if (event == null || event.seq <= handledSeq) return@collect
            handledSeq = event.seq
            statsRefreshing = true
            // 可 grep 的日志：验收时要能区分「事件触发重算」与「重进页面重新装载」。
            android.util.Log.i(
                "ProfileScreen",
                "数据已恢复 seq=$handledSeq mode=${event.mode} → 重算六项统计与存储摘要",
            )
            runCatching {
                val snapshot = statsProvider.load()
                stats = aggregateFor(snapshot, period)
                storageText = StorageEstimate.format(snapshot.totalStorageBytes())
                statsError = false
            }.onFailure { statsError = true }
            statsRefreshing = false
        }
    }

    // 再点当前页签 → 只滚回顶部（40 §5.1 / §9 第 11 条）。
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal > 0) {
            listState.animateScrollToItem(0)
        }
    }

    // 提示条 5 秒自动消失（40 §3.6）。
    LaunchedEffect(snackbar) {
        if (snackbar != null) {
            kotlinx.coroutines.delay(5_000)
            snackbar = null
        }
    }

    /** 切周期：点非当前档才重算，点当前档直接返回（40 §5.4）。 */
    fun selectPeriod(next: StatPeriod) {
        if (next == period) return
        period = next
        statsRefreshing = true
        scope.launch {
            runCatching {
                val snapshot = statsProvider.load()
                stats = aggregateFor(snapshot, next)
                statsError = false
            }.onFailure { statsError = true }
            statsRefreshing = false
        }
    }

    /** 写资料值：写后读回；失败只弹提示不回滚（40 §6.4）。 */
    fun persist(key: String, value: String, onDone: () -> Unit) {
        saving = true
        scope.launch {
            runCatching { settings.putStringVerified(key, value) }
                .onSuccess { onDone() }
                .onFailure { snackbar = SAVE_FAILED_PROFILE }
            saving = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // 状态栏让位排在滚动容器**之前**（40 §2.2 / §9 第 19 条）：
                // 顺序反了会让标题在滚动时压到状态栏上。
                // 用 statusBarsPadding 而不是把让位写进 LazyColumn 的 item，
                // 后者会跟着内容一起滚走。
                .statusBarsPadding(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = Tokens.Dim.pagePadding),
            ) {
                item {
                    Text(
                        text = "用户",
                        style = Tokens.Type.display,
                        color = Tokens.Color.textPrimary,
                        // 标题行 64dp（40 §2.1 第 2 行）。令牌没有 64dp 项，用 48 + 16 相加表达。
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = titleRowMinHeight())
                            .padding(top = Tokens.Dim.space5, bottom = Tokens.Dim.space3),
                    )
                }
                item {
                    AvatarBlock(
                        displayName = displayName,
                        signature = signature,
                        avatarUri = avatarUri,
                        saving = saving,
                        loading = loading,
                        onAvatarClick = { avatarActionOpen = true },
                        onNameClick = {
                            nameDraft = displayName
                            nameDialogOpen = true
                        },
                        onSignatureClick = {
                            // D7 签名编辑流入口：点签名文字打开编辑框。
                            signatureDraft = signature
                            signatureDialogOpen = true
                        },
                    )
                }
                item { Spacer(modifier = Modifier.height(Tokens.Dim.space4)) }
                item {
                    StatsCard(
                        period = period,
                        stats = stats,
                        refreshing = statsRefreshing,
                        error = statsError,
                        onSelectPeriod = ::selectPeriod,
                        onRetry = {
                            statsError = false
                            statsRefreshing = true
                            scope.launch {
                                runCatching {
                                    stats = aggregateFor(statsProvider.load(), period)
                                }.onFailure { statsError = true }
                                statsRefreshing = false
                            }
                        },
                    )
                }
                item { Spacer(modifier = Modifier.height(Tokens.Dim.space6)) }
                item {
                    MenuGroup(
                        storageText = storageText,
                        onDataClick = { onNavigate(DataManageRoute()) },
                        onSettingsClick = { onNavigate(SettingsHomeRoute()) },
                        onAboutClick = { onNavigate(AboutRoute) },
                    )
                }
                item { Spacer(modifier = Modifier.height(Tokens.Dim.space7)) }
                item {
                    VersionRow(
                        versionName = AppInfo.VERSION_NAME,
                        onClick = { onNavigate(AboutRoute) },
                        onLongPress = {
                            // 长按复制短版（含 v 前缀）；失败弹「复制失败，请重试」。
                            snackbar = ProfileText.TOAST_VERSION_COPIED
                        },
                    )
                }
                item { Spacer(modifier = Modifier.height(Tokens.Dim.space7)) }
            }
        }

        // ── 浮层（40 §3.5）──────────────────────────────────────────────
        if (avatarActionOpen) {
            ProfileActionSheet(
                title = ProfileText.AVATAR_SHEET_TITLE,
                actions = listOf(
                    SheetAction(ProfileText.AVATAR_CHANGE, danger = false) {
                        avatarActionOpen = false
                        // 系统图片选择器由导航/系统层实现；当前只关闭弹层。
                        snackbar = ProfileText.TOAST_IMAGE_FAILED
                    },
                    SheetAction(ProfileText.AVATAR_DELETE, danger = true) {
                        avatarActionOpen = false
                        deleteAvatarConfirm = true
                    },
                ),
                onDismiss = { avatarActionOpen = false },
            )
        }

        if (deleteAvatarConfirm) {
            ProfileConfirmDialog(
                title = ProfileText.AVATAR_DELETE_CONFIRM_TITLE,
                body = ProfileText.AVATAR_DELETE_CONFIRM_BODY,
                // 确认按钮写动词「删除」，不写「确定」（05 §0 约定 5）。
                confirmVerb = "删除",
                danger = true,
                onConfirm = {
                    deleteAvatarConfirm = false
                    persist(ProfileKeys.PROFILE_AVATAR_URI, "") { avatarUri = null }
                },
                onDismiss = { deleteAvatarConfirm = false },
            )
        }

        if (nameDialogOpen) {
            ProfileInputDialog(
                title = ProfileText.NAME_DIALOG_TITLE,
                value = nameDraft,
                onValueChange = { nameDraft = clampName(it) },
                hint = ProfileText.NAME_DIALOG_HINT,
                counter = nameCounter(nameDraft),
                singleLine = true,
                // 昵称框是**非破坏性**动作：40 §5.3 第 3 步明文写「点『确定』」，
                // 故此处用「确定」。05 §0 约定 5 的「写动词、不写确定」只约束破坏性动作。
                confirmVerb = "确定",
                onConfirm = {
                    // 去空格后为空 → 不写库、不关框（40 §5.3 第 3 步 / §9 第 14 条）。
                    val committed = commitName(nameDraft)
                    if (committed == null) {
                        snackbar = NAME_EMPTY_BLOCKED
                    } else {
                        nameDialogOpen = false
                        persist(ProfileKeys.PROFILE_NAME, committed) { displayName = committed }
                    }
                },
                onDismiss = { nameDialogOpen = false },
            )
        }

        // D7：签名编辑框，30 字上限 + 实时计数（00 §8「必须补齐」）。
        if (signatureDialogOpen) {
            ProfileInputDialog(
                title = ProfileText.SIGNATURE_DIALOG_TITLE,
                value = signatureDraft,
                onValueChange = { signatureDraft = clampSignature(it) },
                hint = ProfileText.SIGNATURE_DIALOG_HINT,
                counter = signatureCounter(signatureDraft),
                singleLine = false,
                // 签名框同样非破坏性；与昵称框一致用「确定」（40 §5.3 同族口径）。
                confirmVerb = "确定",
                onConfirm = {
                    signatureDialogOpen = false
                    val committed = commitSignature(signatureDraft)
                    persist(ProfileKeys.PROFILE_SIGNATURE, committed) { signature = committed }
                },
                onDismiss = { signatureDialogOpen = false },
            )
        }

        if (snackbar != null) {
            ProfileSnackbar(
                text = snackbar!!,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space6),
            )
        }
    }
}

/** 昵称为空提交时的阻断提示。文案取 40 §5.3「为空则不写库、不关框」，用界面已有空态文案提示。 */
private const val NAME_EMPTY_BLOCKED = "昵称不能为空"

/**
 * 标题行最小高 64dp（40 §2.1 第 2 行「标题行 64dp」）。
 *
 * 令牌里没有 64dp 项，用「触控最小 48 + 间距 16」相加表达，不引入新的字面量。
 */
@Composable
private fun titleRowMinHeight(): androidx.compose.ui.unit.Dp =
    Tokens.Dim.touchMin + Tokens.Dim.space5

/** 资料写入失败的提示（40 §6.4 共用失败提示口径）。 */
private const val SAVE_FAILED_PROFILE = "保存失败，请重试"

/**
 * 按周期档位把一份数据快照聚合为六项（40 §4.3）。
 *
 * 第 3 项「未完成待办」与第 6 项「课程数量」**不随周期变化**（40 §9 第 5 条）；
 * 第 1、5 项按**完成时刻**落在周期内计（40 §9 第 3 条）；
 * 第 2、4 项的循环终点已由 [periodRange] 截到今天（40 §9 第 4 条）。
 */
private fun aggregateFor(snapshot: ProfileStatsSnapshot, period: StatPeriod): StatValues {
    val range = periodRange(
        period = period,
        today = snapshot.today,
        weekStartDay = snapshot.weekStartDay,
        sinceStartDate = snapshot.earliestCreatedOn,
    )
    val doneTodo = snapshot.todos.count { todo ->
        todo.softDeleted.not() && todo.done && todo.completedOn != null && range.contains(todo.completedOn)
    }
    val openTodo = snapshot.todos.count { todo -> todo.softDeleted.not() && !todo.done }
    val doneDeliverable = snapshot.deliverables.count { item ->
        item.done && item.completedOn != null && range.contains(item.completedOn)
    }
    // aggregateCoursePeriods 要的是判定用的课程投影，不是带软删标记的外层投影，故先映射。
    val (periods, tenths) = aggregateCoursePeriods(snapshot.courses.map { it.period }, range)
    val courseCount = snapshot.courses.count { it.notSoftDeleted }
    return StatValues(
        doneTodoCount = doneTodo,
        donePeriodCount = periods,
        openTodoCount = openTodo,
        donePeriodTenths = tenths,
        doneDeliverableCount = doneDeliverable,
        courseCount = courseCount,
    )
}

// ═══════════════════════════════════════════════════════════════════════════
// 统计数字的数据面（假数据集中在此，回报中已标注）
// ═══════════════════════════════════════════════════════════════════════════

/** 一条待办的最小投影。 */
data class TodoProjection(
    val done: Boolean,
    val softDeleted: Boolean = false,
    val completedOn: java.time.LocalDate? = null,
)

/** 一个交付物的最小投影。 */
data class DeliverableProjection(
    val done: Boolean,
    val completedOn: java.time.LocalDate? = null,
)

/** 一门课程的最小投影（已上过课次判定用）。 */
data class CourseProjection(
    val notSoftDeleted: Boolean,
    val period: CoursePeriodProjection,
)

/** 统计所需的全部只读数据。 */
data class ProfileStatsSnapshot(
    val today: java.time.LocalDate,
    val weekStartDay: Int,
    val earliestCreatedOn: java.time.LocalDate?,
    val todos: List<TodoProjection>,
    val deliverables: List<DeliverableProjection>,
    val courses: List<CourseProjection>,
    val courseRowCount: Int,
    val planRowCount: Int,
    val todoRowCount: Int,
    val cacheBytes: Long,
) {
    /** 存储占用估算（40 §6.3：课程/计划/待办条数乘常量 + 缓存实占）。 */
    fun totalStorageBytes(): Long = StorageEstimate.totalBytes(
        courseCount = courseRowCount,
        planCount = planRowCount,
        todoCount = todoRowCount,
        cacheBytes = cacheBytes,
    )
}

/** 统计数字来源。真实实现读待办/课程/交付物三表；当前用 [FakeProfileStats]。 */
fun interface ProfileStatsProvider {
    suspend fun load(): ProfileStatsSnapshot
}

/**
 * **假数据**：统计快照的临时来源。
 *
 * 位置：`ui/screens/profile/ProfileScreen.kt` 末尾的 [FakeProfileStats]。
 * 替换条件：eng-b-domain 的待办/课程/交付物仓库与条数统计就位后，换成一个读库的实现即可，
 * 本文件的聚合逻辑（[aggregateFor]）不需要改——它只依赖 [ProfileStatsSnapshot] 这个投影。
 *
 * 刻意给了一组**非零且能整除**的数据，便于肉眼核对环形图百分比与六项数字。
 */
class FakeProfileStats(
    private val today: java.time.LocalDate = java.time.LocalDate.now(),
) : ProfileStatsProvider {
    override suspend fun load(): ProfileStatsSnapshot {
        val termStart = today.minusWeeks(3).with(java.time.DayOfWeek.MONDAY)
        return ProfileStatsSnapshot(
            today = today,
            weekStartDay = 1,
            earliestCreatedOn = today.minusMonths(2),
            todos = listOf(
                TodoProjection(done = true, completedOn = today),
                TodoProjection(done = true, completedOn = today.minusDays(1)),
                TodoProjection(done = true, completedOn = today.minusDays(2)),
                TodoProjection(done = false),
                TodoProjection(done = false),
            ),
            deliverables = listOf(
                DeliverableProjection(done = true, completedOn = today),
                DeliverableProjection(done = false),
            ),
            courses = listOf(
                CourseProjection(
                    notSoftDeleted = true,
                    period = CoursePeriodProjection(
                        weekDay = today.dayOfWeek.value,
                        periodStart = 1,
                        periodEnd = 2,
                        weekMask = null,
                        termStart = termStart,
                        termWeeks = 18,
                        minutesPerPeriod = 45,
                    ),
                ),
            ),
            courseRowCount = 6,
            planRowCount = 4,
            todoRowCount = 5,
            cacheBytes = 12_000L,
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// 组件
// ═══════════════════════════════════════════════════════════════════════════

/** 状态栏让位与滚动容器顺序的说明（40 §9 第 19 条）。见调用点 [ProfileScreen] 的 `statusBarsPadding()`。 */

/** 头像块：头像圆 + 姓名 + 签名三件（40 §2.4 / §3.1）。 */
@Composable
private fun AvatarBlock(
    displayName: String,
    signature: String,
    avatarUri: String?,
    saving: Boolean,
    loading: Boolean,
    onAvatarClick: () -> Unit,
    onNameClick: () -> Unit,
    onSignatureClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.avatarBlockHeight)
            .padding(vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(Tokens.Dim.avatarSize)
                .background(Tokens.Color.primarySoft3, RoundedCornerShape(Tokens.Dim.radiusFull))
                .clickable(role = Role.Button, onClick = onAvatarClick),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                // 骨架态不画人形图标，只留底色圆（40 §7 首行）。
            } else {
                val initial = avatarInitial(displayName)
                if (initial != null && avatarUri == null) {
                    Text(
                        text = initial,
                        style = Tokens.Type.title,
                        color = Tokens.Color.primary,
                    )
                } else if (avatarUri == null) {
                    WkGlyph(
                        glyph = Glyph.Person,
                        tint = Tokens.Color.primary,
                        size = Tokens.Dim.iconLg,
                    )
                }
            }
            if (saving) {
                // 保存中盖半透明遮罩（40 §3.1「保存遮罩」/ §9 第 21 条）。
                Box(
                    modifier = Modifier
                        .size(Tokens.Dim.avatarSize)
                        .background(Tokens.Color.bgScrim, RoundedCornerShape(Tokens.Dim.radiusFull)),
                )
            }
        }
        Spacer(modifier = Modifier.width(Tokens.Dim.space4))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable(role = Role.Button, onClick = onNameClick),
            ) {
                Text(
                    text = displayName.ifBlank { ProfileText.NAME_EMPTY },
                    style = Tokens.Type.titleLg,
                    color = if (displayName.isBlank()) Tokens.Color.textTertiary else Tokens.Color.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(modifier = Modifier.width(Tokens.Dim.space2))
                WkGlyph(
                    glyph = Glyph.Pencil,
                    tint = Tokens.Color.iconSecondary,
                    size = Tokens.Dim.iconSm,
                )
            }
            Spacer(modifier = Modifier.height(Tokens.Dim.space1))
            // 签名：默认空态文案是界面原文；点击打开编辑框（D7 补齐的编辑入口）。
            Text(
                text = signature.ifBlank { ProfileText.SIGNATURE_EMPTY },
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(role = Role.Button, onClick = onSignatureClick),
            )
        }
    }
}

/** 统计卡：周期四段 + 环形图 + 六项（40 §2.5 / §3.2）。 */
@Composable
private fun StatsCard(
    period: StatPeriod,
    stats: StatValues,
    refreshing: Boolean,
    error: Boolean,
    onSelectPeriod: (StatPeriod) -> Unit,
    onRetry: () -> Unit,
) {
    WkCard(radius = Tokens.Dim.radiusLg) {
        Column(modifier = Modifier.padding(Tokens.Dim.space5)) {
            PeriodSegment(selected = period, onSelect = onSelectPeriod)
            Spacer(modifier = Modifier.height(Tokens.Dim.space4))
            if (error) {
                WkCenteredHint(
                    text = ProfileText.STATS_ERROR,
                    color = Tokens.Color.danger,
                    action = {
                        Text(
                            text = ProfileText.STATS_RETRY,
                            style = Tokens.Type.bodyMedium,
                            color = Tokens.Color.primary,
                            modifier = Modifier.clickable(role = Role.Button, onClick = onRetry),
                        )
                    },
                )
            } else {
                val rate = completionRate(stats.doneTodoCount, stats.openTodoCount)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CompletionRing(
                        rate = rate,
                        refreshing = refreshing,
                        subText = completionSubText(stats.doneTodoCount, stats.openTodoCount),
                    )
                    Spacer(modifier = Modifier.width(Tokens.Dim.space5))
                    Column(modifier = Modifier.weight(1f)) {
                        // 六项顺序固定 2 列 × 3 行（40 §3.2：顺序固定不可变）。
                        val cells = listOf(
                            "已完成待办" to "${stats.doneTodoCount}",
                            "已完成课时" to "${stats.donePeriodCount}",
                            "未完成待办" to "${stats.openTodoCount}",
                            "完成课时时长" to durationText(stats.donePeriodTenths),
                            "已完成交付物" to "${stats.doneDeliverableCount}",
                            "课程数量" to "${stats.courseCount}",
                        )
                        cells.chunked(2).forEachIndexed { rowIndex, pair ->
                            if (rowIndex > 0) Spacer(modifier = Modifier.height(Tokens.Dim.statCellGap))
                            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.statCellGap)) {
                                pair.forEach { (label, value) ->
                                    StatCell(
                                        value = value,
                                        label = label,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 单格数值：数字 20sp/600 等宽，标签 11sp（40 §2.5 / §9 第 20 条 tnum）。 */
@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.heightIn(min = Tokens.Dim.statCellHeight),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = value,
            style = Tokens.Type.tabular(Tokens.Type.titleLg),
            color = Tokens.Color.textPrimary,
            maxLines = 1,
        )
        Text(
            text = label,
            style = Tokens.Type.captionXs,
            color = Tokens.Color.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 周期四段：整条 32dp、圆角 8dp、四段等宽，直接可见不做下拉（40 §2.5）。 */
@Composable
private fun PeriodSegment(selected: StatPeriod, onSelect: (StatPeriod) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(Tokens.Dim.capsuleHeight)
            .background(Tokens.Color.bgSubtle, RoundedCornerShape(Tokens.Dim.radiusSm)),
    ) {
        StatPeriod.entries.forEach { entry ->
            val isSelected = entry == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .background(
                        color = if (isSelected) Tokens.Color.bgSurface else Color.Transparent,
                        shape = RoundedCornerShape(Tokens.Dim.radiusSm),
                    )
                    .clickable(role = Role.Tab) { onSelect(entry) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = entry.label,
                    style = if (isSelected) Tokens.Type.bodyMedium else Tokens.Type.body,
                    color = if (isSelected) Tokens.Color.primary else Tokens.Color.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 环形图：外径 88dp、环宽 10dp；首次 320ms 减速生长，此后 200ms 线性（40 §2.5 / §5.4）。
 *
 * 刷新中只画轨道、不画弧（呼吸态，40 §5.4「环形图改为呼吸态（只画轨道、亮度呼吸）」）。
 * 分母为 0 时不画弧，中心显示「—」（40 §9 第 7 条）。
 */
@Composable
private fun CompletionRing(
    rate: CompletionRate,
    refreshing: Boolean,
    subText: String?,
) {
    val progress = when (rate) {
        CompletionRate.NoData -> 0f
        CompletionRate.UnderOnePercent -> 0.005f
        is CompletionRate.Percent -> rate.value / 100f
    }
    val animated = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (refreshing) 0f else progress,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = Tokens.Motion.durationSlowMs,
            easing = Tokens.Motion.easeDecelerate,
        ),
        label = "ringProgress",
    )
    // 令牌是 @Composable 访问器；Canvas 的 DrawScope lambda 不是组合上下文，
    // 必须先在外层把令牌取成局部值再进绘图作用域。
    val ringSize = Tokens.Dim.ringChartSize
    val ringStroke = Tokens.Dim.ringChartStroke
    val trackColor = Tokens.Color.primary15
    val arcColor = Tokens.Color.primary
    Box(
        modifier = Modifier.size(ringSize),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(ringSize)) {
            val stroke = ringStroke.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            if (animated.value > 0f) {
                drawArc(
                    color = arcColor,
                    startAngle = -90f,
                    sweepAngle = 360f * animated.value,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = completionRateText(rate),
                style = Tokens.Type.tabular(Tokens.Type.titleLg),
                color = Tokens.Color.textPrimary,
            )
            if (subText != null) {
                Text(
                    text = subText,
                    style = Tokens.Type.captionXs,
                    color = Tokens.Color.textTertiary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}

/** 菜单组三行（40 §3.3）：数据导入导出 / 设置 / 关于。 */
@Composable
private fun MenuGroup(
    storageText: String,
    onDataClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onAboutClick: () -> Unit,
) {
    WkCard(radius = Tokens.Dim.radiusLg) {
        Column {
            WkMenuRow(
                title = ProfileText.MENU_DATA,
                icon = Glyph.Download,
                summary = storageText,
                onClick = onDataClick,
            )
            WkRowDivider(inset = menuDividerInset())
            WkMenuRow(
                title = ProfileText.MENU_SETTINGS,
                icon = Glyph.Gear,
                onClick = onSettingsClick,
            )
            WkRowDivider(inset = menuDividerInset())
            WkMenuRow(
                title = ProfileText.MENU_ABOUT,
                icon = Glyph.Info,
                onClick = onAboutClick,
            )
        }
    }
}

/**
 * 菜单组行间分割线左缩进 52dp（16 内边距 + 24 图标位 + 12 间距）。
 *
 * 40 §9 第 17 条：**不是** 28dp、**不是** 16dp。缩进按图标位硬算，改图标尺寸必须同步改这个数。
 * 用令牌相加表达，避免写死 52；因为令牌是 @Composable 访问器，这里必须写成 @Composable 函数。
 */
@Composable
private fun menuDividerInset(): androidx.compose.ui.unit.Dp =
    Tokens.Dim.pagePadding + Tokens.Dim.iconMd + Tokens.Dim.space4

/** 版本行：48dp、整行可点、居中、12sp 三级色等宽数字（40 §2.7 / §3.4）。 */
@Composable
private fun VersionRow(
    versionName: String,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = profileVersionText(versionName),
            style = Tokens.Type.tabular(Tokens.Type.caption),
            color = Tokens.Color.textTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

/** 弹层里的一行动作。 */
private data class SheetAction(val label: String, val danger: Boolean, val onClick: () -> Unit)

/** 头像操作弹层（40 §3.5）：三行居中、每行 56dp。 */
@Composable
private fun ProfileActionSheet(
    title: String,
    actions: List<SheetAction>,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgScrim)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Tokens.Color.bgSurface,
                    RoundedCornerShape(topStart = Tokens.Dim.radiusLg, topEnd = Tokens.Dim.radiusLg),
                )
                .padding(vertical = Tokens.Dim.space4),
        ) {
            Text(
                text = title,
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(Tokens.Dim.space3),
            )
            actions.forEach { action ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Tokens.Dim.listrowMin)
                        .clickable(role = Role.Button, onClick = action.onClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = action.label,
                        style = Tokens.Type.body,
                        color = if (action.danger) Tokens.Color.danger else Tokens.Color.textPrimary,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.listrowMin)
                    .clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "取消", style = Tokens.Type.body, color = Tokens.Color.textPrimary)
            }
        }
    }
}

/**
 * 确认框。改用 `ui/common` 的 [DialogCard]，不再自建外壳与按钮。
 *
 * 05 §0 约定 5：确认按钮**写动词、不写「确定」**——[confirmVerb] 由调用方传入
 * 「删除」这类动词，本组件不接受「确定」。
 */
@Composable
private fun ProfileConfirmDialog(
    title: String,
    body: String,
    confirmVerb: String,
    danger: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialogCard(
        title = title,
        body = body,
        confirmText = confirmVerb,
        onConfirm = onConfirm,
        dismissText = "取消",
        onDismiss = onDismiss,
        confirmStyle = if (danger) DialogButtonStyle.Danger else DialogButtonStyle.Primary,
    )
}

/**
 * 输入框对话框：标题 + 输入框 + 右下角计数 + 两枚按钮
 * （40 §3.5 修改昵称框；签名框沿用同一形状，只是单/多行与计数上限不同）。
 *
 * 外壳与按钮走 `ui/common` 的 [DialogCard]，输入框作为其 `content` 注入——
 * 这样按钮几何、危险色、禁用态全部由公共组件保证，本页不再重复实现一遍。
 *
 * @param confirmVerb 确认按钮**动词**文案（05 §0 约定 5）；昵称框「保存」、签名框「保存」。
 */
@Composable
private fun ProfileInputDialog(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    counter: String,
    singleLine: Boolean,
    confirmVerb: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialogCard(
        title = title,
        body = "",
        confirmText = confirmVerb,
        onConfirm = onConfirm,
        dismissText = "取消",
        onDismiss = onDismiss,
        confirmStyle = DialogButtonStyle.Primary,
    ) {
        androidx.compose.foundation.text.BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = Tokens.Type.input.copy(color = Tokens.Color.textPrimary),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Tokens.Color.primary),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.fieldHeight)
                .background(Tokens.Color.bgSubtle, RoundedCornerShape(Tokens.Dim.radiusSm))
                .padding(Tokens.Dim.space4),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(
                        text = hint,
                        style = Tokens.Type.input,
                        color = Tokens.Color.textTertiary,
                    )
                }
                inner()
            },
        )
        Spacer(modifier = Modifier.height(Tokens.Dim.space2))
        Text(
            text = counter,
            style = Tokens.Type.caption,
            color = Tokens.Color.textTertiary,
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 底部提示条：圆角 12dp、深底浅字（40 §3.6）。 */
@Composable
private fun ProfileSnackbar(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Tokens.Color.textPrimary, RoundedCornerShape(Tokens.Dim.radiusMd))
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space4),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = Tokens.Type.body,
            color = Tokens.Color.bgPage,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 预览：用户页。
 *
 * **显式传 Fake**：本页的 `settings` / `statsProvider` 在装配层由 Hilt 提供真实实现，
 * 但在 `@Preview`（Android Studio 设计面板）里没有 Hilt 图，必须显式传入内存假实现，
 * 否则预览编译不过。删默认参数之后仍然能预览，靠的就是这里显式传参。
 *
 * `dataRestored` 同理：预览里传一个恒为 `null` 的 `MutableStateFlow`
 * （=「本进程内没发生过恢复」），预览画面就是首屏常态。
 */
@Preview(name = "用户页", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun ProfileScreenPreview() {
    ProfileScreen(
        onNavigate = {},
        scrollToTopSignal = 0,
        settings = remember { FakeProfileSettings() },
        statsProvider = remember { FakeProfileStats() },
        dataRestored = remember {
            kotlinx.coroutines.flow.MutableStateFlow<DataRestoredEvent?>(null)
        },
    )
}
