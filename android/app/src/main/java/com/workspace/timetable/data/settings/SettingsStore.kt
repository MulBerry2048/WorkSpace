package com.workspace.timetable.data.settings

import com.workspace.timetable.data.db.dao.SettingDao
import com.workspace.timetable.data.db.entity.SettingKeys
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 设置存储：全部设置读写的唯一入口。（03 §2.10 / §6.6）
 *
 * ### 两条硬约束（会静默出错的语义坑）
 *
 * 1. **改设置一律 `INSERT OR REPLACE` 并紧跟 `SELECT` 核对，不许 `UPDATE`。**
 *    SQLite 的 `UPDATE` 命中一条不存在的行时**静默成功**（affected rows = 0，不报错）。
 *    用 UPDATE 改设置，一旦键不在库里就会出现「界面显示改了、重进又变回去」的幽灵故障。
 *    本类的 [put] 走 [SettingDao.putAndVerify]（写后回读比对），核对失败会返回 false 并记日志，
 *    调用方可据此上报而不是静默。
 *
 * 2. **写入幂等：先比较后写。**
 *    写入与当前值相同的值时不写库、不广播。无条件写库并广播会让
 *    「滑块拖到同一格」「连点两次同一个开关」都触发订阅方整片重算（03 §10.2 第 33 条）。
 *    滑块拖动过程只写库不广播，松手时广播一次（03 §10.2 第 34 条）——
 *    这一条由调用方选 [putSilent] 还是 [put] 来表达。
 */
@Singleton
class SettingsStore @Inject constructor(
    private val dao: SettingDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    // ───────────────────────────────────────────── 读

    /** 取字符串值；键不存在返回 null。 */
    suspend fun getString(key: String): String? = dao.getValue(key)

    /** 取字符串值，缺失时返回给定默认值。 */
    suspend fun getString(key: String, def: String): String = dao.getValue(key) ?: def

    /** 取布尔值；非 "true" 一律按 false（含键不存在）。 */
    suspend fun getBoolean(key: String, def: Boolean = false): Boolean =
        when (dao.getValue(key)) {
            null -> def
            "true" -> true
            else -> false
        }

    /** 取整数值；缺失或解析失败返回默认值。 */
    suspend fun getInt(key: String, def: Int): Int =
        dao.getValue(key)?.toIntOrNull() ?: def

    /** 取小数值；缺失或解析失败返回默认值。 */
    suspend fun getFloat(key: String, def: Float): Float =
        dao.getValue(key)?.toFloatOrNull() ?: def

    /** 订阅某键的值。（Flow 实时） */
    fun observeString(key: String): Flow<String?> = dao.observeValue(key)

    /** 订阅某键的布尔值，缺失按默认值。 */
    fun observeBoolean(key: String, def: Boolean = false): Flow<Boolean> =
        dao.observeValue(key).map { when (it) { null -> def; "true" -> true; else -> false } }

    /** 订阅某键的整数值，缺失按默认值。 */
    fun observeInt(key: String, def: Int): Flow<Int> =
        dao.observeValue(key).map { it?.toIntOrNull() ?: def }

    /** 订阅某前缀下的全部设置行，转成只读映射。 */
    fun observePrefix(prefix: String): Flow<Map<String, String>> =
        dao.observeByPrefix(prefix).map { rows -> rows.associate { it.key to it.value } }

    /** 订阅全表为只读映射（设置页摘要统一刷新用）。 */
    fun observeAll(): Flow<Map<String, String>> =
        dao.observeAll().map { rows -> rows.associate { it.key to it.value } }

    /** 取某前缀下的全部设置（一次性快照，「恢复默认」按域统计差异用）。 */
    suspend fun snapshotPrefix(prefix: String): Map<String, String> =
        dao.getByPrefix(prefix).associate { it.key to it.value }

    /** 取全表快照（备份用）。 */
    suspend fun snapshotAll(): Map<String, String> =
        dao.getAll().associate { it.key to it.value }

    // ───────────────────────────────────────────── 写

    /**
     * 写一项（会广播）：`INSERT OR REPLACE` + 写后 SELECT 核对。
     *
     * @return true = 库内值确实等于期望值；false = 写后核对失败或值未变而跳过
     */
    suspend fun put(key: String, value: String): Boolean = dao.putAndVerify(key, value, clock())

    /**
     * 静默写一项（**不比对、不跳过**）：用于滑块拖动过程，只落库不广播。
     *
     * 仍走 `INSERT OR REPLACE`，仍做写后核对——静默指的是不因「值未变」而跳过，
     * 不是指跳过核对。执行顺序与 [put] 相同。
     */
    suspend fun putSilent(key: String, value: String): Boolean = dao.putAndVerify(key, value, clock())

    /** 只在值变化时写入（幂等）；返回是否真的写了库。 */
    suspend fun putIfChanged(key: String, value: String): Boolean =
        dao.putIfChanged(key, value, clock())

    /** 写布尔值。 */
    suspend fun putBoolean(key: String, value: Boolean): Boolean =
        put(key, if (value) "true" else "false")

    /** 写整数值。 */
    suspend fun putInt(key: String, value: Int): Boolean = put(key, value.toString())

    /** 写小数值（保留两位，够表达 0.60 这类比例）。 */
    suspend fun putFloat(key: String, value: Float): Boolean =
        put(key, String.format(java.util.Locale.US, "%.2f", value))

    /** 删某键。 */
    suspend fun remove(key: String) = dao.delete(key)

    /** 按前缀批量删。 */
    suspend fun removePrefix(prefix: String) = dao.deleteByPrefix(prefix)

    /** 批量写入（恢复备份用）。 */
    suspend fun putAll(values: Map<String, String>) {
        val now = clock()
        dao.putAll(values.map { (k, v) ->
            com.workspace.timetable.data.db.entity.SettingEntity(key = k, value = v, updatedAt = now)
        })
    }

    // ───────────────────────────────────────────── 便捷域读写

    /** 当前选中的**时间表** id；键不存在或解析失败返回 0（0 = 没给）。 */
    suspend fun currentTimetableId(): Long =
        getString(SettingKeys.APP_CURRENT_TIMETABLE_ID)?.toLongOrNull() ?: 0L

    /** 写当前时间表 id（**不是**课表 id，见 03 §10.4 第 59、60 条）。 */
    suspend fun setCurrentTimetableId(timetableId: Long): Boolean =
        put(SettingKeys.APP_CURRENT_TIMETABLE_ID, timetableId.toString())

    /** 某张课表的当前周；读取不到时**回落第 1 周**。 */
    suspend fun currentWeek(scheduleId: Long): Int =
        getString(SettingKeys.uiCurrentWeek(scheduleId))?.toIntOrNull()?.takeIf { it >= 1 } ?: 1

    /**
     * 写某张课表的当前周。
     *
     * **当前周只有这一处写入口**（03 §10.4 第 63 条）：设置页与课表手势各写一份会导致
     * 「设置页改成第 8 周、返回课表仍停在第 3 周」。
     */
    suspend fun setCurrentWeek(scheduleId: Long, week: Int): Boolean =
        put(SettingKeys.uiCurrentWeek(scheduleId), week.coerceAtLeast(1).toString())

    /** 上次用过的课程颜色键；缺失回落七色池首色 blue（必须归一化，否则会传染灰色）。 */
    suspend fun lastCourseColorKey(): String =
        getString(SettingKeys.COURSE_LAST_COLOR_KEY) ?: "blue"

    /** 记上次用过的课程颜色键（静默写，不广播）。 */
    suspend fun setLastCourseColorKey(colorKey: String) =
        putSilent(SettingKeys.COURSE_LAST_COLOR_KEY, colorKey)
}
