package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * 交付物：挂在计划、工程或待办名下的可勾选条目。（03 §2.7）
 *
 * 一张表混装三种归属，用 [ownerType] 区分，因此**没有外键**：
 * 删除归属行**不会**自动删交付物，必须由仓库按归属类型显式清理，
 * 否则留下孤儿行仍被导出与统计（03 §3.1）。
 */
@Entity(
    tableName = "deliverable",
    indices = [
        Index(
            name = "index_deliverable_ownerType_ownerId",
            value = ["ownerType", "ownerId"],
        ),
    ],
)
data class DeliverableEntity(
    /** 主键。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    /** 归属类型：plan / project / todo（小写英文）。 */
    @ColumnInfo(name = "ownerType")
    val ownerType: String,

    /** 归属主键；没有外键约束，删除归属行时必须由仓库显式清理。 */
    @ColumnInfo(name = "ownerId")
    val ownerId: Long,

    /** 交付物标题，非空，最长 40 字。 */
    @ColumnInfo(name = "title")
    val title: String,

    /** 交付物类型：START（开始交付物）/ END（结束交付物）/ null（未分组）。 */
    @ColumnInfo(name = "kind")
    val kind: String? = null,

    /** 是否已完成。 */
    @ColumnInfo(name = "done")
    val done: Boolean = false,

    /** 完成时刻，epoch 毫秒；取消完成时写回 null。 */
    @ColumnInfo(name = "doneAt")
    val doneAt: Long? = null,

    /** 创建时刻，epoch 毫秒；同一归属下按它升序排。 */
    @ColumnInfo(name = "createdAt")
    val createdAt: Long,
) {
    companion object {
        /** 交付物标题长度上限（03 §6.11）。 */
        const val MAX_TITLE_LENGTH: Int = 40
    }
}

/** 交付物归属类型字面量（**小写**英文，03 §2.7）。 */
object DeliverableOwnerType {
    /** 挂在重复计划规则下。 */
    const val PLAN: String = "plan"

    /** 挂在长期工程下。 */
    const val PROJECT: String = "project"

    /** 挂在待办下（待办编辑页卡 4）。 */
    const val TODO: String = "todo"

    val ALL: Set<String> = setOf(PLAN, PROJECT, TODO)
}

/** 交付物类型字面量（**大写**英文，03 §2.7）。 */
object DeliverableKind {
    /** 开始交付物。 */
    const val START: String = "START"

    /** 结束交付物。 */
    const val END: String = "END"

    val ALL: Set<String> = setOf(START, END)
}
