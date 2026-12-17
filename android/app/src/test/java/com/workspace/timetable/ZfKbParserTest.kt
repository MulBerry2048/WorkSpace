package com.workspace.timetable.system.edu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 正方课表解析器单测（D69）。
 *
 * 样本 HTML 的结构**逐字取自真实站点**
 * （`https://jiaowu.gzpyp.edu.cn/jsxsd/xskb/xskb_list.do`，2026-12-17 抓取），
 * 只是把无关的外层删掉，保留 `table#kbtable` 与 `td` 内的成对 `kbcontent1`/`kbcontent`。
 *
 * ## 为什么这些断言必须存在
 *
 * 第一版解析器按「课名 / 周次 / 教室」的**行序**取值，结果是
 * 教师 = 教室名（`15531 人工智能技术实践中心`）、教师字段为空 —— 全错位。
 * 只有把「教师必须等于郭长媛」「教室必须等于 15531…」同时钉死，
 * 才能防止再来一次「按行序猜字段」。
 */
class ZfKbParserTest {

    // ── 单格：一课，显示段无教师、隐藏段有教师 ────────────────────

    private val oneCellHtml = """
        <table id="kbtable" border="1" width="100%">
        <tr>
         <th width="70" height="28" align="center">&nbsp;</th>
         <th width="123" height="28" align="center">星期一</th>
         <th width="123" height="28" align="center">星期二</th>
         <th width="123" height="28" align="center">星期三</th>
         <th width="124" height="28" align="center">星期四</th>
         <th width="124" height="28" align="center">星期五</th>
         <th width="124" height="28" align="center">星期六</th>
         <th width="124" height="28" align="center">星期日</th>
        </tr>
        <tr>
         <th width="70" height="28" align="center">第1-2节&nbsp;<br/></th>
         <td width="123" height="28" align="center" valign="top"  >
          <input type="hidden" name="jx0415zbdiv_1" value="X-1-1">
          <input type="hidden" name="jx0415zbdiv_2" value="X-1-2">
          <div id="X-1-1" class="kbcontent1">&nbsp;</div>
          <div id="X-1-2" style="display: none;" class="kbcontent" >&nbsp;</div>
         </td>
         <td width="123" height="28" align="center" valign="top"  >
          <div id="X-2-1" class="kbcontent1">&nbsp;</div>
          <div id="X-2-2" style="display: none;" class="kbcontent" >&nbsp;</div>
         </td>
         <td width="123" height="28" align="center" valign="top"  >
          <input type="hidden" name="jx0415zbdiv_1" value="X-3-1">
          <input type="hidden" name="jx0415zbdiv_2" value="X-3-2">
          <div id="X-3-1"  class="kbcontent1">AI辅助前端开发<br/><font title='周次(节次)'>2-4,6,9-17(周)</font><br/><font title='教室'>15531 人工智能技术实践中心</font><br/></div>
          <div id="X-3-2" style="display: none;" class="kbcontent">AI辅助前端开发<br/><font title='老师'>郭长媛</font><br/><font title='周次(节次)'>2-4,6,9-17(周)[01-02节]</font><br/><font title='教室'>15531 人工智能技术实践中心</font><br/></div>
          <div id="X-3-1"  class="kbcontent1 sykb1"></div>
          <div id="X-3-2" style="display: none;" class="kbcontent sykb2"></div>
         </td>
         <td width="124" height="28" align="center" valign="top"  >
          <div id="X-4-1" class="kbcontent1">&nbsp;</div>
          <div id="X-4-2" style="display: none;" class="kbcontent" >&nbsp;</div>
         </td>
         <td width="124" height="28" align="center" valign="top"  >
          <div id="X-5-1" class="kbcontent1">&nbsp;</div>
          <div id="X-5-2" style="display: none;" class="kbcontent" >&nbsp;</div>
         </td>
         <td width="124" height="28" align="center" valign="top"  >
          <div id="X-6-1" class="kbcontent1">&nbsp;</div>
          <div id="X-6-2" style="display: none;" class="kbcontent" >&nbsp;</div>
         </td>
         <td width="124" height="28" align="center" valign="top"  >
          <div id="X-7-1" class="kbcontent1">&nbsp;</div>
          <div id="X-7-2" style="display: none;" class="kbcontent" >&nbsp;</div>
         </td>
        </tr>
        </table>
    """.trimIndent()

    @Test
    @DisplayName("单格一课：课名/教师/教室/节次/周次 全部取对，教师不能取成教室")
    fun parsesSingleCell() {
        val got = ZfKbParser.parse(oneCellHtml)
        assertEquals(1, got.size, "只该解析出 1 门课，实际 ${got.map { it.name }}")

        val c = got[0]
        assertEquals(3, c.dayOfWeek, "星期三 = 第 3 个 td = dayOfWeek 3")
        assertEquals(1, c.startPeriod)
        assertEquals(2, c.endPeriod)
        assertEquals("AI辅助前端开发", c.name)
        // ★ 这两条是本轮修的核心：教师与教室不能互换
        assertEquals("郭长媛", c.teacher, "教师必须来自隐藏段的 font title='老师'")
        assertEquals("15531 人工智能技术实践中心", c.location)
        assertEquals(listOf(2, 3, 4, 6, 9, 10, 11, 12, 13, 14, 15, 16, 17), c.weeks)
    }

    // ── 同格两段：同一时段的课被拆成两条记录 ──────────────────────

    @Test
    @DisplayName("同一格两门课：两个 kbcontent 对都要解析出来，周次各自独立")
    fun parsesTwoCoursesInSameCell() {
        val html = """
            <table id="kbtable">
            <tr><th>&nbsp;</th><th>星期一</th><th>星期二</th></tr>
            <tr>
             <th>第3-4节<br/></th>
             <td>
              <div class="kbcontent1">职业生涯发展与就业指导<br/><font title='周次(节次)'>2-3(周)</font><br/><font title='教室'>6307</font><br/></div>
              <div class="kbcontent" style="display:none">职业生涯发展与就业指导<br/><font title='老师'>王丽娜</font><br/><font title='周次(节次)'>2-3(周)[03-04节]</font><br/><font title='教室'>6307</font><br/></div>
              <div class="kbcontent1">职业生涯发展与就业指导<br/><font title='周次(节次)'>4,6(周)</font><br/><font title='教室'>6307</font><br/></div>
              <div class="kbcontent" style="display:none">职业生涯发展与就业指导<br/><font title='老师'>王丽娜</font><br/><font title='周次(节次)'>4,6(周)[03-04节]</font><br/><font title='教室'>6307</font><br/></div>
             </td>
            </tr>
            </table>
        """.trimIndent()

        val got = ZfKbParser.parse(html)
        assertEquals(2, got.size, "同格两段应解析成 2 条，实际 ${got.map { it.weeks }}")
        assertTrue(got.all { it.name == "职业生涯发展与就业指导" })
        assertTrue(got.all { it.teacher == "王丽娜" })
        assertTrue(got.all { it.location == "6307" })
        assertEquals(listOf(2, 3), got[0].weeks)
        assertEquals(listOf(4, 6), got[1].weeks)
    }

    // ── 多行多格：星期与节次都要对 ─────────────────────────────────

    @Test
    @DisplayName("两行两格：dayOfWeek 取 td 序号、节次取行首 th")
    fun parsesMultipleRowsAndCells() {
        val html = """
            <table id="kbtable">
            <tr><th>&nbsp;</th><th>星期一</th><th>星期二</th><th>星期三</th></tr>
            <tr>
             <th>第7-8节<br/></th>
             <td><div class="kbcontent1">人工智能导论（信工）<br/><font title='周次(节次)'>2-4,9-13(周)</font><br/><font title='教室'>6606 机房</font><br/></div>
                 <div class="kbcontent" style="display:none">人工智能导论（信工）<br/><font title='老师'>曾青松</font><br/><font title='周次(节次)'>2-4,9-13(周)[07-08节]</font><br/><font title='教室'>6606 机房</font><br/></div></td>
             <td><div class="kbcontent1">&nbsp;</div><div class="kbcontent">&nbsp;</div></td>
             <td><div class="kbcontent1">思想道德与法治<br/><font title='周次(节次)'>2-4,6,9-13(周)</font><br/><font title='教室'>6403</font><br/></div>
                 <div class="kbcontent" style="display:none">思想道德与法治<br/><font title='老师'>寇向梅</font><br/><font title='周次(节次)'>2-4,6,9-13(周)[07-08节]</font><br/><font title='教室'>6403</font><br/></div></td>
            </tr>
            <tr>
             <th>第9-10节<br/></th>
             <td><div class="kbcontent1">体育1<br/><font title='周次(节次)'>3,6,10,12,14,16,18,20(周)</font><br/><font title='教室'>T123形体室</font><br/></div>
                 <div class="kbcontent" style="display:none">体育1<br/><font title='老师'>郑莹</font><br/><font title='周次(节次)'>3,6,10,12,14,16,18,20(周)[09-10节]</font><br/><font title='教室'>T123形体室</font><br/></div></td>
             <td><div class="kbcontent1">&nbsp;</div><div class="kbcontent">&nbsp;</div></td>
             <td><div class="kbcontent1">&nbsp;</div><div class="kbcontent">&nbsp;</div></td>
            </tr>
            </table>
        """.trimIndent()

        val got = ZfKbParser.parse(html)
        assertEquals(3, got.size)
        val ai = got.first { it.name == "人工智能导论（信工）" }
        assertEquals(1, ai.dayOfWeek)
        assertEquals(7, ai.startPeriod)
        assertEquals(8, ai.endPeriod)
        assertEquals("曾青松", ai.teacher)
        assertEquals("6606 机房", ai.location)

        val sx = got.first { it.name == "思想道德与法治" }
        assertEquals(3, sx.dayOfWeek)
        assertEquals(7, sx.startPeriod)
        assertEquals("寇向梅", sx.teacher)
        assertEquals("6403", sx.location)

        val pe = got.first { it.name == "体育1" }
        assertEquals(1, pe.dayOfWeek)
        assertEquals(9, pe.startPeriod)
        assertEquals(10, pe.endPeriod)
        assertEquals("郑莹", pe.teacher)
        assertEquals(listOf(3, 6, 10, 12, 14, 16, 18, 20), pe.weeks)
    }

    // ── 空页 / 无表格 ──────────────────────────────────────────────

    @Test
    @DisplayName("没有 kbtable 时返回空列表（调用方据此判 ParseFailed）")
    fun returnsEmptyWhenNoTable() {
        assertTrue(ZfKbParser.parse("<html><body>登录</body></html>").isEmpty())
        assertTrue(ZfKbParser.parse("").isEmpty())
    }

    @Test
    @DisplayName("全空表格返回空列表，不能解析出空名课")
    fun returnsEmptyForBlankTable() {
        val html = """
            <table id="kbtable">
            <tr><th>&nbsp;</th><th>星期一</th></tr>
            <tr><th>第1-2节</th>
                <td><div class="kbcontent1">&nbsp;</div><div class="kbcontent">&nbsp;</div></td>
            </tr>
            </table>
        """.trimIndent()
        assertTrue(ZfKbParser.parse(html).isEmpty())
    }

    // ── 周次归一化：本轮真正的根因 ────────────────────────────────

    @Test
    @DisplayName("周次原文带 (周) 与 [01-02节] 壳时必须能归一化，否则整页解析出 0 条")
    fun normalizesWeeksText() {
        // 显示段形态
        assertEquals("2-4,6,9-17", ZfKbParser.normalizeWeeksText("2-4,6,9-17(周)"))
        // 隐藏段形态（多一段节次壳）
        assertEquals("2-4,6,9-17", ZfKbParser.normalizeWeeksText("2-4,6,9-17(周)[01-02节]"))
        assertEquals("2-4,6,9-13", ZfKbParser.normalizeWeeksText("2-4,6,9-13(周)[07-08节]"))
        assertEquals("3,6,10,12,14,16,18,20",
            ZfKbParser.normalizeWeeksText("3,6,10,12,14,16,18,20(周)[09-10节]"))
        // 中文括号与全角标点
        assertEquals("1-16", ZfKbParser.normalizeWeeksText("1-16（周）"))
        assertEquals("1,3,5", ZfKbParser.normalizeWeeksText("1，3，5(周)"))
        // 「第N周」变体
        assertEquals("1-16", ZfKbParser.normalizeWeeksText("第1-16周"))
        // 已经是干净的也不能被改坏
        assertEquals("1-16", ZfKbParser.normalizeWeeksText("1-16"))
    }

    @Test
    @DisplayName("归一化后必须能被 WeekParser 解析成非空周集合")
    fun normalizedTextIsParseable() {
        for (raw in listOf(
            "2-4,6,9-17(周)",
            "2-4,6,9-17(周)[01-02节]",
            "3,6,10,12,14,16,18,20(周)[09-10节]",
            "2-3(周)",
            "4,6(周)[03-04节]",
        )) {
            val weeks = com.workspace.timetable.system.exporter.WeekParser
                .parse(ZfKbParser.normalizeWeeksText(raw))
            assertTrue(
                weeks != null && weeks.isNotEmpty(),
                "周次 $raw 归一化后仍解析不出周集合",
            )
        }
    }
}
