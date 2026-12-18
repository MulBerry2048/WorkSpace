package com.workspace.timetable

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 顶栏返回箭头必须是 24dp（D76）。
 *
 * ## 规范自身矛盾，已由用户裁定
 *
 * | 来源 | 规格 |
 * |---|---|
 * | `04_设计规范.md` L700 | 返回箭头 `‹` = **28dp** |
 * | `04_设计规范.md` §7.2 | 「顶栏图标 **24dp**」（`Icons.kt:578` 引用） |
 * | `17_导入.md` L90 / L232 | **28dp** |
 * | `15` L89 / L439、`16` L110 / L441、`17` L292、`23` L75、`32` L53 / L85、`41` L413、`43` L116、`44` L68 / L339 / L530 | **24dp** |
 *
 * 24dp 是压倒性多数（11 处页面级规格 vs 3 处），而且原工程 7 个手写顶栏的页面
 * 全是 `WkChevronLeft(size = 24.dp)`：
 *
 *     AboutScreen:230 / LicenseScreen:183 / PlanScreen:734,1012 / ProjectDetailScreen:463
 *     SettingsHomeScreen:718 / TimetableEditScreen:298 / TimetableListScreen:283
 *
 * 只有通用组件 `WkBackButton`（`TopBarComponents.kt:450`）用 28dp ——
 * 而它的 KDoc 自己写的是「`‹`：24dp 图标 + 48dp 热区」，**注释与实现就不一致**。
 *
 * 用户裁定：**统一改成 24dp**。
 *
 * ## 为什么这条要用测试钉住
 *
 * 28dp 与 24dp 在手机上差 11px（×2.75），单看截图几乎看不出来，
 * 但顶栏图标与左右动作的字重、视觉重量配比会失衡。而且 `Glyph.Back`
 * 的默认尺寸就是 28dp —— 谁忘了传 `size` 就会静默回到 28dp。
 */
class TopBarBackIconTest {

    private val root = File("src/main/java/com/workspace/timetable")

    private fun src(rel: String): String {
        val f = File(root, rel)
        assertTrue(f.isFile, "找不到被测源文件：${f.absolutePath}")
        return f.readText()
    }

    @Test
    @DisplayName("SecTopBar 的返回/关闭图标显式指定 24dp")
    fun secTopBarUsesIconMd() {
        val body = src("ui/screens/course/uikit/CourseUiKit.kt")
        val idx = body.indexOf("glyph = if (closeMode) Glyph.Close else Glyph.Back")
        assertTrue(idx > 0, "找不到 SecTopBar 的图标分支")
        // 窗口要足够大：这段图标调用与 size 之间夹着一大块「24 还是 28」的裁定说明。
        val tail = body.substring(idx, minOf(body.length, idx + 2000))
        assertTrue(
            tail.contains("size = Tokens.Dim.iconMd"),
            "SecTopBar 的返回/关闭图标必须显式写 size = iconMd（24dp）。\n" +
                "`Glyph.Back` 的默认尺寸是 28dp，不传就会静默变成 28dp。\n" +
                "规范矛盾已由用户裁定统一 24dp（多数派 11 处 vs 3 处，且原工程 7 个页面都是 24dp）。",
        )
    }

    @Test
    @DisplayName("已经用 24dp 的顶栏不要被改回 28dp")
    fun otherTopBarsStayAt24dp() {
        // TopBarGlyphIcon 是全工程一级页顶栏图标的唯一出口，固定 24dp
        assertTrue(
            src("ui/common/Icons.kt").contains("GlyphIcon(glyph = glyph, size = 24.dp"),
            "TopBarGlyphIcon 必须固定 24dp（04 §7.2「顶栏图标 24dp」）",
        )
        // 两个自己手写顶栏的页面
        assertTrue(
            src("ui/screens/todo/TodoSettingsScreen.kt").contains("size = Tokens.Dim.iconMd"),
            "TodoSettingsScreen 的返回图标必须 24dp",
        )
        assertTrue(
            src("ui/screens/profile/ProfileUiKit.kt").contains("size = Tokens.Dim.iconMd"),
            "ProfileUiKit 的返回图标必须 24dp",
        )
    }

    @Test
    @DisplayName("iconMd 必须是 24dp")
    fun iconMdIs24() {
        val body = src("ui/tokens/Tokens.kt")
        assertTrue(
            body.contains("iconMd = 24.dp"),
            "Tokens.Dim.iconMd 必须等于 24.dp —— 顶栏图标尺寸全靠它",
        )
    }
}
