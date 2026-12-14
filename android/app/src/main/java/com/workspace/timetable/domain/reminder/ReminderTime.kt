package com.workspace.timetable.domain.reminder

import com.workspace.timetable.domain.time.TimeFormats
import java.time.LocalDate
import java.time.ZoneId

/**
 * 提醒目标类型（03 §2.11 `reminder_registry.targetType`）。
 *
 * 注意 [TODO] 的落库字面量：03 §2.11 原文为「待办类大写三字母（与 `todo` 表名同词，仅大小写不同）」，
 * 即 `TODO`。本枚举的 [raw] 就是写库值。
 */
enum class ReminderTargetKind(val raw: String) {
    COURSE("COURSE"),
    PLAN("PLAN"),
    TODO("TODO"),
    ;

    companion object {
        fun fromRaw(raw: String?): ReminderTargetKind? = entries.firstOrNull { it.raw == raw }
    }
}

/**
 * 提前量档位换算（50 §2.2 逐档给值）。
 *
 * 课程与待办共用七档 + 一个「不提醒」，存库归并成三种方式：
 * - `NONE`（0）→ 不产生注册行；
 * - `AT_START`（0）→ 提前 0 分钟；
 * - `AHEAD` + `remindAheadMin` → 该分钟数；`CUSTOM` 不参与计算、按 `AHEAD` 同档处理。
 */
object ReminderAhead {

    /** 不提醒的方式字面量。 */
    const val MODE_NONE: String = "NONE"

    /** 准时的方式字面量。 */
    const val MODE_AT_START: String = "AT_START"

    /** 提前的方式字面量。 */
    const val MODE_AHEAD: String = "AHEAD"

    /**
     * 课程 / 待办的提前分钟数。
     *
     * @return 不提醒返回 null；其余返回非负分钟数
     */
    fun offsetMinutes(mode: String?, aheadMin: Int): Int? = when (mode) {
        MODE_NONE -> null
        MODE_AT_START -> 0
        // 50 §2.2：「CUSTOM 不参与提前量计算（计算时只判是否 AT_START，其余一律按 AHEAD 处理）」
        else -> aheadMin.coerceAtLeast(0)
    }

    /**
     * 计划的提前分钟数（八档，首档 -1 表示关闭）。
     *
     * 50 §2.2：计划侧只要 `remindEnabled` 为假就不产生行，
     * 因此「-1 但 remindEnabled 为真」的脏数据不会导致提醒。
     *
     * @return 不提醒返回 null
     */
    fun planOffsetMinutes(enabled: Boolean, aheadMin: Int): Int? {
        if (!enabled) return null
        if (aheadMin < 0) return null
        return aheadMin
    }
}

/**
 * 事件开始时刻 → 提醒触发时刻的换算结果。
 *
 * @param epochMillis 交给系统闹钟的绝对毫秒
 * @param localDate 本地时区下的触发日期
 * @param localText 本地时区下的触发时刻 `HH:mm`
 */
data class ReminderFireTime(
    val epochMillis: Long,
    val localDate: LocalDate,
    val localText: String,
) {
    companion object {
        /**
         * 计算触发时刻 = 事件开始时刻 − 提前量（50 §2.1）。
         *
         * 50 §8：「提前量为 1 天（1440 分钟）时触发时刻落在事件开始的前一天」，
         * 因此用「当天 0 点 + 开始分钟 − 提前分钟」的绝对时刻推进，不做同日回绕。
         *
         * @param date 事件发生日
         * @param startMinuteOfDay 事件开始的「当天第几分钟」
         * @param aheadMinutes 提前分钟数（0 表示准时）
         * @param zone 设备当前时区（50 §3.1 第 7 步：按设备当前时区换算成毫秒）
         */
        fun compute(
            date: LocalDate,
            startMinuteOfDay: Int,
            aheadMinutes: Int,
            zone: ZoneId,
        ): ReminderFireTime {
            val startInstant = date.atStartOfDay(zone)
                .plusMinutes(startMinuteOfDay.toLong())
                .toInstant()
            val fireInstant = startInstant.minusSeconds(aheadMinutes.coerceAtLeast(0) * 60L)
            val local = fireInstant.atZone(zone)
            return ReminderFireTime(
                epochMillis = fireInstant.toEpochMilli(),
                localDate = local.toLocalDate(),
                localText = TimeFormats.formatTime(local.hour * 60 + local.minute),
            )
        }
    }
}

/**
 * 通知渠道选择（50 §4.3）。
 *
 * 八条渠道、四象限判定顺序：两个都开 → 基础渠道；只要震动 → 仅震动；只要响铃 → 仅响铃；
 * 两个都关 → 静默渠道。
 *
 * 50 §10 第 5 条：**计划提醒走 `todo` 渠道**（不新建计划渠道）。
 * 50 §4.3 末段：渠道创建后配置不可改，因此四种组合必须是四个不同 id。
 */
object ReminderChannels {

    const val COURSE: String = "course"
    const val COURSE_VIBRATE: String = "course_vibrate"
    const val COURSE_SOUND: String = "course_sound"
    const val COURSE_SILENT: String = "course_silent"

    const val TODO: String = "todo"
    const val TODO_VIBRATE: String = "todo_vibrate"
    const val TODO_SOUND: String = "todo_sound"
    const val TODO_SILENT: String = "todo_silent"

    /** 按「是否响铃、是否震动」四象限选渠道 id。 */
    fun pick(kind: ReminderTargetKind, ring: Boolean, vibrate: Boolean): String {
        val course = kind == ReminderTargetKind.COURSE
        return when {
            ring && vibrate -> if (course) COURSE else TODO
            !ring && vibrate -> if (course) COURSE_VIBRATE else TODO_VIBRATE
            ring && !vibrate -> if (course) COURSE_SOUND else TODO_SOUND
            else -> if (course) COURSE_SILENT else TODO_SILENT
        }
    }
}
