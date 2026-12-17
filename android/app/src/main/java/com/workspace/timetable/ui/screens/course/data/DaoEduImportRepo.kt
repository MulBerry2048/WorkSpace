package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.RemindMode
import com.workspace.timetable.system.edu.EduCandidate
import com.workspace.timetable.system.edu.EduCandidateStatus
import com.workspace.timetable.system.edu.EduFailure
import com.workspace.timetable.system.edu.EduImportRepository
import com.workspace.timetable.system.edu.EduSemesterOption
import com.workspace.timetable.ui.screens.course.EduLoginOutcome
import com.workspace.timetable.ui.screens.course.EduPreviewOutcome
import com.workspace.timetable.ui.screens.course.logic.ImportColors
import com.workspace.timetable.ui.screens.course.state.ImportResult
import com.workspace.timetable.ui.screens.course.ImportOutcome

/**
 * 教务四步流程的**真库实现**（D70）。
 *
 * 把 [EduImportRepository]（纯编排 + 网络）接到真实的 Room 库上。
 *
 * ## 为什么需要一个 `EduCourseStore` 适配器
 *
 * 编排层只声明它需要的四个能力（读周数 / 读本地课 / 批量写 / 软删），
 * 这里把它们翻译成 `TimetableRepository` 的调用。
 * 好处是编排层可以脱离数据库单测（已有 21 个用例），
 * 而「Room 怎么调」这件事只在这一个 30 行的类里。
 *
 * ## 教务导入的写库与 CSV 导入**不复用**
 *
 * `DaoImportRepo.writeCandidates` 是给 CSV 用的，它做的是
 * 「七色轮转 + 500 门上限 + 整批一次 upsert」，与教务的差异在：
 * - 教务要先软删冲突课（CSV 没有冲突概念）
 * - 教务的周次已经裁过（CSV 在解析阶段裁）
 * - 教务的 `weekBits` 是 Long（内部统一），CSV 是 Int
 *
 * 强行合并会让两边都要加分支，反而更容易出错。所以各写一份，
 * 但**颜色轮转与上限校验的规则保持一致**。
 */
class DaoEduImportRepo(
    private val timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
) : com.workspace.timetable.ui.screens.course.EduImportData {

    /** 当前课表 id（登录时解析，后续一直用同一个）。 */
    private var scheduleId: Long = 0L

    private val engine = EduImportRepository(store = RoomCourseStore(timetableRepo))

    // ── 能力 1：该校是否需要验证码 ──────────────────────────────────

    override fun needCaptcha(schoolKey: String): Boolean = engine.needCaptcha(schoolKey)

    // ── 能力 2：取验证码 ────────────────────────────────────────────

    override suspend fun fetchCaptcha(schoolKey: String): ByteArray? =
        engine.fetchCaptcha(schoolKey)

    // ── 能力 3：登录 ────────────────────────────────────────────────

    override suspend fun login(
        schoolKey: String,
        account: String,
        password: String,
        captcha: String,
    ): EduLoginOutcome {
        // 登录同时解析目标课表：后续 preview/commit 都写到同一张课表。
        // 没有可写课表时先建一张（与 CSV 导入的做法一致）。
        val schedule = runCatching { timetableRepo.ensureWritableSchedule() }.getOrNull()
        if (schedule == null) {
            return EduLoginOutcome.Failed(EduFailure.ParseFailed)
        }
        scheduleId = schedule.id

        return when (
            val r = engine.login(
                schoolKey = schoolKey,
                account = account,
                password = password,
                captcha = captcha,
                nowMs = System.currentTimeMillis(),
            )
        ) {
            is EduImportRepository.LoginResult.Ok ->
                EduLoginOutcome.Ok(r.sessionId, r.semesters)
            is EduImportRepository.LoginResult.Failed ->
                EduLoginOutcome.Failed(r.failure, r.cooldownSec)
        }
    }

    // ── 能力 4：预览 ────────────────────────────────────────────────

    override suspend fun preview(sessionId: Int, semester: String): EduPreviewOutcome {
        val r = engine.preview(
            sessionId = sessionId,
            semester = semester,
            scheduleId = scheduleId,
            nowMs = System.currentTimeMillis(),
        )
        return when (r) {
            is EduImportRepository.PreviewResult.Failed -> EduPreviewOutcome.Failed(r.failure)
            is EduImportRepository.PreviewResult.Ok -> {
                val p = r.preview
                EduPreviewOutcome.Ready(
                    candidates = p.candidates,
                    importable = p.importable,
                    existing = p.existing,
                    conflicts = p.conflicts,
                    semesterWeeks = p.semesterWeeks,
                    semester = p.semester,
                )
            }
        }
    }

    // ── 能力 5：确认导入 ────────────────────────────────────────────

    override suspend fun commit(sessionId: Int, overwriteConflicts: Boolean): ImportOutcome {
        val r = engine.commit(
            sessionId = sessionId,
            scheduleId = scheduleId,
            overwriteConflicts = overwriteConflicts,
            nowMs = System.currentTimeMillis(),
        )
        return when (r) {
            is EduImportRepository.CommitResult.Failed ->
                ImportOutcome.Failed(r.failure.reason)
            is EduImportRepository.CommitResult.Ok -> {
                val skipped = r.total - r.written
                // 「有跳过」与「全成功」两套文案（`17 §2.6` 状态说明条）
                ImportOutcome.Done(
                    ImportResult(
                        successCount = r.written,
                        failures = emptyList(),
                        titleOverride = if (skipped > 0) {
                            "已导入 ${r.written} 门课程，$skipped 门已存在已跳过"
                        } else {
                            "已导入 ${r.written} 门课程"
                        },
                    ),
                )
            }
        }
    }

    // ── 能力 6：释放会话 ────────────────────────────────────────────

    override fun releaseSession(sessionId: Int) = engine.release(sessionId)

    // ── Room 适配器 ─────────────────────────────────────────────────

    /**
     * 把 [EduImportRepository.EduCourseStore] 的四个能力翻译成 `TimetableRepository` 调用。
     */
    private class RoomCourseStore(
        private val repo: com.workspace.timetable.domain.repository.TimetableRepository,
    ) : EduImportRepository.EduCourseStore {

        override suspend fun semesterWeeks(scheduleId: Long): Int =
            repo.getSchedule(scheduleId)?.semesterWeeks ?: 0

        override suspend fun localCourses(
            scheduleId: Long,
        ): List<EduImportRepository.LocalCourseRow> =
            repo.getCoursesIncludingDeleted(scheduleId).map {
                EduImportRepository.LocalCourseRow(
                    id = it.id,
                    name = it.name,
                    dayOfWeek = it.dayOfWeek,
                    startPeriod = it.startPeriod,
                    endPeriod = it.endPeriod,
                    weekBits = it.weekBits,
                    deleted = it.deletedAt != null,
                )
            }

        override suspend fun insertAll(scheduleId: Long, rows: List<EduImportRepository.NewCourseRow>) {
            val entities = rows.mapIndexed { index, r ->
                CourseEntity(
                    scheduleId = scheduleId,
                    name = r.name.take(CourseEntity.MAX_NAME_LENGTH),
                    location = r.location.takeIf { it.isNotBlank() }
                        ?.take(CourseEntity.MAX_LOCATION_LENGTH),
                    teacher = r.teacher.takeIf { it.isNotBlank() }
                        ?.take(CourseEntity.MAX_TEACHER_LENGTH),
                    dayOfWeek = r.dayOfWeek,
                    startPeriod = r.startPeriod,
                    endPeriod = r.endPeriod,
                    weekBits = r.weekBits,
                    // 七色轮转（不含灰），从起始下标开始（`52 §3.3` 第 9 步）
                    colorKey = ImportColors.at(index),
                    remindMode = RemindMode.NONE,
                )
            }
            repo.upsertCourses(entities)
        }

        override suspend fun softDelete(courseId: Long, deletedAt: Long) {
            repo.softDeleteCourse(courseId, deletedAt)
        }
    }
}
