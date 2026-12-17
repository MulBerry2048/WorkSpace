package com.workspace.timetable.ui.screens.timetable.state

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.workspace.timetable.ui.screens.timetable.model.CourseBlock

/**
 * 一次课表装载的结果（与 `CourseTableState.applyLoaded` 的参数一一对应）。
 *
 * 把「读一次要哪些字段」固化成一个值对象，让数据源与状态机的字段清单保持一致，
 * 避免两边漂移（任务书已知坑：参数 ≤ 40）。
 */
data class CourseTableSnapshot(
    /** 当前周要画的课程块。 */
    val blocks: List<CourseBlock>,
    /** 当前课表内**未删除课程总数**——空态判据用它，**不是**本周课块数（10 §7）。 */
    val totalCourseCount: Int,
    /** 是否存在至少一张课表。 */
    val hasAnyTimetable: Boolean,
    /** 每天几节（读取侧夹 1~30）。 */
    val periodCount: Int,
    /** 学期周数（1~30）。 */
    val semesterWeeks: Int,
    /** 当前周（异步回传值）。 */
    val currentWeek: Int,
    /** 系统本周。 */
    val systemWeek: Int,
    /** 系统今天是星期几（1 = 周一 … 7 = 周日）。 */
    val systemWeekday: Int,
    /**
     * 当前课表名（D58：周次卡片 C-30 摘要小卡「默认时间表 · 切换」要用）。
     *
     * 空串 = 还没建课表，由 UI 显示「未创建课表」。
     */
    val timetableName: String = "",
    /**
     * 从设置读回来的三项外观（D25）。
     *
     * **必须与课程数据同一次 load 取回**，理由见 `TimetableAppearance` 与
     * `CourseTableState.applyAppearance`：分两次取会让「块已画出、外观还是默认值」
     * 至少存在一帧，用户能看到 4dp/12sp/0.92 跳成自己的设置。
     */
    val appearance: TimetableAppearance = TimetableAppearance(),
)

/**
 * 把数据源接到状态机上（页面入口调用一次）。
 *
 * 这是 `applyLoaded(...)` 的**唯一**调用点；`syncBaseWeek` 变化（横滑 / 蓝圆 / 周数卡）
 * 会自动重新取数。
 *
 * @param dataSource 生产环境传 `DaoCourseTableDataSource`（`CourseTableDataSourceHolder.of(context)`
 *   取进程内单例）；预览 / 单测可传 `SampleCourseTableDataSource`。
 */
@Composable
fun BindCourseTableData(
    state: CourseTableState,
    dataSource: CourseTableDataSource,
) {
    // 按周重取：`syncBaseWeek` 是手势同步维护的基准周（11 §6.1）；
    // `dataRevision` 是写库后的重读信号（删除 / 仅本周跳过写完必须重取，否则界面还是旧课块）
    LaunchedEffect(dataSource, state.syncBaseWeek, state.dataRevision) {
        val week = state.syncBaseWeek
        // 读库异常必须落到错误态，**不能让它冒到 Composable 里**：
        // 否则页面直接崩，而写好的错误卡永远不可能出现（10 §4 要求错误态必须可达且给重试路径）。
        try {
            val snapshot = dataSource.load(week)
            state.applyLoaded(
                blocks = snapshot.blocks,
                totalCourseCount = snapshot.totalCourseCount,
                hasAnyTimetable = snapshot.hasAnyTimetable,
                periodCount = snapshot.periodCount,
                semesterWeeks = snapshot.semesterWeeks,
                currentWeek = snapshot.currentWeek,
                systemWeek = snapshot.systemWeek,
                systemWeekday = snapshot.systemWeekday,
            )
            // D25：外观三项与课程块在**同一次**快照写入里落地，首帧即正确（无「先默认后跳变」）。
            // 顺序不能反：applyLoaded 会清 loading / failure，外观必须紧跟其后且同一协程内同步执行。
            state.applyAppearance(snapshot.appearance)
            state.applyPeriodSchedule(dataSource.periodSchedule(week))
            state.applySemesterAnchor(dataSource.semesterAnchor())
            // D58：课表名（周次卡片摘要小卡用）。与上面几项同一次 load 写入，
            // 避免「卡片先画空名、下一帧才跳出真名」。
            state.applyTimetableName(snapshot.timetableName)
        } catch (t: Throwable) {
            // CancellationException 必须继续抛出，否则会吞掉协程取消（Compose 重入时会卡死）
            if (t is kotlinx.coroutines.CancellationException) throw t
            state.applyFailure(
                com.workspace.timetable.core.result.Failure.dataError(
                    t.message ?: TEXT_LOAD_FAILED,
                    t,
                ),
            )
        }
    }
}

/**
 * 生产装配版：[BindCourseTableData] 的便捷重载，自动取进程内真数据源。
 *
 * 页面只调这一个，不必知道 Hilt 或数据源实现的存在。
 */
@Composable
fun BindCourseTableData(state: CourseTableState) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val dataSource = remember(context) { CourseTableDataSourceHolder.of(context) }
    BindCourseTableData(state = state, dataSource = dataSource)
}

/** 读库失败时的兜底说明（异常里没有 message 时用它）。 */
private const val TEXT_LOAD_FAILED: String = "读取课表失败"

/**
 * 预览 / 单测用假数据源。
 *
 * **本类只用于 Compose 预览与离线断言，不得出现在生产装配里。**
 * 生产装配走 `DaoCourseTableDataSource`（Hilt 注入）。
 *
 * 示例数据刻意覆盖多种形态，便于肉眼验证渲染：
 * - 跨 2~3 节的长块（验证块高 = R × 跨节数 − 2dp）
 * - 只有 1 节的短块
 * - 地点 / 教师缺失（验证详情浮层整行不渲染）
 * - 不同 `colorKey`（验证色调池与文字色自动档）
 * - 只有偶数周的块（验证周次位掩码过滤）
 */
class SampleCourseTableDataSource : CourseTableDataSource {

    override suspend fun load(baseWeek: Int): CourseTableSnapshot {
        val week = baseWeek.coerceIn(1, 19)
        return CourseTableSnapshot(
            blocks = SAMPLE_BLOCKS
                .filter { isWeekHit(it.weekBits, week) }
                .map { it.copy(weekNumber = week) },
            totalCourseCount = SAMPLE_BLOCKS.size,
            hasAnyTimetable = true,
            periodCount = 13,
            semesterWeeks = 19,
            currentWeek = week,
            systemWeek = week,
            systemWeekday = 1,
        )
    }

    private fun isWeekHit(weekBits: Int, week: Int): Boolean {
        if (week < 1 || week > 30) return false
        return (weekBits shr (week - 1)) and 1 == 1
    }

    private companion object {
        /** 前 19 周全选。 */
        const val ALL_WEEKS = 0x7FFFF

        /** 只有偶数周。 */
        const val EVEN_WEEKS = 0x2AAAA

        val SAMPLE_BLOCKS: List<CourseBlock> = listOf(
            CourseBlock(
                courseId = 1L,
                name = "高等数学",
                location = "教三-201",
                teacher = "张老师",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weekBits = ALL_WEEKS,
                colorKey = "blue",
                note = "带计算器",
                isCurrentWeek = true,
                weekNumber = 1,
            ),
            CourseBlock(
                courseId = 2L,
                name = "大学英语",
                location = "外语楼-305",
                teacher = "李老师",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weekBits = ALL_WEEKS,
                colorKey = "red",
                note = null,
                isCurrentWeek = true,
                weekNumber = 1,
            ),
            CourseBlock(
                courseId = 3L,
                name = "线性代数",
                // 地点缺失：验证详情浮层「教室行整行不渲染」
                location = null,
                teacher = "王老师",
                dayOfWeek = 3,
                startPeriod = 1,
                endPeriod = 2,
                weekBits = ALL_WEEKS,
                colorKey = "purple",
                note = null,
                isCurrentWeek = true,
                weekNumber = 1,
            ),
            CourseBlock(
                courseId = 4L,
                name = "数据结构",
                location = "计算机楼-401",
                // 教师缺失
                teacher = null,
                dayOfWeek = 4,
                startPeriod = 5,
                endPeriod = 7,
                weekBits = ALL_WEEKS,
                colorKey = "green",
                note = "实验课",
                isCurrentWeek = true,
                weekNumber = 1,
            ),
            CourseBlock(
                courseId = 5L,
                name = "大学物理",
                location = "理科楼-102",
                teacher = "赵老师",
                dayOfWeek = 5,
                startPeriod = 3,
                endPeriod = 3,
                weekBits = ALL_WEEKS,
                colorKey = "orange",
                note = null,
                isCurrentWeek = true,
                weekNumber = 1,
            ),
            CourseBlock(
                courseId = 6L,
                name = "体育",
                location = "体育馆",
                teacher = "孙老师",
                dayOfWeek = 3,
                startPeriod = 7,
                endPeriod = 8,
                // 只有偶数周：验证第 1 周不显示、第 2 周才显示
                weekBits = EVEN_WEEKS,
                colorKey = "teal",
                note = null,
                isCurrentWeek = true,
                weekNumber = 1,
            ),
            CourseBlock(
                courseId = 7L,
                name = "程序设计实践",
                location = null,
                teacher = null,
                dayOfWeek = 5,
                startPeriod = 9,
                endPeriod = 10,
                weekBits = ALL_WEEKS,
                colorKey = "pink",
                note = null,
                isCurrentWeek = true,
                weekNumber = 1,
            ),
        )
    }
}

/** 记住一个预览用假数据源（只在预览 / 离线断言里用）。 */
@Composable
fun rememberSampleDataSource(): CourseTableDataSource =
    remember { SampleCourseTableDataSource() }
