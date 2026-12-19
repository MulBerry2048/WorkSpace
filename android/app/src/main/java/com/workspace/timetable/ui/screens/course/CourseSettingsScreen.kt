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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.SettingsBounds
import com.workspace.timetable.ui.screens.course.model.BG_COLORS
import com.workspace.timetable.ui.screens.course.state.BG_COLOR_LABELS
import com.workspace.timetable.ui.screens.course.state.CourseSettingsState
import com.workspace.timetable.ui.screens.course.state.PERIOD_COUNT_OPTIONS
import com.workspace.timetable.ui.screens.course.state.PendingStartDateUi
import com.workspace.timetable.ui.screens.course.state.ReducePeriodsImpactUi
import com.workspace.timetable.ui.screens.course.state.SEMESTER_WEEK_OPTIONS
import com.workspace.timetable.ui.screens.course.state.SettingsAppearanceGroup
import com.workspace.timetable.ui.screens.course.state.SettingsDataGroup
import com.workspace.timetable.ui.screens.course.state.SettingsDisplayGroup
import com.workspace.timetable.ui.screens.course.state.SettingsSliderGroup
import com.workspace.timetable.ui.screens.course.state.TEXT_COLOR_LABELS
import com.workspace.timetable.ui.screens.course.state.confirmText
import com.workspace.timetable.ui.screens.course.uikit.SecCard
import com.workspace.timetable.ui.screens.course.uikit.SecDialog
import com.workspace.timetable.ui.screens.course.uikit.SecDivider
import com.workspace.timetable.ui.screens.course.uikit.SecGroupLabel
import com.workspace.timetable.ui.screens.course.uikit.SecScaffold
import com.workspace.timetable.ui.screens.course.uikit.SecSettingRow
import com.workspace.timetable.ui.screens.course.uikit.SecSwitchRow
import com.workspace.timetable.ui.screens.course.uikit.SecTextField
import com.workspace.timetable.ui.screens.course.uikit.SecToast
import com.workspace.timetable.ui.screens.course.uikit.SecTopBar
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 14 课表设置页（CourseSettingsRoute）。
 *
 * 15 项设置逐项落地，每项写哪个键与 14 §6.2 完全一致：
 *  - `setting` 表：`timetable.<timetableId>.startDate / weekStartDay / showSaturday / showSunday /
 *    showNonCurrentWeek / gridLine / weekSwitchMode / gestureAxes / gridHeight / gridRadius /
 *    showPeriodTime / moreOpen / bgColorKey / textColorOption / gridTextSize / gridOpacity`
 *  - `timetable` 表列：`name` / `periodCount`
 *  - `schedule` 表列：`name` / `semesterWeeks`
 *  - `ui.currentWeek.<scheduleId>`：当前周
 *
 * **减节数保护**：改小且存在结束节超出的课程时，先弹确认（带门数与起止节区间），
 * 取消则节数不变；确认后课程**不可见但数据保留**，绝不删数据（14 §9 第 10/23 条）。
 *
 * 参数：`scheduleId`（0 = 当前课表）、`anchor`（`appearance` = 滚到课程表外观那一组）。
 *
 * 本页**没有保存按钮**（14 §9 第 14 条），除滑块外所有项点一下即落库。
 */
@Composable
fun CourseSettingsScreen(
    scheduleId: Long = 0L,
    anchor: String = "",
    onNavigate: (Any) -> Unit = {},
    onClose: () -> Unit = {},
    data: CourseSettingsData = rememberCourseSettingsData(),
) {
    // anchor 是少数**有真实消费点**的参数：`appearance` 时滚到「课表外观」卡（14 §9 第 26 条）。
    val anchorNormalized = CourseSettingsAnchor.normalize(anchor)

    var state by remember { mutableStateOf(CourseSettingsState(loading = true)) }
    val scrollState = rememberScrollState()
    var appearanceOffset by remember { mutableStateOf(0) }
    // 所有写库方法都是 suspend（写后读回核对需要挂起），UI 回调必须走协程作用域。
    val scope = rememberCoroutineScope()

    LaunchedEffect(scheduleId) {
        state = data.load(scheduleId)
    }

    // 加载完成后才滚，且按滚动范围的 30% 估算落点（14 §5.1 末行「按滚动范围的 30% 估算」）。
    LaunchedEffect(state.loading, anchorNormalized, appearanceOffset) {
        if (!state.loading && anchorNormalized == CourseSettingsAnchor.APPEARANCE && appearanceOffset > 0) {
            scrollState.animateScrollTo(appearanceOffset)
        }
    }

    SecScaffold {
        SecTopBar(
            title = "课表设置",
            onBack = onClose,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space3),
            verticalArrangement = Arrangement.spacedBy(Tokens.Dim.gapCard),
        ) {
            // 读取失败黄条（14 §4.2）：页面不阻断，其余各行按默认值展示
            if (state.loadError) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Tokens.Dim.space2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(Tokens.Dim.space5)
                            .height(Tokens.Dim.borderWidth)
                            .background(Tokens.Color.warning),
                    )
                    Spacer(Modifier.width(Tokens.Dim.space3))
                    Text(
                        text = "部分设置已重置为默认",
                        style = Tokens.Type.caption,
                        color = Tokens.Color.warning,
                    )
                }
            }

            SecGroupLabel("课表数据")

            // ── 第 1~9 项：课表数据组 ─────────────────────────────────────
            SecCard(padding = Tokens.Dim.space2) {
                Column(modifier = Modifier.padding(horizontal = Tokens.Dim.space4)) {
                    // 1 课表名称 → 改名对话框
                    SecSettingRow(
                        title = "课表名称",
                        value = state.data.scheduleName,
                        onClick = { state = state.copy(renameDraft = state.data.scheduleName, renameError = null) },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 2 上课时间 → 跳时间表列表页（本行不写库）
                    SecSettingRow(
                        title = "上课时间",
                        value = state.data.periodSummary,
                        onClick = { onNavigate(CourseSecRoutes.timetableList()) },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 3 开学时间 → 月历对话框（这里以草稿输入的方式提供日期选择入口）
                    SecSettingRow(
                        title = "开学时间",
                        value = state.data.startDateValue,
                        showDot = state.data.startDateUnset,
                        onClick = { state = state.copy(startDateDraft = state.data.startDate.ifBlank { "" }) },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 4 每周起始日 → 二选分段
                    WeekStartRow(
                        isMonday = state.data.weekStartIsMonday,
                        enabled = state.canWrite,
                        onPick = { monday ->
                            val v = if (monday) 1 else 7
                            state = state.copy(data = state.data.copy(weekStartDay = v))
                            scope.launch { data.writeWeekStartDay(v) }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 5 当前周 → 就地展开列表（D65）
                    //
                    // 修复前是 `nextInCycle`：点一次跳一格。学期 19 周时，
                    // 想从第 1 周调到第 19 周需要点 18 次，且没有预览。
                    // 原工程（`CourseSettingsScreen.kt:849`）用的是 `DropdownSettingRow`：
                    // 点开列全部选项、当前项高亮、选完收起。
                    SecDropdownSettingRow(
                        title = "当前周",
                        value = state.data.currentWeekValue,
                        expanded = state.openDropdown == DROPDOWN_WEEK,
                        options = (1..state.data.semesterWeeks).map { "第 $it 周" },
                        selectedIndex = (state.data.currentWeek - 1).coerceIn(0, state.data.semesterWeeks - 1),
                        onToggle = {
                            state = state.copy(
                                openDropdown = if (state.openDropdown == DROPDOWN_WEEK) null else DROPDOWN_WEEK,
                            )
                        },
                        onPick = { index ->
                            val next = index + 1
                            state = state.copy(
                                data = state.data.copy(currentWeek = next),
                                openDropdown = null,
                            )
                            scope.launch { data.writeCurrentWeek(next) }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 6 一天课程节数 → 就地展开列表（D65）；**改小时走减节数保护**
                    SecDropdownSettingRow(
                        title = "一天课程节数",
                        value = state.data.periodCountValue,
                        expanded = state.openDropdown == DROPDOWN_PERIOD,
                        options = PERIOD_COUNT_OPTIONS.map { "$it 节" },
                        selectedIndex = PERIOD_COUNT_OPTIONS.indexOf(state.data.periodCount)
                            .coerceIn(0, PERIOD_COUNT_OPTIONS.lastIndex),
                        onToggle = {
                            state = state.copy(
                                openDropdown = if (state.openDropdown == DROPDOWN_PERIOD) null else DROPDOWN_PERIOD,
                            )
                        },
                        onPick = { index ->
                            val next = PERIOD_COUNT_OPTIONS[index]
                            state = state.copy(openDropdown = null)
                            // 改大直接落库；改小先查是否有课程结束节超出，有则弹确认（14 §5.1）
                            if (next > state.data.periodCount) {
                                state = state.copy(data = state.data.copy(periodCount = next))
                                scope.launch { data.writePeriodCount(next) }
                            } else if (next < state.data.periodCount) {
                                scope.launch {
                                    data.writePeriodCountIfNoImpact(
                                        newCount = next,
                                        onApplied = { appliedState -> state = appliedState },
                                        onNeedConfirm = { impact -> state = state.copy(pendingReduce = impact) },
                                    )
                                }
                            }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 7 学期周数 → 就地展开列表（D65）；改小且当前周超出时钳制并提示
                    SecDropdownSettingRow(
                        title = "学期周数",
                        value = state.data.semesterWeeksValue,
                        expanded = state.openDropdown == DROPDOWN_SEMESTER,
                        options = SEMESTER_WEEK_OPTIONS.map { "$it 周" },
                        selectedIndex = SEMESTER_WEEK_OPTIONS.indexOf(state.data.semesterWeeks)
                            .coerceIn(0, SEMESTER_WEEK_OPTIONS.lastIndex),
                        onToggle = {
                            state = state.copy(
                                openDropdown = if (state.openDropdown == DROPDOWN_SEMESTER) null else DROPDOWN_SEMESTER,
                            )
                        },
                        onPick = { index ->
                            val next = SEMESTER_WEEK_OPTIONS[index]
                            val clampedWeek = SettingsBounds.currentWeek(state.data.currentWeek, next)
                            val clamped = clampedWeek != state.data.currentWeek
                            state = state.copy(
                                data = state.data.copy(semesterWeeks = next, currentWeek = clampedWeek),
                                openDropdown = null,
                                toast = if (clamped) "当前周已调整为第 $clampedWeek 周" else state.toast,
                            )
                            scope.launch { data.writeSemesterWeeks(next, clampedWeek) }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 8 管理已添加课程 → 跳课程清单页
                    SecSettingRow(
                        title = "管理已添加课程",
                        value = state.data.courseCountValue,
                        onClick = { onNavigate(CourseSecRoutes.courseList()) },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 9 节假日 → 跳节假日列表页
                    SecSettingRow(
                        title = "节假日",
                        value = state.data.holidayCountValue,
                        onClick = { onNavigate(CourseSecRoutes.holidayList()) },
                    )
                }
            }

            // ── 第 10~15、18 项：课表外观（anctor=appearance 的落点）──────
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositionedOffset { appearanceOffset = it },
            ) {
                SecGroupLabel("课表外观")
            }

            SecCard(padding = Tokens.Dim.space2) {
                Column(modifier = Modifier.padding(horizontal = Tokens.Dim.space4)) {
                    // 10 显示周六：关闭且该天有课时先确认（有课判据由数据层给的计数承载）
                    SecSwitchRow(
                        title = "显示周六",
                        checked = state.display.showSaturday,
                        onCheckedChange = { on ->
                            if (!on && state.data.saturdayCourseCount > 0) {
                                state = state.copy(pendingHideDay = 6)
                            } else {
                                state = state.copy(display = state.display.copy(showSaturday = on))
                                scope.launch { data.writeShowDay(6, on) }
                            }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 11 显示周日
                    SecSwitchRow(
                        title = "显示周日",
                        checked = state.display.showSunday,
                        onCheckedChange = { on ->
                            if (!on && state.data.sundayCourseCount > 0) {
                                state = state.copy(pendingHideDay = 7)
                            } else {
                                state = state.copy(display = state.display.copy(showSunday = on))
                                scope.launch { data.writeShowDay(7, on) }
                            }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 12 显示非本周课程（带副说明）
                    SecSwitchRow(
                        title = "显示非本周课程",
                        desc = "关闭后在非本周时整片不画课块",
                        checked = state.display.showNonCurrentWeek,
                        onCheckedChange = { on ->
                            state = state.copy(display = state.display.copy(showNonCurrentWeek = on))
                            scope.launch { data.writeShowNonCurrentWeek(on) }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 13 网格线可见（默认开，14 §9 第 18 条）
                    SecSwitchRow(
                        title = "网格线可见",
                        desc = "绘制课表网格的横纵分隔线",
                        checked = state.display.gridLine,
                        onCheckedChange = { on ->
                            state = state.copy(display = state.display.copy(gridLine = on))
                            scope.launch { data.writeGridLine(on) }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 14 切周方式 → 二选分段（不得做成开关或下拉，14 §9 第 7 条）
                    SegmentRow(
                        title = "切周方式",
                        leftLabel = "无缝横滑",
                        rightLabel = "分页吸附",
                        leftSelected = state.display.weekSwitchIsSeamless,
                        onPick = { seamless ->
                            val mode = if (seamless) "seamless" else "paged"
                            state = state.copy(display = state.display.copy(weekSwitchMode = mode))
                            scope.launch { data.writeWeekSwitchMode(mode) }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 15 横竖手势 → 二选分段，紧跟在切周方式正下方（14 §9 第 8 条）
                    SegmentRow(
                        title = "横竖手势",
                        leftLabel = "分开",
                        rightLabel = "允许同时",
                        leftSelected = state.display.gestureIsSeparate,
                        onPick = { separate ->
                            val mode = if (separate) "separate" else "together"
                            state = state.copy(display = state.display.copy(gestureAxes = mode))
                            scope.launch { data.writeGestureAxes(mode) }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 16 课程格子高度 → 滑块 40…80，松手落库
                    SliderRow(
                        title = "课程格子高度",
                        value = state.sliders.gridHeight,
                        min = CourseSecDefaults.GRID_HEIGHT_MIN,
                        max = CourseSecDefaults.GRID_HEIGHT_MAX,
                        suffix = "dp",
                        onValueChange = { v ->
                            state = state.copy(sliders = state.sliders.copy(gridHeight = v))
                        },
                        onCommit = { v ->
                            val clamped = SettingsBounds.gridHeight(v)
                            state = state.copy(sliders = state.sliders.copy(gridHeight = clamped))
                            scope.launch { data.writeGridHeight(clamped) }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 17 格子圆角半径 → 滑块 0…16
                    SliderRow(
                        title = "格子圆角半径",
                        value = state.sliders.gridRadius,
                        min = CourseSecDefaults.GRID_RADIUS_MIN,
                        max = CourseSecDefaults.GRID_RADIUS_MAX,
                        suffix = "dp",
                        onValueChange = { v ->
                            state = state.copy(sliders = state.sliders.copy(gridRadius = v))
                        },
                        onCommit = { v ->
                            val clamped = SettingsBounds.gridRadius(v)
                            state = state.copy(sliders = state.sliders.copy(gridRadius = clamped))
                            scope.launch { data.writeGridRadius(clamped) }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    // 18 行标显示上课时间
                    SecSwitchRow(
                        title = "行标显示上课时间",
                        checked = state.display.showPeriodTime,
                        onCheckedChange = { on ->
                            state = state.copy(display = state.display.copy(showPeriodTime = on))
                            scope.launch { data.writeShowPeriodTime(on) }
                        },
                    )
                }
            }

            // ── 第 19 项：更多外观设置（展开状态落库并记忆）───────────────
            SecCard(padding = Tokens.Dim.space2) {
                Column(modifier = Modifier.padding(horizontal = Tokens.Dim.space4)) {
                    SecSettingRow(
                        title = "更多外观设置",
                        value = if (state.display.moreOpen) "收起" else "展开",
                        onClick = {
                            val open = !state.display.moreOpen
                            state = state.copy(display = state.display.copy(moreOpen = open))
                            scope.launch { data.writeMoreOpen(open) }
                        },
                    )

                    // 展开区 4 行（第 20~23 项）
                    if (state.display.moreOpen) {
                        SecDivider(inset = Tokens.Dim.space0)
                        // 20 背景色：8 色含灰
                        BgColorRow(
                            current = state.appearance.bgColorKey,
                            onPick = { key ->
                                state = state.copy(appearance = state.appearance.copy(bgColorKey = key))
                                scope.launch { data.writeBgColor(key) }
                            },
                        )
                        SecDivider(inset = Tokens.Dim.space0)
                        // 21 文字颜色：4 档，「自定义」禁用不可点、不落库（14 §9 第 29 条）
                        TextColorRow(
                            current = state.appearance.textColorOption,
                            onPick = { option ->
                                state = state.copy(appearance = state.appearance.copy(textColorOption = option))
                                scope.launch { data.writeTextColorOption(option) }
                            },
                        )
                        SecDivider(inset = Tokens.Dim.space0)
                        // 22 文字大小 → 滑块 11…16
                        SliderRow(
                            title = "文字大小",
                            value = state.appearance.gridTextSize,
                            min = CourseSecDefaults.GRID_TEXT_SIZE_MIN,
                            max = CourseSecDefaults.GRID_TEXT_SIZE_MAX,
                            suffix = "sp",
                            onValueChange = { v ->
                                state = state.copy(appearance = state.appearance.copy(gridTextSize = v))
                            },
                            onCommit = { v ->
                                val clamped = SettingsBounds.gridTextSize(v)
                                state = state.copy(appearance = state.appearance.copy(gridTextSize = clamped))
                                scope.launch { data.writeGridTextSize(clamped) }
                            },
                        )
                        SecDivider(inset = Tokens.Dim.space0)
                        // 23 格子不透明度 → 滑块 40…100，松手先向下取 5 的倍数
                        // D26：步进必须给 GRID_OPACITY_STEP，与 onCommit 的取整粒度一致；
                        //      沿用默认 1 会导致 41→(41/5)*5=40 同帧夹回，按钮完全无效。
                        SliderRow(
                            title = "格子不透明度",
                            value = state.sliders.gridOpacity,
                            min = CourseSecDefaults.GRID_OPACITY_MIN,
                            max = CourseSecDefaults.GRID_OPACITY_MAX,
                            suffix = "%",
                            step = CourseSecDefaults.GRID_OPACITY_STEP,
                            onValueChange = { v ->
                                state = state.copy(sliders = state.sliders.copy(gridOpacity = v))
                            },
                            onCommit = { v ->
                                val snapped = SettingsBounds.opacity(v)
                                state = state.copy(sliders = state.sliders.copy(gridOpacity = snapped))
                                scope.launch { data.writeGridOpacity(snapped) }
                            },
                        )
                    }
                }
            }

            // ── 第 24 项：说明卡（静态、不可点、无写库）───────────────────
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
                    .background(Tokens.Color.bgSubtle)
                    .padding(Tokens.Dim.space5),
            ) {
                Column {
                    Text(
                        text = "将此课表配置用作默认配置",
                        style = Tokens.Type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                        color = Tokens.Color.textSecondary,
                    )
                    Spacer(Modifier.height(Tokens.Dim.space2))
                    Text(
                        text = "新建课表时将套用当前这张课表的全部外观与时间段设置，" +
                            "之后修改本页不会反向影响已建课表。",
                        style = Tokens.Type.caption,
                        color = Tokens.Color.textTertiary,
                    )
                }
            }
        }

        SecToast(
            text = state.toast ?: state.writeError,
            durationMs = 2400L,
            onDismiss = { state = state.copy(toast = null, writeError = null) },
        )
    }

    // ── 对话框 ──────────────────────────────────────────────────────────────

    // 减节数保护（14 §5.2 文案原文；取消后节数回到原值）
    state.pendingReduce?.let { impact ->
        SecDialog(
            title = "减少节数",
            body = impact.confirmText(),
            leftText = "取消",
            onLeft = { state = state.copy(pendingReduce = null) },
            rightText = "仍要减少",
            onRight = {
                scope.launch {
                    val applied = data.applyReducePeriods(impact.newPeriodCount)
                    state = state.copy(
                        pendingReduce = null,
                        data = state.data.copy(periodCount = impact.newPeriodCount),
                        toast = if (applied) null else "保存失败，请重试",
                    )
                }
            },
            onDismiss = { state = state.copy(pendingReduce = null) },
        )
    }

    // 隐藏周末确认
    state.pendingHideDay?.let { day ->
        val label = if (day == 6) "隐藏周六" else "隐藏周日"
        SecDialog(
            title = label,
            body = "隐藏后这些课不会显示，数据仍保留。",
            leftText = "取消",
            onLeft = { state = state.copy(pendingHideDay = null) },
            rightText = "隐藏",
            onRight = {
                val shown = if (day == 6) {
                    state.copy(display = state.display.copy(showSaturday = false))
                } else {
                    state.copy(display = state.display.copy(showSunday = false))
                }
                scope.launch { data.writeShowDay(day, false) }
                state = shown.copy(pendingHideDay = null)
            },
            onDismiss = { state = state.copy(pendingHideDay = null) },
        )
    }

    // 修改开学时间确认（当前周变化 ≥ 4 周时才弹）
    state.pendingStartDate?.let { pending: PendingStartDateUi ->
        SecDialog(
            title = "修改开学时间",
            body = "修改开学时间会让当前周次从第 ${pending.oldWeek} 周变为第 ${pending.newWeek} 周。",
            leftText = "取消",
            onLeft = { state = state.copy(pendingStartDate = null, startDateDraft = null) },
            rightText = "继续",
            onRight = {
                scope.launch { data.writeStartDate(pending.newDate, pending.newWeek) }
                state = state.copy(
                    pendingStartDate = null,
                    startDateDraft = null,
                    data = state.data.copy(
                        startDate = pending.newDate,
                        currentWeek = SettingsBounds.currentWeek(pending.newWeek, state.data.semesterWeeks),
                    ),
                )
            },
            onDismiss = { state = state.copy(pendingStartDate = null, startDateDraft = null) },
        )
    }

    // 改名对话框：空名红字、上限 20 字、写 schedule.name 与 timetable.name
    //
    // ── 2026-12-19 修：这个对话框原来**没有输入框** ─────────────────
    //
    // 真机复现：点「课表名称」弹出对话框，里面只有标题「课表名称」和
    // 「取消 / 保存」两个按钮，**中间是空白** —— 用户根本没法改名。
    //
    // 根因：只调了 `SecDialog(title, body, ...)`，而它的 `body` 是**只读文本**；
    // 下面 `onRight` 里的 `draft.trim()` 校验（空名报错、超长报错）也就成了
    // 永远走不到的死代码 —— `draft` 从打开到关闭一直等于原名。
    //
    // `SecDialog` 本来就有 `extraContent` 插槽（D73 为周次胶囊网格加的），
    // 输入框该塞在那里。参照同文件第 1091 行 `RenameLikeDateDialog` 的正确写法。
    state.renameDraft?.let { draft ->
        SecDialog(
            title = "课表名称",
            body = state.renameError,
            leftText = "取消",
            onLeft = { state = state.copy(renameDraft = null, renameError = null) },
            rightText = "保存",
            extraContent = {
                SecTextField(
                    label = "名称",
                    value = draft,
                    onValueChange = {
                        state = state.copy(
                            renameDraft = it.take(CourseSecDefaults.SCHEDULE_NAME_MAX),
                            // 用户一开始打字就清掉上一次的红字，
                            // 否则「请填写课表名称」会一直挂在那里
                            renameError = null,
                        )
                    },
                    placeholder = "如：主课表",
                    maxLength = CourseSecDefaults.SCHEDULE_NAME_MAX,
                )
            },
            onRight = {
                val trimmed = draft.trim()
                if (trimmed.isEmpty()) {
                    state = state.copy(renameError = "请填写课表名称")
                } else {
                    scope.launch {
                        val ok = data.writeScheduleName(trimmed)
                        state = if (ok) {
                            state.copy(
                                renameDraft = null,
                                renameError = null,
                                data = state.data.copy(scheduleName = trimmed),
                            )
                        } else {
                            state.copy(writeError = "保存失败，请重试")
                        }
                    }
                }
            },
            onDismiss = { state = state.copy(renameDraft = null, renameError = null) },
        )
    }

    // 开学时间草稿对话框（日期以 yyyy-MM-dd 文本输入，避免自造月历组件）
    state.startDateDraft?.let { draft ->
        RenameLikeDateDialog(
            draft = draft,
            onDraftChange = { state = state.copy(startDateDraft = it) },
            onCancel = { state = state.copy(startDateDraft = null) },
            onConfirm = {
                val newDate = draft.trim()
                if (newDate.isEmpty()) {
                    state = state.copy(startDateDraft = null)
                } else {
                    scope.launch {
                        val result = data.prepareStartDate(newDate)
                        state = if (result.needsConfirm) {
                            state.copy(
                                startDateDraft = null,
                                pendingStartDate = PendingStartDateUi(
                                    newDate = newDate,
                                    oldWeek = result.oldWeek,
                                    newWeek = result.newWeek,
                                ),
                            )
                        } else {
                            data.writeStartDate(newDate, result.newWeek)
                            state.copy(
                                startDateDraft = null,
                                data = state.data.copy(startDate = newDate),
                            )
                        }
                    }
                }
            },
        )
    }
}

// ── 行级组件 ────────────────────────────────────────────────────────────────

/** D65：三处就地展开列表的 key（同时只允许展开一行）。 */
private const val DROPDOWN_WEEK = "week"
private const val DROPDOWN_PERIOD = "period"
private const val DROPDOWN_SEMESTER = "semester"

/**
 * 就地展开的选项行（D65）。
 *
 * 结构照搬计划设置页的 `SettingDropdownRow`（`PlanSettingsScreen.kt:389`），
 * 那是本工程里同一交互的既有正确实现：
 * - 行尾画 **`▾` 而不是 `›`** —— `›` 表示跳页、`▾` 表示就地弹层（22 §9-18）
 * - 选项列表**就地展开在行下方**，不用整窗坐标（22 §9-19）
 * - 当前项用 `primarySoft` 底 + 主色字 + 对勾，其余常规
 *
 * 为什么不直接用 `ui/common/Dropdown.kt` 的 `DropdownMenuCard`：
 * 那是**锚定浮层**（带自身动画与最大高度计算、需自己定位）。
 * 设置页的这几行是**把列表塞进同一张卡片里往下撑**，
 * 与计划页一致。两种形态各自成立，不该为「统一」把其中一种改坏。
 */
@Composable
private fun SecDropdownSettingRow(
    title: String,
    value: String,
    expanded: Boolean,
    options: List<String>,
    selectedIndex: Int,
    onToggle: () -> Unit,
    onPick: (Int) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.listrowMin)
                .clickable(onClick = onToggle)
                .padding(vertical = Tokens.Dim.space3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = value,
                style = Tokens.Type.body,
                color = Tokens.Color.textSecondary,
                maxLines = 1,
            )
            Spacer(Modifier.width(Tokens.Dim.space2))
            GlyphIcon(
                glyph = Glyph.ChevronDown,
                size = 16.dp,
                tint = Tokens.Color.iconSecondary,
                contentDescription = null,
                // 展开时箭头翻上去（`ChevronDown` 的 `expanded` 只翻笔尖、端点不动，
                // 与原工程 `WkChevronDown` 同构，避免调用方自己算旋转角）
                expanded = expanded,
            )
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = Tokens.Dim.menuMaxHeight)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                    .background(Tokens.Color.bgSubtle)
                    .verticalScroll(rememberScrollState()),
            ) {
                options.forEachIndexed { index, label ->
                    val selected = index == selectedIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = Tokens.Dim.touchMin)
                            .background(if (selected) Tokens.Color.primarySoft else Tokens.Color.bgSubtle)
                            .clickable { onPick(index) }
                            .padding(horizontal = Tokens.Dim.space3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            style = if (selected) Tokens.Type.bodyMedium else Tokens.Type.body,
                            color = if (selected) Tokens.Color.primary else Tokens.Color.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            // D65：`✓` 字符改成矢量对勾
                            GlyphIcon(
                                glyph = Glyph.Check,
                                size = 16.dp,
                                tint = Tokens.Color.primary,
                                contentDescription = null,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekStartRow(isMonday: Boolean, enabled: Boolean, onPick: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "每周起始日",
            style = Tokens.Type.bodyMedium,
            color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
            modifier = Modifier.weight(1f),
        )
        // D65：选中态从「蓝底」改成「白底浮起」。
        //
        // 原来写的是 `.background(if (selected) primary else bgSubtle)` + 文字反白，
        // 而原工程（`CourseSettingsScreen` 的每周起始日分段）是**白底胶囊 + 1dp 阴影**、
        // 文字保持主色 —— 与课程详情浮层的分段控件是同一套样式。
        //
        // 蓝底在浅灰底上像「按钮按下」，白底浮起才像「选中的那一段」。
        // 这与已修的 `CourseDetailSheet.ScopeSegmentItem`（提交 `20a684d`）同源同解。
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                .background(Tokens.Color.bgSubtle)
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space1),
        ) {
            listOf("星期一" to true, "星期日" to false).forEach { (label, monday) ->
                val selected = if (monday) isMonday else !isMonday
                Box(
                    modifier = Modifier
                        .heightIn(min = Tokens.Dim.capsuleHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .then(
                            if (selected) {
                                Modifier
                                    .shadow(1.dp, RoundedCornerShape(Tokens.Dim.radiusSm), clip = false)
                                    .background(Tokens.Color.bgSurface)
                            } else {
                                Modifier.background(Color.Transparent)
                            },
                        )
                        .clickable(enabled = enabled) { onPick(monday) }
                        .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space2),
                ) {
                    Text(
                        text = label,
                        style = Tokens.Type.caption,
                        color = if (selected) Tokens.Color.textPrimary else Tokens.Color.textSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentRow(
    title: String,
    leftLabel: String,
    rightLabel: String,
    leftSelected: Boolean,
    onPick: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = Tokens.Type.bodyMedium,
            color = Tokens.Color.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space1)) {
            listOf(leftLabel to true, rightLabel to false).forEach { (label, left) ->
                val selected = if (left) leftSelected else !leftSelected
                Box(
                    modifier = Modifier
                        .heightIn(min = Tokens.Dim.capsuleHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .background(if (selected) Tokens.Color.primary else Tokens.Color.bgSubtle)
                        .clickable { onPick(left) }
                        .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space2),
                ) {
                    Text(
                        text = label,
                        style = Tokens.Type.caption,
                        color = if (selected) Tokens.Color.bgPage else Tokens.Color.textSecondary,
                    )
                }
            }
        }
    }
}

/** 滑块行（14 §9 第 24 条：三行高 96dp 渲染）：标题 + 值 + 减/加步进与轨道。 */
@Composable
private fun SliderRow(
    title: String,
    value: Int,
    min: Int,
    max: Int,
    suffix: String,
    onValueChange: (Int) -> Unit,
    onCommit: (Int) -> Unit,
    /**
     * 步进量：点一次「−」/「+」改变多少。
     *
     * **必须等于该滑块 `onCommit` 里取整的粒度**，否则按钮会「点不动」（D26）。
     * 本页唯一非 1 的步进是 `GRID_OPACITY_STEP`：不透明度在 `SettingsBounds.opacity()`
     * 里按 5 向下取整，若这里仍 ±1（41 → 取整回 40），值会被同一次重组夹回原处，
     * 而轨道是纯 `Box` 没有拖动手势，用户就再也调不动它了。
     */
    step: Int = 1,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowHeightSlider)
            .padding(vertical = Tokens.Dim.space3),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = title, style = Tokens.Type.bodyMedium, color = Tokens.Color.textPrimary)
            Spacer(Modifier.weight(1f))
            Text(
                text = "$value$suffix",
                style = Tokens.Type.body,
                color = Tokens.Color.textSecondary,
            )
        }
        Spacer(Modifier.height(Tokens.Dim.space2))
        // 轨道 + 减/加：拖动中只改显示，松手（点步进即视为松手）才落库
        Row(verticalAlignment = Alignment.CenterVertically) {
            // D26：可用性判据必须按**整步**算。原来只看 `value > min`，
            // 于是「距离下界不足一步」时按钮仍是亮的，点下去 `coerceAtLeast` 把值
            // 压在 min 上、看起来毫无反应（点 20 次库值恒 40 的那个现象的一半原因）。
            StepButton(text = "−", enabled = value - step >= min) {
                val next = (value - step).coerceAtLeast(min)
                onValueChange(next)
                onCommit(next)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = Tokens.Dim.space3)
                    .height(Tokens.Dim.sliderTrackHeight)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                    .background(Tokens.Color.bgSubtle),
            ) {
                // 填充比例也要过渡，不能硬切（本轮修复）。
                //
                // 修复前 `.fillMaxWidth(ratio.coerceIn(0f, 1f))` 直接吃入参，
                // 点「−」/「＋」步进时填充条**瞬跳**一档（例如格间距 4→5dp），
                // 没有任何过渡。与 PlanProgressBar、WkSwitch 是同一类缺陷。
                //
                // 轨道本身没有拖动手势（拖动由上方 StepButton 完成），
                // 所以过渡只需要跟手部点击的节奏——用 durationFastMs 即够，
                // 再长会让连点「追不上」。
                val targetRatio = if (max > min) (value - min).toFloat() / (max - min) else 0f
                val ratio by androidx.compose.animation.core.animateFloatAsState(
                    targetValue = targetRatio.coerceIn(0f, 1f),
                    animationSpec = androidx.compose.animation.core.tween(
                        durationMillis = Tokens.Motion.durationFastMs,
                        easing = Tokens.Motion.easeStandard,
                    ),
                    label = "course-setting-slider-ratio",
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ratio)
                        .height(Tokens.Dim.sliderTrackHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                        .background(Tokens.Color.primary),
                )
            }
            StepButton(text = "+", enabled = value + step <= max) {
                val next = (value + step).coerceAtMost(max)
                onValueChange(next)
                onCommit(next)
            }
        }
    }
}

@Composable
private fun StepButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(Tokens.Dim.touchMin)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .background(Tokens.Color.bgSubtle)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = Tokens.Type.bodyMedium,
            color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
        )
    }
}

/** 背景色 8 色点行（含灰；灰只允许用于底色）。 */
@Composable
private fun BgColorRow(current: String, onPick: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "背景色",
            style = Tokens.Type.bodyMedium,
            color = Tokens.Color.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.colorDotGap)) {
            BG_COLORS.forEach { key ->
                val selected = current == key
                Box(
                    modifier = Modifier
                        .size(Tokens.Dim.colorDotSize)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                        .background(Tokens.Color.ofKey(key))
                        .then(
                            if (selected) {
                                Modifier.border(
                                    Tokens.Dim.borderWidth * 2,
                                    Tokens.Color.primary,
                                    RoundedCornerShape(Tokens.Dim.radiusFull),
                                )
                            } else {
                                Modifier
                            },
                        )
                        .clickable { onPick(key) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        GlyphIcon(glyph = Glyph.Check, size = 12.dp, tint = Tokens.Color.onAccent, contentDescription = null)
                    }
                }
            }
        }
    }
}

/** 文字颜色 4 档：前 3 档可点，第 4 档「自定义」禁用不可点（14 §9 第 29 条）。 */
@Composable
private fun TextColorRow(current: Int, onPick: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "文字颜色",
            style = Tokens.Type.bodyMedium,
            color = Tokens.Color.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3)) {
            TEXT_COLOR_LABELS.forEachIndexed { index, label ->
                val disabled = index == 3
                val selected = current == index
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(Tokens.Dim.colorDotSize)
                            .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                            .background(
                                if (disabled) {
                                    Tokens.Color.bgSubtle
                                } else {
                                    Tokens.Color.bgSubtle
                                },
                            )
                            .then(
                                if (selected) {
                                    Modifier.border(
                                        Tokens.Dim.borderWidth * 2,
                                        Tokens.Color.primary,
                                        RoundedCornerShape(Tokens.Dim.radiusFull),
                                    )
                                } else {
                                    Modifier.border(
                                        Tokens.Dim.borderWidth,
                                        Tokens.Color.border,
                                        RoundedCornerShape(Tokens.Dim.radiusFull),
                                    )
                                },
                            )
                            // 「自定义」点了无响应、不落库
                            .clickable(enabled = !disabled) { onPick(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            GlyphIcon(glyph = Glyph.Check, size = 12.dp, tint = Tokens.Color.primary, contentDescription = null)
                        }
                    }
                    Spacer(Modifier.height(Tokens.Dim.space1))
                    Text(
                        text = label,
                        style = Tokens.Type.captionXs,
                        color = if (disabled) Tokens.Color.textDisabled else Tokens.Color.textTertiary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** 开学时间草稿对话框（文本输入日期，避免自造月历组件；ui/common 缺口见回报）。 */
@Composable
private fun RenameLikeDateDialog(
    draft: String,
    onDraftChange: (String) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onCancel) {
        Column(
            modifier = Modifier
                .width(Tokens.Dim.dialogWidth)
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space7),
        ) {
            Text(text = "开学时间", style = Tokens.Type.dialogTitle, color = Tokens.Color.textPrimary)
            Spacer(Modifier.height(Tokens.Dim.space4))
            SecTextField(
                label = "日期",
                value = draft,
                onValueChange = onDraftChange,
                placeholder = "YYYY-MM-DD",
                maxLength = 10,
            )
            Spacer(Modifier.height(Tokens.Dim.space6))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = "取消",
                    style = Tokens.Type.bodyMedium,
                    color = Tokens.Color.textSecondary,
                    modifier = Modifier
                        .clickable(onClick = onCancel)
                        .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space3),
                )
                Spacer(Modifier.width(Tokens.Dim.space2))
                Text(
                    text = "确定",
                    style = Tokens.Type.bodyMedium,
                    color = Tokens.Color.primary,
                    modifier = Modifier
                        .clickable(onClick = onConfirm)
                        .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space3),
                )
            }
        }
    }
}

// ── 小工具 ──────────────────────────────────────────────────────────────────

// D65：原 `nextInCycle(current, options)` 已删。
//
// 它只服务于「当前周 / 一天课程节数 / 学期周数」三行的「点一次跳一格」行为，
// 三行改成就地展开列表（`SecDropdownSettingRow`）后**没有调用者**了。
// 留着是死代码，且会诱导后来者再用回循环切换那种交互。

/** 用 onGloballyPositioned 上报「课表外观」组相对父容器的纵向偏移，供 anchor=appearance 定位。 */
@Composable
private fun Modifier.onGloballyPositionedOffset(onOffset: (Int) -> Unit): Modifier =
    this.then(
        Modifier.onGloballyPositioned { coords ->
            onOffset(coords.positionInParent().y.toInt())
        },
    )
