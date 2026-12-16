package com.workspace.timetable.domain.course

/**
 * 拖拽落地的**命中判定、落地方式校验与写库计划**（`F-04` / `SM-01` / `03 §7.1`）。
 *
 * ## 为什么单独抽出来而不是写在页面状态里
 *
 * 这套判定有六种组合（落空 / 覆盖 / 对调 × 仅本周 / 所有周）+ 三条拒绝规则
 * （落点越界、对调后越界、对调后与第三方重叠），每条都有独立的验收项。
 * 放进 Compose 就只能靠「拖一下看效果」测，而连续手势在模拟器上注入不稳定；
 * 抽成纯函数后能 JVM 穷举组合，且**写库前先算出完整计划**，避免写到一半发现非法。
 *
 * ## 六种组合的语义（与原项目 `DragReschedule` 逐条对齐，亦见 03 §7.1 表格）
 *
 * | 落点 | 方式 | 仅本周（`THIS_WEEK`） | 所有周（`ALL_WEEKS`） |
 * |---|---|---|---|
 * | 空格 | MOVE | 写被拖课一条例外 | 改被拖课主表位置 |
 * | 有课 | COVER | 被拖课写例外 + 目标课写「本周不上」例外 | 改被拖课主表 + 目标课软删 |
 * | 有课 | SWAP | 两门课各写一条例外 | 两门课各改主表位置 |
 *
 * **所有周**还要清掉被拖课与被对调课的全部例外——否则「改成所有周新位置」之后，
 * 某些周还留着旧位置的例外，看起来像没生效（原项目这条是踩过的坑）。
 */
object CourseDragLanding {

    /** 落地方式（`F-04 §5` 定稿三种）。 */
    enum class Mode {
        /** 落点空着：纯移动。 */
        MOVE,

        /** 落点有课：覆盖（原课从这一格移除，可撤销）。 */
        COVER,

        /** 落点有课：对调（两门课交换起始节，时长各自不变）。 */
        SWAP,
    }

    /** 作用范围（`F-04 §5` 定稿两种）。 */
    enum class Scope {
        /** 仅本周：只写 `course_exception`，主表一个字段都不动。 */
        THIS_WEEK,

        /** 所有周：改 `course` 主表（`dayOfWeek` / `startPeriod` / `endPeriod`）。 */
        ALL_WEEKS,
    }

    /**
     * 参与判定的课程快照（纯字段，不引用任何 Entity / UI 类型，故本包可 JVM 单测）。
     *
     * @param id 主键（排除自己用）
     * @param name 课程名（拒绝文案要用它）
     * @param dayOfWeek 星期 1..7
     * @param startPeriod 起始节（含）
     * @param endPeriod 结束节（含）
     */
    data class LandingCourse(
        val id: Long,
        val name: String,
        val dayOfWeek: Int,
        val startPeriod: Int,
        val endPeriod: Int,
    ) {
        /** 跨节数，最小 1。 */
        val span: Int get() = (endPeriod - startPeriod + 1).coerceAtLeast(1)
    }

    /**
     * 落点判定结果。
     *
     * `Invalid` 与 `OutOfRange` **必须分开**：两者都给「请拖到课表格子内」会让用户
     * 明明站在格子里却反复重试同一个位置（原项目第 66 轮用户原话）。
     */
    sealed interface Hit {
        /** 落在空格上（且该格在本课表节数范围内）→ 直接问「仅本周 / 所有周」。 */
        data class Empty(val dayOfWeek: Int, val startPeriod: Int) : Hit

        /** 落在有课的格上 → 先问「覆盖 / 对调」，选完再问范围。 */
        data class Occupied(val target: LandingCourse) : Hit

        /** 落在表头 / 行标 / 网格外（含星期非法）→ 回弹。 */
        data object Invalid : Hit

        /** 节次超出本课表节数（如 13 节课表拖到第 14 节）→ 回弹，且文案不同。 */
        data object OutOfRange : Hit
    }

    /**
     * 命中检测。
     *
     * @param blocks 当前周的全部课程块（**已叠加单周例外**的视图）
     * @param selfId 被拖课程 id（判定时排除自己，否则自我覆盖）
     * @param dayOfWeek 落点星期（1..7）
     * @param startPeriod 落点起始节
     * @param endPeriod 落点结束节（= 起始节 + 跨节数 − 1，跨节数取被拖块自己的时长）
     * @param periodCount 每天节数
     */
    fun hitTest(
        blocks: List<LandingCourse>,
        selfId: Long,
        dayOfWeek: Int,
        startPeriod: Int,
        endPeriod: Int,
        periodCount: Int,
    ): Hit {
        if (dayOfWeek !in 1..7) return Hit.Invalid
        val periods = periodCount.coerceAtLeast(1)
        if (startPeriod < 1 || endPeriod > periods) return Hit.OutOfRange
        val other = blocks.firstOrNull { it.id != selfId && overlaps(it, dayOfWeek, startPeriod, endPeriod) }
        return if (other != null) Hit.Occupied(other) else Hit.Empty(dayOfWeek, startPeriod)
    }

    /**
     * 两条课程位是否重叠：同一天 + 节次闭区间相交（`aStart ≤ bEnd && bStart ≤ aEnd`）。
     *
     * 相邻节次不算冲突（第 1-2 节与第 3-4 节可共存），与 `ConflictDetector.rangesOverlap` 同口径。
     */
    fun overlaps(course: LandingCourse, dayOfWeek: Int, startPeriod: Int, endPeriod: Int): Boolean =
        course.dayOfWeek == dayOfWeek &&
            course.startPeriod <= endPeriod &&
            startPeriod <= course.endPeriod

    /**
     * 对调校验。**只交换起始节，各自保持原时长**，不拉伸。
     *
     * 例：A 占第 3 节（1 节长）、B 占第 6-7 节（2 节长）
     * → 对调后 A 占第 6 节、B 占第 3-4 节。
     *
     * @return 拒绝文案；`null` = 允许
     */
    fun validateSwap(
        dragged: LandingCourse,
        target: LandingCourse,
        blocks: List<LandingCourse>,
        periodCount: Int,
    ): String? {
        val periods = periodCount.coerceAtLeast(1)
        val newAStart = target.startPeriod
        val newAEnd = newAStart + dragged.span - 1
        val newBStart = dragged.startPeriod
        val newBEnd = newBStart + target.span - 1

        if (newAEnd > periods) return "对调后会超出当日节次上限"
        if (newBEnd > periods) return "对调后会超出当日节次上限"

        val others = blocks.filter { it.id != dragged.id && it.id != target.id }
        // A 要搬到 target 所在的星期，B 要搬到 dragged 所在的星期
        val clashA = others.firstOrNull {
            overlaps(it, target.dayOfWeek, newAStart, newAEnd)
        }
        val clashB = others.firstOrNull {
            overlaps(it, dragged.dayOfWeek, newBStart, newBEnd)
        }
        val clash = clashA ?: clashB
        return if (clash != null) "对调后会与「${clash.name}」重叠" else null
    }

    /**
     * 一次落地的完整计划（写库前的最终形态）。
     *
     * 字段全部显式记录「从哪来、到哪去」，因为**撤销必须用原位置**：
     * 落库之后库里存的是新位置，回头读库拿到的已经是「撤销目标」本身，再赋一次等于什么都没做。
     *
     * @param draggedId 被拖课程
     * @param targetDay 被拖课要去的新星期
     * @param targetStart 被拖课要去的新起始节
     * @param draggedSpan 被拖课的时长（跨节数，不变）
     * @param fromDay 被拖课原星期（撤销用）
     * @param fromStart 被拖课原起始节（撤销用）
     * @param weekIndex 落地时所在周（仅本周的例外写在 `course_exception.weekIndex`）
     * @param swappedId 对调的另一门课；`mode != SWAP` 时为 null
     * @param swappedDay 对调时另一门课要去的新星期
     * @param swappedStart 对调时另一门课要去的新起始节
     * @param swappedSpan 对调时另一门课的时长
     * @param coveredId 被覆盖掉的课（`mode == COVER`）
     */
    data class Plan(
        val mode: Mode,
        val scope: Scope,
        val draggedId: Long,
        val targetDay: Int,
        val targetStart: Int,
        val draggedSpan: Int,
        val fromDay: Int,
        val fromStart: Int,
        val weekIndex: Int = 0,
        val swappedId: Long? = null,
        val swappedDay: Int = 0,
        val swappedStart: Int = 0,
        val swappedSpan: Int = 0,
        val coveredId: Long? = null,
    ) {
        /** 被拖课在目标周的结束节。 */
        val targetEnd: Int get() = targetStart + draggedSpan - 1

        /** 对调课时另一门课的结束节。 */
        val swappedEnd: Int get() = swappedStart + swappedSpan - 1

        /**
         * 是否给「撤销」入口（`F-04 §6`）。
         *
         * 落空位（纯移动）**不给撤销**——没有任何课被覆盖或交换，撤销等于把它拖回去，
         * 用户自己再拖一次就行；而覆盖/对调是**破坏性**的（目标课被移除或被挪走），必须给退路。
         */
        val needsUndo: Boolean get() = mode == Mode.COVER || mode == Mode.SWAP
    }

    /**
     * 组装计划；对调时先跑 [validateSwap]，不通过返回失败（`exceptionOrNull().message` 即拒绝文案）。
     *
     * @param weekIndex 当前周（仅本周落地时写进例外表；撤销要按**落地当时**的周次删例外）
     */
    fun plan(
        dragged: LandingCourse,
        hit: Hit,
        mode: Mode,
        scope: Scope,
        blocks: List<LandingCourse>,
        periodCount: Int,
        weekIndex: Int = 0,
    ): Result<Plan> {
        val targetDay: Int
        val targetStart: Int
        var swappedId: Long? = null
        var swappedDay = 0
        var swappedStart = 0
        var swappedSpan = 0
        var coveredId: Long? = null

        when (hit) {
            is Hit.Invalid -> return Result.failure(IllegalArgumentException(TEXT_INVALID_DROP))
            is Hit.OutOfRange -> return Result.failure(IllegalArgumentException(TEXT_OUT_OF_RANGE))
            is Hit.Empty -> {
                targetDay = hit.dayOfWeek
                targetStart = hit.startPeriod
            }
            is Hit.Occupied -> {
                targetDay = hit.target.dayOfWeek
                targetStart = hit.target.startPeriod
                when (mode) {
                    Mode.SWAP -> {
                        val err = validateSwap(dragged, hit.target, blocks, periodCount)
                        if (err != null) return Result.failure(IllegalArgumentException(err))
                        swappedId = hit.target.id
                        swappedDay = dragged.dayOfWeek
                        swappedStart = dragged.startPeriod
                        swappedSpan = hit.target.span
                    }
                    Mode.COVER -> coveredId = hit.target.id
                    Mode.MOVE -> return Result.failure(
                        IllegalArgumentException(TEXT_MODE_REQUIRED),
                    )
                }
            }
        }

        return Result.success(
            Plan(
                mode = mode,
                scope = scope,
                draggedId = dragged.id,
                targetDay = targetDay,
                targetStart = targetStart,
                draggedSpan = dragged.span,
                fromDay = dragged.dayOfWeek,
                fromStart = dragged.startPeriod,
                weekIndex = weekIndex,
                swappedId = swappedId,
                swappedDay = swappedDay,
                swappedStart = swappedStart,
                swappedSpan = swappedSpan,
                coveredId = coveredId,
            ),
        )
    }

    /**
     * 落地成功的提示文案（`I-04 §58-63`「六格五条」：mode × scope 必须进文案）。
     *
     * 为什么不能一律「已调整到周X第 N 节」：用户在两级小窗里做的关键决策
     * （只改这周 / 改整学期、覆盖 / 对调）在结果反馈里全部消失，
     * 「本周已覆盖」这类需要复核的破坏性操作也没有任何差异化提示。
     */
    fun resultText(plan: Plan): String {
        val slot = "周${weekChar(plan.targetDay)}第 ${plan.targetStart} 节"
        return when {
            plan.mode == Mode.COVER && plan.scope == Scope.THIS_WEEK -> "本周已覆盖 · $slot"
            plan.mode == Mode.COVER -> "已覆盖该课程 · $slot"
            plan.mode == Mode.SWAP && plan.scope == Scope.THIS_WEEK -> "本周已对调 · $slot"
            plan.scope == Scope.THIS_WEEK -> "已调整本周 · $slot"
            else -> "已调整全部周次 · $slot"
        }
    }

    /** 星期单字（索引 = dayOfWeek − 1）；越界回落空串，不抛异常。 */
    fun weekChar(dayOfWeek: Int): String = WEEK_CHARS.getOrNull(dayOfWeek - 1).orEmpty()

    /** 落点是否非法（两种拒绝都要回弹 + 提示，不进入决策）。 */
    fun isRejected(hit: Hit): Boolean = hit is Hit.Invalid || hit is Hit.OutOfRange

    /** 落点有课时是否需要先问「覆盖 / 对调」。 */
    fun needsModeChoice(hit: Hit): Boolean = hit is Hit.Occupied

    /** 落点文案：「请拖到课表格子内」/「目标节次超出范围」。 */
    const val TEXT_INVALID_DROP: String = "请拖到课表格子内"
    const val TEXT_OUT_OF_RANGE: String = "目标节次超出范围"
    const val TEXT_MODE_REQUIRED: String = "落点有课时必须选择覆盖或对调"
    const val TEXT_SAVE_FAILED: String = "调整失败，请重试"
    const val TEXT_UNDO: String = "撤销"

    private val WEEK_CHARS: List<String> = listOf("一", "二", "三", "四", "五", "六", "日")
}
