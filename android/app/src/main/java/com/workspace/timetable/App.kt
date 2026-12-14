package com.workspace.timetable

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.core.log.AppLogger
import com.workspace.timetable.core.log.installCrashHandler
import com.workspace.timetable.data.db.entity.SettingKeys
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.system.reminder.ReminderBootstrap
import com.workspace.timetable.system.worker.MaintenanceScheduler
import com.workspace.timetable.ui.tokens.AppearanceRuntime
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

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
     * 外观三项的应用级状态源（42 §6.3 三级来源）。
     *
     * 本类负责层级 1 与层级 2：
     * - 层级 1（`onCreate` 同步、**早于任何 Activity**）：从同步缓存灌初值，定下首帧主题；
     * - 层级 2（`onCreate` 之后异步一次）：用设置表（库）纠正缓存与进程内状态。
     *
     * 层级 3（用户在本页改）由外观页经 `AppearanceApplier` 调用同一实例完成。
     */
    @Inject
    lateinit var appearanceRuntime: AppearanceRuntime

    /**
     * 读设置表用的存储（层级 2 的真相源）。
     *
     * 用 [SettingsStore] 而不是直接读 DAO：它是全工程唯一设置读写入口，
     * 自带「读不到返回 null」语义，不会因键缺失抛异常。
     */
    @Inject
    lateinit var settingsStore: SettingsStore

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

        // ⑥ 外观层级 1：从同步缓存灌首帧主题（42 §6.3）。
        //    必须在**任何 Activity 的 setContent 之前**完成，否则首帧会先渲染成默认档再跳变。
        //    Application.onCreate 早于 Activity 创建，是唯一满足这个时序的挂点。
        runCatching { appearanceRuntime.seedFromCache() }
            .onSuccess {
                android.util.Log.i(
                    LOG_TAG,
                    "APPEARANCE_SEED mode=${appearanceRuntime.themeMode.value} " +
                        "fontFollow=${appearanceRuntime.fontFollowSystem.value} " +
                        "vibration=${appearanceRuntime.vibrationEnabled.value}",
                )
            }
            .onFailure { t ->
                android.util.Log.e(LOG_TAG, "APPEARANCE_SEED failed", t)
                AppLogger.w(this, "APPEARANCE_SEED_FAILED", t)
            }

        // ⑦ 外观层级 2：启动后异步用设置表（库）纠正缓存（42 §6.3 层级 2「库是真相」）。
        //    只纠正、不写库。失败不拦启动：库不可用时界面仍按缓存档位渲染。
        applicationScope.launch {
            runCatching {
                appearanceRuntime.correctFromSettings(
                    themeStorage = settingsStore.getString(SettingKeys.APP_THEME_MODE),
                    fontFollow = settingsStore.getBoolean(SettingKeys.UI_FONT_FOLLOW_SYSTEM, true),
                    vibration = settingsStore.getBoolean(SettingKeys.APP_VIBRATION, true),
                )
            }.onSuccess {
                android.util.Log.i(
                    LOG_TAG,
                    "APPEARANCE_CORRECT mode=${appearanceRuntime.themeMode.value} " +
                        "fontFollow=${appearanceRuntime.fontFollowSystem.value} " +
                        "vibration=${appearanceRuntime.vibrationEnabled.value}",
                )
            }.onFailure { t ->
                android.util.Log.e(LOG_TAG, "APPEARANCE_CORRECT failed", t)
                // 显式传 applicationContext：这里的 lambda 接收者是 CoroutineScope，
                // 不是 Context（`this` 会被解析成 CoroutineScope，编译期就会报类型不匹配）。
                AppLogger.w(this@App, "APPEARANCE_CORRECT_FAILED", t)
            }
        }
    }

    /**
     * 应用级协程作用域：只承载「启动后的一次性纠正」这类无 UI 归属的任务。
     *
     * 用 `SupervisorJob` 而不是 `Job`：某一项纠正失败不许把整个作用域取消掉。
     */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        /** 全项目统一的 logcat tag，与 `AppDatabase.LOG_TAG` 同值。 */
        const val LOG_TAG: String = "WorkSpace"
    }
}
