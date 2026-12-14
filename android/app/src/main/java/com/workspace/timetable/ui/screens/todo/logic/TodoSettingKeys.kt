package com.workspace.timetable.ui.screens.todo.logic

import com.workspace.timetable.data.db.entity.SettingKeys

/**
 * 待办设置（32_待办设置.md §6.1）与待办页共用的 `setting` 表键名与出厂默认值。
 *
 * **铁律：每项写哪个键必须与 SettingsStore 一致。**
 * 本对象的键名**全部委托**给 [SettingKeys]（唯一常量表，eng-a-core 维护），
 * 本文件只额外提供「出厂默认值、合法值校验、档位文案」，
 * 不得在此另写一套字符串字面量——两套键名必然分叉。
 */
object TodoSettingKeys {

    // ── 提醒（32 卡 1）──────────────────────────────────────────────
    const val REMINDER_MASTER = SettingKeys.REMINDER_MASTER
    const val REMINDER_NO_RING_AFTER_START = SettingKeys.REMINDER_NO_RING_AFTER_START
    const val TODO_DEFAULT_REMIND_AHEAD = SettingKeys.TODO_DEFAULT_REMIND_AHEAD
    const val REMINDER_SNOOZE_INTERVAL = SettingKeys.REMINDER_SNOOZE_INTERVAL

    // ── 待办列表（32 卡 2）──────────────────────────────────────────
    const val TODO_DEFAULT_SORT = SettingKeys.TODO_DEFAULT_SORT
    const val TODO_SHOW_DONE = SettingKeys.TODO_SHOW_DONE
    const val TODO_AUTO_COLLAPSE = SettingKeys.TODO_AUTO_COLLAPSE

    // ── 时间轴（32 卡 3）────────────────────────────────────────────
    const val TODO_DEFAULT_TIMELINE_HOURS = SettingKeys.TODO_DEFAULT_TIMELINE_HOURS
    const val TODO_SHOW_NOW_LINE = SettingKeys.TODO_SHOW_NOW_LINE
    const val TODO_SHOW_COURSE_BLOCK = SettingKeys.TODO_SHOW_COURSE_BLOCK

    // ── 待办页直接写的三项（30_待办页.md §6.1 setting 行）──────────
    const val TODO_SPLITTER_RATIO = SettingKeys.TODO_SPLITTER_RATIO
    const val TODO_SPLITTER_RATIO_B = SettingKeys.TODO_SPLITTER_RATIO_B
    const val TODO_EVENT_MIN_HEIGHT = SettingKeys.TODO_EVENT_MIN_HEIGHT

    /** 外观设置页的刻度显示间隔（30 号文档 §5.4 的密度下限来源）。 */
    const val UI_TIMELINE_TICK = SettingKeys.UI_TIMELINE_TICK

    /** 32 号文档 §6.1 提到的分割比键（P-19 = 待办设置页）。 */
    val UI_SPLITTER_P19: String = SettingKeys.uiSplitter("P-19", 0)

    /** 32 号文档 §6.1 提到的默认模板存在标记键。 */
    const val DEFAULT_TEMP_P19 = SettingKeys.DEFAULT_TEMP_P19

    /**
     * 出厂默认值。必须与 AppSeed 逐项一致（32 号文档第 9 节第 1 条）：
     * 两套数不一致时，「重装一次」与「读库失败一次」会看到不同界面。
     */
    val DEFAULTS: Map<String, String> = mapOf(
        REMINDER_MASTER to "true",
        REMINDER_NO_RING_AFTER_START to "true",
        TODO_DEFAULT_REMIND_AHEAD to "15",
        REMINDER_SNOOZE_INTERVAL to "15",
        TODO_DEFAULT_SORT to "CREATED",
        TODO_SHOW_DONE to "true",
        TODO_AUTO_COLLAPSE to "true",
        TODO_DEFAULT_TIMELINE_HOURS to "24",
        TODO_SHOW_NOW_LINE to "true",
        TODO_SHOW_COURSE_BLOCK to "true",
        TODO_SPLITTER_RATIO to "0.55",
        TODO_SPLITTER_RATIO_B to "0.65",
        TODO_EVENT_MIN_HEIGHT to "40",
        UI_TIMELINE_TICK to "30",
    )

    /** 本页读写的 10 个 `todo.*` / `reminder.*` 键（32 号文档 §6.1 表）。 */
    val PAGE_KEYS: List<String> = listOf(
        REMINDER_MASTER,
        REMINDER_NO_RING_AFTER_START,
        TODO_DEFAULT_REMIND_AHEAD,
        REMINDER_SNOOZE_INTERVAL,
        TODO_DEFAULT_SORT,
        TODO_SHOW_DONE,
        TODO_AUTO_COLLAPSE,
        TODO_DEFAULT_TIMELINE_HOURS,
        TODO_SHOW_NOW_LINE,
        TODO_SHOW_COURSE_BLOCK,
    )

    /** 布尔读取：键缺失或值非法时回落到出厂默认。 */
    fun bool(map: Map<String, String>, key: String): Boolean {
        val raw = map[key] ?: DEFAULTS[key] ?: return false
        return raw.equals("true", ignoreCase = true)
    }

    /** 整数读取：键缺失或值非法时回落到出厂默认。 */
    fun int(map: Map<String, String>, key: String, fallback: Int): Int {
        val raw = map[key] ?: return DEFAULTS[key]?.toIntOrNull() ?: fallback
        return raw.trim().toIntOrNull() ?: DEFAULTS[key]?.toIntOrNull() ?: fallback
    }

    fun double(map: Map<String, String>, key: String, fallback: Double): Double {
        val raw = map[key] ?: return DEFAULTS[key]?.toDoubleOrNull() ?: fallback
        return raw.trim().toDoubleOrNull()?.takeIf { !it.isNaN() }
            ?: DEFAULTS[key]?.toDoubleOrNull()
            ?: fallback
    }

    // ── 四档 / 三档合法值（32 号文档 §4.2）──────────────────────────
    /** 默认提前提醒时间四档（没有「不延后 / 准时 / 1 小时 / 1 天」）。 */
    val REMIND_AHEAD_STEPS: List<Int> = listOf(5, 10, 15, 30)

    /** 延后提醒间隔四档（没有「不延后」档）。 */
    val SNOOZE_STEPS: List<Int> = listOf(5, 10, 15, 30)

    /** 默认一屏时长三档。 */
    val TIMELINE_HOURS_STEPS: List<Int> = listOf(6, 12, 24)

    /** 默认一屏时长：非法值（例如存了 8）一律按 24 小时。 */
    fun timelineHoursFromStored(raw: String?): Int {
        val parsed = raw?.trim()?.toIntOrNull() ?: return 24
        return if (parsed in TIMELINE_HOURS_STEPS) parsed else 24
    }

    /** 提前提醒档位：非法值一律按默认 15 分钟。 */
    fun remindAheadFromStored(raw: String?): Int {
        val parsed = raw?.trim()?.toIntOrNull() ?: return 15
        return if (parsed in REMIND_AHEAD_STEPS) parsed else 15
    }

    /** 延后间隔：非法值一律按默认 15 分钟。 */
    fun snoozeFromStored(raw: String?): Int {
        val parsed = raw?.trim()?.toIntOrNull() ?: return 15
        return if (parsed in SNOOZE_STEPS) parsed else 15
    }

    /** 一屏时长文案：`<N> 小时`。 */
    fun timelineHoursLabel(hours: Int): String = "$hours 小时"

    /** 提前提醒文案：`<N> 分钟`。 */
    fun remindAheadLabel(minutes: Int): String = "$minutes 分钟"

    /** 延后间隔文案：`延后 <N> 分钟`。 */
    fun snoozeLabel(minutes: Int): String = "延后 $minutes 分钟"
}
