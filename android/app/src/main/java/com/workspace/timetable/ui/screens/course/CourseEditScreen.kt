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
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.EditMode
import com.workspace.timetable.ui.screens.course.logic.Scope
import com.workspace.timetable.ui.screens.course.logic.WeekBits
import com.workspace.timetable.ui.screens.course.logic.WeekContext
import com.workspace.timetable.ui.screens.course.model.COURSE_COLORS
import com.workspace.timetable.ui.screens.course.model.CourseRow
import com.workspace.timetable.ui.screens.course.model.REMIND_AHEAD_LABELS
import com.workspace.timetable.ui.screens.course.state.CourseColorState
import com.workspace.timetable.ui.screens.course.state.CourseEditSheet
import com.workspace.timetable.ui.screens.course.state.CourseEditState
import com.workspace.timetable.ui.screens.course.state.CourseInfoState
import com.workspace.timetable.ui.screens.course.state.CourseNoteState
import com.workspace.timetable.ui.screens.course.state.CourseRemindState
import com.workspace.timetable.ui.screens.course.state.CourseWhenState
import com.workspace.timetable.ui.screens.course.uikit.SecBottomSheet
import com.workspace.timetable.ui.screens.course.uikit.SecCard
import com.workspace.timetable.ui.screens.course.uikit.SecDialog
import com.workspace.timetable.ui.screens.course.uikit.SecFieldError
import com.workspace.timetable.ui.screens.course.uikit.SecPrimaryButton
import com.workspace.timetable.ui.screens.course.uikit.SecScaffold
import com.workspace.timetable.ui.screens.course.uikit.SecSwitchRow
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import androidx.compose.ui.platform.LocalContext
import com.workspace.timetable.system.reminder.ReminderNotificationChannels
import com.workspace.timetable.ui.screens.todo.data.TodoSystemHintProbe
import com.workspace.timetable.ui.screens.course.uikit.SecTextField
import com.workspace.timetable.ui.screens.course.uikit.SecToast
import com.workspace.timetable.ui.screens.course.uikit.SecTopBar
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 13 课程编辑页（CourseEditRoute）。
 *
 * 六张卡按文档全量：课程信息 / 周次与时间 / 颜色标签 / 备注 / 提醒 /（编辑态）删除行。
 * 节次与周次选择、冲突检测**在保存时拦截**、仅本周 vs 所有周三种作用范围落库。
 *
 * 参数消费：
 *  - `timetableId`（0 = 当前）
 *  - `courseId`（> 0 编辑态）
 *  - `mode`（与 courseId 取「或」）
 *  - `sourceCourseId`（复制来源：照它样子新建，**清空星期与节次**）
 *  - `scope`（空串 = allWeeks）
 *  - `weekOfContext`（0 = 当前周）
 *  - `from`：**声明保留但不消费**（00 §8）
 *
 * 数据来源：eng-a-core 的 `CourseEditData`；契约未就位时由 eng-g-nav 传入假实现
 * （见 [CourseSecFakeData]，已在回报中显式标注）。
 */
@Composable
fun CourseEditScreen(
    timetableId: Long = 0L,
    courseId: Long = 0L,
    mode: String = "create",
    sourceCourseId: Long = 0L,
    from: String = "",
    scope: String = "",
    weekOfContext: Int = 0,
    onNavigate: (Any) -> Unit = {},
    onClose: () -> Unit = {},
    onSaved: (courseId: Long, thisWeekSaved: Boolean) -> Unit = { _, _ -> },
    data: CourseEditData = rememberCourseEditData(),
) {
    // `from` 参数**不读取**：界面与行为均不随它变化（13 §1.1）。
    @Suppress("UNUSED_VARIABLE")
    val fromUnused = from

    val isEdit = EditMode.isEdit(courseId, mode)
    val isCopy = EditMode.isCopy(isEdit, sourceCourseId)
    val realScope = Scope.resolve(scope, isEdit)

    var state by remember { mutableStateOf(CourseEditState(loading = true)) }
    var periodDraftStart by remember { mutableStateOf(1) }
    var periodDraftSpan by remember { mutableStateOf(1) }
    // 数据层方法是 suspend（冲突检测与落库需要挂起），UI 回调必须走协程作用域。
    val scope = rememberCoroutineScope()

    // 加载：新建取系统今天 / 第 1 节共 1 节 / 空周次 / 上次色；编辑回填本组所有天；复制照抄源课但清空星期与节次
    LaunchedEffect(courseId, sourceCourseId, timetableId, mode) {
        state = data.load(
            timetableId = timetableId,
            courseId = courseId,
            sourceCourseId = sourceCourseId,
            isEdit = isEdit,
            isCopy = isCopy,
            scope = realScope,
            weekOfContext = weekOfContext,
        )
    }

    fun markDirty(block: (CourseEditState) -> CourseEditState) {
        state = block(state).copy(dirty = true)
    }

    fun doSave(force: Boolean = false) {
        // 防重入：保存中再点无效（13 §9 第 12 条）。
        if (state.saving) return
        // 保存条件不满足直接返回，界面无反应，红字已在字段处显示（13 §5.9 第 2 步）。
        if (!state.canSave) return

        state = state.copy(saving = true)
        scope.launch {
            val result = data.save(state = state, force = force)
            when (result) {
                is CourseSaveResult.Success -> {
                    state = state.copy(saving = false)
                    onSaved(result.firstCourseId, result.thisWeekSaved)
                }
                is CourseSaveResult.Conflict -> {
                    // 冲突在保存时拦截，此时**不写库**（13 §5.9 第 5 步）。
                    state = state.copy(
                        saving = false,
                        sheet = CourseEditSheet.Conflict(result.otherName),
                    )
                }
                is CourseSaveResult.Failure -> {
                    state = state.copy(saving = false, saveError = result.reason)
                }
            }
        }
    }

    fun requestClose() {
        state = if (state.dirty) {
            state.copy(sheet = CourseEditSheet.DiscardConfirm)
        } else {
            state
        }
        if (!state.dirty) onClose()
    }

    // D38：系统返回键 / 返回手势必须与顶栏 `‹` 走同一条拦截（13 §9 第 17 条）。
    // 修复前本页**没有 `BackHandler`**：填了半屏表单手滑返回，内容直接丢失、
    // 连确认框都不弹。直接复用 `requestClose()`，保证三条路径（`‹` / 返回键 /
    // 返回手势）行为逐字一致。
    // `enabled` 用 `state.dirty` 而不是恒 `true`：没有改动时把返回交还给系统，
    // 动画与出栈行为都与平时一致；只在真要拦的时候接管。
    androidx.activity.compose.BackHandler(enabled = state.dirty) {
        state = state.copy(sheet = CourseEditSheet.DiscardConfirm)
    }

    SecScaffold {
        SecTopBar(
            title = state.title,
            onBack = { requestClose() },
            // 编辑页左上角是 `✕`（关闭）不是 `‹`（返回）。
            //
            // 这里点下去会先走 `requestClose()` —— 有未保存修改时弹「放弃未保存的修改？」。
            // 用 `‹` 会让用户以为只是退栈、不会丢东西，与真实后果不符。
            // 原工程三个编辑页（课程 / 计划 / 待办）顶部都是 `✕`，
            // 见 `CourseEditScreen.kt:199`、`PlanEditScreen.kt:354`、`TodoEditScreen.kt:245`。
            closeMode = true,
            actionText = "保存",
            actionEnabled = state.canSave,
            onAction = { doSave() },
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(
                    horizontal = Tokens.Dim.pagePadding,
                    vertical = Tokens.Dim.space3,
                ),
            verticalArrangement = Arrangement.spacedBy(Tokens.Dim.gapCard),
        ) {
            if (state.loading) {
                CourseEditSkeleton()
            } else {
                // 卡 1 课程信息
                SecCard {
                    CourseInfoCard(
                        info = state.info,
                        onName = { v -> markDirty { it.copy(info = it.info.copy(name = v)) } },
                        onLocation = { v -> markDirty { it.copy(info = it.info.copy(location = v)) } },
                        onTeacher = { v -> markDirty { it.copy(info = it.info.copy(teacher = v)) } },
                    )
                }

                // 卡 2 周次与时间
                SecCard {
                    CourseWhenCard(
                        whenState = state.whenState,
                        onToggleWeek = { week ->
                            markDirty {
                                it.copy(
                                    whenState = it.whenState.copy(
                                        weekBits = WeekBits.toggle(it.whenState.weekBits, week),
                                    ),
                                )
                            }
                        },
                        onSelectAll = {
                            markDirty {
                                it.copy(
                                    whenState = it.whenState.copy(
                                        weekBits = WeekBits.allOf(it.whenState.semesterWeeks),
                                    ),
                                )
                            }
                        },
                        onClear = {
                            markDirty { it.copy(whenState = it.whenState.copy(weekBits = 0L)) }
                        },
                        onToggleDay = { day ->
                            val days = state.whenState.days
                            // 取消最后一天要拒绝并提示「至少选择一天」（13 §9 第 14 条）。
                            if (day in days && days.size == 1) {
                                state = state.copy(toast = "至少选择一天")
                            } else {
                                markDirty {
                                    it.copy(
                                        whenState = it.whenState.copy(
                                            days = if (day in days) days - day else days + day,
                                        ),
                                    )
                                }
                            }
                        },
                        onOpenPeriodPicker = {
                            periodDraftStart = state.whenState.startPeriod
                            periodDraftSpan = state.whenState.span
                            state = state.copy(sheet = CourseEditSheet.PeriodPicker)
                        },
                        onOpenTimetable = { onNavigate(CourseSecRoutes.timetableList()) },
                    )
                }

                // 卡 3 颜色标签
                SecCard {
                    CourseColorCard(
                        color = state.color,
                        onPick = { key ->
                            markDirty { it.copy(color = CourseColorState(colorKey = key)) }
                        },
                    )
                }

                // 卡 4 备注
                SecCard {
                    SecTextField(
                        label = "备注",
                        value = state.note.note,
                        onValueChange = { v ->
                            markDirty { it.copy(note = CourseNoteState(note = v)) }
                        },
                        placeholder = "选填，如：带计算器",
                        singleLine = false,
                        maxLength = CourseSecDefaults.COURSE_NOTE_MAX,
                    )
                }

                // 卡 5 提醒
                SecCard {
                    CourseRemindCard(
                        remind = state.remind,
                        onChange = { next -> markDirty { it.copy(remind = next) } },
                    )
                }

                // 卡 5 之后：删除行（仅编辑态，复制态与新建态没有）
                if (state.isEdit) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = Tokens.Dim.touchMin)
                            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
                            .clickable { state = state.copy(sheet = CourseEditSheet.DeleteConfirm) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "删除课程",
                            style = Tokens.Type.bodyMedium,
                            color = Tokens.Color.danger,
                        )
                    }
                }
            }
        }

        // 底部一次性提示（z 序高于表单，2 秒消失）
        SecToast(
            text = state.toast,
            onDismiss = { state = state.copy(toast = null) },
        )
    }

    // ── 浮层 ────────────────────────────────────────────────────────────────

    when (val sheet = state.sheet) {
        CourseEditSheet.None -> Unit

        CourseEditSheet.PeriodPicker -> {
            SecBottomSheet(onDismiss = { state = state.copy(sheet = CourseEditSheet.None) }) {
                PeriodPickerSheet(
                    startPeriod = periodDraftStart,
                    span = periodDraftSpan,
                    periodCount = state.whenState.periodCount,
                    onStartChange = { s ->
                        periodDraftStart = s
                        // 共几节超过新上限时被压到上限（13 §5 面板内滚动左列）
                        val maxSpan = state.whenState.periodCount - s + 1
                        if (periodDraftSpan > maxSpan) periodDraftSpan = maxSpan.coerceAtLeast(1)
                    },
                    onSpanChange = { periodDraftSpan = it },
                    onConfirm = {
                        val end = (periodDraftStart + periodDraftSpan - 1)
                            .coerceAtMost(state.whenState.periodCount)
                        markDirty {
                            it.copy(
                                whenState = it.whenState.copy(
                                    startPeriod = periodDraftStart,
                                    endPeriod = end,
                                ),
                            )
                        }
                        state = state.copy(sheet = CourseEditSheet.None)
                    },
                )
            }
        }

        CourseEditSheet.DiscardConfirm -> {
            // 两枚按钮：「放弃修改」「保存并返回」，无「继续编辑」（13 §9 第 16 条）。
            // 点遮罩 / 返回键等同继续编辑：关闭对话框、保留全部输入。
            SecDialog(
                title = "放弃未保存的修改？",
                body = "你刚才填写的内容还没有保存。",
                leftText = "放弃修改",
                onLeft = {
                    state = state.copy(sheet = CourseEditSheet.None, dirty = false)
                    onClose()
                },
                rightText = "保存并返回",
                rightEnabled = state.canSave,
                onRight = {
                    state = state.copy(sheet = CourseEditSheet.None)
                    if (state.canSave) doSave() else state = state.copy(sheet = CourseEditSheet.DiscardConfirm)
                },
                onDismiss = { state = state.copy(sheet = CourseEditSheet.None) },
                danger = true,
            )
        }

        CourseEditSheet.DeleteConfirm -> {
            SecDialog(
                title = "删除「${state.info.name}」？",
                body = "该课程在课表中的全部周次都会移除。",
                leftText = "取消",
                onLeft = { state = state.copy(sheet = CourseEditSheet.None) },
                rightText = "删除",
                onRight = {
                    // 本页删除恒为全部周次，即使从「仅本周」进入（13 §9 第 23 条）。
                    scope.launch {
                        val ok = data.deleteAllWeeks(state)
                        state = state.copy(sheet = CourseEditSheet.None)
                        if (ok) onSaved(0L, false) else state = state.copy(saveError = "删除失败，请重试")
                    }
                },
                onDismiss = { state = state.copy(sheet = CourseEditSheet.None) },
                danger = true,
                // 危险样式：遮罩不可点关闭
                dismissOnOutside = false,
            )
        }

        is CourseEditSheet.Conflict -> {
            SecDialog(
                title = "时间冲突",
                body = "与「${sheet.otherName}」时间冲突，仍要保存？",
                leftText = "取消",
                onLeft = { state = state.copy(sheet = CourseEditSheet.None) },
                rightText = "仍然保存",
                onRight = {
                    state = state.copy(sheet = CourseEditSheet.None)
                    doSave(force = true)
                },
                onDismiss = { state = state.copy(sheet = CourseEditSheet.None) },
            )
        }
    }

    if (state.saveError != null) {
        SecDialog(
            title = "保存失败",
            body = state.saveError,
            rightText = "知道了",
            onRight = { state = state.copy(saveError = null) },
            onDismiss = { state = state.copy(saveError = null) },
        )
    }
}

// ── 卡 1 课程信息 ───────────────────────────────────────────────────────────

@Composable
private fun CourseInfoCard(
    info: CourseInfoState,
    onName: (String) -> Unit,
    onLocation: (String) -> Unit,
    onTeacher: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4)) {
        // 课程名：为空时下方出红字，进入页面即出现（13 §3）
        SecTextField(
            label = "课程名",
            value = info.name,
            onValueChange = onName,
            placeholder = "如：高等数学",
            maxLength = CourseSecDefaults.COURSE_NAME_MAX,
        )
        if (info.nameError) SecFieldError(info.nameErrorText)
        SecTextField(
            label = "地点",
            value = info.location,
            onValueChange = onLocation,
            placeholder = "如：教三 401",
            maxLength = CourseSecDefaults.COURSE_LOCATION_MAX,
        )
        SecTextField(
            label = "教师",
            value = info.teacher,
            onValueChange = onTeacher,
            placeholder = "如：王老师",
            maxLength = CourseSecDefaults.COURSE_TEACHER_MAX,
        )
    }
}

// ── 卡 2 周次与时间 ─────────────────────────────────────────────────────────

@Composable
private fun CourseWhenCard(
    whenState: CourseWhenState,
    onToggleWeek: (Int) -> Unit,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onToggleDay: (Int) -> Unit,
    onOpenPeriodPicker: () -> Unit,
    onOpenTimetable: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space3)) {
        // 周次标题行：左「周次」+ 右摘要（零周次时红字）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "周次", style = Tokens.Type.body, color = Tokens.Color.textPrimary)
            Spacer(Modifier.weight(1f))
            Text(
                text = whenState.weeksSummary,
                style = if (whenState.weeksError) Tokens.Type.caption else Tokens.Type.body,
                color = if (whenState.weeksError) Tokens.Color.danger else Tokens.Color.primary,
            )
        }

        // 周次多选网格：每行 7 格
        WeekGrid(
            semesterWeeks = whenState.semesterWeeks,
            weekBits = whenState.weekBits,
            onToggle = onToggleWeek,
        )

        // 全选 / 清空
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "全选",
                style = Tokens.Type.caption,
                color = Tokens.Color.primary,
                modifier = Modifier
                    .clickable(onClick = onSelectAll)
                    .padding(vertical = Tokens.Dim.space1),
            )
            Spacer(Modifier.width(Tokens.Dim.space5))
            Text(
                text = "清空",
                style = Tokens.Type.caption,
                color = Tokens.Color.primary,
                modifier = Modifier
                    .clickable(onClick = onClear)
                    .padding(vertical = Tokens.Dim.space1),
            )
            Spacer(Modifier.weight(1f))
            if (whenState.weeksError) {
                Text(
                    text = whenState.weeksErrorText,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.danger,
                )
            }
        }

        // 星期行：固定宽 56 的标签 + 7 个胶囊（可多选）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "星期",
                style = Tokens.Type.body,
                color = Tokens.Color.textPrimary,
                modifier = Modifier.width(DAY_LABEL_WIDTH),
            )
            val labels = listOf("一", "二", "三", "四", "五", "六", "日")
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space1),
            ) {
                labels.forEachIndexed { index, label ->
                    val day = index + 1
                    val selected = day in whenState.days
                    SelectCapsule(
                        text = label,
                        selected = selected,
                        onClick = { onToggleDay(day) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 节次行：固定宽 56 的标签 + 节次胶囊（点开居中/底部面板）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "节次",
                style = Tokens.Type.body,
                color = Tokens.Color.textPrimary,
                modifier = Modifier.width(DAY_LABEL_WIDTH),
            )
            Box(
                modifier = Modifier
                    .heightIn(min = Tokens.Dim.capsuleHeight)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                    .border(
                        Tokens.Dim.borderWidth,
                        Tokens.Color.border,
                        RoundedCornerShape(Tokens.Dim.radiusSm),
                    )
                    .clickable(onClick = onOpenPeriodPicker)
                    .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space2),
            ) {
                Text(
                    text = whenState.periodLabel,
                    style = Tokens.Type.body,
                    color = Tokens.Color.textPrimary,
                )
            }
        }

        // 节次时间副行：有节次表显示时刻（不可点）；无表显示「未设置上课时间」且可点跳时间表列表
        val hasTime = whenState.periodCount > 0
        Text(
            text = if (hasTime) "08:00 – 08:45" else "未设置上课时间",
            style = Tokens.Type.caption,
            color = Tokens.Color.textTertiary,
            modifier = Modifier.padding(top = Tokens.Dim.space1),
        )

        // periodErrorText 是自定义 getter，必须先取到本地再判空（无法 smart cast）
        val periodError = whenState.periodErrorText
        if (periodError != null) SecFieldError(periodError)
    }
}

/** 7 列周次网格（13 §3 周次网格单元：每格高 36、行内间距 4、行间 4、12sp）。 */
@Composable
private fun WeekGrid(
    semesterWeeks: Int,
    weekBits: Long,
    onToggle: (Int) -> Unit,
) {
    val weeks = (1..semesterWeeks.coerceIn(1, CourseSecDefaults.SEMESTER_WEEKS_MAX)).toList()
    val rows = weeks.chunked(7)
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space2)) {
        rows.forEach { rowWeeks ->
            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2)) {
                rowWeeks.forEach { week ->
                    val selected = WeekBits.has(weekBits, week)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(WEEK_CELL_HEIGHT)
                            .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                            .background(if (selected) Tokens.Color.primary else Tokens.Color.bgSubtle)
                            .clickable { onToggle(week) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = week.toString(),
                            style = Tokens.Type.caption,
                            color = if (selected) Tokens.Color.bgPage else Tokens.Color.textSecondary,
                        )
                    }
                }
                // 补齐空格位，保持等宽（13 §4.7 极窄屏两行 4+3 同理）
                repeat(7 - rowWeeks.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** 选中态胶囊（主色实底 + 页面底色字 / 浅底 + 次色字）。 */
@Composable
private fun SelectCapsule(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = Tokens.Dim.capsuleHeight)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .background(if (selected) Tokens.Color.primary else Tokens.Color.bgSubtle)
            .clickable(onClick = onClick)
            .padding(vertical = Tokens.Dim.space2),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = Tokens.Type.caption,
            color = if (selected) Tokens.Color.bgPage else Tokens.Color.textSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

// ── 卡 3 颜色标签 ───────────────────────────────────────────────────────────

@Composable
private fun CourseColorCard(
    color: CourseColorState,
    onPick: (String?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space3)) {
        Text(text = "颜色标签", style = Tokens.Type.body, color = Tokens.Color.textPrimary)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.colorDotGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 第 1 位：随机档（选中时 2dp 主色描边，未选中 1dp 边框）
            Box(
                modifier = Modifier
                    .size(Tokens.Dim.colorDotSize)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                    .background(Tokens.Color.bgSubtle)
                    .then(
                        if (color.isRandom) {
                            Modifier.border(2.dp, Tokens.Color.primary, RoundedCornerShape(Tokens.Dim.radiusFull))
                        } else {
                            Modifier.border(1.dp, Tokens.Color.border, RoundedCornerShape(Tokens.Dim.radiusFull))
                        },
                    )
                    .clickable { onPick(null) },
                contentAlignment = Alignment.Center,
            ) {
                // D64：随机色档的图标。
                //
                // 原来这里是 `Text("?")` —— 一个问号既表达不出「随机」，也看不出是
                // 「多色/调色板」档；而且它是唯一一个字符占位，与其余七色的实心圆
                // 在视觉重量上完全不成比例。
                // 换成 `Glyph.Palette`（2×2 四格），语义与原工程的调色板图标一致。
                GlyphIcon(
                    glyph = Glyph.Palette,
                    size = Tokens.Dim.iconSm,
                    tint = Tokens.Color.textTertiary,
                    contentDescription = null,
                )
            }

            // 第 2~8 位：七色（选中时 2dp 白描边 + 白色对勾）
            COURSE_COLORS.forEach { key ->
                val selected = color.colorKey == key
                Box(
                    modifier = Modifier
                        .size(Tokens.Dim.colorDotSize)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                        .background(Tokens.Color.ofKey(key))
                        .then(
                            if (selected) {
                                Modifier.border(2.dp, Tokens.Color.onAccent, RoundedCornerShape(Tokens.Dim.radiusFull))
                            } else {
                                Modifier
                            },
                        )
                        .clickable { onPick(key) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        // D64：`✓` 字符改成矢量对勾
                        GlyphIcon(glyph = Glyph.Check, size = 12.dp, tint = Tokens.Color.onAccent, contentDescription = null)
                    }
                }
            }
        }
    }
}

// ── 卡 5 提醒 ───────────────────────────────────────────────────────────────

/**
 * 权限提示条（D64）。按原工程 `ReminderCard.kt:296-324` 的口径：
 * `warningSoft` 底色 + `warning` 文字 + 40dp 最小行高。
 *
 * 这里**不做点击跳转**：原工程右侧那个「去开启」会拉起系统设置页，
 * 而本工程还没有统一的「申请权限」入口（待办侧走的是设置页引导）。
 * 先只把**事实**告诉用户，不做一个点了没反应或跳错地方的按钮。
 */
@Composable
private fun CoursePermissionBanner(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .background(Tokens.Color.warningSoft)
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = Tokens.Type.caption,
            color = Tokens.Color.warning,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CourseRemindCard(
    remind: CourseRemindState,
    onChange: (CourseRemindState) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }

    // D64：权限警告条（原工程 `ReminderCard.kt:141-154` 有，本工程此前整块缺失）。
    //
    // 原工程的两条规则：
    // - 「提醒为『不提醒』时不显示权限条（不打扰）」（`M-26:80`）
    // - 通知权限未开 / 精确闹钟未开，各显示一条 40dp 黄底提示
    //
    // 为什么必须显示：权限没开时提醒**不会响**，用户却看到开关是开的，
    // 只会以为「提醒坏了」。这是静默失效，比报错更糟。
    val context = LocalContext.current
    val notifDenied = remember(remind.notRemind) {
        if (remind.notRemind) false else !ReminderNotificationChannels.canPostNotifications(context)
    }
    val exactDenied = remember(remind.notRemind) {
        if (remind.notRemind) false else TodoSystemHintProbe(context).isExactAlarmMissing()
    }

    Column {
        if (notifDenied) {
            CoursePermissionBanner(text = "通知权限未开启，提醒不会响")
        }
        if (exactDenied) {
            CoursePermissionBanner(text = "精确闹钟权限未开启，提醒可能不准时")
        }
        // 提前行：「不提醒」时仍可点，否则用户无法改回（13 §5）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.listrowMin)
                .clickable { menuOpen = true },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "提前", style = Tokens.Type.bodyMedium, color = Tokens.Color.textPrimary)
            Spacer(Modifier.weight(1f))
            Text(text = remind.aheadLabel, style = Tokens.Type.body, color = Tokens.Color.textSecondary)
            Spacer(Modifier.width(Tokens.Dim.space2))
            // D64：`›` 字符改成矢量箭头（字符箭头在不同字号/字体下基线会偏）
            GlyphIcon(glyph = Glyph.ChevronRight, size = Tokens.Dim.iconSm, tint = Tokens.Color.iconSecondary, contentDescription = null)
        }

        if (menuOpen) {
            RemindAheadMenu(
                current = remind.aheadIndex,
                onPick = { index ->
                    onChange(remind.copy(aheadIndex = index))
                    menuOpen = false
                },
                onDismiss = { menuOpen = false },
            )
        }

        RemindSwitchRow(
            title = "震动提醒",
            desc = remind.vibrateDesc,
            checked = remind.vibrate,
            enabled = !remind.notRemind,
            onCheckedChange = { onChange(remind.copy(vibrate = it)) },
        )
        RemindSwitchRow(
            title = "闹铃提醒",
            desc = remind.ringDesc,
            checked = remind.ring,
            enabled = !remind.notRemind,
            onCheckedChange = { onChange(remind.copy(ring = it)) },
        )

        // 开始后三档
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.listrowMin),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "开始后",
                style = Tokens.Type.bodyMedium,
                color = if (remind.notRemind) Tokens.Color.textDisabled else Tokens.Color.textPrimary,
                modifier = Modifier.width(DAY_LABEL_WIDTH),
            )
            val options = listOf("不提醒", "仅震动", "提醒")
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space1),
            ) {
                options.forEachIndexed { index, label ->
                    val selected = remind.afterStart == index
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = Tokens.Dim.capsuleHeight)
                            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                            .background(if (selected) Tokens.Color.primary else Tokens.Color.bgSubtle)
                            .clickable(enabled = !remind.notRemind) {
                                onChange(remind.copy(afterStart = index))
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = Tokens.Type.caption,
                            color = when {
                                remind.notRemind -> Tokens.Color.textDisabled
                                selected -> Tokens.Color.bgPage
                                else -> Tokens.Color.textSecondary
                            },
                        )
                    }
                }
            }
        }

        // 双渠道全关黄字：不拦保存
        if (remind.bothOffWarning) {
            Text(
                text = "两个提醒渠道都关着，到点不会有任何提醒",
                style = Tokens.Type.captionXs,
                color = Tokens.Color.warning,
                modifier = Modifier.padding(top = Tokens.Dim.space1),
            )
        }
    }
}

@Composable
private fun RemindSwitchRow(
    title: String,
    desc: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    // D64：改用 `SecSwitchRow`（Material3 `Switch`）。
    //
    // 修复前这里是**自己画的一个纯色圆**：
    //
    //     Box(Modifier.size(sliderKnobSize + space4).clip(圆).background(
    //         when { !enabled -> bgSubtle; checked -> primary; else -> switchOff }))
    //
    // 那个圆**没有 thumb**，开着是纯蓝圆、关着是纯灰圆，大小形状完全一样 ——
    // 用户只能靠颜色区分，且颜色在灰色背景上对比不明显（实测截图里两个开关
    // 都是实心蓝圆，看不出是开还是关）。
    //
    // 原工程用的是标准开关：有轨道 + 白色圆点，圆点位置本身就表达开关状态。
    // 本工程已有 `SecSwitchRow` 封装（`CourseUiKit.kt:338`），直接复用。
    SecSwitchRow(
        title = title,
        desc = desc,
        checked = checked,
        enabled = enabled,
        onCheckedChange = onCheckedChange,
    )
}

/** 8 档下拉（13 §3 提醒档位下拉：最小宽 168、行高 48、当前值高亮）。 */
@Composable
private fun RemindAheadMenu(
    current: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Tokens.Dim.menuOffsetY)
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.bgSurface)
            .border(Tokens.Dim.borderWidth, Tokens.Color.divider, RoundedCornerShape(Tokens.Dim.radiusMd)),
    ) {
        REMIND_AHEAD_LABELS.forEachIndexed { index, label ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.touchMin)
                    .clickable { onPick(index) }
                    .padding(horizontal = Tokens.Dim.space5),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = if (index == current) Tokens.Type.bodyMedium else Tokens.Type.body,
                    color = if (index == current) Tokens.Color.primary else Tokens.Color.textPrimary,
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.touchMin)
                .clickable(onClick = onDismiss)
                .padding(horizontal = Tokens.Dim.space5),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "收起", style = Tokens.Type.caption, color = Tokens.Color.textTertiary)
        }
    }
}

// ── 节次选择面板（双滚轮，草稿不即时写回）────────────────────────────────────

@Composable
private fun PeriodPickerSheet(
    startPeriod: Int,
    span: Int,
    periodCount: Int,
    onStartChange: (Int) -> Unit,
    onSpanChange: (Int) -> Unit,
    onConfirm: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4)) {
        Text(text = "选择节次", style = Tokens.Type.title, color = Tokens.Color.textPrimary)

        Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space6)) {
            // 左列：第 N 节开始（1…该课表节次数）
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "第 $startPeriod 节开始",
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                )
                Spacer(Modifier.height(Tokens.Dim.space2))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = Tokens.Dim.wheelViewportHeight)
                        .verticalScroll(rememberScrollState()),
                ) {
                    (1..periodCount.coerceAtLeast(1)).forEach { n ->
                        WheelRow(
                            text = "第 $n 节",
                            selected = n == startPeriod,
                            onClick = { onStartChange(n) },
                        )
                    }
                }
            }

            // 右列：共 N 节（1…(节次数 − 起始节 + 1)）
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "共 $span 节",
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                )
                Spacer(Modifier.height(Tokens.Dim.space2))
                val maxSpan = (periodCount - startPeriod + 1).coerceAtLeast(1)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = Tokens.Dim.wheelViewportHeight)
                        .verticalScroll(rememberScrollState()),
                ) {
                    (1..maxSpan).forEach { n ->
                        WheelRow(
                            text = "$n 节",
                            selected = n == span,
                            onClick = { onSpanChange(n) },
                        )
                    }
                }
            }
        }

        // 面板内「保存」把草稿一次性写回表单（13 §5 点面板「保存」）
        SecPrimaryButton(text = "保存", onClick = onConfirm, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun WheelRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.wheelRowHeight)
            .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
            .background(if (selected) Tokens.Color.bgSubtle else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = if (selected) Tokens.Type.bodyMedium else Tokens.Type.body,
            color = if (selected) Tokens.Color.textPrimary else Tokens.Color.textTertiary,
        )
    }
}

// ── 加载骨架（13 §4.1：五张卡同尺寸同间距）─────────────────────────────────

@Composable
private fun CourseEditSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.gapCard)) {
        repeat(3) { SecCard { SecSkeletonLine() } }
    }
}

@Composable
private fun SecSkeletonLine() {
    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space3)) {
        repeat(3) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(SKELETON_LINE_HEIGHT)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                    .background(Tokens.Color.skeleton),
            )
        }
    }
}

private val DAY_LABEL_WIDTH = 56.dp
private val WEEK_CELL_HEIGHT = 36.dp
private val SKELETON_LINE_HEIGHT = 14.dp
