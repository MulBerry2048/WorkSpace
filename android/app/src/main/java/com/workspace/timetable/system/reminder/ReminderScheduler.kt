package com.workspace.timetable.system.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.workspace.timetable.data.db.entity.ReminderRegistryEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 把注册表一行变成系统闹钟 / 取消闹钟（**只碰 AlarmManager，不碰数据库**）。
 *
 * 依据 50 §2.6「闹钟注册方式」逐条：
 * - 用系统精确闹钟，类型为「唤醒设备」的绝对时间闹钟（`setExactAndAllowWhileIdle`）；
 * - 精确闹钟不可用（未授权）→ 降级为**窗口闹钟**，窗口固定 **10 分钟**，且**只允许往后延、不提前**；
 * - 精确闹钟接口抛权限异常 → 捕获后同样降级窗口闹钟，**不向用户报错**；
 * - 触发时刻已过 → 直接跳过，不注册、不报错；
 * - 取消：按「动作名 + 数据 URI + 请求码」三者与注册时逐字一致地重建同一句柄后取消，
 *   句柄不存在时静默返回；
 * - 闹钟请求码恒为 0，唯一性由数据 URI 里的注册表行 id 保证（50 §10 第 3 条）。
 *
 * ### 四条硬约束（50 源码依据第 13 条：权限每次现查、不缓存）
 * 1. 精确闹钟可用性**每次现查**，不缓存——用户可能在设置里随时授予或撤销；
 * 2. 请求码恒取注册表里的 `alarmRequestCode`（写库恒 0），**不得**改成「用时间当请求码」，
 *    否则同一分钟的多条提醒会撞槽位（50 §10 第 3 条）；
 * 3. 取消必须能构造出与注册时**完全相同**的 PendingIntent，否则取消不掉（幽灵闹钟）；
 * 4. 降级窗口固定 10 分钟且**只往后**，文案只能写「可能偏差 10 分钟左右」（50 §10 第 7 条）。
 *
 * ### 为什么 `context` 必须标 `@ApplicationContext`（真实踩过的坑）
 * Hilt 只提供两个带限定符的 Context 绑定：`@ApplicationContext` 与 `@ActivityContext`。
 * **裸 `Context` 没有任何绑定**，会在 `hiltJavaCompileDebug` 阶段报：
 * ```
 * 错误: [Dagger/MissingBinding] android.content.Context cannot be provided without an @Provides-annotated method.
 *     android.content.Context is injected at ReminderScheduler(context)
 * ```
 * 这是 Hilt 的强制设计——不允许「随便给我一个 Context」，因为给错（把 Activity 塞进单例）
 * 会造成 Activity 泄漏。闹钟调度是应用级单例，必须用 `@ApplicationContext`。
 *
 * **更要注意的机制**：`compileDebugKotlin` **完全不检查 Dagger 注入图的完整性**，
 * 依赖图校验只在 `hiltJavaCompileDebug` 做。因此这类错误在「Kotlin 0 错误」时完全看不出来，
 * 只有首次 `assembleDebug` 才暴露。项目里用 `临时/检查/di-check.ps1` 做 L1 自查来提前拦截。
 */
@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val alarmManager: AlarmManager? =
        context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    /**
     * 注册一条提醒的闹钟。
     *
     * @return 注册结果：[RegisterResult.EXACT] 精确注册、[RegisterResult.WINDOW] 降级窗口、
     *   [RegisterResult.SKIPPED] 跳过（触发时刻已过或行 id 为 0）
     */
    fun schedule(row: ReminderRegistryEntity): RegisterResult {
        val manager = alarmManager ?: return RegisterResult.SKIPPED
        if (row.id <= 0L) return RegisterResult.SKIPPED
        val now = System.currentTimeMillis()
        // 50 §2.6「触发时刻已过 → 直接跳过，不注册、不报错」
        if (row.fireAt <= now) return RegisterResult.SKIPPED

        val pending = buildPendingIntent(row, ACTION_FIRE)
        return if (canScheduleExact()) {
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, row.fireAt, pending)
                RegisterResult.EXACT
            } catch (e: SecurityException) {
                // 50 §2.6：精确闹钟接口抛权限异常 → 捕获后降级，不向用户报错
                Log.w(TAG, "精确闹钟被拒，降级窗口闹钟（行 ${row.id}）", e)
                setWindow(manager, row.fireAt, pending)
                RegisterResult.WINDOW
            }
        } else {
            setWindow(manager, row.fireAt, pending)
            RegisterResult.WINDOW
        }
    }

    /**
     * 降级窗口注册：窗口固定 10 分钟，**只允许往后延、不提前**。
     *
     * 用 `setWindow(RTC_WAKEUP, triggerAt, windowLengthMs, pending)`：系统会在
     * [triggerAt, triggerAt + window] 之间的某个时刻触发，因此「只往后」天然成立。
     */
    private fun setWindow(manager: AlarmManager, triggerAt: Long, pending: PendingIntent) {
        try {
            manager.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, DEGRADED_WINDOW_MS, pending)
        } catch (e: SecurityException) {
            // 极端情况（权限在两次现查之间被撤销）：记日志，不抛给用户
            Log.w(TAG, "窗口闹钟注册失败", e)
        }
    }

    /**
     * 取消一条提醒的闹钟。
     *
     * 50 §2.6：按「动作名 + 数据 URI + 请求码」三者与注册时逐字一致地重建句柄；
     * 句柄不存在时静默返回，不报错。
     */
    fun cancel(row: ReminderRegistryEntity) {
        val manager = alarmManager ?: return
        if (row.id <= 0L) return
        try {
            manager.cancel(buildPendingIntent(row, ACTION_FIRE))
        } catch (e: Exception) {
            // 取消失败不阻断流程：50 §2.6「句柄不存在时静默返回，不报错」
            Log.w(TAG, "取消闹钟失败（行 ${row.id}）", e)
        }
    }

    /**
     * 排一次「延后 N 分钟」的一次性补发闹钟（50 §3.3 第 3–4 步）。
     *
     * 硬约束（50 §3.3 第 5 步）：**延后不写注册表**——写进去会留下一条永远不会被重排接管的孤立行。
     *
     * @param notificationId 通知 id（= 注册表行 id and 0x7FFFFFFF）
     * @param delayMinutes 间隔分钟数（最小按 1 分钟计）
     * @return true 表示排程成功
     */
    fun scheduleSnooze(payload: SnoozePayload, delayMinutes: Int): Boolean {
        val manager = alarmManager ?: return false
        val minutes = delayMinutes.coerceAtLeast(MIN_SNOOZE_MINUTES)
        val triggerAt = System.currentTimeMillis() + minutes * 60_000L
        val pending = buildSnoozePendingIntent(payload, SnoozeAction.SNOOZE_RESEND)
        return try {
            if (canScheduleExact()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                manager.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, DEGRADED_WINDOW_MS, pending)
            }
            true
        } catch (e: Exception) {
            // 50 §3.3 第 5 步：排程失败只记警告日志，这次延后丢失，注册表与通知都不受影响
            Log.w(TAG, "延后闹钟排程失败", e)
            false
        }
    }

    /** 取消一次延后闹钟（用同一 payload 重建句柄）。 */
    fun cancelSnooze(payload: SnoozePayload) {
        val manager = alarmManager ?: return
        try {
            manager.cancel(buildSnoozePendingIntent(payload, SnoozeAction.SNOOZE_RESEND))
        } catch (e: Exception) {
            Log.w(TAG, "取消延后闹钟失败", e)
        }
    }

    /**
     * 精确闹钟是否可用（50 §2.6：**权限每次现查、不缓存**）。
     *
     * API 31+ 用 `canScheduleExactAlarms()`；更低版本恒为可用（该权限从 31 起引入）。
     */
    fun canScheduleExact(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val manager = alarmManager ?: return false
        return manager.canScheduleExactAlarms()
    }

    /**
     * 构造到点闹钟的 PendingIntent。
     *
     * 三要素必须与取消时逐字一致：动作名（[ACTION_FIRE]）+ 数据 URI（`workspace://reminder/<id>`）
     * + 请求码（注册表 `alarmRequestCode`，写库恒 0）。
     *
     * 数据 URI 用行 id 而非时间：同一请求码 + 不同数据 URI 是两个不同闹钟（50 §2.6）。
     */
    private fun buildPendingIntent(row: ReminderRegistryEntity, action: String): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            this.action = action
            data = Uri.parse("$URI_SCHEME://$URI_HOST/${row.id}")
            putExtra(EXTRA_ROW_ID, row.id)
        }
        return PendingIntent.getBroadcast(
            context,
            row.alarmRequestCode,
            intent,
            PENDING_INTENT_FLAGS,
        )
    }

    /** 构造延后 / 重发闹钟的 PendingIntent（请求码 `-id` 与 `-(id+100000)` 区分两个动作）。 */
    private fun buildSnoozePendingIntent(payload: SnoozePayload, action: String): PendingIntent {
        val intent = Intent(context, ReminderSnoozeReceiver::class.java).apply {
            this.action = action
            data = Uri.parse("$URI_SCHEME://$URI_HOST_SNOOZE/${payload.notificationId}")
            putExtra(EXTRA_NOTIFICATION_ID, payload.notificationId)
            putExtra(EXTRA_CHANNEL_ID, payload.channelId)
            putExtra(EXTRA_TITLE, payload.title)
            putExtra(EXTRA_BODY, payload.body)
            putExtra(EXTRA_ROUTE_URI, payload.routeUri)
            putExtra(EXTRA_RING, payload.ring)
            putExtra(EXTRA_VIBRATE, payload.vibrate)
        }
        val requestCode = if (action == SnoozeAction.SNOOZE) {
            -payload.notificationId
        } else {
            -(payload.notificationId + SNOOZE_RESEND_OFFSET)
        }
        return PendingIntent.getBroadcast(context, requestCode, intent, PENDING_INTENT_FLAGS)
    }

    /** 注册结果三态（50 §3.1 第 10 步）。 */
    enum class RegisterResult {
        /** 精确注册。 */
        EXACT,

        /** 降级窗口注册。 */
        WINDOW,

        /** 跳过（触发时刻已过或行 id 为 0）。 */
        SKIPPED,
    }

    companion object {
        private const val TAG = "ReminderScheduler"

        /** 降级窗口长度：固定 10 分钟（50 §4.1）。 */
        const val DEGRADED_WINDOW_MS: Long = 10L * 60 * 1000

        /** 延后排程的最小间隔：1 分钟（50 §4.1）。 */
        const val MIN_SNOOZE_MINUTES: Int = 1

        /** 延后与重发用不同的请求码基底（50 源码依据第 24 条）。 */
        const val SNOOZE_RESEND_OFFSET: Int = 100_000

        /** 到点动作名。 */
        const val ACTION_FIRE: String = "com.workspace.timetable.action.REMINDER_FIRE"

        private const val URI_SCHEME = "workspace"
        private const val URI_HOST = "reminder"
        private const val URI_HOST_SNOOZE = "snooze"

        /** 到点广播的载荷键：注册表行 id。 */
        const val EXTRA_ROW_ID: String = "row_id"

        /** 延后 / 重发广播的载荷键。 */
        const val EXTRA_NOTIFICATION_ID: String = "notification_id"
        const val EXTRA_CHANNEL_ID: String = "channel_id"
        const val EXTRA_TITLE: String = "title"
        const val EXTRA_BODY: String = "body"
        const val EXTRA_ROUTE_URI: String = "route_uri"
        const val EXTRA_RING: String = "ring"
        const val EXTRA_VIBRATE: String = "vibrate"

        /**
         * PendingIntent 标志：`UPDATE_CURRENT` 让重复注册同一行时覆盖而非新建；
         * `IMMUTABLE` 是 API 31+ 的强制要求（可变 PendingIntent 会被系统拒绝）。
         */
        private const val PENDING_INTENT_FLAGS =
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    }
}

/** 延后与重发的动作名（50 §3.3：必须是两个动作，不用通知超时自动重发）。 */
object SnoozeAction {
    /** 用户点通知上的「延后 N 分钟」。 */
    const val SNOOZE: String = "com.workspace.timetable.action.REMINDER_SNOOZE"

    /** 延后闹钟到点，重新发同一条通知。 */
    const val SNOOZE_RESEND: String = "com.workspace.timetable.action.REMINDER_RESEND"
}

/**
 * 延后 / 重发需要携带的全部信息（**不写注册表**，只在意图里传递）。
 *
 * 字段与 50 §3.3 第 1 步逐项对应：通知 id、渠道、标题、正文、深链、是否响铃、是否震动。
 */
data class SnoozePayload(
    val notificationId: Int,
    val channelId: String,
    val title: String,
    val body: String,
    val routeUri: String,
    val ring: Boolean,
    val vibrate: Boolean,
)
