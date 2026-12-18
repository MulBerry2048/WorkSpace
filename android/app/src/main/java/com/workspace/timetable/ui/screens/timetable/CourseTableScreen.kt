package com.workspace.timetable.ui.screens.timetable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.workspace.timetable.domain.course.CourseDragLanding
import com.workspace.timetable.ui.common.EmptyState
import com.workspace.timetable.ui.common.ErrorState
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.SnackBar
import com.workspace.timetable.ui.common.TopBarAction
import com.workspace.timetable.ui.common.WorkspaceHomeTopBar
import com.workspace.timetable.ui.screens.timetable.model.CourseBlock
import com.workspace.timetable.ui.screens.timetable.model.PageUiState
import com.workspace.timetable.ui.screens.timetable.render.OverflowBanner
import com.workspace.timetable.ui.screens.timetable.sheet.CourseDetailSheet
import com.workspace.timetable.ui.screens.timetable.sheet.DeleteConfirmDialog
import com.workspace.timetable.ui.screens.timetable.sheet.DiscardNoteDialog
import com.workspace.timetable.ui.screens.timetable.sheet.DragChoiceSheet
import com.workspace.timetable.ui.screens.timetable.state.BindCourseTableData
import com.workspace.timetable.ui.screens.timetable.state.rememberCourseTableState
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.launch
import com.workspace.timetable.ui.tokens.runtimeDims
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import com.workspace.timetable.ui.screens.course.uikit.SecDialog
import androidx.compose.material3.Text

/**
 * 课表页主入口（`CourseTableRoute`，主标签页，10/11/12 三份文档）。
 *
 * 入口签名由 eng-g-nav 接线约定固定：
 * `CourseTableScreen(courseId, weekNumber, onNavigate, resetSignal)`
 *
 * @param courseId 进来后要**定位并高亮**的课程 id；**0 = 不定位**（02 §3）。
 *   一次性参数：消费后必须清除，否则下次复用该目的地会重放上次的高亮（10 §8.1）。
 * @param weekNumber 进来后要**跳到第几周**；**0 = 用当前周**（02 §3）。
 *   同样是一次性参数。
 * @param onNavigate 页面级跳转回调。收 `Any`（将来传 eng-g-nav 的路由对象）。
 *   **本文件不 import 任何 Routes 类型**，也不自定义路由类。
 * @param resetSignal 底栏点击「已选中」页签时递增。用途只有「网格滚回顶部」，
 *   **不改周次、不改日期**（10 §2.9 最后一行）。
 */
@Composable
fun CourseTableScreen(
    courseId: Long = 0L,
    weekNumber: Int = 0,
    onNavigate: (Any) -> Unit = {},
    resetSignal: Int = 0,
) {
    val state = rememberCourseTableState()
    val dims = runtimeDims
    val context = androidx.compose.ui.platform.LocalContext.current
    val dataSource = remember(context) {
        com.workspace.timetable.ui.screens.timetable.state.CourseTableDataSourceHolder.of(context)
    }
    val scope = rememberCoroutineScope()

    // ── 数据装载（10 §4 / 12 §5）──────────────────────────────────────
    // `BindCourseTableData` 内部用 LaunchedEffect 按 `syncBaseWeek` 取数并调
    // `state.applyLoaded(...)`；这是页面上**唯一**的数据入口。
    BindCourseTableData(state = state, dataSource = dataSource)

    // ── 一次性路由参数消费（10 §8.1 / 12 §5）───────────────────────────
    // `weekNumber` > 0 跳到该周；`courseId` > 0 定位并高亮。
    // 两个都是一次性参数：读一次就清，否则复用目的地会重放上次的高亮。
    LaunchedEffect(courseId, weekNumber) {
        if (weekNumber > 0) state.jumpToWeek(weekNumber)
        if (courseId > 0L) state.highlightCourse(courseId)
        state.consumeRouteParams()
    }
    // 底栏再点当前页签 → 滚回顶部（不改周次、不改日期）
    LaunchedEffect(resetSignal) {
        if (resetSignal > 0) state.scrollToTop()
    }
    // 当前时间红线每分钟重定位（10 §2.8 第 9 层）；不触发数据重载
    LaunchedEffect(Unit) {
        while (true) {
            state.refreshNow()
            kotlinx.coroutines.delay(60_000L)
        }
    }
    // ── 底部提示条 2 秒后自动消失（「已删除」「已调整本周」都走这条）──
    // D34：可撤销的调课提示走 [UNDO_WINDOW_MS]（5 秒，05 §9.2 可撤销类）；
    // 其余（删除、落点非法）仍按 2 秒（10 §5.1 详情操作提示档）。
    LaunchedEffect(state.toastText, state.undoableReschedule) {
        if (state.toastText != null) {
            kotlinx.coroutines.delay(
                if (state.undoableReschedule != null) UNDO_WINDOW_MS else TOAST_DURATION_MS,
            )
            // 撤销窗口到点：先撤掉按钮（避免点到已失效的撤销），再清提示条
            if (state.undoableReschedule != null) state.clearUndoableReschedule()
            state.clearToast()
        }
    }

    // 返回键分流：浮层 → 删除确认 → 放弃修改确认，逐个先关（12 §3.3）。
    // 浮层**不进返回栈**，所以这里必须自己拦；只有全部关闭后才放行给导航层。
    BackHandler(enabled = state.backKeyConsumable) {
        state.handleBack()
    }

    // 整页最外层用 Box：网格与浮层是**同一层的兄弟节点**，浮层才能盖住整屏。
    // 把浮层放在 Column 里会变成「列在网格下方」，遮不住顶栏与网格。
    Box(modifier = Modifier.fillMaxSize().background(Tokens.Color.bgPage)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // 整列先加状态栏内边距，第 1 块从状态栏下沿开始（10 §2.1）
                .statusBarsPadding(),
        ) {
            CourseTableTopBar(
                settingsEnabled = state.topBarActionsEnabled,
                onOpenDrawer = { onNavigate(state.routeForTimetableList()) },
                // D58：齿轮改为**弹出周次卡片**（M-06），不再直接跳课表设置页。
                //
                // 原工程点齿轮出的是这张卡：「学期进度 / 第 X 周 / 可拖拽进度条 /
                // 当前课表摘要 / 四宫格入口」。课表设置只是四宫格里的**一项**。
                // 直接跳设置页会跳过整张卡，那四个入口里「上课提醒」在新工程
                // 就完全没有其它可达路径了。
                onOpenSettings = { state.toggleWeekCard(true) },
                onImport = { onNavigate(state.routeForImport()) },
                onAddCourse = { onNavigate(state.routeForNewCourse()) },
            )

            // 节数溢出提示条（10 §2.1 第 2 块，条件出现）
            if (state.showOverflowBanner) {
                OverflowBanner(text = state.overflowText)
            }

            when (state.pageState) {
                // 加载中：顶栏与星期表头正常，网格区换骨架（10 §4）
                PageUiState.Loading -> {
                    TimetableBody(state = state, showSkeleton = true)
                }

                // 读取失败：网格区换错误卡，且**必须给重试与降级路径**
                is PageUiState.Failed -> {
                    ErrorState(
                        title = TimetableTexts.ERROR_TITLE,
                        message = TimetableTexts.ERROR_BODY,
                        // 两条出路：重试 + 从备份恢复（10 §4：不许只显示一句报错）
                        retryLabel = TimetableTexts.ERROR_RETRY,
                        onRetry = { state.retry() },
                        degradedLabel = TimetableTexts.ERROR_RESTORE,
                        onDegraded = { onNavigate(state.routeForDataManage()) },
                    )
                }

                // 空课表：主表头、星期表头、网格、节次轴**全部不渲染**（10 §4）
                is PageUiState.Empty -> {
                    EmptyState(
                        title = TimetableTexts.EMPTY_TITLE,
                        reason = TimetableTexts.EMPTY_BODY,
                        actionLabel = TimetableTexts.EMPTY_ACTION,
                        onAction = { onNavigate(state.routeForNewCourse()) },
                    )
                }

                // 有数据：主表头 + 星期表头 + 网格 + 课程块
                PageUiState.Ready -> {
                    TimetableBody(state = state, showSkeleton = false)
                }
            }
        }

        // ══ 详情浮层（盖住整屏，不进返回栈）══
        //
        // ── D40：补进出场动画（原项目 `WkBottomSheet`，`OverlayComponents.kt:92`）──
        //
        // 原项目：面板 240ms 从屏外上移 + 遮罩 `alpha(progress)` 淡入；
        // **关闭 = 入场严格倒放**（`closing` 阶段，L130-153）；
        // 位移与遮罩读**同一个** `progress`（L196-201）。
        //
        // 修复前是「自绘 `Box` + 贴底面板」，遮罩是一整块 `fillMaxSize().background(bgScrim)`，
        // 没有任何 alpha 过渡；面板 `align(BottomCenter)` 直接贴底 → 挂上即硬现、关掉即瞬消。
        //
        // 关键：`detailBlock` 为 null 的**那一帧**不能直接卸载面板，
        // 否则退场没有播放窗口。这里用「记住最后一次非空的 block」+ `AnimatedVisibility`
        // 让 `visible` 先变 false，`AnimatedVisibility` 播完退场才移除内容。
        // ── D58：周次卡片（M-06）──────────────────────────────────────
        //
        // 原工程点顶栏齿轮弹出这张卡，卡片里是「学期进度 / 第 X 周 / 可拖拽进度条 /
        // 课表摘要 / 四宫格入口」。本工程此前点齿轮直接跳课表设置页，
        // 于是这张卡（以及它承担的「上课提醒」入口）整块缺失。
        //
        // 层级：**低于课程详情**（原工程 GridEntry 的 z 是 20，M-07 详情是 30）。
        // 这里先画卡片、后画详情，后画的在上，天然满足。
        if (state.weekCardOpen) {
            // 遮罩：点外部关闭
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Tokens.Color.bgScrim)
                    .clickable(onClick = { state.toggleWeekCard(false) }),
            )
            // 卡片本体：贴顶栏下方、左右各 16dp（原工程是弹层，这里做成下拉卡）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Tokens.Dim.pagePadding)
                    .padding(top = Tokens.Dim.topbarHeight + Tokens.Dim.space2)
                    .clip(
                        androidx.compose.foundation.shape.RoundedCornerShape(Tokens.Dim.radiusLg),
                    )
                    .background(Tokens.Color.bgSurface)
                    .padding(Tokens.Dim.space5),
            ) {
                val hapticsGate = com.workspace.timetable.system.haptic.LocalHaptics.current
                TimetableWeekCard(
                    currentWeek = state.currentWeek,
                    semesterWeeks = state.semesterWeeks,
                    hasStartDate = state.semesterAnchor != null,
                    isThisWeek = state.isThisWeek,
                    timetableName = state.timetableName,
                    onScrubWeek = { week ->
                        // 拖动中：**直接定位、无动画**，课表跟着手指一起动
                        // （原工程口径「在滑动滑块的时候就同步滑动课程表」）。
                        //
                        // `enterScrubMode` 是「进入拖动模式 + 对齐到某周」，
                        // 第二个参数要的是**一周宽（px）**，本工程叫 `pagePx(density)`
                        // 而不是 `weekPx`（那是状态内部的私有变量名）。
                        state.enterScrubMode(week, state.pagePx(state.densityForGeometry))
                        state.updateScrubWeek(week)
                    },
                    onPickWeek = { week ->
                        // 松手/点按：退出拖动模式并走带快速动画的跳周
                        state.exitScrubMode()
                        state.jumpToWeek(week)
                    },
                    onBackToThisWeek = { state.backToSystemWeek() },
                    onOpenWeekPicker = {
                        // 「跳转到」真的开一个周次选择弹层（D73）。
                        //
                        // 原来这里是 `toggleWeekCard(false)` + `jumpToWeek(state.visualWeek)`
                        // —— `visualWeek` 就是用户此刻看着的那一周，于是「点了等于没动」，
                        // 而注释声称「复用抽屉里的周次选择」，抽屉压根没打开。
                        //
                        // 原工程 `CourseTableScreen.kt:5238` 是 `weekPickerOpen = true`，
                        // 弹层标题「跳转到第几周」。这里对齐同一行为。
                        state.toggleWeekCard(false)
                        state.toggleWeekPicker(true)
                    },
                    onOpenDrawer = {
                        state.toggleWeekCard(false)
                        onNavigate(state.routeForTimetableList())
                    },
                    onOpenCourseList = {
                        state.toggleWeekCard(false)
                        onNavigate(state.routeForCourseList())
                    },
                    onOpenTimetableList = {
                        state.toggleWeekCard(false)
                        onNavigate(state.routeForTimetableList())
                    },
                    onOpenCourseSettings = {
                        state.toggleWeekCard(false)
                        onNavigate(state.routeForSettings())
                    },
                    onOpenReminderSettings = {
                        // 原工程这个入口接的是 `onOpenDrawerSettings()`
                        // （`CourseTableScreen.kt:5232`），即设置首页，不是独立提醒页。
                        state.toggleWeekCard(false)
                        onNavigate(state.routeForSettingsHome())
                    },
                    // 逐格切周震动：`HapticTier.Tick` 的注释就是「拖动滑块逐格切周」。
                    // 由 `LocalHaptics` 统一门控（设置里关掉振动则一次都不发）。
                    onHaptic = { hapticsGate.fire(com.workspace.timetable.ui.common.HapticTier.Tick) },
                )
            }
        }

        val detailBlock = state.blocks.firstOrNull { it.courseId == state.detailCourseId }
        // 记住最后一次展示的块：浮层关闭时 detailBlock 变 null，但退场那 160ms 内
        // 仍要画同一份内容（否则会先闪一下空白再滑走）。
        var lastDetailBlock by remember { mutableStateOf<CourseBlock?>(null) }
        LaunchedEffect(detailBlock) {
            if (detailBlock != null) lastDetailBlock = detailBlock
        }
        val shownBlock = detailBlock ?: lastDetailBlock
        AnimatedVisibility(
            visible = detailBlock != null,
            enter = slideInVertically(
                animationSpec = tween(Tokens.Motion.durationBaseMs),
                initialOffsetY = { it },
            ) + fadeIn(tween(Tokens.Motion.durationBaseMs)),
            exit = slideOutVertically(
                animationSpec = tween(Tokens.Motion.durationFastMs),
                targetOffsetY = { it },
            ) + fadeOut(tween(Tokens.Motion.durationFastMs)),
        ) {
            if (shownBlock != null) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // 遮罩：点外部关闭（本页不传「禁止点外部关闭」，12 §2.1）
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Tokens.Color.bgScrim)
                            .clickable(onClick = { state.closeDetail() }),
                    )
                    CourseDetailSheet(
                        block = shownBlock,
                        scope = state.detailScope,
                        semesterWeeks = state.semesterWeeks,
                        periodSchedule = state.periodSchedule,
                        noteValue = state.detailNoteCurrent,
                        noteDirty = state.detailNoteDirty,
                        maxHeight = dims.sheetMaxHeight,
                        onScopeChange = { state.switchScope(it) },
                        onNoteChange = { state.updateNote(it) },
                        onNoteBlur = {
                            // 备注只失焦保存（12 §3.1）；未改动时不写库
                            state.commitNote { courseId, note ->
                                scope.launch { dataSource.saveNote(courseId, note) }
                            }
                        },
                        onEdit = {
                            state.editFromDetail(alreadyOnBackStack = false, onNavigate = onNavigate)
                        },
                        onCopy = {
                            state.copyFromDetail(alreadyOnBackStack = false, onNavigate = onNavigate)
                        },
                        onDelete = { state.requestDelete(shownBlock) },
                        onClose = { state.closeDetail() },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }

        // 删除确认（浮层之上的第二层，12 §2.4 / §3.3）
        val pending = state.pendingDelete
        if (pending != null) {
            DeleteConfirmDialog(
                courseName = pending.courseName,
                scope = pending.scope,
                onConfirm = {
                    state.confirmDelete { pendingDelete ->
                        scope.launch {
                            dataSource.deleteCourse(
                                courseId = pendingDelete.courseId,
                                thisWeekOnly = pendingDelete.scope ==
                                    com.workspace.timetable.ui.screens.timetable.logic
                                        .CourseDetailLogic.Scope.THIS_WEEK,
                                weekNumber = state.visualWeek,
                            )
                            // 写完库必须重读：仅本周删除写的是 course_exception，
                            // 不重读界面还挂着旧课块（用户会以为没删）
                            state.invalidateData()
                        }
                    }
                },
                onCancel = { state.cancelDelete() },
            )
        }

        // 放弃修改确认（★ 00 §8 必须补齐②）
        if (state.showDiscardConfirm) {
            DiscardNoteDialog(
                onConfirm = { state.confirmDiscardNote() },
                onCancel = { state.cancelDiscardNote() },
            )
        }

        // 周次选择：周卡「跳转到」的落点（D73）
        if (state.weekPickerOpen) {
            WeekPickerDialog(
                totalWeeks = state.semesterWeeks,
                currentWeek = state.visualWeek,
                hasStartDate = state.semesterAnchor != null,
                onPick = { week ->
                    state.toggleWeekPicker(false)
                    state.jumpToWeek(week)
                },
                onDismiss = { state.toggleWeekPicker(false) },
            )
        }

        // ══ D34：拖拽调课的两级决策弹层（F-04 §5）══
        val dropHit = state.pendingDrop
        if (dropHit != null) {
            DragChoiceSheet(
                hit = dropHit,
                mode = state.pendingMode,
                onChooseMode = { state.chooseDragMode(it) },
                onChooseScope = chooseScope@{ dropScope ->
                    // 组装计划 → 写库 → 重读。三步都在同一协程里顺序执行：
                    // 写库期间 state.dragCommitting 为 true，第二次拖拽会被 beginDragCommit 挡下。
                    //
                    // ⚠ lambda 参数**不能叫 `scope`**：那会遮蔽页面顶部的
                    // `val scope = rememberCoroutineScope()`，于是 `scope.launch` 变成
                    // 在 `CourseDragLanding.Scope` 枚举上找 launch，编译直接报
                    // Unresolved reference。这个坑只有真正编译才会暴露，别改回去。
                    val built = state.buildDropPlan(dropScope)
                        ?: return@chooseScope
                    val plan = built.getOrElse { err ->
                        state.showToast(err.message ?: CourseDragLanding.TEXT_SAVE_FAILED)
                        state.cancelDropChoice()
                        return@chooseScope
                    }
                    if (!state.beginDragCommit()) return@chooseScope
                    scope.launch {
                        val ok = dataSource.applyReschedule(plan)
                        state.markDragCommitted(plan, ok)
                        if (ok) {
                            state.showToast(CourseDragLanding.resultText(plan))
                            // 写完必须重读：仅本周写的是 course_exception、所有周改的是主表，
                            // 不重读界面还挂着旧课块（用户会以为没生效）
                            state.invalidateData()
                        } else {
                            state.showToast(CourseDragLanding.TEXT_SAVE_FAILED)
                        }
                    }
                },
                onCancel = { state.cancelDropChoice() },
            )
        }

        // ══ D34：调课结果提示条（10 §5.1：底部居中长条，可带「撤销」）══
        // 撤销只给覆盖/对调（落空位不给，F-04 §6）；5 秒后自动消失。
        val undoable = state.undoableReschedule
        val toast = state.toastText
        if (toast != null) {
            SnackBar(
                message = toast,
                actionLabel = if (undoable != null) CourseDragLanding.TEXT_UNDO else null,
                onAction = if (undoable != null) {
                    {
                        state.clearUndoableReschedule()
                        // undoInFlight 锁：撤销写库期间拒绝新的拖拽落库（见 CourseTableState 的 KDoc）。
                        // 拿不到锁说明已有一次撤销/落地在写，本次点击直接丢弃（幂等）。
                        if (state.beginUndo()) {
                            scope.launch {
                                try {
                                    dataSource.undoReschedule(undoable)
                                    state.invalidateData()
                                } finally {
                                    // 无论成败都必须放锁，否则之后所有落库都被永久挡下
                                    state.finishUndo()
                                }
                            }
                        }
                    }
                } else {
                    null
                },
                restartKey = toast,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = TOAST_BOTTOM_PADDING),
            )
        }
    }
}

/**
 * 调课「撤销」入口的存活时长（`F-04 §6` / 05 §9.2：可撤销类 5 秒）。
 *
 * 到点后清掉可撤销计划，提示条随之失去「撤销」按钮——
 * 不让一个已经失效的按钮继续显示，用户点下去会得到「什么也没发生」。
 * 超时逻辑统一在页面顶部的 `LaunchedEffect(state.toastText, state.undoableReschedule)` 里，
 * 这里只保留常量，不重复起计时器（两个计时器会互相打架）。
 */
private const val UNDO_WINDOW_MS: Long = 5_000L

/** 提示条距屏幕底的留白：32dp（space8）+ 24dp（手势区内边距）= 56dp，10 §5.1 逐字。 */
private val TOAST_BOTTOM_PADDING: androidx.compose.ui.unit.Dp = 56.dp

/**
 * 顶栏（10 §2.2）：☰ + 标题「课程表」+ ⚙ + 导入 + ＋。
 *
 * **没有「今日」按钮、没有「更多动作」按钮**（00 §8 硬指令）。
 * 回今天只走主表头的蓝圆。
 */
@Composable
private fun CourseTableTopBar(
    settingsEnabled: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenSettings: () -> Unit,
    onImport: () -> Unit,
    onAddCourse: () -> Unit,
) {
    val actions = listOf(
        TopBarAction.Icon(
            icon = Glyph.Settings,
            contentDescription = TimetableTexts.ACTION_SETTINGS,
            onClick = onOpenSettings,
            enabled = settingsEnabled,
        ),
        TopBarAction.Icon(
            icon = Glyph.Import,
            contentDescription = TimetableTexts.ACTION_IMPORT,
            onClick = onImport,
            enabled = settingsEnabled,
        ),
        TopBarAction.Icon(
            icon = Glyph.Plus,
            contentDescription = TimetableTexts.ACTION_ADD,
            onClick = onAddCourse,
            enabled = settingsEnabled,
        ),
    )
    WorkspaceHomeTopBar(
        title = TimetableTexts.PAGE_TITLE,
        modifier = Modifier
            .fillMaxWidth()
            .height(Tokens.Dim.topbarHeight)
            .padding(horizontal = Tokens.Dim.pagePadding),
        // 动作数量上限 3 枚（00 §8：顶栏动作控制在 3 枚以内，无溢出菜单）
        actions = actions.take(3),
        onLeadingClick = onOpenDrawer,
    )
}

/**
 * 周次选择弹层：周卡「跳转到」的落点（D73）。
 *
 * 对齐原工程 `CourseTableScreen.kt:5396-5452`。
 *
 * ## 布局约定（逐条来自原工程）
 *
 * - 标题「跳转到第几周」
 * - 未设置开学时间时补一句「还没设置开学时间，第 1 周从本周算起」——
 *   否则用户会以为「怎么第 1 周不是我想的那天」是自己选错了
 * - 周次胶囊 **六枚一行**（`chunked(6)`）；末行不足六枚时补 `Spacer(weight(1f))`，
 *   让每列宽度与前面几行**完全一致** —— 不补的话末行两枚会被拉宽，看着像两枚大按钮
 * - 底部「共 N 周」
 * - 单选「关闭」（点周次即跳走并关闭，不需要确认）
 *
 * ## 为什么选中态用 `currentWeek` 而不是第 1 周
 *
 * 用户点「跳转到」时，第一眼要找的是「我现在在哪一周」，选中态必须标出它。
 * 这里传进来的 `currentWeek` 是 `state.visualWeek`（用户此刻看得见的那一周），
 * 不是异步回传的 `currentWeek` 字段 —— 两者在翻页动画期间会短暂不一致（11 §10.6）。
 */
@Composable
private fun WeekPickerDialog(
    totalWeeks: Int,
    currentWeek: Int,
    hasStartDate: Boolean,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val total = totalWeeks.coerceIn(1, 30)
    SecDialog(
        title = "跳转到第几周",
        body = if (hasStartDate) null else "还没设置开学时间，第 1 周从本周算起",
        rightText = "关闭",
        onRight = onDismiss,
        onDismiss = onDismiss,
        extraContent = {
            Column(Modifier.fillMaxWidth()) {
                (1..total).chunked(6).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2),
                    ) {
                        row.forEach { week ->
                            WeekPickerCell(
                                week = week,
                                selected = week == currentWeek,
                                onClick = { onPick(week) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        // 末行补空位，保持列宽一致
                        repeat(6 - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(Tokens.Dim.space2))
                }
                Text(
                    text = "共 $total 周",
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                )
            }
        },
    )
}

/** 周次胶囊：选中=主色实底+反色字；未选=浅底+主文字色。 */
@Composable
private fun WeekPickerCell(
    week: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = Tokens.Dim.capsuleHeight)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .background(if (selected) Tokens.Color.primary else Tokens.Color.bgSubtle)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$week",
            style = Tokens.Type.bodyMedium,
            color = if (selected) Tokens.Color.onAccent else Tokens.Color.textPrimary,
        )
    }
}

/** 底部提示条显示时长（2 秒）；「已删除」「已调整本周」都在这个时长后消失。 */
private const val TOAST_DURATION_MS: Long = 2_000L

