package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.ui.screens.course.DeleteResult
import com.workspace.timetable.ui.screens.course.TimetableListData
import com.workspace.timetable.ui.screens.course.state.TimetableListState

/**
 * 15 时间表列表页的**真库实现**（`TimetableListRoute` → 时间表列表）。
 *
 * ## 撤销窗口的实现约束（15 §9 第 7 条）
 * 点删除后**库先不动**，只把待删 id 记在内存里；5 秒内的「撤销」只需丢弃该 id；
 * 5 秒到期（`commitUndo`）才真正删表 + 改引用 + 清设置键。
 *
 * ## 第 1 轮（骨架轮）：读返回真实空态（`rows` 为空 → 页面走「没有找到时间表数据」空态），
 * 写返回 no-op。
 */
class DaoTimetableListRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), TimetableListData {

    /** 撤销窗口内待删的时间表 id；null = 无待删。 */
    private var pendingUndoId: Long? = null

    /**
     * 读全部时间表。
     *
     * 【第 2 轮要读】
     * - `TimetableRepository.getAllTimetablesSnapshot()`（按 `createdAt` 升序）
     * - 每行 `TimetableConfigRepository.getPeriods(id).size` → 节次行数
     * - 每行 `TimetableRepository.getSchedulesByTimetable(id).size` → 引用课表数
     * - 在用标记：`SettingsStore.currentTimetableId()`；路由 `timetableId > 0` 时以路由为准
     *
     * 【本轮】`rows` 为空、`loading = false`、`loadFailed = false` → 页面显示
     * 「没有找到时间表数据」空态 + 「重建默认时间表」按钮（15 §3.2）。这是真实空态。
     */
    override suspend fun load(timetableId: Long): TimetableListState =
        TimetableListState(loading = false)

    /** 【第 2 轮】`upsertTimetable(name=)`，名称 24 字上限。本轮 no-op。 */
    override suspend fun rename(id: Long, name: String): Boolean = false

    /**
     * 【第 2 轮】复制时间表：`upsertTimetable(id=0, isDefault=false)` + `replacePeriods` 复制节次。
     * 本轮 no-op。
     */
    override suspend fun copyTimetable(id: Long): Boolean = false

    /**
     * 删除。
     *
     * 【第 2 轮要读/写】`countTimetables() <= 1` 先拦（至少保留一个）；
     * `refCount <= 0` 进撤销窗口（库先不动）；`refCount > 0` 走
     * `deleteTimetableWithReassign(id, 默认表)`（同一事务改引用 + 提升默认 + 删表）+ 清设置键。
     *
     * 【本轮】返回「暂不可删除」的安全结果，**不写库、不伪造成功**。
     */
    override suspend fun delete(id: Long, refCount: Int): DeleteResult =
        DeleteResult(message = "数据层尚未接入，请稍后重试")

    /** 撤销：库从未变过，只丢待删 id。本轮可正常工作（纯内存）。 */
    override suspend fun cancelUndo() {
        pendingUndoId = null
    }

    /** 撤销窗口到期：真正删表。本轮 no-op（无待删 id 可提交）。 */
    override suspend fun commitUndo() {
        pendingUndoId = null
    }

    /**
     * 重建默认时间表。
     *
     * 【第 2 轮要写】`upsertTimetable(默认 8 节 / 45 分钟 / 5 分钟课间)` + `replacePeriods(8 行)`。
     *
     * 【本轮】no-op，返回 false（页面提示「重建失败，请重试」，不伪装成功）。
     */
    override suspend fun rebuildDefault(): Boolean = false
}
