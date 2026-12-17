package com.workspace.timetable.ui.screens.course

import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.PeriodMath
import com.workspace.timetable.ui.screens.course.state.PeriodRowUi
import com.workspace.timetable.ui.screens.course.state.TimetableEditRules
import com.workspace.timetable.ui.screens.course.state.TimetableEditSheet
import com.workspace.timetable.ui.screens.course.state.TimetableEditState
import com.workspace.timetable.ui.screens.course.uikit.SecCard
import com.workspace.timetable.ui.screens.course.uikit.SecDialog
import com.workspace.timetable.ui.screens.course.uikit.SecDivider
import com.workspace.timetable.ui.screens.course.uikit.SecPrimaryButton
import com.workspace.timetable.ui.screens.course.uikit.SecScaffold
import com.workspace.timetable.ui.screens.course.uikit.SecSwitchRow
import com.workspace.timetable.ui.screens.course.uikit.SecTextField
import com.workspace.timetable.ui.screens.course.uikit.SecToast
import com.workspace.timetable.ui.screens.course.uikit.SecTopBar
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 15 第二部分：时间表编辑页（TimetableEditRoute）。
 *
 * 名称、固定上课时长开关、每节课时长、逐节起止时刻（可增删排序），新建与编辑共用。
 *
 * 参数：`timetableId`（0 = 新建）、`mode`（`edit` 才加载已有数据）、`name`（create 态带入）。
 *
 * 关键规则：
 *  - 重算步长 = 每节时长 **+ 10 分钟课间**（15 §9 第 3 条），只加时长会吃掉课间；
 *  - 冲突是相邻比较，首尾相接**不算**冲突（§9 第 4 条）；
 *  - 冲突时保存按钮**保持可点**，点了留在本页并提示（§9 第 6/7 条）；
 *  - 顶栏 `‹`、系统返回、返回手势走同一条拦截（§9 第 8 条）；
 *  - 保存必须防重入（§9 第 5 条）。
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TimetableEditScreen(
    timetableId: Long = 0L,
    mode: String = "create",
    name: String = "",
    onNavigate: (Any) -> Unit = {},
    onClose: () -> Unit = {},
    data: TimetableEditData = rememberTimetableEditData(),
) {
    var state by remember { mutableStateOf(TimetableEditState(loading = true)) }
    // D52：顶栏「保存」的失败抖动触发位。
    //
    // 为什么选这一页接线：顶栏抖动机制（`SecTopBar.actionFailed`）早就写好了，
    // 但课程编辑页那四个 `CourseSaveResult.Failure` 都被 `canSave` 前置拦掉了
    // （`!info.nameError && !whenState.weeksError && whenState.periodValid`），
    // 正常操作根本走不到 → 接了也等于不触发。
    //
    // 本页不同：`doSave` 里三条失败分支**都是在按钮可点之后**才判的，
    // 用户能真实撞上：
    //   ① 清空「时间表名称」→ 点保存 → "请填写时间表名称"
    //   ② 把某两节改成时间重叠 → 点保存 → 冲突提示
    //   ③ 写库异常 → "保存失败，请重试"
    // 三条都会让顶栏那个「保存」自己抖一下，比只看 toast 更直接
    // （toast 在底部、用户眼睛在顶部按钮上）。
    var saveFailedShake by remember { mutableStateOf(false) }
    LaunchedEffect(saveFailedShake) {
        if (saveFailedShake) {
            // 五段抖动合计 4×60 + 80 = 320ms，留 100ms 余量再复位
            kotlinx.coroutines.delay(420)
            saveFailedShake = false
        }
    }
    val scope = rememberCoroutineScope()
    var durationDraft by remember { mutableStateOf(CourseSecDefaults.DEFAULT_TIMETABLE_DURATION) }
    // 时间滚轮草稿：时 / 分
    var hourDraft by remember { mutableStateOf(8) }
    var minuteDraft by remember { mutableStateOf(0) }
    // D40：点冲突条后「第一处冲突行闪一下」的触发器（原项目 flashTick 同构）。
    // 用计数器而不是「直接调 animateTo」：clickable 的 onClick 不是 suspend 上下文。
    var conflictFlashTick by remember { mutableStateOf(0) }
    var conflictFlashIndex by remember { mutableStateOf(-1) }
    // D40 接线：冲突行的滚动定位锚点。
    //
    // 行在 `SecCard` 里用 `forEachIndexed` 渲染（不是 LazyColumn），节数最多几十行，
    // 所以直接为**每一行建一个 requester** 并存进 Map，而不是只建一个——
    // 只建一个的话，冲突点在「第 8 节」时锚点却挂在别的行上，滚过去是错的。
    //
    // key 用 index 而不是 row 对象：行内容（开始/结束时间）会随用户编辑变化，
    // 用对象做 key 每编辑一次就换一批 requester，正在进行的 bringIntoView 会被打断。
    val conflictRequesters = remember {
        mutableMapOf<Int, BringIntoViewRequester>()
    }
    fun requesterFor(index: Int): BringIntoViewRequester =
        conflictRequesters.getOrPut(index) { BringIntoViewRequester() }

    LaunchedEffect(timetableId, mode) {
        state = data.load(timetableId, mode, name)
        durationDraft = state.durationMin
    }

    fun markDirty(block: (TimetableEditState) -> TimetableEditState) {
        state = block(state).copy(dirty = true)
    }

    fun doSave() {
        if (state.saving) return // 防重入
        if (state.name.trim().isEmpty()) {
            // D52：三条失败分支都触发顶栏「保存」抖动
            saveFailedShake = true
            state = state.copy(toast = "请填写时间表名称")
            return
        }
        // 冲突时保存按钮仍可点，点了留在本页并提示（15 §4.7）
        if (state.hasConflict) {
            saveFailedShake = true
            state = state.copy(toast = TimetableEditRules.conflictToast(state.conflictIndices.size))
            return
        }
        state = state.copy(saving = true)
        scope.launch {
            val ok = runCatching { data.save(state, timetableId) }.getOrDefault(false)
            if (ok) {
                state = state.copy(saving = false, dirty = false)
                onClose()
            } else {
                saveFailedShake = true
                state = state.copy(saving = false, toast = "保存失败，请重试")
            }
        }
    }

    fun requestClose() {
        if (state.dirty) {
            state = state.copy(sheet = TimetableEditSheet.DiscardConfirm)
        } else {
            onClose()
        }
    }

    // D38：系统返回键 / 返回手势必须与顶栏 `‹` 走同一条拦截（15 §9 第 8 条）。
    // 修复前本页**没有 `BackHandler`**，手滑返回直接丢掉改了半屏的时间表。
    // 口径照原项目 `TimetableEditScreen.kt:116`：`enabled = true`，由 `requestClose()`
    // 自己判脏——无改动时它直接 `onClose()`，与系统默认出栈等价。
    androidx.activity.compose.BackHandler(enabled = true) { requestClose() }

    SecScaffold {
        SecTopBar(
            title = state.title,
            onBack = { requestClose() },
            actionText = "保存",
            actionEnabled = state.canSave,
            actionFailed = saveFailedShake,
            showDivider = true,
            onAction = { doSave() },
        )

        // 冲突汇总条（条件出现，把内容整体下推不覆盖表单）
        //
        // D40：补「点冲突条 → 滚到第一处冲突行 + 该行闪一下」
        // （原项目 `TimetableEditScreen.kt:598-607`，规格 `P-10:119`）。
        // 修复前这条**不可点**，用户看到「有 2 处时间冲突」却不知道是哪两行，
        // 只能自己一行行比对开始/结束时间。
        if (state.hasConflict) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(CONFLICT_BAR_HEIGHT)
                    .background(Tokens.Color.dangerSoft)
                    .clickable {
                        // 只在有冲突时才可点（已在外层 if 内），点一次 +1 → 触发第一处闪烁
                        state.conflictIndices.firstOrNull()?.let { firstIndex ->
                            conflictFlashTick += 1
                            conflictFlashIndex = firstIndex
                            // 滚到那一行。行已经在视口内时 bringIntoView 是空操作，
                            // 仍然照常闪烁——「已在视口内则只闪不滚」正是期望行为。
                            scope.launch {
                                conflictRequesters[firstIndex]?.bringIntoView()
                            }
                        }
                    }
                    .padding(horizontal = Tokens.Dim.space5),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "!", style = Tokens.Type.caption, color = Tokens.Color.danger)
                Spacer(Modifier.width(Tokens.Dim.space3))
                Text(
                    text = "有 ${state.conflictIndices.size} 处时间冲突",
                    style = Tokens.Type.caption,
                    color = Tokens.Color.danger,
                )
            }
        }

        Row(modifier = Modifier.weight(1f)) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space3),
                verticalArrangement = Arrangement.spacedBy(Tokens.Dim.gapCard),
            ) {
                // 卡 1 名称
                SecCard {
                    SecTextField(
                        label = "时间表名称",
                        value = state.name,
                        onValueChange = { v -> markDirty { it.copy(name = v) } },
                        placeholder = "未命名时间表",
                        maxLength = CourseSecDefaults.TIMETABLE_NAME_MAX,
                    )
                }

                // 卡 2 固定时长 + 每节课时长
                SecCard {
                    SecSwitchRow(
                        title = "固定上课时长",
                        desc = "修改每节课时长，后面的节次时间会自动跟随联动",
                        checked = state.fixedDuration,
                        onCheckedChange = { on ->
                            if (on) {
                                // 关 → 开：先弹重算确认
                                state = state.copy(sheet = TimetableEditSheet.RecalcConfirm)
                            } else {
                                // 开 → 关：保留当前全部时刻，不重算、不提示
                                markDirty { it.copy(fixedDuration = false) }
                            }
                        },
                    )
                    SecDivider(inset = Tokens.Dim.space0)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = Tokens.Dim.listrowMin)
                            // 固定时长关时该行不可点
                            .clickable(enabled = state.fixedDuration) {
                                durationDraft = state.durationMin
                                state = state.copy(sheet = TimetableEditSheet.DurationPicker)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "每节课时长",
                            style = Tokens.Type.bodyMedium,
                            color = if (state.fixedDuration) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "${state.durationMin} 分钟",
                            style = Tokens.Type.body,
                            color = if (state.fixedDuration) Tokens.Color.textSecondary else Tokens.Color.textDisabled,
                        )
                        Spacer(Modifier.width(Tokens.Dim.space2))
                        GlyphIcon(glyph = Glyph.ChevronRight, size = 16.dp, tint = Tokens.Color.iconSecondary, contentDescription = null)
                    }
                }

                // 24 小时制提示行
                Text(
                    text = "请注意是 24 小时制！",
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                    modifier = Modifier.padding(start = Tokens.Dim.space1),
                )

                // 卡 3 节次列表
                if (state.rows.isEmpty()) {
                    SecCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Tokens.Dim.space8),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "还没有节次",
                                style = Tokens.Type.body,
                                color = Tokens.Color.textTertiary,
                            )
                            Spacer(Modifier.height(Tokens.Dim.space4))
                            SecPrimaryButton(
                                text = "添加第 1 节",
                                onClick = {
                                    markDirty {
                                        it.copy(rows = listOf(TimetableEditRules.appendRow(emptyList(), it.durationMin)))
                                    }
                                },
                            )
                        }
                    }
                } else {
                    SecCard(padding = Tokens.Dim.space0) {
                        val conflicts = state.conflictIndices.toSet()
                        state.rows.forEachIndexed { index, row ->
                            if (index > 0) SecDivider()
                            PeriodRowView(
                                row = row,
                                fixedDuration = state.fixedDuration,
                                isConflict = index in conflicts,
                                // 只有被点中的那一行收到递增的 tick，其余行保持 0 不播
                                flashTick = if (index == conflictFlashIndex) conflictFlashTick else 0,
                                // 每一行都挂自己的 requester（供「点冲突条滚到该行」用）
                                requesterView = requesterFor(index),
                                onStartClick = {
                                    if (TimetableEditRules.startEditable(index, state.fixedDuration)) {
                                        val m = PeriodMath.parseMinutes(row.start) ?: CourseSecDefaults.DEFAULT_FIRST_START_MIN
                                        hourDraft = m / 60
                                        minuteDraft = m % 60
                                        state = state.copy(sheet = TimetableEditSheet.TimePicker(index, true))
                                    }
                                },
                                onEndClick = {
                                    if (TimetableEditRules.endEditable(state.fixedDuration)) {
                                        val m = PeriodMath.parseMinutes(row.end) ?: CourseSecDefaults.DEFAULT_FIRST_START_MIN
                                        hourDraft = m / 60
                                        minuteDraft = m % 60
                                        state = state.copy(sheet = TimetableEditSheet.TimePicker(index, false))
                                    }
                                },
                                onReadOnlyLongClick = {
                                    state = state.copy(toast = "已开启固定时长")
                                },
                                onDelete = {
                                    if (!state.canDeleteRow) {
                                        state = state.copy(toast = "至少保留一节课")
                                    } else {
                                        markDirty { s ->
                                            val next = TimetableEditRules.renumber(
                                                s.rows.filterIndexed { i, _ -> i != index },
                                            )
                                            // 固定时长开时以新第 1 节为基准重算（15 §9 第 13 条）
                                            s.copy(
                                                rows = if (s.fixedDuration) {
                                                    recalcFromFirst(next, s.durationMin)
                                                } else {
                                                    next
                                                },
                                            )
                                        }
                                    }
                                },
                            )
                        }
                        SecDivider()
                        // 添加一节：达 20 节时置灰（15 §4.11）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = Tokens.Dim.touchMin)
                                .clickable(enabled = state.canAddRow) {
                                    if (!state.canAddRow) {
                                        state = state.copy(toast = "最多 20 节课")
                                    } else {
                                        markDirty {
                                            it.copy(rows = TimetableEditRules.renumber(
                                                it.rows + TimetableEditRules.appendRow(it.rows, it.durationMin),
                                            ))
                                        }
                                    }
                                }
                                .padding(horizontal = Tokens.Dim.space5),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "+",
                                style = Tokens.Type.bodyMedium,
                                color = if (state.canAddRow) Tokens.Color.primary else Tokens.Color.textDisabled,
                            )
                            Spacer(Modifier.width(Tokens.Dim.space2))
                            Text(
                                text = "添加一节",
                                style = Tokens.Type.body,
                                color = if (state.canAddRow) Tokens.Color.primary else Tokens.Color.textDisabled,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(Tokens.Dim.space6))
            }
        }

        // 吸底说明条（15 §2.4）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(FOOTER_HEIGHT)
                .background(Tokens.Color.bgPage)
                .border(
                    width = Tokens.Dim.borderWidth,
                    color = Tokens.Color.divider,
                    shape = RoundedCornerShape(topStart = 0.dp, topEnd = 0.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = state.footerText,
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
            )
        }

        SecToast(
            text = state.toast,
            durationMs = 2200L,
            onDismiss = { state = state.copy(toast = null) },
        )
    }

    // ── 浮层 ────────────────────────────────────────────────────────────────

    when (val sheet = state.sheet) {
        TimetableEditSheet.None -> Unit

        TimetableEditSheet.DiscardConfirm -> {
            // 只有两枚按钮，不含「继续编辑」（15 §9 第 9 条）
            SecDialog(
                title = "放弃未保存的修改？",
                body = "你刚才填写的内容还没有保存。",
                leftText = "放弃修改",
                onLeft = {
                    state = state.copy(sheet = TimetableEditSheet.None, dirty = false)
                    onClose()
                },
                rightText = "保存并返回",
                onRight = {
                    state = state.copy(sheet = TimetableEditSheet.None)
                    doSave()
                },
                onDismiss = { state = state.copy(sheet = TimetableEditSheet.None) },
                danger = true,
            )
        }

        TimetableEditSheet.RecalcConfirm -> {
            SecDialog(
                title = "将按固定时长重算后续节次？",
                body = "开启后，第 2 节起的时间会按「第 1 节开始 + 每节时长」重新推算，" +
                    "当前手动设置的时间会被覆盖。",
                leftText = "取消",
                onLeft = { state = state.copy(sheet = TimetableEditSheet.None) },
                rightText = "开启",
                onRight = {
                    markDirty { s ->
                        s.copy(
                            fixedDuration = true,
                            rows = recalcFromFirst(s.rows, s.durationMin),
                        )
                    }
                    state = state.copy(sheet = TimetableEditSheet.None)
                },
                onDismiss = { state = state.copy(sheet = TimetableEditSheet.None) },
            )
        }

        TimetableEditSheet.DurationPicker -> {
            WheelSheet(
                title = "每节课时长",
                onCancel = { state = state.copy(sheet = TimetableEditSheet.None) },
                onConfirm = {
                    val clamped = durationDraft.coerceIn(CourseSecDefaults.DURATION_MIN, CourseSecDefaults.DURATION_MAX)
                    markDirty { s ->
                        s.copy(
                            durationMin = clamped,
                            // 按新时长重算全部节次（步长 = 时长 + 10 分钟）
                            rows = recalcFromFirst(s.rows, clamped),
                        )
                    }
                    state = state.copy(sheet = TimetableEditSheet.None)
                },
            ) {
                Column {
                    val options = (CourseSecDefaults.DURATION_MIN..CourseSecDefaults.DURATION_MAX)
                        .filter { (it - CourseSecDefaults.DURATION_MIN) % CourseSecDefaults.DURATION_STEP == 0 }
                    options.forEach { value ->
                        WheelOption(
                            text = "$value 分钟",
                            selected = value == durationDraft,
                            onClick = { durationDraft = value },
                        )
                    }
                }
            }
        }

        is TimetableEditSheet.TimePicker -> {
            WheelSheet(
                title = "第 ${sheet.rowIndex + 1} 节 · ${if (sheet.isStart) "开始时间" else "结束时间"}",
                onCancel = { state = state.copy(sheet = TimetableEditSheet.None) },
                onConfirm = {
                    val newTime = PeriodMath.formatMinutes(hourDraft * 60 + minuteDraft)
                    markDirty { s ->
                        val rows = s.rows.toMutableList()
                        val current = rows.getOrNull(sheet.rowIndex)
                        if (current != null) {
                            rows[sheet.rowIndex] = if (sheet.isStart) {
                                // 开始端：若新开始不早于原结束，按原时长把结束一起后推（15 §5）
                                val oldStart = PeriodMath.parseMinutes(current.start)
                                val oldEnd = PeriodMath.parseMinutes(current.end)
                                val span = if (oldStart != null && oldEnd != null && oldEnd > oldStart) {
                                    oldEnd - oldStart
                                } else {
                                    s.durationMin
                                }
                                val newStartMin = hourDraft * 60 + minuteDraft
                                current.copy(
                                    start = newTime,
                                    end = PeriodMath.formatMinutes(newStartMin + span),
                                )
                            } else {
                                current.copy(end = newTime)
                            }
                        }
                        // 改第 1 节开始且固定时长开时，按新起点重算全部节次
                        val next = rows.toList()
                        s.copy(
                            rows = if (s.fixedDuration && sheet.isStart && sheet.rowIndex == 0) {
                                recalcFromFirst(next, s.durationMin)
                            } else {
                                next
                            },
                        )
                    }
                    state = state.copy(sheet = TimetableEditSheet.None)
                },
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space5)) {
                    // 时 0…23
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "时", style = Tokens.Type.caption, color = Tokens.Color.textTertiary)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = Tokens.Dim.wheelViewportHeight)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            (0..23).forEach { h ->
                                WheelOption(
                                    text = h.toString().padStart(2, '0'),
                                    selected = h == hourDraft,
                                    onClick = { hourDraft = h },
                                )
                            }
                        }
                    }
                    // 分 0…59
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "分", style = Tokens.Type.caption, color = Tokens.Color.textTertiary)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = Tokens.Dim.wheelViewportHeight)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            (0..59).forEach { m ->
                                WheelOption(
                                    text = m.toString().padStart(2, '0'),
                                    selected = m == minuteDraft,
                                    onClick = { minuteDraft = m },
                                )
                            }
                        }
                    }
                }
            }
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

/** 一行节次：序号 + 开始胶囊 + → + 结束胶囊。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PeriodRowView(
    row: PeriodRowUi,
    fixedDuration: Boolean,
    isConflict: Boolean,
    onStartClick: () -> Unit,
    onEndClick: () -> Unit,
    onReadOnlyLongClick: () -> Unit,
    onDelete: () -> Unit,
    /**
     * 每点一次冲突条 +1，用来触发一次闪烁（D40，原项目 `TimetableEditScreen.kt:601-607`）。
     *
     * 原项目场景：点「有 N 处冲突」→ 滚到第一处冲突行 + 该行**闪一下**。
     * 修复前新工程连冲突条都不可点，用户看到「有 2 处时间冲突」却不知道是哪两行。
     *
     * 闪烁 = `dangerSoft` 底从 1 衰减到 0（`durationSlow` = 320ms），
     * 用 `Animatable` 而非 `AnimatedVisibility`：前者只改绘制、不动行高，列表不会跳。
     */
    flashTick: Int = 0,
    /**
     * 该行的滚动定位锚点（D40，原项目 `TimetableEditScreen.kt:608-615` 的 `requesterView`）。
     *
     * 点冲突条时对**第一处冲突行**的 requester 调 `bringIntoView()`，
     * 外层 `verticalScroll` 会把该行带进视口。
     */
    requesterView: BringIntoViewRequester? = null,
) {
    // 令牌必须先在组合上下文取成局部值（LaunchedEffect 协程体不是 @Composable 上下文）。
    val flashEase = Tokens.Motion.easeStandard
    val flashDuration = Tokens.Motion.durationSlowMs
    val flash = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(flashTick) {
        if (flashTick > 0) {
            flash.snapTo(1f)
            flash.animateTo(
                targetValue = 0f,
                animationSpec = tween(flashDuration, easing = flashEase),
            )
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PERIOD_ROW_HEIGHT)
            // D40：滚动定位锚点（原项目 :613-616）。整行作为 bringIntoView 的目标，
            // 这样滚到位后整行（序号+两个时间胶囊）都在视口内，不会只露出半截。
            .then(
                if (requesterView != null) {
                    Modifier.bringIntoViewRequester(requesterView)
                } else {
                    Modifier
                },
            )
            .background(
                when {
                    // 闪烁期间：dangerSoft 的 alpha 由 flash 驱动（覆盖在常驻冲突底色之上）
                    flash.value > 0f -> Tokens.Color.dangerSoft.copy(
                        alpha = flash.value.coerceIn(0f, 1f),
                    )
                    isConflict -> Tokens.Color.dangerSoft
                    else -> androidx.compose.ui.graphics.Color.Transparent
                },
            )
            .padding(horizontal = Tokens.Dim.space5),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "第 ${row.indexNum} 节",
            style = Tokens.Type.bodyMedium,
            color = Tokens.Color.textPrimary,
            modifier = Modifier.width(PERIOD_INDEX_WIDTH),
        )
        val startEditable = TimetableEditRules.startEditable(row.indexNum - 1, fixedDuration)
        val endEditable = TimetableEditRules.endEditable(fixedDuration)
        TimeCapsule(
            text = row.start,
            editable = startEditable,
            isConflict = isConflict,
            onClick = onStartClick,
            onLongClick = onReadOnlyLongClick,
        )
        Text(
            text = "→",
            style = Tokens.Type.caption,
            color = Tokens.Color.textTertiary,
            modifier = Modifier.width(ARROW_WIDTH),
        )
        TimeCapsule(
            text = row.end,
            editable = endEditable,
            isConflict = isConflict,
            onClick = onEndClick,
            onLongClick = onReadOnlyLongClick,
        )
        Spacer(Modifier.weight(1f))
        // 删除入口（真实实现用左滑；此处提供等价的显式删除并遵守「至少保留一节课」）
        Text(
            text = "删除",
            style = Tokens.Type.caption,
            color = Tokens.Color.danger,
            modifier = Modifier
                .clickable(onClick = onDelete)
                .padding(Tokens.Dim.space3),
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TimeCapsule(
    text: String,
    editable: Boolean,
    isConflict: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(TIME_CAPSULE_WIDTH)
            .heightIn(min = Tokens.Dim.capsuleHeight)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            // 只读不用半透明：透明底 + 三级色文字（15 §9 第 10 条）
            .background(if (editable) Tokens.Color.bgSubtle else androidx.compose.ui.graphics.Color.Transparent)
            .combinedClickable(
                // 点按可编辑 → 开滚轮；不可编辑 → 点按无反应（唯一反馈通道是长按）
                onClick = { if (editable) onClick() },
                onLongClick = { if (!editable) onLongClick() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = Tokens.Type.caption,
            color = when {
                isConflict -> Tokens.Color.danger
                editable -> Tokens.Color.textPrimary
                else -> Tokens.Color.textTertiary
            },
        )
    }
}

/** 滚轮底部面板：标题 + 内容 + 取消/确定。 */
@Composable
private fun WheelSheet(
    title: String,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = Tokens.Dim.radiusLg, topEnd = Tokens.Dim.radiusLg))
                    .background(Tokens.Color.bgSurface)
                    .padding(Tokens.Dim.space5),
            ) {
                Text(text = title, style = Tokens.Type.title, color = Tokens.Color.textPrimary)
                Spacer(Modifier.height(Tokens.Dim.space4))
                content()
                Spacer(Modifier.height(Tokens.Dim.space4))
                Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3)) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = Tokens.Dim.touchMin)
                            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                            .background(Tokens.Color.bgSubtle)
                            .clickable(onClick = onCancel),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "取消", style = Tokens.Type.bodyMedium, color = Tokens.Color.textSecondary)
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = Tokens.Dim.touchMin)
                            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                            .background(Tokens.Color.primary)
                            .clickable(onClick = onConfirm),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "确定", style = Tokens.Type.bodyMedium, color = Tokens.Color.onAccent)
                    }
                }
            }
        }
    }
}

@Composable
private fun WheelOption(text: String, selected: Boolean, onClick: () -> Unit) {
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

/**
 * 以第 1 节开始为基准，按「每节时长 + 10 分钟课间」重算全部节次。
 *
 * 步长必须是「时长 + 课间」，否则第 2 节紧贴第 1 节结束、课间被吃掉（15 §9 第 3 条）。
 */
private fun recalcFromFirst(rows: List<PeriodRowUi>, durationMin: Int): List<PeriodRowUi> {
    if (rows.isEmpty()) return rows
    val firstStart = PeriodMath.parseMinutes(rows.first().start) ?: CourseSecDefaults.DEFAULT_FIRST_START_MIN
    val slots = PeriodMath.rebuildFixed(
        firstStartMin = firstStart,
        durationMin = durationMin,
        breakMin = CourseSecDefaults.TIMETABLE_BREAK_FIXED,
        count = rows.size,
    )
    return rows.mapIndexed { index, row ->
        row.copy(start = slots[index].start, end = slots[index].end)
    }
}

private val CONFLICT_BAR_HEIGHT = 40.dp
private val FOOTER_HEIGHT = 44.dp
private val PERIOD_ROW_HEIGHT = 64.dp
private val PERIOD_INDEX_WIDTH = 64.dp
private val TIME_CAPSULE_WIDTH = 72.dp
private val ARROW_WIDTH = 12.dp
