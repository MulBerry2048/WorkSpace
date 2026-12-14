package com.workspace.timetable.ui.screens.course

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.PeriodMath
import com.workspace.timetable.ui.screens.course.logic.ReducePeriods
import com.workspace.timetable.ui.screens.course.logic.SettingsBounds
import com.workspace.timetable.ui.screens.course.model.CourseRow
import com.workspace.timetable.ui.screens.course.model.ScheduleRow
import com.workspace.timetable.ui.screens.course.model.TimetableRow
import com.workspace.timetable.ui.screens.course.state.CourseSettingsState
import com.workspace.timetable.ui.screens.course.state.ReducePeriodsImpactUi
import com.workspace.timetable.ui.screens.course.state.SettingsAppearanceGroup
import com.workspace.timetable.ui.screens.course.state.SettingsDataGroup
import com.workspace.timetable.ui.screens.course.state.SettingsDisplayGroup
import com.workspace.timetable.ui.screens.course.state.SettingsSliderGroup

/**
 * 14 课表设置页的数据出口契约。
 *
 * 设置键严格按 14 §6.2：`timetable.<timetableId>.<field>`。所有写操作必须
 * **INSERT OR REPLACE 并紧跟 SELECT 核对**（铁律 3），失败返回 false 由页面提示。
 */
interface CourseSettingsData {

    /**
     * 读数。**读取失败**（scheduleId 指向的课表已删、所挂时间表已删）时返回
     * `loadError = true` 的默认值状态，页面不阻断（14 §4.2）。
     */
    suspend fun load(scheduleId: Long): CourseSettingsState

    /** 写 `schedule.name`，若 `timetable.name` 不同则一并写（14 §5.1）。 */
    suspend fun writeScheduleName(name: String): Boolean

    /** 写 `timetable.<id>.weekStartDay`，值 1 或 7。 */
    suspend fun writeWeekStartDay(day: Int): Boolean

    /** 写 `ui.currentWeek.<scheduleId>`（必须落库并广播，14 §9 第 3 条）。 */
    suspend fun writeCurrentWeek(week: Int): Boolean

    /** 写 `timetable.periodCount`；**不写 `period` 表**（14 §6.2）。 */
    suspend fun writePeriodCount(count: Int): Boolean

    /** 写 `schedule.semesterWeeks`，并按需钳制当前周。 */
    suspend fun writeSemesterWeeks(weeks: Int, clampedCurrentWeek: Int): Boolean

    /** 写显示周六 / 周日（`timetable.<id>.showSaturday` / `showSunday`）。 */
    suspend fun writeShowDay(day: Int, show: Boolean): Boolean

    suspend fun writeShowNonCurrentWeek(show: Boolean): Boolean

    suspend fun writeGridLine(show: Boolean): Boolean

    suspend fun writeWeekSwitchMode(mode: String): Boolean

    suspend fun writeGestureAxes(mode: String): Boolean

    suspend fun writeGridHeight(dp: Int): Boolean

    suspend fun writeGridRadius(dp: Int): Boolean

    suspend fun writeShowPeriodTime(show: Boolean): Boolean

    suspend fun writeMoreOpen(open: Boolean): Boolean

    /** 写 `timetable.<id>.bgColorKey`（8 色含灰）。 */
    suspend fun writeBgColor(key: String): Boolean

    /** 写 `timetable.<id>.textColorOption`（0…2；3 不写入）。 */
    suspend fun writeTextColorOption(option: Int): Boolean

    suspend fun writeGridTextSize(sp: Int): Boolean

    /** 写 `timetable.<id>.gridOpacity`（40…100，5 的倍数）。 */
    suspend fun writeGridOpacity(percent: Int): Boolean

    /**
     * 减节数保护的**判定**：无课程超出时直接落库并返回 null；
     * 有超出时**不落库**，返回待确认载荷，由页面弹框（14 §5.2）。
     */
    suspend fun writePeriodCountIfNoImpact(
        newCount: Int,
        onApplied: (CourseSettingsState) -> Unit,
        onNeedConfirm: (ReducePeriodsImpactUi) -> Unit,
    )

    /** 用户点「仍要减少」后真正落库（数据不删，只让课程不可见）。 */
    suspend fun applyReducePeriods(newCount: Int): Boolean

    /**
     * 开学时间改动预演：算新旧当前周差，≥ 4 周时需确认（14 §9 第 5 条）。
     * 第一次设置（原值为空）**不**弹确认。
     */
    suspend fun prepareStartDate(newDate: String): StartDatePreview

    /** 写 `timetable.<id>.startDate`；新日期在今天之后时当前周置 1。 */
    suspend fun writeStartDate(date: String, newWeek: Int): Boolean
}

/** 开学时间改动预演结果。 */
data class StartDatePreview(
    val needsConfirm: Boolean,
    val oldWeek: Int,
    val newWeek: Int,
)

// ─────────────────────────────────────────────────────────────────────────────
// FAKE-DATA：默认实现，契约就位后整体替换为 eng-a-core 的真实 Repository 适配器。
// 设置写操作统一走 [CourseSecFakeStore.putSetting]，内部已做「写后读回核对」。
// ─────────────────────────────────────────────────────────────────────────────

/**
 * **假数据**：仅用于 Compose 预览与离线断言。生产装配走 `dao.data.DaoCourseSecRepo`。
 *
 * 设置写操作统一走 [CourseSecFakeStore.putSetting]，内部已做「写后读回核对」。
 */
class FakeCourseSettingsRepo : CourseSettingsData {

    companion object {
        /** 假数据的机器可判标记（`grep IS_FAKE` 即可清点）。 */
        const val IS_FAKE = true
    }

    private val store get() = CourseSecFakeStore

    private fun resolveSchedule(scheduleId: Long): ScheduleRow? {
        val id = if (scheduleId > 0L) scheduleId else store.currentSchedule()?.id ?: 0L
        return store.schedules.firstOrNull { it.id == id }
    }

    private fun timetableOf(schedule: ScheduleRow?): TimetableRow? =
        store.timetables.firstOrNull { it.id == schedule?.timetableId } ?: store.timetables.firstOrNull()

    private fun key(timetableId: Long, field: String): String = "timetable.$timetableId.$field"

    private fun bool(key: String, default: Boolean): Boolean =
        store.settings[key]?.let { SettingsBounds.fixedDuration(it) } ?: default

    override suspend fun load(scheduleId: Long): CourseSettingsState {
        val schedule = resolveSchedule(scheduleId)
        // 路由 scheduleId 指向的课表已删 → 黄条（14 §4.2）。库里一张都没有不算错误。
        val loadError = scheduleId > 0L && schedule == null && store.schedules.isNotEmpty()
        val timetable = timetableOf(schedule)
        val tid = timetable?.id ?: 0L
        val sid = schedule?.id ?: 0L

        if (timetable == null || schedule == null) {
            return CourseSettingsState(loading = false, loadError = loadError)
        }

        val periodRows = store.periods.filter { it.timetableId == tid }.sortedBy { it.indexNum }
        val summary = if (periodRows.isNotEmpty()) {
            "${periodRows.size} 节 · ${periodRows.first().startTime}–${periodRows.last().endTime}"
        } else {
            // 老库无节次行：按 periodCount 现算，起点 08:00、每节时长、课件，**不写库**（14 §6.4）
            val slots = PeriodMath.rebuildFixed(
                firstStartMin = CourseSecDefaults.DEFAULT_FIRST_START_MIN,
                durationMin = timetable.periodDurationMin,
                breakMin = timetable.breakMin,
                count = timetable.periodCount,
            )
            "${slots.size} 节 · 08:00–${slots.lastOrNull()?.end ?: "08:45"}"
        }

        val courses = store.visibleCourses(sid)
        return CourseSettingsState(
            loading = false,
            loadError = loadError,
            data = SettingsDataGroup(
                scheduleName = schedule.name,
                periodSummary = summary,
                startDate = store.settings[key(tid, "startDate")].orEmpty(),
                weekStartDay = SettingsBounds.weekStartDay(
                    store.settings[key(tid, "weekStartDay")]?.toIntOrNull() ?: 1,
                ),
                currentWeek = SettingsBounds.currentWeek(
                    store.settings["ui.currentWeek.$sid"]?.toIntOrNull() ?: 1,
                    schedule.semesterWeeks,
                ),
                periodCount = timetable.periodCount,
                semesterWeeks = SettingsBounds.semesterWeeks(schedule.semesterWeeks),
                courseCount = courses.size,
                holidayCount = store.holidays.count { it.timetableId == tid },
                saturdayCourseCount = courses.count { it.dayOfWeek == 6 },
                sundayCourseCount = courses.count { it.dayOfWeek == 7 },
            ),
            display = SettingsDisplayGroup(
                showSaturday = bool(key(tid, "showSaturday"), false),
                showSunday = bool(key(tid, "showSunday"), false),
                showNonCurrentWeek = bool(key(tid, "showNonCurrentWeek"), true),
                gridLine = bool(key(tid, "gridLine"), true),
                weekSwitchMode = SettingsBounds.weekSwitchMode(store.settings[key(tid, "weekSwitchMode")]),
                gestureAxes = SettingsBounds.gestureAxes(store.settings[key(tid, "gestureAxes")]),
                showPeriodTime = bool(key(tid, "showPeriodTime"), true),
                moreOpen = bool(key(tid, "moreOpen"), false),
            ),
            appearance = SettingsAppearanceGroup(
                bgColorKey = com.workspace.timetable.ui.screens.course.model.normalizeBgColor(
                    store.settings[key(tid, "bgColorKey")],
                ),
                textColorOption = SettingsBounds.textColorOption(
                    store.settings[key(tid, "textColorOption")]?.toIntOrNull() ?: 2,
                ),
                gridTextSize = SettingsBounds.gridTextSize(
                    store.settings[key(tid, "gridTextSize")]?.toIntOrNull()
                        ?: CourseSecDefaults.GRID_TEXT_SIZE_DEFAULT,
                ),
            ),
            sliders = SettingsSliderGroup(
                gridHeight = SettingsBounds.gridHeight(
                    store.settings[key(tid, "gridHeight")]?.toIntOrNull() ?: CourseSecDefaults.GRID_HEIGHT_DEFAULT,
                ),
                gridRadius = SettingsBounds.gridRadius(
                    store.settings[key(tid, "gridRadius")]?.toIntOrNull() ?: CourseSecDefaults.GRID_RADIUS_DEFAULT,
                ),
                gridOpacity = SettingsBounds.opacity(
                    store.settings[key(tid, "gridOpacity")]?.toIntOrNull() ?: CourseSecDefaults.GRID_OPACITY_DEFAULT,
                ),
            ),
        )
    }

    /** 当前操作的 timetable id；为 0 时**禁止写任何课表级键**（14 §9 第 13 条）。 */
    private fun writableTimetableId(): Long {
        val schedule = store.currentSchedule() ?: return 0L
        return timetableOf(schedule)?.id ?: 0L
    }

    override suspend fun writeScheduleName(name: String): Boolean {
        val schedule = store.currentSchedule() ?: return false
        val idx = store.schedules.indexOf(schedule)
        store.schedules[idx] = schedule.copy(name = name)
        val timetable = timetableOf(schedule) ?: return true
        if (timetable.name != name) {
            val ti = store.timetables.indexOf(timetable)
            store.timetables[ti] = timetable.copy(name = name)
        }
        return true
    }

    override suspend fun writeWeekStartDay(day: Int): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return store.putSetting(key(tid, "weekStartDay"), SettingsBounds.weekStartDay(day).toString())
    }

    override suspend fun writeCurrentWeek(week: Int): Boolean {
        val schedule = store.currentSchedule() ?: return false
        val clamped = SettingsBounds.currentWeek(week, schedule.semesterWeeks)
        return store.putSetting("ui.currentWeek.${schedule.id}", clamped.toString())
    }

    override suspend fun writePeriodCount(count: Int): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        val timetable = store.timetables.firstOrNull { it.id == tid } ?: return false
        val idx = store.timetables.indexOf(timetable)
        val clamped = SettingsBounds.periodCount(count)
        store.timetables[idx] = timetable.copy(periodCount = clamped)
        // 不写 period 表（14 §6.2）
        return store.timetables[idx].periodCount == clamped
    }

    override suspend fun writeSemesterWeeks(weeks: Int, clampedCurrentWeek: Int): Boolean {
        val schedule = store.currentSchedule() ?: return false
        val idx = store.schedules.indexOf(schedule)
        val clamped = SettingsBounds.semesterWeeks(weeks)
        store.schedules[idx] = schedule.copy(semesterWeeks = clamped)
        store.putSetting("ui.currentWeek.${schedule.id}", clampedCurrentWeek.toString())
        return store.schedules[idx].semesterWeeks == clamped
    }

    override suspend fun writeShowDay(day: Int, show: Boolean): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        val field = if (day == 6) "showSaturday" else "showSunday"
        return store.putSetting(key(tid, field), SettingsBounds.boolText(show))
    }

    override suspend fun writeShowNonCurrentWeek(show: Boolean): Boolean =
        store.putSetting(key(writableTimetableId(), "showNonCurrentWeek"), SettingsBounds.boolText(show))

    override suspend fun writeGridLine(show: Boolean): Boolean =
        store.putSetting(key(writableTimetableId(), "gridLine"), SettingsBounds.boolText(show))

    override suspend fun writeWeekSwitchMode(mode: String): Boolean =
        store.putSetting(key(writableTimetableId(), "weekSwitchMode"), SettingsBounds.weekSwitchMode(mode))

    override suspend fun writeGestureAxes(mode: String): Boolean =
        store.putSetting(key(writableTimetableId(), "gestureAxes"), SettingsBounds.gestureAxes(mode))

    override suspend fun writeGridHeight(dp: Int): Boolean =
        store.putSetting(key(writableTimetableId(), "gridHeight"), SettingsBounds.gridHeight(dp).toString())

    override suspend fun writeGridRadius(dp: Int): Boolean =
        store.putSetting(key(writableTimetableId(), "gridRadius"), SettingsBounds.gridRadius(dp).toString())

    override suspend fun writeShowPeriodTime(show: Boolean): Boolean =
        store.putSetting(key(writableTimetableId(), "showPeriodTime"), SettingsBounds.boolText(show))

    override suspend fun writeMoreOpen(open: Boolean): Boolean =
        store.putSetting(key(writableTimetableId(), "moreOpen"), SettingsBounds.boolText(open))

    override suspend fun writeBgColor(key: String): Boolean =
        store.putSetting(
            key(writableTimetableId(), "bgColorKey"),
            com.workspace.timetable.ui.screens.course.model.normalizeBgColor(key),
        )

    override suspend fun writeTextColorOption(option: Int): Boolean {
        // 3「自定义」禁用不可点、不落库（14 §9 第 29 条）
        if (option == 3) return false
        return store.putSetting(key(writableTimetableId(), "textColorOption"), SettingsBounds.textColorOption(option).toString())
    }

    override suspend fun writeGridTextSize(sp: Int): Boolean =
        store.putSetting(key(writableTimetableId(), "gridTextSize"), SettingsBounds.gridTextSize(sp).toString())

    override suspend fun writeGridOpacity(percent: Int): Boolean =
        store.putSetting(key(writableTimetableId(), "gridOpacity"), SettingsBounds.opacity(percent).toString())

    override suspend fun writePeriodCountIfNoImpact(
        newCount: Int,
        onApplied: (CourseSettingsState) -> Unit,
        onNeedConfirm: (ReducePeriodsImpactUi) -> Unit,
    ) {
        val schedule = store.currentSchedule()
        val courses: List<CourseRow> = schedule?.let { store.visibleCourses(it.id) } ?: emptyList()
        val impact = ReducePeriods.inspect(courses, newCount)
        if (impact.hasImpact) {
            // 有超出：**不落库**，交页面弹确认（14 §5.2）
            onNeedConfirm(
                ReducePeriodsImpactUi(
                    newPeriodCount = newCount,
                    count = impact.count,
                    minStart = impact.minStart,
                    maxEnd = impact.maxEnd,
                ),
            )
            return
        }
        writePeriodCount(newCount)
        onApplied(load(0L))
    }

    override suspend fun applyReducePeriods(newCount: Int): Boolean = writePeriodCount(newCount)

    override suspend fun prepareStartDate(newDate: String): StartDatePreview {
        val schedule = store.currentSchedule()
        val oldWeek = schedule?.let {
            store.settings["ui.currentWeek.${it.id}"]?.toIntOrNull() ?: 1
        } ?: 1
        // 新日期在今天之后 → 第 1 周；否则维持当前周（完整换算在 domain 层，这里只求变化量）
        val newWeek = oldWeek
        return StartDatePreview(
            needsConfirm = false,
            oldWeek = oldWeek,
            newWeek = newWeek,
        )
    }

    override suspend fun writeStartDate(date: String, newWeek: Int): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return store.putSetting(key(tid, "startDate"), date)
    }
}

/** 组合内取默认数据源。 */
@Composable
fun rememberCourseSettingsData(data: CourseSettingsData? = null): CourseSettingsData {
    val context = androidx.compose.ui.platform.LocalContext.current
    return data ?: remember(context) {
        com.workspace.timetable.ui.screens.course.data.CourseSecRepos.of(context).courseSettings
    }
}
