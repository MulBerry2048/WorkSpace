package com.workspace.timetable.system.exporter

/**
 * 五张 CSV 的逐列定义（`文档/52_导入导出格式.md` §4.2–§4.6）。
 *
 * ============================================================================
 * 五张表与列数（列序固定，不得调整）
 * ============================================================================
 * | 条目名 | 列数 | 表头 |
 * |---|---|---|
 * | `课程.csv` | 10 | 课程名,星期,开始节次,结束节次,周次,地点,教师,课表名,单双周,颜色 |
 * | `计划日程.csv` | 11 | 标题,频率,间隔,星期,月日,开始日期,结束日期,开始时间,时长分钟,颜色,交付物 |
 * | `待办.csv` | 10 | 标题,备注,所属日期,开始时间,结束时间,已完成,完成时间,所属工程,提醒方式,提前分钟 |
 * | `长期工程.csv` | 6 | 工程名,截止日期,手动进度,按交付物自动计算,交付物,颜色 |
 * | `交付物.csv` | 6 | 所属类型,所属名称,名称,类型,已完成,完成时间 |
 *
 * ============================================================================
 * 三处「确定行为」必须如实实现（52 §8 已声明，不得「修正」成看起来更合理的样子）
 * ============================================================================
 * 1. 导出的 5 个 CSV 直接拿去导入 → **只有 `课程.csv` 能被导入**（列序恰好吻合前 7 列，
 *    第 8–10 列不被读取）。计划、待办、工程、交付物四张表**没有任何导入通道**。
 * 2. `课程.csv` 导回后的颜色**全部改变**（导入时按顺序轮转分配，第 10 列不被读取）。
 * 3. `课程.csv` 导回后的提醒**全部丢失**（导入时提醒方式写「不提醒」）。
 */
object CsvTables {

    /** 导出容器固定 5 个条目（52 §4.1）。 */
    const val ENTRY_COURSE = "课程.csv"
    const val ENTRY_PLAN = "计划日程.csv"
    const val ENTRY_TODO = "待办.csv"
    const val ENTRY_PROJECT = "长期工程.csv"
    const val ENTRY_DELIVERABLE = "交付物.csv"

    /** 五个条目名，顺序固定（52 §4.1 导出条目名逐字）。 */
    val ENTRY_NAMES: List<String> = listOf(
        ENTRY_COURSE, ENTRY_PLAN, ENTRY_TODO, ENTRY_PROJECT, ENTRY_DELIVERABLE,
    )

    // ─────────────────────────────────────────────────────── 课程.csv（10 列）

    /** 课程表的表头（52 §4.2 列名原文，顺序固定）。 */
    val COURSE_HEADER: List<String> = listOf(
        "课程名", "星期", "开始节次", "结束节次", "周次", "地点", "教师", "课表名", "单双周", "颜色",
    )

    /**
     * 课程行（10 列）。
     *
     * 只用 `String`：五张表的单元格在 CSV 里一律是文本，
     * 提前转成强类型反而会在「空值表示空字符串」与「0 会照写」这两条上失真。
     */
    data class CourseRow(
        val name: String,
        val weekdayCn: String,
        val startPeriod: String,
        val endPeriod: String,
        val weeks: String,
        val location: String,
        val teacher: String,
        val scheduleName: String,
        val parity: String,
        val color: String,
    ) {
        fun toFields(): List<String> = listOf(
            name, weekdayCn, startPeriod, endPeriod, weeks,
            location, teacher, scheduleName, parity, color,
        )
    }

    // ─────────────────────────────────────────────────── 计划日程.csv（11 列）

    /** 计划日程的表头（52 §4.3 列名原文）。 */
    val PLAN_HEADER: List<String> = listOf(
        "标题", "频率", "间隔", "星期", "月日", "开始日期", "结束日期", "开始时间",
        "时长分钟", "颜色", "交付物",
    )

    data class PlanRow(
        val title: String,
        val freqCn: String,
        val interval: String,
        val weekdays: String,
        val monthDay: String,
        val startDate: String,
        val endDate: String,
        val startTime: String,
        val durationMin: String,
        val color: String,
        val deliverables: String,
    ) {
        fun toFields(): List<String> = listOf(
            title, freqCn, interval, weekdays, monthDay, startDate, endDate,
            startTime, durationMin, color, deliverables,
        )
    }

    // ─────────────────────────────────────────────────────── 待办.csv（10 列）

    /** 待办的表头（52 §4.4 列名原文）。 */
    val TODO_HEADER: List<String> = listOf(
        "标题", "备注", "所属日期", "开始时间", "结束时间", "已完成", "完成时间", "所属工程",
        "提醒方式", "提前分钟",
    )

    data class TodoRow(
        val title: String,
        val note: String,
        val ownerDate: String,
        val startAt: String,
        val endAt: String,
        val done: String,
        val doneAt: String,
        val projectName: String,
        val remindModeCn: String,
        val remindAheadMin: String,
    ) {
        fun toFields(): List<String> = listOf(
            title, note, ownerDate, startAt, endAt, done, doneAt, projectName,
            remindModeCn, remindAheadMin,
        )
    }

    // ─────────────────────────────────────────────────── 长期工程.csv（6 列）

    /** 长期工程的表头（52 §4.5 列名原文）。 */
    val PROJECT_HEADER: List<String> = listOf(
        "工程名", "截止日期", "手动进度", "按交付物自动计算", "交付物", "颜色",
    )

    data class ProjectRow(
        val name: String,
        val deadline: String,
        /** **未设手动进度时写 `0`**（不是空）——52 §4.5 第 3 列的空值语义。 */
        val manualProgress: String,
        val autoFromItems: String,
        val deliverables: String,
        val color: String,
    ) {
        fun toFields(): List<String> =
            listOf(name, deadline, manualProgress, autoFromItems, deliverables, color)
    }

    // ───────────────────────────────────────────────────── 交付物.csv（6 列）

    /** 交付物的表头（52 §4.6 列名原文）。 */
    val DELIVERABLE_HEADER: List<String> = listOf(
        "所属类型", "所属名称", "名称", "类型", "已完成", "完成时间",
    )

    data class DeliverableRow(
        /** `计划` / `工程`（归属待办的一律写成 `工程`，52 §4.6 末注）。 */
        val ownerTypeCn: String,
        val ownerName: String,
        val title: String,
        /** `结束`（kind=END）/ `开始`（其余一律当开始）。 */
        val kindCn: String,
        val done: String,
        val doneAt: String,
    ) {
        fun toFields(): List<String> =
            listOf(ownerTypeCn, ownerName, title, kindCn, done, doneAt)
    }

    // ──────────────────────────────────────────────────── 中文映射（导出侧）

    /**
     * 星期数字 → 中文单字（52 §4.2 第 2 列）：`1..7` → `一..日`。
     *
     * 越界值回落 `一`（52 §4.2「越界值回落 一」）。
     */
    fun weekdayCn(dayOfWeek: Int): String = WEEKDAY_CHARS.getOrElse(dayOfWeek - 1) { "一" }

    /** 七个中文单字，下标 0 = 周一。 */
    val WEEKDAY_CHARS: List<String> = listOf("一", "二", "三", "四", "五", "六", "日")

    /**
     * 频率码 → 中文（52 §4.3 第 2 列）。
     *
     * **未知码一律写「每天」**（52 §4.3 明确）。
     */
    fun freqCn(freq: String?): String = when (freq) {
        "WEEKLY" -> "每周"
        "MONTHLY" -> "每月"
        "YEARLY" -> "每年"
        else -> "每天"
    }

    /**
     * 提醒方式码 → 中文（52 §4.4 第 9 列）。
     *
     * `准时` / `提前` / `不提醒`，其中 **`CUSTOM` 也映射为「提前」**（52 §4.4 明确）。
     */
    fun remindModeCn(mode: String?): String = when (mode) {
        "AT_START" -> "准时"
        "AHEAD", "CUSTOM" -> "提前"
        else -> "不提醒"
    }

    /** 交付物归属类型 → 中文（52 §4.6 第 1 列）：`计划` / 其余一律 `工程`。 */
    fun deliverableOwnerCn(ownerType: String?): String =
        if (ownerType == "plan") "计划" else "工程"

    /** 交付物种类 → 中文（52 §4.6 第 4 列）：`结束`（END）/ 其余一律 `开始`。 */
    fun deliverableKindCn(kind: String?): String =
        if (kind == "END") "结束" else "开始"

    /**
     * 周次位掩码 → 区间压缩串（52 §4.2 第 5 列）。
     *
     * 规则：命中的周次升序排列，相邻（差 1）的连续周合并成 `起-止`，
     * 单独一周写成单个数，多段之间用逗号连接。
     *
     * 例：命中 1、2、3、5、6 → `1-3,5-6`；命中 1、3、5 → `1,3,5`；位掩码为 0 → 空串。
     */
    fun compressWeeks(weekBits: Int): String {
        if (weekBits == 0) return ""
        val weeks = (1..30).filter { (weekBits shr (it - 1)) and 1 == 1 }
        if (weeks.isEmpty()) return ""
        val sb = StringBuilder()
        var runStart = weeks[0]
        var runEnd = weeks[0]
        fun flush() {
            if (sb.isNotEmpty()) sb.append(',')
            if (runStart == runEnd) sb.append(runStart) else sb.append("$runStart-$runEnd")
        }
        for (i in 1 until weeks.size) {
            if (weeks[i] == runEnd + 1) {
                runEnd = weeks[i]
            } else {
                flush()
                runStart = weeks[i]
                runEnd = weeks[i]
            }
        }
        flush()
        return sb.toString()
    }

    /**
     * 由位掩码推导单双周说明列（52 §4.2 第 9 列，逐条对上四条判据）。
     *
     * | 位掩码命中的周 | 第 9 列 |
     * |---|---|
     * | 位掩码为 0（一周都不上） | `全周` |
     * | 命中的周全是奇数且命中数大于 1 | `单周` |
     * | 命中的周全是偶数且命中数大于 1 | `双周` |
     * | 其余情况（含只命中一周、奇偶混合） | `全周` |
     */
    fun parityOf(weekBits: Int): String {
        if (weekBits == 0) return "全周"
        val weeks = (1..30).filter { (weekBits shr (it - 1)) and 1 == 1 }
        if (weeks.size <= 1) return "全周"
        val allOdd = weeks.all { it % 2 == 1 }
        val allEven = weeks.all { it % 2 == 0 }
        return when {
            allOdd -> "单周"
            allEven -> "双周"
            else -> "全周"
        }
    }

    /** 多值连接（52 §4.3 第 11 列 / §4.5 第 5 列）：半角分号。 */
    fun joinMulti(values: List<String>): String = values.joinToString(CsvCodec.MULTI_SEPARATOR)
}
