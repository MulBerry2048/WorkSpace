package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 提醒注册表：一条到点要弹的通知（含内容快照与本机闹钟句柄）。（03 §2.11）
 *
 * **不从备份恢复**：本机闹钟句柄跨设备无意义，恢复后由提醒仓库全量重算。
 *
 * 两个必须遵守的口径：
 * 1. 页面「已注册 N 条」必须用「已触发时刻为空」的计数，不能数全表（03 §6.7）。
 * 2. 触发时业务行可能已被删，故必须存标题与正文快照，**不得到点再查业务表**（03 §10.3 第 55 条）。
 */
@Entity(
    tableName = "reminder_registry",
    indices = [
        Index(name = "index_reminder_registry_fireAt", value = ["fireAt"]),
        Index(name = "index_reminder_registry_wakeGroupKey", value = ["wakeGroupKey"]),
        Index(
            name = "index_reminder_registry_targetType_targetId",
            value = ["targetType", "targetId"],
        ),
    ],
)
data class ReminderRegistryEntity(
    /** 主键；系统闹钟的唯一标识就用它，不用业务 id（03 §10.3 第 56 条）。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    /** 目标类型：COURSE / PLAN / TODO（大写）。重排时按「类型 + 目标 id」成组删旧行再写新行。 */
    @ColumnInfo(name = "targetType")
    val targetType: String,

    /** 目标主键。 */
    @ColumnInfo(name = "targetId")
    val targetId: Long,

    /** 触发时刻，epoch 毫秒；已过去的行不注册。 */
    @ColumnInfo(name = "fireAt")
    val fireAt: Long,

    /** 唤醒组键：等于 fireAt 向下取整到分钟的毫秒数。 */
    @ColumnInfo(name = "wakeGroupKey")
    val wakeGroupKey: Long,

    /** 标题快照。 */
    @ColumnInfo(name = "title")
    val title: String,

    /** 正文快照，形如「08:00」或「08:00 · 地点」。 */
    @ColumnInfo(name = "body")
    val body: String,

    /** 通知渠道：course / todo（计划与待办共用 todo 渠道）。 */
    @ColumnInfo(name = "channel")
    val channel: String,

    /**
     * 点击回流目标：应用自定义 scheme 深链字符串。
     * 课程 `workspace://course?courseId=<id>&date=<yyyy-MM-dd>`；
     * 计划 `workspace://plan?planId=<id>&date=<yyyy-MM-dd>`；
     * 待办 `workspace://todo?todoId=<id>`。
     * **不存类名**，避免混淆改名后失效。
     */
    @ColumnInfo(name = "routeUri")
    val routeUri: String,

    /** 本机闹钟请求码；写入时先写 0，插入后按行 id 回填。 */
    @ColumnInfo(name = "alarmRequestCode")
    val alarmRequestCode: Int,

    /** 实际触发时刻，epoch 毫秒；非空即已响过，重复广播时跳过。 */
    @ColumnInfo(name = "firedAt")
    val firedAt: Long? = null,

    /** 事件本身的开始时刻，epoch 毫秒；用于判断「已过开始时刻」，不能回头查业务行。 */
    @ColumnInfo(name = "occurrenceAt")
    val occurrenceAt: Long = 0L,

    /** 这条提醒是否震动；写入时从业务行快照过来。 */
    @ColumnInfo(name = "vibrate")
    val vibrate: Boolean = true,

    /** 这条提醒是否响铃；已按 afterStartPolicy 结算过。 */
    @ColumnInfo(name = "ring")
    val ring: Boolean = true,

    /** 到点那一刻才结算的处置：CONTINUE / VIBRATE_ONLY / SILENT。 */
    @ColumnInfo(name = "afterStartPolicy")
    val afterStartPolicy: String = AfterStartPolicy.CONTINUE,
) {
    companion object {
        /** 提醒滚动窗口固定 30 天（03 §10.3 第 58 条，不得改成 90 天）。 */
        const val ROLLING_WINDOW_DAYS: Int = 30

        /** 已触发行的回收窗口：触发时刻早于「当前时刻减 24 小时」即回收。 */
        const val FIRED_RETENTION_MS: Long = 24L * 60 * 60 * 1000

        /** 把触发时刻向下取整到分钟，得到唤醒组键。 */
        fun wakeGroupKeyOf(fireAt: Long): Long = fireAt / 60_000L * 60_000L
    }
}

/** 提醒目标类型字面量（**大写**，03 §2.11）。 */
object ReminderTargetType {
    /** 课程提醒。 */
    const val COURSE: String = "COURSE"

    /** 重复计划提醒。 */
    const val PLAN: String = "PLAN"

    /** 待办提醒（大写三字母，与 todo 表名同词、仅大小写不同）。 */
    const val TODO: String = "TODO"

    val ALL: Set<String> = setOf(COURSE, PLAN, TODO)
}

/** 通知渠道字面量（03 §2.11 / 50 §4.3）。 */
object ReminderChannel {
    /** 课程通知渠道。 */
    const val COURSE: String = "course"

    /** 计划与待办共用的通知渠道。 */
    const val TODO: String = "todo"

    val ALL: Set<String> = setOf(COURSE, TODO)
}
