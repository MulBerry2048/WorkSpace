package com.workspace.timetable.ui.screens.course.data

import com.workspace.timetable.ui.screens.course.EduPreviewOutcome
import com.workspace.timetable.ui.screens.course.ImportData
import com.workspace.timetable.ui.screens.course.ImportOutcome
import com.workspace.timetable.ui.screens.course.state.ImportResult

/**
 * 17 导入页的**真库实现**（`ImportRoute` → 导入课程）。
 *
 * ## 第 1 轮（骨架轮）：全部返回「服务不可用」的安全结果
 *
 * 导入是本簇唯一**会产生大量数据写入**的入口，骨架轮绝不能伪造成功
 * （伪造会让人误以为导入了 N 门课）。因此：
 * - CSV / 备份 / 教务：返回 [ImportOutcome.Failed]，页面提示失败并留在本页；
 * - 学校列表启用态：读返回内置清单、写 no-op。
 *
 * 路由参数 `defaultSource` / `returnTo` **声明保留但不消费**（00 §8）。
 */
class DaoImportRepo(
    timetableRepo: com.workspace.timetable.domain.repository.TimetableRepository,
    configRepo: com.workspace.timetable.domain.repository.TimetableConfigRepository,
    settingsStore: com.workspace.timetable.data.settings.SettingsStore,
    settingsRepo: com.workspace.timetable.domain.repository.SettingsRepository,
) : CourseSecDaoBase(timetableRepo, configRepo, settingsStore, settingsRepo), ImportData {

    /**
     * 解析并导入 CSV。
     *
     * 【第 2 轮要读/写】
     * - 前置 `TimetableRepository.ensureWritableSchedule()`
     * - 逐行解析 7 列（课程名/星期/开始节/结束节/周次/地点/教师），周次支持 `1-16`/`1,3,5`/`1-8,10`
     * - **有成功行且失败清单非空 → 返回 `PartialReady`，此时一行都不写库**（17 §4.1）
     * - 全部成功 → `upsertCourses(list)`；`ImportColors.at(index)` 轮转七色
     *
     * 【本轮】返回 Failed，不写库。
     */
    override suspend fun importCsv(content: String): ImportOutcome =
        ImportOutcome.Failed("导入通道尚未接入，请稍后重试")

    /**
     * 部分失败后的「仅导入成功项」。
     *
     * 【第 2 轮要写】把解析阶段暂存的成功行 `upsertCourses` 落库。
     *
     * 【本轮】返回 0 条已完成，不写库。
     */
    override suspend fun importPartial(): ImportOutcome =
        ImportOutcome.Failed("导入通道尚未接入，请稍后重试")

    /**
     * 备份恢复（覆盖式）。
     *
     * 【第 2 轮要写】走 eng-a-core 的备份恢复通道（`settingsRepo.replaceAll` 等）。
     *
     * 【本轮】返回 Failed，不写库。
     */
    override suspend fun restoreBackup(ok: Boolean): ImportOutcome =
        ImportOutcome.Failed("备份恢复通道尚未接入，请稍后重试")

    /**
     * 教务登录并预览。
     *
     * 【第 2 轮】需要抓取通道（网络 + 登录态），属独立模块；本轮明确返回失败而非空成功，
     * 避免把「教务没接」伪装成「本学期没课」。
     */
    override suspend fun eduPreview(schoolKey: String, schoolName: String): EduPreviewOutcome =
        EduPreviewOutcome.Failed("教务模块暂未接入抓取通道")

    /** 【第 2 轮】写库。本轮返回 Failed。 */
    override suspend fun eduCommit(): ImportOutcome =
        ImportOutcome.Failed("教务模块暂未接入抓取通道")
}
