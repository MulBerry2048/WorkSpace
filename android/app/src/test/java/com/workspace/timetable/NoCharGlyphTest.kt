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

    /** 被视为「用字符冒充图标」的字形集合。 */
    private val bannedChars = listOf("✓", "✕", "✗", "▾", "▸", "◀", "▶", "★", "☆", "●", "○")

    /** 只在 `text = "…"` 这类字面量里出现才算违规；日志、注释里出现不算。 */
    private fun offendersIn(file: File): List<String> {
        val text = file.readText()
        val hits = mutableListOf<String>()
        text.lineSequence().forEachIndexed { idx, line ->
            val trimmed = line.trim()
            // 跳过注释行
            if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) {
                return@forEachIndexed
            }
            val m = Regex("""text\s*=\s*"([^"]*)"""").find(line) ?: return@forEachIndexed
            val literal = m.groupValues[1]
            if (bannedChars.any { literal.contains(it) }) {
                hits += "${file.name}:${idx + 1}: $trimmed"
            }
        }
        return hits
    }

    @Test
    @DisplayName("课表域 UI 不得用字符冒充图标（✓ ✕ ▾ ★ 等）")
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

    @Test
    @DisplayName("计划域 UI 不得用字符冒充图标")
    fun planDomainHasNoCharGlyphs() {
        val dir = File(root, "plan")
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
}
