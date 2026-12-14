package com.workspace.timetable.ui.screens.todo

import android.content.Context
import androidx.compose.runtime.Composable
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
