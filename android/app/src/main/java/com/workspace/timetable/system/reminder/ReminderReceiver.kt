package com.workspace.timetable.system.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.workspace.timetable.data.db.entity.ReminderRegistryEntity
import com.workspace.timetable.domain.reminder.ReminderPolicy
import com.workspace.timetable.domain.reminder.ReminderTargetKind
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.runBlocking

/**
 * 到点接收器 + 系统状态变化后的全量重排（50 §3.2 / §6）。
 *
 * ### 两类职责
 * 1. **到点发通知**：自家 AlarmManager 的显式意图（动作 [ReminderScheduler.ACTION_FIRE]），
 *    携带注册表行 id；
 * 2. **系统状态变化后全量重排**：开机、锁定状态开机、时区变化、手动改时间、
 *    精确闹钟权限变化五个系统广播（Manifest 已声明五个 action）。
 *
 * ### 为什么用 `runBlocking` 而不是起协程后立刻返回
 * 50 §3.2 第 3 步原文：「同步查注册表该 id 的行（用阻塞式读取，因为广播接收器的执行预算
 * 约 10 秒，起协程后立刻返回会让进程可能在读完之前被回收）」。
 *
 * ### 到点流程（50 §3.2 逐步）
 * 1. id 为 0 → 直接返回；
 * 2. 同步查该 id 的行；行不存在 → 记日志返回，不发通知；
 * 3. 行已有「已触发时刻」→ 记日志返回（避免低电耗待机补发导致重复弹出）；
 * 4. 读「延后间隔分钟数」，读不到或 ≤ 0 用 15 分钟兜底；
 * 5. 发通知（通知 id = 行 id and 0x7FFFFFFF）；
 * 6. 发送成功与否不抛异常；
 * 7. 写「已触发时刻」为当前毫秒，同时回收「已触发且超过 24 小时」的行；
 * 8. 记一条日志（含行 id 与标题）。
 */
@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {

    @Inject
    lateinit var scheduler: ReminderScheduler

    @Inject
    lateinit var repository: ReminderRepository

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        when (action) {
            ReminderScheduler.ACTION_FIRE -> handleFire(context, intent)
            // 五个系统广播统一走全量重排（50 §6 系统广播行）
            Intent.ACTION_BOOT_COMPLETED,
            ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            ACTION_EXACT_ALARM_PERMISSION_CHANGED,
            -> handleSystemReschedule()
            else -> Log.d(TAG, "忽略未知动作：$action")
        }
    }

    /** 到点发通知（50 §3.2）。 */
    private fun handleFire(context: Context, intent: Intent) {
        val rowId = intent.getLongExtra(ReminderScheduler.EXTRA_ROW_ID, 0L)
        // 50 §3.2 第 2 步：id 为 0 → 直接返回
        if (rowId <= 0L) return

        runBlocking {
            val row = repository.getById(rowId)
            // 50 §3.2 第 4 步：行不存在 → 记日志返回，不发通知
            if (row == null) {
                Log.i(TAG, "注册表行 $rowId 已不存在，跳过")
                return@runBlocking
            }
            // 50 §3.2 第 5 步：已触发过 → 返回，避免补发重复弹出
            if (row.firedAt != null) {
                Log.i(TAG, "注册表行 $rowId 已触发过（${row.firedAt}），跳过")
                return@runBlocking
            }
            val now = System.currentTimeMillis()
            // 到点那一刻再结算一次「是否已过开始时刻」（03 §2.11：ring 已按 policy 结算过，这里兜底）
            val settled = ReminderPolicy.settleAtFireTime(
                ring = row.ring,
                vibrate = row.vibrate,
                policy = row.afterStartPolicy,
                occurrenceAt = row.occurrenceAt,
                nowMillis = now,
            )
            if (settled == null) {
                Log.i(TAG, "行 $rowId 按开始后规则不提醒，跳过")
                return@runBlocking
            }
            val snoozeMinutes = repository.snoozeIntervalMinutes()
            val posted = ReminderNotifications.post(
                context = context,
                row = row,
                snoozeMinutes = snoozeMinutes,
                ring = settled.first,
                vibrate = settled.second,
            )
            // 50 §3.2 第 9 步：写已触发时刻（无论通知是否真发出去，避免无限重试）
            repository.markFired(rowId, now)
            // 同时回收「已触发且超过 24 小时」的行（50 §4.1）
            repository.purgeFiredBefore(now - ReminderRegistryEntity.FIRED_RETENTION_MS)
            // 50 §3.2 第 10 步：记一条日志
            Log.i(TAG, "已发提醒 行=$rowId 标题=${row.title} posted=$posted")
        }
    }

    /**
     * 系统状态变化后全量重排（50 §2.3「会触发全量重排的条件」系统广播行）。
     *
     * 50 §8：设备重启后系统清空全部闹钟，开机广播触发全量重排；
     * 时区变化与手动改时间都要按新时区重新换算触发毫秒；
     * 精确闹钟权限变化要按新权限状态重建（否则旧闹钟在权限失效后行为未定义）。
     */
    private fun handleSystemReschedule() {
        runBlocking {
            try {
                val count = repository.rescheduleAll(REASON_SYSTEM_BROADCAST)
                Log.i(TAG, "系统广播触发的全量重排完成：注册 $count 条")
            } catch (e: Exception) {
                // 50 §7「全量重排中途失败 → 记错误日志，没有界面提示，下次事件/启动/每日维护会再重排」
                Log.e(TAG, "系统广播触发的全量重排失败", e)
            }
        }
    }

    companion object {
        private const val TAG = "ReminderReceiver"

        /** 锁定状态开机完成（50 §8：解锁前也尝试重排）。 */
        const val ACTION_LOCKED_BOOT_COMPLETED: String = "android.intent.action.LOCKED_BOOT_COMPLETED"

        /** 精确闹钟权限状态变化（API 31+）。 */
        const val ACTION_EXACT_ALARM_PERMISSION_CHANGED: String =
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"

        /** 重排原因标记：系统广播。 */
        const val REASON_SYSTEM_BROADCAST: String = "systemBroadcast"
    }
}
