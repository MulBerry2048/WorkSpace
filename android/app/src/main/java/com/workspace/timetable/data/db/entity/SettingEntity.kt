package com.workspace.timetable.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 设置项：单表键值对，承载全部设置、当前选中课表、当前周与临时快照。（03 §2.10）
 *
 * 值**全部以字符串承载**：布尔为 "true"/"false"，整数为十进制串，小数为十进制串，
 * 枚举为英文常量。读取方按需自行转换。
 *
 * 写入必须「先比较后写」（03 §10.2 第 33 条）：写入与当前值相同的值时不写库、不广播。
 * 键空间见 [SettingKeys]。
 */
@Entity(tableName = "setting")
data class SettingEntity(
    /** 设置键，文本主键（无自增）。 */
    @PrimaryKey
    @ColumnInfo(name = "key")
    val key: String,

    /** 设置值，统一字符串承载。 */
    @ColumnInfo(name = "value")
    val value: String,

    /** 最后写入时刻，epoch 毫秒。 */
    @ColumnInfo(name = "updatedAt")
    val updatedAt: Long,
)
