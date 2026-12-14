package com.workspace.timetable.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.model.OwnerCount
import kotlinx.coroutines.flow.Flow

/**
 * 交付物 DAO。（03 §6.5）
 *
 * deliverable **没有外键**：删归属行不会级联，必须由仓库按归属类型显式清理，
 * 否则留下孤儿行仍被导出与统计（03 §3.1）。
 */
@Dao
interface DeliverableDao {

    /** 订阅某归属的全部交付物，创建时刻升序。（Flow 实时） */
    @Query(
        """
        SELECT * FROM deliverable
        WHERE ownerType = :ownerType AND ownerId = :ownerId
        ORDER BY createdAt ASC
        """,
    )
    fun observeByOwner(ownerType: String, ownerId: Long): Flow<List<DeliverableEntity>>

    /** 取某归属的全部交付物（编辑页一次性快照），创建时刻升序。 */
    @Query(
        """
        SELECT * FROM deliverable
        WHERE ownerType = :ownerType AND ownerId = :ownerId
        ORDER BY createdAt ASC
        """,
    )
    suspend fun getByOwner(ownerType: String, ownerId: Long): List<DeliverableEntity>

    /** 取某归属类型的全部交付物，无显式排序。 */
    @Query("SELECT * FROM deliverable WHERE ownerType = :ownerType")
    suspend fun getByOwnerType(ownerType: String): List<DeliverableEntity>

    /** 按主键取一行（删除前查归属用）。 */
    @Query("SELECT * FROM deliverable WHERE id = :id")
    suspend fun getById(id: Long): DeliverableEntity?

    /** 取全表（统计与导出用），无显式排序。 */
    @Query("SELECT * FROM deliverable")
    suspend fun getAll(): List<DeliverableEntity>

    /**
     * 按归属分组数条数，返回「归属 id → 条数」。
     *
     * 这是「每行右侧显示 N 项交付物」的唯一来源，**页面侧不得逐行查询**。
     * 只返回计数大于 0 的组（GROUP BY 天然如此）。
     */
    @Query(
        """
        SELECT ownerId AS ownerId, COUNT(*) AS cnt
        FROM deliverable
        WHERE ownerType = :ownerType
        GROUP BY ownerId
        """,
    )
    suspend fun countByOwner(ownerType: String): List<OwnerCount>

    /** 整行写入交付物。 */
    @Upsert
    suspend fun upsert(deliverable: DeliverableEntity): Long

    /** 批量整行写入交付物（恢复与整组覆盖用）。 */
    @Upsert
    suspend fun upsertAll(deliverables: List<DeliverableEntity>)

    /** 只改已完成标志与完成时刻。 */
    @Query("UPDATE deliverable SET done = :done, doneAt = :doneAt WHERE id = :id")
    suspend fun updateDone(id: Long, done: Boolean, doneAt: Long?)

    /** 按主键删交付物。 */
    @Query("DELETE FROM deliverable WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** 清空某归属的全部交付物。 */
    @Query("DELETE FROM deliverable WHERE ownerType = :ownerType AND ownerId = :ownerId")
    suspend fun deleteByOwner(ownerType: String, ownerId: Long)

    /** 物理清空整表。 */
    @Query("DELETE FROM deliverable")
    suspend fun deleteAll()

    /** 取最早的创建时刻作为「自开始使用」起点；无交付物时返回 null。 */
    @Query("SELECT MIN(createdAt) FROM deliverable")
    suspend fun earliestCreatedAt(): Long?
}
