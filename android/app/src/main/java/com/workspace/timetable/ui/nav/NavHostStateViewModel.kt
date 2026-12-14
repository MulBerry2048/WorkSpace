package com.workspace.timetable.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.workspace.timetable.data.db.entity.SettingKeys
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.domain.repository.TodoRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/**
 * 导航外壳的真实状态源（G4 接线）：**页签显示开关** + **待办角标数值**。
 *
 * ## 页签开关（02 §2.5）
 *
 * - 三个可关页签读 `SettingKeys.UI_NAV_TABS_COURSE` / `UI_NAV_TABS_PLAN` / `UI_NAV_TABS_TODO`
 * - 用户页**恒开**，它对应的键 `UI_NAV_TABS_PROFILE` 写死 `"true"`，**不参与开关**
 * - 「至少保留两个页签」的**写入侧**下限校验集中在 [requestHideTab] 一处做
 *   （02 §9 第 20 条：三个开关各判一遍迟早漏一个），拒绝时返回 `false` 由调用方提示
 *   [NavTab.MIN_TABS_HINT] 并让开关回弹
 *
 * ## 待办角标（02 §2.6）
 *
 * 数值来源：`未完成且已逾期` 的待办条数，即 `TodoDao.observeOverdueCount(today)`。
 * **跨天重新取数**：`today` 放进 [todayFlow]，由 [tickDay] 在日期变化时推一个新值，
 * `flatMapLatest` 会取消旧查询、换到新的日期上。
 *
 * 角标 0 / 缺失时由 `NavBadge.label()` 返回空串，**完全不占位**。
 */
@HiltViewModel
class NavHostStateViewModel @Inject constructor(
    private val settings: SettingsStore,
    /**
     * 已注入但暂时未消费：等它在 `TodoRepository` 上补出
     * `observeOverdueCount(today): Flow<Int>` 后立刻接 [overdueTodoCount]。
     *
     * 保留注入而不是先删掉，是为了让「接线只差一行」这件事在构造器签名上可见，
     * 避免下一个人重新发现一遍缺口。
     */
    @Suppress("unused")
    private val todoRepository: TodoRepository,
) : ViewModel() {

    /** 今天的 `yyyy-MM-dd`。跨天时由 [tickDay] 推新值，触发角标重新取数。 */
    private val todayFlow = MutableStateFlow(today())

    /** 三个可关页签的开关。默认全开（与 02 §2.5 的真实默认态一致）。 */
    val showCourseTab: StateFlow<Boolean> =
        settings.observeBoolean(SettingKeys.UI_NAV_TABS_COURSE, def = true)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val showPlanTab: StateFlow<Boolean> =
        settings.observeBoolean(SettingKeys.UI_NAV_TABS_PLAN, def = true)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val showTodoTab: StateFlow<Boolean> =
        settings.observeBoolean(SettingKeys.UI_NAV_TABS_TODO, def = true)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    /**
     * 待办角标：未完成且已逾期的条数。
     *
     * ## 当前状态：等待 Repository 提供 Flow 读方法（缺口已上报）
     *
     * `TodoRepository` 目前**没有** `observeOverdueCount(today): Flow<Int>`（只有
     * `TodoDao` 上有）。而 `ui/nav` 属于 `ui/`，**不得直接依赖 DAO**
     * （`arch-check.ps1` 断言 A：`ui/` 下任何 .kt 不得 import `data.db.dao`）。
     *
     * 所以这里**不绕过架构**去直连 DAO，而是暂时返回 0 ——
     * 0 在 02 §2.6 里表示「完全不占位」，是**安全且无假数据**的降级：
     * 角标不显示，而不是显示一个错的数字。
     *
     * ## 接通方式（等 eng-b 在 `TodoRepository` 加上同名方法后删掉这个恒 0 实现）
     *
     * ```kotlin
     * val overdueTodoCount: StateFlow<Int> = todayFlow
     *     .flatMapLatest { day -> todoRepository.observeOverdueCount(day) }
     *     .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
     * ```
     *
     * 契约依据：`临时/契约/data-api.md` §3.4 已定义
     * `TodoDao.observeOverdueCount(today: String): Flow<Int>`
     * ——「未完成 + 未软删 + ownerDate <= today」，正是 02 §2.6 要的「未完成且已逾期」。
     */
    val overdueTodoCount: StateFlow<Int> = MutableStateFlow(0).asStateFlow()

    /** 三个开关的合并视图，供 [visibleTabs] 使用。 */
    private val switches: StateFlow<List<Boolean>> =
        combine(showCourseTab, showPlanTab, showTodoTab) { c, p, t -> listOf(c, p, t) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), listOf(true, true, true))

    /** 当前应显示在底栏上的页签，按 02 §2.1 固定顺序；用户页恒在。 */
    @Composable
    fun visibleTabs(): List<NavTab> {
        val on = switches.collectAsState().value
        return NavTab.entries.filter { tab ->
            when (tab) {
                NavTab.CourseTable -> on[0]
                NavTab.Plan -> on[1]
                NavTab.Todo -> on[2]
                NavTab.Profile -> true // 锁定：恒显示（02 §2.5）
            }
        }
    }

    /**
     * 请求关闭某个页签。**写入侧集中做「至少保留两个页签」的下限校验。**
     *
     * @return `true` = 已关闭；`false` = 被拒绝（调用方弹 [NavTab.MIN_TABS_HINT] 并让开关回弹）。
     */
    fun requestHideTab(tab: NavTab): Boolean {
        if (!tab.canBeHidden) return false // 用户页恒开，写入侧也拒绝

        // 下限校验：假设把 tab 关掉后，还剩几个可关页签是开的
        val key = keyOf(tab) ?: return false
        val remainingOpen = listOf(
            NavTab.CourseTable to showCourseTab.value,
            NavTab.Plan to showPlanTab.value,
            NavTab.Todo to showTodoTab.value,
        ).count { (t, open) -> open && t != tab }

        if (remainingOpen < NavTab.MIN_VISIBLE_HIDEABLE) {
            return false // 只剩一个可关页签时再关 → 拒绝，开关回弹
        }
        viewModelScope.launch { settings.putBoolean(key, false) }
        return true
    }

    /** 请求打开某个页签。恒成功。 */
    fun requestShowTab(tab: NavTab) {
        val key = keyOf(tab) ?: return
        viewModelScope.launch { settings.putBoolean(key, true) }
    }

    /** 跨天检查：由 `WorkspaceApp` 在每次组合 / 回到前台时调一次，日期变了就换。 */
    fun tickDay() {
        val now = today()
        if (todayFlow.value != now) todayFlow.value = now
    }

    private fun keyOf(tab: NavTab): String? = when (tab) {
        NavTab.CourseTable -> SettingKeys.UI_NAV_TABS_COURSE
        NavTab.Plan -> SettingKeys.UI_NAV_TABS_PLAN
        NavTab.Todo -> SettingKeys.UI_NAV_TABS_TODO
        NavTab.Profile -> SettingKeys.UI_NAV_TABS_PROFILE // 恒 "true"，不写
    }

    private fun today(): String = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)
}
