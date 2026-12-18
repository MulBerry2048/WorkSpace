package com.workspace.timetable.ui.screens.timetable

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import com.workspace.timetable.system.haptic.haptics
import com.workspace.timetable.ui.common.HapticTier
import com.workspace.timetable.ui.screens.timetable.logic.HeaderSlotMath
import com.workspace.timetable.ui.screens.timetable.logic.WeekScrub
import com.workspace.timetable.ui.screens.timetable.state.CourseTableState
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.delay
import kotlin.math.abs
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
 * ## D43：蓝圆显隐改**几何可见性**
 *
 * 判据见 [HeaderSlotMath.systemWeekVisible]：本周那一屏与视口有交集（哪怕 1px）就淡出。
 * 修复前用 `visualWeek == systemWeek`（离散相等），拖动到半格时本周已部分可见、
 * 但 `visualWeek` 仍是旧值 → 圆还在显示，而原项目那时已淡出。
 *
 * 圆的绘制也对齐原项目 `:2461-2508`：直径 = 40dp × 0.78 = **31.2dp** 实心
 * `colorPrimary`，内含两行「回到 / 本周」（8sp / 9sp / Medium / `colorOnAccent`）。
 * 修复前是一个 16dp、22% alpha 的浅色圆点、无文字——那不是「按钮」，是「装饰点」。
 *
 * ## D33：长按 400ms → 滑条（原项目第 75/82/87 轮）
 *
 * - 长按判定 **400ms**（`Tokens.Motion.longpressDelay`，05 §11 第 13 条禁用系统默认 500ms）；
 * - 滑条置于模块**下半部**：高 `0.20H`、纵向偏移 `0.80H`（10 §2.5 L158）；
 * - 拖动 → `WeekScrub.weekAtX` 换算周号 → 逐周切换 + 逐档轻震；
 * - 抬手退出。
 *
 * **标题不上移**：任务书红线 + 原项目第 87 轮像素实测（模块 [282,392]、文字 [282,348]，
 * 上方余量 0，任何上移都会被 `clipToBounds` 裁掉）。滑条因此放在文字下方那 12~22px 里，
 * 两者同屏存在、互不重叠。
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
    // 滑条轨道：左起节次轴宽、右至 8dp（`space3`），见 10 §2.5 L158
    val trackPx = (weekPx - with(density) { Tokens.Dim.space3.toPx() }).coerceAtLeast(1f)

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

    // ── 「回到本周」可见性：本周占视口 < 50% 时**直接出现**，否则**直接消失** ──
    //
    // 用户原话（两段，必须一起满足）：
    // > 「假设说本周是 15 周，那么在显示 14 周半格的时候，就要出现回到本周按钮……
    // >   也就是在 15 周占比小于 50% 的时候，就要出现回到本周按钮。」
    // > 「回到本周的消失不是减淡，我需要的是直接消失。」
    //
    // ## 为什么改回硬切（上一轮我做成了渐变，是错的）
    //
    // 上一轮用 `animateFloatAsState` 在 1.0 与 0.45 之间渐变，理由是「别硬切闪烁」。
    // 但用户要的语义是**在/不在**，不是**深/浅**：
    // 圆淡到 0.45 时仍然是一块可见的蓝盘，被「第 14 周」压着 ——
    // 观感既不是「有按钮」也不是「没按钮」，是第三种含糊状态。
    //
    // 现在的规则很硬：
    // - 本周占比 **< 50%** → `backCircleVisible = true`，实心圆（alpha 1.0）
    // - 本周占比 **≥ 50%** → `backCircleVisible = false`，**完全不画**
    //
    // 没有中间值，所以不存在「半透明幽灵」。跨过 50% 那一刻是瞬时的。
    //
    // ## 「即使消失，正方形背景也在层级之上」
    //
    // 这是**层级**问题而不是可见性问题：外层 Box 恒定占 `axisWidth × axisWidth`
    // 且 `zIndex = 1f`（标题层是 0），所以即使圆不画，
    // 邻周标题也不会画进这个正方形区域。
    // 见那个 Box 上的注释。
    val systemWeekCoverage = HeaderSlotMath.systemWeekCoverage(
        systemWeek = state.systemWeek,
        baseWeek = state.syncBaseWeek,
        weekPx = weekPx,
        translationPx = state.translationPx,
        axisPx = axisPx,
    )
    val backCircleVisible =
        HeaderSlotMath.backButtonVisibleOnCoverage(systemWeekCoverage)

    // ── D33：滑条淡入淡出（240ms 进 / 160ms 出，10 §2.5 L157）──
    val scrubBarAlpha by animateFloatAsState(
        targetValue = if (state.weekScrubMode) 1f else 0f,
        animationSpec = tween(
            durationMillis = if (state.weekScrubMode) {
                Tokens.Motion.durationBaseMs
            } else {
                Tokens.Motion.durationFastMs
            },
            easing = if (state.weekScrubMode) {
                Tokens.Motion.easeDecelerate
            } else {
                Tokens.Motion.easeAccelerate
            },
        ),
        label = "week-scrub-bar-alpha",
    )

    // ── 标题行「抬起来」的位移动画（D45 补齐，原项目 `CourseTableScreen.kt:2272-2279`）──
    //
    // 进入滑条态时，整行标题**上移 4dp**；退出时落回 0。
    // 原项目注释逐字（`:2265-2271`）：
    // > 第 87 轮为了修越界把上移量恒设为 0 → 完全没动画了。
    // > 现在改用**安全幅度**：
    // >   上移 4dp = 11px → 文字占 [11, 77]（原来 [22, 88]）
    // >   · 距模块上沿 11px 安全余量 → 永不越界 ✓
    // >   · 文字底 77 → 滑条顶 88，间隙 11px → 互不干扰 ✓
    // > 观感上明显有「抬起来」的动效，同时物理上不可能被裁。
    //
    // 4dp 不是随手取的数：模块高 40dp，滑条占下半 20%（`40 × 0.20 = 8dp`，见
    // 10 §2.5 L158），上移超过 4dp 会让 16sp 标题撞到模块上沿被 `clipToBounds` 裁掉。
    //
    // 曲线：进 = 减速（`easeDecelerate`，快起慢停，像「弹起后稳住」）；
    //       出 = 加速（`easeAccelerate`，慢起快落，落回时更干脆）。
    // 与原项目的 `scrubBarAlpha` 同一套曲线，两者同步进出。
    val scrubOffsetAnim by animateDpAsState(
        targetValue = if (state.weekScrubMode) -(4.dp) else 0.dp,
        animationSpec = tween(
            durationMillis = if (state.weekScrubMode) {
                Tokens.Motion.durationBaseMs
            } else {
                Tokens.Motion.durationFastMs
            },
            easing = if (state.weekScrubMode) {
                Tokens.Motion.easeDecelerate
            } else {
                Tokens.Motion.easeAccelerate
            },
        ),
        label = "week-row-scrub-lift",
    )

    // ── 长按 400ms 判定 ──
    //
    // 为什么用「按下标志 + LaunchedEffect 计时」而不是 `awaitLongPressOrCancellation`：
    // 后者取 `ViewConfiguration.longPressTimeoutMillis`（系统默认 **500ms**），
    // 规格要求 400ms。而 `awaitEachGesture` 的块是受限协程作用域
    // （`AwaitPointerEventScope`），里面不能 `withTimeoutOrNull` 包 `awaitPointerEvent`
    // （编译报 Restricted suspending functions），所以计时必须放到组合层的普通协程里。
    var pressed by remember { mutableStateOf(false) }
    var downX by remember { mutableStateOf(0f) }
    val hapticsGate = haptics
    val longPressMs = Tokens.Motion.longpressDelay.inWholeMilliseconds

    LaunchedEffect(pressed, trackPx) {
        if (!pressed) return@LaunchedEffect
        delay(longPressMs)
        if (pressed && !state.weekScrubMode) {
            // 手指位置 → 目标周：**先以 A 动画滑过去**，再开始跟手
            // （原项目 `CourseTableScreen.kt:1863-1884` 同序）。
            // W27 修复点：修复前是瞬时跳，见 enterScrubMode 的 KDoc。
            val target = WeekScrub.weekAtX(downX - axisPx, trackPx, state.semesterWeeks)
            state.enterScrubMode(target, weekPx)
            // 进入滑条震一次：原项目 BottomNav 档（45ms/255）
            hapticsGate.fire(HapticTier.Navigation)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(axisWidth)
            .clipToBounds()
            .pointerInput(trackPx, axisPx) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    // 第一格（= 节次轴宽）属于「回到本周」圆，不参与长按 / 拖滑条 / 点跳周
                    // （原项目 :1996-2000 同一判据：点第一格不该跳到第 1 周）
                    if (down.position.x < axisPx) return@awaitEachGesture
                    pressed = true
                    downX = down.position.x
                    var movedBeforeLongPress = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break // 抬手
                        if (!state.weekScrubMode) {
                            // 长按成立前就滑走 → 取消长按（不给「拖一下也进滑条」）
                            if (abs(ch.position.x - downX) > viewConfiguration.touchSlop) {
                                movedBeforeLongPress = true
                                pressed = false
                            }
                        } else {
                            // 滑条态：拖到哪周就跟到哪周，逐周切换 + 逐档轻震
                            ch.consume()
                            // ── W27：长按对齐的 A 动画还没播完 → 只消费事件、不切周 ──
                            //
                            // 原项目 `CourseTableScreen.kt:1898-1900` 同一判据：
                            // 「第 92 轮：长按刚进入时的**对齐 A 动画**还没播完 →
                            //   只消费事件、不切周。播完立刻跟手。」
                            // 不这么做的话，动画期间手指微动就会把目标周改掉，
                            // 动画终点跟着变，观感是「滑一半又被人拽走」。
                            if (state.scrubAlignRunning) continue
                            val dest = WeekScrub.weekAtX(
                                ch.position.x - axisPx,
                                trackPx,
                                state.semesterWeeks,
                            )
                            if (state.updateScrubWeek(dest)) {
                                hapticsGate.fire(HapticTier.Tick)
                            }
                        }
                    }
                    pressed = false
                    if (state.weekScrubMode) {
                        state.exitScrubMode()
                    } else if (!movedBeforeLongPress) {
                        // ── 点主表头 = 对齐到**手指所指那一周**（10 §3 L447）──
                        //
                        // 不能按 x 线性映射到 1..总周数（那是滑条轨道的语义）：
                        // 界面上一次只显示一周，点 x=700 会跳到第 12 周，完全无法预测。
                        // 查槽位命中区间；没命中（点在两个文字之间的空白）→ 退化为
                        // 「视口里最接近的一周」，即可预测的兜底。
                        val hit = hitRects.entries.firstOrNull { downX in it.value }?.key
                        state.jumpToWeek(hit ?: state.visualWeek)
                    }
                }
            },
    ) {
        // ── 七列区：三个按周定位的槽位（`-1 / 0 / +1`，与原项目 `:2092` 一致）──
        //
        // 容器宽度 = 七列区整宽（不是一周宽）。
        //
        // 依据：原项目 `CourseTableScreen.kt:2119-2120` 注释
        // > 返回值**相对七列区左缘**（下面那个 Box 已在 `weight(1f)` 的七列区里），
        // > 不要再加 `titleAxisPx` —— 第 82 轮实测过，那会让整体右移一个节次列宽。
        //
        // 上一版这里是 `.width(weekPxDp).clipToBounds()`（只一周宽）。那会把
        // `anchorLeft` 钉在左缘的基准周标题之外的部分裁掉，且邻周标题一进入就被裁。
        // 所以宽度必须整宽。
        //
        // ⚠ 不要因为「横滑时标题看起来不动」就改 [HeaderSlotMath.anchorLeft] 的钉紧逻辑 ——
        // 原项目就是钉紧的（`HeaderLabelLayout.kt:106` 逐字相同），那是设计而非缺陷。
        //
        // ── 2026-12-18：加**左侧裁剪**，标题不许画进节次轴 ────────────────
        //
        // 用户要求：「给标题层加左边界裁剪，不让它画进轴列」。
        //
        // ## 为什么需要
        //
        // 标题层用 `.offset(x = axisWidth)` 从轴右侧起排，但**没有裁剪**。
        // 当 `anchorLeft` 把某个邻周标题钉到左缘（`insetPx` 位置）时，
        // 文字会画到 `x < axisWidth` 的区域 —— 那正是「回到本周」圆所在的方形。
        //
        // 圆按用户要求 `zIndex = 1` 压在标题之上，于是标题被圆盖住半个字：
        // 实测截图里「第 15 周」只剩「5 周」。
        //
        // 圆盖住标题**是用户要的**（「正方形背景在层级之上」），
        // 但标题本来就不该出现在那个位置 —— 那是两个问题的叠加：
        // 层级是对的，**布局越界是错的**。
        //
        // ## 做法：外层限位到轴右侧 + 内层保留原坐标
        //
        // 外层 Box 用 **`padding(start = axisWidth)`** 把可用区域推到轴右侧，
        // 再 `clipToBounds()`。这样裁剪边界正好在 `x = axisWidth`
        // —— 标题任何越过这条线的部分都被切掉。
        //
        // ⚠ 第一版错在只加了 `clipToBounds()` 而没有 `padding`：
        // 外层 Box 从屏幕 `x = 0` 开始，裁剪边界落在**屏幕左缘**，
        // 于是轴列里那半个「第 15 周」还是露出来（实测残字「第…周」）。
        // 裁剪必须裁在**轴右侧那条线**上，不是屏幕边缘。
        //
        // ## 第二轮试错：裁剪线推到 `+inset` 仍有残字
        //
        // 把裁剪线推到 `axisWidth + headerLabelInset` 之后，仍能看到一个孤立的「周」字。
        // 原因是 `anchorLeft` 会把邻周标题**钉在 `insetPx` 处**，
        // 于是它的起始位置正好落在裁剪线上 —— 无论裁剪线推到哪里，
        // 邻周标题都会精确地贴在线上开始显示。
        //
        // 所以**裁剪这条路走不通**（它是「切掉右边」，而问题是「左边有东西」）。
        //
        // 最终改用**遮盖**：保留按轴右缘裁剪（挡住大部分溢出），
        // 同时给「回到本周」那个正方形加**不透明背景色**并置于最高层。
        // 邻周标题的尾巴被这块方形整片盖住，观感干净。
        // 这正是用户要的：「这个按钮所在的**正方形背景**都在第 N 周的层级之上」。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(axisWidth)
                .padding(start = axisWidth)
                .clipToBounds(),
        ) {
            Box(
                modifier = Modifier
                    .offset {
                        androidx.compose.ui.unit.IntOffset(
                            0,
                            scrubOffsetAnim.roundToPx(),
                        )
                    }
                    // zIndex = 0：标题在「回到本周」圆之下（见下方圆的 zIndex = 1）
                    .zIndex(0f)
                    .fillMaxWidth()
                    .height(axisWidth),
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
        }

        // ── 第一格：回到本周圆（独立一层，不参与任何标题位移）──
        //
        // 必须独立成层：放在槽位容器里会让它跟着「右锚点挤压」一起移动，
        // 而用户要求圆心恒在 40×40 正方形正中。
        //
        // ── 渐隐的 alpha 必须挂在**最外层** Box 上（本轮修复）──
        //
        // 修复前是挂在内层圆的 `.background(primary)` **之后**：
        // ```
        // .size(circle).clip(CircleShape).background(primary).graphicsLayer { alpha = … }
        // ```
        // Compose 的 Modifier 链是从外到内包裹、绘制时**内层先画**，
        // 所以 `graphicsLayer` 的 alpha 作用不到它外层的 `background` ——
        // 结果是**只有「回到/本周」两行字淡出，蓝色圆盘始终不透明**，
        // 滑走时看到一个孤零零的蓝圆挂在左上角。
        // （这与 D40 待办呼吸色条是同一类链序错误。）
        //
        // 原项目 `CourseTableScreen.kt:2454-2460` 的正确写法：
        // ```
        // Box(Modifier.width(axis).height(titleRowHeight)
        //         .graphicsLayer { alpha = backBtnAlpha })   // ← 在外层
        // ```
        // 现在照此改成「外层挂 alpha、内层只管背景」，整个圆连字一起渐隐。
        Box(
            modifier = Modifier
                .width(axisWidth)
                .height(axisWidth)
                // ── 不透明背景：遮住邻周标题的尾巴（2026-12-18 最终方案）──
                //
                // 用户原话：
                // > 「这个回到本周的按钮应该在层级之上，并且即使回到本周消失，
                // > 这个地方也是在层级之上。也就是回到本周按钮和这个按钮所在的
                // > 正方形背景都在第 N 周的层级之上。」
                //
                // 前两轮我用**裁剪**去处理标题溢出（裁在屏幕左缘、裁在轴右缘、
                // 裁在轴右缘 +12dp），三次都留下残字 —— 因为 `anchorLeft`
                // 会把邻周标题精确钉在 `insetPx` 处，它总会贴着裁剪线开始显示。
                // 裁剪是「切掉右边」，而问题是「左边有东西」，方向就不对。
                //
                // 现在按用户的原话做**遮盖**：这块正方形自己画一个不透明底色，
                // 加上 `zIndex = 1f` 压住标题层（0）。邻周标题伸进这个方形的部分
                // 被整片盖掉，看不到任何残字。
                //
                // 颜色取 `bgSubtle`（与表头条带同一底色），所以视觉上它不像
                // 一块补丁，而是表头本身的背景延申。
                //
                // ## 为什么背景色不能和内圆共用同一个 alpha
                //
                // 修这一处时踩了个 Modifier 链序的坑（与 D40 待办呼吸色条同类）：
                //
                // ```kotlin
                // Modifier.background(bg).graphicsLayer { alpha = 0f }  // ← 背景也被抹掉
                // ```
                // `graphicsLayer` 作用于**它之后的整层绘制**，写在 `background` 后面
                // 连底色一起变透明，那这层遮盖就白做了。
                //
                // 现在拆成两层：
                // - **外层 Box**：只负责底色 + zIndex，alpha 恒为 1，永远遮住标题；
                // - **内层 Box**：只负责圆（含它的 alpha 硬切）。
                //
                // 这正是用户要的「即使回到本周消失，这个地方也在层级之上」——
                // 圆消失，但方形底色照旧盖着。
                .background(Tokens.Color.bgSubtle)
                .zIndex(1f),
            contentAlignment = Alignment.Center,
        ) {
            // ── 内层：圆（可见性硬切，不影响外层底色）──
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (backCircleVisible) 1f else 0f },
                contentAlignment = Alignment.Center,
            ) {
                if (backCircleVisible) {
                // 直径 = 40dp × 0.78 = 31.2dp（10 §2.5 L151）
                val circle = axisWidth * 0.78f
                Box(
                    modifier = Modifier
                        .size(circle)
                        .clip(CircleShape)
                        .background(Tokens.Color.primary)
                        .clickable(onClick = { state.backToSystemWeek() }),
                    contentAlignment = Alignment.Center,
                ) {
                    // 两行「回到 / 本周」：8sp / 9sp / Medium / colorOnAccent / 行高居中并上下裁切
                    val lineStyle = TextStyle(
                        fontSize = 8.sp,
                        lineHeight = 9.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both,
                        ),
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("回到", style = lineStyle, color = Tokens.Color.onAccent, maxLines = 1)
                        Text("本周", style = lineStyle, color = Tokens.Color.onAccent, maxLines = 1)
                    }
                }
                }
            }
        }

        // ── 滑条（长按态，叠加在模块下半部）──
        //
        // 10 §2.5 L158：区高 = 40dp × 0.20、纵向偏移 = 40dp × 0.80。
        // 模块高恒 40dp，所以滑条叠在模块内部、**不撑高布局**（原项目第 82 轮的纠错）。
        if (scrubBarAlpha > 0.01f) {
            val progress = WeekScrub.progressOf(
                week = WeekScrub.shownWeek(state.scrubWeek, state.syncBaseWeek),
                maxWeek = state.semesterWeeks,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(axisWidth * 0.20f)
                    .offset(y = axisWidth * 0.80f)
                    .padding(start = axisWidth, end = Tokens.Dim.space3)
                    .graphicsLayer { alpha = scrubBarAlpha },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    // 轨道：6dp / 圆角 3dp / bgSubtle
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Tokens.Color.bgSubtle),
                    )
                    // 已填充：同尺寸 / primary
                    Box(
                        Modifier
                            .fillMaxWidth(progress)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Tokens.Color.primary),
                    )
                    // 右端圆点：14dp 正圆 / primary
                    Box(
                        Modifier.fillMaxWidth(progress),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Box(
                            Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(Tokens.Color.primary),
                        )
                    }
                }
            }
        }
    }
}
