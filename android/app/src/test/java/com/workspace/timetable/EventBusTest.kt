package com.workspace.timetable

import com.workspace.timetable.domain.event.AppEvents
import com.workspace.timetable.domain.event.DataRestoredEvent
import com.workspace.timetable.domain.event.EventBus
import com.workspace.timetable.domain.event.RestoreScopes
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 「数据已恢复」事件总线的断言（43 §6.5 / §8.3）。
 *
 * **本文件最要紧的一条是「晚订阅者能拿到最近一次事件」**——它正是这次修复的
 * 核心设计点：待办页与用户页在后台时发生了恢复，回来必须刷新。
 * 那条断言若退化（例如有人把 `StateFlow` 改回 `MutableSharedFlow(replay = 0)`），
 * 行为会变成「后台恢复后回来页面不刷新」，**比不修更糟**（用户以为恢复了、界面是旧的）。
 *
 * 方法名一律 ASCII：Windows + GBK 下中文反引号方法名会让 JUnit5 装载失败
 * （详见 `AppInfoVersionTest` 的类注释）。
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EventBusTest {

    // ══════════════════════════════ 晚订阅者（本次设计的关键）

    @Test
    @DisplayName("晚订阅者能拿到最近一次事件：先 fire、后 collect，仍然收到")
    fun lateSubscriber_receivesLatestEvent() = runTest {
        val bus = EventBus()
        // 先发生恢复——此刻没有任何订阅者（对应「用户停在数据管理页、待办页不在收集」）
        val fired = bus.fireDataRestored(
            mode = AppEvents.MODE_OVERWRITE,
            scopes = RestoreScopes(settings = true, timetables = true, plans = true, todos = true),
            atMillis = 1_000L,
        )

        // 订阅者晚到（对应「用户切回待办页，ViewModel 的收集协程此刻才跑起来」）
        val received: DataRestoredEvent = bus.dataRestored.first { it != null }!!
        assertEquals(fired.seq, received.seq, "晚订阅者必须收到同一个序号的事件")
        assertEquals(AppEvents.MODE_OVERWRITE, received.mode)
        assertTrue(received.scopes.todos, "分项快照必须一起带过来")
    }

    @Test
    @DisplayName("晚订阅者拿到的是「最近一次」，不是最早那一次")
    fun lateSubscriber_receivesNewestNotOldest() = runTest {
        val bus = EventBus()
        bus.fireDataRestored(mode = AppEvents.MODE_OVERWRITE, atMillis = 1L)
        val newest = bus.fireDataRestored(mode = AppEvents.MODE_CLEAR, atMillis = 2L)

        val received = bus.dataRestored.first { it != null }!!
        assertEquals(newest.seq, received.seq)
        assertEquals(AppEvents.MODE_CLEAR, received.mode)
        assertTrue(received.isClear, "clear 模式必须可被订阅方识别（43 §5.66）")
    }

    @Test
    @DisplayName("从没发生过恢复时，订阅者拿到 null（不会伪造一次刷新）")
    fun neverFired_emitsNull() = runTest {
        val bus = EventBus()
        assertNull(bus.dataRestored.value, "初值必须是 null")
        assertEquals(0L, bus.currentSeq, "序号从 0 起，0 = 还没发生过")
        assertNull(bus.dataRestored.first())
    }

    // ══════════════════════════════ 序号

    @Test
    @DisplayName("序号单调递增，每次恢复 +1")
    fun seq_isMonotonic() = runTest {
        val bus = EventBus()
        val a = bus.fireDataRestored(mode = AppEvents.MODE_OVERWRITE)
        val b = bus.fireDataRestored(mode = AppEvents.MODE_MERGE)
        val c = bus.fireDataRestored(mode = AppEvents.MODE_CLEAR)
        assertEquals(1L, a.seq)
        assertEquals(2L, b.seq)
        assertEquals(3L, c.seq)
        assertEquals(3L, bus.currentSeq, "currentSeq 必须等于最近一次的序号")
    }

    @Test
    @DisplayName("同一序号重复可见，订阅方靠 seq 去重（订阅时收到 + 真发射收到 = 只刷一次）")
    fun duplicateObservation_isDedupedBySeq() = runTest {
        val bus = EventBus()
        bus.fireDataRestored(mode = AppEvents.MODE_OVERWRITE, atMillis = 1L)

        // 模拟订阅方的真实写法：进页时把当前序号记为已处理，再开始收集
        var handled = bus.dataRestored.value?.seq ?: 0L
        val refreshCount = intArrayOf(0)
        val job = launch(UnconfinedTestDispatcher(testScheduler)) {
            bus.dataRestored.collect { event ->
                if (event == null || event.seq <= handled) return@collect
                handled = event.seq
                refreshCount[0]++
            }
        }
        // 此刻采集到的是「订阅时的那一次」——序号已被记为已处理，不应触发刷新
        assertEquals(0, refreshCount[0], "刚订阅不该白刷一次")

        // 再来一次真正的恢复 → 恰好刷一次
        bus.fireDataRestored(mode = AppEvents.MODE_OVERWRITE, atMillis = 2L)
        assertEquals(1, refreshCount[0], "一次恢复只能触发一次刷新")

        job.cancel()
    }

    @Test
    @DisplayName("多个订阅者各自都能收到同一次恢复")
    fun multipleSubscribers_allReceive() = runTest {
        val bus = EventBus()
        val a = launch(UnconfinedTestDispatcher(testScheduler)) { bus.dataRestored.take(2).toList() }
        val b = launch(UnconfinedTestDispatcher(testScheduler)) { bus.dataRestored.take(2).toList() }

        // take(2) 的第一个元素是初值 null
        bus.fireDataRestored(mode = AppEvents.MODE_CLEAR, atMillis = 7L)

        a.join()
        b.join()
        assertEquals(7L, bus.dataRestored.value?.atMillis, "两个订阅者都不该改变总线状态")
    }

    // ══════════════════════════════ 载荷

    @Test
    @DisplayName("清空全部数据：四分项均为假（43 §5.66）")
    fun clearEvent_hasNoScopes() = runTest {
        val bus = EventBus()
        val event = bus.fireDataRestored(mode = AppEvents.MODE_CLEAR, scopes = RestoreScopes.NONE)
        assertTrue(event.isClear)
        assertTrue(event.scopes.isEmpty, "清空全部数据时四分项必须均为假")
        assertFalse(event.scopes.settings)
        assertFalse(event.scopes.timetables)
        assertFalse(event.scopes.plans)
        assertFalse(event.scopes.todos)
    }

    @Test
    @DisplayName("合并模式保留在载荷里，订阅方可据此区分文案/日志")
    fun mergeMode_isCarried() = runTest {
        val bus = EventBus()
        val event = bus.fireDataRestored(mode = AppEvents.MODE_MERGE)
        assertEquals(AppEvents.MODE_MERGE, event.mode)
        assertFalse(event.isClear)
    }

    @Test
    @DisplayName("事件名与三种模式常量与规格一致")
    fun constants_matchSpec() {
        assertEquals("data.restored", AppEvents.DATA_RESTORED)
        assertEquals("overwrite", AppEvents.MODE_OVERWRITE)
        assertEquals("merge", AppEvents.MODE_MERGE)
        assertEquals("clear", AppEvents.MODE_CLEAR)
    }

    @Test
    @DisplayName("开始时刻与模式一起被保存，便于日志排查")
    fun atMillis_isPreserved() = runTest {
        val bus = EventBus()
        val event = bus.fireDataRestored(mode = AppEvents.MODE_OVERWRITE, atMillis = 123_456L)
        assertEquals(123_456L, event.atMillis)
        assertNotNull(bus.dataRestored.value)
    }
}
