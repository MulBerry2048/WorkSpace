package com.workspace.timetable.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.workspace.timetable.data.db.entity.SettingEntity
import kotlinx.coroutines.flow.Flow

/**
 * 设置 DAO：单表键值对。（03 §6.6）
 *
 * ### 写入必须「INSERT OR REPLACE 并紧跟 SELECT 核对」，不许 UPDATE
 *
 * 原因：SQLite 的 `UPDATE` 命中一条不存在的行时**静默成功**（affected rows = 0，不报错）。
 * 用 UPDATE 改设置，一旦键不在库里就会出现「界面显示改了、重进又变回去」的幽灵故障。
 * 因此 [putAndVerify] 走 `INSERT OR REPLACE` + 立刻回读比对，返回布尔核对结果。
 *
 * ### 写入幂等（03 §10.2 第 33 条）
 * 写入与当前值相同的值时不写库、不广播。调用方用 [putIfChanged] 落实这条。
 */
@Dao
interface SettingDao {

    /** 取某键的值；键不存在返回 null。 */
    @Query("SELECT value FROM setting WHERE `key` = :key")
    suspend fun getValue(key: String): String?

    /** 订阅某键的值。（Flow 实时） */
    @Query("SELECT value FROM setting WHERE `key` = :key")
    fun observeValue(key: String): Flow<String?>

    /** 订阅某前缀下的全部设置行。 */
    @Query("SELECT * FROM setting WHERE `key` LIKE :prefix || '%'")
    fun observeByPrefix(prefix: String): Flow<List<SettingEntity>>

    /** 取某前缀下的全部设置行（一次性）。 */
    @Query("SELECT * FROM setting WHERE `key` LIKE :prefix || '%'")
    suspend fun getByPrefix(prefix: String): List<SettingEntity>

    /** 取全表（备份与「恢复默认」比对用），无显式排序。 */
    @Query("SELECT * FROM setting")
    suspend fun getAll(): List<SettingEntity>

    /** 订阅全表（设置页摘要统一刷新用）。（Flow 实时） */
    @Query("SELECT * FROM setting")
    fun observeAll(): Flow<List<SettingEntity>>

    /**
     * 写入一项：`INSERT OR REPLACE`，**不是 UPDATE**。
     *
     * 用 `@Upsert` 生成的是 `INSERT ... ON CONFLICT DO UPDATE`，语义等价于 INSERT OR REPLACE
     * 但不会删除重插（对 setting 这种无子表的表两者等价，选 @Upsert 更稳）。
     */
    @Upsert
    suspend fun put(entity: SettingEntity)

    /**
     * 写入并把核对结果返回给调用方：写入后**立刻 SELECT 回读**，与期望值比对。
     *
     * @return true 表示库内值确实等于期望值；false 表示写后核对失败（应上报而不是静默）
     */
    suspend fun putAndVerify(key: String, value: String, now: Long): Boolean {
        put(SettingEntity(key = key, value = value, updatedAt = now))
        return getValue(key) == value
    }

    /**
     * 先比较后写（写入幂等）：与当前值相同则不写库、不广播。
     *
     * @return true 表示本次真的写了库（订阅方会收到一次发射）；false 表示值未变、跳过
     */
    suspend fun putIfChanged(key: String, value: String, now: Long): Boolean {
        if (getValue(key) == value) return false
        return putAndVerify(key, value, now)
    }

    /** 删某键。 */
    @Query("DELETE FROM setting WHERE `key` = :key")
    suspend fun delete(key: String)

    /** 按前缀批量删（删课表时清该课表设置）。 */
    @Query("DELETE FROM setting WHERE `key` LIKE :prefix || '%'")
    suspend fun deleteByPrefix(prefix: String)

    /** 清空全表。 */
    @Query("DELETE FROM setting")
    suspend fun deleteAll()

    /** 批量写入（恢复备份用）。 */
    @Upsert
    suspend fun putAll(entities: List<SettingEntity>)
}
