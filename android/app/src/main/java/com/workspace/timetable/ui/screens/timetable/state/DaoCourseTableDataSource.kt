package com.workspace.timetable.ui.screens.timetable.state

import android.content.Context
import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.CourseExceptionEntity
import com.workspace.timetable.data.db.entity.ScheduleEntity
import com.workspace.timetable.data.db.entity.SettingKeys
import com.workspace.timetable.data.db.entity.TimetableEntity
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.domain.course.CourseDragLanding
import com.workspace.timetable.domain.repository.SettingsRepository
import com.workspace.timetable.domain.repository.TimetableConfigRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.time.WeekMath
import com.workspace.timetable.domain.timetable.PeriodSchedule
import com.workspace.timetable.domain.timetable.TimetableTimes
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.timetable.logic.CourseWeekFilter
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

    /**
     * **拖拽调课落地**（`F-04` / 03 §7.1「拖拽改位置」）。D34 新增。
     *
     * 页面只把「用户选的 mode + scope」翻译成一次调用，六种组合的写入语义全在仓储层
     * （`TimetableRepository.applyReschedule`）——页面层不得自己拼 SQL 语义。
     *
     * @return true = 已落库
     */
    suspend fun applyReschedule(plan: CourseDragLanding.Plan): Boolean = false

    /**
     * 撤销一次覆盖 / 对调（`F-04 §6`，只对 `needsUndo` 的落地可用）。
     *
     * @return true = 已撤销
     */
    suspend fun undoReschedule(plan: CourseDragLanding.Plan): Boolean = false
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
        // 该课表下的全部单周例外（读一次，按周过滤在合并时做；表很小，不必再写 DAO 查询）。
        //
        // **不得用 runCatching 包住**：横滑换周会让 `BindCourseTableData` 的 LaunchedEffect
        // 取消上一次读取，而 `runCatching` 会把 CancellationException 一并吞掉、
        // 再用 getOrDefault 变成「没有例外」——结果就是刚被「仅本周删除」的那一周
        // 在换周后又把课块画回来（实测复现）。取消必须继续抛出，真异常才降级为空表。
        val exceptions = try {
            configRepo.getExceptions(schedule.id)
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (t: Throwable) {
            emptyList()
        }
        val weekStartDay = WeekMath.normalizeWeekStartDay(schedule.weekStartDay)
        val today = LocalDate.now()
        val anchor = anchorOf(schedule.timetableId, weekStartDay)
        val systemWeek = WeekMath.weekIndexOf(anchor, today).coerceIn(1, semesterWeeks)

        val rawBlocks = allCourses
            .filter { isWeekHit(it.weekBits, week) }
            .map { it.toBlock(week = week) }
        // 单周例外叠加（03 §2.14 / 10 §5：**不得**直接读主表星期与节次）。
        // 少了这一步，「仅本周删除」就算写了库，界面也没可见变化（D7）。
        val blocks = CourseWeekFilter.apply(
            week = week,
            blocks = rawBlocks,
            exceptions = exceptions.map {
                CourseWeekFilter.ExceptionRow(
                    courseId = it.courseId,
                    weekIndex = it.weekIndex,
                    dayOfWeek = it.dayOfWeek,
                    startPeriod = it.startPeriod,
                    endPeriod = it.endPeriod,
                    skipped = it.skipped,
                )
            },
        )

        // ── 邻周幽灵屏（2026-12-18 补：此前**从未产生过** ghost 块）──────────────
        //
        // ## 修的问题
        //
        // 表头会画 ±2 周的日期条（`TimetableBody` 的 `for (delta in -2..2)`），
        // 但 `blocks` 只有当前一周。于是横滑到半格时：**日期是邻周的、格子是空的**，
        // 用户拖到一半看到一片空白，以为课表坏了。
        //
        // 模型字段（`isGhost` / `weekNumber` / `isCurrentWeek`）、渲染分支
        // （45% 不透明度、ghost 块只可点不可长按）、点击拦截全都早就写好了 ——
        // 唯独**没有任何地方把 `isGhost` 置为 true**，整套设施空转。
        //
        // ## 为什么 ±2 周而不是 ±1
        //
        // 渲染层画 5 组条（-2..+2），表头在快速甩动时会露出第 2 条邻周的日期。
        // 只给 ±1 会让第 2 条出现「有日期没课」的半空白，比不给更难看。
        //
        // ## 为什么幽灵块的例外也照算
        //
        // 「仅本周停课」只影响**本周**，邻周那张表不该跟着消失。所以幽灵周各用自己的
        // `weekIndex` 去套例外，语义与真实换过去之后看到的完全一致 ——
        // 横滑过去那一刻不会有任何跳变，这是「不闪屏」的前提。
        val ghostBlocks = GHOST_WEEK_OFFSETS.flatMap { delta ->
            val ghostWeek = week + delta
            if (ghostWeek !in 1..semesterWeeks) return@flatMap emptyList()
            val ghostRaw = allCourses
                .filter { isWeekHit(it.weekBits, ghostWeek) }
                .map { it.toBlock(week = ghostWeek).copy(isCurrentWeek = false, isGhost = true) }
            CourseWeekFilter.apply(
                week = ghostWeek,
                blocks = ghostRaw,
                exceptions = exceptions.map {
                    CourseWeekFilter.ExceptionRow(
                        courseId = it.courseId,
                        weekIndex = it.weekIndex,
                        dayOfWeek = it.dayOfWeek,
                        startPeriod = it.startPeriod,
                        endPeriod = it.endPeriod,
                        skipped = it.skipped,
                    )
                },
            )
        }

        return CourseTableSnapshot(
            // 本周块在前、幽灵块在后：渲染顺序不影响视觉（各自按 dayOfWeek 定列），
            // 但让「本周的块」排在前面，便于调试时一眼分出来。
            blocks = blocks + ghostBlocks,
            // 空态判据用**未删除课程总数**，不是本周课块数（10 §7）
            totalCourseCount = allCourses.size,
            hasAnyTimetable = true,
            periodCount = timetable?.periodCount ?: TimetableEntity.DEFAULT_PERIOD_COUNT,
            semesterWeeks = semesterWeeks,
            currentWeek = week,
            systemWeek = systemWeek,
            systemWeekday = today.dayOfWeek.value,
            // D58：周次卡片摘要小卡要用课表名（原工程读 `state.timetable?.name`）。
            timetableName = timetable?.name.orEmpty(),
            appearance = appearanceOf(schedule.timetableId),
        )
    }

    /**
     * 读回三项外观设置（D25）。
     *
     * 三条设置键由设置页写入端负责落库（`DaoCourseSettingsRepo.writeGridRadius /
     * writeGridTextSize / writeGridOpacity`），此处只负责**读回并交给渲染层**。
     * 键不存在时一律回落到 `CourseSecDefaults` 的默认值，与设置页显示值同源，
     * 不会出现「设置页显示 4dp、课表页是别的数」。
     *
     * 任一键读失败（库损坏 / 迁移中）都只降级为默认值，**不得**让整个课表页进错误态：
     * 外观读不到顶多样式回默认，不该导致「课程表读取失败」。
     */
    private suspend fun appearanceOf(timetableId: Long): TimetableAppearance {
        // **必须写成 suspend 局部函数**：settingsStore.getString 是 suspend，
        // 非 suspend 的局部函数里调它会报
        // 「Suspension functions can only be called within coroutine body」。
        suspend fun intOf(key: String, def: Int): Int =
            // 键值是十进制字符串；非法内容用默认值，不抛异常
            runCatching { settingsStore.getString(key)?.toIntOrNull() }.getOrNull() ?: def
        // 布尔键：规格 03 §368 只定义了 "true" / "false" 两值。
        // **只有显式写成 "false" 才算关**——缺省（键不存在）按开处理，
        // 与 `gridLine`「"0" = 关，缺省 = 开」同一口径（10 §499）。
        suspend fun boolOf(key: String, def: Boolean): Boolean {
            val raw = runCatching { settingsStore.getString(key) }.getOrNull() ?: return def
            return when (raw.trim().lowercase()) {
                "false", "0" -> false
                "true", "1" -> true
                else -> def
            }
        }
        return TimetableAppearance(
            gridRadiusDp = intOf(
                SettingKeys.timetableGridRadius(timetableId),
                CourseSecDefaults.GRID_RADIUS_DEFAULT,
            ),
            blockTitleFontSizeSp = intOf(
                SettingKeys.timetableGridTextSize(timetableId),
                CourseSecDefaults.GRID_TEXT_SIZE_DEFAULT,
            ),
            blockOpacityPercent = intOf(
                SettingKeys.timetableGridOpacity(timetableId),
                CourseSecDefaults.GRID_OPACITY_DEFAULT,
            ),
            bottomSpacerEnabled = boolOf(
                SettingKeys.timetableGridBottomSpacer(timetableId),
                def = true,
            ),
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
     * 删除课程（12 §3.3 / 03 §2.14）。
     *
     * - **所有周**：`softDeleteCourse` 打 `deletedAt` 时间戳（软删，60 秒内可撤销，
     *   依据 `CourseEntity.SOFT_DELETE_GRACE_MS`）
     * - **仅本周**：往 `course_exception` 写一行 `skipped = true`，主表行**完全不动**。
     *   依据 12 §9.6 / 03 §10.2 第 18 条：仅本周删除必须写例外表的「本周不上」，
     *   **不得**软删主表行（那会让用户选「仅本周」后从此每学期都没有那节课）。
     *
     * 主表原值来源：`dayOfWeek / startPeriod / endPeriod` 按 `CourseExceptionEntity` 注释要求
     * 「skipped 为真时本列无意义，填主表原值」——先从主表读出该行（含软删行也要能读，
     * 但软删后本就不渲染，这里按未删行处理）。
     *
     * 幂等：`TimetableConfigRepository.upsertException` 已按「课程 + 周次」先查旧行拿主键再覆盖
     * （03 §4.2「同一（课程, 周次）只有一条例外」），所以同一周重复删不会长行。
     */
    override suspend fun deleteCourse(courseId: Long, thisWeekOnly: Boolean, weekNumber: Int) {
        if (thisWeekOnly) {
            // 周号非法时**不得回落成所有周删除**（12 §7：那会误删整学期）
            if (weekNumber < 1) return
            val course = timetableRepo.getCourse(courseId) ?: return
            configRepo.upsertException(
                CourseExceptionEntity(
                    courseId = courseId,
                    weekIndex = weekNumber,
                    dayOfWeek = course.dayOfWeek,
                    startPeriod = course.startPeriod,
                    endPeriod = course.endPeriod,
                    skipped = true,
                ),
            )
            return
        }
        timetableRepo.softDeleteCourse(courseId, System.currentTimeMillis())
    }

    /**
     * 拖拽调课落地（D34）。直接委托仓储层，**本层不加任何业务判定**。
     *
     * 为什么不在这里再拦一次冲突：冲突判定用 `CourseDragLanding.hitTest` 在拖动过程中
     * 已经逐帧算过（页面状态里持有当帧 `Hit`），这里再算一遍会出现「两套判据」——
     * 原项目第 72 轮的教训就是手势层与状态机各判一次、阈值语义分叉。
     *
     * 失败一律返回 false 由调用方提示（`CourseDragLanding.TEXT_SAVE_FAILED`），
     * 不抛异常：调课失败不该让课表页进错误态。
     */
    override suspend fun applyReschedule(plan: CourseDragLanding.Plan): Boolean =
        runCatching { timetableRepo.applyReschedule(plan) }.getOrDefault(false)

    /** 撤销一次覆盖 / 对调（D34）。同样只委托，不加业务判定。 */
    override suspend fun undoReschedule(plan: CourseDragLanding.Plan): Boolean =
        runCatching { timetableRepo.undoReschedule(plan) }.getOrDefault(false)

    /**
     * 第 1 周第一天的绝对日期（10 §2.6 / 50 §8）。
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
            // 一张课表都没有时无块可画，外观取默认即可（不读库：此时也没有 timetableId 可读）
            appearance = TimetableAppearance(),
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
 * 邻周幽灵屏要预取的周偏移。
 *
 * 与渲染层 `TimetableBody` 表头条带的 `for (delta in intArrayOf(-2, -1, 1, 2, 0))` **必须一致**：
 * 那里画 5 组日期条，这里就得给 5 组课块，否则快速甩动时会露出「有日期没课」的空白。
 * 这两处是一对耦合常量，改一处必须改另一处（有测试 `GhostWeekCoverageTest` 钉住）。
 */
internal val GHOST_WEEK_OFFSETS: IntArray = intArrayOf(-2, -1, 1, 2)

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
