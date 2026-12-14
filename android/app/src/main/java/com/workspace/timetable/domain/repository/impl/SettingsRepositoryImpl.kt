package com.workspace.timetable.domain.repository.impl

import com.workspace.timetable.data.db.dao.SettingDao
import com.workspace.timetable.data.db.entity.SettingEntity
import com.workspace.timetable.data.db.entity.SettingKeys
import com.workspace.timetable.domain.repository.SettingsRepository
import com.workspace.timetable.domain.repository.TransactionRunner
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [SettingsRepository] 的实现。
 *
 * 全部写入走 `INSERT OR REPLACE`（DAO 的 `put` / `putAll`），**绝不走 UPDATE**：
 * SQLite 的 `UPDATE` 命中不存在的行会静默成功（affected rows = 0，不报错），
 * 表现为「界面显示改了、重进又变回去」的幽灵故障（任务书铁律第 2 条、03 §10.2）。
 */
@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val settingDao: SettingDao,
    private val tx: TransactionRunner,
    private val clock: () -> Long,
) : SettingsRepository {

    /** 依据 50 §6.1：键缺失时视为**开启**。 */
    override suspend fun reminderMaster(): Boolean =
        when (settingDao.getValue(SettingKeys.REMINDER_MASTER)) {
            null -> true
            "true" -> true
            else -> false
        }

    /** 依据 50 §6.1：键缺失时视为「开始后不响铃」为**真**。 */
    override suspend fun reminderNoRingAfterStart(): Boolean =
        when (settingDao.getValue(SettingKeys.REMINDER_NO_RING_AFTER_START)) {
            null -> true
            "true" -> true
            else -> false
        }

    /** 依据 50 §3.2 第 6 步：读不到或值不大于 0 时用 **15** 分钟兜底。 */
    override suspend fun reminderSnoozeInterval(): Int {
        val raw = settingDao.getValue(SettingKeys.REMINDER_SNOOZE_INTERVAL)?.toIntOrNull()
        return if (raw == null || raw <= 0) DEFAULT_SNOOZE_INTERVAL else raw
    }

    /** 依据 50 §6.1：`timetable.<id>.startDate`；不存在返回 null（不判周次）。 */
    override suspend fun timetableStartDate(timetableId: Long): String? =
        settingDao.getValue(SettingKeys.timetableStartDate(timetableId))

    /** 依据 50 §6.1：只有值为 7 时按周日，其余一律按周一。 */
    override suspend fun timetableWeekStartDay(timetableId: Long): Int {
        val raw = settingDao.getValue(SettingKeys.timetableWeekStartDay(timetableId))?.toIntOrNull()
        return if (raw == 7) 7 else 1
    }

    /** 依据 03 §10.4 第 59、60 条：读的是**时间表** id；缺失或解析失败返回 0。 */
    override suspend fun currentTimetableId(): Long =
        settingDao.getValue(SettingKeys.APP_CURRENT_TIMETABLE_ID)?.toLongOrNull() ?: 0L

    /** 依据 51 §5：值为 0 视为从未备份。 */
    override suspend fun lastBackupAt(): Long =
        settingDao.getValue(SettingKeys.APP_LAST_BACKUP_AT)?.toLongOrNull() ?: 0L

    /** 依据 51 §3.1 第 10 步：只有 `.bak` 导出成功才更新。 */
    override suspend fun setLastBackupAt(epochMillis: Long) {
        settingDao.put(SettingEntity(SettingKeys.APP_LAST_BACKUP_AT, epochMillis.toString(), clock()))
    }

    /** 依据 51 §2.2：自动备份开关默认**开**。 */
    override suspend fun autoBackup(): Boolean =
        when (settingDao.getValue(SettingKeys.APP_AUTO_BACKUP)) {
            null -> true
            "true" -> true
            else -> false
        }

    /** 依据 51 §5：频率默认 `weekly`。 */
    override suspend fun autoBackupFreq(): String =
        settingDao.getValue(SettingKeys.APP_AUTO_BACKUP_FREQ) ?: DEFAULT_BACKUP_FREQ

    /** 依据 51 §5：恢复前自动备份默认**开**。 */
    override suspend fun backupBeforeRestore(): Boolean =
        when (settingDao.getValue(SettingKeys.APP_BACKUP_BEFORE_RESTORE)) {
            null -> true
            "true" -> true
            else -> false
        }

    /** 依据 51 §2.3：非空即表示最近一次自动备份失败。 */
    override suspend fun autoBackupError(): String? =
        settingDao.getValue(SettingKeys.APP_AUTO_BACKUP_ERROR)?.takeIf { it.isNotBlank() }

    /** 依据 51 §2.3：成功后删除该键（传 null 即删）。 */
    override suspend fun setAutoBackupError(reason: String?) {
        if (reason.isNullOrBlank()) {
            settingDao.delete(SettingKeys.APP_AUTO_BACKUP_ERROR)
        } else {
            settingDao.put(
                SettingEntity(SettingKeys.APP_AUTO_BACKUP_ERROR, reason, clock()),
            )
        }
    }

    /** 依据 51 §4.3「用户设置分项：setting 全表」。 */
    override suspend fun snapshotAll(): List<SettingEntity> = settingDao.getAll()

    /** 依据 51 §4.7「设置分项在覆盖模式下是清空整张设置表 → 写入备份里的全部设置项」。 */
    override suspend fun replaceAll(settings: List<SettingEntity>) {
        tx.inTransaction {
            settingDao.deleteAll()
            if (settings.isNotEmpty()) settingDao.putAll(settings)
        }
    }

    /**
     * 依据 51 §3.5 第 3 步：清空设置表但**保留**「上次备份」。
     *
     * 先读出来、清空、再原样写回。不清掉这条会让界面把
     * 「上次备份 2026-11-10 22:14」显示成「从未备份」，而用户的备份文件其实还在。
     */
    override suspend fun clearAllButLastBackup() {
        tx.inTransaction {
            val lastBackup = settingDao.getValue(SettingKeys.APP_LAST_BACKUP_AT)
            settingDao.deleteAll()
            if (lastBackup != null) {
                settingDao.put(
                    SettingEntity(SettingKeys.APP_LAST_BACKUP_AT, lastBackup, clock()),
                )
            }
        }
    }

    companion object {
        /** 50 §4.1：延后间隔兜底值 15 分钟。 */
        const val DEFAULT_SNOOZE_INTERVAL: Int = 15

        /** 51 §5：自动备份频率默认值。 */
        const val DEFAULT_BACKUP_FREQ: String = "weekly"
    }
}
