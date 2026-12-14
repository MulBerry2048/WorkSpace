package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 节假日：某张时间表下某个具体日期不上课。（03 §2.12）
 *
 * 键是「时间表 + 日期」，所以切课表就换一套节假日，不是全局设置。
 * 它只影响提醒生成时是否跳过，**不影响课表页渲染**（01 §6 术语表：节假日）。
 */
@Entity(
    tableName = "holiday",
    foreignKeys = [
        ForeignKey(
            entity = TimetableEntity::class,
            parentColumns = ["id"],
            childColumns = ["timetableId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(
            name = "index_holiday_timetableId_date",
            value = ["timetableId", "date"],
            unique = true,
        ),
        Index(name = "index_holiday_timetableId", value = ["timetableId"]),
    ],
)
data class HolidayEntity(
    /** 主键；删除按它定位。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    /** 所属时间表；节假日是课表维度，同一日期在不同时间表下可各存一条。 */
    @ColumnInfo(name = "timetableId")
    val timetableId: Long,

    /** 日期 `yyyy-MM-dd`；定长零填充，字典序即时间序，排序直接用列值。 */
    @ColumnInfo(name = "date")
    val date: String,

    /** 名称，去首尾空格后非空，最长 20 字。 */
    @ColumnInfo(name = "name")
    val name: String,

    /** 创建时刻，epoch 毫秒。 */
    @ColumnInfo(name = "createdAt")
    val createdAt: Long,
) {
    companion object {
        /** 名称长度上限（03 §6.11）。 */
        const val MAX_NAME_LENGTH: Int = 20

        /** 同一时间表下最多 30 条；达上限时新建入口置灰但仍可点，点了只提示。 */
        const val MAX_COUNT_PER_TIMETABLE: Int = 30
    }
}
