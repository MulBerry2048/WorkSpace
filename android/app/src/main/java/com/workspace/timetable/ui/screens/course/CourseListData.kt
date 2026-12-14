package com.workspace.timetable.ui.screens.course

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.model.HolidayRow
import com.workspace.timetable.ui.screens.course.model.normalizeCourseColor
import com.workspace.timetable.ui.screens.course.state.CourseListState
import com.workspace.timetable.ui.screens.course.state.CourseRowUi
import com.workspace.timetable.ui.screens.course.state.HolidayListState
import com.workspace.timetable.ui.screens.course.state.HolidayRowUi
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * 16 第一部分：课程清单页契约。
 *
 * 删除恒为**全部周次软删**（写 `course.deletedAt`），撤销只清该字段（16 §9 第 4 条）。
 */
interface CourseListData {

    /** `weekDay` > 0 时预置星期筛选；0 = 不筛（16 §9 第 3 条已修正为真实消费）。 */
    suspend fun load(weekDay: Int): CourseListState

    suspend fun deleteAllWeeks(courseId: Long): Boolean

    suspend fun undoDelete(courseId: Long): Boolean
}

/**
 * 16 第二部分：节假日页契约。
 *
 * `year` 参数**声明保留但不消费**：日历初始年月恒为今天所在年月（16 §1.1）。
 * 新增按「时间表 + 日期」去重；删除为物理删除，无撤销。
 */
interface HolidayListData {

    suspend fun load(): HolidayListState

    /** 返回 null 表示成功，否则返回错误文案（重复 / 达上限 / 写库失败要分开，16 §9 第 6 条）。 */
    suspend fun add(date: String, name: String): String?

    suspend fun delete(id: Long): Boolean
}

// ─────────────────────────────────────────────────────────────────────────────
// FAKE-DATA：默认实现。
// ─────────────────────────────────────────────────────────────────────────────

/**
 * **假数据**：仅用于 Compose 预览与离线断言。
 *
 * 生产装配走 `dao.data.DaoCourseSecRepo`（由 `CourseSecRepoHolder.of(context)` 提供），
 * **不得**在 `ui/nav` 与任何生产路径引用本类。
 */
class FakeCourseListRepo : CourseListData {

    companion object {
        /** 假数据的机器可判标记（`grep IS_FAKE` 即可清点）。 */
        const val IS_FAKE = true
    }

    private val store get() = CourseSecFakeStore
    private var undoId: Long? = null

    override suspend fun load(weekDay: Int): CourseListState {
        val schedule = store.currentSchedule()
            ?: return CourseListState(loading = false, loadFailed = false)
        val rows = store.visibleCourses(schedule.id).map { row ->
            CourseRowUi(
                id = row.id,
                name = row.name,
                // 读路径上把非七色值归一到七色之一，保证色条永远不是灰（16 §6.1）
                colorKey = normalizeCourseColor(row.colorKey),
                location = row.location,
                teacher = row.teacher,
                dayOfWeek = row.dayOfWeek,
                startPeriod = row.startPeriod,
                endPeriod = row.endPeriod,
            )
        }
        return CourseListState(
            loading = false,
            loadFailed = false,
            all = rows,
            // weekDay 是真实消费的参数：1~7 预置筛选，其余（含 0、负数、越界）不筛
            filterDay = if (weekDay in 1..7) weekDay else 0,
        )
    }

    override suspend fun deleteAllWeeks(courseId: Long): Boolean {
        val row = store.courses.firstOrNull { it.id == courseId && !it.isDeleted } ?: return false
        val idx = store.courses.indexOf(row)
        store.courses[idx] = row.copy(deletedAt = System.currentTimeMillis())
        undoId = courseId
        return true
    }

    override suspend fun undoDelete(courseId: Long): Boolean {
        val row = store.courses.firstOrNull { it.id == courseId && it.isDeleted } ?: return false
        val idx = store.courses.indexOf(row)
        // 撤销只清标记，行与 id 不变（16 §9 第 4 条）
        store.courses[idx] = row.copy(deletedAt = null)
        if (undoId == courseId) undoId = null
        return true
    }
}

/**
 * **假数据**：仅用于 Compose 预览与离线断言。生产装配走 `DaoCourseSecRepo`。
 */
class FakeHolidayRepo : HolidayListData {

    companion object {
        /** 假数据的机器可判标记（`grep IS_FAKE` 即可清点）。 */
        const val IS_FAKE = true
    }

    private val store get() = CourseSecFakeStore

    override suspend fun load(): HolidayListState {
        // 假期归属维度是「时间表」，不是课表（16 §9 第 4 条）
        val timetableId = store.currentSchedule()?.let { schedule ->
            store.timetables.firstOrNull { it.id == schedule.timetableId }?.id
        } ?: store.timetables.firstOrNull()?.id ?: 0L

        val rows = store.holidays
            .filter { it.timetableId == timetableId }
            .sortedBy { it.date }
            .map { HolidayRowUi(id = it.id, date = it.date, name = it.name) }
        return HolidayListState(loading = false, loadFailed = false, rows = rows)
    }

    override suspend fun add(date: String, name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return "请填写名称"
        val timetableId = store.currentSchedule()?.let { schedule ->
            store.timetables.firstOrNull { it.id == schedule.timetableId }?.id
        } ?: return "没找到可写入的时间表"

        val existing = store.holidays.filter { it.timetableId == timetableId }
        // 上限 30 天（16 §1.2）
        if (existing.size >= CourseSecDefaults.HOLIDAY_MAX) return "最多登记 30 天节假日"
        // 同一时间表同一日期只允许一条
        if (existing.any { it.date == date }) return "该日期已在节假日列表中"

        val nextId = (store.holidays.maxOfOrNull { it.id } ?: 0L) + 1L
        store.holidays += HolidayRow(
            id = nextId,
            timetableId = timetableId,
            date = date,
            name = trimmed.take(CourseSecDefaults.HOLIDAY_NAME_MAX),
            createdAt = System.currentTimeMillis(),
        )
        return null
    }

    override suspend fun delete(id: Long): Boolean {
        val row = store.holidays.firstOrNull { it.id == id } ?: return false
        store.holidays.remove(row)
        return store.holidays.none { it.id == id }
    }
}

/** 今天所在年月（节假日日历初始年月恒为今天，`year` 参数不消费）。 */
fun todayYearMonth(): Pair<Int, Int> {
    val cal = Calendar.getInstance()
    return cal.get(Calendar.YEAR) to (cal.get(Calendar.MONTH) + 1)
}

/** `yyyy-MM-dd` 格式化。 */
fun formatDate(year: Int, month: Int, day: Int): String =
    SimpleDateFormat("yyyy-MM-dd", Locale.US).let {
        val cal = Calendar.getInstance()
        cal.set(year, month - 1, day)
        it.format(cal.time)
    }

/** 今天是否为该日期。 */
fun isToday(date: String): Boolean =
    date == SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().time)

@Composable
fun rememberCourseListData(data: CourseListData? = null): CourseListData {
    val context = androidx.compose.ui.platform.LocalContext.current
    return data ?: remember(context) {
        com.workspace.timetable.ui.screens.course.data.CourseSecRepos.of(context).courseList
    }
}

@Composable
fun rememberHolidayListData(data: HolidayListData? = null): HolidayListData {
    val context = androidx.compose.ui.platform.LocalContext.current
    return data ?: remember(context) {
        com.workspace.timetable.ui.screens.course.data.CourseSecRepos.of(context).holiday
    }
}
