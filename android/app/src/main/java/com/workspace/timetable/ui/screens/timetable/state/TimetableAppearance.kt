package com.workspace.timetable.ui.screens.timetable.state

import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.SettingsBounds

/**
 * 课表页**从设置读回来的**三项外观参数（D25 修复的载体）。
 *
 * ## 为什么需要这个类
 *
 * D25 的根因不是某一行写错，而是「设置项读得到、渲染层永远用硬编码默认值」：
 *
 * | 设置项 | 设置键 | 渲染层字段 | 修复前赋值点 |
 * |---|---|---|---|
 * | 格子不透明度 | `timetable.<id>.gridOpacity`（40~100） | `CourseTableState.blockOpacity` | **零** |
 * | 格子圆角 | `timetable.<id>.gridRadius`（0~16） | `CourseTableState.gridRadiusDp` | **零**（连渲染都没接） |
 * | 文字大小 | `timetable.<id>.gridTextSize`（11~16） | `CourseTableState.blockTitleFontSizeSp` | **零** |
 *
 * 三个滑块能拖、库里的值真的变了、重进设置页也显示新值，**但课表页一个像素都不变**——
 * 「设置项全死」比样式偏差严重得多。
 *
 * ## 为什么用「设置页的收敛函数」而不是另写一份范围
 *
 * 取值范围（40~100 / 0~16 / 11~16）与取整口径（不透明度按 5 取整）已经是
 * [SettingsBounds] 里的既有真相。这里**再写一份数字就会变成第二个真相**，
 * 与 D24 那次「0.6 / 0.92 / 92 三处不一致」是同一类缺陷（本工程已因此吃过多次亏）。
 * 所以本类只做「读回来的原始 int → 渲染要的 Float」的换算，范围与收敛一律委托给
 * [SettingsBounds]，由 `TimetableAppearanceTest` 锁住两边一致。
 *
 * 依赖方向 `screens/timetable` → `screens/course/logic` 是**单向**的，且 `logic` 包是纯
 * 值函数（无 Android / 无数据库依赖），不破坏 `state/` 包「不 import data/ 或 domain/ 类型」
 * 的同一条精神。
 *
 * @param gridRadiusDp 格子圆角，单位 dp，0~16（10 §3.1「圆角 = 设置值，默认 4dp」）。
 * @param blockTitleFontSizeSp 课程名字号，单位 sp，11~16（10 §3.1「字号 = 设置值，默认 12sp」）。
 * @param blockOpacityPercent 格子不透明度，百分比 40~100（10 §3.1「默认 92%，可调 40%~100%」）。
 */
data class TimetableAppearance(
    val gridRadiusDp: Int = CourseSecDefaults.GRID_RADIUS_DEFAULT,
    val blockTitleFontSizeSp: Int = CourseSecDefaults.GRID_TEXT_SIZE_DEFAULT,
    val blockOpacityPercent: Int = CourseSecDefaults.GRID_OPACITY_DEFAULT,
    /**
     * 拖拽时网格底部是否加 120dp 底垫（设置键 `timetable.<id>.gridBottomSpacer`）。
     *
     * 10 §9 第 20 条：「网格底垫（120dp）不得常开……只在有一块课被拿起时才占位」；
     * 10 §9 §499：「底部底垫开关 `gridBottomSpacer`（`"false"` = 关）→ 拖拽时是否加 120dp」。
     *
     * 默认 `true`：规格 03 §368 只写了 `"true"` / `"false"` 两值，缺省按**开**处理
     * （与 `gridLine` 的缺省开同一口径）。
     */
    val bottomSpacerEnabled: Boolean = true,
) {

    /**
     * 把三个值收敛进合法区间。
     *
     * 读库侧已经收敛过一次（`DaoCourseTableDataSource`），这里**再收敛一次是刻意的**：
     * 历史库、备份恢复、手工改库都可能塞进越界值，而越界的圆角/字号会让块画出屏幕。
     *
     * ## 不透明度**只夹取、不按 5 取整**（关键，别再踩）
     *
     * `SettingsBounds.opacity()` 的语义是「滑块落点收敛」：先向下取到 5 的倍数再夹进 40~100
     * （14 §3.1 第 23 项，滑块 step = 5）。它服务于**设置页的写入端**。
     *
     * 渲染端**不能**用它：`opacity(92) = 90`，而 92 恰恰是 `GRID_OPACITY_DEFAULT` 与
     * `Course.OPACITY_DEFAULT`（0.92）的值。照搬会把默认渲染从 0.92 摁到 0.90，
     * 直接回退 D24 刚做成的像素对齐（当时与基准误差为 0 正是靠 0.92）。
     *
     * 所以渲染端只做「夹进 40~100」，保留库里的真实百分比。
     * 圆角 0~16 与字号 11~16 的 `SettingsBounds` 函数本身是纯 `coerceIn`、无取整副作用，可直接复用。
     */
    fun normalized(): TimetableAppearance = TimetableAppearance(
        gridRadiusDp = SettingsBounds.gridRadius(gridRadiusDp),
        blockTitleFontSizeSp = SettingsBounds.gridTextSize(blockTitleFontSizeSp),
        blockOpacityPercent = blockOpacityPercent.coerceIn(
            CourseSecDefaults.GRID_OPACITY_MIN,
            CourseSecDefaults.GRID_OPACITY_MAX,
        ),
        // ⚠ 必须显式带上：`normalized()` 是**整份重建**，
        // 漏掉任何字段都会被它的默认值静默覆盖（这是 copy 与构造的常见坑）。
        bottomSpacerEnabled = bottomSpacerEnabled,
    )

    /**
     * 渲染层要的 Float 圆角（dp）。
     *
     * `CourseTableState.gridRadiusDp` 是 Float（几何计算是连续量），设置值是 Int，
     * 换算只在这一处，避免两边各自 `toFloat()` 后取值口径分叉。
     */
    val gridRadiusDpFloat: Float
        get() = SettingsBounds.gridRadius(gridRadiusDp).toFloat()

    /** 渲染层要的 Float 字号（sp）。 */
    val blockTitleFontSizeFloat: Float
        get() = SettingsBounds.gridTextSize(blockTitleFontSizeSp).toFloat()

    /**
     * 渲染层要的 0~1 不透明度。
     *
     * 分母固定 100（百分比语义），**不要**写成 `percent / 100f` 之外的花样——
     * 40% 必须精确等于 0.40f、92% 必须精确等于 0.92f，否则像素采样对不上。
     */
    val blockOpacityRatio: Float
        get() = blockOpacityPercent.coerceIn(
            CourseSecDefaults.GRID_OPACITY_MIN,
            CourseSecDefaults.GRID_OPACITY_MAX,
        ) / 100f
}
