package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.ui.screens.course.TimetableEditData
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.PeriodMath
import com.workspace.timetable.ui.screens.course.state.PeriodRowUi
import com.workspace.timetable.ui.screens.course.state.TimetableEditState

/**
 * 15 时间表编辑页的**真库实现**（`TimetableEditRoute` → 时间表编辑）。
 *
 * ## 第 1 轮（骨架轮）
 * 读方法返回**新建态的默认 8 节表**（这是真实可用的空态：页面点「新建时间表」本来就该看到
 * 8 节默认值，15 §4.1「新建默认 8 节、08:00 开始、每节 45 分钟、课间 5 分钟」），
 * 写方法返回 no-op。
 */
class DaoTimetableEditRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), TimetableEditData {

    /**
     * 读时间表与逐节起止时间。
     *
     * 【第 2 轮要读】
     * - `TimetableRepository.getTimetable(timetableId)` → 名称、节数、每节分钟
     * - `TimetableConfigRepository.getPeriods(id)` → `PeriodEntity.startTime` / `endTime`
     *   （**不是** `start`/`end`，契约 §2.13）
     * - `SettingsStore.getString(SettingKeys.timetableFixedDuration(id))` → 固定时长开关
     * - 时长由第 1 节反推并夹到 30…90（15 §5）
     *
     * 【本轮】返回**新建默认 8 节**（`isEditMode = false`），逐节时间按
     * 「08:00 起、45 分钟、课间 5 分钟」现算 —— 与文档规定的默认值一致，不是伪造数据。
     * `mode=edit` 时本轮也按新建态处理（读不到库，不谎称是编辑态）。
     */
    override suspend fun load(
        timetableId: Long,
        mode: String,
        routeName: String,
    ): TimetableEditState {
        val slots = PeriodMath.rebuildFixed(
            firstStartMin = CourseSecDefaults.DEFAULT_FIRST_START_MIN,
            durationMin = CourseSecDefaults.DEFAULT_TIMETABLE_DURATION,
            breakMin = CourseSecDefaults.TIMETABLE_BREAK_FIXED,
            count = CourseSecDefaults.DEFAULT_TIMETABLE_PERIODS,
        )
        return TimetableEditState(
            loading = false,
            isEditMode = false,
            name = routeName,
            fixedDuration = true,
            durationMin = CourseSecDefaults.DEFAULT_TIMETABLE_DURATION,
            rows = slots.mapIndexed { index, slot ->
                PeriodRowUi(indexNum = index + 1, start = slot.start, end = slot.end)
            },
            dirty = false,
        )
    }

    /**
     * 保存。
     *
     * 【第 2 轮要写】
     * - 编辑态：`upsertTimetable(id=传入 id)`（**必须沿用传入 id**，15 §9 第 1 条）
     * - 新建态：`upsertTimetable(isDefault=false)`
     * - 节次：`TimetableRepository.replacePeriods(id, rows)`（整份覆盖，内部保证时序）
     * - 固定时长：`SettingsStore.put(SettingKeys.timetableFixedDuration(id))`
     *
     * 【本轮】no-op，返回 false（页面提示「保存失败，请重试」，不伪装成功）。
     */
    override suspend fun save(state: TimetableEditState, timetableId: Long): Boolean = false
}
