package com.workspace.timetable.ui.screens.timetable.logic

import com.workspace.timetable.ui.screens.timetable.model.CourseBlock

/**
 * 课表页「主表 + 该周单周例外」的合并判定（纯函数，无 Android / 无 DAO 依赖，可在纯 JVM 上断言）。
 *
 * 依据 03 §2.14 的叠加语义（实体注释同口径）：
 * - **有该周例外时用例外里的星期与节次**；
 * - **`skipped` 为真时这一周不出现**；
 * - 无例外时用主表字段。
 *
 * 为什么必须抽出来：`CourseExceptionEntity` 的 KDoc 与 03 §2.14 都写着「凡是渲染或计算课表的代码
 * 都不得直接读主表星期与节次，必须先做这层合并」，而课表页原先的 `load()` 只按周次位掩码过滤，
 * **一个例外行都没读**——于是「仅本周删除」即使写了库也看不出效果。这段合并是唯一实现点，
 * 靠「跑起 App 点一下」测不出 `skipped=false` 的位置覆盖分支，必须能被断言钉住。
 */
object CourseWeekFilter {

    /**
     * 一门课在某一周的单周例外（只取合并需要的五个字段）。
     *
     * 与 `CourseExceptionEntity` 字段一一对应，但**不 import 实体**：页面层契约要求
     * 渲染侧不依赖 `data/` 类型（见 `CourseTableDataSource` 的类注释）。
     */
    data class ExceptionRow(
        val courseId: Long,
        /** 第几周，**从 1 起**，与周次位掩码同口径（03 §2.14）。 */
        val weekIndex: Int,
        /** 该周的星期，1 = 周一 … 7 = 周日；skipped 为真时无意义。 */
        val dayOfWeek: Int,
        /** 该周的起始节（含）。 */
        val startPeriod: Int,
        /** 该周的结束节（含）。 */
        val endPeriod: Int,
        /** 这一周不上。 */
        val skipped: Boolean = false,
    )

    /**
     * 把「已按周次位掩码过滤过的课程块」与「该周的例外」合并。
     *
     * @param week 当前渲染的周（1 起，来自手势同步维护的基准周，11 §6.1）
     * @param blocks 本周已通过 `weekBits` 初筛的课程块
     * @param exceptions 该课表下的**全部**例外（函数内部只认 `weekIndex == week` 的那些）
     * @return 合并后的课程块：`skipped` 的整块去掉；有位置例外（skipped 为假）的用例外位置替换
     */
    fun apply(
        week: Int,
        blocks: List<CourseBlock>,
        exceptions: List<ExceptionRow>,
    ): List<CourseBlock> {
        if (blocks.isEmpty()) return blocks
        // 同课同周只有一条例外（唯一索引 index_course_exception_courseId_weekIndex），
        // 这里仍按「先到者胜」兜底，避免脏数据导致同一课出两块。
        val byCourse = exceptions
            .asSequence()
            .filter { it.weekIndex == week }
            .associateBy { it.courseId }

        return blocks.mapNotNull { block ->
            val override = byCourse[block.courseId] ?: return@mapNotNull block
            // ⑤ 本周不上：整块不出现（03 §2.14 / 12 §6.3）
            if (override.skipped) return@mapNotNull null
            // ⑤ 例外改到别的星期或节次：位置三字段以例外为准，其余字段仍取主表
            block.copy(
                dayOfWeek = override.dayOfWeek,
                startPeriod = override.startPeriod,
                endPeriod = override.endPeriod,
            )
        }
    }
}
