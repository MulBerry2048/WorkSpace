package com.workspace.timetable.system.reminder

import android.util.Log
import com.workspace.timetable.domain.event.DataRestoredEvent
import com.workspace.timetable.domain.event.EventBus
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 提醒注册表的「数据已恢复」订阅（43 §6.5 L470 / §8.3 L565）。
 *
 * ============================================================================
 * 为什么需要这个类
 * ============================================================================
 * 43 §6.5 把「闹钟按新数据重建」的驱动写成两步：
 * 1. 恢复流程在事务内清空注册表（`ReminderWriteService.replaceAll` 的 `deleteAll`）；
 * 2. **随后「数据已恢复」事件触发全量重排**。
 *
 * 第 1 步在 `system/backup/BackupRepository` 里已经发生（通过 `AlarmCanceller` 端口取消
 * 全部系统闹钟），但第 2 步此前**没有任何实现**——结果是恢复完数据后注册表被清空，
 * 却没人按新数据重建闹钟，用户的提醒要等到下一次每日维护任务才回来（最长 24 小时静默）。
 *
 * ============================================================================
 * 为什么订阅者放在这里、而不是放在 `BackupRepository` 里直接调
 * ============================================================================
 * 43 §6.5 末段的口径是「恢复流程**不逐页下发刷新指令**，页面/注册表自己去订阅」。
 * 若让 `BackupRepository` 直接调 `rescheduleAll()`，备份模块就反向依赖了提醒模块，
 * 与当初拆出 `AlarmCanceller` 端口的目的正好相反（见 `ReminderAlarmCanceller` 的注释：
 * 依赖方向必须是「备份 → 端口 ← 提醒」，没有环）。
 * 所以恢复流程只发一个事件，提醒模块自己订阅——这也正是规格写的那条路。
 *
 * ============================================================================
 * 为什么自带一个应用级作用域
 * ============================================================================
 * 页面级的订阅者（待办页、用户页）用 `viewModelScope` / `LaunchedEffect`，
 * 生命周期跟着页面走。提醒注册表**不跟任何页面**：用户可以在任意页触发恢复，
 * 甚至恢复完成后立刻离开应用。所以这里用 `SupervisorJob() + Dispatchers.IO`
 * 的进程级作用域，由 [start] 在应用启动时拉起，跑一整个进程。
 *
 * 作用域只用于「收集事件 → 调重排」，不缓存任何业务状态；进程死亡即随之结束，
 * 下次启动由 `MaintenanceWorker` / `ReminderReceiver` 的既有路径兜底。
 */
@Singleton
class ReminderBootstrap @Inject constructor(
    private val eventBus: EventBus,
    private val reminderRepository: ReminderRepository,
) {

    /** 进程级作用域：只承载订阅协程，不承载任何业务状态。 */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 是否已经订阅过（应用可能多次调用 [start]；订阅只允许一份）。 */
    @Volatile
    private var started: Boolean = false

    /**
     * 开始订阅「数据已恢复」（应用启动时调一次，重复调用无副作用）。
     *
     * 与页面侧同构的两条约定：
     * 1. **订阅即得当前值**——`EventBus.dataRestored` 是 `StateFlow`，若本进程内
     *    已经发生过恢复（例如应用刚被拉起、事件还在），收集时就会收到它。
     *    但启动时的那一次**不触发重排**：`ReminderReceiver` 的应用启动路径已经做过一次
     *    全量重排（50 §2.3 `appStart`），再来一次是重复取消+重建闹钟。
     *    所以起始序号取「当前序号」，只处理之后新发生的恢复。
     * 2. **按序号去重**——恢复与清空共用同一条事件（43 §5.66），一次恢复只重排一次。
     */
    fun start() {
        if (started) return
        synchronized(this) {
            if (started) return
            started = true
        }
        val flow: StateFlow<DataRestoredEvent?> = eventBus.dataRestored
        scope.launch {
            var handledSeq: Long = flow.value?.seq ?: 0L
            flow.collect { event ->
                if (event == null || event.seq <= handledSeq) return@collect
                handledSeq = event.seq
                // 43 §L470 / L565：事件触发全量重排，闹钟按新数据重建。
                // 原因标记用既有的 dataRestored（清空同样走它：43 §5.66「同恢复」）。
                runCatching {
                    reminderRepository.rescheduleAll(ReminderRepository.REASON_DATA_RESTORED)
                }.onSuccess { count ->
                    Log.i(
                        TAG,
                        "数据已恢复(mode=${event.mode}) → 全量重排完成，注册 $count 条",
                    )
                }.onFailure { error ->
                    // 重排失败不能让进程崩：闹钟缺失是「提醒不响」，
                    // 但崩溃是「整页不可用」，后者更严重。失败原因必须留日志。
                    Log.e(TAG, "数据已恢复 → 全量重排失败", error)
                }
            }
        }
    }

    companion object {
        private const val TAG = "ReminderBootstrap"
    }
}
