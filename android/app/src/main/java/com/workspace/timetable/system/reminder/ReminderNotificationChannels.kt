package com.workspace.timetable.system.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import com.workspace.timetable.domain.reminder.ReminderChannels

/**
 * 八条通知渠道的创建与查询（50 §4.3 / §4.4）。
 *
 * ### 为什么是八条而不是两条
 * 渠道一旦创建，之后改它的震动与声音配置**不生效**（50 §4.3 末段）。
 * 因此「响铃 / 震动」两个开关的四种组合必须是**四个不同渠道 id**，不能复用同一 id 改配置。
 *
 * ### 重要度
 * 课程渠道为「高」，待办 / 计划渠道为「默认」，静默渠道为「低」。
 * 8.0 以下系统另靠 `NotificationCompat` 的 priority 生效（见 [ReminderNotifications]）。
 */
object ReminderNotificationChannels {

    /** 渠道已创建后再次创建是幂等的；应用启动与每次发通知前都调一次（50 §4.3 标题行）。 */
    fun ensureAll(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        CHANNEL_SPECS.forEach { spec ->
            val channel = NotificationChannel(spec.id, spec.name, spec.importance).apply {
                description = spec.description
                enableVibration(spec.vibrate)
                setShowBadge(spec.showBadge)
                if (spec.sound) {
                    // 「默认声音」：不指定自定义 uri，交给系统
                    setSound(
                        android.provider.Settings.System.DEFAULT_NOTIFICATION_URI,
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                } else {
                    setSound(null, null)
                }
                if (spec.vibrate) {
                    // 仅震动渠道的补充震动节奏（50 §4.4）：等待 0、震 250、停 150、再震 250
                    vibrationPattern = VIBRATE_PATTERN
                }
            }
            manager.createNotificationChannel(channel)
        }
    }

    /**
     * 渠道是否被用户在系统里关掉（重要度为「无」）。
     *
     * 50 §7 末段：应用**无法从代码读取用户选择**，只能读渠道重要度。
     * 返回 true 表示「课程提醒」或「待办提醒」两个基础渠道之一被关。
     */
    fun isBaseChannelDisabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val course = manager.getNotificationChannel(ReminderChannels.COURSE)
        val todo = manager.getNotificationChannel(ReminderChannels.TODO)
        val courseOff = course != null && course.importance == NotificationManager.IMPORTANCE_NONE
        val todoOff = todo != null && todo.importance == NotificationManager.IMPORTANCE_NONE
        return courseOff || todoOff
    }

    /** 通知运行时权限是否已授予（API 33+ 需要；更低版本恒真）。 */
    fun hasPostNotificationPermission(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

    /** 通知是否真的可发（权限 + 系统开关双判）。 */
    fun canPostNotifications(context: Context): Boolean =
        hasPostNotificationPermission(context) && NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** 仅震动渠道的补充震动节奏（50 §4.4）：等待 0、震 250、停 150、再震 250。 */
    private val VIBRATE_PATTERN = longArrayOf(0L, 250L, 150L, 250L)

    /** 渠道规格（与 50 §4.3 表格逐行对应）。 */
    private data class ChannelSpec(
        val id: String,
        val name: String,
        val importance: Int,
        val vibrate: Boolean,
        val sound: Boolean,
        val description: String,
        val showBadge: Boolean,
    )

    private val CHANNEL_SPECS: List<ChannelSpec> = listOf(
        ChannelSpec(
            id = ReminderChannels.COURSE,
            name = "课程提醒",
            importance = NotificationManager.IMPORTANCE_HIGH,
            vibrate = true,
            sound = true,
            description = "上课前的提醒",
            showBadge = true,
        ),
        ChannelSpec(
            id = ReminderChannels.COURSE_VIBRATE,
            name = "课程提醒（仅震动）",
            importance = NotificationManager.IMPORTANCE_HIGH,
            vibrate = true,
            sound = false,
            description = "只震动，不响铃",
            showBadge = true,
        ),
        ChannelSpec(
            id = ReminderChannels.COURSE_SOUND,
            name = "课程提醒（仅响铃）",
            importance = NotificationManager.IMPORTANCE_HIGH,
            vibrate = false,
            sound = true,
            description = "只响铃，不震动",
            showBadge = true,
        ),
        ChannelSpec(
            id = ReminderChannels.COURSE_SILENT,
            name = "课程提醒（静默）",
            importance = NotificationManager.IMPORTANCE_LOW,
            vibrate = false,
            sound = false,
            description = "不响铃也不震动",
            showBadge = false,
        ),
        ChannelSpec(
            id = ReminderChannels.TODO,
            name = "待办提醒",
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            vibrate = true,
            sound = true,
            description = "待办与计划日程的提醒",
            showBadge = true,
        ),
        ChannelSpec(
            id = ReminderChannels.TODO_VIBRATE,
            name = "待办提醒（仅震动）",
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            vibrate = true,
            sound = false,
            description = "只震动，不响铃",
            showBadge = true,
        ),
        ChannelSpec(
            id = ReminderChannels.TODO_SOUND,
            name = "待办提醒（仅响铃）",
            importance = NotificationManager.IMPORTANCE_DEFAULT,
            vibrate = false,
            sound = true,
            description = "只响铃，不震动",
            showBadge = true,
        ),
        ChannelSpec(
            id = ReminderChannels.TODO_SILENT,
            name = "待办提醒（静默）",
            importance = NotificationManager.IMPORTANCE_LOW,
            vibrate = false,
            sound = false,
            description = "不响铃也不震动",
            showBadge = false,
        ),
    )
}
