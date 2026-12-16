package com.workspace.timetable.ui.nav

import android.content.Context
import com.workspace.timetable.domain.repository.ProjectRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.repository.TodoRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOf

/**
 * **跨页数据变更信号**（缺陷 D41）。
 *
 * ## 这个文件解决什么
 *
 * 新工程把「跨页联动」寄望于 Room 的 `Flow` 自动失效（`domain/event/AppEvents.kt`
 * 的 KDoc 明确论证过）。**论证部分成立**：底栏角标走的是真 Flow。但**大部分页面的
 * 数据装载不是 Flow**，而是「suspend 读一次 + 自己的内存快照」：
 *
 * | 页面 | 数据 | 刷新靠什么 | 别处改动后 |
 * |---|---|---|---|
 * | 待办页 | `TodoDataPort.getDayCourses`（suspend） | `TodoViewModel` 常驻，只在 `init`/事件/本页写操作时 `reload()` | 课程表页改课程名 → **不刷新** |
 * | 计划页 | `PlanData` 进程内快照 | `version`（只被 `PlanData` 写路径自增）+ 进页重读 | 待办页勾待办 → 停留本页时**不刷新** |
 * | 工程详情 | 同上 | `LaunchedEffect(projectId, version)` | 同上 |
 *
 * 三者是同一个病：**变更发生在别的页、而且是绕过本页写路径的写**。
 *
 * ## 为什么用「信号流」而不是补 26 条事件
 *
 * 原项目用 `AppEvents` 的 26 条细粒度事件（`TODO_ITEM_TOGGLED` / `COURSE_ITEM_SAVED` …），
 * 每个页面各订阅自己关心的那几条。新工程只保留了 `data.restored` 一条。
 *
 * 补齐 26 条要改**每个写库点**（漏一个就静默失效），且事件名与页面的对应关系会随
 * 页面重构而腐化。这里改用一条**粗粒度但原因无关**的信号：
 *
 * > 「这几张表的行变了」⟹ 所有读快照的页面重读一次。
 *
 * 它不区分「谁改的、改了哪一行」，因此**不存在漏接某个写点**的问题——Room 自己知道
 * 表变了。代价是粒度粗（一次改动可能让两个页面各重读一次本地全表，毫秒级）。
 * 用户已裁决待办页走「真 Flow」，本类就是那条 Flow 的装配处；计划页/工程详情
 * 因为读的是进程内快照，无法用 Flow 直接替换，故复用同一条信号驱动重读。
 *
 * ## 信号覆盖哪些表
 *
 * | 源 | 覆盖的变更 |
 * |---|---|
 * | `TodoRepository.observeAllTodos` | 待办增删改、勾选、软删（工程进度的分子分母） |
 * | `ProjectRepository.observeAllItems` | 待办/计划被加入或移出工程（关联变化） |
 * | `ProjectRepository.observeAllProjects` | 工程增删改名 |
 * | `TimetableRepository.observeCourses(scheduleId)` | 课程名/节次/地点改动（待办页议程的课程块） |
 *
 * **不含** `deliverable`：交付物变化目前只影响工程详情页自身与用户页统计，
 * 而工程详情页自己走 `PlanData` 写路径会 `version++`。若日后发现跨页交付物不刷新，
 * 在这里加一条源即可（`DeliverableDao` 已有 `observeByOwner`）。
 */
object DataChangeSignals {

    /**
     * 合并后的「别处改了数据」信号流。
     *
     * 发射值的语义：**只要发射就代表「可能变了」，接收方不解读值**。
     * 用 `Unit` 而不是携带快照，是为了让接收方无法误用（避免有人拿它当数据源渲染）。
     *
     * **不要加 `distinctUntilChanged()`**：`Unit` 连续相同的值会被它全部吞掉，
     * 于是只有第一次发射能到达接收方，后续所有变更都静默丢失（本轮实测踩到：
     * 加了之后页面再也不刷新，日志一条不出）。
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun of(context: Context): Flow<Unit>? = runCatching {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            DataChangeEntryPoint::class.java,
        )
        val todoRepo = entry.todoRepository()
        val projectRepo = entry.projectRepository()
        val timetableRepo = entry.timetableRepository()

        // 课程：与 `coursesOnDate` 同一口径取「当前课表」（id 最小者），
        // 不另抄换算逻辑；课表切换时 flatMapLatest 会重新订阅。
        val courseSignal: Flow<Unit> = timetableRepo.observeSchedules()
            .flatMapLatest { schedules ->
                val scheduleId = schedules.minByOrNull { it.id }?.id
                if (scheduleId == null) {
                    flowOf(emptyList<Any>())
                } else {
                    timetableRepo.observeCourses(scheduleId)
                }
            }
            .map { Unit }

        combine(
            todoRepo.observeAllTodos().map { Unit },
            projectRepo.observeAllItems().map { Unit },
            projectRepo.observeAllProjects().map { Unit },
            courseSignal,
        ) { _, _, _, _ -> Unit }
    }.getOrNull()

    /** 只暴露仓储层（`arch-check.ps1` 断言 A：`ui/` 不得 import `data.db.dao.*`）。 */
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface DataChangeEntryPoint {
        fun todoRepository(): TodoRepository
        fun projectRepository(): ProjectRepository
        fun timetableRepository(): TimetableRepository
    }
}
