package com.workspace.timetable.ui.screens.course.model

/**
 * 课表簇二级页（S9）用到的行模型。
 *
 * 字段名与顺序严格对齐 03_数据模型 / 14 §6.2 / 15 §6 / 16 §6 / 17 §6.1，
 * 便于 eng-a-core 的 Entity 到位后做一对一映射（本文件不依赖 data 层，编译期零耦合）。
 *
 * 标注：本文件不含假数据，只是纯模型。假数据在 [FakeCourseSecRepo]。
 */

/** `timetable` 表：一套上课时间配置。 */
data class TimetableRow(
    val id: Long = 0L,
    val name: String = "",
    val isDefault: Boolean = false,
    val periodCount: Int = 13,
    val periodDurationMin: Int = 45,
    val breakMin: Int = 10,
    val createdAt: Long = 0L,
)

/** `schedule` 表：一个学期的课程集合，经 [timetableId] 挂在时间表上。 */
data class ScheduleRow(
    val id: Long = 0L,
    val name: String = "",
    val timetableId: Long = 0L,
    val semesterWeeks: Int = 19,
    val createdAt: Long = 0L,
)

/** `period` 表：时间表下的一行节次。`startTime` / `endTime` 为 `HH:mm`。 */
data class PeriodRow(
    val id: Long = 0L,
    val timetableId: Long = 0L,
    val indexNum: Int = 1,
    val startTime: String = "08:00",
    val endTime: String = "08:45",
)

/** `course` 表：按「一天一行」存，多选星期会写多行。 */
data class CourseRow(
    val id: Long = 0L,
    val scheduleId: Long = 0L,
    val name: String = "",
    val location: String = "",
    val teacher: String = "",
    /** 1 = 周一 … 7 = 周日。 */
    val dayOfWeek: Int = 1,
    val startPeriod: Int = 1,
    val endPeriod: Int = 1,
    /** 周次位掩码：第 w 周对应 bit (w-1)，1 基。 */
    val weekBits: Long = 0L,
    val colorKey: String = COLOR_BLUE,
    val note: String = "",
    /** 0 = 不提醒，1 = 准时，2 = 提前。 */
    val remindMode: Int = REMIND_AHEAD,
    val remindAheadMin: Int = 10,
    val remindVibrate: Boolean = true,
    val remindRing: Boolean = true,
    /** 0 = 开始后不提醒，1 = 仅震动，2 = 提醒。 */
    val afterStartPolicy: Int = AFTER_START_VIBRATE,
    val deletedAt: Long? = null,
) {
    val isDeleted: Boolean get() = deletedAt != null
}

/** `course_exception` 表：单周例外（仅本周保存时写位置三字段）。 */
data class CourseExceptionRow(
    val id: Long = 0L,
    val courseId: Long = 0L,
    val weekIndex: Int = 1,
    val dayOfWeek: Int = 1,
    val startPeriod: Int = 1,
    val endPeriod: Int = 1,
    val skipped: Boolean = false,
)

/** `holiday` 表：某张时间表下的不上课日期，一条只对应一个日期。 */
data class HolidayRow(
    val id: Long = 0L,
    val timetableId: Long = 0L,
    /** `yyyy-MM-dd`，定长字符串，字典序即时序。 */
    val date: String = "",
    val name: String = "",
    val createdAt: Long = 0L,
) {
    /** 年份归属由日期前四位决定，不单独存年份列。 */
    val year: Int get() = date.take(4).toIntOrNull() ?: 0
}

/** 教务学校模块行（17 §5.5）。 */
data class EduSchoolRow(
    val key: String = "",
    val name: String = "",
    /** 排序用拼音全拼；未提供时回落校名。 */
    val pinyin: String = "",
    val needCaptcha: Boolean = false,
    val enabled: Boolean = true,
) {
    /** 分组字母：排序键首字符转大写，取不到归入 `#`。 */
    val groupLetter: String
        get() {
            val source = pinyin.ifBlank { name }
            val first = source.firstOrNull() ?: return "#"
            val upper = first.uppercaseChar()
            return if (upper in 'A'..'Z') upper.toString() else "#"
        }

    val sortKey: String get() = pinyin.ifBlank { name }
}

// ─── 常量：颜色池 ────────────────────────────────────────────────────────────

const val COLOR_BLUE = "blue"
const val COLOR_RED = "red"
const val COLOR_ORANGE = "orange"
const val COLOR_PURPLE = "purple"
const val COLOR_GREEN = "green"
const val COLOR_TEAL = "teal"
const val COLOR_PINK = "pink"

/** 完成态专用色，课程配色**不得**使用（13 §9 第 11 条）。 */
const val COLOR_SLATE = "slate"

/** 课程配色七色，顺序固定：蓝、红、橙、紫、绿、青、粉。 */
val COURSE_COLORS: List<String> = listOf(
    COLOR_BLUE, COLOR_RED, COLOR_ORANGE, COLOR_PURPLE, COLOR_GREEN, COLOR_TEAL, COLOR_PINK,
)

/** 页面底色八色（含灰），见 14 §3.1 第 20 项。 */
val BG_COLORS: List<String> = COURSE_COLORS + COLOR_SLATE

/** 课程配色归一化：灰与任何非法值都落到七色之一。 */
fun normalizeCourseColor(raw: String?): String {
    val v = raw?.trim().orEmpty()
    return if (v in COURSE_COLORS) v else COLOR_BLUE
}

/** 页面底色归一化：缺省灰（`slate`）。 */
fun normalizeBgColor(raw: String?): String {
    val v = raw?.trim().orEmpty()
    return if (v in BG_COLORS) v else COLOR_SLATE
}

/** 颜色中文名，用于课程清单页筛选胶囊与下拉项。 */
fun colorLabel(key: String): String = when (key) {
    COLOR_BLUE -> "蓝色"
    COLOR_RED -> "红色"
    COLOR_ORANGE -> "橙色"
    COLOR_PURPLE -> "紫色"
    COLOR_GREEN -> "绿色"
    COLOR_TEAL -> "青色"
    COLOR_PINK -> "粉色"
    COLOR_SLATE -> "灰色"
    else -> "蓝色"
}

// ─── 常量：提醒 ──────────────────────────────────────────────────────────────

const val REMIND_NONE = 0
const val REMIND_AT_START = 1
const val REMIND_AHEAD = 2

const val AFTER_START_NONE = 0
const val AFTER_START_VIBRATE = 1
const val AFTER_START_REMIND = 2

/** 「提前」下拉的 8 档，顺序即下拉顺序（13 §3 提醒档位下拉）。 */
val REMIND_AHEAD_STEPS: List<Int> = listOf(0, 0, 5, 10, 15, 30, 60, 1440)

/** 8 档文案，下标与 [REMIND_AHEAD_STEPS] 对应。 */
val REMIND_AHEAD_LABELS: List<String> = listOf(
    "不提醒", "准时", "提前 5 分钟", "提前 10 分钟",
    "提前 15 分钟", "提前 30 分钟", "提前 1 小时", "提前 1 天",
)

/** 由「提醒方式 + 提前分钟」反查下拉下标；反查不到时回落「提前 10 分钟」。 */
fun remindIndex(mode: Int, aheadMin: Int): Int = when (mode) {
    REMIND_NONE -> 0
    REMIND_AT_START -> 1
    else -> {
        val idx = REMIND_AHEAD_STEPS.indexOf(aheadMin)
        if (idx >= 2) idx else 3
    }
}
