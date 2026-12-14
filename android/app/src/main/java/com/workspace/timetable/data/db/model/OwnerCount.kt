package com.workspace.timetable.data.db.model

import androidx.room.ColumnInfo

/**
 * 交付物按归属分组的条数。（03 §6.5）
 *
 * 这是「每行右侧显示 N 项交付物」的唯一来源：页面侧**不得逐行查询计数**
 * （20 条计划就是 20 次全表扫）。
 */
data class OwnerCount(
    @ColumnInfo(name = "ownerId") val ownerId: Long,
    @ColumnInfo(name = "cnt") val count: Int,
)
