package com.workspace.timetable.system.exporter

/**
 * CSV 的编码与转义规则（`文档/52_导入导出格式.md` §4.1 / §4.7）。
 *
 * ============================================================================
 * 导出侧六条硬参数（52 §4.1）
 * ============================================================================
 * | 项 | 值 |
 * |---|---|
 * | 编码 | UTF-8，**每个条目开头带 3 字节 BOM**（`EF BB BF`） |
 * | 分隔符 | 半角逗号 `,` |
 * | 换行符 | 回车 + 换行（`\r\n`） |
 * | 表头 | **每个文件都有表头行** |
 * | 日期 | `yyyy-MM-dd`；时刻 `HH:mm`；日期+时刻 `yyyy-MM-dd HH:mm` |
 * | 空值 | **空字符串**（不写 `null`、不写「无」、不写 `-`） |
 * | 布尔 | `1` 为真、`0` 为假 |
 * | 颜色 | `c-` 前缀 + 颜色键（例 `c-blue`） |
 *
 * ============================================================================
 * 转义规则（52 §4.7）：只对**含下面四种字符**的字段生效
 * ============================================================================
 * 若字段内容含下列任一字符，就整体用双引号包起来，并把内部的双引号写成两个双引号：
 *
 * | 触发转义的字符 | 转义方式 |
 * |---|---|
 * | 半角逗号 `,` | 整体加双引号 |
 * | 双引号 `"` | 整体加双引号，内部 `"` 写成 `""` |
 * | 换行 `\n` | 整体加双引号（引号内的换行**原样保留**） |
 * | 回车 `\r` | 整体加双引号 |
 *
 * **不触发转义**：半角分号 `;`（多值连接用它）、制表符、全角逗号 `，`、全角分号 `；`。
 *
 * 后果是确定的：若某个交付物名称本身含 `;`，导出后无法与多值分隔符区分（52 §8 已声明）。
 */
object CsvCodec {

    /** UTF-8 BOM 三字节（52 §4.1）。 */
    val BOM: ByteArray = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())

    /** 导出换行符：回车 + 换行（52 §4.1）。 */
    const val CRLF: String = "\r\n"

    /** 导出分隔符：半角逗号。 */
    const val SEPARATOR: Char = ','

    /** 多值连接符：半角分号（52 §4.3 第 11 列 / §4.5 第 5 列）。 */
    const val MULTI_SEPARATOR: String = ";"

    /**
     * 转义单个字段（52 §4.7）。
     *
     * 只检查四种字符；命中任一即整体加引号。
     */
    fun escapeField(value: String): String {
        val needsQuote = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuote) return value
        val sb = StringBuilder(value.length + 8)
        sb.append('"')
        for (ch in value) {
            if (ch == '"') sb.append("\"\"") else sb.append(ch)
        }
        sb.append('"')
        return sb.toString()
    }

    /**
     * 把一行字段拼成一条 CSV 行（不含行尾换行）。
     *
     * 每个字段独立转义后以半角逗号连接。
     */
    fun joinRow(fields: List<String>): String =
        fields.joinToString(SEPARATOR.toString()) { escapeField(it) }

    /**
     * 生成一个 CSV 文件的完整文本：表头行 + 数据行，行尾用 `\r\n`（52 §4.1）。
     *
     * @param header 表头字段（逐列原文，顺序固定）
     * @param rows 数据行，每行字段数必须等于表头列数
     */
    fun buildFile(header: List<String>, rows: List<List<String>>): String {
        val sb = StringBuilder(256 + rows.size * 64)
        sb.append(joinRow(header)).append(CRLF)
        for (row in rows) {
            sb.append(joinRow(row)).append(CRLF)
        }
        return sb.toString()
    }

    /** 把一个 CSV 文件的文本转成带 BOM 的 UTF-8 字节（52 §4.1）。 */
    fun encodeFile(text: String): ByteArray {
        val body = text.toByteArray(Charsets.UTF_8)
        val out = ByteArray(BOM.size + body.size)
        System.arraycopy(BOM, 0, out, 0, BOM.size)
        System.arraycopy(body, 0, out, BOM.size, body.size)
        return out
    }

    /**
     * 导出的日期格式：`yyyy-MM-dd`（52 §4.1）。
     *
     * 接受的输入是 ISO 文本；为空或格式不符时返回空串（52 §4.1「空值表示空字符串」）。
     */
    fun date(value: String?): String {
        if (value.isNullOrBlank()) return ""
        return if (ISO_DATE.matches(value.trim())) value.trim() else ""
    }

    /** 导出的时刻格式：`HH:mm`。 */
    fun time(value: String?): String {
        if (value.isNullOrBlank()) return ""
        return if (HHMM.matches(value.trim())) value.trim() else ""
    }

    /**
     * 导出的日期+时刻格式：`yyyy-MM-dd HH:mm`（仅用于「完成时间」列）。
     *
     * @param millis epoch 毫秒；null 或 ≤0 返回空串
     */
    fun dateTime(millis: Long?, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
        if (millis == null || millis <= 0L) return ""
        val instant = java.time.Instant.ofEpochMilli(millis)
        val local = java.time.LocalDateTime.ofInstant(instant, zone)
        return java.time.format.DateTimeFormatter
            .ofPattern("yyyy-MM-dd HH:mm")
            .format(local)
    }

    /** 导出布尔：`1` 为真、`0` 为假（52 §4.1）。 */
    fun bool(value: Boolean): String = if (value) "1" else "0"

    /** 导出空值：空字符串（52 §4.1）。 */
    fun blank(value: String?): String = value ?: ""

    /** 导出颜色：`c-` 前缀 + 颜色键（52 §4.1）。 */
    fun color(colorKey: String?): String {
        if (colorKey.isNullOrBlank()) return ""
        return "c-${colorKey.trim().lowercase()}"
    }

    /** 导出整数：直接十进制；null 时按调用方指定的空值处理。 */
    fun int(value: Int?): String = value?.toString() ?: ""

    private val ISO_DATE = Regex("""^\d{4}-\d{2}-\d{2}$""")
    private val HHMM = Regex("""^\d{2}:\d{2}$""")
}

/**
 * CSV 解析器（52 §4.1 导入侧 / §7.2 文件级失败 / §8 边界）。
 *
 * ============================================================================
 * 解析器必须处理的六种确定行为（52 §7.2 / §8 逐条）
 * ============================================================================
 * 1. `BOM` 在开头时跳过一次
 * 2. 换行接受 `\r\n` 与单独 `\n` 混用；**文件末尾无换行也要补一次行结束处理**
 * 3. **引号未闭合** → 记一条解析错误，`line` 为当前行、`column` 为当前列 + 1，原因「引号未闭合」
 * 4. **引号段结束后紧跟其他字符**（如 `"abc"def`）→ 记一条解析错误，原因
 *    「引号段结束后出现意外字符 '<字符>'」，并**把该字符追加进当前字段继续解析**
 * 5. 某行列数不足时，缺的格子按空字符串处理
 * 6. 某行所有格子都空白 → **静默跳过**（不计成功、不计失败）
 *
 * 另外：**引号内的换行会推进行号**，因此行号只用于定位，不保证与文本编辑器的物理行号一致。
 */
object CsvParser {

    /** 一条解析错误（52 §6.3 元素级：行号 + 列号 + 原因）。 */
    data class ParseIssue(val line: Int, val column: Int, val reason: String)

    /** 解析结果：行号 → 字段列表；以及解析阶段的错误。 */
    data class Parsed(
        val rows: List<IndexedRow>,
        val issues: List<ParseIssue>,
    )

    /** 带行号的一行。 */
    data class IndexedRow(val line: Int, val fields: List<String>)

    /**
     * 解析整份 CSV 文本。
     *
     * @param text 原始文本（可带 BOM）
     */
    fun parse(text: String): Parsed {
        val rows = ArrayList<IndexedRow>()
        val issues = ArrayList<ParseIssue>()

        // ① 跳过 BOM（52 §4.1「文件开头若有 BOM 则跳过一次」）
        val body = if (text.isNotEmpty() && text[0] == '\uFEFF') text.substring(1) else text

        val field = StringBuilder()
        val fields = ArrayList<String>()
        var line = 1
        var column = 1
        var inQuotes = false
        var fieldStarted = false
        var i = 0

        fun endField() {
            fields.add(field.toString())
            field.setLength(0)
            fieldStarted = false
        }

        fun endRow() {
            endField()
            rows.add(IndexedRow(line, ArrayList(fields)))
            fields.clear()
        }

        while (i < body.length) {
            val ch = body[i]
            if (inQuotes) {
                when (ch) {
                    '"' -> {
                        // 两个双引号 = 一个转义的双引号
                        if (i + 1 < body.length && body[i + 1] == '"') {
                            field.append('"')
                            i += 2
                            column += 2
                        } else {
                            inQuotes = false
                            i++
                            column++
                            // 引号段结束后紧跟其他字符（52 §7.2 第 4 条）
                            if (i < body.length) {
                                val next = body[i]
                                if (next != ',' && next != '\n' && next != '\r') {
                                    issues.add(
                                        ParseIssue(
                                            line = line,
                                            column = fields.size + 1,
                                            reason = "引号段结束后出现意外字符 '$next'",
                                        ),
                                    )
                                    // 把该字符追加进当前字段继续解析
                                    field.append(next)
                                    i++
                                    column++
                                }
                            }
                        }
                    }
                    '\n' -> {
                        // 引号内的换行原样保留，但**推进行号**（52 §8 行号说明）
                        field.append(ch)
                        line++
                        column = 1
                        i++
                    }
                    '\r' -> {
                        // 引号内的回车原样保留；若是 \r\n 则不重复计行
                        field.append(ch)
                        if (i + 1 < body.length && body[i + 1] == '\n') {
                            field.append('\n')
                            i += 2
                        } else {
                            i++
                        }
                        line++
                        column = 1
                    }
                    else -> {
                        field.append(ch)
                        column++
                        i++
                    }
                }
                continue
            }

            when (ch) {
                '"' -> {
                    inQuotes = true
                    fieldStarted = true
                    column++
                    i++
                }
                ',' -> {
                    endField()
                    column++
                    i++
                }
                '\n' -> {
                    endRow()
                    line++
                    column = 1
                    i++
                }
                '\r' -> {
                    endRow()
                    // \r\n 与单独 \r 都当一次行结束
                    if (i + 1 < body.length && body[i + 1] == '\n') i += 2 else i++
                    line++
                    column = 1
                }
                else -> {
                    field.append(ch)
                    fieldStarted = true
                    column++
                    i++
                }
            }
        }

        // 文件末尾无换行：补一次行结束处理（52 §7.2）
        if (fieldStarted || field.isNotEmpty() || fields.isNotEmpty()) {
            endRow()
        }

        // 引号未闭合（52 §7.2 第 3 条）：记一条错误，列号为当前列 + 1
        if (inQuotes) {
            issues.add(
                ParseIssue(
                    line = line,
                    column = fields.size + 1,
                    reason = "引号未闭合",
                ),
            )
        }

        return Parsed(rows = rows, issues = issues)
    }

    /**
     * 是否表头行（52 §4.1：第一行第一格含「课程名」即当表头跳过）。
     *
     * 注意**只**按第一格判断，不按列名匹配（52 §8：列名只用于「是否当表头跳过」这一件事）。
     */
    fun isHeaderRow(row: IndexedRow): Boolean =
        row.fields.firstOrNull()?.contains("课程名") == true

    /**
     * 某行是否「所有格子都空白」——这类行**静默跳过**（52 §7.2 / §8）。
     *
     * 只有逗号没有内容（如 `,,,,,`）的行会被保留到解析结果里，随后由这里判掉。
     */
    fun isBlankRow(row: IndexedRow): Boolean = row.fields.all { it.isBlank() }

    /** 取第 index 列（0 基）；**列数不足时按空字符串处理**（52 §7.2 第 5 条）。 */
    fun fieldAt(row: IndexedRow, index: Int): String =
        if (index >= 0 && index < row.fields.size) row.fields[index] else ""

    /** 取第 index 列并去首尾空白（52 §8：导入时对每列做去首尾空白）。 */
    fun trimmedAt(row: IndexedRow, index: Int): String = fieldAt(row, index).trim()
}
