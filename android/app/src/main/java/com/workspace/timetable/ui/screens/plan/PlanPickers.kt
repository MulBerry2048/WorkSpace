package com.workspace.timetable.ui.screens.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.tokens.Tokens
import java.time.LocalDate
import java.time.YearMonth

/**
 * 九个弹层目标（21 §3.8 控件 43–49）。
 *
 * 同一时刻只允许开一个：由 [PlanMetaState.picker] 是单值枚举保证。
 *
 * 三类形态：
 *  - 日期选择（[PlanPicker.START_DATE] / [PlanPicker.END_DATE]）：日历月视图，可翻月
 *  - 时间选择（[PlanPicker.START_TIME] / [PlanPicker.END_TIME]）：小时 + 分钟，
 *    **分钟不按 5 分钟步进**（21 §9-19）
 *  - 数字选择（间隔 / 每月第几日 / 每年几月 / 每年几日）与八档提醒列表
 */
@Composable
internal fun PickerSheet(
    picker: PlanPicker,
    time: PlanTimeState,
    repeat: PlanRepeatState,
    remind: PlanRemindState,
    onDismiss: () -> Unit,
    onDate: (PlanPicker, LocalDate) -> Unit,
    onTime: (PlanPicker, Int) -> Unit,
    onInterval: (Int) -> Unit,
    onMonthDay: (Int) -> Unit,
    onYearMonth: (Int) -> Unit,
    onYearDay: (Int) -> Unit,
    onAhead: (Int) -> Unit,
) {
    when (picker) {
        PlanPicker.START_DATE, PlanPicker.END_DATE -> {
            val initial = when (picker) {
                PlanPicker.START_DATE -> PlanFmt.parseDate(time.startDate)
                else -> PlanFmt.parseDate(time.endDate)
            } ?: LocalDate.now()
            PlanDatePickerDialog(
                title = "选择日期",
                initial = initial,
                onDismiss = onDismiss,
                onPick = { date -> onDate(picker, date) },
            )
        }
        PlanPicker.START_TIME, PlanPicker.END_TIME -> {
            val initial = when (picker) {
                PlanPicker.START_TIME -> PlanFmt.parseHhmm(time.startTime)
                else -> PlanFmt.parseHhmm(time.endTime)
            } ?: (9 * 60)
            PlanNumberPickerDialog(
                title = "选择时间",
                values = (0..1439).toList(),
                initial = initial,
                suffix = null,
                labelOf = { PlanFmt.hhmm(it) },
                onDismiss = onDismiss,
                onPick = { onTime(picker, it) },
            )
        }
        PlanPicker.INTERVAL -> {
            val isDaily = repeat.freq == PlanFmt.FREQ_DAILY
            PlanNumberPickerDialog(
                title = "间隔",
                values = (1..30).toList(),
                initial = if (isDaily) repeat.dayInterval else repeat.monthInterval,
                suffix = if (isDaily) "天" else "月",
                labelOf = { "$it${if (isDaily) " 天" else " 月"}" },
                onDismiss = onDismiss,
                onPick = onInterval,
            )
        }
        PlanPicker.MONTH_DAY -> PlanNumberPickerDialog(
            title = "每月第几日",
            values = (1..31).toList(),
            initial = repeat.monthDay,
            suffix = "日",
            labelOf = { "$it 日" },
            onDismiss = onDismiss,
            onPick = onMonthDay,
        )
        PlanPicker.YEAR_MONTH -> PlanNumberPickerDialog(
            title = "每年几月",
            values = (1..12).toList(),
            initial = repeat.yearMonth,
            suffix = "月",
            labelOf = { "$it 月" },
            onDismiss = onDismiss,
            onPick = onYearMonth,
        )
        PlanPicker.YEAR_DAY -> PlanNumberPickerDialog(
            title = "每年几日",
            values = (1..31).toList(),
            initial = repeat.yearDay,
            suffix = "日",
            labelOf = { "$it 日" },
            onDismiss = onDismiss,
            onPick = onYearDay,
        )
        PlanPicker.AHEAD -> {
            // 八档竖排列表，当前项主色加粗并带勾（21 §3.8 控件 49）
            PlanListPickerDialog(
                title = "提前多久提醒",
                labels = PlanRemindState.AHEAD_LABELS,
                selectedIndex = PlanRemindState.AHEAD_VALUES.indexOf(remind.aheadMin),
                onDismiss = onDismiss,
                onPick = { index ->
                    PlanRemindState.AHEAD_VALUES.getOrNull(index)?.let(onAhead)
                },
            )
        }
    }
}

/**
 * 日历月视图（21 §3.8 控件 43）。
 *
 * 三条硬约束：
 *  1. 月份标题**只由日历组件画**，调用方不得再画一份（21 §9-18）
 *  2. 翻月与跳年必须真正改变显示的月份与年份并触发重组（21 §9-22）
 *  3. 点日期格即选中并关闭
 */
@Composable
internal fun PlanDatePickerDialog(
    title: String,
    initial: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
    // 年月托管成 remember 状态：托成普通局部变量会让翻月不重画（21 §9-22）
    val monthState: androidx.compose.runtime.MutableState<YearMonth> = remember {
        mutableStateOf(YearMonth.from(initial))
    }
    val month: YearMonth = monthState.value
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space5),
            verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
        ) {
            Text(text = title, style = Tokens.Type.dialogTitle, color = Tokens.Color.textPrimary)
            // 月份标题 + 翻月（日历组件自带的标题，调用方不再画第二份）
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlanRoundIcon(glyph = Glyph.Back, contentDescription = "上一个月", onClick = { monthState.value = month.minusMonths(1) })
                Text(
                    text = "${month.year}年${month.monthValue}月",
                    style = Tokens.Type.title,
                    color = Tokens.Color.textPrimary,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                PlanRoundIcon(glyph = Glyph.ChevronRight, contentDescription = "下一个月", onClick = { monthState.value = month.plusMonths(1) })
            }
            // 星期表头
            Row(Modifier.fillMaxWidth()) {
                PlanFmt.WEEKDAY_CHARS.forEach { ch ->
                    Text(
                        text = ch,
                        style = Tokens.Type.caption,
                        color = Tokens.Color.textTertiary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            // 日期格：从当月 1 号所在周起排，7 列
            val first: LocalDate = month.atDay(1)
            val leading: Int = first.dayOfWeek.value - 1
            val days: Int = month.lengthOfMonth()
            val cells: Int = leading + days
            val rows: Int = (cells + 6) / 7
            Column {
                for (r in 0 until rows) {
                    Row(Modifier.fillMaxWidth()) {
                        for (c in 0 until 7) {
                            val index: Int = r * 7 + c
                            val dayNumber: Int = index - leading + 1
                            if (dayNumber in 1..days) {
                                val date: LocalDate = month.atDay(dayNumber)
                                val isSelected = date == initial
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(Tokens.Dim.calendarCell)
                                        .clickable { onPick(date) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier
                                            .heightIn(min = Tokens.Dim.calendarCell)
                                            .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                                            .background(
                                                if (isSelected) {
                                                    Tokens.Color.primarySoft
                                                } else {
                                                    Tokens.Color.bgSurface
                                                },
                                            )
                                            .padding(horizontal = Tokens.Dim.space2),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = dayNumber.toString(),
                                            style = Tokens.Type.body,
                                            color = if (isSelected) {
                                                Tokens.Color.primary
                                            } else {
                                                Tokens.Color.textPrimary
                                            },
                                        )
                                    }
                                }
                            } else {
                                Box(Modifier.weight(1f).height(Tokens.Dim.calendarCell))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 数字滚轮替代实现（21 §3.8 控件 45–48）。
 *
 * 真正的滚轮组件属 `ui/common` 缺口（见回报）；这里用**可滚列表**实现同一语义：
 * 选中即写入并关闭，取值域与后缀逐条对齐文档。
 */
@Composable
internal fun PlanNumberPickerDialog(
    title: String,
    values: List<Int>,
    initial: Int,
    suffix: String?,
    labelOf: (Int) -> String,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space5),
            verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space2),
        ) {
            Text(text = title, style = Tokens.Type.dialogTitle, color = Tokens.Color.textPrimary)
            Column(
                Modifier
                    .heightIn(max = Tokens.Dim.menuMaxHeight)
                    .verticalScroll(rememberScrollState()),
            ) {
                values.forEach { value ->
                    val selected = value == initial
                    PlanSheetRow(
                        text = labelOf(value),
                        enabled = true,
                        selected = selected,
                        onClick = { onPick(value) },
                    )
                }
            }
        }
    }
}

/** 竖排列表选择（21 §3.8 控件 49 提前八档）。 */
@Composable
internal fun PlanListPickerDialog(
    title: String,
    labels: List<String>,
    selectedIndex: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space5),
            verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space2),
        ) {
            Text(text = title, style = Tokens.Type.dialogTitle, color = Tokens.Color.textPrimary)
            labels.forEachIndexed { index, label ->
                PlanSheetRow(
                    text = label,
                    enabled = true,
                    selected = index == selectedIndex,
                    onClick = { onPick(index) },
                )
            }
        }
    }
}

/**
 * 交付物添加对话框（21 §3.5 控件 30–33）。
 *
 * 类型用**两段分段控件**而不是两枚胶囊：分段在 44dp 内表达「二选一且互斥」（21 §3.5）。
 */
@Composable
internal fun AddDeliverableDialog(
    dialogType: String,
    title: String,
    onTitle: (String) -> Unit,
    onType: (String) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(onDismissRequest = onCancel) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space6),
            verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4),
        ) {
            PlanTextField(
                value = title,
                placeholder = "交付物名称",
                onValueChange = onTitle,
                maxLength = 40,
            )
            PlanSegmented(
                labels = listOf("开始交付物", "结束交付物"),
                selectedIndex = if (dialogType == PlanFmt.DELIVERABLE_START) 0 else 1,
                enabled = true,
                onSelect = { index ->
                    onType(
                        if (index == 0) PlanFmt.DELIVERABLE_START else PlanFmt.DELIVERABLE_END,
                    )
                },
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2, Alignment.End),
            ) {
                Box(
                    Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .clickable(onClick = onCancel)
                        .padding(horizontal = Tokens.Dim.space4),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "取消", style = Tokens.Type.bodyMedium, color = Tokens.Color.textSecondary)
                }
                Box(
                    Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .clickable(enabled = title.isNotBlank(), onClick = onConfirm)
                        .padding(horizontal = Tokens.Dim.space4),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "添加",
                        style = Tokens.Type.bodyMedium,
                        color = if (title.isNotBlank()) {
                            Tokens.Color.primary
                        } else {
                            Tokens.Color.textDisabled
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
