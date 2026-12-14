package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 长期工程：跨课表的任务容器（截止日、进度、归档）。（03 §2.6）
 *
 * 表内没有 timetableId：工程不随课表切换而消失。
 *
 * **[colorKey] 的库级默认值是全库唯一一处显式 `DEFAULT`。**
 * 两个理由（03 §2.6 / §10.1 第 6 条）：
 * ① SQLite 给非空表加 NOT NULL 列必须带默认值；
 * ② 迁移校验会拿库里的默认值比对导出的 schema，两处不一致会导致启动报「迁移未正确处理 project」。
 * 因此**库级 DEFAULT 与实体默认值必须同时保留，且都取 slate**。
 */
@Entity(tableName = "project")
data class ProjectEntity(
    /** 主键；待办归属、工程关联、交付物归属都指向它。 */
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0L,

    /** 非空；同表内不允许同名工程（写入前查全表判重）。 */
    @ColumnInfo(name = "name")
    val name: String,

    /** 截止日 `yyyy-MM-dd`。 */
    @ColumnInfo(name = "deadline")
    val deadline: String? = null,

    /** 手动进度 0~100，单位百分比；null 表示不用手动值。切回自动进度时必须保留，不得清空。 */
    @ColumnInfo(name = "manualProgress")
    val manualProgress: Int? = null,

    /** 是否走自动进度；为 false 时页面显示 manualProgress，为 true 时按关联的待办与计划算。 */
    @ColumnInfo(name = "autoProgressFromItems")
    val autoProgressFromItems: Boolean = true,

    /** 归档时刻，epoch 毫秒；非空即不进入「进行中工程列表」，但仍在全量列表与统计里。 */
    @ColumnInfo(name = "archivedAt")
    val archivedAt: Long? = null,

    /** 创建时刻，epoch 毫秒。工程列表按它降序排。 */
    @ColumnInfo(name = "createdAt")
    val createdAt: Long,

    /** 工程色，七色之一；新建工程只允许七色，slate 仅作为老数据回落。库级 DEFAULT 'slate'。 */
    @ColumnInfo(name = "colorKey", defaultValue = "slate")
    val colorKey: String = DEFAULT_COLOR_KEY,
) {
    companion object {
        /**
         * 工程色默认值：**必须**与库级 `DEFAULT` 一致，都取 `slate`。
         * 选 slate 而不是 blue 是因为 slate 正是升级前工程卡片左侧色条写死的颜色，
         * 这样所有老工程外观不变（03 §8.1 第 8 版迁移）。
         */
        const val DEFAULT_COLOR_KEY: String = "slate"

        /** 新建工程允许的七色（slate 只在老数据回落时出现）。 */
        val NEW_PROJECT_COLOR_KEYS: List<String> =
            listOf("blue", "red", "orange", "purple", "green", "teal", "pink")

        /** 手动进度区间。 */
        const val MIN_MANUAL_PROGRESS: Int = 0
        const val MAX_MANUAL_PROGRESS: Int = 100
    }
}
