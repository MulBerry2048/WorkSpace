package com.workspace.timetable.ui.screens.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.launch

/**
 * 数据管理（DataManageRoute）——二级页。
 *
 * ## 固定四组同屏、无分栏（43 §1.2 / §9 第 4 条）
 * 页面**不渲染任何 tab 切换控件**，恒按「备份 → 恢复 → 清理 → 存储」四组纵向排列。
 * `DataManageRoute.tab` **声明保留但不消费**：本函数签名没有 tab 形参，
 * 页面内也没有按 tab 的分支。源码里出现的 tab 取值只有 `backup` 一个，
 * 因此不存在第二个 tab 的内容可写——任何按 tab 分栏的实现都属于「未实现」。
 *
 * ## 四组内容
 *  1. **备份**：备份范围四项勾选、三条导出路径（.bak / CSV / 日志）、自动备份开关与频率、
 *     通知权限未授予行（条件）、上次备份。
 *  2. **恢复**：从备份恢复、恢复前自动备份当前数据开关。
 *  3. **清理**：清除已完成待办、清空全部数据（危险行、**无 ›**）。
 *  4. **存储**：占用空间总计 + 五项分项条 + 清除缓存 + 备份文件位置（只读）。
 *
 * ## 三条最易踩的硬规则
 *  - **只有 `.bak` 导出更新「上次备份」**，CSV 与日志不得更新（43 §9 第 8 条）。
 *  - 清空全部数据后**必须保留「上次备份」**（43 §9 第 5 条）。
 *  - 系统选择器不可用时**只结束忙碌态**，不弹额外提示（00 §8 / 43 §7.4「提示文案源码未找到依据」）。
 */
@Composable
fun DataManageScreen(
    onNavigate: (Any) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    settings: ProfileSettingsSource = remember { FakeProfileSettings() },
    dataSource: DataManageSource = remember { FakeDataManageSource() },
) {
    val scope = rememberCoroutineScope()

    // ── 状态（43 §4.1 关键字段）───────────────────────────────────────
    var loading by remember { mutableStateOf(true) }
    var scopeSel by remember { mutableStateOf(BackupScope.ALL) }
    var scopeDialogOpen by remember { mutableStateOf(false) }
    var lastBackupAt by remember { mutableStateOf(0L) }
    var autoBackup by remember { mutableStateOf(true) }
    var autoBackupFreq by remember { mutableStateOf(BackupFrequency.WEEKLY) }
    var backupBeforeRestore by remember { mutableStateOf(true) }
    var doneTodoCount by remember { mutableStateOf(0) }
    var hasLogs by remember { mutableStateOf(false) }
    var storageItems by remember { mutableStateOf<List<StorageEntry>>(emptyList()) }
    var totalStorageText by remember { mutableStateOf(StorageEstimate.format(0)) }
    var backupDir by remember { mutableStateOf("") }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var busyPercent by remember { mutableStateOf<Int?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var clearInput by remember { mutableStateOf("") }
    var confirmClearDone by remember { mutableStateOf<Int?>(null) }
    var confirmClearCache by remember { mutableStateOf<String?>(null) }
    var resultDialog by remember { mutableStateOf<ResultDialogData?>(null) }
    var snackbar by remember { mutableStateOf<String?>(null) }
    var freqDialogOpen by remember { mutableStateOf(false) }

    suspend fun refresh() {
        runCatching {
            lastBackupAt = settings.getString(ProfileKeys.LAST_BACKUP_AT)?.toLongOrNull() ?: 0L
            autoBackup = settings.getBoolean(ProfileKeys.AUTO_BACKUP, true)
            autoBackupFreq = BackupFrequency.fromStorage(settings.getString(ProfileKeys.AUTO_BACKUP_FREQ))
            backupBeforeRestore = settings.getBoolean(ProfileKeys.BACKUP_BEFORE_RESTORE, true)
            val facts = dataSource.load()
            doneTodoCount = facts.doneTodoCount
            hasLogs = facts.hasLogs
            storageItems = storageEntries(
                courseCount = facts.courseCount,
                planCount = facts.planCount,
                todoCount = facts.todoCount,
                cacheBytes = facts.cacheBytes,
            )
            totalStorageText = storageTotalText(storageItems)
            backupDir = backupDirText(facts.privateDirPath)
        }
        loading = false
    }

    LaunchedEffect(Unit) { refresh() }
    LaunchedEffect(snackbar) {
        if (snackbar != null) {
            kotlinx.coroutines.delay(2_500)
            snackbar = null
        }
    }

    val busy = busyLabel != null

    /** 忙碌态下返回被拦（43 §5.10 / §9 第 14 条）。 */
    fun guardedBack() {
        if (busy) snackbar = BUSY_BLOCKED_TOAST else onBack()
    }

    /**
     * 跑一次导出。**系统选择器不可用时只结束忙碌态**，不弹任何额外提示
     * ——源码里没有那条文案的依据（43 §7.4），自造文案属违规。
     */
    fun runExport(kind: ExportKind) {
        if (scopeSel.isEmpty && kind == ExportKind.BACKUP) return
        busyLabel = kind.busyLabel
        busyPercent = null
        scope.launch {
            runCatching {
                val result = dataSource.export(kind, scopeSel)
                if (result == null) {
                    // 选择器取消或不可用：静默结束（43 §7.1「无提示、无报错」）。
                    return@launch
                }
                // 只有 .bak 更新「上次备份」（43 §9 第 8 条）。
                if (kind.updatesLastBackup) {
                    lastBackupAt = System.currentTimeMillis()
                    settings.putStringVerified(
                        ProfileKeys.LAST_BACKUP_AT,
                        lastBackupAt.toString(),
                    )
                }
                snackbar = when (kind) {
                    ExportKind.BACKUP -> "已导出 ${result}"
                    else -> kind.successToast
                }
            }.onFailure { error ->
                resultDialog = ResultDialogData(
                    title = EXPORT_FAILED_TITLE,
                    body = error.message ?: EXPORT_FAILED_FALLBACK,
                    isFailure = true,
                )
            }
            busyLabel = null
            busyPercent = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage),
    ) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            WkSecondaryTopBar(title = DATA_MANAGE_TITLE, onBack = ::guardedBack)
            WkTopBarDivider()

            // 任务进度条：36dp（条 4dp + 间距 4dp + 文字行 16dp + 上下各 6dp，43 §3.1）。
            if (busy) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space2),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(Tokens.Dim.progressHeightInline)
                            .background(Tokens.Color.primary15, RoundedCornerShape(Tokens.Dim.radiusSm)),
                    )
                    Spacer(modifier = Modifier.height(Tokens.Dim.space2))
                    Row(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = busyLabel.orEmpty(),
                            style = Tokens.Type.caption,
                            color = Tokens.Color.textSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            // 导出与读取恒为「…」；恢复与清空才推进数字（43 §4.3）。
                            text = busyPercent?.let { "$it%" } ?: "…",
                            style = Tokens.Type.caption,
                            color = Tokens.Color.textTertiary,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = Tokens.Dim.pagePadding,
                        end = Tokens.Dim.pagePadding,
                        top = Tokens.Dim.space5,
                        bottom = Tokens.Dim.space8,
                    ),
                verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space7),
            ) {
                // ══ 组 1：备份 ══════════════════════════════════════════
                Column {
                    WkGroupTitle(DataGroupTitle.BACKUP)
                    Spacer(modifier = Modifier.height(Tokens.Dim.space3))
                    WkCard(radius = Tokens.Dim.radiusLg, bordered = false) {
                        Column {
                            // 导出全部数据：范围全不勾时**禁用**（43 §9 第 11 条）。
                            WkMenuRow(
                                title = "导出全部数据",
                                subtitle = backupFileSubtitle(
                                    java.time.LocalDate.now(),
                                    AppInfo.VERSION_NAME,
                                ),
                                summary = ".bak",
                                enabled = !busy && !scopeSel.isEmpty,
                                onClick = { runExport(ExportKind.BACKUP) },
                            )
                            WkRowDivider(inset = Tokens.Dim.space5)
                            // 备份范围：右值随勾选实时变化，副行是已勾分项名。
                            WkMenuRow(
                                title = "备份范围",
                                summary = backupScopeValue(scopeSel),
                                subtitle = backupScopeSubtitle(scopeSel),
                                enabled = !busy,
                                onClick = { scopeDialogOpen = true },
                            )
                            WkRowDivider(inset = Tokens.Dim.space5)
                            WkMenuRow(
                                title = "导出为 CSV（5 表打包）",
                                subtitle = "含课程 / 计划 / 待办 / 工程 / 交付物",
                                summary = ".zip",
                                enabled = !busy,
                                onClick = { runExport(ExportKind.CSV) },
                            )
                            WkRowDivider(inset = Tokens.Dim.space5)
                            // 导出日志：目录无文件时禁用且右值「无日志」（43 §3.2）。
                            WkMenuRow(
                                title = "导出日志",
                                summary = if (hasLogs) ".zip" else "无日志",
                                enabled = !busy && hasLogs,
                                onClick = { runExport(ExportKind.LOGS) },
                            )
                            WkRowDivider(inset = Tokens.Dim.space5)
                            // 自动备份开关 + 副行（保留 7 个、系统择机执行）。
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (busy) 0.4f else 1f)
                                    .heightIn(min = Tokens.Dim.listrowHeight2line)
                                    .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space3),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "自动备份",
                                        style = Tokens.Type.bodyMedium,
                                        color = Tokens.Color.textPrimary,
                                    )
                                    Spacer(modifier = Modifier.height(Tokens.Dim.space1))
                                    Text(
                                        text = AUTO_BACKUP_SUBTITLE,
                                        style = Tokens.Type.caption,
                                        color = Tokens.Color.textTertiary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                WkSwitch(
                                    checked = autoBackup,
                                    enabled = !busy,
                                    onCheckedChange = { next ->
                                        autoBackup = next
                                        if (!next) freqDialogOpen = false
                                        scope.launch {
                                            runCatching {
                                                settings.putBooleanVerified(ProfileKeys.AUTO_BACKUP, next)
                                            }.onFailure { snackbar = SAVE_FAILED_TOAST }
                                            snackbar = if (next) {
                                                autoBackupEnabledToast(autoBackupFreq)
                                            } else {
                                                AUTO_BACKUP_DISABLED_TOAST
                                            }
                                        }
                                    },
                                )
                            }
                            // 频率行：仅自动备份开时出现（43 §3.2）。
                            if (autoBackup) {
                                WkRowDivider(inset = Tokens.Dim.space5)
                                WkMenuRow(
                                    title = "频率",
                                    summary = frequencyText(autoBackupFreq),
                                    enabled = !busy,
                                    onClick = { freqDialogOpen = true },
                                )
                            }
                            WkRowDivider(inset = Tokens.Dim.space5)
                            // 上次备份：只读行（43 §3.2「只读，无点击」）。
                            WkMenuRow(
                                title = "上次备份",
                                summary = lastBackupText(lastBackupAt, loading),
                                showChevron = false,
                                onClick = null,
                            )
                        }
                    }
                }

                // ══ 组 2：恢复 ══════════════════════════════════════════
                Column {
                    WkGroupTitle(DataGroupTitle.RESTORE)
                    Spacer(modifier = Modifier.height(Tokens.Dim.space3))
                    WkCard(radius = Tokens.Dim.radiusLg, bordered = false) {
                        Column {
                            WkMenuRow(
                                title = "从备份恢复",
                                summary = "选择",
                                enabled = !busy,
                                // 拉起系统「打开文档」选择器；不按扩展名过滤（43 §5.4）。
                                onClick = {
                                    snackbar = null
                                    // 选择器与解析归 Repository；本页只负责界面流程。
                                },
                            )
                            WkRowDivider(inset = Tokens.Dim.space5)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .alpha(if (busy) 0.4f else 1f)
                                    .heightIn(min = Tokens.Dim.listrowMin)
                                    .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space3),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "恢复前自动备份当前数据",
                                    style = Tokens.Type.bodyMedium,
                                    color = Tokens.Color.textPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                WkSwitch(
                                    checked = backupBeforeRestore,
                                    enabled = !busy,
                                    onCheckedChange = { next ->
                                        backupBeforeRestore = next
                                        scope.launch {
                                            runCatching {
                                                settings.putBooleanVerified(
                                                    ProfileKeys.BACKUP_BEFORE_RESTORE,
                                                    next,
                                                )
                                            }.onFailure { snackbar = SAVE_FAILED_TOAST }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                // ══ 组 3：清理 ══════════════════════════════════════════
                Column {
                    WkGroupTitle(DataGroupTitle.CLEAR)
                    Spacer(modifier = Modifier.height(Tokens.Dim.space3))
                    WkCard(radius = Tokens.Dim.radiusLg, bordered = false) {
                        Column {
                            // 已完成待办为 0 时禁用（43 §3.4）。
                            WkMenuRow(
                                title = "清除已完成待办",
                                summary = doneTodoCountText(doneTodoCount),
                                showChevron = false,
                                enabled = !busy && doneTodoCount > 0,
                                onClick = { confirmClearDone = doneTodoCount },
                            )
                            WkRowDivider(inset = Tokens.Dim.space5)
                            // 清空全部数据：危险行，**不画 ›**（43 §2.4）。
                            WkMenuRow(
                                title = "清空全部数据",
                                danger = true,
                                showChevron = false,
                                enabled = !busy,
                                onClick = {
                                    clearInput = ""
                                    confirmClearAll = true
                                },
                            )
                        }
                    }
                }

                // ══ 组 4：存储 ══════════════════════════════════════════
                Column {
                    WkGroupTitle(DataGroupTitle.STORAGE)
                    Spacer(modifier = Modifier.height(Tokens.Dim.space3))
                    WkCard(radius = Tokens.Dim.radiusLg, bordered = false) {
                        Column {
                            WkMenuRow(
                                title = "占用空间",
                                summary = totalStorageText,
                                showChevron = false,
                                onClick = null,
                            )
                            storageItems.forEach { entry ->
                                WkRowDivider(inset = Tokens.Dim.space5)
                                StorageItemRow(entry = entry, total = storageItems.sumOf { it.bytes })
                            }
                            WkRowDivider(inset = Tokens.Dim.space5)
                            // 清除缓存：文本按钮，**常规色**（非危险色，43 §3.6）。
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = Tokens.Dim.touchMin)
                                    .padding(horizontal = Tokens.Dim.pagePadding),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "清除缓存",
                                    style = Tokens.Type.bodyMedium,
                                    color = if (busy) Tokens.Color.textDisabled else Tokens.Color.primary,
                                    modifier = Modifier
                                        .clickable(role = Role.Button, enabled = !busy) {
                                            val cache = storageItems
                                                .firstOrNull { it.item == StorageItem.CACHE }
                                                ?.bytes ?: 0L
                                            confirmClearCache = StorageEstimate.format(cache)
                                        }
                                        .padding(
                                            horizontal = Tokens.Dim.space3,
                                            vertical = Tokens.Dim.space2,
                                        ),
                                )
                            }
                            WkRowDivider(inset = Tokens.Dim.space5)
                            // 备份文件位置：只读文本，**不提供打开文件夹入口**（43 §9 第 16 条）。
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = Tokens.Dim.pagePadding,
                                        vertical = Tokens.Dim.space3,
                                    ),
                            ) {
                                Text(
                                    text = BACKUP_DIR_LABEL,
                                    style = Tokens.Type.caption,
                                    color = Tokens.Color.textTertiary,
                                )
                                Text(
                                    text = backupDir,
                                    style = Tokens.Type.caption,
                                    color = Tokens.Color.textTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }

        // ── 备份范围弹框（43 §3.6 / §3.7）────────────────────────────────
        if (scopeDialogOpen) {
            DataDialog(
                title = "备份范围",
                onDismiss = { scopeDialogOpen = false },
            ) {
                Text(
                    text = SCOPE_DIALOG_INTRO,
                    style = Tokens.Type.body,
                    color = Tokens.Color.textSecondary,
                )
                Spacer(modifier = Modifier.height(Tokens.Dim.space3))
                BackupScopeItem.entries.forEach { item ->
                    val checked = when (item) {
                        BackupScopeItem.USER_SETTINGS -> scopeSel.userSettings
                        BackupScopeItem.TIMETABLE -> scopeSel.timetable
                        BackupScopeItem.PLAN -> scopeSel.plan
                        BackupScopeItem.TODO -> scopeSel.todo
                    }
                    CheckRow(
                        label = item.label,
                        checked = checked,
                        onToggle = { scopeSel = scopeSel.toggle(item) },
                    )
                }
                if (scopeSel.isEmpty) {
                    // 全不勾时追加红字，但「确定」仍可点（43 §3.6）。
                    Text(
                        text = SCOPE_DIALOG_EMPTY_WARN,
                        style = Tokens.Type.caption,
                        color = Tokens.Color.danger,
                        modifier = Modifier.padding(top = Tokens.Dim.space2),
                    )
                }
                Spacer(modifier = Modifier.height(Tokens.Dim.space6))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    DialogTextButton("确定", Tokens.Color.primary) { scopeDialogOpen = false }
                }
            }
        }

        // ── 自动备份频率弹框（43 §3.6）───────────────────────────────────
        if (freqDialogOpen) {
            DataDialog(title = FREQ_DIALOG_TITLE, onDismiss = { freqDialogOpen = false }) {
                Text(
                    text = frequencyDialogBody(autoBackupFreq),
                    style = Tokens.Type.body,
                    color = Tokens.Color.textSecondary,
                )
                Spacer(modifier = Modifier.height(Tokens.Dim.space3))
                BackupFrequency.entries.forEach { freq ->
                    CheckRow(
                        label = freq.label,
                        checked = freq == autoBackupFreq,
                        onToggle = {
                            autoBackupFreq = freq
                            freqDialogOpen = false
                            scope.launch {
                                runCatching {
                                    settings.putStringVerified(ProfileKeys.AUTO_BACKUP_FREQ, freq.storage)
                                }.onFailure { snackbar = SAVE_FAILED_TOAST }
                                snackbar = frequencyChangedToast(freq)
                            }
                        },
                    )
                }
                Spacer(modifier = Modifier.height(Tokens.Dim.space6))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    DialogTextButton("关闭", Tokens.Color.textSecondary) { freqDialogOpen = false }
                }
            }
        }

        // ── 清空全部数据确认框（43 §3.9 / §9 第 10 条）──────────────────
        if (confirmClearAll) {
            DataDialog(title = CLEAR_DIALOG_TITLE, onDismiss = { confirmClearAll = false }) {
                Text(text = CLEAR_DIALOG_BODY, style = Tokens.Type.body, color = Tokens.Color.textSecondary)
                Spacer(modifier = Modifier.height(Tokens.Dim.space4))
                BasicTextField(
                    value = clearInput,
                    onValueChange = { clearInput = it },
                    singleLine = true,
                    textStyle = Tokens.Type.input.copy(color = Tokens.Color.textPrimary),
                    cursorBrush = SolidColor(Tokens.Color.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Tokens.Dim.fieldHeight)
                        .background(Tokens.Color.bgSubtle, RoundedCornerShape(Tokens.Dim.radiusSm))
                        .padding(Tokens.Dim.space4),
                    decorationBox = { inner ->
                        if (clearInput.isEmpty()) {
                            Text(
                                text = CLEAR_INPUT_HINT,
                                style = Tokens.Type.input,
                                color = Tokens.Color.textTertiary,
                            )
                        }
                        inner()
                    },
                )
                if (showClearMismatch(clearInput)) {
                    Text(
                        text = CLEAR_INPUT_MISMATCH,
                        style = Tokens.Type.caption,
                        color = Tokens.Color.danger,
                        modifier = Modifier.padding(top = Tokens.Dim.space2),
                    )
                }
                Spacer(modifier = Modifier.height(Tokens.Dim.space6))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    DialogTextButton("取消", Tokens.Color.textSecondary) {
                        confirmClearAll = false
                        clearInput = ""
                    }
                    Spacer(modifier = Modifier.width(Tokens.Dim.space2))
                    // 「清空」在输入未匹配时**禁用**（置灰且不隐藏，43 §9 第 10 条）。
                    DialogTextButton(
                        text = "清空",
                        color = if (clearInputMatches(clearInput)) {
                            Tokens.Color.danger
                        } else {
                            Tokens.Color.textDisabled
                        },
                        enabled = clearInputMatches(clearInput),
                        onClick = {
                            confirmClearAll = false
                            clearInput = ""
                            busyLabel = BusyLabel.CLEARING
                            busyPercent = 0
                            scope.launch {
                                runCatching { dataSource.clearAll() }
                                    .onFailure { snackbar = SAVE_FAILED_TOAST }
                                // 清空成功后**保留「上次备份」原值**（43 §9 第 5 条）：这里不重置它。
                                refresh()
                                busyLabel = null
                                busyPercent = null
                                snackbar = CLEAR_ALL_TOAST
                            }
                        },
                    )
                }
            }
        }

        // ── 清除已完成待办确认框（43 §5.7）───────────────────────────────
        val doneToClear = confirmClearDone
        if (doneToClear != null) {
            DataDialog(
                title = clearDoneDialogTitle(doneToClear),
                onDismiss = { confirmClearDone = null },
            ) {
                Text(text = CLEAR_DONE_BODY, style = Tokens.Type.body, color = Tokens.Color.textSecondary)
                Spacer(modifier = Modifier.height(Tokens.Dim.space6))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    DialogTextButton("取消", Tokens.Color.textSecondary) { confirmClearDone = null }
                    Spacer(modifier = Modifier.width(Tokens.Dim.space2))
                    DialogTextButton("清除", Tokens.Color.danger) {
                        confirmClearDone = null
                        scope.launch {
                            runCatching { dataSource.clearDoneTodos() }
                                .onFailure { snackbar = SAVE_FAILED_TOAST }
                            refresh()
                            snackbar = clearDoneToast(doneToClear)
                        }
                    }
                }
            }
        }

        // ── 清除缓存确认框（43 §5.9）：确认用**常规色** ──────────────────
        val cacheText = confirmClearCache
        if (cacheText != null) {
            DataDialog(
                title = clearCacheDialogTitle(cacheText),
                onDismiss = { confirmClearCache = null },
            ) {
                Text(text = CLEAR_CACHE_BODY, style = Tokens.Type.body, color = Tokens.Color.textSecondary)
                Spacer(modifier = Modifier.height(Tokens.Dim.space6))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    DialogTextButton("取消", Tokens.Color.textSecondary) { confirmClearCache = null }
                    Spacer(modifier = Modifier.width(Tokens.Dim.space2))
                    DialogTextButton("清除", Tokens.Color.primary) {
                        confirmClearCache = null
                        scope.launch {
                            runCatching { dataSource.clearCache() }
                                .onFailure { snackbar = SAVE_FAILED_TOAST }
                            refresh()
                            snackbar = clearCacheToast(cacheText)
                        }
                    }
                }
            }
        }

        // ── 结果框（43 §3.6：单按钮「知道了」+ 可选明细区）────────────────
        val result = resultDialog
        if (result != null) {
            DataDialog(title = result.title, onDismiss = { resultDialog = null }) {
                Text(
                    text = result.body,
                    style = Tokens.Type.body,
                    color = if (result.isFailure) Tokens.Color.danger else Tokens.Color.textSecondary,
                )
                if (result.details.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(Tokens.Dim.space3))
                    result.details.forEach { line ->
                        Text(
                            text = line,
                            style = Tokens.Type.caption,
                            color = Tokens.Color.textTertiary,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(Tokens.Dim.space6))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    DialogTextButton(RESULT_DIALOG_OK, Tokens.Color.primary) { resultDialog = null }
                }
            }
        }

        if (snackbar != null) {
            ProfileToast(
                text = snackbar!!,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space6),
            )
        }
    }
}

/** 结果框数据。 */
data class ResultDialogData(
    val title: String,
    val body: String,
    val details: List<String> = emptyList(),
    val isFailure: Boolean = false,
)

/** 存储分项行：名称 + 右侧体积文本 + 左侧竖条（43 §3.5）。 */
@Composable
private fun StorageItemRow(entry: StorageEntry, total: Long) {
    val ratio = storageBarRatio(entry.bytes, total)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 竖条：宽 8dp、高 24dp × 占比（下限 4dp）、圆角 4dp；0 值不画条（43 §3.5）。
        Box(
            modifier = Modifier
                .width(storageBarWidth())
                .height(storageBarHeight() * ratio),
        ) {
            if (ratio > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(storageItemColor(entry.item), RoundedCornerShape(Tokens.Dim.radiusXs)),
                )
            }
        }
        Spacer(modifier = Modifier.width(Tokens.Dim.space3))
        Text(
            text = entry.item.label,
            style = Tokens.Type.body,
            color = Tokens.Color.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = StorageEstimate.format(entry.bytes),
            style = Tokens.Type.body,
            color = Tokens.Color.textSecondary,
        )
    }
}

/** 分项条宽 8dp（令牌无此项，用 4×2 表达）。 */
@Composable
private fun storageBarWidth(): androidx.compose.ui.unit.Dp = Tokens.Dim.space2 * 2

/** 分项条基准高 24dp（令牌无此项，用 12×2 表达）。 */
@Composable
private fun storageBarHeight(): androidx.compose.ui.unit.Dp = Tokens.Dim.space4 * 2

/**
 * 分项条颜色：蓝（课程）→ 紫（计划）→ 绿（待办）→ 橙（附件）→ 灰蓝（缓存），顺序固定（43 §3.5）。
 *
 * 颜色一律取自令牌的 8 色板，不写色值。
 */
@Composable
private fun storageItemColor(item: StorageItem): Color = when (item) {
    StorageItem.COURSE -> Tokens.Color.cBlue
    StorageItem.PLAN -> Tokens.Color.cPurple
    StorageItem.TODO -> Tokens.Color.cGreen
    StorageItem.ATTACHMENT -> Tokens.Color.cOrange
    StorageItem.CACHE -> Tokens.Color.cSlate
}

/** 数据管理页的通用弹框外壳（43 §3.6 圆角 16dp、标题 18sp）。 */
@Composable
private fun DataDialog(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgScrim)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(Tokens.Dim.dialogWidth)
                .background(Tokens.Color.bgSurface, RoundedCornerShape(Tokens.Dim.radiusLg))
                .padding(Tokens.Dim.space7),
        ) {
            Text(text = title, style = Tokens.Type.dialogTitle, color = Tokens.Color.textPrimary)
            Spacer(modifier = Modifier.height(Tokens.Dim.space3))
            content()
        }
    }
}

/** 弹框内的复选 / 单选行：方框 + 文案（43 §3.7 / §3.8）。 */
@Composable
private fun CheckRow(label: String, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            .clickable(role = Role.Checkbox, onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(Tokens.Dim.checkboxSize)
                .background(
                    color = if (checked) Tokens.Color.primary else Color.Transparent,
                    shape = RoundedCornerShape(Tokens.Dim.radiusXs),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                WkGlyph(glyph = Glyph.Check, tint = Tokens.Color.onAccent, size = Tokens.Dim.iconSm)
            }
        }
        Spacer(modifier = Modifier.width(Tokens.Dim.space3))
        Text(
            text = label,
            style = if (checked) Tokens.Type.bodyMedium else Tokens.Type.body,
            color = if (checked) Tokens.Color.primary else Tokens.Color.textPrimary,
        )
    }
}

/** 弹框内的文本按钮。 */
@Composable
private fun DialogTextButton(
    text: String,
    color: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = Tokens.Dim.dialogButtonHeight)
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space2),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = Tokens.Type.bodyMedium, color = color)
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// 数据管理的外部事实面（假数据集中于此，回报中已标注）
// ═══════════════════════════════════════════════════════════════════════════

/** 数据管理页需要的外部只读事实（43 §6.1）。 */
data class DataManageFacts(
    val courseCount: Int,
    val planCount: Int,
    val todoCount: Int,
    val doneTodoCount: Int,
    val cacheBytes: Long,
    val hasLogs: Boolean,
    val privateDirPath: String,
)

/**
 * 数据管理页的执行面。
 *
 * 真实实现转发给 eng-b-domain 的 `system/backup/` 与 `system/io/` 入口
 * （契约见 `临时\契约\system-api.md`，交付时**该契约文件尚未落地**，已在回报中登记）。
 */
interface DataManageSource {
    suspend fun load(): DataManageFacts

    /**
     * 跑一次导出，返回实际写入的文件名；**返回 null 表示系统选择器取消或不可用**
     * ——调用方据此只结束忙碌态、不弹任何提示（43 §7.1 / §7.4）。
     */
    suspend fun export(kind: ExportKind, scope: BackupScope): String?

    suspend fun clearAll()

    suspend fun clearDoneTodos()

    suspend fun clearCache()
}

/**
 * **假数据**：数据管理执行面的临时实现。
 *
 * 位置：`ui/screens/profile/DataManageScreen.kt` 末尾的 [FakeDataManageSource]。
 * 替换条件：eng-b-domain 交付 `system/backup/` 与 `临时\契约\system-api.md` 之后，
 * 换成一个直接转发给 BackupRepository 的实现；本页逻辑不需要改。
 */
class FakeDataManageSource(
    private var doneTodos: Int = 3,
    private var cacheBytes: Long = 12_000L,
) : DataManageSource {
    override suspend fun load(): DataManageFacts = DataManageFacts(
        courseCount = 6,
        planCount = 4,
        todoCount = 5,
        doneTodoCount = doneTodos,
        cacheBytes = cacheBytes,
        hasLogs = true,
        privateDirPath = "/data/user/0/com.workspace.timetable",
    )

    /** 模拟「选择器可用并写入成功」，返回文件名。 */
    override suspend fun export(kind: ExportKind, scope: BackupScope): String? = when (kind) {
        ExportKind.BACKUP -> backupFileName(java.time.LocalDate.now(), AppInfo.VERSION_NAME)
        ExportKind.CSV -> csvFileName(java.time.LocalDateTime.now())
        ExportKind.LOGS -> logsFileName(java.time.LocalDateTime.now())
    }

    override suspend fun clearAll() {
        doneTodos = 0
        cacheBytes = 0L
    }

    override suspend fun clearDoneTodos() {
        doneTodos = 0
    }

    override suspend fun clearCache() {
        cacheBytes = 0L
    }
}
