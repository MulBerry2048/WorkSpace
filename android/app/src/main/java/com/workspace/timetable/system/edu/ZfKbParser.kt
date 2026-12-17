package com.workspace.timetable.system.edu

import com.workspace.timetable.system.exporter.WeekParser

/**
 * 正方教务课表 HTML 解析器（D69）。
 *
 * ## 真实页面结构（抓自 `https://jiaowu.gzpyp.edu.cn/jsxsd/xskb/xskb_list.do`）
 *
 * ```html
 * <table id="kbtable" ...>
 *   <tr>
 *     <th width="70">&nbsp;</th>
 *     <th width="123">星期一</th> ... <th width="124">星期日</th>
 *   </tr>
 *   <tr>
 *     <th width="70">第1-2节<br/></th>
 *     <td ...>
 *       <div class="kbcontent1">AI辅助前端开发<br/>
 *         <font title='周次(节次)'>2-4,6,9-17(周)</font><br/>
 *         <font title='教室'>15531 人工智能技术实践中心</font><br/></div>
 *       <div class="kbcontent" style="display:none">AI辅助前端开发<br/>
 *         <font title='老师'>郭长媛</font><br/>
 *         <font title='周次(节次)'>2-4,6,9-17(周)[01-02节]</font><br/>
 *         <font title='教室'>15531 人工智能技术实践中心</font><br/></div>
 *       ... (同一格多门课时，kbcontent1/kbcontent 成对重复)
 *     </td>
 *     ... 共 7 个 td
 *   </tr>
 *   ... 共 8 行（第1-2节 / 第3-4节 / 第5-6节 / 第7-8节 / 第9-10节 / 第11-13节 / 第14-15节 / 第16-17节）
 * </table>
 * ```
 *
 * ## 为什么按 `title` 属性取值，而不是按行序
 *
 * 最初的实现按「课名 / 周次 / 教室」的行序取，结果**教师和教室全错位**：
 * 显示段（`kbcontent1`）只有「课名 / 周次 / 教室」三行，**没有教师**；
 * 教师只出现在隐藏段的 `<font title='老师'>` 里。
 *
 * 而 `<font>` 上带着 `title='老师' | '周次(节次)' | '教室'` 这个**语义标签** —— 直接按它取，
 * 既不依赖行序，也不怕「有的课没教室」导致后续行错位。
 *
 * ## 节次从哪来
 *
 * 行首 `<th>` 给的是**节次段**（`第1-2节`），不是单节。所以 `startPeriod/endPeriod`
 * 直接取这个段的上下界 —— 教务就是这样排的（一门课占满整个段）。
 * 隐藏段的 `[01-02节]` 是同一信息的另一种写法，两者一致时不额外处理。
 */
object ZfKbParser {

    /** 一门课（教务侧原始形态）。 */
    data class EduCourse(
        /** 1 = 周一 … 7 = 周日。 */
        val dayOfWeek: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val name: String,
        val teacher: String,
        val location: String,
        /** 周集合（升序去重，非空）。 */
        val weeks: List<Int>,
    )

    /**
     * 解析整页 HTML。
     *
     * @return 解析出的课程；页面里找不到课表表格时返回空列表
     *   （调用方据此判 `ParseFailed`，见 `52 §4.11` 六种失败）
     */
    fun parse(html: String): List<EduCourse> {
        val table = tableOf(html) ?: return emptyList()
        val out = ArrayList<EduCourse>()

        for (row in rowsOf(table)) {
            val head = thOf(row) ?: continue
            val label = stripTags(head)
            val range = periodRangeOf(label) ?: continue   // 含「星期」的表头行在这里被跳过

            val tds = tdsOf(row)
            for ((idx, td) in tds.withIndex()) {
                if (idx >= 7) break
                out += parseCell(td, idx + 1, range.first, range.second)
            }
        }
        return out
    }

    // ── 表格定位 ─────────────────────────────────────────────────────

    private fun tableOf(html: String): String? {
        val start = html.indexOf("<table id=\"kbtable\"")
        if (start < 0) return null
        val end = html.indexOf("</table>", start)
        if (end < 0) return null
        return html.substring(start, end)
    }

    private fun rowsOf(table: String): List<String> =
        Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL)
            .findAll(table).map { it.groupValues[1] }.toList()

    private fun thOf(row: String): String? =
        Regex("<th[^>]*>(.*?)</th>", RegexOption.DOT_MATCHES_ALL)
            .find(row)?.groupValues?.get(1)

    private fun tdsOf(row: String): List<String> =
        Regex("<td[^>]*>(.*?)</td>", RegexOption.DOT_MATCHES_ALL)
            .findAll(row).map { it.groupValues[1] }.toList()

    /**
     * `第1-2节` → `1 to 2`；`第3节` → `3 to 3`；表头行（`&nbsp;` / 星期）→ null。
     */
    private fun periodRangeOf(label: String): Pair<Int, Int>? {
        val t = label.trim()
        if (t.isEmpty() || t.contains("星期")) return null
        Regex("第\\s*(\\d+)\\s*[-–]\\s*(\\d+)\\s*节").find(t)?.let {
            return it.groupValues[1].toInt() to it.groupValues[2].toInt()
        }
        Regex("第\\s*(\\d+)\\s*节").find(t)?.let {
            val p = it.groupValues[1].toInt()
            return p to p
        }
        return null
    }

    // ── 周次文本归一化 ───────────────────────────────────────────────

    /**
     * 把正方的周次串归一化成 [WeekParser] 认识的形态（D69）。
     *
     * ## 这是个真实的坑，不修就整页解析出 0 条
     *
     * 正方 `<font title='周次(节次)'>` 的文本长这样（两种都必须处理）：
     *
     * | 出现位置 | 原文 |
     * |---|---|
     * | 显示段 `kbcontent1` | `2-4,6,9-17(周)` |
     * | 隐藏段 `kbcontent` | `2-4,6,9-17(周)[01-02节]` |
     *
     * 而 `WeekParser.parse` 只认 `2-4,6,9-17`（它还要接受 `单周`/`双周`/`全周` 后缀，
     * 但没有 `(周)` 与 `[01-02节]` 这种壳）。
     *
     * 第一版直接把原文丢给 `WeekParser.parse` → 一律返回 `null` →
     * `parseCell` 里 `continue` 跳过每一条 → **整页返回空列表**。
     * 而这一步没有任何日志，现象就是「登录成功、页面也拉到了、但预览 0 门课」。
     *
     * ## 归一化规则
     *
     * 1. 去掉尾部 `[...节]`（节次段，已经在行首 `<th>` 拿到，不重复使用）
     * 2. 去掉 `(周)` / `（周）` / `周` 包裹
     * 3. 全角逗号/短横 → 半角
     */
    internal fun normalizeWeeksText(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return s
        // 1) 去掉末尾 [01-02节] / ［01-02节］
        s = s.replace(Regex("\\s*[\\[［][^\\]］]*节\\s*[\\]］]\\s*$"), "")
        // 2) 去掉 (周) / （周） 包裹；也接受「第1-16周」「1-16周」
        s = s.replace(Regex("^\\s*第\\s*"), "")
        s = s.replace(Regex("\\s*[（(]\\s*周\\s*[)）]\\s*$"), "")
        s = s.replace(Regex("\\s*周\\s*$"), "")
        // 3) 全角 → 半角
        s = s.replace('，', ',').replace('－', '-').replace('–', '-').replace('—', '-')
        return s.trim()
    }


    /**
     * 一个 `td` 里可能有**多门课**（同一格同一时段排了两门）。
     *
     * 结构是成对出现：`kbcontent1`（显示段，无教师）+ `kbcontent`（隐藏段，有教师）。
     * 所以按「成对」推进：第 0/1 个是一组，第 2/3 个是一组……
     */
    private fun parseCell(
        td: String,
        dayOfWeek: Int,
        startPeriod: Int,
        endPeriod: Int,
    ): List<EduCourse> {
        val divs = Regex(
            "class=\"kbcontent[^\"]*\"[^>]*>(.*?)</div>",
            RegexOption.DOT_MATCHES_ALL,
        ).findAll(td).map { it.groupValues[1] }.toList()
        if (divs.isEmpty()) return emptyList()

        val result = ArrayList<EduCourse>()
        var i = 0
        while (i < divs.size) {
            val display = blocksOf(divs[i])
            val hidden = if (i + 1 < divs.size) blocksOf(divs[i + 1]) else emptyList()
            for ((bi, d) in display.withIndex()) {
                val h = hidden.getOrNull(bi)
                val name = d.name.ifBlank { h?.name.orEmpty() }
                if (name.isBlank()) continue
                val teacher = h?.teacher?.takeIf { it.isNotBlank() } ?: d.teacher
                val location = d.location.ifBlank { h?.location.orEmpty() }
                val weeksText = h?.weeksText?.takeIf { it.isNotBlank() } ?: d.weeksText
                val weeks = WeekParser.parse(normalizeWeeksText(weeksText)) ?: continue
                if (weeks.isEmpty()) continue
                result += EduCourse(
                    dayOfWeek = dayOfWeek,
                    startPeriod = startPeriod,
                    endPeriod = endPeriod,
                    name = name,
                    teacher = teacher,
                    location = location,
                    weeks = weeks,
                )
            }
            i += 2
        }
        return result
    }

    /** 一段 `kbcontent` 内的课块（`---------------------` 分隔多门）。 */
    private data class RawBlock(
        val name: String,
        val teacher: String,
        val location: String,
        val weeksText: String,
    )

    private fun blocksOf(segHtml: String): List<RawBlock> {
        // 把 <font title='X'>值</font> 变成一行 `@X@值`，其余标签剥掉、<br> 变换行
        val withTags = Regex(
            "<font\\s+title='([^']*)'\\s*>(.*?)</font>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        ).replace(segHtml) { m ->
            "\n@" + m.groupValues[1] + "@" + stripTags(m.groupValues[2]) + "\n"
        }
        val text = withTags
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .let { stripTags(it) }
            .replace('\u00A0', ' ')

        val blocks = ArrayList<RawBlock>()
        var name = ""
        var teacher = ""
        var location = ""
        var weeks = ""

        fun flush() {
            if (name.isNotBlank() || weeks.isNotBlank()) {
                blocks += RawBlock(name.trim(), teacher.trim(), location.trim(), weeks.trim())
            }
            name = ""; teacher = ""; location = ""; weeks = ""
        }

        for (raw in text.split('\n')) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            // 分隔线：全是 - 且长度 >= 3
            if (line.length >= 3 && line.all { it == '-' }) { flush(); continue }
            if (line.startsWith("@") && line.indexOf('@', startIndex = 1) > 0) {
                val second = line.indexOf('@', startIndex = 1)
                if (second > 0) {
                    val tag = line.substring(1, second)
                    val value = line.substring(second + 1).trim()
                    when {
                        tag.contains("老师") || tag.contains("教师") -> teacher = value
                        tag.contains("周次") -> weeks = value
                        tag.contains("教室") || tag.contains("地点") -> location = value
                    }
                    continue
                }
            }
            if (name.isBlank()) name = line
        }
        flush()
        return blocks
    }

    private fun stripTags(s: String): String =
        s.replace(Regex("<[^>]+>"), "")
            .replace("&nbsp;", " ").replace("&nbsp", " ")
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .trim()
}
