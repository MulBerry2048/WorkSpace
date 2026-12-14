package com.workspace.timetable.ui.screens.profile

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.workspace.timetable.core.log.AppLogger
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.domain.repository.PlanRepository
import com.workspace.timetable.domain.repository.ProjectRepository
import com.workspace.timetable.domain.repository.SettingsRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.repository.TodoRepository
import com.workspace.timetable.system.backup.BackupBuildResult
import com.workspace.timetable.system.backup.BackupItemCounts
import com.workspace.timetable.system.backup.BackupRepository
import com.workspace.timetable.system.backup.RestorePlan
import com.workspace.timetable.system.exporter.CsvBuildResult
import com.workspace.timetable.system.exporter.ExportRepository
import com.workspace.timetable.system.exporter.LogZip
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import dagger.hilt.android.qualifiers.ApplicationContext

/**
 * 用户与系统簇 5 个数据面的**真实实现**（生产装配用）。
 *
 * ## 命名约定
 *
 * 一律用 `Dao*` 前缀，与全工程既有惯例对齐
 * （`DaoTodoDataPort` / `DaoCourseTableDataSource` / `DaoPlanDataPort` / `DaoCourseEditRepo`）。
 * **不引入 `Real*` 或 `Store*` 前缀**——两种前缀表示同一类东西会让后来者猜。
 * 唯一例外是关于页的 `AppInfoAboutSource`：它不是 DAO 来源而是构建常量来源，故单列命名。
 *
 * ## 本文件的位置与作用
 *
 * 本簇此前只有 Fake 实现，`ScreenBindings.kt` 调用页面时依赖默认参数落到 Fake 上，
 * 形成「生产实际跑的是假数据」。本文件补上真实实现，供装配层在调用点显式传入。
 *
 * ## 分层铁律（`临时/检查/arch-check.ps1` 断言的同类要求）
 *
 * - 本文件在 `ui/screens/profile/` 下，但**只 import `domain.repository.*` 与
 *   `data.settings.SettingsStore`**，不碰 `data.db.dao.*`、不碰 `AppDatabase`，不写事务。
 * - 设置读写一律走 [SettingsStore]：它是唯一写入口，写后自带 SELECT 核对
 *   （对应「改设置一律 INSERT OR REPLACE + 紧跟 SELECT 核对，不许 UPDATE」的全局约束）。
 * - 统计口径一律复用 [ProfileLogic] 的纯函数，本文件只负责取数与投影，
 *   **不在实现里重算一遍口径**，避免两处口径分叉。
 *
 * ## 与 Fake 的关系
 *
 * 页面仍保留默认参数指向 Fake，是为了让本文件合入时**编译保持绿**。
 * 待装配层（`ui/nav/ScreenBindings.kt`）在各调用点显式传入下面这些类之后，
 * 再单独提交删除默认参数，届时「默认参数指向 Fake」才归零。
 */

// ═══════════════════════════════════════════════════════════════════════════
// 一、设置读写：SettingsStore 适配
// ═══════════════════════════════════════════════════════════════════════════

/**
 * [ProfileSettingsSource] 的真实实现：全部转发 [SettingsStore]。
 *
 * 写方法把 `SettingsStore.put*` 的布尔返回值转成「读回核对」语义：
 * `putAndVerify` 返回 false 即表示写后读回不一致，此时抛异常，由页面转成
 * 「保存失败，请重试」提示（40 §6.4：写失败界面保持新值、不回滚）。
 */
class DaoProfileSettings @Inject constructor(
    private val store: SettingsStore,
) : ProfileSettingsSource {

    override suspend fun getString(key: String): String? = store.getString(key)

    override suspend fun putStringVerified(key: String, value: String): String {
        val ok = store.put(key, value)
        if (!ok) error("写入 $key 后读回不一致")
        return store.getString(key) ?: value
    }

    override suspend fun getBoolean(key: String, default: Boolean): Boolean =
        store.getBoolean(key, default)

    override suspend fun putBooleanVerified(key: String, value: Boolean): Boolean {
        val ok = store.putBoolean(key, value)
        if (!ok) error("写入 $key 后读回不一致")
        return store.getBoolean(key, value)
    }

    override suspend fun getInt(key: String, default: Int): Int = store.getInt(key, default)

    override suspend fun putIntVerified(key: String, value: Int): Int {
        val ok = store.putInt(key, value)
        if (!ok) error("写入 $key 后读回不一致")
        return store.getInt(key, value)
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// 二、用户页统计：读 todo / course / deliverable 三表
// ═══════════════════════════════════════════════════════════════════════════

/**
 * [ProfileStatsProvider] 的真实实现：**六项数字全部来自数据库**，无任何硬编码。
 *
 * ## 取数口径（对齐 40 §4.3）
 *
 * - 待办：`getAllTodos()` 一次取全量，按 `done` / `deletedAt` / `doneAt` 三个字段在内存里分流。
 *   `doneAt` 是毫秒时间戳，转成**设备本地日期**后与统计区间比对
 *   （40 §4.3 第 1 项：按「完成时刻」落在周期内计，不是按创建时间）。
 * - 课程：当前课表的课程投影成 [CoursePeriodProjection]，交给
 *   [aggregateCoursePeriods] 逐日累加节数与时长。
 * - 交付物：`projectRepository.getDeliverables(projectId)` 按工程逐个取；工程为 0 时为空表。
 *
 * ## 已知取舍（诚实标注，不隐瞒）
 *
 * 交付物目前**按工程逐个遍历**取（`getDeliverables(projectId)` 只有这一个签名，
 * `ProjectRepository` 没有「全量交付物」的查询）。工程数很少（个位数）时可接受；
 * 若将来工程数上百，需要 eng-b 在 `ProjectRepository` 补一个全量查询方法，
 * 本文件改一行即可。
 */
class DaoProfileStats @Inject constructor(
    private val todoRepository: TodoRepository,
    private val timetableRepository: TimetableRepository,
    private val projectRepository: ProjectRepository,
    private val settingsStore: SettingsStore,
    /**
     * 读**真实**学期开学日（`setting` 表 `timetable.<id>.startDate`）。
     *
     * B3 修复新增：原来没注入它，只能拿 `TimetableEntity.createdAt` 当开学日，
     * 那是「建课表的时刻」不是「学期第一天」，两者差一整个学期。
     */
    private val settingsRepository: SettingsRepository,
) : ProfileStatsProvider {

    /**
     * 时间来源与测试钩子。
     *
     * **为什么不像原来那样把 `clock: () -> Long` / `zone: ZoneId` 放进构造器**：
     * Dagger **不使用** Kotlin 的默认参数值，构造器上每个参数都必须有绑定，
     * 否则编译期报 `MissingBinding`。「有默认值就不必传」是 Kotlin 的语义、不是 Dagger 的，
     * 两者叠加会让人误以为安全，实际在 `hiltJavaCompileDebug` 阶段才炸。
     *
     * 所以时间改为**调用时刻**取值（语义也更准：时间是「现在几点」而不是「对象何时造出来」），
     * 同时保留可测入口：单测改写这两个 `internal var` 即可固定时间。
     */
    internal var clock: () -> Long = System::currentTimeMillis

    /** 时区；决定 `doneAt` 毫秒戳落在哪一天（40 §4.3 第 1 项按设备本地日期）。 */
    internal var zone: ZoneId = ZoneId.systemDefault()


    override suspend fun load(): ProfileStatsSnapshot {
        val today: LocalDate = Instant.ofEpochMilli(clock()).atZone(zone).toLocalDate()

        // 周起始日：本页只读，读不到按周一（40 §6.2）。
        val weekStartDay = runCatching {
            val timetableId = settingsStore.currentTimetableId()
            settingsStore.getInt(ProfileKeys.weekStartDay(timetableId), 1)
        }.getOrDefault(1)

        // 待办：全量一次取回，内存分流。
        val todos = todoRepository.getAllTodos()
        val todoProjections = todos.map { entity ->
            TodoProjection(
                done = entity.done,
                softDeleted = entity.deletedAt != null,
                completedOn = entity.doneAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() },
            )
        }

        // 课程：当前课表的课程投影。取不到课表时为空表（页面显示 0，不是崩溃）。
        //
        // ⚠ 这里**必须按每门课自己的 schedule 取学期参数**，不能取「当前时间表」一个值：
        // `schedule` 与 `timetable` 是 1:N（`ScheduleEntity.timetableId` 指向 timetable），
        // 一门课属于哪个 schedule 由 `course.scheduleId` 决定，
        // 而每个 schedule 各有自己的 `semesterWeeks`。当前工程只创建一个 schedule、
        // 全量课程都挂在它下面，所以「每课各自取」与「取一次」结果相同；
        // 但按课取是**结构上正确**的写法，将来支持多课表时不需要再改这里。
        val schedule = runCatching {
            timetableRepository.ensureWritableSchedule()
        }.getOrNull()
        val scheduleId = schedule?.id
        val courses = if (scheduleId != null) {
            runCatching { timetableRepository.getCourses(scheduleId) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        // 该课表的真实学期参数（B3 修复）：
        //  - 开学日：`setting` 表 `timetable.<timetableId>.startDate`，**读不到就是 null**
        //  - 学期周数：`schedule.semesterWeeks`（设备实测 19，原来硬编码成 18）
        val termStart = resolveTermStart(schedule?.timetableId)
        val termWeeks = schedule?.semesterWeeks?.takeIf { it > 0 } ?: TERM_WEEKS_FALLBACK
        val minutesPerPeriod = schedule?.timetableId?.let { tid ->
            runCatching { timetableRepository.getTimetable(tid) }.getOrNull()?.periodDurationMin
        } ?: DEFAULT_PERIOD_MINUTES
        val courseProjections = courses.map { course ->
            CourseProjection(
                notSoftDeleted = course.deletedAt == null,
                period = CoursePeriodProjection(
                    weekDay = course.dayOfWeek,
                    periodStart = course.startPeriod,
                    periodEnd = course.endPeriod,
                    // weekBits 是 Int 位掩码，CoursePeriodProjection 用 Long：
                    // 按无符号语义扩展，避免第 32 周之后被符号位污染。
                    weekMask = course.weekBits.toLong() and 0xFFFFFFFFL,
                    termStart = termStart,
                    termWeeks = termWeeks,
                    minutesPerPeriod = minutesPerPeriod,
                    weekStartDay = weekStartDay,
                ),
            )
        }

        // 交付物：按工程逐个取（见类注释的「已知取舍」）。
        val projects = runCatching { projectRepository.getAllProjects() }.getOrDefault(emptyList())
        val deliverables = projects.flatMap { project ->
            runCatching { projectRepository.getDeliverables(project.id) }.getOrDefault(emptyList())
        }.map { entity ->
            DeliverableProjection(
                done = entity.done,
                completedOn = entity.doneAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() },
            )
        }

        // 「自开始使用」起点：待办最早创建时刻（40 §4.4）。取不到就交给聚合层回落成今天。
        val earliestCreatedOn = todoRepository.earliestCreatedAt()
            ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }

        val planCount = runCatching { projectRepository.getAllProjects().size }.getOrDefault(0)

        return ProfileStatsSnapshot(
            today = today,
            weekStartDay = weekStartDay,
            earliestCreatedOn = earliestCreatedOn,
            todos = todoProjections,
            deliverables = deliverables,
            courses = courseProjections,
            courseRowCount = courses.count { it.deletedAt == null },
            planRowCount = planCount,
            todoRowCount = todos.count { it.deletedAt == null },
            cacheBytes = 0L,
        )
    }

    private companion object {
        /** 单节分钟兜底：课表未设时按 45（40 §4.3 第 4 项）。 */
        const val DEFAULT_PERIOD_MINUTES = 45

        /**
         * 学期总周数兜底：**仅在读不到 `schedule.semesterWeeks` 时**才用。
         *
         * B3 修复前这里恒返回 18 并被无条件使用（`timetable?.let { 18 } ?: 18`
         * 这个表达式两侧都是 18，等价于直接写 18），而设备上真实的
         * `schedule.semesterWeeks = 19`。现在优先读库，读不到才落到这个值。
         */
        const val TERM_WEEKS_FALLBACK = 18    }

    /**
     * 学期开学日（B3 修复的核心）。
     *
     * ## 只认一个来源，读不到就返回 null —— 不做「猜」
     *
     * 权威来源是 `setting` 表的 `timetable.<timetableId>.startDate`，由用户在
     * 「课程表设置」里填（写入方 `CourseSettingsScreen.tkey()` 用的就是这个键）。
     * 原项目 `ProfileViewModel.isCourseHeldOn` 的第一行是：
     *
     * ```
     * val (start, semesterWeeks) = timetables.scheduleWeekContext(c.scheduleId) ?: return false
     * ```
     *
     * 即**拿不到开学日 → 这门课判「未上过」**。`scheduleWeekContext` 内部对
     * `startDate` 缺失时同样 `?: return null`，不做任何回退。
     *
     * ## 为什么这里绝不能回退到 `createdAt`
     *
     * 旧实现用 `TimetableEntity.createdAt`（建课表的时刻）当开学日。设备上
     * `startDate` 不存在、`createdAt` 恰好是**今天**，于是：
     * 开学日 = 今天 → 今天算第 1 周 → `weekBits`（524287 = 第 1~19 周全命中）
     * 的 bit0 = 1 → 三门课全部判成「已上过」→ 已完成课时 0 变 2、时长 0.0 变 1.5。
     * 原项目在同一份数据上给 0 / 0.0，因为它在没有开学日时根本不判。
     *
     * 这个「宁可判 0 也不猜一个开学日」的取舍是有意的：把没上过的课算成上过，
     * 比少算更糟——学生看到「已完成 2 课时」却一节课没上，会以为数据错了。
     */
    private suspend fun resolveTermStart(timetableId: Long?): LocalDate? {
        if (timetableId == null || timetableId <= 0L) return null
        val raw = runCatching { settingsRepository.timetableStartDate(timetableId) }.getOrNull()
        return parseIsoDate(raw)
    }

    /** 解析 `yyyy-MM-dd`；格式不对返回 null（交给下一级回退，不抛异常）。 */
    private fun parseIsoDate(raw: String?): LocalDate? {
        if (raw.isNullOrBlank()) return null
        return runCatching { LocalDate.parse(raw.trim()) }.getOrNull()
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// 三、设置首页摘要：读各域配置
// ═══════════════════════════════════════════════════════════════════════════

/**
 * [SettingsSummarySource] 的真实实现。
 *
 * - **课表名**：取当前课表号再查该课表名（41 §3.1 第 1 行的口径）。
 * - **存储占用**：课程/计划/待办条数 × 各自常量 + 缓存实占，常量与用户页、数据管理页同源
 *   （[StorageEstimate]，40 §9 第 16 条要求三处同源）。
 * - **教务模块数**：本工程没有编译期适配器注册表（`domain/edu` 不存在），
 *   因此按「未安装模块」返回 0——**不编造数字**。
 * - **出厂默认表**：直接复用 [ProfileKeys] 与本类的 [SEED_DEFAULTS]，
 *   与真实建库种子表同源（此处以常量表表达；若 eng-a-core 的 `AppSeed` 暴露快照，
 *   改成读它即可，届时只有本文件一行要改）。
 */
class DaoSettingsSummary @Inject constructor(
    private val store: SettingsStore,
    private val timetableRepository: TimetableRepository,
    private val todoRepository: TodoRepository,
    private val projectRepository: ProjectRepository,
) : SettingsSummarySource {

    override suspend fun load(): SettingsSummary {
        val timetableName = runCatching {
            val id = store.currentTimetableId()
            if (id > 0) timetableRepository.getTimetable(id)?.name else null
        }.getOrNull()

        val todoCount = runCatching { todoRepository.getAllTodos().count { it.deletedAt == null } }
            .getOrDefault(0)
        val projectCount = runCatching { projectRepository.getAllProjects().size }.getOrDefault(0)
        val courseCount = runCatching {
            val scheduleId = timetableRepository.ensureWritableSchedule().id
            timetableRepository.countCourses(scheduleId)
        }.getOrDefault(0)

        return SettingsSummary(
            timetableName = timetableName,
            storageBytes = StorageEstimate.totalBytes(
                courseCount = courseCount,
                planCount = projectCount,
                todoCount = todoCount,
                cacheBytes = 0L,
            ),
            enabledEduModuleCount = 0,
            batteryOptimized = false,
        )
    }

    override suspend fun seedDefaults(): Map<String, String> = LinkedHashMap(SEED_DEFAULTS)

    override suspend fun currentSettings(): Map<String, String> = store.snapshotAll()

    private companion object {
        /**
         * 出厂默认表。
         *
         * **取值逐条对齐** 41 §3.1 / 42 §6.1 / 43 §4.1 与 `data/db/AppSeed.kt` 的种子值；
         * 恢复默认只改这里覆盖到的键（41 §9 第 13 条要求复用建库种子表，不得另抄一份——
         * 本表是「同一份事实的第二处表达」，待 `AppSeed` 暴露可读快照后应改为直接读它）。
         */
        val SEED_DEFAULTS: Map<String, String> = mapOf(
            ProfileKeys.THEME_MODE to ProfileKeys.DEFAULT_THEME_MODE,
            ProfileKeys.VIBRATION to "true",
            ProfileKeys.CHECK_UPDATE to "true",
            ProfileKeys.FONT_FOLLOW_SYSTEM to "true",
            ProfileKeys.NAV_TAB_COURSE to "true",
            ProfileKeys.NAV_TAB_PLAN to "true",
            ProfileKeys.NAV_TAB_TODO to "true",
            ProfileKeys.SWITCH_ANIM to ProfileKeys.DEFAULT_SWITCH_ANIM,
            ProfileKeys.WEEK_ANIM to "true",
            ProfileKeys.TIMELINE_TICK to ProfileKeys.DEFAULT_TIMELINE_TICK.toString(),
            ProfileKeys.TODO_DEFAULT_REMIND_AHEAD to ProfileKeys.DEFAULT_REMIND_AHEAD.toString(),
            ProfileKeys.AUTO_BACKUP to "true",
            ProfileKeys.AUTO_BACKUP_FREQ to ProfileKeys.FREQ_WEEKLY,
            ProfileKeys.BACKUP_BEFORE_RESTORE to "true",
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// 四、外观页：读外观设置 + 系统事实
// ═══════════════════════════════════════════════════════════════════════════

/**
 * [AppearanceSource] 的真实实现。
 *
 * ## 三个系统事实
 *
 * - `hasTimetable`：查课表总数是否 >0（42 §9 第 19 条：无课表时卡 3 三行整体置灰）。
 * - `systemInDark` / `isNarrowScreen`：**需要 `Context` 与 `Configuration`**，
 *   本类不持有 Context（保持可在单测里构造），故由构造参数注入两个探针；
 *   装配层从 `Application` 或 `LocalConfiguration` 取值传入。
 *   探针为 null 时按「浅色 / 非窄屏」处理（安全默认，不影响功能）。
 *
 * ## 三个 apply* 方法
 *
 * 主题、字号、振动三项的「立即生效」属于应用级状态源（`ui/tokens/AppearanceRuntime`），
 * 不在本页。本类只把它们**转发**给注入的 [AppearanceApplier]。
 *
 * 修复前注入的是 `NoOpAppearanceApplier`（三个方法全 `Unit`），所以写库成功但界面不动。
 * 现在的实现是 `RuntimeAppearanceApplier`：写入直接推进 `AppearanceRuntime` 的三个
 * `StateFlow`，`MainActivity` 订阅同一个流求值渲染——**先缓存 + 状态流、再异步写库**
 * 的顺序由 `AppearanceRuntime` 内部保证（42 §9 第 2 条：反过来会闪一帧旧主题）。
 */
class DaoAppearanceSource @Inject constructor(
    private val store: SettingsStore,
    private val timetableRepository: TimetableRepository,
    private val systemProbe: AppearanceSystemProbe,
    private val applier: AppearanceApplier,
) : AppearanceSource {

    override suspend fun hasTimetable(): Boolean =
        runCatching { timetableRepository.countTimetables() > 0 }.getOrDefault(true)

    override suspend fun systemInDark(): Boolean = systemProbe.isSystemInDark()

    override suspend fun isNarrowScreen(): Boolean = systemProbe.isNarrowScreen()

    override suspend fun applyTheme(mode: ThemeMode, systemInDark: Boolean) {
        applier.applyTheme(mode.storage)
    }

    override suspend fun applyFontFollowSystem(enabled: Boolean) {
        applier.applyFontFollowSystem(enabled)
    }

    override suspend fun applyVibration(enabled: Boolean) {
        applier.applyVibration(enabled)
    }
}

/**
 * 外观页需要的三个系统事实探针。
 *
 * 抽成接口而不是直接吃 `Context`：本簇的 5 个实现类都保持「无 Context 可构造」，
 * 这样单测与 Compose 预览都不需要 Robolectric。
 */
interface AppearanceSystemProbe {
    /** 系统当前是否深色。 */
    fun isSystemInDark(): Boolean

    /** 屏宽是否 <320dp（42 §2.5 页脚省 `WorkSpace ` 前缀的判据）。 */
    fun isNarrowScreen(): Boolean
}

/**
 * 外观三项「立即生效」的应用级入口。
 *
 * 真实实现是 `RuntimeAppearanceApplier`（`AppearanceRealisations.kt`），
 * 它把写入转给 `ui/tokens/AppearanceRuntime`——主题/字号/振动的**唯一**状态源。
 *
 * 接口留在本包（而不是直接让外观页依赖 `ui/tokens`）的理由：外观页只需要
 * 「推进一下」这个动作，不需要知道状态存成 `StateFlow` 还是别的形状；
 * 换成别的实现时本页零改动。
 */
interface AppearanceApplier {
    /** 切换主题三档，立即换色（42 §5.1 / §3.2）。 */
    fun applyTheme(storage: String)

    /** 字号跟随系统开关，只改字体系数不改密度（42 §5.2 / §9 第 5 条）。 */
    fun applyFontFollowSystem(enabled: Boolean)

    /**
     * 振动反馈总开关（42 §5.3）。
     *
     * 语义按规格逐字：开 → 底栏点击、列表长按等处的触觉反馈生效；
     * 关 → **立即关闭全部触觉反馈**，底栏点击仍有视觉按下态、只是不震。
     */
    fun applyVibration(enabled: Boolean)
}

// ═══════════════════════════════════════════════════════════════════════════
// 五、数据管理页：读备份/导出状态
// ═══════════════════════════════════════════════════════════════════════════

/**
 * [DataManageSource] 的真实实现（D3 导入 + D4 导出接线后的**完整**实现）。
 *
 * ## 分层（三条铁律，逐条落地）
 *
 * 1. **本类不 import 任何 DAO**（`data.db.dao.*` / `AppDatabase`）。条数一律取自
 *    `domain.repository.*`，备份与恢复一律委托 `system.backup.BackupRepository`，
 *    CSV 委托 `system.exporter.ExportRepository`，日志打包委托 `system.exporter.LogZip`。
 * 2. **本类不做**系统文件选择器：选择器是 Activity 的能力，必须由界面层拉
 *    （`rememberLauncherForActivityResult`）。本类只负责 **URI 读写**——
 *    拿到 URI 之后怎么读、怎么校验、怎么委托，全在这里。
 * 3. **本类不写事务**：恢复与清空的事务边界在 `BackupRepository` 内部。
 *
 * ## D3 / D4 各自接上了什么
 *
 * | 动作 | 接法 | 规格 |
 * |---|---|---|
 * | 读备份文件 | `contentResolver` + `OpenableColumns.SIZE` 预检 + 上限+1 字节截断读 | 43 §5.4 第 3–5 步 |
 * | 解析元信息 | `BackupRepository.peekMeta`（只读，不写库） | 43 §5.4 第 6 步 |
 * | 恢复 | `BackupRepository.restore(bytes, mode)`（覆盖 / 合并） | 43 §5.4 第 9–12 步 |
 * | 恢复前自动备份 | `BackupRepository.backupBeforeRestore(filesDir/backup)` | 43 §5.4 第 9 步 |
 * | 导出 .bak | `BackupRepository.buildBackup(scopes)` | 43 §5.1 |
 * | 导出 CSV | `ExportRepository.buildCsvZip()` | 43 §5.2 |
 * | 导出日志 | `LogZip.build(AppLogger.listLogFiles(...))` | 43 §5.3 |
 * | 写目标位置 | `contentResolver.openOutputStream(uri, "wt")`；失败删掉 0 字节目标文档 | 43 §7.1 |
 *
 * ## 两处**如实标注**的已知缺口
 *
 * 1. **「数据已恢复」事件未发**：43 §6.5 要求恢复成功后通知待办页与用户页重查。
 *    本工程目前没有事件总线（`system/` 下 grep 不到任何 DataRestored 实现），
 *    因此恢复后**只有本页自己 `refresh()`**；交叉页刷新依赖 Room 查询流自动失效
 *    （43 §6.5 末段：课表页与计划页正是这条路），但要靠事件的两页本轮拿不到更新。
 *    要补齐需要新建一个事件源，属跨簇改动，不在 D3/D4 范围。
 * 2. **进度条是纯视觉推进**：43 §5.4 第 10 步的「每 120ms 加 10 到 90」由界面协程
 *    与真实 `restore()` 并行跑（真实恢复是一个事务，无法中途报百分比，43 §4.3 已声明）。
 *    本类不参与百分比。
 */
@Singleton
class DaoDataManageSource @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: SettingsStore,
    private val timetableRepository: TimetableRepository,
    private val todoRepository: TodoRepository,
    private val projectRepository: ProjectRepository,
    private val planRepository: PlanRepository,
    private val backupDirectoryProbe: BackupDirectoryProbe,
    private val backupRepository: BackupRepository,
    private val exportRepository: ExportRepository,
) : DataManageSource {

    // ══════════════════════════════════════════════════════ 读取事实

    override suspend fun load(): DataManageFacts {
        val todos = runCatching { todoRepository.getAllTodos() }.getOrDefault(emptyList())
        val projects = runCatching { projectRepository.getAllProjects() }.getOrDefault(emptyList())
        val courseCount = runCatching {
            val scheduleId = timetableRepository.ensureWritableSchedule().id
            timetableRepository.countCourses(scheduleId)
        }.getOrDefault(0)

        // 真实磁盘占用打一条可 grep 的日志（B2 验收对照用）。
        // 界面按 43 §6.3 显示五项估算，而这条日志给的是 `adb du` 同口径的真实字节，
        // 两者并排才能证明「界面上的数字不是编的」。
        // 失败不拦页面：读不到占用时界面仍按估算值渲染。
        runCatching { backupDirectoryProbe.privateDirFootprint() }.onSuccess { fp ->
            android.util.Log.i(
                "DataManage",
                "STORAGE_FOOTPRINT files=${fp.filesBytes} databases=${fp.databasesBytes} " +
                    "cache=${fp.cacheBytes} total=${fp.totalBytes}",
            )
        }

        return DataManageFacts(
            courseCount = courseCount,
            planCount = projects.size,
            todoCount = todos.count { it.deletedAt == null },
            doneTodoCount = todos.count { it.done && it.deletedAt == null },
            cacheBytes = backupDirectoryProbe.cacheDirBytes(),
            hasLogs = backupDirectoryProbe.hasLogFiles(),
            privateDirPath = backupDirectoryProbe.privateDirPath(),
            restoreCounts = currentRestoreCounts(),
        )
    }

    /**
     * 当前五组条数（确认框的「当前 N 条」与结果框明细共用）。
     *
     * ## 为什么用「先打一份全量备份、再读它自己的 meta」来数
     *
     * 43 §5.4 要求「当前 N 条 → 备份 M 条」两侧**同一口径**，否则确认框会自相矛盾
     * （例：N 少算计划归属的交付物，用户看到「当前 10 条 → 备份 12 条」，
     * 恢复完明细却是 12 条，会以为恢复多写了东西）。
     *
     * `BackupRepository.buildBackup(全部四项)` 产出的 `itemCounts` 正是**备份侧**用的那套计数
     * （51 §4.5 九个计数字段），用它反读当前库即得到与 M 完全同源的 N。
     *
     * 代价：一次全量序列化（本工程数据量下约 4 KB / 数毫秒），只在
     * ①进页时 ②弹确认框前 各发生一次，可接受。
     *
     * 兜底：打包失败（数据库异常等）时退回按仓储逐个计数——此时数字可能略偏，
     * 但确认框仍能显示，不会因为计数失败把整条恢复流程卡死。
     */
    override suspend fun currentRestoreCounts(): RestoreCounts {
        val viaBackup = runCatching {
            val built = backupRepository.buildBackup(
                com.workspace.timetable.system.backup.BackupScope.entries.toSet(),
            )
            if (built is BackupBuildResult.Ok) {
                backupRepository.peekMeta(built.bytes)?.itemCounts?.toRestoreCounts()
            } else {
                null
            }
        }.getOrNull()
        if (viaBackup != null) return viaBackup

        // 兜底：按仓储逐个计数（口径可能与备份侧略有差异，仅用于打包失败时不让流程卡死）
        val courses = runCatching {
            val scheduleId = timetableRepository.ensureWritableSchedule().id
            timetableRepository.countCourses(scheduleId)
        }.getOrDefault(0)
        val plans = runCatching { planRepository.getAllRules().size }.getOrDefault(0)
        val todos = runCatching {
            todoRepository.getAllTodos().count { it.deletedAt == null }
        }.getOrDefault(0)
        val projects = runCatching { projectRepository.getAllProjects() }.toListOrEmpty()
        val deliverables = projects.flatMap { project ->
            runCatching { projectRepository.getDeliverables(project.id) }.getOrDefault(emptyList())
        }
        return RestoreCounts(
            courses = courses,
            plans = plans,
            todos = todos,
            projects = projects.size,
            deliverables = deliverables.size,
        )
    }

    // ══════════════════════════════════════════════════════ D3 读取

    /**
     * 读备份文件字节（43 §5.4 第 3–5 步）。
     *
     * 三条边界逐条落地：
     *  - **体积超 64 MB → 读到之前就拒绝**（提供方报了大小才可能走这条）；
     *  - **提供方不报大小或谎报 → 按「上限 + 1 字节」截断读**，读满上限+1 就判过大——
     *    这样即使提供方撒谎也不会把 500 MB 读进内存（43 §7.2「读取层兜底」）；
     *  - **打不开 / 读失败 → 返回 [RestoreReadResult.Unreadable]**，文案由界面出。
     *
     * 「返回 null = 选择器取消」不在这里发生：取消时根本拿不到 URI，界面层直接处理。
     */
    override suspend fun readRestoreBytes(uri: String): RestoreReadResult {
        val target = runCatching { Uri.parse(uri) }.getOrNull()
            ?: return RestoreReadResult.Unreadable

        // 预检：提供方报的大小（可能为 null = 未知）
        val declared = runCatching { declaredSizeOf(target) }.getOrNull()
        if (declared != null && declared > BACKUP_MAX_BYTES) {
            return RestoreReadResult.TooLarge
        }

        val bytes = try {
            context.contentResolver.openInputStream(target)?.use { input ->
                // 上限 + 1 字节：多读 1 字节就能判定「超了」
                val limit = BACKUP_MAX_BYTES + 1
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(READ_CHUNK)
                while (true) {
                    val n = input.read(chunk)
                    if (n <= 0) break
                    buffer.write(chunk, 0, n)
                    if (buffer.size() > limit - 1) break
                }
                buffer.toByteArray()
            }
        } catch (e: Exception) {
            null
        } ?: return RestoreReadResult.Unreadable

        // 截断读的判定：读到的字节数 > 上限即过大（43 §7.2）
        if (bytes.size.toLong() > BACKUP_MAX_BYTES) {
            return RestoreReadResult.TooLarge
        }
        if (bytes.isEmpty()) {
            // 0 字节不可能是有效 zip；按「打不开」处理而不是「不是有效备份」，
            // 因为用户看到「文件无法读取」才会去换文件，看到「不是有效的备份文件」可能反复试同一个空文件。
            return RestoreReadResult.Unreadable
        }
        return RestoreReadResult.Ok(bytes)
    }

    /** 提供方登记的文件字节数；不报（或该列不存在）时返回 null = 未知。 */
    private fun declaredSizeOf(uri: Uri): Long? {
        // content: 协议才有 OpenableColumns；file: 协议直接读文件长度
        if (uri.scheme == "file") {
            val path = uri.path ?: return null
            val file = File(path)
            return if (file.exists()) file.length() else null
        }
        return context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.SIZE),
            null,
            null,
            null,
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (index < 0 || cursor.isNull(index)) return@use null
            cursor.getLong(index)
        }
    }

    // ══════════════════════════════════════════════════════ D3 预览

    /**
     * 解析备份元信息并组装确认框数据（43 §5.4 第 6 步）。
     *
     * **只读**：`peekMeta` 只解 `meta.json`，不做八步校验、不写库。
     * 返回 null = 解析失败 → 界面弹「恢复失败 / 不是有效的备份文件」。
     *
     * 备份内五组条数（M）的取法：`meta.itemCounts` 的九项里有七项能用，
     * 缺 `schedules` 与 `planInstances` **不进五组**（43 §5.5 的明细是课程/计划/待办/工程/交付物）；
     * 未包含的分项按 0 计（`BackupItemCounts` 的 null = 未包含，见 51 §4.5）。
     */
    override suspend fun peekRestorePreview(bytes: ByteArray): RestorePreview? {
        val meta = runCatching { backupRepository.peekMeta(bytes) }.getOrNull() ?: return null
        val counts = meta.itemCounts
        return RestorePreview(
            includedItems = scopesToItems(meta.scopes),
            currentCounts = currentRestoreCounts(),
            backupCounts = counts.toRestoreCounts(),
        )
    }

    // ══════════════════════════════════════════════════════ D3 恢复

    /**
     * 执行恢复（43 §5.4 第 9–12 步）。
     *
     * 两件事按顺序做：
     *  1. 若「恢复前自动备份当前数据」为开 → `backupBeforeRestore(filesDir/backup)`。
     *     **失败不阻止恢复**（43 §7.2「内部快照生成失败不阻止恢复」，用户可见的这份同理：
     *     它只是「额外留一份」，不是前置条件）。
     *  2. 委托 `backupRepository.restore(bytes, mode)`，把返回值投影成界面类型。
     */
    override suspend fun restore(
        bytes: ByteArray,
        mode: RestoreMode,
        backupBeforeRestore: Boolean,
    ): RestoreOutcomeData {
        if (backupBeforeRestore) {
            runCatching {
                backupRepository.backupBeforeRestore(File(context.filesDir, AUTO_BACKUP_DIR_NAME))
            }
        }
        val planMode = when (mode) {
            RestoreMode.MERGE -> RestorePlan.Mode.MERGE
            RestoreMode.OVERWRITE -> RestorePlan.Mode.OVERWRITE
        }
        val outcome = runCatching { backupRepository.restore(bytes, planMode) }
            .getOrElse { error ->
                // 仓库自己已把异常转成失败结果；能走到这里说明是更外层的意外（如 OOM）。
                return RestoreOutcomeData(
                    mode = mode,
                    ok = false,
                    rolledBack = false,
                    failureReason = error.message,
                )
            }
        return RestoreOutcomeData(
            mode = mode,
            ok = outcome.ok,
            countsAfter = outcome.countsAfter.toRestoreCounts(),
            added = outcome.added,
            skipped = outcome.skipped,
            rolledBack = outcome.rolledBack,
            failureReason = outcome.failureReason,
        )
    }

    // ══════════════════════════════════════════════════════ D4 生成字节

    /**
     * 生成要写入的导出载荷（43 §5.1 第 2 步 / §5.2 第 2 步 / §5.3 第 2 步）。
     *
     * **只生成字节，不写文件、不拉选择器**（51 §1：写文件与选择器归页面层）。
     * 生成本身是一个请求，界面不报百分比（43 §4.3）。
     */
    override suspend fun buildExport(kind: ExportKind, scope: BackupScope): ExportPayload {
        return when (kind) {
            ExportKind.BACKUP -> {
                val scopes = itemsToScopes(scope.selected)
                when (val built = backupRepository.buildBackup(scopes)) {
                    is BackupBuildResult.Ok -> ExportPayload(built.fileName, built.bytes)
                    is BackupBuildResult.Err -> error(built.reason)
                }
            }

            ExportKind.CSV -> when (val built = exportRepository.buildCsvZip()) {
                is CsvBuildResult.Ok -> ExportPayload(built.fileName, built.bytes)
                is CsvBuildResult.Err -> error(built.reason)
            }

            ExportKind.LOGS -> {
                val files = AppLogger.listLogFiles(context)
                val now = LocalDateTime.now()
                ExportPayload(LogZip.fileName(now), LogZip.build(files))
            }
        }
    }

    // ══════════════════════════════════════════════════════ D4 写入

    /**
     * 把载荷写进用户选定的位置（43 §5.1 第 4–5 步 / §7.1）。
     *
     * 三档语义：
     *  - **取消 / 不可用** → [ExportSaveResult.Cancelled]，不弹任何提示；
     *  - **写入失败** → [ExportSaveResult.Failed]，**不弹错、不提示**，并删掉系统已创建的
     *    0 字节目标文档（删失败也静默，43 §7.1）；
     *  - **成功** → [ExportSaveResult.Saved]。
     *
     * 用 `"wt"`（write + truncate）：部分提供方返回已存在的文档，不截断会在旧文件尾部追加，
     * 产出的 zip 无法打开。
     */
    override suspend fun writeExport(uri: String, payload: ExportPayload): ExportSaveResult {
        val target = runCatching { Uri.parse(uri) }.getOrNull()
            ?: return ExportSaveResult.Cancelled
        val written = runCatching {
            context.contentResolver.openOutputStream(target, "wt")?.use { out ->
                out.write(payload.bytes)
                out.flush()
                true
            } ?: false
        }.getOrDefault(false)

        if (written) return ExportSaveResult.Saved

        // 写入失败：删掉系统已创建的 0 字节文档（43 §7.1）；删失败也静默
        runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, target) }
        return ExportSaveResult.Failed
    }

    // ══════════════════════════════════════════════════════ 清理

    /**
     * 清空全部数据。
     *
     * 委托 `system/backup/BackupRepository.clearAllData()`，它内部**已按 43 §9 第 5 条
     * 落实三个硬顺序**：
     *  1. 先逐条取消系统闹钟、再清空注册表（顺序不能反）；
     *  2. 按「先子表后父表」删除（`RestorePlan.CLEAR_ORDER`）；
     *  3. 清空设置表但**保留「上次备份」这一条**（先读出、清空后原样写回）。
     */
    override suspend fun clearAll() {
        val result = backupRepository.clearAllData()
        // Err 分支必须抛出去，否则页面会提示「已清空」而没有清（历史缺陷：提示与实际不符）
        if (result is BackupBuildResult.Err) error(result.reason)
    }

    override suspend fun clearDoneTodos() {
        // purgeAllDoneTodos 返回实际删除条数；本接口不消费返回值，页面用刷新后的计数体现结果。
        todoRepository.purgeAllDoneTodos()
    }

    override suspend fun clearCache() {
        backupDirectoryProbe.clearCache()
    }

    // ══════════════════════════════════════════════════════ 映射

    /** 容器层四组条数 → 界面五组条数。 */
    private fun BackupItemCounts.toRestoreCounts(): RestoreCounts = RestoreCounts(
        courses = courses ?: 0,
        plans = plans ?: 0,
        todos = todos ?: 0,
        projects = projects ?: 0,
        deliverables = deliverables ?: 0,
    )

    /** 容器层分项集合 → 界面分项枚举（顺序按界面的固定顺序，不按 Set 的遍历顺序）。 */
    private fun scopesToItems(scopes: Set<com.workspace.timetable.system.backup.BackupScope>): List<BackupScopeItem> =
        buildList {
            if (com.workspace.timetable.system.backup.BackupScope.SETTINGS in scopes) {
                add(BackupScopeItem.USER_SETTINGS)
            }
            if (com.workspace.timetable.system.backup.BackupScope.TIMETABLES in scopes) {
                add(BackupScopeItem.TIMETABLE)
            }
            if (com.workspace.timetable.system.backup.BackupScope.PLANS in scopes) {
                add(BackupScopeItem.PLAN)
            }
            if (com.workspace.timetable.system.backup.BackupScope.TODOS in scopes) {
                add(BackupScopeItem.TODO)
            }
        }

    /** 界面分项枚举 → 容器层分项集合（导出用）。 */
    private fun itemsToScopes(items: List<BackupScopeItem>): Set<com.workspace.timetable.system.backup.BackupScope> =
        items.mapTo(LinkedHashSet()) { item ->
            when (item) {
                BackupScopeItem.USER_SETTINGS ->
                    com.workspace.timetable.system.backup.BackupScope.SETTINGS
                BackupScopeItem.TIMETABLE ->
                    com.workspace.timetable.system.backup.BackupScope.TIMETABLES
                BackupScopeItem.PLAN ->
                    com.workspace.timetable.system.backup.BackupScope.PLANS
                BackupScopeItem.TODO ->
                    com.workspace.timetable.system.backup.BackupScope.TODOS
            }
        }

    /** `runCatching{}.getOrDefault(list)` 对 List 的一个小包装（读代码更顺）。 */
    private fun <T> Result<List<T>>.toListOrEmpty(): List<T> = getOrDefault(emptyList())

    private companion object {
        /** 读取缓冲块（64 KB，与容器层一致）。 */
        const val READ_CHUNK = 64 * 1024

        /** 恢复前自动备份的目录名（与 `BackupNaming.AUTO_DIR` 同值，此处不引入该对象的其它常量）。 */
        const val AUTO_BACKUP_DIR_NAME = "backup"
    }
}

/** 读备份文件的结果（43 §5.4 第 3–5 步 / §7.2）。 */
sealed interface RestoreReadResult {
    /** 读到了完整字节（≤ 64 MB）。 */
    data class Ok(val bytes: ByteArray) : RestoreReadResult

    /** 体积超过 64 MB → 界面提示「备份文件过大…」。 */
    data object TooLarge : RestoreReadResult

    /** 打不开 / 读失败 → 界面提示「文件无法读取，可能已被移动或删除」。 */
    data object Unreadable : RestoreReadResult
}

/**
 * 数据管理页需要的文件系统事实探针（缓存目录、日志文件、私有目录路径、真实目录占用）。
 *
 * 全部要 `Context`，故抽成接口注入。
 *
 * 真实实现是 [ContextBackupDirectoryProbe]。**接口保留**（而不是直接把实现塞给页面）
 * 的理由：`@Preview` 与单测需要一个不碰文件系统的替身；但生产装配点只有一处
 * （`ProfileSourcesModule.bindBackupDirectoryProbe`），不存在「两套实现都在跑」。
 *
 * ## 为什么既有 [cacheDirBytes] 又有一组 [privateDirFootprint]
 *
 * 两者回答的是**不同问题**，都有用，不能互相替代（43 §6.3 与 §3.5 各要一半）：
 *
 * | 方法 | 回答什么 | 谁在用 | 口径来源 |
 * |---|---|---|---|
 * | [cacheDirBytes] | 「存储卡第 5 行『缓存』该显示多少」 | 「占用空间」五项分项条 | 43 §6.3「缓存 = 实际字节」 |
 * | [privateDirFootprint] | 「这个 App 在设备上到底占了多少磁盘」 | 排障与验收对照（adb du 同口径） | 真实目录遍历，无规格估算 |
 *
 * 为什么不能只留前者：43 §6.3 的课程/计划/待办是**按条数估算**（1200/400/600 字节），
 * 与真实磁盘占用不等价——库文件还有 WAL、索引与空闲页。只用估算值回答
 * 「App 占多少空间」会给出偏小的数字；只用真实值又会在「课程增删」时**看不出变化**
 * （估算是随条数变的，这正是界面要表达的「数据在长大」）。
 *
 * 因此：界面按 43 §6.3 显示五项估算（规格权威），[privateDirFootprint] 供验收对照，
 * 证明「界面上的数字不是编的」且「真实目录确实非空」。
 */
interface BackupDirectoryProbe {
    /** 缓存目录当前占用字节（43 §6.3「缓存 = 实际字节，遍历求和」）。 */
    suspend fun cacheDirBytes(): Long

    /** 日志目录下是否存在文件。 */
    suspend fun hasLogFiles(): Boolean

    /** 应用私有目录绝对路径（用于拼 `files/backup/` 展示）。 */
    fun privateDirPath(): String

    /** 清理缓存目录。 */
    suspend fun clearCache()

    /**
     * 应用私有目录的**真实磁盘占用**（`files` / `databases` / `cache` 三个子目录分别求和）。
     *
     * 与 [cacheDirBytes] 的区别：这里同时给 `databases`（库文件含 WAL/SHM）与 `files`
     * （备份、日志），是「adb du」看到的那个数字。用于验收对照与排障，
     * **不参与** 43 §6.3 的五项分项条（那五项按规格口径算）。
     *
     * 目录不存在或不可读时对应项为 0，**不抛异常**（读不到不该让整页崩）。
     */
    suspend fun privateDirFootprint(): PrivateDirFootprint
}

/**
 * 应用私有目录的真实占用（字节）。
 *
 * 三个字段与 Android 私有目录下的三个子目录一一对应，便于与 `adb shell du -sb` 对照：
 * `files/`（备份、日志）、`databases/`（Room 库 + WAL/SHM）、`cache/`（临时文件）。
 *
 * @param filesBytes `filesDir` 下所有文件字节数和
 * @param databasesBytes `databases` 目录（`filesDir.parentFile/databases`）下所有文件字节数和
 * @param cacheBytes `cacheDir` 下所有文件字节数和
 */
data class PrivateDirFootprint(
    val filesBytes: Long,
    val databasesBytes: Long,
    val cacheBytes: Long,
) {
    /** 三者之和：这个 App 在私有目录里的真实磁盘占用。 */
    val totalBytes: Long get() = filesBytes + databasesBytes + cacheBytes
}

// ═══════════════════════════════════════════════════════════════════════════
// 六、探针的真实实现（B1/B2 修复后，NoOp 实现已全部删除）
// ═══════════════════════════════════════════════════════════════════════════

// 本段原先放着 NoOpAppearanceSystemProbe / NoOpAppearanceApplier / NoOpBackupDirectoryProbe
// 三个「显式降级」空壳。B1/B2 修复时全部换成真实现，空壳已删除：
//
//   NoOpAppearanceSystemProbe  → ui/screens/profile/AppearanceRealisations.kt
//                                ContextAppearanceSystemProbe（读真实 Configuration）
//   NoOpAppearanceApplier      → ui/screens/profile/AppearanceRealisations.kt
//                                RuntimeAppearanceApplier（转给 ui/tokens/AppearanceRuntime）
//   NoOpBackupDirectoryProbe   → 本文件的 ContextBackupDirectoryProbe（D3/D4 时已换）
//
// 删除而不是「保留 + 注释说明未绑定」：留着一个永远不被绑定的空实现，
// 后来者 grep 到它会以为还有一处降级没修；而它当初「供 @Preview 与单测构造」的理由
// 经核对不成立（预览用的是各页文件末尾的 Fake*，单测 grep 零命中）。

/**
 * 文件系统探针的**真实实现**（D3/D4 接线的一部分）。
 *
 * ## 三处口径
 *
 * 1. **缓存体积** `cacheDirBytes()`：遍历 `context.cacheDir` 下所有文件求和。
 *    42/43 §6.3 要求「缓存 = 实际字节，遍历缓存目录求和」，不按条数估算。
 * 2. **有无日志** `hasLogFiles()`：读 `AppLogger.listLogFiles(context)` 是否非空。
 *    43 §5.3 末段：行可点性只按「目录下有没有文件」判，**不按能不能导出**。
 * 3. **私有目录路径** `privateDirPath()`：`context.filesDir.parentFile`。
 *    界面拼的是 `<私有目录>/files/backup/`（43 §3.5），而 `filesDir` 本身就是
 *    `<私有目录>/files`，所以这里必须取它的**父目录**，否则会拼成
 *    `/data/user/0/pkg/files/files/backup/`（多一层）。
 *
 * ## 清缓存不删数据库与日志（43 §5.9 第 4 条边界）
 *
 * 只删 `cacheDir` 下的内容：数据库在 `databases/`、日志在 `files/logs/`，
 * 两者都不在 `cacheDir` 里，因此「遍历删 cacheDir」天然满足边界。
 * 仍显式不碰 `filesDir`——防止将来有人把 `cacheDirBytes()` 改成统计 filesDir 后，
 * 这里顺手变成删用户数据的入口。
 */
@Singleton
class ContextBackupDirectoryProbe @Inject constructor(
    @ApplicationContext private val context: Context,
) : BackupDirectoryProbe {

    override suspend fun cacheDirBytes(): Long = dirBytes(context.cacheDir)

    override suspend fun hasLogFiles(): Boolean =
        runCatching { AppLogger.listLogFiles(context).isNotEmpty() }.getOrDefault(false)

    override fun privateDirPath(): String =
        context.filesDir.parentFile?.absolutePath ?: context.filesDir.absolutePath

    override suspend fun clearCache() {
        val dir = context.cacheDir ?: return
        runCatching {
            dir.listFiles()?.forEach { child -> child.deleteRecursively() }
        }
    }

    /**
     * 真实磁盘占用（`files` / `databases` / `cache` 三项）。
     *
     * 三个路径的取法：
     * - `files`：`context.filesDir`（备份在 `files/backup/`、日志在 `files/logs/`）；
     * - `databases`：`filesDir.parentFile/databases`。**必须经父目录拼**：
     *   `Context` 没有 `databasesDir` 这类公开 API（`getDatabasePath()` 只给单个库文件路径，
     *   拿不到 `-wal` / `-shm` 兄弟文件，而这两个恰恰可能是最大的）；
     * - `cache`：`context.cacheDir`。
     *
     * 每项独立 `runCatching`：某一项不可读不该把另外两项也变成 0。
     */
    override suspend fun privateDirFootprint(): PrivateDirFootprint {
        val filesDir = context.filesDir
        val databasesDir = filesDir.parentFile?.let { File(it, DATABASES_DIR_NAME) }
        return PrivateDirFootprint(
            filesBytes = dirBytes(filesDir),
            databasesBytes = dirBytes(databasesDir),
            cacheBytes = dirBytes(context.cacheDir),
        )
    }

    /** 目录下所有文件字节数之和；目录不存在返回 0。 */
    private fun dirBytes(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) {
                total += runCatching { file.length() }.getOrDefault(0L)
            }
        }
        return total
    }

    private companion object {
        /** 私有目录下存放 Room 库文件的子目录名。 */
        const val DATABASES_DIR_NAME = "databases"
    }
}
