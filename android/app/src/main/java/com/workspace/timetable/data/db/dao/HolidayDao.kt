package com.workspace.timetable.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.workspace.timetable.data.db.entity.HolidayEntity
import kotlinx.coroutines.flow.Flow

/**
 * 节假日 DAO。（03 §6.8）
 *
 * 排序口径：日期列是定长零填充 `yyyy-MM-dd`，**字典序即时间序**，跨年连续，
 * 因此直接按列值升序排，不需要转毫秒（03 §5.1 / §6.8）。
 */
@Dao
interface HolidayDao {

    /** 订阅某时间表的节假日，日期升序。（Flow 实时） */
    @Query("SELECT * FROM holiday WHERE timetableId = :timetableId ORDER BY date ASC")
    fun observeHolidays(timetableId: Long): Flow<List<HolidayEntity>>

    /** 取某时间表的节假日，日期升序。 */
    @Query("SELECT * FROM holiday WHERE timetableId = :timetableId ORDER BY date ASC")
    suspend fun getHolidays(timetableId: Long): List<HolidayEntity>

    /** 按日期取一条（唯一性双保险：唯一索引之外再查一次）。 */
    @Query(
        """
        SELECT * FROM holiday
        WHERE timetableId = :timetableId AND date = :date
        LIMIT 1
        """,
    )
    suspend fun getByDate(timetableId: Long, date: String): HolidayEntity?

    /** 数某时间表节假日条数（上限 30 条判断用）。 */
    @Query("SELECT COUNT(*) FROM holiday WHERE timetableId = :timetableId")
    suspend fun countHolidays(timetableId: Long): Int

    /** 取某时间表的全部日期（提醒跳过判定用），无显式排序。 */
    @Query("SELECT date FROM holiday WHERE timetableId = :timetableId")
    suspend fun getDates(timetableId: Long): List<String>

    /** 订阅某时间表的全部日期（日历置灰用）。（Flow 实时） */
    @Query("SELECT date FROM holiday WHERE timetableId = :timetableId")
    fun observeDates(timetableId: Long): Flow<List<String>>

    /** 整行写入。 */
    @Upsert
    suspend fun upsert(holiday: HolidayEntity): Long

    /** 批量写入（恢复用）。 */
    @Upsert
    suspend fun upsertAll(holidays: List<HolidayEntity>)

    /** 按主键删。 */
    @Query("DELETE FROM holiday WHERE id = :id")
    suspend fun deleteById(id: Long)

    /** 清空某时间表全部节假日。 */
    @Query("DELETE FROM holiday WHERE timetableId = :timetableId")
    suspend fun deleteByTimetable(timetableId: Long)

    /** 取全表（备份用），时间表 id 升序再按日期升序。 */
    @Query("SELECT * FROM holiday ORDER BY timetableId ASC, date ASC")
    suspend fun getAllSnapshot(): List<HolidayEntity>

    /** 清空全表。 */
    @Query("DELETE FROM holiday")
    suspend fun deleteAll()
}
