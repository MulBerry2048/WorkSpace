package com.workspace.timetable.ui.nav

/**
 * 导航外壳的三种形态与判据（02 §2.2、04 §8.1、05 §6.4）。
 *
 * ## 判据顺序：高度优先、宽度其次，顺序不能反
 *
 * 1. 屏高 < 480dp → [Compact]（矮底栏，48dp 内容高，只显示图标）
 * 2. 否则屏宽 ≥ 600dp → [Rail]（左侧竖轨，80dp 宽，占满高度）
 * 3. 否则 → [Standard]（标准底栏，56dp 内容高，显示页签文字）
 *
 * 反过来的后果：851 × 345dp 的横屏手机被当成左侧竖轨，四个页签竖着放不下，
 * 全挤成一条缝（02 §9 第 12 条、04 §8.1、05 §6.4 都用这一条当反例）。
 *
 * 尺寸来源：04 §1.2 的 `--navbar-height` 56 / `--navbar-indicator` 3 /
 * `--navbar-rail-width` 80 / `--gesture-inset` 24，以及 02 §2.2 的矮屏 48。
 */
enum class NavForm(
    /** 底部横条的**内容高**（不含系统手势区）；竖轨形态没有横向内容高，为 null。 */
    val contentHeightDp: Int?,
    /** 左侧竖轨宽；只有 [Rail] 有值。 */
    val railWidthDp: Int?,
    /** 是否显示页签文字。矮底栏**不显示文字，只显示图标**。 */
    val showsLabels: Boolean,
) {
    /** 矮底栏：屏高 < 480dp。内容高 48dp，只图标。 */
    Compact(contentHeightDp = 48, railWidthDp = null, showsLabels = false),

    /** 标准底栏：屏高 ≥ 480dp 且屏宽 < 600dp。内容高 56dp，文字 10sp。 */
    Standard(contentHeightDp = 56, railWidthDp = null, showsLabels = true),

    /** 左侧竖轨：屏高 ≥ 480dp 且屏宽 ≥ 600dp。宽 80dp，占满高度，显示文字。 */
    Rail(contentHeightDp = null, railWidthDp = 80, showsLabels = true);

    /** 是否是底部横条形态（矮底栏或标准底栏）。 */
    val isBottomBar: Boolean get() = this != Rail

    companion object {
        /** 屏高判据：低于此值一律矮底栏。 */
        const val COMPACT_HEIGHT_THRESHOLD_DP: Int = 480

        /** 屏宽判据：达到此值切左侧竖轨（04 §1.2 的 `--bp-medium`）。 */
        const val RAIL_WIDTH_THRESHOLD_DP: Int = 600

        /**
         * 按当前窗口尺寸判定形态。**先看高度再看宽度**，顺序写死在这一个函数里，
         * 让「判据反了」这类错误只有一个可能出错的地方。
         */
        fun of(widthDp: Int, heightDp: Int): NavForm = when {
            heightDp < COMPACT_HEIGHT_THRESHOLD_DP -> Compact
            widthDp >= RAIL_WIDTH_THRESHOLD_DP -> Rail
            else -> Standard
        }
    }
}
