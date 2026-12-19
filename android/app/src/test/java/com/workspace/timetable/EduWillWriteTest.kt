package com.workspace.timetable

import com.workspace.timetable.system.edu.EduImportMode
import com.workspace.timetable.ui.screens.course.logic.eduWillWrite
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 「确认导入 N 门」这个数字（2026-12-19，真机两次算错后抽出来钉住）。
 *
 * ## 为什么这个数字值得单独一个测试类
 *
 * 它错两次都不是「显示难看」，而是会**误导用户做出破坏性操作或不操作**：
 *
 * - 覆盖整表显示 **0 门** → 用户以为没东西可导，不点；实际它会清空整张表
 * - 增量显示 **17 门**（不勾冲突）→ 用户以为 17 门都会进去，实际只进 8 门
 *
 * 两次都只能靠真机点出来，因为原来是 UI 私有函数。抽到
 * `logic/eduWillWrite.kt` 后，这个测试就是它的护栏。
 *
 * ## 真机实测数据（广州番禺职院 2026-2027-1，19 周）
 *
 * - 首次导入：17 门候选，可导入 8、冲突 9、已存在 0
 * - 二次导入（已导过一次）：17 门候选，可导入 0、冲突 0、已存在 17
 */
class EduWillWriteTest {

    /** 真机首次导入的数字。 */
    private val total = 17
    private val importable = 8
    private val conflicts = 9

    /** 真机二次导入的数字（全部已存在）。 */
    private val total2 = 17
    private val importable2 = 0
    private val conflicts2 = 0

    // ── 覆盖整表 ────────────────────────────────────────────────────

    @Test
    @DisplayName("覆盖整表：二次导入（全判成已存在）必须返回 17，不是 0")
    fun overwriteAllCountsEverythingOnSecondImport() {
        // 这就是第一次真机 bug：显示「确认导入 0 门」
        val n = eduWillWrite(
            mode = EduImportMode.OVERWRITE_ALL,
            createNewTimetable = false,
            total = total2, importable = importable2, conflicts = conflicts2,
            overwriteConflicts = false,
        )
        assertEquals(
            total2,
            n,
            "覆盖整表会清空重写，即使预演说 17 门全已存在，这个数字也必须是 17。"
                + "显示 0 会让用户不敢点，而按钮实际会清空整张课表",
        )
    }

    @Test
    @DisplayName("覆盖整表：首次导入也返回全部（与 importable 无关）")
    fun overwriteAllIgnoresImportable() {
        val n = eduWillWrite(
            mode = EduImportMode.OVERWRITE_ALL,
            createNewTimetable = false,
            total = total, importable = importable, conflicts = conflicts,
            overwriteConflicts = false,
        )
        assertEquals(total, n)
    }

    @Test
    @DisplayName("覆盖整表：勾不勾冲突都是全量（勾选框对它无意义）")
    fun overwriteAllUnaffectedByConflictToggle() {
        listOf(false, true).forEach { toggle ->
            assertEquals(
                total2,
                eduWillWrite(
                    EduImportMode.OVERWRITE_ALL, false, total2, importable2, conflicts2, toggle,
                ),
                "勾选状态不该改变覆盖整表的数字",
            )
        }
    }

    // ── 新建课表 ────────────────────────────────────────────────────

    @Test
    @DisplayName("新建课表：二次导入（全判成已存在）必须返回 17，不是 0")
    fun createNewTableCountsEverything() {
        // 这是第二次真机 bug：新建课表建出来了，但一门课都没写进去
        val n = eduWillWrite(
            mode = EduImportMode.MERGE_REPLACE,
            createNewTimetable = true,
            total = total2, importable = importable2, conflicts = conflicts2,
            overwriteConflicts = false,
        )
        assertEquals(
            total2,
            n,
            "新表是空的，原表的「已存在」判重对新表不成立，17 门都会写",
        )
    }

    @Test
    @DisplayName("新建课表：与任何模式组合都返回全量（模式只管重复怎么处理）")
    fun createNewTableOverridesAllModes() {
        EduImportMode.entries.forEach { mode ->
            assertEquals(
                total2,
                eduWillWrite(mode, true, total2, importable2, conflicts2, false),
                "新建课表时 $mode 也该写全部",
            )
        }
    }

    // ── 增量两档 ────────────────────────────────────────────────────

    @Test
    @DisplayName("增量·不勾冲突：只算新课（8）")
    fun mergeWithoutConflictToggle() {
        assertEquals(
            importable,
            eduWillWrite(
                EduImportMode.MERGE_SKIP, false, total, importable, conflicts, overwriteConflicts = false,
            ),
            "不勾「覆盖冲突」时冲突不写入，数字必须是 8 不是 17",
        )
    }

    @Test
    @DisplayName("增量·勾冲突：新课 + 冲突（8 + 9 = 17）")
    fun mergeWithConflictToggle() {
        assertEquals(
            importable + conflicts,
            eduWillWrite(
                EduImportMode.MERGE_REPLACE, false, total, importable, conflicts, overwriteConflicts = true,
            ),
        )
    }

    @Test
    @DisplayName("增量·替换与增量·只加：数字相同（差别在更新已有项，不是新增）")
    fun bothMergeModesCountSame() {
        listOf(EduImportMode.MERGE_SKIP, EduImportMode.MERGE_REPLACE).forEach { mode ->
            assertEquals(
                importable,
                eduWillWrite(mode, false, total, importable, conflicts, overwriteConflicts = false),
                "$mode 的「导入 N 门」只算新增行",
            )
        }
    }

    @Test
    @DisplayName("增量：全部已存在且不勾冲突 → 0（此时确实没东西可导）")
    fun mergeAllExistingYieldsZero() {
        assertEquals(
            0,
            eduWillWrite(
                EduImportMode.MERGE_SKIP, false, total2, importable2, conflicts2, overwriteConflicts = false,
            ),
            "这种场景显示 0 是对的，界面会配「这些课都已在课表里」的提示",
        )
    }

    // ── 边界 ────────────────────────────────────────────────────────

    @Test
    @DisplayName("空学期：任何模式都返回 0")
    fun emptySemesterYieldsZero() {
        EduImportMode.entries.forEach { mode ->
            listOf(false, true).forEach { newTable ->
                assertEquals(
                    0,
                    eduWillWrite(mode, newTable, 0, 0, 0, false),
                    "空学期不该显示可导入数量",
                )
            }
        }
    }

    @Test
    @DisplayName("返回值永不超过 total（不可能「导入 18 门」而候选只有 17）")
    fun neverExceedsTotal() {
        EduImportMode.entries.forEach { mode ->
            listOf(false, true).forEach { newTable ->
                listOf(false, true).forEach { toggle ->
                    val n = eduWillWrite(mode, newTable, total, importable, conflicts, toggle)
                    assertTrue(
                        n <= total,
                        "$mode newTable=$newTable toggle=$toggle 算出 $n > total $total",
                    )
                }
            }
        }
    }
}
