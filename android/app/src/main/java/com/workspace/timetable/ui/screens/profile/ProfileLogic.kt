package com.workspace.timetable.ui.screens.profile

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * 用户页（ProfileRoute）的**纯逻辑层**：统计口径、周期起止、派生文案、上限常量。
 *
 * 分成独立的纯 Kotlin 文件（不 import 任何 Compose / Android 类型）的理由：
 * 本页最容易出错的地方不是画得对不对，而是**六项数字的口径**——文档 40 §4.3/§9 列了
 * 一长串「必须」，每一条都能用一次纯函数断言盯住。把口径留在 Composable 里就只能靠人眼核。
 *
 * 文档依据：`40_用户页.md` §4.2 派生值、§4.3 六项口径、§4.4 周期四档起止、§9 已知约束。
 */

// ═══════════════════════════════════════════════════════════════════════════
// 一、周期四档（40 §3.2 / §4.4）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 统计周期四档。顺序固定，与分段控件 1→4 段一一对应（40 §3.2）。
 *
 * 不持久化：进程被杀或页面重建后回到 [WEEK]（40 §7「进程被杀」行）。
 */
enum class StatPeriod(val label: String) {
    WEEK("本周"),
    MONTH("本月"),
    YEAR("本年"),
    SINCE_START("自开始使用"),
}

/**
 * 一个闭开的日期区间 `[start, endExclusive)`。
 *
 * 全项目口径统一「左闭右开」：周期首日 00:00 起、周期末日次日 00:00 止（40 §4.3 第 1 项）。
 * 用 [endExclusive] 而不是「末日」，是为了避免各处再写一次 `+1 day` 而漏掉月末/年末进位。
 */
data class DateRange(val start: LocalDate, val endExclusive: LocalDate) {
    init {
        require(!endExclusive.isBefore(start)) { "endExclusive 不得早于 start" }
    }

    /** 某日是否落在本区间内（左闭右开）。 */
    fun contains(date: LocalDate): Boolean = !date.isBefore(start) && date.isBefore(endExclusive)

    /** 区间天数；同日区间为 0。 */
    val dayCount: Int get() = ChronoUnit.DAYS.between(start, endExclusive).toInt()
}

/**
 * 按周期档位算出起止（40 §4.4）。
 *
 * @param period 周期档位。
 * @param today 「今天」，由调用方注入而不是函数内部取 `LocalDate.now()`——
 *   这样口径可以被断言钉住，也让「跨零点停留的页面」行为可预期。
 * @param weekStartDay 每周起始日：1 = 周一 … 7 = 周日；越界按 1 处理（40 §6.2）。
 * @param sinceStartDate 「自开始使用」的起点，取待办/课程/交付物三表最早创建时刻所在日期；
 *   三者都没有时传 null，回落成 [today]（40 §4.4 末行）。
 *
 * 终点一律是「今天 + 1 天」，即含今天整天。**不含未来日期**——40 §9 第 4 条要求
 * 第 2、4 项的循环终点取「周期末日」与「今天」中较早者，这里直接在区间层面就截止到今天，
 * 后续逐日判定不必再各自夹一次。
 */
fun periodRange(
    period: StatPeriod,
    today: LocalDate,
    weekStartDay: Int,
    sinceStartDate: LocalDate? = null,
): DateRange {
    val end = today.plusDays(1)
    val start = when (period) {
        StatPeriod.WEEK -> {
            // 「每周起始日」设置里 1 = 周一、7 = 周日；java 的 DayOfWeek 是 1 = 周一 … 7 = 周日，
            // 两者数值恰好同向，但语义来源不同，故显式归一后相减，不直接混用。
            val normalized = if (weekStartDay in 1..7) weekStartDay else 1
            val todayDow = today.dayOfWeek.value
            val back = ((todayDow - normalized) + 7) % 7
            today.minusDays(back.toLong())
        }
        StatPeriod.MONTH -> today.withDayOfMonth(1)
        StatPeriod.YEAR -> today.withDayOfYear(1)
        StatPeriod.SINCE_START -> sinceStartDate ?: today
    }
    // 「自开始使用」的起点晚于今天时（数据时钟异常）夹回今天，保证区间非空且不倒挂。
    val safeStart = if (start.isAfter(today)) today else start
    return DateRange(safeStart, end)
}

// ═══════════════════════════════════════════════════════════════════════════
// 二、六项数字（40 §4.3）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 六项统计数字。**顺序固定不可变**（40 §3.2 末段），字段名即语义，不得复用。
 *
 * 「已完成课时」（节）与「完成课时时长」（小时）是两个独立指标，
 * 字段、文案、格式化都不得复用（40 §9 第 6 条）。
 */
data class StatValues(
    /** 1. 已完成待办：周期内**完成时刻**命中的未软删待办条数。受周期限制。 */
    val doneTodoCount: Int = 0,
    /** 2. 已完成课时：周期内已上过的课次节数。受周期限制。 */
    val donePeriodCount: Int = 0,
    /** 3. 未完成待办：全量未软删未完成条数（含逾期）。**不受周期限制**。 */
    val openTodoCount: Int = 0,
    /** 4. 完成课时时长：内部按「0.1 小时」为单位的整数。受周期限制。 */
    val donePeriodTenths: Int = 0,
    /** 5. 已完成交付物：周期内**完成时刻**命中的已完成交付物条数。受周期限制。 */
    val doneDeliverableCount: Int = 0,
    /** 6. 课程数量：当前课表内未软删课程门数。**不受周期限制**。 */
    val courseCount: Int = 0,
) {
    companion object {
        /** 全 0 初值（40 §4.1 `stats` 字段初值）。 */
        val EMPTY: StatValues = StatValues()
    }
}

/**
 * 完成率派生结果。三态而不是一个 `Float?`，因为三种态在界面上的呈现**完全不同**
 * （40 §4.2 / §9 第 7 条）：
 *  - [NoData]：分母 ≤ 0 → 中心显示「—」，环形图不画弧。
 *  - [UnderOnePercent]：完成 1 条以上但占比不足 1% → 显示「<1%」，不显示 `0%`。
 *  - [Percent]：四舍五入到整数。
 */
sealed interface CompletionRate {
    data object NoData : CompletionRate
    data object UnderOnePercent : CompletionRate
    data class Percent(val value: Int) : CompletionRate
}

/**
 * 由已完成/未完成待办算完成率（40 §4.2 第 1 行 + §9 第 7 条）。
 *
 * 规则：分母 = 已完成 + 未完成；分母 ≤ 0 → [CompletionRate.NoData]；
 * 占比 < 1% 但分子 > 0 → [CompletionRate.UnderOnePercent]；其余四舍五入到整数。
 */
fun completionRate(done: Int, open: Int): CompletionRate {
    val total = done + open
    if (done <= 0 || total <= 0) return CompletionRate.NoData
    // 用整数比较避免浮点边界：done/total * 100 < 1 等价于 done * 100 < total。
    if (done * 100 < total) return CompletionRate.UnderOnePercent
    val percent = Math.round(done.toDouble() * 100.0 / total.toDouble()).toInt()
    return CompletionRate.Percent(percent)
}

/** 完成率对应的环心主文案（40 §3.2「环形图中心主文案」）。 */
fun completionRateText(rate: CompletionRate): String = when (rate) {
    CompletionRate.NoData -> "—"
    CompletionRate.UnderOnePercent -> "<1%"
    is CompletionRate.Percent -> "${rate.value}%"
}

/**
 * 环心副文案「该周期没有待办」的出现条件：已完成与未完成待办合计为 0（40 §3.2）。
 * 返回 null 表示不显示。
 */
fun completionSubText(done: Int, open: Int): String? =
    if (done + open <= 0) "该周期没有待办" else null

/** 完成时长文案：内部「0.1 小时」整数 ÷ 10，保留 1 位小数（40 §4.2 第 3 行）。例：15 → `1.5`。 */
fun durationText(tenths: Int): String = String.format(java.util.Locale.US, "%.1f", tenths / 10.0)

// ═══════════════════════════════════════════════════════════════════════════
// 三、已上过课次（40 §4.3 第 2 项 / §9 第 4 条）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 参与「已完成课时」判定的一门课程的最小投影。
 *
 * 只带判定需要的字段，不引用 data 层的实体——本页不直接依赖数据库类型，
 * 由 ViewModel 把实体投影成它。
 *
 * @param weekDay 星期 1~7。
 * @param periodStart 首节序号（1 起）。
 * @param periodEnd 末节序号（含）；小于 [periodStart] 时按 1 节算。
 * @param weekMask 周次位掩码：第 n 周对应 bit (n-1)。null = 不限周次。
 * @param termStart 学期开学日（所在自然周的首日所在日期）。
 * @param termWeeks 学期总周数。
 * @param minutesPerPeriod 单节分钟；取不到时调用方传 45（40 §4.3 第 4 项）。
 */
/**
 * 学期参数是否可用于周次判定。
 *
 * 原项目 `ProfileViewModel.isCourseHeldOn` 的第一行是
 * `val (start, semesterWeeks) = timetables.scheduleWeekContext(c.scheduleId) ?: return false`
 * ——**拿不到开学日就判这门课「未上过」**，而不是回退到「课表创建日」。
 *
 * 这个区别不是风格问题，是 B3 的直接成因：
 * 设备上 `timetable.1.startDate` 不存在，`createdAt` 恰好是今天，
 * 于是「开学日 = 今天」→ 第 1 周 → `weekBits` 的 bit0 命中 → 三门课全算已上过，
 * 数字从 0 变成 2、时长从 0.0 变成 1.5。原项目在同一份数据上给 0。
 *
 * 所以 [CoursePeriodProjection.termStart] 允许为 null，null 表示「学期未知」，
 * 判定一律按「未上过」处理。
 */
data class CoursePeriodProjection(
    val weekDay: Int,
    val periodStart: Int,
    val periodEnd: Int,
    val weekMask: Long?,
    /** 学期开学日；**null = 学期未设置**，此时该课一节课都不算已上过（与原项目一致）。 */
    val termStart: LocalDate?,
    val termWeeks: Int,
    val minutesPerPeriod: Int = 45,
    /** 每周起始日：1 = 周一、7 = 周日（`timetable.<id>.weekStartDay`，50 §6.1）。 */
    val weekStartDay: Int = 1,
) {
    /** 该课程的单次节数跨度：末节 − 首节 + 1，至少 1（40 §4.3 第 2 项）。 */
    val span: Int get() = if (periodEnd >= periodStart) periodEnd - periodStart + 1 else 1
}

/**
 * 计算 [date] 落在学期的第几周（**1 起算**），按 [CoursePeriodProjection.weekStartDay] 归一。
 *
 * 与原项目 `WeekMath.weekIndexOf(start, date, weekStartDay)` 同口径：
 * 先把开学日与目标日都归一到各自所在自然周的首日，再算相差几周，最后 +1。
 *
 * **为什么必须 1 起算**：`weekBits` 的语义是「第 1 周对应 bit0」，
 * 也就是 `1 shl (week - 1)`。若用「距开学日的天数 / 7」直接当周号（0 起算）
 * 再去 `1L shl weekIndex`，等于把掩码整体错位一周：
 * 第 2 周会被当成第 1 周、第 1 周会被当成第 0 周。
 */
fun weekOrdinalOf(termStart: LocalDate, date: LocalDate, weekStartDay: Int): Int {
    val anchorStart = weekStartOf(termStart, weekStartDay)
    val anchorDate = weekStartOf(date, weekStartDay)
    val days = ChronoUnit.DAYS.between(anchorStart, anchorDate)
    return (days / 7).toInt() + 1
}

/** 把某日归一到它所在自然周的首日（[weekStartDay]：1 = 周一、7 = 周日）。 */
private fun weekStartOf(date: LocalDate, weekStartDay: Int): LocalDate {
    val dow = date.dayOfWeek.value // 周一=1 … 周日=7
    val offset = if (weekStartDay == 7) {
        dow % 7 // 周日=0、周一=1 … 周六=6
    } else {
        dow - 1
    }
    return date.minusDays(offset.toLong())
}

/**
 * 判定某门课在某个日期是否「已上过」，命中则返回节数跨度，否则 0。
 *
 * 三重条件同时成立才算命中（40 §4.3 第 2 项逐字，与
 * 原项目 `ProfileViewModel.isCourseHeldOn` 逐条对应）：
 *  1. 该日星期与课程星期一致；
 *  2. 该日落在该课程所在课表的学期周范围内（第 1 ~ termWeeks 周）；
 *  3. 该周的位掩码包含该周（第 n 周 → bit n-1）。
 *
 * **「学期未知」一律不算已上过**：`termStart == null` 或 `termWeeks <= 0` 时直接返回 0，
 * 与原项目 `scheduleWeekContext(...) ?: return false` 一致。
 *
 * **不含未来日期**由调用方保证（[periodRange] 的终点已经是「今天 + 1 天」）。
 */
fun courseSpanOnDate(course: CoursePeriodProjection, date: LocalDate): Int {
    if (course.weekDay !in 1..7) return 0
    if (date.dayOfWeek.value != course.weekDay) return 0
    val termStart = course.termStart ?: return 0 // 学期未设置 → 不判已上过
    if (course.termWeeks <= 0) return 0
    val daysFromTermStart = ChronoUnit.DAYS.between(termStart, date)
    if (daysFromTermStart < 0) return 0
    val week = weekOrdinalOf(termStart, date, course.weekStartDay)
    if (week < 1 || week > course.termWeeks) return 0
    val mask = course.weekMask ?: return course.span
    if (week > 63) return 0
    val bit = 1L shl (week - 1) // 第 n 周 → bit n-1
    return if (mask and bit != 0L) course.span else 0
}

/**
 * 聚合一个区间内「已完成课时」的节数与时长（40 §4.3 第 2、4 项）。
 *
 * 时长口径：总分钟 ÷ 6 换算成「0.1 小时」——1 小时 = 60 分钟 = 10 个 0.1 小时，
 * 故总分钟 / 6 即为 0.1 小时数（40 §4.3 第 4 项）。
 *
 * 返回 `节数 to 0.1小时数`。
 */
fun aggregateCoursePeriods(
    courses: List<CoursePeriodProjection>,
    range: DateRange,
): Pair<Int, Int> {
    var periods = 0
    var minutes = 0
    var date = range.start
    while (date.isBefore(range.endExclusive)) {
        for (course in courses) {
            val span = courseSpanOnDate(course, date)
            if (span > 0) {
                periods += span
                minutes += span * course.minutesPerPeriod
            }
        }
        date = date.plusDays(1)
    }
    return periods to (minutes / 6)
}

// ═══════════════════════════════════════════════════════════════════════════
// 四、存储占用估算（40 §6.3 / §9 第 16 条、41 §6.4）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 存储占用估算的三条常量。**用户页、设置首页、数据管理页三处必须同源**（40 §9 第 16 条）。
 *
 * 放在本文件而不是各页各写一份：三页各写一套，用户会以为数据被写了两份（41 §6.4 末段）。
 */
object StorageEstimate {
    /** 课程：每条估算 1200 字节。 */
    const val BYTES_PER_COURSE: Long = 1200L
    /** 计划：每条估算 400 字节。 */
    const val BYTES_PER_PLAN: Long = 400L
    /** 待办：每条估算 600 字节。 */
    const val BYTES_PER_TODO: Long = 600L

    /** 按三项条数 + 缓存目录实占算出总字节（40 §6.3 末行）。 */
    fun totalBytes(
        courseCount: Int,
        planCount: Int,
        todoCount: Int,
        cacheBytes: Long,
    ): Long {
        val base = courseCount.coerceAtLeast(0) * BYTES_PER_COURSE +
            planCount.coerceAtLeast(0) * BYTES_PER_PLAN +
            todoCount.coerceAtLeast(0) * BYTES_PER_TODO
        return base + cacheBytes.coerceAtLeast(0L)
    }

    /**
     * 四档格式化（41 §6.4 逐字）：
     * `≤0 → "0 B"`；`<1024 → "N B"`；`<1024×1024 → 保留 1 位小数 KB`；其余 `保留 1 位小数 MB`。
     *
     * 用 `Locale.US` 固定小数点，避免某些区域把小数点写成逗号导致与文档示例对不上。
     */
    fun format(bytes: Long): String = when {
        bytes <= 0L -> "0 B"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    /**
     * 存储摘要读不到时的兜底文案（40 §9 第 16 条）：显示「—」，**不得**显示空串或 `0 B`。
     * 空串在菜单行里等于摘要位不渲染，右侧会突然空出一段。
     */
    const val UNKNOWN_TEXT: String = "—"
}

// ═══════════════════════════════════════════════════════════════════════════
// 五、上限与文案常量（40 §3.1 / §3.5 / §9 第 14、15、25 条）
// ═══════════════════════════════════════════════════════════════════════════

/** 用户页的全部界面原文与上限。集中成一处，避免同一条文案在两个分支里写成两种话。 */
object ProfileText {
    /** 昵称上限 16 字，**输入时就截断**，不是提交时才报错（40 §3.5 / §9 第 14 条）。 */
    const val NAME_MAX = 16

    /**
     * 签名上限 30 字（40 §9 第 25 条：签名编辑流必须显式补齐，含 **30 字上限与计数**）。
     *
     * 原实现只有存储键 `app.profile.signature` 与默认空态文案，没有编辑入口；
     * 重建时补齐编辑流，上限与计数即取此常量。
     */
    const val SIGNATURE_MAX = 30

    /** 昵称为空时姓名位的替换文案（40 §3.1）。 */
    const val NAME_EMPTY = "点击设置昵称"

    /** 签名为空时的默认空态文案。**是界面原文，不得改写**（40 §7 / §9 第 15 条）。 */
    const val SIGNATURE_EMPTY = "这个人很懒，什么都没写"

    /** 资料读取失败的可点文案（40 §7 / §9 第 22 条：必须能重新打开昵称编辑）。 */
    const val PROFILE_ERROR = "资料读取失败，点击重试"

    /** 统计聚合失败状态文案与重试入口（40 §3.2 / §9 第 8 条）。 */
    const val STATS_ERROR = "统计不可用"
    const val STATS_RETRY = "重试"

    /** 头像相关浮层文案（40 §3.5）。 */
    const val AVATAR_SHEET_TITLE = "头像"
    const val AVATAR_CHANGE = "更换头像"
    const val AVATAR_DELETE = "删除头像"
    const val AVATAR_DELETE_CONFIRM_TITLE = "删除头像？"
    const val AVATAR_DELETE_CONFIRM_BODY = "将恢复为默认头像。"

    /** 昵称框文案（40 §3.5）。 */
    const val NAME_DIALOG_TITLE = "修改昵称"
    const val NAME_DIALOG_HINT = "输入昵称"

    /** 签名框文案（40 §9 第 25 条补齐的编辑流）。 */
    const val SIGNATURE_DIALOG_TITLE = "修改签名"
    const val SIGNATURE_DIALOG_HINT = "写点什么介绍自己"

    /** 提示条文案（40 §3.6 / §5.6）。 */
    const val TOAST_IMAGE_FAILED = "图片读取失败，已保留原头像"
    const val TOAST_VERSION_COPIED = "已复制版本号"
    const val TOAST_COPY_FAILED = "复制失败，请重试"

    /** 菜单组三行（40 §3.3）。 */
    const val MENU_DATA = "数据导入导出"
    const val MENU_SETTINGS = "设置"
    const val MENU_ABOUT = "关于"
}

/**
 * 昵称输入时就截断到上限（40 §3.5「输入时就截断」/ §9 第 14 条）。
 *
 * 按**码点**截断而不是 `String.length`（UTF-16 单元）：昵称允许 emoji，
 * 用 length 会把一个 emoji 截成半个代理对，界面显示成「�」。
 */
fun clampName(raw: String): String = raw.takeCodePoints(ProfileText.NAME_MAX)

/** 签名输入时就截断到 30 字（同上口径）。 */
fun clampSignature(raw: String): String = raw.takeCodePoints(ProfileText.SIGNATURE_MAX)

/**
 * 按码点取前 [max] 个字符；[max] ≤ 0 时返回空串。
 *
 * 用 `codePointCount` + `offsetByCodePoints` 定位切点，保证不切断代理对。
 */
internal fun String.takeCodePoints(max: Int): String {
    if (max <= 0) return ""
    if (isEmpty()) return this
    val cp = codePointCount(0, length)
    if (cp <= max) return this
    val end = offsetByCodePoints(0, max)
    return substring(0, end)
}

/**
 * 昵称提交判定（40 §5.3 第 3 步）：去首尾空格后为空 → **不写库、不关框**。
 *
 * 返回 null 表示「拒绝提交」；非 null 为应写入的最终值。
 */
fun commitName(raw: String): String? {
    val trimmed = raw.trim()
    return if (trimmed.isEmpty()) null else trimmed.takeCodePoints(ProfileText.NAME_MAX)
}

/**
 * 签名提交判定（与昵称不同：签名**允许清空**，清空即回落默认空态文案）。
 *
 * 返回应写入的值；去首尾空格后写入。
 */
fun commitSignature(raw: String): String = raw.trim().takeCodePoints(ProfileText.SIGNATURE_MAX)

/**
 * 昵称框右下角计数文案 `当前长度/上限`（40 §3.5）。
 * 长度按码点算，与截断口径一致。
 */
fun nameCounter(raw: String): String = "${raw.codePointCount(0, raw.length)}/${ProfileText.NAME_MAX}"

/** 签名框右下角计数文案，口径同上（40 §9 第 25 条要求「含 30 字上限与计数」）。 */
fun signatureCounter(raw: String): String = "${raw.codePointCount(0, raw.length)}/${ProfileText.SIGNATURE_MAX}"

/**
 * 头像占位字符：昵称首字（40 §3.1）；昵称为空或去空格后为空时返回 null，由界面画人形图标。
 *
 * 取**首个码点**，同样避免把 emoji 切成半个字符。
 */
fun avatarInitial(displayName: String): String? {
    val trimmed = displayName.trim()
    if (trimmed.isEmpty()) return null
    val end = trimmed.offsetByCodePoints(0, 1)
    return trimmed.substring(0, end)
}

// ═══════════════════════════════════════════════════════════════════════════
// 六、版本行（40 §3.4 / §5.6 / §9 第 1 条）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 用户页版本行文案：`v` + 短版本名（40 §3.4）。
 *
 * **不得**在界面代码里写字面量版本号；本函数只负责拼前缀，
 * 短版本名一律由 `core.AppInfo.VERSION_NAME` 那一处门面传入（44 §6.2）。
 */
fun profileVersionText(shortVersionName: String): String = "v$shortVersionName"

/**
 * 版本行**长按复制**的内容：与用户看到的完全一致，即含前缀 `v` 的短版（40 §5.6 末段）。
 * 带构建日期与阶段的完整串由关于页负责显示，本页不显示完整串。
 */
fun profileVersionClipboardText(shortVersionName: String): String = profileVersionText(shortVersionName)

// ═══════════════════════════════════════════════════════════════════════════
// 七、月份天数（供环形图/聚合的边界断言用）
// ═══════════════════════════════════════════════════════════════════════════

/** 某年某月的天数。纯工具，避免各处再写一遍闰年判断。 */
fun daysInMonth(year: Int, month: Int): Int = YearMonth.of(year, month).lengthOfMonth()
