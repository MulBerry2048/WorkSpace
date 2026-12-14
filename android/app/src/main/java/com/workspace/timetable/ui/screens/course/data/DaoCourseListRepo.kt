package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.ui.screens.course.CourseListData
import com.workspace.timetable.ui.screens.course.state.CourseListState

/**
 * 16 第一部分：课程清单页的**真库实现**（`CourseListRoute` → 课程列表）。
 *
 * ## 第 1 轮（骨架轮）
 * 读返回 `all = emptyList()` + `loading = false` → 页面显示「还没有课程」空态（16 §3）。
 * 写返回 no-op。
 */
class DaoCourseListRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), CourseListData {

    /** 撤销窗口内待恢复的课程 id；null = 无。 */
    private var pendingUndoId: Long? = null

    /**
     * 读课程清单。
     *
     * 【第 2 轮要读】
     * - `TimetableRepository.getCourses(scheduleId)`（已排除软删）→ 课程名/地点/教师/星期/节次/色
     * - `SettingsStore.currentTimetableId()` → 解析当前课表
     *
     * 【本轮】`all` 为空、`loading = false`、`loadFailed = false`。
     * 路由参数 `weekDay` **真实消费**：1~7 预置筛选、0 不筛（02 §7.2）。
     */
    override suspend fun load(weekDay: Int): CourseListState = CourseListState(
        loading = false,
        loadFailed = false,
        filterDay = if (weekDay in 1..7) weekDay else 0,
    )

    /**
     * 删除某课程的全部周次（软删，5 秒可撤销）。
     *
     * 【第 2 轮要写】`TimetableRepository.softDeleteCourse(id, 当前时刻)`。
     *
     * 【本轮】no-op，返回 false。
     */
    override suspend fun deleteAllWeeks(courseId: Long): Boolean = false

    /**
     * 撤销删除。
     *
     * 【第 2 轮要写】`TimetableRepository.restoreCourse(id)`（清空软删时刻，主键不变）。
     *
     * 【本轮】no-op，返回 false。
     */
    override suspend fun undoDelete(courseId: Long): Boolean = false
}
