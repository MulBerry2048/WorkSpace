package com.workspace.timetable

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 导入页三个展开区的尺寸契约（D77）。
 *
 * `17_导入.md` §2.4 L112：
 *
 * > 展开区紧贴在所属来源行下方，背景为弱底色，左右内边距 16dp、上下内边距 16dp，
 * > **内部元素纵向间距 12dp**。
 *
 * ## 12dp 与 8dp 的区别为什么值得测
 *
 * 实现里用的是 `space3`（8dp），规范是 `space4`（12dp）。差 4dp 单看截图分不出来，
 * 但展开区里有 5 类元素（说明句、7 行列说明表、说明句、按钮行、说明句），
 * 间距少 1/3 会让整块显得挤，与「四个来源行各 72dp、留白充足」的观感不协调。
 *
 * ## 列说明表的 7 行是一个元素，行间不该有外层间距
 *
 * 规范 L117 只给「每行高 24dp」，没给行间距 —— 因为整张表算**一个**元素。
 * 若把 7 个 `Row` 直接铺在外层 `Column` 里，`spacedBy` 会给每行之间都插 12dp，
 * 7 行凭空多出 6×12 = 72dp 高度，整张表被拉散。
 */
class ImportExpandAreaTest {

    private val screen = File(
        "src/main/java/com/workspace/timetable/ui/screens/course/ImportScreen.kt",
    )

    private fun src(): String {
        assertTrue(screen.isFile, "找不到被测源文件：${screen.absolutePath}")
        return screen.readText()
    }

    /** 取某个 `private fun XxxExpandArea(` 的函数体（按大括号配对）。 */
    private fun bodyOf(name: String): String {
        val text = src()
        val idx = text.indexOf("private fun $name(")
        assertTrue(idx >= 0, "找不到 $name")
        val open = text.indexOf("{", text.indexOf(")", idx))
        assertTrue(open > idx, "$name 后面没有函数体")
        var depth = 0
        var end = open
        for (i in open until text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) { end = i; break }
                }
            }
        }
        return text.substring(open, end + 1)
    }

    @Test
    @DisplayName("CSV 展开区：纵向间距 12dp（space4），不是 8dp")
    fun csvAreaUses12dpGap() {
        val body = bodyOf("CsvExpandArea")
        assertTrue(
            body.contains("verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4)"),
            "CSV 展开区内部元素纵向间距必须是 12dp（17 §2.4 L112）。\n" +
                "实现里的 space3 是 8dp，少 1/3 —— 展开区有 5 类元素，会整块显得挤。",
        )
    }

    @Test
    @DisplayName("CSV 展开区：7 行列说明表包在一个容器里，行间不额外加间距")
    fun csvColumnTableIsOneElement() {
        val body = bodyOf("CsvExpandArea")
        // 7 行必须被一个内层 Column 包住；否则外层 spacedBy 会给每行插 12dp，
        // 7 行凭空多出 6×12=72dp。
        val forEachIdx = body.indexOf("CSV_COLUMN_HINTS.forEach")
        assertTrue(forEachIdx > 0, "找不到 CSV_COLUMN_HINTS.forEach")
        val head = body.substring(maxOf(0, forEachIdx - 200), forEachIdx)
        assertTrue(
            head.contains("Column("),
            "列说明表的 7 行必须包在内层 Column 里（它算一个元素）。\n" +
                "直接铺在外层 Column 会让 spacedBy 给每行之间插 12dp，7 行多出 72dp。",
        )
    }

    @Test
    @DisplayName("CSV 展开区：内边距 16dp、列宽 24/72、行高 24")
    fun csvAreaMetrics() {
        val body = bodyOf("CsvExpandArea")
        assertTrue(
            body.contains(".padding(Tokens.Dim.space5)"),
            "展开区四周内边距 16dp（space5，17 §2.4 L112）",
        )
        val text = src()
        assertTrue(text.contains("private val COLUMN_ROW_HEIGHT = 24.dp"), "列说明表每行高 24dp（L117）")
        assertTrue(text.contains("private val COLUMN_NO_WIDTH = 24.dp"), "列号宽 24dp（L117）")
        assertTrue(text.contains("private val COLUMN_NAME_WIDTH = 72.dp"), "列名宽 72dp（L117）")
    }

    @Test
    @DisplayName("备份展开区与 CSV 展开区用同一套内边距与间距")
    fun backupAreaMatchesCsv() {
        val body = bodyOf("BackupExpandArea")
        assertTrue(
            body.contains(".padding(Tokens.Dim.space5)"),
            "备份展开区四周内边距 16dp",
        )
        assertTrue(
            body.contains("verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4)"),
            "备份展开区纵向间距 12dp，与 CSV 展开区一致（17 §2 三个展开区共用一套骨架）",
        )
    }

    /**
     * 教务展开区：**也必须** 12dp。
     *
     * ## 依据是原项目的实现结构，不是「三区应该长得一样」
     *
     * 原项目 `ui/page/ImportScreen.kt` 只有**一个** `ExpandArea`：
     *
     * ```kotlin
     * private fun ExpandArea(spec, …) {
     *     Column(
     *         …padding(horizontal = t.pagePadding, vertical = t.space5),
     *         verticalArrangement = Arrangement.spacedBy(t.space4),   // L1102 = 12dp
     *     ) {
     *         when (spec.key) { "FILE" -> …; "BACKUP" -> …; "EDU" -> … }
     *     }
     * }
     * ```
     *
     * 三个来源的展开内容由 `when` 在**同一个 Column 内部**分支 ——
     * 所以「CSV 12dp、教务 8dp」这种组合在原项目里根本不存在。
     *
     * 新工程把三区拆成了三个 `*ExpandArea` 函数（更易读），但拆分时把
     * 教务区的 `space4` 抄成了 `space3`。拆函数可以，值不能跟着变。
     */
    @Test
    @DisplayName("教务展开区：纵向间距 12dp（与另两区同一骨架）")
    fun eduAreaUses12dpGap() {
        val body = bodyOf("EduExpandArea")
        assertTrue(
            body.contains(".padding(Tokens.Dim.space5)"),
            "教务展开区四周内边距 16dp",
        )
        assertTrue(
            body.contains("verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4)"),
            "教务展开区纵向间距必须是 12dp。原项目三区共用一个 ExpandArea，" +
                "其 verticalArrangement 固定为 space4（ImportScreen.kt:1102）。",
        )
    }
}
