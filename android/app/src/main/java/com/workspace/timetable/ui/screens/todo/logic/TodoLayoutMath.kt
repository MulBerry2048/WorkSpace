package com.workspace.timetable.ui.screens.todo.logic

/**
 * 待办页三块 / 两块布局的高度算法与分割条换算。
 *
 * 依据 30_待办页.md §2.1、§3.3 与第 9 节第 21、22 条：
 * - 三块布局（有当前事项卡）：可用高 = 屏高 − 分割条 A 16dp − 当前事项卡高 − 分割条 B 16dp；
 *   时间轴高 = 可用高 × 时间轴比例（夹在 200dp 与「可用高 − 120dp」之间）；列表高 = 可用高 − 时间轴高。
 * - 两块布局：列表高 = 可用高 × 比例 A（夹在 120dp 与「可用高 − 200dp」之间）；时间轴高 = 剩余。
 * - **硬约束：只能有一个自由量，列表必须是「剩余量」。** 若列表与时间轴各自按比例取绝对高，
 *   两者之和会大于屏高，外层容器按比例压缩，表现为「拖分割条没反应」。
 */
object TodoLayoutMath {

    /** 列表区下限（30 号文档 §2.1）。 */
    const val MIN_PANE_DP: Double = 120.0

    /** 时间轴区下限（30 号文档 §2.1）。 */
    const val MIN_TIMELINE_DP: Double = 200.0

    /** 分割条轨道高（§3.3）。 */
    const val SPLITTER_DP: Double = 16.0

    /** 三块布局里分割条 A + B 两条，共 32dp（§2.1）。 */
    const val TWO_SPLITTERS_DP: Double = 32.0

    /** 双击分割条 A 复位到 0.45（§3.3 与交互表）。 */
    const val DOUBLE_TAP_RATIO_A: Double = 0.45

    /** 双击分割条 B 复位到 0.65。 */
    const val DOUBLE_TAP_RATIO_B: Double = 0.65

    /** 两块布局比例 A 的默认值 0.55（§2.1）。 */
    const val DEFAULT_LIST_RATIO: Double = 0.55

    /** 三块布局时间轴占比默认 0.65（§2.1）。 */
    const val DEFAULT_TIMELINE_RATIO: Double = 0.65

    /** 两块布局比例 A 的夹取范围（§2.1：夹在 0.25 与 0.90 之间）。 */
    const val MIN_LIST_RATIO: Double = 0.25
    const val MAX_LIST_RATIO: Double = 0.90

    /** 越界后位移按手指 0.5 倍折算（§3.3）。 */
    const val OVER_DRAG_FACTOR: Double = 0.5

    /** 高度分配结果，两个字段之和恒等于 availableDp。 */
    data class Heights(val listDp: Double, val timelineDp: Double, val availableDp: Double)

    /**
     * 三块布局（区块 2 列表 + 区块 4 当前事项卡 + 区块 6 时间轴）。
     *
     * @param screenHeightDp 整屏可用高（已扣除状态栏安全区）
     * @param splittersDp 分割条 A + B 合计高，默认 32dp
     * @param currentCardDp 当前有事项卡高度（硬限 64dp；字体缩放 ≥1.25 时 88dp）
     * @param timelineRatio 时间轴占可用高的比例（用户拖动记忆值）
     */
    fun threeBlock(
        screenHeightDp: Double,
        splittersDp: Double = TWO_SPLITTERS_DP,
        currentCardDp: Double,
        timelineRatio: Double,
    ): Heights {
        val available = (screenHeightDp - splittersDp - currentCardDp).coerceAtLeast(0.0)
        val timelineUpper = (available - MIN_PANE_DP).coerceAtLeast(MIN_TIMELINE_DP)
        val timeline = (available * timelineRatio).coerceIn(MIN_TIMELINE_DP, timelineUpper)
        // 列表是剩余量：唯一自由量是时间轴
        return Heights(
            listDp = (available - timeline).coerceAtLeast(0.0),
            timelineDp = timeline,
            availableDp = available,
        )
    }

    /** 两块布局（无当前事项卡）。 */
    fun twoBlock(
        screenHeightDp: Double,
        splittersDp: Double = SPLITTER_DP,
        listRatio: Double,
    ): Heights {
        val available = (screenHeightDp - splittersDp).coerceAtLeast(0.0)
        val listUpper = (available - MIN_TIMELINE_DP).coerceAtLeast(MIN_PANE_DP)
        val list = (available * listRatio).coerceIn(MIN_PANE_DP, listUpper)
        return Heights(
            listDp = list,
            timelineDp = (available - list).coerceAtLeast(0.0),
            availableDp = available,
        )
    }

    /**
     * §3.3：有当前事项卡时，分割条 A 与 B 拖的是同一个量（时间轴占可用高的比例）。
     * 分割条 A 传「1 − 时间轴比例」，回调再换回，方向才与手指一致。
     */
    fun ratioForSplitterA(timelineRatio: Double): Double = 1.0 - timelineRatio

    fun timelineRatioFromSplitterA(splitterRatio: Double): Double = 1.0 - splitterRatio

    /** 分割条 B 直接传时间轴比例。 */
    fun ratioForSplitterB(timelineRatio: Double): Double = timelineRatio

    /** 比例夹取：三块布局的时间轴比例与两块布局的列表比例各自用不同区间。 */
    fun clampTimelineRatio(raw: Double): Double =
        if (raw.isNaN()) DEFAULT_TIMELINE_RATIO else raw.coerceIn(0.0, 1.0)

    fun clampListRatio(raw: Double): Double =
        if (raw.isNaN()) DEFAULT_LIST_RATIO else raw.coerceIn(MIN_LIST_RATIO, MAX_LIST_RATIO)

    /**
     * 三块布局里「分割条 A 的上区占比」的夹取区间。
     *
     * ## 为什么不能直接复用 [clampTimelineRatio] 的 0..1
     *
     * A 的上区占比 `= 1 − 时间轴占比`。它的可行范围由两条物理下限反向推出：
     * - 列表区 ≥ [MIN_PANE_DP]（120dp）→ 上区占比 ≥ `120 / available`
     * - 时间轴 ≥ [MIN_TIMELINE_DP]（200dp）→ 上区占比 ≤ `1 − 200 / available`
     *
     * 修复前用 `clampTimelineRatio`（0..1）去夹**上区占比**，等于允许
     * 「列表占比 1.0」，那会把时间轴压成 0——`threeBlock` 事后又会把它抬回 200dp，
     * 表现为「拖过头之后画面弹一下、拖到位却没到」。这里按 0.05 / 0.95 兜底夹，
     * 精确的 dp 下限仍由 `threeBlock` 的 `coerceIn` 负责（两处不冲突，取更严的那个）。
     */
    fun clampSplitterARatio(raw: Double): Double =
        if (raw.isNaN()) 1.0 - DEFAULT_TIMELINE_RATIO else raw.coerceIn(0.05, 0.95)

    /** 两块布局里「分割条 A = 列表占比」直接用 [clampListRatio] 的 0.25..0.90。 */

    /**
     * §3.3 越界折算：区内按手指 1:1 跟手；越过该区最小可缩高之后，
     * 超出部分按 0.5 倍折算。
     *
     * @param rawDelta 手指位移（正数=向下）
     * @param remainingPx 该方向剩余可缩高（到最小 120dp / 200dp 为止的余量）
     */
    fun overDragDelta(rawDelta: Double, remainingPx: Double): Double {
        if (rawDelta == 0.0) return 0.0
        val sign = if (rawDelta > 0) 1.0 else -1.0
        val magnitude = kotlin.math.abs(rawDelta)
        val free = kotlin.math.abs(remainingPx).coerceAtLeast(0.0)
        if (magnitude <= free) return rawDelta
        return sign * (free + (magnitude - free) * OVER_DRAG_FACTOR)
    }
}
