package com.workspace.timetable.ui.screens.timetable.geometry

/**
 * 课表网格几何：列序、列宽、行高、块定位。
 *
 * 依据 `10_课表页-布局与渲染.md`：
 * - §2.3 列数与列序（三处设置共同决定，五处消费必须共用同一份列序）
 * - §2.4 列宽 / 行高 / 块定位算式
 * - §9 第 5、7、8 条（不得硬编码 7、极窄屏退化、行高严格相等）
 *
 * 本文件是**纯函数**：不引用 Compose、不引用令牌、不做单位换算以外的副作用。
 * 令牌只提供基准值（节次轴三档、行高基准、块缝），由调用方以 dp 传入。
 */
object GridGeometry {

    /** 节次轴宽的三个断点取值（10 §2.4）。 */
    const val AXIS_NARROW: Float = 32f
    const val AXIS_NORMAL: Float = 40f
    const val AXIS_WIDE: Float = 48f

    /** 极窄屏断点（10 §2.4：W ≤ 320 → 32dp）。 */
    const val BREAKPOINT_NARROW: Float = 320f

    /** 宽屏断点（10 §2.4：W ≥ 600 → 48dp）。 */
    const val BREAKPOINT_WIDE: Float = 600f

    /** 课程块与格边缝（上下左右各 1dp，10 §2.4）。 */
    const val BLOCK_GAP: Float = 1f

    /** 课程块宽的下限（10 §7：最低保障列宽 ≥ 8dp 是绘制下限）。 */
    const val MIN_BLOCK_WIDTH: Float = 8f

    /** 行高倍率的捏合区间（10 §2.4：0.4 ~ 1.6）。 */
    const val ROW_SCALE_MIN: Float = 0.4f
    const val ROW_SCALE_MAX: Float = 1.6f

    /** 越界视觉倍率区间（10 §2.4：0.94 ~ 1.06，只在手指在屏上时偏离 1）。 */
    const val OVERSCROLL_SCALE_MIN: Float = 0.94f
    const val OVERSCROLL_SCALE_MAX: Float = 1.06f

    /** 节次数的夹取区间（10 §2.4：读取后夹在 1~30）。 */
    const val MIN_PERIOD_COUNT: Int = 1
    const val MAX_PERIOD_COUNT: Int = 30

    /**
     * 节次轴宽 A：W ≥ 600 → 48；W ≤ 320 → 32；其余 → 40。
     *
     * 注意断点按「≤ / ≥」闭区间判定，与 10 §2.4 表格逐字一致。
     */
    fun axisWidthDp(screenWidthDp: Float): Float = when {
        screenWidthDp >= BREAKPOINT_WIDE -> AXIS_WIDE
        screenWidthDp <= BREAKPOINT_NARROW -> AXIS_NARROW
        else -> AXIS_NORMAL
    }

    /**
     * 可见列序（10 §2.3）。
     *
     * | 设置 | 列序 |
     * |---|---|
     * | 星期一起（默认） | [1,2,3,4,5,6,7] |
     * | 星期日起 | [7,1,2,3,4,5,6] |
     * | 关周六 | 去掉 6 |
     * | 关周日 | 去掉 7 |
     *
     * 结果长度即列数 C，**不得硬编码为 7**（10 §9 第 5 条）。
     */
    fun visibleColumns(
        weekStartDay: Int,
        showSaturday: Boolean,
        showSunday: Boolean,
    ): List<Int> {
        val start = if (weekStartDay == 7) 7 else 1
        val order = if (start == 7) listOf(7, 1, 2, 3, 4, 5, 6) else listOf(1, 2, 3, 4, 5, 6, 7)
        return order.filter { day ->
            when (day) {
                6 -> showSaturday
                7 -> showSunday
                else -> true
            }
        }
    }

    /**
     * 列宽 = (W − A) ÷ C（10 §2.4）。
     *
     * @param visibleCount 可见列数，必须 > 0；≤ 0 时返回 0，调用方据此整块不渲染。
     */
    fun columnWidthDp(screenWidthDp: Float, visibleCount: Int): Float {
        if (visibleCount <= 0) return 0f
        val usable = screenWidthDp - axisWidthDp(screenWidthDp)
        return if (usable <= 0f) 0f else usable / visibleCount
    }

    /**
     * 七列区宽 = W − A（10 §2.4）。它同时是整块内容横向平移的**步距**（10 §9 第 4 条：
     * 步距是一屏的「七列区宽」，不是整屏宽）。
     */
    fun pagerWidthDp(screenWidthDp: Float): Float =
        (screenWidthDp - axisWidthDp(screenWidthDp)).coerceAtLeast(0f)

    /**
     * 课程块宽 = 列宽 − 2 × 1dp，且不小于 8dp（10 §2.4）。
     */
    fun courseBlockWidthDp(columnWidthDp: Float): Float =
        (columnWidthDp - 2f * BLOCK_GAP).coerceAtLeast(MIN_BLOCK_WIDTH)

    /**
     * 实际行高 R = 基准行高 × 行高倍率 × 越界视觉倍率（10 §2.4）。
     *
     * 两个倍率只影响本次会话，不写库。捏合倍率夹在 0.4~1.6，越界倍率夹在 0.94~1.06。
     */
    fun rowHeightDp(
        baseRowHeightDp: Float,
        pinchedScale: Float,
        overscrollScale: Float = 1f,
    ): Float {
        val pinch = pinchedScale.coerceIn(ROW_SCALE_MIN, ROW_SCALE_MAX)
        val over = overscrollScale.coerceIn(OVERSCROLL_SCALE_MIN, OVERSCROLL_SCALE_MAX)
        return (baseRowHeightDp * pinch * over).coerceAtLeast(0f)
    }

    /**
     * 跨节数 = 结束节 − 起始节 + 1，最小 1（10 §2.4）。
     */
    fun spanPeriods(startPeriod: Int, endPeriod: Int): Int =
        (endPeriod - startPeriod + 1).coerceAtLeast(1)

    /**
     * 课程块高 = R × 跨节数 − 2dp（10 §2.4、§9 第 17 条：必须含捏合倍率）。
     */
    fun courseBlockHeightDp(actualRowHeightDp: Float, spanPeriods: Int): Float =
        (actualRowHeightDp * spanPeriods - 2f * BLOCK_GAP).coerceAtLeast(0f)

    /**
     * 课程块纵向位置 = R × (起始节 − 1)，相对网格顶（10 §2.4）。
     */
    fun courseBlockTopDp(actualRowHeightDp: Float, startPeriod: Int): Float =
        actualRowHeightDp * (startPeriod - 1).coerceAtLeast(0)

    /**
     * 课程块横向位置 = A + 列宽 × 列号 + 1dp + 横向位移（10 §2.4）。
     *
     * 列号由「星期几 → 可见列序」查得；查不到（该天被隐藏）时返回 null，整块不渲染。
     */
    fun courseBlockLeftDp(
        screenWidthDp: Float,
        visibleColumns: List<Int>,
        dayOfWeek: Int,
        translationXDp: Float,
    ): Float? {
        val index = visibleColumns.indexOf(dayOfWeek)
        if (index < 0) return null
        val colW = columnWidthDp(screenWidthDp, visibleColumns.size)
        return axisWidthDp(screenWidthDp) + colW * index + BLOCK_GAP + translationXDp
    }

    /**
     * 今日列号（10 §2.8 第 4 层）：必须由「今天星期几 → 可见列序」查得，
     * 关掉周末或改成星期日起时列号 ≠ 星期几 − 1。查不到（今天被隐藏）返回 null。
     */
    fun columnIndexOfDay(visibleColumns: List<Int>, dayOfWeek: Int): Int? =
        visibleColumns.indexOf(dayOfWeek).takeIf { it >= 0 }

    /**
     * 该给这一周画「今日竖条」吗（2026-12-19 修 bug 后抽出来，供单测钉住）。
     *
     * ## 为什么必须带周次条件
     *
     * 真机复现：今天是第 16 周周六，滑到第 17 周（12/29–1/4）后，
     * **周六那列仍被涂成整条淡蓝**——而那周的周六是 1/2，不是今天。
     * 同一帧里日期格「六 2」**没有高亮**，竖条却亮着，
     * 这就是「两处用了不同的周次条件」的典型症状。
     *
     * 竖条的含义是「**哪一列是今天**」，只有看本周时才成立。
     * 在别的周画它，等于宣称「这周的周六就是今天」，是事实错误。
     *
     * ## 与红线（`colorNow`）的区别，别混用
     *
     * | 装饰 | 含义 | 周次条件 |
     * |---|---|---|
     * | 今日竖条 | 哪一列是今天 | **仅本周** |
     * | 当前时间红线 | 现在几点、落在第几节 | **所有周**（用户第 6 轮明确要求） |
     *
     * @param visibleColumns 可见列（1..7 的子集，受「关掉周末」影响）
     * @param dayOfWeek 今天是星期几（1=周一…7=周日）
     * @param stripWeek 这一层内容表示第几周
     * @param systemWeek 今天属于第几周
     * @return 要画的列号；不该画时返回 null
     */
    fun todayStripColumn(
        visibleColumns: List<Int>,
        dayOfWeek: Int,
        stripWeek: Int,
        systemWeek: Int,
    ): Int? {
        // 非本周一律不画。放最前面：这是主判据，其余都是次要条件。
        if (stripWeek != systemWeek) return null
        return columnIndexOfDay(visibleColumns, dayOfWeek)
    }

    /**
     * 网格内容高 = R × P；拖拽进行中再 + 120dp 底垫（10 §2.4、§9 第 20 条：底垫不得常开）。
     */
    fun gridContentHeightDp(
        actualRowHeightDp: Float,
        periodCount: Int,
        bottomSpacerDp: Float = 0f,
    ): Float = actualRowHeightDp * clampPeriodCount(periodCount) + bottomSpacerDp

    /** 节数读取后夹在 1~30（10 §2.4）。 */
    fun clampPeriodCount(periodCount: Int): Int =
        periodCount.coerceIn(MIN_PERIOD_COUNT, MAX_PERIOD_COUNT)
}
