package com.workspace.timetable.ui.screens.timetable.gesture

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import com.workspace.timetable.ui.screens.timetable.state.CourseTableState

/**
 * 课表页横向换周手势（11 号文档）。
 *
 * 结构严格按 11 §2.1 的三件套：
 * 1. **按下观察器**（`awaitFirstDown(pass = PointerEventPass.Initial)`）——只读不消费，
 *    用于「按下这一帧就掐掉惯性」（11 §2.4 状态 2）；
 * 2. **主拖动手势**——消费事件，内部分成横/纵两轴（11 §2.2）；
 * 3. 纵向滚动容器不参与手势竞争。
 *
 * 关键约束（逐条对应 11 号文档）：
 * - 死区取系统 `touchSlop`，**不是自定 dp 常量**（11 §2.2 第 1 条）；
 * - 跟手 **1:1，无阻尼**（11 §3.1）；
 * - 位移**不归零**，下次手势在其上继续累积（11 号文档开篇）；
 * - 松手走真出界判定，界内保留位置（11 §5.2 / §10.9）；
 * - 只有**所有**手指抬起才释放独占权（11 §2.5）。
 */
@Composable
fun rememberTimetableGestures(state: CourseTableState): TimetableGestureHandler {
    val slop = LocalViewConfiguration.current.touchSlop
    return remember(state, slop) { TimetableGestureHandler(state, slop) }
}

/** 手势处理器：把 pointer 事件翻译成 [CourseTableState] 上的位移与周次变更。 */
class TimetableGestureHandler(
    private val state: CourseTableState,
    private val touchSlopPx: Float,
) {
    /** 当前独占轴（11 §2.5：一旦独占不可被夺走）。 */
    var heldAxis: GestureArbitration.Axis = GestureArbitration.Axis.NONE
        private set

    /** 本段手势的累计位移（用于方向判定与速度平均）。 */
    private var accumulatedX = 0f
    private var accumulatedY = 0f

    /** 「已过死区」标记：不在手势内撤销，只有全部手指抬起才清（11 §2.2 末段）。 */
    private var passedSlop = false

    /** 速度采样：上一帧时间与位移。 */
    private var lastFrameNanos = 0L
    private var lastFrameAmount = 0f
    private var segmentStartNanos = 0L

    /**
     * 捏合（D68）：上一帧两指间距（px）。0 = 尚未开始，下一帧只记基准不缩放。
     *
     * 必须逐帧**重算**而不是累乘：累乘会累积浮点误差，捏合几百帧后倍率漂移。
     * 正确做法是记「起始倍率 + 当前间距 / 起始间距」。
     */
    private var pinchLastSpanPx = 0f

    /** 捏合起始时的行高倍率（本段手势内不变）。 */
    private var pinchStartScale = 1f

    /** 本段手势内是否出现过捏合（`05 §5` 第 3 条：出现过就不给惯性）。 */
    private var pinchHappened = false

    /** 最近一次捏合结束时刻（ms），用于 [GestureArbitration.PINCH_LOCK_MS] 锁定。 */
    private var pinchEndedAtMs = 0L

    /**
     * 按下：掐断在跑的惯性 / 收尾动画（11 §2.4 状态 2）。
     *
     * 判据是「上一帧没按、这一帧按了」——第二根手指落下不算重新按下（11 §2.5），
     * 该判定由调用方用 [onPointerCountChanged] 维护。
     */
    fun onDown() {
        state.stopInertia()
        // D68：新一段手势开始，捏合基准必须清掉。
        // 不清会让「上一段手指的间距」被当成这一段的基准，第一帧倍数就乱。
        pinchLastSpanPx = 0f
        pinchHappened = false
    }

    /** 指针数变化：只有全部抬起才释放独占权（11 §2.5）。 */
    fun onPointerCountChanged(remaining: Int) {
        if (GestureArbitration.releaseOnlyWhenAllPointersUp(remaining)) {
            heldAxis = GestureArbitration.Axis.NONE
            passedSlop = false
            accumulatedX = 0f
            accumulatedY = 0f
        }
    }

    /**
     * 捏合（D68）：两指间距变化 → 行高倍率。
     *
     * ## 三条硬约束（逐条对应文档）
     *
     * 1. **死区**：单帧缩放倍数偏离 1 小于 0.008 视为噪声，不生效（`04 §6.3`）。
     * 2. **捏合期间锁定横移**：一旦捏合取得独占权，横向位移整段让路
     *    （`05 §5` 第 3 条「缩放期间锁定横移（只缩放）」）。
     *    否则两指捏合时手指的轻微平移会让整周横飞。
     * 3. **捏合只在无人持锁时才能开始**（[GestureArbitration.canStartPinch]）：
     *    横滑已独占时第二根手指落下，捏合不生效（`11 §2.5`）。
     *
     * @param spanPx 本帧两指间距（px）
     * @param nowMs 本帧时刻（ms）
     */
    fun onPinch(spanPx: Float, nowMs: Long) {
        if (GestureArbitration.gridGestureYields(state.courseDragActive)) return
        if (spanPx <= 0f || !spanPx.isFinite()) return

        // 第一帧只记基准：没有上一帧间距就算不出倍数
        if (pinchLastSpanPx <= 0f) {
            if (!GestureArbitration.canStartPinch(heldAxis)) return
            pinchLastSpanPx = spanPx
            pinchStartScale = state.pinchedRowScale
            pinchHappened = true
            heldAxis = GestureArbitration.Axis.PINCH
            // 捏合一成立就掐掉在跑的惯性/收尾动画，否则画面会一边滑一边缩
            state.stopInertia()
            return
        }

        val frameScale = spanPx / pinchLastSpanPx
        pinchLastSpanPx = spanPx

        // 已持捏合锁才继续；被横滑/竖向持有则整段让路
        if (heldAxis != GestureArbitration.Axis.PINCH) {
            if (!GestureArbitration.canStartPinch(heldAxis)) return
            if (!GestureArbitration.isPinchEffective(frameScale)) return
            heldAxis = GestureArbitration.Axis.PINCH
            pinchStartScale = state.pinchedRowScale
            pinchHappened = true
            state.stopInertia()
            return
        }

        if (!GestureArbitration.isPinchEffective(frameScale)) return
        // 逐帧重算（见 pinchLastSpanPx 的注释），不是累乘
        val target = pinchStartScale * frameScale
        state.applyPinch(target)
        // 夹取后再校准基准：到顶/到底时继续捏合不该攒着，松手回弹会显得「欠帐」
        pinchStartScale = state.pinchedRowScale
    }

    /** 捏合结束：记锁定时刻，`05 §5` 第 3 条要求此后 100ms 内不响应单指横移。 */
    private fun endPinchIfAny(nowMs: Long) {
        if (heldAxis == GestureArbitration.Axis.PINCH) {
            pinchEndedAtMs = nowMs
            heldAxis = GestureArbitration.Axis.NONE
        }
        pinchLastSpanPx = 0f
    }

    /**
     * 是否处于「捏合刚结束的锁定窗口」内（[GestureArbitration.PINCH_LOCK_MS]）。
     *
     * 目的：捏完松手时两指抬起有先后，会算出一个荒谬的横移速度把画面甩出去
     * （`30 §9` 第 31 条同源问题）。这里直接不给横移。
     */
    private fun pinchLocked(nowMs: Long): Boolean =
        pinchEndedAtMs > 0L && nowMs - pinchEndedAtMs < GestureArbitration.PINCH_LOCK_MS

    fun onDrag(dx: Float, dy: Float, nowNanos: Long) {
        // 课块处于非空闲态时网格手势整段让路（11 §2.2 第 3 条）
        if (GestureArbitration.gridGestureYields(state.courseDragActive)) return

        // D68：捏合持锁期间整段只缩放、不横移（05 §5 第 3 条「缩放期间锁定横移」）。
        // 捏合刚结束的 100ms 内也不横移 —— 两指抬起有先后会算出荒谬速度，
        // 表现为「捏完松手画面横向飞出去一段」（同 30 §9 第 31 条的坑）。
        if (heldAxis == GestureArbitration.Axis.PINCH) return
        if (pinchLocked(nowNanos / 1_000_000L)) return

        accumulatedX += dx
        accumulatedY += dy

        if (heldAxis == GestureArbitration.Axis.NONE) {
            val axis = GestureArbitration.decideAxis(accumulatedX, accumulatedY, touchSlopPx)
            if (axis == GestureArbitration.Axis.NONE) return
            if (!GestureArbitration.canTakeOver(heldAxis, axis, state.axesMode)) return
            heldAxis = axis
            passedSlop = true
        }

        if (heldAxis != GestureArbitration.Axis.HORIZONTAL) return

        // 1:1 跟手（11 §3.1：不得乘任何阻尼系数）
        state.dragBy(dx)

        // 速度采样：记录末帧增量与整段起止
        if (segmentStartNanos == 0L) segmentStartNanos = nowNanos
        lastFrameNanos = nowNanos
        lastFrameAmount = dx
    }

    /**
     * 抬手：算速度 → 真出界判定 → 惯性 / 回弹 / 界内保留（11 §4 / §5）。
     */
    fun onUp(nowNanos: Long) {
        // D68：本段手势出现过捏合 → 结束捏合、**不给惯性**（05 §5 第 3 条
        // 「本次手势出现过捏合则不给惯性」）。
        //
        // 理由同 30 §9 第 31 条：两指先后抬起会算出一个荒谬的横移速度，
        // 真给惯性的话画面会被甩到很远的周。缩放本身已经落地，不需要收尾动画。
        val wasPinch = pinchHappened || heldAxis == GestureArbitration.Axis.PINCH
        endPinchIfAny(nowNanos / 1_000_000L)
        if (wasPinch) {
            pinchHappened = false
            accumulatedX = 0f
            accumulatedY = 0f
            segmentStartNanos = 0L
            lastFrameNanos = 0L
            lastFrameAmount = 0f
            heldAxis = GestureArbitration.Axis.NONE
            passedSlop = false
            return
        }

        if (heldAxis != GestureArbitration.Axis.HORIZONTAL) {
            onPointerCountChanged(0)
            return
        }
        val lastDtMs = if (lastFrameNanos > 0L) {
            (nowNanos - lastFrameNanos) / 1_000_000f
        } else {
            WeekPagerMath.SPEED_DT_MIN_MS
        }
        val spanMs = if (segmentStartNanos > 0L) {
            (nowNanos - segmentStartNanos) / 1_000_000f
        } else {
            lastDtMs
        }
        val speed = WeekPagerMath.releaseSpeedPxS(
            lastFrameAmountPx = lastFrameAmount,
            lastFrameDtMs = lastDtMs,
            dragDxPx = accumulatedX,
            spanMs = spanMs,
        )

        // 真出界 → 回弹到 0（11 §5.2）
        val needsSpring = state.releaseDrag(speed)
        if (needsSpring) {
            state.startSpringBack()
        } else if (WeekPagerMath.shouldFling(speed)) {
            // 界内且过起滑门槛 → 惯性（预算层由 state 内部夹取）
            state.startFling(speed)
        }

        accumulatedX = 0f
        accumulatedY = 0f
        segmentStartNanos = 0L
        lastFrameNanos = 0L
        lastFrameAmount = 0f
        heldAxis = GestureArbitration.Axis.NONE
        passedSlop = false
    }

    /** 取消（系统下发 cancel / 父容器夺走）：静默保留位移，不回弹（11 §2.5）。 */
    fun onCancel() {
        state.cancelGestureSilently()
        accumulatedX = 0f
        accumulatedY = 0f
        segmentStartNanos = 0L
        lastFrameNanos = 0L
        lastFrameAmount = 0f
        heldAxis = GestureArbitration.Axis.NONE
        passedSlop = false
    }
}

/**
 * 把横向换周手势挂到网格上。
 *
 * 只挂**横向**：纵向滚动交给 `verticalScroll` 容器，两者不竞争
 * （11 §2.5「父容器滚动竞争」：本页手势自行分发）。
 */
fun Modifier.timetableWeekGestures(handler: TimetableGestureHandler): Modifier = composed {
    val current = rememberUpdatedState(handler)
    pointerInput(handler) {
        awaitEachGesture {
            // 1) 按下观察器：Initial 阶段只读、不消费（11 §2.1 顺序第 1）
            val down = awaitFirstDown(requireUnconsumed = false)
            current.value.onDown()
            var pointerCount = 1
            var lastX = down.position.x
            var lastY = down.position.y

            while (true) {
                val event = awaitPointerEvent()
                val pressed = event.changes.filter { it.pressed }
                // ⚠ **抬手必须先于「指针数变化」处理**（D37 修复）。
                //
                // 修复前这里是「先 onPointerCountChanged(0) 再 onUp()」：
                // `onPointerCountChanged(0)` 内部会把 `heldAxis` 复位成 NONE，
                // 于是紧接着的 `onUp()` 一进门就命中 `heldAxis != HORIZONTAL` 的早退分支，
                // **`releaseDrag / startFling / startSpringBack` 一次都没有执行过**。
                //
                // 后果（D37 实测）：拖动本身有效（`dragBy` 边拖边重锚，周号会跟着走），
                // 但松手后既不做整周归一化、也不播弹簧、也不起惯性 ——
                // 手指停在哪就永久停在哪，最多停在 15% 屏宽的越界上限上。
                // 用户看到的就是「拖到一半松手，画面卡在半个格子上不动」。
                if (pressed.isEmpty()) {
                    current.value.onUp(event.changes.firstOrNull()?.uptimeMillis?.times(1_000_000) ?: 0L)
                    break
                }
                if (pressed.size != pointerCount) {
                    pointerCount = pressed.size
                    current.value.onPointerCountChanged(pointerCount)
                }

                // ── D68：两根及以上手指 → 走捏合，不算横移 ──────────────
                //
                // 修复前这里**无条件**取 `pressed.first()` 算 `dx/dy` 并喂给
                // `onDrag`。两指捏合时：
                // 1. 第一根手指的位移被当成横移，画面跟着手指滑；
                // 2. 两指间距变化（真正的缩放意图）**完全没人读**；
                // 3. 松手时按单指末帧位移算速度 → 横飞。
                //
                // 后果就是「双指捏合课表毫无反应，只会乱横移一下」。
                // 捏合的行高倍率因此从来没变过（`pinchedRowScale` 零写入）。
                if (pressed.size >= 2) {
                    val a = pressed[0].position
                    val b = pressed[1].position
                    val span = kotlin.math.hypot((b.x - a.x).toDouble(), (b.y - a.y).toDouble()).toFloat()
                    current.value.onPinch(span, pressed[0].uptimeMillis)
                    // 捏合已持锁时消费事件，避免父容器滚动容器抢走
                    if (current.value.heldAxis == GestureArbitration.Axis.PINCH) {
                        pressed.forEach { it.consume() }
                    }
                    // 重置单指的上一帧位置：否则捏合结束后第一帧的 dx 是
                    // 「捏合期间的累计位移」，会突然横移一大段
                    lastX = pressed.first().position.x
                    lastY = pressed.first().position.y
                    continue
                }

                val change = pressed.first()
                val dx = change.position.x - lastX
                val dy = change.position.y - lastY
                lastX = change.position.x
                lastY = change.position.y
                current.value.onDrag(dx, dy, change.uptimeMillis * 1_000_000L)
                // 横向已独占才消费事件，纵向交回滚动容器
                if (current.value.heldAxis == GestureArbitration.Axis.HORIZONTAL) {
                    change.consume()
                }
            }
        }
    }
}
