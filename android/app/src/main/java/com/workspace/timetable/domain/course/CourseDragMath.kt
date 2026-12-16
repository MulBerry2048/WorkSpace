package com.workspace.timetable.domain.course

/**
 * 课块长按拖拽的**坐标数学与三阶段判定**（F-04 / 11 §2.2 第 3 条 / 12 §5）。
 *
 * ## 为什么抽到 domain 而且必须纯
 *
 * 本工程惯例（`WeekPagerMath` / `WeekScrub` / `DragReschedule` 同款）：**连续手势的数学一律抽成纯函数**。
 * 理由不是「好看」，是**可验证性**：模拟器无法可靠注入「长按 400ms 再斜着拖 137px」这种连续手势
 * （`adb shell input` 的时序不可控，实测同一段脚本跑三次落点差 1~2 格），而纯函数能 JVM 穷举边界。
 * 上一轮原项目就吃过这个亏：手势文件里另写了一套判定，单测测的是生产上从不执行的那个实现。
 *
 * ## 三阶段语义（12 §5 L203~L205 逐字）
 *
 * - [Phase.IDLE]：手指按下但未满 **400ms**。此时移动是**滚动/换周**，不是拖拽；
 * - [Phase.ARMED]：满 400ms 进入**待命**。原地抬手指 → 打开详情浮层；移动 **≥8dp** → 转拖拽；
 * - [Phase.DRAGGING]：已转入拖拽。此时抬手是**落地**，不再开详情。
 *
 * 两个阈值都来自规格，不得改小（改小会误触、改大则「怎么长按都没反应」）：
 * `--longpress-delay` = 400ms、`F-04 §2` = 8dp。
 */
object CourseDragMath {

    /** 长按判定时长（`--longpress-delay`，容差 ±50ms）。 */
    const val ARM_DELAY_MS: Long = 400L

    /** 待命态转入拖拽的位移阈值（`F-04 §2`，欧氏距离）。 */
    const val MOVE_THRESHOLD_DP: Float = 8f

    /**
     * 单帧位移的可信上限（px）。
     *
     * 手指一帧（~16ms）在 440dpi 上正常最多走 100~200px。超过这个量只可能是**指针错乱**
     * （拿到另一根手指 / 手指重注册换了 id），而不是真实移动。这类帧整帧丢弃：
     * 夹到上限会凭空产生位移，丢弃等于「这一帧没动」，对累计量的污染最小。
     */
    const val MAX_STEP_PX: Float = 400f

    /** 拖拽三阶段。 */
    enum class Phase {
        /** 未达 400ms（或已结束）。 */
        IDLE,

        /** 满 400ms 待命：抬手开详情，移动转拖拽。 */
        ARMED,

        /** 已转入拖拽：抬手落地，不再开详情。 */
        DRAGGING,
    }

    /**
     * 三阶段状态机（`SM-01` P2→P4）。
     *
     * **判定权威只此一处**：手势层只负责把「按下 / 时间到 / 移动 / 抬手」四个事件喂进来，
     * 不自己判断阶段。原项目第 72 轮的教训就是手势层另写了一套判定，
     * 结果两套阈值语义分叉（斜着拖时直线距离增长慢、累加位移增长快）。
     *
     * @param armDelayMs 长按判定时长，默认 [ARM_DELAY_MS]
     * @param moveThresholdDp 转入拖拽的位移阈值，默认 [MOVE_THRESHOLD_DP]
     */
    class Machine(
        private val armDelayMs: Long = ARM_DELAY_MS,
        private val moveThresholdDp: Float = MOVE_THRESHOLD_DP,
    ) {

        var phase: Phase = Phase.IDLE
            private set

        private var armedAtMs: Long = 0L
        private var accumulatedX: Float = 0f
        private var accumulatedY: Float = 0f

        /** 手指按下：回到 [Phase.IDLE] 并清零累计量。 */
        fun onDown() {
            phase = Phase.IDLE
            accumulatedX = 0f
            accumulatedY = 0f
        }

        /**
         * 外部计时器在 [armDelayMs] 到点时调用。
         *
         * @param elapsedMs 自按下起已过时长
         * @return true = 进入待命态（调用方据此震动一次、置浮起）
         */
        fun onLongPress(elapsedMs: Long): Boolean {
            if (phase != Phase.IDLE) return false
            if (elapsedMs < armDelayMs) return false
            phase = Phase.ARMED
            armedAtMs = elapsedMs
            accumulatedX = 0f
            accumulatedY = 0f
            return true
        }

        /**
         * 移动一帧（**单帧增量**，不是绝对坐标差）。
         *
         * 阈值按**欧氏距离**判（`hypot`），不是分轴判——否则斜着拖会一直不触发。
         * 位移**必须累加**：手指一次只动 2~3dp 时单次 delta 永远到不了 8dp。
         *
         * @return true = 本次移动使状态从 ARMED 转入 DRAGGING
         */
        fun onMove(deltaX: Float, deltaY: Float): Boolean {
            if (phase != Phase.ARMED) return false
            if (!deltaX.isFinite() || !deltaY.isFinite()) return false
            accumulatedX += deltaX
            accumulatedY += deltaY
            val dist = kotlin.math.hypot(accumulatedX, accumulatedY)
            if (dist >= moveThresholdDp) {
                phase = Phase.DRAGGING
                return true
            }
            return false
        }

        /**
         * 抬手。
         *
         * @return true = 待命态未移动就抬手（**应打开详情浮层**）；false = 拖拽中抬手（落地）或本来就没到待命态
         */
        fun onUp(): Boolean {
            val wasArmedWithoutMove = phase == Phase.ARMED
            phase = Phase.IDLE
            return wasArmedWithoutMove
        }

        /** 手势被打断（来电 / 切后台 / 父容器夺事件）：静默回 IDLE，不落地、不回弹。 */
        fun cancel() {
            phase = Phase.IDLE
            accumulatedX = 0f
            accumulatedY = 0f
        }

        /** 已处于待命态的时长（供 UI 做长按反馈用）。 */
        fun armedDurationMs(nowMs: Long): Long =
            if (phase == Phase.ARMED) (nowMs - armedAtMs).coerceAtLeast(0L) else 0L
    }

    /**
     * 位移换算成格数的**对称取整**。
     *
     * ## 为什么不能用 `toInt()`
     *
     * Kotlin 的 `Float.toInt()` 对负数是**向零截断**：`(-0.9f).toInt() == 0`、`(-1.0f).toInt() == -1`。
     * 于是「往左拖 0.9 格」与「往右拖 0.9 格」都算 0 格（看似对称），但「往左 1.0 格」算 −1 格、
     * 「往右 1.0 格」算 +1 格 —— 边界上差整整一格：手指从正中往左轻推，块要么不动、要么猛地跳一格。
     * 原项目第 64 轮用户原话：「拖动的时候位置飘」。正解是 `round`：以 ±0.5 格为界，左右/上下完全镜像，
     * 块总是落在**离手指最近**的那一格。
     *
     * @param offsetPx 相对按下点的累计位移（px）
     * @param cellPx 一格的实际像素宽/高（**必须含捏合倍率**，见 `GridGeometry.rowHeightDp`）
     * @return 格数增量；几何非法（非有限值 / 格宽 ≤ 0）时返回 0，不抛异常
     */
    fun gridDelta(offsetPx: Float, cellPx: Float): Int {
        if (!offsetPx.isFinite() || !cellPx.isFinite() || cellPx <= 0f) return 0
        val cells = kotlin.math.round(offsetPx / cellPx)
        if (!cells.isFinite()) return 0
        // 防御：极端坏帧下 round 结果可能超出 Int 范围（Float→Int 饱和成 Int.MAX_VALUE 后会把
        // 目标格算到天文数字）。夹到一个「一定越界」的小范围，由调用方的 coerceIn 兜住。
        return cells.coerceIn(-999f, 999f).toInt()
    }

    /**
     * 一个落点格：星期 + 起始节。
     */
    data class Slot(
        val dayOfWeek: Int,
        val startPeriod: Int,
    )

    /**
     * 落点解析结果：**目标格 + 是否有效**，两者必须一起给出。
     *
     * ## 为什么不能只返回「夹取后的格子」
     *
     * [targetSlot] 用 `coerceIn` 把越界坐标夹成最近的合法格，这对**预览高亮**是对的
     * （高亮总得指向某一格），但**对落地判定是错的**：夹取把「拖到表头」「拖到网格左右外侧」
     * 这些本该拒绝的落点全部变成了合法格。
     *
     * 真机实测就是这样：把「线性代数」向上拖到星期表头区松手，
     * 落点被算成「周五第 1 节」——弹层照常弹出，用户以为拖成功了。
     * 而 `hitTest` 拿到的永远是一个合法格，它没有能力发现「这一格根本不是手指所在的位置」。
     *
     * 所以越界必须在**坐标 → 格**这一步判：未夹取的原始格若出界，直接标记无效。
     */
    sealed interface Drop {
        /** 落在网格内：[slot] 是夹取后的最近格（与预览高亮同源）。 */
        data class Inside(val slot: Slot) : Drop

        /** 落在网格左右外侧（列出界）或上边界之外（表头 / 行标）→ 回弹 + 「请拖到课表格子内」。 */
        data object Outside : Drop

        /** 落在网格内但节次超上限 → 回弹 + 「目标节次超出范围」。 */
        data object BeyondPeriods : Drop
    }

    /**
     * 把「相对按下点的位移」解析成落点（**坐标 → 目标格的唯一入口**）。
     *
     * 分三态的理由见 [Drop]。三条边界与原项目判据一致：
     * - 列出界 → [Drop.Outside]（表头区 / 网格左右外侧）
     * - 行超出顶部（含表头区）→ [Drop.Outside]
     * - 行超出底部 → [Drop.BeyondPeriods]（节次超限，文案不同）
     *
     * @param originDay 被拖块原星期
     * @param originStart 被拖块原起始节
     * @param offsetX 相对按下点的累计位移 x（px）
     * @param offsetY 同上 y
     * @param columnWidthPx 一列的实际像素宽
     * @param rowHeightPx 一节的实际像素高
     * @param visibleColumns 当前可见列序
     * @param periodCount 每天节数
     * @param bottomSpacerPx 网格底部额外落点区高度（px，0 = 无底垫）。
     *   拖拽时页面会把网格下方真的空出 120dp（10 §2.4 L118 / §8 L286 / §9 第 20 条），
     *   落在**这块空白里**必须仍然算「最后一节」，否则用户拖到那 120dp 上松手会得到
     *   「目标节次超出范围」——白白空出空间却用不上。
     */
    fun resolveDrop(
        originDay: Int,
        originStart: Int,
        offsetX: Float,
        offsetY: Float,
        columnWidthPx: Float,
        rowHeightPx: Float,
        visibleColumns: List<Int>,
        periodCount: Int,
        bottomSpacerPx: Float = 0f,
    ): Drop {
        val periods = periodCount.coerceAtLeast(1)
        val curCol = visibleColumns.indexOf(originDay)
        // 被拖块所在的天被隐藏（关周末 / 换周瞬间）：没有可拖的目标，按无效处理
        if (curCol < 0) return Drop.Outside

        val colDelta = gridDelta(offsetX, columnWidthPx)
        val rowDelta = gridDelta(offsetY, rowHeightPx)
        val rawCol = curCol + colDelta
        val rawRow = originStart + rowDelta

        // 左右拖出可见列 → 表头区 / 网格外侧
        if (rawCol !in visibleColumns.indices) return Drop.Outside
        // 往上拖出网格顶（含星期表头区）→ 无效
        if (rawRow < 1) return Drop.Outside
        if (rawRow > periods) {
            // 底垫内（最后一节下方那 120dp）→ 仍算落在最后一节
            if (bottomSpacerPx > 0f && rowHeightPx.isFinite() && rowHeightPx > 0f) {
                val spacerCells = bottomSpacerPx / rowHeightPx
                val overCells = (originStart + rowDelta) - periods
                // overCells 是「落到超出最后一节多少格」；底垫覆盖的格数按高度折算
                if (overCells <= spacerCells) {
                    return Drop.Inside(Slot(visibleColumns[rawCol], periods))
                }
            }
            return Drop.BeyondPeriods
        }

        return Drop.Inside(Slot(visibleColumns[rawCol], rawRow))
    }
    /**
     * 「夹取到最近格」的便捷版：**只给预览高亮用**，不用于落地判定。
     *
     * ## D34 实测教训：落地不得用它
     *
     * 它用 `coerceIn` 把越界坐标夹成最近的合法格。对**高亮**这是对的（高亮总得指向某一格），
     * 但对**落地判定**是错的——夹取会把「拖到表头」「拖出网格左右外侧」这些本该拒绝的落点
     * 全部变成合法格。真机就是这样：把块向上拖到星期表头区松手，落点被算成「周五第 1 节」，
     * 弹层照常弹出。
     *
     * **落地一律走 [resolveDrop]**（它返回三态，能区分「格内 / 表头外 / 节次超限」）。
     * 本函数保留只为「预览要高亮哪一格」这类纯视觉用途。
     */
    fun targetSlot(
        originDay: Int,
        originStart: Int,
        colDelta: Int,
        rowDelta: Int,
        visibleColumns: List<Int>,
        periodCount: Int,
    ): Slot {
        val periods = periodCount.coerceAtLeast(1)
        val curCol = visibleColumns.indexOf(originDay)
        if (curCol < 0) return Slot(originDay, originStart.coerceIn(1, periods))
        val targetCol = (curCol + colDelta).coerceIn(0, visibleColumns.size - 1)
        val day = visibleColumns[targetCol]
        val period = (originStart + rowDelta).coerceIn(1, periods)
        return Slot(day, period)
    }

    /**
     * 松手后把「跟手位移」吸附到最近整格的偏移量（px）。
     *
     * 拖动中是**纯跟手**（一个像素都不吸附），松手后要让用户看到「课会落到哪一格」。
     * 两者是两个量，不能合并：吸附会破坏跟手的连续性（原项目第 75 轮用户原话
     * 「回拖连续性依旧有问题」—— 吸附时反向拖动是阶梯式跳变）。
     *
     * @return `(snapX, snapY)`：整格偏移，供预览用
     */
    fun snapOffset(offsetX: Float, offsetY: Float, cellWidthPx: Float, rowHeightPx: Float): Pair<Float, Float> {
        val cd = gridDelta(offsetX, cellWidthPx)
        val rd = gridDelta(offsetY, rowHeightPx)
        val sx = if (cellWidthPx.isFinite() && cellWidthPx > 0f) cd * cellWidthPx else 0f
        val sy = if (rowHeightPx.isFinite() && rowHeightPx > 0f) rd * rowHeightPx else 0f
        return sx to sy
    }

    /**
     * 拖拽位移的跟手累加器状态（不可变，便于回放断言）。
     *
     * @param lastGood 上一次**确认可信**的手指位置（块内坐标）
     * @param pending 上一帧那个「超限、待确认」的位置；`null` = 没有待确认帧
     * @param output 对外输出的累计位移（相对按下点），**可增可减**
     */
    data class OffsetState(
        val lastGoodX: Float,
        val lastGoodY: Float,
        val pendingX: Float? = null,
        val pendingY: Float? = null,
        val outputX: Float = 0f,
        val outputY: Float = 0f,
    ) {
        /** 是否有待确认帧。 */
        val hasPending: Boolean get() = pendingX != null
    }

    /** 创建初始状态：`lastGood` 从按下点开始，第一步不会被上限误判。 */
    fun initialOffsetState(downX: Float, downY: Float): OffsetState =
        OffsetState(lastGoodX = downX, lastGoodY = downY)

    /**
     * 喂入一帧手指位置，输出**跟手位移**。
     *
     * ## 为什么要「坏帧剔除」而不是直接用 `position − downPos`
     *
     * 直接算绝对坐标差看着等价，但把可靠性全押在「这一帧位置一定可信」上。只要有一帧拿到错的
     * pointer（多点触控第二根手指、手掌误触、厂商驱动重注册 id），那一帧就给出一个**远小于真实值**
     * 的坐标差 → 视觉上块「跳回原位」，下一帧又跳出去。原项目用户原话：「课变成两节在闪」。
     *
     * ## 判据：坏帧不是「值变小」，而是「偏离后立刻回归」
     *
     * 真实手指移动是**连续**的：相邻两帧位置差有界（[MAX_STEP_PX]）。坏帧的特征是
     * **这一帧突然偏离很远，下一帧又回到原轨迹附近**。所以用两帧确认：
     * 超限帧先挂起（输出保持上一帧）；下一帧若与它连续 → 是真实的大幅移动，两帧一起接受；
     * 若回到 `lastGood` 附近 → 是孤立坏帧，丢弃。
     *
     * **不得改回「单调递增」**：值只增不减时往回拖块纹丝不动（原项目第 74 轮用户原话
     * 「课程不跟手且大幅度运动会出现错误」），而拖拽中回退是最常见的操作。
     *
     * @param state 当前状态
     * @param x 本帧手指 x（块内坐标）
     * @param y 本帧手指 y（块内坐标）
     * @param downX 按下点 x
     * @param downY 按下点 y
     */
    fun feedOffset(
        state: OffsetState,
        x: Float,
        y: Float,
        downX: Float,
        downY: Float,
    ): OffsetState {
        if (!x.isFinite() || !y.isFinite()) return state

        fun outputOf(px: Float, py: Float): Pair<Float, Float> {
            val dx = px - downX
            val dy = py - downY
            return if (dx.isFinite() && dy.isFinite()) dx to dy else state.outputX to state.outputY
        }

        val stepFromGood = kotlin.math.hypot(x - state.lastGoodX, y - state.lastGoodY)
        val px = state.pendingX
        val py = state.pendingY

        // ── 有「待确认帧」在等本帧裁决 ──
        if (px != null && py != null) {
            val stepFromPending = kotlin.math.hypot(x - px, y - py)
            return if (stepFromPending <= MAX_STEP_PX) {
                // 与待确认帧连续 → 真实的大幅移动，两帧一起接受
                val (ox, oy) = outputOf(x, y)
                OffsetState(lastGoodX = x, lastGoodY = y, outputX = ox, outputY = oy)
            } else if (stepFromGood <= MAX_STEP_PX) {
                // 待确认帧是孤立坏帧 → 丢弃；本帧相对 lastGood 在限内，正常采用
                val (ox, oy) = outputOf(x, y)
                OffsetState(lastGoodX = x, lastGoodY = y, outputX = ox, outputY = oy)
            } else {
                // 本帧也超限 → 自己成为新的待确认帧，输出保持不变
                OffsetState(
                    lastGoodX = state.lastGoodX,
                    lastGoodY = state.lastGoodY,
                    pendingX = x,
                    pendingY = y,
                    outputX = state.outputX,
                    outputY = state.outputY,
                )
            }
        }

        // ── 没有待确认帧 ──
        if (!stepFromGood.isFinite() || stepFromGood > MAX_STEP_PX) {
            return OffsetState(
                lastGoodX = state.lastGoodX,
                lastGoodY = state.lastGoodY,
                pendingX = x,
                pendingY = y,
                outputX = state.outputX,
                outputY = state.outputY,
            )
        }

        // 正常帧：**直接用绝对位移**，可增可减 → 跟手
        val (ox, oy) = outputOf(x, y)
        return OffsetState(lastGoodX = x, lastGoodY = y, outputX = ox, outputY = oy)
    }
}
