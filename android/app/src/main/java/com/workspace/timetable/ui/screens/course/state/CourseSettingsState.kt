package com.workspace.timetable.ui.screens.course.state

import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.SettingsBounds

/**
 * 14 课表设置页的状态模型。
 *
 * 15 项外观与手势设置 + 节数与学期周数，按「一个 data class 不超过约 40 参数」拆成
 * 4 个小类（数据组 / 显示组 / 外观组 / 滑块组）再由 [CourseSettingsState] 组合。
 */

/** 课表数据组（14 §3.1 第 1~9 项）。 */
data class SettingsDataGroup(
    val scheduleName: String = "",
    /** 「上课时间」摘要，由节次表算出（14 §6.4）。 */
    val periodSummary: String = "",
    val startDate: String = "",
    /** 每周起始日：1 = 星期一，7 = 星期日。 */
    val weekStartDay: Int = 1,
    val currentWeek: Int = 1,
    val periodCount: Int = CourseSecDefaults.AUTO_TIMETABLE_PERIODS,
    val semesterWeeks: Int = CourseSecDefaults.AUTO_TIMETABLE_WEEKS,
    val courseCount: Int = 0,
    val holidayCount: Int = 0,
    /** 周六 / 周日各有几门未删除课程：用于「隐藏周末」确认的触发判据（14 §5.1）。 */
    val saturdayCourseCount: Int = 0,
    val sundayCourseCount: Int = 0,
) {
    val startDateValue: String get() = if (startDate.isBlank()) "未设置" else startDate
    val startDateUnset: Boolean get() = startDate.isBlank()

    val currentWeekValue: String get() = "第 ${currentWeek.coerceAtLeast(1)} 周"
    val periodCountValue: String get() = "$periodCount 节"
    val semesterWeeksValue: String get() = "$semesterWeeks 周"

    /** 门数为 0 时显示「暂无课程」（14 §3.2）。 */
    val courseCountValue: String get() = if (courseCount <= 0) "暂无课程" else "$courseCount 门"

    /** 节假日为 0 天时显示「未设置」（14 §3.2）。 */
    val holidayCountValue: String get() = if (holidayCount <= 0) "未设置" else "$holidayCount 天"

    val weekStartIsMonday: Boolean get() = weekStartDay == 1
}

/** 显示组（14 §3.1 第 10~15、18 项）。 */
data class SettingsDisplayGroup(
    val showSaturday: Boolean = false,
    val showSunday: Boolean = false,
    val showNonCurrentWeek: Boolean = true,
    val gridLine: Boolean = true,
    /** `seamless` / `paged`。 */
    val weekSwitchMode: String = "seamless",
    /** `separate` / `together`。 */
    val gestureAxes: String = "separate",
    val showPeriodTime: Boolean = true,
    /** 「更多外观设置」展开状态，落库并记忆（14 §3.1 第 19 项）。 */
    val moreOpen: Boolean = false,
) {
    val weekSwitchIsSeamless: Boolean get() = weekSwitchMode == "seamless"
    val gestureIsSeparate: Boolean get() = gestureAxes == "separate"
}

/** 外观组（14 §3.1 第 20~22 项）。 */
data class SettingsAppearanceGroup(
    /** 背景色 8 色，含灰（14 §9 第 30 条：底色允许灰）。 */
    val bgColorKey: String = "slate",
    /** 文字颜色 0 白 / 1 深 / 2 自动；3「自定义」禁用不可点。 */
    val textColorOption: Int = 2,
    val gridTextSize: Int = CourseSecDefaults.GRID_TEXT_SIZE_DEFAULT,
)

/** 滑块组（14 §3.1 第 16、17、23 项）：拖动中只改显示，松手才落库（14 §9 第 6 条）。 */
data class SettingsSliderGroup(
    val gridHeight: Int = CourseSecDefaults.GRID_HEIGHT_DEFAULT,
    val gridRadius: Int = CourseSecDefaults.GRID_RADIUS_DEFAULT,
    val gridOpacity: Int = CourseSecDefaults.GRID_OPACITY_DEFAULT,
)

/** 页面级状态。 */
data class CourseSettingsState(
    val loading: Boolean = true,
    /** 读取失败：内容区最上方黄条「部分设置已重置为默认」（14 §4.2）。 */
    val loadError: Boolean = false,
    val data: SettingsDataGroup = SettingsDataGroup(),
    val display: SettingsDisplayGroup = SettingsDisplayGroup(),
    val appearance: SettingsAppearanceGroup = SettingsAppearanceGroup(),
    val sliders: SettingsSliderGroup = SettingsSliderGroup(),
    /** 底部提示条文案，2.4 秒消失（14 §5.4）。 */
    val toast: String? = null,
    /** 减节数确认（非空即对话框打开）。 */
    val pendingReduce: ReducePeriodsImpactUi? = null,
    /** 隐藏周末确认：6 = 周六，7 = 周日；null = 关闭。 */
    val pendingHideDay: Int? = null,
    /** 修改开学时间确认。 */
    val pendingStartDate: PendingStartDateUi? = null,
    /** 改名对话框草稿；null = 对话框关闭。 */
    val renameDraft: String? = null,
    val renameError: String? = null,
    /** 开学时间草稿（`yyyy-MM-dd`）；null = 对话框关闭。 */
    val startDateDraft: String? = null,
    /** 写库失败提示（14 §9 第 20 条：必须接到可见位置）。 */
    val writeError: String? = null,
    /**
     * 就地展开的下拉行（D65）。
     *
     * 取值 `"week"` / `"period"` / `"semester"`；null = 全部收起。
     * **同时只允许展开一行**：展开第二行时前一行必须收起，
     * 否则两列选项会叠在一起，用户不知道自己在选哪个。
     *
     * 为什么需要这个字段：修复前三行是「点一次跳一格」（`nextInCycle`），
     * 从第 1 周调到第 20 周要点 19 次；而原工程是就地弹出选项列表。
     * 展开态必须进状态，否则重组后就丢了。
     */
    val openDropdown: String? = null,
) {
    val canWrite: Boolean get() = !loading && !loadError
}

/** 减节数确认的 UI 载荷（14 §4.4「待确认节数」）。 */
data class ReducePeriodsImpactUi(
    val newPeriodCount: Int,
    val count: Int,
    val minStart: Int,
    val maxEnd: Int,
)

/** 修改开学时间确认的 UI 载荷（14 §4.4「待确认开学日期」）。 */
data class PendingStartDateUi(
    val newDate: String,
    val oldWeek: Int,
    val newWeek: Int,
)

/** 把「待确认节数」渲染成对话框正文（文案原文见 14 §5.2）。 */
fun ReducePeriodsImpactUi.confirmText(): String {
    val range = if (maxEnd > minStart) "第 $minStart~$maxEnd 节" else "第 $minStart 节"
    return "有 $count 门课程在$range，减少节数后它们将不可见，仍要减少？"
}

/** 14 §3.1 第 6 项的节数下拉候选 1…20。 */
val PERIOD_COUNT_OPTIONS: List<Int> = (1..CourseSecDefaults.SETTINGS_PERIOD_COUNT_MAX).toList()

/** 14 §3.1 第 7 项的学期周数候选 1…30。 */
val SEMESTER_WEEK_OPTIONS: List<Int> = (1..CourseSecDefaults.SEMESTER_WEEKS_MAX).toList()

/** 文字颜色 4 档标签；第 4 档「自定义」禁用不可点（14 §9 第 29 条）。 */
val TEXT_COLOR_LABELS: List<String> = listOf("白色", "深色", "自动", "自定义")

/** 背景色 8 色标签顺序（14 §3.1 第 20 项：蓝/红/橙/紫/绿/青/粉/灰）。 */
val BG_COLOR_LABELS: Map<String, String> = mapOf(
    "blue" to "蓝", "red" to "红", "orange" to "橙", "purple" to "紫",
    "green" to "绿", "teal" to "青", "pink" to "粉", "slate" to "灰",
)
