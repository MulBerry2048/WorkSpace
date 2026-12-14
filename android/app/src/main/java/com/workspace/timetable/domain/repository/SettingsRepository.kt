package com.workspace.timetable.domain.repository

import com.workspace.timetable.data.db.entity.SettingEntity

/**
 * 设置仓库抽象（**提醒域与备份域专用**；通用读写由 data 侧 `SettingsStore` 直接提供）。
 *
 * 依据 03 §2.10 键空间与 03 §6.6「设置 DAO」；依据 50 §6.1「读设置时的兜底值」。
 *
 * 本接口只暴露提醒与备份两域需要的键，避免 domain 变成设置键的第二个真相源：
 * 通用键读写请直接用 `data.settings.SettingsStore`（它是**唯一**写入口）。
 */
interface SettingsRepository {

    // ───────────────────────────────────────────── 提醒域（50 §6.1）

    /** 提醒总开关；默认**真**（50 §6.1：缺省时视为开启）。 */
    suspend fun reminderMaster(): Boolean

    /** 全局「开始后不响铃」默认值；默认**真**（50 §6.1）。 */
    suspend fun reminderNoRingAfterStart(): Boolean

    /** 延后间隔分钟数；读不到或值不大于 0 时用 **15** 分钟兜底（50 §3.2 第 6 步）。 */
    suspend fun reminderSnoozeInterval(): Int

    /** 某时间表的开学日 `yyyy-MM-dd`；不存在返回 null（50 §6.1：不判周次，全部周命中）。 */
    suspend fun timetableStartDate(timetableId: Long): String?

    /** 某时间表的每周起始日；只有 7 按周日，其余一律按周一（50 §6.1）。 */
    suspend fun timetableWeekStartDay(timetableId: Long): Int

    /**
     * 当前选中的**时间表** id；键不存在或解析失败返回 0（0 = 没给）。
     *
     * 注意是**时间表** id，不是课表 id（03 §10.4 第 59、60 条：两个 id 空间不得混用）。
     */
    suspend fun currentTimetableId(): Long

    // ───────────────────────────────────────────── 备份域（51 §4.10 / §2.3）

    /** 上次备份时刻（epoch 毫秒）；0 视为从未备份（51 §5）。 */
    suspend fun lastBackupAt(): Long

    /** 写上次备份时刻（只有 `.bak` 导出成功才更新，CSV 与日志都不更新）。 */
    suspend fun setLastBackupAt(epochMillis: Long)

    /** 自动备份开关；默认**开**（51 §2.2）。 */
    suspend fun autoBackup(): Boolean

    /** 自动备份频率档 `daily` / `weekly`；默认 `weekly`（51 §5）。 */
    suspend fun autoBackupFreq(): String

    /** 恢复前是否先备份当前数据；默认**开**（51 §5）。 */
    suspend fun backupBeforeRestore(): Boolean

    /** 最近一次自动备份失败原因；空串或 null 表示无失败记录（51 §2.3）。 */
    suspend fun autoBackupError(): String?

    /** 写自动备份失败原因（成功后传 null 清除）。 */
    suspend fun setAutoBackupError(reason: String?)

    // ───────────────────────────────────────────── 备份恢复用

    /** 取全表设置快照（用户设置分项）。（51 §4.3） */
    suspend fun snapshotAll(): List<SettingEntity>

    /** 批量替换设置（覆盖恢复用：先清空整表再写入）。（51 §4.7） */
    suspend fun replaceAll(settings: List<SettingEntity>)

    /** 清空设置表但**保留**「上次备份」这一条。（51 §3.5 第 3 步） */
    suspend fun clearAllButLastBackup()
}
