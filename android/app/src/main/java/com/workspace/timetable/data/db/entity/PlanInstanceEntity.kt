package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 单次例外：某条规则某一天的覆盖（改期、跳过、已提醒）。（03 §2.5）
 *
 * 只存「这一次被改了 / 被跳过了 / 已提醒」的行；NORMAL 行不会为每次发生预先落库。
 * 同一规则同一天只能有一条例外：仓库写入前先按该日查旧行再覆盖（03 §4.2）。
 */
@Entity(
    tableName = "plan_instance",
    foreignKeys = [
        ForeignKey(
            entity = PlanRuleEntity::class,
            parentColumns = ["id"],
            childColumns = ["ruleId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(
            name = "index_plan_instance_ruleId_occurrenceDate",
            value = ["ruleId", "occurrenceDate"],
        ),
    ],
)
data class PlanInstanceEntity(
    /** 主键。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    /** 所属规则；必须存在于 plan_rule。 */
    @ColumnInfo(name = "ruleId")
    val ruleId: Long,

    /** 这次发生的日期 `yyyy-MM-dd`。 */
    @ColumnInfo(name = "occurrenceDate")
    val occurrenceDate: String,

    /** 这次发生在整个系列里是第几次，从 0 起；用于精确定位「仅这一次」。 */
    @ColumnInfo(name = "occurrenceIndex")
    val occurrenceIndex: Int = 0,

    /** 非空时覆盖规则标题。 */
    @ColumnInfo(name = "overrideTitle")
    val overrideTitle: String? = null,

    /** 这一次的开始时刻覆盖 `HH:mm`。 */
    @ColumnInfo(name = "overrideStart")
    val overrideStart: String? = null,

    /** 这一次的结束时刻覆盖 `HH:mm`。 */
    @ColumnInfo(name = "overrideEnd")
    val overrideEnd: String? = null,

    /** 这一次的状态：NORMAL / SKIPPED / RESCHEDULED / TRUNCATED / RESET / FIRED。 */
    @ColumnInfo(name = "status")
    val status: String = PlanInstanceStatus.NORMAL,
) {
    companion object {
        /** 覆盖字段是否有任意一项非空（读侧判断「这一次被改过」用）。 */
        fun hasOverride(entity: PlanInstanceEntity): Boolean =
            entity.overrideTitle != null ||
                entity.overrideStart != null ||
                entity.overrideEnd != null
    }
}

/** 单次例外状态字面量（03 §2.5 枚举落库形式与展开处理）。 */
object PlanInstanceStatus {
    /** 保留，用规则字段：未改动的一次。 */
    const val NORMAL: String = "NORMAL"

    /** 丢弃该次：这一次被删。 */
    const val SKIPPED: String = "SKIPPED"

    /** 保留，用三个 override 字段覆盖：这一次被改期或改名。 */
    const val RESCHEDULED: String = "RESCHEDULED"

    /** 丢弃该次：该次被「此后全部」的拆分点截断。 */
    const val TRUNCATED: String = "TRUNCATED"

    /** 丢弃该次：该次被「全部实例」重写时复位。 */
    const val RESET: String = "RESET"

    /** 保留，用规则字段：该次已发过提醒。 */
    const val FIRED: String = "FIRED"

    val ALL: Set<String> = setOf(NORMAL, SKIPPED, RESCHEDULED, TRUNCATED, RESET, FIRED)
}
