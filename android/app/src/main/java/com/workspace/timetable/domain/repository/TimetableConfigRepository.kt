package com.workspace.timetable.domain.repository

import com.workspace.timetable.data.db.entity.HolidayEntity
import com.workspace.timetable.data.db.entity.PeriodEntity
import com.workspace.timetable.data.db.entity.CourseExceptionEntity
import kotlinx.coroutines.flow.Flow

/**
 * 课表维度配置仓库：节次、节假日、单周例外。
 *
 * 依据 03 §6.8「节假日 DAO」、§6.9「节次 DAO」、§6.10「单周例外 DAO」。
 *
 * 为什么单独拆一个仓库而不塞进 [TimetableRepository]：三者都是「课表 / 时间表维度」的
 * 配置数据，读写频率与生命周期与课程不同（03 §10.1 第 12 条：节假日上限 30 条、
 * 节次整份覆盖、例外按周覆盖），混在一起会让接口变成 40 个方法的大泥球。
 */
interface TimetableConfigRepository {

    // ───────────────────────────────────────────── 节假日

    /** 订阅某时间表的节假日，按日期升序。（03 §6.8） */
    fun observeHolidays(timetableId: Long): Flow<List<HolidayEntity>>

    /** 取某时间表的节假日日期集合（提醒跳过用）。（03 §6.8 / 50 §2.1） */
    suspend fun getHolidayDates(timetableId: Long): Set<String>

    /**
     * 新增节假日。
     *
     * 依据 03 §4.2「同一（时间表, 日期）只有一条节假日」：唯一索引 + 写入前先按日期查一次（双保险）。
     *
     * @return 已存在时返回 false（页面提示「该日期已在节假日列表中」）
     */
    suspend fun addHoliday(holiday: HolidayEntity): Boolean

    /** 删除节假日。（03 §6.8） */
    suspend fun deleteHoliday(id: Long)

    /** 取全部节假日快照（备份用）。（51 §4.3） */
    suspend fun getAllHolidaysSnapshot(): List<HolidayEntity>

    /** 数某时间表的节假日条数（上限 30 条，03 §2.12）。 */
    suspend fun countHolidays(timetableId: Long): Int

    // ───────────────────────────────────────────── 单周例外

    /** 订阅某课表的单周例外。（03 §6.10） */
    fun observeExceptions(scheduleId: Long): Flow<List<CourseExceptionEntity>>

    /** 取某课表的单周例外（提醒按周取用）。（03 §6.10） */
    suspend fun getExceptions(scheduleId: Long): List<CourseExceptionEntity>

    /** 取某课程某周的例外（只取一条）。（03 §6.10） */
    suspend fun getException(courseId: Long, weekIndex: Int): CourseExceptionEntity?

    /**
     * 写一条单周例外。
     *
     * 依据 03 §4.2「同一（课程, 周次）只有一条例外」：先按（课程, 周次）查旧行拿主键再覆盖。
     */
    suspend fun upsertException(exception: CourseExceptionEntity): Long

    /** 删某课程某周的例外。（03 §6.10） */
    suspend fun deleteException(courseId: Long, weekIndex: Int)

    /** 取全部例外快照（备份用）。 */
    suspend fun getAllExceptionsSnapshot(): List<CourseExceptionEntity>

    // ───────────────────────────────────────────── 节次

    /** 取某时间表全部节次（按节次号升序）。（03 §6.9） */
    suspend fun getPeriods(timetableId: Long): List<PeriodEntity>

    /** 取全部节次快照（备份用）。（51 §4.3） */
    suspend fun getAllPeriodsSnapshot(): List<PeriodEntity>
}
