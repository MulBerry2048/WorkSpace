package com.workspace.timetable.data.db.model

import androidx.room.ColumnInfo

/**
 * 工程进度：分子（已完成数）与分母（待办数 + 计划系列数）。（03 §6.3 / §4.2）
 *
 * 口径（同一读事务内取三个计数）：
 * - 分子 = 已关联、未软删、已完成的待办数
 * - 分母 = 已关联且未软删的待办数 + 已关联的计划系列数
 * - **交付物两侧都不进**
 *
 * 空工程返回 (0,0)，页面显示破折号而不是 0%（03 §10.3 第 49 条）。
 */
data class ProjectProgress(
    @ColumnInfo(name = "doneCount") val doneCount: Int,
    @ColumnInfo(name = "totalCount") val totalCount: Int,
) {
    /** 分母为 0 时页面必须显示破折号，不能显示 0%。 */
    val isEmpty: Boolean get() = totalCount == 0

    /** 百分比 0~100；空工程返回 null，调用方据此显示破折号。 */
    val percent: Int?
        get() = if (isEmpty) null else (doneCount * 100 / totalCount).coerceIn(0, 100)
}
