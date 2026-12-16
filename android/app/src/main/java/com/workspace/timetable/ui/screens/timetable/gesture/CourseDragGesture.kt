package com.workspace.timetable.ui.screens.timetable.gesture

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.workspace.timetable.domain.course.CourseDragMath
import com.workspace.timetable.ui.screens.timetable.state.CourseTableState
import kotlinx.coroutines.withTimeoutOrNull

/**
 * `F-04` 课块的三段手势：**长按待命 → 移动转拖拽 → 抬手落地**。
 *
 * ## 为什么不用 `combinedClickable(onLongClick = ...)`
 *
 * 系统的长按判定是 **500ms** 且**长按即刻回调**，无法表达「长按后抬手＝开详情、
 * 长按后移动＝拖拽」这个二选一（`F-04 §2 步骤 2` / `SM-01` P2→P4）。规格要求 400ms。
 *
 * ## 判定权威只在一处
 *
 * 三阶段判定全部委托 [CourseDragMath.Machine]（纯函数、有 JVM 单测），本文件只负责
 * 把四个指针事件（按下 / 时间到 / 移动 / 抬手）喂进去。原项目第 72 轮的教训：手势层
 * 另写一套判定，于是「斜着拖」在两套里判出不同结果，且单测测的是一个生产上从不执行的实现。
 *
 * ## 两个前置条件（缺一个拖拽就永远进不去）
 *
 * 1. **长按未满 400ms 时不消费事件**：横滑换周与竖滑滚动照常可用
 *    （`F-04 §7`：拖拽中才禁横滑，拖拽前不该禁）。
 * 2. **待命后抬手必须 consume**：不消费的话课块自己的 `clickable` 会把这次抬手
 *    当成一次点击，于是「长按后抬手」既走了 onDrop 又触发 onClick，详情弹层照样弹出来。
 */
internal suspend fun PointerInputScope.detectCourseDrag(
    armDelayMs: Long = CourseDragMath.ARM_DELAY_MS,
    onArmed: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDrop: () -> Unit,
    onCancel: () -> Unit,
    onArmedEnd: () -> Unit = {},
) {
    val thresholdPx = CourseDragMath.MOVE_THRESHOLD_DP.dp.toPx()
    val machine = CourseDragMath.Machine(armDelayMs = armDelayMs)

    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val downPos = down.position
        val downId = down.id
        machine.onDown()

        // ── 阶段 1：400ms 内抬手 / 位移超阈值都不算长按 → 让位给点击与横滑 ──
        val cancelled = withTimeoutOrNull(armDelayMs) {
            while (true) {
                val event = awaitPointerEvent()
                // **只认按下的那根手指**，找不到就跳过这一帧（不拿别人的坐标凑数）。
                // 原项目第 72 轮：fallback 取 `changes.first()` 会在多点触控 / 驱动重注册 id 时
                // 拿到另一根手指的坐标 → 把「已长按成立」误判成「位移超阈值」→ 手势被取消。
                val change = event.changes.firstOrNull { it.id == downId } ?: continue
                if (!change.pressed) return@withTimeoutOrNull true
                // 阈值用**直线距离**判「要不要让位」，与阶段 2 的「累加位移」是两个不同的判据：
                // 这里问的是「手指有没有明显离开」，累加位移会把来回抖动越积越大、误杀长按。
                if ((change.position - downPos).getDistance() > thresholdPx) {
                    return@withTimeoutOrNull true
                }
            }
            @Suppress("UNREACHABLE_CODE")
            false
        }
        // 超时（= null）才是长按成立
        if (cancelled != null) return@awaitEachGesture

        if (!machine.onLongPress(armDelayMs)) return@awaitEachGesture
        onArmed()

        // ── 阶段 2：待命后分两条路 —— 抬手（开详情）或移动（转拖拽）──
        var lastPos = downPos
        var accum = CourseDragMath.initialOffsetState(downPos.x, downPos.y)
        try {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == downId } ?: continue
                if (!change.pressed) {
                    // 待命态抬手必须 consume，否则同一次抬手又会被 clickable 当成点击
                    change.consume()
                    machine.onUp()
                    onDrop()
                    onArmedEnd()
                    return@awaitEachGesture
                }
                val delta = change.position - lastPos
                lastPos = change.position
                if (machine.phase == CourseDragMath.Phase.ARMED && machine.onMove(delta.x, delta.y)) {
                    onDragStart()
                }
                if (machine.phase == CourseDragMath.Phase.DRAGGING) {
                    // 跟手 + 坏帧剔除走纯函数（有单测），语义见 feedOffset 的 KDoc
                    accum = CourseDragMath.feedOffset(
                        state = accum,
                        x = change.position.x,
                        y = change.position.y,
                        downX = downPos.x,
                        downY = downPos.y,
                    )
                    onDrag(Offset(accum.outputX, accum.outputY))
                    change.consume()
                }
            }
        } catch (t: Throwable) {
            machine.cancel()
            onCancel()
            onArmedEnd()
            throw t
        } finally {
            // 所有退出路径都要清掉「待命/拖拽中」的视觉状态，
            // 否则块会永久停留在浮起态（跟手位移尤其明显：位移一直在）
            onArmedEnd()
        }
    }
}

/**
 * 把 [detectCourseDrag] 包成 Modifier（课块自己挂这个）。
 *
 * ## 两个必须同时成立的条件（原项目第 30 轮实测：缺一个拖拽就永远进不去）
 *
 * 1. **`key` 里不能放任何「拖拽过程中会变」的量**。
 *    原项目写的是 `key = "${c.id}/${week}/${state.drag.javaClass.simpleName}"`，
 *    而 `onArmed` 一回调就把相位改成 ARMED → key 变了 → `pointerInput` 整条重建 →
 *    正在跑的 `awaitEachGesture` 被取消 → 「移动转拖拽」那一段永远执行不到。
 *    现象是「长按后块会浮起，一移动就没了」。
 *    **所以 key 只留「换了这门课 / 换了周」这类真该重来的量。**
 *
 * 2. **回调必须通过 `rememberUpdatedState` 现取**。
 *    满足第 1 条后 `pointerInput` 不再重建，闭包里捕获的就是建块那一刻的回调；
 *    而页面每次重组都会新建一批 lambda，旧闭包里的 state 会越来越旧。
 */
@Composable
internal fun Modifier.courseDrag(
    key: Any?,
    onArmed: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDrop: () -> Unit,
    onCancel: () -> Unit,
    onArmedEnd: () -> Unit = {},
): Modifier {
    val armedRef = rememberUpdatedState(onArmed)
    val startRef = rememberUpdatedState(onDragStart)
    val dragRef = rememberUpdatedState(onDrag)
    val dropRef = rememberUpdatedState(onDrop)
    val cancelRef = rememberUpdatedState(onCancel)
    val armedEndRef = rememberUpdatedState(onArmedEnd)
    return composed {
        pointerInput(key) {
            detectCourseDrag(
                onArmed = { armedRef.value() },
                onDragStart = { startRef.value() },
                onDrag = { dragRef.value(it) },
                onDrop = { dropRef.value() },
                onCancel = { cancelRef.value() },
                onArmedEnd = { armedEndRef.value() },
            )
        }
    }
}

/**
 * 把课块的拖拽手势接到页面状态机上（供 `TimetableBody` 调用）。
 *
 * 与 [Modifier.courseDrag] 分开的理由：那个只管「手势识别」，这个管「识别到之后对状态做什么」。
 * 合成一个会把「事件协议」和「业务动作」重新耦合起来，而 D34 的全部可测性都在业务动作那一侧。
 *
 * @param state 页面状态机
 * @param block 挂手势的那一块
 * @param columnWidthPx 一列的实际像素宽
 * @param rowHeightPx 一节的实际像素高（**含捏合倍率**）
 * @param bottomSpacerPx 网格底部额外落点区高度（px，0 = 无底垫）。
 *   拖拽时页面把网格下方真的空出 120dp（10 §2.4 / §9-20），落点判定要认这块空间。
 */
@Composable
internal fun Modifier.courseDragFor(
    state: CourseTableState,
    block: com.workspace.timetable.ui.screens.timetable.model.CourseBlock,
    columnWidthPx: Float,
    rowHeightPx: Float,
    bottomSpacerPx: Float = 0f,
): Modifier {
    val hapticsGate = com.workspace.timetable.system.haptic.haptics
    return courseDrag(
        // key 里**只放不该在拖动中变化的量**（见 courseDrag 的 KDoc 第 1 条）
        key = "${block.courseId}/${block.dayOfWeek}/${block.startPeriod}",
        onArmed = {
            // 待命成立那一刻震一次（`F-04`：这是「我拿起了这块课」的确认，
            // 不是等真正开始移动才震——那时用户已经在挪了，震动静默在动作之后）
            hapticsGate.fire(com.workspace.timetable.ui.common.HapticTier.Heavy)
            state.onDragArmed(block)
        },
        onDragStart = { state.onDragStart() },
        onDrag = { off ->
            state.onDragMove(off.x, off.y, columnWidthPx, rowHeightPx, bottomSpacerPx)
        },
        onDrop = { state.onDragDrop { id -> state.openDetailById(id) } },
        onCancel = { state.cancelDrag() },
        onArmedEnd = {
            // 松手时 state.onDragDrop 已经把瞬态量清掉了；
            // 这里只兜「被打断 / 异常」这条路径（onCancel 已经处理过一次，幂等）
            if (state.courseDragPhase != CourseDragMath.Phase.IDLE) state.cancelDrag()
        },
    )
}
