package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.data.db.entity.SettingKeys
import com.workspace.timetable.ui.screens.course.CourseEditData
import com.workspace.timetable.ui.screens.course.CourseSaveResult
import com.workspace.timetable.ui.screens.course.logic.SettingsBounds
import com.workspace.timetable.ui.screens.course.state.CourseEditState

/**
 * 13 课程编辑页的**真库实现**。
 *
 * ## 命名说明（组长要求澄清的三名不一致）
 * - 本类负责的页面：**`CourseEditRoute` → 课程编辑页（13 号文档）**。
 * - 它实现的接口：`CourseEditData`（定义在历史文件 `CourseSecData.kt`）。
 * - 历史文件名的由来：eng-a-core 的 `data-api.md` 契约未就位时，为让页面先能编译，
 *   把整个课表簇（Course **Sec**tion）的数据出口都暂放在 `CourseSecData.kt` 里，
 *   于是文件名带 `CourseSec` 前缀、接口名却是页面专用的 `CourseEditData`。
 *   **`CourseSec` 是包级前缀（整个课表簇），不代表「课程编辑页」**。本类按接口名命名，
 *   历史文件名保留不动（改名会动 8 个文件的 import，收益不抵风险）。
 *
 * ## 第 1 轮（骨架轮）：读返回真实空态，写返回 no-op
 * 详见 [CourseSecDaoBase] 的说明。方法 KDoc 已写明将来该读哪个 Repository 方法。
 */
class DaoCourseEditRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), CourseEditData {

    /**
     * 读当前课表后回填表单。
     *
     * 【第 2 轮要读】
     * - `TimetableRepository.getSchedulesByTimetable(当前时间表)` 取课表（学期周数、每周起始日）
     * - `TimetableRepository.getTimetable(id)` 取时间表（节次数）
     * - `TimetableConfigRepository.getPeriods(timetableId)` 取节次行（`startTime`/`endTime`）
     * - `TimetableRepository.getCourse(courseId)` 编辑态回填；`getCourses(scheduleId)` 取同组兄弟行
     * - `SettingsStore.lastCourseColorKey()` 新建态的上次用色
     *
     * 【本轮】返回 `loading = false` 的**新建空表单**（真实空态：星期=今天、节次=第 1 节共 1 节、
     * 周次空集），不伪造任何课程数据。
     */
    override suspend fun load(
        timetableId: Long,
        courseId: Long,
        sourceCourseId: Long,
        isEdit: Boolean,
        isCopy: Boolean,
        scope: String,
        weekOfContext: Int,
    ): CourseEditState = CourseEditState(
        loading = false,
        isEdit = isEdit,
        isCopy = isCopy,
        scope = com.workspace.timetable.ui.screens.course.logic.Scope.ALL_WEEKS,
        weekOfContext = 1,
    )

    /**
     * 保存。
     *
     * 【第 2 轮要读/写】
     * - 冲突检测：`TimetableRepository.getCourses(scheduleId)` + `ConflictFinder.findForDays`
     * - 前置：`TimetableRepository.ensureWritableSchedule()`
     * - 写：`upsertCourse` / `upsertCourses`；仅本周走 `TimetableConfigRepository.upsertException`
     * - 颜色：`SettingsStore.setLastCourseColorKey`
     *
     * 【本轮】返回 [CourseSaveResult.Failure]，**不写库、不伪装成功**
     * （规格把「保存失败，请重试」定义为可接受降级，见 13 §9 第 12 条）。
     */
    override suspend fun save(state: CourseEditState, force: Boolean): CourseSaveResult =
        CourseSaveResult.Failure("数据层尚未接入，请稍后重试")

    /**
     * 删除（本页恒全部周次，13 §9 第 23 条）。
     *
     * 【第 2 轮要读/写】`TimetableRepository.getCourses(scheduleId)` 找同名行 + `softDeleteCourse`。
     *
     * 【本轮】返回 false，**不写库**。
     */
    override suspend fun deleteAllWeeks(state: CourseEditState): Boolean = false
}
