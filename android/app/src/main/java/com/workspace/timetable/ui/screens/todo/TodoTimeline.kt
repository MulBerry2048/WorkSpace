package com.workspace.timetable.ui.screens.todo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.screens.todo.logic.TimelineDayLabelHit
import com.workspace.timetable.ui.screens.todo.logic.TimelineInertia
import com.workspace.timetable.ui.screens.todo.logic.TimelineTicks
import com.workspace.timetable.ui.screens.todo.logic.TimelineZoom
import com.workspace.timetable.ui.tokens.Tokens

// ═══ 事件块几何常量（D10：横向=时间、纵向=层）═══════════════════════════════
//
// 每一项都有 30 号文档的明文出处，不要改数。

/**
 * **高密度分支的判据阈值**：真实宽 < 24dp 即为「高密度块」
 * （30 §3.8 L226「< 24dp 只画色块，一个文字都不画（高密度分支）」）。
 *
 * ⚠ **这不是「块宽下限」**！D15 修复过一个把二者混为一谈的错：
 * 原来这里叫 `MIN_BLOCK_WIDTH` 并被当成统一 `coerceAtLeast` 的下限，
 * 结果把 60 分钟事件（45px = 16.4dp）强行撑到 66px（24dp），
 * 连带把「> 48dp 才画标题」的判据也废掉 —— 表现为**所有块一样宽、一个字的标题都不显示**。
 *
 * 正确口径见原项目 `TodoScreen.kt:2556-2562`：
 * ```kotlin
 * val realW = e.durationMinute / 60f * pxPerHour
 * val dense = realW < 24.dp.toPx()
 * val w = if (dense) realW.coerceAtLeast(eventMinPx) else realW   // ≥24dp 时**不补**
 * ```
 */
private val DENSE_THRESHOLD = 24.dp

/**
 * 高密度块（真实宽 < [DENSE_THRESHOLD]）的**绘制下限：2dp**
 * （`--event-min-px`，原项目 `Tokens.kt:759` `eventMinPx = Dp(2f)`）。
 *
 * 2dp 只保证「画得出来、看得见一条细线」，**不保证可点**——
 * 可点性由 48dp 热区兜底（30 §3.8 L210）。
 */
private val DENSE_MIN_DRAW_WIDTH = 2.dp

/** 层间纵向间隙：**4dp**（30 §6 L447「层高 = 事件块最小高度 + 4dp 间隙」）。 */
private val LANE_GAP = 4.dp

/** 事件块圆角（视觉细节，与课程块同档）。 */
private val BLOCK_CORNER = 4.dp

/** 未完成块不透明度（原项目 `TodoScreen.kt:2570` 同值 0.92）。 */
private const val NORMAL_ALPHA = 0.92f

/** 已完成块不透明度：**30%**（30 §3.8「已完成 30% 不透明 + 标题删除线」）。 */
private const val DONE_ALPHA = 0.30f

/** 块内水平内边距（原项目 `TodoScreen.kt:2687` 同值 6dp）。 */
private val BLOCK_TEXT_PADDING = 6.dp

/** 触摸最小热区边长：48dp（30 §3.8 L210「热区 宽 = max(48dp, 块宽)、高 48dp」）。 */
private val TOUCH_MIN = 48.dp

/**
 * 时间轴区（30_待办页.md §2.3 / §3.7 / §5.2 / §6.5）。
 *
 * 结构：标题行 56dp → 刻度尺 40dp（上半 20dp 日期标签行 + 下半 20dp 刻度线区）→ 1dp 分隔线 → 事件区。
 *
 * 绘制口径（第 9 节第 9、10、12、39–41 条）：
 * - 主 / 小刻度步长只从 [TimelineTicks] 取一份，不得在绘制处写第二份
 * - 天底色的奇偶锚在**日历日**上，不用「相对原点的天数」
 * - 刻度文字**不随系统字号放大**
 * - 日期标签的排布 / 裁剪 / 命中三处用同一个「合成宽度」
 *
 * ⚠ 本文件不得出现 `Color(0x...)` 字面量。
 */
@Composable
fun TodoTimeline(
    modifier: Modifier = Modifier,
    spanHours: Double,
    scrollPx: Double,
    tickSettingMinutes: Int?,
    showNowLine: Boolean,
    nowMinuteOfToday: Double?,
    viewDateIsToday: Boolean,
    eventMinHeight: Dp,
    viewDate: java.time.LocalDate,
    originDayOffset: Double,
    onOpenSettings: () -> Unit,
    /** 横向拖动/惯性：上抛新的 scrollPx（px）。null = 不接管（只读展示）。 */
    onScroll: ((Double) -> Unit)? = null,
    /** 双指缩放：上抛新的 spanHours。null = 禁用手势缩放。 */
    onZoom: ((Double) -> Unit)? = null,
    /**
     * 双击空白落点：上抛 (viewportWidthPx, 双击处相对视口的 x)。
     *
     * 「这一屏是不是今天」由调用方一次性判定后传进来，**不要在页面里反复判**
     * （30 号文档第 9 节第 9 条）。
     */
    onDoubleTap: ((viewportWidth: Double, tapX: Double) -> Unit)? = null,
    /**
     * 点日期标签：上抛被点中那天的**绝对日期**（D35）。
     *
     * 命中判定见 [TimelineDayLabelHit]：只认刻度尺上半的标签行、
     * 横向用**合成宽度**（含「N月」后缀）并留 8dp 容差。
     * null = 不接管（纯展示，标签不吃触摸）。跳转目标由调用方决定
     * ——本函数只负责「点到哪一天」，不关心跳到哪。
     */
    onLabelTap: ((java.time.LocalDate, Double) -> Unit)? = null,
    /** 事件块（待办/课程/日程合并），由调用方按绝对日期装好。空表 = 只画底色与刻度。 */
    blocks: List<TimelineBlock> = emptyList(),
) {
    Column(modifier = modifier.fillMaxSize()) {
        TimelineTitleRow(onOpenSettings = onOpenSettings)
        TimelineRuler(
            spanHours = spanHours,
            scrollPx = scrollPx,
            tickSettingMinutes = tickSettingMinutes,
            viewDate = viewDate,
            originDayOffset = originDayOffset,
            onLabelTap = onLabelTap,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.borderWidth)
                .background(Tokens.Color.divider),
        )
        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxWidth()) {
            val viewportPx = constraints.maxWidth.toFloat()
            TimelineEventArea(
                spanHours = spanHours,
                scrollPx = scrollPx,
                tickSettingMinutes = tickSettingMinutes,
                showNowLine = showNowLine,
                nowMinuteOfToday = nowMinuteOfToday,
                viewDateIsToday = viewDateIsToday,
                eventMinHeight = eventMinHeight,
                blocks = blocks,
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        // 手势只在调用方给了回调时才挂：不给就是不接管，纯展示
                        if (onScroll != null || onZoom != null || onDoubleTap != null) {
                            Modifier.timelineGestures(
                                viewportPx = viewportPx,
                                scrollPxHold = scrollPx,
                                spanHoursHold = spanHours,
                                onScroll = onScroll,
                                onZoom = onZoom,
                                onDoubleTap = onDoubleTap,
                            )
                        } else {
                            Modifier
                        },
                    ),
            )
        }
    }
}

/**
 * 时间轴手势：横向拖动 + 惯性甩动 + 双指缩放 + 双击落点。
 *
 * ## 三条硬约束（30 号文档 §5）
 *
 * 1. **拖动跟手、松手才有惯性**：拖期间直接上抛位移；松手才启动 fling 循环。
 * 2. **缩放锚定拖动中心**：双指缩放时保持手指处的时间不变（[TimelineZoom.scrollToHours] 反算），
 *    否则缩小时内容会「跳走」。
 * 3. **双击的落点判定在调用方**：本函数只上抛 (viewportWidth, tapX)，
 *    是否「今天」以及落在哪个时刻由 ViewModel 决定（第 9 节第 9 条：只在调用点判一次）。
 *
 * ## 为什么手势探测**不**用三个 `launch` 并发
 *
 * `detectHorizontalDragGestures` / `detectTransformGestures` / `detectTapGestures` 都要
 * **独占消费** pointer 事件流。三个并发 `launch` 会互相抢事件：双指一落下，
 * 横向拖动探测就会把它当单指拖动吃掉，缩放永远不触发；反之拖动也会被 tap 探测截断。
 *
 * 因此这里只留**一条**主探测链：`detectTransformGestures`（它同时给出 pan 与 zoom），
 * 外加一个独立的 `detectTapGestures`（tap 与 pan 的判定互斥，可以共存）。
 * 惯性由 pan 的速度估算驱动，缩放由同一个回调里的 `zoom` 驱动——两者天然共用一条事件流。
 *
 * 惯性参数全部取自 [TimelineInertia]（三档衰减/停止阈值/起动静默阈值），本函数不写魔数。
 */
private fun Modifier.timelineGestures(
    viewportPx: Float,
    scrollPxHold: Double,
    spanHoursHold: Double,
    onScroll: ((Double) -> Unit)?,
    onZoom: ((Double) -> Unit)?,
    onDoubleTap: ((viewportWidth: Double, tapX: Double) -> Unit)?,
): Modifier = this.then(
    Modifier.pointerInput(viewportPx, scrollPxHold, spanHoursHold) {
        var onScrollCurrent = scrollPxHold
        var currentSpanHour = spanHoursHold
        // pan 速度估算（px/s）
        var panVelocity = 0.0
        var lastPanNanos = 0L

        coroutineScope {
            // ── 主探测链：pan（=拖动）+ zoom（=双指缩放）────────────────
            if (onScroll != null || onZoom != null) {
                launch {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val now = System.nanoTime()
                        val centroidFraction = centroid.x.toDouble() / viewportPx.toDouble()

                        // ① 双指缩放：锚定手指处时刻
                        if (onZoom != null && zoom != 1f) {
                            val oldSpan = currentSpanHour
                            val newSpan = TimelineZoom.clampSpan(oldSpan / zoom.toDouble())
                            if (newSpan != oldSpan) {
                                val anchorHour = TimelineZoom.scrollToHours(
                                    scrollPx = onScrollCurrent,
                                    viewportWidth = viewportPx.toDouble(),
                                    spanHours = oldSpan,
                                ) + centroidFraction * oldSpan
                                currentSpanHour = newSpan
                                onScrollCurrent = (anchorHour - centroidFraction * newSpan) *
                                    TimelineZoom.pxPerHour(viewportPx.toDouble(), newSpan)
                                onZoom(newSpan)
                                onScroll?.invoke(onScrollCurrent)
                            }
                        }

                        // ② 单指横向拖动：跟手 + 采集速度（松手后用于惯性）
                        if (onScroll != null && pan.x != 0f) {
                            val elapsedNs = now - lastPanNanos
                            if (lastPanNanos != 0L && elapsedNs > 0L) {
                                panVelocity = pan.x / (elapsedNs / 1_000_000_000.0)
                            }
                            lastPanNanos = now
                            onScrollCurrent -= pan.x.toDouble()
                            onScroll(onScrollCurrent)
                        }
                    }

                    // detectTransformGestures 在手指抬起后返回，此时按最后速度跑惯性
                    if (onScroll != null && TimelineInertia.shouldStart(panVelocity)) {
                        var v = TimelineInertia.initialVelocity(panVelocity)
                        var previous = System.nanoTime()
                        while (!TimelineInertia.isStopped(v)) {
                            val now = System.nanoTime()
                            val elapsedMs = (now - previous) / 1_000_000L
                            previous = now
                            if (elapsedMs > 0) {
                                onScrollCurrent -= TimelineInertia.frameDeltaPx(v, elapsedMs)
                                onScroll(onScrollCurrent)
                                v = TimelineInertia.advanceVelocity(v, elapsedMs)
                            }
                            kotlinx.coroutines.delay(16L)
                        }
                    }
                }
            }

            // ── 双击落点（tap 与 pan 互斥，可独立探测）──────────────────
            if (onDoubleTap != null) {
                launch {
                    detectTapGestures(
                        onDoubleTap = { offset ->
                            onDoubleTap(viewportPx.toDouble(), offset.x.toDouble())
                        },
                    )
                }
            }
        }
    },
)

/** 标题行 56dp：左「时间轴」16sp 半粗，右齿轮。 */
@Composable
private fun TimelineTitleRow(onOpenSettings: () -> Unit) {    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(start = Tokens.Dim.space4, end = Tokens.Dim.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "时间轴",
            style = Tokens.Type.bodyMedium,
            color = Tokens.Color.textPrimary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        TodoIconHit(
            glyph = Glyph.Settings,
            contentDescription = "打开时间轴设置",
            onClick = onOpenSettings,
        )
    }
}

/**
 * 日期标签的**点击命中表**（D35）。
 *
 * ## 为什么需要一个「绘制 → 命中」的回填槽
 *
 * 标签的 x 只能在 draw lambda 里算（依赖 `size.width` 与 `spanHours`），
 * 而点击处理器拿不到 draw lambda 的任何局部量。原项目
 * （`TodoScreen.kt:2284-2285`）用 `labelsForTap` / `placedForTap` 两个
 * `rememberUpdatedState` 把绘制时算出的位置回填给命中读，本类做同一件事。
 *
 * ## 为什么是普通类而不是 `MutableState`
 *
 * 拖时间轴时 `scrollPx` 每帧都变 → 标签位置每帧都变。写进 `MutableState`
 * 会让**绘制**反过来触发**重组**，每帧一次，白白多一轮 layout。
 * 这里只是一个「绘制写、命中读」的普通引用槽，不参与快照系统，
 * 与 `rememberUpdatedState` 的实际语义（读最新值）等价而没有回调风暴。
 */
private class DayLabelTapTargets {
    var targets: List<TimelineDayLabelHit.Target> = emptyList()
}

/**
 * 刻度尺 40dp。
 *
 * 上半 20dp 是日期标签行（可点），下半 20dp 是刻度线区（点击无响应）。
 *
 * ## D35：日期标签点击跳转
 *
 * 修复前本函数只有绘制：`drawDayLabels` 在 draw lambda 里按
 * `dayIndex * dayWidth - scrollPx` 现算现画标签，算完即丢——
 * **没有任何地方留存标签位置**，于是点击处理器无从判断「这一下点在哪个日期上」，
 * 整条交互链路缺失，表现为「点日期标签没反应」。
 *
 * 修复后三处共用同一份结果（原项目第 93 轮的教训）：
 *
 * | 用途 | 取什么 |
 * |---|---|
 * | 绘制 | [TimelineDayLabelHit.labelLeftPx] 算左缘 |
 * | 命中 | draw 回填进 [tapTargets] 的同一批 `leftPx` / `fullWidthPx` |
 * | 行判据 | [TimelineDayLabelHit.labelRowHeightPx]（刻度尺高度 × 0.5） |
 *
 * 命中判定本身在纯函数 [TimelineDayLabelHit.resolve] 里，本函数只做
 * 「dp→px 换算 + 把结果转成日期」这两件与 Compose 绑定的事。
 */
@Composable
private fun TimelineRuler(
    spanHours: Double,
    scrollPx: Double,
    tickSettingMinutes: Int?,
    viewDate: java.time.LocalDate,
    originDayOffset: Double,
    onLabelTap: ((java.time.LocalDate, Double) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer()
    val tickLabelStyle = TextStyle(
        fontSize = Tokens.Type.captionXxs.fontSize,
        color = Tokens.Color.textTertiary,
    )
    val dateStyle = TextStyle(
        fontSize = Tokens.Type.captionXs.fontSize,
        color = Tokens.Color.textSecondary,
        fontWeight = FontWeight.SemiBold,
    )
    // Tokens.Color.* 是 @Composable getter，必须在组合作用域里先取好再交给 DrawScope
    val bandColor = Tokens.Color.bgSubtle.copy(alpha = 0.5f)
    val dividerColor = Tokens.Color.divider
    val majorTickColor = Tokens.Color.border
    val minorTickColor = Tokens.Color.border.copy(alpha = 0.36f)

    val density = LocalDensity.current
    val rulerHeight = Tokens.Dim.timelineRulerHeight

    // ── D53：刻度密度跳档时的淡入（原项目 `TodoScreen.kt:2148-2206`）──────────
    //
    // 原项目原文：「刻度密度跳档时，旧刻度 160ms 淡出、新刻度 160ms 淡入，
    // 不做整条尺重绘（会闪）」。做法是：步长在 Canvas 外按 `span` 记住，
    // 跳档时把 `densityFade` 从 0 拉到 1，绘制时乘在刻度线与刻度文字的 alpha 上。
    //
    // **不做「旧的一套留着淡出」**（原项目明确否掉）：两套刻度同时画的那 160ms 里，
    // 同一位置会出现两根长度不同的短横，比直接淡入更难读。
    //
    // 为什么 key 取 `spec.minorMinutes` 而不是 `spanHours`：
    // `spanHours` 是连续值，双指缩放每帧都在变，用它做 key 会让动画每帧重启、
    // 永远停在 0。真正要淡入的是「刻度密度换了一套」，而密度只由 `TickSpec` 的两个步长决定。
    //
    // 为什么必须在 Canvas **外**取 `densityFade.value`：draw lambda 里不能起动画
    // （原项目 `TodoScreen.kt:2330-2332` 同一条理由）。
    //
    // ⚠ 首帧不能闪：`Animatable(1f)` 初值给 1，只有真正跳档才 snapTo(0) 再淡入。
    // 若初值给 0，进页面第一眼刻度会是透明的。
    val densityFade = remember { androidx.compose.animation.core.Animatable(1f) }
    // 步长要在组合期就能算出来（做 key 用），与下面 draw lambda 里用的是同一个函数。
    val tickSpecForFade = TimelineTicks.resolve(
        spanHours = TimelineZoom.clampSpan(spanHours),
        settingMinutes = tickSettingMinutes,
    )
    val fadeMs = Tokens.Motion.durationFastMs
    val fadeEase = Tokens.Motion.easeStandard
    LaunchedEffect(tickSpecForFade.minorMinutes) {
        densityFade.snapTo(0f)
        densityFade.animateTo(1f, androidx.compose.animation.core.tween(fadeMs, easing = fadeEase))
    }
    val tickFade = densityFade.value

    // ── 命中所需的三个像素量：全部在组合作用域换算好 ──────────────────────
    // dp→px 换算不放进 draw lambda：draw 里没有 Density 接收者，
    // 且 pointerInput 也需要同两个值（原项目 `TodoScreen.kt:2282-2283` 同样在外层算）。
    val hitSlopPx = with(density) { TimelineDayLabelHit.HIT_SLOP_DP.dp.toPx() }
    val labelRowHeightPx = with(density) {
        TimelineDayLabelHit.labelRowHeightPx(rulerHeight.toPx())
    }
    val labelInsetPx = with(density) { TimelineDayLabelHit.LABEL_INSET_DP.dp.toPx() }
    // 绘制回填槽 + 回调的最新引用
    val tapTargets = remember { DayLabelTapTargets() }
    val currentOnLabelTap = androidx.compose.runtime.rememberUpdatedState(onLabelTap)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(rulerHeight)
            .then(
                // 只有调用方真的给了回调才挂手势：不给就是纯展示，不吃任何触摸
                if (onLabelTap != null) {
                    Modifier.pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val epochDay = TimelineDayLabelHit.resolve(
                                offsetX = offset.x,
                                offsetY = offset.y,
                                labelRowHeightPx = labelRowHeightPx,
                                hitSlopPx = hitSlopPx,
                                targets = tapTargets.targets,
                            ) ?: return@detectTapGestures
                            // 命中表里存的是 epochDay（纯函数无时区依赖），
                            // 这里才还原成日期
                            //
                            // D53：连同**视口宽**一起回传。点日期除了切视图日期，还要
                            // 弹簧滚到该天并居中（原项目 `TodoScreen.kt:1941-2001`），
                            // 而落点换算必须要视口宽；视口宽只有这里（PointerInputScope）拿得到。
                            currentOnLabelTap.value?.invoke(
                                java.time.LocalDate.ofEpochDay(epochDay),
                                size.width.toDouble(),
                            )
                        }
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        val perHour = TimelineZoom.pxPerHour(size.width.toDouble(), spanHours)
        if (perHour <= 0.0) return@Canvas
        val span = TimelineZoom.clampSpan(spanHours)
        val spec = TimelineTicks.resolve(span, tickSettingMinutes)

        // ── 天底色 + 天边界线（与事件区共用同一套）───────────────────────
        drawDayBands(scrollPx, perHour, bandColor, dividerColor)

        // ── 刻度线：画在刻度尺底缘（下半 20dp 的底部）────────────────────
        val rulerBottom = size.height
        drawTicks(
            spec, span, scrollPx, perHour, rulerBottom, measurer, tickLabelStyle,
            majorColor = majorTickColor, minorColor = minorTickColor,
            // D53：密度跳档淡入。`tickFade` 在 Canvas 外取好（draw lambda 内不能起动画）。
            fade = tickFade,
        )

        // ── 日期标签行（上半 20dp）：画的同时回填命中表 ────────────────────
        tapTargets.targets = drawDayLabels(
            scrollPx = scrollPx,
            perHour = perHour,
            measurer = measurer,
            style = dateStyle,
            viewDate = viewDate,
            originDayOffset = originDayOffset,
            insetPx = labelInsetPx,
        )
    }
}

/**
 * 事件区：天底色 + 当前时刻竖线（Canvas）+ 事件块（Compose 布局块）+ 纵向滚动。
 *
 * ## 为什么事件块用 Compose 布局块而不是在 Canvas 里 drawText（D13 决策）
 *
 * 选「原项目方案 B」，理由三条：
 *
 * 1. **30 §3.8 L224-229 要求四档文字**（<24dp 不画 / 24~48dp 不画 / >48dp 标题 /
 *    >120dp 标题+时间）。Canvas 里做要做三件事：`TextMeasurer` 量宽、`TextOverflow.Ellipsis`
 *    手工截断、按可见裁剪区裁切——而 Compose 的 `Text(maxLines = 1, overflow = Ellipsis)`
 *    一行就够，且自动处理 RTL、字体缩放、行高。
 * 2. **30 §3.8 L210 要求热区 `宽 = max(48dp, 块宽)`、高 48dp**。Canvas 里要另算命中矩形
 *    并自己接 `pointerInput`；Compose 布局块外层套一个 `.size()` 的透明 Box 即天然有。
 * 3. **§3.8 三种时间形态要水平渐变**（渐隐/渐显）。`Brush.horizontalGradient` 在
 *    `Modifier.background(brush)` 上直接用，与原项目 `TodoScreen.kt:2658-2672` 同写法。
 *
 * 代价：块的定位不能再靠 `Canvas` 的绘制坐标，改用 `Modifier.offset { IntOffset(...) }`
 * 绝对定位（原项目 `TodoScreen.kt:2630` 同做法）。**横向/纵向坐标系与 D10 完全一致**，
 * 只是把「算出来的 left/top/width/height」从 `drawRoundRect` 参数变成布局偏移。
 *
 * ## 纵向滚动（30 §4 L331）
 *
 * 结构照原项目 `TodoScreen.kt:2535-2544`：
 * ```text
 * Column(verticalScroll)            ← 外层：手势 + 裁剪
 *   └ Box(height = (laneH + gap) × laneCount)   ← 内层：撑出滚动范围
 *       └ 每个块 Modifier.offset(...)            ← 块绝对定位在内层里
 * ```
 * 块是绝对定位的，父级不知道内容多高；不撑这层的话层数超视口就直接画到区域外
 * （原项目注释原文：「一天排了 20 条待办，只能看到前 3 条，剩下 17 条像丢了」）。
 *
 * 纵向滚动与横向手势的共存：`timelineGestures` 的 `detectTransformGestures` 会消费
 * 所有方向的 pan，所以**不能**让它在纵向也生效。这里把块与滚动容器都放在手势层
 * **内部**，靠 `verticalScroll` 先拿到纵向手势（Compose 的滚动容器与 transformGesture
 * 同层时，滚动容器通常先响应）；横向仍由 `timelineGestures` 处理。
 * 这是原项目同样面临的问题，其解法是「纵向时 timelineGestures 一个事件都不消费」，
 * 本实现的等效做法是把滚动容器挂在手势 modifier 的**内层**。
 */
@Composable
private fun TimelineEventArea(
    spanHours: Double,
    scrollPx: Double,
    tickSettingMinutes: Int?,
    showNowLine: Boolean,
    nowMinuteOfToday: Double?,
    viewDateIsToday: Boolean,
    eventMinHeight: Dp,
    blocks: List<TimelineBlock>,
    modifier: Modifier = Modifier,
) {
    // Tokens.Color.* 是 @Composable getter，先在组合作用域取好
    val bandColor = Tokens.Color.bgSubtle.copy(alpha = 0.5f)
    val dividerColor = Tokens.Color.divider
    val nowColor = Tokens.Color.now
    val doneTextColor = Tokens.Color.textTertiary
    val density = LocalDensity.current
    val eventsScrollState = rememberScrollState()

    BoxWithConstraints(modifier = modifier) {
        val viewportWidthPx = constraints.maxWidth.toFloat()
        val viewportHeightPx = constraints.maxHeight.toFloat()
        val perHour = TimelineZoom.pxPerHour(viewportWidthPx.toDouble(), spanHours)
        val span = TimelineZoom.clampSpan(spanHours)
        val dayWidthPx = if (perHour > 0.0) {
            TimelineZoom.dayWidthPx(viewportWidthPx.toDouble(), span)
        } else {
            0.0
        }
        val laneStepDp = eventMinHeight + LANE_GAP
        val laneCount = if (blocks.isEmpty()) 1 else {
            (blocks.maxOfOrNull { it.lane } ?: 0) + 1
        }
        val eventsContentHeight = laneStepDp * laneCount

        // ── ① 底层 Canvas：天底色 + 天边界线 + 当前时刻竖线（不画块）────────
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (perHour <= 0.0) return@Canvas
            drawDayBands(scrollPx, perHour, bandColor, dividerColor)

            // 当前时刻红线：只要「今天」那一列在视口内就画（第 9 节第 54 条），
            // 不限定「视图日期正好是今天」。
            if (showNowLine && nowMinuteOfToday != null) {
                // 今天那一列相对视口左缘的像素
                val todayColumnStart = -scrollPx
                val x = todayColumnStart + nowMinuteOfToday / 60.0 * perHour
                if (x >= 0.0 && x <= size.width.toDouble()) {
                    drawLine(
                        color = nowColor,
                        start = Offset(x.toFloat(), 0f),
                        end = Offset(x.toFloat(), size.height),
                        strokeWidth = 2.dp.toPx(),
                    )
                    drawCircle(
                        color = nowColor,
                        radius = 4.dp.toPx(),
                        center = Offset(x.toFloat() - 3.dp.toPx(), 2.dp.toPx()),
                    )
                }
            }
        }

        // ── ② 事件块层：纵向滚动容器 + 绝对定位的 Compose 块 ────────────────
        //
        // 坐标系（D10 确认，30 §3.8 L209 + §6 L447）：
        //   横向 = 时间：left  = 当天列左缘 + startMinute/60 × perHour
        //                width = (endMinute − startMinute)/60 × perHour，下限 24dp
        //   纵向 = 层号：top   = lane × (事件块最小高度 + 4dp)
        //                height = 事件块最小高度
        if (perHour > 0.0) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(eventsScrollState),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(eventsContentHeight),
                ) {
                    blocks.forEach { block ->
                        val dayStartPx = block.absoluteDayIndex * dayWidthPx - scrollPx
                        val startMinute = block.startMinute ?: block.endMinute ?: return@forEach
                        val endMinute = block.endMinute ?: block.startMinute ?: return@forEach

                        // 横向：按分钟在当天列内定位，宽 = 时长 × 每小时像素（线性映射）。
                        //
                        // ⚠ 两支必须分开（D15 修复，原项目 `TodoScreen.kt:2548-2562`）：
                        //   真实宽 < 24dp → **高密度块**：按真实宽画，下限只补到 2dp（画得出即可）
                        //   真实宽 ≥ 24dp → **按真实宽画，不补**（补了会摧毁 >48dp/>120dp 的文字分档）
                        // 修复前用统一 `coerceAtLeast(24dp)`，把 60 分钟事件从 45px 撑到 66px，
                        // 结果所有块一样宽、文字分档全部失效。
                        val leftPx = dayStartPx + startMinute / 60.0 * perHour
                        val spanMinute = (endMinute - startMinute).coerceAtLeast(1)
                        val realWidthPx = spanMinute / 60.0 * perHour
                        val denseThresholdPx = with(density) { DENSE_THRESHOLD.toPx().toDouble() }
                        val dense = realWidthPx < denseThresholdPx
                        val widthPx = if (dense) {
                            // 高密度：只保证画得出来，不保证宽（可点性由 48dp 热区兜底）
                            realWidthPx.coerceAtLeast(
                                with(density) { DENSE_MIN_DRAW_WIDTH.toPx().toDouble() },
                            )
                        } else {
                            realWidthPx
                        }
                        // 视口外的不画
                        if (leftPx + widthPx <= 0.0 || leftPx >= viewportWidthPx) return@forEach

                        // 纵向：按层号堆叠（不是按分钟）
                        val topDp = laneStepDp * block.lane
                        val widthDp = with(density) { widthPx.toFloat().toDp() }

                        TimelineEventBlock(
                            block = block,
                            widthDp = widthDp,
                            heightDp = eventMinHeight,
                            topDp = topDp,
                            leftDp = with(density) { leftPx.toFloat().toDp() },
                            dense = dense,
                            doneTextColor = doneTextColor,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 单个事件块（§3.8）：色块 + 三档文字 + 热区。
 *
 * 热区（30 §3.8 L210）：**宽 = max(48dp, 块宽)、高 48dp**，热区本身透明、
 * 视觉块不放大。实现方式照原项目 `TodoScreen.kt:2589-2627`：
 * 先放一个透明的热区 Box，再放视觉块——**不是**把可见块撑大
 * （撑大会让相邻块视觉重叠，也破坏「热区重叠时先渲染者优先」的命中规则）。
 */
@Composable
private fun TimelineEventBlock(
    block: TimelineBlock,
    widthDp: Dp,
    heightDp: Dp,
    topDp: Dp,
    leftDp: Dp,
    doneTextColor: Color,
    /** 高密度块（真实宽 < 24dp）：**只画色块，一个文字都不画**（30 §3.8 L226）。 */
    dense: Boolean = false,
) {
    val density = LocalDensity.current
    // 热区：宽 = max(48dp, 块宽)，高 48dp；水平居中到可见块、纵向以块中线对齐
    val hitWidthDp = maxOf(TOUCH_MIN, widthDp)
    val hitLeftDp = leftDp - (hitWidthDp - widthDp) / 2
    val hitTopDp = topDp + heightDp / 2 - TOUCH_MIN / 2

    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    with(density) { hitLeftDp.roundToPx() },
                    with(density) { hitTopDp.roundToPx() },
                )
            }
            .size(hitWidthDp, TOUCH_MIN),
    )
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    with(density) { leftDp.roundToPx() },
                    with(density) { topDp.roundToPx() },
                )
            }
            .size(widthDp, heightDp)
            .clip(RoundedCornerShape(BLOCK_CORNER))
            .background(
                // §3.8 三种时间形态：普通实色 / 渐隐（左实→右透明）/ 渐显（左透明→右实）
                when (block.shape) {
                    BlockShape.FADE_OUT -> Brush.horizontalGradient(
                        0f to block.color.copy(alpha = NORMAL_ALPHA),
                        1f to block.color.copy(alpha = 0f),
                    )
                    BlockShape.FADE_IN -> Brush.horizontalGradient(
                        0f to block.color.copy(alpha = 0f),
                        1f to block.color.copy(alpha = NORMAL_ALPHA),
                    )
                    BlockShape.SOLID -> SolidColor(
                        if (block.done) {
                            block.color.copy(alpha = DONE_ALPHA)
                        } else {
                            block.color.copy(alpha = NORMAL_ALPHA)
                        },
                    )
                },
            )
            .then(
                // 完成态：30% 不透明（上面已处理）+ 1dp 内缩描边，两层视觉便于分辨
                if (block.done) {
                    Modifier.border(1.dp, doneTextColor, RoundedCornerShape(BLOCK_CORNER))
                } else {
                    Modifier
                },
            )
            .padding(horizontal = BLOCK_TEXT_PADDING),
        contentAlignment = Alignment.CenterStart,
    ) {
        // 高密度块：一个文字都不画（30 §3.8 L226）；其余按三档判据
        val tier = if (dense) {
            BlockTextTier.NONE
        } else {
            blockTextTier(with(density) { widthDp.toPx() }.toDouble() / density.density)
        }
        if (tier != BlockTextTier.NONE) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = block.title,
                    color = Tokens.Color.onAccent,
                    style = Tokens.Type.caption,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    // > 120dp：标题可伸缩，把右侧时间挤到末尾；否则标题不占权重
                    modifier = if (tier == BlockTextTier.TITLE_AND_TIME) {
                        Modifier.weight(1f, fill = false)
                    } else {
                        Modifier
                    },
                )
                if (tier == BlockTextTier.TITLE_AND_TIME) {
                    Text(
                        text = blockTimeText(block),
                        color = Tokens.Color.onAccent.copy(alpha = 0.85f),
                        style = Tokens.Type.captionXs,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/**
 * 块内时间文案（§3.8 表）。
 *
 * 单端事件**不拼「开始–结束」**：缺的那一端是 [assignLanes] 补出的绘制边界，
 * 不是真实数据，直接拼会显示成一段真实区间（原项目 `TodoScreen.kt:2732-2736` 同判据）。
 */
private fun blockTimeText(block: TimelineBlock): String = when {
    block.hasStart && !block.hasEnd -> formatClock(block.startMinute ?: 0) + " 开始"
    !block.hasStart && block.hasEnd -> formatClock(block.endMinute ?: 0) + " 结束"
    else -> formatClock(block.startMinute ?: 0) + "–" + formatClock(block.endMinute ?: 0)
}

/**
 * 天底色与天边界线。
 *
 * - 偶数日历日不铺底、奇数日历日铺一层 50% 透明度的 bgSubtle
 * - 每天左缘画 1dp divider 竖线，随滚动移动、不吸附屏幕边缘
 * - 奇偶锚在**日历日**（第 9 节第 12 条）
 */
private fun DrawScope.drawDayBands(scrollPx: Double, perHour: Double, bandColor: Color, lineColor: Color) {
    val dayWidth = perHour * TimelineZoom.HOURS_PER_DAY
    if (dayWidth <= 0.0) return
    val firstDayIndex = kotlin.math.floor(scrollPx / dayWidth).toInt() - 1
    val lastDayIndex = kotlin.math.ceil((scrollPx + size.width) / dayWidth).toInt() + 1
    for (dayIndex in firstDayIndex..lastDayIndex) {
        val left = (dayIndex * dayWidth - scrollPx).toFloat()
        // 奇偶以日历日序号的奇偶为准（第 9 节第 12 条），不用「相对原点的天数」。
        if (dayIndex % 2 != 0) {
            drawRect(
                color = bandColor,
                topLeft = Offset(left, 0f),
                size = Size(dayWidth.toFloat(), size.height),
            )
        }
        drawLine(
            color = lineColor,
            start = Offset(left, 0f),
            end = Offset(left, size.height),
            strokeWidth = 1.dp.toPx(),
        )
    }
}

/** 主 / 小刻度线 + 刻度文字（文字不夹进视口，出屏即被裁掉）。 */
private fun DrawScope.drawTicks(
    spec: TimelineTicks.TickSpec,
    spanHours: Double,
    scrollPx: Double,
    perHour: Double,
    rulerBottom: Float,
    measurer: TextMeasurer,
    labelStyle: TextStyle,
    majorColor: Color,
    minorColor: Color,
    /** D53：密度跳档淡入进度 0→1，乘在刻度线与刻度文字的 alpha 上。 */
    fade: Float = 1f,
) {
    val pxPerMinute = perHour / 60.0
    val totalMinutes = (size.width / pxPerMinute) + 60.0
    val startMinute = ((scrollPx / pxPerMinute) / spec.minorMinutes).toInt() * spec.minorMinutes

    // D53：当前刻度用的是哪一档步长。步长变了才需要重算「主刻度标签」的样式色。
    //
    // ⚠ 颜色必须在这里就乘好 fade，不能等 `measurer.measure` 之后再改 ——
    // `TextMeasurer` 会把颜色烘进 layout result，画完再改是无效的。
    val majorWithFade = majorColor.copy(alpha = majorColor.alpha * fade)
    val minorWithFade = minorColor.copy(alpha = minorColor.alpha * fade)
    val styleWithFade = labelStyle.copy(color = labelStyle.color.copy(alpha = labelStyle.color.alpha * fade))

    var minute = startMinute
    while (minute <= startMinute + totalMinutes) {
        val x = (minute * pxPerMinute - scrollPx).toFloat()
        val isMajor = minute % spec.majorMinutes == 0
        if (x >= -8f && x <= size.width + 8f) {
            if (isMajor) {
                drawLine(
                    color = majorWithFade,
                    start = Offset(x, rulerBottom - 1.dp.toPx()),
                    end = Offset(x, rulerBottom),
                    strokeWidth = 1.dp.toPx(),
                )
                val label = formatClock(minute)
                val measured = measurer.measure(label, styleWithFade)
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(
                        x - measured.size.width / 2f,
                        rulerBottom - 1.dp.toPx() - measured.size.height - 2.dp.toPx(),
                    ),
                )
            } else {
                val width = 4.dp.toPx()
                drawLine(
                    color = minorWithFade,
                    start = Offset(x - width / 2f, rulerBottom - 1.dp.toPx()),
                    end = Offset(x + width / 2f, rulerBottom - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }
        minute += spec.minorMinutes
    }
}

/**
 * 日期标签：`12日` / `1日 11月`（1 日那天追加月份）。
 *
 * 合成宽度 = `X日` 加 1 日当天的 `N月` 与 2dp 间距；排布、裁剪、命中三处共用（第 9 节第 39 条）。
 * 只在「文字完全不可见」时不渲染（右缘 ≤ 0，第 9 节第 41 条）。
 *
 * ## D35：返回命中表
 *
 * 本函数原来返回 `Unit`，标签左缘算完即丢，调用点无从做命中判定。
 * 现在把每个画出来的标签的 `(epochDay, leftPx, fullWidthPx)` 一并返回，
 * 由调用点回填进 [DayLabelTapTargets] 供点击处理读。
 *
 * ⚠ 两个口径必须三处共用，不许各写一份：
 *
 * - **左缘**：一律走 [TimelineDayLabelHit.labelLeftPx]（天格左缘 + inset）。
 *   绘制与命中若各写一次，命中区会整体偏一格 inset，表现为
 *   「文字右半截点不动、左边空白点击反倒会跳」。
 * - **合成宽度**：用 `measured.size.width`。本工程把「N月」拼进**同一个字符串**
 *   再测量（[dayLabelText]），所以这一个宽度天然就是合成宽度——
 *   原项目之所以出坑，是因为它把「X日」与「N月」分成两次 `measure`，
 *   再手工相加，而命中处只用了前者的宽度（第 93 轮根因）。
 *   此处用单次测量，坑不存在；但命中仍必须用这个「含月份」的宽度。
 *
 * @return 本帧实际画出的标签命中表，按天序号升序
 */
private fun DrawScope.drawDayLabels(
    scrollPx: Double,
    perHour: Double,
    measurer: TextMeasurer,
    style: TextStyle,
    viewDate: java.time.LocalDate,
    originDayOffset: Double,
    insetPx: Float,
): List<TimelineDayLabelHit.Target> {
    val dayWidth = perHour * TimelineZoom.HOURS_PER_DAY
    if (dayWidth <= 0.0) return emptyList()
    val firstDayIndex = kotlin.math.floor(scrollPx / dayWidth).toInt() - 1
    val lastDayIndex = kotlin.math.ceil((scrollPx + size.width) / dayWidth).toInt() + 1
    val labelTop = 2.dp.toPx()
    val targets = ArrayList<TimelineDayLabelHit.Target>(lastDayIndex - firstDayIndex + 1)

    for (dayIndex in firstDayIndex..lastDayIndex) {
        val date = dayDateOf(viewDate, originDayOffset, dayIndex) ?: continue
        val label = dayLabelText(date)
        val measured = measurer.measure(label, style)
        val fullWidth = measured.size.width.toFloat()
        // 左缘与命中共用同一个算式（天格左缘 + inset）
        val left = TimelineDayLabelHit.labelLeftPx(
            dayIndex = dayIndex,
            dayWidthPx = dayWidth,
            scrollPx = scrollPx,
            insetPx = insetPx,
        )
        // 完全滑出左侧才不画（原项目第 30 轮「到边缘不要直接消失」：
        // 判据必须用合成宽度，否则「N月」还有一截在屏内时整块就被跳过了）
        if (left + fullWidth <= 0f) continue
        drawText(
            textLayoutResult = measured,
            topLeft = Offset(left, labelTop),
        )
        targets += TimelineDayLabelHit.Target(
            epochDay = date.toEpochDay(),
            leftPx = left,
            fullWidthPx = fullWidth,
        )
    }
    return targets
}

/**
 * 第 [dayIndex] 天对应的日历日期。
 *
 * 块与日期都按「相对画布原点」定位，而原点对应 [viewDate] 偏移 [originDayOffset] 天。
 */
internal fun dayDateOf(
    viewDate: java.time.LocalDate,
    originDayOffset: Double,
    dayIndex: Int,
): java.time.LocalDate? = runCatching {
    viewDate.plusDays((dayIndex - originDayOffset).toLong())
}.getOrNull()

/**
 * 日期标签文案：`12日`；1 日那天追加 ` 11月`（月份用数字 + 月）。
 *
 * 30 号文档 §3.7：今天用主色，其余二级文字色；配色由绘制点决定，文案只出「X日 / N月」。
 */
internal fun dayLabelText(date: java.time.LocalDate): String =
    if (date.dayOfMonth == 1) "${date.dayOfMonth}日 ${date.monthValue}月" else "${date.dayOfMonth}日"

/** 分钟数 → `HH:mm`。 */
private fun formatClock(minuteOfDay: Int): String {
    val normalized = ((minuteOfDay % 1440) + 1440) % 1440
    val hour = normalized / 60
    val minute = normalized % 60
    return "${if (hour < 10) "0$hour" else "$hour"}:${if (minute < 10) "0$minute" else "$minute"}"
}

/**
 * 事件块（§3.8）：普通块 / 渐隐块 / 渐显块三种时间形态 + 三档文字。
 *
 * ## 坐标系（D10 修复后的唯一真相，30 §3.8 L209 + §6 L447）
 *
 * | 轴 | 代表什么 | 算式 |
 * |---|---|---|
 * | **横向** | **时间**（0:00 → 24:00 的连续分钟） | `left = 当天列左缘 + startMinute/60 × perHour`<br>`width = (endMinute − startMinute)/60 × perHour`（下限 24dp） |
 * | **纵向** | **层号**（不是时间！） | `top = lane × (事件块最小高度 + 4dp)`<br>`height = 事件块最小高度`（默认 40dp） |
 *
 * 纵向用层的依据：30 §6 L447「按天分组后贪心分层：同层区间互不相交，重叠的往下一层放；
 * 层高 = 事件块最小高度 + 4dp 间隙」，与原项目 `TodoViewModel.kt:884-899 layerSameDay`
 * 的 `laneEnds.indexOfFirst { it <= e.startMinute }` 完全一致。
 *
 * §4「纵向滚动事件区」说的是「层数多到超出视口时用纵向滚动承载」——纵向承载的是**层**，
 * 不是时间。两处不矛盾（原项目 `TodoScreen.kt:2540` 的 `eventsScrollState` 即此用途）。
 *
 * 事件块的数据模型（课程 / 待办 / 日程的合并块）依赖 eng-b-domain 的装载口径，
 * 当前用 [TimelineBlock] 表达最小必要字段，装载与分层由调用方完成。
 */
data class TimelineBlock(
    /** 块自带**绝对日期**（不得存「相对视图日期的偏移」，第 9 节第 13 条）。 */
    val absoluteDayIndex: Int,
    val startMinute: Int?,
    val endMinute: Int?,
    val title: String,
    val color: Color,
    val done: Boolean = false,
    val id: Long = 0L,
    /**
     * 纵向层号，从 0 开始（D10 新增）。
     *
     * 由调用方用 [assignLanes] 按「同一天、同层区间互不相交」的贪心算法算出；
     * 默认 0 = 单层，等价于「没有重叠」的常见情形。
     */
    val lane: Int = 0,
    // ── 端点真实性（§3.8 三种时间形态的判据）──────────────────────────────
    //
    // **不能用 `startMinute != null` 判**：`assignLanes` 的 `expandSingleEnded`
    // 会给单端事件补出一个「绘制边界」（30 §6 L448「缺的那一端先按 180 分钟展开」），
    // 补完之后两个字段都非 null，真实的「有没有端点」信息就丢了。
    // 所以由调用方按原始数据各给一个布尔。

    /** 开始时刻是**真实**数据（不是 [assignLanes] 补出的绘制边界）。 */
    val hasStart: Boolean = startMinute != null,
    /** 结束时刻是**真实**数据（不是 [assignLanes] 补出的绘制边界）。 */
    val hasEnd: Boolean = endMinute != null,
) {
    /** 该块的时间形态。 */
    val shape: BlockShape
        get() = when {
            hasStart && hasEnd -> BlockShape.SOLID
            hasStart -> BlockShape.FADE_OUT
            hasEnd -> BlockShape.FADE_IN
            else -> BlockShape.SOLID
        }
}

/**
 * 单端事件补出的绘制边界上限（分钟）：**180 分钟 = 3 小时**。
 *
 * 逐字取自 30 §6 L448「缺的那一端先按 180 分钟展开，再按『同一天同层内相邻事件』收窄，
 * 上限仍是 180 分钟」，与原项目 `TodoViewModel.kt` 的 `SINGLE_ENDED_MAX_MIN` 同值。
 */
const val SINGLE_ENDED_MAX_MIN: Int = 180

/**
 * 贪心分层（30 §6 L447）：**先按天分组，再逐天分层**。
 *
 * 算法逐字照搬原项目 `TodoViewModel.kt:884-899 layerSameDay`：
 * 按开始时刻排序，依次放进「已空出来的最低层」；没有空层就新开一层。
 * 这是「区间着色」的标准贪心解，保证同层区间互不相交。
 *
 * **必须先按天分组**（原项目 `TodoViewModel.kt:821-825` 有专门说明）：
 * 分钟数是「相对各自那天 0:00」的，12 日 23:00 与 13 日 00:30 在分钟坐标上不该互相占位。
 * 混在一起分层会让两天的块互相挤，表现为某天莫名空档、另一天被挤到第 3、4 层。
 *
 * 单端事件（只有开始或只有结束）参与分层前先补出绘制边界（[expandSingleEnded]），
 * 否则 `endMinute == null` 时无法判断「这一层腾出来了没有」。
 *
 * @return 每个块带 `lane` 的新列表；输入顺序不变。
 */
fun assignLanes(blocks: List<TimelineBlock>): List<TimelineBlock> {
    if (blocks.isEmpty()) return blocks
    // 用**列表下标**做身份键，不用 `id`：
    // `blocksOf` 里待办传 `item.id`、课程传 `item.courseId`、日程传 `item.planId`，
    // 三张表的自增 id 会撞（todo#1 与 course#1 同时存在），拿 id 当键会把两条块判成同一条。
    val expanded = expandSingleEnded(blocks)
    val laneOf = MutableList(expanded.size) { 0 }
    val byDay = expanded.withIndex().groupBy { it.value.absoluteDayIndex }.toSortedMap()
    byDay.forEach { (_, sameDay) ->
        val sorted = sameDay.sortedWith(
            compareBy(
                { it.value.startMinute ?: Int.MAX_VALUE },
                { it.value.endMinute ?: Int.MAX_VALUE },
                { it.index },
            ),
        )
        val laneEnds = mutableListOf<Int>()
        sorted.forEach { ix ->
            val b = ix.value
            val start = b.startMinute ?: return@forEach
            val end = b.endMinute ?: start + 1
            var lane = laneEnds.indexOfFirst { it <= start }
            if (lane == -1) {
                lane = laneEnds.size
                laneEnds.add(end)
            } else {
                laneEnds[lane] = end
            }
            laneOf[ix.index] = lane
        }
    }
    return expanded.mapIndexed { i, b -> b.copy(lane = laneOf[i]) }
}

/**
 * 单端事件的绘制边界（30 §6 L448、§7「待办只有一端时刻」）。
 *
 * - **渐隐型**（有开始无结束）：`endMinute = min(同层下一条的真实开始, start + 180)`
 * - **渐显型**（有结束无开始）：`startMinute = max(同层上一条的真实结束, end − 180)`
 *
 * 「上一条 / 下一条」只在**同一条层**内找：不同层的块在屏幕上纵向错开、不共享时间带，
 * 让它们互相截断会让块莫名变短（原项目 `TodoViewModel.kt:842-843` 明写此坑）。
 *
 * 本函数是分层的**前置步骤**，所以它只能「先粗排一次层」再收窄 —— 与
 * 原项目「先 `layerSameDay` 得到 lane，再 `resolveSingleEndedBounds` 按 lane 收窄」
 * 的顺序一致（`TodoViewModel.kt:833`）。
 */
private fun expandSingleEnded(blocks: List<TimelineBlock>): List<TimelineBlock> {
    val none = blocks.none { it.startMinute == null || it.endMinute == null }
    if (none) return blocks

    // 第一遍：给单端块补一个「临时边界」，让它能参与分层
    val provisional = blocks.map { b ->
        when {
            b.startMinute != null && b.endMinute == null ->
                b.copy(endMinute = b.startMinute + SINGLE_ENDED_MAX_MIN)
            b.startMinute == null && b.endMinute != null ->
                b.copy(startMinute = b.endMinute - SINGLE_ENDED_MAX_MIN)
            else -> b
        }
    }

    // 粗排层（此时两端都有值，可直接用同一个贪心）。键同样用下标，不用 id。
    val roughLane = MutableList(provisional.size) { 0 }
    provisional.withIndex().groupBy { it.value.absoluteDayIndex }.forEach { (_, sameDay) ->
        val sorted = sameDay.sortedWith(
            compareBy(
                { it.value.startMinute ?: 0 },
                { it.value.endMinute ?: 0 },
                { it.index },
            ),
        )
        val laneEnds = mutableListOf<Int>()
        sorted.forEach { ix ->
            val b = ix.value
            val start = b.startMinute ?: return@forEach
            val end = b.endMinute ?: return@forEach
            var lane = laneEnds.indexOfFirst { it <= start }
            if (lane == -1) {
                lane = laneEnds.size
                laneEnds.add(end)
            } else {
                laneEnds[lane] = end
            }
            roughLane[ix.index] = lane
        }
    }

    // 第二遍：只在同层内按「相邻真实端点」收窄单端块
    val realStart = blocks.map { it.startMinute }
    val realEnd = blocks.map { it.endMinute }
    return provisional.mapIndexed { i, b ->
        val lane = roughLane[i]
        val sameLane = provisional.indices
            .filter { provisional[it].absoluteDayIndex == b.absoluteDayIndex && roughLane[it] == lane }
            .sortedWith(
                compareBy(
                    { provisional[it].startMinute ?: 0 },
                    { provisional[it].endMinute ?: 0 },
                    { it },
                ),
            )
        val idx = sameLane.indexOf(i)
        when {
            // 渐隐：找**后面最近的**真实开始时刻
            realStart[i] != null && realEnd[i] == null -> {
                val nextStart = sameLane.drop(idx + 1)
                    .firstOrNull { realStart[it] != null }
                    ?.let { provisional[it].startMinute }
                val cap = realStart[i]!! + SINGLE_ENDED_MAX_MIN
                val end = minOf(nextStart ?: cap, cap).coerceAtLeast(realStart[i]!! + 1)
                b.copy(endMinute = end)
            }
            // 渐显：找**前面最近的**真实结束时刻
            realStart[i] == null && realEnd[i] != null -> {
                val prevEnd = sameLane.take(idx)
                    .lastOrNull { realEnd[it] != null }
                    ?.let { provisional[it].endMinute }
                val floor = realEnd[i]!! - SINGLE_ENDED_MAX_MIN
                val start = maxOf(prevEnd ?: floor, floor).coerceAtMost(realEnd[i]!! - 1)
                b.copy(startMinute = start)
            }
            else -> b
        }
    }
}

enum class BlockShape { SOLID, FADE_OUT, FADE_IN }

/**
 * 块内文字三档判定（30 §3.8 L224-229）。
 *
 * | 可见宽 | 呈现 |
 * |---|---|
 * | < 24dp | 高密度：只画色块（**由调用方的 `dense` 分支处理**，本函数也返回 NONE 兜底） |
 * | ≤ 48dp | 只画色块，不画文字 |
 * | > 48dp | 画标题（12sp 中等，单行，超出「…」收尾） |
 * | > 120dp | 标题 + 右侧时间（11sp，等宽数字） |
 *
 * 与文档逐条对应；原项目 `TodoScreen.kt:2699-2725` 同判据（`dense` / `wDp > 48.dp` / `wDp > 120.dp`）。
 */
enum class BlockTextTier { NONE, TITLE, TITLE_AND_TIME }

fun blockTextTier(visibleWidthDp: Double): BlockTextTier = when {
    visibleWidthDp <= 48.0 -> BlockTextTier.NONE
    visibleWidthDp <= 120.0 -> BlockTextTier.TITLE
    else -> BlockTextTier.TITLE_AND_TIME
}
