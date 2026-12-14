package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 时间表：一套节次配置（每天几节、每节多长、课间多长）。（03 §2.1）
 *
 * 一个课表必须挂在一张时间表下；删时间表会级联删掉其下全部课表、节次、节假日。
 * 表内没有索引，也没有外键（它是这套配置的根）。
 */
@Entity(tableName = "timetable")
data class TimetableEntity(
    /** 主键；设置键 `timetable.<id>.*` 里的 `<id>` 就是它（**不是**课表 id）。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    /** 去首尾空格后非空，最长 24 字（超出截断并提示）。 */
    @ColumnInfo(name = "name")
    val name: String,

    /** 是否为默认时间表；全局应只有一张为 1；复制时间表时不复制该标记。 */
    @ColumnInfo(name = "isDefault")
    val isDefault: Boolean = false,

    /** 每天节数。1~30（读取侧一律夹取）；时间表编辑页的编辑上限为 20 节。必须与 period 表行数同步。 */
    @ColumnInfo(name = "periodCount")
    val periodCount: Int = DEFAULT_PERIOD_COUNT,

    /** 单节时长，分钟。30~90，步长 5。统计「完成课时时长」时按此值折算。 */
    @ColumnInfo(name = "periodDurationMin")
    val periodDurationMin: Int = DEFAULT_PERIOD_DURATION_MIN,

    /** 节间休息，分钟。0~120。只在生成默认节次时间时参与计算。 */
    @ColumnInfo(name = "breakMin")
    val breakMin: Int = DEFAULT_BREAK_MIN,

    /** 创建时刻，epoch 毫秒。时间表列表按它升序排。 */
    @ColumnInfo(name = "createdAt")
    val createdAt: Long,
) {
    companion object {
        const val DEFAULT_PERIOD_COUNT: Int = 13
        const val DEFAULT_PERIOD_DURATION_MIN: Int = 45
        const val DEFAULT_BREAK_MIN: Int = 5

        /** 时间表名称长度上限（03 §6.11）。 */
        const val MAX_NAME_LENGTH: Int = 24

        /** 节次数的读取侧夹取区间与编辑页上限（03 §6.11：库里 1~30，编辑页 20）。 */
        const val MIN_PERIOD_COUNT: Int = 1
        const val MAX_PERIOD_COUNT: Int = 30
        const val MAX_EDITABLE_PERIOD_COUNT: Int = 20

        /** 单节时长的取值区间（30~90，步长 5）。 */
        const val MIN_PERIOD_DURATION_MIN: Int = 30
        const val MAX_PERIOD_DURATION_MIN: Int = 90
        const val PERIOD_DURATION_STEP_MIN: Int = 5

        /** 时间表张数上限（03 §6.11：20 张；备份快照不设条数限制）。 */
        const val MAX_TIMETABLE_COUNT: Int = 20
    }
}
