package com.workspace.timetable.ui.screens.timetable.logic

import kotlin.math.roundToInt

/**
 * 周次条「长按滑条」的位置换算（原项目 `domain/course/WeekScrub.kt` 55 行，照搬语义）。
 *
 * ## 为什么抽成纯函数
 *
 * 这是**连续手势里的一段数学**：手指 x 位置 → 目标周号。
 * 连续手势在模拟器上无法可靠注入（`adb shell input` 的多条事件会被批到同一毫秒），
 * 所以凡是手势里的判断一律抽成纯函数、用 JVM 单测穷举边界
 * （本工程 `WeekPagerMath`、原项目 `WeekPager` / `DragReschedule` 都是这么做的）。
 *
 * ## 语义
 *
 * 轨道 = 滑条那一条的宽度，**左端 = 第 1 周，右端 = 最后一周**（两端都取得到）。
 *
 * 用「两端对齐」而不是「格子中心对齐」：滑条的视觉表达是**进度条**——
 * 从 0% 到 100%，两端是端点而不是第一格 / 最后一格的中心。
 * 若按格子中心算，第 1 周要拖到「半格」才选中，右端永远选不到最后一周。
 */
object WeekScrub {

    /**
     * 手指 x 位置 → 目标周号。
     *
     * @param x 手指在**滑条轨道**内的 x（px，已减掉节次轴宽）
     * @param trackWidth 轨道宽（px）
     * @param maxWeek 学期总周数（≥ 1）
     * @return `1..maxWeek`，越界位置会被夹到两端
     */
    fun weekAtX(x: Float, trackWidth: Float, maxWeek: Int): Int {
        val mx = maxWeek.coerceAtLeast(1)
        if (mx == 1) return 1
        // 宽度不可信（未测量 / 被测成 0 / NaN）→ 退回第 1 周，
        // 不要抛出或返回 0（调用方会拿它去切周）。
        if (!trackWidth.isFinite() || trackWidth <= 0f || !x.isFinite()) return 1
        val ratio = (x / trackWidth).coerceIn(0f, 1f)
        // 「两端对齐」：ratio 0 → 第 1 周，ratio 1 → 第 mx 周。
        return (ratio * (mx - 1)).roundToInt() + 1
    }

    /**
     * 某周在轨道上的进度（0f..1f），用于画已填充轨与滑块点。
     *
     * @param week 周号（会被夹进 `1..maxWeek`）
     */
    fun progressOf(week: Int, maxWeek: Int): Float {
        val mx = maxWeek.coerceAtLeast(1)
        if (mx == 1) return 0f
        val w = week.coerceIn(1, mx)
        return ((w - 1).toFloat() / (mx - 1)).coerceIn(0f, 1f)
    }

    /**
     * 滑条进度该显示哪一周：拖动中有 `scrubWeek`，否则显示当前同步基准周。
     *
     * 单独提出来是为了让「-1 = 未开始」这个哨兵值只在一处解释，
     * 免得渲染层各写一遍 `if (x > 0)`。
     *
     * @param scrubWeek 拖动中手指指到的周号；`<= 0` 表示未开始
     * @param syncBaseWeek 当前同步基准周（**不得**传异步回传的 `currentWeek`，11 §10.6）
     */
    fun shownWeek(scrubWeek: Int, syncBaseWeek: Int): Int =
        if (scrubWeek > 0) scrubWeek else syncBaseWeek
}
