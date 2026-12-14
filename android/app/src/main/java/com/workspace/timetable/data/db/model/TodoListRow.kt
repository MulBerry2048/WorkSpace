package com.workspace.timetable.data.db.model

import androidx.room.ColumnInfo

/**
 * 待办列表投影：**只取 9 列，不取整行**。（03 §6.4）
 *
 * 列选择是硬约束，不是优化建议：取整行会让每次勾选都重发一遍地点、所属计划、提醒方式、
 * 提前量、历史软删兼容列、创建时刻这些列表不渲染的字段，在低端机上表现为
 * 「勾一条、列表抖一下」（03 §10.3 第 45 条）。
 */
data class TodoListRow(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "title") val title: String,
    @ColumnInfo(name = "note") val note: String?,
    @ColumnInfo(name = "ownerDate") val ownerDate: String,
    @ColumnInfo(name = "startAt") val startAt: String?,
    @ColumnInfo(name = "endAt") val endAt: String?,
    @ColumnInfo(name = "done") val done: Boolean,
    @ColumnInfo(name = "doneAt") val doneAt: Long?,
    @ColumnInfo(name = "sortIndex") val sortIndex: Int,
)
