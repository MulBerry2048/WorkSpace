package com.workspace.timetable.system.edu

/**
 * 教务课的**拆段合并**（`52 §4.11`，D70）。
 *
 * ## 为什么必须合并
 *
 * 教务常把一门课按周次拆成多条记录。真实抓到的例子（`gzpyp` 2026-2027-1）：
 *
 * | 课程 | 星期 | 节次 | 周次 |
 * |---|---|---|---|
 * | 职业生涯发展与就业指导 | 二 | 3-4 | `2-3` |
 * | 职业生涯发展与就业指导 | 二 | 3-4 | `4,6` |
 * | 数据思维 | 三 | 3-4 | `11-13` |
 * | 数据思维 | 三 | 3-4 | `14-18` |
 *
 * 不合并的话，课表上同一格会出现两个一模一样的块，且各自只亮一部分周。
 *
 * ## 合并规则（规范原文）
 *
 * > 按「星期 + 起始节次 + 结束节次 + 课程名 + 地点」五元组分组；
 * > 每组取首条为基础，周次取组内全部周次的并集并升序去重，
 * > 教师取组内第一个非空值；合并后按「星期 → 起始节次 → 课程名」升序排序。
 *
 * 注意**教师不进分组键**：同一门课不同段可能只有一段填了教师，
 * 若把教师放进键就永远合不起来。
 */
object EduMergeSegments {

    /** 合并前的条目（周次用升序列表，便于合并）。 */
    data class Segment(
        val name: String,
        val teacher: String,
        val location: String,
        val dayOfWeek: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val weeks: List<Int>,
    )

    /**
     * 执行合并。
     *
     * @return 合并后的条目，已按「星期 → 起始节次 → 课程名」升序排序
     */
    fun merge(segments: List<Segment>): List<Segment> {
        if (segments.isEmpty()) return emptyList()

        // 分组键：星期 + 起始 + 结束 + 课名 + 地点（教师不进键）
        data class Key(
            val day: Int,
            val start: Int,
            val end: Int,
            val name: String,
            val location: String,
        )

        // LinkedHashMap 保序，便于结果可预测
        val groups = LinkedHashMap<Key, MutableList<Segment>>()
        for (s in segments) {
            val k = Key(s.dayOfWeek, s.startPeriod, s.endPeriod, s.name, s.location)
            groups.getOrPut(k) { mutableListOf() }.add(s)
        }

        val merged = groups.values.map { group ->
            val first = group.first()
            val weeks = group.asSequence()
                .flatMap { it.weeks.asSequence() }
                .distinct()
                .sorted()
                .toList()
            // 教师取组内第一个非空值（首条为空时往后找）
            val teacher = group.asSequence()
                .map { it.teacher }
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
            first.copy(teacher = teacher, weeks = weeks)
        }

        return merged.sortedWith(
            compareBy<Segment> { it.dayOfWeek }
                .thenBy { it.startPeriod }
                .thenBy { it.name },
        )
    }
}
