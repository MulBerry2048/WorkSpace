package com.workspace.timetable.ui.screens.profile

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 用户与系统簇 6 个数据面的 Hilt 绑定。
 *
 * ## 为什么这个 Module 不放在 `di/` 目录
 *
 * `di/` 目前只收**跨模块、跨归属**的绑定（`DataModule` 提供 DAO 与 `SettingsStore`，
 * `DomainModule` 绑定 7 个 Repository）。本 Module 绑定的是
 * `ui/screens/profile/` 自己定义的 6 个数据面接口，它们**只被本簇的 7 个页面使用**，
 * 没有任何其它包依赖。放在拥有者包内符合「谁定义接口、谁提供绑定」的归属原则，
 * 也避免 `di/` 变成一个收纳全工程所有页面的杂物间。
 *
 * 若将来出现第二个包要用这 6 个接口，届时整体迁到 `di/` 即可（本文件可整份移动，无耦合）。
 *
 * ## 为什么全部用 `@Binds`、不再有第二个 `object` Module
 *
 * - `@Binds` 是**抽象方法**，只能写在 `abstract class`（或 interface）里；
 * - 原来那两个外观探针用 `@Provides` 写在 `object ProfileNoOpModule` 里，
 *   唯一原因是 `@Binds` 不能绑 `object` 单例。换成带 `@Inject constructor` 的
 *   具体类之后这个限制消失，`object` Module 已整体删除——依赖图里只剩一个 Module，
 *   「这些绑定在哪儿」只有一个答案。
 *
 * 本 Module `@InstallIn(SingletonComponent::class)`，进入应用级依赖图。
 *
 * ## 三个 NoOp 绑定已全部换成真实现（B1/B2 修复）
 *
 * 本 Module 原有三个「显式降级」的空壳绑定，现已**逐一接上真实现**，
 * 对应的 NoOp 类也已从 `ProfileDaoSources.kt` **删除**（不保留「已不再绑定」的死代码）：
 *
 * | 原空壳 | 现实现 | 换了之后的用户可见变化 |
 * |---|---|---|
 * | `NoOpAppearanceSystemProbe` | [ContextAppearanceSystemProbe] | 「跟随系统（当前深色/浅色）」文案与屏宽判据不再是恒浅色/恒非窄屏 |
 * | `NoOpAppearanceApplier` | [RuntimeAppearanceApplier] | 三档主题/字号/振动**拨动即生效**，不再「写库成功但界面不动」 |
 * | `NoOpBackupDirectoryProbe` | [ContextBackupDirectoryProbe] | 存储条与「备份文件位置」显示真实占用与真实路径（D3/D4 接线时已换） |
 *
 * ### 为什么可以删掉 NoOp 实现
 *
 * `NoOp*` 当初存在的理由写在旧注释里：「保留它是为了 `@Preview` 与单测能构造一个
 * 什么都不做的探针」。核对后确认这条理由**不成立**：
 * - `@Preview` 用的是各页面文件末尾的 `Fake*`（`FakeAppearanceSource` / `FakeDataManageSource` /
 *   `FakeProfileSettings`），**没有一个预览用到这三个 NoOp**；
 * - `src/test` 下 6 个测试类没有任何一个构造它们（grep `NoOp` 零命中）。
 *
 * 所以它们在被替换后就是纯死代码，留着只会让后来者以为「还有一处降级没修」。
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class ProfileSourcesModule {

    /** 设置读写：4 个页面（用户页/设置首页/外观/数据管理）共用同一实现。 */
    @Binds
    @Singleton
    abstract fun bindProfileSettings(impl: DaoProfileSettings): ProfileSettingsSource

    /** 用户页统计（六项数字）。 */
    @Binds
    @Singleton
    abstract fun bindProfileStats(impl: DaoProfileStats): ProfileStatsProvider

    /** 设置首页七行摘要。 */
    @Binds
    @Singleton
    abstract fun bindSettingsSummary(impl: DaoSettingsSummary): SettingsSummarySource

    /** 外观页事实与三项写入。 */
    @Binds
    @Singleton
    abstract fun bindAppearanceSource(impl: DaoAppearanceSource): AppearanceSource

    /** 数据管理页事实与四个动作。 */
    @Binds
    @Singleton
    abstract fun bindDataManageSource(impl: DaoDataManageSource): DataManageSource

    /**
     * 关于页事实。
     *
     * [AppInfoAboutSource] 带 `@Inject constructor()`（无参），所以这里用 `@Binds` 即可，
     * 不必再写 `@Provides`。它取的是 `core/AppInfo` 真值，不是假数据。
     */
    @Binds
    @Singleton
    abstract fun bindAboutSource(impl: AppInfoAboutSource): AboutSource

    /**
     * 文件系统探针：**真实实现**（D3/D4 接线时换掉，B2 复核确认已生效）。
     *
     * 原来的绑定是一个恒返回「0 B / 无日志 / 空路径」的空壳，后果是数据管理页
     * 的「占用空间」「缓存」「备份文件位置」三处恒显示 0 与空串，
     * 且「导出日志」行因为 `hasLogs=false` **永远禁用**——三处都是用户可见的假象。
     *
     * 空的实现已删除，现绑 [ContextBackupDirectoryProbe]（遍历 `cacheDir` 求和、
     * 查 `AppLogger.listLogFiles` 判有无日志、取 `filesDir.parentFile` 拼真实路径）。
     * 它带 `@Inject constructor(@ApplicationContext context)`，是可注入的具体类型，
     * 因此用 `@Binds`。
     */
    @Binds
    @Singleton
    abstract fun bindBackupDirectoryProbe(impl: ContextBackupDirectoryProbe): BackupDirectoryProbe

    /**
     * 系统深浅色/窄屏探针：**真实实现**（B1 修复）。
     *
     * 原绑定是 `NoOpAppearanceSystemProbe`（恒浅色、恒非窄屏）。后果是外观页在
     * 「跟随系统」档显示「跟随系统（当前浅色）」——系统深色时这句与用户眼前所见直接矛盾，
     * 且窄屏设备的页脚不会省掉 `WorkSpace ` 前缀（42 §2.5）。
     *
     * 实现只读 `resources.configuration`（与 `isSystemInDarkTheme()` 同一个 `uiMode` 来源），
     * 不产生 IO。
     */
    @Binds
    @Singleton
    abstract fun bindAppearanceSystemProbe(
        impl: ContextAppearanceSystemProbe,
    ): AppearanceSystemProbe

    /**
     * 外观三项「立即生效」入口：**真实实现**（B1 修复的核心一条）。
     *
     * 原绑定是 `NoOpAppearanceApplier`（三个方法全是 `Unit`）。后果就是本次要修的 B1：
     * 外观页选「始终深色」后 `app.themeMode=dark` 落库成功，但界面**完全不动**，
     * 冷启动也不动——因为没有任何人把那个值读出来参与渲染。
     *
     * [RuntimeAppearanceApplier] 把写入转给 `ui/tokens/AppearanceRuntime`
     * （主题/字号/振动的**唯一**状态源），`MainActivity` 订阅同一个 `StateFlow` 求值渲染。
     */
    @Binds
    @Singleton
    abstract fun bindAppearanceApplier(impl: RuntimeAppearanceApplier): AppearanceApplier
}
