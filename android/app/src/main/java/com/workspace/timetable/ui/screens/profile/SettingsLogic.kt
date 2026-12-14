package com.workspace.timetable.ui.screens.profile

/**
 * 设置首页（SettingsHomeRoute）与外观设置（AppearanceSettingsRoute）的**纯逻辑层**。
 *
 * 两页共用同一批「设置值 → 摘要文案」的换算，尤其是待办提醒四档、主题三档、
 * 存储格式化三处口径。写在一起是因为它们必须**逐字一致**：
 * 设置首页的「外观」行摘要就是外观设置第一项的三档文案（41 §8、42 §8），
 * 各写一份必然在某个档位上的措辞分叉。
 *
 * 文档依据：`41_设置首页.md` §3.1/§4.2/§6、`42_外观设置.md` §3.2/§4.2/§6.1/§9。
 */

// ═══════════════════════════════════════════════════════════════════════════
// 一、主题三档（42 §3.2 / §9 第 6 条）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 深浅色模式三档。
 *
 * **只有这三档，没有第四档**（42 §9 第 7 条）：
 * 源码中不存在「定时」档——没有起止时刻设置、没有时间窗判断、没有对应存储值。
 *
 * [storage] 是**逐字固定**的串（42 §9 第 6 条）：写成 `system` / `always_light` 之类
 * 会让主题应用侧静默退化成「跟随系统」，而下拉因为匹配不到把选中项画在第一档、
 * 值文字却显示兜底文案——「值文字与选中项不一致」。
 */
enum class ThemeMode(val storage: String, val menuLabel: String, val summaryLabel: String) {
    FOLLOW_SYSTEM("follow_system", "跟随系统", "跟随系统"),
    LIGHT("light", "始终浅色", "始终浅色"),
    DARK("dark", "始终深色", "始终深色"),
    ;

    companion object {
        /** 出厂默认（`data/db/AppSeed.kt` 种子值）。 */
        val DEFAULT: ThemeMode = FOLLOW_SYSTEM

        /**
         * 由存储值取档位。**不认识的值按 [FOLLOW_SYSTEM] 处理**
         * （41 §4.2「主题存储值不认识时按「跟随系统」」、42 §7「不得抛异常、不得把原始存储值直接显示给用户」）。
         */
        fun fromStorage(raw: String?): ThemeMode =
            entries.firstOrNull { it.storage == raw } ?: FOLLOW_SYSTEM
    }
}

/**
 * 主题行的**当前值文案**（42 §4.2 第 1 行）。
 *
 * 跟随系统档要在括号里补系统当前深浅色，其余两档只给档位文案。
 * 括号里的字是「当前浅色」/「当前深色」，不是 `LIGHT`/`DARK` 的裸串。
 *
 * @param systemInDark 系统当前是否深色。
 */
fun themeValueText(mode: ThemeMode, systemInDark: Boolean): String = when (mode) {
    ThemeMode.FOLLOW_SYSTEM -> "跟随系统（当前${if (systemInDark) "深色" else "浅色"}）"
    ThemeMode.LIGHT -> mode.summaryLabel
    ThemeMode.DARK -> mode.summaryLabel
}

/** 设置首页「外观」行的摘要文案：只取档位名，**不带**括号里的系统深浅色（41 §3.1 第 4 行）。 */
fun themeSummaryText(mode: ThemeMode): String = mode.summaryLabel

// ═══════════════════════════════════════════════════════════════════════════
// 二、待办默认提醒四档（41 §3.1）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 待办默认提前提醒的摘要文案四档（41 §3.1 表）：
 * `0 → 准时`；`60 → 1 小时提前`；`1440 → 提前 1 天`；其余 → `N 分钟提前`。
 *
 * 注意 1440 的文案是「提前 1 天」而 60 是「1 小时提前」——两句话的语序**不同**，
 * 这是文档原文，不得为了统一而改写（改了就和设计稿对不上）。
 */
fun remindAheadSummary(minutes: Int): String = when (minutes) {
    0 -> "准时"
    60 -> "1 小时提前"
    1440 -> "提前 1 天"
    else -> "$minutes 分钟提前"
}

/** 设置首页「教务模块管理」行摘要：`N 所学校`；计数 ≤0 时「未安装模块」（41 §4.2）。 */
fun eduModuleSummary(count: Int): String = if (count <= 0) "未安装模块" else "$count 所学校"

/** 设置首页「课程设置」行摘要：无课表时「未创建课表」并加警告圆点（41 §3.1 第 1 行）。 */
const val NO_TIMETABLE_SUMMARY = "未创建课表"

/** 摘要整体失败时的统一降级文案（41 §3.1 / §9 第 5 条：**不得**显示空串）。 */
const val SUMMARY_UNKNOWN = "—"

/** 摘要整体失败时的顶部提示（41 §4.3）。 */
const val SUMMARY_ERROR_BANNER = "部分摘要不可用"

// ═══════════════════════════════════════════════════════════════════════════
// 三、页签开关与「至少保留两个页签」下限（42 §3.3 / §9 第 16 条）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 底栏四个页签的显示状态。
 *
 * [profile] **恒为真**：用户页签是唯一锁定页签，「库里的显隐值被写成假也不生效」（40 §5.1）。
 * 因此它不是一个可写字段——本类只暴露只读属性，构造时也不接受外部传 profile。
 */
data class NavTabState(
    val course: Boolean = true,
    val plan: Boolean = true,
    val todo: Boolean = true,
) {
    /** 用户页签恒真，不参与计算，也不允许被关（42 §9 第 15 条）。 */
    val profile: Boolean get() = true

    /** 开启的可关页签个数（三个布尔里为真的个数）。 */
    val enabledToggleableCount: Int get() = listOf(course, plan, todo).count { it }

    /** 底栏实际显示的页签总数，含恒真的用户页签。范围 2~4。 */
    val visibleCount: Int get() = enabledToggleableCount + 1
}

/** 可关的页签种类。用户页签不在其中——它没有「关」这个动作。 */
enum class ToggleableTab(val key: String, val label: String) {
    COURSE(ProfileKeys.NAV_TAB_COURSE, "显示「课程表」页签"),
    PLAN(ProfileKeys.NAV_TAB_PLAN, "显示「计划日程」页签"),
    TODO(ProfileKeys.NAV_TAB_TODO, "显示「待办」页签"),
}

/** 页签开关尝试的结果。 */
sealed interface NavTabToggleResult {
    /** 允许切换，返回新状态。 */
    data class Applied(val next: NavTabState) : NavTabToggleResult

    /**
     * 被下限规则拒绝，状态不变。
     *
     * 文档 42 §3.3 与任务书的两处措辞要在此对齐：
     *  - 42 §9 第 16 条 / §3.3 的**实现口径**是「三个可关页签里至少保留 1 个」，
     *    配合恒真的用户页签，底栏最少 2 项；
     *  - 用户可见的提示文案是**「至少保留两个页签」**（42 §3.9 提示条文案、§3.3 副行文案）。
     *
     * 两者说的是同一件事，只是计数口径不同（可关页签 vs 底栏总项）。
     * 全部拒绝一律用这一句提示，**不得**另造文案。
     */
    data object RejectedKeepTwo : NavTabToggleResult
}

/** 下限提示文案原文（42 §3.9）。 */
const val KEEP_TWO_TABS_HINT = "至少保留两个页签"

/** 用户页签点击时的提示文案原文（42 §3.9）。 */
const val PROFILE_TAB_LOCKED_HINT = "用户页签必须保留"

/**
 * 页签切换的**唯一入口**（42 §9 第 16 条：「只剩一个可关页签」的判定集中在一个入口，
 * 不得在三个开关各自的分支里各写一遍——N 个入口同一规则，分散判必然漏一个）。
 *
 * 规则：若当前只有 1 个可关页签处于开启态，且本次要关的正是那一个 → 拒绝，返回
 * [NavTabToggleResult.RejectedKeepTwo]，状态不变、不写库、界面开关回弹。
 *
 * @param tab 用户点的那个页签。
 * @param target 用户想把它改成的新值（true = 开，false = 关）。
 */
fun toggleNavTab(current: NavTabState, tab: ToggleableTab, target: Boolean): NavTabToggleResult {
    val currentValue = when (tab) {
        ToggleableTab.COURSE -> current.course
        ToggleableTab.PLAN -> current.plan
        ToggleableTab.TODO -> current.todo
    }
    // 值没变：视为已生效，直接返回当前状态（幂等，不写库）。
    if (currentValue == target) return NavTabToggleResult.Applied(current)

    val closing = !target
    if (closing && current.enabledToggleableCount <= 1) {
        // 只剩这一个可关页签，关掉后底栏只剩用户页签一项 → 拒绝。
        return NavTabToggleResult.RejectedKeepTwo
    }
    val next = when (tab) {
        ToggleableTab.COURSE -> current.copy(course = target)
        ToggleableTab.PLAN -> current.copy(plan = target)
        ToggleableTab.TODO -> current.copy(todo = target)
    }
    return NavTabToggleResult.Applied(next)
}

/**
 * 某个可关页签当前是否处于「锁定置灰」态（42 §3.3 / §9 第 12 条）：
 * 只剩 1 个可关页签时，**只有那一个开着的**被置灰，其余保持可点。
 */
fun isTabLocked(current: NavTabState, tab: ToggleableTab): Boolean {
    if (current.enabledToggleableCount > 1) return false
    return when (tab) {
        ToggleableTab.COURSE -> current.course
        ToggleableTab.PLAN -> current.plan
        ToggleableTab.TODO -> current.todo
    }
}

/** 锁定行的副行文案：锁定态才显示「至少保留两个页签」，否则 null（42 §3.3）。 */
fun tabSubtitle(current: NavTabState, tab: ToggleableTab): String? =
    if (isTabLocked(current, tab)) KEEP_TWO_TABS_HINT else null

/**
 * 把页签状态摊成**整张四页签布尔表**的写库载荷（42 §9 第 14 条：
 * 必须广播整表而不是「改了哪一个」，底栏收到整表当场重排，不需要再查一次库）。
 *
 * profile 恒真，任何路径都不得写假值（42 §9 第 15 条）。
 */
fun navTabWritePayload(state: NavTabState): Map<String, Boolean> = mapOf(
    ProfileKeys.NAV_TAB_COURSE to state.course,
    ProfileKeys.NAV_TAB_PLAN to state.plan,
    ProfileKeys.NAV_TAB_TODO to state.todo,
    ProfileKeys.NAV_TAB_PROFILE to true,
)

// ═══════════════════════════════════════════════════════════════════════════
// 四、切换课表动画三档 / 刻度间隔三档（42 §3.4 / §3.5）
// ═══════════════════════════════════════════════════════════════════════════

/** 切换课表动画三档（42 §3.4）。语义只作用于「切换课表那一瞬间」，不作用于导航转场。 */
enum class SwitchAnim(val storage: String, val label: String) {
    NONE("none", "无"),
    FADE("fade", "淡入"),
    SLIDE_FADE("slide_fade", "滑动 + 淡入"),
    ;

    companion object {
        /** 不认识的值按「滑动 + 淡入」（42 §4.2 / §7）。 */
        fun fromStorage(raw: String?): SwitchAnim =
            entries.firstOrNull { it.storage == raw } ?: SLIDE_FADE
    }
}

/** 刻度显示间隔的三个合法档（42 §3.5 / §7「不在三档里的值夹到 30」）。 */
val TIMELINE_TICK_OPTIONS: List<Int> = listOf(15, 30, 60)

/**
 * 把刻度间隔夹到合法三档（42 §7「重建时必须把不在 15/30/60 里的值夹到 30，
 * 不得留一个『值文字与选中项不一致』的界面」）。
 */
fun normalizeTimelineTick(raw: Int): Int = if (raw in TIMELINE_TICK_OPTIONS) raw else ProfileKeys.DEFAULT_TIMELINE_TICK

/** 刻度间隔的右侧当前值文案：`N 分钟`（42 §4.2）。 */
fun timelineTickText(minutes: Int): String = "$minutes 分钟"

// ═══════════════════════════════════════════════════════════════════════════
// 五、恢复默认设置的四个域（41 §3.2 / §9 第 10 条）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 「恢复默认设置」展开后的四个域。
 *
 * [prefixes] 是该域覆盖的键前缀，**必须与页面上写的一致**（41 §9 第 10 条）。
 * 特别地，外观域必须同时覆盖 `ui.` 前缀与 `app.themeMode`、`app.vibration` 三类，
 * 否则会出现「恢复外观之后时间轴还是旧值」的半新半旧。
 */
enum class ResetDomain(
    val label: String,
    val prefixes: List<String>,
    val exactKeys: List<String> = emptyList(),
) {
    TIMETABLE(
        label = "课程设置",
        prefixes = listOf("timetable.", "ui.weekAnim", "ui.currentWeek."),
    ),
    PLAN(
        label = "计划日程设置",
        prefixes = listOf("plan."),
    ),
    TODO(
        label = "待办设置",
        prefixes = listOf("todo.", "reminder."),
    ),
    APPEARANCE(
        label = "外观",
        prefixes = listOf("ui."),
        exactKeys = listOf(ProfileKeys.THEME_MODE, ProfileKeys.VIBRATION),
    ),
    ;

    /**
     * 某个键是否属于本域。
     *
     * 精确键优先于前缀：外观域的 `app.themeMode` / `app.vibration` 不在 `ui.` 前缀里，
     * 必须由 [exactKeys] 单独覆盖。
     */
    fun covers(key: String): Boolean =
        exactKeys.any { it == key } || prefixes.any { key.startsWith(it) }
}

/** 恢复默认确认框的标题（41 §3.5）：`把「域名」恢复为出厂默认？`。 */
fun resetDialogTitle(domain: ResetDomain): String = "把「${domain.label}」恢复为出厂默认？"

/**
 * 恢复默认确认框的正文两态（41 §3.5）：
 * 改了 N>0 → 「将把 N 项设置改回出厂值，此操作不可撤销。你的课程、计划、待办数据不受影响。」
 * 改了 0 项 → 「该域目前都是出厂值，恢复后不会有变化。」
 *
 * 两态都**必须**能确认——不得把「没有变化」做成禁用按钮而不解释（41 §7）。
 */
fun resetDialogBody(changedCount: Int): String = if (changedCount > 0) {
    "将把 $changedCount 项设置改回出厂值，此操作不可撤销。你的课程、计划、待办数据不受影响。"
} else {
    "该域目前都是出厂值，恢复后不会有变化。"
}

/** 恢复默认域行右侧状态文字（41 §4.2）：`已改动 N 项` / `已是默认`。 */
fun resetDomainStatusText(changedCount: Int): String =
    if (changedCount > 0) "已改动 $changedCount 项" else "已是默认"

/** 已改动项数是否要用警告色：>0 才用（41 §3.2）。 */
fun resetDomainStatusIsWarning(changedCount: Int): Boolean = changedCount > 0

/**
 * 算某个域的「已改动 N 项」（41 §3.2 末段口径）：
 * 出厂默认表里前缀匹配的每一项，与库里现值逐键比较，**键存在且值不同**才计 1；
 * 只统计出厂表里有的键，用户自建的多余键不计。
 *
 * @param defaults 出厂默认表（建库种子表，**不得**在页面上另抄一份，41 §9 第 13 条）。
 * @param current 库里现值。
 */
fun countChanged(domain: ResetDomain, defaults: Map<String, String>, current: Map<String, String>): Int =
    defaults.count { (key, defaultValue) ->
        domain.covers(key) && current.containsKey(key) && current[key] != defaultValue
    }

/** 恢复成功提示（41 §3.6）。 */
const val RESET_DONE_TOAST = "已恢复默认"

/** 设置写库失败的共用提示（41 §3.6）。 */
const val SAVE_FAILED_TOAST = "保存失败，请重试"

// ═══════════════════════════════════════════════════════════════════════════
// 六、设置首页页脚与外观页页脚（41 §2.7 / 42 §2.5）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 设置首页页脚：`WorkSpace v` + 短版本名（41 §2.7）。
 *
 * 版本名一律由 `core.AppInfo.VERSION_NAME` 传入，**不得**写字面量（41 §9 第 21 条）。
 */
fun settingsFooterText(shortVersionName: String): String = "WorkSpace v$shortVersionName"

/**
 * 外观设置页脚（42 §2.5）：屏宽 <320dp 时**省掉** `WorkSpace ` 前缀。
 *
 * 该页页脚是**纯文本、不可点**（42 §9 第 27 条）——与设置首页页脚刻意不同：
 * 设置首页页脚是可点热区进关于页，外观页不是。
 */
fun appearanceFooterText(shortVersionName: String, narrow: Boolean): String =
    if (narrow) "v$shortVersionName" else "WorkSpace v$shortVersionName"

// ═══════════════════════════════════════════════════════════════════════════
// 七、外观设置的九项快照（42 §4.1）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 外观设置页的一份完整快照。
 *
 * 拆成独立数据类而非 9 个散装 `remember`：42 §5.7 要求「进页面一次性读全量设置成快照」，
 * 且 41 的设置首页也要读其中几项，两页共用一个形状便于对齐。
 */
data class AppearanceSnapshot(
    val themeMode: ThemeMode = ThemeMode.DEFAULT,
    val fontFollowSystem: Boolean = true,
    val vibration: Boolean = true,
    val navTabs: NavTabState = NavTabState(),
    val switchAnim: SwitchAnim = SwitchAnim.SLIDE_FADE,
    val weekAnim: Boolean = true,
    val hasTimetable: Boolean = true,
    val timelineTick: Int = ProfileKeys.DEFAULT_TIMELINE_TICK,
)

/** 读设置失败时的全量回落默认值（42 §4.3 表）。 */
val APPEARANCE_DEFAULTS: AppearanceSnapshot = AppearanceSnapshot()

/** 读设置失败时顶栏下方的提示文案（42 §4.3）：**必须有**，不得静默回落。 */
const val APPEARANCE_LOAD_ERROR_HINT = "设置已重置为默认"

/** 无课表时卡 3 下方的补充说明（42 §3.4）。 */
const val NO_TIMETABLE_HINT = "先创建课表才能改外观"
