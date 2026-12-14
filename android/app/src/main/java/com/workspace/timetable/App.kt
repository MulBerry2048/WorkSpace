package com.workspace.timetable

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.core.log.AppLogger
import com.workspace.timetable.core.log.installCrashHandler
import com.workspace.timetable.system.reminder.ReminderBootstrap
import com.workspace.timetable.system.worker.MaintenanceScheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

/**
 * 应用入口。
 *
 * 只做四件事，不含任何业务逻辑：
 * 1. **挂全局未捕获异常兜底**：崩溃栈落本机文件供「导出日志」带走，
 *    然后把异常交回默认处理器（**不吞崩溃**，吞掉会让进程停在未定义状态）；
 * 2. **写一条启动日志**：带完整版本串与库版本，供排查「用户报的版本与真实库对不上」这类问题；
 * 3. **排一次每日维护任务**：提醒补排 + 软删清理 + 自动备份共用它（51 §2.2）；
 * 4. Hilt 组件挂载（`@HiltAndroidApp`）与 WorkManager 的 [Configuration]。
 *
 * 业务规则归 domain 层、数据访问归 data 层、界面归 ui 层，这里一概不碰。
 *
 * WorkManager 必须由 [HiltWorkerFactory] 建，否则 `@HiltWorker` 的 Worker 拿不到依赖，
 * 届时它会在运行时静默失败，提醒补排与软删清理一起停摆——这类失败没有崩溃栈，最难发现。
 */
@HiltAndroidApp
class App : Application(), Configuration.Provider {

    /**
     * Hilt 提供的 Worker 工厂。
     *
     * 用 `@Inject` 字段注入而不是构造器参数：Application 实例由系统创建，
     * 构造器注入不可用，Hilt 会在 `super.onCreate()` 之后完成字段注入。
     */
    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    /**
     * 提醒注册表的「数据已恢复」订阅者（43 §6.5 L470）。
     *
     * 用 `@Inject` 字段注入的理由同 [workerFactory]：Application 由系统创建，
     * 构造器注入不可用。
     */
    @Inject
    lateinit var reminderBootstrap: ReminderBootstrap

    /**
     * WorkManager 配置。
     *
     * 关键点：Manifest 里必须把 `androidx.startup` 的 `WorkManagerInitializer`
     * 用 `tools:node="remove"` 去掉，否则默认初始化器会先用「无工厂」的配置建好
     * WorkManager，本方法就再也不会被调用，`@HiltWorker` 的 Worker 会因无法构造而失败。
     */
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(android.util.Log.INFO)
            .build()

    override fun onCreate() {
        super.onCreate()

        // ① 崩溃兜底：先装，保证后面任何一步出问题都能留下证据
        installCrashHandler(this)

        // ② Hilt 注入完成后记一条：证明 @HiltAndroidApp 真的起来了，
        //    而不是「Application 被系统创建了但 Hilt 组件没挂上」。
        runCatching { workerFactory }.onSuccess {
            android.util.Log.i(LOG_TAG, "HILT_OK")
            android.util.Log.i(LOG_TAG, "WM_INIT_OK")
        }.onFailure {
            android.util.Log.e(LOG_TAG, "HILT_FAILED", it)
        }

        // ③ 启动日志：版本串与库版本同源取自 AppInfo，不写字面量
        AppLogger.i(
            this,
            "APP_START version=${AppInfo.VERSION_FULL} " +
                "versionName=${AppInfo.VERSION_NAME} " +
                "dbVersion=${AppInfo.DB_VERSION} " +
                "stage=${AppInfo.BUILD_STAGE} " +
                "buildTime=${AppInfo.BUILD_TIME} " +
                "git=${AppInfo.GIT_HASH}",
        )

        // ④ 每日维护任务排期（51 §2.2「应用每次启动时排一次」）。
        //    内部用 ExistingPeriodicWorkPolicy.KEEP 保留已有排期，不会重置倒计时，
        //    所以每次启动都调是安全的；失败也不能拦住启动。
        //
        //    这条链路**没有任何 UI 反馈**：排期成功或失败，界面完全一样。
        //    因此必须各打一条可 grep 的日志，否则「维护任务没排上」会静默存在到验收阶段。
        runCatching { MaintenanceScheduler.schedule(this) }
            .onSuccess { android.util.Log.i(LOG_TAG, "MAINTENANCE_SCHEDULED ok") }
            .onFailure { t ->
                android.util.Log.e(LOG_TAG, "MAINTENANCE_SCHEDULED failed", t)
                AppLogger.w(this, "MAINTENANCE_SCHEDULE_FAILED", t)
            }

        // ⑤ 「数据已恢复」订阅（43 §6.5 L470 / §8.3 L565）。
        //    提醒注册表不跟任何页面走，必须在应用启动时把订阅拉起来：
        //    用户在数据管理页恢复后可能立刻离开应用，那时没有任何页面在收集事件，
        //    靠页面订阅会让闹钟一直不重建（最长到下一天维护任务）。
        //    失败不能拦启动：提醒模块不可用时，界面仍应可用。
        runCatching { reminderBootstrap.start() }
            .onSuccess { android.util.Log.i(LOG_TAG, "REMINDER_BOOTSTRAP ok") }
            .onFailure { t ->
                android.util.Log.e(LOG_TAG, "REMINDER_BOOTSTRAP failed", t)
                AppLogger.w(this, "REMINDER_BOOTSTRAP_FAILED", t)
            }
    }

    companion object {
        /** 全项目统一的 logcat tag，与 `AppDatabase.LOG_TAG` 同值。 */
        const val LOG_TAG: String = "WorkSpace"
    }
}
