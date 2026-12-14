package com.workspace.timetable.ui.screens.todo.data

import android.app.AlarmManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.workspace.timetable.system.reminder.ReminderNotificationChannels

/**
 * 三个「系统事实」的探针，供待办设置页生成权限行下方那**一行**提示（50 §4.6 L292/L295/L363）。
 *
 * ## 为什么单独成类，而不是直接在 ViewModel 里查
 *
 * 1. **ViewModel 不持 Context**：Compose 侧不该为了查一次系统状态就把 Activity context 传进 VM，
 *    那是内存泄漏的经典来源。
 * 2. **`ui/screens/todo/` 不直接 import `system/reminder`**：分层上 ui 只该看见本簇的端口，
 *    由端口实现去碰 system 层。本类在 `data/` 下，属于「端口的实现细节」。
 * 3. **可测**：三个事实是纯 boolean 输入，规则（优先级与文案）在
 *    [com.workspace.timetable.ui.screens.todo.logic.TodoSettingsLogic.pickSystemHint] 里被 278 条断言覆盖，
 *    本类只负责「取事实」。
 *
 * ## 为什么不缓存
 *
 * `50 §2.6` 明确「权限每次现查、不缓存」。用户可能在应用外关掉渠道再回来，
 * 缓存会让提示行继续显示「一切正常」，而那正是本缺口要消灭的静默失效。
 */
class TodoSystemHintProbe(private val context: Context) {

    /** 渠道被关闭（`ReminderNotificationChannels` 已实现，此处只是调用）。 */
    fun isChannelClosed(): Boolean = runCatching {
        ReminderNotificationChannels.isBaseChannelDisabled(context)
    }.getOrDefault(false)

    /** 已加入电池优化白名单（取反后才是「有后台限制」）。 */
    fun isBatteryOptimizedOut(): Boolean = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }.getOrDefault(false)

    /** 精确闹钟未授权（API 31 起才有该权限，更低版本恒为已授权）。 */
    fun isExactAlarmMissing(): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@runCatching false
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return@runCatching true
        !am.canScheduleExactAlarms()
    }.getOrDefault(false)
}
