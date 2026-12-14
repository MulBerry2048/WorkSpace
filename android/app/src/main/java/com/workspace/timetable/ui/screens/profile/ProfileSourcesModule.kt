package com.workspace.timetable.ui.screens.profile

import dagger.Binds
import dagger.Module
import dagger.Provides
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
 * ## 为什么 `@Binds` 在 `abstract class`、`@Provides` 在 `object`
 *
 * - `@Binds` 是**抽象方法**，只能写在 `abstract class`（或 interface）里；
 * - `@Provides` 需要方法体，写在 `object`（或 `abstract class` 的 `companion object`）里。
 *
 * 两个 Module 都 `@InstallIn(SingletonComponent::class)`，因此都进入应用级依赖图。
 *
 * ## 三个 NoOp 绑定是「显式降级」，不是假数据
 *
 * [NoOpAppearanceSystemProbe] / [NoOpAppearanceApplier] / [NoOpBackupDirectoryProbe]
 * 返回的都是「未知时最保守的那一侧」或「什么也不做」，**不伪造任何数值**。
 * 它们存在的意义是把「没有真实实现」这件事变成**类型系统里的一个实体**：
 * 可 grep、可断言、可在装配层一次性替换，而不是靠 `?: default` 把缺失藏起来。
 *
 * ★ 已知限制：注入 `NoOpAppearanceApplier` 时，外观三项写入成功落库但界面不会立刻变化。
 *   接上 `ui/tokens/WorkspaceTheme.kt` 的真实 `AppearanceApplier` 后替换本绑定即可。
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
     * 文件系统探针：**真实实现**（D3/D4 接线的一部分）。
     *
     * 曾经的绑定是 [NoOpBackupDirectoryProbe]（恒 0 B / 无日志 / 空路径），后果是数据管理页
     * 的「占用空间」「缓存」「备份文件位置」三处恒显示 0 与空串，
     * 且「导出日志」行因为 `hasLogs=false` **永远禁用**——三处都是用户可见的假象。
     *
     * [ContextBackupDirectoryProbe] 带 `@Inject constructor(@ApplicationContext context)`，
     * 是可注入的具体类型，所以用 `@Binds`。（`@Binds` 是抽象方法，只能写在
     * `abstract class` 里，不能写进下面的 `object`。）
     */
    @Binds
    @Singleton
    abstract fun bindBackupDirectoryProbe(impl: ContextBackupDirectoryProbe): BackupDirectoryProbe
}

/**
 * 六、两个外观探针的 NoOp 绑定。
 *
 * 单独成 `object` Module 的原因见 [ProfileSourcesModule] 的 KDoc。
 *
 * 注意：`@Binds` **不能**用来绑 `object` 单例——`@Binds` 要求参数是「可注入的具体类型实例」，
 * 而 `object` 没有公开构造器。所以这两个必须用 `@Provides` 手写返回。
 *
 * 本 Module 原来还提供 `BackupDirectoryProbe` 的 NoOp 绑定，D3/D4 接线时已换成
 * [ContextBackupDirectoryProbe] 的真实绑定（见 [ProfileSourcesModule.bindBackupDirectoryProbe]）。
 */
@Module
@InstallIn(SingletonComponent::class)
object ProfileNoOpModule {

    /** 系统深色/窄屏探针；拿到真实 `Configuration` 后替换这一条。 */
    @Provides
    @Singleton
    fun provideAppearanceSystemProbe(): AppearanceSystemProbe = NoOpAppearanceSystemProbe

    /** 外观三项立即生效入口；接上 `WorkspaceTheme` 后替换这一条。 */
    @Provides
    @Singleton
    fun provideAppearanceApplier(): AppearanceApplier = NoOpAppearanceApplier
}
