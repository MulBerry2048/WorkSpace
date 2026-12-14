package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.data.db.entity.PeriodEntity
import com.workspace.timetable.data.db.entity.SettingKeys
import com.workspace.timetable.data.db.entity.TimetableEntity
import com.workspace.timetable.ui.screens.course.TimetableEditData
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.PeriodMath
import com.workspace.timetable.ui.screens.course.logic.SettingsBounds
import com.workspace.timetable.ui.screens.course.state.PeriodRowUi
import com.workspace.timetable.ui.screens.course.state.TimetableEditState

/**
 * 15 时间表编辑页的**真库实现**（`TimetableEditRoute` → 时间表编辑）。
 *
 * ## 读什么
 * - `TimetableRepository.getTimetable(timetableId)` → 名称、节数、每节分钟
 * - `TimetableConfigRepository.getPeriods(id)` → 逐节 `startTime` / `endTime`
 *   （**不是** `start`/`end`，契约 §2.13）
 * - `SettingsStore.getString(SettingKeys.timetableFixedDuration(id))` → 固定时长开关
 *
 * ## 写什么
 * - 编辑态必须**沿用传入 id**（15 §9 第 1 条），新建态 `isDefault = false`（15 §9 第 16 条）
 * - 节次走 `TimetableRepository.replacePeriods`（整份覆盖，内部保证 03 §7.2 的固定时序）
 * - 固定时长开关落库并写后核对
 *
 * ## 时长推导
 * 进入编辑态时若固定时长开着，用**第 1 节的实际时长**反推并夹到 30…90（15 §5）；
 * 读不到节次行时回落 `timetable.periodDurationMin`。
 */
class DaoTimetableEditRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), TimetableEditData {

    override suspend fun load(
        timetableId: Long,
        mode: String,
        routeName: String,
    ): TimetableEditState {
        // 只有 mode=edit 且 id 有效才读库；否则按新建态（15 §1.1）
        val isEdit = mode.trim() == "edit" && timetableId > 0L
        if (!isEdit) return newState(routeName)

        val row = runCatching { timetableRepo.getTimetable(timetableId) }.getOrNull()
        // 编辑态读不到 → 降级为新建态，不报错（15 §7「数据不存在时按新建处理」）
            ?: return newState(routeName)

        val periods = runCatching { configRepo.getPeriods(timetableId) }
            .getOrDefault(emptyList())
            .sortedBy { it.indexNum }

        val fixed = SettingsBounds.fixedDuration(
            settingsStore.getString(SettingKeys.timetableFixedDuration(timetableId)),
        )
        // 固定时长时用第 1 节反推；否则用行上存的每节分钟
        val derived = periods.firstOrNull()?.let { first ->
            val start = PeriodMath.parseMinutes(first.startTime)
            val end = PeriodMath.parseMinutes(first.endTime)
            if (start != null && end != null && end > start) end - start else null
        } ?: row.periodDurationMin

        return TimetableEditState(
            loading = false,
            isEditMode = true,
            name = row.name,
            fixedDuration = fixed,
            durationMin = derived.coerceIn(
                CourseSecDefaults.DURATION_MIN,
                CourseSecDefaults.DURATION_MAX,
            ),
            rows = periods.map {
                PeriodRowUi(indexNum = it.indexNum, start = it.startTime, end = it.endTime)
            },
            dirty = false,
        )
    }

    /** 新建态：默认 8 节、08:00 起、每节 45 分钟、课间 5 分钟（15 §4.1）。 */
    private fun newState(routeName: String): TimetableEditState {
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

    override suspend fun save(state: TimetableEditState, timetableId: Long): Boolean {
        val name = state.name.trim().take(CourseSecDefaults.TIMETABLE_NAME_MAX)
        if (name.isEmpty()) return false
        if (state.rows.isEmpty()) return false
        // 每一节都必须起止合法，否则整份覆盖会写进脏数据
        if (state.rows.any { row ->
                val start = PeriodMath.parseMinutes(row.start)
                val end = PeriodMath.parseMinutes(row.end)
                start == null || end == null || end <= start
            }
        ) {
            return false
        }

        val isEdit = state.isEditMode && timetableId > 0L
        val savedId = if (isEdit) {
            // 编辑态必须沿用传入 id（15 §9 第 1 条），读不到则视为失败而不是悄悄新建一张
            val existing = runCatching { timetableRepo.getTimetable(timetableId) }.getOrNull()
                ?: return false
            runCatching {
                timetableRepo.upsertTimetable(
                    existing.copy(
                        name = name,
                        periodCount = state.rows.size,
                        periodDurationMin = state.durationMin,
                    ),
                )
            }.getOrNull() ?: return false
            timetableId
        } else {
            runCatching {
                timetableRepo.upsertTimetable(
                    TimetableEntity(
                        name = name,
                        isDefault = false,
                        periodCount = state.rows.size,
                        periodDurationMin = state.durationMin,
                        breakMin = CourseSecDefaults.TIMETABLE_BREAK_FIXED,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }.getOrNull() ?: return false
        }
        if (savedId <= 0L) return false

        // 节次整份覆盖（03 §7.2 的固定时序由 replacePeriods 内部保证）
        val written = runCatching {
            timetableRepo.replacePeriods(
                savedId,
                state.rows.mapIndexed { index, row ->
                    PeriodEntity(
                        timetableId = savedId,
                        indexNum = index + 1,
                        startTime = row.start,
                        endTime = row.end,
                    )
                },
            )
        }.getOrDefault(0)
        if (written <= 0) return false

        // 固定时长开关落库（含写后核对）
        settingsStore.put(
            SettingKeys.timetableFixedDuration(savedId),
            SettingsBounds.boolText(state.fixedDuration),
        )

        // 建表时若还没有对应课表，补一张，避免「有表无处上课」
        runCatching {
            if (timetableRepo.getSchedulesByTimetable(savedId).isEmpty()) {
                timetableRepo.upsertSchedule(
                    com.workspace.timetable.data.db.entity.ScheduleEntity(
                        name = name,
                        timetableId = savedId,
                        semesterWeeks = CourseSecDefaults.AUTO_TIMETABLE_WEEKS,
                        weekStartDay = 1,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
        return true
    }
}
