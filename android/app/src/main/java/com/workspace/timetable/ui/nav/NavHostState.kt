package com.workspace.timetable.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable

/**
 * 导航外壳需要的两处外部数据：**页签显示开关**与**待办角标数值**。
 *
 * ## 为什么单独抽一个接口
 *
 * 这两项都不属于导航层：开关值归 `SettingsStore`（eng-a-core），角标数归 DAO /
 * Repository（eng-a-core / eng-b）。导航层只声明「我需要什么形状」，由上层注入。
 * 这样 `ui/nav/` 不会反向依赖 `data/`，也不会为了拿一个开关而自己去开数据库。
 *
 * ## G4 接线口径
 *
 * 接口的实现由注入方提供（默认实现见 [InMemoryNavHostState]，仅用于骨架期）。
 * G4 阶段把实现换成接 eng-a-core 的 `SettingsStore` + DAO：
 *
 * - 开关三键：`SettingKeys.UI_NAV_TABS_COURSE` / `UI_NAV_TABS_PLAN` / `UI_NAV_TABS_TODO`
 *   （`UI_NAV_TABS_PROFILE` 恒为 `"true"`，**不参与开关**）
 * - 「至少保留两个页签」的**写入侧**下限校验必须集中在实现里做一次
 *   （02 §9 第 20 条：三个开关各判一遍迟早漏一个），拒绝时返回 false 并给出
 *   [NavTab.MIN_TABS_HINT] 提示。
 *
 * 本接口刻意保持极窄：只有读四个开关、写一个开关、读角标数。多了会让接线方
 * 被迫实现一堆用不上的方法。
 */
interface NavHostState {

    /** 课表页签是否显示（`ui.navTabs.course`，默认开）。 */
    val showCourseTab: Boolean

    /** 计划页签是否显示（`ui.navTabs.plan`，默认开）。 */
    val showPlanTab: Boolean

    /** 待办页签是否显示（`ui.navTabs.todo`，默认开）。 */
    val showTodoTab: Boolean

    /**
     * 待办页签角标数：未完成**且已逾期**的待办条数；跨天时重新取数（02 §2.6）。
     *
     * `null` / 0 表示完全不占位；负数表示有未读但数量未知（画 5dp 小圆点）。
     */
    val overdueTodoCount: Int?

    /**
     * 请求关闭某个页签。**写入侧集中做「至少保留两个页签」的下限校验**。
     *
     * @param tab 要关闭的可关页签（用户页不可关，调用方不应传）。
     * @return `true` = 已关闭；`false` = 被拒绝，调用方应弹 [NavTab.MIN_TABS_HINT]
     *   并让开关自动回弹到开（02 §2.5）。
     */
    fun requestHideTab(tab: NavTab): Boolean

    /** 请求打开某个页签。恒成功。 */
    fun requestShowTab(tab: NavTab)

    /**
     * 当前应显示在底栏上的页签，按 02 §2.1 的固定顺序。
     *
     * 用户页**恒在**（锁定），三个可关页签按开关过滤。
     */
    fun visibleTabs(): List<NavTab> = NavTab.entries.filter { tab ->
        when (tab) {
            NavTab.CourseTable -> showCourseTab
            NavTab.Plan -> showPlanTab
            NavTab.Todo -> showTodoTab
            NavTab.Profile -> true // 锁定：恒显示（02 §2.5）
        }
    }
}

/**
 * 骨架期的内存实现：三个开关默认全开、角标为 0（不占位）。
 *
 * **这不是假数据，是「开关尚未接 SettingsStore 时的正确默认值」**：
 * 02 §2.5 说三个开关默认全开；02 §2.6 说角标 0 时完全不占位。所以骨架期看到
 * 四个页签、没有角标，与真实默认态一致。
 *
 * G4 阶段必须把它换成接 `SettingsStore` + DAO 的实现，**不许留成最终形态**。
 */
@Immutable
class InMemoryNavHostState(
    override var showCourseTab: Boolean = true,
    override var showPlanTab: Boolean = true,
    override var showTodoTab: Boolean = true,
    override var overdueTodoCount: Int? = null,
) : NavHostState {

    override fun requestHideTab(tab: NavTab): Boolean {
        if (!tab.canBeHidden) return false // 用户页恒开，写入侧也拒绝
        // 写入侧集中在这一次判定里做下限校验（02 §9 第 20 条）
        val hideableVisible = listOf(
            NavTab.CourseTable to showCourseTab,
            NavTab.Plan to showPlanTab,
            NavTab.Todo to showTodoTab,
        ).count { (t, shown) -> shown && t != tab }
        if (hideableVisible < NavTab.MIN_VISIBLE_HIDEABLE) {
            return false // 只剩一个可关页签时再关 → 拒绝，开关回弹
        }
        when (tab) {
            NavTab.CourseTable -> showCourseTab = false
            NavTab.Plan -> showPlanTab = false
            NavTab.Todo -> showTodoTab = false
            NavTab.Profile -> return false
        }
        return true
    }

    override fun requestShowTab(tab: NavTab) {
        when (tab) {
            NavTab.CourseTable -> showCourseTab = true
            NavTab.Plan -> showPlanTab = true
            NavTab.Todo -> showTodoTab = true
            NavTab.Profile -> Unit // 恒开，无需处理
        }
    }
}

/**
 * 记住一份导航外壳的外部状态。骨架期返回 [InMemoryNavHostState]；
 * G4 接线后由上层注入真实实现（本函数的签名不变，改的是调用点传进来的实现）。
 */
@Composable
fun rememberNavHostState(): NavHostState = androidx.compose.runtime.remember {
    InMemoryNavHostState()
}
