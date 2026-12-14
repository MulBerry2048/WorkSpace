package com.workspace.timetable.ui.nav

/**
 * 待办页签角标的纯逻辑部分（02 §2.6、05 §6.2）。
 *
 * 只有**待办页签**有角标。其余三个页签没有语义明确的待处理数，
 * 宁可不显示也不显示假 0。
 *
 * | 项 | 规格 |
 * |---|---|
 * | 数值来源 | 未完成**且已逾期**的待办条数；跨天时重新取数 |
 * | 显示位置 | 图标**右侧**、同一水平线上，与图标留 3dp |
 * | 样式 | 不填充底、无气泡、**不是红色**：选中用页签主色，未选中用第三级文字色；11sp |
 * | 0 或缺省 | **完全不占位、不留白** |
 * | > 99 | 显示「99+」 |
 * | 负数 | 画一枚 5dp 小圆点（有未读但数量未知） |
 * | 无障碍 | 把角标追加到图标文案后面，如「待办，3 条待办」 |
 *
 * 把「文本该怎么画」「要不要画圆点」抽成纯函数，是为了让「0 不占位」
 * 这条最容易写错、也最容易在夜间回归的规则能被断言覆盖。
 */
object NavBadge {

    /** 图标与角标之间的间距（02 §2.6）。 */
    const val GAP_DP: Int = 3

    /** 角标字号（02 §2.6：比页签文字小一档，页签文字 10sp）。 */
    const val FONT_SP: Int = 11

    /** 负数时的小圆点直径（02 §2.6）。 */
    const val DOT_DP: Int = 5

    /** 超过此值显示「99+」。 */
    const val MAX_COUNT: Int = 99

    /**
     * 角标文本。
     *
     * @return 空串表示**完全不占位**（数量为 0 / 缺省 / 负数时都返回空串；
     *   负数走 [drawsDot] 画小圆点，不画文字）。
     */
    fun label(count: Int?): String {
        val n = count ?: return ""
        if (n <= 0) return ""
        return if (n > MAX_COUNT) "$MAX_COUNT+" else n.toString()
    }

    /** 是否画 5dp 小圆点（数量为负 = 有未读但数量未知）。 */
    fun drawsDot(count: Int?): Boolean {
        val n = count ?: return false
        return n < 0
    }

    /** 无障碍文案：把角标追加到页签名后面（02 §2.6）。 */
    fun contentDescription(tabLabel: String, count: Int?): String {
        val n = count ?: return tabLabel
        if (n <= 0) return tabLabel
        val shown = if (n > MAX_COUNT) MAX_COUNT else n
        return "$tabLabel，$shown 条待办"
    }
}
