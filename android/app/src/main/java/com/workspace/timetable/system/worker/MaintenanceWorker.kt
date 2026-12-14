package com.workspace.timetable.system.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.workspace.timetable.domain.repository.SettingsRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.repository.TodoRepository
import com.workspace.timetable.system.reminder.ReminderRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 每日维护任务（50 §1 表格末行 / 51 §2.2）。
 *
 * ### 单次执行内容（固定顺序，不得调换）
 * ① **全量重排提醒**（把 30 天窗口推进一天）；
 * ② **物理清理超过宽限期的软删行**（课程与待办，宽限 60 秒）；
 * ③ 若自动备份开关为开且今天尚未备份，则生成并写入一份 `.bak`。
 *
 * ### 恒返回成功
 * 51 §2.2 / 50 §7：维护任务失败重试只会让系统反复唤醒，真正的失败告知由
 * 「自动备份失败」这条设置记录承担。因此无论内部成败，[doWork] 都返回 `Result.success()`。
 *
 * ### 为什么提醒补排与自动备份合在一个任务里
 * 50 §10 第 14 条：维护任务只有一个，提醒补排与自动备份共用它。
 * 因此「关闭自动备份」不能取消任务，只能在任务内部读开关跳过第 ③ 步。
 *
 * ### 第 ③ 步的归属边界（S14 分工）
 * 自动备份的**字节生成、写文件、保留份数裁剪、失败记录**归 `system/backup`（51 号文档，
 * 由 eng-e-plan 承担）。本 Worker 只负责「到点该不该备、备份成功与否怎么记账」这三件事，
 * 通过 [AutoBackupRunner] 这个可空回调解耦：实现由备份模块通过 Hilt 提供，
 * 未提供时视为「自动备份不可用」，走失败记录分支而**不崩溃**。
 */
@HiltWorker
class MaintenanceWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val reminderRepository: ReminderRepository,
    private val settingsRepository: SettingsRepository,
    private val timetableRepository: TimetableRepository,
    private val todoRepository: TodoRepository,
    private val autoBackupRunner: AutoBackupRunner,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        // ① 全量重排提醒（50 §2.3「每日维护：周期任务每次执行时一次」）
        try {
            val count = reminderRepository.rescheduleAll(ReminderRepository.REASON_DAILY_MAINTENANCE)
            Log.i(TAG, "每日维护：提醒补排完成，注册 $count 条")
        } catch (e: Exception) {
            // 单步失败不阻断后续步骤，也不改变返回值
            Log.e(TAG, "每日维护：提醒补排失败", e)
        }

        // ② 物理清理超过宽限期的软删行（03 §7.4：软删时刻早于「当前时刻减 60 秒」）
        try {
            val before = System.currentTimeMillis() - SOFT_DELETE_GRACE_MS
            val courses = timetableRepository.purgeSoftDeletedCourses(before)
            val todos = todoRepository.purgeSoftDeletedTodos(before)
            Log.i(TAG, "每日维护：清理软删课程 $courses 行、待办 $todos 行")
        } catch (e: Exception) {
            Log.e(TAG, "每日维护：软删清理失败", e)
        }

        // ③ 自动备份（开关为开且今天尚未备份）
        try {
            maybeAutoBackup()
        } catch (e: Exception) {
            Log.e(TAG, "每日维护：自动备份失败", e)
        }

        // 恒返回成功：失败重试只会让系统反复唤醒（51 §2.2）
        return Result.success()
    }

    /**
     * 自动备份第 ③ 步。
     *
     * 「今天已备份」的判据（51 §2.2）：**「上次备份时间」换算到设备本地时区后的日期，
     * 等于今天的日期**。按日历日判而不是按「距上次不足 24 小时」——
     * 用户 23:50 手动导过，次日 00:10 任务醒来时按 24 小时判会跳过整天。
     *
     * 51 §10 第 10 条：`app.autoBackupFreq` 的 `daily` / `weekly` **只影响界面文案与
     * 「今天是否已备份」的检查，代码里没有按周跳过的分支**。本实现照此：不按周跳过。
     */
    private suspend fun maybeAutoBackup() {
        if (!settingsRepository.autoBackup()) {
            Log.i(TAG, "每日维护：自动备份开关为关，跳过")
            return
        }
        val today = LocalDate.now(ZoneId.systemDefault())
        val lastAt = settingsRepository.lastBackupAt()
        if (lastAt > 0L) {
            val lastDate = Instant.ofEpochMilli(lastAt).atZone(ZoneId.systemDefault()).toLocalDate()
            if (lastDate == today) {
                Log.i(TAG, "每日维护：今天已备份过（$lastDate），跳过")
                return
            }
        }
        val result = autoBackupRunner.run()
        if (result.isSuccess) {
            settingsRepository.setLastBackupAt(System.currentTimeMillis())
            settingsRepository.setAutoBackupError(null)
            Log.i(TAG, "每日维护：自动备份成功")
        } else {
            // 51 §2.3：写失败原因到设置表，下次进数据管理页显示
            settingsRepository.setAutoBackupError(result.errorMessage ?: AUTO_BACKUP_UNKNOWN_ERROR)
            Log.w(TAG, "每日维护：自动备份失败：${result.errorMessage}")
        }
    }

    companion object {
        private const val TAG = "MaintenanceWorker"

        /** 软删行物理清理宽限期：60 秒（03 §10.1 第 10 条、51 §4.10）。 */
        const val SOFT_DELETE_GRACE_MS: Long = 60_000L

        /** 自动备份失败原因的缺省文案（51 §7「缺省『未知错误』」）。 */
        const val AUTO_BACKUP_UNKNOWN_ERROR: String = "未知错误"
    }
}

/** 自动备份的执行结果（最小契约，实现方按 51 §4.8 返回）。 */
data class AutoBackupResult(
    val isSuccess: Boolean,
    val errorMessage: String? = null,
) {
    companion object {
        fun success(): AutoBackupResult = AutoBackupResult(true)
        fun failure(reason: String?): AutoBackupResult = AutoBackupResult(false, reason)
    }
}

/**
 * 自动备份执行入口（**接口先于实现**，保持最小）。
 *
 * Worker 只关心「备了没备成、失败原因是什么」，不关心备份怎么生成、存哪、保留几份。
 *
 * **生产绑定**：`di/DomainModule.bindAutoBackupRunner`
 * → [com.workspace.timetable.system.backup.AutoBackupRunnerImpl]
 * → 内部调 `BackupRepository.autoBackup(dir)`（51 §4.8）。
 *
 * **历史**：本接口曾绑 [NoopAutoBackupRunner]（恒失败），使「自动备份从未执行」而日志无异常。
 * 该类现标 `@Deprecated` 仅作可诊断兜底，不再进入生产绑定。
 */
fun interface AutoBackupRunner {
    suspend fun run(): AutoBackupResult
}

/**
 * 占位实现：`system/backup` 不可用时的可诊断兜底。
 *
 * **已不再被 Hilt 绑定**。生产绑定见 `di/DomainModule.bindAutoBackupRunner`
 * → [com.workspace.timetable.system.backup.AutoBackupRunnerImpl]。
 *
 * 保留本类的原因（而不是删除）：
 * 1. 它仍是「备份模块缺失」场景下的**可诊断兜底**——恒返回失败并给出明确原因，
 *    比让 DI 图直接缺失绑定要好；
 * 2. 单测与 `@Preview` 需要一个不发 IO 的替身；
 * 3. 删除会让 diff 变大，且可能打断他人对该符号的引用。
 *
 * ⚠️ **若哪天有人把它绑回去，自动备份会再次静默失效**——这正是「孤儿接线」第 4 类。
 * 回归检查：`di-check.ps1` 之外，可 `grep NoopAutoBackupRunner` 确认它不再出现在
 * `@Binds` 的实参位置。
 */
@Deprecated(
    message = "已被 system/backup/AutoBackupRunnerImpl 取代，不再绑定到 Hilt 图。生产路径请勿使用。",
    replaceWith = ReplaceWith(
        "AutoBackupRunnerImpl",
        "com.workspace.timetable.system.backup.AutoBackupRunnerImpl",
    ),
)
class NoopAutoBackupRunner @javax.inject.Inject constructor() : AutoBackupRunner {
    override suspend fun run(): AutoBackupResult =
        AutoBackupResult.failure("自动备份实现不可用（NoopAutoBackupRunner 是兜底占位，不应出现在生产绑定中）")
}
