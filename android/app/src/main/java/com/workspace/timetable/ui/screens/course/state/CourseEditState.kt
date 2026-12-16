package com.workspace.timetable.ui.screens.course.state

import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.WeekBits
import com.workspace.timetable.ui.screens.course.model.REMIND_NONE
import com.workspace.timetable.ui.screens.course.model.remindIndex

/**
 * 13 课程编辑页的状态模型。
 *
 * 按任务书「单个 data class / 函数 / 构造器参数不得超过约 40 个」的铁律，
 * 这里拆成 5 个小 State 类再由 [CourseEditState] 组合，任何一类都不超过 20 个参数。
 */

/** 卡 1 课程信息（13 §2.2 卡 1）。 */
data class CourseInfoState(
    val name: String = "",
    val location: String = "",
    val teacher: String = "",
) {
    /** 课程名去空格后为空即报错（13 §4.3），进入页面即处于此态。 */
    val nameError: Boolean get() = name.trim().isEmpty()

    val nameErrorText: String get() = "请填写课程名"
}

/** 卡 2 周次与时间（13 §2.2 卡 2）。 */
data class CourseWhenState(
    /** 周次位掩码，唯一真相是集合（13 §9 第 5 条）；新建默认**空集**（§9 第 6 条）。 */
    val weekBits: Long = 0L,
    /** 多选星期集合，至少保留一天（§9 第 14 条）。 */
    val days: Set<Int> = emptySet(),
    val startPeriod: Int = 1,
    val endPeriod: Int = 1,
    /** 该课表的节次数上限，决定节次胶囊与选择面板上限。 */
    val periodCount: Int = CourseSecDefaults.AUTO_TIMETABLE_PERIODS,
    /** 该课表的学期周数，决定周次网格格数。 */
    val semesterWeeks: Int = CourseSecDefaults.AUTO_TIMETABLE_WEEKS,
) {
    /** 共几节（面板右列「共 N 节」）。 */
    val span: Int get() = (endPeriod - startPeriod + 1).coerceAtLeast(1)

    val weeksError: Boolean get() = WeekBits.count(weekBits) == 0

    val weeksErrorText: String get() = "请至少选择一周"

    val weeksSummary: String get() = WeekBits.summary(weekBits)

    /** 节次合法：结束不早于起始，且不超出当日节次范围（13 §4.3）。 */
    val periodErrorText: String? get() = when {
        endPeriod < startPeriod -> "结束节不能早于起始节"
        endPeriod > periodCount -> "超出当日节次范围"
        else -> null
    }

    val periodValid: Boolean get() = periodErrorText == null

    /** 节次胶囊文案：「第N节」/「第A节~第B节」，`~` 两侧无空格（13 §9 第 9 条）。 */
    val periodLabel: String get() = if (span > 1) "第${startPeriod}节~第${endPeriod}节" else "第${startPeriod}节"
}

/** 卡 3 颜色标签（13 §2.2 卡 3、§3.1）。 */
data class CourseColorState(
    /** null = 选中「随机」档；否则是七色之一。 */
    val colorKey: String? = null,
) {
    val isRandom: Boolean get() = colorKey == null
}

/** 卡 5 提醒（13 §2.2 卡 5、§4.6）。 */
data class CourseRemindState(
    /** 下拉 8 档下标（0 不提醒 / 1 准时 / 2…7 提前）。 */
    val aheadIndex: Int = 3,
    val vibrate: Boolean = true,
    val ring: Boolean = true,
    /** 开始后三档：0 不提醒 / 1 仅震动 / 2 提醒。 */
    val afterStart: Int = 1,
) {
    val notRemind: Boolean get() = aheadIndex == 0

    /** 「提前」行右侧显示值。 */
    val aheadLabel: String
        get() = com.workspace.timetable.ui.screens.course.model.REMIND_AHEAD_LABELS[aheadIndex.coerceIn(0, 7)]

    /** 提醒方式与提前分钟，落库用（13 §5 选某一提醒档）。 */
    val remindMode: Int
        get() = when (aheadIndex) {
            0 -> REMIND_NONE
            1 -> com.workspace.timetable.ui.screens.course.model.REMIND_AT_START
            else -> com.workspace.timetable.ui.screens.course.model.REMIND_AHEAD
        }

    val remindAheadMin: Int
        get() = if (aheadIndex >= 2) com.workspace.timetable.ui.screens.course.model.REMIND_AHEAD_STEPS[aheadIndex] else 0

    /** 震动行副说明随「提前档 + 开始后三档」联动（13 §4.6 两张表）。 */
    val vibrateDesc: String
        get() = when {
            notRemind -> "提醒时让手机震动（课程开始后不提醒）"
            afterStart == 0 -> "提醒时让手机震动（开始后不提醒）"
            afterStart == 1 -> "提醒时让手机震动（开始后持续震动）"
            else -> "提醒时让手机震动"
        }

    val ringDesc: String
        get() = when {
            notRemind -> "提醒时响铃"
            afterStart == 0 -> "提醒时响铃（开始后不再响铃）"
            afterStart == 1 -> "提醒时响铃（开始后不再响铃）"
            else -> "提醒时响铃"
        }

    /** 双渠道全关黄字：仅当不是「不提醒」且震动与闹铃都关时出现，**不拦保存**（13 §3）。 */
    val bothOffWarning: Boolean get() = !notRemind && !vibrate && !ring
}

/** 卡 4 备注（13 §2.2 卡 4）。 */
data class CourseNoteState(val note: String = "")

/** 页面级状态（组合上面 5 个小类，自身参数远低于 40）。 */
data class CourseEditState(
    val loading: Boolean = true,
    val info: CourseInfoState = CourseInfoState(),
    val whenState: CourseWhenState = CourseWhenState(),
    val color: CourseColorState = CourseColorState(),
    val note: CourseNoteState = CourseNoteState(),
    val remind: CourseRemindState = CourseRemindState(),
    /** 编辑态才有「删除课程」行（13 §2.2）。 */
    val isEdit: Boolean = false,
    val isCopy: Boolean = false,
    /**
     * 编辑态被编辑的那门课的**主键**（新建/复制恒 0）。
     *
     * D44：保存时定位「旧行」用的身份锚点。原项目 `CourseEditViewModel.routeCourseId` 同义。
     */
    val courseId: Long = 0L,
    /**
     * 编辑态进入页面那一刻的**本组原始行：行 id → 天**（新建/复制恒空）。
     *
     * D44：这是保存时定位旧行与「本次取消勾选的天」的**唯一依据**。
     * 曾经 `save()` 用 `existing.filter { it.name == 用户新输入的名字 }` 去猜旧行，
     * 用户一改名就一个都匹配不到 → 每行按 `id = 0` 新增，旧行还留在库里成僵尸行。
     * 旧行的身份与「用户改成了什么名字」无关，只能来自进页时的 id 快照
     * （原项目 `groupRows: Map<Long, Int>` 同义）。
     */
    val originRowDays: Map<Long, Int> = emptyMap(),
    /** 路由带来的作用范围，已按 §1.2 结算（新建/复制恒 allWeeks）。 */
    val scope: String = "allWeeks",
    /** 「本周」是第几周，已按 §9 第 2 条结算。 */
    val weekOfContext: Int = 1,
    /** 是否有任意改动：任一字段被编辑、颜色被点、星期被点、节次被改、提醒被改都置真（13 §5）。 */
    val dirty: Boolean = false,
    /** 保存防重入锁（13 §9 第 12 条）。 */
    val saving: Boolean = false,
    /** 节次时间副行文案；null 表示该课表没有节次时间表。 */
    val periodTimeText: String? = null,
    /** 打开中的浮层。 */
    val sheet: CourseEditSheet = CourseEditSheet.None,
    /** 底部一次性提示文案。 */
    val toast: String? = null,
    /** 保存失败对话框正文；非空即显示。 */
    val saveError: String? = null,
) {
    val title: String
        get() = when {
            isEdit -> "编辑课程"
            isCopy -> "复制课程"
            else -> "添加课程"
        }

    /** 保存条件：加载完成、课程名非空、周次非 0、节次合法（13 §5.9 第 2 步）。 */
    val canSave: Boolean
        get() = !loading &&
            !saving &&
            !info.nameError &&
            !whenState.weeksError &&
            whenState.periodValid

    /** 节次时间副行：无节次表时给可点提示（13 §3）。 */
    val periodTimeHint: String
        get() = periodTimeText ?: "未设置上课时间"
}

/** 课程编辑页的浮层枚举（同一时刻最多一个，13 §2.4）。 */
sealed interface CourseEditSheet {
    data object None : CourseEditSheet
    data object PeriodPicker : CourseEditSheet
    data object DiscardConfirm : CourseEditSheet
    data object DeleteConfirm : CourseEditSheet
    data class Conflict(val otherName: String) : CourseEditSheet
}

/** 从落库行回填表单时的映射（避免页面里散落字段拷贝）。 */
object CourseEditMapper {

    /** 由一行课程 + 本组兄弟行回填：天取本组全部天，颜色取该行色。 */
    fun toState(
        base: com.workspace.timetable.ui.screens.course.model.CourseRow,
        siblingDays: Set<Int>,
        semesterWeeks: Int,
        periodCount: Int,
        periodTimeText: String?,
        scope: String,
        weekOfContext: Int,
        isEdit: Boolean,
        /** 本组原始行（行 id → 天）；编辑保存靠它定位旧行，**与课程名无关**（D44）。 */
        originRowDays: Map<Long, Int> = emptyMap(),
        /** 被编辑的那门课的主键（D44）。 */
        courseId: Long = 0L,
    ): CourseEditState = CourseEditState(
        loading = false,
        info = CourseInfoState(
            name = base.name,
            location = base.location,
            teacher = base.teacher,
        ),
        whenState = CourseWhenState(
            weekBits = base.weekBits,
            days = siblingDays,
            startPeriod = base.startPeriod.coerceAtLeast(1),
            endPeriod = base.endPeriod.coerceAtLeast(base.startPeriod.coerceAtLeast(1)),
            periodCount = periodCount,
            semesterWeeks = semesterWeeks,
        ),
        color = CourseColorState(colorKey = com.workspace.timetable.ui.screens.course.model.normalizeCourseColor(base.colorKey)),
        note = CourseNoteState(note = base.note),
        remind = CourseRemindState(
            aheadIndex = remindIndex(base.remindMode, base.remindAheadMin),
            vibrate = base.remindVibrate,
            ring = base.remindRing,
            afterStart = base.afterStartPolicy,
        ),
        isEdit = isEdit,
        isCopy = false,
        courseId = courseId,
        originRowDays = originRowDays,
        scope = scope,
        weekOfContext = weekOfContext,
        dirty = false,
        periodTimeText = periodTimeText,
    )
}
