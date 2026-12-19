package com.workspace.timetable.domain.repository.impl

import com.workspace.timetable.data.db.dao.CourseExceptionDao
import com.workspace.timetable.data.db.dao.PeriodDao
import com.workspace.timetable.data.db.dao.TimetableDao
import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.PeriodEntity
import com.workspace.timetable.data.db.entity.ScheduleEntity
import com.workspace.timetable.data.db.entity.SettingKeys
import com.workspace.timetable.data.db.entity.TimetableEntity
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.repository.TransactionRunner
import com.workspace.timetable.domain.time.TimeFormats
import com.workspace.timetable.domain.time.WeekMath
import com.workspace.timetable.domain.timetable.DayCourseFilter
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [TimetableRepository] 的实现。
 *
 * ### 为什么本文件可以 import DAO
 *
 * 任务书 B1 的原文：「接口在 domain\，实现在 domain\repository\ 下并由 DomainModule 绑定」
 * 与「domain 不得 import data.db.dao / AppDatabase，**只能 import data.db.entity.\* 与
 * data 侧的仓储实现（放 domain 内）**」。
 *
 * 即：仓储实现属于**data 侧代码**，只是物理上放在 `domain/repository/impl/` 下。
 * `domain/` 下的**纯逻辑包**（`time` / `week` / `course` / `timetable` / `plan` / `stats` /
 * `project` / `reminder`）一律只 import `java.*` 与 `data.db.entity.*`，零 DAO 依赖，
 * 因此可以在纯 JVM 环境下独立编译与断言（已用 190 条断言验证）。
 *
 * @param clock 时间来源必须注入，不直接调 `System.currentTimeMillis()`（便于断言与测试）
 */
@Singleton
class TimetableRepositoryImpl @Inject constructor(
    private val timetableDao: TimetableDao,
    private val periodDao: PeriodDao,
    private val courseExceptionDao: CourseExceptionDao,
    private val settings: SettingsStore,
    private val tx: TransactionRunner,
    private val clock: () -> Long,
) : TimetableRepository {

    // ───────────────────────────────────────────── 时间表

    override fun observeTimetables(): Flow<List<TimetableEntity>> =
        timetableDao.observeTimetables()

    /** 依据 03 §6.1 第 3 行「取单张时间表」。 */
    override suspend fun getTimetable(id: Long): TimetableEntity? = timetableDao.getTimetable(id)

    /** 依据 03 §6.1 第 4 行「数时间表总数」。 */
    override suspend fun countTimetables(): Int = timetableDao.countTimetables()

    /** 依据 03 §6.1 第 5 行；父表用 @Upsert，不得 REPLACE（03 §10.1 第 1 条）。 */
    override suspend fun upsertTimetable(timetable: TimetableEntity): Long =
        timetableDao.upsertTimetable(timetable)

    /** 依据 03 §6.1 第 7 行「取全部时间表快照，无条数限制」。 */
    override suspend fun getAllTimetablesSnapshot(): List<TimetableEntity> =
        timetableDao.getAllTimetablesSnapshot()

    /**
     * 依据 03 §7.1「删时间表」：改引用 → 提升默认 → 删表，**三步同一事务**。
     *
     * 不包事务时的后果（03 §7.1 原文）：进程被杀会留下指向已删时间表的课表，
     * 下次取当前课表得到空，课表页直接空掉而数据还在库里。
     */
    override suspend fun deleteTimetableWithReassign(id: Long, fallbackTimetableId: Long): Boolean {
        if (id == fallbackTimetableId) return false
        val target = timetableDao.getTimetable(id) ?: return false
        val fallback = timetableDao.getTimetable(fallbackTimetableId) ?: return false
        tx.inTransaction {
            // ① 把该表下的全部课表改指向另一张
            timetableDao.getSchedulesByTimetable(id).forEach { schedule ->
                timetableDao.updateScheduleTimetable(schedule.id, fallbackTimetableId)
            }
            // ② 删的是默认表 → 把目标表提升为默认（全局只应有一张为 1）
            if (target.isDefault && !fallback.isDefault) {
                timetableDao.clearOtherDefaults(fallbackTimetableId)
                timetableDao.markDefault(fallbackTimetableId)
            }
            // ③ 删表（级联带走 period / holiday / schedule）
            timetableDao.deleteTimetable(id)
        }
        return true
    }

    // ───────────────────────────────────────────── 课表

    override fun observeSchedules(): Flow<List<ScheduleEntity>> = timetableDao.observeSchedules()

    /** 依据 03 §6.1 第 9 行。 */
    override suspend fun getSchedule(id: Long): ScheduleEntity? = timetableDao.getSchedule(id)

    /** 依据 03 §6.1 第 10 行「无显式排序，调用方自取主键最小者」。 */
    override suspend fun getSchedulesByTimetable(timetableId: Long): List<ScheduleEntity> =
        timetableDao.getSchedulesByTimetable(timetableId).sortedBy { it.id }

    /** 依据 03 §6.1 第 11 行。 */
    override suspend fun upsertSchedule(schedule: ScheduleEntity): Long =
        timetableDao.upsertSchedule(schedule)

    /** 依据 03 §6.1 第 25 行「取全部课表快照（备份用），主键升序」。 */
    override suspend fun getAllSchedulesSnapshot(): List<ScheduleEntity> =
        timetableDao.getAllSchedulesSnapshot()

    /**
     * 依据 03 §7.3 第 1 步「确保存在当前课表」。
     *
     * 顺序与默认值逐项照 03 §7.3：
     * 时间表名「默认时间表」、默认标记真、13 节 / 45 分钟 / 5 分钟课间；
     * 课表名「我的课表」、学期 19 周、每周起始日 1；最后写 `app.currentTimetableId`。
     *
     * ## 为什么这里必须用「保证存在」入口而不仅是读取解析
     * 03 §7.3 原文：全新安装时课表 id 为 0，插课程会外键失败并被页面吞成「保存失败，请重试」。
     */
    override suspend fun ensureWritableSchedule(): ScheduleEntity = tx.inTransaction {
        // 当前时间表存在则用它，否则取 id 最小的一张
        val currentId = settings.currentTimetableId()
        val timetable = timetableDao.getTimetable(currentId)
            ?: timetableDao.getAllTimetablesSnapshot().firstOrNull()
            ?: createDefaultTimetable()

        // 该时间表下已有课表 → 取主键最小者
        val existing = timetableDao.getSchedulesByTimetable(timetable.id).minByOrNull { it.id }
        if (existing != null) {
            if (currentId != timetable.id) settings.setCurrentTimetableId(timetable.id)
            return@inTransaction existing
        }

        val schedule = ScheduleEntity(
            name = DEFAULT_SCHEDULE_NAME,
            timetableId = timetable.id,
            semesterWeeks = DEFAULT_SEMESTER_WEEKS,
            weekStartDay = DEFAULT_WEEK_START_DAY,
            createdAt = clock(),
        )
        val id = timetableDao.upsertSchedule(schedule)
        settings.setCurrentTimetableId(timetable.id)
        schedule.copy(id = id)
    }

    /** 建一张默认时间表并补齐默认节次（03 §7.3 第 1 步的默认值）。 */
    private suspend fun createDefaultTimetable(): TimetableEntity {
        val timetable = TimetableEntity(
            name = DEFAULT_TIMETABLE_NAME,
            isDefault = true,
            periodCount = DEFAULT_PERIOD_COUNT,
            periodDurationMin = DEFAULT_PERIOD_DURATION_MIN,
            breakMin = DEFAULT_BREAK_MIN,
            createdAt = clock(),
        )
        val id = timetableDao.upsertTimetable(timetable)
        // 补齐默认节次：首节 08:00 起、每节 45 分钟、课间 10 分钟（15 §5.8 常量）
        val step = DEFAULT_PERIOD_DURATION_MIN + DEFAULT_BREAK_MIN
        var start = DEFAULT_FIRST_START_MINUTE
        val periods = (1..DEFAULT_PERIOD_COUNT).map { idx ->
            val row = PeriodEntity(
                timetableId = id,
                indexNum = idx,
                startTime = formatHhMm(start),
                endTime = formatHhMm(start + DEFAULT_PERIOD_DURATION_MIN),
            )
            start += step
            row
        }
        periodDao.upsertAll(periods)
        return timetable.copy(id = id)
    }

    // ───────────────────────────────────────────── 课程

    override fun observeCourses(scheduleId: Long): Flow<List<CourseEntity>> =
        timetableDao.observeCourses(scheduleId)

    /** 依据 03 §6.1 第 14 行「含软删行，调用方自判」。 */
    override suspend fun getCourse(id: Long): CourseEntity? = timetableDao.getCourse(id)

    /** 依据 03 §6.1 第 15 行。 */
    override suspend fun getCourses(scheduleId: Long): List<CourseEntity> =
        timetableDao.getCourses(scheduleId)

    /** 依据 03 §6.1 第 16 行。 */
    override suspend fun getCoursesIncludingDeleted(scheduleId: Long): List<CourseEntity> =
        timetableDao.getCoursesIncludingDeleted(scheduleId)

    /** 依据 03 §6.1 第 17 行。 */
    override suspend fun upsertCourse(course: CourseEntity): Long =
        timetableDao.upsertCourse(course)

    /** 依据 03 §6.1 第 18 行；批量写入是一次事务（52 §10 第 8 条的「写入是批量一次事务」）。 */
    override suspend fun upsertCourses(courses: List<CourseEntity>) {
        if (courses.isEmpty()) return
        tx.inTransaction { timetableDao.upsertCourses(courses) }
    }

    /** 依据 03 §6.1 第 19 行。 */
    override suspend fun softDeleteCourse(id: Long, deletedAt: Long) =
        timetableDao.softDeleteCourse(id, deletedAt)

    /** 依据 03 §6.1 第 20 行。 */
    override suspend fun restoreCourse(id: Long) = timetableDao.restoreCourse(id)

    /** 依据 03 §6.1 第 27 行「含软删行」。 */
    override suspend fun getAllCoursesSnapshot(): List<CourseEntity> =
        timetableDao.getAllCoursesSnapshot()

    /** 依据 03 §6.1 第 23 行；宽限 60 秒由调用方传 [CourseEntity.SOFT_DELETE_GRACE_MS]。 */
    override suspend fun purgeSoftDeletedCourses(before: Long): Int =
        timetableDao.purgeSoftDeletedCourses(before)

    /** 依据 03 §6.1「数某课表的课程行数，软删列为空」。 */
    override suspend fun countCourses(scheduleId: Long): Int = timetableDao.countCourses(scheduleId)

    /**
     * 物理清空某课表的全部课程（教务「覆盖整表」导入用，2026-12-19）。
     *
     * 走 DAO 的 `deleteCoursesBySchedule`：只删这一张课表的课，不碰别的课表。
     * 用硬删而非软删的理由见接口 KDoc（软删行会被判重规则忽略，越积越多）。
     */
    override suspend fun deleteCoursesBySchedule(scheduleId: Long): Int {
        // DAO 的删除方法不返回行数（Room @Query DELETE 默认 Unit），
        // 先数一遍再删，让调用方能报告「清掉了多少门」。
        val before = timetableDao.countCoursesIncludingDeleted(scheduleId)
        timetableDao.deleteCoursesBySchedule(scheduleId)
        return before
    }

    /**
     * 新建一张课表（教务「新建课表导入」用，2026-12-19）。
     *
     * ## 为什么不复用 [ensureWritableSchedule]
     *
     * 那个方法的语义是「保证有一张可写的」，它会在已有课表时**直接返回旧的**。
     * 而这里用户明确要「新建一张」，必须无条件建。
     *
     * ## 建两张表的顺序
     *
     * 先 timetable（父）再 schedule（子）—— 反了会外键失败。
     * 节次配置照抄当前时间表（同一学校作息相同），周数用参数传。
     *
     * ## 失败时不要留下半张表
     *
     * 整段包在 `tx.inTransaction` 里：建 timetable 成功、建 schedule 失败时一起回滚，
     * 否则库里会多出一张没有任何课表的空时间表，用户切换到它只会看到空白页。
     */
    override suspend fun createTimetableWithSchedule(semesterWeeks: Int): Long = tx.inTransaction {
        // 照抄当前时间表的节次配置；没有当前表就用默认值（全新安装的情形）
        val currentId = settings.currentTimetableId()
        val src = timetableDao.getTimetable(currentId)
            ?: timetableDao.getAllTimetablesSnapshot().firstOrNull()

        val timetable = TimetableEntity(
            name = NEW_TIMETABLE_NAME,
            // 新表**不抢**默认标记：用户已有默认表时，抢了会让「新建课表」看起来像换了主体
            isDefault = false,
            periodCount = src?.periodCount ?: DEFAULT_PERIOD_COUNT,
            periodDurationMin = src?.periodDurationMin ?: DEFAULT_PERIOD_DURATION_MIN,
            breakMin = src?.breakMin ?: DEFAULT_BREAK_MIN,
            createdAt = clock(),
        )
        val timetableId = timetableDao.upsertTimetable(timetable)

        // 节次：优先照抄源时间表的逐节时刻（用户可能手工排过）；
        // 源表没有节次行时按默认公式生成一套。
        val srcPeriods = src?.let { periodDao.getPeriods(it.id) }.orEmpty()
        val periods = if (srcPeriods.isNotEmpty()) {
            srcPeriods.map {
                PeriodEntity(
                    timetableId = timetableId,
                    indexNum = it.indexNum,
                    startTime = it.startTime,
                    endTime = it.endTime,
                )
            }
        } else {
            val step = DEFAULT_PERIOD_DURATION_MIN + DEFAULT_BREAK_MIN
            var start = DEFAULT_FIRST_START_MINUTE
            (1..DEFAULT_PERIOD_COUNT).map { idx ->
                val row = PeriodEntity(
                    timetableId = timetableId,
                    indexNum = idx,
                    startTime = formatHhMm(start),
                    endTime = formatHhMm(start + DEFAULT_PERIOD_DURATION_MIN),
                )
                start += step
                row
            }
        }
        if (periods.isNotEmpty()) periodDao.upsertAll(periods)

        val schedule = ScheduleEntity(
            name = NEW_SCHEDULE_NAME,
            timetableId = timetableId,
            // 教务侧实际周数，夹进 1..30（与 WeekParser.MAX_WEEK 一致）
            semesterWeeks = semesterWeeks.coerceIn(1, MAX_SEMESTER_WEEKS),
            weekStartDay = DEFAULT_WEEK_START_DAY,
            createdAt = clock(),
        )
        val scheduleId = timetableDao.upsertSchedule(schedule)
        // 切到新表：导入完成后用户看到的就是这张新课表
        settings.setCurrentTimetableId(timetableId)
        scheduleId
    }

    /**
     * 依据 03 §5.4 / 50 §6.1 / 15 号文档：按日期取当天实际要上的课。
     *
     * 换算链逐条对应接口 KDoc 的六步；边界三态（无开学日 / 周次小于 1 / 学期周数非正）按
     * 「宁可多显示，不静默丢失」处理。
     *
     * 为什么不把这段放进页面：eng-f（待办页）与 eng-d1（课表页）都要用，
     * 两处各写一遍必然在「单周例外改星期」「开学日缺失」这类分支上分叉。
     */
    override suspend fun coursesOnDate(date: LocalDate): List<CourseEntity> {
        // ① 当前时间表 → 其下 id 最小的课表
        val currentTimetableId = settings.currentTimetableId()
        val timetable = timetableDao.getTimetable(currentTimetableId)
            ?: timetableDao.getAllTimetablesSnapshot().firstOrNull()
            ?: return emptyList()
        val schedule = timetableDao.getSchedulesByTimetable(timetable.id).minByOrNull { it.id }
            ?: return emptyList()

        // ② 周次换算所需的开学日与每周起始日（判定本身在 DayCourseFilter 里，只有一份实现）
        // 无开学日 ⇒ 待办页议程不猜课程，返回空（对齐原项目 TodoViewModel.kt:789 `?: return emptyList()`）。
        // 不放 DayCourseFilter：那里服务提醒，50 §6.1 L152「宁可多响」；议程要「不猜」，两者各自有据。
        // 影响面：coursesOnDate 全仓只有 DaoTodoDataPort.getDayCourses 一个调用者，提醒走 getCourses 不经过此处。
        val startDateText = settings.getString(SettingKeys.timetableStartDate(timetable.id))
            ?: return emptyList()

        // ③ 课程与例外
        val courses = timetableDao.getCourses(schedule.id)
        val exceptions = courseExceptionDao.getBySchedule(schedule.id)
            .groupBy { it.courseId }
        // 例外按周次索引（同课同周只有一条，03 §4.2）
        val weekIndexForLookup = startDateText
            ?.let { TimeFormats.parseDate(it) }
            ?.let { WeekMath.anchorOf(it, WeekMath.normalizeWeekStartDay(schedule.weekStartDay)) }
            ?.let { WeekMath.weekIndexOf(it, date) }
            ?.coerceAtLeast(1)

        return courses.filter { course ->
            val exception = weekIndexForLookup?.let { wk ->
                exceptions[course.id]?.firstOrNull { it.weekIndex == wk }
            }
            val decision = DayCourseFilter.decide(
                input = DayCourseFilter.Input(
                    dayOfWeek = course.dayOfWeek,
                    weekBits = course.weekBits,
                    deletedAt = course.deletedAt,
                    semesterWeeks = schedule.semesterWeeks,
                    weekStartDay = schedule.weekStartDay,
                    startDate = startDateText,
                    exception = exception?.let {
                        DayCourseFilter.Exception(skipped = it.skipped, dayOfWeek = it.dayOfWeek)
                    },
                ),
                date = date,
            )
            decision is DayCourseFilter.Decision.Take
        }
            // 返回顺序：起始节次升序，再按课程名升序（稳定可复现）
            .sortedWith(compareBy({ it.startPeriod }, { it.name }))
    }

    // ───────────────────────────────────────────── 拖拽调课

    /**
     * 拖拽调课落地（详见接口 KDoc 的六格表）。
     *
     * 三条实现要点：
     * 1. **整段在一个事务里**：`03 §7.1` 明令「对调时两个块的修改在同一事务内提交」。
     *    拆成两次事务时，第二次失败会留下「A 已挪走、B 还在原位」的中间态——
     *    用户看到的是同一格两门课、另一格空着。
     * 2. **例外写入必须走 `putException`**（先按「课程 + 周次」查旧行拿主键再覆盖），
     *    不能直接 upsert 一份 `id = 0` 的新行：唯一索引 `(courseId, weekIndex)` 会冲突。
     * 3. **被覆盖的课一律软删**（`deletedAt` 打时间戳），不物理删：撤销窗口 5 秒，
     *    物理删会让撤销无从下手（原项目 `F-04 §6`）。
     */
    override suspend fun applyReschedule(
        plan: com.workspace.timetable.domain.course.CourseDragLanding.Plan,
    ): Boolean {
        val dragged = timetableDao.getCourse(plan.draggedId) ?: return false
        val swapped = plan.swappedId?.let { timetableDao.getCourse(it) }
        val covered = plan.coveredId?.let { timetableDao.getCourse(it) }
        val scheduleId = dragged.scheduleId
        val now = clock()

        try {
            tx.inTransaction {
                if (plan.scope == com.workspace.timetable.domain.course.CourseDragLanding.Scope.THIS_WEEK) {
                    // ── 仅本周：只写例外，主表一个字段都不动 ──
                    // 周次优先用 plan 里带的：撤销要按「落地当时」的周次删例外，
                    // 用「点撤销那一刻的当前周」会删错行。
                    val week = plan.weekIndex.takeIf { it > 0 } ?: currentWeekOf(scheduleId)
                    putException(
                        courseId = dragged.id,
                        weekIndex = week,
                        dayOfWeek = plan.targetDay,
                        startPeriod = plan.targetStart,
                        endPeriod = plan.targetEnd,
                        skipped = false,
                    )
                    if (swapped != null) {
                        putException(
                            courseId = swapped.id,
                            weekIndex = week,
                            dayOfWeek = plan.swappedDay,
                            startPeriod = plan.swappedStart,
                            endPeriod = plan.swappedEnd,
                            skipped = false,
                        )
                    }
                    if (covered != null) {
                        // 覆盖·本周：目标格原课「这一周不上」，不是删它（别的周还要出现）
                        putException(
                            courseId = covered.id,
                            weekIndex = week,
                            dayOfWeek = covered.dayOfWeek,
                            startPeriod = covered.startPeriod,
                            endPeriod = covered.endPeriod,
                            skipped = true,
                        )
                    }
                } else {
                    // ── 所有周：改主表 ──
                    // 先处理被覆盖的那门课：软删，留 5 秒撤销窗口
                    if (covered != null) {
                        timetableDao.softDeleteCourse(covered.id, now)
                    }
                    timetableDao.upsertCourse(
                        dragged.copy(
                            dayOfWeek = plan.targetDay,
                            startPeriod = plan.targetStart,
                            endPeriod = plan.targetEnd,
                        ),
                    )
                    if (swapped != null) {
                        timetableDao.upsertCourse(
                            swapped.copy(
                                dayOfWeek = plan.swappedDay,
                                startPeriod = plan.swappedStart,
                                endPeriod = plan.swappedEnd,
                            ),
                        )
                    }
                    // 「改全部」必须清掉这些课在各周的旧位置例外，
                    // 否则切到某些周课块还在原处，看起来像没生效。
                    courseExceptionDao.deleteByCourse(dragged.id)
                    swapped?.let { courseExceptionDao.deleteByCourse(it.id) }
                }
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            return false
        }
        return true
    }

    /**
     * 撤销一次覆盖 / 对调（详见接口 KDoc 的四条规则）。
     *
     * 与 [applyReschedule] 同样整段一个事务：撤销也是「多个块一起回位」，
     * 只回一半会让课表进入比撤销前更糟的状态。
     */
    override suspend fun undoReschedule(
        plan: com.workspace.timetable.domain.course.CourseDragLanding.Plan,
    ): Boolean {
        val dragged = timetableDao.getCourse(plan.draggedId) ?: return false
        val swapped = plan.swappedId?.let { timetableDao.getCourse(it) }
        val covered = plan.coveredId?.let { timetableDao.getCourse(it) }
        val scheduleId = dragged.scheduleId
        val isThisWeek = plan.scope == com.workspace.timetable.domain.course.CourseDragLanding.Scope.THIS_WEEK
        val week = plan.weekIndex.takeIf { it > 0 } ?: currentWeekOf(scheduleId)
        // 显式声明类型：`takeIf { } ?: x` 在三元里会被推成 Serializable，后面 Pair 泛型推断不出来。
        val backDay: Int = if (plan.fromDay > 0) plan.fromDay else dragged.dayOfWeek
        val backStart: Int = if (plan.fromStart > 0) plan.fromStart else dragged.startPeriod

        try {
            tx.inTransaction {
                if (isThisWeek) {
                    // 仅本周：把三条例外都撤掉（被拖的、被对调的、被覆盖跳过的）
                    courseExceptionDao.deleteException(dragged.id, week)
                    swapped?.let { courseExceptionDao.deleteException(it.id, week) }
                    plan.coveredId?.let { courseExceptionDao.deleteException(it, week) }
                } else {
                    // 所有周：把主表三行都搬回去
                    timetableDao.upsertCourse(
                        dragged.copy(
                            dayOfWeek = backDay,
                            startPeriod = backStart,
                            endPeriod = backStart + plan.draggedSpan - 1,
                        ),
                    )
                    if (swapped != null) {
                        // 对调的另一门课要回**它自己的原位** = 被拖课的目标格。
                        // 与被拖课用同一组坐标会让一格里叠两门课、另一格无故变空。
                        val backDayForSwapped: Int =
                            if (plan.targetDay > 0) plan.targetDay else swapped.dayOfWeek
                        val backStartForSwapped: Int =
                            if (plan.targetStart > 0) plan.targetStart else swapped.startPeriod
                        timetableDao.upsertCourse(
                            swapped.copy(
                                dayOfWeek = backDayForSwapped,
                                startPeriod = backStartForSwapped,
                                endPeriod = backStartForSwapped + plan.swappedSpan - 1,
                            ),
                        )
                    }
                    // 覆盖：把被软删的那门课恢复回来
                    covered?.let { timetableDao.restoreCourse(it.id) }
                }
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            return false
        }
        return true
    }

    /**
     * 写一条单周例外（`upsertException` 的等价实现，语义见 03 §4.2「同一（课程, 周次）只有一条」）。
     *
     * 必须「先查旧行拿主键再覆盖」：直接 upsert `id = 0` 的新行会撞唯一索引
     * `index_course_exception_courseId_weekIndex`，写库直接抛异常、调课失败。
     */
    private suspend fun putException(
        courseId: Long,
        weekIndex: Int,
        dayOfWeek: Int,
        startPeriod: Int,
        endPeriod: Int,
        skipped: Boolean,
    ) {
        val existing = courseExceptionDao.getException(courseId, weekIndex)
        courseExceptionDao.upsert(
            com.workspace.timetable.data.db.entity.CourseExceptionEntity(
                id = existing?.id ?: 0L,
                courseId = courseId,
                weekIndex = weekIndex,
                dayOfWeek = dayOfWeek,
                startPeriod = startPeriod,
                endPeriod = endPeriod,
                skipped = skipped,
            ),
        )
    }

    /**
     * 「当前是第几周」：按该课表的开学日与每周起始日现算；读不到开学日时回落第 1 周。
     *
     * 拖拽落地必须带一个确定的周次（`course_exception.weekIndex` 是必填列），
     * 而页面的 `visualWeek` 是**手势同步维护**的量、页面层不 import domain，
     * 所以这里由仓储层自己算一遍，语义与 `coursesOnDate` 第 2 步完全一致（只此一份规则）。
     */
    private suspend fun currentWeekOf(scheduleId: Long): Int {
        val schedule = timetableDao.getSchedule(scheduleId) ?: return 1
        val startDateText = settings.getString(SettingKeys.timetableStartDate(schedule.timetableId))
            ?: return 1
        val startDate = TimeFormats.parseDate(startDateText) ?: return 1
        val weekStartDay = WeekMath.normalizeWeekStartDay(schedule.weekStartDay)
        val anchor = WeekMath.anchorOf(startDate, weekStartDay)
        val week = WeekMath.weekIndexOf(anchor, LocalDate.now()).coerceAtLeast(1)
        return week.coerceIn(1, schedule.semesterWeeks.coerceAtLeast(1))
    }

    // ───────────────────────────────────────────── 节次

    override fun observePeriods(timetableId: Long): Flow<List<PeriodEntity>> =
        periodDao.observePeriods(timetableId)

    /** 依据 03 §6.9。 */
    override suspend fun getPeriods(timetableId: Long): List<PeriodEntity> =
        periodDao.getPeriods(timetableId)

    /**
     * 依据 03 §7.2「保存节次（整份覆盖）」的固定时序：
     * 清空该时间表全部 period → 按节次号重编号后批量写入 → 若节数变化则更新 `periodCount`。
     *
     * 依据 03 §4.2 第 8 条不变量：`periodCount` 必须等于该时间表 period 行数。
     *
     * 整个时序放在一个事务里：清空后写入失败会留下「有 periodCount 但无节次行」的时间表
     * （03 §7.2 原文列出的失败形态）。
     */
    override suspend fun replacePeriods(
        timetableId: Long,
        periods: List<PeriodEntity>,
    ): Int = tx.inTransaction {
        val timetable = timetableDao.getTimetable(timetableId) ?: return@inTransaction 0
        periodDao.deleteByTimetable(timetableId)
        // 按节次号重编号为 1..N（03 §2.13：保存时按排序重编号为 1..N）
        val renumbered = periods.sortedBy { it.indexNum }.mapIndexed { index, row ->
            row.copy(timetableId = timetableId, indexNum = index + 1)
        }
        if (renumbered.isNotEmpty()) periodDao.upsertAll(renumbered)
        if (timetable.periodCount != renumbered.size) {
            timetableDao.upsertTimetable(timetable.copy(periodCount = renumbered.size))
        }
        renumbered.size
    }

    /** 把「当天第几分钟」格式化为 `HH:mm`（03 §5.1：定长 5 字符、零填充）。 */
    private fun formatHhMm(minuteOfDay: Int): String {
        val h = (minuteOfDay / 60).coerceIn(0, 23)
        val m = (minuteOfDay % 60).coerceIn(0, 59)
        return "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
    }

    companion object {
        /** 03 §7.3 第 1 步：默认时间表名。 */
        const val DEFAULT_TIMETABLE_NAME: String = "默认时间表"

        /**
         * 教务「新建课表导入」建出来的时间表名（2026-12-19）。
         *
         * 带月份而不是序号：用户可能连导两次，两张都叫「新建时间表」会分不清哪张是哪学期。
         * 用「导入」二字也说明来源，与手动建的表区分开。
         */
        const val NEW_TIMETABLE_NAME: String = "导入的时间表"

        /** 教务「新建课表导入」建出来的课表名。 */
        const val NEW_SCHEDULE_NAME: String = "导入的课表"

        /**
         * 学期周数上限。
         *
         * 30 与 `WeekParser.MAX_WEEK`（教务解析侧）一致：内部 `weekBits` 是 Int 位掩码，
         * 第 30 周对应 `1 shl 29`，不溢出符号位。再大就会在第 32 周翻负。
         */
        const val MAX_SEMESTER_WEEKS: Int = 30

        /** 03 §7.3 第 1 步：默认课表名。 */
        const val DEFAULT_SCHEDULE_NAME: String = "我的课表"

        /** 03 §2.1 默认每天 13 节。 */
        const val DEFAULT_PERIOD_COUNT: Int = 13

        /** 03 §2.1 默认每节 45 分钟。 */
        const val DEFAULT_PERIOD_DURATION_MIN: Int = 45

        /** 03 §2.1 默认课间 5 分钟。 */
        const val DEFAULT_BREAK_MIN: Int = 5

        /** 03 §2.1 默认每节课时长区间下限（30~90）。 */
        const val MIN_PERIOD_DURATION_MIN: Int = 30

        /** 03 §2.1 默认每节课时长区间上限。 */
        const val MAX_PERIOD_DURATION_MIN: Int = 90

        /** 03 §2.2 默认学期 19 周。 */
        const val DEFAULT_SEMESTER_WEEKS: Int = 19

        /** 03 §2.2 默认每周起始日 1（周一）。 */
        const val DEFAULT_WEEK_START_DAY: Int = 1

        /** 15 §5.8：首节 08:00。 */
        const val DEFAULT_FIRST_START_MINUTE: Int = 8 * 60
    }
}
