package com.workspace.timetable

import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.SettingsBounds
import com.workspace.timetable.ui.screens.timetable.state.TimetableAppearance
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 课表页三项外观设置「读回来 → 渲染值」的换算口径（D25 的回归闸门）。
 *
 * ## 这个测试守的是什么
 *
 * D25 的实际行为是：设置页滑块能拖、库里的值真的变了、重进设置页仍显示新值，
 * **但课表页一个像素都不变**——渲染层永远用硬编码默认值（圆角 4dp / 字号 12sp / 不透明度 0.92）。
 *
 * 这类缺陷有个共同点：**编译通过、写库成功、页面不崩、既有测试全绿**。
 * 唯一能在 CI 里拦住它的形状，就是把「库里的 int → 渲染层的 Float」这条换算写成断言。
 *
 * ## 为什么必须三段都断言同源
 *
 * 本工程已经因为「同一个数字有两处来源」吃过亏：D24 就是
 * `blockOpacity` 默认值 0.6 / 令牌 `Course.OPACITY_DEFAULT` 0.92 /
 * 设置默认值 `GRID_OPACITY_DEFAULT` 92 三处不一致，导致课程块偏淡 54~58 级。
 *
 * 所以这里同时钉：
 * 1. `TimetableAppearance` 的**默认值** = `CourseSecDefaults` 的默认值（改一边测试就红）；
 * 2. 越界输入**夹取**到 `SettingsBounds` 同一区间（历史库 / 手工改库塞进越界值不得画到屏外）；
 * 3. 百分比 → 0~1 的换算**精确**（40% 必须正好 0.40f，92% 必须正好 0.92f）。
 *
 * 第 3 条是 D24 的教训：若在这里误用 `SettingsBounds.opacity()`（它按 5 取整），
 * `opacity(92)` 会变成 90 → 渲染 0.90，把 D24 刚做成的像素对齐整片推翻。
 * 本测试就是那个「谁再照搬取整函数，测试立刻红」的闸门。
 *
 * ### 方法名一律 ASCII
 *
 * Windows + GBK 下中文反引号方法名会让 JUnit5 装载失败，详见 `AppInfoVersionTest` 类注释。
 */
class TimetableAppearanceTest {

    @Test
    @DisplayName("默认值三源同源：TimetableAppearance 必须与 CourseSecDefaults 逐项相等")
    fun defaults_matchCourseSecDefaults() {
        val a = TimetableAppearance()
        assertEquals(
            CourseSecDefaults.GRID_RADIUS_DEFAULT,
            a.gridRadiusDp,
            "圆角默认值必须与设置页同源（10 §3.1「默认 4dp」）",
        )
        assertEquals(
            CourseSecDefaults.GRID_TEXT_SIZE_DEFAULT,
            a.blockTitleFontSizeSp,
            "字号默认值必须与设置页同源（10 §3.1「默认 12sp」）",
        )
        assertEquals(
            CourseSecDefaults.GRID_OPACITY_DEFAULT,
            a.blockOpacityPercent,
            "不透明度默认值必须与设置页同源（10 §3.1「默认 92%」）",
        )
    }

    @Test
    @DisplayName("默认渲染值：圆角 4dp / 字号 12sp / 不透明度 0.92（与 D24 实测基准一致）")
    fun defaultRenderValues_are4dp12sp092() {
        val a = TimetableAppearance()
        assertEquals(4f, a.gridRadiusDpFloat, "默认圆角必须渲染成 4dp")
        assertEquals(12f, a.blockTitleFontSizeFloat, "默认字号必须渲染成 12sp")
        // 0.92 是 D24 修完与基准误差 0 的那个值，**不得**退回 0.90（按 5 取整的后果）
        assertEquals(0.92f, a.blockOpacityRatio, "默认不透明度必须精确为 0.92，不是 0.90")
    }

    @Test
    @DisplayName("不透明度换算：40/92/100 三档必须精确（92 不得被 5 取整成 90）")
    fun opacityRatio_isExactForThreeAcceptedStops() {
        assertEquals(0.40f, TimetableAppearance(blockOpacityPercent = 40).blockOpacityRatio)
        assertEquals(0.92f, TimetableAppearance(blockOpacityPercent = 92).blockOpacityRatio)
        assertEquals(1.00f, TimetableAppearance(blockOpacityPercent = 100).blockOpacityRatio)
    }

    @Test
    @DisplayName("越界输入夹取：圆角 0~16 / 字号 11~16 / 不透明度 40~100")
    fun outOfRangeValues_areClamped() {
        assertEquals(
            0f,
            TimetableAppearance(gridRadiusDp = -5).normalized().gridRadiusDpFloat,
            "圆角下界必须是 0（0 是「直角」这一合法档，不得被夹成 1）",
        )
        assertEquals(16f, TimetableAppearance(gridRadiusDp = 99).normalized().gridRadiusDpFloat)
        assertEquals(11f, TimetableAppearance(blockTitleFontSizeSp = 1).normalized().blockTitleFontSizeFloat)
        assertEquals(16f, TimetableAppearance(blockTitleFontSizeSp = 99).normalized().blockTitleFontSizeFloat)
        assertEquals(
            0.40f,
            TimetableAppearance(blockOpacityPercent = 1).normalized().blockOpacityRatio,
        )
        assertEquals(
            1.00f,
            TimetableAppearance(blockOpacityPercent = 999).normalized().blockOpacityRatio,
        )
    }

    @Test
    @DisplayName("圆角与字号直接复用 SettingsBounds（不引入第二套夹取规则）")
    fun radiusAndTextSize_reuseSettingsBounds() {
        for (raw in listOf(-10, 0, 4, 8, 16, 40)) {
            assertEquals(
                SettingsBounds.gridRadius(raw).toFloat(),
                TimetableAppearance(gridRadiusDp = raw).normalized().gridRadiusDpFloat,
                "圆角 $raw 的收敛结果必须与设置页 SettingsBounds.gridRadius 完全一致",
            )
        }
        for (raw in listOf(-1, 11, 13, 16, 30)) {
            assertEquals(
                SettingsBounds.gridTextSize(raw).toFloat(),
                TimetableAppearance(blockTitleFontSizeSp = raw).normalized().blockTitleFontSizeFloat,
                "字号 $raw 的收敛结果必须与设置页 SettingsBounds.gridTextSize 完全一致",
            )
        }
    }

    @Test
    @DisplayName("normalized 幂等：已经合法的值再过一遍不得改变")
    fun normalized_isIdempotent() {
        val once = TimetableAppearance(gridRadiusDp = 8, blockTitleFontSizeSp = 13, blockOpacityPercent = 60)
        val twice = once.normalized().normalized()
        assertEquals(once.normalized(), twice, "normalized 必须幂等，否则每次重载都会漂移")
    }

    @Test
    @DisplayName("notNormalized 与 normalized 的差别只在越界值上，合法值必须原样保留")
    fun normalized_keepsLegalValuesAsIs() {
        val legal = TimetableAppearance(gridRadiusDp = 0, blockTitleFontSizeSp = 16, blockOpacityPercent = 40)
        assertEquals(legal, legal.normalized(), "合法的边界值（0dp / 16sp / 40%）不得被改动")
    }
}
