package com.workspace.timetable.system.exporter

/**
 * 课程 CSV 导入的识别与逐列校验（`文档/52_导入导出格式.md` §4.8 / §4.9 / §7.1）。
 *
 * ============================================================================
 * 逐列校验顺序与错误文案（52 §7.1 逐条，**顺序即优先级**）
 * ============================================================================
 * | 列 | 非法情况 | 文案 |
 * |---|---|---|
 * | 1 课程名 | 空或全空白 | 列 1，`课程名为空` |
 * | 2 星期 | 空、无法识别 | 列 2，`星期无法识别：<原值>` |
 * | 3 开始节次 | 非整数 | 列 3，`开始节次不是数字：<原值>` |
 * | 4 结束节次 | 非整数 | 列 4，`结束节次不是数字：<原值>` |
 * | 3 与 4 | 开始 > 结束 | 列 4，`开始节次大于结束节次` |
 * | 5 周次 | 空/不可解析/越界/掩码为 0 | 列 5，`周次格式无法识别：<原值>` |
 * | 6 地点 | 任意值 | 无错误（空白写成空值） |
 * | 7 教师 | 任意值 | 无错误 |
 * | 8 及以后 | 任意值 | **整列不读取** |
 *
 * **不做的事**（52 §7.1 末段，逐条不得多做）：任何一列都不填默认值（除第 6、7 列空白即空值）；
 * 不做「跳过该列继续」；**不做数值范围修正**（开始节次写 99 也照收）；
 * 不做周次裁剪以外的修正。
 *
 * **同一行同时有多个错误时只报第一个**（52 §8：按列序 1→5 依次校验，命中即继续下一行）。
 */
object CsvImport {

    /** 元素级失败（52 §6.3：失败载荷必须是元素级结构）。 */
    data class RowError(
        val row: Int,
        val column: Int,
        val reason: String,
    )

    /** 解析成功的一行（已校验通过的强类型中间态）。 */
    data class CourseCandidate(
        /** 原始行号，用于失败清单定位。 */
        val line: Int,
        val name: String,
        val dayOfWeek: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        /** 已裁到学期周数的位掩码。 */
        val weekBits: Int,
        /** 解析出的原始周集合（供判重与调试）。 */
        val weeks: List<Int>,
        val location: String?,
        val teacher: String?,
    )

    /** 整份文件的解析结果（52 §3.2）。 */
    data class ParseResult(
        val totalRows: Int,
        val candidates: List<CourseCandidate>,
        val errors: List<RowError>,
        val parseIssues: List<CsvParser.ParseIssue> = emptyList(),
    ) {
        /** 成功行数。 */
        val succeeded: Int get() = candidates.size

        /** 是否有失败行。 */
        val hasFailures: Boolean get() = errors.isNotEmpty()
    }

    /**
     * 解析整份课程 CSV（不写库）。
     *
     * @param text CSV 原文（可带 BOM）
     * @param semesterWeeks 目标课表的学期周数，用于**入库前裁剪掩码**
     *   （52 §4.10 补充规则 2：不裁会让同一条记录算出两个不同位掩码）
     * @param onProgress 进度回调 `(已完成行数, 总行数)`；总行数未知时传 0
     */
    fun parse(
        text: String,
        semesterWeeks: Int = 19,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): ParseResult {
        val parsed = CsvParser.parse(text)
        val safeWeeks = semesterWeeks.coerceIn(1, 30)

        // 表头：第一行第一格含「课程名」即当表头跳过（52 §4.1）
        val dataRows = parsed.rows.filterIndexed { index, row ->
            !(index == 0 && CsvParser.isHeaderRow(row))
        }

        // 「某行所有格子都空白 → 静默跳过，不计成功、不计失败」（52 §7.2）
        val effective = dataRows.filterNot { CsvParser.isBlankRow(it) }
        val total = effective.size

        val candidates = ArrayList<CourseCandidate>()
        val errors = ArrayList<RowError>()

        effective.forEachIndexed { index, row ->
            onProgress(index, total)
            val outcome = validateRow(row, safeWeeks)
            when (outcome) {
                is RowOutcome.Ok -> candidates.add(outcome.candidate)
                is RowOutcome.Bad -> errors.add(outcome.error)
            }
        }
        onProgress(total, total)

        // 解析器层面的错误（引号未闭合等）也进失败清单（52 §7.2）
        val parseIssues = parsed.issues.map { issue ->
            RowError(row = issue.line, column = issue.column, reason = issue.reason)
        }

        return ParseResult(
            totalRows = total,
            candidates = candidates,
            errors = errors + parseIssues,
            parseIssues = parsed.issues,
        )
    }

    private sealed interface RowOutcome {
        data class Ok(val candidate: CourseCandidate) : RowOutcome
        data class Bad(val error: RowError) : RowOutcome
    }

    /**
     * 逐列校验一行（顺序 1→5，命中即返回）。
     *
     * 列号在错误里用 **1 基**（与文档表格一致）。
     */
    private fun validateRow(row: CsvParser.IndexedRow, semesterWeeks: Int): RowOutcome {
        // ── 列 1：课程名 ──────────────────────────────────────────────
        val name = CsvParser.trimmedAt(row, 0)
        if (name.isEmpty()) {
            return RowOutcome.Bad(RowError(row.line, 1, "课程名为空"))
        }

        // ── 列 2：星期 ────────────────────────────────────────────────
        val weekdayRaw = CsvParser.trimmedAt(row, 1)
        val dayOfWeek = WeekdayParser.parse(weekdayRaw)
            ?: return RowOutcome.Bad(
                RowError(row.line, 2, "星期无法识别：$weekdayRaw"),
            )

        // ── 列 3：开始节次 ────────────────────────────────────────────
        val startRaw = CsvParser.trimmedAt(row, 2)
        val startPeriod = startRaw.toIntOrNull()
            ?: return RowOutcome.Bad(
                RowError(row.line, 3, "开始节次不是数字：$startRaw"),
            )

        // ── 列 4：结束节次 ────────────────────────────────────────────
        val endRaw = CsvParser.trimmedAt(row, 3)
        val endPeriod = endRaw.toIntOrNull()
            ?: return RowOutcome.Bad(
                RowError(row.line, 4, "结束节次不是数字：$endRaw"),
            )

        // ── 列 3 与 4 的交叉校验 ──────────────────────────────────────
        if (startPeriod > endPeriod) {
            return RowOutcome.Bad(RowError(row.line, 4, "开始节次大于结束节次"))
        }

        // ── 列 5：周次 ────────────────────────────────────────────────
        val weeksRaw = CsvParser.trimmedAt(row, 4)
        val weekSet = WeekParser.parse(weeksRaw)
            ?: return RowOutcome.Bad(
                RowError(row.line, 5, "周次格式无法识别：$weeksRaw"),
            )
        if (weekSet.isEmpty()) {
            return RowOutcome.Bad(
                RowError(row.line, 5, "周次格式无法识别：$weeksRaw"),
            )
        }

        // 入库前裁到学期周数（52 §4.1 / §8）
        val clamped = weekSet.filter { it <= semesterWeeks }
        if (clamped.isEmpty()) {
            // 全部超出学期周数：解析本身合法，但裁完为空——按「掩码为 0」失败（52 §4.9 末条）
            return RowOutcome.Bad(
                RowError(row.line, 5, "周次格式无法识别：$weeksRaw"),
            )
        }
        val bits = clamped.fold(0) { acc, week -> acc or (1 shl (week - 1)) }

        // ── 列 6：地点（空白写成空值，非空原样保存）────────────────────
        val location = CsvParser.trimmedAt(row, 5).takeIf { it.isNotEmpty() }

        // ── 列 7：教师 ────────────────────────────────────────────────
        val teacher = CsvParser.trimmedAt(row, 6).takeIf { it.isNotEmpty() }

        // 列 8 及以后整列不读取（52 §7.1）

        return RowOutcome.Ok(
            CourseCandidate(
                line = row.line,
                name = name,
                dayOfWeek = dayOfWeek,
                startPeriod = startPeriod,
                endPeriod = endPeriod,
                weekBits = bits,
                weeks = clamped,
                location = location,
                teacher = teacher,
            ),
        )
    }
}

/**
 * 星期识别（52 §4.8，按顺序匹配，**先命中先返回**）。
 *
 * | 顺序 | 输入形态 | 结果 |
 * |---|---|---|
 * | 1 | 能转成整数且在 1–7 | 该整数 |
 * | 2 | 含中文数字或阿拉伯数字（按 `一`…`日`、`天`、`1`…`7` **逐字符查**，命中即返回） | 对应数字 |
 * | 3 | 英文全称或缩写（转小写后精确匹配） | 1–7 |
 * | 4 | 其余（含空） | 识别失败 |
 *
 * **第 2 步是「逐字符查表、命中即返回」**，因此含数字的任意文本都会命中：
 * `第3周周一` 会先命中 `3`（返回**星期三**）——52 §8 已声明这是确定行为。
 */
object WeekdayParser {

    fun parse(raw: String): Int? {
        val text = raw.trim()
        if (text.isEmpty()) return null

        // ① 能转成整数且在 1..7
        text.toIntOrNull()?.let { if (it in 1..7) return it }

        // ② 逐字符查表，命中即返回
        for (ch in text) {
            when (ch) {
                '一', '1' -> return 1
                '二', '2' -> return 2
                '三', '3' -> return 3
                '四', '4' -> return 4
                '五', '5' -> return 5
                '六', '6' -> return 6
                // `日` 与 `天` 都是 7（52 §4.8）
                '日', '天', '7' -> return 7
            }
        }

        // ③ 英文全称或缩写（转小写后精确匹配）
        return when (text.lowercase()) {
            "mon", "monday" -> 1
            "tue", "tuesday" -> 2
            "wed", "wednesday" -> 3
            "thu", "thursday" -> 4
            "fri", "friday" -> 5
            "sat", "saturday" -> 6
            "sun", "sunday" -> 7
            else -> null
        }
    }
}

/**
 * 周次语法（52 §4.9）。
 *
 * | 输入 | 结果 |
 * |---|---|
 * | 空 | 失败 |
 * | `全周` / `全部` | 30 位满掩码（入库前裁到学期周数） |
 * | `单周` | 1、3、5…29 |
 * | `双周` | 2、4、6…30 |
 * | 逗号分隔多段（**半角或全角逗号都接受**） | 逐段并集 |
 * | 单段 `起-止`（也接受 `~` 与 `—`） | 闭区间并集；要求 `起 ≥ 1`、`止 ≤ 30`、`起 ≤ 止` |
 * | 单段单个整数 | 1–30 |
 * | 末尾带 `单周`/`双周` 后缀 | 先解析主体，再与奇/偶掩码按位与 |
 * | 后缀单独成串 | 等价于纯 `单周`/`双周` |
 * | 解析后为空 | 失败 |
 */
object WeekParser {

    /** 最大周数（52 §4.1）。 */
    const val MAX_WEEK: Int = 30

    /** 解析成周集合（升序去重）；失败返回 null。 */
    fun parse(raw: String): List<Int>? {
        val text = raw.trim()
        if (text.isEmpty()) return null

        // 纯「全周」/「全部」
        if (text == "全周" || text == "全部") return (1..MAX_WEEK).toList()

        // 后缀处理：`1-16单周` / `1-16双周` / 单独 `单周`/`双周`
        var body = text
        var parityFilter: Int? = null // 1 = 单周（奇数），0 = 双周（偶数）
        for ((suffix, parity) in listOf("单周" to 1, "双周" to 0)) {
            if (body.endsWith(suffix)) {
                body = body.removeSuffix(suffix).trim()
                parityFilter = parity
                break
            }
        }

        val weeks: Set<Int> = if (body.isEmpty()) {
            // 后缀单独成串
            when (parityFilter) {
                1 -> (1..MAX_WEEK).filter { it % 2 == 1 }.toSet()
                0 -> (1..MAX_WEEK).filter { it % 2 == 0 }.toSet()
                else -> return null
            }
        } else {
            // 逗号分段：半角与全角都接受
            val segments = body.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
            if (segments.isEmpty()) return null
            val acc = LinkedHashSet<Int>()
            for (segment in segments) {
                val part = parseSegment(segment) ?: return null
                acc.addAll(part)
            }
            acc
        }

        val filtered = when (parityFilter) {
            1 -> weeks.filter { it % 2 == 1 }
            0 -> weeks.filter { it % 2 == 0 }
            else -> weeks.toList()
        }

        val result = filtered.distinct().sorted()
        return if (result.isEmpty()) null else result
    }

    /** 单段：区间（`-` / `~` / `—`）或单个整数；越界返回 null。 */
    private fun parseSegment(segment: String): List<Int>? {
        val normalized = segment
            .replace('~', '-')
            .replace('—', '-')
            .replace('－', '-')
        val parts = normalized.split('-').map { it.trim() }.filter { it.isNotEmpty() }
        return when (parts.size) {
            1 -> {
                val single = parts[0].toIntOrNull() ?: return null
                if (single < 1 || single > MAX_WEEK) return null
                listOf(single)
            }
            2 -> {
                val from = parts[0].toIntOrNull() ?: return null
                val to = parts[1].toIntOrNull() ?: return null
                // 要求 起 ≥ 1、止 ≤ 30、起 ≤ 止，否则整串失败
                if (from < 1 || to > MAX_WEEK || from > to) return null
                (from..to).toList()
            }
            // 三个以上数字段（如 `1-2-3`）不是合法语法
            else -> null
        }
    }
}
