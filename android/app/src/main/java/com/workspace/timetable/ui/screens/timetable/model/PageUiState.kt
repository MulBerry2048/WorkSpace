package com.workspace.timetable.ui.screens.timetable.model

import com.workspace.timetable.core.result.Failure

/**
 * 课表页的整页状态（10 §4「状态定义」7 种可观察状态，其中 3 种整页/整区替换）。
 *
 * 判据顺序**写死**在这里，页面只按 [PageUiState] 分派渲染，不许各处自行再判一遍：
 * 1. 读取失败 → 错误卡（网格区替换，顶栏保留但三个动作灰）
 * 2. 无课表 / 课表内 0 门课 → 空态卡（主表头、星期表头、网格、节次轴**全部不渲染**）
 * 3. 否则 → 有数据（含「某周无课」与「被开关挡住」两种不整页替换的形态）
 *
 * **空态判据的硬约束**（10 §7）：用「未删除课程总数」判空，
 * **不得**用「本周课块数」——后者会把「这周没课」错判成「课表空」，
 * 于是滑到空周时整页被空态卡替换、表和网格全消失。
 */
sealed interface PageUiState {

    /** 首屏读库中：顶栏与星期表头正常，网格区换骨架（10 §4「加载中」）。 */
    data object Loading : PageUiState

    /**
     * 读取失败：网格区换成错误卡，**必须给重试或降级路径**
     * （重试 + 从备份恢复两条，10 §4「读取失败」）。
     */
    data class Failed(val failure: Failure) : PageUiState

    /**
     * 空课表：一张课表都没有，或当前课表内未删除课程总数为 0（10 §4「空课表」）。
     *
     * @param hasAnyTimetable 是否存在至少一张课表；false 时连「添加课程」都无处落，
     *   但 10 §3 要求按钮仍可点（点进新建课表流程由导航层处理）。
     */
    data class Empty(val hasAnyTimetable: Boolean) : PageUiState

    /** 有数据（10 §4「有数据」及两种不整页替换的空白形态）。 */
    data object Ready : PageUiState
}

/**
 * 状态判定（纯函数，10 §4 + §7 判据）。
 */
object PageStateLogic {

    /**
     * 由「读库是否失败」「未删除课程总数」「是否有课表」推出整页状态。
     *
     * @param failure 读库失败；非 null 即最高优先级
     * @param totalCourseCount 当前课表内**未删除**课程总数（不是本周课块数）
     * @param hasAnyTimetable 是否存在至少一张课表
     * @param loading 首屏加载中
     */
    fun resolve(
        loading: Boolean,
        failure: Failure?,
        totalCourseCount: Int,
        hasAnyTimetable: Boolean,
    ): PageUiState = when {
        loading && failure == null -> PageUiState.Loading
        failure != null -> PageUiState.Failed(failure)
        !hasAnyTimetable -> PageUiState.Empty(hasAnyTimetable = false)
        totalCourseCount <= 0 -> PageUiState.Empty(hasAnyTimetable = true)
        else -> PageUiState.Ready
    }

    /**
     * 「某周无课」是否整页替换：**不替换**（10 §4 明写）。
     *
     * 保留网格、表头、节次轴，只是没有课程块。
     */
    fun weekEmptyReplacesPage(): Boolean = false

    /**
     * 「该周被开关挡住」是否整页替换：**不替换**，只画中央一行灰字
     * 「本周无课，点「回到本周」」（10 §4、§2.8 第 7 层）。
     */
    fun blockedBySwitchReplacesPage(): Boolean = false

    /** 中央无课提示的出现条件（10 §2.8 第 7 层）：非本周 **且** 显示非本周课程为关。 */
    fun showCenterEmptyHint(viewWeek: Int, systemWeek: Int, showNonCurrentWeek: Boolean): Boolean =
        viewWeek != systemWeek && !showNonCurrentWeek

    /**
     * 顶点栏三个动作（⚙ / 导入 / ＋）是否可点（10 §2.2 禁用规则表）。
     *
     * | 条件 | ☰ | ⚙ / 导入 / ＋ |
     * |---|---|---|
     * | 正常 | 可点 | 可点 |
     * | 读库失败 | 可点 | 灰、不可点 |
     * | 任一课块处于非空闲拖拽态 | 可点 | 灰、不可点 |
     * | 横滑换周进行中 | 可点 | 可点 |
     */
    fun topBarActionsEnabled(readFailed: Boolean, dragging: Boolean): Boolean =
        !readFailed && !dragging

    /** ☰ 恒可点（10 §2.2：四种情形下都可点，没有禁用态）。 */
    fun drawerButtonEnabled(): Boolean = true

    /**
     * 节数溢出提示条是否出现（10 §2.1 第 2 块）：
     * `state.blocks` 中 `endPeriod > periodCount` 的课程条数 > 0。
     */
    fun overflowCourseCount(blocks: List<CourseBlock>, periodCount: Int): Int =
        blocks.count { it.endPeriod > periodCount }

    /** 溢出提示条文案（10 §2.1 逐字：`N 门课程超出节数范围`）。 */
    fun overflowText(count: Int): String = "$count 门课程超出节数范围"

    /** 溢出提示条是否显示。 */
    fun showOverflowBanner(blocks: List<CourseBlock>, periodCount: Int): Boolean =
        overflowCourseCount(blocks, periodCount) > 0

    /**
     * 超出现有节数的课程块是否绘制：**不画**（落在网格外），数据不删（10 §7）。
     */
    fun shouldDrawBlock(block: CourseBlock, periodCount: Int): Boolean =
        block.startPeriod <= periodCount
}
