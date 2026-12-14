package com.workspace.timetable.system.backup

import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * 备份容器的物理形态与四项校验链（`文档/51_备份与恢复.md` §4.1 / §4.6）。
 *
 * ============================================================================
 * 容器形态（51 §4.1 逐条落地）
 * ============================================================================
 * | 项 | 值 | 落点 |
 * |---|---|---|
 * | 扩展名 | `.bak` | [BackupNaming.EXTENSION] |
 * | 实际容器 | 标准 zip（deflate） | [BackupZip.write] |
 * | 条目时间戳 | **全部写 0** | [ZipEntry.setTime] 传 0，保证同数据两次导出字节一致 |
 * | 编码 | JSON UTF-8，非 ASCII 直接写（不 `\uXXXX`） | [BackupJson] |
 * | JSON 排版 | 无缩进、无换行美化 | [BackupJson] |
 * | 不加密 | 无任何密码/密钥字段 | 本文件无加密代码 |
 * | 条目顺序 | `meta.json` → settings → timetables → plans → todos | [BackupZip.write] |
 * | 空分项 | **不写该条目**（不是写空列表） | [BackupZip.write] 的 `if (body != null)` |
 * | 格式版本 | `formatVersion = 1` | [BackupMeta.FORMAT_VERSION] |
 * | 库结构版本 | `schemaVersion = 1`（备份格式代次，**不是** `AppInfo.DB_VERSION`） | [BackupMeta.SCHEMA_VERSION] |
 *
 * ============================================================================
 * 校验链：8 步，顺序不可调整（51 §4.6）
 * ============================================================================
 * 文档正文说「四项校验」，但表格实际列了 **8 步**（1–8）。**顺序错了会漏检**，
 * 因此按表格的 1→8 严格执行，每一步失败即拒绝整份备份：
 *
 * 1. 压缩包本身可逐条目读出 → `不是有效的压缩包`
 * 2. 条目里有 `meta.json` → `缺少 meta.json`
 * 3. `meta.json` 可解析 → `meta.json 解析失败`
 * 4. `formatVersion` 恰等于 1 → `备份格式版本不支持`（附实际值）
 * 5. `schemaVersion` 落在 1..1 → `数据库版本超出支持范围`（附实际值）
 * 6. 清单里每条 `bytes` 与实读字节数相等 → `分项文件大小不符`（附文件名/期望/实际）
 * 7. 清单里每条 `sha256` 与实读字节的 SHA-256 相等 → `分项文件校验失败`（附文件名）
 * 8. 各条 `sha256` 按顺序用 `\n` 连接后再 SHA-256，等于 `checksum` → `整体校验失败（文件清单被篡改）`
 *
 * 补充规则（51 §4.6 四条）：
 *  - 清单登记但压缩包里没有 → `缺少分项文件`（附文件名）
 *  - `checksum` 为空串 → **跳过第 8 项**（兼容早期备份）
 *  - 只有清单登记过的条目被当作分项读取；包里多余条目**不读**
 *  - 条数清单从 `meta.json` 读，**不依赖分项文件是否存在**
 */

/** 备份范围四项（51 §4.3 界面分项）。 */
enum class BackupScope(val wireName: String, val displayName: String) {
    SETTINGS("settings", "用户设置"),
    TIMETABLES("timetables", "课程表"),
    PLANS("plans", "重复计划日程"),
    TODOS("todos", "待办"),
    ;

    companion object {
        /** 容器分项写入顺序（51 §4.1：settings → timetables → plans → todos）。 */
        val WRITE_ORDER: List<BackupScope> = listOf(SETTINGS, TIMETABLES, PLANS, TODOS)

        fun ofWire(name: String): BackupScope? = entries.firstOrNull { it.wireName == name }
    }
}

/** 容器内四个分项文件的固定名（51 §4.1）。 */
object BackupEntries {
    const val META = "meta.json"
    const val SETTINGS = "settings.json"
    const val TIMETABLES = "timetables.json"
    const val PLANS = "plans.json"
    const val TODOS = "todos.json"

    fun fileOf(scope: BackupScope): String = when (scope) {
        BackupScope.SETTINGS -> SETTINGS
        BackupScope.TIMETABLES -> TIMETABLES
        BackupScope.PLANS -> PLANS
        BackupScope.TODOS -> TODOS
    }
}

/** 文件清单的一条（51 §4.1：`name` 含扩展名 / `bytes` / `sha256` 小写十六进制）。 */
data class BackupFileInfo(
    val name: String,
    val bytes: Long,
    val sha256: String,
)

/**
 * 九个计数位置（51 §4.5）。
 *
 * **「未包含用空而非 0」是硬约束**：默认 0 会让序列化器把「没有这一项」写成 0，
 * 恢复时分不清「备份里是空的」与「备份里没有这一项」。因此全部用 `Int?`，null = 未包含。
 */
data class BackupItemCounts(
    val settings: Int? = null,
    val timetables: Int? = null,
    val schedules: Int? = null,
    val courses: Int? = null,
    val plans: Int? = null,
    val planInstances: Int? = null,
    val projects: Int? = null,
    val todos: Int? = null,
    val deliverables: Int? = null,
) {
    /**
     * 总条数口径（51 §4.5）：`settings + courses + plans + todos` 四项相加。
     *
     * **不含** schedules / planInstances / projects / deliverables。
     * 界面「当前 N 条 → 备份 M 条」与结果框都用它。
     */
    val total: Int
        get() = (settings ?: 0) + (courses ?: 0) + (plans ?: 0) + (todos ?: 0)
}

/** 容器元信息（51 §4.1 的 `meta.json` 结构）。 */
data class BackupMeta(
    val formatVersion: Int = FORMAT_VERSION,
    val schemaVersion: Int = SCHEMA_VERSION,
    val appVersion: String = "",
    val createdAt: Long = 0L,
    val files: List<BackupFileInfo> = emptyList(),
    val itemCounts: BackupItemCounts = BackupItemCounts(),
    /** 汇总校验；空串表示跳过后第 8 步（兼容早期备份）。 */
    val checksum: String = "",
) {
    /** 备份实际含有的分项（由清单里登记的文件名反推）。 */
    val scopes: Set<BackupScope>
        get() = files.mapNotNull { info ->
            BackupScope.entries.firstOrNull {
                it != BackupScope.SETTINGS && BackupEntries.fileOf(it) == info.name
            } ?: if (info.name == BackupEntries.SETTINGS) BackupScope.SETTINGS else null
        }.toSet()

    companion object {
        /** 51 §4.1：格式版本恰等于 1。 */
        const val FORMAT_VERSION: Int = 1

        /** 51 §4.1：库结构代次（备份格式所对应的代次，**不是** AppInfo.DB_VERSION=8）。 */
        const val SCHEMA_VERSION: Int = 1

        /** 51 §4.1：压缩包内条目时间戳全部写 0。 */
        const val ENTRY_TIME: Long = 0L

        /** 51 §4.2：恢复时可接受的备份文件体积上限 64 MB。 */
        const val MAX_BYTES: Long = 64L * 1024L * 1024L
    }
}

/** 校验失败的分类（51 §4.6 的拒绝原因文案）。 */
sealed interface BackupFailure {
    /** 第 1 项：不是有效压缩包。 */
    data object NotZip : BackupFailure

    /** 第 2 项：缺 meta.json。 */
    data object MetaMissing : BackupFailure

    /** 第 3 项：meta.json 解析失败。 */
    data object MetaUnreadable : BackupFailure

    /** 第 4 项：formatVersion 不是 1。 */
    data class FormatUnsupported(val actual: Int) : BackupFailure

    /** 第 5 项：schemaVersion 超出 1..1。 */
    data class SchemaOutOfRange(val actual: Int) : BackupFailure

    /** 清单登记但包里缺失。 */
    data class PartMissing(val name: String) : BackupFailure

    /** 第 6 项：bytes 不符。 */
    data class SizeMismatch(val name: String, val expected: Long, val actual: Long) : BackupFailure

    /** 第 7 项：sha256 不符。 */
    data class DigestMismatch(val name: String) : BackupFailure

    /** 第 8 项：汇总校验不符。 */
    data object ChecksumMismatch : BackupFailure

    /**
     * **事务内约束冲突**（外键断裂、唯一索引冲突等数据自相矛盾）。
     *
     * 这一项与前面八步的性质不同：前八步都是容器层的检查，能在写库**之前**拦下；
     * 本项只在把数据真正写进主库时才会暴露（例如 `course.scheduleId` 指向不存在的
     * schedule、`period` 的 `(timetableId, indexNum)` 重复）。
     *
     * 之所以单列而不是笼统报「恢复失败」：用户看到「恢复失败」会以为是自己操作错了、
     * 反复重试；看到「数据校验未通过」才知道**是备份文件本身的问题**，重试无用。
     *
     * @param detail 底层异常信息，供日志与结果框正文使用
     */
    data class DataInvalid(val detail: String) : BackupFailure

    /** 文件超过 64 MB（51 §4.2）。 */
    data object TooLarge : BackupFailure

    /** 用户单位的外显文案（与 51 §4.6 逐字一致）。 */
    val message: String
        get() = when (this) {
            NotZip -> "不是有效的压缩包"
            MetaMissing -> "缺少 meta.json"
            MetaUnreadable -> "meta.json 解析失败"
            is FormatUnsupported -> "备份格式版本不支持（$actual）"
            is SchemaOutOfRange -> "数据库版本超出支持范围（$actual）"
            is PartMissing -> "缺少分项文件（$name）"
            is SizeMismatch -> "分项文件大小不符（$name，期望 $expected 实际 $actual）"
            is DigestMismatch -> "分项文件校验失败（$name）"
            ChecksumMismatch -> "整体校验失败（文件清单被篡改）"
            is DataInvalid -> "数据校验未通过（$detail）"
            TooLarge -> "备份文件过大（上限 64 MB），请选择正确的 .bak 文件"
        }
}

/** 校验通过后的解包结果：分项名 → 该分项的 JSON 原文。 */
data class BackupUnpacked(
    val meta: BackupMeta,
    val bodies: Map<BackupScope, String>,
)

/** 校验结果：要么解包成功，要么带失败原因。 */
sealed interface BackupVerifyResult {
    data class Ok(val unpacked: BackupUnpacked) : BackupVerifyResult
    data class Err(val failure: BackupFailure) : BackupVerifyResult
}

/**
 * 容器的打包、解包与 SHA-256 工具。
 *
 * 全部是纯字节操作，**不碰数据库、不碰文件系统**（51 §1「只生成字节，不写文件」）。
 */
object BackupZip {

    /**
     * 打包（51 §4.1）：先 `meta.json`，再按 settings → timetables → plans → todos
     * 写**实际存在**的分项；条目时间戳全部写 0。
     *
     * @param bodies 只包含范围内的分项；范围外的分项不得出现在这里
     * @param meta 元信息；本函数会按实际写入的字节重算 `files` 与 `checksum` 后写入
     */
    fun write(bodies: Map<BackupScope, String>, meta: BackupMeta): ByteArray {
        // 先算清单：条目名与字节数、sha256 都按最终写入的 UTF-8 字节算
        val infos = BackupScope.WRITE_ORDER.mapNotNull { scope ->
            val body = bodies[scope] ?: return@mapNotNull null
            val bytes = body.toByteArray(Charsets.UTF_8)
            BackupFileInfo(
                name = BackupEntries.fileOf(scope),
                bytes = bytes.size.toLong(),
                sha256 = sha256Hex(bytes),
            )
        }
        val checksum = checksumOf(infos)
        val finalMeta = meta.copy(files = infos, checksum = checksum)
        val metaJson = BackupJson.encodeMeta(finalMeta)

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            // ① meta.json 必须在最前（51 §4.1 条目顺序）
            zip.putNextEntry(entryOf(BackupEntries.META))
            zip.write(metaJson.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            // ② 分项按固定顺序，空分项整条不写
            for (scope in BackupScope.WRITE_ORDER) {
                val body = bodies[scope] ?: continue
                zip.putNextEntry(entryOf(BackupEntries.fileOf(scope)))
                zip.write(body.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /**
     * 解包 + 八步校验（51 §4.6，**顺序不可调整**）。
     *
     * 每一步失败立即返回，不继续后续检查——顺序反了会漏检（例如先查摘要再查大小，
     * 大小不符的文件可能在摘要阶段报出误导性的原因）。
     */
    fun verify(bytes: ByteArray): BackupVerifyResult {
        // 上限 64 MB（51 §4.2）：调用方可能已判过一次，这里再判一次兜底
        if (bytes.size > BackupMeta.MAX_BYTES) {
            return BackupVerifyResult.Err(BackupFailure.TooLarge)
        }

        // ── 第 1 步：压缩包本身可逐条目读出 ──────────────────────────────
        val raw: Map<String, ByteArray> = try {
            readAllEntries(bytes)
        } catch (e: Exception) {
            return BackupVerifyResult.Err(BackupFailure.NotZip)
        }

        // ── 第 2 步：条目里有 meta.json ──────────────────────────────────
        val metaBytes = raw[BackupEntries.META]
            ?: return BackupVerifyResult.Err(BackupFailure.MetaMissing)

        // ── 第 3 步：meta.json 可解析 ────────────────────────────────────
        val meta = try {
            BackupJson.decodeMeta(String(metaBytes, Charsets.UTF_8))
        } catch (e: Exception) {
            return BackupVerifyResult.Err(BackupFailure.MetaUnreadable)
        }

        // ── 第 4 步：formatVersion 恰等于 1 ──────────────────────────────
        if (meta.formatVersion != BackupMeta.FORMAT_VERSION) {
            return BackupVerifyResult.Err(BackupFailure.FormatUnsupported(meta.formatVersion))
        }

        // ── 第 5 步：schemaVersion 落在 1..1 ─────────────────────────────
        if (meta.schemaVersion != BackupMeta.SCHEMA_VERSION) {
            return BackupVerifyResult.Err(BackupFailure.SchemaOutOfRange(meta.schemaVersion))
        }

        // ── 第 6 步：逐文件字节数相等 ────────────────────────────────────
        // 先查「清单登记但包里缺失」，它严格来说在 6 之前，但 51 §4.6 把它列在补充规则里
        for (info in meta.files) {
            if (!raw.containsKey(info.name)) {
                return BackupVerifyResult.Err(BackupFailure.PartMissing(info.name))
            }
        }
        for (info in meta.files) {
            val actual = raw.getValue(info.name).size.toLong()
            if (actual != info.bytes) {
                return BackupVerifyResult.Err(
                    BackupFailure.SizeMismatch(info.name, info.bytes, actual),
                )
            }
        }

        // ── 第 7 步：逐文件 sha256 相等 ──────────────────────────────────
        for (info in meta.files) {
            val actual = sha256Hex(raw.getValue(info.name))
            if (!actual.equals(info.sha256, ignoreCase = true)) {
                return BackupVerifyResult.Err(BackupFailure.DigestMismatch(info.name))
            }
        }

        // ── 第 8 步：汇总校验；checksum 为空串时跳过（兼容早期备份）────────
        if (meta.checksum.isNotEmpty()) {
            val expected = checksumOf(meta.files)
            if (!expected.equals(meta.checksum, ignoreCase = true)) {
                return BackupVerifyResult.Err(BackupFailure.ChecksumMismatch)
            }
        }

        // 只读清单登记过的条目，包里多余条目**不读**（51 §4.6 补充规则 3）
        val bodies = BackupScope.entries.mapNotNull { scope ->
            val name = BackupEntries.fileOf(scope)
            if (meta.files.none { it.name == name }) return@mapNotNull null
            val body = raw[name] ?: return@mapNotNull null
            scope to String(body, Charsets.UTF_8)
        }.toMap()

        return BackupVerifyResult.Ok(BackupUnpacked(meta = meta, bodies = bodies))
    }

    /**
     * 只解 `meta.json`，**不做后续校验**（51 §3.2 第 5 步恢复确认框用）。
     *
     * 确认框只需要「备份内含哪几个分项 + 条数」，此时还没到真正恢复，
     * 不该因为某个分项摘要不符就把整个确认框拦掉——那会让用户在确认阶段就看到
     * 「校验失败」，而他还没决定要不要恢复。
     */
    fun peekMeta(bytes: ByteArray): BackupMeta? {
        if (bytes.size > BackupMeta.MAX_BYTES) return null
        return try {
            val raw = readAllEntries(bytes)
            val metaBytes = raw[BackupEntries.META] ?: return null
            BackupJson.decodeMeta(String(metaBytes, Charsets.UTF_8))
        } catch (e: Exception) {
            null
        }
    }

    /** 逐条目读出 zip；任何结构错误都抛异常，由调用方转成第 1 步失败。 */
    private fun readAllEntries(bytes: ByteArray): Map<String, ByteArray> {
        val result = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry: ZipEntry = zip.nextEntry ?: break
                if (entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }
                // 读放大保护（51 §4.2）：单条读到上限 + 1 字节即停
                val chunk = ByteArrayOutputStream()
                val buffer = ByteArray(READ_CHUNK)
                var total = 0L
                while (true) {
                    val n = zip.read(buffer)
                    if (n <= 0) break
                    total += n
                    if (total > BackupMeta.MAX_BYTES) {
                        throw IllegalStateException("条目超过体积上限")
                    }
                    chunk.write(buffer, 0, n)
                }
                result[entry.name] = chunk.toByteArray()
                zip.closeEntry()
            }
        }
        return result
    }

    /** 条目时间戳固定 0（51 §4.1），保证同数据两次导出字节完全一致。 */
    private fun entryOf(name: String): ZipEntry = ZipEntry(name).apply {
        time = BackupMeta.ENTRY_TIME
    }

    /** 汇总校验：各条 `sha256` 按顺序用 `\n` 连接后再取 SHA-256（51 §4.6 第 8 项）。 */
    fun checksumOf(files: List<BackupFileInfo>): String {
        val joined = files.joinToString("\n") { it.sha256 }
        return sha256Hex(joined.toByteArray(Charsets.UTF_8))
    }

    /** SHA-256 小写十六进制（51 §4.1「文件清单每条」）。 */
    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
        }
        return sb.toString()
    }

    private const val READ_CHUNK = 64 * 1024
    private val HEX = "0123456789abcdef".toCharArray()
}

/** 文件名规则（51 §4.4 / 43 §5.1）。 */
object BackupNaming {
    const val EXTENSION = ".bak"

    /** CSV zip 与日志 zip 的扩展名（52 §4.1 / 43 §5.3）。 */
    const val ZIP_EXTENSION = ".zip"

    /** 恢复前快照的固定名（51 §4.9，内部用、无界面入口）。 */
    const val RESTORE_SNAPSHOT = "恢复前快照.bak"

    /** 自动备份目录名（51 §4.8：应用私有数据目录下的 `backup` 子目录）。 */
    const val AUTO_DIR = "backup"

    /** 自动备份保留份数（51 §4.8：最近 7 个）。 */
    const val AUTO_KEEP = 7

    /**
     * `.bak` 文件名：`backup-<yyMMdd>_v<应用版本>.bak`（51 §4.4 / 43 §5.1）。
     *
     * 版本段**取构建产物的实际版本名**（`AppInfo.VERSION_NAME`），界面里不得写死。
     */
    fun bakFileName(yyMMdd: String, appVersion: String): String =
        "backup-${yyMMdd}_v${appVersion}$EXTENSION"

    /** CSV zip 文件名：`workspace-<yyyyMMdd>-<HHmm>.zip`（51 §4.4 / 43 §5.2）。 */
    fun csvZipFileName(yyyyMMdd: String, HHmm: String): String =
        "workspace-$yyyyMMdd-$HHmm$ZIP_EXTENSION"

    /** 日志 zip 文件名：`workspace-logs-<yyyyMMdd>-<HHmm>.zip`（51 §4.4 / 43 §5.3）。 */
    fun logZipFileName(yyyyMMdd: String, HHmm: String): String =
        "workspace-logs-$yyyyMMdd-$HHmm$ZIP_EXTENSION"

    /** 自动备份写入用的临时文件名（51 §4.8：先写 `.tmp` 再改名）。 */
    fun tmpOf(fileName: String): String = "$fileName.tmp"
}
