package com.workspace.timetable.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.workspace.timetable.core.AppInfo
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
import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.CourseExceptionEntity
import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.HolidayEntity
import com.workspace.timetable.data.db.entity.PeriodEntity
import com.workspace.timetable.data.db.entity.PlanInstanceEntity
import com.workspace.timetable.data.db.entity.PlanRuleEntity
import com.workspace.timetable.data.db.entity.ProjectEntity
import com.workspace.timetable.data.db.entity.ProjectItemEntity
import com.workspace.timetable.data.db.entity.ReminderRegistryEntity
import com.workspace.timetable.data.db.entity.ScheduleEntity
import com.workspace.timetable.data.db.entity.SettingEntity
import com.workspace.timetable.data.db.entity.TimetableEntity
import com.workspace.timetable.data.db.entity.TodoEntity

/**
 * 应用数据库：14 个实体对应 14 张表，schema 版本 8。
 *
 * ### 三条硬约束（03 §11.7）
 * 1. **版本号同源转发**：`version = AppDatabase.DB_VERSION` 且 `DB_VERSION = AppInfo.DB_VERSION`，
 *    全项目只有 [AppInfo.DB_VERSION] 一处写 `8`。两处不等会让「关于」页向用户展示错误的库版本，
 *    用户报的版本号与真实库对不上，排查直接跑偏（03 §11.7 第 3 条）。
 *    该断言由 `AppDatabaseVersionTest` 钉住。
 * 2. **不得用破坏性重建代替迁移**：迁移逐版实现并全部注册，1→8 七段一条不缺。
 *    删库重建会在升级时清空用户的课程与待办且不可恢复。
 * 3. **外键必须显式打开**：不依赖默认值。重启与多进程下默认值不可靠，
 *    关闭外键会让级联与置空行为全部失效（03 §10.1 第 2 条）。
 *
 * ### 访问器数量的结论（回答「03 号 L1353 的十一个 DAO 访问器」）
 *
 * **本工程实现 10 个访问器，与 §6.1–§6.10 的 10 个业务 DAO 一一对应。**
 * L1353 的「十一个」无法在正文中复现：§6.1–§6.10 逐节只有 10 个 DAO 标题；
 * §6.11 是「计数与限量的截断规则」，不是 DAO；14 张表也只有一张 `setting` 表需要键值访问，
 * 无法拆出第 11 个独立接口。合理的推测是源码把 `course_exception` 的访问器与
 * 课表 DAO 的访问器分开计数时产生了 11 与 10 的口径差（§6.1 的「课表 DAO」在源码里
 * 实际只覆盖 timetable / schedule / course 三表，而 §6.10 的例外 DAO 是独立文件）。
 * 结论：**按 10 个实现**，回归到「一个业务 DAO 一个访问器」，不额外造空接口。
 */
@Database(
    entities = [
        TimetableEntity::class,
        ScheduleEntity::class,
        CourseEntity::class,
        PlanRuleEntity::class,
        PlanInstanceEntity::class,
        ProjectEntity::class,
        DeliverableEntity::class,
        TodoEntity::class,
        ProjectItemEntity::class,
        SettingEntity::class,
        ReminderRegistryEntity::class,
        HolidayEntity::class,
        PeriodEntity::class,
        CourseExceptionEntity::class,
    ],
    version = AppDatabase.DB_VERSION,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun timetableDao(): TimetableDao

    abstract fun planDao(): PlanDao

    abstract fun projectDao(): ProjectDao

    abstract fun todoDao(): TodoDao

    abstract fun deliverableDao(): DeliverableDao

    abstract fun settingDao(): SettingDao

    abstract fun reminderRegistryDao(): ReminderRegistryDao

    abstract fun holidayDao(): HolidayDao

    abstract fun periodDao(): PeriodDao

    abstract fun courseExceptionDao(): CourseExceptionDao

    companion object {
        /** 库名：反向转发 [AppInfo.DB_NAME]，全项目只有一处定义。 */
        const val DB_NAME: String = AppInfo.DB_NAME

        /**
         * schema 版本：同源转发 [AppInfo.DB_VERSION]，**不许在这里另写一个 8**。
         *
         * 两处不等时的后果：关于页展示错误库版本、迁移校验对不上导出 schema。
         */
        const val DB_VERSION: Int = AppInfo.DB_VERSION

        /** 迁移链的段数（1→2 至 7→8 共 7 段），供断言测试核对「一条不缺」。 */
        const val MIGRATION_SEGMENT_COUNT: Int = 7

        /**
         * 登记的表数（= `@Database(entities = [...])` 的数组长度）。
         *
         * 注解的 Retention 是 CLASS，运行时反射读不到，故用常量钉住：
         * 加表 / 删表时两处一起改，改漏会被 `AppDatabaseVersionTest` 抓住。
         */
        const val TABLE_COUNT: Int = 14

        /** 访问器数量（与 §6.1–§6.10 的 10 个业务 DAO 相等），供断言测试钉住。 */
        const val DAO_ACCESSOR_COUNT: Int = 10

        /**
         * 每次打开库执行的外键开关 SQL。
         *
         * **不能用 `@Query("PRAGMA ...")`**：Room 的查询接口不接受 PRAGMA，
         * 必须走 `RoomDatabase.Callback` 的 `onOpen` / `onCreate` 里 `db.execSQL`。
         */
        const val SQL_ENABLE_FOREIGN_KEYS: String = "PRAGMA foreign_keys = ON"

        /** 全项目统一的 logcat tag，供装机验证时一条命令筛出启动链路日志。 */
        const val LOG_TAG: String = "WorkSpace"
    }

    /**
     * 库回调：建库时种出厂设置，每次打开库开外键。
     *
     * `onCreate` **不预置课表**（03 §11.7 第 18 条）：预置会让用户永远看不到空态，
     * 也就没有入口知道自己该建课表。
     *
     * ### 为什么这里打 `DB_OPENED` / `FK_ENABLED` 两条日志
     *
     * 数据库打开与外键开关是**最典型的「没有 UI 的链路」**：编译能过、运行不崩、
     * 界面一切正常，但外键若真的没开，`ON DELETE CASCADE` 与 `SET NULL` 会全部失效，
     * 表现是「删了课表但节次还在」「删了工程但待办仍挂着」——这类问题在验收阶段极难发现。
     * 打一条可 `logcat | grep` 的日志，是把隐式行为变成可观测事实的最便宜手段。
     */
    class Callback(
        private val seedSettings: (SupportSQLiteDatabase) -> Unit,
        private val onOpened: (SupportSQLiteDatabase) -> Unit = {},
    ) : RoomDatabase.Callback() {

        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            // 建库当次也开外键：onOpen 对首次创建不保证先于业务读写
            db.execSQL(SQL_ENABLE_FOREIGN_KEYS)
            seedSettings(db)
            logOpened()
        }

        override fun onOpen(db: SupportSQLiteDatabase) {
            super.onOpen(db)
            db.execSQL(SQL_ENABLE_FOREIGN_KEYS)
            onOpened(db)
            logOpened()
        }

        /** 两条可 grep 的启动日志（tag 固定 `WorkSpace`，便于装机验证时一条命令筛出）。 */
        private fun logOpened() {
            // 日志失败绝不允许影响开库
            runCatching {
                android.util.Log.i(LOG_TAG, "DB_OPENED v$DB_VERSION")
                android.util.Log.i(LOG_TAG, "FK_ENABLED")
            }
        }
    }
}
