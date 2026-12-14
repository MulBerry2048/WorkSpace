package com.workspace.timetable.system.reminder

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.workspace.timetable.R
import com.workspace.timetable.data.db.entity.ReminderRegistryEntity
import com.workspace.timetable.domain.reminder.SnoozeContract
import com.workspace.timetable.domain.reminder.ReminderTargetKind

/**
 * 通知的拼装与发送（50 §4.4 通知外观 / §5.1 通知栏内容 / §5.2 点击回流）。
 *
 * ### 通知 id
 * `注册表行 id and 0x7FFFFFFF`（50 §10 第 9 条）。超大 id 会撞号并互相覆盖，
 * 注册表自增 id 在当前数据量级下不会达到该量级。
 *
 * ### 点击行为
 * 点开即从通知栏消失（`setAutoCancel(true)`），并携带深链字符串交给 `MainActivity` 自解析。
 * 应用侧只发 `ACTION_VIEW` + `workspace://` 地址，**不指定目标 Activity 的 extra**，
 * 因为深链解析归 ui/nav（02 §6）。
 *
 * ### 权限被拒
 * 50 §3.2 第 8 步：发送成功与否**不抛异常**（通知权限被拒时系统静默失败）。
 */
object ReminderNotifications {

    private const val TAG = "ReminderNotifications"

    /** 通知 id 取低 31 位（50 §10 第 9 条）。 */
    fun notificationIdOf(rowId: Long): Int = (rowId and 0x7FFFFFFFL).toInt()

    /**
     * 发一条提醒通知。
     *
     * @param snoozeMinutes 「延后 N 分钟」的 N（取自设置 `reminder.snoozeInterval`）
     * @return 是否真的发出（权限被拒 / 渠道被关时返回 false，但**不抛异常**）
     */
    fun post(
        context: Context,
        row: ReminderRegistryEntity,
        snoozeMinutes: Int,
        ring: Boolean,
        vibrate: Boolean,
    ): Boolean {
        // 50 §4.3：应用启动与每次发通知前都会确保渠道存在
        ReminderNotificationChannels.ensureAll(context)
        if (!ReminderNotificationChannels.canPostNotifications(context)) {
            // 50 §3.2 第 8 步：通知权限被拒时系统静默失败，应用不抛异常
            Log.i(TAG, "通知权限未授予或通知被关闭，跳过发送（行 ${row.id}）")
            return false
        }

        val notificationId = notificationIdOf(row.id)
        val builder = NotificationCompat.Builder(context, row.channel)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(row.title)
            .setContentText(row.body)
            // 50 §4.4：大文本样式，展开后可显示多行；长文本与正文完全相同
            .setStyle(NotificationCompat.BigTextStyle().bigText(row.body))
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)

        // 50 §4.4：优先级（8.0 以下系统生效）——课程渠道高，待办 / 计划渠道默认
        val priority = if (row.targetType == ReminderTargetKind.COURSE.raw) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }
        builder.priority = priority

        // 50 §4.4：仅震动渠道的补充震动节奏（8.0 以下靠这一行生效）
        if (!ring) {
            builder.setVibrate(longArrayOf(0L, 250L, 150L, 250L))
        } else {
            builder.setVibrate(null)
        }
        builder.setSilent(!ring && !vibrate)

        // 点击整条通知：跳转到对应页面（深链交给应用自解析，02 §6）
        builder.setContentIntent(buildContentIntent(context, row, notificationId))

        // 动作按钮：一个「延后 N 分钟」（50 §4.4 / §5.1）
        builder.addAction(
            0,
            "延后 ${snoozeMinutes} 分钟",
            buildSnoozeIntent(
                context = context,
                payload = SnoozePayload(
                    notificationId = notificationId,
                    channelId = row.channel,
                    title = row.title,
                    body = row.body,
                    routeUri = row.routeUri,
                    ring = ring,
                    vibrate = vibrate,
                ),
            ),
        )

        return try {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
            true
        } catch (e: SecurityException) {
            // 50 §3.2 第 8 步：不抛异常
            Log.w(TAG, "发送通知被拒（行 ${row.id}）", e)
            false
        }
    }

    /**
     * 重发一条延后的通知（50 §3.3 第 6 步）。
     *
     * 标题、正文、渠道、响铃与震动开关与上一次**完全一致**，并同样带「延后 N 分钟」按钮
     * （允许连续延后）。两条通知使用同一个通知 id，因此后一条覆盖前一条、不会并存。
     */
    fun repostFromSnooze(context: Context, payload: SnoozePayload, snoozeMinutes: Int): Boolean {
        ReminderNotificationChannels.ensureAll(context)
        if (!ReminderNotificationChannels.canPostNotifications(context)) return false

        val builder = NotificationCompat.Builder(context, payload.channelId)
            .setSmallIcon(R.drawable.ic_stat_reminder)
            .setContentTitle(payload.title)
            .setContentText(payload.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(payload.body))
            .setAutoCancel(true)
            // 50 §4.4 / §3.3：必须显式置 false。
            // 若沿用默认值（或让系统认为「同一 id 已提示过」），延后到点重发时
            // 系统可能**不响铃、不震动**——用户点了延后，10 分钟后彻底收不到提示，
            // 这是「延后链路」独有的静默失效点（首次发通知不会遇到）。
            .setOnlyAlertOnce(false)
            .setContentIntent(buildRouteIntent(context, payload.routeUri, payload.notificationId))

        // 50 §4.4：优先级（8.0 以下系统生效）——重发必须与首发一致，
        // 否则延后后的通知在 8.0 以下会降级为默认优先级、提示弱化。
        // 档位判定委托 [SnoozeContract.priorityIsHigh]，与断言共用同一份实现。
        builder.priority = if (SnoozeContract.priorityIsHigh(payload.channelId)) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }

        builder.addAction(
            0,
            "延后 ${snoozeMinutes} 分钟",
            buildSnoozeIntent(context, payload),
        )
        if (!payload.ring) {
            builder.setVibrate(longArrayOf(0L, 250L, 150L, 250L))
        } else {
            builder.setVibrate(null)
        }
        builder.setSilent(!payload.ring && !payload.vibrate)

        return try {
            NotificationManagerCompat.from(context).notify(payload.notificationId, builder.build())
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "重发通知被拒（id ${payload.notificationId}）", e)
            false
        }
    }

    /**
     * 取消一条通知（用户点开后由系统自动取消，本方法供「清空数据」等场景显式清理）。
     */
    fun cancel(context: Context, rowId: Long) {
        try {
            NotificationManagerCompat.from(context).cancel(notificationIdOf(rowId))
        } catch (e: Exception) {
            Log.w(TAG, "取消通知失败（行 $rowId）", e)
        }
    }

    /**
     * 点击整条通知的意图：`ACTION_VIEW` + `workspace://...`，由 `MainActivity` 自解析（02 §6）。
     *
     * 硬约束（02 §6）：只有「动作 = VIEW 且 scheme 恰为 workspace」的意图才跳页；
     * 解析失败一律返回「无目标」，最坏结果是点了没反应，不会崩。
     */
    private fun buildContentIntent(
        context: Context,
        row: ReminderRegistryEntity,
        notificationId: Int,
    ): PendingIntent = buildRouteIntent(context, row.routeUri, notificationId)

    private fun buildRouteIntent(context: Context, routeUri: String, notificationId: Int): PendingIntent {
        // ── 无深链时的降级：打开 App 主界面，而不是发一个必然被解析为 null 的地址 ──
        //
        // 02 §6 L450：深链是「通知点击回流」的**唯一通道**。解析端对
        // courseId/planId/todoId <= 0 一律 return null（DeepLinks.kt L123/L129/L138）。
        // 若这里仍发 `workspace://course?courseId=0`，用户点通知**什么都不会发生**，
        // 而且**连崩溃日志都没有** —— 这类静默失效比崩溃更难排查。
        // 因此：空串 → 不设 data、不带 scheme，直接拉起 MainActivity 的默认入口。
        val hasDeepLink = routeUri.isNotBlank()
        val intent = if (hasDeepLink) {
            Log.i(TAG, "REMINDER_DEEPLINK_BUILT $routeUri")
            Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse(routeUri)
                // 单顶启动模式下再次点通知不会重建界面（02 §6 / 50 §5.2）
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                setPackage(context.packageName)
            }
        } else {
            Log.i(TAG, "REMINDER_DEEPLINK_SKIPPED 无有效 id，改为打开主界面")
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                setPackage(context.packageName)
            }
        }
        return PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** 「延后 N 分钟」动作按钮的意图，指向 [ReminderSnoozeReceiver]。 */
    private fun buildSnoozeIntent(context: Context, payload: SnoozePayload): PendingIntent {
        val intent = Intent(context, ReminderSnoozeReceiver::class.java).apply {
            action = SnoozeAction.SNOOZE
            data = Uri.parse("workspace://snooze/${payload.notificationId}")
            putExtra(ReminderScheduler.EXTRA_NOTIFICATION_ID, payload.notificationId)
            putExtra(ReminderScheduler.EXTRA_CHANNEL_ID, payload.channelId)
            putExtra(ReminderScheduler.EXTRA_TITLE, payload.title)
            putExtra(ReminderScheduler.EXTRA_BODY, payload.body)
            putExtra(ReminderScheduler.EXTRA_ROUTE_URI, payload.routeUri)
            putExtra(ReminderScheduler.EXTRA_RING, payload.ring)
            putExtra(ReminderScheduler.EXTRA_VIBRATE, payload.vibrate)
        }
        return PendingIntent.getBroadcast(
            context,
            -payload.notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
