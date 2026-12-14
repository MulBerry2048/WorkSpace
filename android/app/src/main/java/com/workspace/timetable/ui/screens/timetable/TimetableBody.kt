package com.workspace.timetable.ui.screens.timetable

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.matchParentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.workspace.timetable.ui.screens.timetable.geometry.GridGeometry
import com.workspace.timetable.ui.screens.timetable.logic.PeriodMath
import com.workspace.timetable.ui.screens.timetable.model.PageStateLogic
import com.workspace.timetable.ui.screens.timetable.render.CenterEmptyHint
import com.workspace.timetable.ui.screens.timetable.render.CourseBlockCard
import com.workspace.timetable.ui.screens.timetable.render.PeriodAxisCell
import com.workspace.timetable.ui.screens.timetable.render.SkeletonGrid
import com.workspace.timetable.ui.screens.timetable.render.TodayColumnStrip
import com.workspace.timetable.ui.screens.timetable.render.WeekDayCell
import com.workspace.timetable.ui.screens.timetable.render.axisTextsFor
import com.workspace.timetable.ui.screens.timetable.state.CourseTableState
import com.workspace.timetable.ui.tokens.Course
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 主表头 + 星期表头 + 网格区（10 §2.3 / §2.4 / §2.5 / §2.6 / §2.8）。
 *
 * 钉死行为严格按 10 §2.1：主表头（40dp）与星期表头（56dp）滚动时都**不动**，
 * 只有网格内部纵向滚动。
 */
@Composable
internal fun TimetableBody(
    state: CourseTableState,
    showSkeleton: Boolean,
) {
    val widthDp = state.screenWidthDp
    val axisWidth = GridGeometry.axisWidthDp(widthDp).dp
    val columns = state.visibleColumns
    val columnWidth: Dp = if (columns.isEmpty()) {
        0.dp
    } else {
        GridGeometry.columnWidthDp(widthDp, columns.size).dp
    }
    val rowHeight: Dp = state.actualRowHeightDp.dp

    Column(modifier = Modifier.fillMaxWidth()) {
        WeekHeader(
            state = state,
            axisWidth = axisWidth,
            columnWidth = columnWidth,
            columns = columns,
        )

        if (showSkeleton) {
            SkeletonGrid(
                axisWidth = axisWidth,
                columnWidth = columnWidth,
                rowHeight = rowHeight,
                rowCount = SKELETON_ROWS,
                columns = columns.size.coerceAtLeast(1),
                modifier = Modifier.weight(1f),
            )
        } else {
            GridBody(
                state = state,
                axisWidth = axisWidth,
                columnWidth = columnWidth,
                columns = columns,
                rowHeight = rowHeight,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * 主表头（`第 N 周` + 回到本周蓝圆）与星期表头（月份角格 + 日期格）。
 */
@Composable
private fun WeekHeader(
    state: CourseTableState,
    axisWidth: Dp,
    columnWidth: Dp,
    columns: List<Int>,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        // 主表头：高固定 = 节次轴宽（10 §2.1 第 3 块）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(axisWidth)
                .background(Tokens.Color.bgSubtle)
                .padding(horizontal = Tokens.Dim.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "第 ${state.visualWeek} 周",
                style = Tokens.Type.caption.copy(fontSize = 12.sp),
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            // 回到本周蓝圆：圆直径取令牌 `statusbarOffset` 之外的 `space5`（16dp）档；
            // **已在本周时降为 8% 且不可点**（10 §2.5）
            val atCurrentWeek = state.visualWeek == state.systemWeek
            Box(
                modifier = Modifier
                    .size(Tokens.Dim.space5)
                    .background(
                        Tokens.Color.primary.copy(alpha = if (atCurrentWeek) 0.08f else 0.22f),
                        RoundedCornerShape(Tokens.Dim.radiusFull),
                    ),
            )
        }

        // 星期表头：月份角格 + 日期格，高固定 56dp（10 §2.1 第 4 块）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.weekbarHeight)
                .background(Tokens.Color.bgPage),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 月份角格：宽 = 节次轴宽（10 §2.6）
            Box(
                modifier = Modifier
                    .width(axisWidth)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "${state.visualWeek}周",
                    style = Tokens.Type.micro,
                    color = Tokens.Color.textTertiary,
                    maxLines = 1,
                )
            }
            columns.forEach { day ->
                WeekDayCell(
                    dayOfWeek = day,
                    dayNumber = weekendDayNumber(state, day),
                    isToday = day == state.systemWeekday,
                    sameWeekdayMarker = false,
                    dimmed = false,
                    modifier = Modifier.width(columnWidth),
                )
            }
        }

        Spacer(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Tokens.Color.divider),
        )
    }
}

/**
 * 网格主体。
 *
 * 结构上刻意让「节次轴」与「七列内容」处在**同一个纵向滚动容器**里：
 * 两者各自挂 `verticalScroll` 会得到两个互不同步的滚动位置，
 * 表现为行标与课程块逐行错开（10 §9 第 8 条的同一类故障）。
 */
@Composable
private fun GridBody(
    state: CourseTableState,
    axisWidth: Dp,
    columnWidth: Dp,
    columns: List<Int>,
    rowHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val scroll = rememberScrollState()
    val contentWidth = columnWidth * columns.size.coerceAtLeast(1)
    val contentHeight = rowHeight * state.periodCount

    Box(modifier = modifier.fillMaxWidth()) {
        Row(modifier = Modifier.fillMaxSize().verticalScroll(scroll)) {
            // ── 节次轴：整条一起抬到课程块之上（z = 5，10 §9 第 10 条）──
            Column(modifier = Modifier.width(axisWidth)) {
                for (p in 1..state.periodCount) {
                    val lines = PeriodMath.showTimeLines(
                        screenWidthDp = state.screenWidthDp,
                        showPeriodTime = state.showPeriodTime,
                        fontScale = state.fontScale,
                        actualRowHeightDp = state.actualRowHeightDp,
                    )
                    val (start, end) = axisTextsFor(
                        indexNum = p,
                        table = emptyList(),
                        periodMinutes = PeriodMath.FALLBACK_PERIOD_MINUTES,
                        breakMinutes = PeriodMath.FALLBACK_BREAK_MINUTES,
                    )
                    PeriodAxisCell(
                        indexNum = p,
                        actualRowHeight = rowHeight,
                        timeLines = lines,
                        startText = start,
                        endText = end,
                    )
                }
            }

            // ── 七列区：横向平移 1:1 跟手（11 §3.1）──
            Box(modifier = Modifier.clipToBounds()) {
                Box(
                    modifier = Modifier
                        .width(contentWidth)
                        .height(contentHeight),
                ) {
                    // 今日竖条（10 §2.8 第 4 层）：整条从表头下沿直通网格底
                    val todayColumn = GridGeometry.columnIndexOfDay(
                        columns,
                        state.systemWeekday,
                    )
                    if (todayColumn != null) {
                        TodayColumnStrip(
                            columnWidth = columnWidth,
                            offsetX = columnWidth * todayColumn,
                            height = contentHeight,
                        )
                    }

                    // 网格线（10 §2.8 第 3 层）
                    if (state.gridLineVisible) {
                        GridLines(
                            columnWidth = columnWidth,
                            columnCount = columns.size,
                            rowHeight = rowHeight,
                            rowCount = state.periodCount,
                        )
                    }

                    // 课程块：按绘制顺序覆盖，**不并排、不堆叠、不做「+N」**（00 §8）
                    state.blocks.forEach { block ->
                        if (!PageStateLogic.shouldDrawBlock(block, state.periodCount)) return@forEach
                        // 块左缘相对七列区：列宽 × 列号 + 1dp 缝（10 §2.4 去掉轴宽与位移）
                        val columnIndex = GridGeometry.columnIndexOfDay(columns, block.dayOfWeek)
                            ?: return@forEach
                        val left = columnWidth * columnIndex + GridGeometry.BLOCK_GAP.dp
                        val top = GridGeometry.courseBlockTopDp(
                            state.actualRowHeightDp,
                            block.startPeriod,
                        ).dp
                        val span = GridGeometry.spanPeriods(
                            block.startPeriod,
                            block.endPeriod,
                        )
                        val blockHeight = GridGeometry.courseBlockHeightDp(
                            state.actualRowHeightDp,
                            span,
                        ).dp
                        CourseBlockCard(
                            block = block,
                            actualRowHeight = rowHeight,
                            columnWidth = columnWidth,
                            blockHeight = blockHeight,
                            titleFontSizeSp = state.blockTitleFontSizeSp,
                            opacity = if (block.isCurrentWeek) {
                                state.blockOpacity
                            } else {
                                Course.OPACITY_OTHER_WEEK
                            },
                            pressed = false,
                            highlight = state.highlightCourseId == block.courseId,
                            narrowScreen = state.screenWidthDp <= GridGeometry.BREAKPOINT_NARROW,
                            fontScale = state.fontScale,
                            onClick = { state.openDetail(it) },
                            modifier = Modifier.offset(x = left, y = top),
                        )
                    }

                    // 中央无课提示（10 §2.8 第 7 层）
                    if (state.showCenterEmptyHint) {
                        CenterEmptyHint(modifier = Modifier.matchParentSize())
                    }
                }
            }
        }
    }
}

/** 网格线：横线 P 条 + 竖线 C+1 条，1dp `colorDivider`（10 §2.8 第 3 层）。 */
@Composable
private fun GridLines(
    columnWidth: Dp,
    columnCount: Int,
    rowHeight: Dp,
    rowCount: Int,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        for (r in 1..rowCount) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .offset(y = rowHeight * r - 1.dp)
                    .background(Tokens.Color.divider),
            )
        }
        for (c in 0..columnCount) {
            Spacer(
                Modifier
                    .width(1.dp)
                    .height(rowHeight * rowCount)
                    .offset(x = columnWidth * c)
                    .background(Tokens.Color.divider),
            )
        }
    }
}

/** 骨架行数（10 §4：固定 13 行）。 */
private const val SKELETON_ROWS: Int = 13

/**
 * 某列在「本周 7 天」中的日号（1~7）。
 *
 * 真实日历映射需要「开学时间 + 当前周」算绝对日期，属课表设置（eng-a-core）的契约；
 * 未就位前用「周内第几天」占位，且**不影响周次、网格与课程块定位**。
 * TODO(eng-a-core): 开学时间契约到位后替换为绝对日期。
 */
private fun weekendDayNumber(state: CourseTableState, dayOfWeek: Int): Int = dayOfWeek
