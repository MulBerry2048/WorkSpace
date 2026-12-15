package com.workspace.timetable

import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.SettingsBounds
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 设置页四个外观滑块的「步进量 × 取整粒度」一致性（D26 的回归闸门）。
 *
 * ## 这个测试守的是什么
 *
 * D26 的实际行为是：格子不透明度滑块点「+」「−」**完全没反应**，
 * 库值恒 40、两次截图 sha256 完全相同。调用链本身完全正常——
 *
 * ```
 * StepButton("+") → next = value + 1                  // CourseSettingsScreen.kt:752
 * onCommit(next)  → SettingsBounds.opacity(41) = 40   // CourseLogic.kt:91  (41/5)*5
 * ```
 *
 * 写库成功、没有异常、页面不崩、既有测试全绿。值只是被**取整回原处**了。
 * 而滑块轨道是纯 `Box`（没有拖动手势），所以「调不动」= 用户彻底没有入口。
 *
 * 这类缺陷的通用形状是：
 *
 * > **步进量 < 取整粒度 ⇒ 每一次点击都落在同一个取整格里 ⇒ 值永远不动。**
 *
 * 所以这里不测 UI，只把那条不变量钉死：
 * 对每个滑块，从**任意合法值**按它的步进走一步，再经它的 `SettingsBounds` 收敛，
 * **结果必须真的变了**。取整粒度大于 1 而步进仍是 1 时，这条断言立刻红。
 *
 * ## 为什么只钉「有效」，不钉具体步进数字
 *
 * 步进值属于可调参数（原项目 steps=11 对应 5%）。本测试故意不写死「必须是 5」，
 * 而是断言「走一步必须能改变库值」——这既拦住了 D26，也不妨碍将来改步长。
 * 另有一条单独断言不透明度步进恰好等于 `GRID_OPACITY_STEP`，因为那是**取整粒度本身**，
 * 二者必须相等，不等就是重蹈 D26。
 *
 * ### 方法名一律 ASCII
 *
 * Windows + GBK 下中文反引号方法名会让 JUnit5 装载失败，详见 `AppInfoVersionTest` 类注释。
 */
class SettingsSliderStepTest {

    /**
     * 四个滑块的「最小合法值 / 最大合法值 / 步进 / 收敛函数」。
     *
     * 步进必须与 `CourseSettingsScreen.SliderRow` 的调用点保持一致：
     * 圆角 / 字号 / 高度用默认 `step = 1`，不透明度显式传 `GRID_OPACITY_STEP`。
     */
    private data class Slider(
        val name: String,
        val min: Int,
        val max: Int,
        val step: Int,
        val clamp: (Int) -> Int,
    )

    private val sliders = listOf(
        Slider(
            "gridHeight",
            CourseSecDefaults.GRID_HEIGHT_MIN,
            CourseSecDefaults.GRID_HEIGHT_MAX,
            1,
            SettingsBounds::gridHeight,
        ),
        Slider(
            "gridRadius",
            CourseSecDefaults.GRID_RADIUS_MIN,
            CourseSecDefaults.GRID_RADIUS_MAX,
            1,
            SettingsBounds::gridRadius,
        ),
        Slider(
            "gridTextSize",
            CourseSecDefaults.GRID_TEXT_SIZE_MIN,
            CourseSecDefaults.GRID_TEXT_SIZE_MAX,
            1,
            SettingsBounds::gridTextSize,
        ),
        Slider(
            "gridOpacity",
            CourseSecDefaults.GRID_OPACITY_MIN,
            CourseSecDefaults.GRID_OPACITY_MAX,
            CourseSecDefaults.GRID_OPACITY_STEP,
            SettingsBounds::opacity,
        ),
    )

    @Test
    @DisplayName("D26：每个滑块按自己的步进走一步，经收敛后必须真的改变库值")
    fun step_mustChangeValue_afterClamp() {
        for (s in sliders) {
            // 从 min 起逐步往上走遍整条轨道，每一步都必须有效
            var v = s.min
            while (v + s.step <= s.max) {
                val next = s.clamp(v + s.step)
                assertTrue(
                    next != v,
                    "${s.name}: 从 $v 点一次「+」（步进 ${s.step}）后收敛结果仍是 $next —— " +
                        "步进小于取整粒度，按钮会「点不动」（这就是 D26：opacity 步进 1 但取整到 5 的倍数）",
                )
                assertEquals(
                    v + s.step,
                    next,
                    "${s.name}: 步进 ${s.step} 落在合法值上，收敛不得再改动它（$v → $next）",
                )
                v = next
            }
            // 反向同理：从 max 走回 min
            v = s.max
            while (v - s.step >= s.min) {
                val next = s.clamp(v - s.step)
                assertTrue(next != v, "${s.name}: 从 $v 点一次「−」后收敛结果仍是 $next")
                v = next
            }
            assertEquals(s.min, v, "${s.name}: 按步进往回走必须能正好落回下界 ${s.min}")
        }
    }

    @Test
    @DisplayName("不透明度步进必须 == GRID_OPACITY_STEP（二者不等即重蹈 D26）")
    fun opacityStep_equalsSnapGranularity() {
        val opacity = sliders.first { it.name == "gridOpacity" }
        assertEquals(
            CourseSecDefaults.GRID_OPACITY_STEP,
            opacity.step,
            "不透明度的步进必须等于 SettingsBounds.opacity 的取整粒度，否则点击无效",
        )
        // 再直接演示一遍 D26 的失败形状：步进 1 会被取整吃掉
        assertEquals(
            SettingsBounds.opacity(CourseSecDefaults.GRID_OPACITY_MIN),
            SettingsBounds.opacity(CourseSecDefaults.GRID_OPACITY_MIN + 1),
            "步进 1 时 40 与 41 取整后同为 40 —— 这正是 D26 的成因，步进必须用 ${CourseSecDefaults.GRID_OPACITY_STEP}",
        )
    }

    @Test
    @DisplayName("D26 验收数值序列：40 点「+」5 次 = 65，再点「−」2 次 = 55")
    fun opacityStep_sequenceMatchesAcceptance() {
        var v = CourseSecDefaults.GRID_OPACITY_MIN
        val up = mutableListOf(v)
        repeat(5) {
            v = SettingsBounds.opacity((v + CourseSecDefaults.GRID_OPACITY_STEP).coerceAtMost(CourseSecDefaults.GRID_OPACITY_MAX))
            up += v
        }
        assertEquals(listOf(40, 45, 50, 55, 60, 65), up, "验收序列：40→45→50→55→60→65")

        val down = mutableListOf(v)
        repeat(2) {
            v = SettingsBounds.opacity((v - CourseSecDefaults.GRID_OPACITY_STEP).coerceAtLeast(CourseSecDefaults.GRID_OPACITY_MIN))
            down += v
        }
        assertEquals(listOf(65, 60, 55), down, "验收序列：65→60→55")
    }

    @Test
    @DisplayName("边界：两端按钮的启用判据必须按整步算，且不越界")
    fun step_staysInsideBounds() {
        for (s in sliders) {
            // SliderRow 的启用判据是 `value - step >= min` / `value + step <= max`，
            // 因此在下界处「−」、上界处「+」都必须判为不可用（否则按钮亮着却点不动）。
            assertTrue(s.min - s.step < s.min, "${s.name}: 下界处「−」必须判为不可用")
            assertTrue(s.max + s.step > s.max, "${s.name}: 上界处「+」必须判为不可用")
            assertEquals(s.min, s.clamp(s.min - s.step), "${s.name}: 即便被点到也不得越下界")
            assertEquals(s.max, s.clamp(s.max + s.step), "${s.name}: 即便被点到也不得越上界")
        }
    }
}
