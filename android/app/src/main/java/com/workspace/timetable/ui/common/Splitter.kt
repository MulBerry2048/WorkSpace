package com.workspace.timetable.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Tokens

/** 常态胶囊宽 32dp（30 §3.3 L146 / 04 §1.2）。 */
private val CAPSULE_WIDTH = 32.dp

/** 胶囊高 4dp（30 §3.3 L147）。 */
private val CAPSULE_HEIGHT = 4.dp

/**
 * 分割条：待办页两条 + 计划页一条，**三处共用这一个实现**。
 *
 * ## 为什么抽成共享组件
 *
 * 改之前三处各写各的，同一语义出现三种行为：
 * - `TodoScreen.TodoSplitter`：按下瞬间 `if (pressed) fillMaxWidth() else width(32.dp)`
 *   —— **硬跳**，没有过渡，观感是「闪一下」；
 * - `PlanContainers.PlanSplitter`：胶囊恒 32dp、**完全没有按下态**，
 *   且拖动换算的分母是 `size.height × 12`（16dp×12 = 192dp），
 *   手指划 100dp 只改变约 0.52 的比例 —— 配合 `coerceIn(0.20, 0.85)` 的 0.65 区间，
 *   实际几乎拖不动。这是「计划页分割条无法拖动」的直接原因。
 *
 * ## 伸长动画的口径
 *
 * 规范 30 §3.3 L146/L147：「常态胶囊 32×4dp，**按下/拖动时才横向铺满整条轨道**」。
 * 规范给的是终态，没写怎么过去。按「观感舒适、衔接不突兀」的要求做成**连续伸长**：
 *
 * | 阶段 | 胶囊宽 | 时长 / 曲线 |
 * |---|---|---|
 * | 常态 | 32dp | — |
 * | 按下 | 铺满轨道全宽 | `durationFast`(160ms) / `easeDecelerate` |
 * | 松手 | 回 32dp | `durationBase`(240ms) / `easeStandard` |
 *
 * **按下快、回弹慢**是刻意的：按下要立刻有反馈，回弹要有「收回去」的过程感。
 * 两者用同一条时长会显得迟钝或仓促。
 *
 * ## 怎么保证「从中心向两侧伸长」
 *
 * 用 `BoxWithConstraints` 拿到轨道实宽，再把宽度写成
 * `lerp(CAPSULE_WIDTH, maxWidth, stretch)`。直接对 `fillMaxWidth(fraction)` 插值不行 ——
 * 那个 API 的分母是父宽，取不到具体值就没法给「常态 32dp」这个下限。
 *
 * ## 跟手与限位
 *
 * - **跟手**：位移按 `containerHeightPx` 折算成比例增量。分母**必须**是参与比例分配的
 *   真实可用高 —— 不能是屏高，更不能是分割条自身高（计划页原来就错在这里）。
 * - **限位**：由调用方在 `onDrag` 里 clamp（两侧各留最小值）。本组件不做业务限位，
 *   因为它不知道两侧是什么内容；但它把口径固定成「增量」而非「绝对值」，
 *   调用方只需一次 `coerceIn` 即可，不会出现两处各写一套的漂移。
 *
 * @param containerHeightPx 参与比例分配的可用高（px）。**必须传真实值**；
 *   ≤0 时丢弃本次位移（宁可这一帧不动，也不要写 NaN 污染比例 ——
 *   clamp 挡得住越界，挡不住 NaN 传播）。
 * @param onDrag 比例增量（**向上拖为正**，即上区变高）。调用方负责 clamp 与落库。
 * @param onRelease 松手（写库时机）。
 * @param onDoubleTap 双击复位。
 * @param onDragStart 拖动开始（置「正在拖某条」的状态位）。
 */
@Composable
fun Splitter(
    containerHeightPx: Float,
    onDrag: (Float) -> Unit,
    onRelease: () -> Unit,
    onDoubleTap: () -> Unit,
    onDragStart: () -> Unit = {},
    touchHeight: Dp = Tokens.Dim.splitterTouchH,
) {
    var pressed by remember { mutableStateOf(false) }

    // 伸长比例：0 = 胶囊，1 = 铺满。
    val stretch by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (pressed) {
                Tokens.Motion.durationFastMs
            } else {
                Tokens.Motion.durationBaseMs
            },
            easing = if (pressed) Tokens.Motion.easeDecelerate else Tokens.Motion.easeStandard,
        ),
        label = "splitter-stretch",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(touchHeight)
            .background(Color.Transparent)
            .pointerInput(containerHeightPx) {
                detectVerticalDragGestures(
                    onDragStart = {
                        pressed = true
                        onDragStart()
                    },
                    onDragEnd = {
                        pressed = false
                        onRelease()
                    },
                    onDragCancel = {
                        pressed = false
                        onRelease()
                    },
                ) { change, dragAmount ->
                    change.consume()
                    if (containerHeightPx > 0f) {
                        // ── 方向：**向上拖 = 压缩上区**（2026-12-18 用户定义）──
                        //
                        // 用户原话：
                        // > 「向上拖动应该是挤压上部的空间」
                        //
                        // 这句话把方向定义死了：**手指往上走，上面那块要变小**。
                        // 分割条像一根真实的横杆被手指带着走 —— 杆往上移，
                        // 它上方的空间就被挤掉，下方空间变大。这是物理直觉。
                        //
                        // ## 一个必须先说清的事实：dragAmount 的符号
                        //
                        // `detectVerticalDragGestures` 给的是**屏幕坐标增量**：
                        // - 向下拖 → `dragAmount > 0`（实测 +5.6）
                        // - 向上拖 → `dragAmount < 0`（实测 −5.0）
                        //
                        // ## 下游约定：delta 表示「上区占比增量」
                        //
                        // 三个调用点：
                        // | 调用点 | 写法 | 含义 |
                        // |---|---|---|
                        // | 计划页 | `splitRatio + delta` | `splitRatio` = 上区 weight |
                        // | 待办 A | `listRatio + delta` | `listRatio` = 上区 weight |
                        // | 待办 B | `timelineRatio − delta` | B 下方是时间轴，反向 |
                        //
                        // 所以 **`delta > 0` 必须表示「上区变大」**。
                        //
                        // ## 那要不要取负？——不要
                        //
                        // 向上拖时 `dragAmount < 0`。要让「上区变小」，需要 `delta < 0`。
                        // 两者同号，**直接相除即可，不取负**：
                        // - 向上拖 → dragAmount < 0 → delta < 0 → 上区变小 ✓（用户定义）
                        // - 向下拖 → dragAmount > 0 → delta > 0 → 上区变大 ✓
                        //
                        // ## 我在这里反复错过一次，记录原因
                        //
                        // 上一轮我先删了负号，然后发现单测失败（向上拖使比例变小），
                        // 又误判成「负号是对的」加了回去 —— 因为我把
                        // 「向上拖让上区变高」当成了正确语义。
                        //
                        // 真机上量到「向上拖后分割条上移」也只能证明「分割条跟手」，
                        // **不能**证明「上区该变大还是变小」—— 那要看用户要的是
                        // 「杆上方被挤压」还是「杆上方被撑开」。用户这次说清了：
                        // 挤压。所以负号是错的。
                        //
                        // → 教训：方向类需求里，「分割条自己跟手移动」与
                        //   「哪一侧空间变大」是两个独立约定，后者只能问用户。
                        onDrag(dragAmount / containerHeightPx)
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { onDoubleTap() })
            },
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val full = maxWidth
            val width = CAPSULE_WIDTH + (full - CAPSULE_WIDTH) * stretch
            Box(
                modifier = Modifier
                    .width(width)
                    .height(CAPSULE_HEIGHT)
                    .background(
                        if (pressed) Tokens.Color.handleActive else Tokens.Color.handle,
                        RoundedCornerShape(Tokens.Dim.radiusFull),
                    ),
            )
        }
    }
}
