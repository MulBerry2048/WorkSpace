package com.workspace.timetable.domain.event

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 跨页事件总线（43 §6.5 / §8.3；对应原工程 `domain/event/EventBus.kt`）。
 *
 * 本工程目前只有一条跨页事件 [AppEvents.DATA_RESTORED]，见 [AppEvents] 的说明。
 *
 * ============================================================================
 * 四条必须写对的点
 * ============================================================================
 *
 * ### 1. 用 `StateFlow` 而不是 `SharedFlow(replay = 0)`
 *
 * 原工程用 `MutableSharedFlow(replay = 0)` 广播、再额外挂一个
 * `StateFlow<Long>` 版本号兜底，理由写在它的注释里：「`replay = 1` 会让新订阅者
 * 收到旧事件，重进页面又刷一次统计」。
 *
 * 少订阅者的场景在本工程更极端：待办页与用户页在**页签字栈被保存**时
 * ViewModel 仍然活着，而恢复发生在**另一个页签上**（数据管理页）。
 * 如果订阅者只是一个 `replay = 0` 的 `SharedFlow`：
 * - ViewModel 活着但收集器所在协程没跑起来（刚 `init`、或 tab 被保存后
 *   `viewModelScope` 暂停）→ 事件**直接丢**，回来页面是旧数据；
 * - 而若要靠 `replay = 1` 补，重新进页面又会拿到旧事件，白刷一次。
 *
 * `StateFlow` 把这两件对立的事一次解决：**订阅即得当前值**（不丢），
 * 且值带单调自增的 [DataRestoredEvent.seq]，订阅者记住自己处理到第几号就能
 * 去重（不重复刷）。这也是原工程「版本号自增」设计的本意——单调递增是为了让
 * 订阅者能区分「这次恢复」和「上次恢复」，本节把它推到唯一通道上。
 *
 * ### 2. 这里**不提供** `launch { }` / 自带协程作用域
 *
 * 总线只做「存最近一次 + 通知」。谁在什么作用域里收集是订阅方的事：
 * 页面用 `viewModelScope` / Compose 的 `LaunchedEffect`，
 * 提醒重排用 `App` 级的应用作用域（见 `system/reminder/ReminderBootstrap.kt`）。
 * 总线自带作用域会让「页面已经销毁而重排还在跑」这类问题难以定位。
 *
 * ### 3. 序号自增在锁内完成，发布与取号不可分开
 *
 * 恢复与清空可能来自不同线程（数据管理页的 IO 协程）；若先 `value + 1`
 * 再赋值，两次并发恢复会拿到同一个序号，订阅方的「去重」就会吃掉第二次刷新。
 * 因此 `synchronized` 把「取号 + 写状态」合成一个原子步骤。
 *
 * ### 4. 进程内单例，**不跨进程持久化**
 *
 * 事件表示的是「界面需要重查」这件事，进程重启后所有页面都会重新装载数据，
 * 补发旧事件只会产生一次多余的全量查询。所以序号从 0 起、初值 `null`。
 */
@Singleton
class EventBus @Inject constructor() {

    private val lock = Any()

    /**
     * 最近一次「数据已恢复」事件；`null` = 本进程内还没发生过。
     *
     * **故意不用 `replay = 1` 的 SharedFlow**：`StateFlow` 就是「保留最后一个值」
     * 的语义，且订阅即刻收到当前值，覆盖「订阅者晚到」。
     */
    private val _dataRestored = MutableStateFlow<DataRestoredEvent?>(null)

    /**
     * 「数据已恢复」事件流（保留最近一次，订阅即得当前值）。
     *
     * 订阅方约定（三处订阅者都照此实现）：
     * ```kotlin
     * var handledSeq = eventBus.dataRestored.value?.seq ?: 0L   // 见过的不再刷
     * eventBus.dataRestored.collect { event ->
     *     if (event == null || event.seq <= handledSeq) return@collect
     *     handledSeq = event.seq
     *     refresh()
     * }
     * ```
     */
    val dataRestored: StateFlow<DataRestoredEvent?> = _dataRestored.asStateFlow()

    /** 当前序号；`0` = 还没发生过（页面初始化时用它填「已处理到」）。 */
    val currentSeq: Long get() = _dataRestored.value?.seq ?: 0L

    /**
     * 发布「数据已恢复」。
     *
     * @param mode 见 [AppEvents.MODE_OVERWRITE] / [AppEvents.MODE_MERGE] / [AppEvents.MODE_CLEAR]
     * @param scopes 本次涉及的分项；清空全部数据传 [RestoreScopes.NONE]
     * @param atMillis 事件时刻（调用方传自己的时钟，便于单测固定时间）
     * @return 本次发布的事件（含分配到的序号）
     */
    fun fireDataRestored(
        mode: String,
        scopes: RestoreScopes = RestoreScopes.NONE,
        atMillis: Long = System.currentTimeMillis(),
    ): DataRestoredEvent = synchronized(lock) {
        val next = (_dataRestored.value?.seq ?: 0L) + 1L
        val event = DataRestoredEvent(seq = next, mode = mode, scopes = scopes, atMillis = atMillis)
        _dataRestored.value = event
        event
    }

    /**
     * 仅测试与诊断用：把总线恢复到「本进程内还没发生过」的初态。
     *
     * 生产代码**不得**调用——它会让已经在等刷新的页面丢掉那次刷新。
     */
    internal fun resetForTest() {
        synchronized(lock) { _dataRestored.value = null }
    }
}
