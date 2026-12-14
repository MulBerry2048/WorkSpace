package com.workspace.timetable.ui.nav

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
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
    val hostState = rememberNavHostState()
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

    val visibleTabs = hostState.visibleTabs()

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
            badgeCount = hostState.overdueTodoCount,
            onTabClick = { tab ->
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
            enterTransition = { NavTransitions.pushEnter() },
            exitTransition = { NavTransitions.pushExit() },
            popEnterTransition = { NavTransitions.popEnter() },
            popExitTransition = { NavTransitions.popExit() },
        ) {
            bindAllScreens(onBack = { navController.popBackStack() })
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

/**
 * 主标签页让出底栏占用的空间；二级页占满整屏。
 *
 * 02 §1 规则 1：手机竖屏留「56dp 加系统手势区」，矮屏留「48dp 加系统手势区」，
 * 宽屏改为留左侧 80dp 竖轨、**底部不留**。这里只让出「内容高 + 1dp 分割线」，
 * 手势区已经由底栏自己的 Spacer 承接，内容层不必重复让出。
 */
private fun Modifier.navBarAwarePadding(form: NavForm, atTabRoot: Boolean): Modifier =
    if (!atTabRoot) {
        this // 二级页占满整屏，滑入时连续遮住底栏
    } else when (form) {
        NavForm.Rail -> this.padding(start = (form.railWidthDp ?: 80).dp + 1.dp)
        else -> this.padding(bottom = (form.contentHeightDp ?: 56).dp + 1.dp)
    }

/**
 * 切页签：**四件套**（02 §5.5、§9 第 4 条）。
 *
 * - 以起始目的地（课表页）为锚点出栈 → `popUpTo(findStartDestination())`
 * - 保存当前页签的子栈 → `saveState = true`
 * - 恢复目标页签的子栈 → `restoreState = true`
 * - 同一目标只保留一层 → `launchSingleTop = true`
 *
 * 少「保存恢复」→ 每次切页签子栈被清空，用户从计划编辑页切走再回来发现自己在计划首页；
 * 少「单实例」→ 连点页签压多层同名页。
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

/** 带四件套的类型安全跳转（具体类型在调用点确定，泛型不退化）。 */
private inline fun <reified T : NavRoute> NavController.navigateToTab(route: T) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        restoreState = true
        launchSingleTop = true
    }
}

/**
 * 单实例跳转（02 §5.3、§9 第 6 条）。
 *
 * 所有「点一行 → 进详情 / 编辑」的跳转都走这里：同一目标已在栈顶时不新建条目。
 * 否则连点两下压两层，用户按一次返回以为回到了列表，其实还在同一个页面。
 */
private inline fun <reified T : NavRoute> NavController.navigateSingleInstance(route: T) {
    navigate(route) { launchSingleTop = true }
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
