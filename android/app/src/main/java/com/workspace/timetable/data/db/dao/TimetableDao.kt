package com.workspace.timetable.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.ScheduleEntity
import com.workspace.timetable.data.db.entity.TimetableEntity
import kotlinx.coroutines.flow.Flow

/**
 * 课表 DAO：时间表 / 课表 / 课程三张表的全部查询与写入语义。（03 §6.1，33 条逐条兑现）
 *
 * ### 两条会静默毁数据的铁律
 *
 * 1. **父表禁用 `@Insert(onConflict = REPLACE)`，一律 `@Upsert` 或 `@Update`。**
 *    REPLACE 的实现是「先删再插」，会触发 `ON DELETE CASCADE` 把整棵子树删光：
 *    timetable→(schedule, period, holiday)、schedule→(course, course_exception)。
 *    实测覆盖一张时间表后其下 2 门课全部消失（03 §10.1 第 1 条）。
 * 2. **计数有两套口径，不得混用。**
 *    渲染与课程清单用「软删列为空」；[countCoursesIncludingDeleted] 是「含软删行」口径，
 *    只给内部一致性检查用。备份快照必须含软删行，否则恢复后撤销窗口内的数据会永久消失。
 */
@Dao
interface TimetableDao {

    // ───────────────────────────────────────────── 时间表

    /** 订阅全部时间表，按创建时刻升序。（Flow 实时） */
    @Query("SELECT * FROM timetable ORDER BY createdAt ASC")
    fun observeTimetables(): Flow<List<TimetableEntity>>

    /** 订阅单张时间表。（Flow 实时） */
    @Query("SELECT * FROM timetable WHERE id = :id")
    fun observeTimetable(id: Long): Flow<TimetableEntity?>

    /** 取单张时间表（一次性）。 */
    @Query("SELECT * FROM timetable WHERE id = :id")
    suspend fun getTimetable(id: Long): TimetableEntity?

    /** 数时间表总数。 */
    @Query("SELECT COUNT(*) FROM timetable")
    suspend fun countTimetables(): Int

    /** 整行写入时间表（新建或覆盖）。父表用 @Upsert，**不得**用 REPLACE。 */
    @Upsert
    suspend fun upsertTimetable(timetable: TimetableEntity): Long

    /** 按主键删时间表；级联带走 period、holiday、schedule（进而 course、course_exception）。 */
    @Query("DELETE FROM timetable WHERE id = :id")
    suspend fun deleteTimetable(id: Long)

    /** 取全部时间表快照（备份与列表用），**无条数限制**，创建时刻升序再按主键升序。 */
    @Query("SELECT * FROM timetable ORDER BY createdAt ASC, id ASC")
    suspend fun getAllTimetablesSnapshot(): List<TimetableEntity>

    /** 把某张时间表置为默认，其余全部取消默认（全局只应有一张为 1）。 */
    @Query("UPDATE timetable SET isDefault = 0 WHERE id != :keepId")
    suspend fun clearOtherDefaults(keepId: Long)

    /** 把指定时间表置为默认。 */
    @Query("UPDATE timetable SET isDefault = 1 WHERE id = :id")
    suspend fun markDefault(id: Long)

    // ───────────────────────────────────────────── 课表

    /** 订阅全部课表，按创建时刻升序。（Flow 实时） */
    @Query("SELECT * FROM schedule ORDER BY createdAt ASC")
    fun observeSchedules(): Flow<List<ScheduleEntity>>

    /** 取单张课表（一次性）。 */
    @Query("SELECT * FROM schedule WHERE id = :id")
    suspend fun getSchedule(id: Long): ScheduleEntity?

    /** 取某时间表下的课表；无显式排序，调用方自取主键最小者。 */
    @Query("SELECT * FROM schedule WHERE timetableId = :timetableId")
    suspend fun getSchedulesByTimetable(timetableId: Long): List<ScheduleEntity>

    /** 整行写入课表。父表用 @Upsert。 */
    @Upsert
    suspend fun upsertSchedule(schedule: ScheduleEntity): Long

    /** 按主键删课表；级联带走 course 与 course_exception。 */
    @Query("DELETE FROM schedule WHERE id = :id")
    suspend fun deleteSchedule(id: Long)

    /** 按时间表批量删课表。 */
    @Query("DELETE FROM schedule WHERE timetableId = :timetableId")
    suspend fun deleteSchedulesByTimetable(timetableId: Long)

    /** 只改课表的所属时间表（删时间表前的「改引用」一步）。 */
    @Query("UPDATE schedule SET timetableId = :timetableId WHERE id = :scheduleId")
    suspend fun updateScheduleTimetable(scheduleId: Long, timetableId: Long)

    /** 只改学期周数。 */
    @Query("UPDATE schedule SET semesterWeeks = :semesterWeeks WHERE id = :id")
    suspend fun updateSemesterWeeks(id: Long, semesterWeeks: Int)

    /** 取全部课表快照（备份用），主键升序。 */
    @Query("SELECT * FROM schedule ORDER BY id ASC")
    suspend fun getAllSchedulesSnapshot(): List<ScheduleEntity>

    /**
     * 取「最早一条课表的创建时刻」作为「自开始使用」起点（含软删，无过滤）。
     * 无课表时返回 null。
     */
    @Query("SELECT MIN(createdAt) FROM schedule")
    suspend fun earliestScheduleCreatedAt(): Long?

    // ───────────────────────────────────────────── 课程

    /** 订阅某课表的课程（渲染用）：软删列为空，星期升序再按起始节次升序。（Flow 实时） */
    @Query(
        """
        SELECT * FROM course
        WHERE scheduleId = :scheduleId AND deletedAt IS NULL
        ORDER BY dayOfWeek ASC, startPeriod ASC
        """,
    )
    fun observeCourses(scheduleId: Long): Flow<List<CourseEntity>>

    /** 取单门课程（一次性，含软删行；调用方自行判断 deletedAt）。 */
    @Query("SELECT * FROM course WHERE id = :id")
    suspend fun getCourse(id: Long): CourseEntity?

    /** 取某课表的课程（导出 / 统计用）：软删列为空，无显式排序。 */
    @Query("SELECT * FROM course WHERE scheduleId = :scheduleId AND deletedAt IS NULL")
    suspend fun getCourses(scheduleId: Long): List<CourseEntity>

    /** 取某课表课程并**包含软删行**（备份 / 撤销窗口用）。 */
    @Query("SELECT * FROM course WHERE scheduleId = :scheduleId")
    suspend fun getCoursesIncludingDeleted(scheduleId: Long): List<CourseEntity>

    /** 整行写入课程。schedule 是父表，但 course 自身的 upsert 不触发子树级联（它没有子表除例外外）。 */
    @Upsert
    suspend fun upsertCourse(course: CourseEntity): Long

    /** 批量整行写入课程（多天保存、CSV 导入、备份恢复）。 */
    @Upsert
    suspend fun upsertCourses(courses: List<CourseEntity>)

    /** 软删课程（写软删时刻）；主表行仍在，供 5 秒撤销。 */
    @Query("UPDATE course SET deletedAt = :deletedAt WHERE id = :id")
    suspend fun softDeleteCourse(id: Long, deletedAt: Long)

    /** 恢复软删课程（清空软删时刻）；行与主键不变，不打断选中态。 */
    @Query("UPDATE course SET deletedAt = NULL WHERE id = :id")
    suspend fun restoreCourse(id: Long)

    /** 物理删课程；级联带走 course_exception。 */
    @Query("DELETE FROM course WHERE id = :id")
    suspend fun deleteCourse(id: Long)

    /**
     * 物理删除软删时刻早于截止时刻的课程，返回删除行数。
     *
     * 截止时刻必须留 60 秒宽限（[CourseEntity.SOFT_DELETE_GRACE_MS]），
     * 卡在 5000 毫秒整会让「清理刚跑完、用户立刻点撤销」失败（03 §10.1 第 10 条）。
     */
    @Query("DELETE FROM course WHERE deletedAt IS NOT NULL AND deletedAt < :before")
    suspend fun purgeSoftDeletedCourses(before: Long): Int

    /** 按课表批量物理删课程。 */
    @Query("DELETE FROM course WHERE scheduleId = :scheduleId")
    suspend fun deleteCoursesBySchedule(scheduleId: Long)

    /**
     * 数某课表的课程行数，**含软删行**。
     *
     * 与渲染口径（软删为空）不同，**只给内部一致性检查用**（03 §6.1 补充）。
     */
    @Query("SELECT COUNT(*) FROM course WHERE scheduleId = :scheduleId")
    suspend fun countCoursesIncludingDeleted(scheduleId: Long): Int

    /** 数某课表的课程行数，软删列为空（渲染与课程清单口径）。 */
    @Query("SELECT COUNT(*) FROM course WHERE scheduleId = :scheduleId AND deletedAt IS NULL")
    suspend fun countCourses(scheduleId: Long): Int

    /** 取全部课程快照（备份用，**含软删行**），主键升序。 */
    @Query("SELECT * FROM course ORDER BY id ASC")
    suspend fun getAllCoursesSnapshot(): List<CourseEntity>

    /** 物理清空整张课程表（清空全部数据用）。 */
    @Query("DELETE FROM course")
    suspend fun deleteAllCourses()

    // ───────────────────────────────────────────── 组合事务

    /**
     * 恢复课程表分项（覆盖语义，单事务）。
     *
     * 顺序固定（03 §7.1）：
     * 删：先按课表删 course → 再删 schedule → 再删 timetable；
     * 写：先 timetable → 再 schedule → 最后 course。
     * 顺序反了会触发级联连锁删，刚写的父行连带删掉子行。
     */
    @Transaction
    suspend fun restoreTimetableSection(
        timetables: List<TimetableEntity>,
        schedules: List<ScheduleEntity>,
        courses: List<CourseEntity>,
    ) {
        deleteAllCourses()
        deleteAllSchedules()
        deleteAllTimetables()

        if (timetables.isNotEmpty()) upsertTimetables(timetables)
        if (schedules.isNotEmpty()) upsertSchedules(schedules)
        if (courses.isNotEmpty()) upsertCourses(courses)
    }

    /** 批量写时间表（恢复用）。 */
    @Upsert
    suspend fun upsertTimetables(timetables: List<TimetableEntity>)

    /** 批量写课表（恢复用）。 */
    @Upsert
    suspend fun upsertSchedules(schedules: List<ScheduleEntity>)

    /** 物理清空整张课表。 */
    @Query("DELETE FROM schedule")
    suspend fun deleteAllSchedules()

    /** 物理清空整张时间表（级联带走 period / holiday / schedule）。 */
    @Query("DELETE FROM timetable")
    suspend fun deleteAllTimetables()
}
