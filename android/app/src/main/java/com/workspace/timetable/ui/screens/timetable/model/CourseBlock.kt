package com.workspace.timetable.ui.screens.timetable.model

/**
 * 课表页渲染用的课程块（合并「主表 + 该周单周例外」之后的视图模型）。
 *
 * 依据 12 §6.1「浮层不直接查库，它读的是页面状态里的『当前周课程块列表』」，
 * 以及 10 §2.8 第 8 层「主课程块」。
 *
 * 字段数刻意控制在 40 以内（任务书已知坑第 1 条）。
 */
data class CourseBlock(
    /** 课程主键；详情浮层、定位高亮、删除都靠它。 */
    val courseId: Long,
    /** 课程名（必填）。 */
    val name: String,
    /** 上课地点；缺失或全空白时详情浮层整行不渲染。 */
    val location: String?,
    /** 教师；缺失时整行不渲染。 */
    val teacher: String?,
    /** 星期，1 = 周一 … 7 = 周日（恒按 ISO 编号，与每周起始日无关）。 */
    val dayOfWeek: Int,
    /** 起始节（含）。 */
    val startPeriod: Int,
    /** 结束节（含）。 */
    val endPeriod: Int,
    /** 周次位掩码（第 N 周 = 第 N−1 位）。 */
    val weekBits: Int,
    /** 颜色键；未知值由渲染侧回落 slate。 */
    val colorKey: String,
    /** 备注。 */
    val note: String?,
    /** 这一块是否来自「本周」这一周（邻周幽灵屏为 false，用于 45% 不透明度）。 */
    val isCurrentWeek: Boolean,
    /** 这一块所在的绝对周号（邻周按周号登记，10 §2.8 第 6 层 / 11 §3.3）。 */
    val weekNumber: Int,
    /** 是否为邻周幽灵屏的块（幽灵块只有点击切周，没有长按，12 §5）。 */
    val isGhost: Boolean = false,
)

/**
 * 课程块的取值快照：只含渲染与浮层需要的字段，便于在断言里构造。
 */
object CourseBlockSample {

    /** 造一个最小可用的课程块。 */
    fun of(
        courseId: Long = 1L,
        name: String = "高等数学",
        location: String? = "教三-201",
        teacher: String? = "张老师",
        dayOfWeek: Int = 1,
        startPeriod: Int = 1,
        endPeriod: Int = 2,
        weekBits: Int = 0x7FFFF,
        colorKey: String = "blue",
        note: String? = null,
        isCurrentWeek: Boolean = true,
        weekNumber: Int = 1,
        isGhost: Boolean = false,
    ): CourseBlock = CourseBlock(
        courseId = courseId,
        name = name,
        location = location,
        teacher = teacher,
        dayOfWeek = dayOfWeek,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        weekBits = weekBits,
        colorKey = colorKey,
        note = note,
        isCurrentWeek = isCurrentWeek,
        weekNumber = weekNumber,
        isGhost = isGhost,
    )
}
