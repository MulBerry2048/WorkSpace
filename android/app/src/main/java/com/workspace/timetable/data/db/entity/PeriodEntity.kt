package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 节次时间段：某张时间表下第几节从几点到几点。（03 §2.13）
 *
 * 单独建表的理由：逐节编辑不能变成读改写整串，且「这一格是几点到几点」每帧都要算。
 * 条数必须等于 `timetable.periodCount`（03 §4.2）。
 */
@Entity(
    tableName = "period",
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
            name = "index_period_timetableId_indexNum",
            value = ["timetableId", "indexNum"],
            unique = true,
        ),
        Index(name = "index_period_timetableId", value = ["timetableId"]),
    ],
)
data class PeriodEntity(
    /** 主键。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    /** 所属时间表。 */
    @ColumnInfo(name = "timetableId")
    val timetableId: Long,

    /** 第几节，从 1 起连续，1~30；节次编号不可改，只能改时间；保存时按排序重编号为 1..N。 */
    @ColumnInfo(name = "indexNum")
    val indexNum: Int,

    /** 本节开始时刻 `HH:mm`。 */
    @ColumnInfo(name = "startTime")
    val startTime: String,

    /** 本节结束时刻 `HH:mm`；必须晚于开始时刻。 */
    @ColumnInfo(name = "endTime")
    val endTime: String,
) {
    companion object {
        /** 节次号区间（库内 1~30）。 */
        const val MIN_INDEX_NUM: Int = 1
        const val MAX_INDEX_NUM: Int = 30

        /**
         * 「重建默认时间表」生成节次时的参数（03 §10.6 第 74 条）。
         *
         * 注意与 `timetable.breakMin`（默认 5 分钟）语义不同：
         * 前者是时间表配置字段，这里 10 分钟是「生成默认节次时间」时的间隔，**不要统一**。
         */
        const val DEFAULT_FIRST_PERIOD_START: String = "08:00"
        const val DEFAULT_PERIOD_DURATION_MIN: Int = 45
        const val DEFAULT_BREAK_MIN: Int = 10
    }
}
