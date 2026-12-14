package com.workspace.timetable.ui.screens.course.logic

/**
 * 课表簇二级页用到的全部数值常量。
 *
 * 每个常量后面标注来源文档与条目，便于核对；**不得**在页面里内联这些数字。
 */
object CourseSecDefaults {

    // ─── 课程编辑（13）──────────────────────────────────────────────────────

    /** 课程名上限 16 字（13 §3）。 */
    const val COURSE_NAME_MAX = 16

    /** 地点上限 20 字。 */
    const val COURSE_LOCATION_MAX = 20

    /** 教师上限 12 字。 */
    const val COURSE_TEACHER_MAX = 12

    /** 备注上限 200 字。 */
    const val COURSE_NOTE_MAX = 200

    /** 学期周数上限 30，下限 1（13 §7）。 */
    const val SEMESTER_WEEKS_MAX = 30
    const val SEMESTER_WEEKS_MIN = 1

    /** 课表节次数收敛区间 1…30（13 §7「课次数 0 或未读到」）。 */
    const val PERIOD_COUNT_FALLBACK_MIN = 1
    const val PERIOD_COUNT_FALLBACK_MAX = 30

    // ─── 课表设置 / 时间表（14、15）─────────────────────────────────────────

    /** 首次自动建表：13 节 / 45 分钟 / 5 分钟课间 / 19 周 / 周一为周首（13 §5.9 第 4 步）。 */
    const val AUTO_TIMETABLE_PERIODS = 13
    const val AUTO_TIMETABLE_DURATION = 45
    const val AUTO_TIMETABLE_BREAK = 5
    const val AUTO_TIMETABLE_WEEKS = 19
    const val AUTO_SCHEDULE_NAME = "我的课表"
    const val AUTO_TIMETABLE_NAME = "默认时间表"

    /** 时间表编辑页常量（15 §6.1）：默认 8 节、45 分钟、10 分钟课间、首节 08:00。 */
    const val DEFAULT_TIMETABLE_PERIODS = 8
    const val DEFAULT_TIMETABLE_DURATION = 45
    const val DEFAULT_TIMETABLE_BREAK = 10
    const val DEFAULT_FIRST_START_MIN = 8 * 60

    /** 绝对兜底：节次数 0 时按 13 显示（13 §7「没有任何时间表」）。 */
    const val PERIOD_COUNT_WHEN_NO_TIMETABLE = 13

    /** 节次上限 20（15 §6.1）。 */
    const val TIMETABLE_PERIODS_MAX = 20

    /** 时间表名称上限 24 字（15 §1.3）。 */
    const val TIMETABLE_NAME_MAX = 24

    /** 每节课时长 30…90，步长 5（15 §1.3）。 */
    const val DURATION_MIN = 30
    const val DURATION_MAX = 90
    const val DURATION_STEP = 5

    /** 课表设置页「一天课程节数」下拉范围 1…20（14 §3.1 第 6 项）。 */
    const val SETTINGS_PERIOD_COUNT_MAX = 20

    /** 课表名称上限 20 字（14 §3.1 第 1 项）。 */
    const val SCHEDULE_NAME_MAX = 20

    // ─── 外观滑块（14 §3.1 第 16/17/22/23 项）───────────────────────────────

    const val GRID_HEIGHT_MIN = 40
    const val GRID_HEIGHT_MAX = 80
    const val GRID_HEIGHT_DEFAULT = 50

    const val GRID_RADIUS_MIN = 0
    const val GRID_RADIUS_MAX = 16
    const val GRID_RADIUS_DEFAULT = 4

    const val GRID_TEXT_SIZE_MIN = 11
    const val GRID_TEXT_SIZE_MAX = 16
    const val GRID_TEXT_SIZE_DEFAULT = 12

    const val GRID_OPACITY_MIN = 40
    const val GRID_OPACITY_MAX = 100
    const val GRID_OPACITY_STEP = 5
    const val GRID_OPACITY_DEFAULT = 92

    // ─── 课程清单 / 节假日（16）─────────────────────────────────────────────

    /** 课程门数上限 500（16 §5）。 */
    const val COURSE_COUNT_MAX = 500

    /** 节假日上限 30 天（16 §1.2）。 */
    const val HOLIDAY_MAX = 30

    /** 节假日名称上限 20 字（16 §3）。 */
    const val HOLIDAY_NAME_MAX = 20

    // ─── 导入（17）──────────────────────────────────────────────────────────

    /** CSV 列数 7（17 §2.4）。 */
    const val CSV_COLUMN_COUNT = 7

    /** 失败清单默认显示 5 条（17 §2.8）。 */
    const val FAIL_LIST_PREVIEW = 5

    /** 文件较大提示阈值 500 行（17 §2.9）。 */
    const val BIG_FILE_ROWS = 500

    /** 预览列表最多 6 行（17 §2.6）。 */
    const val PREVIEW_ROWS = 6

    /** 教务连续失败 3 次进入 30 秒冷却（17 §4.3）。 */
    const val EDU_FAIL_BEFORE_COOLDOWN = 3
    const val EDU_COOLDOWN_SECONDS = 30

    /** 学校搜索输入上限 20 字符（17 §3.2）。 */
    const val SCHOOL_SEARCH_MAX = 20

    /** 分组标题出现阈值：同组学校数大于 8 才显示（17 §5.5）。 */
    const val SCHOOL_GROUP_TITLE_THRESHOLD = 8

    /** CSV 导入模板文件名（17 §2.4）。 */
    const val CSV_TEMPLATE_FILE_NAME = "课程导入模板.csv"

    /** 课间固定 10 分钟，界面不提供输入项（15 §9 第 17 条）。 */
    const val TIMETABLE_BREAK_FIXED = 10
}
