package com.workspace.timetable.domain.reminder

/**
 * 「开始之后怎么办」的结算规则（**唯一实现**）。
 *
 * 依据 50 §3.1 第 10 步与 50 源码依据第 10 条（`ReminderRepository.kt:466–469`
 * 「条目规则与全局默认值的合并」：`CONTINUE` + 全局「开始后不响」→ `VIBRATE_ONLY`）。
 *
 * 三值语义（03 §2.3）：
 * - [AfterStartPolicyValues.CONTINUE]：到点那一刻已在开始之后，**照常响**；
 * - [AfterStartPolicyValues.VIBRATE_ONLY]：只震动不出声；
 * - [AfterStartPolicyValues.SILENT]：不注册。
 *
 * 判据是「触发时刻不早于事件开始时刻」（03 §5.5：只有「到点那一刻已经是开始之后」时才有区别）。
 */
object ReminderPolicy {

    /**
     * 合并行级「开始后处理」与全局默认值。
     *
     * 50 的合并规则：行级为 `CONTINUE` 且全局「开始后不响铃」为真 → 升级为 `VIBRATE_ONLY`。
     * 行级已是 `VIBRATE_ONLY` / `SILENT` 时**不被全局值改写**（用户显式选择优先）。
     */
    fun mergeAfterStartPolicy(rowPolicy: String, globalNoRingAfterStart: Boolean): String = when {
        rowPolicy == AfterStartPolicyValues.CONTINUE && globalNoRingAfterStart -> AfterStartPolicyValues.VIBRATE_ONLY
        rowPolicy == AfterStartPolicyValues.CONTINUE -> AfterStartPolicyValues.CONTINUE
        rowPolicy == AfterStartPolicyValues.VIBRATE_ONLY -> AfterStartPolicyValues.VIBRATE_ONLY
        rowPolicy == AfterStartPolicyValues.SILENT -> AfterStartPolicyValues.SILENT
        // 未知枚举值回落 VIBRATE_ONLY（03 §10.6：视图层对未知枚举值有回落）
        else -> AfterStartPolicyValues.VIBRATE_ONLY
    }

    /**
     * 结算一条提醒最终的「是否响铃、是否震动」。
     *
     * 规则（50 §3.1 第 8 步「造行过程中会丢弃三类行」+ 03 §5.5）：
     * 1. 两个开关都为假 → 返回 null（不注册该行）；
     * 2. `SILENT` 且触发时刻**不早于**事件开始时刻 → 返回 null（不注册）；
     * 3. `VIBRATE_ONLY` 且触发时刻不早于事件开始时刻 → 强制只震动（响铃置假）；
     * 4. 其余按行级开关原样返回。
     *
     * @return (ring, vibrate)；null 表示不注册该行
     */
    fun settleChannels(
        ring: Boolean,
        vibrate: Boolean,
        policy: String,
        fireAt: Long,
        occurrenceAt: Long,
    ): Pair<Boolean, Boolean>? {
        // ① 双关不注册
        if (!ring && !vibrate) return null
        // 「已过开始时刻」判据：触发时刻不早于事件开始时刻
        val afterStart = fireAt >= occurrenceAt
        if (afterStart) {
            when (policy) {
                AfterStartPolicyValues.SILENT -> return null
                // 只震动：响铃置假；震动开关本身为假时等于双关，同样不注册
                AfterStartPolicyValues.VIBRATE_ONLY -> return if (vibrate) false to true else null
                // CONTINUE 与未知值：照常
            }
        }
        return ring to vibrate
    }

    /**
     * 到点时刻的最终结算（供到点接收器使用，50 §3.2）。
     *
     * 注册表里存的 `ring` 已经是造行时按 `afterStartPolicy` **结算过**的值（03 §2.11 注释：
     * 「ring：已按 afterStartPolicy 结算过」），但到点那一刻可能又过了时间，
     * 因此这里再做一次兜底：`VIBRATE_ONLY` 且已过开始 → 只震动。
     *
     * @return (ring, vibrate)；null 表示不发通知
     */
    fun settleAtFireTime(
        ring: Boolean,
        vibrate: Boolean,
        policy: String,
        occurrenceAt: Long,
        nowMillis: Long,
    ): Pair<Boolean, Boolean>? {
        val afterStart = nowMillis >= occurrenceAt
        if (!afterStart) return ring to vibrate
        return when (policy) {
            AfterStartPolicyValues.SILENT -> null
            AfterStartPolicyValues.VIBRATE_ONLY -> if (vibrate) (false to true) else null
            else -> ring to vibrate
        }
    }

    /**
     * 渠道选择：按结算后的「是否响铃、是否震动」四象限（50 §4.3）。
     *
     * 单独提供是为了让「渠道」与「结算」两个概念不混在一处。
     */
    fun channelFor(kind: ReminderTargetKind, ring: Boolean, vibrate: Boolean): String =
        ReminderChannels.pick(kind, ring, vibrate)
}
