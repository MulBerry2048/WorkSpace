package com.workspace.timetable.ui.nav

import androidx.compose.ui.platform.LocalConfiguration
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.workspace.timetable.ui.screens.course.CourseEditScreen
import com.workspace.timetable.ui.screens.course.CourseListScreen
import com.workspace.timetable.ui.screens.course.CourseSettingsScreen
import com.workspace.timetable.ui.screens.course.EduSchoolListScreen
import com.workspace.timetable.ui.screens.course.HolidayListScreen
import com.workspace.timetable.ui.screens.course.ImportScreen
import com.workspace.timetable.ui.screens.course.TimetableEditScreen
import com.workspace.timetable.ui.screens.course.TimetableListScreen
import com.workspace.timetable.ui.screens.plan.PlanEditScreen
import com.workspace.timetable.ui.screens.plan.PlanScreen
import com.workspace.timetable.ui.screens.plan.PlanSettingsScreen
import com.workspace.timetable.ui.screens.plan.ProjectDetailScreen
import com.workspace.timetable.ui.screens.profile.AboutScreen
import com.workspace.timetable.ui.screens.profile.AppearanceSettingsScreen
import com.workspace.timetable.ui.screens.profile.DataManageScreen
import com.workspace.timetable.ui.screens.profile.LicenseScreen
import com.workspace.timetable.ui.screens.profile.PrivacyScreen
import com.workspace.timetable.ui.screens.profile.ProfileScreen
import com.workspace.timetable.ui.screens.profile.SettingsHomeScreen
import com.workspace.timetable.ui.screens.timetable.CourseTableScreen
import com.workspace.timetable.ui.screens.todo.TodoEditRouteEntry
import com.workspace.timetable.ui.screens.todo.TodoRouteEntry
import com.workspace.timetable.ui.screens.todo.TodoSettingsRouteEntry

/**
 * **路由 → composable 的集中绑定表，共 23 条**（4 个主标签页 + 19 个二级页）。
 *
 * ## 这是全工程唯一允许改「路由挂哪个页面」的文件
 *
 * 页面成员（eng-d1/d2/e/f/h）交付真实页面后，由 ui/nav 的 owner 在这里把对应的
 * `Placeholder*Page` 换成真实 composable。**别人不许改本文件**——六个成员各改一处
 * 必然互相覆盖。
 *
 * ## 两条硬约束
 *
 * 1. `startDestination` 与出栈目标必须传**路由对象**，不能传字符串短名
 *    （02 §3.1 第 2 条、§9 第 2 条）。
 * 2. 每个路由类的 `@Serializable` 不能漏。漏了编译期完全不报错，运行期构建导航图时
 *    抛序列化异常，表现为「一启动就闪退」（02 §9 第 1 条）。
 *
 * ## 转场
 *
 * 计划编辑页与工程详情页走**纯淡入淡出**（不位移），其余二级页走默认「从下往上推」，
 * 四个主标签页**显式覆盖成无转场**（02 §8 四条要求）。
 *
 * ## 为什么是顶层扩展函数
 *
 * `NavHost { ... }` 的尾 lambda 接收者是 `NavGraphBuilder`。写在 `object` 里的成员
 * 扩展函数在 `NavGraphBuilder` 接收者作用域内不会自动可见，所以这里用**顶层扩展函数**，
 * `NavHost { bindAllScreens(onBack = …) }` 直接可调。
 */

/** 绑定条数自检：必须恒为 23（4 主标签页 + 19 二级页）。 */
const val SCREEN_BINDING_COUNT: Int = 23

/**
 * 把 23 个路由全部挂到导航图上。
 *
 * @param navController 用来取「页面跳转分派桥」与出栈回调。
 * @param reselect 「再点当前页签 → 该页回顶」的计数器。页面侧记住上次消费到的值，
 *   与本值不等即执行回顶（02 §2.4：要用计数器比对，不是布尔开关）。
 * @param onBack 二级页顶栏返回箭头回调（一律「出栈一层」，02 §5.1）。
 * @param profileSources 用户与系统簇的 6 个真实数据面。**必须传**：页面把 Fake
 *   写成了参数默认值，不传就等于生产在用假数据（见 [ProfileSourcesEntry]）。
 */
fun NavGraphBuilder.bindAllScreens(
    navController: NavController,
    reselect: NavReselectSignal,
    onBack: () -> Unit,
    profileSources: ProfileSources,
) {
    bindPrimaryTabs(navController, reselect, profileSources)
    bindSecondaryPages(navController, onBack, profileSources)
}

// ═══ 主标签页（4 条，显式无转场）═══════════════════════════════════════════
//
// 接线进度：2 / 4
//   [x] PlanRoute     -> PlanScreen
//   [x] ProfileRoute  -> ProfileScreen
//   [ ] CourseTableRoute  ← 等 eng-c-design 改完 ui/common/TopBar.kt + eng-d1 补数据装载
//   [ ] TodoRoute         ← 等 eng-f 提供「无 ViewModel 参入的入口」
//
// ═══════════════════════════════════════════════════════════════════════════

private fun NavGraphBuilder.bindPrimaryTabs(
    navController: NavController,
    reselect: NavReselectSignal,
    profileSources: ProfileSources,
) {
    // 主标签页没有返回箭头（02 §5.1），所以不接受 onBack。
    composable<CourseTableRoute>(
        enterTransition = { NavTransitions.noneEnter() },
        exitTransition = { NavTransitions.noneExit() },
        popEnterTransition = { NavTransitions.noneEnter() },
        popExitTransition = { NavTransitions.noneExit() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<CourseTableRoute>()
        // eng-d1 的真实页面（10/11/12 号文档）。
        // courseId > 0 = 进来后定位并高亮该课；0 = 不定位。
        // weekNumber > 0 = 跳到该周；0 = 用当前周（02 §3 行 1a/1b、§7.2）。
        // resetSignal 接「再点课程表页签」的计数器：只让网格滚回顶部，
        // **不改周次、不改日期**（02 §2.4、10 §2.9）。
        CourseTableScreen(
            courseId = route.courseId,
            weekNumber = route.weekNumber,
            onNavigate = navController.routeDispatcher(),
            resetSignal = reselect.count,
        )
    }

    composable<PlanRoute>(
        enterTransition = { NavTransitions.noneEnter() },
        exitTransition = { NavTransitions.noneExit() },
        popEnterTransition = { NavTransitions.noneEnter() },
        popExitTransition = { NavTransitions.noneExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<PlanRoute>() // filter 声明保留但不消费（01 §3.1）
        // 已接线 eng-e 的真实页面（20 号文档）。
        // scrollResetSignal 接「再点计划页签」的计数器：值变化即上区与下区两个列表
        // **各自**滚回顶部（02 §2.4）。
        PlanScreen(
            scrollResetSignal = reselect.count,
            onNavigate = navController.routeDispatcher(),
            // 「数据已恢复 / 清空全部数据」订阅（43 §6.5 L474，缺陷 D27）。
            // 必须传真实总线：清空与恢复都走 `BackupRepository` 直接操作 DAO，
            // 不经过 `PlanData` 的写路径，`PlanData.version` 不会自增；
            // 而计划页的读方法只读端口内存快照，不订阅这条事件就会一直显示旧数据
            // （只有 force-stop 重启、进程内快照被丢弃后才会变）。
            dataRestored = profileSources.eventBus.dataRestored,
        )
    }

    composable<TodoRoute>(
        enterTransition = { NavTransitions.noneEnter() },
        exitTransition = { NavTransitions.noneExit() },
        popEnterTransition = { NavTransitions.noneEnter() },
        popExitTransition = { NavTransitions.noneExit() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<TodoRoute>()
        // 已接线 eng-f 的路由级入口（30 号文档）。
        // viewDate 空串 = 沿用会话记忆或今天（三层来源第一层，由页面内部解算）；
        // resetSignal 接「再点待办页签」的计数器：列表回顶 + 视图日期重置今天 + 分割比例保留。
        //
        // ── `narrow` **必须在这里传**（缺陷 D9）──────────────────────────────
        // `TodoRouteEntry` 的 `narrow` 默认值是 false，而 `TodoScreen.kt:207`
        // 的 `if (narrow)` 是**唯一**的分屏判据。调用点不传 ⟹ 恒 false ⟹
        // 392.7dp 手机永远走 `WideBody`（左右分屏、无分割条）。
        //
        // 阈值取自 30 号文档逐字：§2.1「竖屏（屏宽 < 600dp）」/
        // §2.2「宽屏（屏宽 ≥ 600dp）」。不要自己换数字。
        //
        // ── `fontScaleLarge` 同样**必须在这里传**（缺陷 D9b）─────────────────
        // `TodoRouteEntry` 的 `fontScaleLarge` 默认值也是 false，
        // 而 `TodoScreen.kt:342/383` 与 `TodoComponents.kt:348` 都用它决定
        // 「当前事项卡高 64dp 还是 88dp」。不传 ⟹ 恒 false ⟹ 字体放大到 1.3
        // 时卡片仍是 64dp，卡内文字被裁。
        //
        // 阈值 `1.25` 取自 30 号文档逐字：§2.1 表第 1/4 行与 §9 第 478 行
        // 「系统字体缩放 ≥1.25 时 … 当前事项卡高 88dp」。不要自己换数字。
        val configuration = LocalConfiguration.current
        TodoRouteEntry(
            viewDate = route.viewDate,
            onNavigate = navController.routeDispatcher(),
            resetSignal = reselect.count,
            narrow = configuration.screenWidthDp < 600,
            fontScaleLarge = configuration.fontScale >= 1.25f,
        )
    }

    composable<ProfileRoute>(
        enterTransition = { NavTransitions.noneEnter() },
        exitTransition = { NavTransitions.noneExit() },
        popEnterTransition = { NavTransitions.noneEnter() },
        popExitTransition = { NavTransitions.noneExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<ProfileRoute>()
        // 已接线 eng-h 的真实页面（40 号文档）。
        // scrollToTopSignal 接「再点用户页签」的计数器：值变化即滚回顶部，
        // 且**不重置任何数据**（02 §2.4、40 §9 第 11 条）。
        // settings / statsProvider 必须显式传真实现：页面的默认值是
        // `remember { FakeProfileSettings() }` / `remember { FakeProfileStats() }`。
        ProfileScreen(
            onNavigate = navController.routeDispatcher(),
            scrollToTopSignal = reselect.count,
            settings = profileSources.profileSettings,
            statsProvider = profileSources.profileStats,
            // 「数据已恢复」订阅（43 §6.5 L472）：恢复成功后统计卡立即重算六项。
            dataRestored = profileSources.eventBus.dataRestored,
        )
    }
}

// ═══ 二级页（19 条）══════════════════════════════════════════════════════════
//
// 接线进度：17 / 19 全部由 eng-d2 / eng-e / eng-h 的真实页面承载
//   [x] eng-d2: CourseEditRoute / CourseSettingsRoute / CourseListRoute / HolidayListRoute
//               TimetableListRoute / TimetableEditRoute / ImportRoute / EduSchoolListRoute
//   [x] eng-e : PlanEditRoute / PlanSettingsRoute / ProjectListRoute
//   [x] eng-h : SettingsHomeRoute / AppearanceSettingsRoute / DataManageRoute
//               AboutRoute / LicenseRoute / PrivacyRoute
//   [ ] TodoEditRoute / TodoSettingsRoute  ← 等 eng-f 提供「无 ViewModel 参入的入口」
//
// ═══════════════════════════════════════════════════════════════════════════

private fun NavGraphBuilder.bindSecondaryPages(
    navController: NavController,
    onBack: () -> Unit,
    profileSources: ProfileSources,
) {
    composable<CourseEditRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<CourseEditRoute>()
        // 已接线 eng-d2 的真实页面（13 号文档）。
        // `from` 传下去但页面侧不读取（01 §3.1、13 §1.1）；
        // 编辑态由 courseId > 0 决定，mode 与实体矛盾时按新建处理（02 §7.2）。
        CourseEditScreen(
            timetableId = route.timetableId,
            courseId = route.courseId,
            mode = route.mode,
            sourceCourseId = route.sourceCourseId,
            from = route.from,
            scope = route.scope,
            weekOfContext = route.weekOfContext,
            onNavigate = navController.routeDispatcher(),
            onClose = onBack,
        )
    }

    composable<ImportRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<ImportRoute>()
        // 已接线 eng-d2 的真实页面（17 号文档）。
        // defaultSource / returnTo **声明保留但不消费**：页面每次进页都停在
        // 「五个来源全部收起」的初始态（01 §3.1、00 §8）。
        ImportScreen(
            defaultSource = route.defaultSource,
            returnTo = route.returnTo,
            onNavigate = navController.routeDispatcher(),
            onClose = onBack,
        )
    }

    composable<CourseSettingsRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<CourseSettingsRoute>()
        // 已接线 eng-d2 的真实页面（14 号文档）。
        // anchor 是少数**有真实消费点**的参数：`appearance` 时滚到「课表外观」卡。
        CourseSettingsScreen(
            scheduleId = route.scheduleId,
            anchor = route.anchor,
            onNavigate = navController.routeDispatcher(),
            onClose = onBack,
        )
    }

    composable<CourseListRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<CourseListRoute>()
        // 已接线 eng-d2 的真实页面（16 号文档第一部分）。
        // weekDay 1~7 为初始星期筛选，0 = 不筛（02 §3 行 8a、§7.2）。
        CourseListScreen(
            weekDay = route.weekDay,
            onNavigate = navController.routeDispatcher(),
            onClose = onBack,
        )
    }

    composable<HolidayListRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<HolidayListRoute>()
        // 已接线 eng-d2 的真实页面（16 号文档第二部分）。
        // `year` **声明保留但不消费**：进页恒按当前时间决定年份分组（01 §3.1、00 §8）。
        HolidayListScreen(
            year = route.year,
            onNavigate = navController.routeDispatcher(),
            onClose = onBack,
        )
    }

    composable<TimetableListRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<TimetableListRoute>()
        // 已接线 eng-d2 的真实页面（15 号文档第一部分）。
        // timetableId > 0 = 选中该行；0 = 自动落到当前在用的行（02 §3 行 14a）。
        TimetableListScreen(
            timetableId = route.timetableId,
            onNavigate = navController.routeDispatcher(),
            onClose = onBack,
        )
    }

    composable<TimetableEditRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<TimetableEditRoute>()
        // 已接线 eng-d2 的真实页面（15 号文档第二部分）。
        // mode = edit 才加载已有数据；name 只在 create 有意义（02 §3 行 15b/15c）。
        TimetableEditScreen(
            timetableId = route.timetableId,
            mode = route.mode,
            name = route.name,
            onNavigate = navController.routeDispatcher(),
            onClose = onBack,
        )
    }

    composable<EduSchoolListRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<EduSchoolListRoute>()
        // 已接线 eng-d2 的真实页面（17 号文档学校列表部分）。
        // `from` 是**真实消费**的参数：`import` = 选校模式（点行即选中并回导入页）、
        // `manage` = 管理模式（点行留在本页）；非法值落回 import（02 §7.2）。
        EduSchoolListScreen(
            from = route.from,
            onNavigate = navController.routeDispatcher(),
            onClose = onBack,
        )
    }

    composable<PlanEditRoute>(
        // 计划编辑页：纯淡入淡出，不做位移（02 §8 第 1 条要求）
        enterTransition = { NavTransitions.fadeInBase() },
        exitTransition = { NavTransitions.fadeOutBase() },
        popEnterTransition = { NavTransitions.fadeInBase() },
        popExitTransition = { NavTransitions.fadeOutBase() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<PlanEditRoute>()
        // 已接线 eng-e 的真实页面（21 号文档）。
        // mode / anchorDate 传下去但页面侧「收下即弃」（01 §3.1、00 §8）；
        // 编辑态只由 planId > 0 决定（02 §7.2）。
        PlanEditScreen(
            planId = route.planId,
            mode = route.mode,
            occurrenceDate = route.occurrenceDate,
            anchorDate = route.anchorDate,
            ownerProjectId = route.ownerProjectId,
            onClose = onBack,
        )
    }

    composable<PlanSettingsRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<PlanSettingsRoute>() // from 读了不消费（01 §3.1）
        // 已接线 eng-e 的真实页面（22 号文档）。
        PlanSettingsScreen(onBack = onBack)
    }

    composable<ProjectListRoute>(
        // 工程详情页：纯淡入淡出，不做位移（02 §8 第 1 条要求）
        enterTransition = { NavTransitions.fadeInBase() },
        exitTransition = { NavTransitions.fadeOutBase() },
        popEnterTransition = { NavTransitions.fadeInBase() },
        popExitTransition = { NavTransitions.fadeOutBase() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<ProjectListRoute>()
        // 已接线 eng-e 的真实页面（23 号文档）。
        // mode 声明保留但不消费，恒按详情态渲染（01 §3.1）；
        // projectId = 0 进空态，不加载任何工程（02 §7.2）。
        ProjectDetailScreen(
            projectId = route.projectId,
            onBack = onBack,
            onNavigate = navController.routeDispatcher(),
        )
    }

    composable<TodoEditRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        val route = entry.toRoute<TodoEditRoute>()
        // 已接线 eng-f 的路由级入口（31 号文档）。
        // 编辑态以 todoId > 0 为准，mode 与它矛盾时按新建处理（02 §7.2）；
        // defaultDate 空串或解析失败 = 今天；ownerProjectId 0 = 不挂工程。
        TodoEditRouteEntry(
            todoId = route.todoId,
            mode = route.mode,
            defaultDate = route.defaultDate,
            ownerProjectId = route.ownerProjectId,
            onExit = onBack,
        )
    }

    composable<TodoSettingsRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<TodoSettingsRoute>() // from 声明保留但不消费（01 §3.1）
        // 已接线 eng-f 的路由级入口（32 号文档）。
        // 入口刻意不接收 `from`：三个来源进来页面内容完全一致。
        TodoSettingsRouteEntry(onBack = onBack)
    }

    composable<SettingsHomeRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<SettingsHomeRoute>() // group 声明保留但不消费（01 §3.1）
        SettingsHomeScreen(
            onNavigate = navController.routeDispatcher(),
            onBack = onBack,
            // 默认值是 FakeProfileSettings + FakeSettingsSummary，必须显式传真实现。
            settings = profileSources.profileSettings,
            summarySource = profileSources.settingsSummary,
        )
    }

    composable<AppearanceSettingsRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<AppearanceSettingsRoute>() // from 声明保留但不消费（01 §3.1）
        AppearanceSettingsScreen(
            onNavigate = navController.routeDispatcher(),
            onBack = onBack,
            // 默认值是 FakeProfileSettings + FakeAppearanceSource，必须显式传真实现。
            settings = profileSources.profileSettings,
            appearanceSource = profileSources.appearanceSource,
        )
    }

    composable<DataManageRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<DataManageRoute>() // tab 声明保留但不消费（01 §3.1）
        DataManageScreen(
            onNavigate = navController.routeDispatcher(),
            onBack = onBack,
            // 默认值是 FakeProfileSettings + FakeDataManageSource，必须显式传真实现。
            settings = profileSources.profileSettings,
            dataSource = profileSources.dataManageSource,
        )
    }

    composable<AboutRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<AboutRoute>()
        AboutScreen(
            onNavigate = navController.routeDispatcher(),
            onBack = onBack,
            // 第 9 个注入点：`AboutScreen.kt:81` 的默认参数（当前是 AppInfoAboutSource 真值）。
            // 显式传是为了第 3 段「删掉生产默认参数」后此处不会编译失败。
            aboutSource = profileSources.aboutSource,
        )
    }

    composable<LicenseRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<LicenseRoute>()
        LicenseScreen(onBack = onBack)
    }

    composable<PrivacyRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<PrivacyRoute>()
        PrivacyScreen(onBack = onBack)
    }
}
