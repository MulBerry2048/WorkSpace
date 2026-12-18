package com.workspace.timetable.ui.screens.course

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.HolidayText
import com.workspace.timetable.ui.screens.course.state.HolidayListState
import com.workspace.timetable.ui.screens.course.state.HolidayRowUi
import com.workspace.timetable.ui.screens.course.uikit.SecCard
import com.workspace.timetable.ui.screens.course.uikit.SecDialog
import com.workspace.timetable.ui.screens.course.uikit.SecDivider
import com.workspace.timetable.ui.screens.course.uikit.SecEmptyState
import com.workspace.timetable.ui.screens.course.uikit.SecSkeleton
import com.workspace.timetable.ui.screens.course.uikit.SecToast
import com.workspace.timetable.ui.screens.course.uikit.SecTopBar
import com.workspace.timetable.ui.screens.course.uikit.SecScaffold
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * 16 第二部分：节假日列表页（HolidayListRoute）。
 *
 * 登记**某张时间表**下的不上课日期：按年份分组列出、新建一条（先选日期再填名称）、删除一条。
 * 整页没有保存按钮，每次增删直接落库并立即生效。
 *
 * 参数 `year` **声明保留但不消费**：日历初始年月恒为「今天所在的年月」（16 §1.1）。
 *
 * 上限 30 天；名称上限 20 字（达 20 时出「20/20」计数）；删除无撤销；
 * 同一时间表同一日期只允许一条。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HolidayListScreen(
    year: Int = 0,
    onNavigate: (Any) -> Unit = {},
    onClose: () -> Unit = {},
    data: HolidayListData = rememberHolidayListData(),
) {
    // year 参数**不读取**（00 §8：声明保留但不消费，不得自造带年份进入的行为）。
    @Suppress("UNUSED_VARIABLE")
    val unusedYear = year

    var state by remember { mutableStateOf(HolidayListState(loading = true)) }
    val scope = rememberCoroutineScope()
    // 日历初始年月恒为今天（year 不消费）
    val today = remember { Calendar.getInstance() }
    var calYear by remember { mutableStateOf(today.get(Calendar.YEAR)) }
    var calMonth by remember { mutableStateOf(today.get(Calendar.MONTH) + 1) }

    LaunchedEffect(Unit) {
        state = data.load()
    }

    SecScaffold {
        SecTopBar(
            title = "节假日",
            onBack = onClose,
            actionText = "新建",
            // 读取失败时按钮不可点；达上限时仍可点（点了只出提示）
            actionEnabled = state.createClickable,
            onAction = {
                if (state.atLimit) {
                    // 达上限只出提示，不打开日历（16 §5）
                    state = state.copy(toast = "最多登记 30 天节假日")
                } else {
                    state = state.copy(datePickerOpen = true, pickedDate = null, nameDraft = "")
                }
            },
        )

        when {
            state.loading -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(Tokens.Dim.pagePadding),
                    verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4),
                ) {
                    repeat(3) { SecSkeleton(HOLIDAY_ROW_HEIGHT) }
                }
            }

            state.loadFailed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                SecEmptyState(
                    title = "节假日读取失败",
            glyph = Glyph.Info,
                    desc = "请重试，若持续失败可重启应用",
                    actionText = "重试",
                    onAction = { scope.launch { state = data.load() } },
                )
            }

            state.isAllEmpty -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                SecEmptyState(
                    title = "还没有设置节假日",
            glyph = Glyph.Calendar,
                    desc = "设置后，课表里这些日子的格子会置灰",
                    actionText = "新建节假日",
                    onAction = {
                        state = state.copy(datePickerOpen = true, pickedDate = null, nameDraft = "")
                    },
                )
            }

            else -> {
                // ── 列表：年份标题用列表自身的 stickyHeader 吸顶 ─────────────────
                //
                // `05 §1.6` 硬规则：**吸顶必须用列表自身的吸顶表头能力，不得自己算偏移**。
                // 原来这里是 `Column + verticalScroll` + 手写的年份 `Text`，
                // 效果是「滚两屏就再也看不到这是哪一年」（`16 §2.2` / L350 第 11 条）。
                // `verticalScroll` 里做不出吸顶，所以整体换成 `LazyColumn`。
                //
                // 底部内边距 20dp（`16 §2.2` 容器）。
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = Tokens.Dim.space6),
                ) {
                    state.groups.forEach { group ->
                        stickyHeader(key = "y-${group.year}") {
                            HolidayYearHeader(title = group.title)
                        }
                        item(key = "c-${group.year}") {
                            // 年份标题到卡片 4dp（`16 §2.2`）
                            Spacer(Modifier.height(Tokens.Dim.space1))
                            Column(Modifier.padding(horizontal = Tokens.Dim.pagePadding)) {
                                SecCard(padding = Tokens.Dim.space0) {
                                    group.rows.forEachIndexed { index, row ->
                                        if (index > 0) SecDivider()
                                        HolidayRowView(
                                            row = row,
                                            isToday = isToday(row.date),
                                            onDelete = {
                                                state = state.copy(deleteTargetId = row.id)
                                            },
                                        )
                                    }
                                }
                            }
                            // 组间间距 16dp（`16 §2.2`）
                            Spacer(Modifier.height(Tokens.Dim.space4))
                        }
                    }

                    // 页尾说明行（`16 §2.2`：高 44dp、浅底、圆角 6dp、12sp 三级色居中）
                    item(key = "footer") {
                        Box(
                            modifier = Modifier
                                .padding(horizontal = Tokens.Dim.pagePadding)
                                .fillMaxWidth()
                                .heightIn(min = FOOTER_NOTE_HEIGHT)
                                .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                                .background(Tokens.Color.bgSubtle)
                                .padding(horizontal = Tokens.Dim.space5),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = state.footerText,
                                style = Tokens.Type.caption,
                                color = Tokens.Color.textTertiary,
                            )
                        }
                    }

                    // 达上限警示行
                    if (state.atLimit) {
                        item(key = "limit") {
                            Text(
                                text = HolidayText.LIMIT_HINT,
                                style = Tokens.Type.caption,
                                color = Tokens.Color.warning,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = Tokens.Dim.pagePadding,
                                        vertical = Tokens.Dim.space3,
                                    ),
                            )
                        }
                    }
                }
            }
        }

        SecToast(
            text = state.toast,
            durationMs = 2500L,
            onDismiss = { state = state.copy(toast = null) },
        )
    }

    // ── 第一级：选日期（只有一枚「取消」，语义为两级全关）─────────────────
    if (state.datePickerOpen) {
        MonthCalendarDialog(
            year = calYear,
            month = calMonth,
            existingDates = state.rows.map { it.date }.toSet(),
            pickedDate = state.pickedDate,
            onPrevMonth = {
                if (calMonth == 1) { calMonth = 12; calYear -= 1 } else calMonth -= 1
            },
            onNextMonth = {
                if (calMonth == 12) { calMonth = 1; calYear += 1 } else calMonth += 1
            },
            onPickDay = { day ->
                val date = formatDate(calYear, calMonth, day)
                state = state.copy(pickedDate = date, nameDraft = "")
            },
            onCancelAll = {
                state = state.copy(datePickerOpen = false, pickedDate = null, nameDraft = "")
            },
        )
    }

    // ── 第二级：填名称（「取消」只关本层，所选日期保持选中）───────────────
    state.pickedDate?.let { date ->
        NameDialog(
            title = HolidayText.nameTitle(date),
            draft = state.nameDraft,
            showCount = state.showNameCount,
            confirmEnabled = state.confirmEnabled,
            onDraftChange = {
                state = state.copy(nameDraft = it.take(CourseSecDefaults.HOLIDAY_NAME_MAX))
            },
            onCancel = { state = state.copy(pickedDate = null, nameDraft = "") },
            onConfirm = {
                scope.launch {
                    val error = data.add(date, state.nameDraft)
                    state = if (error == null) {
                        data.load().copy(toast = "已添加")
                    } else {
                        // 重复、达上限、写库失败分别给不同文案（16 §9 第 6 条要求分开）
                        data.load().copy(
                            datePickerOpen = false,
                            pickedDate = null,
                            nameDraft = "",
                            toast = error,
                        )
                    }
                }
            },
        )
    }

    // ── 删除确认（危险样式，无撤销）───────────────────────────────────────
    state.deleteTargetId?.let { id ->
        SecDialog(
            title = "删除「${state.deleteTargetName}」？",
            body = "该日期在课表中将恢复正常显示",
            leftText = "取消",
            onLeft = { state = state.copy(deleteTargetId = null) },
            rightText = "删除",
            onRight = {
                scope.launch {
                    val ok = data.delete(id)
                    state = data.load().copy(
                        deleteTargetId = null,
                        toast = if (ok) "已删除" else "删除失败，请重试",
                    )
                }
            },
            onDismiss = { state = state.copy(deleteTargetId = null) },
            danger = true,
            dismissOnOutside = false,
        )
    }
}

@Composable
private fun HolidayRowView(row: HolidayRowUi, isToday: Boolean, onDelete: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = HOLIDAY_ROW_HEIGHT)
            .padding(horizontal = Tokens.Dim.space5),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 日期段：固定宽 96，月份 + 日 + 「日」
        Row(
            modifier = Modifier.width(DATE_SEG_WIDTH),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(text = row.monthText, style = Tokens.Type.captionXs, color = Tokens.Color.textTertiary)
            Spacer(Modifier.width(Tokens.Dim.space1))
            Text(
                text = row.dayText,
                style = Tokens.Type.title.copy(fontWeight = FontWeight.SemiBold),
                color = Tokens.Color.textPrimary,
            )
            Spacer(Modifier.width(Tokens.Dim.space1))
            Text(text = "日", style = Tokens.Type.captionXs, color = Tokens.Color.textTertiary)
        }
        Spacer(Modifier.width(Tokens.Dim.space5))

        // 「今天」小标
        if (isToday) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                    .background(Tokens.Color.primarySoft)
                    .padding(horizontal = Tokens.Dim.space2, vertical = Tokens.Dim.space1),
            ) {
                Text(text = "今天", style = Tokens.Type.captionXs, color = Tokens.Color.primary)
            }
            Spacer(Modifier.width(Tokens.Dim.space2))
        }

        Text(
            text = row.nameText,
            style = Tokens.Type.body,
            color = if (row.nameMissing) Tokens.Color.textTertiary else Tokens.Color.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        // 行尾删除：48 见方热区、危险色
        Box(
            modifier = Modifier
                .heightIn(min = Tokens.Dim.touchMin)
                .clickable(onClick = onDelete)
                .padding(horizontal = Tokens.Dim.space3),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "删除",
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.danger,
            )
        }
    }
}

/** 单月日历对话框：7 列 × 6 行、格高 40、已登记日期置灰并带主色圆点。 */
@Composable
private fun MonthCalendarDialog(
    year: Int,
    month: Int,
    existingDates: Set<String>,
    pickedDate: String?,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onPickDay: (Int) -> Unit,
    onCancelAll: () -> Unit,
) {
    Dialog(onDismissRequest = onCancelAll) {
        Column(
            modifier = Modifier
                .width(Tokens.Dim.dialogWidth)
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space6),
        ) {
            Text(text = "选择日期", style = Tokens.Type.dialogTitle, color = Tokens.Color.textPrimary)
            Spacer(Modifier.height(Tokens.Dim.space4))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        // 热区 44dp（`--calendar-arrow-hit`，04 §六 L185），**圆形**。
                        // 原来写 `.widthIn(44.dp).heightIn(min = touchMin=48dp)`：
                        // 宽度被 44 卡住、高度被 48 撑开，实测 132×132px ÷ 2.75 = 48dp 见方，
                        // 不是正方形也不是圆形。原项目 `PickerComponents.kt:974` 是 `.size(44.dp)`
                        // 配 `.clip(CircleShape)`，照抄即可。
                        .size(CAL_ARROW_HIT)
                        .clip(CircleShape)
                        .clickable(onClick = onPrevMonth),
                    // 图标 24dp 居中（`Glyph.Back` 的枚举默认是 28dp，必须显式传）。
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(
                        size = Tokens.Dim.iconMd,
                        glyph = Glyph.Back,
                        tint = Tokens.Color.icon,
                        contentDescription = "上一月",
                    )
                }
                Text(
                    text = "${year}年${month}月",
                    style = Tokens.Type.title,
                    color = Tokens.Color.textPrimary,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Box(
                    modifier = Modifier
                        .size(CAL_ARROW_HIT)
                        .clip(CircleShape)
                        .clickable(onClick = onNextMonth),
                    contentAlignment = Alignment.Center,
                ) {
                    // 与左侧箭头同尺寸，理由见上（04 L185 / 原项目 :1004）。
                    // 原来这里写死 16.dp，与左侧的 28dp 摆在一起，一眼可见左右不对称。
                    GlyphIcon(glyph = Glyph.ChevronRight, size = Tokens.Dim.iconMd, tint = Tokens.Color.icon, contentDescription = null)

                }
            }
            // 星期表头
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("一", "二", "三", "四", "五", "六", "日").forEach { label ->
                    Text(
                        text = label,
                        style = Tokens.Type.caption,
                        color = Tokens.Color.textTertiary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(Tokens.Dim.space1))

            // 6 行 × 7 列
            val firstOffset = firstDayOffset(year, month)
            val daysInMonth = daysInMonth(year, month)
            var day = 1
            repeat(6) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    repeat(7) { cell ->
                        val index = it * 7 + cell
                        if (index < firstOffset || day > daysInMonth) {
                            Box(modifier = Modifier.weight(1f).height(CAL_CELL_HEIGHT))
                        } else {
                            val currentDay = day
                            day += 1
                            val date = formatDate(year, month, currentDay)
                            val registered = date in existingDates
                            val selected = date == pickedDate
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(CAL_CELL_HEIGHT)
                                    .clickable { onPickDay(currentDay) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(CAL_DAY_SIZE)
                                        .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                                        .background(
                                            if (selected) Tokens.Color.primary else androidx.compose.ui.graphics.Color.Transparent,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = currentDay.toString(),
                                        style = Tokens.Type.caption,
                                        color = when {
                                            selected -> Tokens.Color.onAccent
                                            registered -> Tokens.Color.textDisabled
                                            else -> Tokens.Color.textPrimary
                                        },
                                    )
                                    // 已登记：置灰 + 3dp 主色圆点并存，不得互相覆盖
                                    if (registered) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .size(3.dp)
                                                .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                                                .background(Tokens.Color.primary),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(Tokens.Dim.space4))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    modifier = Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clickable(onClick = onCancelAll)
                        .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space2),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "取消", style = Tokens.Type.bodyMedium, color = Tokens.Color.textSecondary)
                }
            }
        }
    }
}

/** 填名称对话框。 */
@Composable
private fun NameDialog(
    title: String,
    draft: String,
    showCount: Boolean,
    confirmEnabled: Boolean,
    onDraftChange: (String) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(onDismissRequest = onCancel) {
        Column(
            modifier = Modifier
                .width(Tokens.Dim.dialogWidth)
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space6),
        ) {
            Text(text = title, style = Tokens.Type.dialogTitle, color = Tokens.Color.textPrimary)
            Spacer(Modifier.height(Tokens.Dim.space4))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.fieldHeight)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                    .background(Tokens.Color.bgSubtle)
                    .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space3),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    singleLine = true,
                    textStyle = Tokens.Type.input.copy(color = Tokens.Color.textPrimary),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        if (draft.isEmpty()) {
                            Text(
                                text = "如「国庆节」",
                                style = Tokens.Type.input,
                                color = Tokens.Color.textTertiary,
                            )
                        }
                        inner()
                    },
                )
            }
            if (showCount) {
                Text(
                    text = "${CourseSecDefaults.HOLIDAY_NAME_MAX}/${CourseSecDefaults.HOLIDAY_NAME_MAX}",
                    style = Tokens.Type.caption,
                    color = Tokens.Color.danger,
                    modifier = Modifier.padding(top = Tokens.Dim.space1),
                )
            }

            Spacer(Modifier.height(Tokens.Dim.space4))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    modifier = Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clickable(onClick = onCancel)
                        .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space2),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "取消", style = Tokens.Type.bodyMedium, color = Tokens.Color.textSecondary)
                }
                Spacer(Modifier.width(Tokens.Dim.space2))
                Box(
                    modifier = Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clickable(enabled = confirmEnabled, onClick = onConfirm)
                        .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space2),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "确定",
                        style = Tokens.Type.bodyMedium,
                        color = if (confirmEnabled) Tokens.Color.primary else Tokens.Color.textDisabled,
                    )
                }
            }
        }
    }
}

// ── 年份标题（吸顶）────────────────────────────────────────────────────────

/**
 * 年份分组头，`stickyHeader` 的载体。
 *
 * ## 三件事都必须做对（`16 §2.2` / `L664` 易错第 14 条）
 *
 * 1. **不透明底**：吸顶时下面还有行在滚动，半透明会让文字透上来叠成两层。
 *    所以底色用 `colorBgPage`（页面底色），不用任何带 alpha 的颜色。
 * 2. **下沿 1dp 线常驻**：用 `drawBehind` 画，不用 `Divider` 组件 ——
 *    后者会参与布局高度，把 40dp 顶成 41dp；而线要在吸顶与不吸顶时都在。
 * 3. **固定 40dp**：不是 `heightIn(min=)`。用最小高会让「计数变成两位数」时
 *    高度跳动，吸顶过程中会看到标题上下抖。
 *
 * 右侧**无箭头**：年份组不可折叠（与课程清单的星期组头不同，那个有 `▾`）。
 *
 * ## 为什么高度要 padding 在内部
 *
 * 外层锁 `height(40.dp)`，左右 `padding(horizontal = pagePadding)` 加在内部 Box 上。
 * 若把 padding 加在外层 modifier 链的 `height` 之前，可用高度会变成 40dp 减去内边距，
 * 文字垂直居中就会偏上。
 */
@Composable
private fun HolidayYearHeader(title: String) {
    // `drawBehind` 的 lambda 是 `DrawScope`，不是 Composable 上下文 ——
    // 其中任何 `Tokens.*` 读取都会编译失败（它们全是 @Composable getter）。
    // 所以颜色与线宽必须在进入 drawBehind 之前取好。
    val dividerColor = Tokens.Color.divider
    val borderWidth = Tokens.Dim.borderWidth
    Box(
        modifier = Modifier
            .fillMaxWidth()
            // 不透明底：吸顶时必须挡住下面滚过的行
            .background(Tokens.Color.bgPage)
            .drawBehind {
                drawLine(
                    color = dividerColor,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    // DrawScope 本身是 Density，可以直接 toPx()
                    strokeWidth = borderWidth.toPx(),
                )
            }
            .height(YEAR_HEADER_HEIGHT)
            .padding(horizontal = Tokens.Dim.pagePadding),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = title,
            style = Tokens.Type.title,
            color = Tokens.Color.textPrimary,
        )
    }
}


// ── 日期工具 ────────────────────────────────────────────────────────────────

/** 某月 1 号前面要空几格（周一为第 0 格）。 */
private fun firstDayOffset(year: Int, month: Int): Int {
    val cal = Calendar.getInstance()
    cal.set(year, month - 1, 1)
    // Calendar: SUNDAY=1 … SATURDAY=7；周一为 0
    val dow = cal.get(Calendar.DAY_OF_WEEK)
    return if (dow == Calendar.SUNDAY) 6 else dow - 2
}

private fun daysInMonth(year: Int, month: Int): Int {
    val cal = Calendar.getInstance()
    cal.set(year, month - 1, 1)
    return cal.getActualMaximum(Calendar.DAY_OF_MONTH)
}

private val HOLIDAY_ROW_HEIGHT = 64.dp
private val YEAR_HEADER_HEIGHT = 40.dp
private val FOOTER_NOTE_HEIGHT = 44.dp
private val DATE_SEG_WIDTH = 96.dp
private val CAL_ARROW_HIT = 44.dp
private val CAL_CELL_HEIGHT = 40.dp
private val CAL_DAY_SIZE = 34.dp
