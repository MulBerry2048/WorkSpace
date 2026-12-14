package com.workspace.timetable.ui.screens.todo.logic

/**
 * 时间轴缩放与双击落点。依据 30_待办页.md §5.2、§5.3、§6.5 与第 9 节第 6、7、12、13、35、36 条。
 *
 * 关键约束：
 * - 跨度夹在 1~24 小时/屏
 * - 缩放写入必须丢弃非有限值（非有限值一旦进滚动位置，刻度与事件块整片消失）
 * - 双击落点的「是否今天」只允许在调用点判定一次并以参数传入，
 *   不得在本对象内再用「视图日期相对原点的天数偏移」自行判一次（两处不同源会让落点从当前时刻变成 00:00）
 */
object TimelineZoom {

    const val MIN_SPAN_HOURS: Double = 1.0
    const val MAX_SPAN_HOURS: Double = 24.0

    /** 一天的小时数。 */
    const val HOURS_PER_DAY: Double = 24.0

    /** 缩放写入前夹取；非有限值一律回落到 24 小时/屏。 */
    fun clampSpan(rawSpanHours: Double): Double {
        if (rawSpanHours.isNaN() || rawSpanHours.isInfinite()) return MAX_SPAN_HOURS
        return rawSpanHours.coerceIn(MIN_SPAN_HOURS, MAX_SPAN_HOURS)
    }

    /** 每小时像素 = 视口宽 ÷ 一屏小时数；≤0 时按「无位移」处理（返回 0）。 */
    fun pxPerHour(viewportWidth: Double, spanHours: Double): Double {
        if (viewportWidth <= 0.0 || viewportWidth.isNaN() || viewportWidth.isInfinite()) return 0.0
        val span = clampSpan(spanHours)
        return viewportWidth / span
    }

    /** 一天（24 小时）的像素宽。 */
    fun dayWidthPx(viewportWidth: Double, spanHours: Double): Double =
        pxPerHour(viewportWidth, spanHours) * HOURS_PER_DAY

    /**
     * §5.3 双击复位落点的横向滚动位置：
     * 「目标相对原点的小时数 × 每小时像素 − 屏宽 ÷ 2」。
     *
     * @param dayOffsetFromOrigin 目标日相对画布原点的天数（由调用点连同「是否今天」一起算好传入）
     * @param minuteOfDay 目标日内的分钟数（今天传当前时刻，非今天传 0）
     */
    fun doubleTapScroll(
        viewportWidth: Double,
        spanHours: Double,
        dayOffsetFromOrigin: Double,
        minuteOfDay: Double,
    ): Double {
        val perHour = pxPerHour(viewportWidth, spanHours)
        if (perHour <= 0.0) return 0.0
        val hours = dayOffsetFromOrigin * HOURS_PER_DAY + minuteOfDay / 60.0
        return hours * perHour - viewportWidth / 2.0
    }

    /**
     * 点日期标签：跨度切到 24 小时/屏，并把该天的 12:00 摆到视口正中。
     */
    fun dateLabelScroll(viewportWidth: Double, dayOffsetFromOrigin: Double): Double =
        doubleTapScroll(
            viewportWidth = viewportWidth,
            spanHours = MAX_SPAN_HOURS,
            dayOffsetFromOrigin = dayOffsetFromOrigin,
            minuteOfDay = 12.0 * 60.0,
        )

    /** 滚动位置 → 视口左缘相对原点的小时数。 */
    fun scrollToHours(scrollPx: Double, viewportWidth: Double, spanHours: Double): Double {
        val perHour = pxPerHour(viewportWidth, spanHours)
        if (perHour <= 0.0) return 0.0
        return scrollPx / perHour
    }

    /**
     * 锚点补偿：以双指中点为锚缩放，缩放前后锚点下面的时刻保持不动。
     * 参数一律传「含越界倍率的有效每小时像素」，两侧同一分母。
     */
    fun anchoredScroll(
        scrollPx: Double,
        anchorX: Double,
        oldPxPerHour: Double,
        newPxPerHour: Double,
    ): Double {
        if (oldPxPerHour <= 0.0 || newPxPerHour <= 0.0) return scrollPx
        if (oldPxPerHour.isNaN() || newPxPerHour.isNaN()) return scrollPx
        if (oldPxPerHour.isInfinite() || newPxPerHour.isInfinite()) return scrollPx
        val anchorHours = (scrollPx + anchorX) / oldPxPerHour
        return anchorHours * newPxPerHour - anchorX
    }
}
