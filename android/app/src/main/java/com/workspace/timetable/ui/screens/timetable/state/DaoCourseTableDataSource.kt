package com.workspace.timetable.ui.screens.timetable.state

import android.content.Context
import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.ScheduleEntity
import com.workspace.timetable.data.db.entity.TimetableEntity
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.domain.repository.SettingsRepository
import com.workspace.timetable.domain.repository.TimetableConfigRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.time.WeekMath
import com.workspace.timetable.domain.timetable.PeriodSchedule
import com.workspace.timetable.domain.timetable.TimetableTimes
import com.workspace.timetable.ui.screens.timetable.logic.PeriodMath
import com.workspace.timetable.ui.screens.timetable.logic.PeriodTime
import com.workspace.timetable.ui.screens.timetable.model.CourseBlock
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.LocalDate
import javax.inject.Inject

/**
 * 课表页数据源契约（页面侧接口）。
 *
 * 存在理由：页面**不 import 任何 data/domain 类型**，数据从外部注入；
 * 这样渲染层可以被假 snapshot 单测，不需要 Android 环境。
 */
interface CourseTableDataSource {

    /**
     * 读取某周的渲染数据。
     *
     * @param baseWeek 要读第几周（1 起）
     */
    suspend fun load(baseWeek: Int): CourseTableSnapshot

    /**
     * 该周的节次时刻表（节次轴两行时间与详情浮层「第 N 节」共用）。
     *
     * 默认空实现返回空表，页面会自动退化为「首节 08:00 起线性推算」。
     */
    suspend fun periodSchedule(baseWeek: Int): List<PeriodTime> = emptyList()

    /**
     * 学期锚点 = 第 1 周第一天的绝对日期；null 表示读不到（日期格退化为 1~7）。
     */
    suspend fun semesterAnchor(): LocalDate? = null

    /**
     * 只写备注字段（12 §3.1：备注**只失焦保存**，且文本未变不写库）。
     *
     * 默认空实现：预览用假数据源不必落库。
     */
    suspend fun saveNote(courseId: Long, note: String?) {}

    /**
     * 软删除一门课（12 §3.3）。
     *
     * @param thisWeekOnly true = 仅本周（写单周例外，不删课程本体）；false = 所有周（软删课程）
     * @param weekNumber 当前周（仅本周时定位单周例外）
     */
    suspend fun deleteCourse(courseId: Long, thisWeekOnly: Boolean, weekNumber: Int) {}
}

/**
 * **真数据源**：接 eng-b 的 Repository（`c01a59b`）。
 *
 * 数据来源与换算（依据 `临时\契约\data-api.md`）：
 * - `TimetableRepository.getCourses(scheduleId)` → 课程（已排除软删，`deletedAt` 非空的不返回）
 * - `TimetableRepository.getSchedulesByTimetable / getAllSchedulesSnapshot` → 课表
 * - `TimetableRepository.getTimetable(id)` → 时间表（`periodCount` / `periodDurationMin` / `breakMin`）
 * - `TimetableConfigRepository.getPeriods(timetableId)` → 节次行（`startTime` / `endTime`，**不是** `start`/`end`）
 * - `SettingsStore.currentTimetableId()` / `currentWeek(scheduleId)` → 当前时间表与当前周
 * - `SettingsRepository.timetableStartDate(timetableId)` / `timetableWeekStartDay` → 开学日与每周起始日
 */
class DaoCourseTableDataSource @Inject constructor(
    private val timetableRepo: TimetableRepository,
    private val configRepo: TimetableConfigRepository,
    private val settingsStore: SettingsStore,
    private val settingsRepo: SettingsRepository,
) : CourseTableDataSource {

    override suspend fun load(baseWeek: Int): CourseTableSnapshot {
        val schedule = resolveSchedule()
            ?: return EMPTY_SNAPSHOT
        val timetable = timetableRepo.getTimetable(schedule.timetableId)
        val allCourses = timetableRepo.getCourses(schedule.id)
        val semesterWeeks = schedule.semesterWeeks.coerceIn(
            ScheduleEntity.MIN_SEMESTER_WEEKS,
            ScheduleEntity.MAX_SEMESTER_WEEKS,
        )
        val week = baseWeek.coerceIn(1, semesterWeeks)
        val weekStartDay = WeekMath.normalizeWeekStartDay(schedule.weekStartDay)
        val today = LocalDate.now()
        val anchor = anchorOf(schedule.timetableId, weekStartDay)
        val systemWeek = WeekMath.weekIndexOf(anchor, today).coerceIn(1, semesterWeeks)

        val blocks = allCourses
            .filter { isWeekHit(it.weekBits, week) }
            .map { it.toBlock(week = week) }

        return CourseTableSnapshot(
            blocks = blocks,
            // 空态判据用**未删除课程总数**，不是本周课块数（10 §7）
            totalCourseCount = allCourses.size,
            hasAnyTimetable = true,
            periodCount = timetable?.periodCount ?: TimetableEntity.DEFAULT_PERIOD_COUNT,
            semesterWeeks = semesterWeeks,
            currentWeek = week,
            systemWeek = systemWeek,
            systemWeekday = today.dayOfWeek.value,
        )
    }

    override suspend fun periodSchedule(baseWeek: Int): List<PeriodTime> {
        @Suppress("UNUSED_EXPRESSION")
        baseWeek
        val schedule = resolveSchedule() ?: return emptyList()
        val timetable = timetableRepo.getTimetable(schedule.timetableId)
        val rows = configRepo.getPeriods(schedule.timetableId)
        val resolved = TimetableTimes.resolve(
            periods = rows.map {
                PeriodSchedule(
                    indexNum = it.indexNum,
                    startMinute = parseHhMm(it.startTime),
                    endMinute = parseHhMm(it.endTime),
                )
            },
            periodCount = timetable?.periodCount ?: TimetableEntity.DEFAULT_PERIOD_COUNT,
            periodDurationMin = timetable?.periodDurationMin
                ?: TimetableEntity.DEFAULT_PERIOD_DURATION_MIN,
            breakMin = timetable?.breakMin ?: TimetableEntity.DEFAULT_BREAK_MIN,
        )
        return resolved.map {
            PeriodTime(
                indexNum = it.indexNum,
                startMinuteOfDay = it.startMinute,
                endMinuteOfDay = it.endMinute,
            )
        }
    }

    override suspend fun semesterAnchor(): LocalDate? {
        val schedule = resolveSchedule() ?: return null
        val weekStartDay = WeekMath.normalizeWeekStartDay(schedule.weekStartDay)
        return anchorOf(schedule.timetableId, weekStartDay)
    }

    /**
     * 只改备注（12 §3.1 / §9.5）：读出整行 → 只替换 `note` → 写回。
     *
     * 用 `upsertCourse` 回写整行而不是写专用的「只改备注」DAO，是为了不新增 DAO 方法；
     * 但**必须先读后写**，否则会用一份不完整实体的默认值覆盖掉其它 17 个字段。
     */
    override suspend fun saveNote(courseId: Long, note: String?) {
        val existing = timetableRepo.getCourse(courseId) ?: return
        timetableRepo.upsertCourse(existing.copy(note = note))
    }

    /**
     * 删除课程（12 §3.3）。
     *
     * - **所有周**：`softDeleteCourse` 打 `deletedAt` 时间戳（软删，60 秒内可撤销，
     *   依据 `CourseEntity.SOFT_DELETE_GRACE_MS`）
     * - **仅本周**：写单周例外 `CourseExceptionEntity`，不过滤课程本体。
     *   依据 12 §9.6：仅本周删除不得影响其它周。
     *
     * TODO(eng-a-core): 仅本周删除目前**未落库**——`CourseExceptionEntity` 的语义是
     * 「某周改到别的时间/地点」，而「某周不上」需要 `isCancelled` 一类字段，
     * 当前实体没有该列。已上报，等契约确认后补。
     */
    override suspend fun deleteCourse(courseId: Long, thisWeekOnly: Boolean, weekNumber: Int) {
        if (thisWeekOnly) {
            // 仅本周：需要「某周取消」语义，当前 CourseExceptionEntity 无该字段 → 不改库
            @Suppress("UNUSED_EXPRESSION")
            weekNumber
            return
        }
        timetableRepo.softDeleteCourse(courseId, System.currentTimeMillis())
    }

    /**
     * 第 1 周第一天的绝对日期（10 §2.6 / 50 §8）。
     *
     * 依据 `timetableStartDate` 的 `yyyy-MM-dd`；读不到时以「今天所在周」为锚点，
     * 保证「当前周 == 系统本周」，不会因为缺设置而错周。
     */
    private suspend fun anchorOf(timetableId: Long, weekStartDay: Int): LocalDate {
        val raw = settingsRepo.timetableStartDate(timetableId)
        val parsed = raw?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        return WeekMath.anchorOf(parsed ?: LocalDate.now(), weekStartDay)
    }

    /**
     * 解析当前课表：优先 `app.currentTimetableId` 下的第一张课表，
     * 否则取课表列表第一张（多课表时）。
     */
    private suspend fun resolveSchedule(): ScheduleEntity? {
        val timetableId = settingsStore.currentTimetableId()
        if (timetableId > 0L) {
            timetableRepo.getSchedulesByTimetable(timetableId).firstOrNull()?.let { return it }
        }
        return timetableRepo.getAllSchedulesSnapshot().firstOrNull()
    }

    private fun isWeekHit(weekBits: Int, week: Int): Boolean {
        if (week < 1 || week > ScheduleEntity.MAX_SEMESTER_WEEKS) return false
        return (weekBits shr (week - 1)) and 1 == 1
    }

    private fun CourseEntity.toBlock(week: Int): CourseBlock = CourseBlock(
        courseId = id,
        name = name,
        location = location,
        teacher = teacher,
        dayOfWeek = dayOfWeek,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        weekBits = weekBits,
        colorKey = colorKey,
        note = note,
        isCurrentWeek = true,
        weekNumber = week,
    )

    /** 解析 `HH:mm`；非法格式回落到默认首节时刻（不抛异常，避免一节课坏数据打不开页面）。 */
    private fun parseHhMm(raw: String): Int {
        val parts = raw.split(":")
        if (parts.size != 2) return PeriodMath.FALLBACK_FIRST_START_MINUTE
        val hh = parts[0].toIntOrNull() ?: return PeriodMath.FALLBACK_FIRST_START_MINUTE
        val mm = parts[1].toIntOrNull() ?: return PeriodMath.FALLBACK_FIRST_START_MINUTE
        return hh.coerceIn(0, 23) * 60 + mm.coerceIn(0, 59)
    }

    private companion object {
        /** 一张课表都没有时的快照（触发 `Empty(hasAnyTimetable = false)`）。 */
        val EMPTY_SNAPSHOT: CourseTableSnapshot = CourseTableSnapshot(
            blocks = emptyList(),
            totalCourseCount = 0,
            hasAnyTimetable = false,
            periodCount = TimetableEntity.DEFAULT_PERIOD_COUNT,
            semesterWeeks = ScheduleEntity.DEFAULT_SEMESTER_WEEKS,
            currentWeek = 1,
            systemWeek = 1,
            systemWeekday = 1,
        )
    }
}

/**
 * Hilt 入口点（沿用 `TodoRouteEntry.kt` 的既有模式）。
 *
 * **只暴露 Repository，不暴露 DAO / AppDatabase**：页面层不得绕过领域层直接查表。
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface TimetableDiEntryPoint {
    fun timetableRepository(): TimetableRepository
    fun timetableConfigRepository(): TimetableConfigRepository
    fun settingsStore(): SettingsStore
    fun settingsRepository(): SettingsRepository
}

/**
 * 进程内单例持有者：避免每页各建一套数据源。
 *
 * 与 `TodoPortHolder` 同一模式（同进程只组装一次）。
 */
object CourseTableDataSourceHolder {

    @Volatile
    private var instance: CourseTableDataSource? = null

    fun of(context: Context): CourseTableDataSource =
        instance ?: synchronized(this) {
            instance ?: build(context).also { instance = it }
        }

    private fun build(context: Context): CourseTableDataSource {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            TimetableDiEntryPoint::class.java,
        )
        return DaoCourseTableDataSource(
            timetableRepo = entry.timetableRepository(),
            configRepo = entry.timetableConfigRepository(),
            settingsStore = entry.settingsStore(),
            settingsRepo = entry.settingsRepository(),
        )
    }
}
