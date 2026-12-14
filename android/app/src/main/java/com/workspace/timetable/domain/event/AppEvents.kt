package com.workspace.timetable.domain.event

/**
 * 跨页事件名与载荷常量（43 §6.5 / §8.3）。
 *
 * ## 为什么只有一条事件
 *
 * 43 §6.5 的「恢复后须刷新的界面」只要求 **一条** 跨页事件：`data.restored`。
 * 其余跨页联动（勾一条待办要刷新底栏角标、切课表要刷新待办）在本工程里
 * 走的是「数据库查询流自动失效」这条路（Room 的 `Flow` 查询在表被写后重新发射），
 * 不需要事件总线。为一条事件保留一个通用 `SharedFlow` 通道会让后来者
 * 误以为「发个事件就能刷新」，反而把查询流这条更可靠的路绕开。
 *
 * 所以本对象只登记这一条，**不做通用总线**。
 *
 * ## 载荷字段口径（43 §5.66 / L566）
 *
 * | 字段 | 取值 | 依据 |
 * |---|---|---|
 * | [PAYLOAD_MODE] | [MODE_OVERWRITE] / [MODE_MERGE] / [MODE_CLEAR] | 恢复走前两者、清空全部数据走 `clear` |
 * | 四个分项 | [RestoreScopes] | 清空全部数据时**四分项均为假** |
 *
 * 事件名与取值都写成常量而不是散在调用点：43 §6.5 是规格原文，
 * 拼错一个字母的后果不是编译错误，而是「订阅了但永远收不到」。
 */
object AppEvents {

    /** 「数据已恢复」事件名（43 §6.5 / 原工程 `AppEvents.DATA_RESTORED`）。 */
    const val DATA_RESTORED: String = "data.restored"

    /** 恢复模式：覆盖（备份中的分项整段替换本地）。 */
    const val MODE_OVERWRITE: String = "overwrite"

    /** 恢复模式：合并（只补本地没有的条目）。 */
    const val MODE_MERGE: String = "merge"

    /** 清空全部数据（43 §5.66：**与恢复走同一条事件**，模式标记为 `clear`）。 */
    const val MODE_CLEAR: String = "clear"

    /** 载荷键名：模式。 */
    const val PAYLOAD_MODE: String = "mode"

    /** 载荷键名：单调递增序号（与 [DataRestoredEvent.seq] 同值）。 */
    const val PAYLOAD_SEQ: String = "seq"
}

/**
 * 「数据已恢复」事件的分项快照（43 §5.66「四分项均为假」）。
 *
 * **不放 `Set<BackupScope>`**：`BackupScope` 定义在 `system/backup/`，
 * 而本文件在 `domain/`。domain 引 system 会把依赖方向倒过来
 * （`system/backup` 已经要引本文件来发事件），于是成环。
 * 四个布尔就是规格里那张表要的全部信息，不引入第二个类型世界。
 */
data class RestoreScopes(
    val settings: Boolean = false,
    val timetables: Boolean = false,
    val plans: Boolean = false,
    val todos: Boolean = false,
) {
    /** 一个分项都没有（清空全部数据时用）。 */
    val isEmpty: Boolean get() = !settings && !timetables && !plans && !todos

    companion object {
        /** 四分项均为假（43 §5.66 清空全部数据）。 */
        val NONE: RestoreScopes = RestoreScopes()
    }
}

/**
 * 「数据已恢复」事件载荷（不可变，可安全地被多个订阅者共享）。
 *
 * ## 为什么带 [seq] 而不是只有内容
 *
 * 订阅者都用 [EventBus.dataRestored] 这个 `StateFlow` 收事件：
 * 它会在**订阅的那一刻立刻给一次当前值**——这正是「后台恢复后回来页面必须刷新」
 * 的保证（订阅者晚到也能拿到最近一次恢复）。代价是同一个事件可能被同一个订阅者
 * 看到两次（订阅时的一次 + 真发射的一次）。有了单调自增的 [seq]，
 * 订阅者只需记住「我处理到第几号」，就既不漏也不重复刷新。
 *
 * 原工程用「`StateFlow<Long>` 版本号 + `SharedFlow` 事件」两条通道解决同一件事；
 * 本工程把版本号与载荷合并成一个 `StateFlow<DataRestoredEvent?>`，
 * 只留一条通道——少一条通道就少一处「两条通道不同步」的可能。
 *
 * @param seq 单调递增序号，从 1 起；`0` 只用于「还没发生过」的初值（初值是 `null`）。
 * @param mode [AppEvents.MODE_OVERWRITE] / [AppEvents.MODE_MERGE] / [AppEvents.MODE_CLEAR]
 * @param scopes 本次恢复涉及的分项；清空全部数据时为 [RestoreScopes.NONE]
 * @param atMillis 事件生成时刻（epoch 毫秒），只用于日志与排查
 */
data class DataRestoredEvent(
    val seq: Long,
    val mode: String,
    val scopes: RestoreScopes = RestoreScopes.NONE,
    val atMillis: Long = 0L,
) {
    /** 是否由「清空全部数据」触发（43 §5.66）。 */
    val isClear: Boolean get() = mode == AppEvents.MODE_CLEAR
}
