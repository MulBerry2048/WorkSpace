package com.workspace.timetable.ui.nav

import androidx.compose.runtime.Composable

/**
 * 23 个路由的占位页函数，一个路由一个函数。
 *
 * 每个函数的 KDoc 都写明「待 eng-xx 替换为真实页面」，页面成员交付后由
 * [ScreenBindings] 一处替换（**只有 ui/nav 的 owner 能改 ScreenBindings.kt**）。
 *
 * 归属（与 eng-lead 的任务书逐条对齐）：
 *
 * | 路由 | 中文页名 | 归属 |
 * |---|---|---|
 * | CourseTableRoute | 课表页 | eng-d1 |
 * | CourseEditRoute | 课程编辑页 | eng-d2 |
 * | CourseSettingsRoute | 课表设置页 | eng-d2 |
 * | CourseListRoute | 课程清单页 | eng-d2 |
 * | HolidayListRoute | 节假日列表页 | eng-d2 |
 * | TimetableListRoute | 时间表列表页 | eng-d2 |
 * | TimetableEditRoute | 时间表编辑页 | eng-d2 |
 * | ImportRoute | 导入页 | eng-d2 |
 * | EduSchoolListRoute | 学校列表页 | eng-d2 |
 * | PlanRoute | 计划页 | eng-e |
 * | PlanEditRoute | 计划编辑页 | eng-e |
 * | PlanSettingsRoute | 计划设置页 | eng-e |
 * | ProjectListRoute | 工程详情页 | eng-e |
 * | TodoRoute | 待办页 | eng-f |
 * | TodoEditRoute | 待办编辑页 | eng-f |
 * | TodoSettingsRoute | 待办设置页 | eng-f |
 * | ProfileRoute | 用户页 | eng-h |
 * | SettingsHomeRoute | 设置首页 | eng-h |
 * | AppearanceSettingsRoute | 外观设置页 | eng-h |
 * | DataManageRoute | 数据管理页 | eng-h |
 * | AboutRoute | 关于页 | eng-h |
 * | LicenseRoute | 开源许可页 | eng-h |
 * | PrivacyRoute | 隐私说明页 | eng-h |
 *
 * 4 个主标签页也先占位：它们没有返回箭头（02 §5.1），但仍然显示三行文字，
 * 保证装机时能看出「导航跑通了」而不是一片空白。
 */

// ═══ 主标签页（4 个，无返回箭头）═══════════════════════════════════════════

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

/** 计划页占位。**待 eng-e 替换为真实页面**（20 号文档）。 */
@Composable
fun PlaceholderPlanPage() {
    PlaceholderPage(
        routeName = "PlanRoute",
        pageName = "计划页",
        owner = "eng-e",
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

/** 用户页占位。**待 eng-h 替换为真实页面**（40 号文档）。 */
@Composable
fun PlaceholderProfilePage() {
    PlaceholderPage(
        routeName = "ProfileRoute",
        pageName = "用户页",
        owner = "eng-h",
        showBackArrow = false,
        onBack = {},
    )
}

// ═══ 二级页（19 个，带返回箭头，一律「出栈一层」）════════════════════════════

/** 课程编辑页占位。**待 eng-d2 替换为真实页面**（13 号文档）。 */
@Composable
fun PlaceholderCourseEditPage(onBack: () -> Unit) {
    PlaceholderPage("CourseEditRoute", "课程编辑页", "eng-d2", true, onBack)
}

/** 课表设置页占位。**待 eng-d2 替换为真实页面**（14 号文档）。 */
@Composable
fun PlaceholderCourseSettingsPage(onBack: () -> Unit) {
    PlaceholderPage("CourseSettingsRoute", "课表设置页", "eng-d2", true, onBack)
}

/** 课程清单页占位。**待 eng-d2 替换为真实页面**（16 号文档第一部分）。 */
@Composable
fun PlaceholderCourseListPage(onBack: () -> Unit) {
    PlaceholderPage("CourseListRoute", "课程清单页", "eng-d2", true, onBack)
}

/** 节假日列表页占位。**待 eng-d2 替换为真实页面**（16 号文档第二部分）。 */
@Composable
fun PlaceholderHolidayListPage(onBack: () -> Unit) {
    PlaceholderPage("HolidayListRoute", "节假日列表页", "eng-d2", true, onBack)
}

/** 时间表列表页占位。**待 eng-d2 替换为真实页面**（15 号文档第一部分）。 */
@Composable
fun PlaceholderTimetableListPage(onBack: () -> Unit) {
    PlaceholderPage("TimetableListRoute", "时间表列表页", "eng-d2", true, onBack)
}

/** 时间表编辑页占位。**待 eng-d2 替换为真实页面**（15 号文档第二部分）。 */
@Composable
fun PlaceholderTimetableEditPage(onBack: () -> Unit) {
    PlaceholderPage("TimetableEditRoute", "时间表编辑页", "eng-d2", true, onBack)
}

/** 导入页占位。**待 eng-d2 替换为真实页面**（17 号文档）。 */
@Composable
fun PlaceholderImportPage(onBack: () -> Unit) {
    PlaceholderPage("ImportRoute", "导入页", "eng-d2", true, onBack)
}

/** 学校列表页占位。**待 eng-d2 替换为真实页面**（17 号文档学校列表部分）。 */
@Composable
fun PlaceholderEduSchoolListPage(onBack: () -> Unit) {
    PlaceholderPage("EduSchoolListRoute", "学校列表页", "eng-d2", true, onBack)
}

/** 计划编辑页占位。**待 eng-e 替换为真实页面**（21 号文档）。 */
@Composable
fun PlaceholderPlanEditPage(onBack: () -> Unit) {
    PlaceholderPage("PlanEditRoute", "计划编辑页", "eng-e", true, onBack)
}

/** 计划设置页占位。**待 eng-e 替换为真实页面**（22 号文档）。 */
@Composable
fun PlaceholderPlanSettingsPage(onBack: () -> Unit) {
    PlaceholderPage("PlanSettingsRoute", "计划设置页", "eng-e", true, onBack)
}

/** 工程详情页占位。**待 eng-e 替换为真实页面**（23 号文档）。 */
@Composable
fun PlaceholderProjectListPage(onBack: () -> Unit) {
    PlaceholderPage("ProjectListRoute", "工程详情页", "eng-e", true, onBack)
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

/** 设置首页占位。**待 eng-h 替换为真实页面**（41 号文档）。 */
@Composable
fun PlaceholderSettingsHomePage(onBack: () -> Unit) {
    PlaceholderPage("SettingsHomeRoute", "设置首页", "eng-h", true, onBack)
}

/** 外观设置页占位。**待 eng-h 替换为真实页面**（42 号文档）。 */
@Composable
fun PlaceholderAppearanceSettingsPage(onBack: () -> Unit) {
    PlaceholderPage("AppearanceSettingsRoute", "外观设置页", "eng-h", true, onBack)
}

/** 数据管理页占位。**待 eng-h 替换为真实页面**（43 号文档）。 */
@Composable
fun PlaceholderDataManagePage(onBack: () -> Unit) {
    PlaceholderPage("DataManageRoute", "数据管理页", "eng-h", true, onBack)
}

/** 关于页占位。**待 eng-h 替换为真实页面**（44 号文档第一部分）。 */
@Composable
fun PlaceholderAboutPage(onBack: () -> Unit) {
    PlaceholderPage("AboutRoute", "关于页", "eng-h", true, onBack)
}

/** 开源许可页占位。**待 eng-h 替换为真实页面**（44 号文档第二部分）。 */
@Composable
fun PlaceholderLicensePage(onBack: () -> Unit) {
    PlaceholderPage("LicenseRoute", "开源许可页", "eng-h", true, onBack)
}

/** 隐私说明页占位。**待 eng-h 替换为真实页面**（44 号文档第三部分）。 */
@Composable
fun PlaceholderPrivacyPage(onBack: () -> Unit) {
    PlaceholderPage("PrivacyRoute", "隐私说明页", "eng-h", true, onBack)
}
