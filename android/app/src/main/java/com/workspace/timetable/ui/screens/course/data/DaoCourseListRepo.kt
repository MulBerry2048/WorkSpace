package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.ui.screens.course.CourseListData
import com.workspace.timetable.ui.screens.course.model.normalizeCourseColor
import com.workspace.timetable.ui.screens.course.state.CourseListState
import com.workspace.timetable.ui.screens.course.state.CourseRowUi

/**
 * 16 第一部分：课程清单页的**真库实现**（`CourseListRoute` → 课程列表）。
 *
 * ## D59：从骨架轮填实
 *
 * 此前三个方法全是骨架（见原注释「【第 2 轮要读】」「【本轮】no-op」），
 * 于是页面恒显示「这张课表还没有课程」——**库里 3 门课，页面一门都不显示**。
 * 这是实测发现并定位的：点周次卡片「已添课程」进去，截图 60985 B 的空态，
 * 而同库同数据的原工程同一页三天分组齐全、底部「共 3 门课程，分布在 3 天」。
 *
 * 语义**对齐 `FakeCourseListRepo`**（那一份是完整实现）：
 * - 读：`getCourses(scheduleId)`（已排除软删）→ 逐行映射成 [CourseRowUi]
 * - 读路径把 `colorKey` 归一化到七色之一 —— 保证色条永远不是灰（16 §6.1）
 * - `weekDay` **真实消费**：1~7 预置筛选，其余（含 0 / 负数 / 越界）不筛（02 §7.2）
 * - 删：**全部周次软删**（写 `deletedAt`），不是物理删（16 §9 第 4 条）
 * - 撤销：只清 `deletedAt`，行与 id 不变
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
     * 读不到课表（库里没有 schedule）时返回空列表 + `loadFailed = false`：
     * 这是「真的还没建课表」的正常空态，不是错误（16 §3 空态与错误态要分开）。
     */
    override suspend fun load(weekDay: Int): CourseListState {
        // 取当前可写课表。用 `ensureWritableSchedule` 而不是「先读再判空」：
        // 它保证返回一个真实存在的 schedule，页面不必自己处理 null 分支。
        val schedule = runCatching { timetableRepo.ensureWritableSchedule() }.getOrNull()
            ?: return CourseListState(
                loading = false,
                loadFailed = false,
                filterDay = if (weekDay in 1..7) weekDay else 0,
            )

        // `getCourses` 已排除软删（领域层契约 L87）
        val courses = try {
            timetableRepo.getCourses(schedule.id)
        } catch (t: Throwable) {
            // CancellationException 必须继续抛出，否则会吞掉协程取消
            if (t is kotlinx.coroutines.CancellationException) throw t
            // 真异常 → 错误态（页面要给重试路径），不能静默降级成空态，
            // 否则「读库炸了」和「真的没课」在界面上长得一模一样。
            return CourseListState(loading = false, loadFailed = true)
        }

        val rows = courses.map { row ->
            CourseRowUi(
                id = row.id,
                name = row.name,
                // 读路径上把非七色值归一到七色之一，保证色条永远不是灰（16 §6.1）
                colorKey = normalizeCourseColor(row.colorKey),
                location = row.location.orEmpty(),
                teacher = row.teacher.orEmpty(),
                dayOfWeek = row.dayOfWeek,
                startPeriod = row.startPeriod,
                endPeriod = row.endPeriod,
            )
        }

        return CourseListState(
            loading = false,
            loadFailed = false,
            all = rows,
            // weekDay 是真实消费的参数：1~7 预置筛选，其余（含 0、负数、越界）不筛
            filterDay = if (weekDay in 1..7) weekDay else 0,
        )
    }

    /**
     * 删除某课程的**全部周次**（软删，5 秒可撤销）。
     *
     * 只写 `deletedAt`，不物理删行：撤销要能原样恢复，且 `id` 不能变
     * （`course_exception` 等子表按 `courseId` 关联）。
     */
    override suspend fun deleteAllWeeks(courseId: Long): Boolean {
        val course = runCatching { timetableRepo.getCourse(courseId) }.getOrNull() ?: return false
        // 已经删过的不再写一次（保持幂等，也避免把更早的 deletedAt 覆盖成新时刻）
        if (course.deletedAt != null) return false
        return try {
            timetableRepo.softDeleteCourse(courseId, System.currentTimeMillis())
            pendingUndoId = courseId
            true
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            false
        }
    }

    /** 撤销删除：只清 `deletedAt`，行与 id 不变（16 §9 第 4 条）。 */
    override suspend fun undoDelete(courseId: Long): Boolean {
        val course = runCatching { timetableRepo.getCourse(courseId) }.getOrNull() ?: return false
        // 没被软删就没有可撤销的东西
        if (course.deletedAt == null) return false
        return try {
            timetableRepo.restoreCourse(courseId)
            if (pendingUndoId == courseId) pendingUndoId = null
            true
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            false
        }
    }
}
