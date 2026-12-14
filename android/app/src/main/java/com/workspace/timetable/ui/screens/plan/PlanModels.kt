package com.workspace.timetable.ui.screens.plan

import java.time.LocalDate

/**
 * 计划簇的界面模型。只描述「页面要显示什么」，不描述数据库表结构。
 *
 * 之所以另立一套而不是直接用实体类：工程详情页（23）需要「分子/分母/是否手动」这类
 * 由三种表 join 出来的派生值，实体类里没有；计划页（20）需要「交付物计数」，同样要分组统计。
 * 文档 20 §4.1 的「工程行」与 23 §4.1 的「分子/分母」都是这个层面的字段。
 */

// ---------------------------------------------------------------- 计划

/**
 * 计划规则行的展示模型（20 §3.4 / 23 §3.5）。
 *
 * [endDate] 为空串即「不设结束」；判断已结束只看它是否早于今天（20 §3.2 计数口径）。
 */
internal data class PlanRowModel(
    val id: Long,
    val title: String,
    val colorKey: String,
    val freq: String,
    val interval: Int,
    val byDay: String,
    val monthDay: Int?,
    val yearMonth: Int?,
    val missingDayPolicy: String,
    val startDate: String,
    val startTime: String,
    val endDate: String,
    val durationMin: Int,
    val location: String,
    val note: String,
    val remindEnabled: Boolean,
    val remindAheadMin: Int,
    val remindVibrate: Boolean,
    val remindRing: Boolean,
    val afterStartPolicy: String,
    val noRingAfterStart: Boolean,
    val deliverableCount: Int,
    val createdAt: Long,
) {
    /** 副行第一段（20 §3.5）。 */
    val freqSummary: String
        get() = PlanFmt.listFreqSummary(freq, byDay, monthDay, yearMonth)

    /** 副行第二段：开始时间。解析失败原样输出存储值（20 §7）。 */
    val timeText: String
        get() = PlanFmt.hhmm(PlanFmt.parseHhmm(startTime) ?: 0).takeIf {
            PlanFmt.parseHhmm(startTime) != null
        } ?: startTime

    /** 是否已结束：结束日期 < 今天（20 §3.2）。空串＝不设结束＝进行中。 */
    fun isEnded(today: LocalDate): Boolean {
        val end = PlanFmt.parseDate(endDate) ?: return false
        return end.isBefore(today)
    }
}

// ---------------------------------------------------------------- 工程

/**
 * 工程卡 / 工程头部的展示模型。
 *
 * [autoProgress] 是**每个工程自己**的字段，不是全局开关（23 §6.2 互斥与保留规则）。
 * [manualPercent] 在自动进度下也保留不删（23 §9-4）。
 */
internal data class ProjectRowModel(
    val id: Long,
    val name: String,
    val colorKey: String,
    val deadline: String,
    val manualPercent: Int?,
    val autoProgress: Boolean,
    val archived: Boolean,
    val createdAt: Long,
    val doneCount: Int,
    val totalCount: Int,
) {
    val isManual: Boolean get() = !autoProgress

    /** 进度比例：手动取 manualPercent/100；自动分母 ≤0 时为空（20 §4.3 / 23 §4.2）。 */
    val ratio: Float?
        get() = if (isManual) {
            (manualPercent ?: 0).coerceIn(0, 100) / 100f
        } else {
            if (totalCount <= 0) null else doneCount.toFloat() / totalCount.toFloat()
        }

    /** 是否完成：手动 ≥100；自动分母>0 且分子≥分母（23 §4.2）。 */
    val isComplete: Boolean
        get() = if (isManual) {
            (manualPercent ?: 0) >= 100
        } else {
            totalCount > 0 && doneCount >= totalCount
        }

    /** 卡片上的读数（20 §3.8）：「12/30 完成」/「—」。 */
    val cardReadout: String
        get() = if (isManual) PlanFmt.manualReadout(manualPercent ?: 0)
        else PlanFmt.progressRatioText(doneCount, totalCount)

    /** 详情页读数行（23 §3.3）。 */
    val detailReadout: String
        get() = if (isManual) PlanFmt.manualReadout(manualPercent ?: 0)
        else PlanFmt.projectReadout(doneCount, totalCount)

    /**
     * 截止日文案（23 §3.2 三态 + 20 §3.8 卡片副行）。
     * 已完成工程不再显示逾期，即使截止日已过（23 §3.2）。
     */
    fun deadlineText(today: LocalDate): String {
        val date = PlanFmt.parseDate(deadline) ?: return "不设截止"
        val short = PlanFmt.monthDay(date)
        if (isComplete) return "截止 $short"
        val overdue = PlanFmt.overdueDays(date, today)
        if (overdue != null) return "截止 $short · 已逾期 $overdue 天"
        if (date.isEqual(today)) return "截止 $short · 今天"
        return "截止 $short"
    }

    /** 卡片副行（20 §3.8）：「截止 2026-12-20」/「已逾期 5 天」，为空时不渲染整行。 */
    fun cardDeadlineText(today: LocalDate): String? {
        val date = PlanFmt.parseDate(deadline) ?: return null
        val overdue = PlanFmt.overdueDays(date, today)
        return if (overdue != null && !isComplete) {
            "已逾期 $overdue 天"
        } else {
            "截止 ${PlanFmt.formatDate(date)}"
        }
    }
}

// ---------------------------------------------------------------- 待办 / 交付物

/** 工程详情页待办行的展示模型（23 §3.5）。 */
internal data class ProjectTodoModel(
    val id: Long,
    val title: String,
    val done: Boolean,
    val startTime: String,
    val location: String,
)

/** 交付物行（21 §3.5 草稿态与 23 §3.5 只读行共用）。 */
internal data class DeliverableModel(
    val id: Long,
    val title: String,
    val type: String,
    val done: Boolean,
    val createdAt: Long = 0L,
) {
    val isStart: Boolean get() = type == PlanFmt.DELIVERABLE_START
}

/** 添加已有项弹层的候选行（23 §3.8）。 */
internal data class CandidateModel(val id: Long, val title: String)

// ---------------------------------------------------------------- 三个分区的折叠

/** 工程详情页三个分区（23 §3.4）。折叠态按工程分别记忆（23 §4.3）。 */
internal enum class ProjectSection(val settingSuffix: String, val label: String, val emptyText: String) {
    TODO("todo", "待办", "还没有待办"),
    PLAN("plan", "重复计划日程", "还没有重复计划"),
    DELIVERABLE("deliverable", "交付物", "还没有交付物"),
}

/** 折叠设置键前缀：三段拼接「前缀 + 工程 id + 分区名」（23 §4.3）。 */
internal const val PROJECT_COLLAPSE_KEY_PREFIX = "project.collapse."

internal fun projectCollapseKey(projectId: Long, section: ProjectSection): String =
    "$PROJECT_COLLAPSE_KEY_PREFIX$projectId.${section.settingSuffix}"
