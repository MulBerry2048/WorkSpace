package com.workspace.timetable.ui.screens.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.ui.common.DialogButton
import com.workspace.timetable.ui.common.DialogButtonStyle
import com.workspace.timetable.ui.common.DialogButtons
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    /**
     * 设置读写面。**必需参数，无默认值**——默认参数指向 Fake 会让装配点不可见，
     * 漏传即编译失败。由 Hilt 提供 `DaoProfileSettings`。
     */
    settings: ProfileSettingsSource,
    /**
     * 数据管理事实与四个动作。**必需参数，无默认值**，理由同上。
     * 由 Hilt 提供 `DaoDataManageSource`。
     */
    dataSource: DataManageSource,
    modifier: Modifier = Modifier,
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
    /**
     * 任务进度条**刚刚失败**（D52）：置 true 让进度条左右抖一轮，约 400ms 后自动复位。
     *
     * ## 为什么抖在进度条上，而不是顶栏
     *
     * 顶栏抖动机制（`SecTopBar.actionFailed` / 公共顶栏的 `TopBarAction.Icon.failed`）
     * 都要求顶栏上有一个**文字或图标动作**。本页用的是 `WkSecondaryTopBar`，
     * 只有标题 + 返回箭头，没有可抖动的主体；导入页那边同理。
     *
     * 而「恢复」失败时，用户视线正停在刚跑完的进度条上（它刚跳到 100% 然后要收起来），
     * 让**它**抖一下，语义就是「你刚等的这件事被拒了」，比底部 snackbar 更贴身。
     *
     * ## 为什么只接恢复/清空，不接导出
     *
     * 导出写盘失败的口径是**静默**——代码里明确写着「写入失败与取消一律不弹错、不提示
     * （43 §7.1）」，因为用户常常是主动取消了系统保存对话框，这时弹错反而吵。
     * 给导出失败加抖动等于违背这条已定稿口径，所以不接。
     */
    var busyFailedShake by remember { mutableStateOf(false) }
    LaunchedEffect(busyFailedShake) {
        if (busyFailedShake) {
            // 五段抖动 4×60 + 80 = 320ms，留 100ms 余量再复位
            delay(420)
            busyFailedShake = false
        }
    }
    var confirmClearAll by remember { mutableStateOf(false) }
    var clearInput by remember { mutableStateOf("") }
    var confirmClearDone by remember { mutableStateOf<Int?>(null) }
    var confirmClearCache by remember { mutableStateOf<String?>(null) }
    var resultDialog by remember { mutableStateOf<ResultDialogData?>(null) }
    var snackbar by remember { mutableStateOf<String?>(null) }
    var freqDialogOpen by remember { mutableStateOf(false) }

    // ── D3 导入（43 §5.4）的状态 ──────────────────────────────────────
    /** 已读好的备份字节；弹确认框期间拎着，选「取消」时丢弃。 */
    var pendingRestoreBytes by remember { mutableStateOf<ByteArray?>(null) }
    /** 确认框数据；非 null 即确认框打开。 */
    var restorePreview by remember { mutableStateOf<RestorePreview?>(null) }
    /** 恢复进度推进协程；真实写入完成后必须取消它再跳 100。 */
    var progressJob by remember { mutableStateOf<Job?>(null) }

    // ── D4 导出的状态 ────────────────────────────────────────────────
    /**
     * 待写入的载荷。**必须在拉起选择器前生成**（43 §5.1 第 2 步先于第 3 步），
     * 保存对话框的异步回调回来时从这里取字节。
     */
    var pendingExport by remember { mutableStateOf<ExportPayload?>(null) }
    /** 正在导出的档位；决定写入成功后弹哪条提示、要不要更新「上次备份」。 */
    var pendingExportKind by remember { mutableStateOf<ExportKind?>(null) }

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

    /** 只重读五组条数（恢复成功后用；整页 refresh 也会重读，这里给确认框兜底）。 */
    suspend fun refreshRestoreCounts() {
        runCatching { dataSource.currentRestoreCounts() }
    }

    LaunchedEffect(Unit) { refresh() }
    LaunchedEffect(snackbar) {
        if (snackbar != null) {
            delay(2_500)
            snackbar = null
        }
    }

    val busy = busyLabel != null

    /** 忙碌态下返回被拦（43 §5.10 / §9 第 14 条）。 */
    fun guardedBack() {
        if (busy) snackbar = BUSY_BLOCKED_TOAST else onBack()
    }

    // D38：系统返回键 / 返回手势必须与顶栏 `‹` 走同一条拦截（43 §9 第 14 条
    // 「忙碌态下返回不离开页面」）。修复前本页**没有 `BackHandler`**：正在恢复备份 /
    // 清空数据的途中手滑返回，直接离开页面，而那次写库还在后台跑——用户看到的是
    // 「我退出来了但数据变了」。直接复用 `guardedBack()`。
    // `enabled` 用 `busy` 而不是恒 `true`：不忙时把返回交还给系统，与平时一致。
    androidx.activity.compose.BackHandler(enabled = busy) { guardedBack() }

    // ══════════════════════════════════════════════════════════════════
    // D4 导出接线（43 §5.1 / §5.2 / §5.3 / §7.1）
    // ══════════════════════════════════════════════════════════════════

    /** 选择器回调收口：写字节 → 结束忙碌态 → 按结果决定提示（43 §5.1 第 4–6 步）。 */
    fun handleExportPicked(uri: Uri?) {
        val payload = pendingExport
        val kind = pendingExportKind
        // 选择器取消或不可用：无提示、无报错，只结束忙碌态（43 §5.1 第 4 步 / §7.1）
        if (uri == null || payload == null || kind == null) {
            pendingExport = null
            pendingExportKind = null
            busyLabel = null
            busyPercent = null
            return
        }
        scope.launch {
            val saved = runCatching { dataSource.writeExport(uri.toString(), payload) }
                .getOrDefault(ExportSaveResult.Failed)
            pendingExport = null
            pendingExportKind = null
            busyLabel = null
            busyPercent = null
            when (saved) {
                ExportSaveResult.Saved -> {
                    // 只有 .bak 更新「上次备份」（43 §9 第 8 条）
                    if (kind.updatesLastBackup) {
                        lastBackupAt = System.currentTimeMillis()
                        runCatching {
                            settings.putStringVerified(
                                ProfileKeys.LAST_BACKUP_AT,
                                lastBackupAt.toString(),
                            )
                        }.onFailure { snackbar = SAVE_FAILED_TOAST }
                    }
                    snackbar = when (kind) {
                        ExportKind.BACKUP -> "已导出 ${payload.fileName}"
                        else -> kind.successToast
                    }
                }
                // 写入失败与取消一律**不弹错、不提示**（43 §7.1）
                ExportSaveResult.Failed, ExportSaveResult.Cancelled -> Unit
            }
        }
    }

    /**
     * 系统「创建文档」选择器（43 §5.1 第 3 步）。
     *
     * 默认文件名由 `ActivityResultContracts.CreateDocument(mimeType)` 的 input 给出；
     * mimeType 在构造时固定，因此**不能按次构造**——launcher 必须声明在组合层。
     *
     * 这里的做法：两个 launcher（二进制 / zip），按档位选一个拉起。
     * 名字与字节都从 [pendingExport] 取，回调里不再生成（生成只做一次）。
     */
    val createDocumentBinary = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(MIME_BINARY),
    ) { uri: Uri? -> handleExportPicked(uri) }

    val createDocumentZip = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(MIME_ZIP),
    ) { uri: Uri? -> handleExportPicked(uri) }

    /**
     * 跑一次导出（43 §5.1 第 1–3 步）。
     *
     * 顺序是硬的：**先生成字节（后台）→ 再拉起选择器**。
     * 生成失败弹「导出失败」结果框并结束忙碌态、流程终止（43 §5.1 第 2 步）。
     */
    fun runExport(kind: ExportKind) {
        if (scopeSel.isEmpty && kind == ExportKind.BACKUP) return
        busyLabel = kind.busyLabel
        busyPercent = null
        scope.launch {
            val payload = runCatching { dataSource.buildExport(kind, scopeSel) }
                .getOrElse { error ->
                    busyLabel = null
                    busyPercent = null
                    resultDialog = ResultDialogData(
                        title = EXPORT_FAILED_TITLE,
                        body = error.message ?: EXPORT_FAILED_FALLBACK,
                        isFailure = true,
                    )
                    return@launch
                }
            pendingExport = payload
            pendingExportKind = kind
            // 生成完成、选择器拉起：忙碌态**保持**（43 §5.1 第 1 步起步，第 6 步才结束）
            when (kind) {
                ExportKind.BACKUP -> createDocumentBinary.launch(payload.fileName)
                // CSV 与日志都是 zip，共用同一个选择器
                ExportKind.CSV, ExportKind.LOGS -> createDocumentZip.launch(payload.fileName)
            }
        }
    }

    // ══════════════════════════════════════════════════════════════════
    // D3 导入接线（43 §5.4 十二步）
    // ══════════════════════════════════════════════════════════════════

    /**
     * 选择器回调收口（43 §5.4 第 2–6 步）。
     *
     * 逐步对应：
     *  - 第 2 步 `uri == null`：未选文件直接返回 → **无任何提示，页面不变**；
     *  - 第 3–5 步：进度条「正在读取备份」，后台读 → 过大 / 读失败的底部提示；
     *  - 第 6 步：`peekMeta` 解析 → 失败弹「恢复失败 / 不是有效的备份文件」；成功弹确认框。
     */
    fun handleRestorePicked(uri: Uri?) {
        if (uri == null) {
            // 第 2 步：无任何提示，页面不变
            busyLabel = null
            busyPercent = null
            return
        }
        busyLabel = BusyLabel.READING_RESTORE
        busyPercent = null
        scope.launch {
            when (val read = dataSource.readRestoreBytes(uri.toString())) {
                RestoreReadResult.TooLarge -> {
                    // 第 3–4 步：过大 → 底部提示，忙碌态结束
                    busyLabel = null
                    busyPercent = null
                    snackbar = BACKUP_TOO_LARGE_TOAST
                }
                RestoreReadResult.Unreadable -> {
                    // 第 5 步：读失败 → 底部提示，忙碌态结束
                    busyLabel = null
                    busyPercent = null
                    snackbar = BACKUP_UNREADABLE_TOAST
                }
                is RestoreReadResult.Ok -> {
                    // 第 6 步：只读 meta，不写库
                    val preview = dataSource.peekRestorePreview(read.bytes)
                    busyLabel = null
                    busyPercent = null
                    if (preview == null) {
                        resultDialog = ResultDialogData(
                            title = RESTORE_FAILED_TITLE,
                            body = BACKUP_INVALID_BODY,
                            isFailure = true,
                        )
                    } else {
                        pendingRestoreBytes = read.bytes
                        restorePreview = preview
                    }
                }
            }
        }
    }

    /**
     * 系统「打开文档」选择器（43 §5.4 第 1 步）。
     *
     * **传通配 MIME（星号斜杠星号），不按扩展名过滤**——43 §5.4 第 1 步的理由是
     * 「不同类型提供方给出的类型不可靠」，按 zip 过滤会把网盘、
     * 下载管理器里的合法 `.bak` 挡在门外。
     */
    val openDocument = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? -> handleRestorePicked(uri) }

    /**
     * 执行恢复（43 §5.4 第 9–12 步）。
     *
     * 第 10 步的「每 120ms 加 10，到 90 停」由 [progressJob] 表达：真实恢复是一个事务，
     * 无法中途报百分比（43 §4.3 已声明），所以这是**纯视觉推进**；
     * 真实写入返回后取消它、跳 100、停留 120ms，再弹结果框。
     *
     * 第 8 步「取消」由调用点直接 `return`：关框、不写库、不提示。
     */
    fun runRestore(mode: RestoreMode) {
        val bytes = pendingRestoreBytes ?: return
        restorePreview = null
        pendingRestoreBytes = null

        busyLabel = BusyLabel.RESTORING
        busyPercent = 0

        // 第 10 步：0 → 10 → … → 90，每 120ms 加 10，到 90 停
        progressJob?.cancel()
        progressJob = scope.launch {
            var percent = 0
            while (percent < PROGRESS_STOP) {
                delay(PROGRESS_TICK_MS)
                percent += PROGRESS_STEP
                if (percent > PROGRESS_STOP) percent = PROGRESS_STOP
                busyPercent = percent
            }
        }

        scope.launch {
            val outcome = dataSource.restore(bytes, mode, backupBeforeRestore)
            // 第 10 步后半：真实写入完成 → 取消视觉推进 → 跳 100 → 停留 120ms
            progressJob?.cancel()
            progressJob = null
            busyPercent = 100
            delay(PROGRESS_DONE_HOLD_MS)
            // D52：失败时**不要立刻收起进度条**——先让它抖一轮再收。
            // 进度条由 `if (busy)` 控制挂载，`busyLabel = null` 会把它整个卸载掉，
            // 卸载之后没有任何东西可抖。所以顺序必须是「抖 → 收」。
            if (!outcome.ok) {
                busyFailedShake = true
                delay(SHAKE_HOLD_MS)
            }
            busyLabel = null
            busyPercent = null
            // 第 11–12 步：成功 / 失败都弹结果框（§5.5 四档）
            resultDialog = restoreResultDialog(outcome)
            if (outcome.ok) {
                // 第 11 步：随后整页刷新（占用空间与上次备份行重读，43 §6.5）
                refresh()
            }
        }
    }

    /** 点「从备份恢复」：清掉上一次的残留（提示与待写入字节），再拉选择器（43 §5.4 第 1 步）。 */
    fun startRestore() {
        snackbar = null
        pendingRestoreBytes = null
        restorePreview = null
        // 不按扩展名过滤：arrayOf("*/*")（43 §5.4 第 1 步）
        openDocument.launch(arrayOf("*/*"))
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
                // D52：失败抖动。五段位移 +2dp(60) → -2dp(60) 重复 2 次 → 0(80)，
                // 与顶栏那条完全同参数（原项目 `TopBarComponents.kt:211-222`）。
                //
                // 抖**整条进度区**（含下方文字行）而不是只抖那根 4dp 的条：
                // 条本身太细，2dp 的横向位移在视觉上几乎看不出来；
                // 连文字一起抖，幅度虽同、可感知度高得多。
                //
                // 用 `offset` 而不是改 padding：offset 在布局后生效，不触发重新测量，
                // 也不会让下方内容跟着跳。
                val shakeEase = Tokens.Motion.easeStandard
                val shake = remember { androidx.compose.animation.core.Animatable(0f) }
                LaunchedEffect(busyFailedShake) {
                    if (busyFailedShake) {
                        repeat(2) {
                            shake.animateTo(2f, androidx.compose.animation.core.tween(60, easing = shakeEase))
                            shake.animateTo(-2f, androidx.compose.animation.core.tween(60, easing = shakeEase))
                        }
                        shake.animateTo(0f, androidx.compose.animation.core.tween(80, easing = shakeEase))
                    } else {
                        shake.snapTo(0f)
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(x = shake.value.dp)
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
                                // 拉起系统「打开文档」选择器；**不按扩展名过滤**（43 §5.4 第 1 步）。
                                onClick = { startRestore() },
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
                // 备份范围是**非破坏性**弹框：43 §3.6 表逐字给出按钮文案「确定」，恒可点。
                DialogButtons(
                    confirmText = "确定",
                    onConfirm = { scopeDialogOpen = false },
                )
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
                DialogButtons(
                    confirmText = "关闭",
                    onConfirm = { freqDialogOpen = false },
                )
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
                // 「清空」在输入未匹配时**禁用**（置灰且不隐藏，43 §9 第 10 条）。
                DialogButtons(
                    confirmText = "清空",
                    onConfirm = {
                        confirmClearAll = false
                        clearInput = ""
                        busyLabel = BusyLabel.CLEARING
                        busyPercent = 0
                        scope.launch {
                            runCatching { dataSource.clearAll() }
                                .onFailure { snackbar = SAVE_FAILED_TOAST }
                            // 清空成功后保留「上次备份」原值（43 §9 第 5 条）：这里不重置它。
                            refresh()
                            busyLabel = null
                            busyPercent = null
                            snackbar = CLEAR_ALL_TOAST
                        }
                    },
                    dismissText = "取消",
                    onDismiss = {
                        confirmClearAll = false
                        clearInput = ""
                    },
                    confirmStyle = DialogButtonStyle.Danger,
                    confirmEnabled = clearInputMatches(clearInput),
                )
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
                DialogButtons(
                    confirmText = "清除",
                    onConfirm = {
                        confirmClearDone = null
                        scope.launch {
                            runCatching { dataSource.clearDoneTodos() }
                                .onFailure { snackbar = SAVE_FAILED_TOAST }
                            refresh()
                            snackbar = clearDoneToast(doneToClear)
                        }
                    },
                    dismissText = "取消",
                    onDismiss = { confirmClearDone = null },
                    confirmStyle = DialogButtonStyle.Danger,
                )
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
                DialogButtons(
                    confirmText = "清除",
                    onConfirm = {
                        confirmClearCache = null
                        scope.launch {
                            runCatching { dataSource.clearCache() }
                                .onFailure { snackbar = SAVE_FAILED_TOAST }
                            refresh()
                            snackbar = clearCacheToast(cacheText)
                        }
                    },
                    dismissText = "取消",
                    onDismiss = { confirmClearCache = null },
                    // 清除缓存是常规色，不是危险红（43 §3.6）。
                    confirmStyle = DialogButtonStyle.Primary,
                )
            }
        }

        // ── 恢复确认框（43 §5.4 第 6–8 步 / §5.5 三枚按钮）───────────────
        //
        // 按钮位置严格按 43 §5.4：**取消在最左、合并在中（常规色）、覆盖全部数据在最右（危险红）**。
        // `DialogButtons` 的形参顺序正是「dismissText（最左）/ thirdText（中）/ confirmText（最右）」，
        // 但它把 thirdText 固定画成危险色、confirmText 的样式由 confirmStyle 给。
        // 本框需要「中间常规色、最右危险红」，与那个固定样式相反，因此这里**手写一行三颗**
        // （复用 `DialogButton` 原件，不新造按钮），而不是改 `DialogButtons` —— 那个组件
        // 被四张编辑页共用，改它会影响「放弃修改」在中间为危险色的既有约定。
        val preview = restorePreview
        if (preview != null) {
            DataDialog(title = RESTORE_DIALOG_TITLE, onDismiss = {
                // 第 8 步：取消 → 关框、不写库、不提示
                restorePreview = null
                pendingRestoreBytes = null
            }) {
                Text(
                    text = restoreDialogBodyOf(preview, backupBeforeRestore),
                    style = Tokens.Type.body,
                    color = Tokens.Color.textSecondary,
                )
                Spacer(modifier = Modifier.height(Tokens.Dim.space6))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DialogButton(
                        label = RestoreAction.CANCEL.label,
                        onClick = {
                            restorePreview = null
                            pendingRestoreBytes = null
                        },
                        style = DialogButtonStyle.Secondary,
                    )
                    DialogButton(
                        label = RestoreAction.MERGE.label,
                        onClick = { runRestore(RestoreMode.MERGE) },
                        // 合并**不是**危险动作（43 §5.4「合并用常规色」）
                        style = DialogButtonStyle.Primary,
                    )
                    DialogButton(
                        label = RestoreAction.OVERWRITE.label,
                        onClick = { runRestore(RestoreMode.OVERWRITE) },
                        style = DialogButtonStyle.Danger,
                    )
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
                DialogButtons(
                    confirmText = RESULT_DIALOG_OK,
                    onConfirm = { resultDialog = null },
                )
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

// ═══════════════════════════════════════════════════════════════════════════
// D3 / D4 接线用的界面常量（43 §4.3 进度节奏 / §5.1 选择器 MIME）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 恢复进度条的三个节奏参数（43 §5.4 第 10 步逐字）：
 * 「每 120 毫秒加 10，到 90 停；真实写入完成后跳到 100 并停留 120 毫秒」。
 *
 * 声明成常量而不是散在协程里，是为了让「120 / 10 / 90 / 120」四个数字可被一眼核对。
 */
private const val PROGRESS_TICK_MS: Long = 120L
private const val PROGRESS_STEP: Int = 10
private const val PROGRESS_STOP: Int = 90
private const val PROGRESS_DONE_HOLD_MS: Long = 120L

/**
 * 失败抖动的总停留时长（D52）：进度条从「跳动开始」到「真正收起」之间的等待。
 *
 * 抖动本身 320ms（4×60 位移 + 80 回零），这里取 420ms 留 100ms 余量，
 * 保证收起动作一定发生在抖动播完之后 —— 否则进度条会在抖到一半时被卸载。
 */
private const val SHAKE_HOLD_MS: Long = 420L

/**
 * 系统「创建文档」选择器的 MIME 类型。
 *
 * `.bak` 是我们自定义的容器（实际是 zip），但没有注册过公开 MIME，
 * 用 `application/octet-stream` 让各提供方都按「二进制文件」处理、允许用户改扩展名；
 * CSV 包与日志包是真 zip，用 `application/zip` 让文件管理器能按压缩包识别。
 */
private const val MIME_BINARY: String = "application/octet-stream"
private const val MIME_ZIP: String = "application/zip"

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

// ═══════════════════════════════════════════════════════════════════════════
// 预览（无 Hilt 图，显式传 Fake；删默认参数后仍可预览）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 预览：数据管理。
 *
 * 显式传 Fake 的原因见 [ProfileScreenPreview] 的注释：`@Preview` 里没有 Hilt 图，
 * 装配层的真实实现取不到，必须显式注入内存假实现。
 */
@Preview(name = "数据管理", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun DataManageScreenPreview() {
    DataManageScreen(
        onNavigate = {},
        onBack = {},
        settings = remember { FakeProfileSettings() },
        dataSource = remember { FakeDataManageSource() },
    )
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
    /**
     * 五组分项条数（课程/计划/待办/工程/交付物）。
     *
     * 与上面的 `courseCount` / `planCount` / `todoCount` **口径不完全相同**：
     * 前者服务「占用空间」估算（课程取当前课表、计划取工程数），
     * 后者服务恢复确认框的「当前 N 条」与结果框明细（计划取计划规则数）。
     * 43 §6.1 与 §5.5 用的是两套口径，故分两处给，**不合并成一个数字**。
     */
    val restoreCounts: RestoreCounts,
)

/**
 * 数据管理页的执行面（D3 导入 + D4 导出接线后的版本）。
 *
 * ## 为什么 `export()` 从「返回 String?」拆成三个方法
 *
 * 43 §5.1 的三步顺序是硬的：**先在后端生成字节 → 再拉起系统选择器 → 用户选定后写入**。
 * 系统「创建文档」选择器是异步的（`rememberLauncherForActivityResult` 的回调在
 * 下一次组合后才回来），所以「生成」与「写入」之间必须跨过一次挂起，
 * 一个同步返回 `String?` 的方法装不下这三步：
 *
 * - 旧签名 `export(kind, scope): String?` 只能在**方法内部**完成全部三步，
 *   但那要求实现层持有 Activity 与 launcher —— 分层违法，且组件销毁后会泄漏。
 * - 新签名把三步拆开：[buildExport] 生成载荷 → 界面拉选择器 → [writeExport] 写入。
 *   `export()` 返回 `String?` 的**返回 null 语义**被完整保留为
 *   [ExportSaveResult.Cancelled]（选择器取消或不可用 → 只结束忙碌态、不弹提示，43 §7.1/§7.4）。
 *
 * 分层铁律不变：**本接口不出现 Activity / Launcher / Intent**，
 * 界面只传 URI 字符串，URI 的读写全在实现层。
 */
interface DataManageSource {
    suspend fun load(): DataManageFacts

    // ── D3 导入 ────────────────────────────────────────────────────────

    /**
     * 读备份文件字节，带 64 MB 上限判定（43 §5.4 第 3–5 步 / §7.2）。
     *
     * @param uri 系统「打开文档」选择器返回的 URI（`Uri.toString()`）
     */
    suspend fun readRestoreBytes(uri: String): RestoreReadResult

    /**
     * 解析元信息并组装确认框数据（43 §5.4 第 6 步）。**只读，不写库。**
     *
     * @return null = 解析失败 → 界面弹「恢复失败 / 不是有效的备份文件」
     */
    suspend fun peekRestorePreview(bytes: ByteArray): RestorePreview?

    /**
     * 执行恢复（43 §5.4 第 9–12 步）。
     *
     * @param backupBeforeRestore 为开时先额外留一份当前数据的 `.bak`（失败不阻止恢复）
     */
    suspend fun restore(
        bytes: ByteArray,
        mode: RestoreMode,
        backupBeforeRestore: Boolean,
    ): RestoreOutcomeData

    /** 重读五组条数（恢复成功后刷新本页用，43 §6.5）。 */
    suspend fun currentRestoreCounts(): RestoreCounts

    // ── D4 导出 ────────────────────────────────────────────────────────

    /**
     * 生成导出载荷（43 §5.1 第 2 步 / §5.2 / §5.3）。**只生成字节，不写文件、不拉选择器。**
     *
     * @throws IllegalStateException 生成失败，消息为仓库给出的错误文案
     */
    suspend fun buildExport(kind: ExportKind, scope: BackupScope): ExportPayload

    /**
     * 把载荷写进用户选定的位置（43 §5.1 第 4–5 步 / §7.1）。
     *
     * **返回 [ExportSaveResult.Cancelled] 的语义 = 旧 `export()` 返回 null**：
     * 选择器取消或不可用 → 调用方只结束忙碌态、不弹任何提示。
     */
    suspend fun writeExport(uri: String, payload: ExportPayload): ExportSaveResult

    // ── 清理 ──────────────────────────────────────────────────────────

    suspend fun clearAll()

    suspend fun clearDoneTodos()

    suspend fun clearCache()
}

/**
 * **假数据**：数据管理执行面的临时实现（只服务 `@Preview` 与单测）。
 *
 * 位置：`ui/screens/profile/DataManageScreen.kt` 末尾的 [FakeDataManageSource]。
 * 生产装配点（`ui/nav/ProfileSourcesEntry.kt` → `ProfileSourcesModule`）绑的是
 * `DaoDataManageSource`，**本类不参与生产**。
 *
 * 它的 D3/D4 方法一律返回「什么都不发生」的结果，不伪造成功：
 * `readRestoreBytes` 返回 [RestoreReadResult.Unreadable]、`buildExport` 抛「未接仓库」。
 * 这样若有人把预览实现误装到生产，用户看到的是「文件无法读取」而不是假成功。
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
        restoreCounts = RestoreCounts(courses = 6, plans = 4, todos = 5, projects = 2, deliverables = 9),
    )

    override suspend fun readRestoreBytes(uri: String): RestoreReadResult =
        RestoreReadResult.Unreadable

    override suspend fun peekRestorePreview(bytes: ByteArray): RestorePreview? = null

    override suspend fun restore(
        bytes: ByteArray,
        mode: RestoreMode,
        backupBeforeRestore: Boolean,
    ): RestoreOutcomeData = RestoreOutcomeData(
        mode = mode,
        ok = false,
        failureReason = "预览实现不执行真实恢复",
    )

    override suspend fun currentRestoreCounts(): RestoreCounts =
        RestoreCounts(courses = 6, plans = 4, todos = 5, projects = 2, deliverables = 9)

    override suspend fun buildExport(kind: ExportKind, scope: BackupScope): ExportPayload =
        error("预览实现未接仓库")

    override suspend fun writeExport(uri: String, payload: ExportPayload): ExportSaveResult =
        ExportSaveResult.Failed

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
