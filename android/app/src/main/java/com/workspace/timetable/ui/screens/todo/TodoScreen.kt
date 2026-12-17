package com.workspace.timetable.ui.screens.todo

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.workspace.timetable.ui.screens.todo.logic.AgendaItem
import com.workspace.timetable.ui.screens.todo.logic.AgendaSort
import com.workspace.timetable.ui.screens.todo.logic.TodoTimeText
import com.workspace.timetable.ui.screens.todo.logic.TodoLayoutMath
import com.workspace.timetable.ui.screens.todo.logic.TodoViewDate
import com.workspace.timetable.ui.screens.todo.state.TodoLayoutState
import com.workspace.timetable.ui.screens.todo.state.TodoUiState
import com.workspace.timetable.ui.tokens.Tokens
import com.workspace.timetable.ui.tokens.palette
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * 双击分割条复位时的比例过渡时长（ms）。
 *
 * 依据：原项目 `C-12` 的 KDoc 写「双击回默认（P-02 为 55/45，**240ms 回弹**）」，
 * 30 号文档 §3.3 的交互表只写「比例回默认值」未给时长——以组件 KDoc 的 240ms 为准。
 */
private const val SPLITTER_RESET_ANIM_MS = 240f

// ═══ 端点回弹（D40）：三个常量，原项目 `TodoScreen.kt:1535/1547/1558` 同值 ═══

/** 最大越界位移：**24dp**（原项目 `TodoScreen.kt:1535`）。 */
private const val OVERSCROLL_MAX_DP = 24f

/**
 * 越界拖动的**初始阻尼**：**0.45**（原项目 `TodoScreen.kt:1547`）。
 *
 * 0.45 的含义：手指走 100px，内容只走 45px —— 越界区「越推越推不动」的手感起点。
 */
private const val OVERSCROLL_DRAG_DAMPING = 0.45f

/**
 * 阻尼**保底**：**0.22**（原项目 `TodoScreen.kt:1558`）。
 *
 * 没有保底时阻尼公式 `0.45 × (1 − progress×0.6)` 在 progress=1 时只剩 0.18，
 * 越界到头后再怎么推都几乎不动，像「卡死」；0.22 保证仍有肉眼可见的跟手。
 */
private const val OVERSCROLL_DRAG_MIN_DAMPING = 0.22f

/**
 * 待办页（TodoRoute，主标签页）的渲染外壳。
 *
 * ## 两种形态（30_待办页.md §2.1 / §2.2）
 *
 * - 竖屏（<600dp）：两块 / 三块布局，列表吃剩余量（唯一自由量），时间轴按比例
 * - 宽屏（≥600dp）：左栏 60%（当前事项卡 + 列表）+ 1dp 中缝 + 右栏 40%（时间轴），**不渲染分割条**
 *
 * ## 页签重击入口
 *
 * `resetSignal` 是外部可触发的「再点当前页签」计数器（02 §2.4 与 NavReselectSignal 约定）：
 * 值每 +1 触发一次「列表回顶 + 视图日期重置为今天 + 分割比例保留」。
 * 这样接线路由时只需把导航层的信号计数传进来，不需要在页内自造路由类。
 *
 * @param viewDate 路由参数 `viewDate`（空串 = 沿用会话记忆或今天）
 * @param resetSignal 页签重击计数器（外部触发）
 * @param onNavigate 跳转出口。未接 Routes.kt 前用 `Any` 承载目标路由对象。
 */
@Composable
fun TodoScreen(
    viewModel: TodoViewModel,
    onNavigate: (Any) -> Unit,
    resetSignal: Int = 0,
    narrow: Boolean = false,
    fontScaleLarge: Boolean = false,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // D53：弹簧跳转是 suspend 动画（要在动画回调里逐帧写 scrollPx），需要组合期作用域。
    // 写在页面层而不是 ViewModel 内：动画一结束就该随页面销毁，不应该留下后台动画继续改状态。
    val scope = rememberCoroutineScope()

    // 页签重击：只在计数变化时执行一次（不在首次组合时执行）
    var consumedReset by remember { mutableIntStateOf(resetSignal) }
    LaunchedEffect(resetSignal) {
        if (resetSignal != consumedReset) {
            consumedReset = resetSignal
            viewModel.onTabReselect()
        }
    }

    TodoScreenContent(
        state = state,
        narrow = narrow,
        fontScaleLarge = fontScaleLarge,
        onSettings = { onNavigate(TodoNavTarget.Settings) },
        onNew = { onNavigate(TodoNavTarget.EditNew(state.viewDate)) },
        onOpenTodo = { id -> onNavigate(TodoNavTarget.EditExisting(id)) },
        onToggle = viewModel::onToggleDone,
        onDelete = viewModel::onDelete,
        onUndo = viewModel::onUndoDelete,
        onToggleCompletedGroup = viewModel::onToggleCompletedGroup,
        onSelectDate = viewModel::onSelectDate,
        // D53：点日期标签时，除切视图日期外还要弹簧滚到该天并居中
        // （原项目 `TodoScreen.kt:1941-2001`，口径见 `jumpToDateWithSpring` 的 KDoc）。
        //
        // `dayOffsetFromOrigin` 由「目标日 − 视图日 + 画布原点偏移」反推：
        // 正向定义在 `TodoTimeline.dayDateOf`：`date = viewDate.plusDays(dayIndex - originDayOffset)`，
        // 反解即下面的式子。不能直接用 `originDayOffset` —— 那只在「目标日就是视图日」时成立。
        onJumpToDate = { viewportWidth, date ->
            val viewDate = TodoViewDate.parse(state.viewDate) ?: java.time.LocalDate.now()
            val days = java.time.temporal.ChronoUnit.DAYS.between(viewDate, date).toDouble()
            scope.launch {
                viewModel.jumpToDateWithSpring(
                    viewportWidth = viewportWidth,
                    dayOffsetFromOrigin = days + state.layout.originDayOffset,
                )
            }
        },
        onBackToToday = viewModel::onBackToToday,
        onOpenTimelineSettings = { viewModel.setTimelineSheetOpen(true) },
        onRetry = viewModel::reload,
        onDragSplitterA = viewModel::onDragSplitterA,
        onDragSplitterB = viewModel::onDragSplitterB,
        onSplitterRelease = viewModel::onSplitterRelease,
        onDoubleTapSplitter = viewModel::onDoubleTapSplitter,
        onSplitterDragStart = viewModel::onSplitterDragStart,
        overlays = TodoOverlayCallbacks(
            onOpenCalendar = { viewModel.setCalendarOpen(true) },
            onCloseCalendar = { viewModel.setCalendarOpen(false) },
            onCloseTimelineSettings = { viewModel.setTimelineSheetOpen(false) },
            onLongPressRow = viewModel::onLongPressRow,
            onDismissLongPress = viewModel::onDismissLongPress,
            onLongPressMarkDone = viewModel::onLongPressMarkDone,
            onLongPressCopy = viewModel::onLongPressCopyToTomorrow,
            onLongPressDelete = viewModel::onLongPressDelete,
            onOpenCourseSheet = viewModel::onOpenCourseSheet,
            onDismissCourseSheet = viewModel::onDismissCourseSheet,
            onPickSpan = { hours ->
                viewModel.onSpanChange(hours.toDouble())
                viewModel.setTimelineSheetOpen(false)
            },
            onToggleNowLine = viewModel::onToggleShowNowLineLocal,
            onToggleCourseBlock = viewModel::onToggleShowCourseBlock,
            onOpenCourse = { courseId -> onNavigate(TodoNavTarget.OpenCourse(courseId)) },
        ),
        timelineGestures = TodoTimelineGestures(
            onScroll = viewModel::onScrollChange,
            onZoom = viewModel::onSpanChange,
            // 「是不是今天」在调用点判一次后传入（第 9 节第 9 条）
            onDoubleTap = { viewportWidth, _ ->
                viewModel.onDoubleTapTimeline(viewportWidth, state.isToday)
            },
        ),
    )
}

/** 跳转目标（接 Routes.kt 前的中间载体，**不是自定义路由类**，装配侧映射到真实路由）。 */
sealed interface TodoNavTarget {
    data object Settings : TodoNavTarget

    /** 新建：携带 `defaultDate` = 当前视图日期（视图日期为空时携带空串）。 */
    data class EditNew(val defaultDate: String) : TodoNavTarget

    /** 编辑：携带 `todoId`。 */
    data class EditExisting(val todoId: Long) : TodoNavTarget

    /** 打开课程详情（议程里点课程行 → 浮层「查看课程」）。 */
    data class OpenCourse(val courseId: Long) : TodoNavTarget
}

/**
 * 浮层与长按相关回调的集合。
 *
 * 单独成类而不是继续加形参：`TodoScreenContent` 的参数一旦超过约 40 个就没法读，
 * 而这批回调彼此内聚（都属于「二级交互」），收在一起最自然。
 */
class TodoOverlayCallbacks(
    val onOpenCalendar: () -> Unit,
    val onCloseCalendar: () -> Unit,
    val onCloseTimelineSettings: () -> Unit,
    val onLongPressRow: (AgendaItem.TodoRow) -> Unit,
    val onDismissLongPress: () -> Unit,
    val onLongPressMarkDone: () -> Unit,
    val onLongPressCopy: () -> Unit,
    val onLongPressDelete: () -> Unit,
    val onOpenCourseSheet: (AgendaItem.CourseRow) -> Unit,
    val onDismissCourseSheet: () -> Unit,
    val onPickSpan: (Int) -> Unit,
    val onToggleNowLine: (Boolean) -> Unit,
    val onToggleCourseBlock: (Boolean) -> Unit,
    val onOpenCourse: (Long) -> Unit,
)

@Composable
private fun TodoScreenContent(
    state: TodoUiState,
    narrow: Boolean,
    fontScaleLarge: Boolean,
    onSettings: () -> Unit,
    onNew: () -> Unit,
    onOpenTodo: (Long) -> Unit,
    onToggle: (AgendaItem.TodoRow) -> Unit,
    onDelete: (AgendaItem.TodoRow) -> Unit,
    onUndo: () -> Unit,
    onToggleCompletedGroup: () -> Unit,
    onSelectDate: (String) -> Unit,
    /** 点日期标签的时间轴弹簧跳转（D53）。透传给 [TimelineBody]。 */
    onJumpToDate: (Double, java.time.LocalDate) -> Unit,
    onBackToToday: () -> Unit,
    onOpenTimelineSettings: () -> Unit,
    onRetry: () -> Unit,
    onDragSplitterA: (Double) -> Unit,
    onDragSplitterB: (Double) -> Unit,
    onSplitterRelease: (TodoLayoutState.SplitterKind) -> Unit,
    onDoubleTapSplitter: (TodoLayoutState.SplitterKind) -> Unit,
    onSplitterDragStart: (TodoLayoutState.SplitterKind) -> Unit,
    overlays: TodoOverlayCallbacks,
    timelineGestures: TodoTimelineGestures,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // 状态栏让位（D14）：**必须排在内容之前**，且加在这一层（整页列容器）上。
                //
                // 缺陷现象：修复前完全没有让位，标题 bounds y1 = **77**（落在状态栏区域内），
                // 而原项目 y1 = **160**。修复后 y1 = **205**
                // （= 状态栏 128px + 顶栏首行 96dp 内居中的 77px）。
                //
                // 为什么加在整页列容器、而不是加在 `TodoTopBar` 内部：
                // 顶栏不是滚动容器（30 §2.1 表第 1 行「不滚动｜吸顶」），
                // 让位放在顶栏外层与放在顶栏内层，视觉结果完全一致；
                // 但放在外层能保证「顶栏 + 列表卡 + 分割条 + 时间轴」四块共享同一条基线，
                // 而底栏又已由 `WorkspaceApp.navBarAwarePadding` 单独让出——
                // 两块让位各管一头，不会互相叠加。
                //
                // 与用户页同一判据（40 §9 第 19 条「状态栏让位排在滚动容器之前」，
                // `ProfileScreen.kt:308-312` 已修同类问题）。
                .statusBarsPadding(),
        ) {
            TodoTopBar(
                dateText = state.dateText,
                isToday = state.isToday,
                onSettings = onSettings,
                onNew = onNew,
                onDateClick = overlays.onOpenCalendar,
                onBackToToday = onBackToToday,
                narrow = narrow,
            )
            if (narrow) {
                NarrowBody(
                    state = state,
                    fontScaleLarge = fontScaleLarge,
                    onOpenTodo = onOpenTodo,
                    onToggle = onToggle,
                    onDelete = onDelete,
                    onToggleCompletedGroup = onToggleCompletedGroup,
                    onNew = onNew,
                    onRetry = onRetry,
                    onOpenTimelineSettings = onOpenTimelineSettings,
                    onDragSplitterA = onDragSplitterA,
                    onDragSplitterB = onDragSplitterB,
                    onSplitterRelease = onSplitterRelease,
                    onDoubleTapSplitter = onDoubleTapSplitter,
                    onSplitterDragStart = onSplitterDragStart,
                    onLongPressRow = overlays.onLongPressRow,
                    onOpenCourseSheet = overlays.onOpenCourseSheet,
                    timelineGestures = timelineGestures,
                    onSelectDate = onSelectDate,
                    onJumpToDate = onJumpToDate,
                )
            } else {
                WideBody(
                    state = state,
                    onOpenTodo = onOpenTodo,
                    onToggle = onToggle,
                    onDelete = onDelete,
                    onToggleCompletedGroup = onToggleCompletedGroup,
                    onNew = onNew,
                    onRetry = onRetry,
                    onOpenTimelineSettings = onOpenTimelineSettings,
                    onLongPressRow = overlays.onLongPressRow,
                    onOpenCourseSheet = overlays.onOpenCourseSheet,
                    timelineGestures = timelineGestures,
                    onSelectDate = onSelectDate,
                    onJumpToDate = onJumpToDate,
                )
            }
        }
        state.toast?.let { toast ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(bottom = Tokens.Dim.space6),
            ) {
                TodoToastBar(
                    text = toast.text,
                    undoable = toast.undoable,
                    onUndo = onUndo,
                )
            }
        }

        // ── 浮层：日历 / 时间轴设置 / 长按菜单 / 课程详情 ──────────────────
        if (state.layout.calendarOpen) {
            TodoCalendarDialog(
                anchorDate = state.viewDate,
                today = state.today,
                onPick = { date ->
                    overlays.onCloseCalendar()
                    onSelectDate(date)
                },
                onDismiss = overlays.onCloseCalendar,
            )
        }
        if (state.layout.timelineSheetOpen) {
            TodoTimelineSettingsSheet(
                spanHours = state.layout.spanHours,
                showNowLine = state.settings.showNowLine,
                showCourseBlock = state.settings.showCourseBlock,
                onPickSpan = overlays.onPickSpan,
                onToggleNowLine = overlays.onToggleNowLine,
                onToggleCourseBlock = overlays.onToggleCourseBlock,
                onDismiss = overlays.onCloseTimelineSettings,
            )
        }
        state.longPressRow?.let { row ->
            TodoLongPressMenu(
                rowTitle = row.title,
                effectiveDone = state.effectiveDone(row),
                onMarkDone = overlays.onLongPressMarkDone,
                onCopyToTomorrow = overlays.onLongPressCopy,
                onDelete = overlays.onLongPressDelete,
                onDismiss = overlays.onDismissLongPress,
            )
        }
        state.courseSheet?.let { course ->
            TodoCourseDetailSheet(
                name = course.name,
                subtitle = course.subtitle,
                sideTime = course.sideTime,
                onOpenCourse = { overlays.onOpenCourse(course.courseId) },
                onDismiss = overlays.onDismissCourseSheet,
            )
        }
    }
}

/**
 * 竖屏：两块 / 三块布局。
 *
 * **硬约束：三块布局里只能有一个自由量，列表必须是「剩余量」**
 * （30 号文档第 9 节第 21 条）。高度分配一律走 [TodoLayoutMath]。
 */
/**
 * 时间轴手势回调集合。
 *
 * 三项一起传：它们是同一个交互面的三种手势，拆成三个形参会让 `NarrowBody`/`WideBody`
 * 的签名各自再长三行。
 */
class TodoTimelineGestures(
    val onScroll: (Double) -> Unit,
    val onZoom: (Double) -> Unit,
    val onDoubleTap: (Double, Double) -> Unit,
)

@Composable
private fun NarrowBody(
    state: TodoUiState,
    fontScaleLarge: Boolean,
    onOpenTodo: (Long) -> Unit,
    onToggle: (AgendaItem.TodoRow) -> Unit,
    onDelete: (AgendaItem.TodoRow) -> Unit,
    onToggleCompletedGroup: () -> Unit,
    onNew: () -> Unit,
    onRetry: () -> Unit,
    onOpenTimelineSettings: () -> Unit,
    onDragSplitterA: (Double) -> Unit,
    onDragSplitterB: (Double) -> Unit,
    onSplitterRelease: (TodoLayoutState.SplitterKind) -> Unit,
    onDoubleTapSplitter: (TodoLayoutState.SplitterKind) -> Unit,
    onSplitterDragStart: (TodoLayoutState.SplitterKind) -> Unit,
    onLongPressRow: (AgendaItem.TodoRow) -> Unit = {},
    onOpenCourseSheet: (AgendaItem.CourseRow) -> Unit = {},
    timelineGestures: TodoTimelineGestures,
    /** 点时间轴日期标签切到那一天（D35）。透传给 [TimelineBody]。 */
    onSelectDate: (String) -> Unit,
    /** 点日期标签的时间轴弹簧跳转（D53）。透传给 [TimelineBody]。 */
    onJumpToDate: (Double, java.time.LocalDate) -> Unit,
) {
    val card = state.currentCard
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val heightDp = maxHeight.value.toDouble()

        // 布局形态（本机窄屏 < 600dp）：**竖屏三块**，规格 `30_待办页.md` L96 逐字：
        // > | 2 | 竖屏三块 | 屏宽 < 600dp，且当前有「正在进行」事项 |
        // > **列表 ｜ 当前事项卡 ｜ 时间轴**；两条分割条，都拖时间轴占比；列表是剩余量 |
        //
        // ⚠ **推翻 D16 的结论**：D16 当年写「当前卡在列表卡内部顶部、分割条只有一条」，
        // 它引用的是**宽屏分支** `TodoScreen.kt:236-247`，却拿去指导**窄屏**。
        // 窄屏原项目真实分支是 `TodoScreen.kt:455-505`：
        // ```kotlin
        // TodoListSection(..., Modifier.weight(1f))   // ① 列表
        // WkSplitter(...)                             // ② 分割条 A
        // if (hasOngoing) {
        //     OngoingCard(...)                        // ③ 当前卡
        //     WkSplitter(...)                         // ④ 分割条 B
        // }
        // 时间轴                                       // ⑤
        // ```
        // 规格 L146-147 两条分割条的夹位：
        // > 分割条 A：列表与（当前事项卡或时间轴）之间
        // > 分割条 B：当前事项卡与时间轴之间
        //
        // 修复前当前卡被塞进列表卡内部 → 议程整体下移约 190px、时间轴下移 202px
        // （实测 12-14 有数据：晨跑 469→658、期末复习推进 619→815、交作业 844→1016）。
        //
        // 高度：有当前卡走**三块**（30 §2.1 L47，可用高 = 屏高 − A16 − 当前卡 − B16），
        // 无当前卡退回两块（30 §2.1 L48）。
        val cardHeightDp = if (fontScaleLarge) 88.0 else 64.0
        val heights: TodoLayoutMath.Heights = if (card != null) {
            TodoLayoutMath.threeBlock(
                screenHeightDp = heightDp,
                currentCardDp = cardHeightDp,
                // 有当前卡时两条分割条拖的都是「时间轴占比」= `layout.timelineRatio`
                // （`TodoViewModel.onDragSplitterA/B` 唯一写入的就是这个字段；
                //   `todoListHeightOf` 也用它，两处必须同源，否则拖 A 高度不动）
                timelineRatio = state.layout.timelineRatio,
            )
        } else {
            TodoLayoutMath.twoBlock(
                screenHeightDp = heightDp,
                listRatio = state.layout.listRatio,
            )
        }

        // ── D39：分割条拖动换算的分母 ──
        //
        // 必须与 `TodoLayoutMath` **同一份**可用高，否则比例与像素脱钩：
        // 那是「拖到底也走不满 / 轻微一动就到底」的成因（修复前更糟，写死 1000px）。
        // `availableDp` 已扣掉状态栏、顶栏区、底栏、分割条、（三块时）当前卡，
        // 正是比例真正分配的那块空间。
        val availablePx = with(LocalDensity.current) { heights.availableDp.dp.toPx() }

        // ── D39：双击 / 复位时比例的逐帧过渡 ──
        //
        // 修复前双击分割条是**硬切**：`onDoubleTapSplitter` 直接把 `timelineRatio`
        // 赋成 0.45/0.65，同一帧布局就位，视觉上是「啪一下跳过去」，没有任何过渡。
        // 原项目 `C-12` 的 KDoc 写的是「双击回默认（240ms 回弹）」，但它的实现
        // （`TimelineComponents.kt:111-114`）也是直接同步 `current = ratio`
        // ——**文档有、代码没有**，属同一条缺陷。
        //
        // 这里补一层 240ms、ease-out 的逐帧过渡：
        // - 只在「目标值变了且不是拖动中」时启动，拖动中永远 1:1 跟手（不得插值，
        //   否则手感变成「拖不动的橡皮筋」）；
        // - 用 `LaunchedEffect` 驱动 `withFrameNanos`，每帧写一个中间值给渲染；
        // - 过渡结束后把最终值再对齐一次，避免浮点残差累计。
        val targetRatio = if (card != null) state.layout.timelineRatio else state.layout.listRatio
        val dragging = state.layout.draggingSplitter != null
        val animatedRatio = remember { mutableStateOf(targetRatio) }
        LaunchedEffect(targetRatio, dragging) {
            if (dragging) {
                // 拖动中：直接跟随，不许插值
                animatedRatio.value = targetRatio
                return@LaunchedEffect
            }
            val from = animatedRatio.value
            if (abs(from - targetRatio) < 1e-4f) {
                animatedRatio.value = targetRatio
                return@LaunchedEffect
            }
            val startNanos = withFrameNanos { it }
            var p = 0f
            while (p < 1f) {
                val now = withFrameNanos { it }
                val elapsedMs = (now - startNanos) / 1_000_000f
                p = (elapsedMs / SPLITTER_RESET_ANIM_MS).coerceIn(0f, 1f)
                // ease-out cubic：起步快、收尾稳，与 30 §3.3 的「回弹」观感一致
                val eased = 1f - (1f - p) * (1f - p) * (1f - p)
                animatedRatio.value = from + (targetRatio - from) * eased
            }
            animatedRatio.value = targetRatio
        }

        // 渲染用「过渡中的比例」；拖动中它等于目标值（1:1 跟手）
        val renderRatio = animatedRatio.value
        val renderHeights: TodoLayoutMath.Heights = if (card != null) {
            TodoLayoutMath.threeBlock(
                screenHeightDp = heightDp,
                currentCardDp = cardHeightDp,
                timelineRatio = renderRatio,
            )
        } else {
            TodoLayoutMath.twoBlock(
                screenHeightDp = heightDp,
                listRatio = renderRatio,
            )
        }

        Column(modifier = Modifier.fillMaxSize()) {
            TodoListCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(renderHeights.listDp.dp),
            ) {
                ListBody(
                    state = state,
                    onOpenTodo = onOpenTodo,
                    onToggle = onToggle,
                    onDelete = onDelete,
                    onToggleCompletedGroup = onToggleCompletedGroup,
                    onNew = onNew,
                    onRetry = onRetry,
                    onLongPressRow = onLongPressRow,
                    onOpenCourseSheet = onOpenCourseSheet,
                    fontScaleLarge = fontScaleLarge,
                )
            }

            // 分割条 A：列表与（当前卡或时间轴）之间
            TodoSplitter(
                containerHeightPx = availablePx,
                onDrag = onDragSplitterA,
                onRelease = { onSplitterRelease(TodoLayoutState.SplitterKind.A) },
                onDoubleTap = { onDoubleTapSplitter(TodoLayoutState.SplitterKind.A) },
                onDragStart = { onSplitterDragStart(TodoLayoutState.SplitterKind.A) },
            )

            // 当前事项卡 + 分割条 B（30 §2.2 形态 2：列表 ｜ 当前卡 ｜ 时间轴）
            if (card != null) {
                CurrentEventCardRow(
                    card = card,
                    onClick = { onOpenTodo(card.targetId) },
                    tall = fontScaleLarge,
                )
                // 分割条 B：当前卡与时间轴之间。A 与 B 拖的是同一个量（时间轴占比）
                TodoSplitter(
                    containerHeightPx = availablePx,
                    onDrag = onDragSplitterB,
                    onRelease = { onSplitterRelease(TodoLayoutState.SplitterKind.B) },
                    onDoubleTap = { onDoubleTapSplitter(TodoLayoutState.SplitterKind.B) },
                    onDragStart = { onSplitterDragStart(TodoLayoutState.SplitterKind.B) },
                )
            }

            Box(modifier = Modifier.fillMaxWidth().height(renderHeights.timelineDp.dp)) {
                TimelineBody(
                    state = state,
                    onOpenSettings = onOpenTimelineSettings,
                    onScroll = timelineGestures.onScroll,
                    onZoom = timelineGestures.onZoom,
                    onDoubleTap = timelineGestures.onDoubleTap,
                    onSelectDate = onSelectDate,
        onJumpToDate = onJumpToDate,
                )
            }
        }
    }
}

/** 宽屏：左 60%（当前事项卡 + 列表）+ 1dp 中缝 + 右 40%（时间轴），不渲染任何分割条。 */
@Composable
private fun WideBody(
    state: TodoUiState,
    onOpenTodo: (Long) -> Unit,
    onToggle: (AgendaItem.TodoRow) -> Unit,
    onDelete: (AgendaItem.TodoRow) -> Unit,
    onToggleCompletedGroup: () -> Unit,
    onNew: () -> Unit,
    onRetry: () -> Unit,
    onOpenTimelineSettings: () -> Unit,
    onLongPressRow: (AgendaItem.TodoRow) -> Unit = {},
    onOpenCourseSheet: (AgendaItem.CourseRow) -> Unit = {},
    timelineGestures: TodoTimelineGestures,
    /** 点时间轴日期标签切到那一天（D35）。透传给 [TimelineBody]。 */
    onSelectDate: (String) -> Unit,
    /** 点日期标签的时间轴弹簧跳转（D53）。透传给 [TimelineBody]。 */
    onJumpToDate: (Double, java.time.LocalDate) -> Unit,
) {
    Row(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .weight(0.6f),
        ) {
            // 当前事项卡在列表**上方**（D30 修复）。
            //
            // 原项目宽屏分支 `TodoScreen.kt:236-261` 就是「当前卡在上、列表在下」：
            // ```kotlin
            // Column(Modifier.weight(0.6f)) {
            //     ongoingEvent?.let { OngoingCard(...) }   // ① 当前卡
            //     TodoListSection(..., Modifier.weight(1f)) // ② 列表
            // }
            // ```
            // 规格 `30_待办页.md` L96 的「列表 ｜ 当前卡 ｜ 时间轴」是**窄屏形态 2**，
            // 窄屏由 `NarrowBody` 承担（两条分割条也在那里）；宽屏不渲染任何分割条，
            // 不能用窄屏的中间位去要求宽屏。
            //
            // 修复前的实测偏差（12-14 有数据、窄屏采图）是这样来的：当前卡被塞进
            // 列表卡内部 → 议程下移约 190px、时间轴下移 202px。宽屏的顺序问题与那组
            // 数字无关，此处只负责把当前卡放回列表上方。
            state.currentCard?.let {
                CurrentEventCardRow(card = it, onClick = { onOpenTodo(it.targetId) })
            }
            TodoListCard(modifier = Modifier.fillMaxWidth().weight(1f)) {
                // 宽屏下卡片内侧还有一层 4dp 内边距（两层都要保留，§2.2）
                Box(modifier = Modifier.fillMaxSize().padding(Tokens.Dim.space1)) {
                    ListBody(
                        state = state,
                        onOpenTodo = onOpenTodo,
                        onToggle = onToggle,
                        onDelete = onDelete,
                        onToggleCompletedGroup = onToggleCompletedGroup,
                        onNew = onNew,
                        onRetry = onRetry,
                        onLongPressRow = onLongPressRow,
                        onOpenCourseSheet = onOpenCourseSheet,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(Tokens.Dim.borderWidth)
                .background(Tokens.Color.divider),
        )
        Box(modifier = Modifier.fillMaxHeight().weight(0.4f)) {
            TimelineBody(
                    state = state,
                    onOpenSettings = onOpenTimelineSettings,
                    onScroll = timelineGestures.onScroll,
                    onZoom = timelineGestures.onZoom,
                    onDoubleTap = timelineGestures.onDoubleTap,
                    onSelectDate = onSelectDate,
        onJumpToDate = onJumpToDate,
                )
        }
    }
}

/**
 * 把议程行装成时间轴块（§3.8）。
 *
 * - 待办：`startAt`/`endAt` 解析成分钟；只有一端时对应「渐隐/渐显」块。
 * - 课程：节次换算成分钟。
 * - 日程：直接有分钟。
 *
 * `absoluteDayIndex` 一律传 0：本页只渲染**视图日期当天**的块，
 * 时间轴里「今天那一列」的绝对定位由 `drawDayBands` 的 originDayOffset 负责，
 * 块自身只需要在当天列内定位（第 9 节第 13 条要求块带绝对日期，此处 0 即「当前视图日」）。
 *
 * **本函数是纯映射**：不标 `@Composable`（它不是组合函数、不读 snapshot 状态）。
 * 颜色由调用方在组合作用域取好后作为参数传入——见 [todoBlockColor]。
 */
private fun blocksOf(
    state: TodoUiState,
    takColor: Color,
    colorOfKey: (String) -> Color,
): List<TimelineBlock> = state.agenda.map { item ->
    when (item) {
        is AgendaItem.TodoRow -> TimelineBlock(
            absoluteDayIndex = 0,
            startMinute = TodoTimeText.parseMinuteOfDay(item.startAt),
            endMinute = TodoTimeText.parseMinuteOfDay(item.endAt),
            title = item.title,
            color = takColor,
            done = state.effectiveDone(item),
            id = item.id,
            // 端点真实性按**原始数据**判（不能等 assignLanes 补出绘制边界后再判）
            hasStart = !item.startAt.isNullOrBlank(),
            hasEnd = !item.endAt.isNullOrBlank(),
        )
        is AgendaItem.CourseRow -> TimelineBlock(
            absoluteDayIndex = 0,
            startMinute = AgendaSort.periodStartMinute(item.startPeriod),
            endMinute = AgendaSort.periodEndMinute(item.startPeriod, item.endPeriod),
            title = item.name,
            color = colorOfKey(item.colorKey),
            id = item.courseId,
            // 课程节次两端一定都是真实的（节次 → 分钟是纯换算）
            hasStart = true,
            hasEnd = true,
        )
        is AgendaItem.PlanRow -> TimelineBlock(
            absoluteDayIndex = 0,
            startMinute = item.startMinute,
            endMinute = item.endMinute,
            title = item.title,
            color = colorOfKey(item.colorKey),
            id = item.planId,
            hasStart = item.startMinute != null,
            hasEnd = item.endMinute != null,
        )
    }
}

/** 待办块统一用主色（与议程里待办行的色条一致）。 */
@Composable
private fun todoBlockColor(): Color = Tokens.Color.primary

/** 按 colorKey 取色（课程/日程），在组合作用域里包一层，供纯映射函数调用。 */
@Composable
private fun courseColorOf(key: String): Color = palette(key)

@Composable
private fun TimelineBody(
    state: TodoUiState,
    onOpenSettings: () -> Unit,
    onScroll: (Double) -> Unit,
    onZoom: (Double) -> Unit,
    onDoubleTap: (Double, Double) -> Unit,
    /** 点时间轴日期标签切到那一天（D35）。 */
    onSelectDate: (String) -> Unit,
    /**
     * 点日期标签时的**时间轴跳转**（D53）：切到 24h/屏并把该天居中，用弹簧动画。
     *
     * @param viewportWidth 时间轴视口宽（px）
     * @param date 目标日期
     */
    onJumpToDate: (Double, java.time.LocalDate) -> Unit,
) {
    val viewDate = remember(state.viewDate) {
        TodoViewDate.parse(state.viewDate) ?: java.time.LocalDate.now()
    }
    // 当前时刻：视图日期是今天时取真实时钟（每分钟推进一次，红线才会走动）
    val nowMinute = rememberNowMinuteOfDay(enabled = state.isToday)
    // 取色在组合作用域完成（palette 是 @Composable），解析成 Map 后交给纯映射函数
    val takColor = todoBlockColor()
    val keys = state.agenda.mapNotNull {
        when (it) {
            is AgendaItem.CourseRow -> it.colorKey
            is AgendaItem.PlanRow -> it.colorKey
            is AgendaItem.TodoRow -> null
        }
    }.distinct()
    // 每个 key 单独取色：不能把 @Composable 调用塞进普通 lambda
    val colorByKey = keys.associateWith { key -> courseColorOf(key) }
    // 纵向层的分配（D10）：**必须在这里做**，因为绘制侧需要「同一天同层区间互不相交」
    // 的 lane 号来决定纵向堆叠位置（30 §6 L447）。`blocksOf` 只做字段映射，不碰分层。
    val blocks = remember(state.agenda, takColor, colorByKey) {
        assignLanes(blocksOf(state = state, takColor = takColor, colorOfKey = colorByKey::getValue))
    }
    TodoTimeline(
        spanHours = state.layout.spanHours,
        scrollPx = state.layout.scrollPx,
        tickSettingMinutes = state.settings.timelineTickMinutes,
        showNowLine = state.settings.showNowLine,
        nowMinuteOfToday = nowMinute,
        viewDateIsToday = state.isToday,
        eventMinHeight = state.settings.eventMinHeight.dp,
        viewDate = viewDate,
        originDayOffset = state.layout.originDayOffset,
        onOpenSettings = onOpenSettings,
        onScroll = onScroll,
        onZoom = onZoom,
        onDoubleTap = onDoubleTap,
        // D35：点日期标签切天。命中判定与"点到哪一天"在 TodoTimeline 内完成，
        // 这里只把绝对日期转成本页统一的 yyyy-MM-dd 字符串交给 ViewModel。
        //
        // 走 `onSelectDate` 而不是新增入口：日历对话框（本文件 L298）用的就是它，
        // 两条路径必须落到同一个「视图日期只由用户操作改变」的出口
        // （30 号文档第 9 节第 59 条），否则会出现两种改视图日期的手段、状态却不一致。
        //
        // D53：除了切视图日期，还要**弹簧滚到该天并居中**（原项目 `TodoScreen.kt:1941-2001`）。
        // 修复前这里只切日期，时间轴纹丝不动 —— 用户点了「20日」，上方列表换成 20 日，
        // 刻度尺却还停在原来那几天，看着像没反应。
        onLabelTap = { date, viewportWidth ->
            onSelectDate(TodoViewDate.format(date))
            onJumpToDate(viewportWidth, date)
        },
        blocks = blocks,
    )
}

/** 当前时刻（当天分钟数），仅在启用时每分钟推进；禁用返回 null（不画红线）。 */
@Composable
private fun rememberNowMinuteOfDay(enabled: Boolean): Double? {
    if (!enabled) return null
    var minute by remember { mutableIntStateOf(currentMinuteOfDay()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000L)
            minute = currentMinuteOfDay()
        }
    }
    return minute.toDouble()
}

private fun currentMinuteOfDay(): Int {
    val calendar = java.util.Calendar.getInstance()
    return calendar.get(java.util.Calendar.HOUR_OF_DAY) * 60 + calendar.get(java.util.Calendar.MINUTE)
}

/** 列表主体：骨架 / 错误 / 空态 / 议程 + 已完成分组。 */
@Composable
private fun ListBody(
    state: TodoUiState,
    onOpenTodo: (Long) -> Unit,
    onToggle: (AgendaItem.TodoRow) -> Unit,
    onDelete: (AgendaItem.TodoRow) -> Unit,
    onToggleCompletedGroup: () -> Unit,
    onNew: () -> Unit,
    onRetry: () -> Unit,
    onLongPressRow: (AgendaItem.TodoRow) -> Unit = {},
    onOpenCourseSheet: (AgendaItem.CourseRow) -> Unit = {},
    fontScaleLarge: Boolean = false,
) {
    when {
        // 加载 / 错误 / 空态：这三种状态下**依然要显示当前事项卡**
        // （用户此刻正在进行的事不该因为列表还没读完就消失）。
        // D30 起当前卡由 `NarrowBody`/`WideBody` 在列表卡**之外**渲染，
        // 所以这里只管占位内容；三种状态下当前卡照旧可见。
        state.loading || state.error || state.isEmpty ->
            ListPlaceholder(
                state = state,
                onNew = onNew,
                onRetry = onRetry,
                onOpenTodo = onOpenTodo,
                fontScaleLarge = fontScaleLarge,
            )
        else -> AgendaList(
            state = state,
            onOpenTodo = onOpenTodo,
            onToggle = onToggle,
            onDelete = onDelete,
            onToggleCompletedGroup = onToggleCompletedGroup,
            onLongPressRow = onLongPressRow,
            onOpenCourseSheet = onOpenCourseSheet,
            fontScaleLarge = fontScaleLarge,
        )
    }
}

/**
 * 列表占位态（加载中 / 错误 / 空态）。
 *
 * 当前事项卡**不在这里**画：D30 起窄屏由 `NarrowBody` 画在列表卡之外（三块形态），
 * 宽屏由 `WideBody` 画在列表上方。所以这三个分支只管各自的占位内容。
 */
@Composable
private fun ListPlaceholder(
    state: TodoUiState,
    onNew: () -> Unit,
    onRetry: () -> Unit,
    onOpenTodo: (Long) -> Unit,
    fontScaleLarge: Boolean,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // 当前事项卡**不在这里渲染**：窄屏由 `NarrowBody` 渲染在列表卡片之外
        // （列表 ｜ 当前卡 ｜ 时间轴，30 §2.2 形态 2）；宽屏由 `WideBody` 渲染在列表上方。
        // D30：删掉本处与 LazyColumn 内 item 的两份重复渲染。
        Box(modifier = Modifier.weight(1f)) {
            when {
                state.loading -> TodoSkeleton()
                state.error -> TodoErrorState(onRetry = onRetry)
                else -> TodoEmptyState(onAdd = onNew)
            }
        }
    }
}

/**
 * 议程列表（待办 / 课程 / 日程混排）+ **端点越界回弹**（D40）。
 *
 * ## 为什么不用 `nestedScroll`
 *
 * 复刻原项目 `TodoScreen.kt:1108-1112` 的实测结论：`LazyColumn` 到达端点后会把
 * `available` 全部消耗掉（报 0），并且**不再派发后续滚动事件**。`onPreScroll` 只被
 * 调一次（`dy=-6`），`onPostScroll` 的 `available` 恒为 0 —— 手指推 420px，内容只
 * 偏移 3px。所以 `nestedScroll` 这条路**从原理上做不出回弹**。
 *
 * ## 做法：`pointerInput` 在 Initial 通道手写
 *
 * 手势层自己判：只有当「列表已在端点 + 手指朝越界方向」时才
 * ① 累积 [dragOverscroll]（跟手）；② `consume()` 这段位移，防它继续传给列表（否则列表会抖）。
 * 松手后由 [LaunchedEffect] 里的弹簧回 0。
 *
 * ## 两个状态变量（原项目 `TodoScreen.kt:1121-1130` 逐字）
 *
 * · `dragOverscroll`：普通 `mutableFloatStateOf`，拖动期直接赋值。
 *   **不能**用 `Animatable`：它的 `snapTo` 挂 mutator 互斥锁，每个拖动事件各起一个
 *   协程会互相取消（原项目实测 30 个事件只有最后一个生效）。
 * · `settleOverscroll`：`Animatable`，只在松手后跑一次弹簧；能被干净打断并从当前值
 *   续弹，**不会闪位**。
 *
 * ## 位移只改绘制
 *
 * `Modifier.offset{}` 不改滚动位置 —— 计数与空态判断都读 `listState`，绝不能因为
 * 回弹让它们漂移（原项目 `M-14 §62.5`）。
 */
@Composable
private fun AgendaList(
    state: TodoUiState,
    onOpenTodo: (Long) -> Unit,
    onToggle: (AgendaItem.TodoRow) -> Unit,
    onDelete: (AgendaItem.TodoRow) -> Unit,
    onToggleCompletedGroup: () -> Unit,
    onLongPressRow: (AgendaItem.TodoRow) -> Unit = {},
    onOpenCourseSheet: (AgendaItem.CourseRow) -> Unit = {},
    fontScaleLarge: Boolean = false,
) {
    val listState = rememberLazyListState()

    // ── 越界回弹状态（D40）──────────────────────────────────────────────
    var dragOverscroll by remember { mutableFloatStateOf(0f) }
    val settleOverscroll = remember { Animatable(0f) }
    var overscrollActive by remember { mutableStateOf(false) }
    val shownOverscroll =
        if (dragOverscroll != 0f) dragOverscroll else settleOverscroll.value

    val overscrollMaxPx = with(LocalDensity.current) { OVERSCROLL_MAX_DP.dp.toPx() }

    val overscrollDrag = remember(listState, overscrollMaxPx) {
        Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var lastY = down.position.y
                    var active = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            // 手指抬起：交给弹簧（见下面的 LaunchedEffect）。
                            if (active) overscrollActive = true
                            break
                        }
                        val dy = change.position.y - lastY
                        lastY = change.position.y
                        if (dy == 0f) continue

                        val atTop = !listState.canScrollBackward
                        val atBottom = !listState.canScrollForward
                        val wantOver = (atTop && dy > 0f) || (atBottom && dy < 0f)
                        if (!wantOver && !active) continue

                        // 越推越推不动：阻尼衰减，但有保底。
                        val progress =
                            (abs(dragOverscroll) / overscrollMaxPx).coerceIn(0f, 1f)
                        val damping = (OVERSCROLL_DRAG_DAMPING * (1f - progress * 0.6f))
                            .coerceAtLeast(OVERSCROLL_DRAG_MIN_DAMPING)
                        val next = (dragOverscroll + dy * damping)
                            .coerceIn(-overscrollMaxPx, overscrollMaxPx)
                        if (next != dragOverscroll) {
                            dragOverscroll = next
                            active = true
                            // 吃掉这段位移，别让列表跟着抖。
                            change.consume()
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to overscrollActive }
            .collect { (inProgress, released) ->
                if (inProgress) return@collect
                if (!released) return@collect
                overscrollActive = false
                // 手指抬起：把跟手位移**交接**给弹簧，从当前值续弹（不跳变）。
                val handoff = dragOverscroll
                if (handoff != 0f) {
                    dragOverscroll = 0f
                    settleOverscroll.snapTo(handoff)
                }
                if (settleOverscroll.value == 0f) return@collect
                settleOverscroll.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(
                        // 0.7：一次轻微过冲 —— 纯临界阻尼(1.0)读起来像「弹回去」，
                        // 加一点过冲才像「弹性边界」。
                        dampingRatio = 0.7f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
            }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            // 端点回弹手势层（D40）
            .then(overscrollDrag)
            // 回弹位移只改**绘制**（`offset`），不改滚动位置
            .offset { IntOffset(0, shownOverscroll.roundToInt()) },
    ) {
        // 议程第一项就是议程本身（D30 起当前事项卡不再排在这里，见下方说明）。
        //
        // ⚠ **既定行为，不是缺陷**：当前卡对应的那条待办**仍会出现在议程里**，
        // 用户会看到同一条待办两次（一次是卡、一次是行）。
        // 这是刻意与规格对齐的结果，不是漏了去重：
        //   · 30 §6 L420「议程由四类来源合成：当天课程、当天待办（只含未完成）、
        //     当天命中的重复日程…」——**没有排除当前卡对应项**
        //   · 原项目 `TodoViewModel.kt:699` 的 `dayItems.filter { !it.done }` 同样不排除
        // 排掉它会让用户觉得「列表少了一条」，所以两边都不排。**不要把它当 bug 修掉。**
        // D30：当前事项卡不再作为议程首项渲染（改由 NarrowBody / WideBody 在卡片外渲染），
        // 否则窄屏会出现两份（列表内一份 + 卡片外一份）。
        items(state.agenda, key = { it.rowKey }) { item ->
            when (item) {
                is AgendaItem.TodoRow -> {
                    TodoRow(
                        row = item,
                        effectiveDone = state.effectiveDone(item),
                        sideTime = state.sideTimeOf(item),
                        onToggle = { onToggle(item) },
                        onClick = { onOpenTodo(item.id) },
                        onLongClick = { onLongPressRow(item) },
                    )
                    TodoRowDivider()
                }
                is AgendaItem.CourseRow -> {
                    ReadOnlyAgendaRow(
                        title = item.name,
                        subtitle = item.subtitle,
                        sideTime = item.sideTime,
                        barColor = palette(item.colorKey),
                        onClick = { onOpenCourseSheet(item) },
                    )
                    TodoRowDivider()
                }
                is AgendaItem.PlanRow -> {
                    ReadOnlyAgendaRow(
                        title = item.title,
                        subtitle = item.subtitle,
                        sideTime = item.sideTime,
                        barColor = palette(item.colorKey),
                        onClick = { onOpenTodo(item.planId) },
                    )
                    TodoRowDivider()
                }
            }
        }

        if (state.completed.isNotEmpty()) {
            item(key = "completed-header") {
                CompletedGroupHeader(
                    count = state.completed.size,
                    expanded = state.completedExpanded,
                    onClick = onToggleCompletedGroup,
                )
                TodoRowDivider()
            }
            if (state.completedExpanded) {
                items(state.completed, key = { "done-${it.id}" }) { item ->
                    TodoRow(
                        row = item,
                        effectiveDone = state.effectiveDone(item),
                        sideTime = state.sideTimeOf(item),
                        onToggle = { onToggle(item) },
                        onClick = { onOpenTodo(item.id) },
                    )
                    TodoRowDivider()
                }
            }
        }

        item(key = "bottom-spacer") {
            Spacer(Modifier.height(20.dp))
        }
    }
}

/**
 * 分割条（§3.3）：轨道 16dp 完全透明；胶囊 32×4dp；热区上下各扩 8dp。
 *
 * 有当前事项卡时，分割条 A **不得**做成禁用灰条（第 9 节第 22 条之后的交互表要求）。
 *
 * @param containerHeightPx 参与比例分配的可用高（px）。**必须传真实值**，
 *   它是像素→比例的唯一分母（D39：修复前写死 1000px，拖动速度约快 1.9 倍）。
 */
@Composable
fun TodoSplitter(
    containerHeightPx: Float,
    onDrag: (Double) -> Unit,
    onRelease: () -> Unit,
    onDoubleTap: () -> Unit,
    onDragStart: () -> Unit = {},
) {
    val interaction = remember { SplitterInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(Tokens.Dim.splitterHeight)
            .background(androidx.compose.ui.graphics.Color.Transparent)
            .pointerDrag(
                containerHeightPx = containerHeightPx,
                onStart = {
                    interaction.pressed = true
                    onDragStart()
                },
                onDragDelta = onDrag,
                onEnd = {
                    interaction.pressed = false
                    onRelease()
                },
                onDoubleTap = onDoubleTap,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .height(4.dp)
                // D12 修复：常态胶囊是**固定 32dp**，不是「屏宽的 25%」。
                // 30 §3.3 L146/L147 逐字：「胶囊 32×4dp」，按下/拖动时才「横向铺满整条轨道」。
                // 修复前写 `fillMaxWidth(0.25f)`，392.7dp 屏上量出 268~270px（=0.25×1080），
                // 而文档要求 32dp≈88px（原项目实测 88px）。
                .then(
                    if (interaction.pressed) {
                        Modifier.fillMaxWidth()
                    } else {
                        Modifier.width(32.dp)
                    },
                )
                .background(
                    if (interaction.pressed) Tokens.Color.handleActive else Tokens.Color.handle,
                    androidx.compose.foundation.shape.RoundedCornerShape(Tokens.Dim.radiusFull),
                ),
        )
    }
}

/** 分割条的按下态（按下填充与拖动是两个状态，第 9 节第 55 条）。 */
private class SplitterInteractionSource {
    /** 必须是 Compose 状态，否则按下态不会触发重组、胶囊不会变粗。 */
    var pressed by mutableStateOf(false)
}

/**
 * 分割条垂直拖动手势：把**像素**位移折算成**比例**增量。
 *
 * ## D39 修复点：分母必须是容器真实高度
 *
 * 修复前这里是 `onDragDelta((dragAmount / 1000f).toDouble())`——`1000f` 是
 * 「假设容器高 1000px」的硬编码。本机实际容器高 ≈ 1900~2000px（屏 2340px
 * 减状态栏/顶栏/底栏，见 [TodoSplitter] 的 `containerHeightPx` 传参），
 * 于是拖同样的 100px：
 * - 修复前得到 `0.100` 的比例增量；
 * - 真实应为 `100 / 1900 ≈ 0.053`。
 *
 * **即拖动速度约快 1.9 倍**，且换到别的分辨率上倍数还会变——它跟屏幕高度无关，
 * 所以是一条「在小屏上更疯、在大屏上更迟钝」的缺陷。
 *
 * ## 为什么分母用「内容容器」而不是「整屏」
 *
 * 比例最终吃进 `TodoLayoutMath.threeBlock / twoBlock` 的 `availableDp`（= 屏高 −
 * 状态栏 − 顶栏区 − 底栏 − 分割条 − 当前卡），不是整屏高。用整屏高算分母，
 * 结果会**偏小**（分母大 → 增量小 → 拖到底也走不满），实测偏差约 15~20%。
 * 所以调用点传的是与 `TodoLayoutMath` 同一份 `heights.availableDp` 换算出的 px。
 *
 * @param containerHeightPx 参与比例分配的可用高（px），≤0 时丢弃本次位移
 */
private fun Modifier.pointerDrag(
    containerHeightPx: Float,
    onStart: () -> Unit,
    onDragDelta: (Double) -> Unit,
    onEnd: () -> Unit,
    onDoubleTap: () -> Unit,
): Modifier = this.then(
    // key 必须带上分母：屏幕旋转 / 字体缩放会让可用高变化，
    // 用 pointerInput(Unit) 会一直用旧分母（原项目也踩过同类问题）。
    Modifier.pointerInput(containerHeightPx) {
        detectVerticalDragGestures(
            onDragStart = { onStart() },
            onDragEnd = { onEnd() },
            onDragCancel = { onEnd() },
        ) { change, dragAmount ->
            change.consume()
            // 分母非法时**不回调**：宁可这一帧不动，也不要写进 NaN/Infinity
            // 污染比例（clamp 只能挡住越界，挡不住 NaN 传播）。
            if (containerHeightPx > 0f) {
                onDragDelta((dragAmount / containerHeightPx).toDouble())
            }
        }
    },
).then(
    Modifier.pointerInput(Unit) {
        detectTapGestures(onDoubleTap = { onDoubleTap() })
    },
)

/** 列表区高度（供外部预览与调试）。 */
fun todoListHeightOf(state: TodoUiState, screenHeightDp: Double, fontScaleLarge: Boolean): Dp {
    val card = state.currentCard
    val cardHeight = if (fontScaleLarge) 88.0 else 64.0
    return if (card != null) {
        TodoLayoutMath.threeBlock(screenHeightDp, currentCardDp = cardHeight, timelineRatio = state.layout.timelineRatio).listDp.dp
    } else {
        TodoLayoutMath.twoBlock(screenHeightDp, listRatio = state.layout.listRatio).listDp.dp
    }
}
