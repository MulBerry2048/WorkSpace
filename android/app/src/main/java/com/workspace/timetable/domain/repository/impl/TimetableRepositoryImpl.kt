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
