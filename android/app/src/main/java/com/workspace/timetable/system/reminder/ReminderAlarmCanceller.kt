package com.workspace.timetable.system.reminder

import com.workspace.timetable.system.backup.BackupRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [BackupRepository.AlarmCanceller] 端口在提醒模块侧的实现。
 *
 * ### 为什么需要这个端口（51 §3.2 第 11 步 / 50 §8 末行）
 * 恢复与清空数据时**必须先逐条取消系统闹钟、再清空提醒注册表**，顺序不能反。
 * 反了之后的后果：注册表行已被删，再也构造不出与注册时相同的 PendingIntent，
 * 系统里的闹钟会永久留下（幽灵闹钟），用户会在恢复完数据后的几天里收到
 * 指向已删除课程的通知——比「提醒不响」难排查得多。
 *
 * ### 为什么实现放在 `system/reminder/` 而不是 `system/backup/`
 * 端口（接口）由备份模块定义，实现由提醒模块提供——这样备份模块**不依赖**提醒调度器，
 * 两个模块可以各自编译、各自测。依赖方向是「备份 → 端口 ← 提醒」，没有环。
 *
 * ### 为什么这里能安全调 `cancelAllAlarms()`
 * 它在 [ReminderRepository] 里的实现是「遍历注册表全部行，逐行调 `scheduler.cancel(row)`」，
 * **只碰系统闹钟、不改数据库**。清空注册表由备份模块在它自己的事务里负责（见端口 KDoc），
 * 因此这里不会与备份的恢复事务产生嵌套写。
 */
@Singleton
class ReminderAlarmCanceller @Inject constructor(
    private val reminderRepository: ReminderRepository,
) : BackupRepository.AlarmCanceller {

    /** 取消全部系统闹钟（不改数据库）。 */
    override suspend fun cancelAll() {
        reminderRepository.cancelAllAlarms()
    }
}
