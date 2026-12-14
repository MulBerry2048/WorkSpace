package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 待办：某一天的一条事项（可带起止时刻、地点、归属、提醒）。（03 §2.8）
 *
 * 列表读取走 9 列投影（见 TodoListRow），**不读整行**：
 * 取整行会让每次勾选都重发一遍列表不渲染的字段，低端机表现为「勾一条、列表抖一下」（03 §6.4）。
 */
@Entity(
    tableName = "todo",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            // 删工程 → 待办保留，projectId 变 null（脱钩），不是被删（03 §3.1）
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(name = "index_todo_ownerDate", value = ["ownerDate"]),
        Index(name = "index_todo_done_doneAt", value = ["done", "doneAt"]),
        Index(name = "index_todo_projectId", value = ["projectId"]),
        Index(name = "index_todo_sortIndex", value = ["sortIndex"]),
    ],
)
data class TodoEntity(
    /** 主键；交付物 ownerId、工程关联 itemId、提醒目标 id 都指向它。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    /** 标题，去首尾空格后非空，最长 60 字。 */
    @ColumnInfo(name = "title")
    val title: String,

    /** 备注，最长 500 字；空串写库前转 null。 */
    @ColumnInfo(name = "note")
    val note: String? = null,

    /** 所属日期 `yyyy-MM-dd`；日视图按它精确匹配取当天列表。 */
    @ColumnInfo(name = "ownerDate")
    val ownerDate: String,

    /** 开始时刻 `HH:mm`；为 null 表示无具体开始时间，此时该待办不产生提醒。 */
    @ColumnInfo(name = "startAt")
    val startAt: String? = null,

    /** 结束时刻 `HH:mm`；列表「截止时间近的在前」排序按它。 */
    @ColumnInfo(name = "endAt")
    val endAt: String? = null,

    /** 是否已完成。 */
    @ColumnInfo(name = "done")
    val done: Boolean = false,

    /** 完成时刻，epoch 毫秒；取消完成时为 null。乐观更新回滚必须整行覆盖，否则本列会残留。 */
    @ColumnInfo(name = "doneAt")
    val doneAt: Long? = null,

    /** 地点，最长 40 字；空串写库前转 null。 */
    @ColumnInfo(name = "place")
    val place: String? = null,

    /** 唯一归属的工程；与 [planRuleId] 互斥，两者至多一个非空。 */
    @ColumnInfo(name = "projectId")
    val projectId: Long? = null,

    /** 所属重复计划；取 1→2 迁移补的可空列，**无外键**。 */
    @ColumnInfo(name = "planRuleId")
    val planRuleId: Long? = null,

    /** 提醒方式：NONE / AT_START / AHEAD（不存「提前 15 分钟」这类字面量）。 */
    @ColumnInfo(name = "remindMode")
    val remindMode: String = RemindMode.NONE,

    /** 提前量，分钟：0 / 5 / 10 / 15 / 30 / 60 / 1440；remindMode 为 AHEAD 时才有意义。 */
    @ColumnInfo(name = "remindAheadMin")
    val remindAheadMin: Int = 0,

    /** 震动渠道开关。 */
    @ColumnInfo(name = "remindVibrate")
    val remindVibrate: Boolean = true,

    /** 闹铃渠道开关。 */
    @ColumnInfo(name = "remindRing")
    val remindRing: Boolean = true,

    /** 已过开始时刻才响时的处理：CONTINUE / VIBRATE_ONLY / SILENT。 */
    @ColumnInfo(name = "afterStartPolicy")
    val afterStartPolicy: String = AfterStartPolicy.VIBRATE_ONLY,

    /** 软删时刻，epoch 毫秒；非空即不参与列表、计数与进度分母。 */
    @ColumnInfo(name = "deletedAt")
    val deletedAt: Long? = null,

    /** 同一天内的人工排序位，非负；新建待办写 0。 */
    @ColumnInfo(name = "sortIndex")
    val sortIndex: Int = 0,

    /** 创建时刻，epoch 毫秒；列表第三级排序键，也是统计「自开始使用」起点的候选之一。 */
    @ColumnInfo(name = "createdAt")
    val createdAt: Long,
) {
    companion object {
        /** 标题 / 地点 / 备注长度上限（03 §6.11）。 */
        const val MAX_TITLE_LENGTH: Int = 60
        const val MAX_PLACE_LENGTH: Int = 40
        const val MAX_NOTE_LENGTH: Int = 500

        /** 软删清理的宽限（03 §10.1 第 10 条）。 */
        const val SOFT_DELETE_GRACE_MS: Long = 60_000L
    }

    /** 提醒方式是否有效（提醒总开关 + 提前量双判，避免升级用户的「提醒关」被复活）。 */
    fun remindActive(): Boolean = remindMode != RemindMode.NONE && (remindVibrate || remindRing)
}
