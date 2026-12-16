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
     * 按下：掐断在跑的惯性 / 收尾动画（11 §2.4 状态 2）。
     *
     * 判据是「上一帧没按、这一帧按了」——第二根手指落下不算重新按下（11 §2.5），
     * 该判定由调用方用 [onPointerCountChanged] 维护。
     */
    fun onDown() {
        state.stopInertia()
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

    /** 拖动（单帧增量）。 */
    fun onDrag(dx: Float, dy: Float, nowNanos: Long) {
        // 课块处于非空闲态时网格手势整段让路（11 §2.2 第 3 条）
        if (GestureArbitration.gridGestureYields(state.courseDragActive)) return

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
