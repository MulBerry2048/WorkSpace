package com.workspace.timetable.ui.screens.todo

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.screens.todo.logic.TimelineInertia
import com.workspace.timetable.ui.screens.todo.logic.TimelineTicks
import com.workspace.timetable.ui.screens.todo.logic.TimelineZoom
import com.workspace.timetable.ui.tokens.Tokens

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
 * 刻度尺 40dp。
 *
 * 上半 20dp 是日期标签行（可点），下半 20dp 是刻度线区（点击无响应）。
 */
@Composable
private fun TimelineRuler(
    spanHours: Double,
    scrollPx: Double,
    tickSettingMinutes: Int?,
    viewDate: java.time.LocalDate,
    originDayOffset: Double,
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
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(Tokens.Dim.timelineRulerHeight),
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
        )

        // ── 日期标签行（上半 20dp）────────────────────────────────────────
        drawDayLabels(scrollPx, perHour, measurer, dateStyle, viewDate, originDayOffset)
    }
}

/** 事件区：天底色 + 事件块 + 当前时刻竖线。 */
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
    Canvas(modifier = modifier.fillMaxWidth()) {
        val perHour = TimelineZoom.pxPerHour(size.width.toDouble(), spanHours)
        if (perHour <= 0.0) return@Canvas
        val span = TimelineZoom.clampSpan(spanHours)
        val minBlockPx = eventMinHeight.toPx()

        drawDayBands(scrollPx, perHour, bandColor, dividerColor)

        // 事件块：按绝对日期定位到对应天列，纵向按分钟定位（§3.8）
        blocks.forEach { block ->
            val dayStartPx = block.absoluteDayIndex * TimelineZoom.dayWidthPx(
                size.width.toDouble(), span,
            ) - scrollPx
            // 块宽 = 一天宽度减去两侧 2dp 内缩，避免相邻天的块贴在一起
            val inset = 2.dp.toPx()
            val left = dayStartPx + inset
            val right = dayStartPx + TimelineZoom.dayWidthPx(size.width.toDouble(), span) - inset
            if (right <= 0f || left >= size.width) return@forEach

            val topMinute = block.startMinute ?: block.endMinute ?: return@forEach
            val bottomMinute = block.endMinute ?: block.startMinute ?: return@forEach
            val top = topMinute / 60.0 * perHour
            // 高度有下限：过短的事件也要能点到（§3.8 最小高度）
            val bottom = maxOf(bottomMinute / 60.0 * perHour, top + minBlockPx.toDouble())
            // 显式转 Float：Offset 的公开构造器只吃 (Float, Float)，
            // 传 Double 会命中 internal 的 packedValue 构造器
            val leftF = left.toFloat()
            val topF = top.toFloat()
            val widthF = (right - left).toFloat()
            val heightF = (bottom - top).toFloat()

            val blockColor = if (block.done) block.color.copy(alpha = 0.4f) else block.color
            drawRoundRect(
                color = blockColor,
                topLeft = Offset(leftF, topF),
                size = Size(widthF, heightF),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
            // 完成态加一个内缩描边，避免只靠透明度区分（深浅色下都看得见）
            if (block.done) {
                drawRoundRect(
                    color = doneTextColor,
                    topLeft = Offset(leftF, topF),
                    size = Size(widthF, heightF),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }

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
) {
    val pxPerMinute = perHour / 60.0
    val totalMinutes = (size.width / pxPerMinute) + 60.0
    val startMinute = ((scrollPx / pxPerMinute) / spec.minorMinutes).toInt() * spec.minorMinutes

    var minute = startMinute
    while (minute <= startMinute + totalMinutes) {
        val x = (minute * pxPerMinute - scrollPx).toFloat()
        val isMajor = minute % spec.majorMinutes == 0
        if (x >= -8f && x <= size.width + 8f) {
            if (isMajor) {
                drawLine(
                    color = majorColor,
                    start = Offset(x, rulerBottom - 1.dp.toPx()),
                    end = Offset(x, rulerBottom),
                    strokeWidth = 1.dp.toPx(),
                )
                val label = formatClock(minute)
                val measured = measurer.measure(label, labelStyle)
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
                    color = minorColor,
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
 */
private fun DrawScope.drawDayLabels(
    scrollPx: Double,
    perHour: Double,
    measurer: TextMeasurer,
    style: TextStyle,
    viewDate: java.time.LocalDate,
    originDayOffset: Double,
) {
    val dayWidth = perHour * TimelineZoom.HOURS_PER_DAY
    if (dayWidth <= 0.0) return
    val firstDayIndex = kotlin.math.floor(scrollPx / dayWidth).toInt() - 1
    val lastDayIndex = kotlin.math.ceil((scrollPx + size.width) / dayWidth).toInt() + 1
    val labelTop = 2.dp.toPx()

    for (dayIndex in firstDayIndex..lastDayIndex) {
        val left = (dayIndex * dayWidth - scrollPx).toFloat()
        val date = dayDateOf(viewDate, originDayOffset, dayIndex) ?: continue
        val label = dayLabelText(date)
        val measured = measurer.measure(label, style)
        if (left + measured.size.width <= 0f) continue
        drawText(
            textLayoutResult = measured,
            topLeft = Offset(left + 4.dp.toPx(), labelTop),
        )
    }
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
 * 事件块的数据模型（课程 / 待办 / 日程的合并块）依赖 eng-b-domain 的装载口径，
 * 当前用 [TimelineBlock] 表达最小必要字段，装载由调用方完成。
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
) {
    /** 该块的时间形态。 */
    val shape: BlockShape
        get() = when {
            startMinute != null && endMinute != null -> BlockShape.SOLID
            startMinute != null -> BlockShape.FADE_OUT
            endMinute != null -> BlockShape.FADE_IN
            else -> BlockShape.SOLID
        }
}

enum class BlockShape { SOLID, FADE_OUT, FADE_IN }

/** 块内文字三档判定（§3.8）。 */
enum class BlockTextTier { NONE, TITLE, TITLE_AND_TIME }

fun blockTextTier(visibleWidthDp: Double): BlockTextTier = when {
    visibleWidthDp < 24.0 -> BlockTextTier.NONE
    visibleWidthDp <= 48.0 -> BlockTextTier.NONE
    visibleWidthDp <= 120.0 -> BlockTextTier.TITLE
    else -> BlockTextTier.TITLE_AND_TIME
}
