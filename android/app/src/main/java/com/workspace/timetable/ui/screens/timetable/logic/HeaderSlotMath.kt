package com.workspace.timetable.ui.screens.timetable.logic

/**
 * 主表头「第 N 周」槽位的定位算法 + 「回到本周」的几何可见性判据。
 *
 * 本文件是 D42 / D43 的**纯数学**部分（不引用 Compose，可在 JVM 上穷举断言），
 * 渲染层只负责按算出来的 x 摆文字。
 *
 * ## 来源
 *
 * 原项目 `domain/timeline/HeaderLabelLayout.kt`（119 行）+ `CourseTableScreen.kt:2218-2227`。
 * 原项目经第 82/83/97 轮反复调整才定下这套式子，这里**逐式复刻**，不重新发明。
 *
 * ## 用户规则（原项目第 83 轮逐句记录，本工程沿用）
 *
 * > 「靠左对齐边界，与左边界有间隔，间隔大小 = 上下间隔大小。」
 * → 阶段 ①：左对齐到**所属格子的左边界**，间距 = `insetPx`（与上下间距同值 12dp）。
 *
 * > 「当无法对齐到左边界（左边界已经移动到屏幕外面），则以屏幕左侧为左边界。」
 * → 阶段 ②：格子左缘滚出屏幕左侧后，改用**屏幕左缘**当左边界，即钉在 `insetPx`。
 *
 * > 「当边界移动到右侧的时候导致屏幕右边界压缩主表头信息，则主表头信息依旧对齐边界左侧，
 *  无视屏幕右边界，直到对齐的左边界移动到屏幕右边界都不会消失该表头」
 * → 阶段 ③：格子**右**边界从右侧压过来时**不提前消失**，允许文字溢出屏幕右侧。
 *
 * > 「当运动到左边界……被右边压缩来的边界开始压缩后，保持与右边来的那个边界的间隔，
 *  然后左侧不再对齐左边界，而是以右侧边界为锚点慢慢移出屏幕直到完全消失」
 * → 阶段 ④：一旦「右边界会碰到文字」，切换锚点到**格子右缘**、保持 `insetPx`。
 *
 * > 「但是注意当完全无法看见表头时注意停止渲染」
 * → 不渲染的唯一条件是文字**完全**移出左缘：`left + width <= 0`。
 *
 * ## 合成一条式子
 *
 * ```
 * base          = max(cellLeft + inset, inset)     // ① + ②
 * rightAnchored = cellRight - inset - labelWidth   // ④
 * left          = min(base, rightAnchored)         // ③④ 的连续切换
 * visible       = left + labelWidth > 0
 * ```
 *
 * 用 `min` 而不是 if-else：两个阶段在切换点必须**连续**（不能跳），
 * `min` 天然连续（切换那一刻两者相等）；if-else 会在切换点差一像素。
 */
object HeaderSlotMath {

    /**
     * 一个周次槽位算好之后的定位结果。
     *
     * @param weekNo 该槽位的**绝对周号**
     * @param leftPx 文字左缘（**相对七列区左缘**，px）。渲染层不要再加轴宽——
     *   原项目第 82 轮实测过，加了会让整体右移一个行标列宽。
     */
    data class Slot(
        val weekNo: Int,
        val leftPx: Float,
    )

    /**
     * 一个槽位的左缘（相对七列区左缘，px）；**文字完全不可见**时返回 `null`。
     *
     * @param cellIndex 该格子相对基准周的序号（-1 / 0 / +1，可为小数）
     * @param cellWidth 格子宽 = 一周宽 = 七列区宽（px）
     * @param scrollX 视口横向滚动量（px）。注意符号：本工程的位移是
     *   `格子左缘 = cellIndex * cellWidth + translationPx`，
     *   而本式的坐标系是 `格子左缘 = cellIndex * cellWidth - scrollX`，
     *   所以调用方必须传 `scrollX = -translationPx`。
     * @param labelWidth 标签**实测**宽度（px）。必须实测，不能估算——
     *   「第 1 周」与「第 19 周」不等宽，字号放大后差得更多。
     * @param insetPx 间距（px），用户要求「与上下间隔同值」
     */
    fun anchorLeft(
        cellIndex: Float,
        cellWidth: Float,
        scrollX: Float,
        labelWidth: Float,
        insetPx: Float,
    ): Float? {
        // 非有限值一律当作「算不出来」：NaN 会沿着「比较恒 false」这条路
        // 把整片内容静默抹掉（原项目 H30 的教训），直接拒绝比事后兜底便宜。
        if (!cellIndex.isFinite() || !cellWidth.isFinite() || !scrollX.isFinite()) return null
        if (!labelWidth.isFinite() || !insetPx.isFinite()) return null
        if (cellWidth <= 0f || labelWidth <= 0f) return null

        val cellLeft = cellIndex * cellWidth - scrollX
        if (!cellLeft.isFinite()) return null
        val cellRight = cellLeft + cellWidth
        if (!cellRight.isFinite()) return null

        // ① 左对齐格子左边界；② 左边界已滚出屏幕左侧 → 以屏幕左缘为左边界。
        //
        // ⚠ **这一行必须与原文逐字一致**（原项目 `domain/timeline/HeaderLabelLayout.kt:106`）：
        // `val leftAligned = maxOf(cellLeft + insetPx, insetPx)`
        //
        // 我一度把它改成「只有 `cellIndex == 0`（基准周）才钉紧」，理由是
        // 「横滑时基准周标题纹丝不动、看起来像卡住」。**那是错的**——
        // 原项目的设计就是**钉紧**：用户要求「无论怎么滑，『第 N 周』这条信息都要在」，
        // 邻周的标题从右侧平移进来、与钉住的那条替换。
        // 把它改成「不钉」会让标题滑出左缘消失，比原来更糟。
        //
        // 用户报的「日期顶栏不能随之滑动」指的是**日期格**（14/15/16 那一排），
        // 已由五组日期条修复（见 `TimetableBody` 的日期格区块），与本函数无关。
        val leftAligned = maxOf(cellLeft + insetPx, insetPx)
        // ④ 以格子右边界为锚点（保持同一间距），供右边界压过来时使用。
        val rightAnchored = cellRight - insetPx - labelWidth
        // ③ 右边界还远时用左对齐（允许溢出屏幕右侧）；④ 压过来后改用右锚点。
        val left = minOf(leftAligned, rightAnchored)
        if (!left.isFinite()) return null

        // 「完全无法看见表头时停止渲染」——只认这一个条件。
        if (left + labelWidth <= 0f) return null
        return left
    }

    /**
     * 三个槽位：更早一周 / 基准周 / 更晚一周（10 §2.5）。
     *
     * ⚠ **必须是 3 个，与原文一致**（原项目 `CourseTableScreen.kt:2092`
     * `val slots = listOf(-1, 0, 1).mapNotNull { … }`）。
     *
     * 我一度扩到 `-2..2` 五个，理由是「惯性越冲两屏时最外侧会露白」。
     * 那条理由只对**日期格**成立（它确实需要 5 组，见 `TimetableBody` 的日期条），
     * 对**周次标题**不成立：标题由 `anchorLeft` 钉在左缘，
     * 邻周从右侧平移进来替换，任何位移下屏上都有内容，不需要 ±2。
     * 多画的两组会在边缘叠出重复的「第 N 周」。
     *
     * 周号超出 `1..totalWeeks` 的**不生成**（10 §2.5 第 1 条）。
     * 文字完全移出左缘的也不返回（同 §2.5 第 3 条末句）。
     *
     * @param baseWeek 同步基准周（必须是 `syncBaseWeek`，11 §6.1 / §10.6）
     * @param translationPx 已补偿的横向位移（px）。本工程 `translationPx` 本身就是
     *   补偿后的量（每次重锚都把整周部分从位移减掉、同帧记到周号上），
     *   **不得**再传别的量。
     * @param weekPx 一周宽 = 七列区宽（px）
     * @param labelWidths 各 `delta` 对应的实测文字宽（px）；首帧还没量出来时缺省按 0 处理，
     *   此时退回「周左缘 + inset」的近似位置（第二帧就位）。
     * @param insetPx 间距 = `headerLabelInset`（12dp）
     * @param totalWeeks 学期总周数
     */
    fun slots(
        baseWeek: Int,
        translationPx: Float,
        weekPx: Float,
        labelWidths: Map<Int, Float>,
        insetPx: Float,
        totalWeeks: Int,
    ): List<Slot> {
        if (!translationPx.isFinite() || !weekPx.isFinite() || weekPx <= 0f) return emptyList()
        val maxWeek = totalWeeks.coerceAtLeast(1)
        val out = ArrayList<Slot>(3)
        for (delta in -1..1) {
            val weekNo = baseWeek + delta
            if (weekNo < 1 || weekNo > maxWeek) continue
            val w = labelWidths[delta] ?: 0f
            val x = if (w > 0f && w.isFinite()) {
                anchorLeft(
                    cellIndex = delta.toFloat(),
                    cellWidth = weekPx,
                    scrollX = -translationPx,
                    labelWidth = w,
                    insetPx = insetPx,
                )
            } else {
                // 首帧宽度未测出：退回「周左缘 + inset」，并做左侧钉紧。
                // 这一帧看不出来（文字本来就还没测量），第二帧即被实测值取代。
                maxOf(delta * weekPx + translationPx + insetPx, insetPx)
            } ?: continue
            out += Slot(weekNo = weekNo, leftPx = x)
        }
        return out
    }

    /**
     * 某周槽位的左缘（px，**视口坐标**，含节次轴宽）。
     *
     * 这是 D43 的几何判据基础：`CourseTableScreen.kt:2218-2223` 的同一式子。
     *
     * @param targetWeek 要算的那一周（判据里传 `systemWeek`）
     * @param baseWeek 同步基准周
     * @param weekPx 一周宽（px）
     * @param translationPx 已补偿位移（px）
     * @param axisPx 节次轴宽（px）
     * @return 左缘 px；参数不可信时返回 `Float.NaN`
     */
    fun weekSlotLeftPx(
        targetWeek: Int,
        baseWeek: Int,
        weekPx: Float,
        translationPx: Float,
        axisPx: Float,
    ): Float {
        if (!weekPx.isFinite() || !translationPx.isFinite() || !axisPx.isFinite()) return Float.NaN
        val steps = (targetWeek - baseWeek).toFloat()
        if (!steps.isFinite()) return Float.NaN
        return steps * weekPx + translationPx + axisPx
    }

    /**
     * 「回到本周」圆的显示判据：**系统本周占视口的比例 < 50%** 时显示。
     *
     * ## 2026-12-18 改为 50% 判据（用户明确要求）
     *
     * 用户原话：
     * > 「假设说本周是 15 周，那么在显示 14 周半格的时候，就要出现回到本周按钮，
     * > 在开始显示 16 周半格的时候就要出现回到本周按钮，也就是在 15 周占比
     * > 小于 50% 的时候，就要出现回到本周按钮。」
     *
     * ### 旧判据为什么错
     *
     * 旧实现（原项目 `CourseTableScreen.kt:2224-2227` 逐字复刻）是：
     * ```
     * systemWeekVisible = left.isFinite() && left < viewportPx && left + viewportPx > 0
     * ```
     * 也就是「本周那一屏与视口有**任何**交集（哪怕 1px）就算可见」，
     * 而可见时按钮 alpha 为 0（完全隐藏）。
     *
     * 后果正是用户报的「我看到你的 14 周和 15 周两周都没显示回到本周」：
     * 拖到「14 周半格」时，第 15 周仍占着约半屏 —— 判定为「可见」→ 按钮消失。
     * 但用户的直觉是「我现在主要在看 14 周，应该给我回本周的入口」。
     *
     * ### 新判据
     *
     * 算本周那一屏与视口的**重叠宽度**，占视口宽的比例 < 0.5 就显示。
     * 等价于用户说的「15 周占比小于 50%」。
     *
     * 为什么是 50% 而不是别的：它正好是「更该看哪一周」的直觉分界 ——
     * 本周占一半以上时你在看本周，占一半以下时你在看邻周。
     * 而且它与 `roundHalfTowardZero`（半屏归当前周、不翻周）用的是同一条分界线，
     * 于是「视觉周号切换」和「按钮出现」发生在**同一刻**，不会出现
     * 「标题已经写 14 周、按钮却还没出来」这种自相矛盾的中间态。
     *
     * @param systemWeek 系统本周
     * @param baseWeek 同步基准周
     * @param weekPx 一周宽 = 七列区宽（px）
     * @param translationPx 已补偿位移（px）
     * @param axisPx 节次轴宽（px）
     */
    fun systemWeekCoverage(
        systemWeek: Int,
        baseWeek: Int,
        weekPx: Float,
        translationPx: Float,
        axisPx: Float,
    ): Float {
        val left = weekSlotLeftPx(systemWeek, baseWeek, weekPx, translationPx, axisPx)
        if (!left.isFinite() || !weekPx.isFinite() || weekPx <= 0f) return 0f
        val axis = if (axisPx.isFinite()) axisPx else 0f
        // 视口 = [axis, axis + weekPx]；本周 = [left, left + weekPx]
        val viewportLeft = axis
        val viewportRight = axis + weekPx
        val overlapLeft = maxOf(left, viewportLeft)
        val overlapRight = minOf(left + weekPx, viewportRight)
        val overlap = (overlapRight - overlapLeft).coerceAtLeast(0f)
        return (overlap / weekPx).coerceIn(0f, 1f)
    }

    /**
     * 系统本周是否「占视口一半以上」（供旧调用点/测试沿用）。
     *
     * 保留这个布尔版是为了让 `systemWeekVisible` 的语义不被悄悄改掉：
     * 它仍然表示「本周与视口有交集」，但**不再**用于按钮显隐 ——
     * 按钮现在用 [systemWeekCoverage] 的 50% 判据（见 [backButtonTargetAlpha]）。
     */
    fun systemWeekVisible(
        systemWeek: Int,
        baseWeek: Int,
        weekPx: Float,
        translationPx: Float,
        axisPx: Float,
    ): Boolean = systemWeekCoverage(systemWeek, baseWeek, weekPx, translationPx, axisPx) > 0f

    /**
     * 「回到本周」圆**是否可见**（二值，无中间态）。
     *
     * ## 2026-12-18：从「alpha 渐变」改为「布尔可见」
     *
     * 用户原话：
     * > 「假设说本周是 15 周，那么在显示 14 周半格的时候，就要出现回到本周按钮，
     * >   在开始显示 16 周半格的时候就要出现回到本周按钮，也就是在 15 周占比
     * >   小于 50% 的时候，就要出现回到本周按钮。」
     * > 「回到本周的消失不是减淡，我需要的是直接消失。」
     *
     * 上一轮用 `backButtonTargetAlpha` 返回 1.0 / 0.45 并配 160ms 渐变。
     * 那是**深浅**语义，不是用户要的**在/不在**：0.45 的蓝盘仍是可见的，
     * 被「第 14 周」的字压着，观感既不是「有按钮」也不是「没按钮」。
     *
     * 现在只有两个状态：
     * - 本周占比 `< 50%` → `true`（画实心圆）
     * - 本周占比 `>= 50%` → `false`（完全不画）
     *
     * 硬切。跨过 50% 那一刻瞬时变化，没有半透明过渡。
     *
     * ## 「消失后正方形仍在层级之上」
     *
     * 那是**层级**问题，不在这里处理：调用点的外层 Box 恒定占
     * `axisWidth × axisWidth` 且 `zIndex = 1f`（标题层 0），
     * 所以圆不画时，邻周标题也画不进那个方形区域。
     *
     * @param systemWeekCoverage 本周那一屏占视口的比例（0..1），见 [systemWeekCoverage]
     */
    fun backButtonVisibleOnCoverage(systemWeekCoverage: Float): Boolean =
        systemWeekCoverage < BACK_BUTTON_HIDE_COVERAGE

    /**
     * 「回到本周」圆的不透明度（**保留给兼容/测试，渲染层已改用布尔可见**）。
     *
     * 渲染层现在读 [backButtonVisibleOnCoverage]，不再读这个函数 ——
     * 因为用户明确要求「直接消失，不要减淡」。
     *
     * 留着它是因为它记录了「如果将来又要渐变，深浅怎么分」这个决策：
     * 占比 ≥ 50% 时 0.45（弱化但不是 0，避免看起来像禁用态）。
     *
     * @param systemWeekCoverage 本周那一屏占视口的比例（0..1）
     */
    fun backButtonTargetAlpha(systemWeekCoverage: Float): Float =
        if (systemWeekCoverage >= BACK_BUTTON_HIDE_COVERAGE) {
            BACK_ALPHA_WHILE_SYSTEM_WEEK_DOMINANT
        } else {
            1f
        }

    /** 本周占视口达到这个比例时按钮消失（用户原话「占比小于 50% 就出现」）。 */
    const val BACK_BUTTON_HIDE_COVERAGE: Float = 0.5f

    /** 本周占多数时圆的 alpha（仅 [backButtonTargetAlpha] 使用；渲染层已改用布尔）。 */
    const val BACK_ALPHA_WHILE_SYSTEM_WEEK_DOMINANT: Float = 0.45f
}
