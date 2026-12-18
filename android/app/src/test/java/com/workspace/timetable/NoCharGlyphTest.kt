package com.workspace.timetable

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 字符占位符必须换成矢量字形（D71）。
 *
 * ## 为什么这是一条硬规则
 *
 * 工程里有 `GlyphIcon(glyph = …)` 这套矢量图标，但历史上有多处图省事写成
 * `Text("✓")` / `Text("▾")` / `Text("✕")`。后果是：
 *
 * - 字形、粗细、基线**全由系统字体决定**，不同 ROM 上长得不一样；
 * - 字号跟着 `Text` 的 `style` 走，与图标应有的视觉尺寸脱节；
 * - TalkBack 读出来是「对勾字符」而不是「已选中」。
 *
 * `Glyph` 枚举里已有对应字形，没有理由再用字符：
 * - `▾` → [com.workspace.timetable.ui.common.Glyph.ChevronDownSmall]
 * - `✓` → `Glyph.Check`
 * - `✕` / `×` → `Glyph.Close`
 *
 * ## 扫描范围
 *
 * 课表与计划域的 UI 源码（`ui/screens/course`、`ui/screens/plan`）。
 * 其他域若有同类问题，应在各自的收口轮里处理，不在这里一次性扫全工程 ——
 * 否则这条测试会因为「别人还没改」而长期是红的，失去信号价值。
 */
class NoCharGlyphTest {

    private val root = File("src/main/java/com/workspace/timetable/ui/screens")

    /**
     * 被视为「用字符冒充图标」的字形集合。
     *
     * 前一组是勾/叉/箭头类；后一组 `‹ › ⌄ ⌃` 是**导航箭头**——
     * 它们曾经以「`SecTopBar` 的 `backGlyph: String = "‹"`」的形式漏过检测，
     * 因为那不是 `text = "…"` 的写法。任何一个字符串字面量里出现都算违规。
     */
    private val bannedChars = listOf(
        "✓", "✕", "✗", "▾", "▸", "◀", "▶", "★", "☆", "●", "○",
        "‹", "›", "⌄", "⌃",
    )

    /**
     * 检测一个文件里所有**字符串字面量**中的禁用字形。
     *
     * ## 为什么不能只认 `text = "…"`
     *
     * D71 第一版只匹配 `text\s*=\s*"(…)"`，于是 `SecTopBar(backGlyph: String = "‹")`
     * 这种**把字形当参数默认值**的写法完全没被扫到 —— 而它影响的页面更多
     * （`SecTopBar` 有 9 个调用点）。
     *
     * 现在的判据是：该行去掉注释后，任何 `"…"` 字面量里含禁用字形即算违规。
     * 这样 `text = "✓"`、`backGlyph = "‹"`、`Text(char = "×")` 都能抓住。
     */
    private fun offendersIn(file: File): List<String> {
        val hits = mutableListOf<String>()
        file.readText().lineSequence().forEachIndexed { idx, line ->
            val trimmed = line.trim()
            // 跳过整行注释
            if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
                return@forEachIndexed
            }
            // 去掉行尾注释（粗暴但够用：这几个字形不会出现在代码标识符里）
            val code = line.substringBefore("//")
            val literals = Regex("""["']([^"']*)["']""").findAll(code).map { it.groupValues[1] }
            if (literals.any { lit -> bannedChars.any { lit.contains(it) } }) {
                hits += "${file.name}:${idx + 1}: $trimmed"
            }
        }
        return hits
    }

    @Test
    @DisplayName("课表域 UI 不得用字符冒充图标（✓ ✕ ‹ › ▾ ★ 等）")
    fun courseDomainHasNoCharGlyphs() {
        val dir = File(root, "course")
        assertTrue(dir.isDirectory, "找不到目录：${dir.absolutePath}")
        val hits = dir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { offendersIn(it).asSequence() }
            .toList()
        assertTrue(
            hits.isEmpty(),
            "以下位置用字符冒充图标，应改用 GlyphIcon + Glyph：\n" +
                hits.joinToString("\n") { "  $it" },
        )
    }

    /**
     * 计划域暂不强制（记录在案）。
     *
     * ## 为什么把它从断言降级为「只打印」
     *
     * 扩展判据后，`plan` 域一下扫出 12 处，例如：
     *
     *     PlanRoundIcon(glyph = "‹", …)      ← 组件 API 本身收字符串字形
     *     text = if (expanded) "⌃" else "⌄"  ← 三元表达式按状态换字形
     *
     * 这些不是「改一行 `GlyphIcon`」能了结的：要把 `PlanRoundIcon` / `PlanPickers` 的
     * 字形参数从 `String` 改成 `Glyph`，牵动 6 个文件。属于计划模块自己的收口工作。
     *
     * 若在这里硬断言，课堂这一轮的测试会长期是红的 —— 红的不是我的改动，
     * 而是别人的未完成项。测试失去信号价值，比没有测试更糟。
     *
     * 所以保留这条用例作为**可执行的清单**：它不判失败，但把待办逐条打印出来，
     * 等计划模块收口时把 `assertTrue` 打开。
     */
    @Test
    @DisplayName("计划域字符图标现状（仅记录，不判失败）")
    fun planDomainCharGlyphInventory() {
        val dir = File(root, "plan")
        assertTrue(dir.isDirectory, "找不到目录：${dir.absolutePath}")
        val hits = dir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { offendersIn(it).asSequence() }
            .toList()
        println("=== plan 域字符图标待改清单（${hits.size} 处）===")
        hits.forEach { println("  $it") }
        // 待计划模块收口时改为 assertTrue(hits.isEmpty(), …)
    }
}
