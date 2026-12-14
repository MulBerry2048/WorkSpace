package com.workspace.timetable.system.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * 每日维护任务的排期器（51 §2.2 / 50 §9 末行）。
 *
 * ### 唯一的任务名
 * `workspace_maintenance`。**改它等于放弃对旧任务的取消能力**（51 §2.2）——
 * 老用户设备上残留的旧任务会永远不再被取消，与新任务并行跑。
 *
 * ### 三条排期硬约束
 * 1. **周期 1 天**、**首次延迟 15 分钟**（避免与应用刚启动时的首屏渲染、提醒重排抢磁盘读写）；
 * 2. **不需要网络**：挂网络约束会让飞行模式用户彻底失去自动备份（51 §2.2）；
 * 3. **保留已有排期**（[ExistingPeriodicWorkPolicy.KEEP]），**不替换、不重置倒计时**。
 *    换成替换做法，用户每天开应用就等于这个任务永远轮不到执行（51 §2.2）。
 *
 * ### 取消会连带停掉提醒补排
 * 维护任务只有一个，提醒补排与自动备份共用它（50 §10 第 14 条）。
 * 因此**「关闭自动备份」不能调 [cancel]**，只能在任务内部读开关跳过备份。
 * [cancel] 仅用于测试与「恢复出厂」这类场景。
 */
object MaintenanceScheduler {

    /** 唯一任务名（51 §2.2）。 */
    const val WORK_NAME: String = "workspace_maintenance"

    /** 周期：1 天（51 §2.2）。 */
    private const val PERIOD_DAYS: Long = 1L

    /** 首次延迟：15 分钟（51 §2.2）。 */
    private const val INITIAL_DELAY_MINUTES: Long = 15L

    /**
     * 排一次每日维护任务（应用每次启动时调一次）。
     *
     * 用 [ExistingPeriodicWorkPolicy.KEEP] **保留已有排期**：不替换、不重置倒计时。
     */
    fun schedule(context: Context) {
        val constraints = Constraints.Builder()
            // 不需要网络（51 §2.2：挂网络约束会让飞行模式用户彻底失去自动备份）
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()

        val request = PeriodicWorkRequestBuilder<MaintenanceWorker>(
            PERIOD_DAYS,
            TimeUnit.DAYS,
        )
            .setInitialDelay(INITIAL_DELAY_MINUTES, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK_NAME,
            // 保留已有排期：不替换、不重置倒计时
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    /**
     * 取消维护任务。
     *
     * **生产代码不得调用**：取消会连带停掉提醒补排（50 §10 第 14 条）。
     * 仅用于测试与恢复出厂设置。
     */
    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
    }
}
