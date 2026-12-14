package com.workspace.timetable.domain.repository

import com.workspace.timetable.data.db.entity.ReminderRegistryEntity

/**
 * 提醒注册表仓库抽象。
 *
 * 依据 03 §6.7「提醒注册表 DAO」与 50 §6.2「写哪些表、写什么」。
 *
 * **两条口径不得混用**（03 §6.7 / §9.1）：
 * - 页面「已注册 N 条」用 [countPending]（已触发时刻为空），**不能数全表**；
 * - 回收判据是「已触发且已触发超过 24 小时」。
 */
interface ReminderRegistryRepository {

    /** 按「目标类型 + 目标 id」查旧行（重排前删旧行用）。（03 §6.7） */
    suspend fun getByTarget(targetType: String, targetId: Long): List<ReminderRegistryEntity>

    /** 按触发时刻区间取待注册行。（03 §6.7） */
    suspend fun getInRange(from: Long, to: Long): List<ReminderRegistryEntity>

    /** 取全部行，按触发时刻升序（全量重排前逐条取消闹钟用）。（03 §6.7） */
    suspend fun getAll(): List<ReminderRegistryEntity>

    /** 取单行（到点接收器查行用）。（50 §3.2 第 3 步「同步查注册表该 id 的行」） */
    suspend fun getById(id: Long): ReminderRegistryEntity?

    /** 写一行；返回库分配的主键（插入后按返回 id 重新读出）。（50 §3.1 第 9 步） */
    suspend fun insert(entity: ReminderRegistryEntity): Long

    /** 批量写行。 */
    suspend fun insertAll(entities: List<ReminderRegistryEntity>)

    /** 删单行。 */
    suspend fun deleteById(id: Long)

    /** 删某目标的全部旧行（重排前、总开关关闭时）。（50 §6.2） */
    suspend fun deleteByTarget(targetType: String, targetId: Long)

    /** 清空整表（全量重排、恢复备份、清空数据前，**必须先逐条取消系统闹钟**）。（50 §10 第 11 条） */
    suspend fun deleteAll()

    /** 写「已触发时刻」。（50 §3.2 第 9 步） */
    suspend fun markFired(id: Long, firedAt: Long)

    /** 回收「已触发且已触发早于截止时刻」的行，返回回收条数。（50 §3.2 第 9 步、§4.1 保留 24 小时） */
    suspend fun purgeFiredBefore(before: Long): Int

    /** 未触发条数（页面「已注册 N 条」用它，**不能数全表**）。（03 §9.1） */
    suspend fun countPending(): Int

    /** 全表条数（仅供内部一致性检查与调试）。 */
    suspend fun countAll(): Int
}
