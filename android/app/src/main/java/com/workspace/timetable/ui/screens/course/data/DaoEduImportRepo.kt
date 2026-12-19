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
                    localCourseCount = p.localCourseCount,
                )
            }
        }
    }

    // ── 能力 5：确认导入 ────────────────────────────────────────────

    override suspend fun commit(
        sessionId: Int,
        mode: com.workspace.timetable.system.edu.EduImportMode,
        createNewTimetable: Boolean,
        semesterWeeks: Int,
        overwriteConflicts: Boolean,
    ): ImportOutcome {
        // 新建课表：先建目标课表，再把候选写进去。
        // 建表失败就直接报错 —— 不能退化成「写回原课表」，
        // 那会把用户明确要求的「不要动原课表」变成「原课表被覆盖」。
        val targetScheduleId = if (createNewTimetable) {
            runCatching { engine.createNewSchedule(semesterWeeks) }.getOrNull()
                ?: return ImportOutcome.Failed("新建课表失败，请重试")
        } else {
            null
        }

        val r = engine.commit(
            sessionId = sessionId,
            scheduleId = scheduleId,
            mode = mode,
            nowMs = System.currentTimeMillis(),
            targetScheduleId = targetScheduleId,
            overwriteConflicts = overwriteConflicts,
        )
        return when (r) {
            is EduImportRepository.CommitResult.Failed ->
                ImportOutcome.Failed(r.failure.reason)
            is EduImportRepository.CommitResult.Ok -> {
                ImportOutcome.Done(
                    ImportResult(
                        successCount = r.written + r.updated,
                        failures = emptyList(),
                        titleOverride = importTitle(
                            written = r.written,
                            updated = r.updated,
                            skipped = r.skipped,
                            newTable = createNewTimetable,
                            overwriteAll = mode ==
                                com.workspace.timetable.system.edu.EduImportMode.OVERWRITE_ALL,
                        ),
                    ),
                )
            }
        }
    }

    /**
     * 导入结果文案。
     *
     * ## 为什么要把「更新」单独说出来
     *
     * 增量·替换模式下，一条「教室从 201 换成 305」的课**不会**计入新增，
     * 但它确实改动了课表。若只报「已导入 3 门」，用户会以为另外那些教室没更新，
     * 又去手动改一遍 —— 而它们其实已经改好了。
     *
     * ## 为什么覆盖整表要明说「已清空原课表」
     *
     * 2026-12-19 真机：覆盖整表把 39 门清成 17 门，界面只报「已导入 17 门课程」。
     * 那 22 门被删掉的课一个字都没提 —— 用户如果没留意，会以为课还在。
     * 破坏性操作必须自报家门。
     */
    private fun importTitle(
        written: Int,
        updated: Int,
        skipped: Int,
        newTable: Boolean,
        overwriteAll: Boolean,
    ): String {
        val prefix = when {
            newTable -> "已新建课表并导入"
            overwriteAll -> "已清空原课表并重新导入"
            else -> "已导入"
        }
        // 只有新增时保持旧文案（少一层括号噪音），有更新或跳过时才展开
        if (updated == 0 && skipped == 0) return "$prefix $written 门课程"

        val parts = buildList {
            if (written > 0) add("新增 $written 门")
            if (updated > 0) add("更新 $updated 门")
            if (skipped > 0) add("跳过 $skipped 门")
        }
        return "$prefix：${parts.joinToString("，")}"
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
                    // 地点/教师可能为 null（未填），统一成空串参与比较：
                    // 两边都是空串 = 没变，不会误判成「需要更新」
                    location = it.location.orEmpty(),
                    teacher = it.teacher.orEmpty(),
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

        override suspend fun updateLocationAndTeacher(
            courseId: Long,
            location: String,
            teacher: String,
        ) {
            // 只改这两列，其余原样写回：
            // `upsertCourse` 是整行写入，所以必须先把旧行读出来再 copy，
            // 否则颜色、周次、单周例外关联全会被默认值覆盖掉。
            val old = repo.getCourse(courseId) ?: return
            repo.upsertCourse(
                old.copy(
                    location = location.takeIf { it.isNotBlank() }
                        ?.take(CourseEntity.MAX_LOCATION_LENGTH),
                    teacher = teacher.takeIf { it.isNotBlank() }
                        ?.take(CourseEntity.MAX_TEACHER_LENGTH),
                ),
            )
        }

        override suspend fun clearCourses(scheduleId: Long) {
            // 覆盖整表用。走 Repository 的「清空该 schedule 全部课程」。
            repo.deleteCoursesBySchedule(scheduleId)
        }

        override suspend fun createNewSchedule(semesterWeeks: Int): Long =
            repo.createTimetableWithSchedule(semesterWeeks = semesterWeeks)
    }
}
