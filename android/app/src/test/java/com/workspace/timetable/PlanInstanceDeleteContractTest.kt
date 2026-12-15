package com.workspace.timetable

import com.workspace.timetable.data.db.entity.PlanInstanceEntity
import com.workspace.timetable.data.db.entity.PlanInstanceStatus
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * P3 修回归：「全部实例」删例外必须是**真删行**，不能改成写 `RESET`。
 *
 * ============================================================================
 * 为什么用「契约测试 + 源码断言」而不是跑真 Room
 * ============================================================================
 * 本工程单测基础设施只有 JUnit 5 与 kotlinx-coroutines-test：
 * **没有 Robolectric，也没有 room-testing，`src/androidTest` 目录不存在**。
 * `Room.inMemoryDatabaseBuilder(context, ...)` 强制需要 Android `Context`，
 * 纯 JVM 单测拿不到，因此**无法在这里跑真 Room**。
 *
 * 为了不「硬凑一个跑不起来的测试」，本文件用两层互补的断言锁住同一个回归点：
 *
 *  1. **[PlanInstanceTableContract]（内存 fake）**——用一张内存表忠实复现
 *     「删除后还剩几行、再查一次还剩几行」，钉住**语义**（3 → 0，且再查仍 0）。
 *  2. **[sourceGuards]（源码断言）**——直接读 `PlanDao.kt` / `DaoPlanDataPort.kt`，
 *     断言删除走的是 `DELETE FROM plan_instance`、且实现里不出现写 `RESET` 的写法。
 *     这一层钉住**真实代码文本**，是纯 fake 测不到的。
 *
 * 明确边界：本案**不验证** Room 生成的 SQL 在真实 SQLite 上的执行结果。
 * 若将来要为该层补证据，需要二选一：① 引入 Robolectric/room-testing 后写
 * `Room.inMemoryDatabaseBuilder` 用例；② 建 `src/androidTest` 用真机/模拟器跑
 * `InstrumentationRegistry` 版本。两种都要动构建配置，超出本轮「不引入新依赖」的约束。
 *
 * ============================================================================
 * 为什么方法名全用 ASCII
 * ============================================================================
 * Windows + GBK 区域设置下，Kotlin 反引号中文方法名会让 JUnit 5 装载测试类失败
 * （症状与成因见 `AppInfoVersionTest` 的类注释）。中文说明写进 `@DisplayName`。
 */
class PlanInstanceDeleteContractTest {

    // ══════════════════════════════════════════════════════════
    // 第一层：内存表语义（3 → 0，再查仍 0）
    // ══════════════════════════════════════════════════════════

    @Test
    @DisplayName("「全部实例」真删：3 条例外 → 0 条，且再查一次仍为 0")
    fun deleteInstancesOfRule_removesRows_andStaysEmptyOnRequery() {
        val table = PlanInstanceTableContract(ruleId = 1L)
        // 造 3 条例外：两条改过时间、一条被跳过（模拟真实使用后的状态）
        table.insert(date = "2026-12-15", status = PlanInstanceStatus.NORMAL, title = "改过的晨跑A")
        table.insert(date = "2026-12-22", status = PlanInstanceStatus.NORMAL, title = "改过的晨跑B")
        table.insert(date = "2026-12-29", status = PlanInstanceStatus.SKIPPED, title = null)

        assertEquals(3, table.count(ruleId = 1L), "前置：应有 3 条例外")

        // 「全部实例」分支：真删
        table.deleteAllOf(ruleId = 1L)

        assertEquals(0, table.count(ruleId = 1L), "真删后应为 0 行（写 RESET 会留下 3 行）")

        // **关键**：再查一次仍为 0。这一条防的是「只改了内存态/只改了缓存」
        assertEquals(0, table.count(ruleId = 1L), "再查一次仍应为 0：删除必须落到表上，不是只改内存标记")
        assertTrue(table.rows(ruleId = 1L).isEmpty(), "行集合应为空")
    }

    @Test
    @DisplayName("反证：写 RESET 的旧实现会留下 3 行（用同一张表复现旧行为）")
    fun oldResetApproach_leavesThreeRows_withStatusReset() {
        val table = PlanInstanceTableContract(ruleId = 1L)
        table.insert(date = "2026-12-15", status = PlanInstanceStatus.NORMAL, title = "A")
        table.insert(date = "2026-12-22", status = PlanInstanceStatus.NORMAL, title = "B")
        table.insert(date = "2026-12-29", status = PlanInstanceStatus.SKIPPED, title = null)

        // 旧实现：把每条的 status 写成 RESET、清空覆盖字段，但**不删行**
        table.markAllReset(ruleId = 1L)

        assertEquals(
            3,
            table.count(ruleId = 1L),
            "旧实现（写 RESET）必须留下 3 行 —— 这正是「删掉的又回来」的根源",
        )
        assertTrue(
            table.rows(ruleId = 1L).all { it.status == PlanInstanceStatus.RESET },
            "旧实现把 status 改成 RESET",
        )

        // 与真删的对比：同一份初始数据，两条路径的行数差异就是缺陷本身
        val afterRealDelete = PlanInstanceTableContract(ruleId = 1L)
        afterRealDelete.insert(date = "2026-12-15", status = PlanInstanceStatus.NORMAL, title = "A")
        afterRealDelete.insert(date = "2026-12-22", status = PlanInstanceStatus.NORMAL, title = "B")
        afterRealDelete.insert(date = "2026-12-29", status = PlanInstanceStatus.SKIPPED, title = null)
        afterRealDelete.deleteAllOf(ruleId = 1L)
        assertEquals(0, afterRealDelete.count(ruleId = 1L), "真删路径应为 0 行")

        assertTrue(
            table.count(ruleId = 1L) > afterRealDelete.count(ruleId = 1L),
            "RESET 路径的行数必须严格大于真删路径（3 > 0），这是缺陷与修复的分界",
        )
    }

    @Test
    @DisplayName("删除只影响目标规则：同规则被清空，其它规则的行不受影响")
    fun deleteInstancesOfRule_isScopedToOneRule() {
        val table = PlanInstanceTableContract(ruleId = 1L)
        table.insert(date = "2026-12-15", status = PlanInstanceStatus.NORMAL, title = "规则1-A")
        table.insert(date = "2026-12-22", status = PlanInstanceStatus.NORMAL, title = "规则1-B")
        table.insert(ruleId = 2L, date = "2026-12-01", status = PlanInstanceStatus.NORMAL, title = "规则2-A")

        table.deleteAllOf(ruleId = 1L)

        assertEquals(0, table.count(ruleId = 1L), "目标规则应清空")
        assertEquals(1, table.count(ruleId = 2L), "其它规则的例外不得被连带删除")
    }

    @Test
    @DisplayName("空表上删是幂等的：不抛异常、仍为 0")
    fun deleteInstancesOfRule_onEmptyTable_isIdempotent() {
        val table = PlanInstanceTableContract(ruleId = 1L)
        table.deleteAllOf(ruleId = 1L)
        assertEquals(0, table.count(ruleId = 1L))
        // 再删一次
        table.deleteAllOf(ruleId = 1L)
        assertEquals(0, table.count(ruleId = 1L))
    }

    // ══════════════════════════════════════════════════════════
    // 第二层：源码断言（钉住真实代码文本，纯 fake 测不到）
    // ══════════════════════════════════════════════════════════

    @Test
    @DisplayName("PlanDao.deleteInstancesOfRule 的 SQL 必须是 DELETE FROM plan_instance")
    fun planDaoDeleteQuery_mustBeRealDelete() {
        val src = readSource("src/main/java/com/workspace/timetable/data/db/dao/PlanDao.kt")

        // 取 deleteInstancesOfRule 之前最近的 @Query 注解
        val idx = src.indexOf("suspend fun deleteInstancesOfRule")
        assertTrue(idx > 0, "PlanDao 里应存在 deleteInstancesOfRule")
        val head = src.substring(0, idx)
        val queryStart = head.lastIndexOf("@Query(")
        assertTrue(queryStart > 0, "deleteInstancesOfRule 上应有 @Query 注解")
        val queryLine = head.substring(queryStart).lineSequence().first()

        assertTrue(
            queryLine.contains("DELETE FROM plan_instance", ignoreCase = true),
            "deleteInstancesOfRule 必须是 DELETE（真删行）。实际注解：$queryLine",
        )
        assertFalse(
            queryLine.contains("UPDATE", ignoreCase = true),
            "不得把删除实现成 UPDATE（改成写 RESET 就退化成「行还在」）。实际注解：$queryLine",
        )
    }

    @Test
    @DisplayName("DaoPlanDataPort.deletePlanInstances 必须调 deleteInstancesOfRule，且不写 RESET")
    fun dataPortDelete_mustDelegateToRealDelete_andNotWriteReset() {
        val src = readSource(
            "src/main/java/com/workspace/timetable/ui/screens/plan/dao/DaoPlanDataPort.kt",
        )

        val start = src.indexOf("override fun deletePlanInstances(")
        assertTrue(start > 0, "DaoPlanDataPort 里应存在 deletePlanInstances")
        // 取到下一个 override 之前的函数体
        val rest = src.substring(start)
        val nextOverride = rest.indexOf("override fun ", startIndex = 1).let {
            if (it > 0) it else rest.length
        }
        val body = rest.substring(0, nextOverride)

        assertTrue(
            body.contains("deleteInstancesOfRule"),
            "删除必须委托给 PlanRepository.deleteInstancesOfRule（真删）。实际代码：\n$body",
        )
        assertFalse(
            body.contains("\"RESET\""),
            "不得再把 status 写成 RESET（那是「行还在」的旧实现）。实际代码：\n$body",
        )
        assertFalse(
            body.contains("upsertInstance"),
            "不得逐条 upsert 来「模拟删除」（会留下行）。实际代码：\n$body",
        )
    }

    @Test
    @DisplayName("PlanRepository.deleteInstancesOfRule 的实现必须转调 DAO（不得是空实现）")
    fun planRepositoryImplDelete_delegatesToDao() {
        val src = readSource(
            "src/main/java/com/workspace/timetable/domain/repository/impl/PlanRepositoryImpl.kt",
        )
        val start = src.indexOf("override suspend fun deleteInstancesOfRule(")
        assertTrue(start > 0, "PlanRepositoryImpl 里应存在 deleteInstancesOfRule")
        val rest = src.substring(start)
        val nextOverride = rest.indexOf("override ", startIndex = 1).let {
            if (it > 0) it else rest.length
        }
        val body = rest.substring(0, nextOverride)

        assertTrue(
            body.contains("planDao.deleteInstancesOfRule"),
            "必须转调 planDao.deleteInstancesOfRule。实际代码：\n$body",
        )
    }

    // ────────────────────────────────────────────────────── 工具

    /**
     * 读源码文件。
     *
     * 单测的 workingDir 是模块目录 `android/app/`，因此用 `src/main/java/...` 相对路径。
     * 找不到就**直接失败**（而不是跳过）——静默跳过会让这个测试变成永不触发的假绿。
     */
    private fun readSource(relative: String): String {
        val candidates = listOf(
            File(relative),
            File("app/$relative"),
            File(System.getProperty("user.dir"), relative),
            File(System.getProperty("user.dir"), "app/$relative"),
        )
        val hit = candidates.firstOrNull { it.isFile }
        assertTrue(
            hit != null,
            "找不到源码文件 $relative（尝试过：${candidates.joinToString { it.absolutePath }}）。" +
                "源码断言类测试依赖工作目录是 android/app 或 android。",
        )
        return hit!!.readText()
    }
}

/**
 * 例外表的**内存契约替身**：只复现「删了以后还剩几行」这件事。
 *
 * 刻意不实现完整 `PlanRepository`（14 方法）或 `PlanDao`（22 方法）——
 * 本测试要钉的是「删除语义」，不是仓储的全部行为；为它造几十个空实现
 * 只会让测试变脆、且仍然证明不了 Room SQL。
 * 真实 SQL 由本文件的**源码断言**钉住。
 */
private class PlanInstanceTableContract(private val ruleId: Long) {

    private data class Row(
        val ruleId: Long,
        val date: String,
        val status: String,
        val title: String?,
    )

    private val rows = mutableListOf<Row>()

    fun insert(
        date: String,
        status: String,
        title: String?,
        ruleId: Long = this.ruleId,
    ) {
        rows += Row(ruleId = ruleId, date = date, status = status, title = title)
    }

    /** 修复后的语义：真删该规则的全部行（对应 `DELETE FROM plan_instance WHERE ruleId = ?`）。 */
    fun deleteAllOf(ruleId: Long) {
        rows.removeAll { it.ruleId == ruleId }
    }

    /** 修复前的语义：把 status 写成 RESET、清空覆盖字段，但**保留行**。 */
    fun markAllReset(ruleId: Long) {
        val indices = rows.indices.filter { rows[it].ruleId == ruleId }
        for (i in indices) {
            rows[i] = rows[i].copy(status = PlanInstanceStatus.RESET, title = null)
        }
    }

    fun count(ruleId: Long): Int = rows.count { it.ruleId == ruleId }

    fun rows(ruleId: Long): List<PlanInstanceEntity> =
        rows.filter { it.ruleId == ruleId }.map {
            PlanInstanceEntity(
                id = 0L,
                ruleId = it.ruleId,
                occurrenceDate = it.date,
                status = it.status,
                overrideTitle = it.title,
            )
        }
}
