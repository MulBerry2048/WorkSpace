package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/**
 * 工程与项的多对多关联（工程侧「添加已有项」）。（03 §2.9）
 *
 * 与 `todo.projectId` 的「唯一归属」是两套独立关系，互不同步。
 *
 * **必须三列复合主键**：整行写入只按主键匹配、不按唯一索引匹配；
 * 改成自增单主键会让同一项重复加入工程产生多行（03 §10.1 第 3 条）。
 */
@Entity(
    tableName = "project_item",
    primaryKeys = ["projectId", "itemType", "itemId"],
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(name = "index_project_item_projectId", value = ["projectId"]),
        Index(name = "index_project_item_itemType_itemId", value = ["itemType", "itemId"]),
    ],
)
data class ProjectItemEntity(
    /** 工程主键；级联只在这一处建立。 */
    @ColumnInfo(name = "projectId")
    val projectId: Long,

    /** 项类型：todo / plan / deliverable（小写英文）；同一 id 不同类型不冲突。 */
    @ColumnInfo(name = "itemType")
    val itemType: String,

    /** 项主键；没有外键，被引用行删除后本行需由仓库清理。 */
    @ColumnInfo(name = "itemId")
    val itemId: Long,

    /** 关联建立时刻，epoch 毫秒。 */
    @ColumnInfo(name = "createdAt")
    val createdAt: Long,
)

/** 工程关联的项类型字面量（**小写**英文，03 §2.9 / §10.6 第 77 条）。 */
object ProjectItemType {
    /** 待办。 */
    const val TODO: String = "todo"

    /** 重复计划。 */
    const val PLAN: String = "plan"

    /** 交付物。 */
    const val DELIVERABLE: String = "deliverable"

    val ALL: Set<String> = setOf(TODO, PLAN, DELIVERABLE)
}
