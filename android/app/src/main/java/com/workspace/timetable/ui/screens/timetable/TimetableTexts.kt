package com.workspace.timetable.ui.screens.timetable

/**
 * 课表页的全部固定文案（10 §2.1 / §2.2 / §4 / §2.8 逐字，不许自造）。
 *
 * 集中放在一个文件里，理由：`00_索引.md §8` 有多条「不得自造文案」的硬指令，
 * 文案散落在各组件里时没法一眼核对。断言也直接引用这里的常量。
 */
internal object TimetableTexts {

    // ── 顶栏（10 §2.2 / 02 §3）───────────────────────────────────────────
    const val PAGE_TITLE: String = "课程表"
    const val ACTION_SETTINGS: String = "周数卡"
    const val ACTION_IMPORT: String = "导入"
    const val ACTION_ADD: String = "新建课程"

    // ── 空态卡（10 §4「空课表」）─────────────────────────────────────────
    const val EMPTY_TITLE: String = "还没有课程"
    const val EMPTY_BODY: String = "添加第一门课，之后就能在课表里看到它"
    const val EMPTY_ACTION: String = "添加课程"

    // ── 错误卡（10 §4「读取失败」：必须给重试与降级两条出路）─────────────
    const val ERROR_TITLE: String = "课程表读取失败"
    const val ERROR_BODY: String = "数据可能已损坏，可尝试重试或从备份恢复"
    const val ERROR_RETRY: String = "重试"
    const val ERROR_RESTORE: String = "从备份恢复"

    // ── 中央无课提示（10 §2.8 第 7 层）───────────────────────────────────
    const val CENTER_EMPTY: String = "本周无课，点「回到本周」"

    // ── 周次标题（10 §2.5）──────────────────────────────────────────────
    /** 周次标题模板：`第 N 周`。 */
    fun weekTitle(week: Int): String = "第 $week 周"

    /** 月份角格文案（10 §2.6）：`N周`。 */
    fun monthCorner(week: Int): String = "${week}周"

    // ── 无障碍描述（不可见，但必须稳定）────────────────────────────────
    const val A11Y_DRAWER: String = "打开课表切换抽屉"
    const val A11Y_CLOSE_SHEET: String = "关闭课程详情"
    const val A11Y_GO_CURRENT_WEEK: String = "回到本周"
}
