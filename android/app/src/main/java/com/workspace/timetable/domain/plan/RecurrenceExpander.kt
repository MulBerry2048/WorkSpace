package com.workspace.timetable.domain.plan

import com.workspace.timetable.domain.time.TimeFormats
import java.time.LocalDate
import java.time.YearMonth

/**
 * 计划的一次发生（纯值对象）。
 *
 * @param occurrenceDate 发生日
 * @param title 标题（例外可覆盖）
 * @param startTime 开始时刻 `HH:mm`（例外可覆盖）
 * @param endTime 结束时刻 `HH:mm`（开始 + 时长）
 */
data class PlanOccurrence(
    val occurrenceDate: LocalDate,
    val title: String,
    val startTime: String,
    val endTime: String,
    val ruleId: Long = 0L,
)

/**
 * 单次例外的状态（03 §2.5 逐字）。
 *
 * 展开时的处理：
 * - [NORMAL]、[FIRED]：保留，用规则字段；
 * - [SKIPPED]、[TRUNCATED]、[RESET]：丢弃该次；
 * - [RESCHEDULED]：保留，用三个 override 字段覆盖。
 */
enum class InstanceStatus(val raw: String) {
    NORMAL("NORMAL"),
    SKIPPED("SKIPPED"),
    RESCHEDULED("RESCHEDULED"),
    TRUNCATED("TRUNCATED"),
    RESET("RESET"),
    FIRED("FIRED"),
    ;

    /** 该状态是否丢弃这次发生。 */
    val discards: Boolean get() = this == SKIPPED || this == TRUNCATED || this == RESET

    companion object {
        /** 由库内字符串还原；未知值按 [NORMAL] 处理（03 §10.6 文档级不一致以本文为准）。 */
        fun fromRaw(raw: String?): InstanceStatus =
            entries.firstOrNull { it.raw == raw } ?: NORMAL
    }
}

/**
 * 一条重复计划的规则快照（脱离 Entity，供纯逻辑使用）。
 *
 * 字段名与 03 §2.4 `plan_rule` 逐项对应；日期与时刻用库内文本形态，
 * 由本层负责解析（03 §5.1）。
 */
data class PlanRuleSpec(
    val ruleId: Long,
    val title: String,
    val freq: String,
    val interval: Int,
    val byDay: String,
    val monthDay: Int?,
    val yearMonth: Int?,
    val missingDayPolicy: String,
    val startDate: String,
    val endDate: String?,
    val startTime: String,
    val durationMin: Int,
)

/**
 * 单次例外（03 §2.5 `plan_instance` 的展开相关字段）。
 *
 * @param occurrenceDate 这次发生的日期
 * @param status 状态
 * @param overrideTitle 覆盖标题（RESCHEDULED 时用）
 * @param overrideStart 覆盖开始时刻 `HH:mm`
 */
data class PlanInstanceOverride(
    val occurrenceDate: LocalDate,
    val status: InstanceStatus,
    val overrideTitle: String? = null,
    val overrideStart: String? = null,
)

/**
 * 计划重复规则展开（**唯一实现**）。
 *
 * 依据 03 §9.1「计划的每次发生」的分支口径：
 * - 日：按间隔步进；
 * - 周：按起始日所在周的周一为第 0 周，命中星期集合且周序号能被间隔整除；
 * - 月：对齐月份并按缺日处理方式落日；
 * - 年：按年份差能被间隔整除，缺日处理方式同样生效；
 * - 再把 `plan_instance` 里对应日期的例外叠加（跳过类丢弃、改期类覆盖）。
 *
 * 依据 50 §4.5 展开上限（超过即**静默截断**、不报错不提示）：
 * 每天 400 次、每周扫描 4000 天、每月 600 月、每年 300 年。
 *
 * 21 §3.4.1：周重复与年重复的 `interval` 恒为 1（界面无间隔入口），
 * 因此本实现只对 DAILY 与 MONTHLY 使用 `interval`。
 */
object RecurrenceExpander {

    /** 计划展开次数上限（50 §4.5：400 次）。 */
    const val MAX_OCCURRENCES: Int = 400

    /** 每周扫描天数上限（50 §4.5：4000 天，约 571 周）。 */
    const val MAX_WEEKLY_SCAN_DAYS: Int = 4000

    /** 每月扫描月数上限（50 §4.5：600 月）。 */
    const val MAX_MONTHLY_SCAN_MONTHS: Int = 600

    /** 每年扫描年数上限（50 §4.5：300 年）。 */
    const val MAX_YEARLY_SCAN_YEARS: Int = 300

    private const val FREQ_NONE = "NONE"
    private const val FREQ_DAILY = "DAILY"
    private const val FREQ_WEEKLY = "WEEKLY"
    private const val FREQ_MONTHLY = "MONTHLY"
    private const val FREQ_YEARLY = "YEARLY"

    private const val POLICY_LAST_DAY = "LAST_DAY"

    /**
     * 展开 [from]（含）到 [to]（含）之间的全部发生。
     *
     * @param overrides 该规则的例外行；同日多行时以**最后一条**为准（仓库写入保证同日唯一）
     */
    fun expand(
        rule: PlanRuleSpec,
        from: LocalDate,
        to: LocalDate,
        overrides: List<PlanInstanceOverride> = emptyList(),
    ): List<PlanOccurrence> {
        val start = TimeFormats.parseDate(rule.startDate) ?: return emptyList()
        val end = rule.endDate?.let { TimeFormats.parseDate(it) }
        val startMinute = TimeFormats.parseTime(rule.startTime) ?: return emptyList()
        val duration = rule.durationMin.takeIf { it > 0 } ?: 60
        val endMinute = startMinute + duration

        // 查询窗口与规则起止取交集
        val lower = maxOf(from, start)
        val upper = if (end != null) minOf(to, end) else to
        if (lower > upper) return emptyList()

        val rawDates: List<LocalDate> = when (rule.freq) {
            FREQ_NONE -> if (start in lower..upper) listOf(start) else emptyList()
            FREQ_DAILY -> expandDaily(rule.interval, start, lower, upper)
            FREQ_WEEKLY -> expandWeekly(rule.byDay, start, lower, upper)
            FREQ_MONTHLY -> expandMonthly(rule, start, lower, upper)
            FREQ_YEARLY -> expandYearly(rule, start, lower, upper)
            else -> emptyList()
        }

        val overrideByDate = overrides.associateBy { it.occurrenceDate }

        return rawDates
            .asSequence()
            .mapNotNull { date ->
                val ov = overrideByDate[date]
                if (ov != null && ov.status.discards) return@mapNotNull null
                val title = ov?.overrideTitle?.takeIf { it.isNotBlank() } ?: rule.title
                val begin = ov?.overrideStart?.let { TimeFormats.parseTime(it) } ?: startMinute
                PlanOccurrence(
                    occurrenceDate = date,
                    title = title,
                    startTime = TimeFormats.formatTime(begin),
                    endTime = TimeFormats.formatTime(begin + duration),
                    ruleId = rule.ruleId,
                )
            }
            .take(MAX_OCCURRENCES)
            .toList()
    }

    /** 每天：按间隔步进（50 §4.5 上限 400 次由 [MAX_OCCURRENCES] 兜住）。 */
    private fun expandDaily(
        interval: Int,
        start: LocalDate,
        lower: LocalDate,
        upper: LocalDate,
    ): List<LocalDate> {
        val step = interval.coerceAtLeast(1)
        // 从 start 起按 step 推进，落到 lower 之后的第一个命中日
        var date = start
        if (date < lower) {
            val gap = java.time.temporal.ChronoUnit.DAYS.between(start, lower)
            val jumps = (gap + step - 1) / step
            date = start.plusDays(jumps * step)
        }
        val out = mutableListOf<LocalDate>()
        while (date <= upper && out.size < MAX_OCCURRENCES) {
            out += date
            date = date.plusDays(step.toLong())
        }
        return out
    }

    /**
     * 每周：按起始日所在周的周一为第 0 周，命中星期集合且周序号能被间隔整除。
     *
     * 21 §3.4.1：周重复的 interval 恒为 1，故实现上按每周展开。
     * `byDay` 为空集时展开结果为 0 条（03 §2.4）。
     */
    private fun expandWeekly(
        byDay: String,
        start: LocalDate,
        lower: LocalDate,
        upper: LocalDate,
    ): List<LocalDate> {
        val days = parseByDay(byDay)
        if (days.isEmpty()) return emptyList()
        // 起始日所在周的周一作为第 0 周锚点
        val anchor = start.minusDays((start.dayOfWeek.value - 1).toLong())
        val out = mutableListOf<LocalDate>()
        var scanned = 0
        var date = maxOf(anchor, lower)
        // 从 lower 起逐天扫描，命中「星期在集合内且不早于起始日」
        while (date <= upper && out.size < MAX_OCCURRENCES && scanned < MAX_WEEKLY_SCAN_DAYS) {
            if (!date.isBefore(start) && days.contains(date.dayOfWeek.value)) {
                out += date
            }
            date = date.plusDays(1)
            scanned++
        }
        return out
    }

    /** 解析 `byDay`：逗号分隔的 1..7，升序去重；解析失败的项被丢弃（03 §5.2）。 */
    fun parseByDay(byDay: String?): Set<Int> {
        if (byDay.isNullOrBlank()) return emptySet()
        return byDay.split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..7 }
            .toSet()
    }

    /**
     * 每月：对齐月份并按缺日处理方式落日。
     *
     * - `LAST_DAY`：该月没有该日时定到当月最后一天；
     * - `SKIP`：该月没有该日时整个周期不产生发生。
     */
    private fun expandMonthly(
        rule: PlanRuleSpec,
        start: LocalDate,
        lower: LocalDate,
        upper: LocalDate,
    ): List<LocalDate> {
        val day = rule.monthDay?.takeIf { it in 1..31 } ?: return emptyList()
        val interval = rule.interval.coerceAtLeast(1)
        val out = mutableListOf<LocalDate>()
        // 起始月为第 0 个周期
        var month = YearMonth.from(start)
        var cycle = 0
        var scanned = 0
        while (scanned < MAX_MONTHLY_SCAN_MONTHS) {
            val ym = month.plusMonths((cycle * interval).toLong())
            if (ym.atDay(1) > upper) break
            val date = resolveDayInMonth(ym, day, rule.missingDayPolicy)
            if (date != null && !date.isBefore(start) && date in lower..upper) {
                out += date
                if (out.size >= MAX_OCCURRENCES) break
            }
            cycle++
            scanned++
        }
        return out
    }

    /**
     * 每年：按年份差能被间隔整除，缺日处理方式同样生效。
     *
     * 21 §3.4.1：年重复的 interval 恒为 1。
     */
    private fun expandYearly(
        rule: PlanRuleSpec,
        start: LocalDate,
        lower: LocalDate,
        upper: LocalDate,
    ): List<LocalDate> {
        val month = rule.yearMonth?.takeIf { it in 1..12 } ?: return emptyList()
        val day = rule.monthDay?.takeIf { it in 1..31 } ?: return emptyList()
        val out = mutableListOf<LocalDate>()
        var year = start.year
        var scanned = 0
        while (scanned < MAX_YEARLY_SCAN_YEARS) {
            if (year > upper.year) break
            val ym = YearMonth.of(year, month)
            val date = resolveDayInMonth(ym, day, rule.missingDayPolicy)
            if (date != null && !date.isBefore(start) && date in lower..upper) {
                out += date
                if (out.size >= MAX_OCCURRENCES) break
            }
            year++
            scanned++
        }
        return out
    }

    /**
     * 按缺日处理方式把「某月第 N 日」落成具体日期。
     *
     * @return 该月没有这一天且策略为 SKIP 时返回 null
     */
    private fun resolveDayInMonth(ym: YearMonth, day: Int, policy: String): LocalDate? {
        if (day <= ym.lengthOfMonth()) return ym.atDay(day)
        return if (policy == POLICY_LAST_DAY) ym.atEndOfMonth() else null
    }
}
