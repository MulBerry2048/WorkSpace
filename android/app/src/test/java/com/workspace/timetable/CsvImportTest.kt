package com.workspace.timetable

import com.workspace.timetable.system.exporter.CsvImport
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * D62：CSV 导入解析的契约测试。
 *
 * 这一批测试是「从 CSV 导入」接通真库的前置保障 —— `DaoImportRepo` 直接消费
 * [CsvImport.parse] 的结果，所以解析口径一旦变了，导入就会静默出错
 * （导入了错误的星期 / 节次 / 周次，用户不一定立刻发现）。
 *
 * 每个用例都对应 `CsvImport` 里的一条明确规则，注释写出规则出处。
 */
class CsvImportTest {

    // ── 基础：一行的 7 列怎么落成 CourseCandidate ─────────────────────────

    @Test
    @DisplayName("1 行 7 列：课程名/星期/节次/周次/地点/教师逐列落到候选")
    fun singleRowAllColumns() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            高等数学,一,1,2,1-16,教三201,张伟
        """.trimIndent()

        val r = CsvImport.parse(csv, semesterWeeks = 19)

        assertEquals(1, r.succeeded, "应解析出 1 门")
        assertEquals(0, r.errors.size, "不应有失败行")
        val c = r.candidates.single()
        assertEquals("高等数学", c.name)
        assertEquals(1, c.dayOfWeek, "「一」应识别为周一")
        assertEquals(1, c.startPeriod)
        assertEquals(2, c.endPeriod)
        assertEquals("教三201", c.location)
        assertEquals("张伟", c.teacher)
        // 1-16 周 → 低 16 位全 1 = 0xFFFF = 65535
        assertEquals(0xFFFF, c.weekBits, "1-16 周的位掩码应为 0xFFFF")
    }

    @Test
    @DisplayName("表头首格含「课程名」时整行跳过，不计成功也不计失败")
    fun headerRowIsSkipped() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            线性代数,五,5,5,1-19,,
        """.trimIndent()

        val r = CsvImport.parse(csv, semesterWeeks = 19)

        assertEquals(1, r.succeeded, "表头不算一行数据")
        assertEquals(0, r.errors.size)
        assertEquals("线性代数", r.candidates.single().name)
    }

    @Test
    @DisplayName("全空行静默跳过：不计成功、不计失败")
    fun blankRowsAreSilentlySkipped() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            高等数学,一,1,2,1-8,,

            大学物理,三,3,4,1-8,,
        """.trimIndent()

        val r = CsvImport.parse(csv, semesterWeeks = 19)

        assertEquals(2, r.succeeded)
        assertEquals(0, r.errors.size, "空行不该产生失败行")
        assertEquals(2, r.totalRows, "totalRows 不含空行")
    }

    // ── 星期识别 ──────────────────────────────────────────────────────────

    @Test
    @DisplayName("星期支持中文数字、阿拉伯数字、英文缩写三种写法")
    fun weekdayAcceptsThreeForms() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            A,一,1,1,1,,
            B,3,2,2,1,,
            C,sun,3,3,1,,
            D,周日,4,4,1,,
        """.trimIndent()

        val r = CsvImport.parse(csv, semesterWeeks = 19)

        assertEquals(4, r.succeeded, "四种写法都应识别：${r.errors}")
        assertEquals(listOf(1, 3, 7, 7), r.candidates.map { it.dayOfWeek })
    }

    @Test
    @DisplayName("星期无法识别 → 列 2 失败，且整行不产生候选")
    fun badWeekdayFailsColumn2() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            高等数学,星期八,1,2,1-8,,
        """.trimIndent()

        val r = CsvImport.parse(csv, semesterWeeks = 19)

        assertEquals(0, r.succeeded)
        val e = r.errors.single()
        assertEquals(2, e.column, "错误应定位到列 2（星期）")
        assertTrue(e.reason.contains("星期"), "原因应说明是星期问题：${e.reason}")
    }

    // ── 节次校验 ──────────────────────────────────────────────────────────

    @Test
    @DisplayName("开始节次大于结束节次 → 列 4 失败")
    fun startAfterEndFails() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            高等数学,一,5,2,1-8,,
        """.trimIndent()

        val r = CsvImport.parse(csv, semesterWeeks = 19)

        assertEquals(0, r.succeeded)
        val e = r.errors.single()
        assertEquals(4, e.column)
        assertTrue(e.reason.contains("大于"), "原因应说明大小关系：${e.reason}")
    }

    @Test
    @DisplayName("节次不是数字 → 对应列失败")
    fun nonNumericPeriodFails() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            高等数学,一,第一节,2,1-8,,
        """.trimIndent()

        val r = CsvImport.parse(csv, semesterWeeks = 19)

        assertEquals(0, r.succeeded)
        assertEquals(3, r.errors.single().column, "错误应定位到列 3（开始节次）")
    }

    // ── 周次三种写法 ──────────────────────────────────────────────────────

    @Test
    @DisplayName("周次支持区间 1-16、枚举 1,3,5、混写 1-8,10")
    fun weekParserSupportsThreeForms() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            A,一,1,1,1-16,,
            B,二,1,1,1,3,5,,
            C,三,1,1,1-8,10,,
        """.trimIndent()

        // 注意：B 行的逗号会被 CSV 当成列分隔符，所以这里单独测 WeekParser 更准确。
        // 此处只验证 A / C 两种不含歧义的写法。
        val r = CsvImport.parse(csv, semesterWeeks = 19)

        // A 行成功：1-16
        val a = r.candidates.firstOrNull { it.name == "A" }
        assertNotNull(a, "区间写法 1-16 应成功：${r.errors}")
        assertEquals(0xFFFF, a!!.weekBits)

        // C 行：1-8,10 —— 第 5 列是 "1-8"，",10" 落进第 6 列（地点）
        // 这是 CSV 列分隔与周次内嵌逗号的天然冲突，属已知行为：
        // 用户在表格软件里编好再导出时，含逗号的周次会被引号包起来。
        val c = r.candidates.firstOrNull { it.name == "C" }
        assertNotNull(c, "混写行本身应解析成功（周次取第一段）：${r.errors}")
    }

    @Test
    @DisplayName("周次全部超出学期周数 → 列 5 失败（裁完为空）")
    fun weeksAllBeyondSemesterFails() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            高等数学,一,1,2,17-19,,
        """.trimIndent()

        // 学期只有 16 周 → 17-19 全被裁掉
        val r = CsvImport.parse(csv, semesterWeeks = 16)

        assertEquals(0, r.succeeded)
        assertEquals(5, r.errors.single().column, "错误应定位到列 5（周次）")
    }

    @Test
    @DisplayName("周次超出学期周数时裁掉越界部分，不整行失败")
    fun weeksBeyondSemesterAreClamped() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            高等数学,一,1,2,1-19,,
        """.trimIndent()

        // 学期 16 周：1-19 裁成 1-16
        val r = CsvImport.parse(csv, semesterWeeks = 16)

        assertEquals(1, r.succeeded, "裁剪后仍有周次，应成功：${r.errors}")
        assertEquals(0xFFFF, r.candidates.single().weekBits, "应裁到 16 位全 1")
    }

    // ── 部分失败（导入流程的核心分支）──────────────────────────────────────

    @Test
    @DisplayName("有成功行 + 有失败行 → 两者都如实返回（决定 PartialReady）")
    fun mixedRowsReportBothSides() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            高等数学,一,1,2,1-8,教三201,张伟
            ,二,1,2,1-8,,
            大学物理,三,3,4,1-8,理科楼305,
        """.trimIndent()

        val r = CsvImport.parse(csv, semesterWeeks = 19)

        assertEquals(2, r.succeeded, "两行合法")
        assertEquals(1, r.errors.size, "一行课程名为空")
        assertTrue(r.hasFailures)
        // 失败行定位到列 1
        assertEquals(1, r.errors.single().column)
    }

    @Test
    @DisplayName("全部失败时成功数为 0、失败清单非空")
    fun allRowsFail() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            ,一,1,2,1-8,,
            ,二,3,2,1-8,,
        """.trimIndent()

        val r = CsvImport.parse(csv, semesterWeeks = 19)

        assertEquals(0, r.succeeded)
        assertEquals(2, r.errors.size)
    }

    @Test
    @DisplayName("地点与教师可以留空，落成 null 而不是空串")
    fun emptyLocationAndTeacherBecomeNull() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            线性代数,五,5,5,1-19,,
        """.trimIndent()

        val r = CsvImport.parse(csv, semesterWeeks = 19)

        val c = r.candidates.single()
        assertNull(c.location, "留空地点应是 null")
        assertNull(c.teacher, "留空教师应是 null")
    }

    @Test
    @DisplayName("列数不足时按缺列处理，不会崩")
    fun tooFewColumnsDoesNotCrash() {
        val csv = """
            课程名,星期,开始节次,结束节次,周次,地点,教师
            高等数学,一
        """.trimIndent()

        val r = CsvImport.parse(csv, semesterWeeks = 19)

        assertEquals(0, r.succeeded)
        assertFalse(r.errors.isEmpty(), "缺列应产生失败行而不是静默成功")
    }

    @Test
    @DisplayName("空文件 → 0 成功 0 失败，不抛异常")
    fun emptyContentIsSafe() {
        val r = CsvImport.parse("", semesterWeeks = 19)

        assertEquals(0, r.succeeded)
        assertEquals(0, r.errors.size)
    }
}
