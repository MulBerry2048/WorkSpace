package com.workspace.timetable.ui.screens.todo

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import com.workspace.timetable.ui.common.OverlayEnter
import com.workspace.timetable.ui.common.OverlayMotion
import com.workspace.timetable.ui.common.overlayEnter
import com.workspace.timetable.ui.common.scrimFadeIn
import com.workspace.timetable.ui.screens.todo.logic.TodoSettingKeys
import com.workspace.timetable.ui.screens.todo.logic.TodoViewDate
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 待办页的三类浮层（30_待办页.md §3.10 日历 / §3.9 时间轴设置 / §3.11 长按菜单）。
 *
 * ⚠ 本文件不得出现 `Color(0x...)` 字面量：色值全取自 [Tokens]。
 */

/**
 * 日历对话框（点顶栏第 2 行日期弹出）。
 *
 * 结构：月份标题「2026 年 11 月」+ ‹ › + 周标题行（一…日）+ 6×7 日期格 + 底部「今天」。
 * 选中日主色实心圆；今天描边圆；非本月日期三级文字色。
 *
 * @param anchorDate 打开时定位到的日期（= 当前视图日期）
 * @param onPick 选中某天（回调即关闭）
 * @param onDismiss 点遮罩 / 返回键
 */
@Composable
fun TodoCalendarDialog(
    anchorDate: String,
    today: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val anchor = TodoViewDate.parse(anchorDate) ?: TodoViewDate.parse(today) ?: return
    var yearMonth by remember(anchorDate) {
        mutableIntStateOf(anchor.year * 12 + (anchor.monthValue - 1))
    }
    val year = yearMonth / 12
    val month = yearMonth % 12 + 1
    val leadingBlanks = firstWeekdayOffset(year, month)
    val dayCount = TodoViewDate.daysInMonth(year, month)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgScrim)
            // D40：遮罩淡入（原项目 WkBottomSheet 的遮罩与面板读同一 progress）
            .scrimFadeIn(OverlayMotion.DIALOG_MS)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(Tokens.Dim.dialogWidth)
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .clickable(enabled = false) { }
                // D40：卡片 0.94 → 1 缩放进场，160ms（原项目 WkDialog）
                .overlayEnter(OverlayEnter.Dialog)
                .padding(Tokens.Dim.space4),
        ) {
            // 月份标题 + 左右翻月
            Row(verticalAlignment = Alignment.CenterVertically) {
                TodoIconHit(
                    glyph = Glyph.ChevronRight,
                    contentDescription = "上个月",
                    onClick = { yearMonth -= 1 },
                    tint = Tokens.Color.icon,
                )
                Text(
                    text = TodoViewDate.monthTitle(year, month),
                    style = Tokens.Type.bodyMedium,
                    color = Tokens.Color.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                TodoIconHit(
                    glyph = Glyph.ChevronRight,
                    contentDescription = "下个月",
                    onClick = { yearMonth += 1 },
                    tint = Tokens.Color.icon,
                )
            }
            Spacer(Modifier.height(Tokens.Dim.space2))

            // 周标题行（周一开头，与 02 §5 的周口径一致）
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
                    Text(
                        text = label,
                        style = Tokens.Type.micro,
                        color = Tokens.Color.textTertiary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(Tokens.Dim.space1))

            // 6×7 日期格
            var day = 1
            for (row in 0 until 6) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    for (col in 0 until 7) {
                        val cellIndex = row * 7 + col
                        if (cellIndex < leadingBlanks || day > dayCount) {
                            Box(modifier = Modifier.weight(1f).height(Tokens.Dim.calendarCell))
                        } else {
                            val date = "%04d-%02d-%02d".format(year, month, day)
                            val isToday = date == today
                            val isSelected = date == anchorDate
                            DayCell(
                                day = day,
                                isToday = isToday,
                                isSelected = isSelected,
                                modifier = Modifier.weight(1f),
                                onClick = { onPick(date) },
                            )
                            day += 1
                        }
                    }
                }
            }

            Spacer(Modifier.height(Tokens.Dim.space3))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = "今天",
                    style = Tokens.Type.captionXs,
                    color = Tokens.Color.primary,
                    modifier = Modifier
                        .clickable { onPick(today) }
                        .padding(horizontal = Tokens.Dim.space3, vertical = Tokens.Dim.space2),
                )
                Text(
                    text = "关闭",
                    style = Tokens.Type.captionXs,
                    color = Tokens.Color.textSecondary,
                    modifier = Modifier
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = Tokens.Dim.space3, vertical = Tokens.Dim.space2),
                )
            }
        }
    }
}

/** 单个日期格：选中主色实心、今天主色描边、其它常态。`weight` 由调用方在 RowScope 里给。 */
@Composable
private fun DayCell(
    day: Int,
    isToday: Boolean,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(Tokens.Dim.calendarCell)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(Tokens.Dim.calendarCell)
                .height(Tokens.Dim.calendarCell)
                .clip(CircleShape)
                .then(
                    when {
                        isSelected -> Modifier.background(Tokens.Color.primary)
                        isToday -> Modifier.border(Tokens.Dim.borderWidth, Tokens.Color.primary, CircleShape)
                        else -> Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = day.toString(),
                style = Tokens.Type.captionXs,
                color = when {
                    isSelected -> Tokens.Color.onAccent
                    isToday -> Tokens.Color.primary
                    else -> Tokens.Color.textPrimary
                },
                fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

/** 某年某月的 1 号是周几（周一=0 … 周日=6），用于首行留空。 */
internal fun firstWeekdayOffset(year: Int, month: Int): Int =
    runCatching {
        val first = java.time.LocalDate.of(year, month, 1)
        first.dayOfWeek.value - 1
    }.getOrDefault(0)

/**
 * 时间轴设置弹层（点时间轴标题行齿轮弹出）。
 *
 * 三项：默认一屏时长（6/12/24 三档分段）、显示当前时间红线（开关）、时间轴显示课程块（开关）。
 *
 * 注意：本弹层**改的是「本次的显示」还是「全局默认」必须区分**——
 * 「默认一屏时长」写 `todo.defaultTimelineHours`（全局默认）；
 * 另两项写 `todo.showNowLine` / `todo.showCourseBlock`（全局）。
 * 本页不做「只影响本次」的临时开关（32 号文档第 9 节第 22 条：存量设置只在设置页可改，此处为其镜像）。
 */
@Composable
fun TodoTimelineSettingsSheet(
    spanHours: Double,
    showNowLine: Boolean,
    showCourseBlock: Boolean,
    onPickSpan: (Int) -> Unit,
    onToggleNowLine: (Boolean) -> Unit,
    onToggleCourseBlock: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgScrim)
            // D40：遮罩淡入
            .scrimFadeIn(OverlayMotion.SHEET_MS)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = Tokens.Dim.sheetMaxHeight)
                .clip(RoundedCornerShape(topStart = Tokens.Dim.radiusLg, topEnd = Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .clickable(enabled = false) { }
                // D40：面板从屏外上滑，240ms（原项目 WkBottomSheet）
                .overlayEnter(OverlayEnter.Sheet)
                .verticalScroll(rememberScrollState())
                .padding(Tokens.Dim.space4),
        ) {
            Text(
                text = "时间轴设置",
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.textPrimary,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(Tokens.Dim.space3))

            Text(text = "一屏时长", style = Tokens.Type.captionXs, color = Tokens.Color.textSecondary)
            Spacer(Modifier.height(Tokens.Dim.space2))
            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2)) {
                TodoSettingKeys.TIMELINE_HOURS_STEPS.forEach { hours ->
                    val selected = kotlin.math.abs(spanHours - hours) < 0.01
                    Box(
                        modifier = Modifier
                            .height(Tokens.Dim.capsuleHeight)
                            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                            .background(if (selected) Tokens.Color.primary else Tokens.Color.bgSubtle)
                            .clickable { onPickSpan(hours) }
                            .padding(horizontal = Tokens.Dim.space3),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = TodoSettingKeys.timelineHoursLabel(hours),
                            style = Tokens.Type.captionXxs,
                            color = if (selected) Tokens.Color.onAccent else Tokens.Color.textSecondary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }

            Spacer(Modifier.height(Tokens.Dim.space3))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.borderWidth)
                    .background(Tokens.Color.divider),
            )
            SheetSwitchRow("显示当前时间红线", showNowLine, onToggleNowLine)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.borderWidth)
                    .background(Tokens.Color.divider),
            )
            SheetSwitchRow("显示课程块", showCourseBlock, onToggleCourseBlock)
            Spacer(Modifier.height(Tokens.Dim.space4))
        }
    }
}

@Composable
private fun SheetSwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = Tokens.Type.captionXs,
            color = Tokens.Color.textPrimary,
            modifier = Modifier.weight(1f),
        )
        TodoSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * 待办长按菜单（30_待办页.md §3.11）。
 *
 * 条目：标记完成 / 复制到明天 / 删除。位置由调用方给出的锚点决定（此处用居中弹层承载，
 * 锚定浮层的精确坐标计算依赖上层布局，见回报「控件缺口」）。
 */
@Composable
fun TodoLongPressMenu(
    rowTitle: String,
    effectiveDone: Boolean,
    onMarkDone: () -> Unit,
    onCopyToTomorrow: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgScrim)
            // D40：遮罩淡入
            .scrimFadeIn(OverlayMotion.DIALOG_MS)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(Tokens.Dim.menuMinWidth)
                .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
                .background(Tokens.Color.bgSurface)
                // D40：长按菜单卡片 0.94 → 1 缩放，160ms（原项目 WkDialog）
                .overlayEnter(OverlayEnter.Dialog)
                .clickable(enabled = false) { }
                .padding(vertical = Tokens.Dim.space2),
        ) {
            Text(
                text = rowTitle,
                style = Tokens.Type.micro,
                color = Tokens.Color.textTertiary,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = Tokens.Dim.space3, vertical = Tokens.Dim.space1),
            )
            MenuItem(
                text = if (effectiveDone) "标记为未完成" else "标记完成",
                color = Tokens.Color.textPrimary,
                onClick = onMarkDone,
            )
            MenuItem(text = "复制到明天", color = Tokens.Color.textPrimary, onClick = onCopyToTomorrow)
            MenuItem(text = "删除", color = Tokens.Color.danger, onClick = onDelete)
        }
    }
}

@Composable
private fun MenuItem(text: String, color: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = Tokens.Dim.space3),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text = text, style = Tokens.Type.captionXs, color = color, maxLines = 1)
    }
}

/**
 * 课程详情浮层（点议程里的课程行弹出，30_待办页.md §3.5 只读行的下钻）。
 *
 * 只读：课程不能在待办页编辑，只能看与跳转。
 */
@Composable
fun TodoCourseDetailSheet(
    name: String,
    subtitle: String,
    sideTime: String,
    onOpenCourse: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgScrim)
            // D40：遮罩淡入
            .scrimFadeIn(OverlayMotion.SHEET_MS)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // D40：面板从屏外上滑，240ms
                .overlayEnter(OverlayEnter.Sheet)
                .clip(RoundedCornerShape(topStart = Tokens.Dim.radiusLg, topEnd = Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .clickable(enabled = false) { }
                .padding(Tokens.Dim.space4),
        ) {
            Text(text = name, style = Tokens.Type.bodyMedium, color = Tokens.Color.textPrimary)
            Spacer(Modifier.height(Tokens.Dim.space1))
            Text(text = subtitle, style = Tokens.Type.captionXs, color = Tokens.Color.textTertiary)
            Spacer(Modifier.height(Tokens.Dim.space1))
            Text(text = sideTime, style = Tokens.Type.captionXs, color = Tokens.Color.textSecondary)
            Spacer(Modifier.height(Tokens.Dim.space4))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.touchMin)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
                    .background(Tokens.Color.bgSubtle)
                    .clickable(onClick = onOpenCourse),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "查看课程", style = Tokens.Type.bodyMedium, color = Tokens.Color.primary)
            }
            Spacer(Modifier.height(Tokens.Dim.space2))
        }
    }
}
