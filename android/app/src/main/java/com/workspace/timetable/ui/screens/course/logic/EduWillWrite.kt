package com.workspace.timetable.ui.screens.course.logic

import com.workspace.timetable.system.edu.EduImportMode

/**
 * 「确认导入 N 门」这个数字怎么算（2026-12-19）。
 *
 * ## 为什么单独抽出来
 *
 * 它原来是 `ImportScreen.kt` 里的私有函数，两次算错都只能靠真机点出来：
 *
 * 1. **第一次**：`importable + if (eduOverwriteConflicts) conflicts else 0`
 *    → 选「覆盖整张课表」时显示 **0 门**（17 条候选全被判成「已存在」）。
 *    这是最危险的误读：用户以为没东西可导、不点按钮，
 *    而它实际会清空整张课表并重写。
 * 2. **第二次**：把 `conflicts` 无条件加上
 *    → 不勾「覆盖冲突」时也显示 17 门，实际只写 8 门。
 *
 * 抽成公开函数后可以用单测钉住，不必每次靠真机复现。
 *
 * ## 正态语义（与 `EduImportRepository.commit` 一一对应）
 *
 * | 场景 | 实际写入 | 本函数返回 |
 * |---|---|---|
 * | 覆盖整表 | 全部候选（清空后重写） | `total` |
 * | 新建课表 | 全部候选（新表是空的） | `total` |
 * | 增量 + 不勾冲突 | 仅 New | `importable` |
 * | 增量 + 勾冲突 | New + Conflict | `importable + conflicts` |
 *
 * ## 为什么「增量·替换」不把会更新地点/教师的那些算进来
 *
 * 它们不新增行，只是改已有行的字段。按钮写「导入 N 门」，
 * 把更新算进去会让用户以为课表里多了那些门。更新数在**完成态**单独报
 * （「更新 N 门」），那里没有歧义。
 */
fun eduWillWrite(
    mode: EduImportMode,
    createNewTimetable: Boolean,
    total: Int,
    importable: Int,
    conflicts: Int,
    overwriteConflicts: Boolean,
): Int {
    // 覆盖整表 / 新建课表：原课表的判重结果不适用，全部候选都会写。
    //
    // 两个条件都必须判 —— 新建课表时用户可能同时选了「增量」模式
    // （模式决定「遇到重复怎么办」，但新表里没有重复），
    // 若只看 mode 就会算出 importable（可能是 0）。
    if (mode == EduImportMode.OVERWRITE_ALL || createNewTimetable) return total

    // 增量两档：新课必写，冲突看勾选框
    return importable + if (overwriteConflicts) conflicts else 0
}
