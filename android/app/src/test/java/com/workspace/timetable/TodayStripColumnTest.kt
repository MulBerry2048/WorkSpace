package com.workspace.timetable

import com.workspace.timetable.ui.screens.timetable.geometry.GridGeometry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 今日竖条该不该画（2026-12-19 真机 bug 回归）。
 *
 * ## 用户怎么发现的
 *
 * 这轮「全功能真机测试」滑到第 17 周时发现：**周六那一整列被涂成淡蓝**，
 * 而那周的周六是 1 月 2 日，不是今天（12/19）。
 *
 * 同一帧里日期格「六 2」**没有**高亮，竖条却亮着 —— 两处用了不同的周次条件。
 *
 * ## 为什么这个 bug 之前 340 条单测全绿却没抓到
 *
 * 判据原来直接写在 `TimetableBody` 的 Compose 代码里：
 * ```
 * val todayColumn = GridGeometry.columnIndexOfDay(columns, state.systemWeekday)
 * if (todayColumn != null) { TodayColumnStrip(...) }
 * ```
 * 只查「今天星期几在可见列的位置」，**完全没判断这一周是不是本周**。
 * Compose 函数无法单测，所以只能靠肉眼看。
 *
 * 现在判据抽成 `GridGeometry.todayStripColumn`，这个类就是它的护栏。
 *
 * ## 与红线的关系（容易搞混，别混用）
 *
 * | 装饰 | 含义 | 周次条件 |
 * |---|---|---|
 * | 今日竖条 | 哪一列是今天 | **仅本周** |
 * | 当前时间红线 | 现在几点、在第几节 | **所有周**（用户第 6 轮明确要求过） |
 *
 * 所以「红线所有周可见」这个正确结论**不能**推及竖条。
 */
class TodayStripColumnTest {

    /** 标准七列（周一..周日）。 */
    private val week = listOf(1, 2, 3, 4, 5, 6, 7)

    // ── 核心：非本周不画 ────────────────────────────────────────────

    @Test
    @DisplayName("真机 bug 回归：第 17 周 + 今天是第 16 周 → 不画竖条")
    fun noStripOnOtherWeek() {
        // 今天是第 16 周周六（6）；滑动到第 17 周，内容层表示第 17 周
        val col = GridGeometry.todayStripColumn(
            visibleColumns = week,
            dayOfWeek = 6,
            stripWeek = 17,
            systemWeek = 16,
        )
        assertNull(
            col,
            "第 17 周的周六是 1/2，不是今天。画竖条等于告诉用户「今天在这一列」，是事实错误",
        )
    }

    @Test
    @DisplayName("往前滑到第 15 周（过去）也不画")
    fun noStripOnPastWeek() {
        assertNull(
            GridGeometry.todayStripColumn(
                visibleColumns = week,
                dayOfWeek = 6,
                stripWeek = 15,
                systemWeek = 16,
            ),
        )
    }

    @Test
    @DisplayName("任意非本周周次都不画（覆盖学期首尾与中间）")
    fun noStripOnAnyNonCurrentWeek() {
        (1..19).filter { it != 16 }.forEach { w ->
            assertNull(
                GridGeometry.todayStripColumn(week, dayOfWeek = 6, stripWeek = w, systemWeek = 16),
                "第 $w 周不是本周，不该画今日竖条",
            )
        }
    }

    // ── 本周要画，且列号正确 ────────────────────────────────────────

    @Test
    @DisplayName("本周周六 → 画在第 6 列（index 5）")
    fun stripOnCurrentWeekSaturday() {
        assertEquals(
            5,
            GridGeometry.todayStripColumn(
                visibleColumns = week,
                dayOfWeek = 6,
                stripWeek = 16,
                systemWeek = 16,
            ),
        )
    }

    @Test
    @DisplayName("本周每一天的列号都等于 dayOfWeek − 1（七列全开时）")
    fun stripColumnMatchesWeekday() {
        (1..7).forEach { day ->
            assertEquals(
                day - 1,
                GridGeometry.todayStripColumn(week, day, stripWeek = 16, systemWeek = 16),
                "第 $day 天应落在 index ${day - 1}",
            )
        }
    }

    // ── 今天那列被隐藏 ──────────────────────────────────────────────

    @Test
    @DisplayName("关掉周末后今天在周六 → 不画（该列不存在）")
    fun noStripWhenTodayColumnHidden() {
        // 只显示周一到周五
        val weekdays = listOf(1, 2, 3, 4, 5)
        assertNull(
            GridGeometry.todayStripColumn(weekdays, dayOfWeek = 6, stripWeek = 16, systemWeek = 16),
            "周六列被隐藏，竖条无处可画",
        )
    }

    @Test
    @DisplayName("关掉周末后今天在周三 → 落在 index 2")
    fun stripWithHiddenWeekendStillCorrect() {
        assertEquals(
            2,
            GridGeometry.todayStripColumn(
                visibleColumns = listOf(1, 2, 3, 4, 5),
                dayOfWeek = 3,
                stripWeek = 16,
                systemWeek = 16,
            ),
        )
    }

    @Test
    @DisplayName("周一作为每周起始：今天周一 → index 0（不是 dayOfWeek=1 也减 1 之外的偏移）")
    fun stripOnMondayStart() {
        assertEquals(
            0,
            GridGeometry.todayStripColumn(week, dayOfWeek = 1, stripWeek = 16, systemWeek = 16),
        )
    }

    // ── 学期边界 ────────────────────────────────────────────────────

    @Test
    @DisplayName("本周是第 1 周：第 1 周画，第 2 周不画")
    fun firstWeekBoundary() {
        assertEquals(
            5,
            GridGeometry.todayStripColumn(week, 6, stripWeek = 1, systemWeek = 1),
        )
        assertNull(GridGeometry.todayStripColumn(week, 6, stripWeek = 2, systemWeek = 1))
    }

    @Test
    @DisplayName("本周是最后一周（19）：第 19 周画，第 18 周不画")
    fun lastWeekBoundary() {
        assertEquals(
            5,
            GridGeometry.todayStripColumn(week, 6, stripWeek = 19, systemWeek = 19),
        )
        assertNull(GridGeometry.todayStripColumn(week, 6, stripWeek = 18, systemWeek = 19))
    }

    // ── 空列 / 非法输入 ─────────────────────────────────────────────

    @Test
    @DisplayName("可见列为空 → null（不崩）")
    fun emptyColumnsYieldNull() {
        assertNull(
            GridGeometry.todayStripColumn(emptyList(), 6, stripWeek = 16, systemWeek = 16),
        )
    }

    @Test
    @DisplayName("dayOfWeek 不在可见列里 → null（不崩）")
    fun unknownDayYieldsNull() {
        assertNull(
            GridGeometry.todayStripColumn(week, dayOfWeek = 9, stripWeek = 16, systemWeek = 16),
        )
    }
}
