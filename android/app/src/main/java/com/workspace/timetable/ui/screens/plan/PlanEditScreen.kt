package com.workspace.timetable.ui.screens.plan

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Course
import com.workspace.timetable.ui.tokens.Tokens
import java.time.LocalDate
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon

/**
 * 计划日程编辑页（`文档/21_计划编辑.md`，全库最长一份）。
 *
 * ============================================================================
 * 五个路由参数的消费情况（21 §5.8 / 02 §3 第 10a–10e 行 / 00 §8）
 * ============================================================================
 * | 参数 | 是否消费 | 依据 |
 * |---|---|---|
 * | `planId` | **消费**：> 0 进编辑态、回填规则与交付物、落库走覆盖 | 21 §5.8 |
 * | `occurrenceDate` | **消费**：非空进实例模式、作为例外行日期与拆分点；**空串＝没给** | 21 §5.8 / §9-5 |
 * | `ownerProjectId` | **消费**：新建且 > 0 时保存成功后挂进该工程（写关联表） | 21 §5.8 / 02 §3 第 10e 行 |
 * | `mode` | **不消费**：只收下不使用，编辑态只由 `planId` 决定 | 00 §8 |
 * | `anchorDate` | **不消费**：收下即弃 | 00 §8 |
 *
 * **「按农历重复」不做**（00 §8：无表结构支撑），频率只做公历五种。
 *
 * ============================================================================
 * 三条硬门禁（21 §1，违反任意一条即视为实现不成立）
 * ============================================================================
 * 1. 实例模式未选范围时不可保存：保存文字禁用色、表单整体 40% 透明、控件不可点
 * 2. 「全部实例」落库前必须二次确认，且正文条数**查库现数**
 * 3. 预览条禁止缺失：除「不重复」外每种频率都必须有一句人话预览
 */
@Composable
fun PlanEditScreen(
    planId: Long = 0L,
    mode: String = "create",
    occurrenceDate: String = "",
    anchorDate: String = "",
    ownerProjectId: Long = 0L,
    onClose: () -> Unit = {},
) {
    // ── 绑真库（一次性；重复组合只比对实例）──────────────────────────────
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    remember(appContext) { PlanData.bindFrom(appContext) }

    // mode / anchorDate 收下即弃：显式标注，避免「以后可能要用」的误读（00 §8）
    @Suppress("UNUSED_VARIABLE") val ignoredMode = mode
    @Suppress("UNUSED_VARIABLE") val ignoredAnchor = anchorDate

    val editMode = planId > 0L
    val instanceMode = occurrenceDate.isNotBlank() // 空串＝没给（21 §9-5）

    // ── 六个自治小状态（任务书「已知坑 ①」：单类参数 ≤40）──────────────────
    var text by remember { mutableStateOf(PlanTextState()) }
    var time by remember { mutableStateOf(PlanTimeState()) }
    var repeat by remember { mutableStateOf(PlanRepeatState()) }
    var deliv by remember { mutableStateOf(PlanDeliverableState()) }
    var remind by remember { mutableStateOf(PlanRemindState()) }
    var meta by remember {
        mutableStateOf(
            PlanMetaState(
                loading = true,
                editMode = editMode,
                instanceMode = instanceMode,
                occurrenceDate = occurrenceDate,
            ),
        )
    }

    val version = PlanData.version

    // ── 进入页面：读库回填或生成新建初值（21 §5.1 / §5.2）─────────────────
    LaunchedEffect(planId) {
        val today = LocalDate.now()
        val defaultDuration = readDefaultDuration()
        val defaultRepeat = readDefaultRepeat()
        val defaultAhead = readDefaultAhead()

        val row = if (editMode) PlanData.loadPlan(planId) else null
        if (row != null) {
            val startDate = PlanFmt.parseDate(row.startDate) ?: today
            val startMin = PlanFmt.parseHhmm(row.startTime) ?: 9 * 60
            text = PlanTextState(
                title = row.title,
                location = row.location,
                // 灰色只属于完成态，内容色必须是七色之一（21 §9-10）
                colorKey = Course.renderKey(row.colorKey)
                    .takeIf { Course.isContentKey(it) }
                    ?: PlanTextState.DEFAULT_COLOR_KEY,
                randomColor = false,
            )
            time = PlanTimeState(
                startDate = PlanFmt.formatDate(startDate),
                startTime = PlanFmt.hhmm(startMin),
                endEnabled = row.endDate.isNotBlank(),
                endDate = PlanFmt.parseDate(row.endDate)?.let { PlanFmt.formatDate(it) }
                    ?: PlanFmt.formatDate(startDate),
                // 结束时间＝开始时间加规则时长（不是读某个结束时间列，21 §5.2）
                endTime = PlanFmt.hhmm(startMin + row.durationMin),
            )
            repeat = PlanRepeatState(
                // 未知频率回落「每天」而不是「不重复」（21 §5.2 / §9-17）
                freq = if (PlanFmt.labelOfFreq(row.freq) != null) row.freq else PlanFmt.FREQ_DAILY,
                dayInterval = if (row.freq == PlanFmt.FREQ_DAILY) row.interval.coerceIn(1, 30) else 1,
                weekDays = PlanFmt.parseByDay(row.byDay).toSet(),
                monthInterval = if (row.freq == PlanFmt.FREQ_MONTHLY) row.interval.coerceIn(1, 24) else 1,
                monthDay = row.monthDay ?: startDate.dayOfMonth,
                // 缺日处理未知串回落「定到当月最后一天」（21 §5.2）
                missingDayPolicy = row.missingDayPolicy.takeIf {
                    it == PlanFmt.POLICY_LAST_DAY || it == PlanFmt.POLICY_SKIP
                } ?: PlanFmt.POLICY_LAST_DAY,
                yearMonth = row.yearMonth ?: startDate.monthValue,
                // 年重复的「日」借 monthDay 一列存（21 §3.4.1 / §9-2）
                yearDay = row.monthDay ?: startDate.dayOfMonth,
                yearInterval = if (row.freq == PlanFmt.FREQ_YEARLY) row.interval else 1,
            )
            remind = PlanRemindState(
                aheadMin = if (row.remindEnabled) row.remindAheadMin else -1,
                vibrate = row.remindVibrate,
                ring = row.remindRing,
                afterStart = row.afterStartPolicy.takeIf {
                    it in PlanRemindState.AFTER_VALUES
                } ?: PlanFmt.AFTER_VIBRATE_ONLY,
            )
            deliv = PlanDeliverableState(items = PlanData.deliverablesOf(OwnerType.PLAN, planId))
            meta = meta.copy(note = row.note, loading = false, dirty = false)
        } else {
            // 新建态初值（21 §5.2）
            val startMin = 9 * 60
            text = PlanTextState()
            time = PlanTimeState(
                startDate = PlanFmt.formatDate(today),
                startTime = PlanFmt.hhmm(startMin),
                endEnabled = true,
                endDate = PlanFmt.formatDate(today),
                endTime = PlanFmt.hhmm(startMin + defaultDuration),
            )
            repeat = PlanRepeatState(
                freq = defaultRepeat,
                monthDay = today.dayOfMonth,
                yearMonth = today.monthValue,
                yearDay = today.dayOfMonth,
            )
            remind = PlanRemindState(
                // 新建态「提醒开启」初值为假，默认提醒只决定选择器预选档（22 §5.6）
                aheadMin = defaultAhead,
                vibrate = true,
                ring = true,
                afterStart = PlanFmt.AFTER_VIBRATE_ONLY,
            )
            deliv = PlanDeliverableState()
            meta = meta.copy(note = "", loading = false, dirty = false)
        }
    }

    // 业务 Toast 2.5s 自动消失（21 §3.8 控件 52）
    LaunchedEffect(meta.toast) {
        if (meta.toast != null) {
            kotlinx.coroutines.delay(2_500)
            meta = meta.copy(toast = null)
        }
    }
    // 保存成功后出栈（21 §5.7.6）
    LaunchedEffect(meta.saved) {
        if (meta.saved) {
            meta = meta.copy(saved = false)
            onClose()
        }
    }

    // ── 派生（21 §4.3）──────────────────────────────────────────────────
    val blockReason = firstBlockReason(meta, text, repeat, time)
    val canSave = blockReason == null && !meta.loading && !meta.saving
    val previewText = PlanFmt.editPreview(
        freq = repeat.freq,
        interval = repeat.wireInterval,
        weekDays = repeat.weekDays.toList(),
        monthDay = repeat.monthDay,
        yearMonth = repeat.yearMonth,
        missingDayPolicy = repeat.missingDayPolicy,
        startHhmm = time.startTime,
        endHhmm = if (time.endEnabled) time.endTime else "",
        startDateText = time.startDate,
    )

    /** 任一表单写入：置「有改动」（21 §4.5）。 */
    fun touch(block: () -> Unit) {
        block()
        if (!meta.dirty) meta = meta.copy(dirty = true)
    }

    /**
     * 按范围落库（21 §5.7.5）。
     *
     * 五个分支逐个对应 §5.7.5 的表：
     *  - 实例·仅这一次 → 只写例外，`plan_rule` 一个字段都不动（§9-1）
     *  - 实例·此后全部 → 拆分系列（§9-6，不得与全部实例共用覆盖路径）
     *  - 实例·全部实例 → 先删全部例外再覆盖整行
     *  - 编集·整系列 → 覆盖原行
     *  - 新建 → 插一行
     */
    fun persist() {
        if (meta.saving) return
        meta = meta.copy(saving = true)
        try {
            val resolvedColor = if (text.randomColor) {
                // 随机色结算：取用得最少的色，并列按固定色序（21 §5.7.4）
                leastUsedColor()
            } else {
                Course.renderKey(text.colorKey).takeIf { Course.isContentKey(it) }
                    ?: PlanTextState.DEFAULT_COLOR_KEY
            }
            // 时长：结束开关打开取实际分钟数，≤0 按 60；关闭固定 60（21 §5.7.4）
            val duration = if (time.endEnabled) {
                val sm = PlanFmt.parseHhmm(time.startTime) ?: 0
                val em = PlanFmt.parseHhmm(time.endTime) ?: 0
                (em - sm).takeIf { it > 0 } ?: 60
            } else {
                60
            }
            val row = PlanRowModel(
                id = if (editMode) planId else 0L,
                title = text.title.trim(),
                colorKey = resolvedColor,
                freq = repeat.freq,
                interval = repeat.wireInterval,
                byDay = repeat.wireByDay,
                monthDay = repeat.wireMonthDay,
                yearMonth = repeat.wireYearMonth,
                missingDayPolicy = repeat.missingDayPolicy,
                startDate = time.startDate,
                startTime = time.startTime,
                endDate = if (time.endEnabled) time.endDate else "",
                durationMin = duration,
                location = text.location.trim(),
                note = meta.note.trim(),
                remindEnabled = remind.enabled,
                remindAheadMin = if (remind.enabled) remind.aheadMin else -1,
                remindVibrate = remind.vibrate,
                remindRing = remind.ring,
                afterStartPolicy = remind.afterStart,
                noRingAfterStart = false,
                deliverableCount = deliv.items.size,
                createdAt = System.currentTimeMillis(),
            )

            val targetId: Long = when {
                meta.instanceMode && meta.scope == PlanScope.THIS_ONLY -> {
                    if (editMode) {
                        PlanData.upsertPlanInstance(
                            planId = planId,
                            occurrenceDate = meta.occurrenceDate,
                            title = text.title.trim(),
                            startTime = time.startTime,
                            endTime = if (time.endEnabled) time.endTime else "",
                        )
                    }
                    planId
                }
                meta.instanceMode && meta.scope == PlanScope.THIS_AND_FUTURE -> {
                    if (!editMode) {
                        PlanData.insertPlan(row)
                    } else if (PlanFmt.parseDate(meta.occurrenceDate) == null) {
                        // 拆分点解析失败 → 降级为按整系列保存，用户的修改仍要落库（21 §5.7.5）
                        PlanData.updatePlan(row)
                        planId
                    } else {
                        PlanData.splitSeries(planId, meta.occurrenceDate, row)
                    }
                }
                meta.instanceMode && meta.scope == PlanScope.ALL -> {
                    PlanData.deletePlanInstances(planId)
                    PlanData.updatePlan(row)
                    planId
                }
                else -> {
                    if (editMode) {
                        PlanData.updatePlan(row)
                        planId
                    } else {
                        PlanData.insertPlan(row)
                    }
                }
            }

            // 交付物整组覆盖：只在整系列 / 新建 / 全部实例 / 此后全部分支写（21 §5.7.5）
            val writesDeliverables = !meta.instanceMode ||
                meta.scope == PlanScope.ALL ||
                meta.scope == PlanScope.THIS_AND_FUTURE
            if (writesDeliverables && targetId > 0L) {
                PlanData.replaceDeliverables(OwnerType.PLAN, targetId, deliv.items)
            }

            // 从工程页新建：挂进该工程（**要消费**的 ownerProjectId，02 §3 第 10e 行）
            if (!editMode && ownerProjectId > 0L && targetId > 0L) {
                PlanData.linkItem(ownerProjectId, ItemType.PLAN, targetId)
            }

            meta = meta.copy(saving = false, saved = true, dirty = false)
        } catch (e: Exception) {
            // 落库抛错：提示并留在本页，不清空用户输入（21 §7）
            meta = meta.copy(saving = false, toast = "保存失败，请重试")
        }
    }

    /** 保存四步（21 §5.7，顺序不可调换）。 */
    fun doSave() {
        // 步 1：可保存为假 → Toast 拦截原因，不落库
        val reason = firstBlockReason(meta, text, repeat, time)
        if (reason != null) {
            meta = meta.copy(toast = reason.message)
            return
        }
        // 步 2：实例模式 + 全部实例 → 先查库现数再弹二次确认（条数不得用内存计数顶替）
        if (meta.instanceMode && meta.scope == PlanScope.ALL) {
            val n = if (editMode) PlanData.planInstanceCount(planId) else 0
            meta = meta.copy(allScopeDialog = true, instanceCount = n)
            return
        }
        // 步 3 防重入在 persist 里；步 4 按范围落库
        persist()
    }

    // 返回键与 ✕ 走同一处理函数（21 §5.1 / §9-4）
    BackHandler(enabled = true) {
        if (meta.dirty) meta = meta.copy(discardDialog = true) else onClose()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage)
            .statusBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            // ── L1 顶栏两行（21 §2.4）───────────────────────────────────
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(TopbarRow1)
                    .padding(horizontal = Tokens.Dim.space3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlanRoundIcon(
                    glyph = Glyph.Close,
                    onClick = {
                        if (meta.dirty) meta = meta.copy(discardDialog = true) else onClose()
                    },
                )
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .clickable(enabled = canSave) { doSave() }
                        .padding(horizontal = Tokens.Dim.space3),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "保存",
                        style = Tokens.Type.bodyMedium,
                        color = if (canSave) Tokens.Color.primary else Tokens.Color.textDisabled,
                    )
                }
            }
            Text(
                text = if (editMode) "编辑计划" else "添加计划",
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(TopbarRow2)
                    .padding(horizontal = Tokens.Dim.space5),
            )

            // ── L2 范围提示条（仅实例模式、吸顶在顶栏下，21 §2.1 / §2.3）────
            if (meta.instanceMode) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Tokens.Color.primarySoft)
                        .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space3),
                    verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space2),
                ) {
                    Text(
                        text = "这次改动的范围",
                        style = Tokens.Type.caption,
                        color = Tokens.Color.textSecondary,
                    )
                    PlanSegmented(
                        labels = PlanScope.LABELS,
                        // 未选范围时选中索引必须是 -1 而不是 0（21 §2.3）
                        selectedIndex = meta.scope?.ordinal ?: -1,
                        enabled = !meta.loading,
                        onSelect = { index -> meta = meta.copy(scope = PlanScope.ofIndex(index)) },
                    )
                }
            }

            // ── L3 表单滚动区（六张卡）──────────────────────────────────
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = Tokens.Dim.space5,
                        end = Tokens.Dim.space5,
                        top = Tokens.Dim.space3,
                        bottom = Tokens.Dim.space8,
                    ),
                verticalArrangement = Arrangement.spacedBy(Tokens.Dim.gapCard),
            ) {
                // 实例模式未选范围：整片 40% 透明（21 §2.3 / §5.9）
                PlanDisabledBlock(enabled = meta.formEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.gapCard)) {
                        TitleCard(
                            text = text,
                            enabled = meta.formEnabled && !meta.loading,
                            showTitleError = meta.dirty && text.title.isBlank(),
                            onText = { next -> touch { text = next } },
                        )
                        TimeCard(
                            time = time,
                            enabled = meta.formEnabled && !meta.loading,
                            onTime = { next -> touch { time = next } },
                            onPick = { meta = meta.copy(picker = it) },
                        )
                        RepeatCard(
                            repeat = repeat,
                            enabled = meta.formEnabled && !meta.loading,
                            previewText = previewText,
                            onRepeat = { next -> touch { repeat = next } },
                            onPick = { meta = meta.copy(picker = it) },
                        )
                        DeliverableCard(
                            deliv = deliv,
                            enabled = meta.formEnabled && !meta.loading,
                            onDeliv = { next -> touch { deliv = next } },
                        )
                        RemindCard(
                            remind = remind,
                            enabled = meta.formEnabled && !meta.loading,
                            onRemind = { next -> touch { remind = next } },
                            onPickAhead = { meta = meta.copy(picker = PlanPicker.AHEAD) },
                        )
                        NoteCard(
                            note = meta.note,
                            enabled = meta.formEnabled && !meta.loading,
                            onNote = { next -> touch { meta = meta.copy(note = next) } },
                        )
                    }
                }
            }
        }

        // ── L4 九个弹层目标（21 §3.8，同一时刻只允许开一个）──────────────
        meta.picker?.let { picker ->
            PickerSheet(
                picker = picker,
                time = time,
                repeat = repeat,
                remind = remind,
                onDismiss = { meta = meta.copy(picker = null) },
                onDate = { which, date ->
                    touch {
                        time = when (which) {
                            PlanPicker.START_DATE -> {
                                // 改开始日期且结束日期早于新开始 → 结束日期同步（21 §5.3）
                                val end = PlanFmt.parseDate(time.endDate)
                                val newEnd = if (end == null || end.isBefore(date)) {
                                    PlanFmt.formatDate(date)
                                } else {
                                    time.endDate
                                }
                                time.copy(startDate = PlanFmt.formatDate(date), endDate = newEnd)
                            }
                            else -> time.copy(endDate = PlanFmt.formatDate(date))
                        }
                    }
                    meta = meta.copy(picker = null)
                },
                onTime = { which, minute ->
                    touch {
                        time = when (which) {
                            PlanPicker.START_TIME -> {
                                // 结束开关打开且结束不晚于新开始 → 结束顺延 1 小时（21 §5.3）
                                val endMin = PlanFmt.parseHhmm(time.endTime) ?: (minute + 60)
                                val newEnd = if (time.endEnabled && endMin <= minute) {
                                    PlanFmt.hhmm(minute + 60)
                                } else {
                                    time.endTime
                                }
                                time.copy(startTime = PlanFmt.hhmm(minute), endTime = newEnd)
                            }
                            else -> time.copy(endTime = PlanFmt.hhmm(minute))
                        }
                    }
                    meta = meta.copy(picker = null)
                },
                onInterval = { value ->
                    touch {
                        repeat = if (repeat.freq == PlanFmt.FREQ_DAILY) {
                            repeat.copy(dayInterval = value.coerceIn(1, 30))
                        } else {
                            repeat.copy(monthInterval = value.coerceIn(1, 30))
                        }
                    }
                    meta = meta.copy(picker = null)
                },
                onMonthDay = { value ->
                    touch { repeat = repeat.copy(monthDay = value.coerceIn(1, 31)) }
                    meta = meta.copy(picker = null)
                },
                onYearMonth = { value ->
                    touch { repeat = repeat.copy(yearMonth = value.coerceIn(1, 12)) }
                    meta = meta.copy(picker = null)
                },
                onYearDay = { value ->
                    touch { repeat = repeat.copy(yearDay = value.coerceIn(1, 31)) }
                    meta = meta.copy(picker = null)
                },
                onAhead = { value ->
                    // 选「不提醒」即关提醒；选其余档自动开（21 §3.6 控件 35）
                    touch { remind = remind.copy(aheadMin = value) }
                    meta = meta.copy(picker = null)
                },
            )
        }

        // 交付物添加对话框（21 §3.8 控件 30–33）
        deliv.dialogType?.let { dtype ->
            AddDeliverableDialog(
                dialogType = dtype,
                title = deliv.dialogTitle,
                onTitle = { deliv = deliv.copy(dialogTitle = it.take(DeliverableTitleMax)) },
                onType = { deliv = deliv.copy(dialogType = it) },
                onCancel = { deliv = deliv.copy(dialogType = null, dialogTitle = "") },
                onConfirm = {
                    val draft = DeliverableModel(
                        id = nextDraftId(deliv.items),
                        title = deliv.dialogTitle.trim(),
                        type = deliv.dialogType ?: PlanFmt.DELIVERABLE_START,
                        done = false,
                        createdAt = System.currentTimeMillis(),
                    )
                    touch {
                        deliv = deliv.copy(
                            items = deliv.items + draft,
                            dialogType = null,
                            dialogTitle = "",
                        )
                    }
                },
            )
        }

        // 放弃未保存的修改（21 §3.8 控件 51，两枚按钮）
        if (meta.discardDialog) {
            PlanConfirmDialog(
                title = "放弃未保存的修改？",
                body = "你刚才填写的内容还没有保存。",
                confirmText = "放弃修改",
                cancelText = "保存并返回",
                danger = true,
                confirmEnabled = canSave,
                onCancel = {
                    // 「保存并返回」不可保存时禁用（21 §5.1）
                    if (canSave) {
                        meta = meta.copy(discardDialog = false)
                        doSave()
                    }
                },
                onConfirm = {
                    meta = meta.copy(discardDialog = false)
                    onClose()
                },
            )
        }

        // 全部实例二次确认（21 §3.8 控件 50 / §5.7.2 正文三态）
        if (meta.allScopeDialog) {
            val count = meta.instanceCount
            PlanConfirmDialog(
                title = "将修改整个系列",
                body = when {
                    count == null -> "正在统计已单独修改的实例…"
                    count == 0 -> "该系列没有单独修改过的实例。"
                    else -> "这会覆盖 $count 个已单独修改的实例，且不可撤销。"
                },
                confirmText = "继续",
                danger = true,
                onCancel = { meta = meta.copy(allScopeDialog = false, instanceCount = null) },
                onConfirm = {
                    meta = meta.copy(allScopeDialog = false)
                    persist()
                },
            )
        }

        meta.toast?.let { message ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = Tokens.Dim.space6),
            ) {
                PlanToast(text = message)
            }
        }
    }
}

// ────────────────────────────────────────────────────────────── 六张卡

/** 卡 1：标题 / 地点 / 颜色（21 §3.2）。 */
@Composable
private fun TitleCard(
    text: PlanTextState,
    enabled: Boolean,
    showTitleError: Boolean,
    onText: (PlanTextState) -> Unit,
) {
    PlanCard {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4)) {
            PlanTextField(
                value = text.title,
                placeholder = "要做什么",
                onValueChange = { onText(text.copy(title = it.take(PlanTextState.TITLE_MAX))) },
                maxLength = PlanTextState.TITLE_MAX,
                imeAction = ImeAction.Next,
                isError = showTitleError,
                enabled = enabled,
            )
            if (showTitleError) {
                Text(text = "请填写标题", style = Tokens.Type.caption, color = Tokens.Color.danger)
            }
            // 地点行两态（21 §5.5）：显示态「选填」，输入态就地输入
            if (text.locationEditing) {
                PlanTextField(
                    value = text.location,
                    placeholder = "地点（选填）",
                    onValueChange = { onText(text.copy(location = it.take(PlanTextState.LOCATION_MAX))) },
                    maxLength = PlanTextState.LOCATION_MAX,
                    imeAction = ImeAction.Done,
                    enabled = enabled,
                )
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = Tokens.Dim.touchMin)
                        .clickable(enabled = enabled) {
                            // 进入输入态时复位「已获得过焦点」标记（21 §5.5）
                            onText(text.copy(locationEditing = true, locationEverFocused = false))
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = text.location.ifBlank { "选填" },
                        style = Tokens.Type.body,
                        color = if (text.location.isBlank()) {
                            Tokens.Color.textTertiary
                        } else {
                            Tokens.Color.textPrimary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // 颜色九格（随机档 + 七色，互斥）
            PlanColorRow(
                colorKey = text.colorKey,
                randomSelected = text.randomColor,
                enabled = enabled,
                onRandom = { onText(text.copy(randomColor = true)) },
                onPick = { key -> onText(text.copy(colorKey = key, randomColor = false)) },
            )
        }
    }
}

/** 卡 2：日期时间（21 §3.3）。 */
@Composable
private fun TimeCard(
    time: PlanTimeState,
    enabled: Boolean,
    onTime: (PlanTimeState) -> Unit,
    onPick: (PlanPicker) -> Unit,
) {
    PlanCard {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "开始", style = Tokens.Type.body, color = Tokens.Color.textSecondary)
                PlanChip(
                    text = dateChipText(time.startDate),
                    selected = false,
                    enabled = enabled,
                    onClick = { onPick(PlanPicker.START_DATE) },
                )
                PlanChip(
                    text = time.startTime,
                    selected = false,
                    enabled = enabled,
                    onClick = { onPick(PlanPicker.START_TIME) },
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "结束", style = Tokens.Type.body, color = Tokens.Color.textSecondary)
                if (time.endEnabled) {
                    PlanChip(
                        text = dateChipText(time.endDate),
                        selected = false,
                        enabled = enabled,
                        onClick = { onPick(PlanPicker.END_DATE) },
                    )
                    PlanChip(
                        text = time.endTime,
                        selected = false,
                        enabled = enabled,
                        onClick = { onPick(PlanPicker.END_TIME) },
                    )
                } else {
                    // 开关关闭时用「不设结束」占位替代两个胶囊（21 §3.3 控件 14）
                    Text(text = "不设结束", style = Tokens.Type.body, color = Tokens.Color.textDisabled)
                }
                Spacer(Modifier.weight(1f))
                PlanSwitch(
                    checked = time.endEnabled,
                    enabled = enabled,
                    onCheckedChange = { on ->
                        // 打开时把结束时间设为开始时间加 1 小时；关闭时截止日不再落库
                        val sm = PlanFmt.parseHhmm(time.startTime) ?: 0
                        onTime(
                            time.copy(
                                endEnabled = on,
                                endTime = if (on) PlanFmt.hhmm(sm + 60) else time.endTime,
                            ),
                        )
                    },
                )
            }
            // 时间倒挂：只提示并拦保存，不改写用户所填值（21 §3.3 / §7）
            if (time.inverted) {
                Text(
                    text = "结束时间必须晚于开始时间",
                    style = Tokens.Type.caption,
                    color = Tokens.Color.danger,
                )
            }
        }
    }
}

/**
 * 卡 3：重复（21 §3.4）。
 *
 * 子规则区按频率**互斥替换**（21 §9-24）；切频率不清值，五种频率的子参数各自记住（§9-19）。
 */
@Composable
private fun RepeatCard(
    repeat: PlanRepeatState,
    enabled: Boolean,
    previewText: String,
    onRepeat: (PlanRepeatState) -> Unit,
    onPick: (PlanPicker) -> Unit,
) {
    PlanCard {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space3)) {
            // 频率五段：段数上限显式放开到 5（21 §3.4 控件 17）
            PlanSegmented(
                labels = PlanFmt.FREQ_TEXTS,
                selectedIndex = PlanFmt.FREQ_LABELS.indexOfFirst { it.first == repeat.freq },
                enabled = enabled,
                onSelect = { index ->
                    PlanFmt.FREQ_LABELS.getOrNull(index)?.let { wire ->
                        onRepeat(repeat.copy(freq = wire.first))
                    }
                },
            )

            when (repeat.freq) {
                // 不重复：子规则区整段不渲染，连间距一起省掉（21 §9-23）
                PlanFmt.FREQ_NONE -> Unit
                PlanFmt.FREQ_DAILY -> {
                    PlanLabelChipRow(
                        label = "每隔",
                        chipText = "${repeat.dayInterval} 天",
                        enabled = enabled,
                        onClick = { onPick(PlanPicker.INTERVAL) },
                    )
                }
                PlanFmt.FREQ_WEEKLY -> {
                    PlanWeekdaySelector(
                        selected = repeat.weekDays,
                        enabled = enabled,
                        onToggle = { day ->
                            val next = repeat.weekDays.toMutableSet()
                            if (!next.add(day)) next.remove(day)
                            onRepeat(repeat.copy(weekDays = next))
                        },
                    )
                }
                PlanFmt.FREQ_MONTHLY -> {
                    PlanLabelChipRow(
                        label = "频率",
                        chipText = if (repeat.monthInterval <= 1) {
                            "每月"
                        } else {
                            "每隔 ${repeat.monthInterval} 月"
                        },
                        enabled = enabled,
                        onClick = { onPick(PlanPicker.INTERVAL) },
                    )
                    PlanLabelChipRow(
                        label = "第",
                        chipText = "${repeat.monthDay} 日",
                        enabled = enabled,
                        onClick = { onPick(PlanPicker.MONTH_DAY) },
                    )
                    // 缺日处理只在所选日 > 28 时出现（21 §3.4 控件 22 / §7）
                    if (repeat.missingDayVisible) {
                        RadioLine(
                            text = "定到当月最后一天",
                            selected = repeat.missingDayPolicy == PlanFmt.POLICY_LAST_DAY,
                            enabled = enabled,
                            onClick = {
                                onRepeat(repeat.copy(missingDayPolicy = PlanFmt.POLICY_LAST_DAY))
                            },
                        )
                        RadioLine(
                            text = "严格跳过该月",
                            selected = repeat.missingDayPolicy == PlanFmt.POLICY_SKIP,
                            enabled = enabled,
                            onClick = { onRepeat(repeat.copy(missingDayPolicy = PlanFmt.POLICY_SKIP)) },
                        )
                    }
                }
                PlanFmt.FREQ_YEARLY -> {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = "每年", style = Tokens.Type.body, color = Tokens.Color.textPrimary)
                        PlanChip(
                            text = "${repeat.yearMonth} 月",
                            selected = false,
                            enabled = enabled,
                            onClick = { onPick(PlanPicker.YEAR_MONTH) },
                        )
                        PlanChip(
                            text = "${repeat.yearDay} 日",
                            selected = false,
                            enabled = enabled,
                            onClick = { onPick(PlanPicker.YEAR_DAY) },
                        )
                    }
                }
                else -> Unit
            }

            // 预览条：不重复时整段不渲染（21 §3.4 控件 25 / §9-23）
            if (repeat.previewVisible) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = PreviewMinHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .background(Tokens.Color.bgSubtle)
                        .padding(Tokens.Dim.space3),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    // 每周未选天时预览条转危险色（21 §5.9）
                    Text(
                        text = if (repeat.weekEmpty) PlanFmt.WEEK_EMPTY_HINT else previewText,
                        style = Tokens.Type.caption,
                        color = if (repeat.weekEmpty) Tokens.Color.danger else Tokens.Color.textSecondary,
                    )
                }
            }
        }
    }
}

/** 圆圈单选行（21 §3.4 控件 22 缺日处理两档）。 */
@Composable
private fun RadioLine(text: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
    ) {
        Box(
            Modifier
                .width(RadioDot)
                .height(RadioDot)
                .clip(CircleShape)
                .background(if (selected) Tokens.Color.primary else Tokens.Color.bgSubtle),
        )
        Text(
            text = text,
            style = Tokens.Type.body,
            color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
        )
    }
}

/** 卡 4：交付物（21 §3.5）。两组各自独立计数、各自一枚「⊕ 添加」。 */
@Composable
private fun DeliverableCard(
    deliv: PlanDeliverableState,
    enabled: Boolean,
    onDeliv: (PlanDeliverableState) -> Unit,
) {
    PlanCard(verticalPadding = Tokens.Dim.space3) {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space2)) {
            DeliverableGroup(
                title = "开始交付物",
                subtitle = "事件开始前要准备好",
                items = deliv.startItems,
                enabled = enabled,
                onToggle = { id ->
                    onDeliv(
                        deliv.copy(
                            items = deliv.items.map {
                                if (it.id == id) it.copy(done = !it.done) else it
                            },
                        ),
                    )
                },
                onDelete = { id -> onDeliv(deliv.copy(items = deliv.items.filterNot { it.id == id })) },
                onAdd = {
                    onDeliv(deliv.copy(dialogType = PlanFmt.DELIVERABLE_START, dialogTitle = ""))
                },
            )
            // 两组之间一条通栏分割线（21 §2.2 卡 4）
            PlanFullDivider()
            DeliverableGroup(
                title = "结束交付物",
                subtitle = "结束后要交的东西",
                items = deliv.endItems,
                enabled = enabled,
                onToggle = { id ->
                    onDeliv(
                        deliv.copy(
                            items = deliv.items.map {
                                if (it.id == id) it.copy(done = !it.done) else it
                            },
                        ),
                    )
                },
                onDelete = { id -> onDeliv(deliv.copy(items = deliv.items.filterNot { it.id == id })) },
                onAdd = { onDeliv(deliv.copy(dialogType = PlanFmt.DELIVERABLE_END, dialogTitle = "")) },
            )
        }
    }
}

@Composable
private fun DeliverableGroup(
    title: String,
    subtitle: String,
    items: List<DeliverableModel>,
    enabled: Boolean,
    onToggle: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onAdd: () -> Unit,
) {
    Column {
        Text(text = title, style = Tokens.Type.bodyMedium, color = Tokens.Color.textPrimary)
        Text(text = subtitle, style = Tokens.Type.caption, color = Tokens.Color.textTertiary)
        items.forEach { item ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.todolineHeight)
                    .clickable(enabled = enabled) { onToggle(item.id) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
            ) {
                Box(
                    Modifier
                        .width(Tokens.Dim.checkboxSize)
                        .height(Tokens.Dim.checkboxSize)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                        .background(if (item.done) Tokens.Color.primary else Tokens.Color.bgSubtle),
                    contentAlignment = Alignment.Center,
                ) {
                    if (item.done) {
                        GlyphIcon(
                            glyph = Glyph.Check,
                            size = Tokens.Dim.iconSm,
                            tint = Tokens.Color.onAccent,
                            contentDescription = null,
                        )
                    }
                }
                Text(
                    text = item.title,
                    style = Tokens.Type.body,
                    color = if (item.done) Tokens.Color.textTertiary else Tokens.Color.textPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 左滑删除属 ui/common 缺口；此处给等价的显式删除入口（见回报）
                Text(
                    text = "删除",
                    style = Tokens.Type.caption,
                    color = if (enabled) Tokens.Color.danger else Tokens.Color.textDisabled,
                    modifier = Modifier
                        .heightIn(min = Tokens.Dim.touchMin)
                        .clickable(enabled = enabled) { onDelete(item.id) }
                        .padding(horizontal = Tokens.Dim.space2),
                )
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.touchMin)
                .clickable(enabled = enabled, onClick = onAdd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space1),
        ) {
            // 「⊕」是字符，字形/粗细随系统字体变；改用矢量 `Glyph.Plus`（16dp，与正文同高）。
            GlyphIcon(
                glyph = Glyph.Plus,
                size = Tokens.Dim.iconSm,
                tint = if (enabled) Tokens.Color.primary else Tokens.Color.textDisabled,
                contentDescription = null,
            )
            Text(
                text = "添加",
                style = Tokens.Type.body,
                color = if (enabled) Tokens.Color.primary else Tokens.Color.textDisabled,
            )
        }
    }
}

/** 卡 5：提醒（21 §3.6）。「不提醒」时后三行置灰但**不塌陷**（21 §9-22）。 */
@Composable
private fun RemindCard(
    remind: PlanRemindState,
    enabled: Boolean,
    onRemind: (PlanRemindState) -> Unit,
    onPickAhead: () -> Unit,
) {
    PlanCard(verticalPadding = Tokens.Dim.space3) {
        Column {
            // 提前行**永远可点**，即使当前为「不提醒」（21 §3.6 控件 34 / §9-22）
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.listrowMin)
                    .clickable(enabled = enabled, onClick = onPickAhead),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "提前",
                    style = Tokens.Type.body,
                    color = Tokens.Color.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Text(text = remind.aheadLabel, style = Tokens.Type.body, color = Tokens.Color.textSecondary)
                GlyphIcon(glyph = Glyph.ChevronRight, tint = Tokens.Color.iconSecondary, contentDescription = null)
            }
            PlanDivider(inset = Tokens.Dim.space5)
            SwitchRow(
                title = "震动提醒",
                hint = remind.vibrateHint,
                checked = remind.vibrate,
                enabled = enabled && remind.enabled,
                onChecked = { onRemind(remind.copy(vibrate = it)) },
            )
            PlanDivider(inset = Tokens.Dim.space5)
            SwitchRow(
                title = "闹铃提醒",
                hint = remind.ringHint,
                checked = remind.ring,
                enabled = enabled && remind.enabled,
                onChecked = { onRemind(remind.copy(ring = it)) },
            )
            PlanDivider(inset = Tokens.Dim.space5)
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.listrowMin),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "开始后",
                    style = Tokens.Type.body,
                    color = Tokens.Color.textPrimary,
                    modifier = Modifier.width(AfterLabelWidth),
                )
                Box(Modifier.weight(1f)) {
                    PlanSegmented(
                        labels = PlanRemindState.AFTER_LABELS,
                        selectedIndex = PlanRemindState.AFTER_VALUES.indexOf(remind.afterStart),
                        enabled = enabled && remind.enabled,
                        onSelect = { index ->
                            PlanRemindState.AFTER_VALUES.getOrNull(index)?.let {
                                onRemind(remind.copy(afterStart = it))
                            }
                        },
                    )
                }
            }
            // 双渠道全关提示：只提示，不拦保存（21 §3.6 控件 39 / §7）
            if (remind.bothChannelsOff) {
                Text(
                    text = "两个提醒渠道都关着，到点不会有任何提醒",
                    style = Tokens.Type.caption,
                    color = Tokens.Color.warning,
                    modifier = Modifier.padding(vertical = Tokens.Dim.space2),
                )
            }
        }
    }
}

/** 标题 + 副说明 + 开关（21 §3.6 控件 36/37，行高最小 72dp）。 */
@Composable
private fun SwitchRow(
    title: String,
    hint: String,
    checked: Boolean,
    enabled: Boolean,
    onChecked: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowHeight2line),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = Tokens.Type.body,
                color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
            )
            Text(text = hint, style = Tokens.Type.captionXs, color = Tokens.Color.textTertiary)
        }
        PlanSwitch(checked = checked, enabled = enabled, onCheckedChange = onChecked)
    }
}

/** 卡 6：备注（21 §3.7，多行最小高 96dp）。 */
@Composable
private fun NoteCard(note: String, enabled: Boolean, onNote: (String) -> Unit) {
    PlanCard {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space2)) {
            Text(text = "备注", style = Tokens.Type.caption, color = Tokens.Color.textTertiary)
            PlanTextField(
                value = note,
                placeholder = "补充说明（选填）",
                onValueChange = { onNote(it.take(PlanTextState.NOTE_MAX)) },
                maxLength = PlanTextState.NOTE_MAX,
                enabled = enabled,
                multiline = true,
            )
        }
    }
}

// ────────────────────────────────────────────────────────────── 工具

/** 日期胶囊文案「月/日 周X」；开始与结束必须同一个格式化函数（21 §3.3）。 */
private fun dateChipText(iso: String): String =
    PlanFmt.parseDate(iso)?.let { PlanFmt.monthDayWeek(it) } ?: iso

/**
 * 拦截原因（21 §5.7.1 优先级从上到下，只取第一条）。
 *
 * 顺序：范围未选 → 标题空 → 每周未选天 → 时间倒挂。
 */
private fun firstBlockReason(
    meta: PlanMetaState,
    text: PlanTextState,
    repeat: PlanRepeatState,
    time: PlanTimeState,
): PlanBlockReason? = when {
    meta.instanceMode && meta.scope == null -> PlanBlockReason.SCOPE_MISSING
    text.title.isBlank() -> PlanBlockReason.TITLE_EMPTY
    repeat.weekEmpty -> PlanBlockReason.WEEK_EMPTY
    time.inverted -> PlanBlockReason.TIME_INVERTED
    else -> null
}

/** 新建态默认时长：只接受 30/60/90/120，读到其它值一律按 60（21 §5.2 / 22 §8-3）。 */
private fun readDefaultDuration(): Int {
    val raw = PlanData.getSetting(PlanKeys.DEFAULT_DURATION)?.toIntOrNull()
    return if (raw != null && raw in DefaultDurations) raw else 60
}

/** 新建态默认重复：四档（不含「每年」）；读到未知串回落「不重复」（21 §5.2）。 */
private fun readDefaultRepeat(): String {
    val raw = PlanData.getSetting(PlanKeys.DEFAULT_REPEAT)
    return if (raw != null && raw in DefaultRepeats) raw else PlanFmt.FREQ_NONE
}

/**
 * 新建态默认提醒提前量。
 *
 * 22 §9-26：三处必须同值，以出厂默认 **15** 为准（源码里那份 10 的旧兜底不采用）。
 */
private fun readDefaultAhead(): Int {
    val raw = PlanData.getSetting(PlanKeys.DEFAULT_REMIND_AHEAD)?.toIntOrNull()
    return if (raw != null && raw in PlanRemindState.AHEAD_VALUES.filter { it >= 0 }) raw else 15
}

/** 新增交付物草稿的临时 id：取现有最大值 + 1，避免与已落库行冲突。 */
private fun nextDraftId(items: List<DeliverableModel>): Long =
    (items.maxOfOrNull { it.id } ?: 0L) + 1L

// 21 §2.1 与 §3.4 明确的两行顶栏高度与预览条最小高（令牌表无独立项，按文档值）
private val TopbarRow1 = 64.dp
private val TopbarRow2 = 40.dp
private val PreviewMinHeight = 44.dp
private val RadioDot = 20.dp
private val AfterLabelWidth = 56.dp

private const val DeliverableTitleMax = 40

private val DefaultDurations = setOf(30, 60, 90, 120)

private val DefaultRepeats = setOf(
    PlanFmt.FREQ_NONE,
    PlanFmt.FREQ_DAILY,
    PlanFmt.FREQ_WEEKLY,
    PlanFmt.FREQ_MONTHLY,
)
