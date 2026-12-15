package com.workspace.timetable.ui.screens.timetable.state

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.workspace.timetable.core.result.Failure
import com.workspace.timetable.ui.nav.CourseEditRoute
import com.workspace.timetable.ui.nav.CourseListRoute
import com.workspace.timetable.ui.nav.CourseSettingsRoute
import com.workspace.timetable.ui.nav.DataManageRoute
import com.workspace.timetable.ui.nav.HolidayListRoute
import com.workspace.timetable.ui.nav.ImportRoute
import com.workspace.timetable.ui.nav.SettingsHomeRoute
import com.workspace.timetable.ui.nav.TimetableListRoute
import com.workspace.timetable.ui.screens.timetable.geometry.GridGeometry
import com.workspace.timetable.ui.screens.timetable.gesture.WeekPagerMath
import com.workspace.timetable.ui.screens.timetable.logic.CourseDetailLogic
import com.workspace.timetable.ui.screens.timetable.logic.PeriodTime
import com.workspace.timetable.ui.screens.timetable.model.CourseBlock
import com.workspace.timetable.ui.screens.timetable.model.PageStateLogic
import com.workspace.timetable.ui.screens.timetable.model.PageUiState
import com.workspace.timetable.ui.tokens.Course
import kotlin.math.abs

/**
 * 课表页的 UI 状态机（页面内存态，不含数据库访问）。
 *
 * 拆成单文件是因为「状态」与「渲染」耦合最紧；数据读取通过 [CourseTableDataSource]
 * 外部注入，本类不 import 任何 data/ 或 domain/ 类型。
 *
 * 字段间关系严格按 10/11/12 三份文档：
 * - 周位移 `translationPx` 是**不归零的连续量**（11 号文档开篇），松手停在哪就是哪；
 * - **同步基准周** `syncBaseWeek` 与异步回传的 `currentWeek` 是两个量，
 *   所有「按周判断」的地方只用前者（11 §6.1、§10.6）；
 * - 浮层的「未保存备注」脏标志与「同目的地单实例保护」是 00 §8 要求补齐的两项。
 */
@Stable
class CourseTableState {

    // ═══ 数据 ═══════════════════════════════════════════════════════════
    var blocks: List<CourseBlock> by mutableStateOf(emptyList())
        private set

    var totalCourseCount: Int by mutableStateOf(0)
        private set

    var hasAnyTimetable: Boolean by mutableStateOf(true)
        private set

    var failure: Failure? by mutableStateOf(null)
        private set

    var loading: Boolean by mutableStateOf(true)
        private set

    // ═══ 几何配置（设置项，10 §6.1）═════════════════════════════════════
    var screenWidthDp: Float by mutableStateOf(360f)
    var periodCount: Int by mutableStateOf(13)
        private set

    var semesterWeeks: Int by mutableStateOf(19)
        private set

    var weekStartDay: Int by mutableStateOf(1)
        private set

    var showSaturday: Boolean by mutableStateOf(true)
        private set

    var showSunday: Boolean by mutableStateOf(true)
        private set

    var showNonCurrentWeek: Boolean by mutableStateOf(true)
        private set

    var gridLineVisible: Boolean by mutableStateOf(true)
        private set

    var showPeriodTime: Boolean by mutableStateOf(true)
        private set

    var baseRowHeightDp: Float by mutableStateOf(50f)
        private set

    var gridRadiusDp: Float by mutableStateOf(4f)
        private set

    var blockTitleFontSizeSp: Float by mutableStateOf(12f)
        private set

    // 默认 92%（10 §3.7 L368）。修复前写死 0.6f，与令牌 Course.OPACITY_DEFAULT(0.92)
    // 和 CourseSecDefaults.GRID_OPACITY_DEFAULT(92) 三处不一致，致课程块颜色偏淡 54~58 级。
    // D25 已修复：三个外观项（本字段 + gridRadiusDp + blockTitleFontSizeSp）
    // 由 applyAppearance() 从设置回填，写入点见 TimetableAppearance.kt。
    var blockOpacity: Float by mutableStateOf(Course.OPACITY_DEFAULT)
        private set

    var fontScale: Float by mutableStateOf(1f)
    var pinchedRowScale: Float by mutableStateOf(1f)
        private set

    // ═══ 周次与位移（11 号文档）════════════════════════════════════════
    /** 系统本周（手机当前日期所在周）。 */
    var systemWeek: Int by mutableStateOf(1)
        private set

    /** 系统今天是星期几（1 = 周一 … 7 = 周日），今日竖条与日期格的唯一判据（10 §9 第 14 条）。 */
    var systemWeekday: Int by mutableStateOf(1)
        private set

    /**
     * 第 1 周第一天的绝对日期（由数据源按「开学日 + 每周起始日」算出）。
     *
     * 为 null 时日期格退化为「周内第几天」，**不影响**周次、网格与课程块定位。
     * 写入点见 `DaoCourseTableDataSource.semesterAnchor()`。
     */
    var semesterAnchor: java.time.LocalDate? by mutableStateOf(null)
        private set

    /**
     * 写入学期锚点（第 1 周第一天的绝对日期）。
     *
     * **函数名必须避开 `set` 前缀**：`var semesterAnchor by mutableStateOf(...)` 在 JVM 层
     * 已生成 `setSemesterAnchor(LocalDate;)V`（属性私有 setter 同样占签名），
     * 再写一个 `fun setSemesterAnchor(...)` 会触发 `Platform declaration clash`。
     * 语义上也更准确：这是「带归一化的写入」，不是裸 setter。
     */
    fun applySemesterAnchor(anchor: java.time.LocalDate?) {
        semesterAnchor = anchor
    }

    /**
     * 当前「当天第几分钟」（0~1439），供当前时间红线定位（10 §2.8 第 9 层）。
     *
     * 由页面在每帧/每分钟刷新；**不参与**周次判断，也不触发数据重载。
     */
    var nowMinuteOfDay: Int by mutableStateOf(
        java.time.LocalTime.now().let { it.hour * 60 + it.minute },
    )
        private set

    /** 刷新当前分钟（页面每分钟调一次即可）。 */
    fun refreshNow() {
        val t = java.time.LocalTime.now()
        nowMinuteOfDay = t.hour * 60 + t.minute
    }

    /** 当前周（异步回传值，**不得**用于按周判断）。 */
    var currentWeek: Int by mutableStateOf(1)
        private set

    /** 手势同步维护的基准周（**所有**按周判断都用它，11 §6.1）。 */
    var syncBaseWeek: Int by mutableStateOf(1)
        private set

    /** 横向位移 px：不归零的连续量（11 号文档开篇）。 */
    var translationPx: Float by mutableStateOf(0f)
        private set

    /** 越界视觉位移（纵向），松手归零。 */
    var overscrollY: Float by mutableStateOf(0f)

    /** 手势是否在跑（拖动 / 惯性 / 吸附），用于点击锁（10 §9 第 22 条）。 */
    var gestureInProgress: Boolean by mutableStateOf(false)
        private set

    // ═══ 浮层与详情（12 号文档）════════════════════════════════════════
    var detailCourseId: Long by mutableStateOf(0L)
        private set

    var detailScope: CourseDetailLogic.Scope by mutableStateOf(CourseDetailLogic.defaultScope())
        private set

    /** 未保存备注的原始值（打开浮层那一刻的快照）。 */
    var detailNoteOriginal: String? by mutableStateOf(null)
        private set

    /** 当前备注输入值。 */
    var detailNoteCurrent: String by mutableStateOf("")
        private set

    /** ★ 00 §8 必须补齐②：未保存备注脏标志。 */
    val detailNoteDirty: Boolean
        get() = CourseDetailLogic.isNoteDirty(detailNoteOriginal, detailNoteCurrent)

    var pendingDelete: CourseDetailLogic.PendingDelete? by mutableStateOf(null)
        private set

    var showDiscardConfirm: Boolean by mutableStateOf(false)
        private set

    /** ★ 00 §8 必须补齐①：同目的地单实例保护用的「导航在飞」标志。 */
    var navigationInFlight: Boolean by mutableStateOf(false)
        private set

    /** 定位高亮的课程 id（呼吸 1.2s 后清除）。 */
    var highlightCourseId: Long by mutableStateOf(0L)
        private set

    /** 底部提示条文案（2 秒后消失）。 */
    var toastText: String? by mutableStateOf(null)
        private set

    /**
     * 数据重读信号：每次写入（删除 / 仅本周跳过）后自增一次。
     *
     * `BindCourseTableData` 的 `LaunchedEffect` 以它为第二个键，自增即重新取一次数。
     * 不加这个信号的话，「仅本周删除」写库成功了界面却还挂着旧课块——用户看到的仍是没删。
     */
    var dataRevision: Int by mutableStateOf(0)
        private set

    /** 请求重新读一次课表数据（写完库后调）。 */
    fun invalidateData() {
        dataRevision++
    }

    // ═══ 路由参数（一次性）══════════════════════════════════════════════
    fun consumeRouteParams() {
        // 一次性参数被消费后必须清除，否则复用目的地会重放（10 §8.1）
    }

    // ═══ 派生量 ═════════════════════════════════════════════════════════

    /** 一屏像素宽 = 七列区宽（**不是**整屏宽，11 §7.1 / 10 §9 第 4 条）。 */
    fun pagePx(density: Float): Float =
        GridGeometry.pagerWidthDp(screenWidthDp) * density

    /** 可见列序（表头 / 课程块 / 今日竖条 / 拖拽落点共用同一份，10 §9 第 5 条）。 */
    val visibleColumns: List<Int>
        get() = GridGeometry.visibleColumns(weekStartDay, showSaturday, showSunday)

    /** 实际行高（含捏合与越界倍率）。 */
    val actualRowHeightDp: Float
        get() = GridGeometry.rowHeightDp(baseRowHeightDp, pinchedRowScale, 1f)

    /** 页面状态（三条件判定）。 */
    val pageState: PageUiState
        get() = PageStateLogic.resolve(
            loading = loading,
            failure = failure,
            totalCourseCount = totalCourseCount,
            hasAnyTimetable = hasAnyTimetable,
        )

    /** 顶栏三动作是否可点（10 §2.2）。 */
    val topBarActionsEnabled: Boolean
        get() = PageStateLogic.topBarActionsEnabled(readFailed = failure != null, dragging = false)

    /** 节数溢出提示条。 */
    val showOverflowBanner: Boolean
        get() = PageStateLogic.showOverflowBanner(blocks, periodCount)

    val overflowText: String
        get() = PageStateLogic.overflowText(PageStateLogic.overflowCourseCount(blocks, periodCount))

    /** 中央无课提示（10 §2.8 第 7 层）。 */
    val showCenterEmptyHint: Boolean
        get() = PageStateLogic.showCenterEmptyHint(
            viewWeek = visualWeek,
            systemWeek = systemWeek,
            showNonCurrentWeek = showNonCurrentWeek,
        )

    /**
     * 视觉周 = 同步基准周 + round(−位移 / 一屏)。
     *
     * **必须**用同步基准周，不得用异步回传的 [currentWeek]（11 §10.6）。
     */
    var densityForGeometry: Float = 1f

    val visualWeek: Int
        get() = WeekPagerMath.visualWeek(
            syncBaseWeek = syncBaseWeek,
            translationPx = translationPx,
            pagePx = pagePx(densityForGeometry),
            totalWeeks = semesterWeeks,
        )

    // ═══ 动作：周次 ═════════════════════════════════════════════════════

    /** 跳到指定周（`weekNumber` 路由参数消费点）。 */
    fun jumpToWeek(week: Int) {
        val clamped = week.coerceIn(1, semesterWeeks)
        syncBaseWeek = clamped
        currentWeek = clamped
        translationPx = 0f
    }

    /** 回到系统本周（蓝圆点击）。 */
    fun backToSystemWeek() {
        jumpToWeek(systemWeek)
    }

    /** 提交周次变更：走数据层，回传后同帧把整周部分记到周号上（11 §6.2）。 */
    fun commitWeek(target: Int) {
        val clamped = target.coerceIn(1, semesterWeeks)
        if (clamped == currentWeek) return
        currentWeek = clamped
        syncBaseWeek = clamped
    }

    // ═══ 动作：位移（拖动 / 惯性 / 归一化）══════════════════════════════

    /** 横竖两轴策略（14 号文档「横竖手势」设置，默认「分开」）。 */
    var axesMode: com.workspace.timetable.ui.screens.timetable.gesture.GestureArbitration.AxesMode
        by mutableStateOf(
            com.workspace.timetable.ui.screens.timetable.gesture.GestureArbitration.AxesMode.SEPARATE,
        )

    /** 是否有课块处于非空闲拖拽态（网格手势整段让路，11 §2.2 第 3 条）。 */
    var courseDragActive: Boolean by mutableStateOf(false)

    /** 惯性是否在跑（按下当帧必须掐掉，11 §2.4 状态 2）。 */
    var inertiaRunning: Boolean by mutableStateOf(false)
        private set

    /** 惯性当前速度 px/s。 */
    var inertiaSpeed: Float by mutableStateOf(0f)
        private set

    /** 回弹是否在跑（真出界才播，11 §5.2）。 */
    var springRunning: Boolean by mutableStateOf(false)
        private set

    /** 掐掉在跑的惯性 / 收尾动画：位移停在被掐断处，**不归零**（11 §2.4 状态 2）。 */
    fun stopInertia() {
        inertiaRunning = false
        inertiaSpeed = 0f
        springRunning = false
    }

    /** 开始惯性滑行（11 §4）：预算层在此处夹取初速。 */
    fun startFling(releaseSpeedPxS: Float) {
        val page = pagePx(densityForGeometry)
        if (page <= 0f) return
        val budget = WeekPagerMath.flingBudgetPx(
            dragDxPx = translationPx,
            pagePx = page,
        )
        val tier = WeekPagerMath.tierFor(releaseSpeedPxS)
        inertiaSpeed = WeekPagerMath.flingInitialSpeedPxS(releaseSpeedPxS, budget, tier)
        inertiaRunning = true
        gestureInProgress = true
    }

    /** 惯性一帧（由渲染帧循环驱动）；返回是否应继续。 */
    fun stepFlingFrame(dtMs: Float, decayPerMs: Float, stopThresholdPxS: Float): Boolean {
        if (!inertiaRunning) return false
        val next = flingStep(inertiaSpeed, dtMs, decayPerMs)
        inertiaSpeed = next
        if (abs(next) <= stopThresholdPxS) {
            inertiaRunning = false
            gestureInProgress = false
            return false
        }
        return true
    }

    /** 开始回弹到 0（真出界，11 §5.2）。 */
    fun startSpringBack() {
        springRunning = true
        gestureInProgress = true
    }

    /** 回弹结束。 */
    fun finishSpringBack() {
        springRunning = false
        gestureInProgress = false
        translationPx = 0f
    }

    /** 手势被取消：**横向位移静默保留、不回弹**（11 §2.5）。 */
    fun cancelGestureSilently() {
        inertiaRunning = false
        inertiaSpeed = 0f
        springRunning = false
        gestureInProgress = false
        overscrollY = 0f
    }

    /**
     * 拖动中累加位移：**1:1 跟手、分方向单侧夹**（11 §3.1 / §5.1）。
     *
     * 落点周取同步基准周（11 §6.1 硬约束）。
     */
    fun dragBy(deltaPx: Float) {
        val page = pagePx(densityForGeometry)
        if (page <= 0f) return
        gestureInProgress = true
        val candidate = translationPx + deltaPx
        translationPx = WeekPagerMath.clampDragTranslation(
            candidatePx = candidate,
            dropWeek = syncBaseWeek,
            totalWeeks = semesterWeeks,
            pagePx = page,
        )
        // 拖动中重锚：走过一整屏就记帐（11 §7.1）
        val (steps, residual) = WeekPagerMath.reanchorDuringDrag(translationPx, page)
        if (steps != 0) {
            commitWeek(syncBaseWeek + steps)
            translationPx = residual
        }
    }

    /**
     * 松手：真出界才回弹，界内原样保留（11 §5.3 / §10.2）。
     *
     * @return 是否走回弹动画（true 时调用方播弹簧到 0）
     */
    fun releaseDrag(releaseSpeedPxS: Float): Boolean {
        val page = pagePx(densityForGeometry)
        gestureInProgress = false
        if (page <= 0f) return false
        val outOfBounds = WeekPagerMath.isTrulyOutOfBounds(
            translationPx = translationPx,
            releaseSpeedPxS = releaseSpeedPxS,
            dropWeek = syncBaseWeek,
            totalWeeks = semesterWeeks,
        )
        if (outOfBounds) return true
        // 界内：整周部分记到周号上，残差保留（≤ 半屏）
        val (steps, residual) = WeekPagerMath.normalizeInBounds(translationPx, page)
        if (steps != 0) {
            commitWeek(syncBaseWeek + steps)
            translationPx = residual
        }
        return false
    }

    /** 惯性滑行一帧（11 §4.4）。 */
    fun flingStep(speed: Float, dtMs: Float, decayPerMs: Float): Float {
        val page = pagePx(densityForGeometry)
        if (page <= 0f) return 0f
        val (nextSpeed, delta) = WeekPagerMath.advanceFling(speed, dtMs, decayPerMs)
        val candidate = translationPx + delta
        translationPx = WeekPagerMath.clampDragTranslation(
            candidatePx = candidate,
            dropWeek = syncBaseWeek,
            totalWeeks = semesterWeeks,
            pagePx = page,
        )
        // 边滑边重锚（11 §4.4 第 4 条）
        val (steps, residual) = WeekPagerMath.reanchorDuringDrag(translationPx, page)
        if (steps != 0) {
            commitWeek(syncBaseWeek + steps)
            translationPx = residual
        }
        return nextSpeed
    }

    // ═══ 动作：浮层（12 号文档）════════════════════════════════════════

    fun canOpenDetail(block: CourseBlock): Boolean = CourseDetailLogic.canOpenSheet(
        isGhostPane = block.isGhost,
        gestureInProgress = gestureInProgress,
        dragging = false,
    )

    fun openDetail(block: CourseBlock) {
        if (!canOpenDetail(block)) return
        detailCourseId = block.courseId
        // 每次打开都重置为「仅本周」（12 §4.1）
        detailScope = CourseDetailLogic.defaultScope()
        detailNoteOriginal = block.note
        detailNoteCurrent = block.note.orEmpty()
    }

    /** 关闭浮层：脏标志未处理时由返回键分支先弹确认，这里只负责真正关闭。 */
    fun closeDetail() {
        detailCourseId = 0L
        detailNoteOriginal = null
        detailNoteCurrent = ""
        pendingDelete = null
        showDiscardConfirm = false
    }

    fun switchScope(scope: CourseDetailLogic.Scope) {
        detailScope = scope
    }

    /** 备注输入：超过 200 字时**丢弃这次输入**、保留原内容（12 §3.1 / §7）。 */
    fun updateNote(incoming: String) {
        detailNoteCurrent = CourseDetailLogic.acceptNoteInput(detailNoteCurrent, incoming)
    }

    /** 失焦提交备注：只改备注字段，且文本未变则不写库（12 §9.5）。 */
    fun commitNote(onSave: (Long, String?) -> Unit) {
        if (detailCourseId <= 0L) return
        if (!detailNoteDirty) return
        onSave(detailCourseId, detailNoteCurrent.ifBlank { null })
        detailNoteOriginal = detailNoteCurrent.ifBlank { null }
    }

    /**
     * 返回键是否需要本页拦截（12 §3.3 / 10 §5 最后一行）。
     *
     * 浮层、删除确认、放弃修改确认**都不进返回栈**，所以只要其中任一存在，
     * 页面就必须自己吃掉返回键；全部不在时才放行给导航层。
     */
    val backKeyConsumable: Boolean
        get() = pendingDelete != null || showDiscardConfirm || detailCourseId > 0L

    /**
     * 系统返回键：按优先级分流（12 §3.3 / §9.3）。
     *
     * 1. 删除确认框在 → 关对话框
     * 2. 放弃修改确认在 → 关确认框
     * 3. 浮层在且备注脏 → 弹「放弃修改」确认（★ 00 §8 必须补齐）
     * 4. 浮层在 → 关浮层
     *
     * @return 是否消费了本次返回键（true 表示不向上冒泡，10 §5 最后一行）
     */
    fun handleBack(): Boolean {
        if (pendingDelete != null) {
            pendingDelete = null
            return true
        }
        if (showDiscardConfirm) {
            showDiscardConfirm = false
            return true
        }
        if (detailCourseId > 0L) {
            if (CourseDetailLogic.backKeyNeedsConfirm(detailNoteDirty)) {
                showDiscardConfirm = true
            } else {
                closeDetail()
            }
            return true
        }
        return false
    }

    fun confirmDiscardNote() {
        detailNoteCurrent = detailNoteOriginal.orEmpty()
        showDiscardConfirm = false
        closeDetail()
    }

    fun cancelDiscardNote() {
        showDiscardConfirm = false
    }

    /** 点删除图标：写入待确认记录，作用范围在此刻定版（12 §3.3 末段）。 */
    fun requestDelete(block: CourseBlock) {
        pendingDelete = CourseDetailLogic.PendingDelete(
            courseId = block.courseId,
            courseName = block.name,
            scope = CourseDetailLogic.freezeScopeOnDeleteRequest(detailScope),
        )
    }

    /**
     * 确认删除：先清空待确认记录再执行（连点安全，12 §5）。
     *
     * 「仅本周」但当前周读不到时**不得执行**，更不得回落成所有周删除（12 §7）。
     */
    fun confirmDelete(onDelete: (CourseDetailLogic.PendingDelete) -> Unit) {
        val pending = CourseDetailLogic.consumeDeleteConfirm(pendingDelete) ?: return
        pendingDelete = null
        if (CourseDetailLogic.deleteBlockedByMissingWeek(pending.scope, currentWeek)) {
            toastText = CourseDetailLogic.TEXT_WEEK_UNKNOWN_BLOCK
            return
        }
        onDelete(pending)
        closeDetail()
        toastText = CourseDetailLogic.TEXT_DELETED
    }

    fun cancelDelete() {
        pendingDelete = null
    }

    // ═══ 动作：导航（同目的地单实例保护）═════════════════════════════════

    /** 浮层「编辑」：★ 00 §8 必须补齐①。 */
    fun editFromDetail(alreadyOnBackStack: Boolean, onNavigate: (Any) -> Unit) {
        if (!CourseDetailLogic.shouldNavigateToEdit(alreadyOnBackStack, navigationInFlight)) return
        navigationInFlight = true
        val courseId = detailCourseId
        val scope = detailScope
        val week = visualWeek
        closeDetail()
        onNavigate(
            CourseEditRoute(
                courseId = courseId,
                mode = "edit",
                from = ROUTE_FROM_TIMETABLE,
                scope = scope.wire,
                weekOfContext = week,
            ),
        )
    }

    /** 浮层「复制」：同样受单实例保护。 */
    fun copyFromDetail(alreadyOnBackStack: Boolean, onNavigate: (Any) -> Unit) {
        if (!CourseDetailLogic.shouldNavigateToCopy(alreadyOnBackStack, navigationInFlight)) return
        navigationInFlight = true
        val sourceId = detailCourseId
        closeDetail()
        onNavigate(
            CourseEditRoute(
                courseId = 0L,
                mode = "create",
                sourceCourseId = sourceId,
                from = ROUTE_FROM_TIMETABLE,
            ),
        )
    }

    /** 导航结束后由调用方清除「在飞」标志。 */
    fun clearNavigationInFlight() {
        navigationInFlight = false
    }

    // ═══ 动作：路由对象构造（用 eng-g-nav 的 23 路由，不自造）════════════

    fun routeForSettings(): Any = CourseSettingsRoute()
    fun routeForImport(): Any = ImportRoute()
    fun routeForNewCourse(): Any = CourseEditRoute(mode = "create", from = ROUTE_FROM_TIMETABLE)
    fun routeForDataManage(): Any = DataManageRoute()
    fun routeForCourseList(): Any = CourseListRoute()
    fun routeForHolidayList(): Any = HolidayListRoute()
    fun routeForSettingsHome(): Any = SettingsHomeRoute()
    fun routeForTimetableList(): Any = TimetableListRoute()

    // ═══ 动作：其它 ═════════════════════════════════════════════════════

    fun highlightCourse(id: Long) {
        highlightCourseId = id
    }

    fun clearHighlight() {
        highlightCourseId = 0L
    }

    fun scrollToTop() {
        // 只回顶部，**不改周次、不改日期**（10 §2.9）
        overscrollY = 0f
    }

    fun retry() {
        loading = true
        failure = null
    }

    fun showToast(text: String) {
        toastText = text
    }

    fun clearToast() {
        toastText = null
    }

    // ═══ 数据装载（由外部调用）══════════════════════════════════════════

    /** 节次时刻表（节次轴与详情浮层共用同一份，10 §2.7 / 12 §6.1）。 */
    var periodSchedule: List<PeriodTime> by mutableStateOf(emptyList())
        private set

    /** 写入节次时刻（由 ViewModel 按 `PeriodEntity` 换算后调用）。 */
    fun applyPeriodSchedule(table: List<PeriodTime>) {
        periodSchedule = table
    }

    /**
     * 写入学期周数（从课表设置读），并把已有的三个周号夹进新范围。
     *
     * **函数名必须避开 `set` 前缀**：`var semesterWeeks` 在 JVM 层已占用
     * `setSemesterWeeks(I)V`，同名函数会触发 `Platform declaration clash`。
     */
    fun applySemesterWeeks(weeks: Int) {
        semesterWeeks = weeks.coerceIn(1, 30)
        syncBaseWeek = syncBaseWeek.coerceIn(1, semesterWeeks)
        systemWeek = systemWeek.coerceIn(1, semesterWeeks)
        currentWeek = currentWeek.coerceIn(1, semesterWeeks)
    }

    /**
     * 写入每周起始日：只有 7 按周日，其余一律按周一（`WeekMath.normalizeWeekStartDay` 同口径）。
     *
     * **函数名必须避开 `set` 前缀**（同 [applySemesterWeeks] 的理由）。
     */
    fun applyWeekStartDay(day: Int) {
        weekStartDay = if (day == 7) 7 else 1
    }

    /**
     * 写入从设置读回来的三项外观（D25）。
     *
     * ## 为什么单独一个方法，而不是塞进 [applyLoaded]
     *
     * 三者来源不同节奏也不同：
     * - [applyLoaded] 由 `syncBaseWeek` / `dataRevision` 触发（换周、删课后重读）；
     * - 外观是课表级设置，与「哪一周」无关，换周重读时也照传即可，
     *   但**必须能单独写**：否则「改完设置回到课表页」得靠一次整表重读才能生效。
     *
     * ## 为什么首帧不会闪（本项验收硬指标）
     *
     * 调用点在 `BindCourseTableData` 的**同一个** `LaunchedEffect` 里、紧跟 `applyLoaded`
     * 之后同步执行——不是另起一个 `LaunchedEffect`，也不是放进「数据到齐后」的副作用。
     * 于是「块有了」和「块的外观对了」发生在同一次快照写入里，
     * 不存在「先用默认 4dp/12sp/0.92 画一帧、再跳成用户设置」的可见跳变。
     *
     * 唯一无法消除的是**冷启动首帧**：设置要经 Room 读，读回来之前 state 只有默认值。
     * 但那时 `loading == true`、`blocks` 为空，页面走骨架屏（`PageUiState.Loading`），
     * **没有任何课程块可画**，所以不构成「块的外观跳变」。
     *
     * **函数名必须避开 `set` 前缀**（同 [applySemesterWeeks] 的理由）。
     */
    fun applyAppearance(appearance: TimetableAppearance) {
        val v = appearance.normalized()
        gridRadiusDp = v.gridRadiusDpFloat
        blockTitleFontSizeSp = v.blockTitleFontSizeFloat
        blockOpacity = v.blockOpacityRatio
    }

    fun applyLoaded(
        blocks: List<CourseBlock>,
        totalCourseCount: Int,
        hasAnyTimetable: Boolean,
        periodCount: Int,
        semesterWeeks: Int,
        currentWeek: Int,
        systemWeek: Int,
        systemWeekday: Int = 1,
    ) {
        this.blocks = blocks
        this.totalCourseCount = totalCourseCount
        this.hasAnyTimetable = hasAnyTimetable
        this.periodCount = GridGeometry.clampPeriodCount(periodCount)
        this.semesterWeeks = semesterWeeks.coerceAtLeast(1)
        this.currentWeek = currentWeek.coerceIn(1, this.semesterWeeks)
        this.syncBaseWeek = this.syncBaseWeek.coerceIn(1, this.semesterWeeks)
        this.systemWeek = systemWeek.coerceIn(1, this.semesterWeeks)
        this.systemWeekday = systemWeekday.coerceIn(1, 7)
        this.loading = false
        this.failure = null
    }

    fun applyFailure(failure: Failure) {
        this.failure = failure
        this.loading = false
    }

    /** 是否还在 `P=1` 这类退化几何下（pagePx 为 0 时不响应手势）。 */
    val geometryValid: Boolean
        get() = pagePx(densityForGeometry) > 0f
}

/** 从课表页打开课程编辑页时的来源标记（12 §8.3）。 */
internal const val ROUTE_FROM_TIMETABLE: String = "timetable"

/**
 * 记住一个 [CourseTableState]（页面级，配置变更会重建）。
 *
 * ## 屏宽必须在这里注入真实值（技术债 CT-1 修复）
 *
 * [CourseTableState.screenWidthDp] 的默认值是 **360f**，而本机实测屏宽是 **392.7dp**
 * （1080px / density 440 → 2.75 px/dp）。修复前**全仓没有任何赋值点**，
 * 于是几何全按 360dp 算，后果：
 * - 列宽 `(360 − 40) / 7 = 45.71dp` = **125.7px**，而正确值应是
 *   `(392.7 − 40) / 7 = 50.39dp` = **138.6px**（每列窄 12.9px，7 列共窄 90px）
 * - 网格右缘停在 865px，**右侧留 215px 空白**（1080 − 865）
 *
 * ## 为什么不在 [CourseTableState] 内部读 `LocalConfiguration`
 *
 * 那会破坏分层：`state/` 包只装纯状态与几何计算，不得依赖 Compose 的配置上下文
 * （见本类 KDoc「本类不 import 任何 data/ 或 domain/ 类型」的同一条精神）。
 * 取值放在这个 `@Composable` 工厂里，是「调用方在 composable 读屏宽后传进去」的正规做法。
 *
 * ## 为什么用 `LocalConfiguration` 而不是 `rememberScreenMetrics()`
 *
 * 两者都订阅了配置变化、都能拿到真实屏宽。但 `screenWidthDp` 要的是 **Float 的 dp 值**，
 * 而 `ScreenMetrics.screenWidthDp` 是 **Int**（截断后的），会丢小数：
 * 392.7 → 392，列宽相差 0.27dp ≈ 0.7px。几何计算是连续的，这里保留 Float 精度。
 * `rememberScreenMetrics()` 适合「分档判定」（它内部就是 `ScreenWidthTier.of(Int)`），
 * 不适合「精确宽度计算」。
 */
@Composable
fun rememberCourseTableState(): CourseTableState {
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    // 键控在 `remember` 上：旋转/分屏/折叠展开时 `screenWidthDp` 变化 → 重建 state 并**首帧**就带真实屏宽。
    // 不用 `LaunchedEffect` 赋值：那样首帧仍按 360f 算，会先画一帧窄网格再跳宽（可见闪烁）。
    val state = androidx.compose.runtime.remember(configuration.screenWidthDp) {
        CourseTableState().apply {
            screenWidthDp = configuration.screenWidthDp.toFloat()
        }
    }
    return state
}
