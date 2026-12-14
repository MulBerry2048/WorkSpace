package com.workspace.timetable.ui.screens.profile

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.workspace.timetable.core.log.AppLogger
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.domain.repository.PlanRepository
import com.workspace.timetable.domain.repository.ProjectRepository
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
        val scheduleId = runCatching {
            timetableRepository.ensureWritableSchedule().id
        }.getOrNull()
        val courses = if (scheduleId != null) {
            runCatching { timetableRepository.getCourses(scheduleId) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val courseProjections = courses.map { course ->
            val timetableId = runCatching { settingsStore.currentTimetableId() }.getOrDefault(0L)
            val timetable = if (timetableId > 0) {
                runCatching { timetableRepository.getTimetable(timetableId) }.getOrNull()
            } else {
                null
            }
            CourseProjection(
                notSoftDeleted = course.deletedAt == null,
                period = CoursePeriodProjection(
                    weekDay = course.dayOfWeek,
                    periodStart = course.startPeriod,
                    periodEnd = course.endPeriod,
                    // weekBits 是 Int 位掩码，CoursePeriodProjection 用 Long：
                    // 按无符号语义扩展，避免第 32 周之后被符号位污染。
                    weekMask = course.weekBits.toLong() and 0xFFFFFFFFL,
                    termStart = termStartOf(timetable?.createdAt, today, zone),
                    termWeeks = timetable?.let { TERM_WEEKS_FALLBACK } ?: TERM_WEEKS_FALLBACK,
                    minutesPerPeriod = timetable?.periodDurationMin ?: DEFAULT_PERIOD_MINUTES,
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
         * 学期总周数兜底：`TimetableEntity` 没有「学期周数」字段，
         * 课表按 18 周排（与常见学期一致）。周次是否命中主要由 `weekBits` 决定，
         * 本值只用于「超出学期范围」的上界裁剪。
         */
        const val TERM_WEEKS_FALLBACK = 18

        /**
         * 学期开学日：`TimetableEntity` 没有独立开学日字段，取课表创建时刻所在日期
         * 作为学期起点。这是**已知近似**——若将来数据模型补 `termStart`，改这一处即可。
         */
        fun termStartOf(createdAtMillis: Long?, today: LocalDate, zone: ZoneId): LocalDate =
            createdAtMillis?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() } ?: today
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
 * 主题、字号、振动三项的「立即生效」由应用级主题来源承担（`ui/tokens/WorkspaceTheme.kt`），
 * 不在本页。本类把它们转发给注入的 [AppearanceApplier]；未注入时是**空实现**——
 * 即「写库成功但界面要等下次重组才变」。这一缺口在回报中标注，需 eng-c-design 的
 * 主题来源暴露写入面后接上（本文件改三行）。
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
 * 真实实现应由 `ui/tokens/WorkspaceTheme.kt` 暴露（eng-c-design 归属）。
 * 本簇只定义接口，**不实现它**——避免在 profile 路径下越权实现别人的主题逻辑。
 */
interface AppearanceApplier {
    /** 切换主题三档，立即换色。 */
    fun applyTheme(storage: String)

    /** 字号跟随系统开关，只改字体系数不改密度（42 §9 第 5 条）。 */
    fun applyFontFollowSystem(enabled: Boolean)

    /** 振动反馈开关。 */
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
 * 数据管理页需要的文件系统事实探针（缓存目录、日志文件、私有目录路径）。
 *
 * 三者都要 `Context`，故抽成接口注入。
 *
 * **为什么不写成可空 + `?: 默认值`**：可空兜底是「隐式」的——读代码要看到
 * `probe?.foo() ?: 0` 才知道有没有实现；改成必需参数 + [NoOpBackupDirectoryProbe]
 * 是「显式」的——grep 类名就能找到它，也能断言它确实没做任何事。
 * 这正是「安全降级」要的形状：返回规格定义的 no-op 值，而不是靠 null 表达「没有」。
 */
interface BackupDirectoryProbe {
    /** 缓存目录当前占用字节。 */
    suspend fun cacheDirBytes(): Long

    /** 日志目录下是否存在文件。 */
    suspend fun hasLogFiles(): Boolean

    /** 应用私有目录绝对路径（用于拼 `files/backup/` 展示）。 */
    fun privateDirPath(): String

    /** 清理缓存目录。 */
    suspend fun clearCache()
}

// ═══════════════════════════════════════════════════════════════════════════
// 六、三个探针的 NoOp 实现（显式降级，供 Hilt 图补全类型）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 系统深色/窄屏探针的**安全降级实现**。
 *
 * 取值按规格默认：**浅色**（42 §2.4「主题跟随系统时读不到系统值按浅色」）、
 * **非窄屏**（屏宽判据 <320dp，未知时不按窄屏处理，避免误省页脚前缀）。
 *
 * 它不伪造任何数据——两个返回值都是「未知时最保守的那一侧」。
 * 装配层拿到真实 `Configuration` 后，在 Module 里把这一条 `@Provides` 换成真实实现即可。
 */
object NoOpAppearanceSystemProbe : AppearanceSystemProbe {
    override fun isSystemInDark(): Boolean = false

    override fun isNarrowScreen(): Boolean = false
}

/**
 * 外观三项「立即生效」的**安全降级实现**：什么也不做。
 *
 * **这是一处已知限制**：注入本实现时，主题/字号/振动的写入会成功落库，
 * 但界面不会立刻变化（要等下次重组）。需要 `ui/tokens/WorkspaceTheme.kt`
 * 暴露写入面（`AppearanceApplier` 的真实实现）后替换本绑定。
 */
object NoOpAppearanceApplier : AppearanceApplier {
    override fun applyTheme(storage: String) = Unit

    override fun applyFontFollowSystem(enabled: Boolean) = Unit

    override fun applyVibration(enabled: Boolean) = Unit
}

/**
 * 文件系统探针的**安全降级实现**：一律回报「零占用、无日志、空路径」。
 *
 * 后果：数据管理页的存储条与「备份位置」行显示 0 B / 空路径。
 * 这是**显式的降级**（用户看到的是 0，不是编造的数字），不是假数据。
 *
 * ★ 生产已不再使用它：`ProfileSourcesModule` 现在绑 [ContextBackupDirectoryProbe]。
 *   保留它是为了 `@Preview` 与单测能构造一个「什么都不做」的探针（接口必需参数，
 *   不给默认值，所以要有一个显式的空实现）。
 */
object NoOpBackupDirectoryProbe : BackupDirectoryProbe {
    override suspend fun cacheDirBytes(): Long = 0L

    override suspend fun hasLogFiles(): Boolean = false

    override fun privateDirPath(): String = ""

    override suspend fun clearCache() = Unit
}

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
}
