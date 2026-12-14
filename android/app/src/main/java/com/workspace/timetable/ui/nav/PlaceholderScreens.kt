package com.workspace.timetable.ui.nav

import androidx.compose.runtime.Composable

/**
 * **仍在使用的 7 个占位页函数**（23 - 16 已接线 = 7）。
 *
 * ## 这不是最终形态，是「让整树在页面成员交付前也能编译并通过装机验收」的手段
 *
 * 每个占位页显示三行文字：路由类名 / 中文页名 / 待实现归属，二级页另带返回箭头。
 * 装进模拟器后能一眼看出「导航跑通了、只是页面还没来」。
 *
 * ## 已接线清单（16 个，占位函数已删除）
 *
 * | 路由 | 真实页面 | 归属 |
 * |---|---|---|
 * | `CourseEditRoute` | `CourseEditScreen` | eng-d2 |
 * | `CourseSettingsRoute` | `CourseSettingsScreen` | eng-d2 |
 * | `CourseListRoute` | `CourseListScreen` | eng-d2 |
 * | `TimetableListRoute` | `TimetableListScreen` | eng-d2 |
 * | `TimetableEditRoute` | `TimetableEditScreen` | eng-d2 |
 * | `PlanRoute` | `PlanScreen` | eng-e |
 * | `PlanEditRoute` | `PlanEditScreen` | eng-e |
 * | `PlanSettingsRoute` | `PlanSettingsScreen` | eng-e |
 * | `ProjectListRoute` | `ProjectDetailScreen` | eng-e |
 * | `ProfileRoute` | `ProfileScreen` | eng-h |
 * | `SettingsHomeRoute` | `SettingsHomeScreen` | eng-h |
 * | `AppearanceSettingsRoute` | `AppearanceSettingsScreen` | eng-h |
 * | `DataManageRoute` | `DataManageScreen` | eng-h |
 * | `AboutRoute` | `AboutScreen` | eng-h |
 * | `LicenseRoute` | `LicenseScreen` | eng-h |
 * | `PrivacyRoute` | `PrivacyScreen` | eng-h |
 *
 * ## 剩余 7 个占位（各自阻塞原因）
 *
 * | 路由 | 中文页名 | 归属 | 阻塞原因 |
 * |---|---|---|---|
 * | `CourseTableRoute` | 课表页 | eng-d1 | 等 eng-c-design 改 `ui/common/TopBar.kt` + eng-d1 补数据装载 |
 * | `TodoRoute` | 待办页 | eng-f | 等 eng-f 提供「无 ViewModel 参入的入口」 |
 * | `TodoEditRoute` | 待办编辑页 | eng-f | 同上 |
 * | `TodoSettingsRoute` | 待办设置页 | eng-f | 同上 |
 * | `ImportRoute` | 导入页 | eng-d2 | 页面文件未交付 |
 * | `HolidayListRoute` | 节假日列表页 | eng-d2 | 页面文件未交付 |
 * | `EduSchoolListRoute` | 学校列表页 | eng-d2 | 页面文件未交付 |
 *
 * ## 替换方式
 *
 * 由 `ui/nav` 的 owner（eng-g-nav）在 [ScreenBindings] 里把对应的
 * `Placeholder*Page()` 换成真实 composable，然后删除本文件里那个函数。
 * **只有 ScreenBindings.kt 需要改**。
 *
 * ## 验收口径
 *
 * 占位页是临时骨架，验收阶段必须**全部清零**——23 个路由一个不许还剩「待实现」。
 * 清单见 `临时/契约/placeholder-audit.md`。
 */

// ═══════════════════════════════════════════════════════════════════════════
// 主标签页占位（2 个，无返回箭头 —— 02 §5.1：顶栏返回箭头只存在于 19 个二级页）
// ═══════════════════════════════════════════════════════════════════════════

/** 课表页占位。**待 eng-d1 替换为真实页面**（10/11/12 号文档）。 */
@Composable
fun PlaceholderCourseTablePage() {
    PlaceholderPage(
        routeName = "CourseTableRoute",
        pageName = "课表页",
        owner = "eng-d1",
        showBackArrow = false,
        onBack = {},
    )
}

/** 待办页占位。**待 eng-f 替换为真实页面**（30 号文档）。 */
@Composable
fun PlaceholderTodoPage() {
    PlaceholderPage(
        routeName = "TodoRoute",
        pageName = "待办页",
        owner = "eng-f",
        showBackArrow = false,
        onBack = {},
    )
}

// ═══════════════════════════════════════════════════════════════════════════
// 二级页占位（5 个，带返回箭头，一律「出栈一层」）
// ═══════════════════════════════════════════════════════════════════════════

/** 导入页占位。**待 eng-d2 替换为真实页面**（17 号文档）。 */
@Composable
fun PlaceholderImportPage(onBack: () -> Unit) {
    PlaceholderPage("ImportRoute", "导入页", "eng-d2", true, onBack)
}

/** 节假日列表页占位。**待 eng-d2 替换为真实页面**（16 号文档第二部分）。 */
@Composable
fun PlaceholderHolidayListPage(onBack: () -> Unit) {
    PlaceholderPage("HolidayListRoute", "节假日列表页", "eng-d2", true, onBack)
}

/** 学校列表页占位。**待 eng-d2 替换为真实页面**（17 号文档学校列表部分）。 */
@Composable
fun PlaceholderEduSchoolListPage(onBack: () -> Unit) {
    PlaceholderPage("EduSchoolListRoute", "学校列表页", "eng-d2", true, onBack)
}

/** 待办编辑页占位。**待 eng-f 替换为真实页面**（31 号文档）。 */
@Composable
fun PlaceholderTodoEditPage(onBack: () -> Unit) {
    PlaceholderPage("TodoEditRoute", "待办编辑页", "eng-f", true, onBack)
}

/** 待办设置页占位。**待 eng-f 替换为真实页面**（32 号文档）。 */
@Composable
fun PlaceholderTodoSettingsPage(onBack: () -> Unit) {
    PlaceholderPage("TodoSettingsRoute", "待办设置页", "eng-f", true, onBack)
}
