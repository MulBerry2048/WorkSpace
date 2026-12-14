package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 重复规则：一条计划的周期模板（频率、间隔、起止、时长、提醒）。（03 §2.4）
 *
 * 规则**不物化实例**，只在出现例外时写 [PlanInstanceEntity]。
 * 拆分系列（「此后全部」）时：旧规则截断并写 seriesKey，新规则 generation 加 1。
 */
@Entity(tableName = "plan_rule")
data class PlanRuleEntity(
    /** 主键；工程关联、提醒目标、例外规则 id 都指向它。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    /** 去首尾空格后非空，最长 24 字。 */
    @ColumnInfo(name = "title")
    val title: String,

    /** 重复频率：NONE / DAILY / WEEKLY / MONTHLY / YEARLY。 */
    @ColumnInfo(name = "freq")
    val freq: String = Frequency.DAILY,

    /**
     * 间隔数，单位随 freq 变化，不是统一的「天」：
     * DAILY 1~30；MONTHLY 1~24；YEARLY 1~99；WEEKLY 固定 1；NONE 固定 1。
     */
    @ColumnInfo(name = "interval")
    val interval: Int = 1,

    /** 仅 WEEKLY 使用：逗号分隔的十进制星期号（1~7），升序；空串表示空集。 */
    @ColumnInfo(name = "byDay")
    val byDay: String = "",

    /** 月重复的日、年重复的日（1~31）；年重复的「日」也落这一列，不另设列。 */
    @ColumnInfo(name = "monthDay")
    val monthDay: Int? = null,

    /** 仅 YEARLY 使用：1~12；非 YEARLY 时写 null。 */
    @ColumnInfo(name = "yearMonth")
    val yearMonth: Int? = null,

    /** 系列起始日 `yyyy-MM-dd`；同时是不重复档唯一那一次的发生日。 */
    @ColumnInfo(name = "startDate")
    val startDate: String,

    /** 系列结束日 `yyyy-MM-dd`；null 表示不限结束；已过该日的系列视为「已结束」。 */
    @ColumnInfo(name = "endDate")
    val endDate: String? = null,

    /** 发生时刻起点 `HH:mm`，零填充 24 小时制。 */
    @ColumnInfo(name = "startTime")
    val startTime: String,

    /** 时长，分钟，大于 0；结束时刻关闭时固定写 60。 */
    @ColumnInfo(name = "durationMin")
    val durationMin: Int = DEFAULT_DURATION_MIN,

    /** 颜色键，七色之一，取值域与 course.colorKey 完全一致。 */
    @ColumnInfo(name = "colorKey")
    val colorKey: String = DEFAULT_COLOR_KEY,

    /** 当月或当年没有该日时的处理：LAST_DAY 定到最后一天 / SKIP 跳过该周期。 */
    @ColumnInfo(name = "missingDayPolicy")
    val missingDayPolicy: String = MissingDayPolicy.SKIP,

    /** 提前量，分钟：-1 / 0 / 5 / 10 / 15 / 30 / 60 / 1440。-1 表示不提醒；0 表示准时。 */
    @ColumnInfo(name = "remindAheadMin")
    val remindAheadMin: Int = DEFAULT_REMIND_AHEAD_MIN,

    /** 提醒总开关；与 remindAheadMin = -1 双判，避免升级用户的「提醒关」被复活。 */
    @ColumnInfo(name = "remindEnabled")
    val remindEnabled: Boolean = true,

    /** 历史列，仅供 6→7 迁移读取。 */
    @ColumnInfo(name = "noRingAfterStart")
    val noRingAfterStart: Boolean = false,

    /** 震动渠道开关。 */
    @ColumnInfo(name = "remindVibrate")
    val remindVibrate: Boolean = true,

    /** 闹铃渠道开关。 */
    @ColumnInfo(name = "remindRing")
    val remindRing: Boolean = true,

    /** 已过开始时刻才响时的处理：CONTINUE / VIBRATE_ONLY / SILENT。 */
    @ColumnInfo(name = "afterStartPolicy")
    val afterStartPolicy: String = AfterStartPolicy.VIBRATE_ONLY,

    /** 地点，最长 20 字。 */
    @ColumnInfo(name = "location")
    val location: String? = null,

    /** 备注，最长 200 字。 */
    @ColumnInfo(name = "note")
    val note: String? = null,

    /** 拆分系列后的同源标记；首次拆分时取旧规则 id 的十进制串。 */
    @ColumnInfo(name = "seriesKey")
    val seriesKey: String? = null,

    /** 拆分时旧规则的结束日 `yyyy-MM-dd`，用于回溯拆分点。 */
    @ColumnInfo(name = "previousEndDate")
    val previousEndDate: String? = null,

    /** 系列代数，从 1 起，每拆分一次加 1；同一 seriesKey 下最大值即最新一代。 */
    @ColumnInfo(name = "generation")
    val generation: Int = 1,

    /** 创建时刻，epoch 毫秒。计划列表按它升序排。 */
    @ColumnInfo(name = "createdAt")
    val createdAt: Long,
) {
    companion object {
        const val DEFAULT_DURATION_MIN: Int = 60
        const val DEFAULT_COLOR_KEY: String = "blue"

        /** 新建计划的默认提前量是 15 分钟（种子 `plan.defaultRemindAhead=15`），实体默认 10。 */
        const val DEFAULT_REMIND_AHEAD_MIN: Int = 10

        /** 「不提醒」档的提前量哨兵值。 */
        const val REMIND_AHEAD_NONE: Int = -1

        /** 标题 / 地点 / 备注长度上限（03 §6.11）。 */
        const val MAX_TITLE_LENGTH: Int = 24
        const val MAX_LOCATION_LENGTH: Int = 20
        const val MAX_NOTE_LENGTH: Int = 200

        /** 间隔的取值区间，按频率分档。 */
        const val MIN_INTERVAL_DAILY: Int = 1
        const val MAX_INTERVAL_DAILY: Int = 30
        const val MAX_INTERVAL_MONTHLY: Int = 24
        const val MAX_INTERVAL_YEARLY: Int = 99

        /** 单次展开上限与各频率扫描上限（03 §6.11）。 */
        const val MAX_EXPAND_COUNT: Int = 400
        const val MAX_SCAN_DAYS_DAILY: Int = 4000
        const val MAX_SCAN_MONTHS_MONTHLY: Int = 600
        const val MAX_SCAN_YEARS_YEARLY: Int = 300
    }
}

/** 重复频率字面量（03 §2.4 枚举落库形式）。 */
object Frequency {
    /** 不重复：只在 startDate 那天发生一次，不进入任何周期分支。 */
    const val NONE: String = "NONE"

    /** 每 interval 天一次。 */
    const val DAILY: String = "DAILY"

    /** 每 interval 周，命中 byDay 里的星期。 */
    const val WEEKLY: String = "WEEKLY"

    /** 每 interval 月，命中 monthDay。 */
    const val MONTHLY: String = "MONTHLY"

    /** 每 interval 年，命中 yearMonth 月 monthDay 日。 */
    const val YEARLY: String = "YEARLY"

    /** 全部合法取值（路由参数与设置键的白名单校验用）。 */
    val ALL: Set<String> = setOf(NONE, DAILY, WEEKLY, MONTHLY, YEARLY)
}

/** 跨月 / 跨年缺日处理字面量（03 §2.4）。 */
object MissingDayPolicy {
    /** 该周期没有这一天时定到当月最后一天（31 日遇 2 月落到 28 / 29 日）。 */
    const val LAST_DAY: String = "LAST_DAY"

    /** 该周期没有这一天时整个周期不产生发生。 */
    const val SKIP: String = "SKIP"

    val ALL: Set<String> = setOf(LAST_DAY, SKIP)
}
