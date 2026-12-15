package com.workspace.timetable.ui.screens.todo

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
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
        onBackToToday = viewModel::onBackToToday,
        onOpenTimelineSettings = { viewModel.setTimelineSheetOpen(true) },
        onRetry = viewModel::reload,
        onDragSplitterA = viewModel::onDragSplitterA,
        onDragSplitterB = viewModel::onDragSplitterB,
        onSplitterRelease = viewModel::onSplitterRelease,
        onDoubleTapSplitter = viewModel::onDoubleTapSplitter,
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
    onBackToToday: () -> Unit,
    onOpenTimelineSettings: () -> Unit,
    onRetry: () -> Unit,
    onDragSplitterA: (Double) -> Unit,
    onDragSplitterB: (Double) -> Unit,
    onSplitterRelease: (TodoLayoutState.SplitterKind) -> Unit,
    onDoubleTapSplitter: (TodoLayoutState.SplitterKind) -> Unit,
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
                    onLongPressRow = overlays.onLongPressRow,
                    onOpenCourseSheet = overlays.onOpenCourseSheet,
                    timelineGestures = timelineGestures,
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
    onLongPressRow: (AgendaItem.TodoRow) -> Unit = {},
    onOpenCourseSheet: (AgendaItem.CourseRow) -> Unit = {},
    timelineGestures: TodoTimelineGestures,
) {
    val card = state.currentCard
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val heightDp = maxHeight.value.toDouble()

        // 布局形态（D16 修复：当前事项卡**在列表卡内部顶部**，不再占独立高度）。
        //
        // 原项目 `TodoScreen.kt:236-247`：当前卡渲染在「灰色圆角框（装待办列表的容器）」
        // **内部第一项**，与待办行同一个 LazyColumn。所以：
        //   · 视觉上不会出现「卡片外面一条裸行 + 下方大片空白」
        //   · **分割条只有一条**（列表 ｜ 时间轴），因为没有第三块
        // 修复前把当前卡放在 `TodoListCard` 之外、`TodoSplitter(A)` 之后，
        // 结果同时出现「列表卡下一条分割条」+「当前卡下一条分割条」= 两条（半形态 1 半形态 2）。
        //
        // 高度也因此退回**两块**算法（30 §2.1 L48）：可用高 = 屏高 − 分割条 16dp，
        // 列表 = 可用高 × 比例 A，时间轴 = 其余。当前卡的高度由列表内部承担，不单独扣。
        val heights: TodoLayoutMath.Heights = TodoLayoutMath.twoBlock(
            screenHeightDp = heightDp,
            listRatio = state.layout.listRatio,
        )

        Column(modifier = Modifier.fillMaxSize()) {
            TodoListCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heights.listDp.dp),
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

            TodoSplitter(
                onDrag = onDragSplitterA,
                onRelease = { onSplitterRelease(TodoLayoutState.SplitterKind.A) },
                onDoubleTap = { onDoubleTapSplitter(TodoLayoutState.SplitterKind.A) },
            )

            Box(modifier = Modifier.fillMaxWidth().height(heights.timelineDp.dp)) {
                TimelineBody(
                    state = state,
                    onOpenSettings = onOpenTimelineSettings,
                    onScroll = timelineGestures.onScroll,
                    onZoom = timelineGestures.onZoom,
                    onDoubleTap = timelineGestures.onDoubleTap,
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
) {
    Row(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .weight(0.6f),
        ) {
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
 * 列表占位态（加载中 / 错误 / 空态）+ 当前事项卡。
 *
 * 抽出来是因为这三个分支都要「先画当前卡、再画各自的占位内容」，
 * 且当前卡固定在**列表卡内部顶部**（D16）。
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
        state.currentCard?.let { card ->
            CurrentEventCardRow(
                card = card,
                onClick = { onOpenTodo(card.targetId) },
                tall = fontScaleLarge,
            )
        }
        Box(modifier = Modifier.weight(1f)) {
            when {
                state.loading -> TodoSkeleton()
                state.error -> TodoErrorState(onRetry = onRetry)
                else -> TodoEmptyState(onAdd = onNew)
            }
        }
    }
}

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
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        // 当前事项卡是列表的**第一项**（D16，原项目 `TodoScreen.kt:237-247` 同结构）。
        //
        // 放在 LazyColumn 内部而不是外层 Column，有两个直接后果：
        //   · 它是列表内容的一部分，随列表一起滚动，不会在列表卡外悬成一条裸行
        //   · 分割条只剩「列表 ｜ 时间轴」一条，不再出现两条（半形态 1 半形态 2）
        //
        // ⚠ **既定行为，不是缺陷**：当前卡对应的那条待办**仍会出现在下面的议程里**，
        // 用户会看到同一条待办两次（一次是卡、一次是行）。
        // 这是刻意与规格对齐的结果，不是漏了去重：
        //   · 30 §6 L420「议程由四类来源合成：当天课程、当天待办（只含未完成）、
        //     当天命中的重复日程…」——**没有排除当前卡对应项**
        //   · 原项目 `TodoViewModel.kt:699` 的 `dayItems.filter { !it.done }` 同样不排除
        // 排掉它会让用户觉得「列表少了一条」，所以两边都不排。**不要把它当 bug 修掉。**
        state.currentCard?.let { card ->
            item(key = "current-event-card") {
                CurrentEventCardRow(
                    card = card,
                    onClick = { onOpenTodo(card.targetId) },
                    tall = fontScaleLarge,
                )
            }
        }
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
 */
@Composable
fun TodoSplitter(
    onDrag: (Double) -> Unit,
    onRelease: () -> Unit,
    onDoubleTap: () -> Unit,
) {
    val interaction = remember { SplitterInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(Tokens.Dim.splitterHeight)
            .background(androidx.compose.ui.graphics.Color.Transparent)
            .pointerDrag(
                onStart = { interaction.pressed = true },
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
 * 极简拖动手势（不引入额外依赖）：水平/垂直位移按压力方向折算成比例增量。
 *
 * 说明：真实的「跟手 + 越界 0.5 倍 + 双击复位」组合手势由后续封装；
 * 该函数只暴露 [onDragDelta] 与 [onDoubleTap] 两个语义回调，算法在上面一层（TodoLayoutMath）。
 */
private fun Modifier.pointerDrag(
    onStart: () -> Unit,
    onDragDelta: (Double) -> Unit,
    onEnd: () -> Unit,
    onDoubleTap: () -> Unit,
): Modifier = this.then(
    Modifier.pointerInput(Unit) {
        detectVerticalDragGestures(
            onDragStart = { onStart() },
            onDragEnd = { onEnd() },
            onDragCancel = { onEnd() },
        ) { change, dragAmount ->
            change.consume()
            onDragDelta((dragAmount / 1000f).toDouble())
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
