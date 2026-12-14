package com.workspace.timetable.domain.timetable

import com.workspace.timetable.domain.time.TimeFormats
import com.workspace.timetable.domain.time.WeekMath
import com.workspace.timetable.domain.week.WeekBits
import java.time.LocalDate

/**
 * 「某一天上哪些课」的**纯判定逻辑**（无 Android、无 DAO 依赖，可在纯 JVM 上断言）。
 *
 * 从 `TimetableRepositoryImpl.coursesOnDate` 抽出，只保留判定，不做取数。
 * 这样做的理由：这段逻辑有三个容易分叉的分支（单周例外改星期、开学日缺失、周次小于 1），
 * 靠「跑起 App 点一下」根本测不出来，必须能被断言钉住。
 *
 * 依据：03 §5.4（周次换算）、50 §6.1（开学日缺失不判周次、起始日只有 7 按周日）、
 * 15 号文档（学期周数上界）、03 §2.14（单周例外优先）。
 */
object DayCourseFilter {

    /** 一门课在某天是否上（判定所需的全部输入）。 */
    data class Input(
        val dayOfWeek: Int,
        val weekBits: Int,
        val deletedAt: Long?,
        /** 该课所属课表的学期周数；≤0 视为不限。 */
        val semesterWeeks: Int,
        /** 该课所属课表的每周起始日（1 或 7，未归一）。 */
        val weekStartDay: Int,
        /** 该课所属课表的开学日 `yyyy-MM-dd`；null 表示不判周次。 */
        val startDate: String?,
        /** 该课在目标周的单周例外；无例外传 null。 */
        val exception: Exception? = null,
    )

    /** 单周例外（只取判定需要的三个字段）。 */
    data class Exception(
        val skipped: Boolean,
        val dayOfWeek: Int,
    )

    /**
     * 判定并返回「该周次」；同时返回是否命中。
     *
     * @param date 目标日期
     * @return null 表示这天上，否则说明不上及原因分类（便于页面调试与断言）
     */
    fun decide(input: Input, date: LocalDate): Decision {
        // ⑥ 软删一律不上
        if (input.deletedAt != null) return Decision.Skip(null, Reason.DELETED)

        // ② 周次换算
        val anchor = input.startDate
            ?.let { TimeFormats.parseDate(it) }
            ?.let { WeekMath.anchorOf(it, WeekMath.normalizeWeekStartDay(input.weekStartDay)) }
        // 边界：日期早于开学日时 weekIndexOf 返回负数 → 按第 1 周处理
        val weekIndex = anchor?.let { WeekMath.weekIndexOf(it, date) }?.coerceAtLeast(1)

        // ⑤ 例外：本周不上
        if (input.exception?.skipped == true) {
            return Decision.Skip(weekIndex, Reason.EXCEPTION_SKIPPED)
        }

        // ⑤ 例外改星期优先于主表星期
        val effectiveDay = input.exception?.dayOfWeek ?: input.dayOfWeek
        if (effectiveDay != date.dayOfWeek.value) {
            return Decision.Skip(weekIndex, Reason.OTHER_DAY)
        }

        // ④ 周次判定
        if (anchor != null && weekIndex != null) {
            if (input.semesterWeeks > 0 && weekIndex > input.semesterWeeks) {
                return Decision.Skip(weekIndex, Reason.BEYOND_SEMESTER)
            }
            if (!WeekBits.contains(input.weekBits, weekIndex)) {
                return Decision.Skip(weekIndex, Reason.NOT_IN_WEEK_BITS)
            }
        } else if (input.weekBits == 0) {
            // 开学日缺失时不判周次，但仍尊重「掩码为 0 则该课不上」
            return Decision.Skip(weekIndex, Reason.NOT_IN_WEEK_BITS)
        }

        return Decision.Take(weekIndex)
    }

    /** 判定结果。 */
    sealed interface Decision {
        /** 该周次（无开学日时为 null）。 */
        val weekIndex: Int?

        /** 这天上。 */
        data class Take(override val weekIndex: Int?) : Decision

        /** 这天不上，带原因。 */
        data class Skip(override val weekIndex: Int?, val reason: Reason) : Decision
    }

    /** 不上的原因分类（页面调试与断言用）。 */
    enum class Reason {
        /** 软删。 */
        DELETED,

        /** 单周例外标记「本周不上」。 */
        EXCEPTION_SKIPPED,

        /** 星期不匹配（含被例外改到别的星期）。 */
        OTHER_DAY,

        /** 超出学期周数上界。 */
        BEYOND_SEMESTER,

        /** 周次位掩码不含该周（含掩码为 0）。 */
        NOT_IN_WEEK_BITS,
    }
}
