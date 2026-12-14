package com.workspace.timetable.ui.nav

import android.content.Context
import com.workspace.timetable.domain.event.EventBus
import com.workspace.timetable.ui.screens.profile.AboutSource
import com.workspace.timetable.ui.screens.profile.AppearanceSource
import com.workspace.timetable.ui.screens.profile.DataManageSource
import com.workspace.timetable.ui.screens.profile.ProfileSettingsSource
import com.workspace.timetable.ui.screens.profile.ProfileStatsProvider
import com.workspace.timetable.ui.screens.profile.SettingsSummarySource
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * 用户与系统簇 6 个数据面的装配入口（`ui/nav` 侧）。
 *
 * ## 为什么需要这个文件
 *
 * `ui/screens/profile/` 的 6 个页面把数据面写成了**函数参数的默认值**：
 * ```kotlin
 * settings: ProfileSettingsSource = remember { FakeProfileSettings() },
 * ```
 * 默认参数在 Kotlin 里不是「兜底」而是「生产实际使用的实现」——不传参就等于生产在用 Fake。
 * 所以 `ui/nav` 在 `ScreenBindings` 里**显式传真实实例**，让默认值永远不被使用。
 *
 * ## 为什么用 `@EntryPoint` 而不是 `hiltViewModel()`
 *
 * 与 eng-f 的 `TodoPortHolder`（`ui/screens/todo/TodoRouteEntry.kt`）**完全同构**：
 * 三个簇用同一种取实例的方式，后来者不用猜。相比 `hiltViewModel()` 的好处是
 * 不需要 `NavBackStackEntry` 作用域，也不会为「只取实例」多造一层 ViewModel。
 *
 * ## 只暴露 6 个接口，不暴露实现类与 DAO
 *
 * `arch-check.ps1` 断言 A：`ui/` 下任何 .kt 不得 import `data.db.dao` 或 `AppDatabase`。
 * 本文件只 import 6 个**数据面接口**（它们定义在 `ui/screens/profile/`，是页面自己的
 * 抽象，不是 DAO），因此合规。真实实现（`DaoProfileSettings` 等）留在 Hilt 图里，
 * 由 `ProfileSourcesModule` 的 `@Binds` 绑定，本文件不感知它们的存在。
 *
 * ## 缓存语义
 *
 * 6 个接口的实现都是 `@Singleton`（见 `ProfileSourcesModule`），所以进程内缓存一份
 * 引用即可；`@Volatile` + 双重检查是为了避免多线程首帧并发构建。
 */
/**
 * 6 个数据面的装配结果。
 *
 * **为什么是 `public` 而不是 `internal`**：`bindAllScreens` 是 public 函数（`WorkspaceApp`
 * 要调它，而 `WorkspaceApp` 本身是 public 的 Compose 入口），Kotlin 不允许 public 函数的
 * 参数类型是 internal（`Function 'public' exposes its 'internal' parameter type`）。
 * 与 todo 簇一致：`TodoDataPort` / `TodoRouteEntry` 也都是 public。
 */
data class ProfileSources(
    val profileSettings: ProfileSettingsSource,
    val profileStats: ProfileStatsProvider,
    val settingsSummary: SettingsSummarySource,
    val appearanceSource: AppearanceSource,
    val dataManageSource: DataManageSource,
    val aboutSource: AboutSource,
    /**
     * 「数据已恢复」事件总线（43 §6.5 L472）。
     *
     * 用户页统计卡订阅它；数据管理页恢复成功后由 `BackupRepository` 发出。
     * **放在这里而不是另开一个入口**：本对象已经是「用户与系统簇取真实实例的唯一入口」，
     * 再开一个 Holder 会让「这个页面的数据从哪儿来」有两个答案。
     */
    val eventBus: EventBus,
)

/**
 * Hilt 入口点：只暴露本簇需要的 6 个**数据面接口**。
 *
 * **不暴露 DAO、不暴露 `AppDatabase`、不暴露实现类**。
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface ProfileSourcesEntryPoint {
    fun profileSettings(): ProfileSettingsSource
    fun profileStats(): ProfileStatsProvider
    fun settingsSummary(): SettingsSummarySource
    fun appearanceSource(): AppearanceSource
    fun dataManageSource(): DataManageSource
    fun aboutSource(): AboutSource

    /** 「数据已恢复」事件总线（43 §6.5）。`EventBus` 是 `@Singleton`，这里只是取引用。 */
    fun eventBus(): EventBus
}

/**
 * 从 Application 上下文组装 6 个数据面（进程内缓存一份）。
 *
 * public 的原因同 [ProfileSources]：被 public 的 `WorkspaceApp` 调用。
 */
object ProfileSourcesHolder {

    @Volatile
    private var instance: ProfileSources? = null

    fun of(context: Context): ProfileSources =
        instance ?: synchronized(this) {
            instance ?: build(context).also { instance = it }
        }

    private fun build(context: Context): ProfileSources {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            ProfileSourcesEntryPoint::class.java,
        )
        return ProfileSources(
            profileSettings = entry.profileSettings(),
            profileStats = entry.profileStats(),
            settingsSummary = entry.settingsSummary(),
            appearanceSource = entry.appearanceSource(),
            dataManageSource = entry.dataManageSource(),
            aboutSource = entry.aboutSource(),
            eventBus = entry.eventBus(),
        )
    }
}
