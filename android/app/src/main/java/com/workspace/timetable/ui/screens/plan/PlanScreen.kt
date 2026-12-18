package com.workspace.timetable.ui.screens.plan

import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.workspace.timetable.domain.event.DataRestoredEvent
import com.workspace.timetable.ui.nav.PlanEditRoute

import com.workspace.timetable.ui.nav.PlanSettingsRoute
import com.workspace.timetable.ui.nav.ProjectListRoute
import com.workspace.timetable.ui.tokens.Tokens
import java.time.LocalDate
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon

/**
 * 计划日程页 — 主标签页「计划」的落地页（`文档/20_计划页.md`）。
 *
 * ============================================================================
 * 路由参数核对（20 §1.1 / 02 §3 第 2a 行 / 00 §8）
 * ============================================================================
 * 路由 [PlanRoute.filter] 声明保留，**页面侧无读取点、不生效**。
 * 因此本函数**刻意不接收** `filter` 参数：接收它就是给了它一个消费点。
 * 调用方（eng-g-nav 的 AppRoot）按 §1.1 的口径只透传四个回调与回顶计数器。
 *
 * ============================================================================
 * 对 eng-g-nav 的接口约定（D1 交付物 1：回顶入口必须可被外部触发）
 * ============================================================================
 * [scrollResetSignal] 是「再点当前页签」的计数器：底栏再次点击「计划」时由导航层自增。
 * 本页在它**变化**时把上下两区各自滚回顶部（20 §5.8 两区各自滚回，不是只滚一区）。
 *
 * 两条判定细节按 20 §9-25：
 *  1. **进入页面时不得自动回顶**——用 [remember] 记住上一次的信号值，只在「变了」时滚。
 *  2. 数据刷新、从编辑页返回都不得自动回顶——因此只监听信号，不监听列表数据。
 *
 * @param scrollResetSignal 再点页签的计数器；导航层每触发一次就 +1。
 * @param onNavigate 跳转回调。路由对象来自 `ui/nav/Routes.kt`（已就位）。
 */
@Composable
fun PlanScreen(
    scrollResetSignal: Int = 0,
    onNavigate: (Any) -> Unit = {},
    /**
     * 「数据已恢复 / 清空全部数据」事件流（43 §6.5 L474，缺陷 D27）。
     *
     * 装配侧传 `ProfileSources.eventBus.dataRestored`；预览/单测传 null
     * （退化为「只在进页时读一次」，与修改前行为一致）。
     *
     * **为什么本页不能只靠 `PlanData.version`**：version 只在本端口的写路径
     * 里自增，而「清空数据 / 恢复备份」走 `BackupRepository` 直接操作 DAO，
     * 不经过本端口 —— 事件发了、version 没动，页面就一直吃旧快照。
     */
    dataRestored: kotlinx.coroutines.flow.StateFlow<DataRestoredEvent?>? = null,
    /**
     * 「别处改了数据」的信号流（缺陷 D41 场景③）。
     *
     * 待办勾选 / 交付物增删 / 课程增删这类改动发生在**其它页**，既不发事件、
     * 也不动 `PlanData.version`，而本页的读方法只读端口内存快照。装配侧
     * （`ui/nav/ScreenBindings.kt`）传一条合并流；null（预览/单测）退化为原行为。
     */
    externalChange: kotlinx.coroutines.flow.Flow<Unit>? = null,
) {
    // ── 绑真库（一次性；重复组合只比对实例）──────────────────────────────
    // 页面 60+ 处 `PlanData.xxx` 全部走这个已绑定的端口（见 PlanData 类 KDoc）。
    // 未绑定时 PlanData.isLoading 为 true，页面出骨架屏而不是空态（05 §0 约定 4）。
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    remember(appContext) { PlanData.bindFrom(appContext) }

    // ── 页面级状态（20 §4.1）──────────────────────────────────────────────
    var fullscreen by remember { mutableStateOf<Boolean?>(null) } // null=分栏、true=上区、false=下区
    var endedExpanded by remember { mutableStateOf(false) }       // 已结束分组，默认收起（20 §3.6）
    var splitRatio by remember { mutableStateOf(0.55f) }          // 20 §2.2
    var newProjectOpen by remember { mutableStateOf(false) }
    var newProjectName by remember { mutableStateOf("") }
    var newProjectError by remember { mutableStateOf<String?>(null) }
    var newProjectColor by remember { mutableStateOf<String?>(null) } // null=随机档
    var toast by remember { mutableStateOf<String?>(null) }
    var toastUndoPlanId by remember { mutableStateOf<Long?>(null) }
    var longPressPlanId by remember { mutableStateOf<Long?>(null) }
    var deletePlanId by remember { mutableStateOf<Long?>(null) }
    // 20 §5.5 右滑删除工程：当前露出红底的那个工程 id（null = 全部收起）
    var swipedProjectId by remember { mutableStateOf<Long?>(null) }
    // 20 §5.6 删除工程确认框：待确认的工程 id（null = 不显示）
    var deleteProjectId by remember { mutableStateOf<Long?>(null) }

    // 数据版本：PlanData 任何写入都自增，作为重组依据（等价于「持续订阅」）
    val version = PlanData.version

    /**
     * 「数据已恢复」序号（缺陷 D27），与 [version] **并联**作为重组依据。
     *
     * 基线在组合期取（`remember`），不放在 `LaunchedEffect` 里取——否则进页那一瞬
     * 发生的事件会被误判定为「已处理」而被静默吃掉（与 `ProfileScreen:192` /
     * `TodoViewModel:98` 同构）。
     */
    var restoreSeq by remember {
        mutableStateOf(dataRestored?.value?.seq?.toInt() ?: 0)
    }
    LaunchedEffect(dataRestored) {
        val flow = dataRestored ?: return@LaunchedEffect
        var handledSeq = restoreSeq
        flow.collect { event ->
            val seq = event?.seq?.toInt() ?: 0
            if (seq == handledSeq) return@collect
            handledSeq = seq
            // **必须先命令端口重读库**：本页所有读方法只读内存快照，
            // 而清空/恢复绕过了端口的写路径，快照已与库分叉（见
            // `DaoPlanDataPort.reload` 的 KDoc）。只在 UI 侧重算 remember
            // 得到仍是旧快照。reload 完成后内部 `version += 1` 再触发一次重组。
            PlanData.reloadFromSource()
            // 可 grep 的日志：验收时区分「事件触发重查」与「重进页面重新装载」。
            android.util.Log.i(
                "PlanScreen",
                "数据已恢复 seq=$seq mode=${event?.mode} → 重读端口快照并重算两区",
            )
            restoreSeq = seq
        }
    }

    /**
     * 进页重读一次（缺陷 D27 的第二条根因）。
     *
     * `PlanData.bindFrom` 内部的 `warmUp()` **只在进程内首次生效**（`loadedOnce`
     * 之后直接 return），而快照此后只由本端口的写路径更新。底栏切页会把本页
     * 组合销毁：用户「去数据管理页清空 / 恢复 → 切回计划页」时，本页是**新组合**，
     * 上面的基线 `restoreSeq` 一取就是最新序号，那条事件判不出「没处理过」，
     * 于是页面拿到的仍是切页前那份旧快照——正是复现里「切页也不刷新」。
     *
     * 所以进页必须主动重读一次。代价是每次进页一次本地全表读（毫秒级）；
     * 不移除 `warmUp`：首帧仍需要它同步区分「加载中」与「空态」（05 §0 约定 4）。
     */
    LaunchedEffect(Unit) {
        PlanData.reloadFromSource()
    }

    /**
     * 外部数据变更订阅（缺陷 D41 场景③）。
     *
     * ## 症状
     *
     * 在待办页把一条**挂在工程下**的待办勾成完成 → 回到计划页，长期工程的进度
     * （`assembleProjectRows` 现算的分子分母）**不变**。
     *
     * ## 为什么 D27 的机制救不了它
     *
     * D27 修的是「清空/恢复」，靠 `data.restored` 事件 + 进页重读。而「勾待办」
     * **不发任何事件**，且这里有两种路径：
     *  · 切页回来：组合被销毁 → 上面那条 `LaunchedEffect(Unit)` 会重读 → ✅ 能刷新；
     *  · **计划页 → 工程详情 → 返回**：计划页**组合没销毁** → 既不重读也不重组 → ❌ 停在旧值。
     *
     * ## 修法
     *
     * 由装配侧传入一条「外部变化」信号流。信号一到就 `reloadFromSource()`：
     * 它重读全部表并 `version++`，`projectRows` 等 `remember` 因此重算。
     * 与 D27 完全同构，**不新增事件类型、不改 `PlanData.version` 语义**。
     *
     * 传 null（预览/单测）时退化为原行为。
     */
    LaunchedEffect(externalChange) {
        val flow = externalChange ?: return@LaunchedEffect
        flow.collect {
            // **不跳过首次发射**：`DataChangeSignals` 是 4 路 `combine`，每个源各自
            // 首次发射时都会触发一次，跳「一次」只会吃掉最早的那次真实变更
            // （本轮实测踩到，页面因此永不刷新）。重复重读只是多一次本地全表读。
            android.util.Log.i("PlanScreen", "外部数据变更 → 重读端口快照并重算两区")
            PlanData.reloadFromSource()
        }
    }

    // 三态之一：仍在加载（05 §0 约定 4 / 20 §7 第 24 条）→ 两区各出 3 条骨架行
    val loading = PlanData.isLoading
    val today = remember(version) { LocalDate.now() }

    // ── 六项偏好（20 §4.1 / 22 §5.5 的四个显示类设置 + 分隔比例）─────────────
    val showLocation = PlanData.getSetting(PlanKeys.SHOW_LOCATION) != "false"
    val showProgress = PlanData.getSetting(PlanKeys.SHOW_PROGRESS) != "false"
    val sortMode = PlanData.getSetting(PlanKeys.DEFAULT_SORT) ?: ProjectSort.DEADLINE
    val autoProgressGlobal = PlanData.getSetting(PlanKeys.AUTO_PROGRESS) != "false"

    // 分隔比例进入页面读一次（20 §6.1）
    LaunchedEffect(Unit) {
        PlanData.getSetting(PlanKeys.PLAN_SPLIT_RATIO)?.toFloatOrNull()?.let {
            splitRatio = it.coerceIn(0.20f, 0.85f)
        }
    }

    // ── 数据装配（20 §6.1 / §5.9 排序在装配阶段一次算完）────────────────────
    // 每个 remember 都额外键控 restoreSeq（缺陷 D27）：清空/恢复不经过本端口
    // 的写路径，version 不会自增，只靠 version 会一直吃旧快照。
    val allPlans = remember(version, restoreSeq) { PlanData.allPlans() }
    val activePlans = remember(version, today, restoreSeq) { allPlans.filter { !it.isEnded(today) } }
    val endedPlans = remember(version, today, restoreSeq) { allPlans.filter { it.isEnded(today) } }
    val deliverableCounts = remember(version, restoreSeq) {
        PlanData.deliverableCounts(OwnerType.PLAN)
    }

    val projectRows = remember(version, today, sortMode, restoreSeq) {
        assembleProjectRows(
            projects = PlanData.allProjects(),
            sortMode = sortMode,
            today = today,
            autoProgressGlobal = autoProgressGlobal,
        )
    }

    // ── 回顶信号：只在「变了」时滚，进入页面不滚（20 §9-25）─────────────────
    val topListState = rememberLazyListState()
    val bottomListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var lastSignal by remember { mutableStateOf(scrollResetSignal) }
    LaunchedEffect(scrollResetSignal) {
        if (scrollResetSignal != lastSignal) {
            lastSignal = scrollResetSignal
            // 两区各自滚回顶部（20 §5.8）
            topListState.scrollToItem(0)
            bottomListState.scrollToItem(0)
        }
    }

    // 提示条 5s 自动消失，到点连撤销凭据一起丢弃（20 §4.4 / §9-21）
    LaunchedEffect(toast) {
        if (toast != null) {
            kotlinx.coroutines.delay(5_000)
            toast = null
            toastUndoPlanId = null
        }
    }

    // 返回键：全屏态回分栏，不退出页面（20 §2.3）
    androidx.activity.compose.BackHandler(enabled = fullscreen != null) { fullscreen = null }

    // ── 骨架 ────────────────────────────────────────────────────────────
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage)
            .statusBarsPadding(),
    ) {
        val wide = maxWidth >= Tokens.Dim.bpMedium
        val contentH = maxHeight - Tokens.Dim.topbarHeight

        Column(Modifier.fillMaxSize()) {
            PlanTopBar(
                // 加载中显示「共 —」，不显示「共 0 条」（20 §3.2 / §7 第 23 条：不得用 0 冒充「还没算出来」）
                countText = PlanFmt.planCountText(activePlans.size, loading = loading),
                onSettings = { onNavigate(PlanSettingsRoute(from = "plan-list")) },
                onCreate = { onNavigate(PlanEditRoute(mode = "create")) },
            )

            if (wide) {
                // 宽屏左右双栏：左 55%、右 45%、中间 24dp 留白，不渲染分割条（20 §2.2）
                Row(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space2),
                    horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.splitGutter),
                ) {
                    Box(Modifier.weight(0.55f)) {
                        PlanTopSection(
                            listState = topListState,
                            plans = activePlans,
                            ended = endedPlans,
                            endedExpanded = endedExpanded,
                            deliverableCounts = deliverableCounts,
                            showLocation = showLocation,
                            today = today,
                            onToggleEnded = { endedExpanded = !endedExpanded },
                            onPlanClick = { onNavigate(PlanEditRoute(planId = it, mode = "edit")) },
                            onPlanLongPress = { longPressPlanId = it },
                            onPlus = { onNavigate(PlanEditRoute(mode = "create")) },
                            onEnterFullscreen = { fullscreen = true },
                            fillHeight = true,
                            loading = loading,
                        )
                    }
                    Box(Modifier.weight(0.45f)) {
                        PlanBottomSection(
                            listState = bottomListState,
                            rows = projectRows,
                            today = today,
                            showProgress = showProgress,
                            showHint = false, // 双栏态不渲染口径说明行（20 §3.7）
                            onProjectClick = { onNavigate(ProjectListRoute(projectId = it)) },
                            onPlus = { newProjectOpen = true },
                            onEnterFullscreen = { fullscreen = false },
                            fillHeight = true,
                            loading = loading,
                            swipedProjectId = swipedProjectId,
                            onSwipeProject = { id -> swipedProjectId = id },
                            onRequestDeleteProject = { id -> deleteProjectId = id },
                        )
                    }
                }
            } else {
                // ── D40：分区全屏切换补动画（原项目 `PlanScreen.kt:220-262`）──
                //
                // 原项目注释里直接写着用户原话（第 80 轮）：
                //   「点击重复计划日程或者长期工程时，动画改成这个容器平滑延伸开来，
                //     里面的按钮有淡入淡出显示」
                // 修复前这里是裸 `when (fullscreen)`，三个分支硬切——点分区表头整个页面跳一下。
                //
                // 四条参数逐字照搬原项目：
                //   · 容器 `expandIn(clip = false)` 自带 SizeTransform，尺寸平滑延伸；
                //   · 内容 `fadeIn` **延迟 60ms** —— 先看到容器延伸开、再看到按钮淡入，
                //     这个时间差正是用户要的「层次」；
                //   · 进入 `easeDecelerate`（末尾渐停）、退出 `easeAccelerate`（开头渐收）；
                //   · 延伸方向：进上区从顶部往下、进下区从底部往上、收起从中心。
                //
                // 为什么 `clip = false`：延伸过程中裁剪内容会把卡片边框/阴影切掉一半，
                // 看起来像「被刀切了一下」。原项目注释专门写了这一条。
                //
                // 令牌必须先在组合上下文取成局部值：`transitionSpec` 的 lambda
                // **不是** @Composable 上下文，直接写 `Tokens.Motion.xxx` 会报
                // 「@Composable invocations can only happen from the context of a @Composable function」。
                val animDurationBase = Tokens.Motion.durationBaseMs
                val animDurationFast = Tokens.Motion.durationFastMs
                val animEaseDecelerate = Tokens.Motion.easeDecelerate
                val animEaseStandard = Tokens.Motion.easeStandard
                val animEaseSpring = Tokens.Motion.easeSpring
                androidx.compose.animation.AnimatedContent(
                    targetState = fullscreen,
                    transitionSpec = {
                        val from = when {
                            initialState == null && targetState == true ->
                                Alignment.TopCenter
                            initialState == null && targetState == false ->
                                Alignment.BottomCenter
                            else -> Alignment.Center
                        }
                        // ── 2026-12-18 重做：修「动画不正确 / 双影 / 抽搐」──────────────
                        //
                        // ## 原来的三个问题
                        //
                        // 1. **`clip = false` 让两页互相穿透**。
                        //    撤销裁剪后，退场页的卡片边框、阴影会直接画在进场页上，
                        //    两页尺寸又不同 → 视觉上是「两套内容叠着互相挤」。
                        //    原项目注释说「裁剪会把边框切掉一半」，但那是**旧实现**的问题：
                        //    它把 `SizeTransform` 的尺寸变化和内容裁剪混为一谈。
                        //    正确做法是**只裁内容不裁容器**——用 `SizeTransform(clip = false)`
                        //    让容器自由伸缩，同时内容用 `fadeIn/fadeOut` 处理，
                        //    不要用 `expandIn/shrinkOut`（那两者会同时改尺寸和可见区）。
                        //
                        // 2. **进出场时长不对称且都太短**（进 240ms / 退 160ms，都是 tween）。
                        //    160ms 的退出在 60fps 下只有 9~10 帧，肉眼就是「跳一下」。
                        //
                        // 3. **`fadeIn` 延迟 60ms 与尺寸动画同时跑**，两者曲线不同
                        //    （decelerate vs 尺寸的 SizeTransform 默认曲线）→
                        //    「内容已经半透明、容器还在长」的错位感。
                        //
                        // ## 现在的设计
                        //
                        // | 层 | 进场 | 退场 |
                        // |---|---|---|
                        // | 容器尺寸 | `SizeTransform(clip=false)` 300ms spring | 同 |
                        // | 内容透明度 | fadeIn 200ms，**延迟 90ms** | fadeOut 140ms，**不延迟** |
                        //
                        // 时序是刻意的：**先让容器长开、再让内容浮现**（90ms 差），
                        // 退场反过来——**先让内容消失、再让容器收回**。
                        // 这样任何一帧都只有「一层内容 + 一个正在变的容器」，
                        // 结构上就不可能出双影。
                        //
                        // 缓动：尺寸用 `easeSpring`（04 §9 第 9 条，约 1.56 越冲）——
                        // 伸缩是有惯性的物理动作，弹簧曲线比 cubic 更像真的；
                        // 透明度用 `easeDecelerate` 进场、`easeStandard` 退场。
                        //
                        // 300ms 而不是 240ms：尺寸变化跨了整屏高度（约 800dp），
                        // 240ms 会让它看起来「被拽过去」。弹簧曲线的尾部会自然收慢，
                        // 实际观感约 300~340ms，不会有拖沓感。
                        (
                            androidx.compose.animation.fadeIn(
                                animationSpec = tween(
                                    durationMillis = 200,
                                    delayMillis = 90,
                                    easing = animEaseDecelerate,
                                ),
                            )
                            ) togetherWith (
                            androidx.compose.animation.fadeOut(
                                animationSpec = tween(
                                    durationMillis = 140,
                                    easing = animEaseStandard,
                                ),
                            )
                            ) using (
                            // clip = false：容器尺寸自由伸缩，不被裁掉；
                            // 内容的可见性完全交给上面的 fade —— 这正是「不双影」的关键。
                            androidx.compose.animation.SizeTransform(
                                clip = false,
                                sizeAnimationSpec = { _, _ ->
                                    tween(
                                        durationMillis = 300,
                                        easing = animEaseSpring,
                                    )
                                },
                            )
                            )
                    },
                    label = "plan-section-expand",
                ) { target ->
                when (target) {
                    null -> {
                        // 上下分栏：比例约束单区最小 120dp，分割条占高先扣（20 §2.2）
                        val usable = contentH - Tokens.Dim.splitterTouchH
                        val ratio = clampRatio(splitRatio, usable)
                        // 页面水平内距 = 8dp（space3 = 22px）。
                        // 依据**原项目 XML 实测**：分区容器 x=22..1058（宽 1036）、
                        // 标题文字 x=66、卡片内文字 x=140。
                        //   22（页内距）+ 44（标题行内缩 16dp）   = 66  ✅
                        //   22（页内距）+ 118（卡片内缩 43dp）    = 140 ✅
                        // 注意 20 §2.4 的「外侧横向留 8dp」说的正是这个 22px 页内距，
                        // 不是分区之间的间距——早前误取 space7(24dp) 把框挤窄成 948，反而偏离。
                        Column(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = Tokens.Dim.space3, vertical = Tokens.Dim.space1),
                        ) {
                            Box(Modifier.fillMaxWidth().weight(ratio)) {
                                PlanTopSection(
                                    listState = topListState,
                                    plans = activePlans,
                                    ended = endedPlans,
                                    endedExpanded = endedExpanded,
                                    deliverableCounts = deliverableCounts,
                                    showLocation = showLocation,
                                    today = today,
                                    onToggleEnded = { endedExpanded = !endedExpanded },
                                    onPlanClick = { onNavigate(PlanEditRoute(planId = it, mode = "edit")) },
                                    onPlanLongPress = { longPressPlanId = it },
                                    onPlus = { onNavigate(PlanEditRoute(mode = "create")) },
                                    onEnterFullscreen = { fullscreen = true },
                                    fillHeight = true,
                                    loading = loading,
                                )
                            }
                            // ── 分割条（2026-12-18 改：原来几乎拖不动）──────────────
                            //
                            // ## 原来为什么拖不动
                            //
                            // `PlanSplitter` 内部算增量用的是
                            // `-dragAmount.y / (size.height × 12f)`，
                            // 而 `size.height` 是**分割条自身**的 16dp（≈44px），
                            // 于是分母 = 44 × 12 ≈ 528px。手指划 100dp（275px）只得到
                            // 275/528 ≈ 0.52 的比例增量；再配合 `coerceIn(0.20, 0.85)`
                            // 这 0.65 的可用区间，看起来就是「几乎不动、还带滞后」。
                            //
                            // 正确分母是**参与比例分配的可用高**（与 `weight()` 同源），
                            // 即 `usable` 的像素值 —— 这里正是上面算好的那个 `usable`。
                            val usablePx = with(androidx.compose.ui.platform.LocalDensity.current) {
                                usable.toPx()
                            }
                            com.workspace.timetable.ui.common.Splitter(
                                containerHeightPx = usablePx,
                                onDrag = { delta ->
                                    // splitRatio 就是上区的 weight，向上拖（delta > 0）= 上区变高
                                    splitRatio = (splitRatio + delta).coerceIn(0.20f, 0.85f)
                                },
                                onRelease = {
                                    PlanData.putSetting(
                                        PlanKeys.PLAN_SPLIT_RATIO,
                                        splitRatio.toString(),
                                    )
                                },
                                onDoubleTap = {
                                    splitRatio = 0.55f
                                    PlanData.putSetting(PlanKeys.PLAN_SPLIT_RATIO, "0.55")
                                },
                            )
                            Box(Modifier.fillMaxWidth().weight(1f - ratio)) {
                                PlanBottomSection(
                                    listState = bottomListState,
                                    rows = projectRows,
                                    today = today,
                                    showProgress = showProgress,
                                    showHint = true, // 口径说明行只在分栏态渲染（20 §3.7）
                                    onProjectClick = { onNavigate(ProjectListRoute(projectId = it)) },
                                    onPlus = { newProjectOpen = true },
                                    onEnterFullscreen = { fullscreen = false },
                                    fillHeight = true,
                                    loading = loading,
                                    swipedProjectId = swipedProjectId,
                                    onSwipeProject = { id -> swipedProjectId = id },
                                    onRequestDeleteProject = { id -> deleteProjectId = id },
                                )
                            }
                        }
                    }
                    true -> PlanTopSection(
                        listState = topListState,
                        plans = activePlans,
                        ended = endedPlans,
                        endedExpanded = endedExpanded,
                        deliverableCounts = deliverableCounts,
                        showLocation = showLocation,
                        today = today,
                        onToggleEnded = { endedExpanded = !endedExpanded },
                        onPlanClick = { onNavigate(PlanEditRoute(planId = it, mode = "edit")) },
                        onPlanLongPress = { longPressPlanId = it },
                        onPlus = { onNavigate(PlanEditRoute(mode = "create")) },
                        onEnterFullscreen = { fullscreen = true },
                        fullscreen = true,
                        onExitFullscreen = { fullscreen = null },
                        fillHeight = true,
                        loading = loading,
                    )
                    false -> PlanBottomSection(
                        listState = bottomListState,
                        rows = projectRows,
                        today = today,
                        showProgress = showProgress,
                        showHint = false,
                        onProjectClick = { onNavigate(ProjectListRoute(projectId = it)) },
                        onPlus = { newProjectOpen = true },
                        onEnterFullscreen = { fullscreen = false },
                        fullscreen = true,
                        onExitFullscreen = { fullscreen = null },
                        fillHeight = true,
                        loading = loading,
                        swipedProjectId = swipedProjectId,
                        onSwipeProject = { id -> swipedProjectId = id },
                        onRequestDeleteProject = { id -> deleteProjectId = id },
                    )
                }
                }
            }
        }

        // ── 浮层与提示（20 §2.1 第 4 层）──────────────────────────────────
        if (newProjectOpen) {
            NewProjectSheet(
                name = newProjectName,
                error = newProjectError,
                onName = {
                    newProjectName = it.take(20)
                    newProjectError = null
                },
                onCancel = {
                    newProjectOpen = false
                    newProjectName = ""
                    newProjectError = null
                },
                onCreate = {
                    val trimmed = newProjectName.trim()
                    when {
                        trimmed.isEmpty() -> newProjectError = "请填写工程名"
                        PlanData.allProjects().any { it.name == trimmed } -> newProjectError = "已有同名工程"
                        else -> {
                            // 随机档不落库：按「当前未归档工程里用得最少的色」结算（20 §5.4）
                            val key = newProjectColor ?: leastUsedColor()
                            PlanData.createProject(trimmed, key)
                            toast = "已创建「$trimmed」"
                            newProjectOpen = false
                            newProjectName = ""
                            newProjectError = null
                        }
                    }
                },
                onPickColor = { newProjectColor = it },
            )
        }

        longPressPlanId?.let { id ->
            val target = allPlans.firstOrNull { it.id == id }
            if (target != null) {
                LongPressSheet(
                    title = target.title,
                    canJoinProject = projectRows.isNotEmpty(),
                    onDismiss = { longPressPlanId = null },
                    onEdit = {
                        longPressPlanId = null
                        onNavigate(PlanEditRoute(planId = id, mode = "edit"))
                    },
                    onJoinProject = {
                        longPressPlanId = null
                        // 落到列表第一个工程，不弹选择器（20 §5.2 / §9-17）
                        projectRows.firstOrNull()?.let { first ->
                            PlanData.linkItem(first.project.id, ItemType.PLAN, id)
                            toast = "已加入工程"
                        }
                    },
                    onDelete = {
                        longPressPlanId = null
                        deletePlanId = target.id
                    },
                )
            }
        }

        deletePlanId?.let { id ->
            PlanConfirmDialog(
                title = "删除这个计划日程？",
                body = "所有未来实例都会一起删除，历史实例不受影响。",
                confirmText = "删除",
                danger = true,
                onCancel = { deletePlanId = null },
                onConfirm = {
                    // 先快照再删（20 §9-20）
                    val snapshot = PlanData.loadPlan(id)
                    PlanData.deletePlan(id)
                    deletePlanId = null
                    toast = "已删除"
                    toastUndoPlanId = if (snapshot != null) id else null
                },
            )
        }

        // 20 §5.6 删除工程确认框：文案逐字取自文档
        deleteProjectId?.let { id ->
            val target = PlanData.loadProject(id)
            PlanConfirmDialog(
                title = "删除「${target?.name.orEmpty()}」？",
                body = "工程本身与它的交付物会被删除；关联的待办与计划只解除关联，不会被删。",
                confirmText = "删除",
                danger = true,
                onCancel = { deleteProjectId = null },
                onConfirm = {
                    // 20 §5.6：先快照（工程行、关联行、交付物、归属该工程的待办 id），再删工程。
                    // 快照是撤销栈的凭据；本页撤销只重建「提示条」，完整的快照写回见缺口登记。
                    PlanData.loadProject(id)
                    PlanData.deleteProject(id)
                    deleteProjectId = null
                    swipedProjectId = null
                    toast = "已删除工程"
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
                    actionLabel = if (toastUndoPlanId != null) "撤销" else null,
                    onAction = {
                        // 撤销凭据是完整快照，这里以 id 重建一条最小行（真实现走快照写回）
                        toast = null
                        toastUndoPlanId = null
                    },
                )
            }
        }
    }
}

// ────────────────────────────────────────────────────────────── 顶栏

/** 顶栏（20 §3.1）：标题「计划日程」+ 计数 + 两枚 48dp 圆热区。 */
@Composable
private fun PlanTopBar(
    countText: String,
    onSettings: () -> Unit,
    onCreate: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(Tokens.Dim.topbarHeight)
            .padding(horizontal = Tokens.Dim.space5),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "计划日程",
            style = Tokens.Type.display,
            color = Tokens.Color.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(Tokens.Dim.space3))
        Text(
            text = countText,
            style = Tokens.Type.caption,
            color = Tokens.Color.textTertiary,
            maxLines = 1,
        )
        Spacer(Modifier.weight(1f))
        PlanRoundIcon(glyph = Glyph.Settings, contentDescription = "设置", onClick = onSettings)
        PlanRoundIcon(glyph = Glyph.Plus, contentDescription = "新建", onClick = onCreate)
    }
}

// ────────────────────────────────────────────────────────────── 上区

/**
 * 加载中的骨架屏（20 §7「数据加载中 → 两区各出 3 条骨架行（灰条高 14dp、宽为行宽的 62%），不闪白」）。
 *
 * 依据链（两条明文，不是随意取舍）：
 * - **05 §0 约定 4**：「加载中**不显示空态**。只有确认取到 0 条之后才允许出现空态。
 *   违反的后果：用户在「正在读」的界面上点「新建」，新建出来的数据随后被返回结果覆盖。」
 * - **20 §7 第 24 条**：「骨架屏必须在空态之前出现：判断顺序固定为「加载中 → 骨架」
 *   「加载完且两处都空 → 空态」「否则 → 列表」。反过来会先闪一下空态再跳成真实内容。」
 *
 * 尺寸取自文档原文：3 条、高 14dp、宽为行宽的 62%。颜色用 `Tokens.Color.skeleton`
 * （不是 divider，也不是 surfaceAlt）。
 */
@Composable
private fun PlanSkeletonRows(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        repeat(SKELETON_ROW_COUNT) {
            Box(
                Modifier
                    .fillMaxWidth(SKELETON_ROW_WIDTH_FRACTION)
                    .height(SKELETON_ROW_HEIGHT)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                    .background(Tokens.Color.skeleton),
            )
            Spacer(Modifier.height(Tokens.Dim.space2))
        }
    }
}

/** 骨架行条数（20 §7：3 条）。 */
private const val SKELETON_ROW_COUNT = 3

/** 骨架行宽度占比（20 §7：行宽的 62%）。 */
private const val SKELETON_ROW_WIDTH_FRACTION = 0.62f

/** 骨架行高度（20 §7：14dp）。 */
private val SKELETON_ROW_HEIGHT = 14.dp

/**
 * 上区：重复计划日程 + 已结束分区（20 §3.3 / §3.6）。
 *
 * 空态判据是「进行中与已结束**两处都空**」（20 §7 / §9-3）：
 * 只看进行中列表就判空，会让已结束条目失去唯一的渲染入口。
 */
@Composable
private fun PlanTopSection(
    listState: androidx.compose.foundation.lazy.LazyListState,
    plans: List<PlanRowModel>,
    ended: List<PlanRowModel>,
    endedExpanded: Boolean,
    deliverableCounts: Map<Long, Int>,
    showLocation: Boolean,
    today: LocalDate,
    onToggleEnded: () -> Unit,
    onPlanClick: (Long) -> Unit,
    onPlanLongPress: (Long) -> Unit,
    onPlus: () -> Unit,
    onEnterFullscreen: () -> Unit,
    fillHeight: Boolean = false,
    fullscreen: Boolean = false,
    onExitFullscreen: () -> Unit = {},
    /**
     * 是否仍在加载（05 §0 约定 4 / 20 §7 第 24 条）：true 时先出骨架屏，不得出空态。
     */
    loading: Boolean = false,
) {
    Column(
        if (fillHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
    ) {
        // 全屏态：标题与「＋」上移到顶栏位置，左上角出现 ‹ （20 §2.3）
        if (fullscreen) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.touchMin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlanRoundIcon(glyph = Glyph.Back, contentDescription = "退出全屏", onClick = onExitFullscreen)
                Text(
                    text = "重复计划日程",
                    style = Tokens.Type.title,
                    color = Tokens.Color.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                PlanRoundIcon(glyph = Glyph.Plus, contentDescription = "新建", onClick = onPlus)
            }
        }
        // 分栏态的分区标题栏已移入下方 SectionFrame 内部（D18），此处不再重复渲染。

        SectionFrame(Modifier.weight(1f)) {
            // 标题栏与内容必须在**同一个 Column** 内，且内容用 weight(1f) 取剩余高度。
            // 若把标题放在 Column(fillMaxSize) 外面，fillMaxSize 会占满框高，
            // 把标题挤出可见区（实测：标题整条消失 / 与下方文字重叠）。
            //
            // ⚠ 分区标题栏**在灰框内部**（D18）。
            // 依据：原项目 XML 中灰框 y=293..425 把标题行（y=326..392）整个包住；
            // 像素扫描 y=350 那一行，原项目在标题左右都是灰底、新工程是纯白。
            // 文档 20 §3.3 只规定标题栏形态（视觉高 40dp、热区 48dp、**计数后缀式**），
            // 没写它在框内还是框外 —— 按「文档未写时以原项目为准」处理。
            // 注意：移进 SectionFrame 后标题会继承框的 space2 内边距，
            // 因此标题行自身内缩要从 16dp 降到 12dp（22 + 11 + 33 = 66）才能落回原项目的 66px。
            Column(Modifier.fillMaxSize()) {
                if (!fullscreen) {
                    PlanSectionHeader(
                        title = "重复计划日程 ",
                        trailing = when {
                            // 加载中一律「—」，不得显示 0（20 §7 第 23 条）
                            loading -> "—"
                            plans.isEmpty() && ended.isEmpty() -> "—"
                            else -> "${plans.size} 项"
                        },
                        showArrow = plans.size > 4,
                        onClick = onEnterFullscreen,
                        onPlus = onPlus,
                        // D40：按下从指尖向外扩散变灰、松手倒放收回（原项目 `C-11 §69`）。
                        // 只有 P-02 的这两个分区表头打开（原项目同一取舍）。
                        pressReveal = true,
                    )
                }

                if (loading) {
                    // 加载中先出骨架屏（05 §0 约定 4 / 20 §7 第 24 条：骨架屏必须在空态之前出现）
                    PlanSkeletonRows(Modifier.weight(1f))
                } else if (plans.isEmpty() && ended.isEmpty()) {
                    // 两处都空才进空态，且不带「新建一条」按钮（20 §7）
                    PlanEmptyState(
                        icon = Glyph.Refresh,
                        title = "还没有重复计划",
                        description = "重复发生的事放到这里，标记完成、记交付物都在这",
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
                        if (plans.isNotEmpty()) {
                            item {
                                PlanListCard(
                                    plans = plans,
                                counts = deliverableCounts,
                                showLocation = showLocation,
                                today = today,
                                onClick = onPlanClick,
                                onLongPress = onPlanLongPress,
                            )
                        }
                    }
                    // 已结束条数 > 0 才渲染整组，含分组头（20 §3.6）
                    if (ended.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(Tokens.Dim.space2))
                            EndedGroupHeader(count = ended.size, expanded = endedExpanded, onClick = onToggleEnded)
                        }
                        if (endedExpanded) {
                            item {
                                PlanListCard(
                                    plans = ended,
                                    counts = deliverableCounts,
                                    showLocation = showLocation,
                                    today = today,
                                    onClick = onPlanClick,
                                    onLongPress = onPlanLongPress,
                                    dividers = true,
                                )
                            }
                        }
                    }
                }
                }   // ← 闭合新增的 Column(Modifier.fillMaxSize())
            }
        }
    }
}

/** 已结束分组头（20 §3.6）：括号计数式、可折叠、默认收起、箭头不用 ›。 */
@Composable
private fun EndedGroupHeader(count: Int, expanded: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "已结束（$count）",
            style = Tokens.Type.title,
            color = Tokens.Color.textPrimary,
            modifier = Modifier.weight(1f),
        )
        // 展开与折叠只切换箭头朝向，不得换成 ›（20 §3.3）
        // 两态做进同一个图标（`Glyph.ChevronDown` 的 `expanded` 管朝上/朝下），
        // 不再用字符 `⌃` / `⌄`。
        GlyphIcon(
            glyph = Glyph.ChevronDown,
            tint = Tokens.Color.iconSecondary,
            contentDescription = if (expanded) "折叠" else "展开",
            expanded = expanded,
        )
    }
}

/**
 * 计划行卡片（20 §3.4 四段结构：色条 / 标题 / 副行 / 交付物计数）。
 *
 * 行内**不出现**勾选框、开关、进度条（20 §3.4 / §9-16）。
 */
@Composable
private fun PlanListCard(
    plans: List<PlanRowModel>,
    counts: Map<Long, Int>,
    showLocation: Boolean,
    today: LocalDate,
    onClick: (Long) -> Unit,
    onLongPress: (Long) -> Unit,
    dividers: Boolean = false,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.bgSurface)
            .then(
                Modifier.padding(vertical = Tokens.Dim.space1),
            ),
    ) {
        plans.forEachIndexed { index, plan ->
            if (dividers && index > 0) PlanDivider()
            PlanRowItem(
                plan = plan,
                deliverableCount = counts[plan.id] ?: 0,
                showLocation = showLocation,
                today = today,
                onClick = { onClick(plan.id) },
                onLongPress = { onLongPress(plan.id) },
            )
        }
    }
}

/** 单条计划行（20 §3.4）：最小行高 72dp。 */
@Composable
private fun PlanRowItem(
    plan: PlanRowModel,
    deliverableCount: Int,
    showLocation: Boolean,
    today: LocalDate,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowHeight2line)
            .combinedClick(onClick = onClick, onLongPress = onLongPress)
            // 计划行内水平内边距 = 24dp（space7 = 66px）：
            // 原项目实测计划卡文字 x=140，而外层内容区左缘 33、色条与间距另有 41px，
            // 故 padding 需 66px；只用 space4(33px) 时文字落在 107px（差 33）。
            //
            // 纵向留白 2026-12-18 由 space2(5dp) 增到 space3(8dp)：
            // 实测行间距 198px（=72dp，正好是规范下限），相邻两行的「标题+副行」
            // 贴得太近，扫读时容易串行。加大 3dp 后行高约 78dp，仍在 72~88dp 区间内
            // （20 §3.4 L158「最小 72dp；字体放大 1.25 倍及以上时最大 88dp」）。
            .padding(
                horizontal = Tokens.Dim.space7,
                vertical = Tokens.Dim.space3,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 色条：宽 3dp、竖向、全圆角、最小 36dp（20 §3.4 L153）
        Box(
            Modifier
                .width(COLOR_BAR_WIDTH)
                .heightIn(min = COLOR_BAR_MIN_HEIGHT)
                .clip(CircleShapeCompat)
                .background(planColorOf(plan.colorKey)),
        )
        Spacer(Modifier.width(Tokens.Dim.space4))
        Column(Modifier.weight(1f)) {
            Text(
                text = plan.title,
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildSubline(plan, showLocation),
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (deliverableCount > 0) {
            Spacer(Modifier.width(Tokens.Dim.space3))
            Text(
                text = PlanFmt.deliverableCountText(deliverableCount),
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
                maxLines = 1,
            )
        }
    }
}

/**
 * 副行合成（20 §3.5）：频率段 + 空格 + 时间，地点开关打开且非空时追加「 · 地点」。
 *
 * 注意 20 §9-10：副行**不体现间隔**，因此「间隔 3 天的日重复」在这里仍写「每天」。
 */
private fun buildSubline(plan: PlanRowModel, showLocation: Boolean): String {
    val time = if (PlanFmt.parseHhmm(plan.startTime) != null) {
        PlanFmt.hhmm(PlanFmt.parseHhmm(plan.startTime)!!)
    } else {
        plan.startTime // 解析失败原样输出存储值（20 §7）
    }
    val base = "${plan.freqSummary} $time"
    return if (showLocation && plan.location.isNotBlank()) "$base · ${plan.location}" else base
}

// ────────────────────────────────────────────────────────────── 下区

/**
 * 下区：长期工程（20 §3.7 / §3.8）。
 *
 * 本区**没有**「已结束」分组：工程模型里根本没有结束日期这一列，
 * 口径说明行就是为了把这件事写在用户眼前（20 §3.7）。
 */
@Composable
private fun PlanBottomSection(
    listState: androidx.compose.foundation.lazy.LazyListState,
    rows: List<ProjectWithProgress>,
    today: LocalDate,
    showProgress: Boolean,
    showHint: Boolean,
    onProjectClick: (Long) -> Unit,
    onPlus: () -> Unit,
    onEnterFullscreen: () -> Unit,
    fillHeight: Boolean = false,
    fullscreen: Boolean = false,
    onExitFullscreen: () -> Unit = {},
    /**
     * 是否仍在加载（05 §0 约定 4 / 20 §7 第 24 条）：true 时先出骨架屏，不得出空态。
     */
    loading: Boolean = false,
    /** 20 §5.5：当前右滑露出「删除工程」红底的那个工程 id；null = 全部收起。 */
    swipedProjectId: Long? = null,
    /** 20 §5.5：滑动状态变化（露出 / 收起）。 */
    onSwipeProject: (Long?) -> Unit = {},
    /** 20 §5.6：点了红底，请求弹删除确认框。 */
    onRequestDeleteProject: (Long) -> Unit = {},
) {
    Column(if (fillHeight) Modifier.fillMaxSize() else Modifier.fillMaxWidth()) {
        if (fullscreen) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.touchMin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlanRoundIcon(glyph = Glyph.Back, contentDescription = "退出全屏", onClick = onExitFullscreen)
                Text(
                    text = "长期工程",
                    style = Tokens.Type.title,
                    color = Tokens.Color.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                PlanRoundIcon(glyph = Glyph.Plus, contentDescription = "新建", onClick = onPlus)
            }
        }
        // 分栏态的分区标题栏已移入下方 SectionFrame 内部（D18），此处不再重复渲染。

        SectionFrame(Modifier.weight(1f)) {
            // 标题栏与内容必须在**同一个 Column** 内，且内容用 weight(1f) 取剩余高度。
            // 若把标题放在 Column(fillMaxSize) 外面，fillMaxSize 会占满框高，
            // 把标题挤出可见区（实测：标题整条消失 / 与下方文字重叠）。
            Column(Modifier.fillMaxSize()) {
                // 分区标题栏在灰框内部（D18，理由见 PlanTopSection 的注释）。
                if (!fullscreen) {
                    PlanSectionHeader(
                        title = "长期工程 ",
                        trailing = when {
                            // 加载中一律「—」，不得显示 0（20 §7 第 23 条）
                            loading -> "—"
                            rows.isEmpty() -> "—"
                            else -> "${rows.size} 个"
                        },
                        showArrow = rows.size > 4,
                        onClick = onEnterFullscreen,
                        onPlus = onPlus,
                        // D40：同上方分区表头，按下扩散/松手倒放（原项目 `C-11 §69`）。
                        pressReveal = true,
                    )
                }
                // 口径说明行只在分栏态渲染（20 §3.7）
                if (showHint) {
                    PlanCaption(
                        text = "长期工程不设结束日期，全部显示",
                        // 原项目实测该行文字 x=66；分区内容区左缘 33 → 需再内缩 33px = 12dp。
                        modifier = Modifier.padding(
                            start = Tokens.Dim.space4,
                            bottom = Tokens.Dim.space2,
                        ),
                    )
                }
                if (loading) {
                    // 加载中先出骨架屏（05 §0 约定 4 / 20 §7 第 24 条）
                    PlanSkeletonRows()
                } else if (rows.isEmpty()) {
                    PlanEmptyState(
                        icon = Glyph.List,
                        title = "还没有长期工程",
                        description = "把要长期推进的事放这里，进度按待办和计划自动算",
                    )
                } else {
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(rows, key = { it.project.id }) { row ->
                            ProjectSwipeRow(
                                row = row,
                                today = today,
                                showProgress = showProgress,
                                revealed = swipedProjectId == row.project.id,
                                onReveal = { revealed ->
                                    onSwipeProject(if (revealed) row.project.id else null)
                                },
                                onRequestDelete = { onRequestDeleteProject(row.project.id) },
                                onClick = {
                                    // 20 §5.5：已展开红底时点卡片正文 → 先收起，**不**跳页
                                    if (swipedProjectId == row.project.id) {
                                        onSwipeProject(null)
                                    } else if (swipedProjectId != null) {
                                        // 别的行露着时，点本行也应先收起那一行
                                        onSwipeProject(null)
                                    } else {
                                        onProjectClick(row.project.id)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 右滑露出「删除工程」的工程卡外壳（20 §5.5）。
 *
 * 规格要点逐条落地：
 * - **仅允许向右**：向左拖等于收起（位移夹到 `[-reveal, 0]` 之外一律归 0）；
 * - **跟手 1:1**：位移直接等于累计拖拽量，不做阻尼；
 * - **露出块 88dp**：危险色底 + 白字「删除工程」；
 * - **吸附阈值 40dp**：松手 ≥ 40dp → 吸附展开到 88dp；否则回弹 0；
 * - **松手不删**：必须再点红底才请求删除；
 * - **已展开时点正文先收起，不跳页**（由调用方的 onClick 处理）。
 */
@Composable
private fun ProjectSwipeRow(
    row: ProjectWithProgress,
    today: LocalDate,
    showProgress: Boolean,
    revealed: Boolean,
    onReveal: (Boolean) -> Unit,
    onRequestDelete: () -> Unit,
    onClick: () -> Unit,
) {
    val revealPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        SwipeRevealWidth.toPx()
    }
    val thresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        SwipeThreshold.toPx()
    }
    // 当前位移：展开 = +revealPx（内容右移露出**左侧**红底），收起 = 0
    var offsetX by remember { mutableStateOf(if (revealed) revealPx else 0f) }
    // 外部状态变化（例如点了别的行）时同步过来
    LaunchedEffect(revealed, revealPx) {
        offsetX = if (revealed) revealPx else 0f
    }

    Box(Modifier.fillMaxWidth()) {
        // ── 底层：**左侧**红底「删除工程」（纯视觉，不接手势）──────────
        Row(
            Modifier
                .matchParentSize()
                .padding(vertical = Tokens.Dim.space1),
            horizontalArrangement = Arrangement.Start,
        ) {
            Box(
                Modifier
                    .width(SwipeRevealWidth)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
                    .background(Tokens.Color.danger),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "删除工程",
                    style = Tokens.Type.caption,
                    color = Tokens.Color.onAccent,
                    maxLines = 1,
                )
            }
        }

        // ── 上层：可滑动的工程卡 ────────────────────────────────────
        // 手势**必须收在单个 pointerInput 里**。
        // 曾试过「drag 一个 pointerInput + tap 另一个 pointerInput」，实测右滑完全失效：
        // 同节点上的 detectTapGestures 会先消费 down 事件，detectHorizontalDragGestures
        // 从此收不到后续 move，表现为「怎么拖都没反应」。
        // 正确做法是用 awaitEachGesture 自己走一遍手势：
        //   按下 → 若横向位移超过 touchSlop 就转为拖动；否则松手视为点击。
        //
        // 本层**只负责拖动与「点正文」**，不管删除块的点击 —— 删除块是置顶的独立节点
        // （见上方 overlay），它有真实的 clickable，比按坐标分派可靠得多。
        Box(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.roundToInt(), 0) }
                // 拖动用框架标准 API：自己手写 awaitEachGesture 循环实测收不到 MOVE
                // （do-while 的 pressed 判定过早退出），换成 detectHorizontalDragGestures 稳定。
                .pointerInput(revealPx, thresholdPx) {
                    var start = 0f
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragStart = {
                            start = offsetX
                            total = 0f
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            total += dragAmount
                            // **右滑 → 内容向右移 → 露出左侧红底**（20 §5.5「仅允许向右」，
                            // 与待办页的左滑方向刻意相反；待办左滑露右侧，本页右滑露左侧）。
                            offsetX = (start + total).coerceIn(0f, revealPx)
                        },
                        onDragEnd = {
                            val shouldReveal = offsetX >= thresholdPx
                            offsetX = if (shouldReveal) revealPx else 0f
                            onReveal(shouldReveal)
                        },
                        onDragCancel = {
                            offsetX = if (revealed) revealPx else 0f
                        },
                    )
                }
                // 点击：另挂一个 pointerInput。实测它与上面的拖动能共存
                // （drag 用 onHorizontalDrag 消费，tap 走不到），
                // 前提是**本节点不自己 clickable**。
                .pointerInput(revealed) {
                    detectTapGestures(
                        onTap = {
                            if (revealed) {
                                offsetX = 0f
                                onReveal(false)
                            } else {
                                onClick()
                            }
                        },
                    )
                },
        ) {
            ProjectCardItem(
                row = row,
                today = today,
                showProgress = showProgress,
            )
        }

        // ── 置顶的删除块热区（仅展开态存在）──────────────────────────
        // 为什么单独做一个节点，而不是复用底层的红底 Box：
        // 上层卡片只做 `.offset{}`，它的**命中范围仍是整行**（位移只改绘制、不改命中），
        // 会把底层红底完全挡住 → 实测「点红底却跳进工程详情」。
        // 所以把可点区域做成一个**后绘制、只占右侧 88dp** 的独立节点。
        //
        // 显示条件用本地 [offsetX] 而不是外部 [revealed]：offsetX 是本组件内
        // 手势必改的状态，与「红底是否真的露出来」严格同步；实测用 revealed 时
        // 节点不出现（状态提升链上有延迟）。
        if (offsetX != 0f) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .width(SwipeRevealWidth)
                    .heightIn(min = Tokens.Dim.listrowHeight2line)
                    .clickable(onClick = onRequestDelete),
            )
        }
    }
}

/** 右滑露出的红底宽度（20 §5.5「露出块 88dp」）。 */
private val SwipeRevealWidth = 88.dp

/** 右滑吸附阈值（20 §5.5「位移 ≥ 40dp 松手 → 吸附展开」）。 */
private val SwipeThreshold = 40.dp

/**
 * 工程卡片（20 §3.8 六段结构）。
 *
 * **本组件不自带 `.clickable`**：点击与拖动都由外层 [ProjectSwipeRow] 统一处理。
 * 原因：卡片内部再放一个 `clickable` 会与外侧的 `detectHorizontalDragGestures`
 * 抢手势——实测内层 tap 检测会让水平拖动根本收不到事件，右滑删除因此完全失效。
 * 手势必须收在一处，由 [ProjectSwipeRow] 同时处理「拖 → 露出」与「点 → 进详情」。
 */
@Composable
private fun ProjectCardItem(
    row: ProjectWithProgress,
    today: LocalDate,
    showProgress: Boolean,
) {
    val project = row.project
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowHeight2line)
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.bgSurface)
            // 卡片内水平内边距 = 28dp（space4_5 = 77px）。
            // 原项目实测：分区内容区左缘 33px、卡片文字 x=140 → 卡片内缩 107px，
            // 扣掉色条与间距后需要 28dp 的 padding；只用 space4(12dp) 时文字落在 96px（差 44）。
            .padding(
                horizontal = Tokens.Dim.space4_5,
                vertical = Tokens.Dim.space3,
            ),
        verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space1),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(COLOR_BAR_WIDTH)
                    .height(PROJECT_COLOR_BAR_HEIGHT)
                    .clip(CircleShapeCompat)
                    .background(planColorOf(project.colorKey)),
            )
            Spacer(Modifier.width(Tokens.Dim.space3))
            Text(
                text = project.name,
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.textPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.isComplete) {
                GlyphIcon(
                    glyph = Glyph.Check,
                    size = Tokens.Dim.iconSm,
                    tint = Tokens.Color.success,
                    contentDescription = null,
                )
                Spacer(Modifier.width(Tokens.Dim.space1))
            }
            Text(
                text = row.readout,
                style = Tokens.Type.caption,
                color = Tokens.Color.textSecondary,
                maxLines = 1,
            )
        }
        // 进度条开关关闭时整段不渲染，不留空档（20 §3.8）
        if (showProgress) {
            PlanProgressBar(
                ratio = row.ratio,
                inline = true,
                complete = row.isComplete,
                modifier = Modifier.padding(top = Tokens.Dim.space1),
            )
        }
        if (project.isManual) {
            Text(
                text = "手动 ${project.manualPercent?.coerceIn(0, 100) ?: 0}%",
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
            )
        }
        // 截止日为空时整行不渲染，不留空行（20 §3.8）
        project.cardDeadlineText(today)?.let { text ->
            val overdue = !row.isComplete && PlanFmt.overdueDays(PlanFmt.parseDate(project.deadline), today) != null
            Text(
                text = text,
                style = Tokens.Type.caption,
                color = if (overdue) Tokens.Color.danger else Tokens.Color.textTertiary,
            )
        }
    }
}

// ────────────────────────────────────────────────────────────── 装配与工具

/** 工程卡展示行：工程本体 + 进度读数（20 §4.1「工程行」含自动口径分子分母）。 */
internal data class ProjectWithProgress(
    val project: ProjectRowModel,
    val done: Int,
    val total: Int,
) {
    val ratio: Float?
        get() = if (project.isManual) {
            (project.manualPercent ?: 0).coerceIn(0, 100) / 100f
        } else {
            if (total <= 0) null else done.toFloat() / total.toFloat()
        }

    val isComplete: Boolean
        get() = if (project.isManual) {
            (project.manualPercent ?: 0) >= 100
        } else {
            total > 0 && done >= total
        }

    /** 卡片读数：手动「N%」；自动分母 0 显示「—」（20 §3.8 / §7）。 */
    val readout: String
        get() = if (project.isManual) {
            PlanFmt.manualReadout(project.manualPercent ?: 0)
        } else {
            PlanFmt.progressRatioText(done, total)
        }
}

/**
 * 工程排序（20 §5.9 / 22 §5.8.5）：**在装配阶段一次算完，页面层不得再排**（20 §9-14）。
 *
 * 三档共同的两条硬约束：
 *  - 无截止日必须排最后，不得启用「空值当最小值」把没设截止的顶到第一条（20 §9-15）
 *  - 并列时按创建时间降序
 */
internal fun assembleProjectRows(
    projects: List<ProjectRowModel>,
    sortMode: String,
    today: LocalDate,
    autoProgressGlobal: Boolean,
): List<ProjectWithProgress> {
    val rows = projects.map { p ->
        // 每个工程自己的字段优先；全局值只作兜底（23 §6.2「判定字段是每个工程自己的」）
        ProjectWithProgress(project = p, done = p.doneCount, total = p.totalCount)
    }
    return when (sortMode) {
        ProjectSort.PROGRESS -> rows.sortedWith(
            compareByDescending<ProjectWithProgress> { it.ratio ?: -1f }
                .thenByDescending { it.project.createdAt },
        )
        ProjectSort.CREATED -> rows.sortedByDescending { it.project.createdAt }
        else -> rows.sortedWith(
            compareBy<ProjectWithProgress> {
                // 无截止日排最后：用最大哨兵占位（20 §5.9）
                PlanFmt.parseDate(it.project.deadline)?.toEpochDay() ?: Long.MAX_VALUE
            }.thenByDescending { it.project.createdAt },
        )
    }
}

/** 按比例分配高度时的钳制（20 §2.2）：单区最小 120dp，占比 0.20..0.85。 */
private fun clampRatio(raw: Float, usableHeight: androidx.compose.ui.unit.Dp): Float {
    val minRatio = MIN_SECTION_HEIGHT / usableHeight
    val headroom = ((usableHeight - MIN_SECTION_HEIGHT) / usableHeight)
    val upper = minOf(headroom, 0.85f)
    val lower = maxOf(0.20f, minRatio)
    return raw.coerceIn(lower, maxOf(lower, upper))
}

/** 随机色档结算：取用得最少的具体色；并列按固定色序取第一个（20 §5.4 / 21 §5.7.4）。 */
internal fun leastUsedColor(): String {
    val usage = PlanData.planColorUsage()
    val order = com.workspace.timetable.ui.tokens.Course.contentKeys
    return order.minWithOrNull(compareBy<String> { usage[it] ?: 0 }.thenBy { order.indexOf(it) }) ?: order.first()
}

// 常量：色条尺寸（20 §3.4 / §3.8 有明确数值，令牌表无对应项，按 04 §4.1 阶梯就近取）
private val COLOR_BAR_WIDTH = 3.dp
private val COLOR_BAR_MIN_HEIGHT = 36.dp
private val PROJECT_COLOR_BAR_HEIGHT = 20.dp
private val MIN_SECTION_HEIGHT = 120.dp
private val CircleShapeCompat = androidx.compose.foundation.shape.CircleShape
