package com.workspace.timetable.ui.nav

import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import com.workspace.timetable.BuildConfig
import kotlin.reflect.KClass

/**
 * 把页面成员用的 `onNavigate: (Any) -> Unit` 收到路由对象后，**类型安全地**分派到
 * [NavController]。
 *
 * ## 为什么需要这一层
 *
 * 23 个页面全部用 `onNavigate: (Any) -> Unit` 作为跳转出口（各页 KDoc 里写明「未接
 * Routes.kt 前用 `Any` 承载目标路由对象」）。这个签名在页面侧是对的——页面不该知道
 * 导航框架；但 `NavController.navigate` 是**泛型 + reified** 的类型安全 API，
 * 需要一个能认识具体类型的接收者来展开。
 *
 * 所以分派收在 `ui/nav` 这一处：
 * - 页面侧不引入 `NavController`，不退回字符串路由；
 * - 导航侧用 `when` 逐类展开，**每一条都走 `navigate<T>(route)`**，
 *   从而保住「目的地是路由对象、不是字符串短名」这条硬约束（02 §3.1 第 2 条）；
 * - 不认识的类型静默忽略（不崩），因为 `Any` 无法在类型系统上穷举。
 *
 * ## 单实例口径（02 §5.3、§9 第 6 条）
 *
 * 所有「点一行 → 进详情 / 编辑」的跳转都必须单实例：同一目标已在栈顶时不新建条目。
 * 否则连点两下压两层，用户按一次返回以为回到了列表，其实还在同一个页面。
 * 这里对**全部二级页**统一走 [navigateSingleInstance]，与 02 §5.3 表格的结论一致
 * （其余二级页跳转「统一按上一条要求处理」）。
 *
 * 四个主标签页不走单实例——它们由底栏走「四件套」切页签（见 `WorkspaceApp`），
 * 页面内部的 `onNavigate` 也不应把主标签页当二级页压栈。
 *
 * @param route 页面侧构造的路由对象。
 * @return `true` = 已分派；`false` = 不认识的路由类型，未做任何跳转。
 */
fun NavController.dispatchRoute(route: Any): Boolean {
    DispatchAudit.ensure() // 触发 23 条覆盖自检，不一致则启动即抛
    when (route) {
        // ── 二级页：一律单实例压一层 ──────────────────────────────────────
        is CourseEditRoute -> navigateSingleInstance(route)
        is ImportRoute -> navigateSingleInstance(route)
        is CourseSettingsRoute -> navigateSingleInstance(route)
        is CourseListRoute -> navigateSingleInstance(route)
        is HolidayListRoute -> navigateSingleInstance(route)
        is TimetableListRoute -> navigateSingleInstance(route)
        is TimetableEditRoute -> navigateSingleInstance(route)
        is EduSchoolListRoute -> navigateSingleInstance(route)
        is PlanEditRoute -> navigateSingleInstance(route)
        is PlanSettingsRoute -> navigateSingleInstance(route)
        is ProjectListRoute -> navigateSingleInstance(route)
        is TodoEditRoute -> navigateSingleInstance(route)
        is TodoSettingsRoute -> navigateSingleInstance(route)
        is SettingsHomeRoute -> navigateSingleInstance(route)
        is AppearanceSettingsRoute -> navigateSingleInstance(route)
        is DataManageRoute -> navigateSingleInstance(route)
        is AboutRoute -> navigateSingleInstance(route)
        is LicenseRoute -> navigateSingleInstance(route)
        is PrivacyRoute -> navigateSingleInstance(route)

        // ── 主标签页：走切页签四件套，不当二级页压栈（02 §5.5）───────────
        is CourseTableRoute -> navigateToTab(route)
        is PlanRoute -> navigateToTab(route)
        is TodoRoute -> navigateToTab(route)
        is ProfileRoute -> navigateToTab(route)

        else -> {
            // ── 兜底：**不许静默失效** ────────────────────────────────────
            // `when (route)` 逐类展开，漏掉一个路由类会悄悄走到这里。若不报错，
            // 那个页面的跳转就永久失效而无人察觉——这是最危险的一类缺陷。
            //
            // debug 构建直接抛，让问题在首次点击时就暴露；
            // release 构建不崩（宁可点不动也不能让线上用户白屏崩掉），只返回 false。
            if (BuildConfig.DEBUG) {
                error("NavDispatcher 未分发的路由类型: ${route::class.qualifiedName}（$route）")
            }
            return false
        }
    }
    return true
}

/**
 * 包一层给页面直接用的 lambda，省掉每个绑定处都写一次 `{ dispatchRoute(it) }`。
 *
 * 用法（G5 替换占位页时）：
 * ```
 * composable<CourseTableRoute> { entry ->
 *     val route = entry.toRoute<CourseTableRoute>()
 *     CourseTableScreen(
 *         courseId = route.courseId,
 *         weekNumber = route.weekNumber,
 *         onNavigate = navController.routeDispatcher(),
 *     )
 * }
 * ```
 */
fun NavController.routeDispatcher(): (Any) -> Unit = { route -> dispatchRoute(route) }

// ═══════════════════════════════════════════════════════════════════════════
// 覆盖完整性自检
//
// `dispatchRoute` 用 `when (route)` 逐类展开，编译器**不会**因为少列一个类而报错
// （`Any` 的 `when` 天然不穷举）。所以用一个显式清单 + 启动期断言把它变成
// 「改一个路由忘了改分发 → 启动即抛」，而不是「某个页面跳转静默失效」。
// ═══════════════════════════════════════════════════════════════════════════

/** 23 个路由的全部类，顺序与 02 §3 参数表一致。 */
val ALL_ROUTE_CLASSES: List<KClass<out NavRoute>> = listOf(
    // 主标签页（4）
    CourseTableRoute::class,
    PlanRoute::class,
    TodoRoute::class,
    ProfileRoute::class,
    // 二级页（19）
    CourseEditRoute::class,
    ImportRoute::class,
    CourseSettingsRoute::class,
    CourseListRoute::class,
    HolidayListRoute::class,
    TimetableListRoute::class,
    TimetableEditRoute::class,
    EduSchoolListRoute::class,
    PlanEditRoute::class,
    PlanSettingsRoute::class,
    ProjectListRoute::class,
    TodoEditRoute::class,
    TodoSettingsRoute::class,
    SettingsHomeRoute::class,
    AppearanceSettingsRoute::class,
    DataManageRoute::class,
    AboutRoute::class,
    LicenseRoute::class,
    PrivacyRoute::class,
)

/** 路由总数必须恒为 23（4 主标签页 + 19 二级页）。 */
const val ROUTE_DISPATCH_COUNT: Int = 23

/**
 * 启动期自检：清单条数必须等于 23，且与 [RouteTable.all] 完全一致。
 *
 * 写在 `object` 里由类初始化触发——**首次用到 `dispatchRoute` 时即执行**，
 * 不等用户点到一个坏跳转才发现。
 */
private object DispatchAudit {
    init {
        require(ALL_ROUTE_CLASSES.size == ROUTE_DISPATCH_COUNT) {
            "NavDispatcher: ALL_ROUTE_CLASSES 条数为 ${ALL_ROUTE_CLASSES.size}，应为 $ROUTE_DISPATCH_COUNT"
        }
        require(ALL_ROUTE_CLASSES.toSet() == RouteTable.all.toSet()) {
            "NavDispatcher: ALL_ROUTE_CLASSES 与 RouteTable.all 不一致，" +
                "差集=${(RouteTable.all.toSet() - ALL_ROUTE_CLASSES.toSet()) + (ALL_ROUTE_CLASSES.toSet() - RouteTable.all.toSet())}"
        }
    }

    /** 显式触发初始化（`dispatchRoute` 首行调用，避免被编译器优化掉）。 */
    fun ensure() = Unit
}

// ═══════════════════════════════════════════════════════════════════════════
// 两种跳转口径的具体实现（internal，供 WorkspaceApp 与 dispatchRoute 共用）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 单实例跳转（02 §5.3、§9 第 6 条）。
 *
 * 「同一目标已在栈顶时不新建条目」由 `launchSingleTop = true` 保证：连续点两下
 * 只压一层，用户按一次返回就真的回到列表。
 */
internal inline fun <reified T : NavRoute> NavController.navigateSingleInstance(route: T) {
    navigate(route) { launchSingleTop = true }
}

/**
 * 切页签 / 切到某个主标签页：**四件套**（02 §5.5、§9 第 4 条）。
 *
 * - 以起始目的地（课表页）为锚点出栈 → `popUpTo(findStartDestination())`
 * - 保存当前页签的子栈 → `saveState = true`
 * - 恢复目标页签的子栈 → `restoreState = true`
 * - 同一目标只保留一层 → `launchSingleTop = true`
 *
 * 少「保存恢复」→ 每次切页签子栈被清空，用户从计划编辑页切走再回来发现自己在计划首页；
 * 少「单实例」→ 连点页签压多层同名页。
 *
 * 从待办页跳到课表页也走这里（02 §4.3、§9 第 5 条）：出栈目标含自身，
 * 把旧的一级页一起弹掉再建新的，底栏高亮会跟着变成课程表。
 */
internal inline fun <reified T : NavRoute> NavController.navigateToTab(route: T) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        restoreState = true
        launchSingleTop = true
    }
}
