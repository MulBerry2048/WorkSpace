package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.data.db.entity.ScheduleEntity
import com.workspace.timetable.data.db.entity.SettingKeys
import com.workspace.timetable.data.db.entity.TimetableEntity
import com.workspace.timetable.ui.screens.course.CourseSettingsData
import com.workspace.timetable.ui.screens.course.StartDatePreview
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.PeriodMath
import com.workspace.timetable.ui.screens.course.logic.ReducePeriods
import com.workspace.timetable.ui.screens.course.logic.SettingsBounds
import com.workspace.timetable.ui.screens.course.model.CourseRow
import com.workspace.timetable.ui.screens.course.model.normalizeBgColor
import com.workspace.timetable.ui.screens.course.model.normalizeCourseColor
import com.workspace.timetable.ui.screens.course.state.CourseSettingsState
import com.workspace.timetable.ui.screens.course.state.ReducePeriodsImpactUi
import com.workspace.timetable.ui.screens.course.state.SettingsAppearanceGroup
import com.workspace.timetable.ui.screens.course.state.SettingsDataGroup
import com.workspace.timetable.ui.screens.course.state.SettingsDisplayGroup
import com.workspace.timetable.ui.screens.course.state.SettingsSliderGroup
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs

/**
 * 14 课表设置页的**真库实现**（`CourseSettingsRoute` → 课表设置页）。
 *
 * ## 读什么
 * - `TimetableRepository.getSchedulesByTimetable / getSchedule` → 课表名、学期周数、每周起始日
 * - `TimetableRepository.getTimetable` → 节次数、每节分钟、课间
 * - `TimetableConfigRepository.getPeriods` → 节次摘要；`countHolidays` → 节假日条数
 * - `TimetableRepository.getCourses` → 课程数、周六/周日课程数
 * - `SettingsStore.getString/int/boolean(SettingKeys.timetableXxx(timetableId))` → 显示与外观 15 项
 * - `SettingsStore.currentWeek(scheduleId)` → 当前周
 *
 * ## 写什么（硬约束）
 * 课表级设置的键是 **`timetable.<timetableId>.<field>`**（**时间表** id，不是课表 id，
 * 03 §10.4 第 59/60 条）；写一律走 `SettingsStore.put*`，内部是
 * **INSERT OR REPLACE + 写后 SELECT 核对**，**不用 UPDATE**
 * （UPDATE 命中不存在的行会静默成功，造成「改完重进又变回去」）。
 *
 * `timetableId == 0` 时**禁止写任何课表级键**（14 §9 第 13 条），写方法直接返回 false。
 *
 * 少数几项不在设置键里：
 * - **每周起始日**存 `schedule.weekStartDay`（不是设置键）；
 * - **节次数**存 `timetable.periodCount`；
 * - **学期周数**存 `schedule.semesterWeeks`；
 * - **当前周**只能经 `SettingsStore.setCurrentWeek` 写（唯一写入口，03 §10.4 第 63 条）。
 */
class DaoCourseSettingsRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), CourseSettingsData {

    // ── 解析 ────────────────────────────────────────────────────────────────

    /** 解析课表：`scheduleId > 0` 取该张；0 = 当前课表。 */
    private suspend fun resolveSchedule(scheduleId: Long): ScheduleEntity? {
        if (scheduleId > 0L) return timetableRepo.getSchedule(scheduleId)
        val tid = settingsStore.currentTimetableId()
        if (tid > 0L) {
            timetableRepo.getSchedulesByTimetable(tid).minByOrNull { it.id }?.let { return it }
        }
        return timetableRepo.getAllSchedulesSnapshot().minByOrNull { it.id }
    }

    /** 课表级设置用的时间表 id；0 = 不可写。 */
    private suspend fun writableTimetableId(): Long {
        val tid = settingsStore.currentTimetableId()
        if (tid > 0L) return tid
        val schedule = timetableRepo.getAllSchedulesSnapshot().minByOrNull { it.id } ?: return 0L
        return schedule.timetableId
    }

    /** 节次摘要：有 period 行走首末时刻；无则按 periodCount 现算（**不写库**）。 */
    private suspend fun periodSummary(timetable: TimetableEntity): String {
        val rows = runCatching { configRepo.getPeriods(timetable.id) }.getOrDefault(emptyList())
        if (rows.isNotEmpty()) {
            val first = rows.minByOrNull { it.indexNum }
            val last = rows.maxByOrNull { it.indexNum }
            if (first != null && last != null) {
                return "${rows.size} 节 · ${first.startTime}–${last.endTime}"
            }
        }
        val slots = PeriodMath.rebuildFixed(
            firstStartMin = CourseSecDefaults.DEFAULT_FIRST_START_MIN,
            durationMin = timetable.periodDurationMin,
            breakMin = timetable.breakMin,
            count = timetable.periodCount,
        )
        val lastEnd = slots.lastOrNull()?.end ?: "08:45"
        return "${slots.size} 节 · 08:00–$lastEnd"
    }

    // ── 读 ──────────────────────────────────────────────────────────────────

    override suspend fun load(scheduleId: Long): CourseSettingsState {
        val schedule = resolveSchedule(scheduleId)
        // 路由 scheduleId 指向的课表已被删 → 黄条（14 §4.2）；库里一张都没有则不算错误
        val loadError = scheduleId > 0L && schedule == null &&
            runCatching { timetableRepo.countTimetables() }.getOrDefault(0) > 0

        if (schedule == null) {
            return CourseSettingsState(loading = false, loadError = loadError)
        }
        val timetable = runCatching { timetableRepo.getTimetable(schedule.timetableId) }.getOrNull()
        if (timetable == null) {
            return CourseSettingsState(loading = false, loadError = loadError)
        }

        val tid = timetable.id
        val courses = runCatching { timetableRepo.getCourses(schedule.id) }.getOrDefault(emptyList())
        val semesterWeeks = SettingsBounds.semesterWeeks(schedule.semesterWeeks)
        val holidayCount = runCatching { configRepo.countHolidays(tid) }.getOrDefault(0)
        val startDate = settingsStore.getString(SettingKeys.timetableStartDate(tid)).orEmpty()

        return CourseSettingsState(
            loading = false,
            loadError = loadError,
            data = SettingsDataGroup(
                scheduleName = schedule.name,
                periodSummary = periodSummary(timetable),
                startDate = startDate,
                weekStartDay = SettingsBounds.weekStartDay(schedule.weekStartDay),
                // ── 当前周：落库值缺失时必须按开学日算，不能死给第 1 周 ──────────
                //
                // ## 修复的问题（2026-12-18 实测）
                //
                // 原写 `SettingsBounds.currentWeek(settingsStore.currentWeek(schedule.id), …)`。
                // `SettingsStore.currentWeek` 在键不存在时**硬返回 1**，
                // `SettingsBounds.currentWeek` 只是把值夹到 `1..semesterWeeks`。
                // 于是两个「夹范围」叠在一起，**没有任何一步去看开学日**：
                // 设了 `timetable.1.startDate = 2026-09-07`、当天 2026-12-18（第 15 周），
                // 设置页「当前周」仍显示**第 1 周**，而课表页表头同时显示**第 15 周**。
                //
                // ## 修法
                //
                // 落了 `ui.currentWeek.<scheduleId>` 就尊重用户的选择（那是用户手改的，
                // 03 §10.4 第 63 条要求它是唯一写入口）；**没落**才按开学日推算。
                // 用 `getString` 判存在性而不是 `currentWeek()`，因为后者把「没有」和「值是 1」
                // 抹成了同一个结果 —— 这正是本缺陷藏身之处。
                //
                // 推算直接复用本类已有的 [computeWeek]（改开学日时用的同一套算术），
                // 不另写一份，避免两处对「周首是周一还是周日」的理解漂移。
                currentWeek = SettingsBounds.currentWeek(
                    settingsStore
                        .getString(SettingKeys.uiCurrentWeek(schedule.id))
                        ?.toIntOrNull()
                        ?.takeIf { it >= 1 }
                        ?: computeWeek(startDate, schedule.weekStartDay),
                    semesterWeeks,
                ),
                periodCount = SettingsBounds.periodCount(timetable.periodCount),
                semesterWeeks = semesterWeeks,
                courseCount = courses.size,
                holidayCount = holidayCount,
                saturdayCourseCount = courses.count { it.dayOfWeek == 6 },
                sundayCourseCount = courses.count { it.dayOfWeek == 7 },
            ),
            display = SettingsDisplayGroup(
                showSaturday = settingsStore.getBoolean(
                    SettingKeys.timetableShowSaturday(tid),
                    false,
                ),
                showSunday = settingsStore.getBoolean(SettingKeys.timetableShowSunday(tid), false),
                showNonCurrentWeek = settingsStore.getBoolean(
                    SettingKeys.timetableShowNonCurrentWeek(tid),
                    true,
                ),
                gridLine = settingsStore.getBoolean(SettingKeys.timetableGridLine(tid), true),
                weekSwitchMode = SettingsBounds.weekSwitchMode(
                    settingsStore.getString(SettingKeys.timetableWeekSwitchMode(tid)),
                ),
                gestureAxes = SettingsBounds.gestureAxes(
                    settingsStore.getString(SettingKeys.timetableGestureAxes(tid)),
                ),
                showPeriodTime = settingsStore.getBoolean(
                    SettingKeys.timetableShowPeriodTime(tid),
                    true,
                ),
                moreOpen = settingsStore.getBoolean(SettingKeys.timetableMoreOpen(tid), false),
            ),
            appearance = SettingsAppearanceGroup(
                bgColorKey = normalizeBgColor(
                    settingsStore.getString(SettingKeys.timetableBgColorKey(tid)),
                ),
                textColorOption = SettingsBounds.textColorOption(
                    settingsStore.getInt(SettingKeys.timetableTextColorOption(tid), 2),
                ),
                gridTextSize = SettingsBounds.gridTextSize(
                    settingsStore.getInt(
                        SettingKeys.timetableGridTextSize(tid),
                        CourseSecDefaults.GRID_TEXT_SIZE_DEFAULT,
                    ),
                ),
            ),
            sliders = SettingsSliderGroup(
                gridHeight = SettingsBounds.gridHeight(
                    settingsStore.getInt(
                        SettingKeys.timetableGridHeight(tid),
                        CourseSecDefaults.GRID_HEIGHT_DEFAULT,
                    ),
                ),
                gridRadius = SettingsBounds.gridRadius(
                    settingsStore.getInt(
                        SettingKeys.timetableGridRadius(tid),
                        CourseSecDefaults.GRID_RADIUS_DEFAULT,
                    ),
                ),
                gridOpacity = SettingsBounds.opacity(
                    settingsStore.getInt(
                        SettingKeys.timetableGridOpacity(tid),
                        CourseSecDefaults.GRID_OPACITY_DEFAULT,
                    ),
                ),
            ),
        )
    }

    // ── 写：课表名 / 每周起始日 / 当前周 / 节数 / 学期周数 ─────────────────

    /** 课表名：`schedule.name` 与 `timetable.name` 同步写（14 §5.1）。 */
    override suspend fun writeScheduleName(name: String): Boolean {
        val trimmed = name.trim().take(CourseSecDefaults.SCHEDULE_NAME_MAX)
        if (trimmed.isEmpty()) return false
        val schedule = resolveSchedule(0L) ?: return false
        val okSchedule = runCatching {
            timetableRepo.upsertSchedule(schedule.copy(name = trimmed))
        }.isSuccess
        val timetable = runCatching { timetableRepo.getTimetable(schedule.timetableId) }.getOrNull()
        if (timetable != null && timetable.name != trimmed) {
            runCatching { timetableRepo.upsertTimetable(timetable.copy(name = trimmed)) }
        }
        return okSchedule
    }

    /** 每周起始日：存 `schedule.weekStartDay`，只有 7 才算周日、其余归一为 1（周一）。 */
    override suspend fun writeWeekStartDay(day: Int): Boolean {
        val schedule = resolveSchedule(0L) ?: return false
        val normalized = SettingsBounds.weekStartDay(day)
        return runCatching {
            timetableRepo.upsertSchedule(schedule.copy(weekStartDay = normalized))
        }.isSuccess
    }

    /** 当前周：只经 `SettingsStore.setCurrentWeek` 写（唯一写入口）。 */
    override suspend fun writeCurrentWeek(week: Int): Boolean {
        val schedule = resolveSchedule(0L) ?: return false
        val clamped = SettingsBounds.currentWeek(week, schedule.semesterWeeks)
        return settingsStore.setCurrentWeek(schedule.id, clamped)
    }

    /** 节次数：只改 `timetable.periodCount`，**不动 period 表**（14 §6.2）。 */
    override suspend fun writePeriodCount(count: Int): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        val timetable = runCatching { timetableRepo.getTimetable(tid) }.getOrNull() ?: return false
        val clamped = SettingsBounds.periodCount(count)
        return runCatching {
            timetableRepo.upsertTimetable(timetable.copy(periodCount = clamped))
        }.isSuccess
    }

    /** 学期周数：写 `schedule.semesterWeeks` 并把当前周夹到新上界内。 */
    override suspend fun writeSemesterWeeks(weeks: Int, clampedCurrentWeek: Int): Boolean {
        val schedule = resolveSchedule(0L) ?: return false
        val clamped = SettingsBounds.semesterWeeks(weeks)
        val ok = runCatching {
            timetableRepo.upsertSchedule(schedule.copy(semesterWeeks = clamped))
        }.isSuccess
        settingsStore.setCurrentWeek(
            schedule.id,
            SettingsBounds.currentWeek(clampedCurrentWeek, clamped),
        )
        return ok
    }

    // ── 写：显示 8 项 ───────────────────────────────────────────────────────

    override suspend fun writeShowDay(day: Int, show: Boolean): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        val key = if (day == 6) {
            SettingKeys.timetableShowSaturday(tid)
        } else {
            SettingKeys.timetableShowSunday(tid)
        }
        return settingsStore.putBoolean(key, show)
    }

    override suspend fun writeShowNonCurrentWeek(show: Boolean): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return settingsStore.putBoolean(SettingKeys.timetableShowNonCurrentWeek(tid), show)
    }

    override suspend fun writeGridLine(show: Boolean): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return settingsStore.putBoolean(SettingKeys.timetableGridLine(tid), show)
    }

    override suspend fun writeWeekSwitchMode(mode: String): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return settingsStore.put(
            SettingKeys.timetableWeekSwitchMode(tid),
            SettingsBounds.weekSwitchMode(mode),
        )
    }

    override suspend fun writeGestureAxes(mode: String): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return settingsStore.put(
            SettingKeys.timetableGestureAxes(tid),
            SettingsBounds.gestureAxes(mode),
        )
    }

    override suspend fun writeShowPeriodTime(show: Boolean): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return settingsStore.putBoolean(SettingKeys.timetableShowPeriodTime(tid), show)
    }

    override suspend fun writeMoreOpen(open: Boolean): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return settingsStore.putBoolean(SettingKeys.timetableMoreOpen(tid), open)
    }

    // ── 写：外观 4 项 ───────────────────────────────────────────────────────

    override suspend fun writeBgColor(key: String): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return settingsStore.put(SettingKeys.timetableBgColorKey(tid), normalizeBgColor(key))
    }

    /** 文字颜色 4 档；3 = 「自定义」禁用不可点、**不落库**（14 §9 第 29 条）。 */
    override suspend fun writeTextColorOption(option: Int): Boolean {
        if (option == 3) return false
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return settingsStore.putInt(
            SettingKeys.timetableTextColorOption(tid),
            SettingsBounds.textColorOption(option),
        )
    }

    override suspend fun writeGridTextSize(sp: Int): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return settingsStore.putInt(
            SettingKeys.timetableGridTextSize(tid),
            SettingsBounds.gridTextSize(sp),
        )
    }

    // ── 写：滑块 3 项（松手才落库，调用方负责拖动期间不调本方法）───────────

    override suspend fun writeGridHeight(dp: Int): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return settingsStore.putInt(
            SettingKeys.timetableGridHeight(tid),
            SettingsBounds.gridHeight(dp),
        )
    }

    override suspend fun writeGridRadius(dp: Int): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return settingsStore.putInt(
            SettingKeys.timetableGridRadius(tid),
            SettingsBounds.gridRadius(dp),
        )
    }

    override suspend fun writeGridOpacity(percent: Int): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        return settingsStore.putInt(
            SettingKeys.timetableGridOpacity(tid),
            SettingsBounds.opacity(percent),
        )
    }

    // ── 减节数保护（14 §9 第 23 条）─────────────────────────────────────────

    /**
     * 减节数前先查影响：有课程结束节超出新节数时**不落库**，交页面弹确认。
     *
     * 确认后只让课程不可见，**数据保留不删**（`applyReducePeriods` 也只改 periodCount）。
     */
    override suspend fun writePeriodCountIfNoImpact(
        newCount: Int,
        onApplied: (CourseSettingsState) -> Unit,
        onNeedConfirm: (ReducePeriodsImpactUi) -> Unit,
    ) {
        val schedule = resolveSchedule(0L)
        val courses = schedule?.let {
            runCatching { timetableRepo.getCourses(it.id) }.getOrDefault(emptyList())
        } ?: emptyList()

        val impact = ReducePeriods.inspect(courses.map { it.toCourseRow() }, newCount)
        if (impact.hasImpact) {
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
        if (writePeriodCount(newCount)) {
            onApplied(load(0L))
        }
    }

    /** 确认后真正改节数（数据不删，仅让超界课程不可见）。 */
    override suspend fun applyReducePeriods(newCount: Int): Boolean = writePeriodCount(newCount)

    // ── 开学时间 ────────────────────────────────────────────────────────────

    /**
     * 开学时间预演。
     *
     * 当前周按「新学期开学日归一到所在周第一天起算」重算；
     * 与库里当前周相差 ≥ 4 周时才需确认（14 §9 第 5 条）。
     * **首次设置（旧值不存在）不弹确认。**
     */
    override suspend fun prepareStartDate(newDate: String): StartDatePreview {
        val schedule = resolveSchedule(0L)
        val tid = writableTimetableId()
        val oldSetting = if (tid > 0L) {
            settingsStore.getString(SettingKeys.timetableStartDate(tid))
        } else {
            null
        }
        val oldWeek = schedule?.let { settingsStore.currentWeek(it.id) } ?: 1
        val newWeek = computeWeek(newDate, schedule?.weekStartDay ?: 1)
        val needsConfirm = !oldSetting.isNullOrBlank() && abs(newWeek - oldWeek) >= 4
        return StartDatePreview(needsConfirm = needsConfirm, oldWeek = oldWeek, newWeek = newWeek)
    }

    /** 新日期对应第几周；日期在今天之后 → 第 1 周；解析失败 → 第 1 周。 */
    private fun computeWeek(newDate: String, weekStartDay: Int): Int {
        val parsed = runCatching { LocalDate.parse(newDate) }.getOrNull() ?: return 1
        val today = LocalDate.now()
        if (parsed.isAfter(today)) return 1
        val firstDayOfWeek = if (SettingsBounds.weekStartDay(weekStartDay) == 7) {
            DayOfWeek.SUNDAY
        } else {
            DayOfWeek.MONDAY
        }
        val anchor = parsed.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
        val days = ChronoUnit.DAYS.between(anchor, today)
        return (days / 7).toInt() + 1
    }

    override suspend fun writeStartDate(date: String, newWeek: Int): Boolean {
        val tid = writableTimetableId()
        if (tid == 0L) return false
        val ok = settingsStore.put(SettingKeys.timetableStartDate(tid), date)
        val schedule = resolveSchedule(0L)
        if (schedule != null) {
            settingsStore.setCurrentWeek(
                schedule.id,
                SettingsBounds.currentWeek(newWeek, schedule.semesterWeeks),
            )
        }
        return ok
    }

    /** `CourseEntity` → 页面模型（减节数影响判定只需节次与软删态）。 */
    private fun com.workspace.timetable.data.db.entity.CourseEntity.toCourseRow(): CourseRow =
        CourseRow(
            id = id,
            scheduleId = scheduleId,
            name = name,
            location = location.orEmpty(),
            teacher = teacher.orEmpty(),
            dayOfWeek = dayOfWeek,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            weekBits = weekBits.toLong(),
            colorKey = normalizeCourseColor(colorKey),
            note = note.orEmpty(),
            deletedAt = deletedAt,
        )
}
