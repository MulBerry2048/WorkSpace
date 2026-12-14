package com.workspace.timetable.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.workspace.timetable.data.db.entity.PeriodEntity
import kotlinx.coroutines.flow.Flow

/**
 * 节次 DAO。（03 §6.9）
 *
 * 单独建表（03 §2.13）：逐节编辑不能变成读改写整串，且「这一格是几点到几点」每帧都要算。
 *
 * 保存整份节次的口径（03 §7.2）：校验合法性 → 清空该时间表全部 period →
 * 按节次号重编号后批量写入 → 若节数变化则同步 `timetable.periodCount`。
 * 读取侧在节次表为空时按 [PeriodEntity.DEFAULT_FIRST_PERIOD_START] 等常量**现算默认值，不落库**。
 */
@Dao
interface PeriodDao {

    /** 订阅某时间表的节次，节次号升序。（Flow 实时） */
    @Query("SELECT * FROM period WHERE timetableId = :timetableId ORDER BY indexNum ASC")
    fun observePeriods(timetableId: Long): Flow<List<PeriodEntity>>

    /** 取某时间表的节次，节次号升序。 */
    @Query("SELECT * FROM period WHERE timetableId = :timetableId ORDER BY indexNum ASC")
    suspend fun getPeriods(timetableId: Long): List<PeriodEntity>

    /** 取某时间表某节的节次行。 */
    @Query(
        """
        SELECT * FROM period
        WHERE timetableId = :timetableId AND indexNum = :indexNum
        LIMIT 1
        """,
    )
    suspend fun getPeriod(timetableId: Long, indexNum: Int): PeriodEntity?

    /** 批量整行写入（整份覆盖时先清空再写）。 */
    @Upsert
    suspend fun upsertAll(periods: List<PeriodEntity>)

    /** 清空某时间表节次。 */
    @Query("DELETE FROM period WHERE timetableId = :timetableId")
    suspend fun deleteByTimetable(timetableId: Long)

    /** 取全表（备份用），无显式排序。 */
    @Query("SELECT * FROM period")
    suspend fun getAllSnapshot(): List<PeriodEntity>

    /** 清空全表。 */
    @Query("DELETE FROM period")
    suspend fun deleteAll()
}
