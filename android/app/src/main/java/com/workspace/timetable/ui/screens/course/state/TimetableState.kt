package com.workspace.timetable.ui.screens.course.state

import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.PeriodMath

/**
 * 15 第一部分：时间表列表页状态。
 *
 * 五分支渲染：加载 / 读取失败 / 异常空 / 列表 / 页尾提示。
 */
data class TimetableListState(
    val loading: Boolean = true,
    val loadFailed: Boolean = false,
    val rows: List<TimetableRowUi> = emptyList(),
    /** 长按菜单指向的行 id；null = 菜单关闭。 */
    val menuForId: Long? = null,
    /** 新建对话框草稿；null = 关闭。 */
    val createDraft: String? = null,
    val createError: String? = null,
    /** 重命名对话框草稿；null = 关闭。 */
    val renameDraft: String? = null,
    val renameTargetId: Long = 0L,
    val renameError: String? = null,
    /** 删除确认目标 id；null = 关闭。 */
    val deleteTargetId: Long? = null,
    /** 5 秒撤销窗口：待真删的行；null = 无。 */
    val pendingUndoId: Long? = null,
    val toast: String? = null,
    val undoToastVisible: Boolean = false,
) {
    val isEmpty: Boolean get() = !loading && !loadFailed && rows.isEmpty()

    /** 只剩 1 条时：菜单「删除」置灰**并且**页尾提示条出现，两道防线同时存在（15 §9 第 6 条）。 */
    val onlyOne: Boolean get() = rows.size == 1

    val canCreate: Boolean get() = !loadFailed

    /** 待删除行的名称（确认框标题用）。 */
    val deleteTargetName: String
        get() = rows.firstOrNull { it.id == deleteTargetId }?.name.orEmpty()

    /** 删除确认正文按引用数选一套，**不得混用**（15 §9 第 9 条）。 */
    val deleteBody: String
        get() {
            val row = rows.firstOrNull { it.id == deleteTargetId } ?: return ""
            return com.workspace.timetable.ui.screens.course.logic.TimetableText.deleteBody(row.name, row.refCount)
        }
}

/** 时间表列表的一行（15 §5 行模型）。 */
data class TimetableRowUi(
    val id: Long,
    val name: String,
    /** 节次行数；为 0 时副行按「1 节课」显示（15 §7）。 */
    val periodRows: Int,
    /** 被多少张课表引用，决定删除确认正文与是否走撤销窗口。 */
    val refCount: Int,
    val isUsing: Boolean,
) {
    val periodText: String
        get() = com.workspace.timetable.ui.screens.course.logic.TimetableText.periodCountText(periodRows)

    val statusText: String
        get() = com.workspace.timetable.ui.screens.course.logic.TimetableText.usingText(isUsing)
}

/**
 * 15 第二部分：时间表编辑页状态。
 *
 * 拆成三个小类：名称与开关 / 节次列表 / 浮层与提示。
 */
data class TimetableEditState(
    val loading: Boolean = true,
    val isEditMode: Boolean = false,
    val name: String = "",
    val fixedDuration: Boolean = true,
    val durationMin: Int = CourseSecDefaults.DEFAULT_TIMETABLE_DURATION,
    val rows: List<PeriodRowUi> = emptyList(),
    /** 脏标记：改名、改开关、改时长、改任一胶囊、增删行、换序都置真（15 §4.3）。 */
    val dirty: Boolean = false,
    /** 保存防重入（15 §9 第 5 条：必须加）。 */
    val saving: Boolean = false,
    val toast: String? = null,
    val sheet: TimetableEditSheet = TimetableEditSheet.None,
    val saveError: String? = null,
) {
    val nameError: Boolean get() = name.trim().isEmpty()

    /** 名称空时保存不可用；但存在冲突时保存**仍可点**（15 §9 第 6 条）。 */
    val canSave: Boolean get() = !loading && !saving && !nameError

    /** 冲突行下标（0 基），用于汇总条与行底/胶囊变色。 */
    val conflictIndices: List<Int>
        get() = PeriodMath.conflictIndices(rows.map { PeriodMath.Slot(it.start, it.end) })

    val hasConflict: Boolean get() = conflictIndices.isNotEmpty()

    val footerText: String
        get() = PeriodMath.footerText(rows.map { PeriodMath.Slot(it.start, it.end) })

    /** 节数达 20 时「添加一节」置灰（15 §4.11）。 */
    val canAddRow: Boolean get() = rows.size < CourseSecDefaults.TIMETABLE_PERIODS_MAX

    /** 只剩 1 节时删除被拦（15 §4.12）。 */
    val canDeleteRow: Boolean get() = rows.size > 1

    val title: String get() = if (isEditMode) "编辑时间表" else "新建时间表"

    /** 第 1 节开始时刻，固定时长重算的基准；取不到时 08:00。 */
    val firstStartMinutes: Int
        get() = rows.firstOrNull()?.let { PeriodMath.parseMinutes(it.start) }
            ?: CourseSecDefaults.DEFAULT_FIRST_START_MIN
}

/** 时间表编辑页的一行节次。 */
data class PeriodRowUi(
    val indexNum: Int,
    val start: String,
    val end: String,
)

/** 时间表编辑页的浮层。 */
sealed interface TimetableEditSheet {
    data object None : TimetableEditSheet
    data object DiscardConfirm : TimetableEditSheet
    data object RecalcConfirm : TimetableEditSheet
    data object DurationPicker : TimetableEditSheet
    /** 时间滚轮：哪一节、哪一端（`start` / `end`）。 */
    data class TimePicker(val rowIndex: Int, val isStart: Boolean) : TimetableEditSheet
}

/** 提醒：只读胶囊点按无反应、长按才提示「已开启固定时长」（15 §9 第 11 条）。 */
object TimetableEditRules {

    /** 开始胶囊是否可编辑：固定时长关时恒可点；开时仅第 1 节可点（15 §3）。 */
    fun startEditable(rowIndex: Int, fixedDuration: Boolean): Boolean =
        !fixedDuration || rowIndex == 0

    /** 结束胶囊是否可编辑：固定时长开时恒不可点。 */
    fun endEditable(fixedDuration: Boolean): Boolean = !fixedDuration

    /** 追加一节：开始取上一节结束 + 10 分钟，结束取开始 + 当前时长；0 节时以 08:00 为基准。 */
    fun appendRow(rows: List<PeriodRowUi>, durationMin: Int): PeriodRowUi {
        val breakMin = CourseSecDefaults.TIMETABLE_BREAK_FIXED
        val startMin = rows.lastOrNull()?.let { PeriodMath.parseMinutes(it.end)?.plus(breakMin) }
            ?: CourseSecDefaults.DEFAULT_FIRST_START_MIN
        return PeriodRowUi(
            indexNum = rows.size + 1,
            start = PeriodMath.formatMinutes(startMin),
            end = PeriodMath.formatMinutes(startMin + durationMin),
        )
    }

    /** 按新顺序重编号（15 §9 第 12 条：不重编号会出现两个「第 1 节」）。 */
    fun renumber(rows: List<PeriodRowUi>): List<PeriodRowUi> =
        rows.mapIndexed { index, row -> row.copy(indexNum = index + 1) }.take(CourseSecDefaults.TIMETABLE_PERIODS_MAX)

    /** 保存被拦的瞬时提示文案（15 §3）。 */
    fun conflictToast(count: Int): String = "有 $count 处时间冲突，无法保存"
}
