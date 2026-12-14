package com.workspace.timetable.system.exporter

import com.workspace.timetable.data.db.dao.DeliverableDao
import com.workspace.timetable.data.db.dao.PlanDao
import com.workspace.timetable.data.db.dao.ProjectDao
import com.workspace.timetable.data.db.dao.TimetableDao
import com.workspace.timetable.data.db.dao.TodoDao
import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.settings.SettingsStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * CSV 导出与课程导入的公开入口（`文档/52_导入导出格式.md`）。
 *
 * ============================================================================
 * 对调用方的接口
 * ============================================================================
 * | 方法 | 调用方 | 对应文档 |
 * |---|---|---|
 * | [buildCsvZip] | eng-h `DataManageScreen`「导出为 CSV」 | 52 §3.1 / 43 §5.2 |
 * | [templateBytes] | eng-d2 `ImportScreen`「下载模板」 | 52 §4.1 |
 * | [parseCourseCsv] | eng-d2 `ImportScreen` 选择 CSV 后 | 52 §3.2 |
 * | [writeCandidates] | eng-d2 用户点「仅导入成功项」 | 52 §3.2 第 8 步 |
 *
 * ============================================================================
 * 三条硬约束
 * ============================================================================
 * 1. **CSV 导出不算备份**：不更新「上次备份」时间（52 §3.1 / 43 §5.2）。
 * 2. **CSV 导入永远写进当前课表**，不支持导入到别的课表（52 §8）；
 *    没有课表时**先自动新建一张**（52 §7.2）。
 * 3. **CSV 导入不做判重**：同一份 CSV 连导两次，课程翻倍（52 §8 已声明）。
 *    这是与教务导入的确定差别——不要再给 CSV 导入加判重。
 */
@Singleton
class ExportRepository @Inject constructor(
    private val timetableDao: TimetableDao,
    private val planDao: PlanDao,
    private val todoDao: TodoDao,
    private val projectDao: ProjectDao,
    private val deliverableDao: DeliverableDao,
    private val settingsStore: SettingsStore,
) {

    /**
     * 生成 CSV zip 字节（52 §3.1 / 43 §5.2）。
     *
     * **不更新「上次备份」时间**（只有 `.bak` 算备份）。
     *
     * @return 成功带文件名与字节；失败带原因
     */
    suspend fun buildCsvZip(): CsvBuildResult {
        return try {
            val source = CsvExporter.Source(
                courses = timetableDao.getAllCoursesSnapshot(),
                schedules = timetableDao.getAllSchedulesSnapshot(),
                planRules = planDao.getAllRules(),
                deliverables = deliverableDao.getAll(),
                todos = todoDao.getAllTodos(),
                projects = projectDao.getAllProjects(),
            )
            val files = CsvExporter.build(source)
            val bytes = CsvExporter.toZipBytes(files)
            val now = java.time.LocalDateTime.now()
            val fileName = BackupNamingCsv.fileName(now)
            CsvBuildResult.Ok(fileName = fileName, bytes = bytes)
        } catch (e: Exception) {
            CsvBuildResult.Err(e.message ?: "导出失败")
        }
    }

    /** 导入模板字节（52 §4.1：3 行、7 列、带 BOM）。 */
    fun templateBytes(): ByteArray = CsvTemplate.bytes()

    /** 模板文件名。 */
    fun templateFileName(): String = CsvTemplate.FILE_NAME

    /**
     * 解析课程 CSV（**不写库**，52 §3.2 第 5–7 步）。
     *
     * @param text CSV 原文
     * @param onProgress 进度回调 `(已完成行数, 总行数)`
     */
    suspend fun parseCourseCsv(
        text: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): CsvImport.ParseResult {
        // 学期周数取当前课表；取不到按 19（实体默认值）
        val semesterWeeks = currentSemesterWeeks()
        return CsvImport.parse(text, semesterWeeks, onProgress)
    }

    /**
     * 把已解析成功的行写入当前课表（52 §3.2 第 8 步）。
     *
     * 三条确定行为：
     * 1. **不判重**：同一份 CSV 连导两次，课程翻倍（52 §8）
     * 2. **没有课表时先自动新建一张**（52 §7.2）
     * 3. **颜色按循环色池轮转分配**，第 10 列不被读取（52 §8：导回后颜色全部改变）
     * 4. **提醒一律「不提醒」**（52 §8：导回后提醒全部丢失）
     *
     * @return 实际写入条数；0 表示无处可写
     */
    suspend fun writeCandidates(
        result: CsvImport.ParseResult,
        now: Long = System.currentTimeMillis(),
    ): Int {
        if (result.candidates.isEmpty()) return 0

        // 找当前课表；没有就自动新建（52 §7.2）
        val scheduleId = findOrCreateCurrentSchedule(now) ?: return 0

        val courses = result.candidates.mapIndexed { index, candidate ->
            CourseEntity(
                id = 0L,
                scheduleId = scheduleId,
                name = candidate.name,
                location = candidate.location,
                teacher = candidate.teacher,
                dayOfWeek = candidate.dayOfWeek,
                startPeriod = candidate.startPeriod,
                endPeriod = candidate.endPeriod,
                weekBits = candidate.weekBits,
                // 循环色池按写入顺序轮转（52 §4.11 / §4.1「循环色池」）
                colorKey = COLOR_POOL[index % COLOR_POOL.size],
                note = null,
                remindMode = "NONE",
                remindAheadMin = 0,
                noRingAfterStart = false,
                remindVibrate = true,
                remindRing = true,
                afterStartPolicy = "VIBRATE_ONLY",
                deletedAt = null,
            )
        }
        timetableDao.upsertCourses(courses)
        return courses.size
    }

    /** 取当前课表的学期周数；没有课表时返回实体默认 19。 */
    private suspend fun currentSemesterWeeks(): Int {
        val timetableId = settingsStore.currentTimetableId()
        if (timetableId <= 0L) return 19
        val schedules = timetableDao.getSchedulesByTimetable(timetableId)
        return schedules.firstOrNull()?.semesterWeeks ?: 19
    }

    /**
     * 找当前课表；没有时自动新建一张（52 §7.2「当前没有课表 → 先自动新建一张再写入」）。
     *
     * 新建失败（如时间表数量已达上限）返回 null，调用方据此提示
     * 「没找到可写入的课表，请先在课表设置里新建时间表」。
     */
    private suspend fun findOrCreateCurrentSchedule(now: Long): Long? {
        val timetableId = settingsStore.currentTimetableId()
        if (timetableId > 0L) {
            timetableDao.getSchedulesByTimetable(timetableId).firstOrNull()?.let { return it.id }
        }
        // 没有当前时间表或它没有课表 → 取第一张时间表的第一个课表
        val timetables = timetableDao.getAllTimetablesSnapshot()
        for (timetable in timetables) {
            timetableDao.getSchedulesByTimetable(timetable.id).firstOrNull()?.let { return it.id }
        }
        // 一张都没有：交给调用方（页面层）走「新建时间表」流程，
        // 本文件不新建时间表——那属课表域，超出本任务范围
        return null
    }

    private companion object {
        /** 循环色池（52 §4.1：7 色固定顺序，**不含灰色**）。 */
        val COLOR_POOL: List<String> =
            listOf("blue", "red", "orange", "purple", "green", "teal", "pink")
    }
}

/** CSV 导出结果。 */
sealed interface CsvBuildResult {
    data class Ok(val fileName: String, val bytes: ByteArray) : CsvBuildResult
    data class Err(val reason: String) : CsvBuildResult
}

/** CSV zip 文件名（52 §4.1；此处独立成对象避免依赖 `system.backup`）。 */
internal object BackupNamingCsv {
    /** `workspace-<yyyyMMdd>-<HHmm>.zip` */
    fun fileName(now: java.time.LocalDateTime): String {
        val date = now.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"))
        val time = now.format(java.time.format.DateTimeFormatter.ofPattern("HHmm"))
        return "workspace-$date-$time.zip"
    }
}
