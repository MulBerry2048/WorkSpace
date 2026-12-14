package com.workspace.timetable.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.workspace.timetable.data.db.entity.CourseExceptionEntity
import kotlinx.coroutines.flow.Flow

/**
 * 单周例外 DAO。（03 §6.10）
 *
 * 只改某一周：主表字段一个都不动。这是「本周操作后切到别的周，原课还在原位置」的
 * 唯一实现方式（03 §10.2 第 18 条：**不得**软删主表行）。
 *
 * 唯一性：`(courseId, weekIndex)` 唯一索引 + 写入前先按该组合查旧行拿主键再覆盖（双保险）。
 */
@Dao
interface CourseExceptionDao {

    /**
     * 订阅某课表的全部例外（与课程表内联接），课程 id 升序再按周次升序。（Flow 实时）
     *
     * 渲染侧必须做这层合并：有例外用例外的星期与节次，skipped 为真则整块不出现。
     */
    @Query(
        """
        SELECT ce.* FROM course_exception ce
        INNER JOIN course c ON c.id = ce.courseId
        WHERE c.scheduleId = :scheduleId
        ORDER BY ce.courseId ASC, ce.weekIndex ASC
        """,
    )
    fun observeBySchedule(scheduleId: Long): Flow<List<CourseExceptionEntity>>

    /** 取某课表的全部例外（提醒装载用），课程 id 升序再按周次升序。 */
    @Query(
        """
        SELECT ce.* FROM course_exception ce
        INNER JOIN course c ON c.id = ce.courseId
        WHERE c.scheduleId = :scheduleId
        ORDER BY ce.courseId ASC, ce.weekIndex ASC
        """,
    )
    suspend fun getBySchedule(scheduleId: Long): List<CourseExceptionEntity>

    /** 取某课某周的例外（写入前查主键用）。 */
    @Query(
        """
        SELECT * FROM course_exception
        WHERE courseId = :courseId AND weekIndex = :weekIndex
        LIMIT 1
        """,
    )
    suspend fun getException(courseId: Long, weekIndex: Int): CourseExceptionEntity?

    /** 取某课的全部例外，周次升序。 */
    @Query("SELECT * FROM course_exception WHERE courseId = :courseId ORDER BY weekIndex ASC")
    suspend fun getByCourse(courseId: Long): List<CourseExceptionEntity>

    /** 整行写入。 */
    @Upsert
    suspend fun upsert(exception: CourseExceptionEntity): Long

    /** 批量整行写入（恢复用）。 */
    @Upsert
    suspend fun upsertAll(exceptions: List<CourseExceptionEntity>)

    /** 清空某课全部例外。 */
    @Query("DELETE FROM course_exception WHERE courseId = :courseId")
    suspend fun deleteByCourse(courseId: Long)

    /** 删某课某周的例外（撤销拖拽用）。 */
    @Query("DELETE FROM course_exception WHERE courseId = :courseId AND weekIndex = :weekIndex")
    suspend fun deleteException(courseId: Long, weekIndex: Int)

    /** 清空某课表全部例外（子查询定位该课表下的课程）。 */
    @Query(
        """
        DELETE FROM course_exception
        WHERE courseId IN (SELECT id FROM course WHERE scheduleId = :scheduleId)
        """,
    )
    suspend fun deleteBySchedule(scheduleId: Long)

    /** 取全表（备份用），课程 id 升序再按周次升序。 */
    @Query("SELECT * FROM course_exception ORDER BY courseId ASC, weekIndex ASC")
    suspend fun getAllSnapshot(): List<CourseExceptionEntity>

    /** 清空全表。 */
    @Query("DELETE FROM course_exception")
    suspend fun deleteAll()
}
