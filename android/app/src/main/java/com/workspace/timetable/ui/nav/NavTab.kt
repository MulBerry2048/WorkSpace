package com.workspace.timetable.ui.nav

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Person
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 底栏四个页签的**固定**顺序、文案、图标与锁定语义（02 §2.1、05 §6.2）。
 *
 * 顺序固定，不得调整。第 4 个页签的文案、页面标题、路由三处必须是同一个词
 * 「用户」，不得出现「我的」。
 *
 * | 序 | 页签 | 文案（逐字） | 图标 | 锁定 |
 * |---|---|---|---|---|
 * | 1 | 课表页 | 课程表 | `DateRange` | 不锁定，可被页签显示开关关掉 |
 * | 2 | 计划页 | 计划 | `List` | 不锁定，可被关掉 |
 * | 3 | 待办页 | 待办 | `CheckCircle` | 不锁定，可被关掉；唯一有角标的页签 |
 * | 4 | 用户页 | 用户 | `Person` | **锁定：恒显示** |
 *
 * 锁定只表示「不能被隐藏」，不表示「点了没反应」——它和其他三个页签一样
 * 可点、可切、可回顶（02 §2.1）。
 */
enum class NavTab(
    /** 底栏上显示的文案，逐字照抄 02 §2.1。 */
    val label: String,
    /** 页签图标。 */
    val icon: ImageVector,
    /** 是否被锁定（不受「页签显示开关」影响）。 */
    val locked: Boolean,
) {
    /** 课表页：默认起始页。 */
    CourseTable("课程表", Icons.Filled.DateRange, locked = false),

    /**
     * 计划页。
     *
     * 用 `AutoMirrored` 版：`Icons.Filled.List` 已 deprecated，且在 RTL 语言下
     * 列表图标应随文字方向镜像（`Icons.AutoMirrored.Filled.List`）。
     */
    Plan("计划", Icons.AutoMirrored.Filled.List, locked = false),

    /** 待办页：唯一带角标的页签。 */
    Todo("待办", Icons.Filled.CheckCircle, locked = false),

    /** 用户页：恒显示。 */
    Profile("用户", Icons.Filled.Person, locked = true);

    /** 该页签能否被「页签显示开关」关掉（用户页恒开）。 */
    val canBeHidden: Boolean get() = !locked

    /**
     * 三个可关页签里还剩几个开着——「至少保留两个页签」的下限判定要用它
     * （02 §2.5）。用户页恒开，不参与计数。
     */
    companion object {
        /** 可关页签的最少保留数（02 §2.5：三个可关页签里至少保留两个）。 */
        const val MIN_VISIBLE_HIDEABLE: Int = 2

        /** 可关页签的最少可见总数（含锁定的用户页）：2 个可关 + 用户页 = 3。 */
        const val MIN_VISIBLE_TOTAL: Int = MIN_VISIBLE_HIDEABLE + 1

        /** 关闭被拒绝时的提示文案，逐字照抄 02 §2.5 / 05 §6.3。 */
        const val MIN_TABS_HINT: String = "至少保留两个页签"

        /** 用户页不可关闭时的提示文案（05 §6.3）。 */
        const val LOCKED_TAB_HINT: String = "用户页签必须保留"

        /** 按路由判定它属于哪个页签；二级页返回 null。 */
        fun ofRoute(route: Class<*>): NavTab? = when (route) {
            CourseTableRoute::class.java -> CourseTable
            PlanRoute::class.java -> Plan
            TodoRoute::class.java -> Todo
            ProfileRoute::class.java -> Profile
            else -> null
        }
    }
}
