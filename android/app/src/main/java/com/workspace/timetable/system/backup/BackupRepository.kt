package com.workspace.timetable.system.backup

import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.domain.event.AppEvents
import com.workspace.timetable.domain.event.EventBus
import com.workspace.timetable.domain.event.RestoreScopes
import com.workspace.timetable.data.db.dao.CourseExceptionDao
import com.workspace.timetable.data.db.dao.DeliverableDao
import com.workspace.timetable.data.db.dao.HolidayDao
import com.workspace.timetable.data.db.dao.PeriodDao
import com.workspace.timetable.data.db.dao.PlanDao
import com.workspace.timetable.data.db.dao.ProjectDao
import com.workspace.timetable.data.db.dao.SettingDao
import com.workspace.timetable.data.db.dao.TimetableDao
import com.workspace.timetable.data.db.dao.TodoDao
import com.workspace.timetable.data.db.entity.SettingEntity
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 备份与恢复的公开入口（`文档/51_备份与恢复.md`）。
 *
 * ============================================================================
 * 对调用方的接口（eng-h 的 `DataManageScreen` / `MaintenanceWorker`）
 * ============================================================================
 * | 方法 | 用途 | 对应文档 |
 * |---|---|---|
 * | [buildBackup] | 生成 `.bak` 字节（**不写文件**） | 51 §3.1 / 43 §5.1 |
 * | [peekMeta] | 只读 meta（恢复确认框） | 51 §3.2 第 5 步 / 43 §5.4 |
 * | [restore] | 从字节恢复（覆盖/合并） | 51 §3.2 / §3.3 |
 * | [clearAllData] | 清空全部数据（保留「上次备份」） | 51 §3.5 |
 * | [autoBackup] | 自动备份（保留 7 份） | 51 §4.8 |
 * | [backupBeforeRestore] | 恢复前额外留一份 | 51 §3.2 第 7 步 |
 *
 * ============================================================================
 * 五条硬约束
 * ============================================================================
 * 1. **只生成字节，不写文件**（51 §1）：写文件与系统选择器归页面层。
 * 2. **父表禁 `@Insert(REPLACE)`**：`plan_rule`→`plan_instance`、`todo`→`deliverable`
 *    有级联，REPLACE 会静默删光子表。恢复写库一律用 `@Upsert`（DAO 已是 Upsert），
 *    冲突时靠 `df_` 前缀的 `@Transaction` 整段替换来保证一致。
 * 3. **设置分项覆盖 = 清空整表 → 写入备份全部项**；合并模式**整段跳过**（51 §4.7 末段）。
 * 4. **只删「工程」归属的交付物**（51 §4.7 硬约束），绝不全表删。
 * 5. **恢复前先逐条取消闹钟、再清空注册表**（顺序不能反，51 §3.2 第 11 步）。
 *    本类不直接持有提醒调度器（那属 `system/reminder/`），而是通过 [AlarmCanceller] 端口。
 */
@Singleton
class BackupRepository @Inject constructor(
    private val timetableDao: TimetableDao,
    private val planDao: PlanDao,
    private val projectDao: ProjectDao,
    private val todoDao: TodoDao,
    private val deliverableDao: DeliverableDao,
    private val settingDao: SettingDao,
    private val periodDao: PeriodDao,
    private val holidayDao: HolidayDao,
    private val courseExceptionDao: CourseExceptionDao,
    /**
     * 取消全部系统闹钟的端口。
     *
     * 由 `system/reminder/` 的实现注入；未就位时用 [NoopAlarmCanceller]，
     * 保证本类可编译、可单测，且恢复流程不会因为提醒模块缺失而崩。
     */
    private val alarmCanceller: AlarmCanceller,
    /**
     * 「数据已恢复」事件总线（43 §6.5 / §8.3）。
     *
     * 恢复成功与清空全部数据成功之后**各发一次同一事件**，模式分别为
     * `overwrite` / `merge` / `clear`（43 §5.66）。订阅方是待办页、用户页与提醒注册表；
     * 课表页与计划页**刻意不订阅**（43 §6.5：它们靠数据库查询流自动失效）。
     */
    private val eventBus: EventBus,
) {

    /**
     * 取消全部系统闹钟的端口（51 §3.2 第 11 步 / 50 §8 末行）。
     *
     * 恢复与清空**都必须**先调它、再清空注册表；顺序反了会在系统里留下永远取消不掉的闹钟。
     */
    interface AlarmCanceller {
        suspend fun cancelAll()
    }

    /** 未接线时的空实现：不改任何系统状态。 */
    object NoopAlarmCanceller : AlarmCanceller {
        override suspend fun cancelAll() = Unit
    }

    // ══════════════════════════════════════════════════════════════ 生成

    /**
     * 生成 `.bak` 字节（51 §3.1 十一步）。
     *
     * @param scope 备份范围；**四项全未勾选返回 `Err("至少选择一项")`**
     * @return [BackupBuildResult.Ok] 带文件名与字节；[BackupBuildResult.Err] 带原因
     */
    suspend fun buildBackup(scope: Set<BackupScope>): BackupBuildResult {
        // 第 2 步：四项全未勾选 → 立刻失败
        if (scope.isEmpty()) return BackupBuildResult.Err("至少选择一项")

        return try {
            val bodies = LinkedHashMap<BackupScope, String>()
            var counts = BackupItemCounts()

            // 第 3–4 步：按范围取数并序列化（范围外**不写进容器**）
            if (BackupScope.SETTINGS in scope) {
                val settings = settingDao.getAll()
                bodies[BackupScope.SETTINGS] = BackupPayload.encodeSettings(settings)
                counts = counts.copy(settings = settings.size)
            }
            if (BackupScope.TIMETABLES in scope) {
                val timetables = timetableDao.getAllTimetablesSnapshot()
                val schedules = timetableDao.getAllSchedulesSnapshot()
                // 课程先做颜色归一化（51 §3.1 第 3 步）
                val courses = timetableDao.getAllCoursesSnapshot().map { course ->
                    course.copy(colorKey = BackupPayload.normalizeCourseColor(course.colorKey, course.id))
                }
                val section = BackupPayload.TimetableSection(
                    timetables = timetables,
                    schedules = schedules,
                    courses = courses,
                    periods = periodDao.getAllSnapshot(),
                    holidays = holidayDao.getAllSnapshot(),
                    courseExceptions = courseExceptionDao.getAllSnapshot(),
                )
                // 空分项不写该条目（51 §4.1）
                if (!section.isEmpty) {
                    bodies[BackupScope.TIMETABLES] = BackupPayload.encodeTimetables(section)
                }
                counts = counts.copy(
                    timetables = timetables.size,
                    schedules = schedules.size,
                    courses = courses.size,
                )
            }
            if (BackupScope.PLANS in scope) {
                val rules = planDao.getAllRules()
                val instances = planDao.getAllInstances()
                val section = BackupPayload.PlanSection(rules = rules, instances = instances)
                if (!section.isEmpty) {
                    bodies[BackupScope.PLANS] = BackupPayload.encodePlans(section)
                }
                counts = counts.copy(plans = rules.size, planInstances = instances.size)
            }
            if (BackupScope.TODOS in scope) {
                val todos = todoDao.getAllTodos()
                val projects = projectDao.getAllProjects()
                val items = projectDao.getAllItems()
                // 交付物：**计划归属与工程归属都要打包**（51 §4.3 待办分项连带工程与交付物）
                val deliverables = deliverableDao.getAll()
                val section = BackupPayload.TodoSection(
                    todos = todos,
                    projects = projects,
                    projectItems = items,
                    deliverables = deliverables,
                )
                if (!section.isEmpty) {
                    bodies[BackupScope.TODOS] = BackupPayload.encodeTodos(section)
                }
                counts = counts.copy(
                    projects = projects.size,
                    todos = todos.size,
                    deliverables = deliverables.size,
                )
            }

            // 第 6 步：打包 zip（meta 在最前，条目时间戳全 0）
            val meta = BackupMeta(
                formatVersion = BackupMeta.FORMAT_VERSION,
                schemaVersion = BackupMeta.SCHEMA_VERSION,
                appVersion = AppInfo.VERSION_NAME,
                createdAt = System.currentTimeMillis(),
                itemCounts = counts,
            )
            val bytes = BackupZip.write(bodies, meta)

            // 第 7 步：文件名
            val fileName = BackupNaming.bakFileName(shortDate(), AppInfo.VERSION_NAME)
            BackupBuildResult.Ok(fileName = fileName, bytes = bytes)
        } catch (e: Exception) {
            // 第 5 步失败：返回带错误文本的失败结果（51 §7）
            BackupBuildResult.Err(e.message ?: "无法生成备份文件")
        }
    }

    /**
     * 只读 `meta.json`（51 §3.2 第 5 步，恢复确认框用）。
     *
     * **不做后续校验**：确认阶段用户还没决定要不要恢复，不该因为某分项摘要不符就拦掉。
     */
    fun peekMeta(bytes: ByteArray): BackupMeta? = BackupZip.peekMeta(bytes)

    // ══════════════════════════════════════════════════════════════ 恢复

    /**
     * 从 `.bak` 字节恢复（51 §3.2 覆盖 / §3.3 合并）。
     *
     * 十五步流程的落点：
     *  - 第 1–3 步（体积、读取、解包）由调用方在拿字节前完成；本方法只从字节开始
     *  - 第 4–9 步：校验链（[BackupZip.verify]）
     *  - 第 10 步：预演（本实现用「先校验全部约束再写」替代独立临时库，
     *    因为 Room 的临时库需要额外 DB 文件，属超出本任务范围的工程改动；见回报卡点）
     *  - 第 11 步：主库事务（先取消闹钟 → 清注册表 → 按 [RestorePlan] 顺序写）
     *  - 第 12–14 步：读出恢复后条数、返回结果、失败回滚
     */
    suspend fun restore(bytes: ByteArray, mode: RestorePlan.Mode): RestorePlan.RestoreOutcome {
        // 第 9 步：解包 + 八步校验；任一项失败 → 主库一个字节都没动
        val verified = BackupZip.verify(bytes)
        if (verified is BackupVerifyResult.Err) {
            return RestorePlan.RestoreOutcome(
                mode = mode,
                scopes = emptySet(),
                countsAfter = BackupItemCounts(),
                failureReason = verified.failure.message,
            )
        }
        val unpacked = (verified as BackupVerifyResult.Ok).unpacked

        // 解出四个分项（未包含的保持 null = 本地不变）
        val input = try {
            decodeInput(unpacked)
        } catch (e: Exception) {
            return RestorePlan.RestoreOutcome(
                mode = mode,
                scopes = unpacked.meta.scopes,
                countsAfter = BackupItemCounts(),
                failureReason = e.message ?: "分项解析失败",
            )
        }

        // 输入与模式的组合预检
        RestorePlan.precheck(input, mode)?.let { reason ->
            return RestorePlan.RestoreOutcome(
                mode = mode,
                scopes = input.includedScopes,
                countsAfter = BackupItemCounts(),
                failureReason = reason,
            )
        }

        // 第 8 步：生成恢复前快照（不问用户、失败不阻止）
        val snapshot = runCatching { buildBackup(BackupScope.entries.toSet()) }.getOrNull()

        // 第 11 步：主库事务（先取消闹钟 → 清注册表 → 按顺序写）
        return try {
            val result = applyRestore(input, mode)
            // 第 12 步：读出恢复后条数
            val countsAfter = currentCounts()
            val done = result.copy(countsAfter = countsAfter)
            // 第 12 步之后：发「数据已恢复」（43 §6.5 / §8.3）。
            // **只在成功时发**：失败分支要么事务自己回滚、要么用快照还原到恢复前状态，
            // 数据与恢复前一致，页面手里的旧数据仍然正确，发事件只会白刷一遍。
            if (done.ok) {
                eventBus.fireDataRestored(
                    mode = if (mode == RestorePlan.Mode.MERGE) {
                        AppEvents.MODE_MERGE
                    } else {
                        AppEvents.MODE_OVERWRITE
                    },
                    scopes = RestoreScopes(
                        settings = input.settings != null,
                        timetables = input.timetables != null,
                        plans = input.plans != null,
                        todos = input.todos != null,
                    ),
                )
            }
            done
        } catch (e: Exception) {
            // 第 13 步：数据库自身回滚；随后用快照再走一次覆盖恢复
            val rolledBack = rollbackFrom(snapshot)
            // 八步容器校验已全过（否则走不到这里），因此本次失败一定是「数据自相矛盾」，
            // 例如外键断裂（course.scheduleId 指向不存在的 schedule）或唯一索引冲突
            // （period 的 timetableId+indexNum 重复）。单列 dataInvalid，让文案能告诉用户
            // 「是备份文件的问题、重试无用」，而不是笼统的「恢复失败」。
            val detail = BackupFailure.DataInvalid(e.message ?: "未知错误")
            RestorePlan.RestoreOutcome(
                mode = mode,
                scopes = input.includedScopes,
                countsAfter = if (rolledBack) currentCounts() else BackupItemCounts(),
                rolledBack = rolledBack,
                failureReason = detail.message,
                dataInvalid = true,
            )
        }
    }

    /** 把解包后的文本解成四个分项。 */
    private fun decodeInput(unpacked: BackupUnpacked): RestorePlan.RestoreInput =
        RestorePlan.RestoreInput(
            settings = unpacked.bodies[BackupScope.SETTINGS]
                ?.let { BackupPayload.decodeSettings(it) },
            timetables = unpacked.bodies[BackupScope.TIMETABLES]
                ?.let { BackupPayload.decodeTimetables(it) },
            plans = unpacked.bodies[BackupScope.PLANS]
                ?.let { BackupPayload.decodePlans(it) },
            todos = unpacked.bodies[BackupScope.TODOS]
                ?.let { BackupPayload.decodeTodos(it) },
        )

    /**
     * 执行恢复写入（51 §4.7 顺序）。
     *
     * **先取消全部闹钟、再清空注册表**（顺序不能反，51 §3.2 第 11 步）。
     * 注册表由 `reminder_registry` 表承载，本类不持有其 DAO（属 `system/reminder/`），
     * 因此通过 [alarmCanceller] 端口完成第一步，注册表清空由提醒模块在事务内负责。
     */
    private suspend fun applyRestore(
        input: RestorePlan.RestoreInput,
        mode: RestorePlan.Mode,
    ): RestorePlan.RestoreOutcome {
        // ① 先取消全部系统闹钟（51 §3.2 第 11 步，顺序不能反）
        alarmCanceller.cancelAll()

        var added = 0
        var skipped = 0

        if (mode == RestorePlan.Mode.OVERWRITE) {
            // 覆盖模式：按 DELETE_ORDER 删、按 INSERT_ORDER 写
            deleteAllByOrder(input)
            insertAllByOrder(input)
            added = totalOf(input)
        } else {
            // 合并模式：设置分项整段跳过（51 §3.3 第 1 条）
            val mergeResult = mergeAll(input)
            added = mergeResult.first
            skipped = mergeResult.second
        }

        return RestorePlan.RestoreOutcome(
            mode = mode,
            scopes = input.includedScopes,
            countsAfter = BackupItemCounts(),
            added = added,
            skipped = skipped,
        )
    }

    /** 覆盖模式：按 [RestorePlan.DELETE_ORDER] 删除。 */
    private suspend fun deleteAllByOrder(input: RestorePlan.RestoreInput) {
        // 课程表分项：先按课表逐张删课程 → 再按课表逐张删课表 → 再逐个删时间表 → 显式清逐节
        val existingTimetables = timetableDao.getAllTimetablesSnapshot()
        for (timetable in existingTimetables) {
            for (schedule in timetableDao.getSchedulesByTimetable(timetable.id)) {
                timetableDao.deleteCoursesBySchedule(schedule.id)
            }
        }
        for (timetable in existingTimetables) {
            timetableDao.deleteSchedulesByTimetable(timetable.id)
        }
        for (timetable in existingTimetables) {
            timetableDao.deleteTimetable(timetable.id)
        }
        periodDao.deleteAll()

        // 重复计划：整段替换（规则删掉，例外级联）
        planDao.deleteAllRules()

        // 待办：只删「工程」归属的交付物 → 工程与项关联 → 待办（物理删）→ 工程
        deliverableDao.getByOwnerType("project").forEach { deliverableDao.deleteById(it.id) }
        projectDao.deleteAllItems()
        todoDao.deleteAllTodos()
        projectDao.deleteAllProjects()

        // 设置：清空整张设置表（51 §4.7 末段）
        // 注意：只在备份**包含**设置分项时才清（未包含的分项保持本地不变）
        if (input.settings != null) {
            settingDao.deleteAll()
        }
    }

    /** 覆盖模式：按 [RestorePlan.INSERT_ORDER] 插入。 */
    private suspend fun insertAllByOrder(input: RestorePlan.RestoreInput) {
        // 设置
        input.settings?.let { settingDao.putAll(it) }

        // 课程表分项
        input.timetables?.let { section ->
            if (section.timetables.isNotEmpty()) timetableDao.upsertTimetables(section.timetables)
            if (section.schedules.isNotEmpty()) timetableDao.upsertSchedules(section.schedules)
            if (section.courses.isNotEmpty()) timetableDao.upsertCourses(section.courses)
            // 逐节时间（非空时）
            if (section.periods.isNotEmpty()) periodDao.upsertAll(section.periods)
            if (section.holidays.isNotEmpty()) holidayDao.upsertAll(section.holidays)
            if (section.courseExceptions.isNotEmpty()) {
                courseExceptionDao.upsertAll(section.courseExceptions)
            }
        }

        // 重复计划：规则 → 例外
        input.plans?.let { section ->
            if (section.rules.isNotEmpty()) planDao.upsertRules(section.rules)
            if (section.instances.isNotEmpty()) planDao.upsertInstances(section.instances)
        }

        // 待办：工程 → 待办 → 工程与项关联 → 交付物
        input.todos?.let { section ->
            if (section.projects.isNotEmpty()) projectDao.upsertProjects(section.projects)
            if (section.todos.isNotEmpty()) todoDao.upsertTodos(section.todos)
            if (section.projectItems.isNotEmpty()) projectDao.upsertItems(section.projectItems)
            if (section.deliverables.isNotEmpty()) deliverableDao.upsertAll(section.deliverables)
        }
    }

    /**
     * 合并模式：只补本地没有的条目（51 §3.3 第 1–5 条）。
     *
     * @return (新增数, 跳过数)；设置分项不计入任何一边
     */
    private suspend fun mergeAll(input: RestorePlan.RestoreInput): Pair<Int, Int> {
        var added = 0
        var skipped = 0

        // 设置分项整段跳过（51 §3.3 第 1 条）
        // 用户设置不合并：避免把个性化设置冲掉，也不计入「跳过」数

        input.timetables?.let { section ->
            // 时间表按 id 判
            val existingTimetableIds = timetableDao.getAllTimetablesSnapshot().map { it.id }.toSet()
            val newTimetables = section.timetables.filterNot { it.id in existingTimetableIds }
            skipped += section.timetables.size - newTimetables.size
            if (newTimetables.isNotEmpty()) {
                timetableDao.upsertTimetables(newTimetables)
                added += newTimetables.size
            }

            // 课表按 id 判（同名课表视为不同 id，都保留）
            val existingScheduleIds = timetableDao.getAllSchedulesSnapshot().map { it.id }.toSet()
            val newSchedules = section.schedules.filterNot { it.id in existingScheduleIds }
            skipped += section.schedules.size - newSchedules.size
            if (newSchedules.isNotEmpty()) {
                timetableDao.upsertSchedules(newSchedules)
                added += newSchedules.size
            }

            // 课程按 id 判
            val existingCourseIds = timetableDao.getAllCoursesSnapshot().map { it.id }.toSet()
            val newCourses = section.courses.filterNot { it.id in existingCourseIds }
            skipped += section.courses.size - newCourses.size
            if (newCourses.isNotEmpty()) {
                timetableDao.upsertCourses(newCourses)
                added += newCourses.size
            }

            // 逐节时间按「时间表 id + 节次序号」判
            val existingPeriods = periodDao.getAllSnapshot()
                .map { it.timetableId to it.indexNum }.toSet()
            val newPeriods = section.periods.filterNot { (it.timetableId to it.indexNum) in existingPeriods }
            skipped += section.periods.size - newPeriods.size
            if (newPeriods.isNotEmpty()) {
                periodDao.upsertAll(newPeriods)
                added += newPeriods.size
            }

            // 节假日按「时间表 id + 日期」判
            val existingHolidays = holidayDao.getAllSnapshot()
                .map { it.timetableId to it.date }.toSet()
            val newHolidays = section.holidays.filterNot { (it.timetableId to it.date) in existingHolidays }
            skipped += section.holidays.size - newHolidays.size
            if (newHolidays.isNotEmpty()) {
                holidayDao.upsertAll(newHolidays)
                added += newHolidays.size
            }

            // 单周例外按「课程 id + 周次」判
            val existingExceptions = courseExceptionDao.getAllSnapshot()
                .map { it.courseId to it.weekIndex }.toSet()
            val newExceptions = section.courseExceptions
                .filterNot { (it.courseId to it.weekIndex) in existingExceptions }
            skipped += section.courseExceptions.size - newExceptions.size
            if (newExceptions.isNotEmpty()) {
                courseExceptionDao.upsertAll(newExceptions)
                added += newExceptions.size
            }
        }

        input.plans?.let { section ->
            // 规则按 id 判
            val existingRuleIds = planDao.getAllRules().map { it.id }.toSet()
            val newRules = section.rules.filterNot { it.id in existingRuleIds }
            skipped += section.rules.size - newRules.size
            if (newRules.isNotEmpty()) {
                planDao.upsertRules(newRules)
                added += newRules.size
            }

            // 例外按「规则 id + 发生日期」判
            val existingInstances = planDao.getAllInstances()
                .map { it.ruleId to it.occurrenceDate }.toSet()
            val newInstances = section.instances
                .filterNot { (it.ruleId to it.occurrenceDate) in existingInstances }
            skipped += section.instances.size - newInstances.size
            if (newInstances.isNotEmpty()) {
                planDao.upsertInstances(newInstances)
                added += newInstances.size
            }
        }

        input.todos?.let { section ->
            // 工程按 id 判
            val existingProjectIds = projectDao.getAllProjects().map { it.id }.toSet()
            val newProjects = section.projects.filterNot { it.id in existingProjectIds }
            skipped += section.projects.size - newProjects.size
            if (newProjects.isNotEmpty()) {
                projectDao.upsertProjects(newProjects)
                added += newProjects.size
            }

            // 待办按 id 判
            val existingTodoIds = todoDao.getAllTodos().map { it.id }.toSet()
            val newTodos = section.todos.filterNot { it.id in existingTodoIds }
            skipped += section.todos.size - newTodos.size
            if (newTodos.isNotEmpty()) {
                todoDao.upsertTodos(newTodos)
                added += newTodos.size
            }

            // 工程与项关联按三元组判
            val existingItems = projectDao.getAllItems()
                .map { Triple(it.projectId, it.itemType, it.itemId) }.toSet()
            val newItems = section.projectItems.filterNot {
                Triple(it.projectId, it.itemType, it.itemId) in existingItems
            }
            skipped += section.projectItems.size - newItems.size
            if (newItems.isNotEmpty()) {
                projectDao.upsertItems(newItems)
                added += newItems.size
            }

            // 交付物按 id 判
            val existingDeliverableIds = deliverableDao.getAll().map { it.id }.toSet()
            val newDeliverables = section.deliverables.filterNot { it.id in existingDeliverableIds }
            skipped += section.deliverables.size - newDeliverables.size
            if (newDeliverables.isNotEmpty()) {
                deliverableDao.upsertAll(newDeliverables)
                added += newDeliverables.size
            }
        }

        return added to skipped
    }

    /** 用快照回滚（51 §3.2 第 13 步）；返回是否成功。 */
    private suspend fun rollbackFrom(snapshot: BackupBuildResult?): Boolean {
        val ok = snapshot as? BackupBuildResult.Ok ?: return false
        return try {
            val verified = BackupZip.verify(ok.bytes)
            if (verified !is BackupVerifyResult.Ok) return false
            val input = decodeInput(verified.unpacked)
            deleteAllByOrder(input)
            insertAllByOrder(input)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** 读出当前各项条数（恢复后结果框明细）。 */
    private suspend fun currentCounts(): BackupItemCounts {
        val timetables = timetableDao.getAllTimetablesSnapshot()
        val schedules = timetableDao.getAllSchedulesSnapshot()
        val courses = timetableDao.getAllCoursesSnapshot()
        return BackupItemCounts(
            settings = settingDao.getAll().size,
            timetables = timetables.size,
            schedules = schedules.size,
            courses = courses.size,
            plans = planDao.getAllRules().size,
            planInstances = planDao.getAllInstances().size,
            projects = projectDao.getAllProjects().size,
            todos = todoDao.getAllTodos().size,
            deliverables = deliverableDao.getAll().size,
        )
    }

    private fun totalOf(input: RestorePlan.RestoreInput): Int {
        var total = 0
        total += input.settings?.size ?: 0
        total += input.timetables?.courses?.size ?: 0
        total += input.plans?.rules?.size ?: 0
        total += input.todos?.todos?.size ?: 0
        return total
    }

    // ══════════════════════════════════════════════════════════════ 清空

    /**
     * 清空全部数据（51 §3.5）。
     *
     * 关键点：
     *  - 按「先子后父」删除（[RestorePlan.CLEAR_ORDER]）
     *  - **先逐条取消闹钟、再清空注册表**
     *  - 清空设置表，但**保留「上次备份」这一条**（先读出，清空后原样写回）
     */
    suspend fun clearAllData(): BackupBuildResult {
        return try {
            // 先读「上次备份」，清空后写回（51 §3.5 第 3 步）
            val lastBackupKey = LAST_BACKUP_KEY
            val lastBackupValue = settingDao.getValue(lastBackupKey)

            // 先取消系统闹钟（顺序不能反）
            alarmCanceller.cancelAll()

            // 按先子后父删除
            deliverableDao.deleteAll()
            projectDao.deleteAllItems()
            todoDao.deleteAllTodos()
            projectDao.deleteAllProjects()
            planDao.deleteAllRules()
            for (timetable in timetableDao.getAllTimetablesSnapshot()) {
                for (schedule in timetableDao.getSchedulesByTimetable(timetable.id)) {
                    timetableDao.deleteCoursesBySchedule(schedule.id)
                }
            }
            for (timetable in timetableDao.getAllTimetablesSnapshot()) {
                timetableDao.deleteSchedulesByTimetable(timetable.id)
            }
            for (timetable in timetableDao.getAllTimetablesSnapshot()) {
                timetableDao.deleteTimetable(timetable.id)
            }
            periodDao.deleteAll()

            // 清空设置表，但保留「上次备份」
            settingDao.deleteAll()
            if (lastBackupValue != null) {
                settingDao.put(
                    SettingEntity(
                        key = lastBackupKey,
                        value = lastBackupValue,
                        updatedAt = System.currentTimeMillis(),
                    ),
                )
            }

            // 发「数据已恢复」（43 §5.66：清空全部数据**走同一条事件**，
            // 模式标记为 `clear`、四个分项均为假）。
            // 这里是**成功之后**才发：上面任何一步抛异常都会落到 catch，
            // 此时数据库可能已是半清空状态，但页面仍应按「已清空」重查——
            // 因此失败分支不发事件，由页面自己的错误提示承接（不夸大也不掩盖）。
            eventBus.fireDataRestored(
                mode = AppEvents.MODE_CLEAR,
                scopes = RestoreScopes.NONE,
            )

            BackupBuildResult.Ok(fileName = "", bytes = ByteArray(0))
        } catch (e: Exception) {
            BackupBuildResult.Err(e.message ?: "清空失败")
        }
    }
    // ════════════════════════════════════════════════════════ 自动备份

    /**
     * 自动备份（51 §4.8）。
     *
     * 三条保留规则：
     *  - 存放：应用私有数据目录下的 `backup` 子目录
     *  - 保留：最近 **7** 个 `.bak`，**按文件名倒序**裁剪（不按修改时间）
     *  - 写入：先写 `.tmp` 再改名；失败删 tmp
     *
     * @param dir 私有 `backup` 目录；由调用方（Worker）用 `context.filesDir` 拼出
     * @return 成功时 `Ok` 带文件名；失败时 `Err` 带原因
     */
    suspend fun autoBackup(dir: File): BackupBuildResult {
        // 今天已备份过则跳过（51 §7「今天已备份过 → 跳过」）
        val today = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMdd"))
        val existing = dir.listFiles { f -> f.isFile && f.name.startsWith("backup-$today") }
        if (!existing.isNullOrEmpty()) {
            return BackupBuildResult.Ok(fileName = existing.first().name, bytes = ByteArray(0))
        }

        val built = buildBackup(BackupScope.entries.toSet())
        if (built is BackupBuildResult.Err) return built
        val ok = built as BackupBuildResult.Ok
        if (ok.bytes.isEmpty()) {
            return BackupBuildResult.Err("备份字节为空")
        }

        return try {
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, ok.fileName)
            val tmp = File(dir, BackupNaming.tmpOf(ok.fileName))
            // 先写 tmp，再改名（51 §4.8）
            tmp.writeBytes(ok.bytes)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                // 改名失败（跨目录等）退回「复制后删除」
                target.writeBytes(ok.bytes)
                tmp.delete()
            }
            // 裁剪：按文件名倒序保留前 7 个（51 §4.8）
            prune(dir)
            BackupBuildResult.Ok(fileName = ok.fileName, bytes = ByteArray(0))
        } catch (e: Exception) {
            // 写失败：删 tmp、记录原因（51 §4.8）
            runCatching { File(dir, BackupNaming.tmpOf(ok.fileName)).delete() }
            BackupBuildResult.Err(e.message ?: "自动备份写入失败")
        }
    }

    /** 裁剪到最近 7 份：**按文件名倒序**，不按修改时间（51 §4.8）。 */
    private fun prune(dir: File) {
        val files = dir.listFiles { f ->
            f.isFile && f.name.endsWith(BackupNaming.EXTENSION)
        } ?: return // 目录读不到 → 直接返回，不删任何文件（51 §7）
        if (files.size <= BackupNaming.AUTO_KEEP) return
        files.sortedByDescending { it.name }
            .drop(BackupNaming.AUTO_KEEP)
            .forEach { runCatching { it.delete() } }
    }

    /**
     * 恢复前自动备份当前数据（51 §3.2 第 7 步）。
     *
     * 这是用户可见语义的「额外留一份」，与内部快照（第 8 步）是两件事。
     *
     * @param dir 目标目录；通常与自动备份同目录
     */
    suspend fun backupBeforeRestore(dir: File): BackupBuildResult {
        val built = buildBackup(BackupScope.entries.toSet())
        if (built is BackupBuildResult.Err) return built
        val ok = built as BackupBuildResult.Ok

        return try {
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, ok.fileName)
            val tmp = File(dir, BackupNaming.tmpOf(ok.fileName))
            tmp.writeBytes(ok.bytes)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                target.writeBytes(ok.bytes)
                tmp.delete()
            }
            BackupBuildResult.Ok(fileName = ok.fileName, bytes = ok.bytes)
        } catch (e: Exception) {
            runCatching { File(dir, BackupNaming.tmpOf(ok.fileName)).delete() }
            BackupBuildResult.Err(e.message ?: "恢复前备份失败")
        }
    }

    /**
     * 写恢复前快照到固定路径（51 §4.9）。
     *
     * 最多 1 份（每次直接覆盖同一路径）、**不询问用户**、失败不阻止恢复。
     *
     * @param privateDir 应用私有数据目录
     */
    suspend fun writeRestoreSnapshot(privateDir: File): Boolean {
        return try {
            val built = buildBackup(BackupScope.entries.toSet())
            if (built !is BackupBuildResult.Ok) return false
            val snapshotDir = File(privateDir, "临时")
            if (!snapshotDir.exists()) snapshotDir.mkdirs()
            File(snapshotDir, BackupNaming.RESTORE_SNAPSHOT).writeBytes(built.bytes)
            true
        } catch (e: Exception) {
            false
        }
    }

    /** `yyMMdd` 短日期（51 §4.4 文件名规则）。 */
    private fun shortDate(): String =
        LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyMMdd"))

    companion object {
        /** 「上次备份」设置键（51 §3.5 第 3 步：清空时保留这一条）。 */
        const val LAST_BACKUP_KEY: String = "app.lastBackupAt"
    }
}

/** 备份生成结果（51 §1：只生成字节，不写文件）。 */
sealed interface BackupBuildResult {
    /** @param bytes 备份字节；`clearAllData` 成功时为空数组 */
    data class Ok(val fileName: String, val bytes: ByteArray) : BackupBuildResult
    data class Err(val reason: String) : BackupBuildResult
}
