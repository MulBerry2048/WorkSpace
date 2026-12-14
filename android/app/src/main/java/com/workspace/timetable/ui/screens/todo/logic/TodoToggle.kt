package com.workspace.timetable.ui.screens.todo.logic

/**
 * 勾选 / 撤销 / 提示条的时序状态机。
 *
 * 依据 30_待办页.md §4「状态定义」、§5 交互表与第 9 节第 45–48 条：
 * - 勾选先改界面再落库（**乐观更新**），落库预算 500ms
 * - 勾选渲染读「待确认值」**优先于**库里的值，否则会出现「翻转 → 翻回 → 再翻转」的三帧闪动
 * - 连点两次都各自提交一次目标值，以最后一次为准；不排队、不合并；写库失败仍按失败回滚
 * - 撤销提示条的计时键用**自增序号**，不得用文案（连续删两条文案相同，用文案会让第二条的窗口被截短）
 * - 提示条时长由「是否失败」事实位决定（失败 3 秒、撤销 5 秒），**不得靠文案判断**
 */
object TodoToggle {

    /** 勾选落库预算。 */
    const val WRITE_BUDGET_MS: Long = 500L

    /** 撤销提示条时长 5 秒。 */
    const val UNDO_DURATION_MS: Long = 5_000L

    /** 失败提示条时长 3 秒。 */
    const val FAILURE_DURATION_MS: Long = 3_000L

    /**
     * 计算某一行该渲染成什么完成态：
     * 待确认值优先于库里的值。
     *
     * @param pending 该行待确认的目标值（未确认时为 null）
     * @param stored 库里当前的值
     */
    fun effectiveDone(pending: Boolean?, stored: Boolean): Boolean = pending ?: stored

    /**
     * 一次勾选点击的目标值：按「当前渲染出来的值」取反
     * （连点时第二次点的是第一次乐观值取反，因此最终状态等于最后一次点击的目标值）。
     */
    fun nextTarget(currentRenderedDone: Boolean): Boolean = !currentRenderedDone

    /** 提示条类型：时长由事实位决定，不由文案决定。 */
    enum class ToastKind { UNDO, FAILURE }

    fun toastDurationMs(kind: ToastKind): Long = when (kind) {
        ToastKind.UNDO -> UNDO_DURATION_MS
        ToastKind.FAILURE -> FAILURE_DURATION_MS
    }

    /** 提示条文案（撤销 / 失败各自固定）。 */
    fun toastText(kind: ToastKind): String = when (kind) {
        ToastKind.UNDO -> "已删除 · 撤销"
        ToastKind.FAILURE -> "保存失败，请重试"
    }
}

/**
 * 撤销提示条的序号计时键。
 *
 * 第 9 节第 45 条：连续删两条时，两条各自获得完整的 5 秒撤销窗口，
 * 第二条不被第一条剩余时间截短。
 */
class UndoTicketTracker {

    private var nextSeq: Long = 0L

    /** 当前在显示的提示条（序号 + 目标 id + 是否删除）。 */
    private var current: Ticket? = null

    data class Ticket(val seq: Long, val todoId: Long)

    /** 发一张新的撤销单（序号自增，旧单作废）。 */
    fun issue(todoId: Long): Ticket {
        nextSeq += 1
        val ticket = Ticket(nextSeq, todoId)
        current = ticket
        return ticket
    }

    /** 当前显示的单；已消费则为 null。 */
    fun peek(): Ticket? = current

    /**
     * 到点检查：只有**当前这张单**到点才结束窗口；
     * 传入旧单（序号不匹配）不做任何事。
     */
    fun expire(seq: Long): Ticket? {
        val active = current ?: return null
        if (active.seq != seq) return null
        current = null
        return active
    }

    /** 点「撤销」：只有当前这张单能撤销。 */
    fun consume(seq: Long): Ticket? = expire(seq)

    /** 清空（页面退出）。 */
    fun clear() {
        current = null
    }
}

/**
 * 底部导航「待办」角标口径。
 *
 * 依据 00_索引.md §8（硬指令：「底栏待办角标 = 未完成**且已逾期**的条数」）
 * 与 02_信息架构与导航.md §2.4、30_待办页.md §6.2：
 * - 角标**不是本页视图的条目数**，而是全局「未完成且所属日期 ≤ 今天」的待办条数（含逾期）
 * - 由 Shell 每分钟对一次日期后重查；本页负责把这个数**能算出来并暴露在 State 上**
 * - 只有待办页签有角标，其余三个页签没有语义明确的待处理数
 */
object TodoBadge {

    /**
     * 单条待办是否计入角标：未完成 + 未软删 + 所属日期 ≤ 今天。
     *
     * @param ownerDate 所属日期 `yyyy-MM-dd`
     * @param today 今天 `yyyy-MM-dd`
     */
    fun counts(todo: AgendaItem.TodoRow, deleted: Boolean, ownerDate: String, today: String): Boolean {
        if (todo.done) return false
        if (deleted) return false
        // 字符串比较对零填充的 yyyy-MM-dd 恰好等于日期序；非法值不计入
        val owner = TodoViewDate.parse(ownerDate) ?: return false
        val now = TodoViewDate.parse(today) ?: return false
        return !owner.isAfter(now)
    }

    /** 汇总条数。 */
    fun count(
        todos: List<AgendaItem.TodoRow>,
        ownerDateOf: (AgendaItem.TodoRow) -> String,
        today: String,
    ): Int = todos.count { counts(it, deleted = false, ownerDate = ownerDateOf(it), today = today) }

    /** 角标为 0 时不画（02 §2.4：宁可没有也不显示假 0）。 */
    fun shouldShow(count: Int): Boolean = count > 0
}
