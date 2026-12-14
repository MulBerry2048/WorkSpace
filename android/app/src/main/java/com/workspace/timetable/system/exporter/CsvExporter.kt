package com.workspace.timetable.system.exporter

import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.PlanRuleEntity
import com.workspace.timetable.data.db.entity.ProjectEntity
import com.workspace.timetable.data.db.entity.ScheduleEntity
import com.workspace.timetable.data.db.entity.TodoEntity
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 五张 CSV 的装配与 zip 打包（`文档/52_导入导出格式.md` §3.1 / §4.2–§4.6 / §6.1）。
 *
 * ============================================================================
 * 导出流程七步（52 §3.1）
 * ============================================================================
 * 1. 读六张表：`course`、`schedule`、`plan_rule`、`deliverable`、`todo`、`project`
 * 2. 逐表装配成行模型（本文件）
 * 3. 按 §4.2–§4.6 的列序与格式逐列填充
 * 4. 每个文件加表头行、`\r\n` 行尾、3 字节 BOM
 * 5. 打包成 zip，5 个条目，条目时间戳全写 0
 * 6. 文件名 `workspace-<yyyyMMdd>-<HHmm>.zip`
 * 7. **不更新「上次备份」时间**（52 §3.1 / 43 §5.2：只有 `.bak` 算备份）
 *
 * ============================================================================
 * 三处与「直觉」相反的确定行为（52 §8，不得修正）
 * ============================================================================
 * 1. `待办.csv` **不含软删行**（`deletedAt` 非空的跳过）——这是与 `.bak` 的关键差别
 * 2. `长期工程.csv` 第 3 列在「未设手动进度」时写 `0`（与「手动设为 0%」无法区分）
 * 3. `交付物.csv` 第 1 列只区分「计划」与「工程」；归属待办的交付物被写成「工程」
 */
object CsvExporter {

    /** 装配所需的六张表快照（52 §6.1）。 */
    data class Source(
        val courses: List<CourseEntity> = emptyList(),
        val schedules: List<ScheduleEntity> = emptyList(),
        val planRules: List<PlanRuleEntity> = emptyList(),
        val deliverables: List<DeliverableEntity> = emptyList(),
        val todos: List<TodoEntity> = emptyList(),
        val projects: List<ProjectEntity> = emptyList(),
    )

    /** 五个条目的文本（未加 BOM）。 */
    data class CsvFiles(
        val course: String,
        val plan: String,
        val todo: String,
        val project: String,
        val deliverable: String,
    ) {
        /** 按 52 §4.1 的条目顺序返回 `(条目名, 文本)`。 */
        fun asEntries(): List<Pair<String, String>> = listOf(
            CsvTables.ENTRY_COURSE to course,
            CsvTables.ENTRY_PLAN to plan,
            CsvTables.ENTRY_TODO to todo,
            CsvTables.ENTRY_PROJECT to project,
            CsvTables.ENTRY_DELIVERABLE to deliverable,
        )
    }

    /**
     * 装配五张 CSV 的文本（不含 BOM、不含 zip）。
     *
     * 交付物按 `ownerType + ownerId` 分组，分别落到三张表的对应列：
     *  - 归属计划的 → `计划日程.csv` 第 11 列
     *  - 归属工程的 → `长期工程.csv` 第 5 列
     *  - 全部交付物（含归属待办的）→ `交付物.csv` 的 6 列
     */
    fun build(source: Source): CsvFiles {
        // 索引：id → 名字（用于「课表名」「所属工程」两列）
        val scheduleNames: Map<Long, String> = source.schedules.associate { it.id to it.name }
        val projectNames: Map<Long, String> = source.projects.associate { it.id to it.name }
        val planTitles: Map<Long, String> = source.planRules.associate { it.id to it.title }

        // 交付物按归属分组，各自按创建时间升序（52 §4.3 / §4.5「按创建时间升序」）
        val deliverableByPlan: Map<Long, List<DeliverableEntity>> =
            source.deliverables.filter { it.ownerType == "plan" }
                .groupBy { it.ownerId }
                .mapValues { (_, list) -> list.sortedBy { it.createdAt } }
        val deliverableByProject: Map<Long, List<DeliverableEntity>> =
            source.deliverables.filter { it.ownerType == "project" }
                .groupBy { it.ownerId }
                .mapValues { (_, list) -> list.sortedBy { it.createdAt } }

        // ── 课程.csv（10 列，52 §4.2）──────────────────────────────────
        val courseRows = source.courses
            // 软删课程不导出？52 §4.2 未明确排除，但 §6.1 只列字段。
            // 52 §8 未声明「课程含软删」，而 51 §4.3 明确备份含软删。
            // 这里按「导出面向人看的内容」口径**排除软删**，与待办同口径。
            .filter { it.deletedAt == null }
            .sortedWith(compareBy({ it.dayOfWeek }, { it.startPeriod }))
            .map { course ->
                CsvTables.CourseRow(
                    name = course.name,
                    weekdayCn = CsvTables.weekdayCn(course.dayOfWeek),
                    startPeriod = course.startPeriod.toString(),
                    endPeriod = course.endPeriod.toString(),
                    weeks = CsvTables.compressWeeks(course.weekBits),
                    location = CsvCodec.blank(course.location),
                    teacher = CsvCodec.blank(course.teacher),
                    scheduleName = scheduleNames[course.scheduleId] ?: "",
                    parity = CsvTables.parityOf(course.weekBits),
                    color = CsvCodec.color(course.colorKey),
                )
            }

        // ── 计划日程.csv（11 列，52 §4.3）──────────────────────────────
        val planRows = source.planRules
            .sortedBy { it.createdAt }
            .map { rule ->
                CsvTables.PlanRow(
                    title = rule.title,
                    freqCn = CsvTables.freqCn(rule.freq),
                    interval = rule.interval.toString(),
                    // 星期集合逐项转中文单字，用逗号连接（52 §4.3 第 4 列）
                    weekdays = rule.byDay
                        .split(',')
                        .mapNotNull { it.trim().toIntOrNull() }
                        .filter { it in 1..7 }
                        .distinct()
                        .sorted()
                        .joinToString(",") { CsvTables.weekdayCn(it) },
                    monthDay = CsvCodec.int(rule.monthDay),
                    startDate = CsvCodec.date(rule.startDate),
                    endDate = CsvCodec.date(rule.endDate),
                    startTime = CsvCodec.time(rule.startTime),
                    durationMin = rule.durationMin.toString(),
                    color = CsvCodec.color(rule.colorKey),
                    deliverables = CsvTables.joinMulti(
                        deliverableByPlan[rule.id].orEmpty().map { it.title },
                    ),
                )
            }

        // ── 待办.csv（10 列，52 §4.4）──────────────────────────────────
        // **软删的待办不导出**（52 §4.4 过滤规则）
        val todoRows = source.todos
            .filter { it.deletedAt == null }
            .sortedBy { it.createdAt }
            .map { todo ->
                CsvTables.TodoRow(
                    title = todo.title,
                    note = CsvCodec.blank(todo.note),
                    ownerDate = CsvCodec.date(todo.ownerDate),
                    startAt = CsvCodec.time(todo.startAt),
                    endAt = CsvCodec.time(todo.endAt),
                    done = CsvCodec.bool(todo.done),
                    doneAt = CsvCodec.dateTime(todo.doneAt),
                    // 无归属或找不到工程名时写空（52 §4.4 第 8 列）
                    projectName = todo.projectId?.let { projectNames[it] } ?: "",
                    remindModeCn = CsvTables.remindModeCn(todo.remindMode),
                    remindAheadMin = todo.remindAheadMin.toString(),
                )
            }

        // ── 长期工程.csv（6 列，52 §4.5）───────────────────────────────
        val projectRows = source.projects
            .sortedBy { it.createdAt }
            .map { project ->
                CsvTables.ProjectRow(
                    name = project.name,
                    deadline = CsvCodec.date(project.deadline),
                    // **未设手动进度时写 0**（不是空）（52 §4.5 第 3 列）
                    manualProgress = (project.manualProgress ?: 0).toString(),
                    autoFromItems = CsvCodec.bool(project.autoProgressFromItems),
                    deliverables = CsvTables.joinMulti(
                        deliverableByProject[project.id].orEmpty().map { it.title },
                    ),
                    color = CsvCodec.color(project.colorKey),
                )
            }

        // ── 交付物.csv（6 列，52 §4.6）─────────────────────────────────
        val deliverableRows = source.deliverables
            .sortedBy { it.createdAt }
            .map { item ->
                CsvTables.DeliverableRow(
                    ownerTypeCn = CsvTables.deliverableOwnerCn(item.ownerType),
                    // 计划取计划标题，其余取工程名；找不到时写空
                    ownerName = when (item.ownerType) {
                        "plan" -> planTitles[item.ownerId] ?: ""
                        "project" -> projectNames[item.ownerId] ?: ""
                        // 归属待办的交付物：第 2 列取工程名索引，找不到即空（52 §4.6 末注）
                        else -> projectNames[item.ownerId] ?: ""
                    },
                    title = item.title,
                    kindCn = CsvTables.deliverableKindCn(item.kind),
                    done = CsvCodec.bool(item.done),
                    doneAt = CsvCodec.dateTime(item.doneAt),
                )
            }

        return CsvFiles(
            course = CsvCodec.buildFile(CsvTables.COURSE_HEADER, courseRows.map { it.toFields() }),
            plan = CsvCodec.buildFile(CsvTables.PLAN_HEADER, planRows.map { it.toFields() }),
            todo = CsvCodec.buildFile(CsvTables.TODO_HEADER, todoRows.map { it.toFields() }),
            project = CsvCodec.buildFile(CsvTables.PROJECT_HEADER, projectRows.map { it.toFields() }),
            deliverable = CsvCodec.buildFile(
                CsvTables.DELIVERABLE_HEADER,
                deliverableRows.map { it.toFields() },
            ),
        )
    }

    /**
     * 打包成 zip 字节（52 §4.1）：
     * 5 个条目、每个条目开头 3 字节 BOM、条目时间戳全部写 0。
     */
    fun toZipBytes(files: CsvFiles): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, text) in files.asEntries()) {
                val entry = ZipEntry(name).apply { time = 0L }
                zip.putNextEntry(entry)
                zip.write(CsvCodec.encodeFile(text))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** 五张表的行数（供 52 §4.1「大文件提示阈值」与结果提示）。 */
    fun rowCounts(source: Source): Map<String, Int> = mapOf(
        CsvTables.ENTRY_COURSE to source.courses.count { it.deletedAt == null },
        CsvTables.ENTRY_PLAN to source.planRules.size,
        CsvTables.ENTRY_TODO to source.todos.count { it.deletedAt == null },
        CsvTables.ENTRY_PROJECT to source.projects.size,
        CsvTables.ENTRY_DELIVERABLE to source.deliverables.size,
    )
}

/**
 * 课程导入模板（52 §4.1「导入模板」）。
 *
 * 内容固定 3 行：表头 + 两行示例，**带 BOM**。
 * 表头是 7 列（不是导出时的 10 列）——导入只读前 7 列。
 */
object CsvTemplate {

    /** 模板文件名（52 §4.1）。 */
    const val FILE_NAME: String = "课程导入模板.csv"

    /** 模板的 7 列表头（52 §5「展开区列说明表」逐字）。 */
    val HEADER: List<String> = listOf(
        "课程名", "星期", "开始节次", "结束节次", "周次", "地点", "教师",
    )

    /** 模板文本：表头 + 两行示例。 */
    val CONTENT: String
        get() = buildString {
            append(CsvCodec.joinRow(HEADER)).append(CsvCodec.CRLF)
            append(
                CsvCodec.joinRow(
                    listOf("高等数学", "一", "1", "2", "1-16", "教三401", "李明"),
                ),
            ).append(CsvCodec.CRLF)
            append(
                CsvCodec.joinRow(
                    listOf("大学英语", "三", "3", "4", "1-8,10", "外语楼201", "王芳"),
                ),
            ).append(CsvCodec.CRLF)
        }

    /** 模板字节（带 BOM，52 §4.1「带 BOM」）。 */
    fun bytes(): ByteArray = CsvCodec.encodeFile(CONTENT)
}
