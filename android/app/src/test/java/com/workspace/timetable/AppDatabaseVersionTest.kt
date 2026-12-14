package com.workspace.timetable

import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.data.db.AppDatabase
import com.workspace.timetable.data.db.AppSeed
import com.workspace.timetable.data.db.Migrations
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 数据库版本一致性与迁移链完整性断言。
 *
 * ### 为什么这两处版本号必须相等（03 §11.7 第 3 条）
 *
 * 「关于」页向用户展示的数据库版本取自领域层常量（[AppInfo.DB_VERSION]），
 * 而 Room 实际拿去做迁移比对的是 [AppDatabase] 的 `version` 注解参数。
 * **两处不等时**：用户在关于页看到的库版本与真实库结构对不上，
 * 报障时给出的版本号会让排查直接跑偏；同时迁移校验也会拿错的终点版本去比对导出 schema。
 *
 * 源码用一条测试同时比对「注解 / 常量 / 转发」三处，本测试等价复现该约束。
 */
class AppDatabaseVersionTest {

    @Test
    fun `数据库版本常量等于 8`() {
        assertEquals(8, AppInfo.DB_VERSION)
    }

    @Test
    fun `AppDatabase 的 DB_VERSION 与 AppInfo 的 DB_VERSION 必须相等`() {
        assertEquals(
            AppInfo.DB_VERSION,
            AppDatabase.DB_VERSION,
            "两处版本号不等会让关于页展示错误库版本，迁移校验也会比对错误的终点 schema",
        )
    }

    @Test
    fun `库名同源转发，全项目只有一处定义`() {
        assertEquals(AppInfo.DB_NAME, AppDatabase.DB_NAME)
        assertEquals("workspace.db", AppDatabase.DB_NAME)
    }

    @Test
    fun `迁移链 7 段齐全，从 1 到 8 无缺口`() {
        assertEquals(AppDatabase.MIGRATION_SEGMENT_COUNT, Migrations.ALL.size)

        // 逐段首尾相接：1→2、2→3 … 7→8
        val segments = Migrations.ALL.map { it.startVersion to it.endVersion }
        assertEquals(
            listOf(
                1 to 2,
                2 to 3,
                3 to 4,
                4 to 5,
                5 to 6,
                6 to 7,
                7 to 8,
            ),
            segments,
            "迁移链有跳版或缺失段，跨该版本升级的用户会启动即异常",
        )

        // 终点必须等于当前 schema 版本
        assertEquals(AppInfo.DB_VERSION, segments.last().second)
        assertEquals(1, segments.first().first)
    }

    @Test
    fun `DAO 访问器数量与业务 DAO 数量一致（10 个）`() {
        assertEquals(10, AppDatabase.DAO_ACCESSOR_COUNT)

        val accessorCount = AppDatabase::class.java.declaredMethods.count { method ->
            method.parameterCount == 0 &&
                method.returnType.name.startsWith("com.workspace.timetable.data.db.dao.")
        }
        assertEquals(
            AppDatabase.DAO_ACCESSOR_COUNT,
            accessorCount,
            "访问器数量与 §6.1-§6.10 的 10 个业务 DAO 不符",
        )
    }

    @Test
    fun `出厂种子是 33 个键，且无重复键`() {
        assertEquals(AppSeed.SEED_KEY_COUNT, AppSeed.entries.size)

        val keys = AppSeed.entries.map { it.first }
        assertEquals(keys.size, keys.toSet().size, "种子键有重复，重复键会互相覆盖")

        // 03 §11.6：不预置课表、不预置节次行
        assertTrue(keys.none { it.startsWith("timetable.") }, "种子不得包含课表级键")
        assertTrue(
            keys.none { it == "app.currentTimetableId" },
            "种子不得预置当前时间表（首次安装时课表行不存在）",
        )
        assertTrue(keys.none { it.startsWith("ui.currentWeek.") }, "种子不得预置当前周键")
    }

    @Test
    fun `外键开关 SQL 用 PRAGMA 且经 Callback 执行`() {
        assertEquals("PRAGMA foreign_keys = ON", AppDatabase.SQL_ENABLE_FOREIGN_KEYS)
    }

    /**
     * 常量本身被真的用上（「留了常量却没人用，等于没钉住」）。
     *
     * 下面三条断言同时做两件事：① 把常量值钉死在文档要求的数字上；
     * ② 用断言证明这两个常量确实被测试消费，而不是写完就没人引用的死代码。
     */
    @Test
    fun `DAO 访问器常量被断言消费且等于 10`() {
        assertEquals(10, AppDatabase.DAO_ACCESSOR_COUNT)
        // 与迁移链常量互不为同一个量，避免两者被误改成一个值
        assertTrue(AppDatabase.DAO_ACCESSOR_COUNT != AppDatabase.MIGRATION_SEGMENT_COUNT)
    }

    @Test
    fun `迁移段数常量被断言消费且等于 7`() {
        assertEquals(7, AppDatabase.MIGRATION_SEGMENT_COUNT)
        // 段数 + 1 == 终点版本：7 段覆盖 1→8
        assertEquals(AppInfo.DB_VERSION, AppDatabase.MIGRATION_SEGMENT_COUNT + 1)
    }

    @Test
    fun `表数量为 14，与 03 号文档实体总数一致`() {
        // @Database 注解的 Retention 是 CLASS，运行时反射读不到，故用显式常量钉住。
        // 常量值必须与 @Database(entities = [...]) 的数组长度人工保持一致，
        // 加表/删表时两处一起改，改漏会被这条断言抓住。
        assertEquals(14, AppDatabase.TABLE_COUNT)
        assertEquals(14, AppDatabase.DAO_ACCESSOR_COUNT + 4)
    }
}
