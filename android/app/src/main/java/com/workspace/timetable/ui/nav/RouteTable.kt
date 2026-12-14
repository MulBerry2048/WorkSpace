package com.workspace.timetable.ui.nav

import kotlin.reflect.KClass

/**
 * 23 个路由的静态查表：层级、是否让出底栏、以及「目的地是否属于某个页签」。
 *
 * 这张表是 02 §1 层级总览的机器可读副本，也是全局返回处理器判「情形①还是情形②」
 * 的唯一依据（02 §5.1）：在二级页 → 出栈一层；在页签根 → 走连按两次退出。
 *
 * 注意 02 §9 第 14 条：判「2 秒内再按退出」时**只能看当前是不是页签根**，
 * 不能再看「上一层是不是本页签」——页签间切换用的是「出栈 + 保存恢复」，
 * 上一层常常是**别的页签**的根，据此判断会把「在待办首页按返回」错判成
 * 「不在首页」并直接弹回课表页。
 */
object RouteTable {

    /** 底栏四个页签的根路由（顺序即底栏从左到右的顺序，不得调整）。 */
    val primaryTabs: List<KClass<out NavRoute>> = listOf(
        CourseTableRoute::class,
        PlanRoute::class,
        TodoRoute::class,
        ProfileRoute::class,
    )

    /** 19 个二级页。 */
    val secondaryPages: List<KClass<out NavRoute>> = listOf(
        CourseEditRoute::class,
        ImportRoute::class,
        CourseSettingsRoute::class,
        CourseListRoute::class,
        HolidayListRoute::class,
        PlanEditRoute::class,
        TodoEditRoute::class,
        ProjectListRoute::class,
        SettingsHomeRoute::class,
        TimetableListRoute::class,
        TimetableEditRoute::class,
        PlanSettingsRoute::class,
        TodoSettingsRoute::class,
        AppearanceSettingsRoute::class,
        EduSchoolListRoute::class,
        DataManageRoute::class,
        AboutRoute::class,
        LicenseRoute::class,
        PrivacyRoute::class,
    )

    /** 23 个路由的全集，顺序与 02 §3 参数表一致。 */
    val all: List<KClass<out NavRoute>> = primaryTabs + secondaryPages

    /** 路由数必须恒为 23（4 主标签页 + 19 二级页）。 */
    const val ROUTE_COUNT: Int = 23

    /** 该路由属于哪一级。查不到时按二级页处理：出栈一层最不容易把用户卡住。 */
    fun levelOf(route: KClass<out NavRoute>): NavLevel =
        if (primaryTabs.contains(route)) NavLevel.PrimaryTab else NavLevel.Secondary

    /**
     * 当前目的地是不是页签根（页签根本身就是首页）。
     *
     * 只认 [primaryTabs] 里的四个类；二级页一律为 `false`。
     */
    fun isTabRoot(route: KClass<out NavRoute>): Boolean = primaryTabs.contains(route)

    /** 主标签页让出底栏，二级页占满整屏（02 §1 规则 1、01 §4 规则 1）。 */
    fun yieldsToNavBar(route: KClass<out NavRoute>): Boolean = levelOf(route) == NavLevel.PrimaryTab
}
