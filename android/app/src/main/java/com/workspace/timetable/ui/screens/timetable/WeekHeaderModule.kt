package com.workspace.timetable.ui.screens.timetable

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.workspace.timetable.ui.screens.timetable.logic.HeaderSlotMath
import com.workspace.timetable.ui.screens.timetable.state.CourseTableState
import com.workspace.timetable.ui.tokens.Tokens
import kotlin.math.roundToInt

/**
 * 主表头模块（10 §2.5，原项目 `CourseTableScreen.kt:1781-2568`）。
 *
 * ## 结构（10 §2.5 表 L128-131）
 *
 * | 段 | 宽 | 内容 |
 * |---|---|---|
 * | 第一格 | 40dp（= 节次轴宽） | 空位，只定义正方形范围；蓝圆叠在它上方**独立一层** |
 * | 七列区 | W − A | 三个槽位绝对定位：更早一周 / 基准周 / 更晚一周 |
 *
 * 模块总高恒 = 40dp（= 节次轴宽），所以第一格天然是 40×40 正方形、圆心在其正中。
 *
 * ## D42：标题**按周定位、随横滑平移**（本次修复的重点）
 *
 * 修复前这里是「`Row` + `Spacer(weight(1f))` 把静态文字推到左边」——
 * 文案取 `visualWeek`，横向位移完全不参与，横滑时标题**定死不动**。
 * 而规格 10 §2.5 L137 / §9 第 2 条要求：格子左缘 = `delta × 七列区宽 + 横向位移`，
 * 标题挂在**自己那一周**的格子上，跟内容一起连续平移。
 *
 * 现在逐式复刻原项目 `HeaderLabelLayout.anchorLeft`（见 [HeaderSlotMath]）：
 * 三个槽位（−1 / 0 / +1）各自算出绝对 x，左对齐格子左缘 + 12dp；
 * 格子左缘出屏后钉在屏幕左缘；右边界压过来时改以右缘为锚点。
 *
 * 为什么必须「画三份」而不是「一份 + 换文案」：
 * 位移是**连续量**、半格时同时露出两周。单份标题在哪一帧换文案都会「跳」，
 * 而用户要的正是「像时间轴的日一样跟随」。三份各自挂在自己格子上，天然连续。
 *
 * @param axisWidth 节次轴宽（= 模块高 = 第一格宽）
 * @param columnWidth 单列宽；`columnWidth × columns.size` = 七列区宽 = 一周步距
 */
@Composable
internal fun WeekHeaderModule(
    state: CourseTableState,
    axisWidth: Dp,
    columnWidth: Dp,
    columns: List<Int>,
) {
    val density = LocalDensity.current
    val axisPx = with(density) { axisWidth.toPx() }
    val weekPxDp = columnWidth * columns.size.coerceAtLeast(1)
    val weekPx = with(density) { weekPxDp.toPx() }
    val insetPx = with(density) { Tokens.Dim.headerLabelInset.toPx() }

    // ── 槽位文字实测宽（首帧为空，第二帧到位）──
    // 必须实测：'第 1 周' 与 '第 19 周' 不等宽，字号放大后差更多；
    // 用估算值做「右锚点」切换会在切换点跳几像素（原项目第 83 轮结论）。
    val labelWidths = remember { mutableStateMapOf<Int, Float>() }
    // 槽位文字的屏幕命中区间（供「点主表头 = 对齐到手指所指那周」查表，10 §3 L447）。
    val hitRects = remember { mutableStateMapOf<Int, ClosedFloatingPointRange<Float>>() }

    val slots = HeaderSlotMath.slots(
        baseWeek = state.syncBaseWeek,
        translationPx = state.translationPx,
        weekPx = weekPx,
        labelWidths = labelWidths,
        insetPx = insetPx,
        totalWeeks = state.semesterWeeks,
    )

    // 回到本周圆的显隐：D42 阶段沿用原来的「离散周次相等」判据，
    // D43 才改成几何可见性（见下一条提交）。
    val atCurrentWeek = state.visualWeek == state.systemWeek
    val backCircleAlpha by animateFloatAsState(
        targetValue = if (atCurrentWeek) 0f else 0.22f,
        animationSpec = tween(durationMillis = 160),
        label = "back-to-current-week-alpha",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(axisWidth)
            .clipToBounds()
            .pointerInput(axisPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // 第一格（= 节次轴宽）属于「回到本周」圆，不参与点跳周
                    // （原项目 :1996-2000 同一判据：点第一格不该跳到第 1 周）
                    if (down.position.x < axisPx) return@awaitEachGesture
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                    }
                    // ── 点主表头 = 对齐到**手指所指那一周**（10 §3 L447）──
                    //
                    // 不能按 x 线性映射到 1..总周数（那是滑条轨道的语义）：
                    // 界面上一次只显示一周，点 x=700 会跳到第 12 周，完全无法预测。
                    // 查槽位命中区间；没命中（点在两个文字之间的空白）→ 退化为
                    // 「视口里最接近的一周」，即可预测的兜底。
                    val hit = hitRects.entries.firstOrNull { down.position.x in it.value }?.key
                    state.jumpToWeek(hit ?: state.visualWeek)
                }
            },
    ) {
        // ── 七列区：三个按周定位的槽位 ──
        Box(
            modifier = Modifier
                .offset(x = axisWidth)
                .width(weekPxDp)
                .height(axisWidth)
                .clipToBounds(),
        ) {
            slots.forEach { slot ->
                val delta = slot.weekNo - state.syncBaseWeek
                Text(
                    text = TimetableTexts.weekTitle(slot.weekNo),
                    // 10 §2.5 L136 逐字：fontTitle 16sp / 600 / 不指定行高 / 单行
                    style = Tokens.Type.title.copy(
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Tokens.Color.textPrimary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        // 水平位置用**测量阶段**的绝对 x（不与任何居中量叠加）：
                        // 原项目第 88 轮实测过 `align`+`offset` 会叠加成「居中量 + offset」，
                        // 文字实测落在 538 而非应有的 121~132。
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            labelWidths[delta] = placeable.width.toFloat()
                            // 命中区间用**屏幕坐标**（手势里拿到的是相对模块左缘的 x，
                            // 而模块左缘就是屏幕左缘——它在整宽 Box 里从 0 起）。
                            val left = axisPx + slot.leftPx
                            hitRects[slot.weekNo] = left..(left + placeable.width)
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                placeable.place(
                                    x = slot.leftPx.roundToInt(),
                                    y = (constraints.maxHeight - placeable.height) / 2,
                                )
                            }
                        },
                )
            }
        }

        // ── 第一格：回到本周圆（独立一层，不参与任何标题位移）──
        //
        // 必须独立成层：放在槽位容器里会让它跟着「右锚点挤压」一起移动，
        // 而用户要求圆心恒在 40×40 正方形正中。
        Box(
            modifier = Modifier
                .width(axisWidth)
                .height(axisWidth),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(Tokens.Dim.touchMin)
                    .then(
                        if (atCurrentWeek) {
                            Modifier
                        } else {
                            Modifier.clickable(onClick = { state.backToSystemWeek() })
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (backCircleAlpha > 0.01f) {
                    Box(
                        modifier = Modifier
                            .size(Tokens.Dim.space5)
                            .background(
                                Tokens.Color.primary.copy(alpha = backCircleAlpha),
                                RoundedCornerShape(Tokens.Dim.radiusFull),
                            ),
                    )
                }
            }
        }
    }
}
