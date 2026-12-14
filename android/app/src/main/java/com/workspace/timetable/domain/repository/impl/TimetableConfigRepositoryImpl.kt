package com.workspace.timetable.domain.repository.impl

import com.workspace.timetable.data.db.dao.CourseExceptionDao
import com.workspace.timetable.data.db.dao.HolidayDao
import com.workspace.timetable.data.db.dao.PeriodDao
import com.workspace.timetable.data.db.entity.CourseExceptionEntity
import com.workspace.timetable.data.db.entity.HolidayEntity
import com.workspace.timetable.data.db.entity.PeriodEntity
import com.workspace.timetable.domain.repository.TimetableConfigRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [TimetableConfigRepository] 的实现。仓储实现属 data 侧（见 [TimetableRepositoryImpl] 的说明）。
 */
@Singleton
class TimetableConfigRepositoryImpl @Inject constructor(
    private val holidayDao: HolidayDao,
    private val courseExceptionDao: CourseExceptionDao,
    private val periodDao: PeriodDao,
) : TimetableConfigRepository {

    /** 依据 03 §6.8。 */
    override fun observeHolidays(timetableId: Long): Flow<List<HolidayEntity>> =
        holidayDao.observeHolidays(timetableId)

    /** 依据 03 §6.8「按课表取节假日日期集合」。 */
    override suspend fun getHolidayDates(timetableId: Long): Set<String> =
        holidayDao.getDates(timetableId).toSet()

    /**
     * 依据 03 §4.2「同一（时间表, 日期）只有一条节假日」：先按日期查一次再写（双保险）。
     *
     * @return 已存在时返回 false
     */
    override suspend fun addHoliday(holiday: HolidayEntity): Boolean {
        val existing = holidayDao.getByDate(holiday.timetableId, holiday.date)
        if (existing != null) return false
        holidayDao.upsert(holiday)
        return true
    }

    /** 依据 03 §6.8。 */
    override suspend fun deleteHoliday(id: Long) = holidayDao.deleteById(id)

    /** 依据 51 §4.3「节假日全表进备份」。 */
    override suspend fun getAllHolidaysSnapshot(): List<HolidayEntity> = holidayDao.getAllSnapshot()

    /** 依据 03 §2.12「同一时间表下最多 30 条」。 */
    override suspend fun countHolidays(timetableId: Long): Int = holidayDao.countHolidays(timetableId)

    /** 依据 03 §6.10。 */
    override fun observeExceptions(scheduleId: Long): Flow<List<CourseExceptionEntity>> =
        courseExceptionDao.observeBySchedule(scheduleId)

    /** 依据 03 §6.10。 */
    override suspend fun getExceptions(scheduleId: Long): List<CourseExceptionEntity> =
        courseExceptionDao.getBySchedule(scheduleId)

    /** 依据 03 §6.10「取某规则某日的例外（只取一条）」。 */
    override suspend fun getException(courseId: Long, weekIndex: Int): CourseExceptionEntity? =
        courseExceptionDao.getException(courseId, weekIndex)

    /**
     * 依据 03 §4.2「同一（课程, 周次）只有一条例外」：
     * 先按（课程, 周次）查旧行拿主键再覆盖。
     */
    override suspend fun upsertException(exception: CourseExceptionEntity): Long {
        val existing = courseExceptionDao.getException(exception.courseId, exception.weekIndex)
        return courseExceptionDao.upsert(exception.copy(id = existing?.id ?: 0L))
    }

    /** 依据 03 §6.10。 */
    override suspend fun deleteException(courseId: Long, weekIndex: Int) =
        courseExceptionDao.deleteException(courseId, weekIndex)

    /** 依据 51 §4.3「单周例外全表进备份」。 */
    override suspend fun getAllExceptionsSnapshot(): List<CourseExceptionEntity> =
        courseExceptionDao.getAllSnapshot()

    /** 依据 03 §6.9。 */
    override suspend fun getPeriods(timetableId: Long): List<PeriodEntity> =
        periodDao.getPeriods(timetableId)

    /** 依据 51 §4.3「逐节时间全表进备份」。 */
    override suspend fun getAllPeriodsSnapshot(): List<PeriodEntity> = periodDao.getAllSnapshot()
}
