package com.workspace.timetable.ui.screens.todo.logic

/**
 * 刻度密度六档与「刻度显示间隔」的密度下限换算。
 *
 * 依据 30_待办页.md §5.2、§5.4 与第 9 节第 8、9、10、11 条：
 * - 主刻度 / 小刻度步长判据**只有一份**（收敛到本纯函数），不得在绘制处写两份
 * - 「刻度显示间隔」设置项（15/30/60）**不是**直接步长，而是**主刻度步长的密度下限**
 * - 一屏 1 小时必须判进「10 分钟档」，不得因写成「大于等于 1.0」而落进 15 分钟档
 * - 小刻度步长必须整除主刻度步长
 */
object TimelineTicks {

    /** 一屏时长 → (主刻度步长分钟, 小刻度步长分钟)。 */
    data class TickSpec(val majorMinutes: Int, val minorMinutes: Int) {
        /** 屏上主刻度标注个数（可为小数，用于「不足 3 个」判定）。 */
        fun labelCount(spanHours: Double): Double = spanHours * 60.0 / majorMinutes
    }

    /**
     * §5.2 六档（含防御性第七档）：
     * ≥12h → 240/60；6~12h → 120/30；3~6h → 60/15；1.5~3h → 30/10；
     * 严格 >1.0 且 <1.5 → 15/5；0.75~1.0（含 1.0 整）→ 10/5；<0.75 → 5/1。
     */
    fun auto(spanHours: Double): TickSpec {
        val span = if (spanHours.isNaN() || spanHours.isInfinite()) 24.0 else spanHours
        return when {
            span >= 12.0 -> TickSpec(240, 60)
            span >= 6.0 -> TickSpec(120, 30)
            span >= 3.0 -> TickSpec(60, 15)
            span >= 1.5 -> TickSpec(30, 10)
            // 边界：严格大于 1.0 才进 15 分钟档
            span > 1.0 -> TickSpec(15, 5)
            span >= 0.75 -> TickSpec(10, 5)
            else -> TickSpec(5, 1)
        }
    }

    /**
     * §5.4 作用机制：
     * 1. 先取自动步长；
     * 2. 取「自动步长」与「设置值」的较大者作为候选步长；
     * 3. 若候选步长会把屏上主刻度压到不足 3 个标注，则丢弃设置值、回退自动步长；
     * 4. 小刻度取自动小刻度与「设置值 ÷2」的较大者，再向下修正为「能整除主刻度的最大常用步长」
     *    （依次尝试 15、10、5、2、1 分钟，全不成立则取主刻度步长本身）。
     */
    fun resolve(spanHours: Double, settingMinutes: Int?): TickSpec {
        val autoSpec = auto(spanHours)
        if (settingMinutes == null || settingMinutes <= 0) return autoSpec

        val candidate = maxOf(autoSpec.majorMinutes, settingMinutes)
        val candidateLabels = spanHours * 60.0 / candidate
        if (candidateLabels < 3.0) return autoSpec

        val minorCandidate = maxOf(autoSpec.minorMinutes, settingMinutes / 2)
        val minor = largestDivisorAtMost(candidate, minorCandidate)
        return TickSpec(candidate, minor)
    }

    /**
     * 能整除 [major] 的最大常用步长：先看候选本身，再依次尝试 15、10、5、2、1，
     * 全不成立则取 [major] 本身。
     */
    fun largestDivisorAtMost(major: Int, limit: Int): Int {
        if (limit >= major) return major
        if (limit > 0 && major % limit == 0) return limit
        for (step in intArrayOf(15, 10, 5, 2, 1)) {
            if (step <= limit && major % step == 0) return step
        }
        return major
    }
}
