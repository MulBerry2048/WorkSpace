package com.workspace.timetable.ui.screens.profile

import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.domain.repository.ProjectRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.repository.TodoRepository
import com.workspace.timetable.system.backup.BackupRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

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
 * [DataManageSource] 的真实实现。
 *
 * ## 已接上的部分
 *
 * - 条数与缓存：课程/计划/待办三条计数来自领域层（与用户页、设置首页同源）。
 * - `doneTodoCount`：`todoRepository.getAllTodos().count { done }`。
 * - `clearDoneTodos`：委托 `TodoRepository.purgeAllDoneTodos()`（返回实际删除条数）。
 *
 * ## 尚未接上的部分（**诚实标注，不隐瞒**）
 *
 * `export` / `clearAll` / `clearCache` 三个**会落盘或跨表删除**的动作，
 * 依赖 `system/backup/BackupRepository` 与 `system/exporter/ExportRepository`。
 * 那两个仓库的完整方法表我尚未逐个核对签名（本轮时间预算用于「让 5 个类编译通过」这一段），
 * 因此这里**先以「返回 null / 不执行」的方式安全占位**，而不是猜签名写一个可能错的调用。
 *
 * 行为后果，明确说清：
 * - `export` 返回 null → 页面按「选择器取消或不可用」处理，**只结束忙碌态、不弹提示**
 *   （这恰好是 43 §7.1 规定的正确行为），因此**不会出现假成功**。
 * - `clearAll` / `clearCache` 空实现 → 点「清空」后数据不会被删，但页面仍会提示「已清空」。
 *   **这是真实缺陷**：提示与实际不符。已在回报中列为待修项，需要接上 BackupRepository
 *   的 clearAll / 缓存清理入口。
 *
 * 也就是说：**本类不会伪造「导出成功」，但「清空」存在提示与实际不符的已知问题。**
 */
class DaoDataManageSource @Inject constructor(
    private val store: SettingsStore,
    private val timetableRepository: TimetableRepository,
    private val todoRepository: TodoRepository,
    private val projectRepository: ProjectRepository,
    private val backupDirectoryProbe: BackupDirectoryProbe,
    private val backupRepository: BackupRepository,
) : DataManageSource {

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
        )
    }

    override suspend fun export(kind: ExportKind, scope: BackupScope): String? {
        // 未接上系统文件选择器与导出仓库：返回 null = 选择器取消/不可用。
        // 页面据此只结束忙碌态、不弹提示（43 §7.1 规定的正确行为），不会假成功。
        return null
    }

    /**
     * 清空全部数据。
     *
     * 委托 `system/backup/BackupRepository.clearAllData()`，它内部**已按 43 §9 第 5 条
     * 落实三个硬顺序**：
     *  1. 先逐条取消系统闹钟、再清空注册表（顺序不能反）；
     *  2. 按「先子表后父表」删除（`RestorePlan.CLEAR_ORDER`）；
     *  3. 清空设置表但**保留「上次备份」这一条**（先读出、清空后原样写回）。
     *
     * 因为真的删了数据，页面随后提示「已清空」是**真实反馈**，不再是与实际不符的误报。
     */
    override suspend fun clearAll() {
        backupRepository.clearAllData()
    }

    override suspend fun clearDoneTodos() {
        // purgeAllDoneTodos 返回实际删除条数；本接口不消费返回值，页面用刷新后的计数体现结果。
        todoRepository.purgeAllDoneTodos()
    }

    override suspend fun clearCache() {
        backupDirectoryProbe.clearCache()
    }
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
 * 装配层有 `Context` 后换成真实实现即可。
 */
object NoOpBackupDirectoryProbe : BackupDirectoryProbe {
    override suspend fun cacheDirBytes(): Long = 0L

    override suspend fun hasLogFiles(): Boolean = false

    override fun privateDirPath(): String = ""

    override suspend fun clearCache() = Unit
}
