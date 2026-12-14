package com.workspace.timetable.ui.nav

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 待处理深链地址的通道（02 §6「实现约束」第 4、5 条）。
 *
 * ## 为什么是「保留最后一个值」的 StateFlow 而不是只广播的 SharedFlow
 *
 * 冷启动时意图可能在页面开始收集**之前**就设进来了。用「只广播、不保留」的流会
 * 把它丢掉，表现为「通知点了没反应」。所以用保留最后一个值的 `StateFlow`。
 *
 * ## 消费方必须清空
 *
 * 跳转后必须 [consume] 清掉待处理地址。不清的话，用户返回后旋转屏幕或任何重组
 * 都会再跳一次（02 §6、§9 第 16 条）。
 *
 * ## 冷启动与热启动共用同一个通道
 *
 * 冷启动从 Activity 创建时拿到的意图里取、热启动走 `onNewIntent`。单顶启动模式下
 * 再次点通知**不会**重建界面，只写冷启动那一处会表现为「通知点了没反应」
 * （02 §9 第 17 条）。两条入口都往这里 [offerInput] 即可。
 *
 * 本对象不持有 Context，也不解析地址本身——解析归 [DeepLinks]，
 * Activity 只负责把 intent 的 data 字符串送进来。
 */
object DeepLinkBus {

    private val _pending = MutableStateFlow<String?>(null)

    /** 待处理地址的原始串（未解析）。消费方取到后应立刻 [consume]。 */
    val pending: StateFlow<String?> = _pending.asStateFlow()

    /**
     * Activity 侧投递一条地址（冷启动与热启动都走这里）。
     *
     * 只接受 `ACTION_VIEW` 的意图——MAIN 等其它动作即使带数据也不跳页（02 §6）。
     * 该过滤由调用方在送进来之前做好，这里不再判动作，避免两条判断标准漂移。
     */
    fun offerInput(dataString: String?) {
        val s = dataString?.trim().orEmpty()
        if (s.isEmpty()) return
        _pending.value = s
    }

    /**
     * 消费并清空。返回解析结果：解析失败时为 `null`，且**同样会清空**
     * ——否则一条畸形地址会一直挂在通道上反复尝试。
     *
     * ## 为什么在这里打 `DEEPLINK_RECEIVED`
     *
     * 深链接收是**无界面反馈**的链路：用户点通知进 App，若深链没生效，App 会正常打开
     * 但停在首页，用户会以为「点错了」，实际是深链丢了。装机验证时靠这一行日志区分
     * 「深链收到了但目标页不对」和「深链根本没进来」。
     *
     * 打点位置选 [consume] 而不是 [offerInput]，因为只有这里同时拿得到
     * **原始串**与**解析结果**：解析失败也会留下一行 `unparsed`，等于把「收到了但认不出」
     * 单独标出来，与「没收到」可区分（02 §6、§9 第 16 条）。
     */
    fun consume(): DeepLinkTarget? {
        val raw = _pending.value ?: return null
        _pending.value = null
        val target = DeepLinks.parse(raw)
        // tag 用字面量 "WorkSpace"，与 eng-a-core 的 5 条启动日志保持同一个 tag，
        // 装机验证时一条 logcat 过滤就能捞全 6 条。
        Log.i("WorkSpace", "DEEPLINK_RECEIVED ${target?.label ?: "unparsed"}")
        return target
    }

    /** 只清空不解析。跳转完成后无条件调一次，防止重组再跳。 */
    fun clear() {
        _pending.value = null
    }
}
