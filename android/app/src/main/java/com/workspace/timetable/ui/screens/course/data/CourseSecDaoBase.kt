package com.workspace.timetable.ui.screens.course.data

import android.content.Context
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.domain.repository.SettingsRepository
import com.workspace.timetable.domain.repository.TimetableConfigRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * 课表簇 Dao 实现的**共享依赖容器**。
 *
 * 为什么单独抽一个基类：8 个 Dao 实现（课程编辑 / 课表设置 / 时间表列表 / 时间表编辑 /
 * 课程清单 / 节假日 / 导入 / 学校列表）读的是同一套 4 个依赖，逐个 `@Inject constructor`
 * 会让 8 个类各写一遍构造参数与入口点，重复且容易漏。
 *
 * 分层硬约束：本类只依赖 `domain.repository.*` 与 `data.settings.SettingsStore`，
 * **不 import DAO / AppDatabase**（页面层不得绕过领域层直接查表）。
 *
 * ## 第 1 轮状态（骨架轮）
 *
 * 本轮 8 个 Dao 的读方法返回**文档规定的空值**（空列表 / 0 / null），写方法返回
 * **规格定义为 no-op 的安全值**。目的只有两个：
 * 1. **不再走 Fake** —— 空态是「真实的空」，符合「清库后应空态」的判据；
 * 2. **保持编译绿** —— 后续逐轮把每个类的 SQL 填实，每次只动 1 个类、每次单独提交。
 *
 * 每个类的方法 KDoc 已写明「**该读哪个 Repository 的哪个方法**」，验收时逐个核对即可。
 */
abstract class CourseSecDaoBase(
    protected val timetableRepo: TimetableRepository,
    protected val configRepo: TimetableConfigRepository,
    protected val settingsStore: SettingsStore,
    protected val settingsRepo: SettingsRepository,
)

/**
 * Hilt 入口点：**只暴露 Repository 与 SettingsStore，不暴露 DAO / AppDatabase**。
 *
 * 与 eng-d1 的 `TimetableDiEntryPoint`、eng-f 的 `TodoDiEntryPoint` 同构。
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface CourseSecDiEntryPoint {
    fun timetableRepository(): TimetableRepository
    fun timetableConfigRepository(): TimetableConfigRepository
    fun settingsStore(): SettingsStore
    fun settingsRepository(): SettingsRepository

    /**
     * 数据管理页数据面（D63）。
     *
     * 导入页的「从备份导入」要用它：`.bak` 的读取、元信息预览、三种模式恢复
     * 与失败回滚**全都已在 `BackupRepository` / `RestorePlan` 里实现**，
     * 数据管理页就是走 `DataManageSource` 这条路。
     *
     * 不在这里 import `DaoDataManageSource`（实现类）：本入口点只暴露**接口**，
     * 实现留在 Hilt 图里由 `ProfileSourcesModule` 的 `@Binds` 绑定 ——
     * 与 `ProfileSourcesEntryPoint` 同一条规矩（`ui/` 下不得直接依赖具体实现）。
     */
    fun dataManageSource(): com.workspace.timetable.ui.screens.profile.DataManageSource
}

/**
 * 进程内单例持有者：避免每页各建一套 Dao（同一模式见 `CourseTableDataSourceHolder` /
 * `TodoPortHolder`）。
 *
 * 用法：`CourseSecRepos.of(context)` 拿到一个 [CourseSecRepos] 聚合体，
 * 8 个页面各取自己那一个 DataPort。**同一页面重组不会重建**（调用方必须用 `remember(context)`）。
 */
class CourseSecRepos private constructor(
    val courseEdit: DaoCourseEditRepo,
    val courseSettings: DaoCourseSettingsRepo,
    val timetableList: DaoTimetableListRepo,
    val timetableEdit: DaoTimetableEditRepo,
    val courseList: DaoCourseListRepo,
    val holiday: DaoHolidayRepo,
    val import: DaoImportRepo,
    val eduSchool: DaoEduSchoolRepo,
    /** 教务四步流程（D70）：网络 + 解析 + 判重 + 写库。 */
    val eduImport: DaoEduImportRepo,
) {
    companion object {

        @Volatile
        private var instance: CourseSecRepos? = null

        fun of(context: Context): CourseSecRepos =
            instance ?: synchronized(this) {
                instance ?: build(context).also { instance = it }
            }

        private fun build(context: Context): CourseSecRepos {
            val entry = EntryPointAccessors.fromApplication(
                context.applicationContext,
                CourseSecDiEntryPoint::class.java,
            )
            val timetableRepo = entry.timetableRepository()
            val configRepo = entry.timetableConfigRepository()
            val settingsStore = entry.settingsStore()
            val settingsRepo = entry.settingsRepository()
            return CourseSecRepos(
                courseEdit = DaoCourseEditRepo(timetableRepo, configRepo, settingsStore, settingsRepo),
                courseSettings = DaoCourseSettingsRepo(timetableRepo, configRepo, settingsStore, settingsRepo),
                timetableList = DaoTimetableListRepo(timetableRepo, configRepo, settingsStore, settingsRepo),
                timetableEdit = DaoTimetableEditRepo(timetableRepo, configRepo, settingsStore, settingsRepo),
                courseList = DaoCourseListRepo(timetableRepo, configRepo, settingsStore, settingsRepo),
                holiday = DaoHolidayRepo(timetableRepo, configRepo, settingsStore, settingsRepo),
                // D63：导入页的备份恢复走已有的 DataManageSource（BackupRepository /
                // RestorePlan 全在里面），不在导入侧重写一份 .bak 读写。
                import = DaoImportRepo(
                    timetableRepo,
                    configRepo,
                    settingsStore,
                    settingsRepo,
                    dataManage = entry.dataManageSource(),
                ),
                eduSchool = DaoEduSchoolRepo(timetableRepo, configRepo, settingsStore, settingsRepo),
                eduImport = DaoEduImportRepo(timetableRepo),
            )
        }
    }
}
