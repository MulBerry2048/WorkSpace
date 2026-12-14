package com.workspace.timetable.system.backup

import android.content.Context
import com.workspace.timetable.system.worker.AutoBackupResult
import com.workspace.timetable.system.worker.AutoBackupRunner
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [AutoBackupRunner] 的真实实现：把 `system/backup` 的 [BackupRepository.autoBackup] 接进每日维护任务。
 *
 * ### 为什么需要这一层（这是「孤儿接线」第 4 类的修复）
 * `BackupRepository.autoBackup(dir)` 早就实现好了（`BackupRepository.kt:627`），但
 * `AutoBackupRunner` 一直绑在 `NoopAutoBackupRunner` 上，于是：
 * - 每日维护任务照常运行、日志无异常；
 * - **自动备份从未真正执行过**；
 * - 用户以为有 7 份滚动备份，实际一份都没有。
 *
 * 这类缺陷之所以危险，是因为它不报错、不崩溃、不影响任何界面 —— 只在「真正需要恢复数据」
 * 那一刻才暴露，而那时已经晚了。
 *
 * ### 规格依据（逐条对到行号，不靠猜测）
 * - **51 §4.8 L440**：「存放目录 | 应用私有数据目录下的 `backup` 子目录（不进公共目录，
 *   自动备份没有用户在场、无法弹选择器）」
 * - **51 §4.8 L441**：「保留份数 | 最近 **7** 个 `.bak`」
 * - **51 §4.8 L442**：「裁剪判据 | 按**文件名**倒序排，保留前 7 个，其余删除。不按文件修改时间：
 *   部分系统上复制 / 解压会把修改时间重置成当前时间，按修改时间裁会把真正最新的备份删掉」
 * - **51 §4.8 L444**：「写入方式 | 先写 `<文件名>.tmp`，再把 tmp 改名成目标名」
 * - **51 §2.2 L54**：「任务返回值 | 恒为成功。维护任务失败重试只会让系统反复唤醒，
 *   真正的失败告知由「自动备份失败」这条设置记录承担」
 * - **51 §7 L565/L566**：写文件失败 / 字节为空或结果不成功 → 写失败记录
 *
 * ### 分工：本类只做「取目录 + 转结果」
 * 跳过判据、写 tmp 再改名、裁剪 7 份、失败删 tmp —— **全部已在 [BackupRepository.autoBackup] 内实现**，
 * 本类**不重复一遍**。重复实现会让两处逻辑分叉，而这类分叉不会在编译期暴露。
 *
 * ### 不写库
 * 本类自身不读写任何表。调用方 [com.workspace.timetable.system.worker.MaintenanceWorker]
 * 在成功后写 `app.lastBackupAt`、失败后写「自动备份失败」记录（51 §2.2 / §2.3）。
 */
@Singleton
class AutoBackupRunnerImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backupRepository: BackupRepository,
) : AutoBackupRunner {

    /**
     * 执行一次自动备份。
     *
     * @return [AutoBackupResult.success] 或 [AutoBackupResult.failure]（带可展示的原因）
     */
    override suspend fun run(): AutoBackupResult {
        // 51 §4.8 L440：私有数据目录下的 `backup` 子目录。
        // 用 filesDir 而不是 externalFilesDir —— 后者在部分设备可被卸载 / 拔卡，
        // 而「自动备份没有用户在场」，取不到目录时必须走失败路径而不是静默成功。
        val dir = File(context.filesDir, BackupNaming.AUTO_DIR)

        return when (val built = backupRepository.autoBackup(dir)) {
            is BackupBuildResult.Ok ->
                AutoBackupResult.success()

            // 51 §7 L565：写文件失败 / 字节为空 → 写失败记录，本次不算备份
            is BackupBuildResult.Err ->
                AutoBackupResult.failure(built.reason)
        }
    }
}
