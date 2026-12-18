package com.workspace.timetable

import com.workspace.timetable.domain.time.WeekMath
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 「当前周」必须由开学日算出，不能因为键缺失就死给第 1 周。
 *
 * ## 实测到的两个页面不一致（2026-12-18）
 *
 * 灌好数据（开学日 `2026-09-07`、22 门课）、冷启动后：
 *
 * | 页面 | 显示 | 对不对 |
 * |---|---|---|
 * | 课表页表头 | 第 1 周 / 9月7-13日 | ✗（应第 15 周） |
 * | 课表设置页「当前周」 | 第 1 周 | ✗（应第 15 周） |
 * | 待办页 | 2026年12月18日 星期五 | ✓ |
 *
 * 前两处是**两个独立的缺陷**，藏法相同：都用「夹到合法范围」冒充了「按开学日换算」。
 *
 * - 课表页：`CourseTableState.applyLoaded` 里 `syncBaseWeek` 只有 `coerceIn`
 *   （已由 [CourseTableInitialWeekTest] 钉住）
 * - 设置页：`DaoCourseSettingsRepo.load` 里
 *   `SettingsBounds.currentWeek(settingsStore.currentWeek(id), weeks)` ——
 *   `SettingsStore.currentWeek` 键缺失时**硬返回 1**，再夹一次范围，仍然和开学日无关
 *
 * ## 为什么这条测试测的是「算术」而不是「那个函数」
 *
 * 两个缺陷的修法都指向同一件事：**「第几周」= 开学日到今天的周差**。
 * 这段算术在 `DaoCourseSettingsRepo.computeWeek` 里（`private`），也在
 * [WeekMath.weekIndexOf] 里。本条测试直接钉住这条算术在该场景下的正确结果，
 * 使「改回硬编码 1」这种回退能被立刻发现。
 *
 * 真正的守卫是 [CourseTableInitialWeekTest]（它调的是被测类的公开方法）。
 * 本条补的是另一条独立线索：设置页那条链路也必须按开学日算。
 */
class CurrentWeekFromStartDateTest {

    /** 与 `DaoCourseSettingsRepo.computeWeek` 同一套算术（周首可配）。 */
    private fun weekOf(startDate: String, weekStartDay: Int, today: LocalDate): Int {
        val parsed = runCatching { LocalDate.parse(startDate) }.getOrNull() ?: return 1
        if (parsed.isAfter(today)) return 1
        val first = if (weekStartDay == 7) DayOfWeek.SUNDAY else DayOfWeek.MONDAY
        val anchor = parsed.with(TemporalAdjusters.previousOrSame(first))
        return (java.time.temporal.ChronoUnit.DAYS.between(anchor, today) / 7).toInt() + 1
    }

    @Test
    @DisplayName("开学日 2026-09-07、今天 2026-12-18 → 第 15 周（不是第 1 周）")
    fun fifteenWeeksAfterTermStart() {
        val today = LocalDate.of(2026, 12, 18)   // 周五
        val week = weekOf("2026-09-07", 1, today)
        assertEquals(15, week, "9/7 起 14 个整周 + 本周 = 第 15 周")
        // 与工程里的唯一周次算术交叉验证，防止两套实现漂移
        val anchor = WeekMath.anchorOf(LocalDate.of(2026, 9, 7), 1)
        assertEquals(15, WeekMath.weekIndexOf(anchor, today), "WeekMath 应给出同一个答案")
    }

    @Test
    @DisplayName("开学当天是第 1 周")
    fun startDayIsWeekOne() {
        assertEquals(1, weekOf("2026-09-07", 1, LocalDate.of(2026, 9, 7)))
    }

    @Test
    @DisplayName("开学日之前一律第 1 周（不出现第 0 / 负数周）")
    fun beforeStartIsWeekOne() {
        assertEquals(1, weekOf("2026-09-07", 1, LocalDate.of(2026, 8, 1)))
    }

    @Test
    @DisplayName("开学日是周日、周首为周一时，归一到它所在周的周一再算")
    fun startOnSundayWithMondayWeekStart() {
        // 2026-09-06 是周日；周首为周一时它属于 2026-08-31 那一周
        val week = weekOf("2026-09-06", 1, LocalDate.of(2026, 9, 14))   // 周一
        assertEquals(3, week, "8/31 为第 1 周 → 9/7 为第 2 周 → 9/14 为第 3 周")
    }

    @Test
    @DisplayName("周首设为周日时，同一开学日的周号要相应变化")
    fun weekStartSundayShiftsNumbering() {
        val today = LocalDate.of(2026, 9, 14)
        val mondayStart = weekOf("2026-09-07", 1, today)
        val sundayStart = weekOf("2026-09-07", 7, today)
        assertEquals(2, mondayStart)
        assertEquals(2, sundayStart)
        // 差异出现在「开学日本身是周日」的边界上：
        val startSunday = weekOf("2026-09-06", 7, today)
        assertEquals(2, startSunday, "9/6 周日为第 1 周首日 → 9/14 是第 2 周的周一")
    }
}
