package com.workspace.timetable.system.backup

import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.CourseExceptionEntity
import com.workspace.timetable.data.db.entity.DeliverableEntity
import com.workspace.timetable.data.db.entity.HolidayEntity
import com.workspace.timetable.data.db.entity.PeriodEntity
import com.workspace.timetable.data.db.entity.PlanInstanceEntity
import com.workspace.timetable.data.db.entity.PlanRuleEntity
import com.workspace.timetable.data.db.entity.ProjectEntity
import com.workspace.timetable.data.db.entity.ProjectItemEntity
import com.workspace.timetable.data.db.entity.ScheduleEntity
import com.workspace.timetable.data.db.entity.SettingEntity
import com.workspace.timetable.data.db.entity.TimetableEntity
import com.workspace.timetable.data.db.entity.TodoEntity
import com.workspace.timetable.system.backup.BackupJson.arrayOf
import com.workspace.timetable.system.backup.BackupJson.boolOf
import com.workspace.timetable.system.backup.BackupJson.intOf
import com.workspace.timetable.system.backup.BackupJson.longOf
import com.workspace.timetable.system.backup.BackupJson.stringOf

/**
 * 四个分项的 JSON 编解码（51 §4.3 逐字段清单）。
 *
 * ============================================================================
 * 13 个归组键与 14 张表的映射（51 §4.1「文件内 JSON 键」）
 * ============================================================================
 * | 分项文件 | JSON 键 | 表 |
 * |---|---|---|
 * | `settings.json` | `settings` | `setting` |
 * | `timetables.json` | `timetables` / `schedules` / `courses` / `periods` / `holidays` / `courseExceptions` | 6 张 |
 * | `plans.json` | `rules` / `instances` | `plan_rule` / `plan_instance` |
 * | `todos.json` | `todos` / `projects` / `projectItems` / `deliverables` | 4 张 |
 *
 * ============================================================================
 * 三条逐字段口径
 * ============================================================================
 * 1. **不输出 null 字段**（51 §4.1）：所有 `String?` / `Int?` / `Long?` 用
 *    [BackupJson.writeOptionalString] 的有条件写法，null 时整条键不写。
 * 2. **输入越界回落默认值**（51 §4.1）：所有整数读出来都过一遍 `coerceIn`，
 *    枚举串不认识时回落默认（如 `freq` 未知→`DAILY`、`missingDayPolicy` 未知→`SKIP`）。
 * 3. **`afterStartPolicy` 空串按 `noRingAfterStart` 回退**（51 §8 老备份兼容）：
 *    - 课程与计划：旧值真 → `VIBRATE_ONLY`，假 → `CONTINUE`
 *    - 待办：一律 `VIBRATE_ONLY`
 * 4. **课程色归一化在写入侧做**（51 §3.1 第 3 步）：见 [BackupPayload.normalizeCourseColor]。
 */
object BackupPayload {

    // ══════════════════════════════════════════════════════ settings.json

    /** 序列化 `settings.json`：`{ settings: [ {key, value, updatedAt} ] }`。 */
    fun encodeSettings(items: List<SettingEntity>): String {
        val sb = StringBuilder(64 + items.size * 64)
        sb.append("{\"settings\":[")
        items.forEachIndexed { index, e ->
            if (index > 0) sb.append(',')
            sb.append('{')
            sb.append("\"key\":")
            BackupJson.writeString(sb, e.key)
            sb.append(",\"value\":")
            BackupJson.writeString(sb, e.value)
            sb.append(",\"updatedAt\":").append(e.updatedAt)
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    /** 解析 `settings.json`。 */
    fun decodeSettings(text: String): List<SettingEntity> {
        val root = BackupJson.JsonReader(text).readRootObject()
        return root.arrayOf("settings").mapNotNull { element ->
            val obj = element as? Map<*, *> ?: return@mapNotNull null
            val key = obj.stringOf("key") ?: return@mapNotNull null
            SettingEntity(
                key = key,
                value = obj.stringOf("value") ?: "",
                updatedAt = obj.longOf("updatedAt") ?: 0L,
            )
        }
    }

    // ══════════════════════════════════════════════════════ timetables.json

    /** 课程表分项的六段（51 §4.3 序列化形状）。 */
    data class TimetableSection(
        val timetables: List<TimetableEntity> = emptyList(),
        val schedules: List<ScheduleEntity> = emptyList(),
        val courses: List<CourseEntity> = emptyList(),
        val periods: List<PeriodEntity> = emptyList(),
        val holidays: List<HolidayEntity> = emptyList(),
        val courseExceptions: List<CourseExceptionEntity> = emptyList(),
    ) {
        val isEmpty: Boolean
            get() = timetables.isEmpty() && schedules.isEmpty() && courses.isEmpty() &&
                periods.isEmpty() && holidays.isEmpty() && courseExceptions.isEmpty()
    }

    fun encodeTimetables(section: TimetableSection): String {
        val sb = StringBuilder(256 + section.timetables.size * 128)
        sb.append('{')

        // timetables
        sb.append("\"timetables\":[")
        section.timetables.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(e.id)
            sb.append(",\"name\":")
            BackupJson.writeString(sb, e.name)
            sb.append(",\"isDefault\":").append(if (e.isDefault) "true" else "false")
            sb.append(",\"periodCount\":").append(e.periodCount)
            sb.append(",\"periodDurationMin\":").append(e.periodDurationMin)
            sb.append(",\"breakMin\":").append(e.breakMin)
            sb.append(",\"createdAt\":").append(e.createdAt)
            sb.append('}')
        }
        sb.append("],")

        // schedules
        sb.append("\"schedules\":[")
        section.schedules.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(e.id)
            sb.append(",\"name\":")
            BackupJson.writeString(sb, e.name)
            sb.append(",\"timetableId\":").append(e.timetableId)
            sb.append(",\"semesterWeeks\":").append(e.semesterWeeks)
            sb.append(",\"weekStartDay\":").append(e.weekStartDay)
            sb.append(",\"createdAt\":").append(e.createdAt)
            sb.append('}')
        }
        sb.append("],")

        // courses（**含软删行**，51 §4.3「备份包含软删行」）
        sb.append("\"courses\":[")
        section.courses.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(e.id)
            sb.append(",\"scheduleId\":").append(e.scheduleId)
            sb.append(",\"name\":")
            BackupJson.writeString(sb, e.name)
            appendOptString(sb, "location", e.location)
            appendOptString(sb, "teacher", e.teacher)
            sb.append(",\"dayOfWeek\":").append(e.dayOfWeek)
            sb.append(",\"startPeriod\":").append(e.startPeriod)
            sb.append(",\"endPeriod\":").append(e.endPeriod)
            sb.append(",\"weekBits\":").append(e.weekBits)
            sb.append(",\"colorKey\":")
            BackupJson.writeString(sb, e.colorKey)
            appendOptString(sb, "note", e.note)
            sb.append(",\"remindMode\":")
            BackupJson.writeString(sb, e.remindMode)
            sb.append(",\"remindAheadMin\":").append(e.remindAheadMin)
            sb.append(",\"noRingAfterStart\":").append(if (e.noRingAfterStart) "true" else "false")
            sb.append(",\"remindVibrate\":").append(if (e.remindVibrate) "true" else "false")
            sb.append(",\"remindRing\":").append(if (e.remindRing) "true" else "false")
            sb.append(",\"afterStartPolicy\":")
            BackupJson.writeString(sb, e.afterStartPolicy)
            appendOptLong(sb, "deletedAt", e.deletedAt)
            sb.append('}')
        }
        sb.append("],")

        // periods：**空列表时整段仍写空数组**（这一段没有「空分项不写」的语义，
        // 51 §8 说的是「老备份没有该段 → 视为空列表」，所以新备份总能写出该键）
        sb.append("\"periods\":[")
        section.periods.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(e.id)
            sb.append(",\"timetableId\":").append(e.timetableId)
            sb.append(",\"indexNum\":").append(e.indexNum)
            sb.append(",\"startTime\":")
            BackupJson.writeString(sb, e.startTime)
            sb.append(",\"endTime\":")
            BackupJson.writeString(sb, e.endTime)
            sb.append('}')
        }
        sb.append("],")

        // holidays
        sb.append("\"holidays\":[")
        section.holidays.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(e.id)
            sb.append(",\"timetableId\":").append(e.timetableId)
            sb.append(",\"date\":")
            BackupJson.writeString(sb, e.date)
            sb.append(",\"name\":")
            BackupJson.writeString(sb, e.name)
            sb.append(",\"createdAt\":").append(e.createdAt)
            sb.append('}')
        }
        sb.append("],")

        // courseExceptions
        sb.append("\"courseExceptions\":[")
        section.courseExceptions.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(e.id)
            sb.append(",\"courseId\":").append(e.courseId)
            sb.append(",\"weekIndex\":").append(e.weekIndex)
            sb.append(",\"dayOfWeek\":").append(e.dayOfWeek)
            sb.append(",\"startPeriod\":").append(e.startPeriod)
            sb.append(",\"endPeriod\":").append(e.endPeriod)
            sb.append(",\"skipped\":").append(if (e.skipped) "true" else "false")
            sb.append('}')
        }
        sb.append("]}")

        return sb.toString()
    }

    fun decodeTimetables(text: String): TimetableSection {
        val root = BackupJson.JsonReader(text).readRootObject()

        val timetables = root.arrayOf("timetables").mapNotNull { element ->
            val o = element as? Map<*, *> ?: return@mapNotNull null
            TimetableEntity(
                id = o.longOf("id") ?: 0L,
                name = o.stringOf("name") ?: "",
                isDefault = o.boolOf("isDefault") ?: false,
                // 越界回落默认（51 §4.1）：1..30，默认 13
                periodCount = (o.intOf("periodCount") ?: TimetableEntity.DEFAULT_PERIOD_COUNT)
                    .coerceIn(TimetableEntity.MIN_PERIOD_COUNT, TimetableEntity.MAX_PERIOD_COUNT),
                periodDurationMin = (o.intOf("periodDurationMin")
                    ?: TimetableEntity.DEFAULT_PERIOD_DURATION_MIN)
                    .coerceIn(
                        TimetableEntity.MIN_PERIOD_DURATION_MIN,
                        TimetableEntity.MAX_PERIOD_DURATION_MIN,
                    ),
                breakMin = (o.intOf("breakMin") ?: TimetableEntity.DEFAULT_BREAK_MIN)
                    .coerceIn(0, 120),
                createdAt = o.longOf("createdAt") ?: 0L,
            )
        }

        val schedules = root.arrayOf("schedules").mapNotNull { element ->
            val o = element as? Map<*, *> ?: return@mapNotNull null
            ScheduleEntity(
                id = o.longOf("id") ?: 0L,
                name = o.stringOf("name") ?: "",
                timetableId = o.longOf("timetableId") ?: 0L,
                semesterWeeks = (o.intOf("semesterWeeks") ?: 19).coerceIn(1, 30),
                // 1=周一 … 7=周日（03 §10.6 第 73 条）
                weekStartDay = (o.intOf("weekStartDay") ?: 1).coerceIn(1, 7),
                createdAt = o.longOf("createdAt") ?: 0L,
            )
        }

        val courses = root.arrayOf("courses").mapNotNull { element ->
            val o = element as? Map<*, *> ?: return@mapNotNull null
            val remindMode = o.stringOf("remindMode")?.takeIf { it in REMIND_MODES } ?: "NONE"
            CourseEntity(
                id = o.longOf("id") ?: 0L,
                scheduleId = o.longOf("scheduleId") ?: 0L,
                name = o.stringOf("name") ?: "",
                location = o.stringOf("location"),
                teacher = o.stringOf("teacher"),
                dayOfWeek = (o.intOf("dayOfWeek") ?: 1).coerceIn(1, 7),
                startPeriod = (o.intOf("startPeriod") ?: 1).coerceAtLeast(0),
                endPeriod = (o.intOf("endPeriod") ?: 1).coerceAtLeast(0),
                // 30 位上限（52 §4.1）；老备份可能超过，截到 30 位
                weekBits = (o.longOf("weekBits") ?: 0L).toInt() and FULL_WEEK_MASK,
                colorKey = normalizeCourseColor(o.stringOf("colorKey"), o.longOf("id") ?: 0L),
                note = o.stringOf("note"),
                remindMode = remindMode,
                remindAheadMin = (o.intOf("remindAheadMin") ?: 0).coerceAtLeast(0),
                noRingAfterStart = o.boolOf("noRingAfterStart") ?: false,
                remindVibrate = o.boolOf("remindVibrate") ?: true,
                remindRing = o.boolOf("remindRing") ?: true,
                // 空串 → 按 noRingAfterStart 回退（51 §8 老备份兼容）
                afterStartPolicy = resolveAfterStartPolicy(
                    raw = o.stringOf("afterStartPolicy"),
                    noRingAfterStart = o.boolOf("noRingAfterStart"),
                    defaultWhenTodo = null,
                ),
                deletedAt = o.longOf("deletedAt"),
            )
        }

        val periods = root.arrayOf("periods").mapNotNull { element ->
            val o = element as? Map<*, *> ?: return@mapNotNull null
            PeriodEntity(
                id = o.longOf("id") ?: 0L,
                timetableId = o.longOf("timetableId") ?: 0L,
                indexNum = (o.intOf("indexNum") ?: 1).coerceIn(1, 30),
                startTime = o.stringOf("startTime") ?: PeriodEntity.DEFAULT_FIRST_PERIOD_START,
                endTime = o.stringOf("endTime") ?: DEFAULT_PERIOD_END,
            )
        }

        val holidays = root.arrayOf("holidays").mapNotNull { element ->
            val o = element as? Map<*, *> ?: return@mapNotNull null
            HolidayEntity(
                id = o.longOf("id") ?: 0L,
                timetableId = o.longOf("timetableId") ?: 0L,
                date = o.stringOf("date") ?: "",
                name = o.stringOf("name") ?: "",
                createdAt = o.longOf("createdAt") ?: 0L,
            )
        }

        val exceptions = root.arrayOf("courseExceptions").mapNotNull { element ->
            val o = element as? Map<*, *> ?: return@mapNotNull null
            CourseExceptionEntity(
                id = o.longOf("id") ?: 0L,
                courseId = o.longOf("courseId") ?: 0L,
                weekIndex = (o.intOf("weekIndex") ?: 1).coerceIn(1, 30),
                dayOfWeek = (o.intOf("dayOfWeek") ?: 1).coerceIn(1, 7),
                startPeriod = (o.intOf("startPeriod") ?: 1).coerceAtLeast(0),
                endPeriod = (o.intOf("endPeriod") ?: 1).coerceAtLeast(0),
                skipped = o.boolOf("skipped") ?: false,
            )
        }

        return TimetableSection(
            timetables = timetables,
            schedules = schedules,
            courses = courses,
            periods = periods,
            holidays = holidays,
            courseExceptions = exceptions,
        )
    }

    // ═══════════════════════════════════════════════════════════ plans.json

    /** 重复计划分项（51 §4.3）：`{ rules: [...], instances: [...] }`。 */
    data class PlanSection(
        val rules: List<PlanRuleEntity> = emptyList(),
        val instances: List<PlanInstanceEntity> = emptyList(),
    ) {
        val isEmpty: Boolean get() = rules.isEmpty() && instances.isEmpty()
    }

    fun encodePlans(section: PlanSection): String {
        val sb = StringBuilder(128 + section.rules.size * 256)
        sb.append("{\"rules\":[")
        section.rules.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(e.id)
            sb.append(",\"title\":")
            BackupJson.writeString(sb, e.title)
            sb.append(",\"freq\":")
            BackupJson.writeString(sb, e.freq)
            sb.append(",\"interval\":").append(e.interval)
            sb.append(",\"byDay\":")
            BackupJson.writeString(sb, e.byDay)
            appendOptInt(sb, "monthDay", e.monthDay)
            appendOptInt(sb, "yearMonth", e.yearMonth)
            sb.append(",\"startDate\":")
            BackupJson.writeString(sb, e.startDate)
            appendOptString(sb, "endDate", e.endDate)
            sb.append(",\"startTime\":")
            BackupJson.writeString(sb, e.startTime)
            sb.append(",\"durationMin\":").append(e.durationMin)
            sb.append(",\"colorKey\":")
            BackupJson.writeString(sb, e.colorKey)
            sb.append(",\"missingDayPolicy\":")
            BackupJson.writeString(sb, e.missingDayPolicy)
            sb.append(",\"remindAheadMin\":").append(e.remindAheadMin)
            sb.append(",\"remindEnabled\":").append(if (e.remindEnabled) "true" else "false")
            sb.append(",\"noRingAfterStart\":").append(if (e.noRingAfterStart) "true" else "false")
            sb.append(",\"remindVibrate\":").append(if (e.remindVibrate) "true" else "false")
            sb.append(",\"remindRing\":").append(if (e.remindRing) "true" else "false")
            sb.append(",\"afterStartPolicy\":")
            BackupJson.writeString(sb, e.afterStartPolicy)
            appendOptString(sb, "location", e.location)
            appendOptString(sb, "note", e.note)
            appendOptString(sb, "seriesKey", e.seriesKey)
            appendOptString(sb, "previousEndDate", e.previousEndDate)
            sb.append(",\"generation\":").append(e.generation)
            sb.append(",\"createdAt\":").append(e.createdAt)
            sb.append('}')
        }
        sb.append("],\"instances\":[")
        section.instances.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(e.id)
            sb.append(",\"ruleId\":").append(e.ruleId)
            sb.append(",\"occurrenceDate\":")
            BackupJson.writeString(sb, e.occurrenceDate)
            sb.append(",\"occurrenceIndex\":").append(e.occurrenceIndex)
            appendOptString(sb, "overrideTitle", e.overrideTitle)
            appendOptString(sb, "overrideStart", e.overrideStart)
            appendOptString(sb, "overrideEnd", e.overrideEnd)
            sb.append(",\"status\":")
            BackupJson.writeString(sb, e.status)
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    fun decodePlans(text: String): PlanSection {
        val root = BackupJson.JsonReader(text).readRootObject()

        val rules = root.arrayOf("rules").mapNotNull { element ->
            val o = element as? Map<*, *> ?: return@mapNotNull null
            PlanRuleEntity(
                id = o.longOf("id") ?: 0L,
                title = o.stringOf("title") ?: "",
                // 五档公历，未知码回落 DAILY（51 §4.3 默认 DAILY；不做农历）
                freq = o.stringOf("freq")?.takeIf { it in FREQUENCIES } ?: "DAILY",
                interval = (o.intOf("interval") ?: 1).coerceIn(1, 99),
                byDay = o.stringOf("byDay") ?: "",
                monthDay = o.intOf("monthDay")?.coerceIn(1, 31),
                yearMonth = o.intOf("yearMonth")?.coerceIn(1, 12),
                startDate = o.stringOf("startDate") ?: "",
                endDate = o.stringOf("endDate"),
                startTime = o.stringOf("startTime") ?: "08:00",
                durationMin = (o.intOf("durationMin") ?: 60).coerceAtLeast(0),
                colorKey = CourseEntityColorKey.normalize(o.stringOf("colorKey")),
                // 未知串回落 SKIP（51 §4.3 默认 SKIP）
                missingDayPolicy = o.stringOf("missingDayPolicy")
                    ?.takeIf { it == "SKIP" || it == "LAST_DAY" } ?: "SKIP",
                remindAheadMin = o.intOf("remindAheadMin") ?: 10,
                remindEnabled = o.boolOf("remindEnabled") ?: true,
                noRingAfterStart = o.boolOf("noRingAfterStart") ?: false,
                remindVibrate = o.boolOf("remindVibrate") ?: true,
                remindRing = o.boolOf("remindRing") ?: true,
                afterStartPolicy = resolveAfterStartPolicy(
                    raw = o.stringOf("afterStartPolicy"),
                    noRingAfterStart = o.boolOf("noRingAfterStart"),
                    defaultWhenTodo = null,
                ),
                location = o.stringOf("location"),
                note = o.stringOf("note"),
                seriesKey = o.stringOf("seriesKey"),
                previousEndDate = o.stringOf("previousEndDate"),
                generation = (o.intOf("generation") ?: 1).coerceAtLeast(1),
                createdAt = o.longOf("createdAt") ?: 0L,
            )
        }

        val instances = root.arrayOf("instances").mapNotNull { element ->
            val o = element as? Map<*, *> ?: return@mapNotNull null
            PlanInstanceEntity(
                id = o.longOf("id") ?: 0L,
                ruleId = o.longOf("ruleId") ?: 0L,
                occurrenceDate = o.stringOf("occurrenceDate") ?: "",
                occurrenceIndex = o.intOf("occurrenceIndex") ?: 0,
                overrideTitle = o.stringOf("overrideTitle"),
                overrideStart = o.stringOf("overrideStart"),
                overrideEnd = o.stringOf("overrideEnd"),
                status = o.stringOf("status")?.takeIf { it in INSTANCE_STATUSES } ?: "NORMAL",
            )
        }

        return PlanSection(rules = rules, instances = instances)
    }

    // ═══════════════════════════════════════════════════════════ todos.json

    /** 待办分项（51 §4.3）：`{ todos, projects, projectItems, deliverables }`。 */
    data class TodoSection(
        val todos: List<TodoEntity> = emptyList(),
        val projects: List<ProjectEntity> = emptyList(),
        val projectItems: List<ProjectItemEntity> = emptyList(),
        val deliverables: List<DeliverableEntity> = emptyList(),
    ) {
        val isEmpty: Boolean
            get() = todos.isEmpty() && projects.isEmpty() &&
                projectItems.isEmpty() && deliverables.isEmpty()
    }

    fun encodeTodos(section: TodoSection): String {
        val sb = StringBuilder(256 + section.todos.size * 256)
        sb.append("{\"todos\":[")
        section.todos.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(e.id)
            sb.append(",\"title\":")
            BackupJson.writeString(sb, e.title)
            appendOptString(sb, "note", e.note)
            sb.append(",\"ownerDate\":")
            BackupJson.writeString(sb, e.ownerDate)
            appendOptString(sb, "startAt", e.startAt)
            appendOptString(sb, "endAt", e.endAt)
            sb.append(",\"done\":").append(if (e.done) "true" else "false")
            appendOptLong(sb, "doneAt", e.doneAt)
            appendOptString(sb, "place", e.place)
            appendOptLong(sb, "projectId", e.projectId)
            appendOptLong(sb, "planRuleId", e.planRuleId)
            sb.append(",\"remindMode\":")
            BackupJson.writeString(sb, e.remindMode)
            sb.append(",\"remindAheadMin\":").append(e.remindAheadMin)
            sb.append(",\"remindVibrate\":").append(if (e.remindVibrate) "true" else "false")
            sb.append(",\"remindRing\":").append(if (e.remindRing) "true" else "false")
            sb.append(",\"afterStartPolicy\":")
            BackupJson.writeString(sb, e.afterStartPolicy)
            appendOptLong(sb, "deletedAt", e.deletedAt)
            sb.append(",\"sortIndex\":").append(e.sortIndex)
            sb.append(",\"createdAt\":").append(e.createdAt)
            sb.append('}')
        }
        sb.append("],\"projects\":[")
        section.projects.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(e.id)
            sb.append(",\"name\":")
            BackupJson.writeString(sb, e.name)
            appendOptString(sb, "deadline", e.deadline)
            appendOptInt(sb, "manualProgress", e.manualProgress)
            sb.append(",\"autoProgressFromItems\":")
            sb.append(if (e.autoProgressFromItems) "true" else "false")
            appendOptLong(sb, "archivedAt", e.archivedAt)
            sb.append(",\"createdAt\":").append(e.createdAt)
            sb.append(",\"colorKey\":")
            BackupJson.writeString(sb, e.colorKey)
            sb.append('}')
        }
        sb.append("],\"projectItems\":[")
        section.projectItems.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"projectId\":").append(e.projectId)
            sb.append(",\"itemType\":")
            BackupJson.writeString(sb, e.itemType)
            sb.append(",\"itemId\":").append(e.itemId)
            sb.append(",\"createdAt\":").append(e.createdAt)
            sb.append('}')
        }
        sb.append("],\"deliverables\":[")
        section.deliverables.forEachIndexed { i, e ->
            if (i > 0) sb.append(',')
            sb.append('{')
            sb.append("\"id\":").append(e.id)
            sb.append(",\"ownerType\":")
            BackupJson.writeString(sb, e.ownerType)
            sb.append(",\"ownerId\":").append(e.ownerId)
            sb.append(",\"title\":")
            BackupJson.writeString(sb, e.title)
            appendOptString(sb, "kind", e.kind)
            sb.append(",\"done\":").append(if (e.done) "true" else "false")
            appendOptLong(sb, "doneAt", e.doneAt)
            sb.append(",\"createdAt\":").append(e.createdAt)
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    fun decodeTodos(text: String): TodoSection {
        val root = BackupJson.JsonReader(text).readRootObject()

        val todos = root.arrayOf("todos").mapNotNull { element ->
            val o = element as? Map<*, *> ?: return@mapNotNull null
            val projectId = o.longOf("projectId")
            val planRuleId = o.longOf("planRuleId")
            TodoEntity(
                id = o.longOf("id") ?: 0L,
                title = o.stringOf("title") ?: "",
                note = o.stringOf("note"),
                ownerDate = o.stringOf("ownerDate") ?: "",
                startAt = o.stringOf("startAt"),
                endAt = o.stringOf("endAt"),
                done = o.boolOf("done") ?: false,
                doneAt = o.longOf("doneAt"),
                place = o.stringOf("place"),
                // projectId 与 planRuleId 至多一个非空（03 §2.8）：备份若有冲突，保留 projectId
                projectId = if (projectId != null) projectId else {
                    if (planRuleId != null) null else null
                },
                planRuleId = if (projectId != null) null else planRuleId,
                remindMode = o.stringOf("remindMode")?.takeIf { it in REMIND_MODES } ?: "NONE",
                remindAheadMin = (o.intOf("remindAheadMin") ?: 0).coerceAtLeast(0),
                remindVibrate = o.boolOf("remindVibrate") ?: true,
                remindRing = o.boolOf("remindRing") ?: true,
                // 待办一律按「仅震动」补（51 §8 老备份兼容）
                afterStartPolicy = resolveAfterStartPolicy(
                    raw = o.stringOf("afterStartPolicy"),
                    noRingAfterStart = null,
                    defaultWhenTodo = "VIBRATE_ONLY",
                ),
                deletedAt = o.longOf("deletedAt"),
                sortIndex = o.intOf("sortIndex") ?: 0,
                createdAt = o.longOf("createdAt") ?: 0L,
            )
        }

        val projects = root.arrayOf("projects").mapNotNull { element ->
            val o = element as? Map<*, *> ?: return@mapNotNull null
            ProjectEntity(
                id = o.longOf("id") ?: 0L,
                name = o.stringOf("name") ?: "",
                deadline = o.stringOf("deadline"),
                manualProgress = o.intOf("manualProgress")
                    ?.coerceIn(ProjectEntity.MIN_MANUAL_PROGRESS, ProjectEntity.MAX_MANUAL_PROGRESS),
                autoProgressFromItems = o.boolOf("autoProgressFromItems") ?: true,
                archivedAt = o.longOf("archivedAt"),
                createdAt = o.longOf("createdAt") ?: 0L,
                // 老备份没有 colorKey → 落 slate，与旧版界面写死色一致（51 §8）
                colorKey = o.stringOf("colorKey")
                    ?.takeIf { it in PROJECT_COLOR_KEYS } ?: ProjectEntity.DEFAULT_COLOR_KEY,
            )
        }

        val items = root.arrayOf("projectItems").mapNotNull { element ->
            val o = element as? Map<*, *> ?: return@mapNotNull null
            ProjectItemEntity(
                projectId = o.longOf("projectId") ?: 0L,
                itemType = o.stringOf("itemType")?.takeIf { it in PROJECT_ITEM_TYPES } ?: "todo",
                itemId = o.longOf("itemId") ?: 0L,
                createdAt = o.longOf("createdAt") ?: 0L,
            )
        }

        val deliverables = root.arrayOf("deliverables").mapNotNull { element ->
            val o = element as? Map<*, *> ?: return@mapNotNull null
            DeliverableEntity(
                id = o.longOf("id") ?: 0L,
                ownerType = o.stringOf("ownerType")?.takeIf { it in DELIVERABLE_OWNER_TYPES } ?: "plan",
                ownerId = o.longOf("ownerId") ?: 0L,
                title = o.stringOf("title") ?: "",
                kind = o.stringOf("kind")?.takeIf { it in DELIVERABLE_KINDS },
                done = o.boolOf("done") ?: false,
                doneAt = o.longOf("doneAt"),
                createdAt = o.longOf("createdAt") ?: 0L,
            )
        }

        return TodoSection(
            todos = todos,
            projects = projects,
            projectItems = items,
            deliverables = deliverables,
        )
    }

    // ════════════════════════════════════════════════════════════ 共用口径

    /**
     * 课程色归一化（51 §3.1 第 3 步 / §8 老备份兼容）。
     *
     * 若色值不在七个内容色之内，**按课程 id 为种子**重新取一个内容色
     * （避免把历史遗留的灰色课程原样导出、恢复后灰块又回来）。
     *
     * 种子算法与 `Tokens.Color.contentKeyForSeed` 同源：`id % 7` 取固定色序中的一项。
     */
    fun normalizeCourseColor(raw: String?, seed: Long): String {
        val key = raw?.trim()?.lowercase()
        if (key != null && key in CONTENT_COLOR_KEYS) return key
        return CONTENT_COLOR_KEYS[(((seed % 7) + 7) % 7).toInt()]
    }

    /**
     * `afterStartPolicy` 的回退解析（51 §8）。
     *
     * @param raw 备份里的原文；空串或未知值触发回退
     * @param noRingAfterStart 旧布尔字段；课程与计划用它回退
     * @param defaultWhenTodo 非空时表示这是待办，一律用该值（`VIBRATE_ONLY`）
     */
    private fun resolveAfterStartPolicy(
        raw: String?,
        noRingAfterStart: Boolean?,
        defaultWhenTodo: String?,
    ): String {
        if (raw != null && raw in AFTER_START_POLICIES) return raw
        if (defaultWhenTodo != null) return defaultWhenTodo
        return when (noRingAfterStart) {
            true -> "VIBRATE_ONLY"
            false -> "CONTINUE"
            // 旧字段也缺失时按实体默认值
            null -> "VIBRATE_ONLY"
        }
    }

    // ──────────────────────────────────────────────────── 序列化小工具

    /** 有值才写 `,"name":"value"`；null 时整条省掉（51 §4.1 不输出 null 字段）。 */
    private fun appendOptString(sb: StringBuilder, name: String, value: String?) {
        if (value == null) return
        sb.append(",\"").append(name).append("\":")
        BackupJson.writeString(sb, value)
    }

    /** 有值才写 `,"name":123`。 */
    private fun appendOptInt(sb: StringBuilder, name: String, value: Int?) {
        if (value == null) return
        sb.append(",\"").append(name).append("\":").append(value)
    }

    /** 有值才写 `,"name":123`（Long）。 */
    private fun appendOptLong(sb: StringBuilder, name: String, value: Long?) {
        if (value == null) return
        sb.append(",\"").append(name).append("\":").append(value)
    }

    // ──────────────────────────────────────────────────────── 常量白名单

    /** 七个内容色（不含 slate，灰是完成态专用）。 */
    val CONTENT_COLOR_KEYS: List<String> =
        listOf("blue", "red", "orange", "purple", "green", "teal", "pink")

    /** 工程可用色：内容色 + slate（`ProjectEntity.NEW_PROJECT_COLOR_KEYS` 同源口径）。 */
    private val PROJECT_COLOR_KEYS: Set<String> = CONTENT_COLOR_KEYS.toSet() + "slate"

    private val FREQUENCIES: Set<String> =
        setOf("NONE", "DAILY", "WEEKLY", "MONTHLY", "YEARLY")

    private val INSTANCE_STATUSES: Set<String> =
        setOf("NORMAL", "SKIPPED", "RESCHEDULED", "TRUNCATED", "RESET", "FIRED")

    private val REMIND_MODES: Set<String> =
        setOf("NONE", "AT_START", "AHEAD", "CUSTOM")

    private val AFTER_START_POLICIES: Set<String> =
        setOf("CONTINUE", "VIBRATE_ONLY", "SILENT")

    private val PROJECT_ITEM_TYPES: Set<String> = setOf("todo", "plan", "deliverable")

    private val DELIVERABLE_OWNER_TYPES: Set<String> = setOf("plan", "project", "todo")

    private val DELIVERABLE_KINDS: Set<String> = setOf("START", "END")

    /** 30 位满掩码（52 §4.1「周次位掩码最大周数 30」）。 */
    private const val FULL_WEEK_MASK: Int = 0x3FFFFFFF

    /** 节次结束时间的默认值（与 `PeriodEntity` 的默认起时 08:00 + 45 分钟一致）。 */
    private const val DEFAULT_PERIOD_END: String = "08:45"
}

/** 计划色的白名单归一（与工程色口径分开：计划只允许七色，不含 slate）。 */
private object CourseEntityColorKey {
    fun normalize(raw: String?): String {
        val key = raw?.trim()?.lowercase()
        return if (key != null && key in BackupPayload.CONTENT_COLOR_KEYS) key else "blue"
    }
}
