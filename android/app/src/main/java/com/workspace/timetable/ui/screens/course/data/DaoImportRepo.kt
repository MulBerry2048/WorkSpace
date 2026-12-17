package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.RemindMode
import com.workspace.timetable.system.exporter.CsvImport
import com.workspace.timetable.ui.screens.course.EduPreviewOutcome
import com.workspace.timetable.ui.screens.course.ImportData
import com.workspace.timetable.ui.screens.course.ImportOutcome
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.ImportColors
import com.workspace.timetable.ui.screens.course.state.ImportFailure
import com.workspace.timetable.ui.screens.course.state.ImportPartial
import com.workspace.timetable.ui.screens.course.state.ImportResult

/**
 * 17 导入页的**真库实现**（`ImportRoute` → 导入课程）。
 *
 * ## D62：CSV 导入通道从骨架轮接通
 *
 * 此前五个方法一律返回 `Failed("…尚未接入…")`，即**页面能点、四种导入方式没有一种真能导入**。
 * 本轮先把「从 CSV 导入」接通（用户指定优先）；备份恢复与教务抓取仍返回明确的失败文案。
 *
 * ## 复用而非重写解析
 *
 * 本工程 `system/exporter/CsvImport.kt`（349 行）已有完整解析器：
 * - 跳表头（首行首格含「课程名」）、跳全空行、引号未闭合等解析器级 issue
 * - `WeekdayParser`（`一` / `1` / `周一` 等）、`WeekParser`（`1-16` / `1,3,5` / `1-8,10`）
 * - 逐列校验，**元素级** `RowError(row, column, reason)`（52 §6.3）
 * - 按学期周数裁 `weekBits`（52 §4.10）
 *
 * 所以这里**不重写解析**，只做「解析结果 → 库」这一段。
 *
 * ## 部分失败的语义（17 §4.1，最容易做错的一条）
 *
 * 「有成功行，且失败清单非空」→ 返回 [ImportOutcome.PartialReady]，**此时一行都不写库**。
 * 等用户点「仅导入成功项」才落库。
 *
 * 为什么不能边解析边写：用户看到「可导入 3 门、2 行失败」时，若库里已经躺了 3 门，
 * 他选择「放弃」就没有退路了。要么全写、要么全不写，决策权必须在用户手上。
 */
class DaoImportRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
    /**
     * 数据管理页数据面（D63）。备份恢复走它而不是在导入侧重写一套 `.bak` 读写：
     * `BackupRepository` / `RestorePlan` 里已经有容器校验、三种模式、失败快照回滚。
     */
    private val dataManage: com.workspace.timetable.ui.screens.profile.DataManageSource,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), ImportData {

    /**
     * 部分失败后暂存的待写候选（**内存态**，不落库）。
     *
     * `importPartial()` 消费它。用内存而不是暂存表：
     * 用户一旦离开页面这份候选就该失效（17 §1.1「每次进页都停在初始态」），
     * 落库反而要额外维护「过期清理」。
     */
    private var pendingCandidates: List<CsvImport.CourseCandidate> = emptyList()

    /**
     * 解析并导入 CSV。
     *
     * 流程：`CsvImport.parse` → 分流：
     * - 解析器级失败一个候选都没有 → [ImportOutcome.Done]（0 门，failure 清单照给）
     * - 有候选 + 有失败 → [ImportOutcome.PartialReady]（**不写库**）
     * - 有候选 + 无失败 → 直接写库 → [ImportOutcome.Done]
     */
    override suspend fun importCsv(content: String): ImportOutcome {
        pendingCandidates = emptyList()

        val schedule = runCatching { timetableRepo.ensureWritableSchedule() }.getOrNull()
            ?: return ImportOutcome.Failed("没找到可写入的课表")

        // 学期周数决定 weekBits 的裁剪边界（52 §4.10）。取不到就用默认 19。
        val semesterWeeks = runCatching {
            timetableRepo.getSchedule(schedule.id)?.semesterWeeks
        }.getOrNull() ?: CourseSecDefaults.AUTO_TIMETABLE_WEEKS

        val parsed = try {
            CsvImport.parse(text = content, semesterWeeks = semesterWeeks)
        } catch (t: Throwable) {
            // CancellationException 必须继续抛出，否则会吞掉协程取消
            if (t is kotlinx.coroutines.CancellationException) throw t
            return ImportOutcome.Failed("CSV 解析失败：${t.message ?: "格式无法识别"}")
        }

        // 元素级错误 → 页面失败清单（行号 + 原因）
        val failures = parsed.errors.map { ImportFailure(lineNo = it.row, reason = it.reason) }

        // 一个候选都没有：全部失败。仍然返回 Done —— 页面据此显示「已导入 0 门，N 行失败」，
        // 比 Failed（红条、留在原页）更贴合用户已选文件的语境（17 §4.3）。
        if (parsed.candidates.isEmpty()) {
            return ImportOutcome.Done(ImportResult(successCount = 0, failures = failures))
        }

        // 部分失败 → 待决策，**一行都不写库**（17 §4.1）
        if (failures.isNotEmpty()) {
            pendingCandidates = parsed.candidates
            return ImportOutcome.PartialReady(
                ImportPartial(importableCount = parsed.candidates.size, failures = failures),
            )
        }

        // 全部成功 → 写库
        return writeCandidates(schedule.id, parsed.candidates, failures)
    }

    /**
     * 部分失败后的「仅导入成功项」。
     *
     * 把解析阶段暂存的候选落库。没有待写候选时返回 Done(0) 而不是 Failed：
     * 用户可能连点两次，第二次什么也不该发生 —— 这不是错误。
     */
    override suspend fun importPartial(): ImportOutcome {
        val candidates = pendingCandidates
        if (candidates.isEmpty()) {
            return ImportOutcome.Done(ImportResult(successCount = 0, failures = emptyList()))
        }
        pendingCandidates = emptyList()

        val schedule = runCatching { timetableRepo.ensureWritableSchedule() }.getOrNull()
            ?: return ImportOutcome.Failed("没找到可写入的课表")

        return writeCandidates(schedule.id, candidates, emptyList())
    }

    /**
     * 备份恢复（D63：接通真通道）。
     *
     * 走 [com.workspace.timetable.ui.screens.profile.DataManageSource.restore]，
     * 它背后是 `BackupRepository` + `RestorePlan`：
     * 八步容器校验、按模式清/删/插、事务失败自动用恢复前快照回滚。
     *
     * ## 为什么不在导入侧重写一套 `.bak` 读写
     *
     * 备份格式（zip 容器 + 分段 JSON + 校验）与三种模式的删除/插入顺序
     * （`RestorePlan.DELETE_ORDER` / `INSERT_ORDER`）牵一发动全身，
     * 两处各写一份必然分叉。数据管理页已有一套，这里只做**结果翻译**。
     *
     * ## 失败文案不能糊成一句
     *
     * `RestoreOutcomeData` 里 `failureReason` / `rolledBack` 两个字段决定了用户
     * 该「重试」还是「换个文件」：数据本身有问题（校验不过）时重试无用，
     * 必须让他知道是文件的问题。所以这里保留原因原文，不统一改写成「恢复失败」。
     */
    override suspend fun restoreBackup(
        bytes: ByteArray,
        mode: com.workspace.timetable.ui.screens.profile.RestoreMode,
        backupBeforeRestore: Boolean,
    ): ImportOutcome {
        if (bytes.isEmpty()) {
            return ImportOutcome.Failed("备份文件是空的")
        }

        val outcome = try {
            dataManage.restore(
                bytes = bytes,
                mode = mode,
                backupBeforeRestore = backupBeforeRestore,
            )
        } catch (t: Throwable) {
            // CancellationException 必须继续抛出，否则会吞掉协程取消
            if (t is kotlinx.coroutines.CancellationException) throw t
            return ImportOutcome.Failed("恢复失败：${t.message ?: "请稍后重试"}")
        }

        if (outcome.ok) {
            // 成功：条数用「恢复后五组分项之和」（`RestoreCounts.total` 的注释即此口径）。
            //
            // D63：标题必须走 `titleOverride` —— 默认文案是「已导入 N 门**课程**」，
            // 而恢复包含课程/计划/待办/工程/交付物五类，把 12 条说成「12 门课程」是事实错误
            // （实测就出现过「已导入 12 门课程」而库里只有 3 门课）。
            val title = if (mode == com.workspace.timetable.ui.screens.profile.RestoreMode.MERGE) {
                "已合并 ${outcome.countsAfter.total} 条"
            } else {
                "已恢复 ${outcome.countsAfter.total} 条"
            }
            return ImportOutcome.Done(
                ImportResult(
                    successCount = outcome.countsAfter.total,
                    failures = emptyList(),
                    titleOverride = title,
                ),
            )
        }

        // 失败：原因原文透出；回滚成功/失败必须分开说 ——
        // 「已还原到恢复前状态」能让用户安心重试，「未能自动还原」则必须提示他去恢复快照。
        val reason = outcome.failureReason ?: "未知原因"
        val text = if (outcome.rolledBack) {
            "恢复失败：$reason（已还原到恢复前状态）"
        } else {
            "恢复失败：$reason（未能自动还原，请从快照或备份恢复）"
        }
        return ImportOutcome.Failed(text)
    }

    /**
     * 教务登录并预览。
     *
     * 需要网络 + 登录态 + 各校适配，属独立模块。
     * 明确返回失败而不是「0 门」：后者会让用户误以为「本学期没课」。
     */
    override suspend fun eduPreview(schoolKey: String, schoolName: String): EduPreviewOutcome =
        EduPreviewOutcome.Failed("教务模块暂未接入抓取通道")

    /** 教务确认导入。同 [eduPreview]，通道未接入。 */
    override suspend fun eduCommit(): ImportOutcome =
        ImportOutcome.Failed("教务模块暂未接入抓取通道")

    /**
     * 把候选批量写库。
     *
     * 三条约束：
     * 1. **七色轮转**：`ImportColors.at(index)` 按下标取色，保证导入后课块颜色不全都一样。
     * 2. **课程数上限**：库内已有 + 本次待写不得超过 500（`MAX_COURSE_COUNT_PER_SCHEDULE`）。
     *    超了要**整批拒绝**而不是写到一半 —— 否则用户看到「已导入 300 门」却不知道被截断了。
     * 3. **一次性 `upsertCourses`**：整批同一事务，避免写到一半崩了留下半份数据。
     */
    private suspend fun writeCandidates(
        scheduleId: Long,
        candidates: List<CsvImport.CourseCandidate>,
        failures: List<ImportFailure>,
    ): ImportOutcome {
        // 上限校验：已有数 + 本次数
        val existing = runCatching { timetableRepo.countCourses(scheduleId) }.getOrDefault(0)
        if (existing + candidates.size > CourseEntity.MAX_COURSE_COUNT_PER_SCHEDULE) {
            return ImportOutcome.Failed(
                "课程数将超过上限（已有 $existing 门，本次 ${candidates.size} 门，" +
                    "上限 ${CourseEntity.MAX_COURSE_COUNT_PER_SCHEDULE} 门）",
            )
        }

        val entities = candidates.mapIndexed { index, candidate ->
            CourseEntity(
                scheduleId = scheduleId,
                name = candidate.name.take(CourseEntity.MAX_NAME_LENGTH),
                location = candidate.location?.take(CourseEntity.MAX_LOCATION_LENGTH),
                teacher = candidate.teacher?.take(CourseEntity.MAX_TEACHER_LENGTH),
                dayOfWeek = candidate.dayOfWeek,
                startPeriod = candidate.startPeriod,
                endPeriod = candidate.endPeriod,
                weekBits = candidate.weekBits,
                // 七色轮转：按下标而不是按课名，同名课也该各占一色
                colorKey = ImportColors.at(index),
                // 落在数据库默认值上（不提醒），与「新建课程」页默认一致。
                //
                // 注：`CourseEntity` **没有 `createdAt` 字段**（只有 TimetableEntity /
                // HolidayEntity 有），所以这里不写创建时间 —— 课程不需要它。
                remindMode = RemindMode.NONE,
            )
        }

        return try {
            // 整批一次写入：同一事务，要么全成要么全不成
            timetableRepo.upsertCourses(entities)
            ImportOutcome.Done(ImportResult(successCount = entities.size, failures = failures))
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            ImportOutcome.Failed("写库失败：${t.message ?: "请稍后重试"}")
        }
    }
}
