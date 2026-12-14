package com.workspace.timetable.ui.screens.course

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.PeriodMath
import com.workspace.timetable.ui.screens.course.logic.SettingsBounds
import com.workspace.timetable.ui.screens.course.logic.TimetableText
import com.workspace.timetable.ui.screens.course.model.PeriodRow
import com.workspace.timetable.ui.screens.course.model.ScheduleRow
import com.workspace.timetable.ui.screens.course.model.TimetableRow
import com.workspace.timetable.ui.screens.course.state.PeriodRowUi
import com.workspace.timetable.ui.screens.course.state.TimetableEditState
import com.workspace.timetable.ui.screens.course.state.TimetableListState
import com.workspace.timetable.ui.screens.course.state.TimetableRowUi

/**
 * 15 第一部分：时间表列表页的数据出口契约。
 */
interface TimetableListData {

    /** 一次性快照读取（不是持续订阅，15 §6.1）；按创建时间升序。 */
    suspend fun load(timetableId: Long): TimetableListState

    suspend fun rename(id: Long, name: String): Boolean

    /** 复制：克隆行及其全部节次，名称「原名 副本」，**不继承默认标记**（15 §9 第 18 条）。 */
    suspend fun copyTimetable(id: Long): Boolean

    /**
     * 删除。返回是否进入撤销窗口与提示文案：
     *  - 引用数 0 → 只从列表移除、**不写库**，进 5 秒撤销窗口；
     *  - 引用数 > 0 → 立即删库（同一事务内先改引用与默认标记），**不给撤销窗口**。
     */
    suspend fun delete(id: Long, refCount: Int): DeleteResult

    /** 撤销窗口内点「撤销」：库从未变过，只需清窗口。 */
    suspend fun cancelUndo()

    /** 撤销窗口超时：真正删库。 */
    suspend fun commitUndo()

    /** 异常空时重建默认时间表：8 节 / 45 分钟 / 10 分钟 / 08:00 起。 */
    suspend fun rebuildDefault(): Boolean
}

/** 删除结果。 */
data class DeleteResult(
    val undoableId: Long? = null,
    val message: String? = null,
)

/**
 * 15 第二部分：时间表编辑页的数据出口契约。
 */
interface TimetableEditData {

    suspend fun load(timetableId: Long, mode: String, routeName: String): TimetableEditState

    /** 保存：新建插入、编辑沿用传入 id 改写；节次整份重写；固定时长开关写设置键。 */
    suspend fun save(state: TimetableEditState, timetableId: Long): Boolean
}

// ─────────────────────────────────────────────────────────────────────────────
// FAKE-DATA：两个默认实现，契约就位后替换为 eng-a-core Repository 适配器。
// ─────────────────────────────────────────────────────────────────────────────

/**
 * **假数据**：仅用于 Compose 预览与离线断言。生产装配走 `DaoCourseSecRepo`。
 */
class FakeTimetableListRepo : TimetableListData {

    companion object {
        /** 假数据的机器可判标记（`grep IS_FAKE` 即可清点）。 */
        const val IS_FAKE = true
    }

    private val store get() = CourseSecFakeStore
    private var undoId: Long? = null

    override suspend fun load(timetableId: Long): TimetableListState {
        val rows = store.timetables.sortedWith(compareBy({ it.createdAt }, { it.id }))
        // 在用标记：先取路由 timetableId（>0 才采用），否则取当前课表所挂的时间表（15 §4.5）
        val usingId = if (timetableId > 0L) {
            timetableId
        } else {
            val schedule = store.currentSchedule()
            store.timetables.firstOrNull { it.id == schedule?.timetableId }?.id
                ?: store.timetables.minByOrNull { it.id }?.id
                ?: 0L
        }
        val ui = rows.map { row ->
            TimetableRowUi(
                id = row.id,
                name = row.name,
                periodRows = store.periods.count { it.timetableId == row.id },
                refCount = store.schedules.count { it.timetableId == row.id },
                isUsing = row.id == usingId,
            )
        }
        return TimetableListState(loading = false, loadFailed = false, rows = ui)
    }

    override suspend fun rename(id: Long, name: String): Boolean {
        val row = store.timetables.firstOrNull { it.id == id } ?: return false
        val idx = store.timetables.indexOf(row)
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        store.timetables[idx] = row.copy(name = trimmed.take(CourseSecDefaults.TIMETABLE_NAME_MAX))
        return store.timetables[idx].name == trimmed.take(CourseSecDefaults.TIMETABLE_NAME_MAX)
    }

    override suspend fun copyTimetable(id: Long): Boolean {
        val src = store.timetables.firstOrNull { it.id == id } ?: return false
        val existing = store.timetables.map { it.name }.toSet()
        val newName = TimetableText.copyName(src.name, existing)
        val newId = store.nextTimetableId++
        store.timetables += src.copy(
            id = newId,
            name = newName,
            isDefault = false, // 复制不复制默认标记
            createdAt = System.currentTimeMillis(),
        )
        // 克隆全部节次；节次为空时按该表节数补一套默认节次
        val periods = store.periods.filter { it.timetableId == id }.sortedBy { it.indexNum }
        if (periods.isEmpty()) {
            store.resetPeriods(
                timetableId = newId,
                count = src.periodCount,
                duration = src.periodDurationMin,
                breakMin = src.breakMin,
            )
        } else {
            periods.forEach { p ->
                store.periods += p.copy(id = 0L, timetableId = newId)
            }
        }
        return store.timetables.any { it.id == newId }
    }

    override suspend fun delete(id: Long, refCount: Int): DeleteResult {
        if (store.timetables.size <= 1) return DeleteResult(message = "至少保留一个时间表")

        if (refCount <= 0) {
            // 无引用：不写库，进 5 秒撤销窗口
            undoId = id
            return DeleteResult(undoableId = id)
        }

        // 有引用：同一事务内先改引用与默认标记，再删表（15 §9 第 3/4/5 条）
        val target = store.timetables.firstOrNull { it.id != id }?.let { candidate ->
            store.timetables.firstOrNull { it.isDefault && it.id != id } ?: store.timetables.minByOrNull { it.createdAt }
        }
        val wasDefault = store.timetables.firstOrNull { it.id == id }?.isDefault == true
        if (target != null) {
            store.schedules.forEachIndexed { index, schedule ->
                if (schedule.timetableId == id) {
                    store.schedules[index] = schedule.copy(timetableId = target.id)
                }
            }
            if (wasDefault) {
                val ti = store.timetables.indexOfFirst { it.id == target.id }
                if (ti >= 0) store.timetables[ti] = store.timetables[ti].copy(isDefault = true)
            }
        }
        removeTimetable(id)
        return DeleteResult(message = "已删除，相关课表已改用默认时间表")
    }

    override suspend fun cancelUndo() {
        // 库从未变过，撤销不需要任何恢复逻辑
        undoId = null
    }

    override suspend fun commitUndo() {
        val id = undoId ?: return
        undoId = null
        removeTimetable(id)
    }

    private fun removeTimetable(id: Long) {
        store.timetables.removeAll { it.id == id }
        store.periods.removeAll { it.timetableId == id }
        // 删表附带：清掉该表的设置项（键前缀 timetable.<id>.）
        val prefix = "timetable.$id."
        store.settings.keys.filter { it.startsWith(prefix) }.forEach { store.settings.remove(it) }
    }

    override suspend fun rebuildDefault(): Boolean {
        val id = store.nextTimetableId++
        store.timetables += TimetableRow(
            id = id,
            name = CourseSecDefaults.AUTO_TIMETABLE_NAME,
            isDefault = true,
            periodCount = CourseSecDefaults.DEFAULT_TIMETABLE_PERIODS,
            periodDurationMin = CourseSecDefaults.DEFAULT_TIMETABLE_DURATION,
            breakMin = CourseSecDefaults.DEFAULT_TIMETABLE_BREAK,
            createdAt = System.currentTimeMillis(),
        )
        store.resetPeriods(
            timetableId = id,
            count = CourseSecDefaults.DEFAULT_TIMETABLE_PERIODS,
            duration = CourseSecDefaults.DEFAULT_TIMETABLE_DURATION,
            breakMin = CourseSecDefaults.DEFAULT_TIMETABLE_BREAK,
        )
        return store.timetables.any { it.id == id }
    }
}

/**
 * **假数据**：仅用于 Compose 预览与离线断言。生产装配走 `DaoCourseSecRepo`。
 */
class FakeTimetableEditRepo : TimetableEditData {

    companion object {
        /** 假数据的机器可判标记（`grep IS_FAKE` 即可清点）。 */
        const val IS_FAKE = true
    }

    private val store get() = CourseSecFakeStore

    override suspend fun load(timetableId: Long, mode: String, routeName: String): TimetableEditState {
        val isEdit = mode.trim() == "edit" && timetableId > 0L
        val row = if (isEdit) store.timetables.firstOrNull { it.id == timetableId } else null

        // 编辑态读不到数据 → 降级为新建态，不报错（15 §1.1、§7）
        if (isEdit && row == null) {
            return newState(routeName)
        }
        if (row == null) return newState(routeName)

        val periods = store.periods.filter { it.timetableId == timetableId }.sortedBy { it.indexNum }
        val fixed = SettingsBounds.fixedDuration(store.settings["timetable.$timetableId.fixedDuration"])
        // 时长由第 1 节反推并夹到 30…90（15 §5 进入本页（编辑））
        val derivedDuration = periods.firstOrNull()?.let { first ->
            val start = PeriodMath.parseMinutes(first.startTime)
            val end = PeriodMath.parseMinutes(first.endTime)
            if (start != null && end != null && end > start) (end - start) else null
        } ?: row.periodDurationMin
        return TimetableEditState(
            loading = false,
            isEditMode = true,
            name = row.name,
            fixedDuration = fixed,
            durationMin = derivedDuration.coerceIn(CourseSecDefaults.DURATION_MIN, CourseSecDefaults.DURATION_MAX),
            rows = periods.map { PeriodRowUi(indexNum = it.indexNum, start = it.startTime, end = it.endTime) },
            dirty = false,
        )
    }

    private fun newState(routeName: String): TimetableEditState {
        // 新建态：名称取路由带来的名字；固定时长开；8 条默认节次从 08:00 起（15 §4.1）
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
        val isEdit = state.isEditMode && timetableId > 0L
        // 编辑态必须沿用传入 id，不能拿插入接口返回值当 id（15 §9 第 1 条）
        val id = if (isEdit) timetableId else store.nextTimetableId++

        if (isEdit) {
            val existing = store.timetables.firstOrNull { it.id == id } ?: return false
            val idx = store.timetables.indexOf(existing)
            // 只改写名称、periodCount、periodDurationMin，其余字段原样保留
            store.timetables[idx] = existing.copy(
                name = state.name.trim().take(CourseSecDefaults.TIMETABLE_NAME_MAX),
                periodCount = state.rows.size,
                periodDurationMin = state.durationMin,
            )
        } else {
            store.timetables += TimetableRow(
                id = id,
                name = state.name.trim().take(CourseSecDefaults.TIMETABLE_NAME_MAX),
                isDefault = false, // 新建保存时默认标记恒为否（15 §9 第 16 条）
                periodCount = state.rows.size,
                periodDurationMin = state.durationMin,
                breakMin = CourseSecDefaults.TIMETABLE_BREAK_FIXED,
                createdAt = System.currentTimeMillis(),
            )
        }

        // period 表先按当前顺序整体重写
        store.periods.removeAll { it.timetableId == id }
        state.rows.forEachIndexed { index, row ->
            store.periods += PeriodRow(
                id = 0L,
                timetableId = id,
                indexNum = index + 1,
                startTime = row.start,
                endTime = row.end,
            )
        }

        // 固定时长开关写进该表的设置键（INSERT OR REPLACE + 读回核对）
        store.putSetting("timetable.$id.fixedDuration", SettingsBounds.boolText(state.fixedDuration))
        return store.timetables.any { it.id == id } &&
            store.periods.count { it.timetableId == id } == state.rows.size
    }
}

@Composable
fun rememberTimetableListData(data: TimetableListData? = null): TimetableListData {
    val context = androidx.compose.ui.platform.LocalContext.current
    return data ?: remember(context) {
        com.workspace.timetable.ui.screens.course.data.CourseSecRepos.of(context).timetableList
    }
}

@Composable
fun rememberTimetableEditData(data: TimetableEditData? = null): TimetableEditData {
    val context = androidx.compose.ui.platform.LocalContext.current
    return data ?: remember(context) {
        com.workspace.timetable.ui.screens.course.data.CourseSecRepos.of(context).timetableEdit
    }
}
