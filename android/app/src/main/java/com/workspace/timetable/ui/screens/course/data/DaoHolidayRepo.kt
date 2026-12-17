package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.data.db.entity.HolidayEntity
import com.workspace.timetable.ui.screens.course.HolidayListData
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.state.HolidayListState
import com.workspace.timetable.ui.screens.course.state.HolidayRowUi

/**
 * 16 第二部分：节假日列表页的**真库实现**（`HolidayListRoute` → 节假日）。
 *
 * 节假日是**时间表维度**的数据（`holiday.timetableId`），不是课程维度 ——
 * 换课表（schedule）不影响节假日，换时间表才影响。
 *
 * 路由参数 `year` **声明保留但不消费**：日历初始年月恒为今天所在年月（16 §1.1）。
 *
 * ## D60：从骨架轮填实
 *
 * 此前三个方法全是骨架（注释「【第 2 轮要读】」「【本轮】no-op」）：
 * 读恒返回空列表 → 页面永远显示「还没有设置节假日」；
 * 新增恒返回「数据层尚未接入」；删除恒 false。
 * 语义对齐 `FakeHolidayRepo`（那一份是完整实现）。
 */
class DaoHolidayRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), HolidayListData {

    /**
     * 当前节假日所属的时间表 id。
     *
     * 归属维度是**时间表**：先看当前课表（schedule）指向哪个时间表；
     * 没有课表时退回「库里的第一张时间表」；再没有就是 0（真的什么都没有）。
     *
     * 为什么不直接用单例设置里存的 timetableId：`SettingsStore` 记录的是「当前课表」，
     * 而节假日的归属要跟着课表 → 时间表的映射走；两者在「用户切过课表」后会分叉。
     */
    private suspend fun currentTimetableId(): Long {
        val schedule = runCatching { timetableRepo.ensureWritableSchedule() }.getOrNull()
        if (schedule != null) return schedule.timetableId
        return runCatching { timetableRepo.getAllTimetablesSnapshot() }
            .getOrNull()
            ?.firstOrNull()
            ?.id
            ?: 0L
    }

    /**
     * 读节假日（按年份分组由 State 层做）。
     *
     * 只取当前时间表下的行，按 `date` 升序。
     */
    override suspend fun load(): HolidayListState {
        val timetableId = currentTimetableId()
        // 一张时间表都没有：是真的空态，不是错误
        if (timetableId == 0L) {
            return HolidayListState(loading = false, loadFailed = false)
        }

        val all = try {
            configRepo.getAllHolidaysSnapshot()
        } catch (t: Throwable) {
            // CancellationException 必须继续抛出，否则会吞掉协程取消
            if (t is kotlinx.coroutines.CancellationException) throw t
            // 真异常 → 错误态（页面要给重试路径），不能静默降级成空态
            return HolidayListState(loading = false, loadFailed = true)
        }

        val rows = all
            .filter { it.timetableId == timetableId }
            // 按日期升序：State 层按年份分组时依赖这个顺序（16 §1）
            .sortedBy { it.date }
            .map { HolidayRowUi(id = it.id, date = it.date, name = it.name) }

        return HolidayListState(loading = false, loadFailed = false, rows = rows)
    }

    /**
     * 新增一条节假日。
     *
     * 返回值语义是「null = 成功，非空 = 失败原因」（接口定义）。
     * 三种失败要分开给不同文案（16 §9 第 6 条）：
     * 名称为空 / 达到上限 / 日期重复。
     */
    override suspend fun add(date: String, name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return "请填写名称"

        val timetableId = currentTimetableId()
        if (timetableId == 0L) return "没找到可写入的时间表"

        return try {
            // 上限 30 天（16 §1.2）。用常量而不是写死 30 —— 上限只有一处定义。
            if (configRepo.countHolidays(timetableId) >= CourseSecDefaults.HOLIDAY_MAX) {
                return "最多登记 ${CourseSecDefaults.HOLIDAY_MAX} 天节假日"
            }
            // 同一时间表同一日期只允许一条（16 §1.2）。
            // 这里先查一次是为了**给用户一句人话**；库里还有唯一索引兜底，
            // 双保险：并发两次写入时前一句可能都通过，最终由索引拦下。
            if (configRepo.getHolidayDates(timetableId).contains(date)) {
                return "该日期已在节假日列表中"
            }

            val ok = configRepo.addHoliday(
                HolidayEntity(
                    timetableId = timetableId,
                    date = date,
                    name = trimmed.take(CourseSecDefaults.HOLIDAY_NAME_MAX),
                    createdAt = System.currentTimeMillis(),
                ),
            )
            // `addHoliday` 返回 false = 被唯一索引拦下（并发场景），同样算「已存在」
            if (ok) null else "该日期已在节假日列表中"
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            "写库失败，请稍后重试"
        }
    }

    /**
     * 删除一条节假日（**物理删除，无撤销**，16 §9 第 4 条）。
     *
     * 删完再查一次确认真的没了：`deleteHoliday` 没有返回值，
     * 直接 `return true` 会在「行本来就不存在」时也报成功。
     */
    override suspend fun delete(id: Long): Boolean {
        return try {
            configRepo.deleteHoliday(id)
            configRepo.getAllHolidaysSnapshot().none { it.id == id }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            false
        }
    }
}
