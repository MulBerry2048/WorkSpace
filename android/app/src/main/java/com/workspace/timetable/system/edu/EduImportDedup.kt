package com.workspace.timetable.system.edu

/**
 * 教务导入的**判重与冲突分类**（`52 §4.10`，D70）。
 *
 * ## 判重键
 *
 * `课程名 | 星期 | 起始节次 | 结束节次 | 周次位掩码`。
 * 地点与教师**不进**判重键 —— 同一门课换了教室仍是同一门课。
 *
 * ## 三类
 *
 * | 分类 | 判据 | 默认处理 |
 * |---|---|---|
 * | 已存在 | 判重键命中「本地已有课程」或「本批中已出现过的一条」 | 静默跳过 |
 * | 冲突 | 判重键不重复，但本地有另一门课同一天、节次相交、周次位与不为 0 | 按处置：跳过 / 覆盖 |
 * | 新课 | 以上都不命中 | 直接写入 |
 *
 * ## 五条补充规则逐条落地（每条都有对应测试）
 *
 * 1. **软删的课程不参与判重，也不占格子** —— 用户删掉的课应该能重新导回来。
 * 2. **判重前必须把候选周次裁到目标课表学期周数** —— 否则「教务说 20 周、课表 19 周」
 *    会让同一条记录算出两个不同位掩码，判重永远不命中。调用方负责裁（本类只管比较）。
 * 3. **同一批里重复出现的候选也要拦住** —— 教务拆段合并失败时会给出两条完全一样的记录。
 * 4. **判重键每命中一次就从「已存在集合」里移除该键** —— 避免两条候选同时被判为重复后都不写入。
 * 5. **单周课与另一门单周课可以共用同一格** —— 周次不相交就不算冲突（位与为 0）。
 */
object EduImportDedup {

    /** 本地已有的一门课（只带判重与占格需要的字段）。 */
    data class LocalCourse(
        val name: String,
        val dayOfWeek: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val weekBits: Long,
        /**
         * 是否已软删。
         *
         * 规则 1：软删的课**既不参与判重、也不占格子**。
         * 放在这里而不是让调用方先过滤，是因为「占格」这一路也要判断，
         * 两处分别过滤迟早漏一个。
         */
        val deleted: Boolean = false,
    )

    /**
     * 判重键。
     *
     * 用 `\u0001` 当分隔符而不是 `|`：课程名里真的可能出现 `|`
     * （教务导出的课名带竖线见过），用可见字符做分隔会让
     * 「A|B」与「A」+「B」撞键。
     */
    private fun keyOf(
        name: String,
        dayOfWeek: Int,
        startPeriod: Int,
        endPeriod: Int,
        weekBits: Long,
    ): String = listOf(name, dayOfWeek, startPeriod, endPeriod, weekBits)
        .joinToString("\u0001")

    /**
     * 把候选分成三类。
     *
     * @param candidates 待分类的候选（顺序即教务给出的顺序，会保留）
     * @param local 本地已有课程（**含**软删行，由本函数按规则 1 自行过滤）
     * @return 与 [candidates] 等长、顺序一致的分类结果
     */
    fun classify(
        candidates: List<Incoming>,
        local: List<LocalCourse>,
    ): List<EduCandidateStatus> {
        val alive = local.filter { !it.deleted }

        // ── 规则 4：命中即「消耗」一个本地同键课 ────────────────────
        //
        // 这里必须用**计数器**而不是 `HashSet`。
        //
        // 用 Set 的话：本地若有两条完全同键的课（真有这种情况 ——
        // 教务拆段合并失败、或用户自己导入过两次），Set 里只有 1 个键元素，
        // 第一条候选 `remove` 成功、第二条 `remove` 返回 false，
        // 于是第二条既不是 Existing、又和第一条同格 → 被判 Conflict。
        // 现象是「明明库里已有两门一样的课，导入时却提示 1 处冲突」。
        //
        // 用计数器：命中一次减一，减到 0 才算用完。
        val existingCounts = HashMap<String, Int>()
        for (c in alive) {
            val k = keyOf(c.name, c.dayOfWeek, c.startPeriod, c.endPeriod, c.weekBits)
            existingCounts[k] = (existingCounts[k] ?: 0) + 1
        }

        // 本批已出现过的键（规则 3）
        val seenInBatch = HashSet<String>()

        val out = ArrayList<EduCandidateStatus>(candidates.size)
        for (c in candidates) {
            val k = keyOf(c.name, c.dayOfWeek, c.startPeriod, c.endPeriod, c.weekBits)

            // 已存在：命中本地（消耗一个），或本批里已经出现过
            val left = existingCounts[k] ?: 0
            val consumedLocal = left > 0
            if (consumedLocal) {
                if (left == 1) existingCounts.remove(k) else existingCounts[k] = left - 1
            }
            // 两个判断都必须求值，**不能短路**：
            // 若写成 `consumedLocal || !seenInBatch.add(k)`，命中本地时右边不求值，
            // 这个键就永远进不了 seenInBatch，于是同批的第 2 条会被当成「第一次出现」
            // 而落到冲突检测上 —— 结果是「本地已有 + 同批又来一条一样的」被判成冲突。
            val seenBefore = !seenInBatch.add(k)
            if (consumedLocal || seenBefore) {
                out += EduCandidateStatus.Existing
                continue
            }

            // 冲突：同一天 + 节次相交 + 周次位与不为 0
            val conflicts = alive.any { it.occupies(c) }
            out += if (conflicts) EduCandidateStatus.Conflict else EduCandidateStatus.New
        }
        return out
    }

    /** 待分类的候选（判重只需要这几个字段）。 */
    data class Incoming(
        val name: String,
        val dayOfWeek: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val weekBits: Long,
    )

    /**
     * 这门课是否占用 [other] 想去的格子。
     *
     * 三个条件**必须同时成立**才是占格（规则 5：周次不相交可以共用同一格）：
     * 1. 同一天
     * 2. 节次区间相交（闭区间，`start <= otherEnd && end >= otherStart`）
     * 3. 周次位掩码按位与不为 0
     */
    private fun LocalCourse.occupies(other: Incoming): Boolean {
        if (dayOfWeek != other.dayOfWeek) return false
        val overlapPeriods = startPeriod <= other.endPeriod && endPeriod >= other.startPeriod
        if (!overlapPeriods) return false
        return (weekBits and other.weekBits) != 0L
    }
}
