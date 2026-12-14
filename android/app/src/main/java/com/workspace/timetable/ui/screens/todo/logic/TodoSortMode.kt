package com.workspace.timetable.ui.screens.todo.logic

/**
 * 待办列表的默认排序三档（32_待办设置.md §3.4 / §9 第 3、4 条）。
 *
 * 铁律：存储值必须与消费侧同一套词表（`CREATED` / `DUE` / `DATE`）。
 * 本页若写 `TIME` / `OWNER_DATE` 这类异名存值，待办页只认 `DUE` / `DATE`，
 * 其余一律落到「按 sortIndex 排」——三档里两档永远无效。
 *
 * 三档里**不得**出现「手动拖动顺序」：待办列表不支持拖拽排序。
 */
enum class TodoSortMode(val storedValue: String, val label: String) {
    /** 按 `sortIndex` 升序（新建的插在最前）。 */
    CREATED("CREATED", "创建时间新的在前"),

    /** 按结束时刻解析后的分钟数升序；没有结束时刻或解析失败排最末；同一时刻再按开始时刻升序。 */
    DUE("DUE", "截止时间近的在前"),

    /** 先按所属日期，同一天再按开始时刻解析后的分钟数升序。 */
    DATE("DATE", "所属日期先后"),
    ;

    companion object {
        /** 未知存值一律按 `sortIndex` 排（= CREATED）。 */
        fun fromStored(raw: String?): TodoSortMode =
            entries.firstOrNull { it.storedValue == raw?.trim() } ?: CREATED

        /** 三档文案（菜单用）。 */
        fun labels(): List<String> = entries.map { it.label }
    }
}

/**
 * 待办编辑页的提醒档位八档（31_待办编辑.md §3.8）。
 *
 * - 文案用「准时」，不用「准点」
 * - 选第 1 档（−1）等于关闭提醒：提前分钟 < 0 即不提醒
 * - 本页**没有**「重复规则」控件
 */
data class RemindStep(val minutes: Int, val label: String)

object RemindAheadSteps {

    val ALL: List<RemindStep> = listOf(
        RemindStep(-1, "不提醒"),
        RemindStep(0, "准时"),
        RemindStep(5, "提前 5 分钟"),
        RemindStep(10, "提前 10 分钟"),
        RemindStep(15, "提前 15 分钟"),
        RemindStep(30, "提前 30 分钟"),
        RemindStep(60, "提前 1 小时"),
        RemindStep(1440, "提前 1 天"),
    )

    /** 新建待办时档位默认 30 分钟（常量，不读 32 号页的 `todo.defaultRemindAhead`）。 */
    const val DEFAULT_MINUTES: Int = 30

    /** 提前分钟 < 0 即不提醒。 */
    fun reminderEnabled(aheadMinutes: Int): Boolean = aheadMinutes >= 0

    /** 档位文案：命中八档用档位文案，匹配不到按分钟数显示「提前 N 分钟」。 */
    fun labelFor(aheadMinutes: Int): String =
        ALL.firstOrNull { it.minutes == aheadMinutes }?.label ?: "提前 $aheadMinutes 分钟"

    /** 提醒方式三值语义（不存字面量，存 `NONE` / `AT_START` / `AHEAD`）。 */
    fun modeStoredValue(aheadMinutes: Int): String = when {
        aheadMinutes < 0 -> "NONE"
        aheadMinutes == 0 -> "AT_START"
        else -> "AHEAD"
    }

    /** 从「提醒方式 + 提前分钟」还原档位分钟数（编辑态回填）。 */
    fun minutesFromStored(mode: String?, aheadMinutes: Int?): Int = when (mode?.trim()) {
        "NONE" -> -1
        "AT_START" -> 0
        "AHEAD" -> aheadMinutes ?: DEFAULT_MINUTES
        else -> aheadMinutes ?: -1
    }

    /** 「开始后」三档：不得拆成两个互斥开关。 */
    val AFTER_START_OPTIONS: List<Pair<String, String>> = listOf(
        "NONE" to "不提醒",
        "VIBRATE_ONLY" to "仅震动",
        "REMIND" to "提醒",
    )

    /** 「开始后」默认「仅震动」。 */
    const val DEFAULT_AFTER_START: String = "VIBRATE_ONLY"

    /** 震动行副说明四支（互斥，提前=不提醒优先级最高）。 */
    fun vibrateSubtitle(aheadMinutes: Int, afterStart: String): String = when {
        aheadMinutes < 0 -> "提醒时让手机震动（课程开始后不提醒）"
        afterStart == "NONE" -> "提醒时让手机震动（开始后不提醒）"
        afterStart == "VIBRATE_ONLY" -> "提醒时让手机震动（开始后持续震动）"
        else -> "提醒时让手机震动"
    }

    /** 闹铃行副说明两支。 */
    fun ringSubtitle(afterStart: String): String = when (afterStart) {
        "VIBRATE_ONLY", "NONE" -> "提醒时响铃（开始后不再响铃）"
        else -> "提醒时响铃"
    }

    /** 附注行（按条件出现，不拦保存）。 */
    fun hintLine(aheadMinutes: Int, vibrate: Boolean, ring: Boolean, hasStartTime: Boolean): String? = when {
        aheadMinutes >= 0 && !vibrate && !ring -> "两个提醒渠道都关着，到点不会有任何提醒"
        aheadMinutes >= 0 && !hasStartTime -> "未设置开始时间，提醒不会触发"
        else -> null
    }
}
