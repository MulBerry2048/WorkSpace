package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 课程：某一周的某一天第几节到第几节上什么课。（03 §2.3）
 *
 * 「一天一行」：一门课在多个星期上课时按天拆成多行，共享同一份周次位掩码与同一个颜色。
 * 枚举一律存英文常量字符串，不存序号（03 §5.3）。
 */
@Entity(
    tableName = "course",
    foreignKeys = [
        ForeignKey(
            entity = ScheduleEntity::class,
            parentColumns = ["id"],
            childColumns = ["scheduleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(
            name = "index_course_scheduleId_dayOfWeek",
            value = ["scheduleId", "dayOfWeek"],
        ),
    ],
)
data class CourseEntity(
    /** 主键；单周例外与提醒目标 id 都指向它。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    /** 所属课表；写入前必须先确保课表行存在，否则插入会因外键失败。 */
    @ColumnInfo(name = "scheduleId")
    val scheduleId: Long,

    /** 课程名，去首尾空格后非空，最长 16 字。 */
    @ColumnInfo(name = "name")
    val name: String,

    /** 上课地点，最长 20 字；空串写库前转 null。 */
    @ColumnInfo(name = "location")
    val location: String? = null,

    /** 教师，最长 12 字；空串写库前转 null。 */
    @ColumnInfo(name = "teacher")
    val teacher: String? = null,

    /** 星期，1 = 周一 … 7 = 周日；恒按 ISO 编号，与课表设置的每周起始日无关。 */
    @ColumnInfo(name = "dayOfWeek")
    val dayOfWeek: Int,

    /** 起始节次（含），1 ~ 每天节数。 */
    @ColumnInfo(name = "startPeriod")
    val startPeriod: Int,

    /** 结束节次（含），大于等于起始节次且不超过每天节数。跨节数 = 结束 − 起始 + 1。 */
    @ColumnInfo(name = "endPeriod")
    val endPeriod: Int,

    /**
     * 周次集合位掩码：第 N 周 = 第 N−1 位（位序 0 表示第 1 周）。
     * 19 周全选 = 0x7FFFF；解析期允许 30 位，入库前必须裁到该课表学期周数。
     */
    @ColumnInfo(name = "weekBits")
    val weekBits: Int,

    /** 颜色键，七色之一：blue / red / orange / purple / green / teal / pink。不是色值。 */
    @ColumnInfo(name = "colorKey")
    val colorKey: String = DEFAULT_COLOR_KEY,

    /** 备注，最长 200 字；空串写库前转 null。 */
    @ColumnInfo(name = "note")
    val note: String? = null,

    /** 提醒方式：NONE / AT_START / AHEAD / CUSTOM（CUSTOM 为历史常量，写路径不再产生）。 */
    @ColumnInfo(name = "remindMode")
    val remindMode: String = RemindMode.NONE,

    /** 提前量，分钟：0 / 5 / 10 / 15 / 30 / 60 / 1440。0 与「准时」等价。 */
    @ColumnInfo(name = "remindAheadMin")
    val remindAheadMin: Int = 0,

    /**
     * 历史列，仅供 6→7 迁移读取；新写入一律写 afterStartPolicy。
     * **重建时必须保留该列**，否则老用户偏好会静默丢失（03 §2.3）。
     */
    @ColumnInfo(name = "noRingAfterStart")
    val noRingAfterStart: Boolean = false,

    /** 震动渠道开关；与 remindRing 都关时该条提醒不注册。 */
    @ColumnInfo(name = "remindVibrate")
    val remindVibrate: Boolean = true,

    /** 闹铃渠道开关。 */
    @ColumnInfo(name = "remindRing")
    val remindRing: Boolean = true,

    /** 已过开始时刻才响时的处理：CONTINUE / VIBRATE_ONLY / SILENT。 */
    @ColumnInfo(name = "afterStartPolicy")
    val afterStartPolicy: String = AfterStartPolicy.VIBRATE_ONLY,

    /** 软删时刻，epoch 毫秒；非空即不参与渲染与计数，但仍在表内供 5 秒撤销。 */
    @ColumnInfo(name = "deletedAt")
    val deletedAt: Long? = null,
) {
    companion object {
        const val DEFAULT_COLOR_KEY: String = "blue"

        /** 课程名 / 地点 / 教师 / 备注长度上限（03 §6.11）。 */
        const val MAX_NAME_LENGTH: Int = 16
        const val MAX_LOCATION_LENGTH: Int = 20
        const val MAX_TEACHER_LENGTH: Int = 12
        const val MAX_NOTE_LENGTH: Int = 200

        /** 单课表课程数上限（页面层，03 §6.11）。 */
        const val MAX_COURSE_COUNT_PER_SCHEDULE: Int = 500

        /** 软删清理的宽限（03 §10.1 第 10 条：必须留 60 秒，不许卡 5000 毫秒整）。 */
        const val SOFT_DELETE_GRACE_MS: Long = 60_000L
    }
}

/** 课程提醒方式字面量（03 §2.3 枚举落库形式）。 */
object RemindMode {
    /** 不提醒。 */
    const val NONE: String = "NONE"

    /** 准时提醒（提前量按 0 处理）。 */
    const val AT_START: String = "AT_START"

    /** 提前 N 分钟提醒，N 取自 remindAheadMin。 */
    const val AHEAD: String = "AHEAD"

    /** 历史常量：源码保留但写路径不再产生；读取侧按 AHEAD 同档处理（03 §10.6 第 75 条）。 */
    const val CUSTOM: String = "CUSTOM"
}

/** 「开始之后怎么办」三值（course / plan_rule / todo / reminder_registry 共用同一套字面量）。 */
object AfterStartPolicy {
    /** 已过开始时刻仍照常提醒。 */
    const val CONTINUE: String = "CONTINUE"

    /** 已过开始时刻只震动，不出声。 */
    const val VIBRATE_ONLY: String = "VIBRATE_ONLY"

    /** 已过开始时刻不提醒，该条提醒不注册。 */
    const val SILENT: String = "SILENT"
}
