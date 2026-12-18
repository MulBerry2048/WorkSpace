package com.workspace.timetable.ui.screens.timetable.state

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.workspace.timetable.core.result.Failure
import com.workspace.timetable.domain.course.CourseDragLanding
import com.workspace.timetable.domain.course.CourseDragMath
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
import com.workspace.timetable.ui.screens.timetable.logic.WeekAnimA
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
 * **D34 唯一例外**：`domain/course/CourseDragLanding` 与 `CourseDragMath`。
 * 两者是**纯值函数包**（零 DAO、零 Android、零 Compose 依赖，可在纯 JVM 上断言），
 * 与 `domain/time/WeekMath`、`screens/course/logic/SettingsBounds` 同一性质——
 * 本类允许依赖「纯逻辑包」，禁止的只是 `data/` 与 `domain/` 下的仓储/实体类型。
 * 拖拽的坐标换算与落点判定必须能被单测钉住（模拟器无法可靠注入连续手势），
 * 若把它们写在本类里就再也测不了。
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
     * 当前课表名（D58：周次卡片 C-30 小卡要用「默认时间表 · 切换」）。
     *
     * 原工程读 `state.timetable?.name`，本工程状态里此前**没有**这个字段，
     * 于是周次卡片的摘要小卡无从渲染。空串表示「还没建课表」，
     * 由 UI 决定显示文案（原工程显示「未创建课表」）。
     */
    var timetableName: String by mutableStateOf("")
        private set

    /** 写入课表名（写入点：`applyLoaded`）。 */
    fun applyTimetableName(name: String) {
        timetableName = name
    }

    /**
     * 当前周是否就是「系统本周」。
     *
     * 周次卡片的「回到本周」只在**非本周**时渲染（原工程 `M-06 §3/§4`：
     * 是本周时不占位，标题带布局不跳动）。
     */
    val isThisWeek: Boolean get() = currentWeek == systemWeek

    /**
     * 周次卡片（M-06）是否展开（D58）。
     *
     * 原工程点顶栏齿轮弹出的是**这张卡**，不是直接进课表设置页。
     * 卡片自带「跳转到 / 回到本周 / 课表摘要 / 四宫格入口」，
     * 课表设置只是四宫格里的一项。
     */
    var weekCardOpen: Boolean by mutableStateOf(false)
        private set

    /**
     * 开/关周次卡片。
     *
     * **函数名必须避开 `set` 前缀**：`var weekCardOpen by mutableStateOf(...)` 在 JVM 层
     * 已生成 `setWeekCardOpen(Z)V`（属性私有 setter 同样占签名），
     * 再写一个 `fun setWeekCardOpen(...)` 会触发 `Platform declaration clash`。
     * 本文件里 [applySemesterWeeks] / [applyWeekStartDay] 出于同一原因也避开了 `set`。
     */
    fun toggleWeekCard(open: Boolean) {
        weekCardOpen = open
    }

    /**
     * 周卡「跳转到」弹层是否打开（D73）。
     *
     * ## 为什么需要这个状态
     *
     * 周卡上「跳转到」这个文字按钮原来接成
     * `toggleWeekCard(false)` + `jumpToWeek(visualWeek)` —— 关掉卡片、跳到**当前周**，
     * 也就是点了等于没动。注释写的「复用抽屉里的周次选择」从未实现。
     *
     * 原工程 `CourseTableScreen.kt:5238` 是 `weekPickerOpen = true` 开一个
     * 「跳转到第几周」弹层：周次胶囊六枚一行、末行补空位、底部「共 N 周」、
     * 未设开学时间时补一句「还没设置开学时间，第 1 周从本周算起」。
     * 这里补同样的能力。
     *
     * **函数名避开 `set` 前缀**：理由同 [toggleWeekCard]。
     */
    var weekPickerOpen: Boolean by mutableStateOf(false)
        private set

    /** 开/关周次选择弹层。 */
    fun toggleWeekPicker(open: Boolean) {
        weekPickerOpen = open
    }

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

    /**
     * 视口是否已经「对齐过本周」一次。
     *
     * 只在 [applyLoaded] 首帧用它做守卫：首帧把 `syncBaseWeek` 对齐到 `systemWeek`，
     * 之后的重读（换周、删课）**不得**再动视口，否则用户滑到第 5 周删一门课，
     * 视口会被拽回第 15 周。
     *
     * ## 2026-12-18：改为**公开**状态，供渲染层读（原来是 private）
     *
     * 用户实测：「横移到课程表的时候显示的课程也不要从第一周闪到目标周」。
     *
     * 根因就在这个 getter 原来是 private：`TimetableBody` 无法知道「视口还没对齐」，
     * 于是加载态（数据未回）照样把表头画出来 —— 而那时 `syncBaseWeek` 还是初值 1，
     * 表头显示的是开学第 1 周的日期。数据回来、`applyLoaded` 把 `syncBaseWeek`
     * 推到 15，表头才跳过去。**那一跳就是「闪」。**
     *
     * 现在渲染层可以读它：未对齐时表头按骨架处理（不画具体周与日期），
     * 对齐后一次性画出正确的周。视觉上是「骨架 → 正确内容」，不是「错误内容 → 正确内容」。
     */
    var weekInitialized: Boolean by mutableStateOf(false)
        private set

    /** 横向位移 px：不归零的连续量（11 号文档开篇）。 */
    var translationPx: Float by mutableStateOf(0f)
        private set

    // ═══ 长按滑条态（D33，原项目第 75 轮 / `CourseTableScreen.kt:734-756`）══════
    /**
     * 「滑条模式」是否成立：长按主表头 **400ms** 成立 → true，抬手 → false。
     *
     * 这个标志有两个消费者，两者必须同步：
     * - 主表头模块：标题行上移 4dp + 滑条淡入（`TimetableBody` 内的动画）；
     * - 三层周底色的 `unify`：240ms 填平斑马纹 / 320ms 淡回交错（D23）。
     *
     * 放在 state 里而不是 `remember`：`unify` 的动画要在**主表头那一层**算，
     * 而它的目标值来自手势层（也在同一棵树的不同位置）。若各自 `remember`，
     * 两处会拿到不同的实例、动画不同帧。
     */
    var weekScrubMode: Boolean by mutableStateOf(false)
        private set

    /**
     * 滑条模式下「手指当前指到第几周」；**`-1` = 未开始**（原项目同一哨兵值）。
     *
     * 只在 [weekScrubMode] 为 true 时有意义。渲染层用它画进度与（未来）标题数字，
     * 不要自己去解释 `-1`——统一走 `WeekScrub.shownWeek(...)`。
     */
    var scrubWeek: Int by mutableStateOf(-1)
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
        get() = PageStateLogic.topBarActionsEnabled(
            readFailed = failure != null,
            // D34：拖课中顶栏三动作全部禁用（10 §2.2「任一块课处于非空闲拖拽态 → 灰、不可点」）
            dragging = courseDragActive,
        )

    /** 节数溢出提示条。 */
    val showOverflowBanner: Boolean
        get() = PageStateLogic.showOverflowBanner(blocks, periodCount)

    // ═══ D34 补：网格底垫（10 §2.4 L118 / §2.8 L286 / §9 第 20 条）══════════

    /**
     * 底垫开关（设置键 `timetable.<id>.gridBottomSpacer`，`"false"` = 关）。
     *
     * 由 `applyAppearance` 写入；缺省 `true`（与 `gridLine` 缺省开同口径）。
     */
    var bottomSpacerEnabled: Boolean by mutableStateOf(true)
        private set

    /**
     * 当前是否需要**真的把 120dp 空出来**给落点用。
     *
     * 三个条件同时成立（10 §9 第 20 条逐字：「不得常开……只在有一块课被拿起时才占位」）：
     * 1. 底垫开关是开的；
     * 2. 有一块课处于**非空闲拖拽态**（待命 / 拖拽都算，因为待命后一动就开始拖）；
     * 3. 不处于「已松手、等用户选范围」的决策态 —— 那时手指已经离开，
     *    再留着 120dp 会让用户看着内容莫名多出一截空白。
     */
    val showBottomSpacer: Boolean
        get() = bottomSpacerEnabled &&
            courseDragPhase != CourseDragMath.Phase.IDLE &&
            pendingDrop == null

    /** 底垫高度（dp）。规格定值 120dp（`Tokens.Dim.courseGridBottomSpacer`）。 */
    val bottomSpacerDp: Float
        get() = BOTTOM_SPACER_DP

    /**
     * 底垫高度的数值锚点（10 §2.4 L118「拖拽进行中再 + 120dp 底垫」）。
     *
     * 为什么在这里再写一个常量而不是直接读 `Tokens.Dim.courseGridBottomSpacer`：
     * `Tokens` 是 `@Composable` 读取，`state/` 包按分层约定不依赖 Compose 令牌
     * （见本类 KDoc）。`TimetableAppearanceTest` 已钉住它与令牌数值一致。
     */
    companion object {
        /** 拖拽时底部额外落点空间（dp）。 */
        const val BOTTOM_SPACER_DP: Float = 120f
    }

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
     * 几何换算用的密度（px / dp）。
     *
     * ## D37 修复：这个字段曾经**全工程无赋值点、恒 1f**
     *
     * 后果是 [pagePx] 把「一屏七列区宽」算成 `352.7 × 1 = 352.7 px`，
     * 而真实值（本机 392.7dp 屏宽 / 440dpi → 2.75 px/dp）是 `352.7 × 2.75 ≈ 970 px`，
     * **差 2.75 倍**。三处阈值全部按这个错值判定：
     * - 拖动重锚线（走满 1 屏记一笔）→ 实际 352.7px 就翻周，用户体感「拖一点点就翻」；
     * - 松手归一化（半屏分界）→ 176px 就换周；
     * - 真出界 15% 上限 → 只有 52.9px，手指一碰就顶到上限。
     *
     * 写入点在 [rememberCourseTableState]（`LocalDensity.current.density`），
     * 与 [screenWidthDp] 同一处注入——两者必须同源，否则「屏宽按 dp、位移按 px」仍会对不上。
     */
    var densityForGeometry: Float = 1f

    /**
     * 视觉周 = 同步基准周 + round(−位移 / 一屏)。
     *
     * **必须**用同步基准周，不得用异步回传的 [currentWeek]（11 §10.6）。
     */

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

    /**
     * 回到系统本周（蓝圆点击）。
     *
     * ## 2026-12-18：从「瞬间跳」改为**平滑归位**
     *
     * 用户原话：
     * > 「按下回到本周按钮，从当前位置开始以一个平滑速度回到 15 周对齐。
     * > 这个平滑速度按照你认为的平滑速度来，要确保观感合适，不迟滞，不卡顿，
     * > 流畅，准确，不突兀。」
     *
     * 旧实现是 `jumpToWeek(systemWeek)` —— 直接写 `syncBaseWeek` + `translationPx = 0`，
     * 同一帧内画面**瞬移**到本周。从「14 周半格」点它，是「啪」地一下切过去，
     * 既没有位移过程、也没有速度感。
     *
     * ## 为什么复用 A 动画（[startGlideTo]）而不是新建曲线
     *
     * 本项目已有一条为「切周」设计的曲线（[WeekAnimA]），它的定义逐字就是用户这次的要求：
     * > 「我期望的那种效果类似于手拖动的速度反馈，你按照
     * > {人手快速拖动且恰好在目标终点停下来} 这个过程中的动画来做」
     * > —— 手指离开那一刻速度最大，之后越来越慢，最后恰好停住。
     *
     * 具体形状：`v(s) = Vmax · min(s, 1)²`，`s` = 距终点剩余秒数。
     * 即**最后 1 秒内按二次函数减速到 0**，之前匀速。时长由距离反解：
     * `T = D/Vmax + 2/3`（跨多周时自然更长）。
     *
     * 这些性质恰好就是「不迟滞、不卡顿、准确、不突兀」：
     * - **不迟滞**：起步就是满速 `Vmax`，没有缓入。
     * - **准确**：终点速度严格为 0 且 `translationPx` 精确归零；
     *   `startGlideTo` 的 `finishGlide` 会强制对齐到目标周。
     * - **不突兀**：末尾二次减速，落位是「停住」而不是「撞上」。
     *
     * ## 起点用「此刻真实看到的位置」
     *
     * [startGlideTo] 内部以 `visualWeek` 为起点、并在每帧跨过整周时同帧重锚，
     * 所以从任意半格位置点它都能连续滑过去，不会先跳一下再动。
     *
     * 宽度取 `pagePx(densityForGeometry)`：与拖动/惯性用的是同一个「一屏宽」，
     * 保证动画速度与手感一致。宽度不可用时退化为瞬间跳转（兜底，不会卡死）。
     */
    fun backToSystemWeek() {
        val page = pagePx(densityForGeometry)
        if (page > 0f && !startGlideTo(systemWeek, page)) {
            // 已经在系统本周（`startGlideTo` 返回 false 表示无需动画）：
            // 仍要把可能残留的越界位移归零，否则会停在半格上
            translationPx = 0f
            syncBaseWeek = systemWeek.coerceIn(1, semesterWeeks)
        }
    }

    /** 提交周次变更：走数据层，回传后同帧把整周部分记到周号上（11 §6.2）。 */
    fun commitWeek(target: Int) {
        val clamped = target.coerceIn(1, semesterWeeks)
        if (clamped == currentWeek) return
        currentWeek = clamped
        syncBaseWeek = clamped
    }

    // ═══ 动作：A 动画滑到某周（W27，原项目 `WeekAnimA`）══════════════════

    /**
     * A 动画（切周动画）是否在跑；渲染层据此起帧循环。
     *
     * 与 [scrubSlideRunning] 的区别：
     * - 本标志跑的是**完整 A 动画**（满速起步 + 1 秒二次减速，跨 1 周约 1.1 秒）；
     * - [scrubSlideRunning] 跑的是**同一曲线形状的压缩版**（220ms），用于滑条逐周切换。
     *
     * 两者都只写 `translationPx` 这一条位移通道，**不新增绘制消费者**。
     */
    var glideRunning: Boolean by mutableStateOf(false)
        private set

    /**
     * A 动画起点：**连续位置**（小数周），不是整周号。
     *
     * 2026-12-18 由 `glideFromWeek: Int` 改为 `Float`：
     * 整数起点让「停在第 15/16 周半格时点第 16 周」算出 0 距离（见 [startGlideTo]）。
     */
    private var glideFromPos: Float = 1f
    private var glideToWeek: Int = 1
    private var glideElapsedMs: Float = 0f
    private var glideTotalMs: Float = 0f
    private var glideWeekPx: Float = 0f

    /**
     * A 动画的**进度**（0..1），供渲染层做「动画期间不响应拖动」这类判断。
     * 不在动画中时恒为 1。
     */
    var glideProgress: Float by mutableStateOf(1f)
        private set

    /** 该周相对基准周的位移（px）：`(fromWeek - week) * weekPx`，即该周居中时 translationPx = 0。 */
    private fun translationFor(week: Int, fromWeek: Int, weekPx: Float): Float =
        (fromWeek - week) * weekPx

    /**
     * 用 A 动画从**当前真实位置**滑到 [target]（原项目 `glideSlide`，`CourseTableScreen.kt:1516-1621`）。
     *
     * ## 2026-12-18 修「点周标题没有动画」
     *
     * 用户原话：「点标题平滑对齐这个你没做到，现在依旧是瞬间对齐没有动画。」
     *
     * ### 根因：起点取了**四舍五入后**的离散周
     *
     * 修复前第一行是：
     * ```kotlin
     * val startWeek = visualWeek      // ← 已经 round 过
     * if (dest == startWeek) {        // ← 于是半格位置必然命中
     *     translationPx = 0f          // ← 瞬跳归零，没有任何动画
     *     return false
     * }
     * ```
     *
     * `visualWeek` 的定义是 `syncBaseWeek + roundHalfTowardZero(-tx / pagePx)`
     * —— **它是四舍五入后的整周号**。停在第 15/16 周半格时它返回 16，
     * 此时点「第 16 周」标题，`dest == 16 == startWeek` 成立，
     * 于是走「已经在目标周」分支，把残留位移一把清零 —— 观感就是瞬移。
     *
     * 而那个分支的注释写的是「已经在目标周：只把残留位移归零（可能停在半格）」，
     * 它对「跳转到某周」这个语义是**错的**：「我已在该周附近」不等于
     * 「我不需要移动」。半格位置恰恰最需要动画把它对齐过去。
     *
     * ### 修法：起点用**连续**位置，不用离散周
     *
     * ```
     * 当前小数周 = syncBaseWeek − translationPx / weekPx
     * ```
     *
     * 例：`syncBaseWeek = 15`、`translationPx = −500`、`weekPx = 970`
     * → 当前位置 = `15 − (−500/970)` = **15.515 周**（停在第 15、16 周之间）。
     *
     * 点「第 16 周」时 `dest = 16`，距离 = `(16 − 15.515) × 970 = 470px`，
     * 于是有一段 470px 的真实滑动，而不是 0。
     *
     * ### 「已经对齐」的判据也换了
     *
     * 原来比的是整数相等，现在比 `|当前位置 − 目标| < ALIGN_EPSILON_WEEKS`（1/1000 周
     * ≈ 1px）。只有真正对齐时才直接返回，避免为了 0.3px 播一段 1ms 的动画。
     *
     * @param target 目标周（会被夹进 `1..semesterWeeks`）
     * @param weekPx 一周宽（px）= 七列区宽；0 时直接跳
     * @return 是否真的起了动画（已经精确对齐 → 返回 false）
     */
    fun startGlideTo(target: Int, weekPx: Float): Boolean {
        if (!weekPx.isFinite() || weekPx <= 0f) {
            jumpToWeek(target)
            return false
        }
        val dest = target.coerceIn(1, semesterWeeks)
        // 当前**连续**位置（小数周），这是本次修复的核心：
        // 不能用 `visualWeek`（离散），否则半格位置会被误判成「已经在目标周」。
        val fromPos = syncBaseWeek - translationPx / weekPx
        glideRunning = false
        glideProgress = 0f
        if (!fromPos.isFinite()) {
            jumpToWeek(dest)
            return false
        }
        if (abs(fromPos - dest) < ALIGN_EPSILON_WEEKS) {
            // 真的已经对齐（误差 < 1px）：清零残差即可，不必播动画
            translationPx = 0f
            syncBaseWeek = dest
            currentWeek = dest
            glideProgress = 1f
            return false
        }
        val totalDistancePx = (dest - fromPos) * weekPx
        val totalSec = WeekAnimA.durationSeconds(totalDistancePx, weekPx)
        glideFromPos = fromPos
        glideToWeek = dest
        glideWeekPx = weekPx
        glideElapsedMs = 0f
        glideTotalMs = (totalSec * 1000f).coerceAtLeast(1f)
        glideRunning = true
        return true
    }

    /**
     * 用户开始拖动 → **放弃**对齐动画，把画面停在当前帧位置，交出手指控制。
     *
     * ## 为什么需要这个方法（用户 2026-12-18 的要求）
     *
     * 用户原话：
     * > 「长按周标题块的时候滑条事件在对齐动画过程中，不能拖动这个问题要解决，
     * >   我需要在拖动的时候对齐的目标就改变。」
     *
     * 原来 `WeekHeaderModule` 里是 `if (state.scrubAlignRunning) continue`，
     * 动画期间**整段吞掉**拖动。用户明确要求改成「拖了就改目标」。
     *
     * ## 三件事，缺一会有跳帧
     *
     * 1. **停 glide**：`glideRunning = false` —— 帧循环下一帧就不再推进，
     *    但**不调 `finishGlide()`**（那会瞬移到目标周，与「停在当前位置」相反）。
     * 2. **把当前小数位置固化为新基准**：`syncBaseWeek` 取当前位置四舍五入，
     *    `translationPx` 取剩余小数部分对应的像素。这样渲染链
     *    （`translationX = weekDelta × stripWidthPx` + `translationPx`）
     *    在停手瞬间**连续**，不会跳。
     * 3. **清逐周滑动**：`scrubSlideRunning = false`。
     *    `stepScrubSlide` 与 `stepGlide` 都写 `translationPx`，
     *    两者同时跑会互相覆盖（每帧差一个来源，观感是抖动）。
     *
     * ## 为什么基准取 round 而不是 floor
     *
     * `translationPx = (syncBaseWeek − posFloat) × weekPx` 的绝对值
     * 必须小于半周，否则会越过「重锚」阈值（`stepGlide` 里
     * `diff.coerceIn(-1, 1)` 那段）。取 round 保证残差 ∈ [−0.5, 0.5) 周。
     */
    fun detachGlideForDrag() {
        if (!glideRunning) return
        glideRunning = false
        glideProgress = 0f
        glideElapsedMs = 0f
        glideTotalMs = 0f
        // 当前位置：本帧 `stepGlide` 已经把 translationPx / syncBaseWeek 写好了，
        // 直接沿用即可 —— 不要重新计算，那会引入一次舍入误差导致 1~2px 的跳。
        // 只需清掉逐周滑动，避免它抢 translationPx。
        scrubSlideRunning = false
        scrubSlideElapsedMs = 0f
    }

    /**
     * A 动画一帧；返回是否还在跑。
     *
     * @param dtMs 本帧时长（由 `withFrameNanos` 给出）
     */
    fun stepGlide(dtMs: Float): Boolean {
        if (!glideRunning) return false
        glideElapsedMs += dtMs.coerceIn(
            WeekPagerMath.FRAME_DT_MIN_MS,
            WeekPagerMath.FRAME_DT_MAX_MS,
        )
        val elapsedSec = glideElapsedMs / 1000f
        // 总位移按**小数起点**算（`glideFromPos` 是连续位置，不是整周号）
        val totalDistancePx = (glideToWeek - glideFromPos) * glideWeekPx
        val movedPx = WeekAnimA.positionPx(elapsedSec, totalDistancePx, glideWeekPx)
        val eased = if (totalDistancePx == 0f) 1f else movedPx / totalDistancePx
        if (!eased.isFinite()) {
            finishGlide()
            return false
        }
        glideProgress = eased.coerceIn(0f, 1f)
        // 当前位置 = 小数起点 + 整周跨度 × 进度（保持小数，才能停在半格）
        val posWeekFloat = glideFromPos + (glideToWeek - glideFromPos) * glideProgress
        val posWeek = kotlin.math.round(posWeekFloat).toInt().coerceIn(1, semesterWeeks)
        // 偏离基准 ≥1 周 → 原地重锚（同帧改位移与基准，原项目 :1594-1604）
        val diff = posWeek - syncBaseWeek
        if (diff != 0) {
            val next = (syncBaseWeek + diff.coerceIn(-1, 1)).coerceIn(1, semesterWeeks)
            if (next != syncBaseWeek) {
                syncBaseWeek = next
                currentWeek = next
            }
        }
        // 位移 = (基准周 − 当前位置) × 一周宽；位置为小数，故能停在半格
        translationPx = (syncBaseWeek - posWeekFloat) * glideWeekPx
        // 进度到 1 即收尾（不用 elapsed >= total：progress 的 clamp 已经保证到位）
        if (glideProgress >= 1f || glideElapsedMs >= glideTotalMs) {
            finishGlide()
            return false
        }
        return true
    }

    /** A 动画收尾：**精确**落到目标周（清位移、清小数位置）。 */
    fun finishGlide() {
        val dest = glideToWeek.coerceIn(1, semesterWeeks)
        glideRunning = false
        glideProgress = 1f
        translationPx = 0f
        syncBaseWeek = dest
        currentWeek = dest
        glideElapsedMs = 0f
        glideTotalMs = 0f
    }

    // ═══ 动作：长按滑条（D33）════════════════════════════════════════════

    /**
     * 长按成立：先把手指所指的那一周**以 A 动画滑到整周对齐**，再进入滑条态
     * （原项目 `CourseTableScreen.kt:1858-1884` 的顺序）。
     *
     * ## W27 修复点
     *
     * 修复前这里是 `jumpToWeek(alignWeek)` —— **瞬时跳**。原项目是
     * 「A 动画滑过去（跨 1 周约 1.1 秒）→ 动画期间不响应拖动 → 动画结束才跟手」。
     * 观感差别是「两段式（按下、滑、出滑条）」vs「一段式（按下、立刻到、滑条淡入）」。
     *
     * 现在：`weekScrubMode` **立刻置 true**（滑条淡入 240ms 与 A 动画并行开始，
     * 原项目也是这样——`:1881` 先置标志，`:1886` 才起震），但 [scrubAlignRunning]
     * 会在 A 动画期间置 true，渲染层据此**只消费事件、不切周**（原项目 `:1898-1900`）。
     *
     * @param alignWeek 长按位置对应的目标周
     * @return 是否起了 A 动画（false = 本来就在该周，无需滑动）
     */
    fun enterScrubMode(alignWeek: Int, weekPx: Float): Boolean {
        val clamped = alignWeek.coerceIn(1, semesterWeeks)
        weekScrubMode = true
        scrubWeek = clamped
        scrubSlideRunning = false
        return startGlideTo(clamped, weekPx)
    }

    /**
     * 「长按对齐的 A 动画还在播」——渲染层据此吞掉拖动事件（原项目 `:1898` 同一判据）。
     * A 动画结束（[finishGlide]）后自动变 false。
     */
    val scrubAlignRunning: Boolean
        get() = glideRunning


    /**
     * 拖动滑条：手指指到的周变了才切（原项目「只在周号真的变化时才切」）。
     *
     * 切周**不瞬切**：位移按 220ms 的减速曲线滑到该周居中（`translationPx = 0`）。
     * 曲线形状取「先快后慢」的二次减速，与 A 动画同形状、时长压缩到
     * `SCRUB_SLIDE_MS`（原项目 `CourseTableScreen.kt:1924-1936` 的同一决策：
     * 逐周连续拖动时不能用整屏 A 动画，那样每跨一周要 1 秒，严重滞后于手指）。
     *
     * @return 是否真的换了周（调用方据此决定要不要发一次逐档震动）
     */
    fun updateScrubWeek(week: Int): Boolean {
        if (!weekScrubMode) return false
        val clamped = week.coerceIn(1, semesterWeeks)
        if (clamped == scrubWeek) return false
        scrubWeek = clamped
        commitWeek(clamped)
        // 位移滑到该周居中。起点记为当前位移；已经在 0（未偏移）就不必起动画。
        scrubSlideFromPx = translationPx
        scrubSlideElapsedMs = 0f
        scrubSlideRunning = scrubSlideFromPx != 0f
        if (!scrubSlideRunning) translationPx = 0f
        return true
    }

    /** 滑条态是否在播「切周滑动」（渲染层据此起帧循环）。 */
    var scrubSlideRunning: Boolean by mutableStateOf(false)
        private set

    private var scrubSlideFromPx: Float = 0f
    private var scrubSlideElapsedMs: Float = 0f

    /**
     * 切周滑动一帧；返回是否还在跑。
     *
     * 用 `graphicsLayer` 那一条位移通道（`translationPx`），因此**不新增**任何
     * 绘制消费者——D37 修好的平移链路原样复用（红线：不得动它）。
     */
    fun stepScrubSlide(dtMs: Float): Boolean {
        if (!scrubSlideRunning) return false
        scrubSlideElapsedMs += dtMs.coerceIn(
            WeekPagerMath.FRAME_DT_MIN_MS,
            WeekPagerMath.FRAME_DT_MAX_MS,
        )
        val p = (scrubSlideElapsedMs / SCRUB_SLIDE_MS).coerceIn(0f, 1f)
        // 曲线形状与 A 动画**严格同源**（`WeekAnimA.progressAtFixedDuration`），
        // 只把总时长压到 220ms —— 原项目第 87 轮 / 第 91 轮两次踩过「形状与时长不同源」
        // 的坑（220ms 循环跑 A 动画会残留几十像素，强制归零时跳一下）。
        val eased = WeekAnimA.progressAtFixedDuration(
            elapsedSeconds = scrubSlideElapsedMs / 1000f,
            totalSeconds = SCRUB_SLIDE_MS / 1000f,
        )
        translationPx = scrubSlideFromPx * (1f - eased)
        if (p >= 1f) {
            translationPx = 0f
            scrubSlideRunning = false
            return false
        }
        return true
    }

    /**
     * 退出滑条态（抬手）。
     *
     * 必须**强制把位移归零**：若抬手时切周滑动还没播完，`translationPx` 会残留
     * 几十像素，而 `scrubWeek` 已经指向目标周——两者不同源会画出「周号是第 N 周、
     * 画面停在半格」（10 §9 第 2 条警告的同一类故障）。
     */
    fun exitScrubMode() {
        weekScrubMode = false
        scrubWeek = -1
        scrubSlideRunning = false
        scrubSlideElapsedMs = 0f
        scrubSlideFromPx = 0f
        translationPx = 0f
    }

    // ═══ 动作：位移（拖动 / 惯性 / 归一化）══════════════════════════════

    /** 横竖两轴策略（14 号文档「横竖手势」设置，默认「分开」）。 */
    var axesMode: com.workspace.timetable.ui.screens.timetable.gesture.GestureArbitration.AxesMode
        by mutableStateOf(
            com.workspace.timetable.ui.screens.timetable.gesture.GestureArbitration.AxesMode.SEPARATE,
        )

    /** 是否有课块处于非空闲拖拽态（网格手势整段让路，11 §2.2 第 3 条）。 */
    var courseDragActive: Boolean by mutableStateOf(false)

    // ═══ 课块长按拖拽调课（D34 / F-04 / 12 §5 L203~L205）══════════════════

    /**
     * 拖拽三阶段（`CourseDragMath.Phase`）。渲染层与手势层都只读这个值判态。
     *
     * 写成显式状态而不是从别的字段推导，是因为三者的**视觉表现各不相同**：
     * - `IDLE` — 常态；
     * - `ARMED` — 块浮起（阴影 4dp + 稍微提亮），此时抬手开详情；
     * - `DRAGGING` — 块跟手位移 + 目标格预览，此时抬手落地。
     */
    var courseDragPhase: CourseDragMath.Phase by mutableStateOf(CourseDragMath.Phase.IDLE)
        private set

    /** 正在被拖的课程 id；`0` = 没有。 */
    var dragCourseId: Long by mutableStateOf(0L)
        private set

    /** 被拖块的原星期（跟手位移换算要用它做基准，**拖动过程中不变**）。 */
    var dragOriginDay: Int by mutableStateOf(0)
        private set

    /** 被拖块的原起始节（同上）。 */
    var dragOriginStart: Int by mutableStateOf(0)
        private set

    /** 被拖块的原时长（跨节数，落地时不变）。 */
    var dragSpan: Int by mutableStateOf(1)
        private set

    /**
     * 跟手位移（px，相对按下点）。**纯跟手，一个像素都不吸附**。
     *
     * 为什么不做吸附：原项目第 75 轮用户原话「回拖连续性依旧有问题」——
     * 吸附时正向拖动还算顺，**反向就是阶梯式跳变**（0.6 格跳到 1 格位、0.4 格又跳回 0 格位）。
     * 落点由 [dragHit] 的高亮表达，视觉位移保持连续。
     */
    var dragOffsetX: Float by mutableStateOf(0f)
        private set

    var dragOffsetY: Float by mutableStateOf(0f)
        private set

    /** 当前落点判定结果（拖动中逐帧更新，松手时用它决策）。 */
    var dragHit: CourseDragLanding.Hit by mutableStateOf(CourseDragLanding.Hit.Invalid)
        private set

    /**
     * 松手后的**预览偏移**（px，已吸附到整格）。
     *
     * 与 [dragOffsetX] 的区别：拖动中是**纯跟手**（一个像素都不吸附），
     * 松手后要让用户看到「课会落到哪一格」——那是落点判定的结果，不是手指停下的原始像素。
     * 两个量分开是原项目第 75 轮的定案：吸附会破坏跟手的连续性（反向拖动变阶梯跳变）。
     */
    var dragPreviewX: Float by mutableStateOf(0f)
        private set

    var dragPreviewY: Float by mutableStateOf(0f)
        private set

    /** 最近一次拖动用的格宽 / 行高（px），松手时按它算吸附量。 */
    private var dragCellWidthPx: Float = 0f
    private var dragCellHeightPx: Float = 0f

    /** 松手后停在决策态时的落点（`null` = 没有决策在等）。 */
    var pendingDrop: CourseDragLanding.Hit? by mutableStateOf(null)
        private set

    /** 决策态里用户已选的落地方式；`null` = 还没选（落空位不需要选）。 */
    var pendingMode: CourseDragLanding.Mode? by mutableStateOf(null)
        private set

    /**
     * 决策态期间**必须保留**的被拖块身份与原始位置。
     *
     * ## 为什么不能只靠 `dragCourseId` / `dragOrigin*`
     *
     * 松手时 [onDragDrop] 会先调 `resetDragTransient()` 清掉「拖动中」的瞬态量
     * （相位、位移），而 `dragCourseId` 也在那批里。于是用户随后点「只调这一天」时，
     * `buildDropPlan` 拿 `dragCourseId = 0` 去课程列表里找块 —— **永远找不到**，
     * 返回 null → 弹层不关、什么也不发生。
     *
     * 这个缺陷单测抓不到（纯函数层没有「决策态跨帧持有一份身份」这个概念），
     * 只有真机上点一下才暴露：实测点「只调这一天」完全无反应。
     *
     * 所以身份与原始位置在**松手那一刻转录一份**到这里，与瞬态量分离：
     * 瞬态量随手指结束而归零，决策态的身份要活到用户选完或取消。
     */
    private var pendingCourseId: Long = 0L
    private var pendingSpan: Int = 1
    private var pendingFromDay: Int = 0
    private var pendingFromStart: Int = 0

    /**
     * 落地中（写库进行中）。
     *
     * `SM-01` 要求的闸门：写入那几十毫秒里若能再拿起第二块，两次事务会并发写同一张表。
     */
    var dragCommitting: Boolean by mutableStateOf(false)
        private set

    /** 上一次可撤销的落地计划（覆盖 / 对调才有；5 秒后自动清）。 */
    var undoableReschedule: CourseDragLanding.Plan? by mutableStateOf(null)
        private set

    /**
     * 撤销是否正在写库（`undoInFlight`）。
     *
     * ## 为什么必须有这把锁
     *
     * 「覆盖 · 所有周」的撤销是 `restoreCourse(id)`（把 `deletedAt` 清空）；而撤销动作是
     * 异步写库。用户点「撤销」后如果 5 秒窗口内**又立刻把同一门课拖到同一格并覆盖**，
     * 两个写库可能交错：
     *
     * ```
     * T1 撤销开始 → restoreCourse(id)   （清 deletedAt）
     * T2 新拖拽落库 → softDeleteCourse(id)（打 deletedAt）
     * T3 T1 的 restore 后落地 → 行又变回「未删除」
     *    结果：该课既没被覆盖掉、也不在原位（界面上它凭空回来了）
     * ```
     *
     * 所以撤销执行期间**拒绝新的拖拽落库**（[beginDragCommit] 直接返回 false），
     * 这个窗口通常只有几十毫秒，用户感知不到。
     *
     * 用单一布尔而不是 `Mutex`：本类不持协程作用域，且判据只有「有没有在写」这一个，
     * 布尔足够；且 `mutableStateOf` 能让 UI 立刻禁用相关入口。
     */
    var undoInFlight: Boolean by mutableStateOf(false)
        private set

    /**
     * 进入撤销写库。
     *
     * @return false = 已有一次撤销在写（或已有一次落地在写），本次请求被丢弃
     */
    fun beginUndo(): Boolean {
        if (undoInFlight) return false
        // 落地进行中也不许撤销：两者都写 `course` / `course_exception`，
        // 交错会得到「一半覆盖、一半还原」的中间态。
        if (dragCommitting) return false
        undoInFlight = true
        return true
    }

    /** 撤销写库结束（无论成败都要调，否则锁永远不会释放）。 */
    fun finishUndo() {
        undoInFlight = false
    }

    /** 当前周的全部课程块（判冲突用**叠加例外后**的位置，与渲染同源）。 */
    private fun landingCourses(): List<CourseDragLanding.LandingCourse> =
        blocks.map {
            CourseDragLanding.LandingCourse(
                id = it.courseId,
                name = it.name,
                dayOfWeek = it.dayOfWeek,
                startPeriod = it.startPeriod,
                endPeriod = it.endPeriod,
            )
        }

    /**
     * 长按判定成立（`CourseDragMath.Machine.onLongPress` 返回 true 时调用）。
     *
     * 只接受**基准周内、非幽灵块**的课程：邻周幽灵屏的块没有长按（10 §3 L454 逐字），
     * 跨周拖拽不在本版范围（原项目同一取舍）。
     */
    fun onDragArmed(block: CourseBlock) {
        if (block.isGhost) return
        if (!block.isCurrentWeek) return
        if (courseDragPhase != CourseDragMath.Phase.IDLE) return
        courseDragPhase = CourseDragMath.Phase.ARMED
        courseDragActive = true
        dragCourseId = block.courseId
        dragOriginDay = block.dayOfWeek
        dragOriginStart = block.startPeriod
        dragSpan = (block.endPeriod - block.startPeriod + 1).coerceAtLeast(1)
        dragOffsetX = 0f
        dragOffsetY = 0f
        // 待命态落点就是原位（自查都能命中）
        dragHit = CourseDragLanding.hitTest(
            blocks = landingCourses(),
            selfId = block.courseId,
            dayOfWeek = block.dayOfWeek,
            startPeriod = block.startPeriod,
            endPeriod = block.startPeriod + dragSpan - 1,
            periodCount = periodCount,
        )
    }

    /**
     * 待命态移动超过 8dp → 转拖拽（`SM-01` P3）。
     *
     * @return true = 本次调用真的从 ARMED 转成了 DRAGGING
     */
    fun onDragStart(): Boolean {
        if (courseDragPhase != CourseDragMath.Phase.ARMED) return false
        courseDragPhase = CourseDragMath.Phase.DRAGGING
        return true
    }

    /**
     * 拖动中：写入跟手位移，并重算落点。
     *
     * @param offsetX 相对按下点的累计位移 x（px）
     * @param offsetY 同上 y
     * @param columnWidthPx 一列的实际像素宽
     * @param rowHeightPx 一节的实际像素高（**必须含捏合倍率**，否则捏合后落点偏一格）
     * @param bottomSpacerPx 网格底部额外落点区高度（px，0 = 无底垫）。
     *   由渲染层按 `showBottomSpacer` + 密度换算后传入 —— 本类不读 `LocalDensity`
     *   （`state/` 包不依赖 Compose 上下文，见类 KDoc）。
     */
    fun onDragMove(
        offsetX: Float,
        offsetY: Float,
        columnWidthPx: Float,
        rowHeightPx: Float,
        bottomSpacerPx: Float = 0f,
    ) {
        if (courseDragPhase != CourseDragMath.Phase.DRAGGING) return
        dragCellWidthPx = columnWidthPx
        dragCellHeightPx = rowHeightPx
        dragOffsetX = if (offsetX.isFinite()) offsetX else 0f
        dragOffsetY = if (offsetY.isFinite()) offsetY else 0f
        // 越界必须在这一步判掉（CourseDragMath.resolveDrop 的三态）。
        // 修复前这里用 targetSlot 的 coerceIn 结果去 hitTest，于是**任何落点都合法**：
        // 把块向上拖到星期表头区松手，落点被夹成「周五第 1 节」，弹层照常弹出（实测缺陷）。
        val drop = CourseDragMath.resolveDrop(
            originDay = dragOriginDay,
            originStart = dragOriginStart,
            offsetX = dragOffsetX,
            offsetY = dragOffsetY,
            columnWidthPx = columnWidthPx,
            rowHeightPx = rowHeightPx,
            visibleColumns = visibleColumns,
            periodCount = periodCount,
            // 底垫真的空出来了，落点判定就必须认这块空间（否则空着却拖不进去）
            bottomSpacerPx = if (bottomSpacerPx.isFinite() && bottomSpacerPx > 0f) bottomSpacerPx else 0f,
        )
        dragHit = when (drop) {
            is CourseDragMath.Drop.Outside -> CourseDragLanding.Hit.Invalid
            is CourseDragMath.Drop.BeyondPeriods -> CourseDragLanding.Hit.OutOfRange
            is CourseDragMath.Drop.Inside -> CourseDragLanding.hitTest(
                blocks = landingCourses(),
                selfId = dragCourseId,
                dayOfWeek = drop.slot.dayOfWeek,
                startPeriod = drop.slot.startPeriod,
                endPeriod = drop.slot.startPeriod + dragSpan - 1,
                periodCount = periodCount,
            )
        }
    }

    /**
     * 松手（`SM-01` P5~P8）。
     *
     * 三个分支，**互斥且顺序固定**：
     * 1. 待命未动抬手 → 打开详情浮层（`12 §5 L204`）；
     * 2. 落点非法（表头外 / 节次越界）→ 清态回弹 + 专属文案；
     * 3. 落点合法 → 进入决策态（有课先选「覆盖 / 对调」，空位直接选范围）。
     *
     * @param openDetail 待命未动抬手时打开详情的回调（由调用方提供数据源侧动作）
     * @return 松手后是否有提示文案要显示（`null` = 无）
     */
    fun onDragDrop(openDetail: (Long) -> Unit): String? {
        val phase = courseDragPhase
        // ⚠ 这几个量必须在 resetDragTransient() **之前**捕获到局部变量。
        // 它在下方第一件事就是把 dragCourseId/dragSpan/dragOrigin* 全部归零，
        // 之后再读只会拿到默认值（实测缺陷：跨 2 节的块落地后被算成 1 节，
        // 「只调这一天」点了没反应也是同一个原因——id 变成 0 查不到课）。
        val courseId = dragCourseId
        val span = dragSpan
        val originDay = dragOriginDay
        val originStart = dragOriginStart
        val hit = dragHit
        // 松手瞬间按最近格算一次预览偏移：让用户看到「课会放到哪一格」。
        // 同样要读 reset 之前的 dragOffsetX/Y 与格宽。
        val (snapX, snapY) = CourseDragMath.snapOffset(
            offsetX = dragOffsetX,
            offsetY = dragOffsetY,
            cellWidthPx = dragCellWidthPx,
            rowHeightPx = dragCellHeightPx,
        )
        dragPreviewX = snapX
        dragPreviewY = snapY
        // 无论走哪条分支，跟手位移都必须清（手势已结束，没有手指在拖它）
        resetDragTransient()
        if (phase == CourseDragMath.Phase.ARMED) {
            if (courseId > 0L) openDetail(courseId)
            return null
        }
        if (phase != CourseDragMath.Phase.DRAGGING) return null
        return when (hit) {
            is CourseDragLanding.Hit.Invalid -> CourseDragLanding.TEXT_INVALID_DROP
            is CourseDragLanding.Hit.OutOfRange -> CourseDragLanding.TEXT_OUT_OF_RANGE
            else -> {
                // 身份与原始位置转录到决策态（用上面捕获的局部值，不是已清零的字段）
                pendingCourseId = courseId
                pendingSpan = span
                pendingFromDay = originDay
                pendingFromStart = originStart
                pendingDrop = hit
                pendingMode = if (CourseDragLanding.needsModeChoice(hit)) null else CourseDragLanding.Mode.MOVE
                null
            }
        }
    }

    /**
     * 手势被打断（来电 / 切后台 / 父容器夺事件）：静默取消，**不写库、不弹提示**。
     *
     * `F-04 §7` 要求静默；这里额外保证 `courseDragActive` 一定归位——
     * 不清它会让网格手势从此永久让路，整页横滑失效。
     */
    fun cancelDrag() {
        resetDragTransient()
        pendingDrop = null
        pendingMode = null
    }

    /** 清掉一切「拖动中」的瞬态量（相位、位移、被拖块记录）。 */
    private fun resetDragTransient() {
        courseDragPhase = CourseDragMath.Phase.IDLE
        courseDragActive = false
        dragCourseId = 0L
        dragOriginDay = 0
        dragOriginStart = 0
        dragSpan = 1
        dragOffsetX = 0f
        dragOffsetY = 0f
        dragHit = CourseDragLanding.Hit.Invalid
        // dragPreviewX/Y 与格宽**不在这里清**：
        // · 预览量要留到决策态生效（块停在目标格上做预览），由 cancelDropChoice / markDragCommitted 清；
        // · 格宽是「上一次拖动的几何」，下一次 onDragStart 会重写，清掉反而少一层兜底。
    }

    /** 决策态：选「覆盖 / 对调」（只有落点有课时需要）。 */
    fun chooseDragMode(mode: CourseDragLanding.Mode) {
        if (pendingDrop !is CourseDragLanding.Hit.Occupied) return
        pendingMode = mode
    }

    /** 决策态：取消整个调课（等价于 ESC），回弹不写库。 */
    fun cancelDropChoice() {
        pendingDrop = null
        pendingMode = null
        // 预览偏移归零 = 块弹回原位（12 §5 的「取消 → 回原位」）
        dragPreviewX = 0f
        dragPreviewY = 0f
        // 转录的身份也必须清：留着会让下一次拖拽的其他块共用上一块的 id
        pendingCourseId = 0L
        pendingSpan = 1
        pendingFromDay = 0
        pendingFromStart = 0
    }

    /** 清掉预览偏移（落地成功后块已站在新格上，再叠偏移会多跳一格）。 */
    private fun clearDragPreview() {
        dragPreviewX = 0f
        dragPreviewY = 0f
    }

    /**
     * 决策态：选定作用范围，组装落地计划。
     *
     * **写库不在这里做**（本类不持有 dataSource）——这里只产出计划，由页面层拿去写库，
     * 写完回调 [markDragCommitted]。
     *
     * @return 计划；不可组装时返回 `null`（并由 [dragChoiceError] 给出原因）
     */
    fun buildDropPlan(scope: CourseDragLanding.Scope): Result<CourseDragLanding.Plan>? {
        val hit = pendingDrop ?: return null
        val mode = pendingMode ?: return null
        // 身份缺失说明决策态没被正确转录（不该发生）；提前返回，不要构造假对象。
        if (pendingCourseId <= 0L) return null
        // **必须用决策态转录的身份**，不能用 `dragCourseId`：
        // 后者在松手时已被 resetDragTransient() 清成 0，
        // 用它查列表永远查不到 → 返回 null → 弹层点了没反应（实测缺陷）。
        val list = landingCourses()
        val dragged = list.firstOrNull { it.id == pendingCourseId }
            ?: CourseDragLanding.LandingCourse(
                // 兜底：块已不在当前周列表里（并发删除 / 换周）时，用转录的原位置 + 身份造一份，
                // 让 plan() 能给出准确拒绝理由，而不是静默返回 null 让弹层卡住。
                id = pendingCourseId,
                name = "",
                dayOfWeek = pendingFromDay.coerceIn(1, 7),
                startPeriod = pendingFromStart.coerceAtLeast(1),
                endPeriod = pendingFromStart.coerceAtLeast(1) + pendingSpan - 1,
            )
        return CourseDragLanding.plan(
            dragged = dragged,
            hit = hit,
            mode = mode,
            scope = scope,
            blocks = list,
            periodCount = periodCount,
            weekIndex = visualWeek,
        )
    }

    /** 决策态里「落点有课但没选覆盖/对调」之类的阻断原因（给按钮禁用或提示用）。 */
    val dragChoiceBlocked: Boolean
        get() = pendingDrop.let {
            it is CourseDragLanding.Hit.Occupied && pendingMode == null
        }

    /**
     * 进入「落地中」：`SM-01` 要求写入期间不许再拿起第二块。
     *
     * @return false = 已有一次落地在写，**或**有一次撤销在写（见 [undoInFlight]），本次请求被丢弃
     */
    fun beginDragCommit(): Boolean {
        if (dragCommitting) return false
        // 撤销写库期间拒绝新的落库：两者都写 course / course_exception，交错会得到
        // 「覆盖与还原各写一半」的中间态。窗口只有几十毫秒，用户感知不到。
        if (undoInFlight) return false
        dragCommitting = true
        pendingDrop = null
        pendingMode = null
        // 决策已消费，转录的身份一并清（不留在状态里等下一次拖拽误用）
        pendingCourseId = 0L
        pendingSpan = 1
        pendingFromDay = 0
        pendingFromStart = 0
        return true
    }

    /**
     * 落地结束：清闸门；成功时按 `needsUndo` 决定给不给撤销入口。
     *
     * @param plan 本次落地的计划
     * @param ok 写库是否成功
     */
    fun markDragCommitted(plan: CourseDragLanding.Plan, ok: Boolean) {
        dragCommitting = false
        // 落地成功：数据重读后块会站在新格上，此时**必须**清预览偏移，
        // 否则「已刷新的基础位置 + 一格预览偏移」叠加，块先多跳一格再弹回（用户说的「两节课在闪」）。
        if (ok) clearDragPreview()
        undoableReschedule = if (ok && plan.needsUndo) plan else null
    }

    /** 撤销入口被点掉（5 秒超时也会走这里）。 */
    fun clearUndoableReschedule() {
        undoableReschedule = null
    }

    /** 惯性是否在跑（按下当帧必须掐掉，11 §2.4 状态 2）。 */
    var inertiaRunning: Boolean by mutableStateOf(false)
        private set

    /** 惯性当前速度 px/s。 */
    var inertiaSpeed: Float by mutableStateOf(0f)
        private set

    /** 回弹是否在跑（真出界才播，11 §5.2）。 */
    var springRunning: Boolean by mutableStateOf(false)
        private set

    /**
     * 横向位移是否**正在变化**（拖动 / 惯性 / 回弹 / A 动画 / 滑条逐周，五者任一在跑）。
     *
     * 用途只有一个：**手势进行中禁止点击**。
     *
     * 规格 `10_课表页-布局与渲染.md` §3 L447 与原文第 27 轮（原项目
     * `CourseTableScreen.kt:2582`）都要求「手势进行中表头日期格也不可选」，
     * 第 3117 轮进一步写明「课块点击、表头日期格、邻周块点击**全部失效**」。
     *
     * 为什么必须挡：横滑时五组日期条是叠在一起按 `translationX` 平移的，
     * 若允许点击，用户在拖动中误触会命中「当前压在手指下、但即将滑走」的那一格，
     * 表现为「滑完莫名其妙跳了一周」。
     *
     * 注意**不含拖动本身**：拖动状态由手势层直接持有（`heldAxis`），
     * 这里只覆盖「有位移动画在跑」的四种自动阶段。
     */
    val translationAnimating: Boolean
        get() = inertiaRunning || springRunning || glideRunning || scrubSlideRunning


    /** 回弹当前速度 px/s（阻尼弹簧的状态量之一）。 */
    private var springVelocityPxS: Float = 0f

    /** 掐掉在跑的惯性 / 收尾动画：位移停在被掐断处，**不归零**（11 §2.4 状态 2）。 */
    fun stopInertia() {
        inertiaRunning = false
        inertiaSpeed = 0f
        springRunning = false
        springVelocityPxS = 0f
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

    /**
     * 惯性一帧（由渲染帧循环驱动）；返回是否应继续。
     *
     * ## 2026-12-18：修复「惯性根本没生效」
     *
     * 修复前这个方法只做了一件事：
     * ```kotlin
     * val next = flingStep(inertiaSpeed, dtMs, decayPerMs)
     * inertiaSpeed = next          // 速度衰减
     * if (abs(next) <= stop) { … }  // 到阈值就停
     * ```
     * **速度被算出来、被衰减、然后被丢掉** —— `inertiaSpeed` 没有任何位移消费者。
     *
     * 所以整个「松手后继续滑行」的功能是不存在的：甩一下，画面停手就停，
     * 必须一次一次地甩才能换周（实测连甩 14 次才从第 15 周到第 19 周，
     * 而正常一次重甩就该滑过去）。
     *
     * 这与本项目另外几个「设施齐备但无人消费」的缺陷同一类型
     * （`isGhost` 无人置 true、`pinchedRowScale` 零写入、`Glyph.Palette` 无人引用）。
     *
     * ## 修法
     *
     * 把速度转成本帧位移 `dx = v · dt`，累加到 `translationPx`，
     * 并**走与拖动同一套夹取 + 重锚**：
     *
     * 1. `clampDragTranslation`：惯性同样不能越过 ±0.15 屏的越界上限；
     * 2. `reanchorDuringDrag`：跨过整周就在同帧把整周部分记到 `syncBaseWeek` 上，
     *    位移只留残差 —— 这是「内容层只有一周宽、只画 ±2 周」的前提。
     *
     * 少任何一步都会重演旧缺陷：位移累积到十几屏 → 五条渲染带全部被推出视口 → 整屏空白。
     *
     * @return 是否应继续（速度已衰减到阈值以下则 false）
     */
    fun stepFlingFrame(dtMs: Float, decayPerMs: Float, stopThresholdPxS: Float): Boolean {
        if (!inertiaRunning) return false
        val page = pagePx(densityForGeometry)
        // 本帧位移：用**本帧衰减前后的平均速度**比单点速度更接近真实积分，
        // 尤其在 dt 较大时（48ms 上限）单点速度会明显多走。
        val decayed = flingStep(inertiaSpeed, dtMs, decayPerMs)
        val avgSpeed = (inertiaSpeed + decayed) * 0.5f
        inertiaSpeed = decayed
        if (page > 0f && dtMs.isFinite() && dtMs > 0f) {
            val dx = avgSpeed * (dtMs / 1000f)
            if (dx.isFinite() && dx != 0f) {
                translationPx = WeekPagerMath.clampDragTranslation(
                    candidatePx = translationPx + dx,
                    dropWeek = syncBaseWeek,
                    totalWeeks = semesterWeeks,
                    pagePx = page,
                )
                // 与拖动同款重锚：走满一整屏就记帐，位移只留残差
                val (steps, residual) = WeekPagerMath.reanchorDuringDrag(translationPx, page)
                if (steps != 0) {
                    commitWeek(syncBaseWeek + steps)
                    translationPx = residual
                }
            }
        }
        if (abs(decayed) <= stopThresholdPxS) {
            inertiaRunning = false
            gestureInProgress = false
            // 惯性正常结束：位移做一次界内归一化，避免停在半格（11 §4.6 半屏归当前周）
            if (page > 0f) {
                val (steps, residual) = WeekPagerMath.normalizeInBounds(translationPx, page)
                if (steps != 0) {
                    commitWeek(syncBaseWeek + steps)
                    translationPx = residual
                }
            }
            return false
        }
        return true
    }

    /** 开始回弹到 0（真出界，11 §5.2）。 */
    fun startSpringBack() {
        springRunning = true
        springVelocityPxS = 0f
        gestureInProgress = true
    }

    /**
     * 回弹一帧（11 §5.4：阻尼比 0.9 的弹簧，目标 0）。
     *
     * ## D37：修复前这里根本没有插值
     *
     * 修复前 `TimetableBody` 的回弹循环只累加 `elapsed`、**不推进位移**，
     * 420 ms 到点后一次性 `translationPx = 0`。位移没有绘制消费者时看不出来；
     * D37 把位移接上绘制以后，这一段就变成「顶在越界位置卡 420 ms，然后啪一下归位」，
     * 反而比不做还刺眼——所以必须补上逐帧积分。
     *
     * 用与惯性帧同一套 `withFrameNanos` 驱动（同一帧循环，不另起动画设施），
     * 半隐式欧拉积分，`dt` 夹 1~48 ms（与惯性帧同口径，防掉帧放大）。
     *
     * ## 2026-12-18：修「末周拖动后整屏空白」
     *
     * 用户报：「在最后一周继续拖动会出现交互错误」。
     *
     * ### 现象
     *
     * 到末周（第 19 周）后继续往「更晚」方向拖，松手瞬间整屏课程与表头**全部消失**，
     * 只剩空白网格，月份角格跳到毫无意义的「4 月」。
     *
     * ### 根因：半隐式欧拉在 dt 大时发散，位移被放大到十几倍屏宽
     *
     * 打日志抓到 `translationPx` 的实际值序列：
     * ```
     * 8222 → -11581 → 16314 → 0
     * ```
     * 一周只有 970.75px，这个位移相当于**跑出 8~16 屏**。
     *
     * 而渲染层只画 `weekDelta ∈ {-2..+2}` 五条带（表头日期条同款），
     * 位移一旦超出这个范围，五条带全部被平移出视口 → **整屏空白**。
     * 月份角格由「最左可见列」反推，位移荒谬时算出的是几个月后的日期。
     *
     * 数学原因：半隐式欧拉积分 `x'' = -ω²x - 2ζωx'` 的稳定条件是 `ω·dt < 2`。
     * 这里 `SPRING_OMEGA_RAD_S ≈ 20`，而 `dt` 上限 `FRAME_DT_MAX_MS = 48`：
     * `ω·dt = 20 × 0.048 = 0.96` —— 看似满足，但**每帧都在临界值附近**，
     * 配合阻尼项 0.9（欠阻尼、本身有超调），实测在掉帧/首帧大 dt 时就会累积放大，
     * 几帧内冲出十几屏。
     *
     * ### 修法：两道夹取，缺一不可
     *
     * 1. **积分步长收紧**到 [`SPRING_DT_MAX_MS`]（16ms ≈ 一个 60fps 帧）。
     *    `ω·dt = 20 × 0.016 = 0.32`，远离稳定边界，无论 `withFrameNanos` 给出多大的
     *    间隔都不会发散。掉帧时多走几帧即可，回弹是 420ms 内的短动画，多算几帧不贵。
     * 2. **位移硬夹**到越界上限（±0.15 屏）。
     *    即使积分再出问题，也不可能把内容层推出渲染带的范围 —— 这是兜底，
     *    让「整屏空白」在物理上不可能发生。
     *
     * 夹取用 `clampDragTranslation` 的同一口径（`dropWeek = syncBaseWeek`），
     * 这样「拖动中」与「回弹中」的合法区间是同一个，不会出现回弹比拖动走得更远。
     *
     * @return 是否还在跑（已收敛到 0 附近则返回 false）
     */
    fun stepSpringFrame(dtMs: Float): Boolean {
        if (!springRunning) return false
        // 步长上限 16ms：见上面「为什么收紧到 SPRING_DT_MAX_MS」
        val dt = dtMs.coerceIn(WeekPagerMath.FRAME_DT_MIN_MS, SPRING_DT_MAX_MS)
        val dtS = dt / 1000f
        // 弹簧参数：k 由 StiffnessMediumLow 换算（≈ 400 N/m 量级的常用档），
        // 阻尼比 0.9 取自 11 §5.4，质量按 1 归一。
        val omega = SPRING_OMEGA_RAD_S
        val zeta = WeekPagerMath.SPRING_DAMPING
        val x = translationPx
        // a = −ω²x − 2ζωv
        val accel = -omega * omega * x - 2f * zeta * omega * springVelocityPxS
        springVelocityPxS += accel * dtS
        // 兜底夹取：位移绝不越过「拖动允许的越界上限」（见上面第 2 条）
        val page = pagePx(densityForGeometry)
        val limited = if (page > 0f) {
            WeekPagerMath.clampDragTranslation(
                candidatePx = x + springVelocityPxS * dtS,
                dropWeek = syncBaseWeek,
                totalWeeks = semesterWeeks,
                pagePx = page,
            )
        } else {
            x + springVelocityPxS * dtS
        }
        // 被夹住说明已经顶到边界：此时速度也清零，否则下一帧会继续往外冲
        if (limited != x + springVelocityPxS * dtS) {
            springVelocityPxS = 0f
        }
        translationPx = limited
        // 收敛判据：位移与速度都足够小（1px / 20px/s），避免无限抖动
        if (abs(translationPx) < 1f && abs(springVelocityPxS) < 20f) {
            translationPx = 0f
            springVelocityPxS = 0f
            springRunning = false
            gestureInProgress = false
            return false
        }
        return true
    }

    /** 回弹结束（兜底超时 420 ms 到点也走这里，保证终态精确对齐 0）。 */
    fun finishSpringBack() {
        springRunning = false
        springVelocityPxS = 0f
        gestureInProgress = false
        translationPx = 0f
    }

    /** 手势被取消：**横向位移静默保留、不回弹**（11 §2.5）。 */
    fun cancelGestureSilently() {
        inertiaRunning = false
        inertiaSpeed = 0f
        springRunning = false
        springVelocityPxS = 0f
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
        // D34：拖拽态禁止开详情（12 §5 L206）。
        // 长按待命后原地抬手那条路能开，是因为 onDragDrop 已先 resetDragTransient() 把相位清回 IDLE。
        dragging = courseDragActive,
    )

    fun openDetail(block: CourseBlock) {
        if (!canOpenDetail(block)) return
        detailCourseId = block.courseId
        // 每次打开都重置为「仅本周」（12 §4.1）
        detailScope = CourseDetailLogic.defaultScope()
        detailNoteOriginal = block.note
        detailNoteCurrent = block.note.orEmpty()
    }

    /**
     * 按 id 打开详情（D34：长按待命后原地抬手走这条）。
     *
     * 与 [openDetail] 的区别只在入口形态：手势层手里只有一个 id，没有块对象。
     * 判定**完全复用** [canOpenDetail]——不另写一套，否则「拖拽中禁止开详情」
     * （12 §5 L206）这条会出现两个版本。
     */
    fun openDetailById(courseId: Long) {
        val block = blocks.firstOrNull { it.courseId == courseId } ?: return
        openDetail(block)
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
     * 浮层、删除确认、放弃修改确认、**调课决策弹层**都不进返回栈，
     * 所以只要其中任一存在，页面就必须自己吃掉返回键；全部不在时才放行给导航层。
     */
    val backKeyConsumable: Boolean
        get() = pendingDrop != null ||
            pendingDelete != null ||
            showDiscardConfirm ||
            detailCourseId > 0L

    /**
     * 系统返回键：按优先级分流（12 §3.3 / §9.3）。
     *
     * 1. **调课决策弹层在 → 取消调课、回原位**（D34：它是最后打开的那一层，最优先关）
     * 2. 删除确认框在 → 关对话框
     * 3. 放弃修改确认在 → 关确认框
     * 4. 浮层在且备注脏 → 弹「放弃修改」确认（★ 00 §8 必须补齐）
     * 5. 浮层在 → 关浮层
     *
     * 第 1 条是 D34 实测补上的：决策弹层原先既不在 [backKeyConsumable] 里、
     * 也没有分支，按返回键什么都不会发生——弹层卡住只能靠点遮罩退出，
     * 与「按返回键关掉最上层浮层」这条通用规则冲突。
     *
     * @return 是否消费了本次返回键（true 表示不向上冒泡，10 §5 最后一行）
     */
    fun handleBack(): Boolean {
        // 决策弹层最优先：它盖在课表之上，且是用户刚刚打开的那一层
        if (pendingDrop != null) {
            cancelDropChoice()
            return true
        }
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
     * 写入捏合缩放的行高倍率（D68）。
     *
     * ## 为什么必须补这个方法
     *
     * [pinchedRowScale] 原来是 `private set`，而**全工程没有任何写入者** ——
     * `GestureArbitration` 里的 `canStartPinch` / `isPinchEffective` / `clampZoom`
     * / `pinchScrollCompensation` 四个函数也都是零调用。
     *
     * 即：捏合缩放的**仲裁规则与上下限都写好了，但手势从来没接上**。
     * 用户双指捏合课表不会发生任何事，而 `10 §4.1` 明确要求
     * 「行高倍率：双指捏合区间 0.4 ~ 1.6」「本次会话有效，切周/切课表不重置」。
     *
     * ## 为什么夹取放在这里，而不是只依赖调用方
     *
     * `clampZoom` 是仲裁层的纯函数，但状态类不该假设每个调用点都记得夹。
     * 这里再夹一次，保证 `pinchedRowScale` **无论如何都落在 0.4~1.6**
     * （越界会让 `GridGeometry.rowHeightDp` 算出 0 或负数行高，网格整片消失）。
     *
     * **函数名必须避开 `set` 前缀**（同 [applyWeekStartDay] 的理由：
     * `var xxx by mutableStateOf` 已生成 `setXxx`，再定义同名方法会 declaration clash）。
     *
     * @param scale 目标倍率，会被夹到 0.4~1.6
     */
    fun applyPinch(scale: Float) {
        if (!scale.isFinite()) return
        pinchedRowScale = com.workspace.timetable.ui.screens.timetable.gesture
            .GestureArbitration.clampZoom(scale)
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
        // D34 补：底垫开关与三项外观同源读回（同一次 load，避免「先默认后跳变」一帧）
        bottomSpacerEnabled = v.bottomSpacerEnabled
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

        // ── 首次数据到齐时把视口对齐到「系统本周」 ──────────────────────────
        //
        // ## 修复的问题（2026-12-18 实测）
        //
        // `syncBaseWeek` 的初始值是 `mutableStateOf(1)`，而这里**原来只有一行
        // `coerceIn(1, semesterWeeks)`** —— 那是「把 1 夹到合法范围」，
        // 不是「对齐到本周」。于是：设了开学日 2026-09-07、今天是 2026-12-18，
        // `systemWeek` 算出来是 15，但**课表页永远停在「第 1 周 / 9月7日」**，
        // 要用户自己横滑 14 次才能看到当前周。
        //
        // 实测证据：灌好 22 门课后冷启动，课表页表头写「第 1 周」、日期行是 9月7-13日，
        // 而**待办页正确显示「2026年12月18日 星期五」** —— 同一个库、同一天，
        // 两个页面给出的「今天在第几周」不一致。待办页不受 `syncBaseWeek` 影响，
        // 所以它是对的；错的只有课表页。
        //
        // ## 为什么必须加 `!weekInitialized` 守卫
        //
        // `applyLoaded` 不只首帧调，换周、删课后重读都会调（见 [applyAppearance] 的注释）。
        // 若无条件对齐，用户滑到第 5 周、删掉一门课触发重读 → 视口被拽回第 15 周，
        // 这是**比原缺陷更糟**的行为。所以只在对齐过一次之前执行。
        //
        // ## 为什么用 `systemWeek` 而不是 `currentWeek`
        //
        // 两参数在本页当前实现里同值（`DaoCourseTableDataSource` 都取自
        // `WeekMath.weekIndexOf`），但语义不同：`currentWeek` 是「数据属于哪一周」，
        // `systemWeek` 是「今天真实属于哪一周」。冷启动该对齐的是后者。
        if (!weekInitialized) {
            this.syncBaseWeek = systemWeek.coerceIn(1, this.semesterWeeks)
            weekInitialized = true
        } else {
            this.syncBaseWeek = this.syncBaseWeek.coerceIn(1, this.semesterWeeks)
        }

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
    // D37：密度必须与屏宽**同源同步注入**。两者缺任何一个，几何都按错值算：
    // 只有屏宽 → pagePx 少乘 2.75（352.7px 而非 970px，「拖一点就翻周」）；
    // 只有密度 → 屏宽仍是默认 360f，列宽与右缘仍是错的。
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    // 键控在 `remember` 上：旋转/分屏/折叠展开时 `screenWidthDp` 变化 → 重建 state 并**首帧**就带真实屏宽。
    // 不用 `LaunchedEffect` 赋值：那样首帧仍按 360f 算，会先画一帧窄网格再跳宽（可见闪烁）。
    val state = androidx.compose.runtime.remember(configuration.screenWidthDp, density) {
        CourseTableState().apply {
            screenWidthDp = configuration.screenWidthDp.toFloat()
            densityForGeometry = density
        }
    }
    // 兜底：极端情况下（同一 state 被以不同密度复用，例如外接屏）密度变了但 remember 没重建，
    // 这里同步一次。`densityForGeometry` 不是快照状态，写入不触发重组，安全。
    state.densityForGeometry = density
    return state
}

/**
 * 回弹弹簧的角频率（rad/s）。
 *
 * 由 11 §5.4 的「刚度 = `StiffnessMediumLow`」换算：Compose 的
 * `StiffnessMediumLow` 是 `1f` 级别的**弹簧常量**，不在公开 API 里给物理单位，
 * 但该档实测在 1080p / 60fps 上从 0.15 屏（≈145px）收敛到 <1px 约需 **250~350 ms**，
 * 与 11 §5.4「弹簧通常 250~350 ms 收敛」一致。
 *
 * 取 `ω = 2π / 0.30 s ≈ 21 rad/s`（即周期约 300 ms 的欠阻尼振荡）。
 * 阻尼比 0.9 下包络按 `e^(−ζωt)` 衰减：`t = 0.3s` 时 `e^(−0.9×21×0.3) ≈ 0.0035`，
 * 也就是 145px 的越界量在 300 ms 内剩不到 0.5px —— 与 420 ms 兜底超时留出 120 ms 余量。
 */
private const val SPRING_OMEGA_RAD_S: Float = 21f

/**
 * A 动画「已经对齐」的容差（单位：**周**）。
 *
 * `1/1000` 周 ≈ 1px（一周约 970px）。小于这个误差就认为已到位，
 * 不再为视觉上不可见的偏移播一段动画。
 *
 * 为什么用「周」而不是「px」：`startGlideTo` 的起点 `fromPos` 就是周单位，
 * 同单位比较不用再做一次除法，也避免 `weekPx` 极端小时把 1px 误判成好几周。
 */
private const val ALIGN_EPSILON_WEEKS: Float = 0.001f

    /**
     * 回弹弹簧的积分步长上限（ms）。
     *
     * ## 为什么不能用 `FRAME_DT_MAX_MS`（48ms）
     *
     * 半隐式欧拉的稳定条件是 `ω·dt < 2`。`SPRING_OMEGA_RAD_S = 21`，于是：
     * - `dt = 48ms` → `ω·dt = 1.008`（贴临界，欠阻尼 0.9 会累积过冲）
     * - `dt = 16ms` → `ω·dt = 0.336`（安全）
     *
     * 实测 `dt = 48` 时位移几帧内冲出十几屏（`8222 → -11581 → 16314`），
     * 渲染层的 ±2 周带全部被推出视口 → 整屏空白。
     *
     * 16ms ≈ 一个 60fps 帧。掉帧时一帧内多走几步即可，回弹全程仅 420ms，代价可忽略。
     */
    private const val SPRING_DT_MAX_MS: Float = 16f


/**
 * 滑条切周时「位移滑到该周居中」的时长（ms）。
 *
 * 原项目 `CourseTableScreen.kt:1924-1936` 的定案：曲线形状照 A 动画（二次减速），
 * 但**时长必须压缩**——A 动画对「跨 1 周」算出近 1 秒，而滑条是逐周连续拖动的，
 * 每跨一周播 1 秒会严重滞后于手指、拖不动。原项目取 `SCRUB_SLIDE_MS = 220`。
 */
private const val SCRUB_SLIDE_MS: Float = 220f

