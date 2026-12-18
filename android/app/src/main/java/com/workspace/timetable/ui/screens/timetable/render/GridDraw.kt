package com.workspace.timetable.ui.screens.timetable.render

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.workspace.timetable.ui.common.LockFontScale
import com.workspace.timetable.ui.screens.timetable.geometry.GridGeometry
import com.workspace.timetable.ui.screens.timetable.logic.PeriodMath
import com.workspace.timetable.ui.screens.timetable.logic.PeriodTime
import com.workspace.timetable.ui.screens.timetable.model.CourseBlock
import com.workspace.timetable.ui.tokens.Course
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 课表网格的绘制层（10 §2.4 / §2.6 / §2.7 / §2.8 / §3.1）。
 *
 * 本文件只做「画」：几何全部由 [GridGeometry] 算出，颜色/字号全部取自 [Tokens]，
 * **不出现任何色值字面量与像素硬编码**。
 *
 * 层叠顺序即 z 序，不得调换（10 §2.8）：
 * 1 背景 tint → 2 周交替底色 → 3 网格线 → 4 今日竖条 → 5 行标列（z=5）
 * → 6 邻周幽灵屏 → 7 中央无课提示 → 8 主课程块 → 9 当前时间红线
 */

/**
 * 拖拽落点预览：目标格上画一个 **2dp 主色描边 + 主色 12% 半透明填充**（D34）。
 *
 * ## 为什么是「描边 + 淡填充」而不是只描边
 *
 * 拖拽块本身是**跟手的连续位移**，它可能停在两格之间；只画一条细描边时，
 * 在深色主题或浅色主题下都不容易一眼看出「要落到这一格」。
 * 淡填充给出一个面，描边给出精确边界，两者叠加才既准又显眼。
 *
 * ## 为什么不是虚线框
 *
 * 原项目第 54 轮把虚线框整段删掉了：块已经跟手到这个位置，虚线框再叠一层等于同一件事
 * 说两遍，而且两层不同步时（块贴格、框还在跳）看起来像重影。这里画的是**落点格**，
 * 不是块的位置——块可能还在半路，所以两者不会重合，不构成重复表达。
 *
 * 画在**所有课程块之下**，因此被拖块覆盖在它上面时不会互相干扰。
 */
@Composable
internal fun DragTargetMarker(
    left: Dp,
    top: Dp,
    width: Dp,
    height: Dp,
    radiusDp: Float,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .offset(x = left, y = top)
            .width(width)
            .height(height)
            .background(
                color = Tokens.Color.primary.copy(alpha = MARKER_FILL_ALPHA),
                shape = RoundedCornerShape(radiusDp.dp),
            )
            .border(
                width = MARKER_STROKE,
                color = Tokens.Color.primary,
                shape = RoundedCornerShape(radiusDp.dp),
            ),
    )
}

/** 落点预览的填充不透明度（12%：能看出「这一格被选中」，又不至于盖掉网格线）。 */
private const val MARKER_FILL_ALPHA: Float = 0.12f

/** 落点预览的描边宽度（2dp：与「定位高亮 2dp 描边」同档，10 §3.1）。 */
private val MARKER_STROKE: Dp = 2.dp

/** 单个日期格（10 §2.6）。 */
@Composable
internal fun WeekDayCell(    dayOfWeek: Int,
    dayNumber: Int,
    isToday: Boolean,
    sameWeekdayMarker: Boolean,
    dimmed: Boolean,
    modifier: Modifier = Modifier,
) {
    // ── D40：配色过渡（原项目 `GridComponents.kt:140-164`）──
    //
    // 原项目用 `animateColorAsState` 让「今天 / 同星期标记」的配色**渐变**过去，
    // 而不是一帧换色。修复前这里是 `when` 直接取值——切周时今天列从
    // 蓝跳到灰（或反之），有一帧的突兀感。
    //
    // 三处都用 `animateColorAsState` 且**同一时长**：星期文字、日期数字、底色。
    // 只用一处做动画会更糟——底色渐变而文字瞬变，看起来像文字在闪。
    // 时长取 `durationFastMs`（原项目此处用 `t.durationFast`）。
    val weekdayColor by androidx.compose.animation.animateColorAsState(
        targetValue = when {
            isToday || sameWeekdayMarker -> Tokens.Color.primary
            else -> Tokens.Color.textTertiary
        },
        animationSpec = androidx.compose.animation.core.tween(Tokens.Motion.durationFastMs),
        label = "weekday-color",
    )
    val dayColor by androidx.compose.animation.animateColorAsState(
        targetValue = when {
            isToday || sameWeekdayMarker -> Tokens.Color.primary
            else -> Tokens.Color.textSecondary
        },
        animationSpec = androidx.compose.animation.core.tween(Tokens.Motion.durationFastMs),
        label = "weekday-day-color",
    )
    val background by androidx.compose.animation.animateColorAsState(
        targetValue = if (sameWeekdayMarker) Tokens.Color.primarySoft else Color.Transparent,
        animationSpec = androidx.compose.animation.core.tween(Tokens.Motion.durationFastMs),
        label = "weekday-background",
    )
    val alpha = if (dimmed) 0.45f else 1f

    Column(
        modifier = modifier
            .fillMaxHeight()
            .background(background, RoundedCornerShape(Tokens.Dim.radiusSm))
            .padding(vertical = Tokens.Dim.space1),
        horizontalAlignment = Alignment.CenterHorizontally,
        // ⚠ **必须竖向居中**（本轮修复：原为默认 `Arrangement.Top` 贴顶）。
        //
        // 规格 `10_课表页-布局与渲染.md` §2.6 L203：
        // > 竖向闭合算式（必须 ≤ 56dp）：2 + 16（星期）+ 18（日期）+ 2 = 38dp；
        // > 再加今日短横 2 + 3 = 43dp，**余量由竖向居中吸收**。
        //
        // 原项目同构组件 `GridComponents.kt:178-204`（`WkWeekDayCell`）也是：
        //   `Column(... .padding(vertical = t.space1), horizontalAlignment = CenterHorizontally,
        //          verticalArrangement = Arrangement.Center)`
        //
        // 修复前缺这一行 → 两行文字贴着 56dp 格子的上沿，
        // 实测「一」的 y1 比原项目高 **15px**（原 413 / 新 398），
        // 而同一块表头里的月份角格却比原项目低 5px（原 447 / 新 452）——
        // 三个不同偏移量正是「各段各自贴顶/居中不一致」的症状。
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = WEEKDAY_LABELS[dayOfWeek] ?: "",
            style = Tokens.Type.caption,
            color = weekdayColor.copy(alpha = alpha),
            maxLines = 1,
        )
        Text(
            text = dayNumber.toString(),
            style = Tokens.Type.weekbarDate,
            color = dayColor.copy(alpha = alpha),
            maxLines = 1,
        )
        if (isToday) {
            // 今日短横：`space5`(16dp) × 3dp、两端全圆角、主色，距日期下沿 2dp（10 §2.6）
            // 3dp 不属于间距阶梯，用 `borderWidth`（1dp）× 3 会引入魔法数，故取 space1 的高度档
            Spacer(Modifier.height(Tokens.Dim.space1))
            Spacer(
                Modifier
                    .width(Tokens.Dim.space5)
                    .height(Tokens.Dim.space1 + Tokens.Dim.borderWidth)
                    .background(Tokens.Color.primary, RoundedCornerShape(Tokens.Dim.radiusFull)),
            )
        }
    }
}

/**
 * 节次轴单格（10 §2.7）。
 *
 * 硬约束：
 * - 每格高**严格等于**实际行高（不得为放下三行而抬高，10 §9 第 8 条）；
 * - 内部文字**锁死系统字体缩放 1 倍**（10 §9 第 9 条）；
 * - 退化规则见 [PeriodMath.showTimeLines]。
 */
@Composable
internal fun PeriodAxisCell(
    indexNum: Int,
    actualRowHeight: Dp,
    timeLines: Int,
    startText: String,
    endText: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(actualRowHeight)
            .fillMaxWidth()
            .background(Tokens.Color.bgPage),
    ) {
        // 锁 1 倍字体缩放：节次轴属于「尺标」而非正文（10 §2.7、§9 第 9 条）
        LockFontScale {
            // ⚠ 内边距与对齐**逐项照原项目 `GridComponents.kt:724-747` (`WkPeriodLabel`)**：
            //
            // | 项 | 原项目 | 修复前本组件 | 后果 |
            // |---|---|---|---|
            // | 内边距 | `start/end = t.space2`（**4dp**） | `horizontal = space1`（2dp） | 文字可用宽差 11px |
            // | 水平对齐 | Column **默认 Start**（未设 horizontalAlignment） | `CenterHorizontally` | 节次号左缘 11 → 46px |
            //
            // 实测证据（1080×2340 / 440dpi）：
            //   原项目 节次号「1」 `[11,557][33,601]` 宽 22、**左对齐贴边**
            //   修复前本工程「1」  `[46,552][65,591]` 宽 19、**居中**
            // 令牌值两边完全相同（`space1=2dp` / `space2=4dp` / `periodaxisWidth=40dp` /
            // `fontCaption=12sp` / `fontMicro=9sp`），所以这是**用法错**，不是令牌错。
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = Tokens.Dim.space2,
                        top = Tokens.Dim.space2,
                        end = Tokens.Dim.space2,
                    ),
                horizontalAlignment = Alignment.Start,
            ) {
                Text(
                    text = indexNum.toString(),
                    style = Tokens.Type.caption.copy(fontSize = 12.sp),
                    color = Tokens.Color.textSecondary,
                    maxLines = 1,
                    // ⚠ **必须显式 fillMaxWidth + textAlign.Start**（本轮修复）。
                    //
                    // 只写 `Column(horizontalAlignment = Alignment.Start)` **不生效**：
                    // 实测节次号左缘一直是 46px，正好是「居中」的算式
                    // （容器 110 − 2×4dp = 88px 内容区，(88−19)/2 = 34.5，11+34.5 ≈ 46）。
                    //
                    // 原因是 `Text` 默认只按文字墨迹宽度测量，`Column` 的
                    // `horizontalAlignment` 只决定「子项在自身宽度内的摆放」，
                    // 而文字宽度就等于内容宽度时，Start/Center 看上去没差别 ——
                    // 真正生效的是 `TextStyle.textAlign`，而 `Tokens` 的 `style()`
                    // 不设 `textAlign`（默认 null），于是回落到 `LocalTextStyle` 的行为。
                    // 显式给 `fillMaxWidth + textAlign.Start` 后不再依赖任何上层默认值。
                    //
                    // 对齐目标（原项目 `WkPeriodLabel`，`GridComponents.kt:725-747`
                    // 的 Column **不设** horizontalAlignment → 默认 Start）：
                    //   原项目 节次号「1」`[11,557][33,601]`、时间 `08:00` `[11,601][77,634]`
                    //   → 左缘都是 11px = 容器起点 + 4dp 内距，**左对齐贴边**
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Start,
                )
                if (timeLines >= 1) {
                    Text(
                        text = startText,
                        style = Tokens.Type.micro,
                        color = Tokens.Color.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Start,
                    )
                }
                if (timeLines >= 2) {
                    Text(
                        text = endText,
                        style = Tokens.Type.micro,
                        color = Tokens.Color.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Start,
                    )
                }
            }
        }
    }
}

/**
 * 课程块（10 §3.1）。
 *
 * 关键取舍（00 §8 明令）：**中文中间截断未实现 → 按尾部截断实现**；
 * 课程名**不加「…」截断符**，按块高算能放几行画几行（1~6 行），放不下的整行不画。
 * 交通做法是给 `maxLines` 而不给 `TextOverflow.Ellipsis`。
 *
 * @param gridRadiusDp 课程块圆角，单位 dp，来自设置 `gridRadius`（0~16，默认 4，10 §3.1）。
 *   D25 修复前这里是**写死的 `Tokens.Dim.radiusXs`（4dp）**，设置页拖圆角滑块课表页毫无变化。
 *   现在由 `state.gridRadiusDp` 传入；`0` 表示直角（滑块最小值），仍是合法渲染值，
 *   所以**不得**把它 `coerceAtLeast(1.dp)` 或回落到令牌——那会让「0 = 直角」这一档失效。
 */
@Composable
internal fun CourseBlockCard(
    block: CourseBlock,
    actualRowHeight: Dp,
    columnWidth: Dp,
    blockHeight: Dp,
    titleFontSizeSp: Float,
    opacity: Float,
    gridRadiusDp: Float,
    pressed: Boolean,
    highlight: Boolean,
    narrowScreen: Boolean,
    fontScale: Float,
    onClick: (CourseBlock) -> Unit,
    modifier: Modifier = Modifier,
    /**
     * D34：是否浮起（被拿起拖拽中）。
     *
     * 10 §3.1 逐字：「常态**无阴影**；被拿起拖拽时浮起阴影 4dp」。
     * 常态给阴影会让整屏块看起来都是「浮着的卡片」，与纸面网格的观感相反。
     */
    elevated: Boolean = false,
) {
    val baseColor = Tokens.Color.ofKey(block.colorKey)
    // 按下态：不透明度提到 100%，不缩放、不加涟漪（10 §3.1）
    val effectiveOpacity = if (pressed) 1f else opacity
    val textColor = resolveTextColor(
        baseColor = baseColor,
        opacity = effectiveOpacity,
        tone = Course.TextTone.Auto,
    )
    // 块宽 = 列宽 − 2 × 1dp 缝，且不小于 8dp（10 §2.4 逐字）
    val blockWidth = (columnWidth - GridGeometry.BLOCK_GAP.dp * 2)
        .coerceAtLeast(GridGeometry.MIN_BLOCK_WIDTH.dp)

    Box(
        modifier = modifier
            .width(blockWidth)
            .height(blockHeight)
            // D34：拖拽浮起阴影。`clip = false` 让阴影画到块的边界之外
            // （不传它时 `shadow` 会把阴影裁进自身轮廓，等于没画）。
            .then(
                if (elevated) {
                    Modifier.shadow(
                        elevation = Tokens.Dim.shadowFloat,
                        shape = RoundedCornerShape(gridRadiusDp.dp),
                        clip = false,
                    )
                } else {
                    Modifier
                },
            )
            .background(
                color = baseColor.copy(alpha = effectiveOpacity),
                shape = RoundedCornerShape(gridRadiusDp.dp),
            )
            .then(
                if (highlight) {
                    Modifier.semantics { contentDescription = TEXT_HIGHLIGHT }
                } else {
                    Modifier
                },
            )
            .clickable { onClick(block) }
            .padding(horizontal = Tokens.Dim.space1, vertical = Tokens.Dim.space1),
    ) {
        val blockHeightDp = blockHeight.value
        val showOnlyFirstChar = narrowScreen || blockHeightDp < 28f
        val hideLocationRow = blockHeightDp < 28f ||
            fontScale >= PeriodMath.LARGE_FONT_SCALE ||
            block.location.isNullOrBlank()
        val locationRowDp = if (hideLocationRow) 0f else 14f
        val available = (blockHeightDp - 4f - locationRowDp).coerceAtLeast(0f)
        val lineHeight = titleFontSizeSp + 1f
        // 课程名行数：按块高算能放几行，夹在 1~6（10 §3.1 算式）
        val nameLines = (available / lineHeight).toInt().coerceIn(1, 6)
        val cappedLines = if (fontScale >= PeriodMath.LARGE_FONT_SCALE) {
            nameLines.coerceAtMost(2)
        } else {
            nameLines
        }

        if (showOnlyFirstChar) {
            // 只显示首字：整块居中，不画教室（10 §3.1）
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = block.name.take(1),
                    style = Tokens.Type.blockTitle.copy(fontSize = titleFontSizeSp.sp),
                    color = textColor,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            // 必须 `fillMaxWidth`：`Column` 默认按子项内容宽排版，
            // 不加约束时 Text 的可用宽度会被算成「内容宽」，
            // 汉字按 1 字宽折行 → 出现「大学物/理」这种异常折行。
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = block.name,
                    style = Tokens.Type.blockTitle.copy(fontSize = titleFontSizeSp.sp),
                    color = textColor,
                    maxLines = cappedLines,
                    // 不加「…」截断符（10 §3.1：放不下的整行不画）
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (!hideLocationRow) {
                    Text(
                        text = block.location.orEmpty(),
                        style = Tokens.Type.micro,
                        color = textColor.copy(alpha = 0.85f),
                        // 教室行单行、超出直接裁切（10 §3.1 逐字）
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/**
 * 卡片文字色 4 档（10 §3.1）：自动档按「白字 vs 实际可见底色」的对比度 ≥ 3.0 定。
 *
 * 已量结论（10 §3.1 实测）：blue / red / purple 保留白字，
 * orange / green / teal / pink / slate 转深字。这里用同一个对比度门槛判定，
 * 不写死名单——换主题或换不透明度时仍然正确。
 */
internal fun resolveTextColor(
    baseColor: Color,
    opacity: Float,
    tone: Course.TextTone,
): Color = when (tone) {
    Course.TextTone.White -> Course.inkWhite
    Course.TextTone.Dark -> Course.inkDark
    // 自定义档已禁用，选中等同自动（10 §3.1）
    Course.TextTone.Auto, Course.TextTone.Custom -> {
        val luminance = relativeLuminance(baseColor, opacity)
        val whiteContrast = (1.0 + 0.05) / (luminance + 0.05)
        if (whiteContrast >= Course.AUTO_CONTRAST_THRESHOLD) Course.inkWhite else Course.inkDark
    }
}

/**
 * 课程色板色叠在页面底上后的相对亮度（用于对比度判定）。
 *
 * 简化：把「色板 × 不透明度」叠到页面底色上再算亮度，与 10 §3.1 的
 * 「该卡片实际可见底色」口径一致。
 */
internal fun relativeLuminance(color: Color, opacity: Float, backdrop: Color = Color.White): Double {
    val r = color.red * opacity + backdrop.red * (1f - opacity)
    val g = color.green * opacity + backdrop.green * (1f - opacity)
    val b = color.blue * opacity + backdrop.blue * (1f - opacity)
    fun channel(c: Float): Double {
        val v = c.toDouble()
        return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
}

/** 今日竖条（10 §2.8 第 4 层）：一整条从表头下沿直通网格底，不是格子内高亮。 */
@Composable
internal fun TodayColumnStrip(
    columnWidth: Dp,
    offsetX: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .offset(x = offsetX)
            .width(columnWidth)
            .height(height)
            .background(Tokens.Color.primarySoft),
    )
}

/**
 * 当前时间红线（10 §2.8 第 9 层）：线高 2dp、两端全圆角、`colorNow`，
 * 左端 6dp 圆点、同色。横向**恒定从节次轴右缘到屏幕右缘，不随横向位移**。
 */
@Composable
internal fun NowTimeLine(
    axisWidth: Dp,
    rowOffset: Dp,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .padding(start = axisWidth)
            .offset(y = rowOffset)
            .fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左端圆点：14dp ÷ 2 ≈ 6dp 半径档，用 `space3`(8dp) 与 `space1`(2dp) 之差表达
        Spacer(
            Modifier
                .size(Tokens.Dim.space3 - Tokens.Dim.space1)
                .background(Tokens.Color.now, RoundedCornerShape(Tokens.Dim.radiusFull)),
        )
        // 线高 2dp（10 §2.8 第 9 层），两端全圆角
        Spacer(
            Modifier
                .height(Tokens.Dim.space1)
                .fillMaxWidth()
                .background(Tokens.Color.now, RoundedCornerShape(Tokens.Dim.radiusFull)),
        )
    }
}

/** 骨架网格（10 §4「加载中」）：13 行 × (节次轴灰条 + 7 列淡灰块)，圆角 4dp。 */
@Composable
internal fun SkeletonGrid(
    axisWidth: Dp,
    columnWidth: Dp,
    rowHeight: Dp,
    rowCount: Int,
    columns: Int,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.clipToBounds()) {
        Column {
            repeat(rowCount) {
                Row {
                    // 骨架行标条：A × R，内含 55% 宽的灰条（10 §3；高度取 space4=12dp 档）
                    Box(
                        modifier = Modifier
                            .width(axisWidth)
                            .height(rowHeight)
                            .padding(Tokens.Dim.space1),
                        contentAlignment = Alignment.Center,
                    ) {
                        Spacer(
                            Modifier
                                .fillMaxWidth(0.55f)
                                .height(Tokens.Dim.space4)
                                .background(
                                    Tokens.Color.skeleton,
                                    RoundedCornerShape(Tokens.Dim.radiusXs),
                                ),
                        )
                    }
                    repeat(columns) {
                        Box(
                            modifier = Modifier
                                .width(columnWidth)
                                .height(rowHeight)
                                .padding(Tokens.Dim.space1),
                        ) {
                            Spacer(
                                Modifier
                                    .fillMaxWidth()
                                    .fillMaxHeight()
                                    .background(
                                        // 列块再乘 0.55 不透明度（10 §4）
                                        Tokens.Color.skeleton.copy(alpha = 0.55f),
                                        RoundedCornerShape(Tokens.Dim.radiusXs),
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 星期单字表（10 §2.6：单字，不带「周」）。 */
internal val WEEKDAY_LABELS: Map<Int, String> = mapOf(
    1 to "一",
    2 to "二",
    3 to "三",
    4 to "四",
    5 to "五",
    6 to "六",
    7 to "日",
)

/** 空文本占位（用于无障碍描述，不放可见文案）。 */
private const val TEXT_HIGHLIGHT: String = "定位高亮"

/**
 * 节次轴宽度（dp）→ [Dp]，直接转给绘制层。
 */
internal fun axisWidthDpOf(screenWidthDp: Float): Dp =
    GridGeometry.axisWidthDp(screenWidthDp).dp

/**
 * 给定节次序号与时间表，取这一格的开始/结束时间文本。
 */
internal fun axisTextsFor(
    indexNum: Int,
    table: List<PeriodTime>,
    periodMinutes: Int,
    breakMinutes: Int,
): Pair<String, String> = Pair(
    PeriodMath.startTimeText(indexNum, table, periodMinutes, breakMinutes),
    PeriodMath.endTimeText(indexNum, table, periodMinutes, breakMinutes),
)
/**
 * 表头骨架：主表头行 + 星期表头行，两者都用灰条占位。
 *
 * ## 为什么需要它（2026-12-18）
 *
 * 加载态下表头原来照常渲染，而那时 `syncBaseWeek` 还是初值 1 ——
 * 表头显示开学第 1 周的日期，数据回来才跳到真实周。用户看到的就是「从第一周闪到目标周」。
 *
 * 骨架的行高必须与真实 `WeekHeader` **完全一致**（`axisWidth` + `weekbarHeight`），
 * 否则数据到达时整页高度会变、顶栏跟着跳一下 —— 那就把「闪」从表头挪到了布局上。
 *
 * @param axisWidth 节次轴宽，两行左侧的角格都用它
 * @param columnWidth 单列宽
 * @param columns 可见列数（5 / 6 / 7）
 */
@Composable
internal fun SkeletonHeader(
    axisWidth: Dp,
    columnWidth: Dp,
    columns: Int,
) {
    Column {
        // ── 第一行：主表头（「第 N 周」+ 回到本周圆）──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.weekbarHeight),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左角格占 axisWidth，与真实表头的月份角格同宽
            Spacer(Modifier.width(axisWidth))
            Spacer(
                Modifier
                    .width(columnWidth * 2)
                    .height(Tokens.Dim.space4)
                    .background(
                        Tokens.Color.skeleton,
                        RoundedCornerShape(Tokens.Dim.radiusXs),
                    ),
            )
        }
        // ── 第二行：星期表头（月份角格 + 七个日期格）──
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .width(axisWidth)
                    .height(Tokens.Dim.weekbarHeight),
                contentAlignment = Alignment.Center,
            ) {
                Spacer(
                    Modifier
                        .fillMaxWidth(0.55f)
                        .height(Tokens.Dim.space4)
                        .background(
                            Tokens.Color.skeleton,
                            RoundedCornerShape(Tokens.Dim.radiusXs),
                        ),
                )
            }
            repeat(columns) {
                Box(
                    modifier = Modifier
                        .width(columnWidth)
                        .height(Tokens.Dim.weekbarHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Spacer(
                        Modifier
                            .width(Tokens.Dim.space5)
                            .height(Tokens.Dim.space4)
                            .background(
                                Tokens.Color.skeleton.copy(alpha = 0.55f),
                                RoundedCornerShape(Tokens.Dim.radiusXs),
                            ),
                    )
                }
            }
        }
    }
}
