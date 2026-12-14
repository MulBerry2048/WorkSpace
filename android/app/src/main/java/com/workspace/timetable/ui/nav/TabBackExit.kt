package com.workspace.timetable.ui.nav

/**
 * 主标签页连按返回退出的计时器（02 §5.4）。
 *
 * ## 规格
 *
 * | 项 | 值 |
 * |---|---|
 * | 计时窗口 | 2000 ms |
 * | 计时起点 | 第一次按下返回键的时刻 |
 * | 计时粒度 | **按页签独立计时** |
 * | 重置条件 | ① 页签一变立即归零；② 第二次按下若已超出窗口，不退出，重新开始计时 |
 *
 * ## 为什么必须按页签独立
 *
 * 计时跨页签共享时，在课表页按一次、2 秒内切到待办页再按一次会直接退出应用，
 * 而用户在待办页其实只按了一次（02 §9 第 13 条）。
 *
 * ## 为什么不能写成布尔开关
 *
 * 布尔翻回再翻过去，中间若没有重组就会丢事件。这里用「时刻比对」而不是
 * 「标志位翻转」。
 *
 * 本类是纯逻辑，不碰 UI、不碰 Context，便于脱离设备断言。
 */
class TabBackExit(private val windowMs: Long = WINDOW_MS) {

    /** 上一次「第一次按下」所属的页签。 */
    private var lastTab: String? = null

    /** 上一次「第一次按下」的时刻。 */
    private var lastAtMs: Long = Long.MIN_VALUE

    /**
     * 记录一次页签根上的返回键。
     *
     * @param coarseTab 当前页签的稳定标识（四个主标签页各一个）。
     * @param nowMs 当前时刻（毫秒）。
     * @return `true` = 应当退出（把任务移到后台，**不销毁界面**）；
     *   `false` = 只出「再滑动一次即可退出」提示条。
     */
    fun onBack(coarseTab: String, nowMs: Long): Boolean {
        // 页签一变立即归零：这是「按页签独立计时」的实现。
        if (coarseTab != lastTab) {
            lastTab = coarseTab
            lastAtMs = nowMs
            return false
        }
        val elapsed = nowMs - lastAtMs
        // 窗口内第二次 → 退出。
        if (elapsed in 0..windowMs) {
            // 退出后把计时清掉，免得用户切回来时被当成「第二次」。
            lastTab = null
            lastAtMs = Long.MIN_VALUE
            return true
        }
        // 超窗 → 不退出，重新开始计时并再出一次提示。
        lastAtMs = nowMs
        return false
    }

    /** 外部强制归零（例如页签切换事件到达时主动调一次）。 */
    fun reset() {
        lastTab = null
        lastAtMs = Long.MIN_VALUE
    }

    companion object {
        /** 02 §5.4：2000 ms。 */
        const val WINDOW_MS: Long = 2000L

        /** 第一次按下时的提示文案，**逐字**照抄，含「滑动」二字（02 §5.4）。 */
        const val EXIT_HINT: String = "再滑动一次即可退出"
    }
}
