package com.workspace.timetable.ui.screens.todo

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.LocalContext
import com.workspace.timetable.data.settings.SettingsStore
import com.workspace.timetable.domain.event.DataRestoredEvent
import com.workspace.timetable.domain.event.EventBus
import com.workspace.timetable.domain.repository.PlanRepository
import com.workspace.timetable.domain.repository.ProjectRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.repository.TodoRepository
import com.workspace.timetable.ui.screens.todo.data.DaoTodoDataPort
import com.workspace.timetable.ui.screens.todo.data.TodoDataPort
import com.workspace.timetable.ui.screens.todo.data.TodoSystemHintProbe
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest

/**
 * 待办簇的三个**路由级入口**（方案 A：nav 层完全不感知 ViewModel）。
 *
 * ## 为什么有这一层
 *
 * `ui/nav/ScreenBindings.kt` 只应知道「路由 → 页面」。但 ViewModel 需要 [TodoDataPort]，
 * 端口需要 5 个 DAO + 事务句柄——那是 `di/` 的事。若让 nav 自己 new DAO，
 * 数据层依赖就倒灌进了导航层。
 *
 * ## 依赖怎么来（不需要 eng-a-core 改任何文件）
 *
 * 本文件用 `@EntryPoint` 从 Hilt 的 `SingletonComponent` 取 DAO 与 [TransactionRunner]，
 * 再在**本包内**组装 [DaoTodoDataPort]。这三样在 `di/DataModule` 里已有 `@Provides`，
 * 事务实现 `di/RoomTransactionRunner` 已 `@Binds` 到 [TransactionRunner]。
 *
 * → **因此页面直连真实数据库**，没有假数据、没有永久骨架。
 * → 若 eng-a-core 后续愿意加一行 `@Binds TodoDataPort -> DaoTodoDataPort`，
 *   本文件的 EntryPoint 可整体退化为 `hiltViewModel()`，页面代码不用改。
 *
 * ## 接线方式（给 eng-g-nav）
 *
 * ```kotlin
 * composable<TodoRoute> { entry ->
 *     val route = entry.toRoute<TodoRoute>()
 *     TodoRouteEntry(
 *         viewDate = route.viewDate,
 *         resetSignal = <底栏重击计数>,
 *         onNavigate = onNavigate,
 *     )
 * }
 *
 * composable<TodoEditRoute> { entry ->
 *     val route = entry.toRoute<TodoEditRoute>()
 *     TodoEditRouteEntry(
 *         todoId = route.todoId,
 *         mode = route.mode,
 *         defaultDate = route.defaultDate,
 *         ownerProjectId = route.ownerProjectId,
 *         onExit = { navController.popBackStack() },
 *     )
 * }
 *
 * composable<TodoSettingsRoute> { _ ->
 *     // from 声明不消费：此处刻意不读取
 *     TodoSettingsRouteEntry(onBack = { navController.popBackStack() })
 * }
 * ```
 */

/**
 * Hilt 入口点：只暴露本簇需要的**Repository 层**依赖。
 *
 * **不暴露任何 DAO、不暴露 AppDatabase**（`arch-check.ps1` 断言 A：
 * ui/ 不得 import `data.db.dao.*`）。事务边界在 Repository 实现内或 `di/RoomTransactionRunner`，
 * 不在 ui 层。
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface TodoDiEntryPoint {
    fun todoRepository(): TodoRepository
    fun planRepository(): PlanRepository
    fun projectRepository(): ProjectRepository
    fun settingsStore(): SettingsStore
    fun timetableRepository(): TimetableRepository

    /**
     * 「数据已恢复」事件总线（43 §6.5 L471）。
     *
     * 待办页是 `@EntryPoint` 装配、不是 `@HiltViewModel`，所以总线也走这里取；
     * `EventBus` 带 `@Inject constructor()` 且 `@Singleton`，Hilt 图里本来就有它。
     */
    fun eventBus(): EventBus
}

/** 从 Application 上下文组装端口（进程内缓存一份，避免每页各建一套）。 */
private object TodoPortHolder {

    @Volatile
    private var instance: TodoDataPort? = null

    /**
     * 「数据已恢复」事件流（43 §6.5 L471）。
     *
     * 与 [instance] 同样缓存：`EventBus` 本身是 Hilt 单例，
     * 这里缓存只是省一次 `EntryPointAccessors` 查找，**不改变单例语义**。
     */
    @Volatile
    private var eventFlow: kotlinx.coroutines.flow.StateFlow<DataRestoredEvent?>? = null

    fun of(context: Context): TodoDataPort =
        instance ?: synchronized(this) {
            instance ?: build(context).also { instance = it }
        }

    /** 取真实事件流；取不到时返回 null（页面退化为「只在进页时读一次」）。 */
    fun eventFlowOf(context: Context): kotlinx.coroutines.flow.StateFlow<DataRestoredEvent?>? =
        eventFlow ?: synchronized(this) {
            eventFlow ?: runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    TodoDiEntryPoint::class.java,
                ).eventBus().dataRestored
            }.getOrNull().also { eventFlow = it }
        }

    /**
     * 取课程表仓储（缺陷 D41 场景①）。
     *
     * 待办页议程里的「课程块」显示的是**课程名与节次**，取自 `course` 表。
     * 而 `TodoDataPort.getDayCourses` 是 suspend 快照，`TodoViewModel` 又常驻
     * 于 `NavBackStackEntry`（切页不重建、`init` 只跑一次），因此在课程表页
     * 改了课程名再回待办页，议程里仍是旧名（本轮实测确认）。
     *
     * 用 [timetableRepository] 的 `observeCourses`（Room 真 Flow）在路由层订阅，
     * 变化时驱动 `vm.reload()`——**不把 Flow 塞进 ViewModel**，因为
     * `TodoViewModel` / `TodoScreen` 正在被另一个代理改分割条，本轮谢绝冲突面。
     *
     * 取不到时返回 null（页面退化为原行为，不会崩）。
     */
    fun timetableRepoOf(context: Context): TimetableRepository? =
        timetableRepo ?: synchronized(this) {
            timetableRepo ?: runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    TodoDiEntryPoint::class.java,
                ).timetableRepository()
            }.getOrNull().also { timetableRepo = it }
        }

    @Volatile
    private var timetableRepo: TimetableRepository? = null


    private fun build(context: Context): TodoDataPort {
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            TodoDiEntryPoint::class.java,
        )
        return DaoTodoDataPort(
            todoRepository = entry.todoRepository(),
            planRepository = entry.planRepository(),
            projectRepository = entry.projectRepository(),
            settingsStore = entry.settingsStore(),
            timetableRepository = entry.timetableRepository(),
            // 系统事实探针：设置页权限行下方那行提示要靠它（50 §4.6）
            hintProbe = TodoSystemHintProbe(context.applicationContext),
        )
    }
}

/**
 * 待办页路由入口（主标签页）。
 *
 * @param viewDate 路由参数 3a。**空串 = 沿用会话记忆或今天**（三层来源第一层）
 * @param onNavigate 跳转出口（`TodoNavTarget` 由装配侧映射成真实路由）
 * @param resetSignal 底栏重击当前页签的计数：列表回顶 + 视图日期重置今天 + 分割比例保留
 * @param port 显式端口（预览 / 测试用）；null 时走 di 组装的真实端口
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Composable
fun TodoRouteEntry(
    viewDate: String,
    onNavigate: (Any) -> Unit,
    resetSignal: Int = 0,
    narrow: Boolean = false,
    fontScaleLarge: Boolean = false,
    port: TodoDataPort? = null,
) {
    val context = LocalContext.current
    val factory = remember(viewDate, port) {
        viewModelFactoryOf {
            TodoViewModel(
                port = port ?: TodoPortHolder.of(context),
                // 三层来源第一层：路由参数原样交给 ViewModel，由 TodoViewDate.resolve 解算
                routeViewDate = viewDate,
                // 「数据已恢复」订阅（43 §6.5 L471）：必须传真实总线，
                // 否则恢复后本页要等用户重进才更新。
                dataRestored = TodoPortHolder.eventFlowOf(context),
            )
        }
    }
    val vm: TodoViewModel = viewModel(factory = factory)

    // ── 缺陷 D41 场景①：课程表变更 → 议程里的课程块跟着变 ────────────────────
    //
    // 复现：课程表页改课程名 → 回待办页，议程里仍是旧名。
    //
    // 根因与 D27 同族，但发生在另一层：
    //  · `TodoDataPort.getDayCourses` 是 suspend **快照**（委托
    //    `TimetableRepository.coursesOnDate`，一次性读）；
    //  · `TodoViewModel` 活在 `NavBackStackEntry` 的 `ViewModelStore` 里，
    //    **切页不重建** ⟹ `init` 里那次 `reload()` 只跑一次；
    //  · 本页只订阅 `data.restored` 一条事件，课程表页改课程**不发**任何事件。
    //  三者叠加 ⟹ 除非用户手动切日期/勾待办（那些动作会 `reload()`），课程名永远停旧值。
    //
    // 修法（架构 A：真 Flow）：用 Room 的 `observeCourses`（**真数据库订阅**，
    // `TimetableDao.observeCourses` 是 `Flow<List<CourseEntity>>`）在**路由层**订阅，
    // 一变就驱动 `vm.reload()`。
    //
    // **为什么放在路由层而不是 ViewModel**：`TodoViewModel` / `TodoScreen` 此刻正被
    // 另一个代理改分割条（任务书红线），本轮不得改动这两个文件。`reload()` 是 public，
    // 路由层持有 `vm`，因此这里能完整达成同一效果且零冲突面。
    // 待分割条那批合并后，若愿意可把这十几行原样搬进 ViewModel（语义不变）。
    val timetableRepo = remember(context) { TodoPortHolder.timetableRepoOf(context) }
    LaunchedEffect(vm, timetableRepo) {
        val repo = timetableRepo ?: return@LaunchedEffect
        // 先取「当前要写的那张课表」（与 `coursesOnDate` 用的是同一个口径
        // `ensureWritableSchedule`，**不另抄换算逻辑**），再订阅它的课程。
        // 课程变化、课程表切换都会让这个 flow 重新发射。
        repo.observeSchedules()
            .flatMapLatest { schedules ->
                val scheduleId = schedules.minByOrNull { it.id }?.id
                if (scheduleId == null) {
                    kotlinx.coroutines.flow.flowOf(emptyList())
                } else {
                    repo.observeCourses(scheduleId)
                }
            }
            .collect {
                // 不跳过首次发射，理由同 `DataChangeSignals`（那边是 4 路 combine）。
                // 这里虽然只有一路，但 `observeSchedules.flatMapLatest(observeCourses)`
                // 在订阅时就会各发一次；跳过「一次」等于只吃掉其中一次，语义不清晰，
                // 不如全部照样 reload —— 代价是进页多读一次本地全表（毫秒级）。
                android.util.Log.i("TodoRouteEntry", "课程表变更 → reload 议程课程块")
                vm.reload()
            }
    }

    TodoScreen(
        viewModel = vm,
        onNavigate = onNavigate,
        resetSignal = resetSignal,
        narrow = narrow,
        fontScaleLarge = fontScaleLarge,
    )
}

/**
 * 待办编辑页路由入口。
 *
 * @param todoId 路由参数 11a。> 0 = 编辑态
 * @param mode 路由参数 11b（`create` / `edit`）；编辑态判定以 `todoId > 0` 为准
 * @param defaultDate 路由参数 11c。**空串或解析失败 = 今天**
 * @param ownerProjectId 路由参数 11d。新建时自动挂该工程
 */
@Composable
fun TodoEditRouteEntry(
    todoId: Long,
    mode: String,
    defaultDate: String,
    ownerProjectId: Long,
    onExit: () -> Unit,
    port: TodoDataPort? = null,
) {
    val context = LocalContext.current
    val params = remember(todoId, mode, defaultDate, ownerProjectId) {
        TodoEditParams(
            todoId = todoId,
            mode = mode,
            defaultDate = defaultDate,
            ownerProjectId = ownerProjectId,
        )
    }
    val factory = remember(params, port) {
        viewModelFactoryOf {
            TodoEditViewModel(
                port = port ?: TodoPortHolder.of(context),
                route = params,
            )
        }
    }
    val vm: TodoEditViewModel = viewModel(factory = factory)
    TodoEditScreen(viewModel = vm, onExit = onExit)
}

/**
 * 待办设置页路由入口。
 *
 * **路由参数 `from` 声明不消费**（02 §3 参数行 17a / 00 §8）：
 * 本入口因此不接收也不读取 `from`，三个入口的页面内容完全一致。
 */
@Composable
fun TodoSettingsRouteEntry(
    onBack: () -> Unit,
    onOpenSystemNotificationSettings: () -> Unit = {},
    port: TodoDataPort? = null,
) {
    val context = LocalContext.current
    val factory = remember(port) {
        viewModelFactoryOf {
            TodoSettingsViewModel(port = port ?: TodoPortHolder.of(context))
        }
    }
    val vm: TodoSettingsViewModel = viewModel(factory = factory)
    TodoSettingsScreen(
        viewModel = vm,
        onBack = onBack,
        onOpenSystemNotificationSettings = onOpenSystemNotificationSettings,
    )
}

/** 最小 ViewModel 工厂（单例作用于当前 NavBackStackEntry）。 */
private fun <T : ViewModel> viewModelFactoryOf(create: () -> T): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <VM : ViewModel> create(modelClass: Class<VM>): VM = create() as VM
    }

/**
 * 视图日期解算的**唯一对外入口**（三层来源：路由参数 → 会话记忆 → 今天，顺序不许反）。
 *
 * 供装配侧在进页面之前就要知道日期时使用（底栏角标口径、深链）。
 * 页面内部走 [TodoViewModel] 的同一条路径。
 */
fun resolveTodoViewDate(routeViewDate: String, today: LocalDate = LocalDate.now()): String =
    com.workspace.timetable.ui.screens.todo.logic.TodoViewDate.resolve(
        routeViewDate = routeViewDate,
        sessionMemory = TodoViewModel.sessionViewDate,
        today = com.workspace.timetable.ui.screens.todo.logic.TodoViewDate.format(today),
    )
