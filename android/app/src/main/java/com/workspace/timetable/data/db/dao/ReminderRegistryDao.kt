package com.workspace.timetable.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.workspace.timetable.data.db.entity.ReminderRegistryEntity

/**
 * 提醒注册表 DAO。（03 §6.7）
 *
 * ### 计数口径是硬约束
 * 页面上的「已注册 N 条」必须用「已触发时刻为空」的口径 [countPending]，
 * **不能数全表**：数全表会让用户每收一条通知数字都不下降，因为触发过的行仍留在表里。
 *
 * ### 重排必须成组删旧再写新
 * 按「类型 + 目标 id」成组删：[deleteByTarget]。不成组删会累积重复行，
 * 导入 500 门课时注册表膨胀（03 §10.3 第 57 条）。
 */
@Dao
interface ReminderRegistryDao {

    /** 取某目标的全部注册行，无显式排序。 */
    @Query(
        """
        SELECT * FROM reminder_registry
        WHERE targetType = :targetType AND targetId = :targetId
        """,
    )
    suspend fun getByTarget(targetType: String, targetId: Long): List<ReminderRegistryEntity>

    /** 取某时间区间内的注册行，触发时刻升序。 */
    @Query(
        """
        SELECT * FROM reminder_registry
        WHERE fireAt >= :from AND fireAt <= :to
        ORDER BY fireAt ASC
        """,
    )
    suspend fun getInRange(from: Long, to: Long): List<ReminderRegistryEntity>

    /** 取同一唤醒组的全部行，触发时刻升序。 */
    @Query(
        """
        SELECT * FROM reminder_registry
        WHERE wakeGroupKey = :wakeGroupKey
        ORDER BY fireAt ASC
        """,
    )
    suspend fun getByWakeGroup(wakeGroupKey: Long): List<ReminderRegistryEntity>

    /** 取全表（取消全部闹钟用），触发时刻升序。 */
    @Query("SELECT * FROM reminder_registry ORDER BY fireAt ASC")
    suspend fun getAll(): List<ReminderRegistryEntity>

    /** 按主键取一行（到点接收器用；行不存在要跳过而不是抛异常）。 */
    @Query("SELECT * FROM reminder_registry WHERE id = :id")
    suspend fun getById(id: Long): ReminderRegistryEntity?

    /** 整行写入；返回主键（新建时拿到库分配的行 id 作为闹钟请求码）。 */
    @Upsert
    suspend fun upsert(entity: ReminderRegistryEntity): Long

    /** 批量整行写入。 */
    @Upsert
    suspend fun upsertAll(entities: List<ReminderRegistryEntity>)

    /** 按主键删一行。 */
    @Query("DELETE FROM reminder_registry WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** 按目标批量删（重排时先删旧行）。 */
    @Query(
        """
        DELETE FROM reminder_registry
        WHERE targetType = :targetType AND targetId = :targetId
        """,
    )
    suspend fun deleteByTarget(targetType: String, targetId: Long)

    /** 清空全表（取消全部闹钟时用；**先取消系统闹钟再删行**，03 §10.2 第 27 条）。 */
    @Query("DELETE FROM reminder_registry")
    suspend fun deleteAll()

    /** 标记已触发（写实际触发时刻）；重复广播时靠 [getById] 的 firedAt 非空跳过。 */
    @Query("UPDATE reminder_registry SET firedAt = :firedAt WHERE id = :id")
    suspend fun markFired(id: Long, firedAt: Long)

    /** 回收已触发且触发时刻早于截止时刻的行，返回删除行数。 */
    @Query(
        """
        DELETE FROM reminder_registry
        WHERE firedAt IS NOT NULL AND firedAt < :before
        """,
    )
    suspend fun purgeFiredBefore(before: Long): Int

    /**
     * 数「还没响」的条数（页面「已注册 N 条」用）。
     *
     * **必须用这个口径**，不能用全表计数（03 §6.7 / §10.3 第 50 条）。
     */
    @Query("SELECT COUNT(*) FROM reminder_registry WHERE firedAt IS NULL")
    suspend fun countPending(): Int

    /** 数全表条数（**仅内部一致性检查**，不得用于页面显示「已注册 N 条」）。 */
    @Query("SELECT COUNT(*) FROM reminder_registry")
    suspend fun countAll(): Int
}
