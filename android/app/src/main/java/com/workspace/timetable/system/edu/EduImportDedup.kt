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
        /**
         * 主键。键命中且字段有变时要更新这一行（见 [diffOf]）。
         *
         * 默认 0：旧的调用点（`classify` 只做分类、不写库）不需要它，
         * 加上默认值可以不改那些已经写好的测试。
         */
        val courseId: Long = 0L,
        /** 地点。**不进判重键**，但「键相同、地点变了」要替换（用户口径）。 */
        val location: String = "",
        /** 教师。同 [location]，不进判重键但要参与差异判断。 */
        val teacher: String = "",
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
    ): List<EduCandidateStatus> = classifyDetailed(candidates, local).statuses

    /**
     * 分类的**完整结果**：每条的类别 + 「哪些键相同的行需要更新地点/教师」。
     *
     * @param candidates 候选（顺序会保留）
     * @param local 本地课程（**含**软删行，内部自行按规则 1 过滤）
     */
    data class Classification(
        /** 与 candidates 等长、顺序一致。 */
        val statuses: List<EduCandidateStatus>,
        /**
         * 键命中但地点/教师不同的那些候选 → 对应要更新的本地行。
         *
         * **与 [EduImportMode] 无关**：这里只算出「差异」，要不要写由编排层按模式决定。
         * 放在这里是因为只有本类知道「哪条本地行与哪条候选同键」——
         * 编排层再算一次就要重复实现消耗计数那套逻辑，容易两边不一致。
         */
        val updates: List<CourseUpdate>,
    )

    /**
     * 分类并算出待更新项。
     *
     * 与 [classify] 的唯一区别是多返回 [Classification.updates]。
     * 分类规则完全一致（[classify] 就是本函数的薄包装）。
     */
    fun classifyDetailed(
        candidates: List<Incoming>,
        local: List<LocalCourse>,
    ): Classification {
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
        //
        // 2026-12-19：值从 `Int` 改成 `ArrayDeque<LocalCourse>`，
        // 因为算出「需要更新哪一行」必须知道**具体是哪一行**（主键、旧地点、旧教师），
        // 只留计数就拿不到这些。
        val existingQueues = HashMap<String, ArrayDeque<LocalCourse>>()
        for (c in alive) {
            val k = keyOf(c.name, c.dayOfWeek, c.startPeriod, c.endPeriod, c.weekBits)
            existingQueues.getOrPut(k) { ArrayDeque() }.addLast(c)
        }

        // 本批已出现过的键（规则 3）
        val seenInBatch = HashSet<String>()

        val out = ArrayList<EduCandidateStatus>(candidates.size)
        val updates = ArrayList<CourseUpdate>()
        for (c in candidates) {
            val k = keyOf(c.name, c.dayOfWeek, c.startPeriod, c.endPeriod, c.weekBits)

            // 已存在：命中本地（消耗一个），或本批里已经出现过
            val queue = existingQueues[k]
            val matchedLocal = queue?.removeFirstOrNull()
            val consumedLocal = matchedLocal != null
            if (queue != null && queue.isEmpty()) existingQueues.remove(k)
            // 两个判断都必须求值，**不能短路**：
            // 若写成 `consumedLocal || !seenInBatch.add(k)`，命中本地时右边不求值，
            // 这个键就永远进不了 seenInBatch，于是同批的第 2 条会被当成「第一次出现」
            // 而落到冲突检测上 —— 结果是「本地已有 + 同批又来一条一样的」被判成冲突。
            val seenBefore = !seenInBatch.add(k)
            if (consumedLocal || seenBefore) {
                out += EduCandidateStatus.Existing
                // 命中本地时顺便算差异：地点/教师变了就记一笔待更新
                if (consumedLocal && matchedLocal != null) {
                    diffOf(matchedLocal, c)?.let { updates += it }
                }
                continue
            }

            // 冲突：同一天 + 节次相交 + 周次位与不为 0
            val conflicts = alive.any { it.occupies(c) }
            out += if (conflicts) EduCandidateStatus.Conflict else EduCandidateStatus.New
        }
        return Classification(statuses = out, updates = updates)
    }

    /** 待分类的候选（判重只需要这几个字段）。 */
    data class Incoming(
        val name: String,
        val dayOfWeek: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val weekBits: Long,
        /** 地点。不进判重键，但「键相同、地点变了」要替换（见 [diffOf]）。 */
        val location: String = "",
        /** 教师。同 [location]。 */
        val teacher: String = "",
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

    /**
     * 判重键命中之后，「这条候选相对本地那一行**变没变**」。
     *
     * ## 为什么需要这个（2026-12-19 用户需求）
     *
     * 用户原话：
     * > 「跳过原课表相同课程的课程不导入，但是原课表不相同的课程
     * >  （包括地点，上课时间不相同也算）的才导入」
     *
     * 注意「包括地点」这句 —— 判重键**不含**地点（`keyOf` 只拼课名/星期/节次/周次），
     * 所以「键相同但地点不同」在旧实现里会被判成 `Existing` 而**静默跳过**，
     * 新课表就永远学不到教务换过的教室。
     *
     * 现在把「键相同」再细分成两种：
     * - **完全一样**（地点与教师也相同）→ 真重复，跳过；
     * - **键相同但有字段变了**（换教室 / 换老师）→ 不是新课程，而是**同一条要更新**。
     *
     * 这与用户确认的口径一致：
     * - 只换地点/教师 → 替换旧那条（不并存）
     * - 换了星期或节次（键就不同了）→ 算新课程，与旧的并存
     *
     * @return 需要更新的字段（地点、教师）。两者都与本地相同时返回 null（真重复）
     */
    fun diffOf(local: LocalCourse, incoming: Incoming): CourseUpdate? {
        val locationChanged = local.location != incoming.location
        val teacherChanged = local.teacher != incoming.teacher
        if (!locationChanged && !teacherChanged) return null
        return CourseUpdate(
            localCourseId = local.courseId,
            location = incoming.location,
            teacher = incoming.teacher,
        )
    }

    /** 键命中且字段有变时，要写回旧行的一组新值。 */
    data class CourseUpdate(
        /** 本地那一行的主键（要更新的目标）。 */
        val localCourseId: Long,
        val location: String,
        val teacher: String,
    )
}
