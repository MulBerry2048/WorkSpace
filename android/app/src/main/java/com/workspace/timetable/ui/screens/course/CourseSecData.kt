package com.workspace.timetable.ui.screens.course

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.workspace.timetable.ui.screens.course.logic.ConflictFinder
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.PeriodMath
import com.workspace.timetable.ui.screens.course.logic.Scope
import com.workspace.timetable.ui.screens.course.logic.SettingsBounds
import com.workspace.timetable.ui.screens.course.logic.WeekBits
import com.workspace.timetable.ui.screens.course.logic.WeekContext
import com.workspace.timetable.ui.screens.course.model.CourseRow
import com.workspace.timetable.ui.screens.course.model.PeriodRow
import com.workspace.timetable.ui.screens.course.model.ScheduleRow
import com.workspace.timetable.ui.screens.course.model.TimetableRow
import com.workspace.timetable.ui.screens.course.model.normalizeCourseColor
import com.workspace.timetable.ui.screens.course.state.CourseColorState
import com.workspace.timetable.ui.screens.course.state.CourseEditState
import com.workspace.timetable.ui.screens.course.state.CourseInfoState
import com.workspace.timetable.ui.screens.course.state.CourseNoteState
import com.workspace.timetable.ui.screens.course.state.CourseRemindState
import com.workspace.timetable.ui.screens.course.state.CourseWhenState
import java.util.Calendar

/**
 * 课表簇页面的**数据出口契约**。
 *
 * 为什么需要这一层：eng-a-core 的 `data-api.md` 契约当时尚未就位，而页面必须能编译、能渲染、
 * 能装机。因此这里定义一个只含 UI 所需语义的接口，默认实现是 [FakeCourseSecRepo]（**假数据**）。
 * 接线时由 eng-g-nav 构造 [CourseEditData] 的真实实现（内部调 eng-a-core 的 Repository）传入，
 * 页面本身无需改动。
 *
 * 硬约束（与 13/14/15/16/17 号文档对齐）：
 *  - 所有写设置必须 INSERT OR REPLACE 并紧跟 SELECT 核对，**不许 UPDATE**；
 *  - 保存冲突检测必须在保存时拦截，不许只在 UI 上提示。
 */
interface CourseEditData {

    /** 读当前课表（含时间表、节次数、学期周数、节次时间）后回填表单。 */
    suspend fun load(
        timetableId: Long,
        courseId: Long,
        sourceCourseId: Long,
        isEdit: Boolean,
        isCopy: Boolean,
        scope: String,
        weekOfContext: Int,
    ): CourseEditState

    /** 保存：命中冲突且未强制时返回 [CourseSaveResult.Conflict]，**此时不写库**。 */
    suspend fun save(state: CourseEditState, force: Boolean): CourseSaveResult

    /** 删除：本页恒为全部周次（13 §9 第 23 条）。 */
    suspend fun deleteAllWeeks(state: CourseEditState): Boolean
}

/** 保存结果三态。 */
sealed interface CourseSaveResult {
    data class Success(val firstCourseId: Long, val thisWeekSaved: Boolean) : CourseSaveResult
    data class Conflict(val otherName: String) : CourseSaveResult
    data class Failure(val reason: String) : CourseSaveResult
}

// ─────────────────────────────────────────────────────────────────────────────
// 以下全部是**假数据实现**，契约就位后整体替换。
// 标注：FAKE-DATA —— 无持久化、进程重启即丢；写设置仅进内存 Map。
// ─────────────────────────────────────────────────────────────────────────────

/** 全局内存假库（仅本文件的默认实现使用，页面代码不直接引用）。 */
object CourseSecFakeStore {
    var timetables: MutableList<TimetableRow> = mutableListOf(
        TimetableRow(
            id = 1L,
            name = CourseSecDefaults.AUTO_TIMETABLE_NAME,
            isDefault = true,
            periodCount = CourseSecDefaults.AUTO_TIMETABLE_PERIODS,
            periodDurationMin = CourseSecDefaults.AUTO_TIMETABLE_DURATION,
            breakMin = CourseSecDefaults.AUTO_TIMETABLE_BREAK,
            createdAt = 1L,
        ),
    )
    var schedules: MutableList<ScheduleRow> = mutableListOf(
        ScheduleRow(
            id = 1L,
            name = CourseSecDefaults.AUTO_SCHEDULE_NAME,
            timetableId = 1L,
            semesterWeeks = CourseSecDefaults.AUTO_TIMETABLE_WEEKS,
            createdAt = 1L,
        ),
    )
    var periods: MutableList<PeriodRow> = mutableListOf()
    var courses: MutableList<CourseRow> = mutableListOf()
    var holidays: MutableList<com.workspace.timetable.ui.screens.course.model.HolidayRow> = mutableListOf()

    /** 设置项假存储：键 → 值。真实现必须 INSERT OR REPLACE + SELECT 核对。 */
    var settings: MutableMap<String, String> = mutableMapOf(
        "app.currentTimetableId" to "1",
        "course.lastColorKey" to "blue",
    )

    var nextCourseId: Long = 1L
    var nextTimetableId: Long = 2L

    init {
        resetPeriods(1L, CourseSecDefaults.AUTO_TIMETABLE_PERIODS, CourseSecDefaults.AUTO_TIMETABLE_DURATION, CourseSecDefaults.AUTO_TIMETABLE_BREAK)
    }

    fun resetPeriods(timetableId: Long, count: Int, duration: Int, breakMin: Int) {
        periods.removeAll { it.timetableId == timetableId }
        val slots = PeriodMath.rebuildFixed(
            firstStartMin = CourseSecDefaults.DEFAULT_FIRST_START_MIN,
            durationMin = duration,
            breakMin = breakMin,
            count = count,
        )
        slots.forEachIndexed { index, slot ->
            periods += PeriodRow(
                id = (index + 1).toLong(),
                timetableId = timetableId,
                indexNum = index + 1,
                startTime = slot.start,
                endTime = slot.end,
            )
        }
    }

    fun currentTimetableId(): Long = settings["app.currentTimetableId"]?.toLongOrNull() ?: 0L

    fun currentSchedule(): ScheduleRow? {
        val tid = currentTimetableId()
        return schedules.firstOrNull { it.timetableId == tid } ?: schedules.firstOrNull()
    }

    fun timetableOf(schedule: ScheduleRow?): TimetableRow? =
        timetables.firstOrNull { it.id == schedule?.timetableId } ?: timetables.firstOrNull()

    fun currentWeek(scheduleId: Long): Int =
        settings["ui.currentWeek.$scheduleId"]?.toIntOrNull() ?: 1

    /** 写设置：INSERT OR REPLACE + 立即 SELECT 核对（铁律 3）。 */
    fun putSetting(key: String, value: String): Boolean {
        settings[key] = value
        return settings[key] == value
    }

    fun visibleCourses(scheduleId: Long): List<CourseRow> =
        courses.filter { it.scheduleId == scheduleId && !it.isDeleted }
}

/**
 * **假数据**：仅用于 Compose 预览与离线断言。生产装配走 `dao.data.DaoCourseSecRepo`
 * （`CourseSecRepoHolder.of(context)`）。
 */
class FakeCourseSecRepo : CourseEditData {

    companion object {
        /** 假数据的机器可判标记（`grep IS_FAKE` 即可清点）。 */
        const val IS_FAKE = true
    }

    override suspend fun load(
        timetableId: Long,
        courseId: Long,
        sourceCourseId: Long,
        isEdit: Boolean,
        isCopy: Boolean,
        scope: String,
        weekOfContext: Int,
    ): CourseEditState {
        val store = CourseSecFakeStore
        val schedule = store.currentSchedule()
        val timetable = store.timetableOf(schedule)
        val semesterWeeks = SettingsBounds.semesterWeeks(
            schedule?.semesterWeeks ?: CourseSecDefaults.AUTO_TIMETABLE_WEEKS,
        )
        val periodCount = SettingsBounds.periodCount(timetable?.periodCount ?: CourseSecDefaults.AUTO_TIMETABLE_PERIODS)
        val timeText = periodTimeText(timetable?.id ?: 0L)
        val currentWeek = WeekContext.resolve(
            routeWeek = weekOfContext,
            currentWeek = store.currentWeek(schedule?.id ?: 0L),
        )

        // 编辑态：回填本组所有天（13 §9 第 3 条），并排除已删除课程已被删掉的情形
        if (isEdit) {
            val base = store.courses.firstOrNull { it.id == courseId && !it.isDeleted }
            if (base == null) {
                // 编辑的课程已被删除：不渲染表单，弹「保存失败 / 这门课程已不存在」（13 §7）
                return CourseEditState(
                    loading = false,
                    isEdit = true,
                    saveError = "这门课程已不存在",
                    scope = Scope.ALL_WEEKS,
                ).copy(info = CourseInfoState())
            }
            val siblings = store.visibleCourses(base.scheduleId).filter {
                it.name == base.name &&
                    it.startPeriod == base.startPeriod &&
                    it.endPeriod == base.endPeriod &&
                    it.weekBits == base.weekBits
            }
            val days = siblings.map { it.dayOfWeek }.toSet().ifEmpty { setOf(base.dayOfWeek) }
            return com.workspace.timetable.ui.screens.course.state.CourseEditMapper.toState(
                base = base,
                siblingDays = days,
                semesterWeeks = semesterWeeks,
                periodCount = periodCount,
                periodTimeText = timeText,
                scope = Scope.resolve(scope, isEdit = true),
                weekOfContext = currentWeek,
                isEdit = true,
            )
        }

        // 复制态：照源课抄非位置字段，**清空星期与节次**（02 §3 参数 5d）
        if (isCopy) {
            val src = store.courses.firstOrNull { it.id == sourceCourseId && !it.isDeleted }
            val today = todayDayOfWeek()
            return CourseEditState(
                loading = false,
                info = CourseInfoState(
                    name = src?.name.orEmpty(),
                    location = src?.location.orEmpty(),
                    teacher = src?.teacher.orEmpty(),
                ),
                whenState = CourseWhenState(
                    weekBits = src?.weekBits ?: 0L,
                    days = emptySet(),
                    startPeriod = 1,
                    endPeriod = 1,
                    periodCount = periodCount,
                    semesterWeeks = semesterWeeks,
                ),
                color = CourseColorState(colorKey = normalizeCourseColor(src?.colorKey)),
                note = CourseNoteState(note = src?.note.orEmpty()),
                remind = CourseRemindState(
                    aheadIndex = if (src == null) 3 else com.workspace.timetable.ui.screens.course.model.remindIndex(
                        src.remindMode,
                        src.remindAheadMin,
                    ),
                    vibrate = src?.remindVibrate ?: true,
                    ring = src?.remindRing ?: true,
                    afterStart = src?.afterStartPolicy ?: 1,
                ),
                isEdit = false,
                isCopy = true,
                scope = Scope.ALL_WEEKS,
                weekOfContext = currentWeek,
                dirty = false,
                periodTimeText = timeText,
            )
        }

        // 新建态：课程名空 / 星期=系统今天 / 节次=第 1 节共 1 节 / 周次空集 / 颜色=上次保存用的色
        // （13 §4.2、§9 第 1/6/10 条）
        val lastColor = normalizeCourseColor(store.settings["course.lastColorKey"])
        return CourseEditState(
            loading = false,
            info = CourseInfoState(),
            whenState = CourseWhenState(
                weekBits = 0L,
                days = setOf(todayDayOfWeek()),
                startPeriod = 1,
                endPeriod = 1,
                periodCount = periodCount,
                semesterWeeks = semesterWeeks,
            ),
            color = CourseColorState(colorKey = lastColor),
            note = CourseNoteState(),
            remind = CourseRemindState(),
            isEdit = false,
            isCopy = false,
            scope = Scope.ALL_WEEKS,
            weekOfContext = currentWeek,
            dirty = false,
            periodTimeText = timeText,
        )
    }

    override suspend fun save(state: CourseEditState, force: Boolean): CourseSaveResult {
        val store = CourseSecFakeStore
        val schedule = store.currentSchedule()
            ?: return CourseSaveResult.Failure("没找到可写入的课表")

        // 冲突检测（保存时拦截，13 §5.9 第 5 步）
        if (!force) {
            val template = CourseRow(
                scheduleId = schedule.id,
                name = state.info.name.trim(),
                location = state.info.location.trim(),
                teacher = state.info.teacher.trim(),
                dayOfWeek = 1,
                startPeriod = state.whenState.startPeriod,
                endPeriod = state.whenState.endPeriod,
                weekBits = WeekBits.truncate(state.whenState.weekBits, state.whenState.semesterWeeks),
                colorKey = state.color.colorKey ?: resolveRandomColor(),
            )
            val hit = ConflictFinder.findForDays(
                template = template,
                days = state.whenState.days,
                all = store.visibleCourses(schedule.id),
                excludeIds = excludeIdsFor(state),
            )
            if (hit != null) return CourseSaveResult.Conflict(hit.name)
        }

        val color = state.color.colorKey ?: resolveRandomColor()
        // 结算颜色写回设置：INSERT OR REPLACE + SELECT 核对
        store.putSetting("course.lastColorKey", color)

        var firstId = 0L
        val thisWeek = state.scope == Scope.THIS_WEEK
        state.whenState.days.sorted().forEach { day ->
            val row = CourseRow(
                id = 0L,
                scheduleId = schedule.id,
                name = state.info.name.trim(),
                location = state.info.location.trim(),
                teacher = state.info.teacher.trim(),
                dayOfWeek = day,
                startPeriod = state.whenState.startPeriod,
                endPeriod = state.whenState.endPeriod,
                weekBits = WeekBits.truncate(state.whenState.weekBits, state.whenState.semesterWeeks),
                colorKey = color,
                note = state.note.note.trim(),
                remindMode = state.remind.remindMode,
                remindAheadMin = state.remind.remindAheadMin,
                remindVibrate = state.remind.vibrate,
                remindRing = state.remind.ring,
                afterStartPolicy = state.remind.afterStart,
            )
            // 编辑态按「这一天的原行 id」复用主键（13 §5.9 第 7 步）
            val existing = if (state.isEdit) {
                store.courses.firstOrNull {
                    !it.isDeleted && it.scheduleId == schedule.id && it.dayOfWeek == day &&
                        it.name == state.info.name.trim()
                }
            } else {
                null
            }
            if (existing != null) {
                store.courses[store.courses.indexOf(existing)] = row.copy(id = existing.id)
                if (firstId == 0L) firstId = existing.id
            } else {
                val newId = store.nextCourseId++
                store.courses += row.copy(id = newId)
                if (firstId == 0L) firstId = newId
            }
        }
        return CourseSaveResult.Success(firstCourseId = firstId, thisWeekSaved = thisWeek)
    }

    override suspend fun deleteAllWeeks(state: CourseEditState): Boolean {
        val store = CourseSecFakeStore
        val target = state.info.name.trim()
        if (target.isEmpty()) return false
        val hit = store.courses.filter { !it.isDeleted && it.name == target }
        if (hit.isEmpty()) return false
        hit.forEach { row ->
            store.courses[store.courses.indexOf(row)] = row.copy(deletedAt = System.currentTimeMillis())
        }
        return true
    }

    /** 随机色结算：当前课表内未删除课程的颜色计数，取计数最小者，并列取固定顺序第一个（13 §5.9 第 6 步）。 */
    private fun resolveRandomColor(): String {
        val store = CourseSecFakeStore
        val schedule = store.currentSchedule() ?: return "blue"
        val counts = com.workspace.timetable.ui.screens.course.model.COURSE_COLORS.associateWith { key ->
            store.visibleCourses(schedule.id).count { normalizeCourseColor(it.colorKey) == key }
        }
        val min = counts.values.minOrNull() ?: 0
        return com.workspace.timetable.ui.screens.course.model.COURSE_COLORS.first { counts[it] == min }
    }

    /** 编辑态要排除的行：本组全部兄弟行 + 自己。 */
    private fun excludeIdsFor(state: CourseEditState): Set<Long> {
        if (!state.isEdit) return emptySet()
        val store = CourseSecFakeStore
        val name = state.info.name.trim()
        val siblings = store.courses.filter {
            !it.isDeleted && it.name == name &&
                it.startPeriod == state.whenState.startPeriod &&
                it.endPeriod == state.whenState.endPeriod
        }
        return siblings.map { it.id }.toSet()
    }

    private fun periodTimeText(timetableId: Long): String? {
        val rows = CourseSecFakeStore.periods.filter { it.timetableId == timetableId }.sortedBy { it.indexNum }
        if (rows.isEmpty()) return null
        return "${rows.first().startTime} – ${rows.last().endTime}"
    }

    private fun todayDayOfWeek(): Int {
        val cal = Calendar.getInstance()
        // Calendar: SUNDAY = 1 … SATURDAY = 7；本项目 1 = 周一 … 7 = 周日
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        return if (dow == Calendar.SUNDAY) 7 else dow - 1
    }
}

/** 组合内取默认数据源。 */
@Composable
fun rememberCourseEditData(data: CourseEditData? = null): CourseEditData {
    // 生产装配走真库（DaoCourseEditRepo）；`remember(context)` 保证同一页面重组不重建数据源。
    val context = androidx.compose.ui.platform.LocalContext.current
    return data ?: remember(context) { com.workspace.timetable.ui.screens.course.data.CourseSecRepos.of(context).courseEdit }
}
