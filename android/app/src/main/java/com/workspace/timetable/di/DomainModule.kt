package com.workspace.timetable.di

import com.workspace.timetable.domain.repository.PlanRepository
import com.workspace.timetable.domain.repository.ProjectRepository
import com.workspace.timetable.domain.repository.ReminderRegistryRepository
import com.workspace.timetable.domain.repository.SettingsRepository
import com.workspace.timetable.domain.repository.TimetableConfigRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.repository.TodoRepository
import com.workspace.timetable.domain.repository.TransactionRunner
import com.workspace.timetable.domain.repository.impl.PlanRepositoryImpl
import com.workspace.timetable.domain.repository.impl.ProjectRepositoryImpl
import com.workspace.timetable.domain.repository.impl.ReminderRegistryRepositoryImpl
import com.workspace.timetable.domain.repository.impl.SettingsRepositoryImpl
import com.workspace.timetable.domain.repository.impl.TimetableConfigRepositoryImpl
import com.workspace.timetable.domain.repository.impl.TimetableRepositoryImpl
import com.workspace.timetable.domain.repository.impl.TodoRepositoryImpl
import com.workspace.timetable.system.backup.AutoBackupRunnerImpl
import com.workspace.timetable.system.backup.BackupRepository
import com.workspace.timetable.system.reminder.ReminderAlarmCanceller
import com.workspace.timetable.system.worker.AutoBackupRunner
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * domain 层注入（B1）。
 *
 * 只做两件事：
 * 1. 把 7 个 Repository 抽象绑定到 `domain/repository/impl/` 的实现；
 * 2. 提供 [TransactionRunner] 的绑定（实现是 `di/RoomTransactionRunner`）。
 *
 * ### 分层边界
 * 本文件位于 `di/`，可以 import data 层；`domain/` 下的**纯逻辑包**零 DAO 依赖，
 * 因此纯逻辑可脱离 Android 独立编译与断言（已用 190 条断言验证）。
 *
 * ### 时间来源
 * 仓储实现的时间来源统一用 [System::currentTimeMillis]，通过构造参数注入以便断言；
 * 这里用 `@Provides` 提供 `() -> Long`，避免每个实现各自调系统时钟
 * （50 源码依据第 36 条：时间来源必须注入、时区取系统默认）。
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class DomainModule {

    // ───────────────────────────────────────────── Repository 绑定

    @Binds
    @Singleton
    abstract fun bindTimetableRepository(impl: TimetableRepositoryImpl): TimetableRepository

    @Binds
    @Singleton
    abstract fun bindTimetableConfigRepository(
        impl: TimetableConfigRepositoryImpl,
    ): TimetableConfigRepository

    @Binds
    @Singleton
    abstract fun bindPlanRepository(impl: PlanRepositoryImpl): PlanRepository

    @Binds
    @Singleton
    abstract fun bindTodoRepository(impl: TodoRepositoryImpl): TodoRepository

    @Binds
    @Singleton
    abstract fun bindProjectRepository(impl: ProjectRepositoryImpl): ProjectRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindReminderRegistryRepository(
        impl: ReminderRegistryRepositoryImpl,
    ): ReminderRegistryRepository

    @Binds
    @Singleton
    abstract fun bindTransactionRunner(impl: RoomTransactionRunner): TransactionRunner

    /**
     * 自动备份执行入口。
     *
     * 绑定 `system/backup` 的真实实现 [AutoBackupRunnerImpl]，它把
     * [com.workspace.timetable.system.backup.BackupRepository.autoBackup]（`BackupRepository.kt:627`）
     * 接进每日维护任务：私有目录 `filesDir/backup`、保留最近 7 份、按文件名倒序裁剪（51 §4.8）。
     *
     * ### 这里曾经绑的是占位实现（已修复的「孤儿接线」第 4 类）
     * 此前绑的是 `NoopAutoBackupRunner`，它恒返回失败。后果是：每日维护任务照常运行、
     * 日志无异常，但**自动备份从未真正执行**，用户以为有 7 份滚动备份、实际一份都没有。
     * 这类缺陷不报错、不崩溃、不影响界面，只在「真正要恢复数据」时才暴露。
     *
     * `NoopAutoBackupRunner` 保留（标 `@Deprecated`）而不是删除：它仍是「备份模块不可用时的
     * 可诊断兜底」，单测与 `@Preview` 场景也用得上；直接删会让 diff 变大且可能打断他人引用。
     */
    @Binds
    @Singleton
    abstract fun bindAutoBackupRunner(impl: AutoBackupRunnerImpl): AutoBackupRunner

    /**
     * 「取消全部系统闹钟」端口在提醒侧的实现（51 §3.2 第 11 步）。
     *
     * 端口由 `system/backup/BackupRepository` 定义、由本模块提供实现，
     * 使备份模块不依赖提醒调度器，两个模块可各自编译。
     *
     * 顺序硬约束：恢复与清空路径必须**先取消闹钟、再清空注册表**。
     */
    @Binds
    @Singleton
    abstract fun bindAlarmCanceller(
        impl: ReminderAlarmCanceller,
    ): BackupRepository.AlarmCanceller

    /** 时间来源：仓储实现的 `clock: () -> Long` 由此提供，测试可替换为固定时刻。 */
    companion object {
        @Provides
        fun provideClock(): () -> Long = System::currentTimeMillis
    }
}
