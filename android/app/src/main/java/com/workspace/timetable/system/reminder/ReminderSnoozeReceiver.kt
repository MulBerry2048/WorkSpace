package com.workspace.timetable.system.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.workspace.timetable.domain.reminder.SnoozeContract
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.runBlocking

/**
 * 延后与重发接收器（50 §3.3）。
 *
 * ### 为什么必须是两个动作
 * 50 §3.3 标题与源码依据第 22 条：延后与重发必须是两个动作，**不用**通知超时自动重发。
 *
 * ### 延后流程（50 §3.3 逐步）
 * 1. 收到「延后」动作，携带通知 id、渠道、标题、正文、深链、是否响铃、是否震动；
 * 2. 读设置「延后间隔分钟数」，读不到或 ≤ 0 用 15 分钟兜底；
 * 3. 排一个一次性闹钟：触发时刻 = 当前毫秒 + 间隔分钟 × 60000（间隔最小 1 分钟）；
 * 4. 精确闹钟可用则用精确闹钟，否则用 10 分钟窗口闹钟；
 * 5. 排程失败只记警告日志，这次延后丢失，注册表与本条通知都不受影响
 *    （**延后不写注册表**：写进去会留下永远不会被重排接管的孤立行）；
 * 6. N 分钟后到点，动作名为「重发」，重新发同样的通知，并同样带延后按钮；
 * 7. 两条通知使用同一个通知 id，后一条覆盖前一条，不会并存。
 */
@AndroidEntryPoint
class ReminderSnoozeReceiver : BroadcastReceiver() {

    @Inject
    lateinit var scheduler: ReminderScheduler

    @Inject
    lateinit var repository: ReminderRepository

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val payload = payloadOf(intent) ?: run {
            Log.w(TAG, "延后载荷缺失，忽略（action=$action）")
            return
        }
        when (action) {
            SnoozeAction.SNOOZE -> handleSnooze(payload)
            SnoozeAction.SNOOZE_RESEND -> handleResend(context, payload)
            else -> Log.d(TAG, "忽略未知动作：$action")
        }
    }

    /** 用户点「延后 N 分钟」：排一次性补发闹钟（不写注册表）。 */
    private fun handleSnooze(payload: SnoozePayload) {
        runBlocking {
            val minutes = repository.snoozeIntervalMinutes()
            val ok = scheduler.scheduleSnooze(payload, minutes)
            if (ok) {
                Log.i(TAG, "已排延后闹钟：${minutes} 分钟后重发（id=${payload.notificationId}）")
            } else {
                // 50 §3.3 第 5 步：排程失败只记警告日志，这次延后丢失
                Log.w(TAG, "延后闹钟排程失败，本次延后丢失（id=${payload.notificationId}）")
            }
        }
    }

    /** 延后到点：重新发同一条通知，并同样带延后按钮（允许连续延后）。 */
    private fun handleResend(context: Context, payload: SnoozePayload) {
        runBlocking {
            val minutes = repository.snoozeIntervalMinutes()
            val posted = ReminderNotifications.repostFromSnooze(context, payload, minutes)
            Log.i(TAG, "延后到点重发：id=${payload.notificationId} posted=$posted")
        }
    }

    /**
     * 从意图还原载荷（50 §3.3 第 1 步的七项）。
     *
     * **兜底规则全部委托给 [SnoozeContract.restorePayload]**，不在本类里写第二份判断：
     * 那份契约有 44 条纯逻辑断言钉住（含「渠道缺失不能兜底成字面量」「routeUri 空串
     * 必须能被 isNotBlank 识别为无深链」「ring/vibrate 缺失按照常响动兜底」）。
     * 若在这里另写一套 `?:` 兜底，断言测的就是影子实现，改错了也不会红。
     */
    private fun payloadOf(intent: Intent): SnoozePayload? {
        val restored = SnoozeContract.restorePayload(
            notificationId = intent.getIntExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, 0),
            channelId = intent.getStringExtra(ReminderScheduler.EXTRA_CHANNEL_ID),
            title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE),
            body = intent.getStringExtra(ReminderScheduler.EXTRA_BODY),
            routeUri = intent.getStringExtra(ReminderScheduler.EXTRA_ROUTE_URI),
            // getBooleanExtra 的默认值在这里必须传 null 的等价物：用 hasExtra 区分「没带」与「带了 false」
            ring = if (intent.hasExtra(ReminderScheduler.EXTRA_RING)) {
                intent.getBooleanExtra(ReminderScheduler.EXTRA_RING, true)
            } else {
                null
            },
            vibrate = if (intent.hasExtra(ReminderScheduler.EXTRA_VIBRATE)) {
                intent.getBooleanExtra(ReminderScheduler.EXTRA_VIBRATE, true)
            } else {
                null
            },
        ) ?: return null
        return SnoozePayload(
            notificationId = restored.notificationId,
            channelId = restored.channelId,
            title = restored.title,
            body = restored.body,
            routeUri = restored.routeUri,
            ring = restored.ring,
            vibrate = restored.vibrate,
        )
    }

    companion object {
        private const val TAG = "ReminderSnoozeReceiver"

        /** 用户点通知上的「延后 N 分钟」。 */
        const val ACTION_SNOOZE: String = SnoozeAction.SNOOZE

        /** 延后闹钟到点，重新发同一条通知。 */
        const val ACTION_RESEND: String = SnoozeAction.SNOOZE_RESEND
    }
}
