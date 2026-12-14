package com.workspace.timetable.system.backup

/**
 * 恢复流程的写入顺序与回滚契约（`文档/51_备份与恢复.md` §3.2 / §3.3 / §4.7）。
 *
 * ============================================================================
 * 为什么顺序是硬约束
 * ============================================================================
 * `timetable → schedule → course → period/holiday/course_exception` 与
 * `plan_rule → plan_instance`、`project → todo` 都是外键级联。删除顺序反了会触发
 * 级联删除，把本该保留的子表数据一起删光；插入顺序反了会因为外键指向不存在的父行而失败。
 *
 * 因此本文件把顺序写成**数据结构**（[DeleteOrder] / [InsertOrder]），而不是靠调用方记忆。
 *
 * ============================================================================
 * 三条必须逐字落地的规则（51 §4.7）
 * ============================================================================
 * 1. **只删「工程」归属的交付物**（`ownerType = "project"`）。交付物表按 `ownerType`
 *    混装两份数据，计划归属的交付物属于「重复计划」分项。全表删的后果是：用户只勾选
 *    「待办」恢复时，计划名下所有交付物被清空且不会回写（静默丢数据）。
 * 2. **设置分项在覆盖模式下是「清空整张设置表 → 写入备份里的全部设置项」**。
 * 3. **合并模式下设置分项整段不参与**（避免把用户个性化设置冲掉），也不计入「跳过」数。
 *
 * ============================================================================
 * 失败回滚（51 §3.2 第 13 步）
 * ============================================================================
 * 事务失败 → 数据库自身回滚 → 再用第 8 步的**恢复前快照**走一次覆盖恢复，把数据还原。
 * 快照生成失败**不阻止**恢复，只是失败后无法自动回滚（此时结果里 `rolledBack = false`）。
 */
object RestorePlan {

    /** 恢复模式（51 §3.2 / §3.3 / §3.5）。 */
    enum class Mode { OVERWRITE, MERGE, CLEAR }

    /**
     * 覆盖模式的删除顺序（51 §4.7 第一列，逐项对应）。
     *
     * 课程表分项的三个子步骤写在同一项里，因为它们必须在同一个事务内按序执行：
     * 「先按课表逐张删课程 → 再按课表逐张删课表 → 再逐个删时间表 → 显式清一次逐节时间表」。
     */
    val DELETE_ORDER: List<DeleteStep> = listOf(
        // ── 课程表分项 ──
        DeleteStep.CoursesBySchedule,
        DeleteStep.SchedulesByTimetable,
        DeleteStep.TimetablesEach,
        DeleteStep.PeriodsAll,
        // ── 重复计划分项：整段替换（规则与例外一起换）──
        DeleteStep.RulesAll,
        // ── 待办分项：只删工程归属的交付物 → 工程与项关联 → 待办（物理删）→ 工程 ──
        DeleteStep.DeliverablesOfProject,
        DeleteStep.ProjectItemsAll,
        DeleteStep.TodosAll,
        DeleteStep.ProjectsAll,
    )

    /**
     * 覆盖模式的插入顺序（51 §4.7 第二列，逐项对应）。
     *
     * 课程表分项：时间表 → 课表 → 课程（批量）→ 逐节时间（非空时）→ 节假日 → 单周例外。
     * 待办分项：工程 → 待办 → 工程与项关联 → 交付物。
     */
    val INSERT_ORDER: List<InsertStep> = listOf(
        // ── 课程表分项 ──
        InsertStep.Timetables,
        InsertStep.Schedules,
        InsertStep.Courses,
        InsertStep.PeriodsIfNotEmpty,
        InsertStep.Holidays,
        InsertStep.CourseExceptions,
        // ── 重复计划分项：规则 → 例外 ──
        InsertStep.Rules,
        InsertStep.Instances,
        // ── 待办分项：工程 → 待办 → 工程与项关联 → 交付物 ──
        InsertStep.Projects,
        InsertStep.Todos,
        InsertStep.ProjectItems,
        InsertStep.Deliverables,
    )

    /**
     * 清空全部数据的删除顺序（51 §3.5 第 2 步：**先子后父**）。
     *
     * 与覆盖模式的区别：清空要删**全部**交付物（不限 ownerType），因为目标是「什么都没了」。
     */
    val CLEAR_ORDER: List<DeleteStep> = listOf(
        DeleteStep.DeliverablesAll,
        DeleteStep.ProjectItemsAll,
        DeleteStep.TodosAll,
        DeleteStep.ProjectsAll,
        DeleteStep.RulesAll,
        DeleteStep.CoursesBySchedule,
        DeleteStep.SchedulesByTimetable,
        DeleteStep.TimetablesEach,
        DeleteStep.PeriodsAll,
    )

    /** 覆盖模式下的删除步骤。 */
    enum class DeleteStep(val label: String) {
        CoursesBySchedule("按课表逐张删课程"),
        SchedulesByTimetable("按课表逐张删课表"),
        TimetablesEach("逐个删时间表"),
        PeriodsAll("显式清一次逐节时间表"),

        /** 整段替换：靠 `plan_instance` 的外键级联删掉例外。 */
        RulesAll("删全部计划规则（例外级联）"),

        /**
         * **只删 `ownerType = "project"` 的交付物**（51 §4.7 硬约束）。
         * 计划归属的交付物属于「重复计划」分项，此处绝不可动。
         */
        DeliverablesOfProject("只删工程归属的交付物"),

        /** 清空场景：删全部交付物。 */
        DeliverablesAll("删全部交付物"),

        ProjectItemsAll("清空工程与项关联"),
        TodosAll("物理删全部待办"),
        ProjectsAll("删全部工程"),
    }

    /** 覆盖模式下的插入步骤。 */
    enum class InsertStep(val label: String) {
        Timetables("写时间表"),
        Schedules("写课表"),
        Courses("批量写课程"),
        PeriodsIfNotEmpty("逐节时间（非空时）"),
        Holidays("写节假日"),
        CourseExceptions("写单周例外"),
        Rules("写计划规则"),
        Instances("写计划例外"),
        Projects("写工程"),
        Todos("写待办"),
        ProjectItems("写工程与项关联"),
        Deliverables("写交付物"),
    }

    /**
     * 合并模式下的判重键（51 §3.3 第 1–4 条）。
     *
     * 合并模式只补本地没有的条目；同键已存在则计入「跳过」，**保留本地、不覆盖**。
     * 注意：同名课表**不算**同键（视为不同 id，两张都保留）。
     */
    enum class MergeKey(val label: String) {
        TimetableById("时间表按 id"),
        ScheduleById("课表按 id"),
        CourseById("课程按 id"),
        /** 逐节时间按「同一时间表 id + 同一节次序号」判。 */
        PeriodByTimetableAndIndex("逐节时间按时间表 id + 节次序号"),
        /** 节假日按「同一时间表 id + 同一日期」判。 */
        HolidayByTimetableAndDate("节假日按时间表 id + 日期"),
        /** 单周例外按「同一课程 id + 同一周次」判。 */
        ExceptionByCourseAndWeek("单周例外按课程 id + 周次"),
        RuleById("计划规则按 id"),
        /** 计划例外按「同一规则 id + 同一发生日期」判。 */
        InstanceByRuleAndDate("计划例外按规则 id + 发生日期"),
        ProjectById("工程按 id"),
        TodoById("待办按 id"),
        /** 工程与项关联按三元组「工程 id + 项类型 + 项 id」判。 */
        ProjectItemByTriple("工程项按三元组"),
        DeliverableById("交付物按 id"),
    }

    /** 合并模式的写入顺序（与覆盖模式相同，靠判重决定插入还是跳过）。 */
    val MERGE_ORDER: List<InsertStep> = INSERT_ORDER

    /**
     * 恢复的输入：解包后的四个分项。
     *
     * 未包含的分项用 null 表示「备份里没有这一项 → **保持本地不变**」（51 §3.2 第 5 步）。
     */
    data class RestoreInput(
        val settings: List<com.workspace.timetable.data.db.entity.SettingEntity>? = null,
        val timetables: BackupPayload.TimetableSection? = null,
        val plans: BackupPayload.PlanSection? = null,
        val todos: BackupPayload.TodoSection? = null,
    ) {
        /** 实际包含的分项集合（用于结果框「备份内含：」。 */
        val includedScopes: Set<BackupScope>
            get() = buildSet {
                if (settings != null) add(BackupScope.SETTINGS)
                if (timetables != null) add(BackupScope.TIMETABLES)
                if (plans != null) add(BackupScope.PLANS)
                if (todos != null) add(BackupScope.TODOS)
            }
    }

    /**
     * 恢复结果（51 §3.2 第 12–14 步 / §3.3 第 6–7 步）。
     *
     * @param mode 实际执行的模式
     * @param scopes 备份内含的分项
     * @param countsAfter 恢复后各项条数（结果框明细逐行列出）
     * @param added 合并模式下的新增数；覆盖模式下等于总写入条数
     * @param skipped 合并模式下的跳过数（设置分项不计入）
     * @param rolledBack 事务失败后是否用快照成功回滚
     * @param failureReason 失败原因；成功时为 null
     * @param dataInvalid **事务内约束冲突**专标记（外键断裂 / 唯一索引冲突等）。
     *   为真时说明「八步容器校验全过、但数据自相矛盾」，文案与普通失败不同。
     */
    data class RestoreOutcome(
        val mode: Mode,
        val scopes: Set<BackupScope>,
        val countsAfter: BackupItemCounts,
        val added: Int = 0,
        val skipped: Int = 0,
        val rolledBack: Boolean = false,
        val failureReason: String? = null,
        val dataInvalid: Boolean = false,
    ) {
        val ok: Boolean get() = failureReason == null

        /**
         * 结果框标题（51 §3.2 第 14 步 / §3.3 第 7 步逐字，另加「数据校验未通过」一类）。
         *
         * 四档文案：
         * - 覆盖成功：「恢复 N 条」
         * - 合并成功：「新增 X 项，跳过 Y 项（已存在）」
         * - **数据校验未通过**（容器八步全过、但事务内约束冲突）：
         *   回滚成功 → 「数据校验未通过，已还原到恢复前状态」；
         *   回滚失败 → 「数据校验未通过（$failureReason），未能自动还原，请从快照或备份恢复」
         * - 其余失败：回滚成功 → 「恢复失败，已还原到恢复前状态」；
         *   回滚失败 → 「<原因>（未能自动还原，请从快照或备份恢复）」
         *
         * 为什么「数据校验未通过」必须单列：用户看到「恢复失败」会以为是自己点错了、
         * 反复重试；看到「数据校验未通过」才知道是**备份文件本身的问题**，重试无用。
         */
        val title: String
            get() = when {
                !ok && dataInvalid && rolledBack -> "数据校验未通过，已还原到恢复前状态"
                !ok && dataInvalid ->
                    "数据校验未通过（${failureReason ?: "数据自相矛盾"}），未能自动还原，请从快照或备份恢复"
                !ok && rolledBack -> "恢复失败，已还原到恢复前状态"
                !ok -> "${failureReason}（未能自动还原，请从快照或备份恢复）"
                mode == Mode.MERGE -> "新增 $added 项，跳过 $skipped 项（已存在）"
                else -> "恢复 ${countsAfter.total} 条"
            }

        /** 结果框正文（51 §3.2 第 14 步 / §3.3 第 7 步逐字）。 */
        val body: String
            get() = when {
                !ok && dataInvalid ->
                    "备份文件里的数据自相矛盾（例如引用了不存在的课表或重复的节次），" +
                        "已按恢复前快照还原。建议换一份备份再试。"
                !ok -> failureReason ?: ""
                mode == Mode.MERGE ->
                    "已把备份里本地没有的条目补进来；同 id 的条目保持本地原样，设置项未改动"
                else -> "数据已从备份恢复"
            }
    }

    /**
     * 校验恢复输入与模式的组合是否成立，返回拒绝原因（null = 可以执行）。
     *
     * 三种情形：
     * 1. `MERGE` + 只有设置分项 → 合并模式整段跳过设置，等于什么都没做，应拦下
     * 2. `OVERWRITE` + 四个分项全缺 → 备份里什么都没有，覆盖会清空全部数据，应拦下
     * 3. `CLEAR` 不看输入
     */
    fun precheck(input: RestoreInput, mode: Mode): String? = when {
        mode == Mode.CLEAR -> null
        input.includedScopes.isEmpty() -> "备份里没有任何分项"
        mode == Mode.MERGE && input.includedScopes == setOf(BackupScope.SETTINGS) ->
            "备份里只有设置项，合并模式不改设置，没有可合并的内容"
        else -> null
    }
}
