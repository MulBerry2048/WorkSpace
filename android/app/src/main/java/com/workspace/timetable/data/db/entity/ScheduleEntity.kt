package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 课表：挂在某张时间表下的一个学期实例（学期周数、每周起始日）。（03 §2.2）
 *
 * 课程的归属外键指向它，而不是指向时间表。删时间表前必须先把 timetableId 改指到
 * 另一张时间表，否则课表连带消失（03 §10.2 第 26 条）。
 */
@Entity(
    tableName = "schedule",
    foreignKeys = [
        ForeignKey(
            entity = TimetableEntity::class,
            parentColumns = ["id"],
            childColumns = ["timetableId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(name = "index_schedule_timetableId", value = ["timetableId"])],
)
data class ScheduleEntity(
    /** 主键；设置键 `ui.currentWeek.<scheduleId>` 里的 `<scheduleId>` 是它。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    /** 课表名称；首次自动建表取名「我的课表」，从时间表补齐时沿用时间表名。最长 24 字。 */
    @ColumnInfo(name = "name")
    val name: String,

    /** 所属时间表；必须存在于 timetable。 */
    @ColumnInfo(name = "timetableId")
    val timetableId: Long,

    /** 学期周数。1~30；决定周次位掩码有效位数、周次网格格数、当前周上限。 */
    @ColumnInfo(name = "semesterWeeks")
    val semesterWeeks: Int = DEFAULT_SEMESTER_WEEKS,

    /**
     * 每周起始日：1 = 周一，7 = 周日；其余值按 1 处理。
     *
     * 注意：实体注释里「1=周日…7=周六」那句与实现不符，**以 1=周一、7=周日为准**（03 §10.6 第 73 条）。
     */
    @ColumnInfo(name = "weekStartDay")
    val weekStartDay: Int = DEFAULT_WEEK_START_DAY,

    /** 创建时刻，epoch 毫秒。课表列表按它升序排。 */
    @ColumnInfo(name = "createdAt")
    val createdAt: Long,
) {
    companion object {
        const val DEFAULT_SEMESTER_WEEKS: Int = 19
        const val DEFAULT_WEEK_START_DAY: Int = 1

        const val MIN_SEMESTER_WEEKS: Int = 1
        const val MAX_SEMESTER_WEEKS: Int = 30

        const val MAX_NAME_LENGTH: Int = 24

        /** 周一。 */
        const val WEEK_START_MONDAY: Int = 1

        /** 周日。 */
        const val WEEK_START_SUNDAY: Int = 7
    }
}
