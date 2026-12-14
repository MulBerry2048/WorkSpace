package com.workspace.timetable.ui.screens.timetable.gesture

import kotlin.math.abs
import kotlin.math.ln

/**
 * 周位移与惯性数学（11 号文档全量参数）。
 *
 * 本文件是**纯函数 + 不可变值**：不引用 Compose、不引用令牌、不持有 Android 上下文。
 * 所有「屏」都以传入的 `pagePx`（一屏像素宽 = 七列区宽）为基准，**不用整屏宽**
 * （11 §7.1 与 10 §9 第 4 条：步距是七列区宽）。
 *
 * 覆盖：拖动 1:1 单侧夹、越界硬上限 15%、松手速度采样与三档惯性、预算层、
 * 重锚、真出界判据（1px 容差）、回弹参数。
 */
object WeekPagerMath {

    // ── 11 §7.1 核心手势参数 ────────────────────────────────────────────
    /** 越界硬上限占屏比例（11 §5.1 / §7.1：0.15）。 */
    const val OVERSCROLL_SCREEN_RATIO: Float = 0.15f

    /** 重锚线：位移走过多少屏触发「周号 ±1、位移 ∓ 一屏」（11 §7.1：1.0）。 */
    const val REANCHOR_SCREENS: Float = 1.0f

    /** 对齐容差 px（11 §5.2 / §7.1：1px，不是按屏宽比例）。 */
    const val ALIGN_TOLERANCE_PX: Float = 1f

    /** 残差容差（11 §7.3：1e-3 px）。 */
    const val RESIDUAL_EPS_PX: Float = 1e-3f

    // ── 11 §7.2 速度与惯性参数 ──────────────────────────────────────────
    /** 速度采样 dt 下限 ms（11 §4.1：16）。 */
    const val SPEED_DT_MIN_MS: Float = 16f

    /** 速度采样 dt 上限 ms（11 §4.1：200）。 */
    const val SPEED_DT_MAX_MS: Float = 200f

    /** 起滑门槛 px/s（11 §4.3：40）。 */
    const val FLING_START_PX_S: Float = 40f

    /** 惯性初速上限 px/s（11 §7.2：16000）。 */
    const val FLING_MAX_INITIAL_PX_S: Float = 16000f

    /** 滑行距离上限占比（11 §4.5：0.9 屏）。 */
    const val FLING_MAX_SCREENS: Float = 0.9f

    /** 惯性预算系数（11 §4.5：1.9）。 */
    const val FLING_BUDGET_FACTOR: Float = 1.9f

    /** 惯性预算下限占比（11 §4.5：0.15 屏）。 */
    const val FLING_BUDGET_MIN_SCREENS: Float = 0.15f

    /** 翻周判定门槛（11 §4.6：半屏 0.5）。 */
    const val WEEK_COMMIT_SCREENS: Float = 0.5f

    /** 归一化步数夹取（11 §7.2：round，夹 ±3）。 */
    const val NORMALIZE_MAX_STEPS: Int = 3

    // ── 11 §7.3 动画参数 ────────────────────────────────────────────────
    /** 回弹兜底超时 ms（11 §5.4：420）。 */
    const val SPRING_TIMEOUT_MS: Int = 420

    /** 回弹阻尼比（11 §5.4：0.9）。 */
    const val SPRING_DAMPING: Float = 0.9f

    /** 提交超时 ms（11 §6.4：400）。 */
    const val COMMIT_TIMEOUT_MS: Int = 400

    /** 惯性每帧 dt 夹取（11 §4.4：1~48 ms）。 */
    const val FRAME_DT_MIN_MS: Float = 1f
    const val FRAME_DT_MAX_MS: Float = 48f

    /**
     * 三档惯性参数（11 §4.2）。
     *
     * @param thresholdMaxPxS 进入本档的上界（不含）；快档传 null 表示无上界。
     */
    data class FlingTier(
        val name: String,
        val thresholdMinPxS: Float,
        val decayPerMs: Float,
        val stopPxS: Float,
    )

    val TIER_LIGHT = FlingTier("light", 0f, 0.9985f, 60f)
    val TIER_MEDIUM = FlingTier("medium", 1200f, 0.9980f, 80f)
    val TIER_FAST = FlingTier("fast", 4000f, 0.9975f, 100f)

    /** 按**原始抬手速度的绝对值**分档（11 §4.2：1200 / 4000 px/s 分界）。 */
    fun tierFor(speedPxS: Float): FlingTier {
        val v = abs(speedPxS)
        return when {
            v < TIER_MEDIUM.thresholdMinPxS -> TIER_LIGHT
            v < TIER_FAST.thresholdMinPxS -> TIER_MEDIUM
            else -> TIER_FAST
        }
    }

    /**
     * 单帧速度采样（11 §4.1）：`v = amount × 1000 / dt`，`dt` 夹在 16~200 ms。
     *
     * 下限 16 的理由：比这更密的只可能是注入或批处理产生的伪高速度。
     */
    fun sampleSpeedPxS(amountPx: Float, dtMs: Float): Float {
        val dt = dtMs.coerceIn(SPEED_DT_MIN_MS, SPEED_DT_MAX_MS)
        return amountPx * 1000f / dt
    }

    /**
     * 整段平均速度（11 §4.1）：`v_avg = dragDx × 1000 / spanMs`，`spanMs` 不小于 16 ms。
     */
    fun averageSpeedPxS(dragDxPx: Float, spanMs: Float): Float {
        val span = spanMs.coerceAtLeast(SPEED_DT_MIN_MS)
        return dragDxPx * 1000f / span
    }

    /**
     * 最终抬手速度取「末帧」与「整段平均」中绝对值更大的那个（11 §4.1 第 4 条）。
     *
     * 只取末帧会严重低估算速度（实测给 2500 px/s 的手势算出 258 px/s，低于起滑门槛）。
     */
    fun releaseSpeedPxS(
        lastFrameAmountPx: Float,
        lastFrameDtMs: Float,
        dragDxPx: Float,
        spanMs: Float,
    ): Float {
        val last = sampleSpeedPxS(lastFrameAmountPx, lastFrameDtMs)
        val avg = averageSpeedPxS(dragDxPx, spanMs)
        return if (abs(last) >= abs(avg)) last else avg
    }

    /**
     * 惯性预算（11 §4.5）：`clamp(|本次横向累计位移| × 1.9, 一屏 × 0.15, 一屏 × 0.9)`。
     *
     * 预算层是「小位移不得翻周」的唯一保证：65px 拖动时预算恒等于下限，
     * 总位移 65 + 145.5 ≈ 210 < 半屏 → 不翻周。
     */
    fun flingBudgetPx(dragDxPx: Float, pagePx: Float): Float {
        if (pagePx <= 0f) return 0f
        val raw = abs(dragDxPx) * FLING_BUDGET_FACTOR
        return raw.coerceIn(pagePx * FLING_BUDGET_MIN_SCREENS, pagePx * FLING_MAX_SCREENS)
    }

    /**
     * 由预算反解初速上限（11 §4.5 速度层）：`初速上限 = 预算 × 1000 × (−ln 衰减比例)`。
     *
     * 轻档反解：`873 × 1.5011 ≈ 1310.5 px/s`，必须高于轻档阈值 1200，否则轻档被削平。
     */
    fun maxInitialSpeedPxS(budgetPx: Float, tier: FlingTier): Float {
        if (budgetPx <= 0f) return 0f
        val factor = 1000f * (-ln(tier.decayPerMs.toDouble())).toFloat()
        return budgetPx * factor
    }

    /**
     * 自检常量：轻档的 `1000 × (−ln 0.9985)` 应为 1.5011（11 §10.8 数值自检）。
     */
    fun lightTierFactor(): Float =
        1000f * (-ln(TIER_LIGHT.decayPerMs.toDouble())).toFloat()

    /**
     * 惯性初速的最终取值（11 §4.2 / §4.5 / §7.2）：
     * 原始抬手速度 × 档位初速系数（三档均为 1.00），再依次受
     * 「16000 px/s 绝对上限」与「由预算反解的初速上限」夹取。
     */
    fun flingInitialSpeedPxS(
        releaseSpeedPxS: Float,
        budgetPx: Float,
        tier: FlingTier,
    ): Float {
        val absV = abs(releaseSpeedPxS)
        val withAbsolute = absV.coerceAtMost(FLING_MAX_INITIAL_PX_S)
        val withBudget = withAbsolute.coerceAtMost(maxInitialSpeedPxS(budgetPx, tier))
        return withBudget * (if (releaseSpeedPxS < 0f) -1f else 1f)
    }

    /** 是否进入惯性（11 §4.3：抬手速度绝对值 ≤ 40 px/s 时不进入）。 */
    fun shouldFling(releaseSpeedPxS: Float): Boolean =
        abs(releaseSpeedPxS) > FLING_START_PX_S

    /**
     * 惯性单帧推进（11 §4.4）：按 `dt` 次幂衰减，位移增量 = `v × dt / 1000`。
     *
     * **不得**把每毫秒衰减当成每帧衰减（那会甩出二十屏）。
     */
    fun advanceFling(
        speedPxS: Float,
        dtMs: Float,
        decayPerMs: Float,
    ): Pair<Float, Float> {
        val dt = dtMs.coerceIn(FRAME_DT_MIN_MS, FRAME_DT_MAX_MS)
        val decayed = speedPxS * Math.pow(decayPerMs.toDouble(), dt.toDouble()).toFloat()
        val deltaPx = decayed * dt / 1000f
        return decayed to deltaPx
    }

    /**
     * 拖动位移累加 + 分方向单侧夹（11 §5.1，硬约束）。
     *
     * 首周（落点周 ≤ 1）只压上界 `+0.15 屏`；末周（落点周 ≥ 总周数）只压下界 `−0.15 屏`；
     * **另一侧保持原值**。对称夹取会把另一侧的合法位移一并夹掉（一次跳变 359.9 px）。
     */
    fun clampDragTranslation(
        candidatePx: Float,
        dropWeek: Int,
        totalWeeks: Int,
        pagePx: Float,
    ): Float {
        if (pagePx <= 0f) return candidatePx
        val limit = pagePx * OVERSCROLL_SCREEN_RATIO
        val weeks = totalWeeks.coerceAtLeast(1)
        return when {
            dropWeek <= 1 -> candidatePx.coerceAtMost(limit)
            dropWeek >= weeks -> candidatePx.coerceAtLeast(-limit)
            else -> candidatePx
        }
    }

    /**
     * 「真出界」判据（11 §5.2，硬约束）。
     *
     * | 边界 | 真出界条件 |
     * |---|---|
     * | 首周（落点周 ≤ 1） | `tx > 0` **或**（速度 > 0 **且** `tx ≥ −1px`） |
     * | 末周（落点周 ≥ 总周数） | `tx < 0` **或**（速度 < 0 **且** `tx ≤ +1px`） |
     *
     * 1px 是**对齐容差**，不是按屏宽比例：明确跨到界内侧（首周 `tx < −1px`）时速度不再算数，
     * 位移在哪就停在哪（11 §10.9：不得把「速度朝外」单独当成出界）。
     */
    fun isTrulyOutOfBounds(
        translationPx: Float,
        releaseSpeedPxS: Float,
        dropWeek: Int,
        totalWeeks: Int,
    ): Boolean {
        val weeks = totalWeeks.coerceAtLeast(1)
        val tol = ALIGN_TOLERANCE_PX
        return when {
            dropWeek <= 1 ->
                translationPx > 0f ||
                    (releaseSpeedPxS > 0f && translationPx >= -tol)
            dropWeek >= weeks ->
                translationPx < 0f ||
                    (releaseSpeedPxS < 0f && translationPx <= tol)
            else -> false
        }
    }

    /**
     * 界内动量封口（11 §5.3 / §10.9）：只封**朝外那一半**动量，反向速度原样保留。
     *
     * @return 封口后的速度；界内且速度朝界内时原样返回。
     */
    fun sealOutwardMomentum(
        releaseSpeedPxS: Float,
        dropWeek: Int,
        totalWeeks: Int,
    ): Float {
        val weeks = totalWeeks.coerceAtLeast(1)
        return when {
            dropWeek <= 1 && releaseSpeedPxS > 0f -> 0f
            dropWeek >= weeks && releaseSpeedPxS < 0f -> 0f
            else -> releaseSpeedPxS
        }
    }

    /**
     * 对称取整：恰好 0.5 时**归零方向**（不翻）。
     *
     * 为什么不直接用 `Math.round`：`Math.round(0.5) = 1` 而 `Math.round(-0.5) = 0`，
     * 同一个「恰好半屏」在两侧一个翻、一个不翻。而 11 §4.6 明写
     * 「半屏是 round 的分界；**恰好半屏时归当前周（不翻）**」，
     * 且 11 §10.7 要求标题周号与位移同源派生——两侧判法不一致会让
     * 「向左滑半屏翻周、向右滑半屏不翻周」，标题与内容在临界点错开。
     * 因此这里统一成「半屏归当前周」，方向对称。
     */
    fun roundHalfTowardZero(x: Float): Int {
        if (!x.isFinite()) return 0
        val absX = abs(x)
        val floorInt = absX.toInt()
        val frac = absX - floorInt
        // 严格大于 0.5 才进位；等于 0.5（含浮点误差容差内）留在原地
        val rounded = if (frac > 0.5f + RESIDUAL_EPS_PX) floorInt + 1 else floorInt
        return if (x < 0f) -rounded else rounded
    }

    /**
     * 界内松手后的整周归一化（11 §4.7 / §6.3）。
     *
     * 整周部分记到周号上（周号 ∓1 与位移 ∓ 一屏同帧落地，**像素不移动**），
     * 剩余残差保留、且恒 ≤ 半屏。半屏是 `round` 的分界，恰好半屏时归当前周。
     *
     * 步数夹在 ±3（11 §7.2）。残差补步之后**必须重新夹一次**——否则「位移极大」
     * 时补步会把步数顶到 ±4 以上，越出文档给的夹取区间。
     *
     * @return 步数（正 = 周次增大，位移朝负方向走）+ 归一化后的残差位移
     */
    fun normalizeInBounds(
        translationPx: Float,
        pagePx: Float,
    ): Pair<Int, Float> {
        if (pagePx <= 0f) return 0 to translationPx
        if (!translationPx.isFinite()) return 0 to 0f
        // round(−tx / 一屏)：tx < 0（内容左移）→ 正步数（周次增大）
        var steps = roundHalfTowardZero(-translationPx / pagePx)
            .coerceIn(-NORMALIZE_MAX_STEPS, NORMALIZE_MAX_STEPS)
        var residual = translationPx + steps * pagePx
        // 残差再压到 ≤ 半屏，保证「连续多次拖动不累积」
        val half = pagePx * WEEK_COMMIT_SCREENS
        if (abs(residual) > half + RESIDUAL_EPS_PX) {
            val extra = roundHalfTowardZero(-residual / pagePx)
            val capped = (steps + extra).coerceIn(-NORMALIZE_MAX_STEPS, NORMALIZE_MAX_STEPS)
            steps = capped
            residual = translationPx + steps * pagePx
        }
        return steps to residual
    }

    /**
     * 拖动中的重锚（11 §7.1：重锚线 1.0 屏；11 §6.3：不播动画、同帧落地）。
     *
     * 走过一整屏就把整周部分记到周号上、位移减掉对应屏数，避免位移无限增长。
     */
    fun reanchorDuringDrag(
        translationPx: Float,
        pagePx: Float,
    ): Pair<Int, Float> {
        if (pagePx <= 0f) return 0 to translationPx
        if (!translationPx.isFinite()) return 0 to 0f
        // 向零截断（不满一屏不动，11 源码依据 WeekPager.kt:43-46）
        val steps = (-translationPx / pagePx).toInt()
        if (steps == 0) return 0 to translationPx
        return steps to (translationPx + steps * pagePx)
    }

    /**
     * 视觉周 = 同步基准周 + round(−位移 / 一屏)（11 源码依据 CourseTableScreen.kt:883-888）。
     *
     * **必须**用「手势同步维护的基准周」，不得用异步回传的当前周（11 §6.1、§10.6）。
     */
    fun visualWeek(
        syncBaseWeek: Int,
        translationPx: Float,
        pagePx: Float,
        totalWeeks: Int,
    ): Int {
        if (pagePx <= 0f) return syncBaseWeek
        if (!translationPx.isFinite()) return syncBaseWeek
        val steps = roundHalfTowardZero(-translationPx / pagePx)
        return (syncBaseWeek + steps).coerceIn(1, totalWeeks.coerceAtLeast(1))
    }

    /**
     * 某周相对基准周的槽位左缘（11 源码依据 WeekPager.kt:277-290）：
     * `delta × 七列区宽 + 已补偿位移`。
     *
     * 注意：传入的必须是**已补偿位移**，不得传原始位移（10 §9 第 2 条、11 §10.7）。
     */
    fun paneLeftPx(delta: Int, pagePx: Float, compensatedTranslationPx: Float): Float =
        delta * pagePx + compensatedTranslationPx
}
