package com.workspace.timetable.domain.project

/**
 * 工程进度的原始输入（三条查询的结果合并，23 §6.2）。
 *
 * @param manualProgress 手动进度 0..100，可空（空按 0）
 * @param autoProgressFromItems 是否走自动进度（**每个工程自己**的字段，不是页面现读全局开关）
 * @param linkedTodoDoneFlags 关联行里类型为待办的每一项「是否已完成」
 * @param linkedTodoSoftDeletedFlags 与上一参数一一对应的「是否已软删」
 * @param linkedPlanCount 关联行里类型为计划的条数
 * @param linkedDeliverableCount 关联行里类型为交付物的条数（仅为完整，**不参与计算**）
 */
data class ProjectProgressInput(
    val manualProgress: Int?,
    val autoProgressFromItems: Boolean,
    val linkedTodoDoneFlags: List<Boolean> = emptyList(),
    val linkedTodoSoftDeletedFlags: List<Boolean> = emptyList(),
    val linkedPlanCount: Int = 0,
    val linkedDeliverableCount: Int = 0,
)

/**
 * 工程进度结果。
 *
 * @param numerator 分子（手动档为手动进度值，自动档为已完成且未软删的关联待办数）
 * @param denominator 分母（手动档为 100，自动档为未软删待办数 + 计划数）
 * @param isManual 是否手动档
 */
data class ProjectProgress(
    val numerator: Int,
    val denominator: Int,
    val isManual: Boolean,
) {
    /**
     * 进度比例；自动档且分母 ≤ 0 时为 null（页面按空值画破折号，23 §4 第 122 行）。
     */
    val ratio: Double?
        get() = when {
            isManual -> numerator / 100.0
            denominator <= 0 -> null
            else -> numerator.toDouble() / denominator
        }

    /** 是否已完成：手动档 ≥ 100；自动档分母 > 0 且分子 ≥ 分母（23 §4 第 295 行）。 */
    val isComplete: Boolean
        get() = if (isManual) numerator >= 100 else denominator > 0 && numerator >= denominator

    /**
     * 读数文案（23 §4 第 122–125 行逐条）：
     * - 自动、分母为 0 → `0/0 · —`
     * - 自动、分子 ≥ 分母 → `N/N · 100%`
     * - 自动、其余 → `分子/分母 · 整数百分比%`（百分比**向下取整**）
     * - 手动 → `N%`（不写分子分母）
     */
    val readoutText: String
        get() = when {
            isManual -> "${numerator}%"
            denominator <= 0 -> "0/0 · —"
            numerator >= denominator -> "$numerator/$denominator · 100%"
            else -> {
                val pct = (numerator * 100) / denominator
                "$numerator/$denominator · $pct%"
            }
        }

    /** 进度条填充比例（0..1）；空进度按 0 绘制。 */
    val barFraction: Float
        get() = (ratio ?: 0.0).coerceIn(0.0, 1.0).toFloat()

    companion object {
        /**
         * 按 23 §6.2 计算进度。
         *
         * 自动档：
         * - 分子 = 关联行里类型为待办、未软删、已完成的条数；
         * - 分母 = （关联行里类型为待办、未软删的条数）+（关联行里类型为计划的条数）；
         * - 交付物不进分子也不进分母；计划只进分母。
         *
         * 23 §7 第 6 条：软删的待办必须**同时**排除出分子与分母，只排除一处会让进度跳变。
         */
        fun compute(input: ProjectProgressInput): ProjectProgress {
            if (!input.autoProgressFromItems) {
                val manual = (input.manualProgress ?: 0).coerceIn(0, 100)
                return ProjectProgress(numerator = manual, denominator = 100, isManual = true)
            }
            var doneCount = 0
            var totalTodo = 0
            for (i in input.linkedTodoDoneFlags.indices) {
                val deleted = input.linkedTodoSoftDeletedFlags.getOrElse(i) { false }
                if (deleted) continue
                totalTodo++
                if (input.linkedTodoDoneFlags[i]) doneCount++
            }
            val denominator = totalTodo + input.linkedPlanCount.coerceAtLeast(0)
            return ProjectProgress(
                numerator = doneCount,
                denominator = denominator,
                isManual = false,
            )
        }
    }
}
