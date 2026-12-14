package com.workspace.timetable.ui.screens.profile

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * 数据管理页（DataManageRoute）的**纯逻辑层**。
 *
 * 本页最容易踩的三处不是布局，而是：
 *  1. `tab` 参数**不消费**——全页固定四组同屏、无分栏（43 §1.2 / §9 第 4 条）；
 *  2. 只有 `.bak` 导出才更新「上次备份」，CSV 与日志**不得**更新（43 §9 第 8 条）；
 *  3. 清空全部数据后**必须保留**「上次备份」（43 §9 第 5 条）。
 *
 * 文档依据：`43_数据管理.md`。
 */

// ═══════════════════════════════════════════════════════════════════════════
// 一、备份范围四项（43 §3.7 / §9 第 11 条）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 备份范围四项。顺序固定，与范围弹框 1→4 行一一对应（43 §3.7），**不得重排**。
 */
enum class BackupScopeItem(val label: String) {
    USER_SETTINGS("用户设置"),
    TIMETABLE("课程表"),
    PLAN("重复计划日程"),
    TODO("待办"),
}

/**
 * 备份范围的四项勾选状态。默认全勾（43 §3.7「默认勾选」）。
 */
data class BackupScope(
    val userSettings: Boolean = true,
    val timetable: Boolean = true,
    val plan: Boolean = true,
    val todo: Boolean = true,
) {
    /** 已勾选的分项，按固定顺序。 */
    val selected: List<BackupScopeItem>
        get() = buildList {
            if (userSettings) add(BackupScopeItem.USER_SETTINGS)
            if (timetable) add(BackupScopeItem.TIMETABLE)
            if (plan) add(BackupScopeItem.PLAN)
            if (todo) add(BackupScopeItem.TODO)
        }

    /** 勾选个数。 */
    val selectedCount: Int get() = selected.size

    /** 四项全不勾时**导出按钮必须禁用**（43 §9 第 11 条）。 */
    val isEmpty: Boolean get() = selectedCount == 0

    /** 切换某一项，返回新状态。 */
    fun toggle(item: BackupScopeItem): BackupScope = when (item) {
        BackupScopeItem.USER_SETTINGS -> copy(userSettings = !userSettings)
        BackupScopeItem.TIMETABLE -> copy(timetable = !timetable)
        BackupScopeItem.PLAN -> copy(plan = !plan)
        BackupScopeItem.TODO -> copy(todo = !todo)
    }

    companion object {
        /** 全勾初值。 */
        val ALL: BackupScope = BackupScope()
    }
}

/** 「备份范围」行右值（43 §3.2）：四项全勾「全部 4 项」；1~3 项「N 项（a、b）」；全不勾「未选择」。 */
fun backupScopeValue(scope: BackupScope): String = when (scope.selectedCount) {
    0 -> "未选择"
    BackupScopeItem.entries.size -> "全部 ${BackupScopeItem.entries.size} 项"
    else -> "${scope.selectedCount} 项（${scope.selected.joinToString("、") { it.label }}）"
}

/** 「备份范围」行副行：已勾分项名以「、」连接；全未勾时为「至少勾选一项」（43 §3.2）。 */
fun backupScopeSubtitle(scope: BackupScope): String =
    if (scope.isEmpty) "至少勾选一项" else scope.selected.joinToString("、") { it.label }

/** 范围弹框正文（43 §3.6）。 */
const val SCOPE_DIALOG_INTRO = "至少勾选一项才能导出；恢复时按备份内实际分项逐项覆盖。"

/** 范围弹框全不勾时的红字（43 §3.6）：只提示，仍可点「确定」关框。 */
const val SCOPE_DIALOG_EMPTY_WARN = "至少要选一项"

// ═══════════════════════════════════════════════════════════════════════════
// 二、三条导出路径（43 §5.1 / §5.2 / §5.3 / §9 第 8 条）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 三条导出路径。
 *
 * [updatesLastBackup] 是硬规则：**只有** [BACKUP] 更新「上次备份」时间；
 * CSV 与日志**不得**更新（43 §9 第 8 条）——它们不是备份，更新会让界面显示
 * 「刚刚备份过」，用户据此认为数据安全，实际没有可用于恢复的文件。
 */
enum class ExportKind(
    val busyLabel: String,
    val successToast: String,
    val updatesLastBackup: Boolean,
) {
    BACKUP("正在导出", "已导出 %s", true),
    CSV("正在生成 CSV", "已导出 5 个 CSV", false),
    LOGS("正在打包日志", "已导出日志", false),
}

/** 忙碌态文案（43 §3.1 进度标签）。 */
object BusyLabel {
    const val EXPORTING = "正在导出"
    const val CSV = "正在生成 CSV"
    const val LOGS = "正在打包日志"
    const val READING_RESTORE = "正在读取备份"
    const val RESTORING = "正在恢复"
    const val CLEARING = "正在清空"
}

/** 忙碌时返回被拦的提示（43 §5.10）。 */
const val BUSY_BLOCKED_TOAST = "正在处理，请稍候"

/** 导出失败结果框标题（43 §5.1 第 2 步）。 */
const val EXPORT_FAILED_TITLE = "导出失败"

/** 导出失败且仓库未给文案时的兜底正文。 */
const val EXPORT_FAILED_FALLBACK = "无法生成备份文件"

/** 恢复失败结果框标题（43 §5.5）。 */
const val RESTORE_FAILED_TITLE = "恢复失败"

/**
 * `.bak` 文件名：`backup-<yyMMdd>_v<短版本名>.bak`（43 §5.1 文件名规则）。
 *
 * 日期段取**设备本地日期**；版本段取构建产物的短版本名，**不得**写死任何具体版本号。
 * 行副行与真实文件名必须用同一函数拼，否则两处会因时区或格式差异对不上。
 */
fun backupFileName(date: LocalDate, shortVersionName: String): String =
    "backup-${date.format(BACKUP_DATE_FMT)}_v$shortVersionName.bak"

/** 「导出全部数据」行副行：`生成 <文件名>`（43 §3.2）。 */
fun backupFileSubtitle(date: LocalDate, shortVersionName: String): String =
    "生成 ${backupFileName(date, shortVersionName)}"

/** CSV 包文件名：`workspace-<yyyyMMdd>-<HHmm>.zip`（43 §5.2）。 */
fun csvFileName(now: LocalDateTime): String =
    "workspace-${now.format(CSV_DATE_FMT)}-${now.format(CSV_TIME_FMT)}.zip"

/** 日志包文件名：`workspace-logs-<yyyyMMdd>-<HHmm>.zip`（43 §5.3）。 */
fun logsFileName(now: LocalDateTime): String =
    "workspace-logs-${now.format(CSV_DATE_FMT)}-${now.format(CSV_TIME_FMT)}.zip"

private val BACKUP_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyMMdd", Locale.US)
private val CSV_DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US)
private val CSV_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HHmm", Locale.US)

/** 「上次备份」右值的时间格式（43 §4.2）。 */
private val LAST_BACKUP_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

/**
 * 「上次备份」右值（43 §4.2）：
 * 加载中「读取中…」；≤0「从未备份」；否则本地时区 `yyyy-MM-dd HH:mm`。
 */
fun lastBackupText(lastBackupAtMillis: Long, loading: Boolean): String = when {
    loading -> "读取中…"
    lastBackupAtMillis <= 0L -> "从未备份"
    else -> LocalDateTime.ofInstant(
        java.time.Instant.ofEpochMilli(lastBackupAtMillis),
        java.time.ZoneId.systemDefault(),
    ).format(LAST_BACKUP_FMT)
}

// ═══════════════════════════════════════════════════════════════════════════
// 三、自动备份（43 §5.6 / §9 第 15 条）
// ═══════════════════════════════════════════════════════════════════════════

/** 自动备份频率。 */
enum class BackupFrequency(val storage: String, val label: String) {
    DAILY(ProfileKeys.FREQ_DAILY, "每天"),
    WEEKLY(ProfileKeys.FREQ_WEEKLY, "每周"),
    ;

    companion object {
        /** 「daily」→ 每天；其余一律每周（43 §4.2「频率文本」）。 */
        fun fromStorage(raw: String?): BackupFrequency =
            if (raw?.trim() == ProfileKeys.FREQ_DAILY) DAILY else WEEKLY
    }
}

/** 频率行右值（43 §4.2）。 */
fun frequencyText(freq: BackupFrequency): String = freq.label

/** 自动备份开关副行（43 §3.2，逐字）。 */
const val AUTO_BACKUP_SUBTITLE = "每天或每周自动生成一份 .bak，保留 7 个（系统择机执行，不保证整点）"

/**
 * 自动备份的**保留份数固定 7 个**，界面只以副行文案告知，**不提供调节入口**（43 §5.6）。
 * 声明成常量是为了让「文档说 7、代码也 7」这件事可被一眼核对。
 */
const val AUTO_BACKUP_KEEP_COUNT = 7

/** 通知权限未授予行的标题与副行（43 §3.2）。 */
const val NOTIFICATION_MISSING_TITLE = "通知权限未授予"
const val NOTIFICATION_MISSING_SUBTITLE = "备份仍会按时执行，但不会弹出备份结果通知"

/** 开启自动备份的两条提示（43 §5.6）。 */
fun autoBackupEnabledToast(freq: BackupFrequency): String = "自动备份已开启 · ${freq.label}"

/** 关闭自动备份的提示。 */
const val AUTO_BACKUP_DISABLED_TOAST = "自动备份已关闭，手动导出仍可用"

/** 未授通知权限时的追加提示。 */
const val NOTIFICATION_PERMISSION_TOAST = "需要通知权限才能提示备份结果"

/** 改频率的两条提示。 */
fun frequencyChangedToast(freq: BackupFrequency): String = "频率已改为${freq.label}"

/** 频率弹框标题与正文（43 §3.6）。 */
const val FREQ_DIALOG_TITLE = "自动备份频率"

fun frequencyDialogBody(freq: BackupFrequency): String = "${freq.label}自动备份一份"

// ═══════════════════════════════════════════════════════════════════════════
// 四、恢复（43 §5.4 / §5.5 / §9 第 6、7、9 条）
// ═══════════════════════════════════════════════════════════════════════════

/** 恢复模式两种。 */
enum class RestoreMode { MERGE, OVERWRITE }

/**
 * 恢复确认框的三枚按钮，**顺序固定为「取消 → 合并 → 覆盖全部数据」**（43 §9 第 6 条）。
 *
 * 取消必须在最左（破坏性动作放最左会被当成默认安全项点掉），
 * 覆盖全部数据必须在最右并用危险色，合并用常规色（合并不丢数据，上红字会让用户不敢用）。
 */
enum class RestoreAction(val label: String, val danger: Boolean) {
    CANCEL("取消", false),
    MERGE("合并", false),
    OVERWRITE("覆盖全部数据", true),
}

/** 恢复确认框标题（43 §3.6）。 */
const val RESTORE_DIALOG_TITLE = "将从备份恢复"

/**
 * 恢复确认框正文（43 §5.4 逐字拼装）：
 * 第 1 段「备份内含：」+ 分项名以「 / 」连接；
 * 空行；
 * 第 2 段「这些分项将被备份中的内容替换（当前 N 条 → 备份 M 条）；备份里没有的分项保持本地不变。」；
 * 条件追加段：恢复前自动备份为关时，空一行后追加注意句。
 */
fun restoreDialogBody(
    includedItems: List<BackupScopeItem>,
    currentCount: Int,
    backupCount: Int,
    backupBeforeRestore: Boolean,
): String {
    val names = includedItems.joinToString(" / ") { it.label }
    val builder = StringBuilder()
    builder.append("备份内含：").append(names).append('\n')
    builder.append('\n')
    builder.append("这些分项将被备份中的内容替换（当前 ").append(currentCount)
        .append(" 条 → 备份 ").append(backupCount)
        .append(" 条）；备份里没有的分项保持本地不变。")
    if (!backupBeforeRestore) {
        builder.append('\n').append('\n')
        builder.append("注意：已关闭「恢复前自动备份」，本次不会先备份当前数据。")
    }
    return builder.toString()
}

/** 合并模式成功标题（43 §5.5）：`新增 X 项，跳过 Y 项（已存在）`。 */
fun restoreMergedTitle(added: Int, skipped: Int): String = "新增 $added 项，跳过 $skipped 项（已存在）"

/** 覆盖模式成功标题（43 §5.5）：`恢复 N 条`。 */
fun restoreOverwrittenTitle(total: Int): String = "恢复 $total 条"

/** 合并成功正文。 */
const val RESTORE_MERGED_BODY = "已把备份里本地没有的条目补进来；同 id 的条目保持本地原样，设置项未改动"

/** 覆盖成功正文。 */
const val RESTORE_OVERWRITTEN_BODY = "数据已从备份恢复"

/** 失败且回滚成功正文（43 §9 第 9 条：只有回滚真的成功才允许写「已还原」）。 */
const val RESTORE_FAILED_ROLLED_BACK = "恢复失败，已还原到恢复前状态"

/** 失败且回滚未成功正文模板（43 §5.5）。 */
fun restoreFailedUnrecovered(reason: String?): String =
    "${reason ?: "备份文件已损坏"}（未能自动还原，请从快照或备份恢复）"

/** 备份内含分项名为空时的兜底（不应出现，防御性）。 */
const val RESTORE_NO_ITEMS = "备份内含：（无分项）"

/** 备份文件体积上限 64 MB（43 §7.2）。 */
const val BACKUP_MAX_BYTES: Long = 64L * 1024L * 1024L

/** 体积超限提示（43 §7.2）。 */
const val BACKUP_TOO_LARGE_TOAST = "备份文件过大（上限 64 MB），请选择正确的 .bak 文件"

/** 文件无法读取提示（43 §7.2）。 */
const val BACKUP_UNREADABLE_TOAST = "文件无法读取，可能已被移动或删除"

/** 解析失败正文（43 §7.2）。 */
const val BACKUP_INVALID_BODY = "不是有效的备份文件"

// ═══════════════════════════════════════════════════════════════════════════
// 五、清理（43 §5.7 / §5.8 / §5.9 / §4.2 输入匹配）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 清空确认的判定关键字，**6 个字符**（43 §3.9 表）。
 *
 * 注意文档两处表述要一起读：关键字是「确认清空」四个字（占 4 个字符），
 * 而 43 §3.9 的「判定关键字」行写「6 个字符」是它把引号与两个字的「输入」也算进去的旧口径。
 * 真正参与比较的是 [CLEAR_KEYWORD] 这一串，去首尾空格后**完全相等**才算匹配。
 */
const val CLEAR_KEYWORD = "确认清空"

/** 清空确认输入框占位（43 §3.9）。 */
const val CLEAR_INPUT_HINT = "输入「确认清空」以继续"

/** 输入不匹配提示（43 §3.9）。 */
const val CLEAR_INPUT_MISMATCH = "请输入完整四个字"

/** 清空确认框标题、正文（43 §3.6 / §5.8）。 */
const val CLEAR_DIALOG_TITLE = "清空全部数据？"
const val CLEAR_DIALOG_BODY = "这会删除本机所有课程、计划、待办与工程，且无法撤销。"

/**
 * 清空确认按钮是否可点（43 §4.2「输入匹配」）：
 * 输入去首尾空格后等于 [CLEAR_KEYWORD] 才可点。**必须靠按钮禁用表达**「输入不对」，
 * 不得在回调里静默返回（43 §9 第 10 条）。
 */
fun clearInputMatches(raw: String): Boolean = raw.trim() == CLEAR_KEYWORD

/** 输入不匹配红字是否出现：仅当输入非空且不匹配时（43 §3.9）。 */
fun showClearMismatch(raw: String): Boolean = raw.isNotEmpty() && !clearInputMatches(raw)

/** 清除已完成待办的确认框标题（43 §5.7）。 */
fun clearDoneDialogTitle(count: Int): String = "清除 $count 条已完成待办？"

/** 清除已完成待办正文。 */
const val CLEAR_DONE_BODY = "此操作不可撤销。"

/** 清除已完成待办执行后的提示。 */
fun clearDoneToast(count: Int): String = "已清除 $count 条"

/** 清除缓存确认框标题（43 §5.9）。 */
fun clearCacheDialogTitle(sizeText: String): String = "清除 $sizeText 缓存？"

/** 清除缓存正文（43 §9 第 18 条：必须写明只删临时文件与图片缓存）。 */
const val CLEAR_CACHE_BODY = "仅清除临时文件与图片缓存，不会删除课程、计划、待办与日志。"

/** 清除缓存执行后的提示。 */
fun clearCacheToast(sizeText: String): String = "已清除 $sizeText 缓存"

/** 清空完成提示（43 §5.8）。 */
const val CLEAR_ALL_TOAST = "已清空"

/** 已完成待办行右值（43 §4.2）。 */
fun doneTodoCountText(count: Int): String = "$count 条"

/** 结果框单按钮文案（43 §3.6）。 */
const val RESULT_DIALOG_OK = "知道了"

// ═══════════════════════════════════════════════════════════════════════════
// 六、存储分项（43 §3.5 / §6.3 / §6.4 / §9 第 20 条）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 五个存储分项，**顺序与颜色序列固定**：蓝（课程）→ 紫（计划）→ 绿（待办）→ 橙（附件）→ 灰蓝（缓存）。
 *
 * [colorIndex] 只表达「第几个色」，真实颜色由界面从令牌取——本文件不出现任何颜色值。
 */
enum class StorageItem(val label: String, val colorIndex: Int) {
    COURSE("课程", 0),
    PLAN("计划", 1),
    TODO("待办", 2),
    ATTACHMENT("附件", 3),
    CACHE("缓存", 4),
}

/** 一个存储分项的体积。 */
data class StorageEntry(val item: StorageItem, val bytes: Long)

/**
 * 按五项条数与缓存实占算出存储分项（43 §6.3 / §6.4）。
 *
 * 附件体积**恒为 0 B**（本版本无附件存储），但**仍占一行**——「这一项没有数据」本身是信息
 * （43 §9 第 20 条：为 0 时不得隐藏该行，只是不画竖条）。
 */
fun storageEntries(
    courseCount: Int,
    planCount: Int,
    todoCount: Int,
    cacheBytes: Long,
): List<StorageEntry> = listOf(
    StorageEntry(StorageItem.COURSE, courseCount.coerceAtLeast(0) * StorageEstimate.BYTES_PER_COURSE),
    StorageEntry(StorageItem.PLAN, planCount.coerceAtLeast(0) * StorageEstimate.BYTES_PER_PLAN),
    StorageEntry(StorageItem.TODO, todoCount.coerceAtLeast(0) * StorageEstimate.BYTES_PER_TODO),
    StorageEntry(StorageItem.ATTACHMENT, 0L),
    StorageEntry(StorageItem.CACHE, cacheBytes.coerceAtLeast(0L)),
)

/** 五项体积之和 = 占用空间总计（43 §6.4）。 */
fun storageTotalText(entries: List<StorageEntry>): String =
    StorageEstimate.format(entries.sumOf { it.bytes })

/**
 * 分项竖条高度占比（43 §3.5）：高 24dp × 占比，**下限 4dp**；该分项为 0 时**不画条**。
 *
 * @return 0f 表示不画；否则为 [0.16, 1] 区间内的比例（4/24 ≈ 0.1667 为下限）。
 */
fun storageBarRatio(bytes: Long, total: Long): Float {
    if (bytes <= 0L || total <= 0L) return 0f
    val raw = bytes.toFloat() / total.toFloat()
    val minRatio = 4f / 24f
    return if (raw < minRatio) minRatio else raw.coerceAtMost(1f)
}

/** 备份文件位置标签（43 §3.5）。 */
const val BACKUP_DIR_LABEL = "备份文件位置"

/**
 * 备份文件位置展示：`<应用私有目录>/files/backup/`（43 §3.5）。
 *
 * **只读文本，不提供打开文件夹入口**（43 §1.3 / §9 第 16 条）：
 * 各设备私有目录前缀不同，界面用运行时绝对路径，文档示例里不写死前缀。
 */
fun backupDirText(privateDirAbsolutePath: String): String =
    "$privateDirAbsolutePath/files/backup/"

/** 分组的四个标题（43 §2.2）。 */
object DataGroupTitle {
    const val BACKUP = "备份"
    const val RESTORE = "恢复"
    const val CLEAR = "清理"
    const val STORAGE = "存储"
}

/** 页面标题（43 §1.2）。 */
const val DATA_MANAGE_TITLE = "我的数据"

/**
 * `tab` 参数的**声明保留但不消费**说明（43 §9 第 4 条）。
 *
 * 本函数恒用 [DataManageRoute] 的默认值，且**不参与任何分支**；
 * 存在的唯一目的是让「参数只表达入口语义」这件事在代码里可被检索到，
 * 避免后来的人以为漏了分栏实现。
 */
const val DATA_TAB_UNCONSUMED_NOTE =
    "DataManageRoute.tab 只表达入口语义：本页固定四组同屏、无分栏，不存在第二个 tab 的内容可写（43 §1.2 / §9 第 4 条）"
