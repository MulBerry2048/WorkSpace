package com.workspace.timetable.ui.nav

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.workspace.timetable.system.haptic.Haptics
import com.workspace.timetable.system.haptic.HapticsGate
import com.workspace.timetable.system.haptic.LocalHaptics
import com.workspace.timetable.ui.common.HapticTier
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.delay

/**
 * 应用根布局：**NavHost + 自绘底栏**，全工程唯一入口。
 *
 * 交接约定：`MainActivity` 只做
 * `setContent { WorkspaceTheme { WorkspaceApp() } }`；
 * 本函数内部自持 `NavController`、自己装配根布局与底栏。
 *
 * ## 主题（重要）
 *
 * **本函数不套 `WorkspaceTheme`**——它由 `MainActivity` 在外层套好，再套一层会变
 * 两层主题。本函数只读 [Tokens] 的当前值；`Tokens.Local` 的默认值就是亮色令牌集，
 * 所以**即使外层还没套主题也能正常渲染**（不会空白、不会崩）。装配完成后由
 * `MainActivity` 统一套主题即可，无需改动本文件。
 *
 * ## 两层叠放（02 §2.8）
 *
 * | 层 | 内容 | 顺序 |
 * |---|---|---|
 * | 一级内容层 | 四个主标签页，主动让出底栏占用的空间 | 30 |
 * | 底栏层 | 底栏本身（底部横条或左侧竖轨） | 20 |
 * | 二级页 | 19 个二级页，占满整屏，滑入时连续遮住底栏 | 由转场实现 |
 * | 退出提示条 | 「再滑动一次即可退出」提示 | 40 |
 *
 * ## 底栏**恒常驻**
 *
 * 底栏不在二级页打开时被摘掉或淡出（02 §2.8、§9 第 10 条）。实现方式：底栏画在
 * `Box` 的最底层且**无条件参与组合**，NavHost 画在它上面。主标签页时 NavHost 的
 * 内容主动让出底栏空间；二级页时二级页整屏滑入、连续把底栏盖住。用户看到的是
 * 「一张卡片盖上来」，而不是「底栏消失 + 内容上跳」。
 */
@Composable
fun WorkspaceApp() {
    // TODO 主题接入点：由 MainActivity 在外层套 WorkspaceTheme（本函数不得自套）。
    // 未套主题时 Tokens.Local 默认取亮色令牌集，本函数照常渲染。
    val navController = rememberNavController()
    // G4 接线：页签开关与待办角标来自 SettingsStore + TodoDao（NavHostStateViewModel）。
    // 骨架期的 InMemoryNavHostState 保留在 NavHostState.kt 里作为降级/预览路径。
    val hostState = hiltViewModel<NavHostStateViewModel>()
    val reselect = rememberNavReselectSignal()

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute: NavRoute? = backStackEntry?.let { entryRouteOrNull(it) }
    val currentTab: NavTab = tabOfRoute(currentRoute) ?: NavTab.CourseTable
    val atTabRoot: Boolean = currentRoute == null || RouteTable.isTabRoot(currentRoute::class)

    // 三形态判据：**先看高度再看宽度**（02 §2.2、04 §8.1、05 §6.4）。
    val configuration = LocalConfiguration.current
    val form = NavForm.of(
        widthDp = configuration.screenWidthDp,
        heightDp = configuration.screenHeightDp,
    )

    // 退出提示条（02 §5.4）：底部自绘提示条，约 2 秒后自动收起。
    var showExitHint by remember { mutableStateOf(false) }
    val tabBackExit = remember { TabBackExit() }

    // 退出 = 把任务移到后台、**不销毁界面**（02 §5.4、§9 第 15 条）。
    // 必须在组合期内先取到 Activity，不能在 BackHandler 的普通 lambda 里读 CompositionLocal。
    val context = LocalContext.current
    val moveTaskToBack: () -> Unit = remember(context) {
        {
            (context as? android.app.Activity)?.moveTaskToBack(true)
        }
    }

    // 用户与系统簇的 6 个真实数据面：只有这里能取到（需要 Context），
    // 取一次传给 ScreenBindings，避免每个页面各自 `EntryPointAccessors`。
    // **必须传**：页面的数据面参数默认值是 Fake，不传等于生产在用假数据。
    val profileSources = remember(context) { ProfileSourcesHolder.of(context) }

    // 「振动反馈」总开关的值（42 §5.3 / 05 §881）。
    // 修复前全工程**一处发震都没有**（`HapticTier` 定义了五档却没人用），
    // 于是这个开关拨来拨去界面没有任何可观测差异。现在由它门控全应用的触觉反馈。
    val appearanceRuntime = remember(context) { AppearanceRuntimeHolder.of(context) }
    val vibrationEnabled by appearanceRuntime.vibrationEnabled.collectAsStateWithLifecycle()

    /**
     * 已门控的触觉入口：总开关为关时 `fire()` 什么也不做（42 §5.3「关 → 一次都不发」）。
     *
     * **门控放在这里、不放在每个调用点**：调用点各判一遍，迟早漏一处，
     * 后果就是「用户明确关掉振动后仍被震」（05 §881 明写了这个后果）。
     * `remember` 的键包含 `vibrationEnabled`，拨开关后整棵树立刻拿到新的门控实例。
     */
    val hapticsGate: HapticsGate = remember(vibrationEnabled, context) {
        HapticsGate { tier -> Haptics.vibrate(context, tier, vibrationEnabled) }
    }

    // 深链：冷启动与热启动共用 DeepLinkBus，通道「保留最后一个值」。
    val pendingDeepLink by DeepLinkBus.pending.collectAsStateWithLifecycle()
    LaunchedEffect(pendingDeepLink) {
        val raw = pendingDeepLink ?: return@LaunchedEffect
        @Suppress("UNUSED_VARIABLE")
        val consumed = raw
        when (val target = DeepLinkBus.consume()) { // 消费即清空，避免重组再跳（02 §9 第 16 条）
            is DeepLinkTarget.ToCourseTable -> navController.navigateToTab(CourseTableRoute(
                courseId = target.route.courseId,
            ))

            is DeepLinkTarget.ToTodo -> navController.navigateToTab(TodoRoute(
                viewDate = target.route.viewDate,
            ))

            is DeepLinkTarget.ToTodoEdit -> navController.navigateSingleInstance(target.route)

            null -> Unit // 解析失败：停在原处，不跳任何页（02 §6）
        }
    }

    // 全局返回处理器（02 §5.1）：**必须用 BackHandler，不得在 Activity 里覆写返回**，
    // 否则页面内「有改动先弹确认」的拦截器永远拿不到事件（02 §5.1 末尾）。
    BackHandler(enabled = true) {
        if (!atTabRoot) {
            // 情形① 在二级页：出栈一层；出栈失败时按「确认退出」处理。
            if (!navController.popBackStack()) showExitHint = true
            return@BackHandler
        }
        // 情形② 在页签根：走两次确认退出（02 §5.4），计时**按页签独立**。
        val shouldExit = tabBackExit.onBack(
            coarseTab = currentTab.name,
            nowMs = System.currentTimeMillis(),
        )
        if (shouldExit) moveTaskToBack() else showExitHint = true
    }

    LaunchedEffect(showExitHint) {
        if (showExitHint) {
            delay(2000L) // 约 2 秒后自动收起（02 §5.4）
            showExitHint = false
        }
    }

    // 跨天检查：日期一变就重新取逾期角标（02 §2.6「跨天时重新取数」）。
    LaunchedEffect(Unit) { hostState.tickDay() }

    val visibleTabs = hostState.visibleTabs()
    val overdueCount by hostState.overdueTodoCount.collectAsStateWithLifecycle()

    // 把已门控的触觉入口注入整棵界面树（42 §5.3：底栏、列表组件、课表页都读同一个总开关）。
    // 用 CompositionLocalProvider 而不是逐层穿参：触觉是「整棵树的横切关注点」，
    // 穿参会污染每一个中间组件的签名；而门控实例本身仍然是显式构造、可预览替换的。
    CompositionLocalProvider(LocalHaptics provides hapticsGate) {
        Box(modifier = Modifier.fillMaxSize()) {
            // ── 底栏层（z=20）：恒常驻，无条件参与组合，画在最底层 ──────────────
            val barModifier = when (form) {
                // 竖轨占满高度、贴左侧（01 §4 规则 1：宽屏留左侧 80dp、底部不留）
                NavForm.Rail -> Modifier
                    .fillMaxHeight()
                    .align(Alignment.CenterStart)
    
                // 底部横条贴底（内容高另加手势区，见 BottomBarScaffold）
                else -> Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
            }
            BottomBarScaffold(
                form = form,
                visibleTabs = visibleTabs,
                selected = currentTab,
                badgeCount = overdueCount,
                onTabClick = { tab ->
                    // 点任意页签发一次 45ms / 满振幅短震（02 §135、05 §702）。
                    // 已选中页签也发——规格说的是「点任意页签」，不是「切到别的页签才发」。
                    // 总开关关时 hapticsGate 内部直接返回，一次都不发（42 §5.3）。
                    hapticsGate.fire(HapticTier.Navigation)
                    if (tab == currentTab) {
                        // 点已选中页签：不发路由、不压栈，只发一次「回顶」信号（02 §2.4）。
                        // 计数器而非布尔开关——连续点两次要回顶两次。
                        reselect.fire()
                    } else {
                        navController.switchToTab(tab)
                    }
                },
                modifier = barModifier,
            )
    
            // ── 一级内容层 + 二级页（z=30）：NavHost 盖在底栏之上 ──────────────
            NavHost(
                navController = navController,
                // 必须传**路由对象**，不能传字符串短名（02 §3.1 第 2 条、§9 第 2 条）。
                startDestination = CourseTableRoute(),
                modifier = Modifier
                    .fillMaxSize()
                    // 主标签页主动让出底栏；二级页占满整屏（02 §1 规则 1）。
                    .navBarAwarePadding(form = form, atTabRoot = atTabRoot),
                // ── 转场：Tab 之间横移，二级页仍是竖直推入 ────────────────────
                //
                // ## 2026-12-18：Tab 之间加横移（用户要求，覆盖 02 §8 第 3 条）
                //
                // 原来四个 Tab 走的是同一条 `pushEnter`（从下往上推），
                // 观感是「每次切 Tab 都像打开一个新页面」，与「同级页签」的语义不符。
                //
                // 现在按**两个 Tab 在底栏的相对顺序**决定横移方向：
                // 目标 Tab 序号更大（往右切）→ 新页从右边进、旧页往左出；
                // 目标序号更小（往左切）→ 反过来。这样手感和底栏的顺序一致。
                //
                // 判定用 `NavTab.ofRoute`：两个都是 Tab 根页面才走横移；
                // 任一侧是二级页（`null`）就退回原来的竖直推入/弹出 ——
                // 二级页仍然必须「从下往上推」（02 §8 第 1 条），不能跟着变横移。
                enterTransition = {
                    val from = tabOfDestination(initialState.destination)
                    val to = tabOfDestination(targetState.destination)
                    if (from != null && to != null) {
                        NavTransitions.tabEnter(fromRight = to.ordinal > from.ordinal)
                    } else {
                        NavTransitions.pushEnter()
                    }
                },
                exitTransition = {
                    val from = tabOfDestination(initialState.destination)
                    val to = tabOfDestination(targetState.destination)
                    if (from != null && to != null) {
                        NavTransitions.tabExit(toLeft = to.ordinal > from.ordinal)
                    } else {
                        NavTransitions.pushExit()
                    }
                },
                popEnterTransition = {
                    // ── 为什么 pop 也要判 Tab（2026-12-18 实测踩到）───────────────
                    //
                    // `navigateToTab` 用的是：
                    //     popUpTo(graph.findStartDestination().id) { saveState = true }
                    //     restoreState = true; launchSingleTop = true
                    //
                    // 也就是「先弹掉当前页、再建目标页」。NavHost 会把这种情况当成
                    // **pop + push** 混合，从而优先用 `popEnterTransition` / `popExitTransition`
                    // —— 只配 `enterTransition` 的话，Tab 之间仍然走竖直推入，
                    // 我第一版就是这样：改了 enter/exit 但动画毫无变化（实测确认）。
                    //
                    // 所以四个 transition 都要做同一套 Tab 判定。
                    val from = tabOfDestination(initialState.destination)
                    val to = tabOfDestination(targetState.destination)
                    if (from != null && to != null) {
                        NavTransitions.tabEnter(fromRight = to.ordinal > from.ordinal)
                    } else {
                        NavTransitions.popEnter()
                    }
                },
                popExitTransition = {
                    val from = tabOfDestination(initialState.destination)
                    val to = tabOfDestination(targetState.destination)
                    if (from != null && to != null) {
                        NavTransitions.tabExit(toLeft = to.ordinal > from.ordinal)
                    } else {
                        NavTransitions.popExit()
                    }
                },
            ) {
                bindAllScreens(
                    navController = navController,
                    reselect = reselect,
                    onBack = { navController.popBackStack() },
                    profileSources = profileSources,
                )
            }
    
            // ── 退出提示条（z=40）：底部自绘胶囊，贴底居中 ────────────────────
            if (showExitHint) {
                ExitHintBar(
                    text = TabBackExit.EXIT_HINT,
                    form = form,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

/**
 * 主标签页让出底栏占用的空间；二级页占满整屏。
 *
 * 02 §1 规则 1：手机竖屏留「56dp 加系统手势区」，矮屏留「48dp 加系统手势区」，
 * 宽屏改为留左侧 80dp 竖轨、**底部不留**。
 *
 * ## 必须把系统手势区一起留出来（本轮修的缺陷）
 *
 * 底栏是 `Column { 1dp 分割线 + Row(内容高 56dp) + Spacer(手势区) }` 贴底画的，
 * 它的**总高度 = 1 + 56 + 手势区**。原来这里只留「内容高 + 分割线」并注释说
 * 「手势区已经由底栏自己的 Spacer 承接，内容层不必重复让出」——**这句是错的**：
 * 手势区在底栏内部、位于内容下方，它占的是屏幕最底部那一截，
 * 内容层若不让出这一截，最后一段内容就会画在手势区那一块上，
 * 也就是被底栏盖住。
 *
 * 实测（1080×2340，手势区 57px）：底栏占 y 2126..2340（214px），
 * 而本函数只留 157px，于是内容底边落在 2183，与底栏重叠 57px——
 * 表现就是用户页的版本行 `v0.0.1-alpha` 浮在底栏图标上方（原项目该行被底栏遮住、
 * 必须滚动才可见，40 §2.1 明写「本页必然滚动约 24dp」）。
 */
@Composable
private fun Modifier.navBarAwarePadding(form: NavForm, atTabRoot: Boolean): Modifier =
    if (!atTabRoot) {
        this // 二级页占满整屏，滑入时连续遮住底栏
    } else when (form) {
        NavForm.Rail -> this.padding(start = (form.railWidthDp ?: 80).dp + 1.dp)
        else -> {
            // 底栏总高 = 1dp 分割线 + 内容高 + 系统手势区
            val gesture = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
            this.padding(bottom = (form.contentHeightDp ?: 56).dp + 1.dp + gesture)
        }
    }

/**
 * 切页签：按页签把目标路由交给四件套。
 *
 * 页签之间**不互相压栈**：从课表页切到计划页，再按返回是「计划页首页的两次确认退出」，
 * 不是「回到课表页」（02 §5.5）。
 */
private fun NavController.switchToTab(tab: NavTab) {
    when (tab) {
        NavTab.CourseTable -> navigateToTab(CourseTableRoute())
        NavTab.Plan -> navigateToTab(PlanRoute())
        NavTab.Todo -> navigateToTab(TodoRoute())
        NavTab.Profile -> navigateToTab(ProfileRoute)
    }
}

/**
 * 从返回栈条目还原出路由对象；认不出来时返回 null（**不抛异常**）。
 *
 * 二级页的转场、页签高亮、返回键分支都依赖它，所以这里逐类判定，
 * 不用字符串匹配——字符串匹配会退回到「丢掉类型安全」的老路（02 §6）。
 */
private fun entryRouteOrNull(entry: NavBackStackEntry): NavRoute? {
    val d = entry.destination
    return when {
        d.hasRoute<CourseTableRoute>() -> entry.toRoute<CourseTableRoute>()
        d.hasRoute<PlanRoute>() -> entry.toRoute<PlanRoute>()
        d.hasRoute<TodoRoute>() -> entry.toRoute<TodoRoute>()
        d.hasRoute<ProfileRoute>() -> entry.toRoute<ProfileRoute>()
        d.hasRoute<CourseEditRoute>() -> entry.toRoute<CourseEditRoute>()
        d.hasRoute<ImportRoute>() -> entry.toRoute<ImportRoute>()
        d.hasRoute<CourseSettingsRoute>() -> entry.toRoute<CourseSettingsRoute>()
        d.hasRoute<CourseListRoute>() -> entry.toRoute<CourseListRoute>()
        d.hasRoute<HolidayListRoute>() -> entry.toRoute<HolidayListRoute>()
        d.hasRoute<PlanEditRoute>() -> entry.toRoute<PlanEditRoute>()
        d.hasRoute<TodoEditRoute>() -> entry.toRoute<TodoEditRoute>()
        d.hasRoute<ProjectListRoute>() -> entry.toRoute<ProjectListRoute>()
        d.hasRoute<SettingsHomeRoute>() -> entry.toRoute<SettingsHomeRoute>()
        d.hasRoute<TimetableListRoute>() -> entry.toRoute<TimetableListRoute>()
        d.hasRoute<TimetableEditRoute>() -> entry.toRoute<TimetableEditRoute>()
        d.hasRoute<PlanSettingsRoute>() -> entry.toRoute<PlanSettingsRoute>()
        d.hasRoute<TodoSettingsRoute>() -> entry.toRoute<TodoSettingsRoute>()
        d.hasRoute<AppearanceSettingsRoute>() -> entry.toRoute<AppearanceSettingsRoute>()
        d.hasRoute<EduSchoolListRoute>() -> entry.toRoute<EduSchoolListRoute>()
        d.hasRoute<DataManageRoute>() -> entry.toRoute<DataManageRoute>()
        d.hasRoute<AboutRoute>() -> entry.toRoute<AboutRoute>()
        d.hasRoute<LicenseRoute>() -> entry.toRoute<LicenseRoute>()
        d.hasRoute<PrivacyRoute>() -> entry.toRoute<PrivacyRoute>()
        else -> null
    }
}

/** 路由对象 → 所属页签；二级页返回 null。 */
private fun tabOfRoute(route: NavRoute?): NavTab? = when (route) {
    is CourseTableRoute -> NavTab.CourseTable
    is PlanRoute -> NavTab.Plan
    is TodoRoute -> NavTab.Todo
    is ProfileRoute -> NavTab.Profile
    else -> null
}

/**
 * 退出提示条（02 §5.4）：深色圆角胶囊、浅色文字、贴底居中、约 2 秒后自动收起。
 *
 * 不用系统 Toast——Toast 在部分 ROM 上会被裁到屏幕外，也不跟随深色主题。
 * 距底：竖向导轨形态 24dp，其余形态 96dp（05 §9.1「退出提示条」行）。
 */
@Composable
private fun ExitHintBar(
    text: String,
    form: NavForm,
    modifier: Modifier = Modifier,
) {
    val bottomGap = if (form == NavForm.Rail) 24.dp else 96.dp
    val safeBottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    Surface(
        modifier = modifier.padding(bottom = bottomGap + safeBottom),
        shape = RoundedCornerShape(8.dp), // --radius-sm
        color = Tokens.Color.textPrimary.copy(alpha = 0.92f), // 底色 = 主文色 92%
    ) {
        Text(
            text = text,
            color = Tokens.Color.bgPage, // 文字色与底色互为反色
            fontSize = 14.sp,
            lineHeight = 20.sp,
            fontWeight = FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}
/**
 * 把 `NavDestination` 归到它所属的底栏页签；二级页返回 `null`。
 *
 * ## 为什么不复用 `NavTab.ofRoute(Class)`
 *
 * 那个函数吃的是 **`KClass`**（`RouteTable` 里的路由类），适合「已知路由类」的静态判定。
 * 而 `NavHost` 的 `enterTransition` / `exitTransition` lambda 里拿到的是
 * `AnimatedContentTransitionScope`，只有 `NavDestination` —— 要从它反推路由类
 * 得先 `hasRoute<T>()` 逐个试，或者拿 `route` 字符串（不推荐，见 02 §3.1 第 2 条）。
 *
 * 这里直接用 `hasRoute<T>()` 探一遍：四个主标签页顺序固定（`NavTab` 枚举序），
 * 命中即返回，都不中就 `null`（二级页）。
 *
 * ## 为什么放文件末尾的私有函数
 *
 * 只被本文件的转场 lambda 用，不外泄。放 `NavTab` 里会让那个枚举依赖
 * `NavDestination`（navigation 库类型），而它现在只依赖路由类 + 图标，边界更干净。
 */
private fun tabOfDestination(destination: NavDestination): NavTab? = when {
    destination.hasRoute<CourseTableRoute>() -> NavTab.CourseTable
    destination.hasRoute<PlanRoute>() -> NavTab.Plan
    destination.hasRoute<TodoRoute>() -> NavTab.Todo
    destination.hasRoute<ProfileRoute>() -> NavTab.Profile
    else -> null
}
