package com.workspace.timetable.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 下拉菜单（05 §4.1 / 04 §4.6）。
 *
 * 逐项依据 05 §4.1：
 * - 触发位置：从被点字段正下方展开，左边缘对齐字段左内边距（16dp）；
 * - 尺寸：宽 = 字段宽 − 32dp，最小 160dp；高最大 = 屏高 × 0.44；圆角 12dp；阴影 2dp；
 * - 行：高 48dp、左右内边距 16dp、文字 14/20；选中行主色 500，未选中主文字色 400；
 * - 偏移：与字段底边 4dp；窄屏减到 2dp；
 * - 进出动画：从高度 0 → 目标高，**锚点为顶部**（向上展开会与字段重叠），160ms 标准缓动；
 *   关闭时反向 120ms；进出都带 0.96 → 1 的透明度淡入（不做位移，避免与字段抢视线）；
 * - 行数 > 8 时内部滚动；**上下边缘留 8dp 内边距**（不留会在首行/末行贴边处露出一条发丝白线）；
 * - 选中行**不回填后不关闭**：点选即关闭并把值写回字段（单选语义）；
 * - 遮罩：**无遮罩**（锚定浮层不遮罩），点外部关闭；
 * - 空选项：不画菜单，显示「暂无可选项」；
 * - 禁用：字段不可点，不展开。
 *
 * 05 §3.1 硬规则：锚定浮层**无遮罩**——遮罩会把「弹出的卡」与「触发它的按钮」切成两块，
 * 用户失去位置感。所以本组件不自带遮罩，由宿主 [AnchoredOverlay] 保证。
 *
 * @param options 选项文字。
 * @param selectedIndex 当前选中索引。`-1` 表示无选中。
 * @param onSelect 选择回调（点选即应关闭）。
 * @param modifier 修饰符。
 */
@Composable
fun DropdownMenuCard(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxVisibleRows: Int = 8,
) {
    // 空选项：不画菜单（05 §4.1）
    if (options.isEmpty()) return

    val metrics = rememberScreenMetrics()
    // 高最大 = 屏高 × 0.44（05 §4.1）
    val maxHeight = (metrics.screenHeightDp * 0.44f).dp
    val rowHeight = Tokens.Dim.touchMin
    val visibleRows = minOf(options.size, maxVisibleRows)
    val idealHeight = rowHeight * visibleRows + 16.dp // 上下各 8dp 内边距
    val height = minOf(idealHeight, maxHeight)

    // D40：展开进度 0 → 1（160ms 标准缓动，见下方 modifier 的说明）
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { expanded = true }
    val dropProgress by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = tween(
            durationMillis = Tokens.Motion.durationBaseMs,
            easing = Tokens.Motion.easeStandard,
        ),
        label = "dropdown-expand",
    )

    Column(
        modifier = modifier
            .widthIn(min = 160.dp)
            .heightIn(max = height)
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.bgSurface)
            // ── D40：进出场动画（本文件头 L42-43 的规格，此前**未实现**）──
            //
            // 规格原文：
            // > 进出动画：从高度 0 → 目标高，**锚点为顶部**（向上展开会与字段重叠），
            // > 160ms 标准缓动；关闭时反向 120ms；进出都带 0.96 → 1 的透明度淡入
            // > （不做位移，避免与字段抢视线）
            //
            // 为什么「不做位移」：锚定浮层紧贴字段，位移会让它与字段之间出现一条缝，
            // 观感像「菜单从字段里抽出来」；而高度展开是从字段底边「长出来」，
            // 位置感最强。原项目 `WkAnchoredDropdown` 也是这个做法（`PickerComponents.kt:780`）。
            //
            // 「锚点为顶部」的实现：`transformOrigin` 默认就是顶部居中，
            // 配合 `scaleY` 从 0 起才是「从顶部长出来」；若用 `animateContentSize`
            // 会从中心展开，与规格不符。
            .graphicsLayer {
                // 0.96 → 1 透明度（规格 L43）
                alpha = 0.96f + 0.04f * dropProgress
                // 高度 0 → 目标高（用 scaleY 达到「锚点顶部」的效果）
                scaleY = dropProgress
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
            }
            // 上下边缘各留 8dp（05 §4.1：不留会露出白线）
            .padding(vertical = Tokens.Dim.space3),
    ) {
        val scrollable = options.size > maxVisibleRows
        if (scrollable) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                DropdownRows(options, selectedIndex, onSelect, rowHeight)
            }
        } else {
            DropdownRows(options, selectedIndex, onSelect, rowHeight)
        }
    }
}

/** 菜单行集合。 */
@Composable
private fun ColumnScope.DropdownRows(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    rowHeight: androidx.compose.ui.unit.Dp,
) {
    options.forEachIndexed { index, label ->
        val selected = index == selectedIndex
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // 行高 48dp、左右内边距 16dp（05 §4.1）
                .height(rowHeight)
                .padding(horizontal = Tokens.Dim.space5)
                .then(
                    Modifier.clickable(role = Role.Button) { onSelect(index) },
                ),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = label,
                style = Tokens.Type.body,
                // 选中主色 500、未选中主文字色 400（05 §4.1）
                color = if (selected) Tokens.Color.primary else Tokens.Color.textPrimary,
                fontWeight = if (selected) {
                    androidx.compose.ui.text.font.FontWeight.W500
                } else {
                    androidx.compose.ui.text.font.FontWeight.W400
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 内部滚动（下拉菜单行数超出可视区时）。 */
/**
 * 下拉菜单的字段侧触发器外观（05 §4.1）。
 *
 * 只负责**字段本身长什么样**（行高 48dp、右侧 `▾` 12dp、值文字 14/20），
 * 展开的菜单与锚定定位由宿主负责——这样同一外观能复用到「就地选择」的所有场景。
 *
 * 05 §1.5：`▾`（就地选择）与 `›`（跳页）**严格互斥**，本组件只画 `▾`。
 *
 * @param label 字段标签。
 * @param value 当前值文字。`null` 时显示占位。
 * @param placeholder 无值时的占位文字。
 * @param onClick 点击展开。
 */
@Composable
fun DropdownField(
    label: String?,
    value: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "请选择",
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            .then(
                if (enabled) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (label != null) {
            Text(
                text = label,
                style = Tokens.Type.body,
                color = Tokens.Color.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = value ?: placeholder,
            style = Tokens.Type.body,
            color = if (value != null) Tokens.Color.textPrimary else Tokens.Color.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(Tokens.Dim.space2))
        // 就地选择 `▾` 12dp（04 §7.2）
        GlyphIcon(
            glyph = Glyph.ChevronDownSmall,
            size = 12.dp,
            tint = Tokens.Color.iconSecondary,
            contentDescription = null,
        )
    }
}

/**
 * 日期选择（05 §4.7 / 04 §4.5）—— 日历月视图。
 *
 * 逐项依据 05 §4.7：
 * - 容器：底部弹层；
 * - 头部：`‹` 月份 / 年份 `›`，标题 16/24/600 居中；左右箭头 20dp，热区 48dp；
 * - 星期表头：一行 7 列，12/16/400 三级色，行高 32dp；
 * - 日期格：7 列，格 40dp 高、宽等分；日期数字 14/20；
 * - **固定 6 行**（不因月份天数变化而改变高度——高度跳动会让上方的输入行位移）；
 * - 当前月内日期：主文字色；非当前月：三级色（可点，点了跳到该月）；
 * - 今天：主色文字 + 1dp 主色描边圆圈；
 * - 选中：主色实心圆 + 反色文字（**圆圈直径 = 格宽 − 6dp**，不撑满整格）；
 * - 圆角：格本身**不做圆角**（是圆不是方，避免与选中圆冲突）；
 * - 顶部到底部额外交接：底部「取消 / 确定」两枚按钮，高 40dp，右对齐，间距 4dp；
 * - **不可选日期（超出范围）：40% 不透明且不响应点击**；
 * - 立即生效与二次确认：点「确定」才回填（不是点日期即回填）。
 *
 * 04 §9 第 16 条：**日历必须固定 6 行**。月份 28 天时只铺 4 行、31 天时铺 6 行，
 * 弹层高度会逐月跳动，用户点月份箭头时整个面板上下抖。
 *
 * @param year 当前显示年份。
 * @param month 当前显示月份 1~12。
 * @param selectedDay 已选日 1~31；`null` 表示未选。
 * @param onMonthChange 翻月回调（delta 为 -1 / +1）。
 * @param onDayClick 点某天。
 * @param todayDay 今天的日号（用于画「今天」圈）；`null` 表示当前月不是本月。
 * @param minDay 可选最小日；`null` 不限。
 * @param maxDay 可选最大日；`null` 不限。
 */
@Composable
fun CalendarMonthGrid(
    year: Int,
    month: Int,
    selectedDay: Int?,
    onMonthChange: (Int) -> Unit,
    onDayClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    todayDay: Int? = null,
    minDay: Int? = null,
    maxDay: Int? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        // 头部：‹ 月份 / 年份 ›，标题 16/24/600 居中（05 §4.7）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CalendarArrow(Glyph.ChevronRight, "上个月", flipped = true) { onMonthChange(-1) }
            Text(
                text = "$year 年 $month 月",
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            CalendarArrow(Glyph.ChevronRight, "下个月", flipped = false) { onMonthChange(1) }
        }
        Spacer(Modifier.height(Tokens.Dim.space4))

        // 星期表头：7 列，12/16/400 三级色，行高 32dp（05 §4.7）
        Row(modifier = Modifier.fillMaxWidth().height(32.dp)) {
            listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = Tokens.Type.caption,
                        color = Tokens.Color.textTertiary,
                    )
                }
            }
        }

        // 日期格：固定 6 行（04 §9 第 16 条）
        val firstWeekday = weekdayOfMonthStart(year, month) // 0 = 周一
        val daysInMonth = daysInMonth(year, month)
        val daysInPrevMonth = daysInMonth(year, if (month == 1) 12 else month - 1)

        for (row in 0 until 6) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val cell = row * 7 + col
                    val dayNumber = cell - firstWeekday + 1
                    val inCurrentMonth = dayNumber in 1..daysInMonth
                    val displayDay = when {
                        dayNumber < 1 -> daysInPrevMonth + dayNumber
                        dayNumber > daysInMonth -> dayNumber - daysInMonth
                        else -> dayNumber
                    }
                    val selectable = inCurrentMonth && isDaySelectable(dayNumber, minDay, maxDay)
                    Box(
                        modifier = Modifier.weight(1f).height(40.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selectable) {
                            DayCell(
                                day = displayDay,
                                inCurrentMonth = inCurrentMonth,
                                selected = inCurrentMonth && selectedDay == dayNumber,
                                isToday = inCurrentMonth && todayDay == dayNumber,
                                onClick = {
                                    if (inCurrentMonth) onDayClick(dayNumber) else onMonthChange(if (dayNumber < 1) -1 else 1)
                                },
                            )
                        } else if (inCurrentMonth) {
                            // 不可选日期：40% 不透明且不响应点击（05 §4.7）
                            Box(modifier = Modifier.alpha(0.4f)) {
                                DayCell(
                                    day = displayDay,
                                    inCurrentMonth = true,
                                    selected = false,
                                    isToday = false,
                                    onClick = null,
                                )
                            }
                        } else {
                            // 非当前月的格可点（点了跳月），正常不透明
                            DayCell(
                                day = displayDay,
                                inCurrentMonth = false,
                                selected = false,
                                isToday = false,
                                onClick = { onMonthChange(if (dayNumber < 1) -1 else 1) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 单个日期格。 */
@Composable
private fun DayCell(
    day: Int,
    inCurrentMonth: Boolean,
    selected: Boolean,
    isToday: Boolean,
    onClick: (() -> Unit)?,
) {
    Box(
        modifier = Modifier
            .size(Tokens.Dim.calendarCell)
            .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
            .background(
                if (selected) Tokens.Color.primary else androidx.compose.ui.graphics.Color.Transparent,
            )
            .then(
                if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (isToday && !selected) {
            // 今天：主色文字 + 1dp 主色描边圆圈
            Box(
                modifier = Modifier
                    .size(Tokens.Dim.calendarCell)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                    .border(
                        width = Tokens.Dim.borderWidth,
                        color = Tokens.Color.primary,
                        shape = RoundedCornerShape(Tokens.Dim.radiusFull),
                    ),
            )
        }
        Text(
            text = day.toString(),
            style = Tokens.Type.body,
            color = when {
                selected -> Tokens.Color.onAccent
                isToday -> Tokens.Color.primary
                inCurrentMonth -> Tokens.Color.textPrimary
                else -> Tokens.Color.textTertiary
            },
        )
    }
}

/** 月份左右箭头（20dp，热区 48dp，05 §4.7）。 */
@Composable
private fun CalendarArrow(
    glyph: Glyph,
    description: String,
    flipped: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(Tokens.Dim.touchMin)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(
            glyph = glyph,
            size = 20.dp,
            tint = Tokens.Color.icon,
            contentDescription = description,
            modifier = if (flipped) Modifier.scale(scaleX = -1f, scaleY = 1f) else Modifier,
        )
    }
}

// ── 日历计算（纯函数，便于单元测试与复用）─────────────────────────────

/** 某年某月 1 号是周几（0 = 周一 … 6 = 周日）。 */
internal fun weekdayOfMonthStart(year: Int, month: Int): Int {
    val cal = java.util.Calendar.getInstance()
    cal.set(year, month - 1, 1)
    // Calendar 的 SUNDAY=1…SATURDAY=7；转成 周一=0
    val dow = cal.get(java.util.Calendar.DAY_OF_WEEK)
    return (dow + 5) % 7
}

/** 某年某月的天数。 */
internal fun daysInMonth(year: Int, month: Int): Int {
    val cal = java.util.Calendar.getInstance()
    cal.set(year, month - 1, 1)
    return cal.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
}

/** 某日是否在可选范围内。 */
internal fun isDaySelectable(day: Int, minDay: Int?, maxDay: Int?): Boolean {
    if (minDay != null && day < minDay) return false
    if (maxDay != null && day > maxDay) return false
    return true
}
