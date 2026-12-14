package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.data.db.entity.PeriodEntity
import com.workspace.timetable.data.db.entity.ScheduleEntity
import com.workspace.timetable.data.db.entity.SettingKeys
import com.workspace.timetable.data.db.entity.TimetableEntity
import com.workspace.timetable.ui.screens.course.DeleteResult
import com.workspace.timetable.ui.screens.course.TimetableListData
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.PeriodMath
import com.workspace.timetable.ui.screens.course.logic.TimetableText
import com.workspace.timetable.ui.screens.course.state.TimetableListState
import com.workspace.timetable.ui.screens.course.state.TimetableRowUi

/**
 * 15 时间表列表页的**真库实现**（`TimetableListRoute` → 时间表列表）。
 *
 * ## 读什么
 * - `TimetableRepository.getAllTimetablesSnapshot()` → 全部时间表（按 `createdAt` 后 `id` 升序）
 * - `TimetableConfigRepository.getPeriods(id).size` → 每行「N 节」
 * - `TimetableRepository.getSchedulesByTimetable(id).size` → 引用课表数（决定删除是否需要改指向）
 * - `SettingsStore.currentTimetableId()` → 「在用」标记
 *
 * ## 撤销窗口（15 §9 第 7 条）
 * 点删除后**库先不动**，只把待删 id 记在内存；5 秒内「撤销」只丢弃 id；
 * 5 秒到期（`commitUndo`）才真正删表 + 改指向 + 清设置键。
 *
 * ## 删除的三条约束
 * 1. 至少保留一个时间表（`countTimetables() <= 1` 直接拦）；
 * 2. 被课表引用时必须在**同一事务**里改 `schedule.timetableId` 指向 + 若删的是默认表则提升另一张 + 最后删表
 *    （`deleteTimetableWithReassign` 保证，否则进程被杀会留下指向已删表的课表）；
 * 3. 删表后清掉该表的设置键前缀 `timetable.<id>.`，避免下次复用到 id 时读到脏设置。
 */
class DaoTimetableListRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), TimetableListData {

    /** 撤销窗口内待删的时间表 id；null = 无待删。 */
    private var pendingUndoId: Long? = null

    override suspend fun load(timetableId: Long): TimetableListState {
        val all = runCatching { timetableRepo.getAllTimetablesSnapshot() }
            .getOrElse { return TimetableListState(loading = false, loadFailed = true) }
            .sortedWith(compareBy({ it.createdAt }, { it.id }))

        // 「在用」标记：路由 timetableId > 0 时以路由为准；否则取当前课表所挂的时间表
        val usingId = if (timetableId > 0L) {
            timetableId
        } else {
            val current = settingsStore.currentTimetableId()
            if (current > 0L) current else all.minByOrNull { it.id }?.id ?: 0L
        }

        val rows = all.map { row ->
            val periodRows = runCatching { configRepo.getPeriods(row.id).size }.getOrDefault(0)
            val refs = runCatching { timetableRepo.getSchedulesByTimetable(row.id).size }.getOrDefault(0)
            TimetableRowUi(
                id = row.id,
                name = row.name,
                periodRows = periodRows,
                refCount = refs,
                isUsing = row.id == usingId,
            )
        }
        return TimetableListState(loading = false, loadFailed = false, rows = rows)
    }

    override suspend fun rename(id: Long, name: String): Boolean {
        val trimmed = name.trim().take(CourseSecDefaults.TIMETABLE_NAME_MAX)
        if (trimmed.isEmpty()) return false
        val row = runCatching { timetableRepo.getTimetable(id) }.getOrNull() ?: return false
        val ok = runCatching { timetableRepo.upsertTimetable(row.copy(name = trimmed)) }.isSuccess
        if (!ok) return false
        // 该时间表下的课表名也同步，避免列表与课表页显示两个名字
        runCatching {
            timetableRepo.getSchedulesByTimetable(id).forEach { schedule ->
                if (schedule.name != trimmed) {
                    timetableRepo.upsertSchedule(schedule.copy(name = trimmed))
                }
            }
        }
        return true
    }

    /**
     * 复制时间表：新建一张（**不继承默认标记**，15 §9 第 18 条）+ 逐节复制。
     *
     * 源表没有 period 行时按 `periodCount / periodDurationMin / breakMin` 现算再写，
     * 保证复制出来的表一定可用。
     */
    override suspend fun copyTimetable(id: Long): Boolean {
        val src = runCatching { timetableRepo.getTimetable(id) }.getOrNull() ?: return false
        val existingNames = runCatching { timetableRepo.getAllTimetablesSnapshot() }
            .getOrDefault(emptyList())
            .map { it.name }
            .toSet()
        val newName = TimetableText.copyName(src.name, existingNames)

        val newId = runCatching {
            timetableRepo.upsertTimetable(
                src.copy(
                    id = 0L,
                    name = newName,
                    isDefault = false,
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }.getOrNull() ?: return false
        if (newId <= 0L) return false

        val periods = runCatching { configRepo.getPeriods(id) }.getOrDefault(emptyList())
        val toWrite = if (periods.isNotEmpty()) {
            periods.map { it.copy(id = 0L, timetableId = newId) }
        } else {
            val slots = PeriodMath.rebuildFixed(
                firstStartMin = CourseSecDefaults.DEFAULT_FIRST_START_MIN,
                durationMin = src.periodDurationMin,
                breakMin = src.breakMin,
                count = src.periodCount,
            )
            slots.mapIndexed { index, slot ->
                PeriodEntity(
                    timetableId = newId,
                    indexNum = index + 1,
                    startTime = slot.start,
                    endTime = slot.end,
                )
            }
        }
        runCatching { timetableRepo.replacePeriods(newId, toWrite) }
        return true
    }

    override suspend fun delete(id: Long, refCount: Int): DeleteResult {
        val total = runCatching { timetableRepo.countTimetables() }.getOrDefault(0)
        if (total <= 1) return DeleteResult(message = "至少保留一个时间表")

        if (refCount <= 0) {
            // 无引用：库先不动，进 5 秒撤销窗口（15 §9 第 7 条）
            pendingUndoId = id
            return DeleteResult(undoableId = id)
        }

        val ok = deleteNow(id)
        if (!ok) return DeleteResult(message = "删除失败，请重试")
        return DeleteResult(message = "已删除，相关课表已改用默认时间表")
    }

    /** 撤销：库从未变过，丢弃待删 id 即可。 */
    override suspend fun cancelUndo() {
        pendingUndoId = null
    }

    /** 撤销窗口到期：真正删表。 */
    override suspend fun commitUndo() {
        val id = pendingUndoId ?: return
        pendingUndoId = null
        deleteNow(id)
    }

    /**
     * 真正删表：同一事务内改指向 + 提升默认 + 删表，再清设置键。
     *
     * 改指向的目标：优先另一张默认表，否则 `createdAt` 最早的那张。
     */
    private suspend fun deleteNow(id: Long): Boolean {
        val all = runCatching { timetableRepo.getAllTimetablesSnapshot() }.getOrDefault(emptyList())
        val target = all.firstOrNull { it.isDefault && it.id != id }
            ?: all.filter { it.id != id }.minByOrNull { it.createdAt }
            ?: return false
        val ok = runCatching { timetableRepo.deleteTimetableWithReassign(id, target.id) }
            .getOrDefault(false)
        if (ok) {
            runCatching { settingsStore.removePrefix("timetable.$id.") }
        }
        return ok
    }

    /**
     * 重建默认时间表：8 节 / 08:00 起 / 每节 45 分钟 / 课间 5 分钟（15 §3.2）。
     *
     * 建表 + 写 8 行 period 两步都成功才返回 true。
     */
    override suspend fun rebuildDefault(): Boolean {
        val slots = PeriodMath.rebuildFixed(
            firstStartMin = CourseSecDefaults.DEFAULT_FIRST_START_MIN,
            durationMin = CourseSecDefaults.DEFAULT_TIMETABLE_DURATION,
            breakMin = CourseSecDefaults.DEFAULT_TIMETABLE_BREAK,
            count = CourseSecDefaults.DEFAULT_TIMETABLE_PERIODS,
        )
        val newId = runCatching {
            timetableRepo.upsertTimetable(
                TimetableEntity(
                    name = CourseSecDefaults.AUTO_TIMETABLE_NAME,
                    isDefault = true,
                    periodCount = CourseSecDefaults.DEFAULT_TIMETABLE_PERIODS,
                    periodDurationMin = CourseSecDefaults.DEFAULT_TIMETABLE_DURATION,
                    breakMin = CourseSecDefaults.DEFAULT_TIMETABLE_BREAK,
                    createdAt = System.currentTimeMillis(),
                ),
            )
        }.getOrNull() ?: return false
        if (newId <= 0L) return false

        val written = runCatching {
            timetableRepo.replacePeriods(
                newId,
                slots.mapIndexed { index, slot ->
                    PeriodEntity(
                        timetableId = newId,
                        indexNum = index + 1,
                        startTime = slot.start,
                        endTime = slot.end,
                    )
                },
            )
        }.getOrDefault(0)
        if (written <= 0) return false

        // 若库里还没有任何课表，补一张并与新时间表关联，避免「有表但无处上课」
        runCatching {
            if (timetableRepo.getSchedulesByTimetable(newId).isEmpty()) {
                timetableRepo.upsertSchedule(
                    ScheduleEntity(
                        name = CourseSecDefaults.AUTO_SCHEDULE_NAME,
                        timetableId = newId,
                        semesterWeeks = CourseSecDefaults.AUTO_TIMETABLE_WEEKS,
                        weekStartDay = 1,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
        runCatching { settingsStore.setCurrentTimetableId(newId) }
        // 清掉上一轮的默认标记，保证「默认时间表」唯一
        runCatching {
            timetableRepo.getAllTimetablesSnapshot()
                .filter { it.id != newId && it.isDefault }
                .forEach { old -> timetableRepo.upsertTimetable(old.copy(isDefault = false)) }
        }
        return true
    }
}
