package com.workspace.timetable

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 导入页的尺寸契约（D74）。
 *
 * 规范 `17_导入.md` 对这块给了很具体的数值，而实现里容易「看着差不多」就过：
 *
 * | 项 | 规范 | 位置 |
 * |---|---|---|
 * | 来源组卡整组圆角 | **16dp**（`radiusLg`），比一般白卡大一档 | L76 |
 * | 说明卡与上方间距 | **24dp** | L77 |
 * | 说明卡图标与文字间距 | 4dp（`space2`） | 原工程 `AdapterNoteCard` |
 * | 来源行高 | 72dp | L76 |
 * | 「v1 内置」标签 | 高 20dp、圆角 4dp、1dp 主色描边 | L105 |
 *
 * 前三条原本都是错的：圆角走的是 `SecCard` 默认 12dp、说明卡上方只有外层
 * `spacedBy(12dp)` 的间距、图标与文字用了 8dp。这些差异单看截图很难发现
 * （12dp 与 16dp 圆角、12dp 与 24dp 间距，在手机上都要拿尺子量），
 * 所以用源码断言钉住 —— 谁把它改回去，测试立刻红。
 */
class ImportPageMetricsTest {

    private val screen = File(
        "src/main/java/com/workspace/timetable/ui/screens/course/ImportScreen.kt",
    )

    private val kit = File(
        "src/main/java/com/workspace/timetable/ui/screens/course/uikit/CourseUiKit.kt",
    )

    /**
     * 本类的断言全是「**源码里必须存在**某段写法」，所以**不做注释剥离**。
     *
     * ## 为什么剥注释这条路走不通（踩过两次）
     *
     * 1. 按「双斜杠到行尾」切分 —— 会把字符串里的双斜杠当注释起点，
     *    本文件里 `ui/page/ImportScreen.kt:121-131` 这类引用路径正好从双斜杠起头，
     *    切完之后半张代码都没了，于是报「找不到说明卡文案」这种假失败。
     * 2. 改成剥块注释（斜杠星号 到 星号斜杠，DOT_MATCHES_ALL）—— 更糟：
     *    被测源码里真的有一个「斜杠星号」的字符串字面量（判断注释前缀用的），
     *    它被当成注释起点，一次吞掉 12465 个字符（从 L320 附近直到文件末尾），
     *    把待测代码整片吃掉。
     *
     * 正确的做法是像 Kotlin 词法器那样区分字符串与注释 —— 为了几条
     * 存在性断言写个小词法器不值得。
     *
     * 不剥注释的代价：注释里若恰好写了同一段代码，断言会误通过。
     * 但本类的断言方向是「存在」，误通过只影响灵敏度、不影响正确性；
     * 而且真要回退实现，注释里的那段文字不会跟着改回来。
     */
    private fun src(f: File): String {
        assertTrue(f.isFile, "找不到被测源文件：${f.absolutePath}")
        return f.readText()
    }

    @Test
    @DisplayName("来源组卡整组圆角 16dp（radiusLg），不是默认 12dp")
    fun sourceGroupCardUsesRadiusLg() {
        val body = src(screen)
        assertTrue(
            body.contains("SecCard(padding = Tokens.Dim.space0, radius = Tokens.Dim.radiusLg)"),
            "导入页来源组卡必须显式指定 radiusLg（16dp）——\n" +
                "SecCard 默认是 radiusMd（12dp），规范 17 §2.1 L76 要求整组 16dp。",
        )
    }

    @Test
    @DisplayName("SecCard 支持自定义 radius 参数")
    fun secCardHasRadiusParameter() {
        val body = src(kit)
        assertTrue(
            body.contains("radius: androidx.compose.ui.unit.Dp = Tokens.Dim.radiusMd"),
            "SecCard 需要有 radius 参数，否则调用方无法为个别卡片指定更大圆角。",
        )
    }

    @Test
    @DisplayName("说明卡与上方间距 24dp")
    fun noteCardHas24dpGap() {
        val body = src(screen)
        // 外层 Column 是 spacedBy(space4 = 12dp)，差额 12dp 必须由说明卡**自身**
        // 的 padding(top) 承担 —— 不能用一个 Spacer：
        // spacedBy 会插在每一对相邻子项之间，包括 Spacer 两侧，实测会变成 36dp。
        val noteIdx = body.indexOf("其他高校暂不适配")
        assertTrue(noteIdx > 0, "找不到说明卡文案")
        val head = body.substring(maxOf(0, noteIdx - 2000), noteIdx)
        assertTrue(
            head.contains(".padding(top = Tokens.Dim.space4)"),
            "说明卡与上方间距必须是 24dp（17 §2.1 L77）。\n" +
                "外层 spacedBy 只有 12dp；差额要用 padding(top = space4) 承担，\n" +
                "不能插 Spacer —— spacedBy 会插在 Spacer 两侧，实测变成 36dp。",
        )
    }

    @Test
    @DisplayName("说明卡图标与文字间距 4dp（space2）")
    fun noteCardIconGapIs4dp() {
        val body = src(screen)
        val idx = body.indexOf("其他高校暂不适配")
        assertTrue(idx > 0, "找不到说明卡文案")
        val head = body.substring(maxOf(0, idx - 400), idx)
        assertTrue(
            head.contains("Spacer(Modifier.width(Tokens.Dim.space2))"),
            "图标与文字间距要 4dp（原工程 AdapterNoteCard 用 space2）；8dp 会松一倍。",
        )
    }

    @Test
    @DisplayName("来源行高 72dp、标签 20dp/4dp 圆角")
    fun sourceRowMetrics() {
        val body = src(screen)
        assertTrue(
            body.contains("Tokens.Dim.listrowHeight2line"),
            "来源行高必须是 listrowHeight2line（72dp，17 §2.1 L76）",
        )
        assertTrue(
            body.contains("private val TAG_HEIGHT = 20.dp"),
            "「v1 内置」标签高 20dp（17 §2.3 L105）",
        )
        assertTrue(
            body.contains("RoundedCornerShape(Tokens.Dim.radiusXs)"),
            "标签圆角 4dp（radiusXs，17 §2.3 L105）",
        )
    }
}
