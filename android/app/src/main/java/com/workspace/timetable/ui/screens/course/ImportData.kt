package com.workspace.timetable.ui.screens.course

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.state.EduSchoolListState
import com.workspace.timetable.ui.screens.course.state.EduSchoolRowUi
import com.workspace.timetable.ui.screens.course.state.ImportFailure
import com.workspace.timetable.ui.screens.course.state.ImportPartial
import com.workspace.timetable.ui.screens.course.state.ImportResult
import com.workspace.timetable.ui.screens.course.state.ImportState
import com.workspace.timetable.ui.screens.profile.RestoreMode

/**
 * 17 导入页契约。
 *
 * `defaultSource` / `returnTo` 两个参数**声明保留但不消费**：页面侧无读取点，
 * 每次进页都停在「四行全部收起」的初始态（00 §8、17 §1.1）。
 */
interface ImportData {

    /** 解析 CSV：先返回部分失败（Partia）或直接写库后的已完成结果。 */
    suspend fun importCsv(content: String): ImportOutcome

    /** 部分失败后点「仅导入成功项」。 */
    suspend fun importPartial(): ImportOutcome

    /**
     * 备份恢复（覆盖式）。
     *
     * ## D63：签名从 `restoreBackup(ok: Boolean)` 改为传字节 + 模式
     *
     * 原签名 `restoreBackup(ok: Boolean): ImportOutcome` 是骨架轮的占位 ——
     * **它收不到文件字节**（只有一个 Boolean），也表达不了「合并 / 覆盖」二选一，
     * 当初从未真用过（实现恒返回「通道尚未接入」）。
     *
     * 而本工程已有一套完整备份模块（`BackupRepository` + `RestorePlan`，
     * 数据管理页在用），支持读字节带 64 MB 上限、先 peek 元信息、
     * 三种模式（OVERWRITE / MERGE / CLEAR）与失败自动回滚。
     * 所以把入参改成它真正需要的东西。
     *
     * @param bytes `.bak` 文件全部字节
     * @param mode `MERGE` 只增不删；`OVERWRITE` 清空后写入（危险，需用户确认）
     * @param backupBeforeRestore 为开时先额外留一份当前数据的 `.bak`；失败不阻止恢复
     */
    suspend fun restoreBackup(
        bytes: ByteArray,
        mode: RestoreMode,
        backupBeforeRestore: Boolean = true,
    ): ImportOutcome

    /** 教务：登录并预览。返回预览候选数，或错误文案。 */
    suspend fun eduPreview(schoolKey: String, schoolName: String): EduPreviewOutcome

    /** 教务：确认导入。 */
    suspend fun eduCommit(): ImportOutcome
}

/** 导入结果三态：部分失败待决策 / 已完成 / 失败。 */
sealed interface ImportOutcome {
    data class PartialReady(val partial: ImportPartial) : ImportOutcome
    data class Done(val result: ImportResult) : ImportOutcome
    data class Failed(val reason: String) : ImportOutcome
}

/** 教务预览结果。 */
sealed interface EduPreviewOutcome {
    data class Ready(val importable: Int, val existing: Int, val conflicts: Int) : EduPreviewOutcome
    data class Failed(val reason: String) : EduPreviewOutcome
}

/**
 * 17 学校列表页契约。`from` 是**真实消费**的参数。
 */
interface EduSchoolListData {

    suspend fun load(from: String): EduSchoolListState

    /** 管理模式：写 `edu.enabled.<key>` = "false"（移除）/ 删键（加入）。 */
    suspend fun setEnabled(key: String, enabled: Boolean): Boolean
}

// ─────────────────────────────────────────────────────────────────────────────
// FAKE-DATA：默认实现。
// ─────────────────────────────────────────────────────────────────────────────

/**
 * **假数据**：仅用于 Compose 预览与离线断言。生产装配走 `DaoCourseSecRepo`。
 */
class FakeImportRepo : ImportData {

    companion object {
        /** 假数据的机器可判标记（`grep IS_FAKE` 即可清点）。 */
        const val IS_FAKE = true
    }

    override suspend fun importCsv(content: String): ImportOutcome {
        val lines = content.lines().filter { it.isNotBlank() }
        // 去掉表头
        val dataRows = if (lines.isNotEmpty()) lines.drop(1) else emptyList()
        if (dataRows.isEmpty()) {
            return ImportOutcome.Done(ImportResult(successCount = 0, failures = emptyList()))
        }
        val failures = mutableListOf<ImportFailure>()
        var okCount = 0
        dataRows.forEachIndexed { index, row ->
            val cols = row.split(",")
            if (cols.size < 5 || cols[0].isBlank()) {
                failures += ImportFailure(lineNo = index + 2, reason = "课程名为空或列数不足")
            } else {
                okCount++
            }
        }
        // 有成功行且失败清单非空 → 部分失败待决策，**此时一行都没写库**
        if (okCount > 0 && failures.isNotEmpty()) {
            return ImportOutcome.PartialReady(ImportPartial(importableCount = okCount, failures = failures))
        }
        return ImportOutcome.Done(ImportResult(successCount = okCount, failures = failures))
    }

    override suspend fun importPartial(): ImportOutcome =
        ImportOutcome.Done(ImportResult(successCount = 0, failures = emptyList()))

    override suspend fun restoreBackup(
        bytes: ByteArray,
        mode: RestoreMode,
        backupBeforeRestore: Boolean,
    ): ImportOutcome =
        if (bytes.isNotEmpty()) {
            ImportOutcome.Done(ImportResult(successCount = 0, failures = emptyList()))
        } else {
            ImportOutcome.Failed("恢复失败")
        }

    override suspend fun eduPreview(schoolKey: String, schoolName: String): EduPreviewOutcome =
        EduPreviewOutcome.Ready(importable = 0, existing = 0, conflicts = 0)

    override suspend fun eduCommit(): ImportOutcome =
        ImportOutcome.Done(ImportResult(successCount = 0, failures = emptyList()))
}

/**
 * **假数据**：仅用于 Compose 预览与离线断言。生产装配走 `DaoCourseSecRepo`。
 */
class FakeEduSchoolRepo : EduSchoolListData {

    companion object {
        /** 假数据的机器可判标记（`grep IS_FAKE` 即可清点）。 */
        const val IS_FAKE = true
    }

    private val store get() = CourseSecFakeStore

    private val registry: List<EduSchoolRowUi> = listOf(
        EduSchoolRowUi("gdut", "广东工业大学", "guangdonggongye", needCaptcha = true, enabled = true),
        EduSchoolRowUi("gzvtc", "广州职业技术大学", "guangzhouzhiye", needCaptcha = true, enabled = true),
        EduSchoolRowUi("pku", "北京大学", "beijingdaxue", needCaptcha = false, enabled = true),
        EduSchoolRowUi("thu", "清华大学", "qinghua", needCaptcha = false, enabled = true),
        EduSchoolRowUi("fudan", "复旦大学", "fudan", needCaptcha = true, enabled = true),
        EduSchoolRowUi("sjtu", "上海交通大学", "shanghaijiaotong", needCaptcha = false, enabled = true),
        EduSchoolRowUi("zju", "浙江大学", "zhejiang", needCaptcha = false, enabled = true),
        EduSchoolRowUi("nju", "南京大学", "nanjing", needCaptcha = false, enabled = true),
        EduSchoolRowUi("whu", "武汉大学", "wuhan", needCaptcha = false, enabled = true),
        EduSchoolRowUi("hust", "华中科技大学", "huazhong", needCaptcha = true, enabled = true),
    )

    override suspend fun load(from: String): EduSchoolListState {
        val mode = EduSchoolMode.normalize(from)
        val rows = registry.map { row ->
            // 启用状态由设置键承载：键存在且为 "false" 即已移除
            val stored = store.settings["edu.enabled.${row.key}"]
            row.copy(enabled = stored != "false")
        }
        return EduSchoolListState(mode = mode, loading = false, all = rows)
    }

    override suspend fun setEnabled(key: String, enabled: Boolean): Boolean {
        val settingKey = "edu.enabled.$key"
        return if (enabled) {
            // 加入：删掉该键，回落为启用
            store.settings.remove(settingKey)
            store.settings[settingKey] == null
        } else {
            store.putSetting(settingKey, "false")
        }
    }
}

@Composable
fun rememberImportData(data: ImportData? = null): ImportData {
    val context = androidx.compose.ui.platform.LocalContext.current
    return data ?: remember(context) {
        com.workspace.timetable.ui.screens.course.data.CourseSecRepos.of(context).import
    }
}

@Composable
fun rememberEduSchoolListData(data: EduSchoolListData? = null): EduSchoolListData {
    val context = androidx.compose.ui.platform.LocalContext.current
    return data ?: remember(context) {
        com.workspace.timetable.ui.screens.course.data.CourseSecRepos.of(context).eduSchool
    }
}

/** CSV 模板列说明（17 §2.4 的 7 行）。 */
val CSV_COLUMN_HINTS: List<Triple<Int, String, String>> = listOf(
    Triple(1, "课程名", "高等数学"),
    Triple(2, "星期", "一 / 1"),
    Triple(3, "开始节次", "1"),
    Triple(4, "结束节次", "2"),
    Triple(5, "周次", "1-16"),
    Triple(6, "地点", "教三401"),
    Triple(7, "教师", "李明"),
)
