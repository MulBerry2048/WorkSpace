package com.workspace.timetable.domain.repository.impl

import com.workspace.timetable.data.db.dao.ReminderRegistryDao
import com.workspace.timetable.data.db.entity.ReminderRegistryEntity
import com.workspace.timetable.domain.repository.ReminderRegistryRepository
import com.workspace.timetable.domain.repository.TransactionRunner
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [ReminderRegistryRepository] 的实现。仓储实现属 data 侧（见 [TimetableRepositoryImpl] 的说明）。
 */
@Singleton
class ReminderRegistryRepositoryImpl @Inject constructor(
    private val dao: ReminderRegistryDao,
    private val tx: TransactionRunner,
) : ReminderRegistryRepository {

    /** 依据 03 §6.7「按目标成组查旧行」。 */
    override suspend fun getByTarget(
        targetType: String,
        targetId: Long,
    ): List<ReminderRegistryEntity> = dao.getByTarget(targetType, targetId)

    /** 依据 03 §6.7「按触发时刻区间取」。 */
    override suspend fun getInRange(from: Long, to: Long): List<ReminderRegistryEntity> =
        dao.getInRange(from, to)

    /** 依据 03 §6.7「按触发时刻升序取全表」。 */
    override suspend fun getAll(): List<ReminderRegistryEntity> = dao.getAll()

    /** 依据 50 §3.2 第 3 步。 */
    override suspend fun getById(id: Long): ReminderRegistryEntity? = dao.getById(id)

    /** 依据 50 §3.1 第 9 步「插入后按返回的行 id 重新读出」。 */
    override suspend fun insert(entity: ReminderRegistryEntity): Long = dao.upsert(entity)

    /** 依据 50 §3.1 第 9 步。 */
    override suspend fun insertAll(entities: List<ReminderRegistryEntity>) {
        if (entities.isEmpty()) return
        tx.inTransaction { dao.upsertAll(entities) }
    }

    override suspend fun deleteById(id: Long) = dao.deleteById(id)

    /** 依据 50 §6.2「删除该目标的全部旧行」。 */
    override suspend fun deleteByTarget(targetType: String, targetId: Long) =
        dao.deleteByTarget(targetType, targetId)

    /**
     * 依据 50 §10 第 11 条：**必须先逐条取消系统闹钟再清表**。
     * 本方法只负责清表，「先取消闹钟」由调用方（ReminderScheduler）保证顺序。
     */
    override suspend fun deleteAll() = dao.deleteAll()

    override suspend fun markFired(id: Long, firedAt: Long) = dao.markFired(id, firedAt)

    /** 依据 50 §4.1「已触发行的保留时长 24 小时」。 */
    override suspend fun purgeFiredBefore(before: Long): Int = dao.purgeFiredBefore(before)

    /** 依据 03 §9.1「已注册 N 条 = 已触发时刻为空的注册行计数」。 */
    override suspend fun countPending(): Int = dao.countPending()

    override suspend fun countAll(): Int = dao.countAll()
}
