package com.workspace.timetable.ui.screens.course

import com.workspace.timetable.ui.nav.CourseEditRoute
import com.workspace.timetable.ui.nav.CourseListRoute
import com.workspace.timetable.ui.nav.CourseSettingsRoute
import com.workspace.timetable.ui.nav.EduSchoolListRoute
import com.workspace.timetable.ui.nav.HolidayListRoute
import com.workspace.timetable.ui.nav.ImportRoute
import com.workspace.timetable.ui.nav.TimetableEditRoute
import com.workspace.timetable.ui.nav.TimetableListRoute

/**
 * 课表簇 8 个页面的路由构造器。
 *
 * 页面内部一律用这些函数构造路由对象再交给 `onNavigate: (Any) -> Unit`，
 * **不自己定义路由类**（路由类归 eng-g-nav 的 `ui/nav/Routes.kt`）。
 *
 * 这样写的额外好处：参数名/默认值在编译期就被 [com.workspace.timetable.ui.nav] 的真实
 * 路由声明校验，写错一个参数名立刻编译失败，而不是运行期跳转失败。
 */
object CourseSecRoutes {

    /** 课程编辑（13）。`from` / `scope` / `weekOfContext` 按入口语义传。 */
    fun courseEdit(
        timetableId: Long = 0L,
        courseId: Long = 0L,
        mode: String = "create",
        sourceCourseId: Long = 0L,
        from: String = "",
        scope: String = "",
        weekOfContext: Int = 0,
    ): CourseEditRoute = CourseEditRoute(
        timetableId = timetableId,
        courseId = courseId,
        mode = mode,
        sourceCourseId = sourceCourseId,
        from = from,
        scope = scope,
        weekOfContext = weekOfContext,
    )

    /** 课表设置（14）。 */
    fun courseSettings(scheduleId: Long = 0L, anchor: String = ""): CourseSettingsRoute =
        CourseSettingsRoute(scheduleId = scheduleId, anchor = anchor)

    /** 时间表列表（15 第一部分）。 */
    fun timetableList(timetableId: Long = 0L): TimetableListRoute =
        TimetableListRoute(timetableId = timetableId)

    /** 时间表编辑（15 第二部分）。 */
    fun timetableEdit(timetableId: Long = 0L, mode: String = "create", name: String = ""): TimetableEditRoute =
        TimetableEditRoute(timetableId = timetableId, mode = mode, name = name)

    /** 课程清单（16 第一部分）。`weekDay` 0 = 不筛。 */
    fun courseList(weekDay: Int = 0): CourseListRoute = CourseListRoute(weekDay = weekDay)

    /** 节假日列表（16 第二部分）。`year` 声明保留但不消费。 */
    fun holidayList(year: Int = 0): HolidayListRoute = HolidayListRoute(year = year)

    /**
     * 导入（17）。`defaultSource` / `returnTo` 声明保留但不消费；
     * `pickedSchoolKey` / `pickedSchoolName` 是选校回填的真实消费参数（D38）。
     */
    fun import(
        defaultSource: String = "FILE",
        returnTo: String = "course",
        pickedSchoolKey: String = "",
        pickedSchoolName: String = "",
    ): ImportRoute = ImportRoute(
        defaultSource = defaultSource,
        returnTo = returnTo,
        pickedSchoolKey = pickedSchoolKey,
        pickedSchoolName = pickedSchoolName,
    )

    /** 学校列表（17）。`from` = `import` 选校 / `manage` 管理。 */
    fun eduSchoolList(from: String = "import"): EduSchoolListRoute = EduSchoolListRoute(from = from)
}

/**
 * 课表设置页 `anchor` 的合法值（14 §3.1、02 §7.2）。
 *
 * 非法值落回空串 = 不定位；**不得**自动转小写去猜用户意思。
 */
object CourseSettingsAnchor {
    const val APPEARANCE = "appearance"

    /** 收到任意字符串后归一化：只认 `appearance`，其余一律不定位。 */
    fun normalize(raw: String): String = if (raw.trim() == APPEARANCE) APPEARANCE else ""
}

/** 学校列表页 `from` 的合法值（17 §1.1）；非法值落回 `import`。 */
object EduSchoolMode {
    const val IMPORT = "import"
    const val MANAGE = "manage"

    fun normalize(raw: String): String = if (raw.trim() == MANAGE) MANAGE else IMPORT

    fun isManage(raw: String): Boolean = normalize(raw) == MANAGE
}
