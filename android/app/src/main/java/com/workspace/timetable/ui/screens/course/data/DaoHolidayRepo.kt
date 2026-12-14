package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.ui.screens.course.HolidayListData
import com.workspace.timetable.ui.screens.course.state.HolidayListState

/**
 * 16 第二部分：节假日列表页的**真库实现**（`HolidayListRoute` → 节假日）。
 *
 * 节假日是**时间表维度**的数据（`holiday.timetableId`），不是课程维度。
 *
 * ## 第 1 轮（骨架轮）
 * 读返回 `rows = emptyList()` + `loading = false` → 页面显示「还没有设置节假日」空态。
 * 写返回 no-op。
 *
 * 路由参数 `year` **声明保留但不消费**（00 §8）。
 */
class DaoHolidayRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), HolidayListData {

    /**
     * 读节假日（按年份分组由 State 层做）。
     *
     * 【第 2 轮要读】`TimetableConfigRepository.getAllHolidaysSnapshot()` 过滤当前 `timetableId`
     * （或新增按时间表查的方法），按 `date` 升序。
     *
     * 【本轮】`rows` 为空、`loading = false`、`loadFailed = false`。
     */
    override suspend fun load(): HolidayListState = HolidayListState(
        loading = false,
        loadFailed = false,
    )

    /**
     * 新增一条节假日。
     *
     * 【第 2 轮要读/写】
     * - `TimetableConfigRepository.countHolidays(timetableId) >= 30` → 返回「最多登记 30 天节假日」
     * - `getHolidayDates(timetableId)` 含该日期 → 返回「该日期已在节假日列表中」
     * - `addHoliday(HolidayEntity(...))`（唯一索引 + 写前查一次，双保险）
     *
     * 【本轮】返回「数据层尚未接入」，**不写库、不伪造成功**。
     * 返回值语义是「null = 成功，非空 = 失败原因」（接口定义）。
     */
    override suspend fun add(date: String, name: String): String? = "数据层尚未接入，请稍后重试"

    /**
     * 删除一条节假日（无撤销）。
     *
     * 【第 2 轮要写】`TimetableConfigRepository.deleteHoliday(id)`。
     *
     * 【本轮】no-op，返回 false。
     */
    override suspend fun delete(id: Long): Boolean = false
}
