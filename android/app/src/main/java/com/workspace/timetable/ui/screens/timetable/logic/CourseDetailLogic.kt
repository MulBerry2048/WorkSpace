package com.workspace.timetable.ui.screens.timetable.logic

/**
 * 课程详情浮层的业务语义（不依赖 UI，可在纯 JVM 上断言）。
 *
 * 依据 `12_课表页-详情浮层与课程操作.md`，并落实 `00_索引.md §8` 要求的
 * **两项必须补齐**：
 *
 * 1. **同目的地单实例保护**（12 §9.4）：连点「编辑」不得在返回栈压多层同一页。
 * 2. **「未保存备注」脏标志**（12 §9.3）：返回键先弹「放弃修改」确认，
 *    不得静默丢弃备注改动。
 *
 * 另落实 12 §7 的一条保护：作用范围选「仅本周」但当前周读不到时，
 * **不得**回落成「按所有周删除」（那会误删整学期）。
 */
object CourseDetailLogic {

    // ═══ 文案全集（12 §3.4 逐字，一律不得自造）═══════════════════════════
    const val TEXT_SHEET_TITLE: String = "课程详情"
    const val TEXT_SCOPE_THIS_WEEK: String = "仅本周"
    const val TEXT_SCOPE_ALL_WEEKS: String = "所有周"
    const val LABEL_WEEK: String = "周次"
    const val LABEL_PERIOD: String = "节次"
    const val LABEL_LOCATION: String = "教室"
    const val LABEL_TEACHER: String = "教师"
    const val TEXT_NOTE_HINT: String = "备注（可不填）"
    const val TEXT_EDIT: String = "编辑"
    const val TEXT_COPY: String = "复制"
    const val TEXT_DELETE: String = "删除"
    const val TEXT_CANCEL: String = "取消"
    const val TEXT_DELETED: String = "已删除"
    const val TEXT_THIS_WEEK_SAVED: String = "已调整本周"
    const val TEXT_WEEK_UNSET: String = "未设置周次"

    /** 「放弃修改」确认（00 §8 要求补齐的脏标志分支，文案为本任务新增）。 */
    const val TEXT_DISCARD_TITLE: String = "放弃修改？"
    const val TEXT_DISCARD_BODY: String = "备注尚未保存，返回后将不会保留。"
    const val TEXT_DISCARD_CONFIRM: String = "放弃"
    const val TEXT_DISCARD_CANCEL: String = "继续编辑"

    /** 「放弃修改」对话框的取消按钮文字（12 语义：回到浮层继续编辑）。 */
    const val TEXT_DISCARD_CANCEL_EDIT: String = "继续编辑"

    /** 「当前周读不到」的阻断提示（12 §7 要求的保护，文案为本任务新增）。 */
    const val TEXT_WEEK_UNKNOWN_BLOCK: String = "读不到当前周，已取消操作"

    /** 备注长度上限（12 §3.1 第 11 条：200 字，超出直接拒绝新输入）。 */
    const val MAX_NOTE_LENGTH: Int = 200

    /** 待命态转拖拽的位移阈值（12 §9.8：8dp）。 */
    const val STANDBY_DRAG_THRESHOLD_DP: Float = 8f

    /**
     * 作用范围（12 §1 术语表：只有两个取值）。
     *
     * [wire] 是进路由的字符串取值（12 §6.4：作用范围必须原样传下去）。
     * 空串的含义由 [fromWire] 定义：**不是从浮层进来的入口 → 按所有周处理**（12 §9.2）。
     *
     * ## 为什么是驼峰 `thisWeek` / `allWeeks`（D8 修复）
     *
     * 原先这里写的是下划线 `this_week` / `all_weeks`，而下游认的是驼峰：
     * - `ui/screens/course/logic/CourseLogic.kt` 的 `Scope.THIS_WEEK = "thisWeek"`
     * - `ui/nav/ParamMap.kt` 的 `SCOPES = setOf("thisWeek", "allWeeks")`
     * - `docs/13_课程编辑.md` §1.2 的取值规则表写的也是 `thisWeek` / `allWeeks`
     *
     * 于是浮层把 `"this_week"` 塞进路由，`Scope.resolve` 拿它跟 `"thisWeek"` 比，
     * **永远不等、恒落 `allWeeks`** —— 用户选「仅本周」改一次节次，整学期那门课都被改了
     * （正是 12 §9.2 明令禁止的反例）。
     *
     * 现在**三处统一为驼峰**，并由 `CourseScopeAlignmentTest` 断言钉住，防止再次漂移。
     * 已核实该字面量**没有任何持久化**（DB 列 / SharedPreferences / 备份 JSON / 导出 CSV 均无），
     * 所以改值不会让老数据读不出来。
     */
    enum class Scope(val wire: String) {
        THIS_WEEK("thisWeek"),
        ALL_WEEKS("allWeeks"),
        ;

        companion object {
            fun fromWire(raw: String?): Scope = when (raw?.trim()) {
                THIS_WEEK.wire -> THIS_WEEK
                ALL_WEEKS.wire -> ALL_WEEKS
                // 空串 / 未知值：不是从浮层进来的入口（课程清单页、通知深链），按所有周
                else -> ALL_WEEKS
            }
        }
    }

    /** 浮层每次打开都重置为「仅本周」（12 §4.1、§5：防止上次选了所有周误删整学期）。 */
    fun defaultScope(): Scope = Scope.THIS_WEEK

    /** 节次值文案：`第 {起}-{止} 节 · {起时刻} – {止时刻}`（12 §3.4）。 */
    fun periodText(
        startPeriod: Int,
        endPeriod: Int,
        table: List<PeriodTime>,
        periodMinutes: Int = PeriodMath.FALLBACK_PERIOD_MINUTES,
        breakMinutes: Int = PeriodMath.FALLBACK_BREAK_MINUTES,
    ): String = PeriodMath.periodRangeText(
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        table = table,
        periodMinutes = periodMinutes,
        breakMinutes = breakMinutes,
    )

    /**
     * 信息行是否渲染（12 §2.3 第 5、6 条 / §4.1）：
     * 值缺失或全空白时**整行不渲染**，不留空行、不显示占位文案。
     */
    fun shouldShowRow(value: String?): Boolean = !value.isNullOrBlank()

    /** 删除确认标题（12 §3.4：课程名原样嵌入）。 */
    fun deleteConfirmTitle(courseName: String): String = "删除「$courseName」？"

    /** 删除确认正文，随作用范围变化（12 §3.3 逐字）。 */
    fun deleteConfirmBody(scope: Scope): String = when (scope) {
        Scope.ALL_WEEKS -> "所有周次的这门课都会被删除，不可撤销。"
        Scope.THIS_WEEK -> "删除后本周该课将不再显示，其他周次不受影响。"
    }

    // ═══ 必须补齐①：同目的地单实例保护（12 §9.4）═════════════════════════

    /**
     * 是否允许导航到课程编辑页。
     *
     * 12 §9.4 原文：连点两次「编辑」会在返回栈里压两层同一个编辑页，
     * 返回时要按两次才回到课表。因此这里**双重保护**：
     * 1. 该目的地已在返回栈上 → 拦截；
     * 2. 上一次导航还在飞（同一帧内连点）→ 拦截。
     */
    fun shouldNavigateToEdit(
        alreadyOnBackStack: Boolean,
        navigationInFlight: Boolean,
    ): Boolean = !alreadyOnBackStack && !navigationInFlight

    /** 复制通道同样受单实例保护（12 §9.4 明写这两处原本都没有保护）。 */
    fun shouldNavigateToCopy(
        alreadyOnBackStack: Boolean,
        navigationInFlight: Boolean,
    ): Boolean = !alreadyOnBackStack && !navigationInFlight

    /** 单实例键：路由身份 + 课程 id + 模式。同键视为「同一目的地」。 */
    fun singleInstanceKey(routeName: String, courseId: Long, mode: String): String =
        "$routeName|$courseId|$mode"

    /** 当前栈顶键与将要压入的键相同 → 判为重复目的地，不再压栈。 */
    fun isDuplicateDestination(currentKey: String?, incomingKey: String): Boolean =
        currentKey != null && currentKey == incomingKey

    // ═══ 必须补齐②：「未保存备注」脏标志（12 §9.3）═══════════════════════

    /**
     * 备注是否有未保存改动。
     *
     * 12 §9.3 原文：备注只在失焦时保存，浮层没有任何「脏」标志，所以「未修改」与
     * 「已修改」两个分支表现得一模一样。这里把两边都 trim 后比较：
     * `null` 与空白串等价（视为未填），避免「打开是 null、失焦后变空串」被误判成改动。
     */
    fun isNoteDirty(original: String?, current: String?): Boolean =
        (original ?: "").trim() != (current ?: "").trim()

    /**
     * 按返回键时是否需要先弹「放弃修改」确认。
     *
     * 未修改 → 直接关闭（12 §9.3 分支一）；已修改 → 先确认（分支二，源码未实现，本任务补齐）。
     */
    fun backKeyNeedsConfirm(noteDirty: Boolean): Boolean = noteDirty

    /**
     * 删除确认对话框在上面时，返回键**先关对话框**，不关浮层（12 §3.3 第 6 行：
     * 「系统返回键：关闭对话框，不执行删除」）。
     */
    fun backKeyClosesDialogFirst(deleteConfirmVisible: Boolean): Boolean = deleteConfirmVisible

    /** 备注长度是否可接受（12 §3.1 第 11 条：超过 200 字后新输入**不生效**，不是提示）。 */
    fun isNoteLengthAllowed(text: String): Boolean = text.codePointLength() <= MAX_NOTE_LENGTH

    /**
     * 接受一次备注输入：整体超长时**丢弃这次新输入、保留原内容**。
     *
     * 不是静默截断（那样用户看到的是「打了没反应」中的「字被吃掉」，与「打了没反应」
     * 两种体验都不好，但 12 §7 明确要求「不要改成静默截断」）。
     */
    fun acceptNoteInput(existing: String, incoming: String): String =
        if (isNoteLengthAllowed(incoming)) incoming else existing

    /** 按码点算长度（中文与 emoji 都按 1 个字计）。 */
    private fun String.codePointLength(): Int = codePointCount(0, length)

    // ═══ 删除二次确认（12 §5、§3.3）══════════════════════════════════════

    /** 待确认的删除请求：课程 id + 课程名 + **点删除那一刻定版**的作用范围。 */
    data class PendingDelete(
        val courseId: Long,
        val courseName: String,
        val scope: Scope,
    )

    /**
     * 消费待确认记录：返回非 null 才真的执行删除，并把记录清空。
     *
     * 12 §5 原文：连点两次「删除」——第二次待确认记录已空，请求被丢弃，不会删两次。
     */
    fun consumeDeleteConfirm(pending: PendingDelete?): PendingDelete? = pending

    /** 点删除图标那一刻把作用范围定版，之后改分段不影响已达成的请求（12 §3.3 末段）。 */
    fun freezeScopeOnDeleteRequest(scope: Scope): Scope = scope

    /**
     * 12 §7 的保护：作用范围 = 仅本周，但当前周读不到（0 / 非法）时**不得执行**，
     * 更不得回落成「按所有周删除」——那会误删整学期。
     */
    fun deleteBlockedByMissingWeek(scope: Scope, currentWeek: Int): Boolean =
        scope == Scope.THIS_WEEK && currentWeek <= 0

    // ═══ 浮层开关判定 ════════════════════════════════════════════════════

    /**
     * 浮层是否保持打开（12 §4.1「关闭」态）：
     * 记录的课程 id 为空，或该 id 在当前周的课程块列表里找不到 → 浮层立即消失。
     */
    fun sheetStaysOpen(detailCourseId: Long, currentWeekCourseIds: List<Long>): Boolean =
        detailCourseId > 0L && currentWeekCourseIds.contains(detailCourseId)

    /**
     * 是否允许打开详情浮层（12 §5 / §9.7 / §9.8）。
     *
     * - **非本周课程块的淡化只表达语义，不是禁用**（12 §9.7）：基准周内恒可点；
     * - 邻周幽灵屏的块点击**只切周、不开浮层**（避免浮层盖住没播完的换周动画）；
     * - 画面还在动（手势 / 惯性 / 吸附）或拖拽中 → 一律丢弃（10 §9 第 22 条）。
     */
    fun canOpenSheet(
        isGhostPane: Boolean,
        gestureInProgress: Boolean,
        dragging: Boolean,
    ): Boolean {
        // 「视图周是否等于系统本周」**刻意不参与判定**：非本周的课程块淡化只表达语义，
        // 不是禁用（12 §9.7 硬约束）。因此该参数根本不需要传进来。
        if (isGhostPane) return false
        if (gestureInProgress) return false
        if (dragging) return false
        return true
    }

    /** 长按成立**不**直接开浮层（12 §9.8：必须等抬手）。恒 false。 */
    fun longPressOpensSheetImmediately(): Boolean = false

    /** 待命态抬手：未移动（< 8dp）才开浮层；移动 ≥ 8dp 转拖拽。 */
    fun standbyReleaseOpensSheet(movedDp: Float): Boolean =
        movedDp < STANDBY_DRAG_THRESHOLD_DP
}
