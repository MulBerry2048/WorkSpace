package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.data.db.entity.AfterStartPolicy
import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.CourseExceptionEntity
import com.workspace.timetable.data.db.entity.RemindMode
import com.workspace.timetable.data.db.entity.ScheduleEntity
import com.workspace.timetable.data.db.entity.SettingKeys
import com.workspace.timetable.ui.screens.course.CourseEditData
import com.workspace.timetable.ui.screens.course.CourseSaveResult
import com.workspace.timetable.ui.screens.course.logic.ConflictFinder
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.Scope
import com.workspace.timetable.ui.screens.course.logic.SettingsBounds
import com.workspace.timetable.ui.screens.course.logic.ThisWeekExceptionPlan
import com.workspace.timetable.ui.screens.course.logic.WeekBits
import com.workspace.timetable.ui.screens.course.logic.WeekContext
import com.workspace.timetable.ui.screens.course.model.AFTER_START_NONE
import com.workspace.timetable.ui.screens.course.model.AFTER_START_REMIND
import com.workspace.timetable.ui.screens.course.model.AFTER_START_VIBRATE
import com.workspace.timetable.ui.screens.course.model.COLOR_BLUE
import com.workspace.timetable.ui.screens.course.model.COURSE_COLORS
import com.workspace.timetable.ui.screens.course.model.CourseRow
import com.workspace.timetable.ui.screens.course.model.REMIND_AHEAD
import com.workspace.timetable.ui.screens.course.model.REMIND_AT_START
import com.workspace.timetable.ui.screens.course.model.REMIND_NONE
import com.workspace.timetable.ui.screens.course.model.normalizeCourseColor
import com.workspace.timetable.ui.screens.course.model.remindIndex
import com.workspace.timetable.ui.screens.course.state.CourseColorState
import com.workspace.timetable.ui.screens.course.state.CourseEditMapper
import com.workspace.timetable.ui.screens.course.state.CourseEditState
import com.workspace.timetable.ui.screens.course.state.CourseInfoState
import com.workspace.timetable.ui.screens.course.state.CourseNoteState
import com.workspace.timetable.ui.screens.course.state.CourseRemindState
import com.workspace.timetable.ui.screens.course.state.CourseWhenState
import java.time.LocalDate

/**
 * 13 课程编辑页的**真库实现**（`CourseEditRoute` → 课程编辑页）。
 *
 * ## 命名沿革（组长要求写清的三名不一致）
 * 本类负责的页面是 **`CourseEditRoute` → 课程编辑页（13 号文档）**；它实现的接口是
 * `CourseEditData`，定义在历史文件 `CourseSecData.kt` 里。
 *
 * `CourseSecData.kt` 的取名由来：eng-a-core 的 `data-api.md` 尚未就位时，为让整个课表簇
 * （Course **Sec**tion）先能编译，把这一簇的数据出口都暂放一个文件，于是文件名带 `CourseSec`、
 * 接口名却是页面专用的 `CourseEditData`。**`CourseSec` 是包级前缀，不代表「课程编辑页」。**
 * 本类按接口名命名为 `DaoCourseEditRepo`；历史文件名保留不动（改名要动 8 个文件的 import，
 * 收益不抵风险）。此问题已作为「命名与行为不一致」的反面教材记入 `portal-pattern.md`。
 *
 * ## 保存的六条硬语义
 * 1. **冲突在保存时拦截**，命中即返回 [CourseSaveResult.Conflict] 且**此时不写库**（13 §5.9 第 5 步）；
 * 2. 冲突判定排除**本组兄弟行**（同名 + 同起止节 + 同周次），否则编辑必与自己冲突；
 * 3. **按天各写一行**（一行课程 = 一天），编辑态复用原行 id；
 * 4. 编辑态里「上次属于本组、本次取消勾选」的天要按 id 精确软删（不误删其他同名课）；
 * 5. **仅本周**：位置三字段写 `course_exception`，主表其余字段照写（13 §1.2）；
 * 6. **随机色**：取课表内未删课程的颜色计数最小者，并列取固定顺序第一个（13 §5.9 第 6 步）。
 */
class DaoCourseEditRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), CourseEditData {

    // ── 解析 ────────────────────────────────────────────────────────────────

    private suspend fun resolveSchedule(): ScheduleEntity? {
        val tid = settingsStore.currentTimetableId()
        if (tid > 0L) {
            timetableRepo.getSchedulesByTimetable(tid).minByOrNull { it.id }?.let { return it }
        }
        return timetableRepo.getAllSchedulesSnapshot().minByOrNull { it.id }
    }

    /** 节次时刻摘要（有 period 行走首末；无则为 null，页面退化为「未设置上课时间」）。 */
    private suspend fun periodTimeText(timetableId: Long): String? {
        val rows = runCatching { configRepo.getPeriods(timetableId) }.getOrDefault(emptyList())
        if (rows.isEmpty()) return null
        val first = rows.minByOrNull { it.indexNum } ?: return null
        val last = rows.maxByOrNull { it.indexNum } ?: return null
        return "${first.startTime} – ${last.endTime}"
    }

    private fun CourseEntity.toRow(): CourseRow = CourseRow(
        id = id,
        scheduleId = scheduleId,
        name = name,
        location = location.orEmpty(),
        teacher = teacher.orEmpty(),
        dayOfWeek = dayOfWeek,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        weekBits = weekBits.toLong(),
        colorKey = normalizeCourseColor(colorKey),
        note = note.orEmpty(),
        remindMode = remindModeCode(remindMode),
        remindAheadMin = remindAheadMin,
        remindVibrate = remindVibrate,
        remindRing = remindRing,
        afterStartPolicy = afterStartCode(afterStartPolicy),
        deletedAt = deletedAt,
    )

    // 库里存的是字符串常量（RemindMode / AfterStartPolicy），页面用 Int 档位。

    private fun remindModeCode(raw: String): Int = when (raw) {
        RemindMode.AT_START -> REMIND_AT_START
        RemindMode.AHEAD -> REMIND_AHEAD
        else -> REMIND_NONE
    }

    private fun remindModeOf(code: Int): String = when (code) {
        REMIND_AT_START -> RemindMode.AT_START
        REMIND_AHEAD -> RemindMode.AHEAD
        else -> RemindMode.NONE
    }

    /** 页面 0 不提醒 / 1 仅震动 / 2 提醒 ↔ 库 `SILENT` / `VIBRATE_ONLY` / `CONTINUE`。 */
    private fun afterStartCode(raw: String): Int = when (raw) {
        AfterStartPolicy.SILENT -> AFTER_START_NONE
        AfterStartPolicy.CONTINUE -> AFTER_START_REMIND
        else -> AFTER_START_VIBRATE
    }

    private fun afterStartOf(code: Int): String = when (code) {
        AFTER_START_NONE -> AfterStartPolicy.SILENT
        AFTER_START_REMIND -> AfterStartPolicy.CONTINUE
        else -> AfterStartPolicy.VIBRATE_ONLY
    }

    // ── 读 ──────────────────────────────────────────────────────────────────

    override suspend fun load(
        timetableId: Long,
        courseId: Long,
        sourceCourseId: Long,
        isEdit: Boolean,
        isCopy: Boolean,
        scope: String,
        weekOfContext: Int,
    ): CourseEditState {
        val schedule = resolveSchedule()
        val timetable = schedule?.let { runCatching { timetableRepo.getTimetable(it.timetableId) }.getOrNull() }
            ?: runCatching { timetableRepo.getTimetable(timetableId) }.getOrNull()

        val semesterWeeks = SettingsBounds.semesterWeeks(
            schedule?.semesterWeeks ?: CourseSecDefaults.AUTO_TIMETABLE_WEEKS,
        )
        val periodCount = SettingsBounds.periodCount(
            timetable?.periodCount ?: CourseSecDefaults.AUTO_TIMETABLE_PERIODS,
        )
        val timeText = timetable?.let { periodTimeText(it.id) }
        // 打开详情那一刻的周（路由优先），不得取保存那一刻的库当前周
        val contextWeek = WeekContext.resolve(
            routeWeek = weekOfContext,
            currentWeek = schedule?.let { settingsStore.currentWeek(it.id) } ?: 1,
        )

        // 编辑态：回填本组所有天
        if (isEdit) {
            val base = runCatching { timetableRepo.getCourse(courseId) }.getOrNull()
                ?.takeIf { it.deletedAt == null }
                ?: return CourseEditState(loading = false, isEdit = true)
            val siblings = runCatching {
                timetableRepo.getCourses(base.scheduleId).filter {
                    it.name == base.name &&
                        it.startPeriod == base.startPeriod &&
                        it.endPeriod == base.endPeriod &&
                        it.weekBits == base.weekBits
                }
            }.getOrDefault(emptyList())
            val days = siblings.map { it.dayOfWeek }.toSet().ifEmpty { setOf(base.dayOfWeek) }
            // D44：把「本组原始行：行 id → 天」拍成快照交给 state。
            // 保存时必须靠它定位旧行——用户一旦改名，按名字就再也找不到旧行（见 save() 注释）。
            val originRowDays = (siblings.ifEmpty { listOf(base) }).associate { it.id to it.dayOfWeek }
            return CourseEditMapper.toState(
                base = base.toRow(),
                siblingDays = days,
                semesterWeeks = semesterWeeks,
                periodCount = periodCount,
                periodTimeText = timeText,
                scope = Scope.resolve(scope, true),
                weekOfContext = contextWeek,
                isEdit = true,
                originRowDays = originRowDays,
                courseId = base.id,
            )
        }

        // 复制态：照抄外观与提醒，但**清空星期与节次**、周次也清（02 §3 参数 5d）
        if (isCopy) {
            val src = runCatching { timetableRepo.getCourse(sourceCourseId) }.getOrNull()
                ?.takeIf { it.deletedAt == null }
            val row = src?.toRow()
            return CourseEditState(
                loading = false,
                info = CourseInfoState(
                    name = row?.name.orEmpty(),
                    location = row?.location.orEmpty(),
                    teacher = row?.teacher.orEmpty(),
                ),
                whenState = CourseWhenState(
                    weekBits = 0L,
                    days = emptySet(),
                    startPeriod = 1,
                    endPeriod = 1,
                    periodCount = periodCount,
                    semesterWeeks = semesterWeeks,
                ),
                color = CourseColorState(colorKey = row?.colorKey),
                note = CourseNoteState(note = row?.note.orEmpty()),
                remind = CourseRemindState(
                    aheadIndex = row?.let { remindIndex(it.remindMode, it.remindAheadMin) } ?: 3,
                    vibrate = row?.remindVibrate ?: true,
                    ring = row?.remindRing ?: true,
                    afterStart = row?.afterStartPolicy ?: AFTER_START_VIBRATE,
                ),
                isEdit = false,
                isCopy = true,
                scope = Scope.ALL_WEEKS,
                weekOfContext = contextWeek,
                dirty = false,
                periodTimeText = timeText,
            )
        }

        // 新建：星期=系统今天、节次=第 1 节共 1 节、周次空集、颜色=上次用色（13 §4.2、§9 第 1/6/10 条）
        val lastColor = normalizeCourseColor(settingsStore.lastCourseColorKey())
        return CourseEditState(
            loading = false,
            info = CourseInfoState(),
            whenState = CourseWhenState(
                weekBits = 0L,
                days = setOf(LocalDate.now().dayOfWeek.value),
                startPeriod = 1,
                endPeriod = 1,
                periodCount = periodCount,
                semesterWeeks = semesterWeeks,
            ),
            color = CourseColorState(colorKey = lastColor),
            note = CourseNoteState(),
            remind = CourseRemindState(),
            isEdit = false,
            isCopy = false,
            scope = Scope.ALL_WEEKS,
            weekOfContext = contextWeek,
            dirty = false,
            periodTimeText = timeText,
        )
    }

    // ── 保存 ────────────────────────────────────────────────────────────────

    override suspend fun save(state: CourseEditState, force: Boolean): CourseSaveResult {
        val name = state.info.name.trim()
        if (name.isEmpty()) return CourseSaveResult.Failure("请填写课程名")
        val days = state.whenState.days.sorted()
        if (days.isEmpty()) return CourseSaveResult.Failure("请至少选择一个星期")
        if (!state.whenState.periodValid) {
            return CourseSaveResult.Failure(state.whenState.periodErrorText ?: "节次不合法")
        }
        val weekBits = WeekBits.truncate(state.whenState.weekBits, state.whenState.semesterWeeks)
        if (WeekBits.count(weekBits) == 0) return CourseSaveResult.Failure("请至少选择一周")

        // 没有课表时自动建一张（13 §5.9 第 4 步），避免外键失败被吞成「保存失败」
        val schedule = runCatching { timetableRepo.ensureWritableSchedule() }.getOrNull()
            ?: return CourseSaveResult.Failure("没找到可写入的课表")

        val existing = runCatching { timetableRepo.getCourses(schedule.id) }.getOrDefault(emptyList())

        // D44：编辑态的旧行**只能靠进页时记下的行 id 快照**定位，绝不能用用户刚输入的名字。
        //
        // 原实现是 `existing.filter { it.name == name }`，而 `name` 是用户改完的新名字、
        // `existing` 是库里的旧名字行 → 一改名就一个都匹配不到 → `oldByDay` 为空 →
        // 每行 `id = 0` 走新增（多出一门课），且下面的软删循环也是空（旧行留成僵尸行）。
        //
        // 现在：身份来自 `state.originRowDays`（行 id → 天，进页时由 `CourseEditMapper.toState`
        // 从本组兄弟行拍下快照，原项目 `groupRows: Map<Long, Int>` 同义）；若快照缺失
        // （历史状态 / 直接构造的 state），退化为「同课表内 id == state.courseId 的那一行」，
        // 仍不碰名字。两者都没有 → 确实没有旧行，按新增处理（如编辑目标已被删除）。
        //
        // **新建/复制态恒无旧行**（`editOldRows` 空）：原项目保存走 `isNew = !isEdit || idx > 0`，
        // 新建一律 insert；这里若拿「同名同节次同周次」的兄弟行来复用，新建一门与既存课
        // 完全同名的课就会**改写那门课**而不是新增。
        val originRowDays = state.originRowDays
        val editOldRows = if (!state.isEdit) {
            emptyList()
        } else {
            existing.filter { entity ->
                if (originRowDays.isNotEmpty()) {
                    originRowDays.containsKey(entity.id)
                } else {
                    entity.id == state.courseId
                }
            }
        }

        // 冲突检测：命中即返回，**此时不写库**
        if (!force) {
            val template = CourseRow(
                scheduleId = schedule.id,
                name = name,
                startPeriod = state.whenState.startPeriod,
                endPeriod = state.whenState.endPeriod,
                weekBits = weekBits,
            )
            val excludeIds = if (state.isEdit) {
                editOldRows.map { it.id }.toSet()
            } else {
                emptySet()
            }
            val hit = ConflictFinder.findForDays(
                template = template,
                days = days.toSet(),
                all = existing.map { it.toRow() },
                excludeIds = excludeIds,
            )
            if (hit != null) return CourseSaveResult.Conflict(hit.name)
        }

        val colorKey = resolveColor(state, schedule, existing)

        // 「仅本周」：位置三字段写例外表，主表位置**一个都不动**（13 §1.2 / 13 §5.9 第 7 步）
        val thisWeek = state.scope == Scope.THIS_WEEK
        if (thisWeek) {
            val anchor = editOldRows.minByOrNull { it.id }
            if (anchor != null) {
                // 只改非位置字段；dayOfWeek / startPeriod / endPeriod 留在主表原值不动
                val updated = anchor.copy(
                    location = state.info.location.trim().ifBlank { null },
                    teacher = state.info.teacher.trim().ifBlank { null },
                    colorKey = colorKey,
                    note = state.note.note.trim().ifBlank { null },
                    remindMode = remindModeOf(state.remind.remindMode),
                    remindAheadMin = state.remind.remindAheadMin,
                    remindVibrate = state.remind.vibrate,
                    remindRing = state.remind.ring,
                    afterStartPolicy = afterStartOf(state.remind.afterStart),
                )
                runCatching { timetableRepo.upsertCourse(updated) }
                val week = state.weekOfContext.coerceAtLeast(1)
                runCatching {
                    // 先读现状，再决定写什么（不盲目 upsert）。
                    //
                    // 决策逻辑抽在 `ThisWeekExceptionPlan` 里（纯函数、有单测），此处只负责取数与落库：
                    // - 该周已有 `skipped = true`（用户此前做过「仅本周删除」）→ **编辑即恢复**，
                    //   复用该行主键、把 skipped 翻成 false 并写新位置；
                    // - 该周已有位置例外（skipped = false）→ 整行覆盖成新位置（13 §6.2「已存在则覆盖」）；
                    // - 该周没有例外行 → 新建一条 skipped = false 的位置例外。
                    //
                    // 依据：13 §6.2 写入表（`skipped=false`）、03 §7.3（先查例外主键再整行写入，skipped 为假）、
                    //       12 §4.2（编辑与删除是两个独立动作，编辑不继承删除留下的状态）。
                    val existing = runCatching { configRepo.getException(anchor.id, week) }.getOrNull()
                    val plan = ThisWeekExceptionPlan.decide(
                        existing = ThisWeekExceptionPlan.classify(existing?.skipped, existing?.id),
                        existingId = existing?.id ?: 0L,
                    )
                    configRepo.upsertException(
                        CourseExceptionEntity(
                            // 复用旧行主键，避免唯一索引冲突（同课程同周只有一条例外，03 §4.2）
                            id = plan.reuseId,
                            courseId = anchor.id,
                            weekIndex = week,
                            dayOfWeek = days.first(),
                            startPeriod = state.whenState.startPeriod,
                            endPeriod = state.whenState.endPeriod,
                            skipped = plan.skipped,
                        ),
                    )
                }
                settingsStore.setLastCourseColorKey(colorKey)
                return CourseSaveResult.Success(firstCourseId = anchor.id, thisWeekSaved = true)
            }
            // 没有旧行可挂例外（新建时选了仅本周）→ 按全部周次落库，避免丢数据
        }

        // 常规保存：按天各写一行，编辑态复用原行 id（13 §5.9 第 7 步）
        //
        // D44：旧行 → 新天 的对应关系**只来自 `editOldRows`（进页时的行 id 快照）**，与课程名无关。
        // 三条规则与原项目 `CourseEditViewModel.save()` 的 `reuseId` 一致：
        //  ① 该天在旧行里已有同天行 → 复用它的 id（改备注/教室/老师只更新，**不新增**）；
        //  ② 该天没有同天旧行（用户把课挪了天，或加了新天）→ 认领一个还没被用掉的旧行 id 来复用，
        //     避免「挪一天 = 多一行 + 旧行变僵尸」；优先认领被编辑的那一门（原项目 `routeCourseId` 兜底）；
        //  ③ 旧行已被认领完 → 0，才是真正的新增。
        val oldByDay = editOldRows.associateBy { it.dayOfWeek }
        val unclaimed = editOldRows.map { it.id }.sorted().toMutableList()
        val reusedIds = mutableSetOf<Long>()
        val ids = mutableListOf<Long>()
        days.forEach { day ->
            val reuseId = oldByDay[day]?.id
                ?: unclaimed.firstOrNull { it == state.courseId }
                ?: unclaimed.firstOrNull()
                ?: 0L
            if (reuseId != 0L) {
                unclaimed.remove(reuseId)
                reusedIds += reuseId
            }
            val entity = CourseEntity(
                id = reuseId,
                scheduleId = schedule.id,
                name = name,
                location = state.info.location.trim().ifBlank { null },
                teacher = state.info.teacher.trim().ifBlank { null },
                dayOfWeek = day,
                startPeriod = state.whenState.startPeriod,
                endPeriod = state.whenState.endPeriod,
                weekBits = weekBits.toInt(),
                colorKey = colorKey,
                note = state.note.note.trim().ifBlank { null },
                remindMode = remindModeOf(state.remind.remindMode),
                remindAheadMin = state.remind.remindAheadMin,
                remindVibrate = state.remind.vibrate,
                remindRing = state.remind.ring,
                afterStartPolicy = afterStartOf(state.remind.afterStart),
            )
            val upsert = runCatching { timetableRepo.upsertCourse(entity) }
            if (upsert.isSuccess) {
                // Room 的 `@Upsert` 只在**真正 INSERT** 时返回新主键；命中已有行改走 UPDATE 时返回 **-1**。
                // 所以「复用旧 id」的那几行必须认 `reuseId` 为自己写成功的证据，
                // 否则整次编辑保存会被 `ids.isEmpty()` 误判成「保存失败，请重试」——
                // 此时库里其实已经改好了，用户却看到失败弹窗（实测踩到）。
                val savedId = if (reuseId != 0L) reuseId else upsert.getOrDefault(0L)
                if (savedId > 0L) ids += savedId
            }
        }
        if (ids.isEmpty()) return CourseSaveResult.Failure("保存失败，请重试")

        // 编辑态：没被本次复用的旧行（= 用户取消勾选的天 + 被挪走后多余的兄弟行）按 id 精确软删
        // （13 §5.9 第 8 步）。
        //
        // D44：判据必须是「这个 id 本次有没有被复用」，**不能**写成 `oldByDay.filterKeys { it !in days }`。
        // 后者在「把课从周一挪到周三」时会把刚改好的同一行再软删一遍（旧键 1 不在新 days 里，
        // 那行的 id 已被用来写周三了），结果是用户保存成功、课程却消失。
        if (state.isEdit) {
            val now = System.currentTimeMillis()
            oldByDay.values.filter { it.id !in reusedIds }.forEach {
                runCatching { timetableRepo.softDeleteCourse(it.id, now) }
            }
        }

        settingsStore.setLastCourseColorKey(colorKey)
        return CourseSaveResult.Success(firstCourseId = ids.first(), thisWeekSaved = false)
    }

    /** 随机档：课表内未删课程的颜色计数最小者，并列取固定顺序第一个（13 §5.9 第 6 步）。 */
    private suspend fun resolveColor(
        state: CourseEditState,
        schedule: ScheduleEntity,
        existing: List<CourseEntity>,
    ): String {
        val picked = state.color.colorKey
        if (picked != null) return normalizeCourseColor(picked)
        val counts = COURSE_COLORS.associateWith { key ->
            existing.count { normalizeCourseColor(it.colorKey) == key }
        }
        val min = counts.values.minOrNull() ?: 0
        return COURSE_COLORS.firstOrNull { counts[it] == min } ?: COLOR_BLUE
    }

    /** 删除：本页恒全部周次，即使从「仅本周」进入（13 §9 第 23 条）。 */
    override suspend fun deleteAllWeeks(state: CourseEditState): Boolean {
        val name = state.info.name.trim()
        if (name.isEmpty()) return false
        val schedule = resolveSchedule() ?: return false
        val rows = runCatching { timetableRepo.getCourses(schedule.id) }
            .getOrDefault(emptyList())
            .filter { it.name == name }
        if (rows.isEmpty()) return false
        val now = System.currentTimeMillis()
        var any = false
        rows.forEach {
            if (runCatching { timetableRepo.softDeleteCourse(it.id, now) }.isSuccess) any = true
        }
        return any
    }
}
