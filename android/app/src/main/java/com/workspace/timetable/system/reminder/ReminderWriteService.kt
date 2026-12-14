package com.workspace.timetable.system.reminder

import android.util.Log
import com.workspace.timetable.data.db.entity.ReminderRegistryEntity
import com.workspace.timetable.domain.reminder.ReminderDraft
import com.workspace.timetable.domain.repository.ReminderRegistryRepository
import com.workspace.timetable.domain.repository.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * **写侧服务**：把提醒草稿写进注册表并注册系统闹钟（不读业务表）。
 *
 * 与 [ReminderSourceService] 的分工（总组长判据：构造器依赖 ≤ 5 个类型）：
 * - 读侧：依赖 5 个 Repository，产出 `List<ReminderDraft>`；
 * - 本类：依赖 3 个类型（注册表仓库、设置仓库、调度器），只做写与注册。
 *
 * ### 顺序硬约束（50 §10 第 11 条，**不得颠倒**）
 * **必须先逐条取消系统闹钟，再清空注册表**。行删掉之后再也构造不出同一个闹钟句柄，
 * 系统里的闹钟会永久留下（幽灵闹钟），比「提醒不响」更难排查。
 */
@Singleton
class ReminderWriteService @Inject constructor(
    private val registry: ReminderRegistryRepository,
    private val settingsRepository: SettingsRepository,
    private val scheduler: ReminderScheduler,
) {

    /** 提醒总开关；缺失视为开启（50 §6.1）。 */
    suspend fun isMasterEnabled(): Boolean = settingsRepository.reminderMaster()

    /** 延后间隔分钟数；读不到或 ≤ 0 用 15 分钟兜底（50 §3.2 第 6 步）。 */
    suspend fun snoozeIntervalMinutes(): Int = settingsRepository.reminderSnoozeInterval()

    /** 单行查询（到点接收器用，50 §3.2 第 3 步）。 */
    suspend fun getById(id: Long): ReminderRegistryEntity? = registry.getById(id)

    /** 写「已触发时刻」（50 §3.2 第 9 步）。 */
    suspend fun markFired(id: Long, firedAt: Long) = registry.markFired(id, firedAt)

    /** 回收「已触发且已触发早于截止时刻」的行（50 §3.2 第 9 步、§4.1）。 */
    suspend fun purgeFiredBefore(before: Long): Int = registry.purgeFiredBefore(before)

    /** 页面「已注册 N 条」（03 §9.1：已触发时刻为空的行计数）。 */
    suspend fun pendingCount(): Int = registry.countPending()

    /** 精确闹钟是否可用（权限每次现查，50 §2.6）。 */
    fun canScheduleExact(): Boolean = scheduler.canScheduleExact()

    /**
     * 清空注册表并重新写入（调用方已取消过旧闹钟时用）。
     *
     * @return 注册成功的条数
     */
    suspend fun replaceAll(drafts: List<ReminderDraft>): Int {
        cancelAllAlarms()
        registry.deleteAll()
        if (!isMasterEnabled()) return 0
        return persistAndSchedule(drafts)
    }

    /** 替换单个目标的注册行（先取消旧闹钟、再删旧行、再写新行）。 */
    suspend fun replaceTarget(
        targetType: String,
        targetId: Long,
        drafts: List<ReminderDraft>,
    ): Int {
        registry.getByTarget(targetType, targetId).forEach { scheduler.cancel(it) }
        registry.deleteByTarget(targetType, targetId)
        if (!isMasterEnabled()) return 0
        return persistAndSchedule(drafts)
    }

    /** 取消全部系统闹钟（**只碰系统闹钟、不改数据库**）。 */
    suspend fun cancelAllAlarms() {
        registry.getAll().forEach { scheduler.cancel(it) }
    }

    /** 批量入库（插入后回读拿 id）并逐条注册闹钟。 */
    private suspend fun persistAndSchedule(drafts: List<ReminderDraft>): Int {
        if (drafts.isEmpty()) return 0
        var registered = 0
        for (draft in drafts) {
            // 50 §3.1 第 9 步：插入后按返回的行 id 重新读出，得到带 id 的行
            val rowId = registry.insert(draft.toEntity())
            if (rowId <= 0L) continue
            val row = registry.getById(rowId) ?: continue
            // 50 §3.1 第 10 步：注册结果分精确 / 降级窗口 / 跳过三种
            if (scheduler.schedule(row) != ReminderScheduler.RegisterResult.SKIPPED) registered++
        }
        Log.i(TAG, "注册完成：草稿 ${drafts.size} 条，成功 $registered 条")
        return registered
    }

    companion object {
        private const val TAG = "ReminderWriteService"
    }
}

/** domain 草稿 → 注册表实体（03 §2.11 逐字段）。 */
internal fun ReminderDraft.toEntity(): ReminderRegistryEntity = ReminderRegistryEntity(
    targetType = targetType.raw,
    targetId = targetId,
    fireAt = fireAt,
    wakeGroupKey = wakeGroupKey,
    title = title,
    body = body,
    channel = channel,
    routeUri = routeUri,
    alarmRequestCode = alarmRequestCode,
    occurrenceAt = occurrenceAt,
    vibrate = vibrate,
    ring = ring,
    afterStartPolicy = afterStartPolicy,
)
