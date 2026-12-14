package com.workspace.timetable.ui.screens.plan

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 计划簇（20 / 21 / 23）共用的纯格式化层。
 *
 * 只放「字符串怎么拼」与「日期时间怎么解析」，不碰 Compose、不碰数据库。
 * 依据：文档 20 §3.5、21 §3.4.1 / §3.4.3、23 §3.5。
 *
 * 三条贯穿全簇的口径（20 §3.5、21 §3.4.1、23 §9-20）：
 *  1. 星期必须先按 1..7 过滤、再按数字升序，最后映射中文。对中文串排序会得到「一三五二四」。
 *  2. 月重复的副行必须写出「几号」，号数缺失回落 1；年重复必须同时写出「几月」与「几号」。
 *  3. 频率为未知字符串时，列表副行原样输出存储值（防御分支），编辑页回落「每天」。
 */
internal object PlanFmt {

    /** 频率存值。与 `plan_rule.freq` 列的五个常量逐字一致（21 §3.4.1）。 */
    const val FREQ_NONE = "NONE"
    const val FREQ_DAILY = "DAILY"
    const val FREQ_WEEKLY = "WEEKLY"
    const val FREQ_MONTHLY = "MONTHLY"
    const val FREQ_YEARLY = "YEARLY"

    /** 缺日处理存值（21 §3.4.1）。 */
    const val POLICY_LAST_DAY = "LAST_DAY"
    const val POLICY_SKIP = "SKIP"

    /** 开始后三档存值（21 §3.6.2）。 */
    const val AFTER_SILENT = "SILENT"
    const val AFTER_VIBRATE_ONLY = "VIBRATE_ONLY"
    const val AFTER_CONTINUE = "CONTINUE"

    /** 交付物类型存值。 */
    const val DELIVERABLE_START = "START"
    const val DELIVERABLE_END = "END"

    /** 计划编辑页五档频率的界面文案，顺序固定（21 §3.4 控件 17）。 */
    val FREQ_LABELS: List<Pair<String, String>> = listOf(
        FREQ_NONE to "不重复",
        FREQ_DAILY to "每天",
        FREQ_WEEKLY to "每周",
        FREQ_MONTHLY to "每月",
        FREQ_YEARLY to "每年",
    )

    /** 供分段控件用的纯文案序列。 */
    val FREQ_TEXTS: List<String> = FREQ_LABELS.map { it.second }

    /** 界面文案 → 存值；未知取「每天」以外的兜底由调用方决定，这里返回 null。 */
    fun freqOfLabel(label: String): String? = FREQ_LABELS.firstOrNull { it.second == label }?.first

    /** 存值 → 界面文案；未知返回 null。 */
    fun labelOfFreq(wire: String): String? = FREQ_LABELS.firstOrNull { it.first == wire }?.second

    /** 七个星期的中文单字，下标 0 对应 ISO 1（周一）。 */
    val WEEKDAY_CHARS: List<String> = listOf("一", "二", "三", "四", "五", "六", "日")

    /**
     * 星期集合归一：只保留 1..7，升序去重（20 §3.5 的「合法性过滤在排序之前」）。
     */
    fun normalizeWeekDays(raw: Iterable<Int>): List<Int> =
        raw.filter { it in 1..7 }.distinct().sorted()

    /** 存串 `"1,3,5"` → 整数集合。非法片段直接丢弃，不抛异常（21 §5.2 回填规则）。 */
    fun parseByDay(raw: String?): List<Int> {
        if (raw.isNullOrBlank()) return emptyList()
        return normalizeWeekDays(
            raw.split(',').mapNotNull { it.trim().toIntOrNull() },
        )
    }

    /** 整数集合 → 存串 `"1,3,5"`（升序逗号串，21 §6.3）。 */
    fun formatByDay(days: Iterable<Int>): String = normalizeWeekDays(days).joinToString(",")

    /**
     * 中文星期串，形如「周一、周三」。
     *
     * 20 §3.5 的示例是「每周一、周三」＝「每」+「周一、周三」，所以每个元素都带「周」。
     * 传入空集合时返回空串，由调用方决定是否只写「每周」。
     */
    fun weekdayJoin(days: Iterable<Int>): String =
        normalizeWeekDays(days).joinToString("、") { "周" + WEEKDAY_CHARS[it - 1] }

    // ---------------------------------------------------------------- 时间

    /** 分钟数 → 「HH:mm」，两位补零（全应用固定 24 小时制，22 §3.6）。 */
    fun hhmm(minuteOfDay: Int): String {
        val safe = ((minuteOfDay % 1440) + 1440) % 1440
        return "%02d:%02d".format(safe / 60, safe % 60)
    }

    /**
     * 「HH:mm」→ 分钟数。解析失败返回 null，由调用方回落。
     *
     * 20 §7：「计划时间无法解析 → 副行原样输出存储值，不隐藏该行」，故此处不得抛异常。
     */
    fun parseHhmm(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.trim().split(':')
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    // ---------------------------------------------------------------- 日期

    private val ISO: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** ISO 日期串 → LocalDate；解析失败返回 null（02 §7.2：不抛异常）。 */
    fun parseDate(raw: String?): LocalDate? {
        if (raw.isNullOrBlank()) return null
        return try {
            LocalDate.parse(raw.trim(), ISO)
        } catch (_: Exception) {
            null
        }
    }

    /** LocalDate → ISO 日期串。 */
    fun formatDate(date: LocalDate): String = date.format(ISO)

    /** 日期胶囊文案「11/11 周三」（21 §3.3 控件 10；开始与结束必须同一个函数）。 */
    fun monthDayWeek(date: LocalDate): String =
        "${date.monthValue}/${date.dayOfMonth} 周" + WEEKDAY_CHARS[date.dayOfWeek.value - 1]

    /** 头部卡的截止日短文案「12/20」（23 §3.2）。 */
    fun monthDay(date: LocalDate): String = "${date.monthValue}/${date.dayOfMonth}"

    /**
     * 逾期天数 = 今天 − 截止日（按天）。
     *
     * 20 §7：「工程截止日无法解析 → 视为无截止日，不进逾期态，不抛异常」。
     */
    fun overdueDays(deadline: LocalDate?, today: LocalDate): Int? {
        if (deadline == null) return null
        val diff = java.time.temporal.ChronoUnit.DAYS.between(deadline, today)
        return if (diff > 0) diff.toInt() else null
    }

    // ---------------------------------------------------------------- 副行

    /**
     * 列表副行的频率段（20 §3.5 逐条落地）。
     *
     * 注意 20 §9-10：副行**不体现间隔**。间隔为 3 天的日重复在本页仍写「每天」；
     * 编辑页预览条写「每隔 3 天」，两处已知不一致，改时必须同步。
     */
    fun listFreqSummary(
        freq: String?,
        byDay: String?,
        monthDay: Int?,
        yearMonth: Int?,
    ): String = when (freq) {
        FREQ_NONE -> "不重复"
        FREQ_DAILY -> "每天"
        FREQ_WEEKLY -> {
            val days = parseByDay(byDay)
            // 「每周一、周三」＝「每」+「周一、周三」
            if (days.isEmpty()) "每周" else "每" + weekdayJoin(days)
        }
        FREQ_MONTHLY -> "每月 ${(monthDay ?: 1).coerceIn(1, 31)} 日"
        FREQ_YEARLY -> "每年 ${(yearMonth ?: 1).coerceIn(1, 12)} 月 ${(monthDay ?: 1).coerceIn(1, 31)} 日"
        else -> freq ?: ""
    }

    /**
     * 工程详情页计划行的频率段（23 §3.5，与 20 有两处刻意的差异）。
     *
     * 差异 1：年重复**只写到月份**（23 §9-8 的已知缺陷，两页说两套话，修时必须同步）。
     * 差异 2：其余频率按间隔写「每隔 N 天」，而不是一律「每天」。
     */
    fun projectFreqSummary(
        freq: String?,
        interval: Int,
        byDay: String?,
        monthDay: Int?,
        yearMonth: Int?,
    ): String = when (freq) {
        FREQ_WEEKLY -> {
            val days = parseByDay(byDay)
            if (days.isEmpty()) "每周" else "每" + weekdayJoin(days)
        }
        FREQ_MONTHLY -> "每月 ${(monthDay ?: 1).coerceIn(1, 31)} 日"
        FREQ_YEARLY -> "每年 ${(yearMonth ?: 1).coerceIn(1, 12)} 月"
        else -> if (interval > 1) "每隔 $interval 天" else "每天"
    }

    /**
     * 编辑页预览条（21 §3.4.3）。
     *
     * 「不重复」时本方法不参与（预览条整段不渲染），但为防御仍给出「仅一次」分支。
     * @param startDateText 已格式化的开始日期（预览条第一段用）
     */
    fun editPreview(
        freq: String,
        interval: Int,
        weekDays: List<Int>,
        monthDay: Int,
        yearMonth: Int,
        missingDayPolicy: String,
        startHhmm: String,
        endHhmm: String,
        startDateText: String,
    ): String {
        val endSuffix = if (endHhmm.isNotBlank() && endHhmm != startHhmm) "–$endHhmm" else ""
        return when (freq) {
            FREQ_NONE -> "$startDateText $startHhmm$endSuffix 仅一次"
            FREQ_DAILY -> {
                val head = if (interval > 1) "每隔 $interval 天" else "每天"
                "$head $startHhmm$endSuffix 重复"
            }
            FREQ_WEEKLY -> {
                val days = normalizeWeekDays(weekDays)
                val allSeven = days.size == 7
                val head = if (allSeven) "每天" else "每" + weekdayJoin(days)
                "$head $startHhmm$endSuffix 重复"
            }
            FREQ_MONTHLY -> {
                val day = monthDay.coerceIn(1, 31)
                val head =
                    if (interval > 1) "每隔 $interval 月 $day 日" else "每月 $day 日"
                val skipNote =
                    if (missingDayPolicy == POLICY_SKIP && day > 28) "（无此日的月份跳过）" else ""
                "$head$skipNote $startHhmm$endSuffix 重复"
            }
            FREQ_YEARLY ->
                "每年 ${yearMonth.coerceIn(1, 12)} 月 ${monthDay.coerceIn(1, 31)} 日 $startHhmm$endSuffix 重复"
            else -> "$startHhmm$endSuffix"
        }
    }

    /** 每周在列表里的「一天都没选」防御文案（21 §3.4 控件 19）。 */
    const val WEEK_EMPTY_HINT = "请至少选择一天"

    // ---------------------------------------------------------------- 计数

    /** 顶栏计数文案（20 §3.2）：加载中「共 —」、≥1000「共 999+」、其余「共 N 条」。 */
    fun planCountText(count: Int?, loading: Boolean): String = when {
        loading || count == null -> "共 —"
        count >= 1000 -> "共 999+"
        else -> "共 $count 条"
    }

    /** 交付物计数段（20 §3.4）：>99 写「99+ 项交付物」。 */
    fun deliverableCountText(count: Int): String =
        if (count > 99) "99+ 项交付物" else "$count 项交付物"

    /** 工程进度读数（20 §4.3 / 23 §3.3）。分母 ≤ 0 时显示「—」。 */
    fun progressRatioText(done: Int, total: Int): String =
        if (total <= 0) "—" else "$done/$total 完成"

    /** 工程详情页读数行（23 §3.3）：自动「分子/分母 · N%」，分母 0 时「0/0 · —」。 */
    fun projectReadout(done: Int, total: Int): String =
        if (total <= 0) "0/0 · —" else {
            val percent = (done.toFloat() / total.toFloat() * 100f).toInt().coerceIn(0, 100)
            "$done/$total · $percent%"
        }

    /** 手动进度读数（23 §3.3：不写分子分母）。 */
    fun manualReadout(percent: Int): String = "${percent.coerceIn(0, 100)}%"
}
