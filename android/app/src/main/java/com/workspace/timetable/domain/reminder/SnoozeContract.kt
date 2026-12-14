package com.workspace.timetable.domain.reminder

/**
 * 延后（snooze）链路的**纯逻辑契约**（无 Android 依赖，可在纯 JVM 上端到端断言）。
 *
 * ### 为什么需要这个对象
 * 延后链路是「用户点延后 → N 分钟后重发同一条通知」，它的**载荷要经过两次 Intent 往返**：
 * ```
 * 发通知(7 项) → SnoozePayload → PendingIntent extras → ReminderSnoozeReceiver 还原 → 再发通知
 * ```
 * 每一段都可能丢字段或降级错误，而**后果全是静默的**：
 * - `routeUri` 丢了 → 用户延后后点通知**又没反应**（第一次已被降级兜住，这次连错都没有）
 * - `channelId` 丢了 → 发给不存在的渠道，Android **直接丢弃通知**，用户完全收不到
 * - `ring` / `vibrate` 丢了 → 延后后不响不震，用户以为延后功能坏了
 *
 * 因此把「该保留什么、该怎么降级」写成可断言的契约，而不是靠读代码确认。
 *
 * 依据：50 §3.3（延后两步：排程不写注册表 / 到点重发）、50 §4.4（外观一致）、
 * 50 §4.1（延后 5/10/15/30，默认 15，最小 1 分钟）。
 */
object SnoozeContract {

    /** 延后载荷的 7 项（50 §3.3 第 1 步）。字段顺序与 [com.workspace.timetable.system.reminder.SnoozePayload] 一致。 */
    data class Payload(
        val notificationId: Int,
        val channelId: String,
        val title: String,
        val body: String,
        val routeUri: String,
        val ring: Boolean,
        val vibrate: Boolean,
    )

    /** 延后间隔下限（50 §4.1：最小 1 分钟，避免用户把间隔设成 0 导致立即重发死循环）。 */
    const val MIN_SNOOZE_MINUTES: Int = 1

    /** 延后间隔默认值（50 §4.1 / §6.1：`reminder.snoozeInterval` 默认 15）。 */
    const val DEFAULT_SNOOZE_MINUTES: Int = 15

    /**
     * 归一化延后间隔（50 §4.1）。
     *
     * 设置值缺失 / 非数字 / ≤0 时用默认 15；小于 1 抬到 1。
     */
    fun normalizeSnoozeMinutes(raw: Int?): Int {
        if (raw == null || raw <= 0) return DEFAULT_SNOOZE_MINUTES
        return raw.coerceAtLeast(MIN_SNOOZE_MINUTES)
    }

    /**
     * 从「已解析的 extras」还原载荷，并**逐项兜底**（50 §3.3 第 5 步：延后不能因为单字段缺失就整条丢）。
     *
     * @param notificationId 通知 id；**为 0 视为无效载荷**（返回 null，50 §10 第 9 条：id 取低 31 位，0 预留）
     * @param channelId 渠道；缺失时兜底 [ReminderChannels.TODO]（**不能用字面量**，
     *   渠道 id 改名后会静默发到不存在的渠道 → Android 直接丢弃通知）
     */
    fun restorePayload(
        notificationId: Int,
        channelId: String?,
        title: String?,
        body: String?,
        routeUri: String?,
        ring: Boolean?,
        vibrate: Boolean?,
    ): Payload? {
        // 通知 id 为 0 说明 extras 没带上或损坏，继续发只会产出 id=0 的通知（与「无通知」无法区分）
        if (notificationId == 0) return null
        return Payload(
            notificationId = notificationId,
            channelId = channelId?.takeIf { it.isNotBlank() } ?: ReminderChannels.TODO,
            title = title ?: "",
            body = body ?: "",
            // 空串是「无深链」的约定值：通知端见空串改为打开主界面，而不是发必然被拒的地址
            routeUri = routeUri ?: "",
            // 缺失时按「照常响铃震动」兜底：宁可多提示一次，也不能让用户以为延后坏了
            ring = ring ?: true,
            vibrate = vibrate ?: true,
        )
    }

    /**
     * 重发时该用的优先级档位（50 §4.4：重发必须与首发一致）。
     *
     * @return `true` = 高优先级（课程），`false` = 默认（待办 / 计划）
     */
    fun priorityIsHigh(channelId: String): Boolean = channelId.startsWith(ReminderChannels.COURSE)

    /**
     * 重发时是否要显式 `setOnlyAlertOnce(false)`。
     *
     * **恒为 `true`**，且这是延后链路独有的坑：同一通知 id 重发时，若系统认为
     * 「这条已经提示过」，会**不响铃、不震动**——用户点了延后，N 分钟后彻底收不到提示。
     * 首次发通知不会遇到这个问题，所以它只在延后链路上表现为静默失效。
     */
    fun mustResetAlertOnce(): Boolean = true

    /** 重发时是否静默（不响不震）。与首发同口径（50 §4.4）。 */
    fun isSilent(ring: Boolean, vibrate: Boolean): Boolean = !ring && !vibrate
}
