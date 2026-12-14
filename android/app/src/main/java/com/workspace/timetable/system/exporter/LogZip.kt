package com.workspace.timetable.system.exporter

import com.workspace.timetable.system.backup.BackupNaming
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 「导出日志」的 zip 字节生成（`43_数据管理.md` §5.3 / `51_备份与恢复.md` §4.4）。
 *
 * ## 为什么这个文件在 `system/exporter/` 而不在页面里
 *
 * 43 §5.3 第 3 档要求「导出的日志 zip 默认文件名 `workspace-logs-<yyyyMMdd>-<HHmm>.zip`」。
 * 但工程里**没有任何仓库提供日志打包入口**：
 * - `system/backup/BackupRepository` 只管 `.bak`（51 §1「只生成字节」不涉及日志）；
 * - `system/exporter/ExportRepository` 只管 CSV（52 §3.1）；
 * - `core/log/AppLogger` 只负责**写**日志与**列出**日志文件，不负责打包。
 *
 * 因此这里补一个**最小的、只做一件事**的入口：把日志目录里的文件原样打进 zip。
 * 它属导出域（与 CSV 同一个包），符合「页面不写打包逻辑」的分层约束。
 * 若将来 `AppLogger` 自己长了打包方法，本文件可整份删除、调用点改一行。
 *
 * ## 三条照规格落地的边界
 *
 * 1. **只打包日志目录下的文件**，不递归、不夹带数据库与缓存（43 §5.3「内容边界」）；
 * 2. **目录为空时包内是一个说明文件**，正文「暂无日志记录。」——因此「能导出」与「有日志」
 *    是两件事：行的可点性只按「目录下有没有文件」判（43 §5.3 末段）；
 * 3. **不更新「上次备份」**：只有 `.bak` 算备份（43 §9 第 8 条）。
 */
object LogZip {

    /** 日志目录为空时包内说明文件的条目名（43 §5.3：包内是一个说明文件）。 */
    const val EMPTY_NOTE_ENTRY: String = "readme.txt"

    /** 说明文件正文（43 §5.3 逐字）。 */
    const val EMPTY_NOTE_BODY: String = "暂无日志记录。"

    /**
     * 打包日志文件。
     *
     * @param files 日志目录下的文件（由 `AppLogger.listLogFiles` 提供，新→旧）
     * @return zip 字节；**永不为空**——没有日志时包内仍有 [EMPTY_NOTE_ENTRY]
     */
    fun build(files: List<File>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val readable = files.filter { it.isFile }
            if (readable.isEmpty()) {
                zip.putNextEntry(ZipEntry(EMPTY_NOTE_ENTRY))
                zip.write(EMPTY_NOTE_BODY.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            } else {
                for (file in readable) {
                    // 单个文件读失败不中断整包（日志是诊断材料，缺一份也要能导出其余）
                    val bytes = runCatching { file.readBytes() }.getOrNull() ?: continue
                    zip.putNextEntry(entryOf(file))
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }
        return out.toByteArray()
    }

    /**
     * 日志 zip 的默认文件名：`workspace-logs-<yyyyMMdd>-<HHmm>.zip`（43 §5.3 / 51 §4.4）。
     *
     * 日期时间取**设备本地**时刻；与 `BackupNaming.logZipFileName` 同一规则，
     * 这里直接转发它，避免两处格式各写一遍。
     */
    fun fileName(now: java.time.LocalDateTime): String = BackupNaming.logZipFileName(
        yyyyMMdd = now.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")),
        HHmm = now.format(java.time.format.DateTimeFormatter.ofPattern("HHmm")),
    )

    /**
     * 条目名：**只取文件名**（不写绝对路径）。
     *
     * 绝对路径进 zip 会泄露设备目录结构，且解压时会在目标机造出无意义的深层目录，
     * 与「只打包日志目录下的文件」的边界不符。
     */
    private fun entryOf(file: File): ZipEntry = ZipEntry(file.name)
}
