package com.workspace.timetable.ui.nav

import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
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
 */
fun NavGraphBuilder.bindAllScreens(
    navController: NavController,
    reselect: NavReselectSignal,
    onBack: () -> Unit,
) {
    bindPrimaryTabs(navController, reselect)
    bindSecondaryPages(navController, onBack)
}

// ═══ 主标签页（4 条，显式无转场）═══════════════════════════════════════════

private fun NavGraphBuilder.bindPrimaryTabs(
    navController: NavController,
    reselect: NavReselectSignal,
) {
    // 主标签页没有返回箭头（02 §5.1），所以不接受 onBack。
    composable<CourseTableRoute>(
        enterTransition = { NavTransitions.noneEnter() },
        exitTransition = { NavTransitions.noneExit() },
        popEnterTransition = { NavTransitions.noneEnter() },
        popExitTransition = { NavTransitions.noneExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<CourseTableRoute>()
        PlaceholderCourseTablePage() // 待 eng-d1 替换为真实页面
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
        )
    }

    composable<TodoRoute>(
        enterTransition = { NavTransitions.noneEnter() },
        exitTransition = { NavTransitions.noneExit() },
        popEnterTransition = { NavTransitions.noneEnter() },
        popExitTransition = { NavTransitions.noneExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<TodoRoute>()
        PlaceholderTodoPage() // 待 eng-f 替换为真实页面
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
        ProfileScreen(
            onNavigate = navController.routeDispatcher(),
            scrollToTopSignal = reselect.count,
        )
    }
}

// ═══ 二级页（19 条）══════════════════════════════════════════════════════════

private fun NavGraphBuilder.bindSecondaryPages(
    navController: NavController,
    onBack: () -> Unit,
) {
    composable<CourseEditRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<CourseEditRoute>()
        PlaceholderCourseEditPage(onBack) // 待 eng-d2 替换为真实页面
    }

    composable<ImportRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<ImportRoute>()
        PlaceholderImportPage(onBack) // 待 eng-d2 替换为真实页面
    }

    composable<CourseSettingsRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<CourseSettingsRoute>()
        PlaceholderCourseSettingsPage(onBack) // 待 eng-d2 替换为真实页面
    }

    composable<CourseListRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<CourseListRoute>()
        PlaceholderCourseListPage(onBack) // 待 eng-d2 替换为真实页面
    }

    composable<HolidayListRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<HolidayListRoute>()
        PlaceholderHolidayListPage(onBack) // 待 eng-d2 替换为真实页面
    }

    composable<TimetableListRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<TimetableListRoute>()
        PlaceholderTimetableListPage(onBack) // 待 eng-d2 替换为真实页面
    }

    composable<TimetableEditRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<TimetableEditRoute>()
        PlaceholderTimetableEditPage(onBack) // 待 eng-d2 替换为真实页面
    }

    composable<EduSchoolListRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<EduSchoolListRoute>()
        PlaceholderEduSchoolListPage(onBack) // 待 eng-d2 替换为真实页面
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
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<TodoEditRoute>()
        PlaceholderTodoEditPage(onBack) // 待 eng-f 替换为真实页面
    }

    composable<TodoSettingsRoute>(
        enterTransition = { NavTransitions.pushEnter() },
        exitTransition = { NavTransitions.pushExit() },
        popEnterTransition = { NavTransitions.popEnter() },
        popExitTransition = { NavTransitions.popExit() },
    ) { entry: NavBackStackEntry ->
        @Suppress("UNUSED_VARIABLE")
        val route = entry.toRoute<TodoSettingsRoute>()
        PlaceholderTodoSettingsPage(onBack) // 待 eng-f 替换为真实页面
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
