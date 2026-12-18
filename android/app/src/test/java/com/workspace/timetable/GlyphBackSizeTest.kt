package com.workspace.timetable

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * `GlyphIcon(glyph = Glyph.Back, …)` 必须显式传 `size`。
 *
 * ## 为什么只盯 `Glyph.Back`
 *
 * `Glyph` 枚举给每个字形配了默认尺寸，而这些默认值**不是都适合顶栏**：
 *
 * | 字形 | 枚举默认 | 该场景规范 |
 * |---|---|---|
 * | `Back(28)` | **28dp** | 顶栏/日历箭头 **24dp**（`04` §7.2、11 处页面文档） |
 * | `ChevronRight(20)` | 20dp | 列表行尾箭头 20dp（`17` L106/L240）—— **默认值就是对的** |
 * | `Close(18)` | 18dp | 弹层关闭（`04` §六 L49）—— **默认值就是对的** |
 *
 * 所以只有 `Glyph.Back` 的默认值会**静默**给出错误尺寸，其余是符合规范的。
 * 把 Chevron* / Close 也纳入检查只会产生噪声（第一版就是这么写的，
 * 报出 20 处里 18 处是假阳性），而**假警报会让真警报失效**。
 *
 * ## 实测踩到的例子
 *
 * `HolidayListScreen.kt` 的日历翻月行，同一 `Row` 里两个箭头：
 *
 * ```kotlin
 * GlyphIcon(glyph = Glyph.Back, …)                                  // 静默 28dp
 * GlyphIcon(glyph = Glyph.ChevronRight, size = 16.dp, …)            // 显式 16dp
 * ```
 *
 * 规范 `04` L185：日历翻月「热区 44dp、**图标 24dp 居中**」；
 * 原项目 `PickerComponents.kt:978/:1004` 两侧都是 `size = 24.dp`。
 * 新工程一个 28 一个 16，左右肉眼可见不对称。
 *
 * ## 判据：解析调用表达式，不按行猜
 *
 * 只认 **`GlyphIcon(` 直接调用**里 `glyph =` 取到 `Glyph.Back` 的情形，
 * 并在这个调用的**括号范围内**找 `size =`。
 *
 * 这样两类间接用法不会被误报：
 * - `PlanRoundIcon(glyph = Glyph.Back, …)` —— 它在内部已写死 `size = Tokens.Dim.iconMd`；
 * - `SecTopBar(closeMode = …)` —— 内部的 `size = iconMd` 在 `glyph =` 之后十几行，
 *   按行窗口找会漏判（第一版就漏了它，误报成违规）。
 *
 * ## 为什么排除 Icons.kt
 *
 * 那里是字形**定义**（`when (glyph) { Glyph.Back -> … }`），不是调用点。
 */
class GlyphBackSizeTest {

    private val root = File("src/main/java/com/workspace/timetable/ui")

    /** 从 `GlyphIcon(` 的左括号起，配平到它自己的右括号，返回整段调用文本。 */
    private fun callTextAt(src: String, openParenIdx: Int): String? {
        if (openParenIdx >= src.length || src[openParenIdx] != '(') return null
        var depth = 0
        var i = openParenIdx
        while (i < src.length) {
            when (src[i]) {
                '(' -> depth++
                ')' -> {
                    depth--
                    if (depth == 0) return src.substring(openParenIdx, i + 1)
                }
            }
            i++
        }
        return null
    }

    /** 返回 (文件:行号, 该调用文本) 的违规清单。 */
    private fun offenders(): List<String> {
        val hits = mutableListOf<String>()
        if (!root.isDirectory) return listOf("找不到目录：${root.absolutePath}")

        root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.name != "Icons.kt" }   // 字形定义处，不是调用点
            .forEach { file ->
                val src = file.readText()
                // 先把注释行整行挖空，避免 KDoc 里提到的 `GlyphIcon(glyph = Glyph.Back…)` 被当真
                val masked = src.lines().joinToString("\n") { line ->
                    val t = line.trim()
                    if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) {
                        " ".repeat(line.length)
                    } else {
                        line
                    }
                }

                val marker = "GlyphIcon("
                var from = 0
                while (true) {
                    val at = masked.indexOf(marker, from)
                    if (at < 0) break
                    from = at + marker.length
                    // 排除 `fun GlyphIcon(` 这类定义
                    val before = masked.substring(maxOf(0, at - 4), at)
                    if (before.endsWith("fun ")) continue

                    val call = callTextAt(masked, at + marker.length - 1) ?: continue
                    // 该调用的 glyph 实参里出现 Glyph.Back（含 if/else 三元形态）
                    val glyphArg = Regex("""glyph\s*=\s*([^,]+)""").find(call)?.groupValues?.get(1) ?: continue
                    if (!glyphArg.contains("Glyph.Back")) continue
                    if (Regex("""\bsize\s*=""").containsMatchIn(call)) continue

                    val lineNo = masked.substring(0, at).count { it == '\n' } + 1
                    val original = src.lines()[lineNo - 1].trim()
                    hits += "${file.name}:$lineNo: $original"
                }
            }
        return hits
    }

    @Test
    @DisplayName("GlyphIcon(glyph = Glyph.Back) 必须显式传 size（枚举默认 28dp，规范要求 24dp）")
    fun glyphBackCallsMustSetExplicitSize() {
        val hits = offenders()
        assertTrue(
            hits.isEmpty(),
            "以下位置用 Glyph.Back 却没传 size，会静默用 28dp（规范要求 24dp）：\n" +
                hits.joinToString("\n") { "  $it" } +
                "\n\n修法：加 `size = Tokens.Dim.iconMd`。",
        )
    }
}
