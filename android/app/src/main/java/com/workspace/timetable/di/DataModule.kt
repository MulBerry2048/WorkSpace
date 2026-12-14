package com.workspace.timetable.di

import android.content.Context
import androidx.room.Room
import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.data.db.AppDatabase
import com.workspace.timetable.data.db.AppSeed
import com.workspace.timetable.data.db.Migrations
import com.workspace.timetable.data.db.dao.CourseExceptionDao
import com.workspace.timetable.data.db.dao.DeliverableDao
import com.workspace.timetable.data.db.dao.HolidayDao
import com.workspace.timetable.data.db.dao.PeriodDao
import com.workspace.timetable.data.db.dao.PlanDao
import com.workspace.timetable.data.db.dao.ProjectDao
import com.workspace.timetable.data.db.dao.ReminderRegistryDao
import com.workspace.timetable.data.db.dao.SettingDao
import com.workspace.timetable.data.db.dao.TimetableDao
import com.workspace.timetable.data.db.dao.TodoDao
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.ui.startup.StartupCoordinator
import com.workspace.timetable.ui.startup.StartupStateHolder
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 数据层注入（D5）。
 *
 * 只负责**数据层**的提供：数据库、10 个 DAO、设置存储、启动状态。
 * domain 层的 Repository 注入点归 eng-b（`di/DomainModule.kt`），不在这里。
 *
 * ### 单库单实例
 * 数据库以 `@Singleton` 提供，进程内只有一个实例（03 §1.1：单进程、单实例、协程挂起调用）。
 *
 * ### 三条构造约束
 * 1. **不挂破坏性重建**：只注册 7 段迁移，**不许** `.fallbackToDestructiveMigration()`。
 *    删库重建会在升级时清空用户的课程与待办且不可恢复（03 §11.7 第 2 条）。
 * 2. **外键显式打开**：走 [AppDatabase.Callback] 的 `onCreate` / `onOpen` 里 `execSQL`，
 *    不用 `@Query`（Room 查询接口不接受 PRAGMA）。
 * 3. **建库回调只种设置项**，不预置课表（03 §11.7 第 18 条）。
 */
@Module
@InstallIn(SingletonComponent::class)
object DataModule {

    /** 应用数据库：单例，14 表 v8，7 段迁移，导出 schema。 */
    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.DB_NAME)
            // 7 段迁移逐条注册，一条不缺
            .addMigrations(*Migrations.ALL)
            // 建库种出厂设置 + 每次打开库开外键
            .addCallback(
                AppDatabase.Callback(
                    seedSettings = { db -> AppSeed.seed(db) },
                ),
            )
            // 注：**不调用** fallbackToDestructiveMigration()
            .build()

    // ───────────────────────────────────────────── 10 个 DAO

    @Provides
    fun provideTimetableDao(db: AppDatabase): TimetableDao = db.timetableDao()

    @Provides
    fun providePlanDao(db: AppDatabase): PlanDao = db.planDao()

    @Provides
    fun provideProjectDao(db: AppDatabase): ProjectDao = db.projectDao()

    @Provides
    fun provideTodoDao(db: AppDatabase): TodoDao = db.todoDao()

    @Provides
    fun provideDeliverableDao(db: AppDatabase): DeliverableDao = db.deliverableDao()

    @Provides
    fun provideSettingDao(db: AppDatabase): SettingDao = db.settingDao()

    @Provides
    fun provideReminderRegistryDao(db: AppDatabase): ReminderRegistryDao = db.reminderRegistryDao()

    @Provides
    fun provideHolidayDao(db: AppDatabase): HolidayDao = db.holidayDao()

    @Provides
    fun providePeriodDao(db: AppDatabase): PeriodDao = db.periodDao()

    @Provides
    fun provideCourseExceptionDao(db: AppDatabase): CourseExceptionDao = db.courseExceptionDao()

    // ───────────────────────────────────────────── 设置与启动状态

    /** 设置存储：全部设置读写的唯一入口（写走 INSERT OR REPLACE + 写后 SELECT 核对）。 */
    @Provides
    @Singleton
    fun provideSettingsStore(settingDao: SettingDao): SettingsStore = SettingsStore(settingDao)

    /** 启动状态：数据库打开成败的收口处，供启动错误页读取。 */
    @Provides
    @Singleton
    fun provideStartupStateHolder(): StartupStateHolder = StartupStateHolder()

    /** 启动协调器：把库打开结果落成启动状态。 */
    @Provides
    @Singleton
    fun provideStartupCoordinator(holder: StartupStateHolder): StartupCoordinator =
        StartupCoordinator(holder)

    /** 数据库版本文案，供「关于」页与启动错误页共用（不查库，取编译期常量）。 */
    @Provides
    fun provideDbVersionText(): String = "v${AppInfo.DB_VERSION}"
}
