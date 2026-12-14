package com.workspace.timetable

import com.workspace.timetable.ui.tokens.ThemeEvaluation
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 主题三档求值口径（42 §5.1 / §3.2 表 / §9 第 6 条）。
 *
 * ============================================================================
 * 这个测试守的是什么
 * ============================================================================
 * 修复 B1 前的实际行为是：`WorkspaceTheme` 的 `darkTheme` 取了默认值
 * `isSystemInDarkTheme()`，而 `MainActivity` 不传参，于是**三档里只有「跟随系统」碰巧正确**。
 * 用户选「始终深色」后 `app.themeMode=dark` 落库成功（可查库确认），界面却完全不动。
 *
 * 这类缺陷不会让任何既有测试变红：编译通过、写库成功、页面也不崩。
 * 唯一能在 CI 里拦住它的形状，就是把「存储值 + 系统当前深浅色 → 布尔」这条口径
 * 写成对纯函数的断言。所以本文件是 B1 的**回归闸门**，不是补充说明。
 *
 * ============================================================================
 * 三档断言为什么必须成对写
 * ============================================================================
 * 只断言「dark → true」是不够的：把实现写成 `fun isDark(...) = true` 也能过。
 * 每个强制档都要在**系统浅色**与**系统深色**两种输入下各断言一次，
 * 才能同时证明「读了自己的档位」与「没有偷看系统值」。
 *
 * 方法名全用 ASCII：JUnit 5 在 Windows + GBK 区域设置下按方法名反射，
 * 中文方法名会导致 `ClassNotFoundException`（详见 `AppInfoVersionTest` 的说明）。
 */
class ThemeEvaluationTest {

    // ══════════════════════════════════════════════════════ 三档求值（核心三条）

    @Test
    @DisplayName("follow_system：深色由系统说了算（系统深 → true）")
    fun followSystem_followsSystemDark_true() {
        assertTrue(
            ThemeEvaluation.isDark(ThemeEvaluation.FOLLOW_SYSTEM, systemInDark = true),
            "follow_system 档在系统深色时必须用深色令牌集（42 §3.2 档 1）",
        )
    }

    @Test
    @DisplayName("follow_system：深色由系统说了算（系统浅 → false）")
    fun followSystem_followsSystemLight_false() {
        assertFalse(
            ThemeEvaluation.isDark(ThemeEvaluation.FOLLOW_SYSTEM, systemInDark = false),
            "follow_system 档在系统浅色时必须用浅色令牌集（42 §3.2 档 1）",
        )
    }

    @Test
    @DisplayName("light：强制浅色，与系统深色无关（系统深 → false）")
    fun light_forcesLight_evenWhenSystemDark() {
        assertFalse(
            ThemeEvaluation.isDark(ThemeEvaluation.LIGHT, systemInDark = true),
            "light 档必须强制浅色，不得跟随系统（42 §3.2 档 2「与系统深浅色无关」）",
        )
    }

    @Test
    @DisplayName("light：强制浅色（系统浅 → false）")
    fun light_forcesLight_whenSystemLight() {
        assertFalse(ThemeEvaluation.isDark(ThemeEvaluation.LIGHT, systemInDark = false))
    }

    @Test
    @DisplayName("dark：强制深色，与系统浅色无关（系统浅 → true）——这是 B1 的原故障点")
    fun dark_forcesDark_evenWhenSystemLight() {
        assertTrue(
            ThemeEvaluation.isDark(ThemeEvaluation.DARK, systemInDark = false),
            "dark 档必须强制深色。B1 的故障正是这条：系统浅色时选了「始终深色」，" +
                "原实现仍返回 false，界面不动（42 §3.2 档 3）",
        )
    }

    @Test
    @DisplayName("dark：强制深色（系统深 → true）")
    fun dark_forcesDark_whenSystemDark() {
        assertTrue(ThemeEvaluation.isDark(ThemeEvaluation.DARK, systemInDark = true))
    }

    // ══════════════════════════════════════════════════════ 兜底与归一化

    @Test
    @DisplayName("不认识的存储值按「跟随系统」处理，且不得抛异常")
    fun unknownStorage_fallsBackToFollowSystem() {
        // 42 §8「主题存储值是不认识的串」：按跟随系统处理和显示，不得抛异常、
        // 不得把原始存储值直接显示给用户。
        assertTrue(ThemeEvaluation.isDark("system", systemInDark = true))
        assertFalse(ThemeEvaluation.isDark("always_light", systemInDark = false))
        assertTrue(ThemeEvaluation.isDark("", systemInDark = true))
    }

    @Test
    @DisplayName("null 存储值（键不存在）按「跟随系统」处理")
    fun nullStorage_fallsBackToFollowSystem() {
        assertTrue(ThemeEvaluation.isDark(null, systemInDark = true))
        assertFalse(ThemeEvaluation.isDark(null, systemInDark = false))
    }

    @Test
    @DisplayName("normalize 只认三个逐字固定的串，其余一律回落 follow_system")
    fun normalize_acceptsOnlyThreeLiteralValues() {
        // 42 §9 第 6 条：存储值必须是 follow_system / light / dark 三个**逐字固定**的串。
        assertEquals(ThemeEvaluation.FOLLOW_SYSTEM, ThemeEvaluation.normalize("follow_system"))
        assertEquals(ThemeEvaluation.LIGHT, ThemeEvaluation.normalize("light"))
        assertEquals(ThemeEvaluation.DARK, ThemeEvaluation.normalize("dark"))

        // 大小写、前后空格、近义串都不认——写成 system / always_dark 之类必须被归一化掉。
        assertEquals(ThemeEvaluation.FOLLOW_SYSTEM, ThemeEvaluation.normalize("DARK"))
        assertEquals(ThemeEvaluation.FOLLOW_SYSTEM, ThemeEvaluation.normalize(" dark"))
        assertEquals(ThemeEvaluation.FOLLOW_SYSTEM, ThemeEvaluation.normalize("always_dark"))
        assertEquals(ThemeEvaluation.FOLLOW_SYSTEM, ThemeEvaluation.normalize(null))
    }

    @Test
    @DisplayName("三档存储值与 42 §3.2 表格逐字一致")
    fun storageValues_matchDocumentLiterals() {
        // 这三个串是与外观页下拉、设置首页摘要、备份/恢复共用的存储契约，
        // 改动必须同时改 42 文档，因此在这里钉死。
        assertEquals("follow_system", ThemeEvaluation.FOLLOW_SYSTEM)
        assertEquals("light", ThemeEvaluation.LIGHT)
        assertEquals("dark", ThemeEvaluation.DARK)
    }
}
