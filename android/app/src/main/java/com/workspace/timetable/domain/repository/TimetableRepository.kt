package com.workspace.timetable.domain.repository

import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.PeriodEntity
import com.workspace.timetable.data.db.entity.ScheduleEntity
import com.workspace.timetable.data.db.entity.TimetableEntity
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/**
 * 课表数据仓库抽象（domain 层只依赖本接口 + Entity，**不得**依赖 DAO 或 AppDatabase）。
 *
 * 依据 03 §6.1「课表 DAO」的 33 条语义逐条落地；事务边界依据 03 §7.1。
 *
 * 分层硬约束：本文件只 import `data.db.entity.*`，不 import `data.db.dao` / `AppDatabase`。
 * 实现放在 `domain/repository/impl/`，由 `di/DomainModule.kt` 绑定。
 */
interface TimetableRepository {

    // ───────────────────────────────────────────── 时间表

    /** 订阅全部时间表，创建时刻升序。（03 §6.1 第 1 行） */
    fun observeTimetables(): Flow<List<TimetableEntity>>

    /** 取单张时间表。（03 §6.1 第 3 行） */
    suspend fun getTimetable(id: Long): TimetableEntity?

    /** 数时间表总数。（03 §6.1 第 4 行） */
    suspend fun countTimetables(): Int

    /** 整行写入时间表（新建或覆盖）。**父表禁用 REPLACE**，否则级联删光子树。（03 §10.1 第 1 条） */
    suspend fun upsertTimetable(timetable: TimetableEntity): Long

    /** 取全部时间表快照（备份与列表用），无条数限制。（03 §6.1 第 7 行） */
    suspend fun getAllTimetablesSnapshot(): List<TimetableEntity>

    /**
     * 删除时间表（**必须原子**）。
     *
     * 03 §7.1「删时间表」三步包在一个事务里：改 `schedule.timetableId` 指向目标表 →
     * 若删的是默认表则把另一张提升为默认 → 最后删表。
     * 不包事务时进程被杀会留下指向已删表的课表，课表页直接空掉而数据还在库里。
     *
     * @param id 待删时间表
     * @param fallbackTimetableId 改指向的目标时间表（必须已存在）
     * @return 成功与否；目标表不存在或 id 相同返回 false
     */
    suspend fun deleteTimetableWithReassign(id: Long, fallbackTimetableId: Long): Boolean

    // ───────────────────────────────────────────── 课表

    /** 订阅全部课表，创建时刻升序。（03 §6.1 第 8 行） */
    fun observeSchedules(): Flow<List<ScheduleEntity>>

    /** 取单张课表。（03 §6.1 第 9 行） */
    suspend fun getSchedule(id: Long): ScheduleEntity?

    /** 取某时间表下的课表；无显式排序，调用方自取主键最小者。（03 §6.1 第 10 行） */
    suspend fun getSchedulesByTimetable(timetableId: Long): List<ScheduleEntity>

    /** 整行写入课表。（03 §6.1 第 11 行） */
    suspend fun upsertSchedule(schedule: ScheduleEntity): Long

    /** 取全部课表快照（备份用）。（03 §6.1 第 25 行） */
    suspend fun getAllSchedulesSnapshot(): List<ScheduleEntity>

    /**
     * 保证存在一张可写课表（03 §7.3 第 1 步，**导入与新建课程的前置**）。
     *
     * 全新安装时课表 id 为 0，不补建就插课程会外键失败并被页面吞成「保存失败，请重试」。
     * 顺序：没有时间表 → 建「默认时间表」（默认标记真、13 节 / 45 分钟 / 5 分钟课间）→
     * 建「我的课表」（19 周、每周起始日 1）→ 写 `app.currentTimetableId`。
     *
     * @return 可写课表（已存在则直接返回主键最小者）
     */
    suspend fun ensureWritableSchedule(): ScheduleEntity

    // ───────────────────────────────────────────── 课程

    /** 订阅某课表的课程（渲染用）：软删为空，星期升序再按起始节次升序。（03 §6.1 第 13 行） */
    fun observeCourses(scheduleId: Long): Flow<List<CourseEntity>>

    /** 取单门课程（含软删行，调用方自判 `deletedAt`）。（03 §6.1 第 14 行） */
    suspend fun getCourse(id: Long): CourseEntity?

    /** 取某课表的课程（导出 / 统计用）：软删为空。（03 §6.1 第 15 行） */
    suspend fun getCourses(scheduleId: Long): List<CourseEntity>

    /** 取某课表课程并**包含软删行**（备份 / 撤销窗口）。（03 §6.1 第 16 行） */
    suspend fun getCoursesIncludingDeleted(scheduleId: Long): List<CourseEntity>

    /** 整行写入课程。（03 §6.1 第 17 行） */
    suspend fun upsertCourse(course: CourseEntity): Long

    /** 批量整行写入课程（多天保存、CSV 导入、备份恢复）。（03 §6.1 第 18 行） */
    suspend fun upsertCourses(courses: List<CourseEntity>)

    /** 软删课程（写软删时刻，行仍在供 5 秒撤销）。（03 §6.1 第 19 行） */
    suspend fun softDeleteCourse(id: Long, deletedAt: Long)

    /** 恢复软删课程（清空软删时刻，主键不变）。（03 §6.1 第 20 行） */
    suspend fun restoreCourse(id: Long)

    /** 取全部课程快照（备份用，**含软删行**）。（03 §6.1 第 27 行） */
    suspend fun getAllCoursesSnapshot(): List<CourseEntity>

    /** 物理删除软删时刻早于截止时刻的课程，返回删除行数。（03 §6.1 第 23 行，宽限 60 秒） */
    suspend fun purgeSoftDeletedCourses(before: Long): Int

    /** 数某课表课程行数（软删为空口径，渲染与课程清单用）。（03 §6.1 补充） */
    suspend fun countCourses(scheduleId: Long): Int

    /**
     * **物理清空某课表的全部课程**（2026-12-19，教务「覆盖整表」导入用）。
     *
     * 与 [deleteAllCourses] 的区别：那个清全库所有课表的课，
     * 这个只清一张 —— 覆盖导入不能顺手把用户别的课表抹掉。
     *
     * ## 为什么是硬删而不是逐条软删
     *
     * 软删行会留着占主键，也会被 [getCoursesIncludingDeleted] 读出来；
     * 而判重规则 1 会**忽略软删行**，于是「清空」看起来成功、
     * 库里却堆着一批永远不参与判重的死行。下次覆盖又堆一批，越积越多。
     *
     * 用户已确认「覆盖时不保留手动改动」，所以这里就是**真的清空**。
     * 单周例外由外键级联一起删（覆盖语义下它们的归属课已经不存在了）。
     *
     * @return 被删除的课程行数
     */
    suspend fun deleteCoursesBySchedule(scheduleId: Long): Int

    /**
     * **新建一张课表**（2026-12-19，教务「新建课表导入」用）。
     *
     * 建两张表：timetable（时间表，沿用当前那张的节次配置）+ schedule（课表），
     * 并把 `app.currentTimetableId` 切到新的这张。
     *
     * ## 为什么沿用当前时间表的节次配置
     *
     * 节次时间是**学校作息**（第 1 节 08:00–08:45），不是每张课表各自的偏好。
     * 新建课表还在同一个学校，作息必然相同；照抄当前配置比另建一套默认值更贴近事实，
     * 也避免用户在两张课表间切换时看到两套不同的下课时间。
     *
     * ## 为什么周数要用参数传
     *
     * 教务抓回来后才知道「这一学期实际有多少周」。用默认 19 周会让教务说 20 周的
     * 那批课被裁掉一周。
     *
     * @param semesterWeeks 学期周数（教务侧实际出现的最大周次），会夹进 `1..30`
     * @return 新 schedule 的主键
     */
    suspend fun createTimetableWithSchedule(semesterWeeks: Int): Long

    /**
     * **拖拽调课落地**（`F-04` / `03 §7.1` 表格「拖拽改位置」那一行）。
     *
     * 六种组合（mode × scope）全部在**同一个事务**里写完：`03 §7.1` 明令
     * 「对调时两个块的修改在同一事务内提交，不允许只改了一个」——只写一个的后果是
     * 同一格两门课、另一格空着，而用户只看到「调课成功」。
     *
     * ### 每种组合写什么
     *
     * | mode | scope | 写法 |
     * |---|---|---|
     * | MOVE | THIS_WEEK | 被拖课写一条位置例外 |
     * | MOVE | ALL_WEEKS | 被拖课改主表位置 + 清它的全部例外 |
     * | COVER | THIS_WEEK | 被拖课写位置例外 + 目标课写「本周不上」例外 |
     * | COVER | ALL_WEEKS | 被拖课改主表位置 + 目标课软删 + 清被拖课全部例外 |
     * | SWAP | THIS_WEEK | 两门课各写一条位置例外 |
     * | SWAP | ALL_WEEKS | 两门课各改主表位置 + 清两者的全部例外 |
     *
     * ### 为什么「所有周」必须清例外
     * 不清的话，「改全部」之后某些周还留着旧位置的例外，切过去课块还在原地，
     * 用户会以为「改全部没生效」。原项目踩过这个坑（`T-02 §7 O5` 的反面）。
     *
     * ### 为什么只改 `covers` 那一门要软删而不是物理删
     * 覆盖是破坏性操作，必须留 5 秒撤销窗口（`F-04 §6`）；软删行仍在库里，
     * 撤销时 `restoreCourse` 清空 `deletedAt` 即可，主键不变、例外与提醒目标都不失效。
     *
     * @param plan 由 `CourseDragLanding.plan(...)` 组装好的完整计划
     * @return true = 写入成功；false = 计划引用的课程已不存在（被并发删除）
     */
    suspend fun applyReschedule(plan: com.workspace.timetable.domain.course.CourseDragLanding.Plan): Boolean

    /**
     * 撤销一次覆盖 / 对调（`F-04 §6`：只对 `needsUndo` 的落地给入口）。
     *
     * 四条「必须按原位置回滚」的规则（每一条都是原项目踩过的真实缺陷）：
     * 1. 被拖课要回到 `plan.fromDay / fromStart`，**不是**它当前在库里的位置
     *    （落库后库里存的已是要撤销到的位置，再读一遍等于什么都没做）；
     * 2. 「仅本周」必须删掉那三条例外，否则界面上看着撤销了、切走再切回来旧例外又生效；
     * 3. 「仅本周 + 覆盖」被覆盖的那门课写的是 `skipped = true` 例外，
     *    撤销要删例外，**不是** `restoreCourse`（那是软删恢复，对例外表毫无作用）；
     * 4. 「所有周 + 对调」另一门课要回到**它自己的原位**（= 被拖课的目标格），
     *    与被拖课用同一组坐标会导致一格里叠两门课、另一格无故变空。
     *
     * @param plan 当初落地用的那一份计划
     * @return true = 撤销成功
     */
    suspend fun undoReschedule(plan: com.workspace.timetable.domain.course.CourseDragLanding.Plan): Boolean

    /**
     * 取**某一天**实际要上的课（待办页「当天课程块」与课表页共用）。
     *
     * 这是「按日期取课」的唯一权威实现，调用方**不必**自己理解换算规则。
     *
     * ### 换算链（依据 03 §5.4 / 50 §6.1 / 15 号文档）
     * 1. `app.currentTimetableId` 取当前时间表；取不到则取 id 最小的一张 → 再取其下 id 最小的课表；
     * 2. 该课表的 `startDate`（键 `timetable.<timetableId>.startDate`）为锚点，
     *    按 `weekStartDay` 归一到当周首日，算出该日期是第几周；
     * 3. 该课表的 `semesterWeeks` 限制周次上界；周次位掩码不含该周 → 不算这天上；
     * 4. 课程 `dayOfWeek` 必须等于该日期的 ISO 星期（1 = 周一 … 7 = 周日）；
     * 5. 单周例外优先：该周被标记「不上」→ 该课程这天不上；否则用例外的星期与节次替换主表，
     *    例外改到别的星期 → 这天不上；
     * 6. 软删行（`deletedAt` 非空）一律排除。
     *
     * ### 三条边界（宁可多显示，不静默丢失）
     * - **开学日未设置**（`startDate` 缺失）：不判周次，凡星期命中即算当天上（50 §6.1 同口径）；
     * - 周次算出小于 1（日期早于开学日）：按第 1 周处理（03 §5.4「负数按第 1 周」）；
     * - `semesterWeeks ≤ 0`：不限制周次上界。
     *
     * @param date 目标日期（本地时区语义，不含时分）
     * @return 当天要上的课，按「起始节次升序、再按课程名升序」；无课返回空表
     */
    suspend fun coursesOnDate(date: LocalDate): List<CourseEntity>

    // ───────────────────────────────────────────── 节次

    /** 订阅某时间表的节次，按节次号升序。（03 §6.9） */
    fun observePeriods(timetableId: Long): Flow<List<PeriodEntity>>

    /** 取某时间表全部节次，按节次号升序。（03 §6.9） */
    suspend fun getPeriods(timetableId: Long): List<PeriodEntity>

    /**
     * 整份覆盖某时间表的节次（**03 §7.2「保存节次」的固定时序**）。
     *
     * 校验合法性 → 清空该时间表全部 period → 按节次号重编号后批量写入 →
     * 若节数变化则更新 `timetable.periodCount`。
     *
     * 03 §4.2 第 8 条不变量：`periodCount` 必须等于该时间表 period 行数。
     *
     * @return 写入的节数
     */
    suspend fun replacePeriods(timetableId: Long, periods: List<PeriodEntity>): Int
}
