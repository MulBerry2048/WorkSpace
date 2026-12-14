package com.workspace.timetable.ui.tokens

/**
 * 主题三档的**求值口径**（42 §5.1 / §3.2 表）。
 *
 * ============================================================================
 * 为什么单独抽成一个纯函数文件
 * ============================================================================
 * 42 §9 第 6 条把三档存储值钉成**逐字固定**的三个串：
 * `follow_system` / `light` / `dark`。写成 `system` / `always_light` 之类，
 * 会让主题应用侧静默退化成「跟随系统」，而下拉因为匹配不到把选中项画在第一档 —
 * 正是「值文字与选中项不一致」这类最难查的界面错位。
 *
 * 求值这件事原先只写在 [WorkspaceTheme] 的**注释**里（「求值口径（42 §5.1）：
 * follow_system → isSystemInDarkTheme()；light → false；dark → true」），
 * 代码里一处都没实现，于是三档里只有「跟随系统」碰巧正确。
 * 抽成本文件的目的是让这条口径**可被单测钉住**（三条断言），
 * 而不是继续当注释里的承诺。
 *
 * ## 为什么是 object + 纯函数
 *
 * 求值不依赖 `Context`、不读库、不持状态：给定「存储值 + 系统当前深浅色」就能算出布尔。
 * 保持纯函数才能在 `src/test`（JVM 单测，无 Robolectric）里直接断言。
 *
 * ## 与 [Tokens] 的分工
 *
 * 本文件只回答「该用哪套令牌集」，**不产出颜色**；颜色仍然只有 [Tokens.Light] /
 * [Tokens.Dark] 两套（04 §5.2「只换取值不改名字」）。
 */
object ThemeEvaluation {

    /** 跟随系统（42 §3.2 档 1，也是出厂默认 `AppSeed` 的种子值）。 */
    const val FOLLOW_SYSTEM: String = "follow_system"

    /** 始终浅色（42 §3.2 档 2）。 */
    const val LIGHT: String = "light"

    /** 始终深色（42 §3.2 档 3）。 */
    const val DARK: String = "dark"

    /**
     * 归一化存储值：只认三个逐字固定的串，**其余一律回落 [FOLLOW_SYSTEM]**。
     *
     * 两处规格要求这条兜底：
     * - 42 §8「主题存储值是不认识的串」：按「跟随系统」处理和显示，**不得抛异常**、
     *   不得把原始存储值直接显示给用户；
     * - 41 §4.2 第 1 行的派生值同样「其余（含不认识的值）→ 跟随系统」。
     *
     * @param raw 库里的原始存储值；`null` = 键不存在
     */
    fun normalize(raw: String?): String = when (raw) {
        LIGHT, DARK -> raw
        else -> FOLLOW_SYSTEM
    }

    /**
     * 三档 → 是否用深色令牌集。
     *
     * | 存储值 | 求值 |
     * |---|---|
     * | `follow_system` | [systemInDark]（即 `isSystemInDarkTheme()`） |
     * | `light` | `false` |
     * | `dark` | `true` |
     * | 不认识的串 / `null` | 按 `follow_system` 处理（42 §8） |
     *
     * **注意**：后两档与系统深浅色**无关**。这正是原实现缺失的那一半——
     * 原实现直接把 `isSystemInDarkTheme()` 当默认值，选「始终深色」也仍读系统值。
     *
     * @param storage 库里的主题存储值（`app.themeMode`）
     * @param systemInDark 系统当前是否深色（组合内由 `isSystemInDarkTheme()` 求值）
     */
    fun isDark(storage: String?, systemInDark: Boolean): Boolean = when (normalize(storage)) {
        LIGHT -> false
        DARK -> true
        // follow_system：系统深浅色说了算；系统深浅色变化时由配置变更驱动重新求值（42 §3.2 档 1）。
        else -> systemInDark
    }
}
