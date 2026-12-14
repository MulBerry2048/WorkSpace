package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 单周例外：某门课在某一周的位置覆盖或「本周不上」。（03 §2.14）
 *
 * 只改某一周：主表字段一个都不动，这是「本周操作后切到别的周，原课还在原位置」的唯一实现方式。
 *
 * **叠加语义（读取侧必须遵守）**：有该周例外时用例外里的星期与节次；skipped 为真时这一周不出现；
 * 无例外时用主表字段。凡是渲染或计算课表的代码都不得直接读主表星期与节次，必须先做这层合并。
 */
@Entity(
    tableName = "course_exception",
    foreignKeys = [
        ForeignKey(
            entity = CourseEntity::class,
            parentColumns = ["id"],
            childColumns = ["courseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(
            name = "index_course_exception_courseId_weekIndex",
            value = ["courseId", "weekIndex"],
            unique = true,
        ),
        Index(name = "index_course_exception_weekIndex", value = ["weekIndex"]),
    ],
)
data class CourseExceptionEntity(
    /** 主键；写之前先按「课程 + 周次」查旧行拿主键再覆盖，避免重复行。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    /** 所属课程。 */
    @ColumnInfo(name = "courseId")
    val courseId: Long,

    /** 第几周，从 1 起，与周次位掩码同口径。 */
    @ColumnInfo(name = "weekIndex")
    val weekIndex: Int,

    /** 该周的新星期，1 = 周一 … 7 = 周日；skipped 为真时本列无意义，填主表原值。 */
    @ColumnInfo(name = "dayOfWeek")
    val dayOfWeek: Int,

    /** 该周的新起始节（含），1 起闭区间。 */
    @ColumnInfo(name = "startPeriod")
    val startPeriod: Int,

    /** 该周的新结束节（含），大于等于起始节。 */
    @ColumnInfo(name = "endPeriod")
    val endPeriod: Int,

    /** 这一周不上；为真时渲染与提醒都整块跳过。 */
    @ColumnInfo(name = "skipped")
    val skipped: Boolean = false,
)
