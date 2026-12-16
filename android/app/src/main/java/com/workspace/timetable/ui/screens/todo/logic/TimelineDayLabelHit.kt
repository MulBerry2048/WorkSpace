package com.workspace.timetable.ui.screens.todo.logic

/**
 * 时间轴刻度尺「日期标签行」的**命中判定**（D35）。
 *
 * ## 这个文件守的是什么
 *
 * 缺陷 D35 的现象是：**时间轴上的日期标签点了完全没反应**——整条交互链路缺失，
 * 不是「点了没跳对天」。新工程 [com.workspace.timetable.ui.screens.todo.TodoTimeline]
 * 里的 `drawDayLabels` 是一段纯 `DrawScope` 绘制：标签的 x 只在 draw lambda 内按
 * `dayIndex * dayWidth - scrollPx` 现算现画，算完即丢，**没有任何地方留存**，
 * 于是点击处理器无从知道「这一下点在哪个日期上」。
 *
 * 原项目（`D:\work\app\...\ui\page\TodoScreen.kt:2293-2314`）用两个
 * `rememberUpdatedState`（`labelsForTap` / `placedForTap`）把绘制时的标签位置回填出来供命中读，
 * 并在 `detectTapGestures` 里做三件事，**三件都必须照做**：
 *
 * 1. **只认标签行**：`if (offset.y > labelRowHeightPx) return@detectTapGestures`
 *    —— 刻度尺 40dp 的上半 20dp 是日期标签行，下半 20dp 是刻度线区。
 *    点刻度线区不该跳转，否则「想看刻度」会误触跳天。
 * 2. **命中宽度用合成宽度**：`lb.fullWidth`（含「N月」后缀），不是「X日」的宽度。
 *    原项目第 93 轮为此专门修过一次，注释逐字记录了根因：
 *    「点击命中区 `x .. x + labelWidth` 也偏窄 → 点在『11月』上不响应，
 *    而『只有日期』的标签完全正常」。用日期宽会让 1 日那天的整块「N月」
 *    变成点不动的死区。
 * 3. **横向留 `hitSlopPx` 容差**：原项目 `TodoScreen.kt:2282` 取 `8.dp.toPx()`
 *    —— 标签本身只有二十来 dp 宽，一像素不差地命中太难。
 *
 * ## 为什么抽成纯函数
 *
 * 本工程惯例：连续量 / 坐标类的数学一律抽到 `logic/` 下做纯函数并写 JVM 单测
 * —— 模拟器无法可靠注入精确坐标，靠真机点「11月」验证边界是不可复现的。
 * 所以「点击坐标 → 命中哪个日期」这一步必须是纯的：
 *
 * ```kotlin
 * val epochDay = TimelineDayLabelHit.resolve(
 *     offsetX = offset.x,
 *     offsetY = offset.y,
 *     labelRowHeightPx = labelRowHeightPx,
 *     hitSlopPx = hitSlopPx,
 *     targets = targets,
 * )
 * ```
 *
 * ## 坐标口径（与绘制同一份）
 *
 * | 量 | 代表什么 | 算式 |
 * |---|---|---|
 * | `leftPx` | 标签**文字左缘**（不是所在天格的左缘） | `dayIndex × dayWidth − scrollPx + insetPx` |
 * | `fullWidthPx` | 标签**合成视觉宽度**（含「N月」） | 由文本测量得出，绘制与命中共用同一个结果 |
 *
 * 天格左缘与文字左缘差一个 [LABEL_INSET_DP]：绘制时文字画在 `天格左缘 + inset`，
 * 命中区就必须从同一处起算。二者不共用一个算式的话，命中区会整体偏左一格 inset，
 * 表现为「文字右半截点不动、左边空白点击反倒会跳」。
 *
 * 本对象**不依赖 Compose、不依赖 Density**：dp→px 的换算由调用点用
 * `with(density) { ... }` 做完再传进来，测试可以直接喂像素值。
 */
object TimelineDayLabelHit {

    /**
     * 日期标签横向命中容差，**原值 8dp**（原项目 `TodoScreen.kt:2282`
     * `val hitSlopPx = with(density) { 8.dp.toPx() }`，注释：「标签本身只有二十来 dp 宽，
     * 一像素不差地命中太难」）。
     *
     * 存 dp 而不是 px：px 依密度而变，本对象是密度无关的纯函数。
     */
    const val HIT_SLOP_DP: Float = 8f

    /**
     * 日期标签行占刻度尺高度的比例：**0.5**（原项目 `TodoScreen.kt:2283`
     * `labelRowHeightPx = with(density) { t.timelineRulerHeight.toPx() } * 0.5f`）。
     *
     * 新工程 `Tokens.Dim.timelineRulerHeight = 40.dp`，故标签行高 = 20dp。
     */
    const val LABEL_ROW_FRACTION: Float = 0.5f

    /**
     * 标签文字相对所在天格左缘的内缩：**4dp**。
     *
     * 沿用新工程 `TodoTimeline.drawDayLabels` 原有的绘制值
     * （`topLeft = Offset(left + 4.dp.toPx(), labelTop)`），不另起新数。
     */
    const val LABEL_INSET_DP: Float = 4f

    /**
     * 一个可命中的日期标签。
     *
     * @param epochDay 该标签对应的日期（`java.time.LocalDate.toEpochDay()`）——
     *   用 `Long` 而不是 `LocalDate`，纯函数就没有时区 / 格式化依赖
     * @param leftPx 标签文字的**左缘**（px），与绘制使用的必须是同一个数
     * @param fullWidthPx **合成宽度**（px）：1 日那天要含「N月」后缀，
     *   否则那段文字变成点不动的死区（原项目第 93 轮的坑）
     */
    data class Target(
        val epochDay: Long,
        val leftPx: Float,
        val fullWidthPx: Float,
    )

    /** 标签行高度（px）：刻度尺总高 × [LABEL_ROW_FRACTION]。 */
    fun labelRowHeightPx(rulerHeightPx: Float): Float = rulerHeightPx * LABEL_ROW_FRACTION

    /**
     * 标签文字左缘（px）。绘制与命中**共用这一个算式**，不许各写一份。
     *
     * @param dayIndex 天序号（相对画布原点，可为负）
     * @param dayWidthPx 一天的宽度（px）
     * @param scrollPx 横向滚动位移（px）
     * @param insetPx 文字相对天格左缘的内缩（px），见 [LABEL_INSET_DP]
     */
    fun labelLeftPx(
        dayIndex: Int,
        dayWidthPx: Double,
        scrollPx: Double,
        insetPx: Float,
    ): Float = (dayIndex * dayWidthPx - scrollPx).toFloat() + insetPx

    /**
     * 该 y 是否落在**日期标签行**内。
     *
     * 原项目判据是 `if (offset.y > labelRowHeightPx) return@detectTapGestures`
     * —— 边界值 `y == labelRowHeightPx` **算命中**（`>` 而非 `>=`），
     * 这里逐字保持，改 `>=` 会让标签底缘那一像素变成死区。
     */
    fun isInLabelRow(offsetY: Float, labelRowHeightPx: Float): Boolean =
        offsetY <= labelRowHeightPx

    /**
     * 点击坐标 → 命中哪个日期。
     *
     * @return 命中标签的 `epochDay`；**未命中返回 null**（调用点必须据此不跳转）
     *
     * 判定顺序照原项目：先整行过滤（[isInLabelRow]），再按 `targets` 的给出顺序
     * 逐个判横向区间，**第一个命中者胜出**。
     *
     * 横向区间是闭区间 `[left − slop, left + fullWidth + slop]`，
     * 与原项目 `offset.x >= x - hitSlopPx && offset.x <= x + w + hitSlopPx` 一致。
     *
     * 相邻两天的 hitSlop 可能重叠（标签窄、容差 8dp），此时「先出现的那个」胜出
     * —— `targets` 按天序号升序给出，即**偏左的那天优先**。这与原项目一致，
     * 也符合直觉：两张标签挨得极近时，点在左边的标签上应该跳左边那天。
     */
    fun resolve(
        offsetX: Float,
        offsetY: Float,
        labelRowHeightPx: Float,
        hitSlopPx: Float,
        targets: List<Target>,
    ): Long? {
        if (!isInLabelRow(offsetY, labelRowHeightPx)) return null
        for (target in targets) {
            val left = target.leftPx - hitSlopPx
            val right = target.leftPx + target.fullWidthPx + hitSlopPx
            if (offsetX >= left && offsetX <= right) return target.epochDay
        }
        return null
    }
}
