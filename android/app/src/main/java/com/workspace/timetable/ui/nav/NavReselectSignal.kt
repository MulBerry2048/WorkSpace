package com.workspace.timetable.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * 「再点当前页签 → 该页回顶」的信号通道（02 §2.4）。
 *
 * ## 为什么用计数器而不是布尔开关
 *
 * 判定用「进页时已消费到哪」的计数器比对，**不是布尔开关**——连续点两次要回顶
 * 两次；布尔翻回再翻过去中间若没有重组就会丢事件（02 §2.4）。
 *
 * 用法：页面侧记住上次消费到的 [count]，与当前值比对；不相等就执行回顶并更新自己
 * 的已消费值。
 *
 * ## 四个页签点已选中时的行为（02 §2.4）
 *
 * | 页签 | 行为 |
 * |---|---|
 * | 课程表 | 内容滚回顶部；**周次与日期不重置** |
 * | 计划 | 上区与下区两个列表**各自**滚回顶部 |
 * | 待办 | 时间轴滚回最左；**视图日期重置为今天**；左右分割比例保留不动 |
 * | 用户 | 页面滚回顶部；不重置任何数据 |
 *
 * 各页签的具体回顶动作由页面自己实现，本类只负责「发了几次信号」。
 */
@Stable
class NavReselectSignal {

    /** 信号计数器。页面侧与自己的已消费值比对。 */
    var count by mutableIntStateOf(0)
        private set

    /** 发一次「回顶」信号。点已选中的页签时调用。 */
    fun fire() {
        count++
    }
}

/** 记住一个 [NavReselectSignal] 实例。 */
@Composable
fun rememberNavReselectSignal(): NavReselectSignal = remember { NavReselectSignal() }
