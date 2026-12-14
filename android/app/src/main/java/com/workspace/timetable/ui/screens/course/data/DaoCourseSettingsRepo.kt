package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.ui.screens.course.CourseSettingsData
import com.workspace.timetable.ui.screens.course.StartDatePreview
import com.workspace.timetable.ui.screens.course.state.CourseSettingsState
import com.workspace.timetable.ui.screens.course.state.ReducePeriodsImpactUi

/**
 * 14 课表设置页的**真库实现**（`CourseSettingsRoute` → 课表设置页）。
 *
 * ## 第 1 轮（骨架轮）：读返回 `loading = false` 的真实空态，写返回 no-op
 *
 * 每个方法 KDoc 写明【第 2 轮要读/写】的 Repository 方法与设置键。
 *
 * ## 设置键的硬约束
 * 课表级设置的键是 **`timetable.<timetableId>.<field>`**（时间表 id，**不是**课表 id，
 * 03 §10.4 第 59/60 条）；写一律走 `SettingsStore.put*`（内部 INSERT OR REPLACE +
 * 写后 SELECT 核对），**不许 UPDATE**（UPDATE 命中不存在的行会静默成功）。
 */
class DaoCourseSettingsRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), CourseSettingsData {

    /**
     * 读全部 15 项设置。
     *
     * 【第 2 轮要读】
     * - `TimetableRepository.getSchedule/getSchedulesByTimetable` → 课表名、学期周数、每周起始日
     * - `TimetableRepository.getTimetable(id)` → 节次数
     * - `TimetableConfigRepository.getPeriods(id)` → 节次摘要；`countHolidays(id)` → 节假日数
     * - `TimetableRepository.getCourses(scheduleId)` → 课程数、周六/周日课程数
     * - `SettingsStore.getString/int/boolean(SettingKeys.timetableXxx(id))` → 显示与外观 15 项
     * - `SettingsStore.currentWeek(scheduleId)` → 当前周
     *
     * 【本轮】`loading = false` + 全默认值（真实空态，不伪造课表配置）。
     */
    override suspend fun load(scheduleId: Long): CourseSettingsState =
        CourseSettingsState(loading = false)

    /** 【第 2 轮】`upsertSchedule(name=)` 与 `upsertTimetable(name=)` 双写（14 §5.1）。本轮 no-op。 */
    override suspend fun writeScheduleName(name: String): Boolean = false

    /** 【第 2 轮】`upsertSchedule(weekStartDay=)`（存 schedule 表，非设置键）。本轮 no-op。 */
    override suspend fun writeWeekStartDay(day: Int): Boolean = false

    /** 【第 2 轮】`SettingsStore.setCurrentWeek(scheduleId, week)`（当前周唯一写入口）。本轮 no-op。 */
    override suspend fun writeCurrentWeek(week: Int): Boolean = false

    /** 【第 2 轮】`upsertTimetable(periodCount=)`，**只写计数不写 period 表**。本轮 no-op。 */
    override suspend fun writePeriodCount(count: Int): Boolean = false

    /** 【第 2 轮】`upsertSchedule(semesterWeeks=)` + 夹紧当前周。本轮 no-op。 */
    override suspend fun writeSemesterWeeks(weeks: Int, clampedCurrentWeek: Int): Boolean = false

    /** 【第 2 轮】`putBoolean(SettingKeys.timetableShowSaturday/ShowSunday(id), show)`。本轮 no-op。 */
    override suspend fun writeShowDay(day: Int, show: Boolean): Boolean = false

    /** 【第 2 轮】`putBoolean(SettingKeys.timetableShowNonCurrentWeek(id), show)`。本轮 no-op。 */
    override suspend fun writeShowNonCurrentWeek(show: Boolean): Boolean = false

    /** 【第 2 轮】`putBoolean(SettingKeys.timetableGridLine(id), show)`。本轮 no-op。 */
    override suspend fun writeGridLine(show: Boolean): Boolean = false

    /** 【第 2 轮】`put(SettingKeys.timetableWeekSwitchMode(id), mode)`。本轮 no-op。 */
    override suspend fun writeWeekSwitchMode(mode: String): Boolean = false

    /** 【第 2 轮】`put(SettingKeys.timetableGestureAxes(id), mode)`。本轮 no-op。 */
    override suspend fun writeGestureAxes(mode: String): Boolean = false

    /** 【第 2 轮】`putInt(SettingKeys.timetableGridHeight(id), dp)`。本轮 no-op。 */
    override suspend fun writeGridHeight(dp: Int): Boolean = false

    /** 【第 2 轮】`putInt(SettingKeys.timetableGridRadius(id), dp)`。本轮 no-op。 */
    override suspend fun writeGridRadius(dp: Int): Boolean = false

    /** 【第 2 轮】`putBoolean(SettingKeys.timetableShowPeriodTime(id), show)`。本轮 no-op。 */
    override suspend fun writeShowPeriodTime(show: Boolean): Boolean = false

    /** 【第 2 轮】`putBoolean(SettingKeys.timetableMoreOpen(id), open)`。本轮 no-op。 */
    override suspend fun writeMoreOpen(open: Boolean): Boolean = false

    /** 【第 2 轮】`put(SettingKeys.timetableBgColorKey(id), key)`（需归一到 8 色含灰）。本轮 no-op。 */
    override suspend fun writeBgColor(key: String): Boolean = false

    /** 【第 2 轮】`putInt(SettingKeys.timetableTextColorOption(id), option)`；3=自定义**不落库**。本轮 no-op。 */
    override suspend fun writeTextColorOption(option: Int): Boolean = false

    /** 【第 2 轮】`putInt(SettingKeys.timetableGridTextSize(id), sp)`。本轮 no-op。 */
    override suspend fun writeGridTextSize(sp: Int): Boolean = false

    /** 【第 2 轮】`putInt(SettingKeys.timetableGridOpacity(id), percent)`（向下取 5 倍数）。本轮 no-op。 */
    override suspend fun writeGridOpacity(percent: Int): Boolean = false

    /**
     * 减节数保护（14 §9 第 23 条）：有课程超出新节数时**不落库**，走 [onNeedConfirm]。
     *
     * 【第 2 轮要读】`TimetableRepository.getCourses(scheduleId)` + `ReducePeriods.inspect`。
     *
     * 【本轮】按「无课程超出」处理：直接走 [onApplied]，节数不变（返回真实空态）。
     * 这不是伪造 —— 骨架轮库里没读到课程，无超出即无可拦，语义自洽。
     */
    override suspend fun writePeriodCountIfNoImpact(
        newCount: Int,
        onApplied: (CourseSettingsState) -> Unit,
        onNeedConfirm: (ReducePeriodsImpactUi) -> Unit,
    ) {
        onApplied(load(0L))
    }

    /** 【第 2 轮】`upsertTimetable(periodCount=)`。本轮 no-op。 */
    override suspend fun applyReducePeriods(newCount: Int): Boolean = false

    /**
     * 开学时间预演。
     *
     * 【第 2 轮要读】旧开学日 `SettingsStore.getString(SettingKeys.timetableStartDate(id))`
     * 与 `currentWeek(scheduleId)`，按新日期重算周次，差 ≥ 4 周才需确认（14 §9 第 5 条）。
     *
     * 【本轮】`needsConfirm = false`、`oldWeek = newWeek = 1`（首次设置不弹确认，语义自洽）。
     */
    override suspend fun prepareStartDate(newDate: String): StartDatePreview =
        StartDatePreview(needsConfirm = false, oldWeek = 1, newWeek = 1)

    /** 【第 2 轮】`put(SettingKeys.timetableStartDate(id))` + `setCurrentWeek`。本轮 no-op。 */
    override suspend fun writeStartDate(date: String, newWeek: Int): Boolean = false
}
