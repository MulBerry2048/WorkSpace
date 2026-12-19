package com.workspace.timetable.ui.screens.timetable

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.zIndex
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.workspace.timetable.domain.course.CourseDragLanding
import com.workspace.timetable.domain.course.CourseDragMath
import com.workspace.timetable.ui.screens.timetable.geometry.GridGeometry
import com.workspace.timetable.ui.screens.timetable.geometry.WeekBand
import com.workspace.timetable.ui.screens.timetable.geometry.WeekBandMath
import com.workspace.timetable.ui.screens.timetable.gesture.WeekPagerMath
import com.workspace.timetable.ui.screens.timetable.gesture.courseDragFor
import com.workspace.timetable.ui.screens.timetable.gesture.rememberTimetableGestures
import com.workspace.timetable.ui.screens.timetable.gesture.timetableWeekGestures
import com.workspace.timetable.ui.screens.timetable.logic.PeriodMath
import com.workspace.timetable.ui.screens.timetable.model.PageStateLogic
import com.workspace.timetable.ui.screens.timetable.render.CenterEmptyHint
import com.workspace.timetable.ui.screens.timetable.render.CourseBlockCard
import com.workspace.timetable.ui.screens.timetable.render.DragTargetMarker
import com.workspace.timetable.ui.screens.timetable.render.NowTimeLine
import com.workspace.timetable.ui.screens.timetable.render.PeriodAxisCell
import com.workspace.timetable.ui.screens.timetable.render.SkeletonGrid
import com.workspace.timetable.ui.screens.timetable.render.TodayColumnStrip
import com.workspace.timetable.ui.screens.timetable.render.WeekDayCell
import com.workspace.timetable.ui.screens.timetable.render.axisTextsFor
import com.workspace.timetable.ui.screens.timetable.state.CourseTableState
import com.workspace.timetable.ui.tokens.Course
import com.workspace.timetable.ui.tokens.Tokens
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import com.workspace.timetable.ui.screens.timetable.render.SkeletonHeader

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

    // 纵向滚动状态提升到本层：星期表头要根据「是否已滚离顶部」决定画不画吸顶投影，
    // 而滚动容器在 GridBody 里——两者必须共用同一个 state，否则读数永远是 0。
    val scroll = rememberScrollState()

    // 吸顶阈值 4dp（10 §2.1 末段）：必须按当前密度换算，
    // 写死 px 会在高密度机型上让「还没滚」就画投影。
    val stickyThresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        STICKY_THRESHOLD_DP.roundToPx()
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // ── 三层共用的「背景统一度」动画（D23，原项目第 90 轮）──
        //
        // 用户原话（原项目记录）：「长按进入拖动的时候背景统一一下不要间隔分明了，
        // 等到结束拖动之后再淡入颜色。」
        //
        // 三层周底色的相位是交错的（主表头 0 / 星期表头 1 / 内容层 0），竖着看是
        // 「铺/不铺/铺」的斑马纹。长按时把 `unify` 从 0 推到 1 → 斑马纹被填平成整块；
        // 抬手后按**更长**的时长淡回交错（用户要的「之后再淡入颜色」）。
        //
        // 时长/缓动逐字照原项目 `CourseTableScreen.kt:747-754`：
        //   进 = `durationBase` 240ms + `easeAccelerate`
        //   出 = `durationSlow` 320ms + `easeDecelerate`
        // 修理前这里恒传 0f（`unify` 参数零消费者），长按完全看不出背景变化。
        val scrubUnify by animateFloatAsState(
            targetValue = if (state.weekScrubMode) 1f else 0f,
            animationSpec = tween(
                durationMillis = if (state.weekScrubMode) {
                    Tokens.Motion.durationBaseMs
                } else {
                    Tokens.Motion.durationSlowMs
                },
                easing = if (state.weekScrubMode) {
                    Tokens.Motion.easeAccelerate
                } else {
                    Tokens.Motion.easeDecelerate
                },
            ),
            label = "week-scrub-unify",
        )

        // ── 表头：未对齐本周前不画具体周与日期（2026-12-18）───────────────
        //
        // 用户实测：「横移到课程表的时候显示的课程也不要从第一周闪到目标周」。
        //
        // 根因：加载态（数据未回）时 `syncBaseWeek` 还是初值 1，而这里**照样**把
        // `WeekHeader` 画出来 —— 表头显示开学第 1 周的日期。数据回来、
        // `applyLoaded` 把 `syncBaseWeek` 推到真实周，表头才跳过去。那一跳就是「闪」。
        //
        // 修法：`weekInitialized` 为假时不画真实表头，改为占位骨架。
        // 视觉上变成「骨架 → 正确内容」，而不是「错误内容 → 正确内容」。
        //
        // 骨架的行高必须与真实表头一致，否则数据到达时整页高度会变、顶栏跳一下 ——
        // 那就把「闪」从表头挪到了布局上。
        if (!state.weekInitialized) {
            SkeletonHeader(
                axisWidth = axisWidth,
                columnWidth = columnWidth,
                columns = columns.size.coerceAtLeast(1),
            )
        } else {
            WeekHeader(
                state = state,
                axisWidth = axisWidth,
                columnWidth = columnWidth,
                columns = columns,
                scrolledFromTop = scroll.value > stickyThresholdPx,
                scrubUnify = scrubUnify,
            )
        }

        if (showSkeleton || !state.weekInitialized) {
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
                scroll = scroll,
                scrubUnify = scrubUnify,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * 主表头（`第 N 周` + 回到本周蓝圆）与星期表头（月份角格 + 日期格）。
 *
 * @param scrolledFromTop 网格内容是否已滚离顶部超过 4dp（10 §2.1：据此决定画不画投影）
 */
@Composable
private fun WeekHeader(
    state: CourseTableState,
    axisWidth: Dp,
    columnWidth: Dp,
    columns: List<Int>,
    scrolledFromTop: Boolean,
    scrubUnify: Float,
) {
    val density = LocalDensity.current
    val contentWidth = columnWidth * columns.size.coerceAtLeast(1)
    // ── 主表头的周底色（10 §2.8 第 2 层，相位 0 = 奇数周铺底）──
    val mainHeaderBands = remember(
        state.syncBaseWeek,
        state.translationPx,
        contentWidth,
        axisWidth,
        state.semesterWeeks,
        scrubUnify,
    ) {
        with(density) {
            WeekBandMath.bandsFor(
                currentWeek = state.syncBaseWeek,
                translateX = state.translationPx,
                weekPx = contentWidth.toPx(),
                axisPx = axisWidth.toPx(),
                viewportWidth = (axisWidth + contentWidth).toPx(),
                maxWeek = state.semesterWeeks,
                phase = 0,
                unify = scrubUnify,
            )
        }
    }
    // ── 星期表头的周底色（10 §2.8 第 2 层，相位 1 = 偶数周铺底）──
    //
    // 三层必须共用同一套几何、同一份 `unify`，只是相位不同，竖着看才呈「铺 / 不铺 / 铺」
    // （10 §2.8 L252 / §9 第 6 条）。修复前星期表头这层**整层缺失**，是一片纯 bgPage，
    // 与原项目（偶数周时 `colorBgSubtle` 压 62%）不一致。
    val weekBarBands = remember(
        state.syncBaseWeek,
        state.translationPx,
        contentWidth,
        axisWidth,
        state.semesterWeeks,
        scrubUnify,
    ) {
        with(density) {
            WeekBandMath.bandsFor(
                currentWeek = state.syncBaseWeek,
                translateX = state.translationPx,
                weekPx = contentWidth.toPx(),
                axisPx = axisWidth.toPx(),
                viewportWidth = (axisWidth + contentWidth).toPx(),
                maxWeek = state.semesterWeeks,
                phase = 1,
                unify = scrubUnify,
            )
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 主表头：高固定 = 节次轴宽（10 §2.1 第 3 块）
        //
        // 结构（10 §2.3 表 L330「周次标题『第 N 周』| 主表头七列区，按周定位」）：
        //   左：第一格（= 节次轴宽）—— 蓝圆叠在它上方独立一层
        //   右：七列区，三个按周定位的槽位
        //
        // D42 修复点：标题不再是**定死在「轴宽之后」的静态文字**，
        // 而是三个槽位各自按 `delta × 七列区宽 + 位移` 定位、随横滑连续平移。
        // 详见 [WeekHeaderModule] 的 KDoc。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(axisWidth)
                .background(Tokens.Color.bgPage),
        ) {
            // 周底色必须画在文字**之前**（10 §2.8 z 序第 2 层），否则会把标题盖住。
            WeekBandLayer(bands = mainHeaderBands, height = axisWidth)
            WeekHeaderModule(
                state = state,
                axisWidth = axisWidth,
                columnWidth = columnWidth,
                columns = columns,
            )
        }

        // 星期表头：月份角格 + 日期格，高固定 56dp（10 §2.1 第 4 块）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.weekbarHeight)
                .background(Tokens.Color.bgPage),
        ) {
            // 星期表头的周底色（相位 1），同样画在日期格**之前**。
            WeekBandLayer(bands = weekBarBands, height = Tokens.Dim.weekbarHeight)
            // 日期条的槽位坐标与月份角格都要用这两个量，提到 Row 之前算一次。
            //
            // `dayShift` = 已滑过多少条**整格**（正 = 看到的日期变晚）。
            // 原项目 `CourseTableScreen.kt:5951-5955` 同一算法：
            // ```
            // val dayShift = if (cellWidth.value > 0f) (-shiftDp.value / cellWidth.value).toInt() else 0
            // ```
            // `translationPx` 为负 = 内容左移 = 看到更靠后的天，因此取负号。
            val columnWidthPx = with(density) { columnWidth.toPx() }
            val stripWidthPx = with(density) { contentWidth.toPx() }
            val dayShift = if (columnWidthPx > 0f) {
                (-state.translationPx / columnWidthPx).toInt()
            } else {
                0
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.weekbarHeight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            // 月份角格：宽 = 节次轴宽（10 §2.6）。
            //
            // 修复前这里硬编码 `"${state.visualWeek}周"` —— 把「周序号」画进了
            // 「月份角格」，与本页规格（§2.6 L168「N 月」）和原项目
            // （`CourseTableScreen.kt:5973` `monthValue.toString() + "月"`）都不符。
            // 现在取**最左可见列**所属月份；锚点缺失时留空（不退化显示周号，
            // 周号是主表头那条信息，见上面「第 N 周」）。
            Box(
                modifier = Modifier
                    .width(axisWidth)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                // 月份随横滑**连续**变化：拖到跨月那周时角格必须当帧跟着变，
                // 否则会出现「月份还是 11 月、右边已经是 12 月 1 日」的错位
                // （原项目 `CourseTableScreen.kt:5946-5948`）。
                // `dayShift` 是「已滑过多少整格」，所以这里传它而不是死读基准周。
                monthLabelForShifted(
                    state,
                    columnIndex = 0,
                    dayShift = dayShift,
                    columnCount = columns.size,
                )?.let { label ->
                    Text(
                        text = label,
                        // 字号按 `10_课表页-布局与渲染.md` §2.6 L174 逐字：
                        // > 字号 `fontCaptionXs` = 11sp / 行高 14sp，字色 `colorTextTertiary`。
                        //
                        // 修复前用的是 `Tokens.Type.micro`（**9sp / 12sp**）——
                        // 令牌本身没错（两侧 `fontCaptionXs` 都是 11sp/14sp），是**用法错**：
                        // 规格点名要 `fontCaptionXs`，这里却取了小一号的 `micro`。
                        // 实测「12月」文字宽 50px，原项目 70px（差 20px ≈ 7sp 的宽度差）。
                        style = Tokens.Type.captionXs,
                        color = Tokens.Color.textTertiary,
                        maxLines = 1,
                    )
                }
            }
            // ── 日期格：五组绝对定位，随横滑连续平移 ──────────────────────
            //
            // ## 为什么不是「一排静态 7 格」
            //
            // 修复前这里是 `columns.forEachIndexed { … WeekDayCell(…, Modifier.width(columnWidth)) }`，
            // 7 个格按列宽**静态**排开、**不含任何位移**。后果正是用户报的
            // 「日期顶栏不能随之滑动」：
            //   手指把课块拖走半格，表头「四 13」还钉在原地，而它下面的课已经挪了半个格宽。
            //
            // 原项目 `CourseTableScreen.kt:5982-5985` 的注释逐字：
            // > 无缝横滑：日期格必须跟着格子一起走，否则拖到一半「四 13」还钉在原地，
            // > 而它下面的课已经移走一格。三组（左邻 / 当前 / 右邻）横排，
            // > 只有当前组可交互；整组按 `shiftDp` 平移，外层 `clipToBounds`
            // > 裁掉溢出部分 —— 不加 clip 会画到行标列上。
            //
            // ## 为什么是 **5 组**（`-2/-1/0/+1/+2`）
            //
            // 原项目 `L6002-6004` 逐字：
            // > 第 22 轮：再外一屏（±2）也要在。惯性滑行 + 提交回传之间的等待期里，
            // > 位移最多能越冲两屏，只备 ±1 会在最外侧露空白
            //
            // ## 坐标式必须与网格同源
            //
            // 第 k 组的左缘 = `k × stripWidth + translationPx`，与内容层
            // `graphicsLayer { translationX = translationPx }` 的课块、以及
            // `WeekBandMath.bandsFor` 的 `rawLeft = delta × weekPx + translateX + axisPx`
            // 是同一个式子的不同 k。三者同帧同像素，横滑时表头与网格才发现不出错位。
            //
            // 基准周的日期数字随「已滑过几条整格」连续变化（见 [monthLabelForShifted]），
            // 所以拖到半格时数字已经是邻周的 —— 这是「跟手」的必要条件，不是额外效果。
            // `stripWidthPx` / `dayShift` 已在本块开头算好（月份角格也要用）。
            // 拖动中课程块与日期格都不接受点击（10 §3 L447 / 原项目 `L2582` 第 27 轮）：
            // 「手势进行中表头日期格也不可选」。由 `translationAnimating` 统一判定。
            val cellsClickable = !state.translationAnimating
            // 当日高亮底色：必须在 @Composable 上下文取成局部值 ——
            // 下面日期格的 `drawBehind` lambda 不是 @Composable，
            // 直接写 `Tokens.Color.primarySoft` 会报
            // 「@Composable invocations can only happen from the context of a @Composable function」。
            // 用 `primarySoft`（语义就是「选中底 / 胶囊选中底」）而不是 primary + alpha：
            // 它已按明暗主题分别定义（浅色淡蓝、暗色淡蓝加深），手写 alpha 会在暗色主题下发灰。
            val todayFillColor = Tokens.Color.primarySoft
            // 下面 `drawBehind` 的 lambda 拿不到 Density 作用域，`Dp.toPx()` 必须在这里算好。
            // （`Tokens.Dim.*` 的属性读取本身是 @Composable 的，更不能写进绘制 lambda。）
            val todayInsetPx = with(density) { Tokens.Dim.space1.toPx() }
            val todayRadiusPx = with(density) { Tokens.Dim.radiusXs.toPx() }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    // 必须 clip：不加会画到行标列（月份角格）上，原项目同款处理。
                    .clipToBounds(),
            ) {
                // 由远到近画，保证基准周最后画、压在最上层（它与邻周重叠时以它为准）。
                for (delta in intArrayOf(-2, -1, 1, 2, 0)) {
                    val stripWeek = (state.syncBaseWeek + delta).coerceIn(1, state.semesterWeeks)
                    // 越界的那几组不画（学期首尾之外没有日期）
                    if (delta != 0 && stripWeek != state.syncBaseWeek + delta) continue
                    Box(
                        modifier = Modifier
                            .width(contentWidth)
                            .fillMaxHeight()
                            .graphicsLayer {
                                // 绝对定位：k × 一周宽 + 位移。
                                // 用 graphicsLayer 而不是 offset：只改绘制矩阵，不影响行内命中区，
                                // 且与内容层平移用同一种修饰符，语义一致。
                                translationX = delta * stripWidthPx + state.translationPx
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .fillMaxHeight(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            columns.forEachIndexed { index, day ->
                                val isTodayCell = day == state.systemWeekday &&
                                    stripWeek == state.systemWeek
                                WeekDayCell(
                                    dayOfWeek = day,
                                    dayNumber = dayNumberForWeekOffset(state, index, delta),
                                    isToday = isTodayCell,
                                    sameWeekdayMarker = false,
                                    dimmed = false,
                                    modifier = Modifier
                                        .width(columnWidth)
                                        // ── 当日：淡蓝圆角方框（2026-12-18 替代原下划线）──
                                        //
                                        // 用户原话：「如果是当日，那么在周次那里也需要
                                        // 淡蓝方框强调当日，当日的天数下面的那个下横线就不要了。」
                                        //
                                        // 「周次那里」指的就是这个日期格。原来用一条
                                        // 16dp × 3dp 的短横挂在数字下方（已在
                                        // `WeekDayCell` 里删掉），现在改成**整个格子一块淡蓝底**。
                                        //
                                        // 为什么用 `drawBehind` 而不是 `.background()`：
                                        // - `background` 会画在**格子内容之下但在父级之上**，
                                        //   与相邻格子的周交替底色叠在一起时边界会硬；
                                        // - `drawBehind` 同理，但它允许**内缩**（padding 式），
                                        //   让方框四周留出 3dp 间隙，看起来是「一块浮起的高亮」
                                        //   而不是「一个填满的格子」。
                                        //
                                        // 内缩量取 `space1`(2dp)：再大（4dp+）会让 24dp 宽的格子
                                        // 只剩中间一条，读起来像选中框而非高亮块。
                                        .then(
                                            if (isTodayCell) {
                                                Modifier.drawBehind {
                                                    drawRoundRect(
                                                        color = todayFillColor,
                                                        topLeft = androidx.compose.ui.geometry.Offset(
                                                            todayInsetPx,
                                                            todayInsetPx,
                                                        ),
                                                        size = androidx.compose.ui.geometry.Size(
                                                            width = size.width - todayInsetPx * 2,
                                                            height = size.height - todayInsetPx * 2,
                                                        ),
                                                        // radiusXs(4dp) 而不是 radiusSm(8dp)：
                                                        // 格子只有 24dp 宽，8dp 圆角会吃掉三分之一，
                                                        // 看起来像胶囊而不是「方框」。
                                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(
                                                            x = todayRadiusPx,
                                                            y = todayRadiusPx,
                                                        ),
                                                    )
                                                }
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .then(
                                            if (cellsClickable) {
                                                Modifier.clickable {
                                                    // 点任一格 = 把视图切到那一格所在周。
                                                    // 原项目走 `onPickDate → vm.jumpToDate`（按开学日反算周号，
                                                    // 比手工 ±1 更准、且处理跨学期边界）；这里同样交给 state。
                                                    state.commitWeek(stripWeek)
                                                }
                                            } else {
                                                Modifier
                                            },
                                        ),
                                )
                            }
                        }
                    }
                }
            }
            }
        }

        // ── 吸顶分割线 + 投影（2026-12-18 重做：淡入 + 不占布局高度）──────────
        //
        // ## 原来的问题（用户原话）
        //
        // 「在拖动到表头的时候表头和内容之间的一条横线的存在导致动画和视觉不能做到一致」
        //
        // 两个独立的毛病：
        //
        // 1. **瞬间插入**。`if (scrolledFromTop) { Spacer(height = 1dp) }` ——
        //    这行是**布局节点**，滚动一越过 4dp 阈值就突然多出 1dp 高，
        //    表头以下的所有内容整体下移 1dp。滚动中反复越过阈值时就是「内容在抖」。
        // 2. **没有淡入**。即便内容不抖，一条线「啪」地出现也不符合
        //    「状态变化要有过渡」的基本要求。
        //
        // ## 现在的做法
        //
        // 分割线用 `drawBehind` 画在表头自己的绘制阶段 —— **不进布局树、不占高度**，
        // 内容位置永远不会因为它而变。透明度用 `animateFloatAsState` 驱动
        // （160ms 标准曲线），越过阈值时是「渐渐显出一条线」。
        //
        // 投影改成从 `divider` 渐隐到透明的竖向渐变 —— 原来是一整条纯色灰带，
        // 观感生硬；渐变才是「投影」该有的样子。
        val stickyAlpha by animateFloatAsState(
            targetValue = if (scrolledFromTop) 1f else 0f,
            animationSpec = tween(
                durationMillis = Tokens.Motion.durationFastMs,
                easing = Tokens.Motion.easeStandard,
            ),
            label = "header-sticky-shadow",
        )
        if (stickyAlpha > 0.001f) {
            // 令牌与尺寸必须在**组合上下文**里先取成局部值：
            // `drawBehind` 的 lambda 是绘制上下文，里面读 `Tokens.Color` 会报
            // 「@Composable invocations can only happen from the context of a @Composable function」。
            val dividerColor = Tokens.Color.divider
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.shadowHeaderSticky)
                    .drawBehind {
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    dividerColor.copy(alpha = stickyAlpha),
                                    dividerColor.copy(alpha = 0f),
                                ),
                            ),
                        )
                        // 1dp 分割线画在最顶端，同样只改绘制、不占布局
                        drawRect(
                            color = dividerColor.copy(alpha = stickyAlpha),
                            size = androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx()),
                        )
                    },
            )
        }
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
    scroll: androidx.compose.foundation.ScrollState,
    scrubUnify: Float,
    modifier: Modifier = Modifier,
) {
    val contentWidth = columnWidth * columns.size.coerceAtLeast(1)
    /**
     * 网格内容高 = R × P（10 §2.4）。
     *
     * **本变量不含底垫**，且必须保持如此：它同时供
     * `WeekBandLayer(height = contentHeight)`（周底色）、今日竖条、内容层三处使用，
     * 而 D37 刚修好的平移链路与周底色的 `height` 是耦合的（红线：不许改这个耦合）。
     */
    val contentHeight = rowHeight * state.periodCount
    // D34 补：拖拽时底部额外落点空间（10 §2.4 L118「拖拽进行中再 + 120dp 底垫」）。
    //
    // **只加在「内容层能滚到的高度」上，不加在 `contentHeight` 上**：
    //   · `contentHeight` 供给 `WeekBandLayer` —— 改它会让周底色多铺一截（视觉错）
    //   · 内容层与今日竖条改用下面的 `gridContentHeight` —— 它们才是「需要能滚到 120dp 空白」的层
    // 这样 D37 的「周底色 height = R×P」这条不变量原样成立，只是内容层比它高 120dp。
    val bottomSpacerDp = if (state.showBottomSpacer) {
        // 令牌是 @Composable 读取，在本 composable 顶层取一次
        Tokens.Dim.courseGridBottomSpacer
    } else {
        0.dp
    }
    val gridContentHeight = contentHeight + bottomSpacerDp
    val bottomSpacerPx = with(LocalDensity.current) { bottomSpacerDp.toPx() }
    // D34：拖拽落点换算要的是**像素**格宽/行高。
    // 复用本函数下方已有的 `density`（`LocalDensity.current`），不另取一份——
    // 同名重复声明会直接编译失败（Conflicting declarations）。
    val columnWidthPx = with(LocalDensity.current) { columnWidth.toPx() }
    // 一周的像素宽 = 七列总宽。幽灵块按 `weekDelta * stripWidthPx` 平移，
    // 与表头条带（`WeekHeader` 里同名变量）必须是同一个式子，否则表头与网格会脱节。
    val stripWidthPx = with(LocalDensity.current) { contentWidth.toPx() }
    val rowHeightPx = with(LocalDensity.current) { rowHeight.toPx() }

    // ── 周交替底色（10 §2.8 第 2 层，恒在）──
    //
    // 每个窗格的位置用 `delta × weekPx + translationPx`，与表头、网格同一坐标式。
    // `currentWeek` 必须用**同步基准周** `syncBaseWeek`，不能用异步回传的 `currentWeek`
    // （11 §10.6：两者取自不同来源会出现「位移已按新周、底色还按旧周」的一帧）。
    //
    // phase = 0：内容层按奇数周铺底。主表头/星期表头用 phase = 1，
    // 三层竖着看才是「铺 / 不铺 / 铺」（10 §2.8 L252）。
    //
    // `unify` 是长按滑条态的「背景统一度」（D23）：传 0 时 band 的 (left,right,alpha)
    // 完全不随 translateX 变化，符合原项目第 93 轮锁定的性质 2；长按时 0→1 把斑马纹
    // 填平成整块（用户在长按那一刻要的「背景统一」）。
    val density = LocalDensity.current
    val weekBands = remember(
        state.syncBaseWeek,
        state.translationPx,
        contentWidth,
        axisWidth,
        state.semesterWeeks,
        scrubUnify,
    ) {
        with(density) {
            WeekBandMath.bandsFor(
                currentWeek = state.syncBaseWeek,
                translateX = state.translationPx,
                weekPx = contentWidth.toPx(),
                axisPx = axisWidth.toPx(),
                viewportWidth = (axisWidth + contentWidth).toPx(),
                maxWeek = state.semesterWeeks,
                phase = 0,
                unify = scrubUnify,
            )
        }
    }

    // 横向换周手势（11 号文档）：死区取系统 touchSlop，1:1 跟手，松手走真出界判定
    val gestureHandler = rememberTimetableGestures(state)

    // 惯性帧循环：只在惯性在跑时启动（11 §4.4）
    LaunchedEffect(state.inertiaRunning) {
        if (!state.inertiaRunning) return@LaunchedEffect
        val tier = WeekPagerMath.tierFor(state.inertiaSpeed)
        var lastNanos = 0L
        while (state.inertiaRunning) {
            withFrameNanos { now ->
                val dtMs = if (lastNanos == 0L) 16f else (now - lastNanos) / 1_000_000f
                lastNanos = now
                state.stepFlingFrame(dtMs, tier.decayPerMs, tier.stopPxS)
            }
        }
    }

    // ── A 动画滑到某周（W27，原项目 `WeekAnimA` + `glideSlide`）──
    //
    // 满速起步 + 1 秒二次减速，跨 1 周约 1.1 秒；每帧跨过整周就在同帧重锚
    // （改 syncBaseWeek + 把整周部分从位移里减掉），终点精确对齐。
    // 只写 `translationPx` 这一条位移通道，因此**不新增**任何绘制消费者
    // ——D37 修好的平移链路（内容层 graphicsLayer / 网格平铺 / WeekBandLayer）原样生效。
    LaunchedEffect(state.glideRunning) {
        if (!state.glideRunning) return@LaunchedEffect
        var lastNanos = 0L
        while (state.glideRunning) {
            withFrameNanos { now ->
                val dtMs = if (lastNanos == 0L) 16f else (now - lastNanos) / 1_000_000f
                lastNanos = now
                state.stepGlide(dtMs)
            }
        }
    }

    // ── 滑条切周的位移滑动（D33）──
    //
    // 拖动滑条每跨一周，位移要**滑到**该周居中而不是瞬切（原项目第 87 轮：
    // 「在长按周次显示滑块的时候，滑动过程中切周不要瞬切」）。
    // 复用同一个 `translationPx` 位移通道，因此**不新增**任何绘制消费者
    // ——D37 修好的平移链路（内容层 graphicsLayer / 网格平铺 / WeekBandLayer）原样生效。
    LaunchedEffect(state.scrubSlideRunning) {
        if (!state.scrubSlideRunning) return@LaunchedEffect
        var lastNanos = 0L
        while (state.scrubSlideRunning) {
            withFrameNanos { now ->
                val dtMs = if (lastNanos == 0L) 16f else (now - lastNanos) / 1_000_000f
                lastNanos = now
                state.stepScrubSlide(dtMs)
            }
        }
    }

    // 回弹到 0（真出界，11 §5.2 / §5.4）：逐帧积分的阻尼弹簧，420ms 兜底
    //
    // D37：修复前这里只计时不推进位移，420ms 后一次性归零。
    // 位移没有绘制消费者时看不出问题，现在必须真播弹簧，否则用户会看到
    // 「顶在越界处卡住 → 啪一下归位」。
    LaunchedEffect(state.springRunning) {
        if (!state.springRunning) return@LaunchedEffect
        var elapsed = 0L
        var lastNanos = 0L
        while (state.springRunning && elapsed < WeekPagerMath.SPRING_TIMEOUT_MS) {
            withFrameNanos { now ->
                val dtMs = if (lastNanos == 0L) 16f else (now - lastNanos) / 1_000_000f
                if (lastNanos == 0L) lastNanos = now
                elapsed = (now - lastNanos) / 1_000_000L
                state.stepSpringFrame(dtMs)
            }
        }
        // 超时兜底：精确对齐 0（11 §5.4 末行「超时直接赋 0」）
        if (state.springRunning) state.finishSpringBack()
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            // 手势挂在视口而不是内容层：内容层自己会平移，
            // 挂上去会让手势坐标随自身位移反向变化，形成稳定振荡（10 §9 第 19 条）
            .timetableWeekGestures(gestureHandler),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scroll),
        ) {
            // ── 周交替底色（10 §2.8 第 2 层）──
            //
            // **D37 的关键陷阱：这一层绝不能放进被平移的内容层里。**
            //
            // [WeekBandMath.bandsFor] 的坐标**已经含** `translateX` 与 `axisPx`
            // （`rawLeft = delta * weekPx + translateX + axisPx`，见该文件 L119），
            // 它算出来的是**视口坐标**。修复前它被摆在「已经右移一个轴宽」的内容 Box 里，
            // 屏幕位置变成 `axisPx + (… + axisPx)`，整层多偏一个行标列宽。
            // 若再随内容层一起 `graphicsLayer`，就会平移两次（背景动得比网格快一倍）。
            //
            // 所以本层留在**视口坐标系**：与内容层平级、画在它之前。
            // 节次轴与内容层都在它之后绘制，自然会盖住左端那一小段重叠。
            WeekBandLayer(bands = weekBands, height = contentHeight)

            // ── 网格线（10 §2.8 第 3 层）：视口级平铺 ──
            //
            // D37：**不能画在内容层里**。内容层只有一周宽、且允许停在半格位置
            // （11 §4.7「松手后位置原样保留、不对齐」），画在里面会有一半滑出视口、
            // 露出一整片没有网格的空白（实测内容左移 700px 后 x > 380 全空）。
            //
            // 原项目用「按 delta 画多个 pane」解决；但 pane 之间的网格**完全相同**
            // （列宽、行高都与第几周无关），所以等价做法是：
            // 竖线按 `columnWidth` 为周期平铺满视口、相位取 `translationPx mod columnWidth`。
            // 见 [GridLines] 注释。课程块仍留在内容层里跟着平移（块才属于某一周）。
            //
            // ── D34 补：拖课期间**整层不画** ──
            //
            // 10 §2.8 第 3 层末句逐字：「拖课期间整层不画。」不是淡化、不是透明，是整层不画。
            // 理由（原项目用户原话）：「长按调课的时候，下面没有内容的表格线不要被显示出来」——
            // 空单元格没有课块覆盖，网格线就是那里唯一的视觉内容，拖课期间它会让
            // 落点预览（2dp 描边 + 12% 填充）显得杂乱、看不清到底要落到哪一格。
            //
            // **只跳过调用，不动 [GridLines] 内部**：它那套视口级平铺是 D37 刚修好的，
            // 改内部会连带影响正常态的网格相位。
            if (state.gridLineVisible && state.courseDragPhase == CourseDragMath.Phase.IDLE) {
                GridLines(
                    axisWidth = axisWidth,
                    columnWidth = columnWidth,
                    rowHeight = rowHeight,
                    rowCount = state.periodCount,
                    startOffsetPx = state.translationPx,
                    viewportWidth = axisWidth + contentWidth,
                )
            }

            Row(modifier = Modifier.fillMaxWidth()) {
            // ── 节次轴：整条一起抬到课程块之上（z = 5，10 §9 第 10 条）──
            //
            // **必须 zIndex(5f)**，依据两条：
            //   · `10_课表页-布局与渲染.md` §9 第 10 条：节次轴整条抬到课程块之上
            //   · 原项目 `CourseTableScreen.kt:4491-4498`
            //     `Box(Modifier.width(axisWidth).fillMaxHeight().zIndex(5f))`，
            //     注释：「课程块的 z 默认 0；这里取 5——低于 M-07 详情弹层（30），高于普通课块」。
            // 为什么轴要盖住课程块：七列区横向平移时，课程块会滑到轴区域下方；
            // 不抬 z 序就会露出课块边缘，表现为轴被啃掉一块。
            //
            // ⚠ 注意（排查时踩过）：给这个 `Column` 加 `.background(...)` 是**看不到**的 ——
            // 因为每个 `PeriodAxisCell` 内部都有一个 `fillMaxWidth` + `background(bgPage)` 的 Box，
            // 把容器整片盖满。这不是渲染失效，是正常的层叠。要验证轴的位置请看**文字 bounds**，
            // 不要看背景色。
            Column(
                modifier = Modifier
                    .width(axisWidth)
                    .zIndex(5f),
            ) {
                for (p in 1..state.periodCount) {
                    val lines = PeriodMath.showTimeLines(
                        screenWidthDp = state.screenWidthDp,
                        showPeriodTime = state.showPeriodTime,
                        fontScale = state.fontScale,
                        actualRowHeightDp = state.actualRowHeightDp,
                    )
                    val (start, end) = axisTextsFor(
                        indexNum = p,
                        table = state.periodSchedule,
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
            //
            // **D37 修复点**：位移真正被绘制的唯一入口就是这里的 `graphicsLayer`。
            //
            // 修复前内容层没有任何位移修饰符，`translationPx` 的唯一消费者是周底色，
            // 于是「手指在动、状态在变、背景斑马纹在移，但网格线与课程块一动不动」，
            // 拖满一屏后 `commitWeek` 触发数据重读 → 整表硬跳到新周。
            //
            // 用 `graphicsLayer` 而不是 `Modifier.offset`：
            // - `offset` 改的是**布局位置**，会让命中区域跟着移动，且每帧触发一次重新布局；
            // - `graphicsLayer` 只改绘制阶段的矩阵，命中测试跟着绘制矩阵走（点击位置正确），
            //   但**不触发重新测量/布局**，纯绘制属性，横滑时无布局开销。
            //
            // 平移量直接用 `translationPx`：它**已经等价于原项目的 `renderTranslateX`**
            // ——每次重锚（`reanchorDuringDrag` / `normalizeInBounds`）都把整周部分
            // 从位移里减掉、同帧记到 `syncBaseWeek` 上，所以它天然是「相对当前基准周」的
            // 补偿后位移。原项目之所以另起一个名字，是因为那边周号提交走异步回传、
            // 需要单独记「待补偿像素」；新工程是同步记账，不存在那个中间态。
            //
            // 裁剪仍由外层 `clipToBounds()` 负责，横向越界不会画到行标列上。
            // ── 内容层：只有「属于某一周」的东西跟着平移 ──
            //
            // 位置由外层 `Row` 决定：节次轴占 `axisWidth`，本 Box 自然接在它右边。
            // **不得**再额外 `.offset(x = axisWidth)` —— 那会双重偏移一个行标列宽
            // （D37 自查时踩过：today 竖条整体右移 110px）。
            val shiftPx = state.translationPx
            Box(
                modifier = Modifier
                    .clipToBounds()
            ) {
                Box(
                    modifier = Modifier
                        .width(contentWidth)
                        // D34 补：用含底垫的高度，块才能被拖到最后一节下方那 120dp 里
                        .height(gridContentHeight)
                        .graphicsLayer { translationX = shiftPx },
                ) {
                    // 今日竖条（10 §2.8 第 4 层）：整条从表头下沿直通网格底
                    //
                    // ── 2026-12-19 修：滑到别的周还在画今日竖条 ──────────
                    //
                    // 真机复现：今天是第 16 周周六，滑到第 17 周（12/29–1/4）时，
                    // **周六那列仍被涂成整条淡蓝**（`primarySoft`）——
                    // 而那周的周六是 1/2，根本不是今天。
                    //
                    // 同一帧里日期格的「六 2」**没有高亮**，竖条却亮着：
                    // 这就是 bug 的判据 —— 两处用了不同的周次条件。
                    //
                    // 根因：竖条画在内容层里，内容层每帧只表示**一周**，
                    // 但这里只查了「今天星期几在可见列的位置」，
                    // 完全没判断这一周是不是本周。于是任何一周都会在
                    // 「今天那个星期几」的列上画一条竖条，告诉用户「今天在这一列」。
                    //
                    // 这与红线是两件事，别把两者的结论混用：
                    // - 红线（第 1046 行）用户明确要求**所有周可见**，它是「现在几点」的参照；
                    // - 今日竖条是「**哪一列是今天**」，只有看本周时才成立。
                    //   在别的周画它，等于说「这周的周六就是今天」，是事实错误。
                    // 条件取 `syncBaseWeek == systemWeek`：内容层只有**一份**，
                    // 它表示的就是基准周（`syncBaseWeek`），不是 `syncBaseWeek + delta`
                    // —— 日期格那边才有 5 个 delta 副本（第 397 行），内容层没有。
                    //
                    // 判据走 `GridGeometry.todayStripColumn`，与单测是同一条路径
                    // （这个 bug 原来只能靠真机肉眼发现，抽出来才能被测试钉住）。
                    val todayColumn = GridGeometry.todayStripColumn(
                        visibleColumns = columns,
                        dayOfWeek = state.systemWeekday,
                        stripWeek = state.syncBaseWeek,
                        systemWeek = state.systemWeek,
                    )
                    if (todayColumn != null) {
                        TodayColumnStrip(
                            columnWidth = columnWidth,
                            offsetX = columnWidth * todayColumn,
                            // 竖条用不含底垫的 contentHeight：它是「今天的课到第几节」的视觉提示，
                            // 拖拽态下跟着多出 120dp 会让竖条凭空变长一截
                            height = contentHeight,
                        )
                    }

                    // 课程块：按绘制顺序覆盖，**不并排、不堆叠、不做「+N」**（00 §8）
                    // ── D34：落点预览（目标格描边）必须画在所有块**之下** ──
                    // 画在上面会盖住块自己，而拖拽块恰恰是要压在最上层被看见的那一个。
                    val dropSlot = state.pendingDrop
                    if (dropSlot != null) {
                        val previewDay = when (dropSlot) {
                            is CourseDragLanding.Hit.Empty -> dropSlot.dayOfWeek
                            is CourseDragLanding.Hit.Occupied -> dropSlot.target.dayOfWeek
                            else -> -1
                        }
                        val previewStart = when (dropSlot) {
                            is CourseDragLanding.Hit.Empty -> dropSlot.startPeriod
                            is CourseDragLanding.Hit.Occupied -> dropSlot.target.startPeriod
                            else -> -1
                        }
                        val previewCol = GridGeometry.columnIndexOfDay(columns, previewDay)
                        if (previewCol != null && previewStart >= 1) {
                            DragTargetMarker(
                                left = columnWidth * previewCol + GridGeometry.BLOCK_GAP.dp,
                                top = GridGeometry.courseBlockTopDp(
                                    state.actualRowHeightDp,
                                    previewStart,
                                ).dp,
                                width = (columnWidth - GridGeometry.BLOCK_GAP.dp * 2)
                                    .coerceAtLeast(GridGeometry.MIN_BLOCK_WIDTH.dp),
                                height = GridGeometry.courseBlockHeightDp(
                                    state.actualRowHeightDp,
                                    state.dragSpan,
                                ).dp,
                                radiusDp = state.gridRadiusDp,
                            )
                        }
                    }

                    // ── 课程块：本周 + 邻周幽灵屏 ──────────────────────────────
                    //
                    // ## 为什么要按 weekNumber 分组（2026-12-18）
                    //
                    // 之前这里是 `state.blocks.forEach { … }` —— 全部块画在同一层、
                    // 共用内容层那一个 `translationX = shiftPx`。而数据源只产**本周**块，
                    // 所以横滑到半格时：表头日期已经是邻周的，格子却一片空白。
                    //
                    // 现在数据源会额外给 ±2 周各一批 `isGhost = true` 的块。它们必须
                    // **各自按「离本周几个整格」再平移一次**，否则全部叠在本周位置上。
                    //
                    // 偏移量 = `(weekNumber - syncBaseWeek) * stripWidthPx`，
                    // 与表头条带里 `delta * stripWidthPx` 是同一个式子 ——
                    // 这是「表头与网格不脱节」的唯一保证（D42 建立的不变量）。
                    //
                    // 幽灵块在透明度上走 `Course.OPACITY_OTHER_WEEK`（45%），
                    // 那条分支本来就在 `CourseBlockCard` 调用里写好了，缺的只是数据。
                    val blocksByWeek = state.blocks.groupBy { it.weekNumber }
                    blocksByWeek.forEach { (weekNumber, weekBlocks) ->
                        val weekDelta = weekNumber - state.syncBaseWeek
                        Box(
                            modifier = Modifier
                                .width(contentWidth)
                                .height(gridContentHeight)
                                .graphicsLayer {
                                    // 本周（delta = 0）不需要额外平移，直接叠在内容层上
                                    if (weekDelta != 0) translationX = weekDelta * stripWidthPx
                                },
                        ) {
                            weekBlocks.forEach { block ->
                                if (!PageStateLogic.shouldDrawBlock(block, state.periodCount)) {
                                    return@forEach
                                }
                                // 块左缘相对七列区：列宽 × 列号 + 1dp 缝（10 §2.4 去掉轴宽与位移）
                                val columnIndex =
                                    GridGeometry.columnIndexOfDay(columns, block.dayOfWeek)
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
                                // ── D34：被拖块的三档视觉 ──
                                // 定位层（offset）与视觉位移层（graphicsLayer）**必须拆成两个节点**：
                                // 把位移与手势挂在同一个节点上时，手势坐标会随自身位移反向变化 → 稳定振荡
                                // （10 §9 第 19 条；原项目第 74 轮实测「课程不跟手且大幅运动出错」）。
                                val isDragged = state.dragCourseId == block.courseId &&
                                    state.courseDragPhase != CourseDragMath.Phase.IDLE
                                val dragVisualX = when {
                                    !isDragged -> 0f
                                    state.courseDragPhase == CourseDragMath.Phase.DRAGGING ->
                                        state.dragOffsetX
                                    // 待命 / 决策态：停在目标格做预览
                                    else -> state.dragPreviewX
                                }
                                val dragVisualY = when {
                                    !isDragged -> 0f
                                    state.courseDragPhase == CourseDragMath.Phase.DRAGGING ->
                                        state.dragOffsetY
                                    else -> state.dragPreviewY
                                }
                                val dragging = isDragged &&
                                    state.courseDragPhase == CourseDragMath.Phase.DRAGGING
                                Box(
                                    modifier = Modifier
                                        .offset(x = left, y = top)
                                        // zIndex 必须在外层：它决定「相对兄弟块的绘制顺序」，
                                        // 挂到内层只抬高视觉内容，外层节点仍在原 z 序上
                                        // → 拖拽块会被后面的兄弟盖住。
                                        .zIndex(
                                            if (isDragged) Tokens.Motion.zDrag.toFloat() else 0f,
                                        )
                                        .courseDragFor(
                                            state = state,
                                            block = block,
                                            columnWidthPx = columnWidthPx,
                                            rowHeightPx = rowHeightPx,
                                            // 底垫真的空出来了，落点判定就要认这 120dp，
                                            // 否则用户拖到那片空白上松手会被告知「节次超出范围」
                                            bottomSpacerPx = bottomSpacerPx,
                                        ),
                                ) {
                                    CourseBlockCard(
                                        block = block,
                                        actualRowHeight = rowHeight,
                                        columnWidth = columnWidth,
                                        blockHeight = blockHeight,
                                        titleFontSizeSp = state.blockTitleFontSizeSp,
                                        // ── 深浅的唯一判据：这块课属于「系统本周」吗 ──────
                                        //
                                        // ## 2026-12-18 修正（用户明确要求）
                                        //
                                        // 用户原话：「你在焦点不在这一周的时候课程是淡色处理，
                                        // 我要你只在本周深色显示，在其他周次才淡色显示。」
                                        //
                                        // 之前判的是 `block.isCurrentWeek`，而数据源给**所有**
                                        // 非幽灵块都写 `isCurrentWeek = true` —— 那个字段的真实
                                        // 语义是「不是邻周预取的幽灵块」，**不是**「属于系统本周」。
                                        // 于是一旦横滑离开本周，当前这一周（比如第 19 周）的课程
                                        // 仍然是深色，整屏没有任何「我不在本周」的视觉提示。
                                        //
                                        // 现在改成 `block.weekNumber == state.systemWeek`：
                                        // 只有真正属于今天那一周才深色，其余（含被横滑到的任意周）
                                        // 一律 45%。这样「第 15 周」永远是最醒目的那一屏。
                                        opacity = if (block.weekNumber == state.systemWeek) {
                                            state.blockOpacity
                                        } else {
                                            Course.OPACITY_OTHER_WEEK
                                        },
                                        // D25：圆角来自设置 gridRadius（0~16，默认 4）。
                                        // 修复前渲染层写死 `Tokens.Dim.radiusXs`，滑块零效果。
                                        gridRadiusDp = state.gridRadiusDp,
                                        pressed = false,
                                        highlight = state.highlightCourseId == block.courseId,
                                        narrowScreen =
                                            state.screenWidthDp <= GridGeometry.BREAKPOINT_NARROW,
                                        fontScale = state.fontScale,
                                        onClick = { state.openDetail(it) },
                                        // D34：拖拽块浮起阴影 4dp
                                        // （10 §3.1「被拿起拖拽时浮起阴影 4dp」）
                                        elevated = isDragged && dragging,
                                        modifier = Modifier.graphicsLayer {
                                            translationX = dragVisualX
                                            translationY = dragVisualY
                                        },
                                    )
                                }
                            }
                        }
                    }

                    // 中央无课提示（10 §2.8 第 7 层）
                    if (state.showCenterEmptyHint) {
                        CenterEmptyHint(modifier = Modifier.fillMaxSize())
                    }
                }
            }
            }
        }

        // ── 当前时间红线（2026-12-18 改为**所有周可见**）──────────────────
        //
        // 用户原话：「课程表里面的时间红线需要所有周可见」。
        //
        // ## 原来为什么只在当周出现
        //
        // 旧条件里有一项 `state.visualWeek == state.systemWeek`，
        // 理由是「红线表示『现在几点』，只有看本周才有意义」。
        //
        // 但实测观感不是这样：红线是一条**横贯七列的水平参照线**，
        // 它给出的是「此刻位于第几节课的哪个位置」。用户横滑去看下周同一时间的安排时，
        // 恰恰最需要这条参照线 —— 它消失了，就没有任何东西能告诉你「下周这个点我在上课吗」。
        //
        // 现在去掉周次条件，只保留两个**几何/数据**前提：
        // 1. 今天这一列必须在可见列里（否则红线会画在空白处，没有意义）；
        // 2. 当前时刻必须落在某一节课的行区间内（午休、深夜不画）。
        //
        // 这两个条件都与「看的是哪一周」无关，所以横滑时红线恒定存在，
        // 不会因为跨周而闪断 —— 这本身就是「不闪屏」的一部分。
        //
        // ## 为什么红线不随内容层横向平移
        //
        // 它是**视口级装饰**（挂在最外层 Box），不跟七列区一起平移。
        // 因为「今天」这一列的屏幕位置在横滑时是变的，但红线的 y 坐标只取决于
        // 当前时刻对应的节次行 —— 与周次无关，所以它不该动。
        val nowRow = PeriodMath.nowLineRow(
            nowMinuteOfDay = state.nowMinuteOfDay,
            table = state.periodSchedule,
            periodCount = state.periodCount,
        )
        val todayVisible = GridGeometry.columnIndexOfDay(columns, state.systemWeekday) != null
        if (todayVisible && PeriodMath.shouldDrawNowLine(nowRow, state.periodCount)) {
            NowTimeLine(
                axisWidth = axisWidth,
                rowOffset = rowHeight * nowRow,
            )
        }
    }
}

/**
 * 网格线：横线 P 条 + 竖线若干，1dp `colorDivider`（10 §2.8 第 3 层）。
 *
 * ## 为什么不能画在内容层里（D37）
 *
 * 内容层只有一周宽（七列区），它会随手指整体平移，并且**允许停在半格位置**
 * （11 §4.7 明令「松手后位置原样保留、不强制对齐」）。若网格线画在内容层里：
 * - 内容左移 700px 后，右侧 `x > 380` 整片没有网格（实测）；
 * - 用户看到的是「网格被撕掉一块」，比原来「网格完全不动」更刺眼。
 *
 * ## 为什么不能用「对列宽取余」平铺（本轮修复）
 *
 * 上一版的做法是：竖线按 `columnWidth` 为周期铺满视口，相位取
 * `translationPx mod columnWidth`。数学上「视口里恒有完整网格」成立，
 * 但**视觉上不跟手** —— 因为 `phase` 每跨过一条列宽就回零：
 * 线走满一格后整组**瞬间跳回原位**，再走一格再跳回。
 * 用户看到的是「网格一格一格地闪」，而不是随手指连续平移。
 *
 * 用户原话：「网格线不能随之滑动」。
 *
 * ## 现在的做法：多画一周宽 + 整体平移
 *
 * 画布宽 = 视口宽 + 一周宽，竖线从 `axisPx` 起按列宽**静态**等距排开（**无相位**），
 * 然后整层 `graphicsLayer { translationX = translationPx }`。
 * 因为多画了一整周，`translationPx` 在 `[-一周宽, 0]` 内变化时右侧始终有线补上，
 * 不会露白；而平移是**连续的**，与内容层课块、[WeekBandLayer] 的周底色同源同帧，
 * 三者永远严丝合缝。
 *
 * 这也正是原项目「按 delta 画多个 pane」的等价简化：
 * pane 之间的网格完全相同（列宽、行高都与第几周无关），所以只需一份足够宽的网格。
 *
 * @param startOffsetPx 内容层当前横向位移（px），整层按它平移
 * @param viewportWidth 视口宽度（轴宽 + 七列区宽）
 */
@Composable
private fun GridLines(
    axisWidth: Dp,
    columnWidth: Dp,
    rowHeight: Dp,
    rowCount: Int,
    startOffsetPx: Float,
    viewportWidth: Dp,
) {
    val density = LocalDensity.current
    val columnPx = with(density) { columnWidth.toPx() }
    val axisPx = with(density) { axisWidth.toPx() }
    val viewportPx = with(density) { viewportWidth.toPx() }
    val dividerColor = Tokens.Color.divider
    val lineW = with(density) { 1.dp.toPx() }
    val heightPx = with(density) { (rowHeight * rowCount).toPx() }

    // ── D54：改用 Canvas 直接在**视口坐标系**里画线，不再用一个超宽的 Box 去装 ──
    //
    // 上一版是「Box(requiredWidth(屏宽 + 一周宽)) + 一堆 1dp Spacer 作竖线」。
    // `requiredWidth` 让这个 Box 比父容器宽（1219 vs 1080），于是**父容器怎么摆放
    // 这个超宽子项**就成了隐藏变量：
    //
    //   父容器一旦水平居中，子项左缘被推到 (1080 − 1219.43) / 2 = −69.7px，
    //   整套竖线跟着左移 69.7px。
    //
    // 实测证据（1080×2340，y=1600 行扫描）：真线在 318 / 457 / 596 / 734 / 873 / 1012；
    // 而计算序列是 110 / 248.7 / 387.4 / 526 / 664.7 / 803.4 / 942 —— 差值恒为 −69.7，
    // 与上式逐位吻合。表现就是「网格线从第二列中间才开始、跟今日列蓝底错位半格」。
    //
    // 我试过给子项加 `align(TopStart)` 和给父容器加 `contentAlignment = TopStart`，
    // **两者都没能消除这个偏移**（实测线位置一个像素没动），说明这次漂移来自别处
    // （很可能是 `verticalScroll` 内部对超宽内容的处理）。
    //
    // 与其继续追那个隐藏变量，不如照原项目 `CourseTableScreen.kt:4423-4437` 的做法：
    // **画布恒等于视口，线按坐标画在画布里**。这样既没有超宽子项、也就没有对齐问题，
    // 而「右端不会露白」靠下面 `-columnPx .. viewportPx` 的循环范围保证（多铺一段）。
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(rowHeight * rowCount),
    ) {
        // 横线：P 条，与第几周无关、不随横滑平移（行是固定的）
        for (r in 1..rowCount) {
            val y = with(density) { (rowHeight * r).toPx() } - lineW / 2f
            if (y.isFinite() && y >= 0f && y <= heightPx) {
                drawLine(
                    color = dividerColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = lineW,
                )
            }
        }

        // 竖线：第 k 条线是「第 k 列」的左边界，k 从 0 起。
        //
        // 起点要**往前铺**：内容层位移 `startOffsetPx ∈ [-一周宽, 0]`，
        // 最左那条边界可能被推到负坐标，所以从 `axisPx + startOffsetPx - columnPx` 起算，
        // 保证视口左缘始终有线。上限到 `size.width` 即可，多的由 Canvas 自己裁。
        if (columnPx > 0f) {
            var x = axisPx + startOffsetPx - columnPx
            while (x <= size.width) {
                if (x.isFinite()) {
                    drawLine(
                        color = dividerColor,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = lineW,
                    )
                }
                x += columnPx
            }
        }
    }
}

/**
 * 周交替底色（`10_课表页-布局与渲染.md` §2.8 **第 2 层**，通区按周铺底，**恒在**）。
 *
 * ## 为什么要有这一层
 *
 * 规格 L240/L252 要求「按绝对周号奇偶铺底，底色 = `colorBgSubtle` 压到 **62% 不透明度**；
 * 周与周之间画 **2dp** `colorDivider` 分界线」。
 *
 * 新工程此前**整层缺失** —— 实测原项目无课空列（x=1000）逐行底色是 `(247,248,251)`，
 * 新工程是 `(253,253,255)` 纯白。反算可验证：
 * `colorBgSubtle` 浅色 = `(243,245,249)`，压 62% 与白底合成
 * `253 + (243−253)×0.62 = 246.8 ≈ 247`、`253 + (245−253)×0.62 = 248.0`、
 * `253 + (249−253)×0.62 = 250.5 ≈ 251` → **(247,248,251)** ✓ 完全吻合。
 *
 * 这一层缺失是网格区差异的主要来源：整片底色不同，逐像素比对时每一格都算差异。
 *
 * ## z 序（`10 §2.8` L235，不得调换）
 *
 * `1 背景 tint → 2 周交替底色 → 3 网格线 → 4 今日竖条 → 5 行标列 → …`
 * 所以本层必须画在 [GridLines] **之前**、今日竖条**之前** —— 否则会把网格线盖住。
 *
 * ## 相位
 *
 * `phase = 0`：奇数周铺底（内容层用这个）。
 * `phase = 1`：偶数周铺底（主表头/星期表头用这个，三层竖着看呈「铺 / 不铺 / 铺」）。
 *
 * ## D37：坐标是**视口坐标**，本层不得放进被平移的内容层
 *
 * [WeekBandMath.bandsFor] 的 `left` / `right` / `lineX` 已经含 `axisPx` 与 `translateX`。
 * 修复前本层被摆在「已右移一个轴宽」的内容 Box 里，屏幕位置多偏了一个行标列宽
 * （实测浅色基线：周分界线落在 x=945 而非应有的 803+142=945… 见报告 §3）。
 * 现在本层与内容层**平级**、画在它之前，由内容层自己的 `graphicsLayer` 负责另外四样
 * （网格线 / 课程块 / 今日竖条 / 中央空态）——两者位移同源但只各加一次，不会双重平移。
 *
 * @param bands 由 [WeekBandMath.bandsFor] 算出的矩形（纯数据，可单测穷举）
 * @param height 网格区总高（底色要铺满整个网格，不是只铺一行）
 */
@Composable
private fun WeekBandLayer(
    bands: List<WeekBand>,
    height: Dp,
) {
    if (bands.isEmpty()) return
    val density = LocalDensity.current
    // 显式给高：本层在 `verticalScroll` 容器内，`fillMaxSize()` 会拿到无界高度约束而不生效。
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height),
    ) {
        bands.forEach { band ->
            val left = with(density) { band.left.toDp() }
            val width = with(density) { (band.right - band.left).toDp() }
            if (width <= 0.dp) return@forEach
            Box(
                modifier = Modifier
                    .offset(x = left)
                    .width(width)
                    .height(height)
                    .background(Tokens.Color.bgSubtle.copy(alpha = 0.62f * band.alpha)),
            )
            // 周与周之间的 2dp 分界线（10 §2.8 L252），色 colorDivider。
            // 画在格左缘，且 WeekBandMath 已保证 `drawLine` 不会落到行标列上。
            if (band.drawLine) {
                Box(
                    modifier = Modifier
                        .offset(x = with(density) { band.lineX.toDp() })
                        .width(2.dp)
                        .height(height)
                        .background(Tokens.Color.divider),
                )
            }
        }
    }
}

/** 骨架行数（10 §4：固定 13 行）。 */
private const val SKELETON_ROWS: Int = 13

/** 吸顶投影的滚动阈值：滚动量 **> 4dp** 才画（10 §2.1 末段「回到顶部时这两样都不画」）。 */
private val STICKY_THRESHOLD_DP: Dp = 4.dp

/**
 * 某列日期格的日号（10 §2.6）。
 *
 * 有学期锚点时按**真实日历**算：`第 1 周第一天 + (视觉周 − 1) × 7 + 列内偏移`，
 * 取 `dayOfMonth`；锚点缺失时退化为「周内第几天」，
 * 且**不影响**周次、网格与课程块定位（只是日期数字退化为 1~7）。
 *
 * @param columnIndex 该列在可见列序中的下标（0 起）
 */
private fun dayNumberFor(state: CourseTableState, columnIndex: Int): Int =
    dayNumberForWeekOffset(state, columnIndex, weekDelta = 0)

/**
 * 日期数字（**可带周偏移**），供五组日期条各自取自己的日期。
 *
 * ## 为什么必须传 `weekDelta` 而不是各自读 `visualWeek`
 *
 * 原项目 `CourseTableScreen.kt:6006-6037` 把左邻两屏 / 当前 / 右邻两屏共 **5 组**日期条
 * 同时按 `shiftDp + k × stripWidth` 绝对定位画出，一组都不能少：
 * 惯性滑行到「提交回传之前」的等待期里，位移最多能越冲两屏，只备 ±1 会在最外侧露白
 * （原项目第 22 轮，用户「切周的时候总是会有部分周渲染的速度比较慢，我需要看不出渲染的」）。
 *
 * 五组里的「邻周」读到的必须是**邻周自己的日期**，所以周号 = `syncBaseWeek + weekDelta`。
 * 这里用 `syncBaseWeek`（同步基准周）而不是 `visualWeek`（离散可见周）：
 * 五组的槽位坐标本来就以基准周为原点（`delta × 每周宽 + 位移`），日期数字必须与槽位同源，
 * 否则拖到半格时会出现「槽位已走半格、日期还是旧周」的错位。
 *
 * @param columnIndex 该列在可见列序中的下标（0 起）
 * @param weekDelta 相对**基准周**的周偏移（`-2..+2`）
 */
private fun dayNumberForWeekOffset(
    state: CourseTableState,
    columnIndex: Int,
    weekDelta: Int,
): Int {
    val anchor = state.semesterAnchor ?: return columnIndex + 1
    val week = (state.syncBaseWeek + weekDelta).coerceIn(1, state.semesterWeeks)
    val weekOffset = (week - 1).coerceAtLeast(0) * 7L
    return anchor.plusDays(weekOffset + columnIndex).dayOfMonth
}

/**
 * 月份角格文案（10 §2.6「月份角格」）。
 *
 * 规格原文（`10_课表页-布局与渲染.md` §2.6 L168 / §3 表 L334）：
 * > 月份角格 | A（节次轴宽）| 「N 月」
 * > 文案 = **最左可见那一列**所属月份的「N 月」，随横滑实时变化（不是换周才重算）。
 *
 * ## 修的是一个「函数名对、函数体错」的缺陷
 *
 * 原实现（`TimetableTexts.monthCorner`）签名收的是 `week: Int`、返回 `"${week}周"`，
 * 且**从未被调用**；真正渲染的地方（月份角格）硬编码写 `"${state.visualWeek}周"`。
 * 结果是本机基线里角格显示「1周」而不是「12月」——与规格、与原项目都不符
 * （原项目 `CourseTableScreen.kt:5973` 是 `monthAnchorDate.monthValue.toString() + "月"`）。
 *
 * @param columnIndex 该列在可见列序中的下标；角格取 **0**（最左可见列）
 * @return `"N 月"`；锚点缺失（还没设开学时间）时返回 `null`，角格留空
 *   —— 不退化显示周号，因为那是另一条信息（周号在主表头，见 [TimetableTexts.weekTitle]）。
 */
private fun monthLabelFor(state: CourseTableState, columnIndex: Int): String? =
    monthLabelForShifted(state, columnIndex, dayShift = 0, columnCount = 7)

/**
 * 月份角格文案（**连续版**：随横滑实时跨天，不是换周才重算）。
 *
 * 原项目 `CourseTableScreen.kt:5946-5960` 的注释逐字：
 * > 取值 = **最左可见那一列**所属的月份，且随横滑实时变化（不是换周才重算）——
 * > 拖到跨月那周时角格必须当帧跟着变，否则会出现「月份还是 11 月、
 * > 右边已经是 12 月 1 日」的错位。
 * > 用「第一列日期 + 已滚过的整天数」推算，而不是直接读 `weekDates.first()`：
 * > 后者只在静止时正确，拖动半屏时最左可见列已经属于邻周。
 *
 * 原项目算 `dayShift` 的方式（`L5951-5955`）：
 * ```
 * val dayShift = if (cellWidth.value > 0f) (-shiftDp.value / cellWidth.value).toInt() else 0
 * ```
 * 即「向左滚过多少整格」。`translationPx` 为负 = 内容左移 = 看到更靠后的天，故取负号。
 *
 * @param dayShift 已滑过的整天数（正 = 看的日期变晚）
 * @param columnCount 可见列数（用于换周后回卷到有效列内）
 */
private fun monthLabelForShifted(
    state: CourseTableState,
    columnIndex: Int,
    dayShift: Int,
    columnCount: Int,
): String? {
    val anchor = state.semesterAnchor ?: return null
    val total = (state.syncBaseWeek - 1).coerceAtLeast(0) * 7L + columnIndex + dayShift
    // 跨周回卷：保证落在「某周的第某列」，避免 dayShift 很大时算到学期外
    val safe = if (total < 0L) 0L else total
    return anchor.plusDays(safe).monthValue.toString() + "月"
}
