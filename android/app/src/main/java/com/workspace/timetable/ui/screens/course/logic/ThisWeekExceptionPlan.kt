package com.workspace.timetable.ui.screens.course.logic

/**
 * 「仅本周编辑」遇到该周已有例外时的落库决策（纯函数，无 Android / 无 DAO，可在纯 JVM 上断言）。
 *
 * ## 为什么需要它
 *
 * 13 §5.9 第 7 步的补充分支写着「仅本周」编辑要「位置三字段写入本周的例外行」，
 * 13 §6.2 的写入表把它定成「`skipped=false`（同课程同周次已存在则覆盖）」。
 * 但**没说清**：如果该周此前被「仅本周删除」标成了 `skipped=true`，这次编辑该怎么办。
 *
 * 本对象的结论（依据见 [decide] 的 KDoc）：**编辑即恢复**——写 `skipped=false` + 新位置。
 *
 * 抽成纯函数而不是散在 `DaoCourseEditRepo` 里，是为了让「该周本来不上、编辑后变上」
 * 这条状态迁移能被断言钉住；靠「跑起 App 点一下」很难覆盖「先删再编辑」这种两步操作。
 */
object ThisWeekExceptionPlan {

    /**
     * 该周例外的三种现状。
     *
     * 对应 `course_exception` 在「该课 + 本周」这一格上的三种可能（03 §2.14 叠加语义）。
     */
    enum class Existing {
        /** 没有例外行 → 用主表字段渲染（03 §2.14「无例外时用主表字段」）。 */
        NONE,

        /** 有位置例外（skipped = false）→ 用例外的星期与节次。 */
        POSITION,

        /** 有「本周不上」例外（skipped = true）→ 这一周整块不出现。 */
        SKIPPED,
    }

    /**
     * 一次「仅本周编辑」在例外表上的落点。
     *
     * @param reuseId 要复用的例外行主键；0 表示新建行
     * @param skipped 写入的 skipped 值
     */
    data class Plan(
        val reuseId: Long,
        val skipped: Boolean,
    )

    /**
     * 决策：三种现状**统一落到「写一条 skipped = false 的位置例外」**，差别只在主键是否复用。
     *
     * ## 依据（逐条可核，不许自己发明）
     *
     * 1. `docs/13_课程编辑.md` §6.2 写入表（第 318 行）：
     *    「单周例外 ｜ `course_exception` ｜ `courseId`、`weekIndex`、`dayOfWeek`、
     *    `startPeriod`、`endPeriod`、**`skipped=false`**（同课程同周次已存在则覆盖）」
     *    → 明确写了写入值是 false，且「已存在则覆盖」。
     * 2. `docs/03_数据模型.md` §7.3（第 919 行）：
     *    「保存一条课程（仅本周）：…同时按「该课 + 目标周」先查例外主键再整行写入一条
     *    `course_exception`（**skipped 为假**）」
     *    → 同上，且明写「先查例外主键」——正是本函数要求调用方先读现状的原因。
     * 3. `docs/12_课表页-详情浮层与课程操作.md` §4.2（第 194 行）把「编辑」与「删除」分成两列：
     *    「仅本周 ｜ … ｜ 只写该周的位置例外，主表的星期与节次不动 ｜ 写一条该周「不上」的例外，主表行不动」
     *    → 编辑与删除是两个独立动作，编辑不继承删除留下的状态。
     *
     * ## 为什么「编辑即恢复」是对的
     *
     * 若编辑保留 `skipped=true`（候选 B），用户会看到「改了节次却什么都没变」——
     * 因为该周整块不渲染。那正是本任务书里说的「比现在的 bug 更难查」的形态。
     * 用户主动编辑一门课，语义上就是不希望它继续处于「本周不上」。
     *
     * ## 为什么不选「删掉例外行」（候选 C）
     *
     * 删行后该周回落到主表位置，但用户这次编辑的**新位置就丢了**（除非再写一行），
     * 等于两次写库才能完成一次编辑。而且 13 §6.2 明写「覆盖」而不是「删除后重建」。
     * 最终库状态与「写 skipped=false」等价（03 §2.14：无例外 ≡ 用主表），
     * 但多一条位置信息在「该周改到别处」的语义上更完整。
     *
     * @param existing 该课本周的例外现状
     * @param existingId 现状对应的例外行主键（[Existing.NONE] 时忽略，传 0 即可）
     */
    fun decide(existing: Existing, existingId: Long): Plan = when (existing) {
        // 无例外行：新建一条 skipped = false 的位置覆盖
        Existing.NONE -> Plan(reuseId = 0L, skipped = false)
        // 已有位置例外：整行覆盖成新位置（13 §6.2「已存在则覆盖」）
        Existing.POSITION -> Plan(reuseId = existingId, skipped = false)
        // 已有「本周不上」：编辑即恢复——复用该行主键，但把 skipped 翻成 false 并写新位置
        Existing.SKIPPED -> Plan(reuseId = existingId, skipped = false)
    }

    /** 把「读到的一条例外（可能为 null）」归类成 [Existing]。 */
    fun classify(exceptionSkipped: Boolean?, exceptionId: Long?): Existing = when {
        exceptionSkipped == null -> Existing.NONE
        exceptionSkipped -> Existing.SKIPPED
        else -> Existing.POSITION
    }

    /**
     * 判定用：该周当前是否处于「本周不上」。
     *
     * 供页面与报告核对「编辑前该课在本周是不可见的」。这个判据与
     * `ui/screens/timetable/logic/CourseWeekFilter` 的过滤条件必须同源——
     * 两边都只认 `skipped`，不得有一边偷看主表。
     */
    fun isHiddenThisWeek(exceptionSkipped: Boolean?): Boolean = exceptionSkipped == true
}
