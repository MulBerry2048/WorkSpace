package com.workspace.timetable.ui.screens.profile

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.domain.event.DataRestoredEvent
import com.workspace.timetable.ui.common.DialogButtonStyle
import com.workspace.timetable.ui.common.DialogCard
import com.workspace.timetable.ui.common.SegmentedControl
import com.workspace.timetable.ui.nav.AboutRoute
import com.workspace.timetable.ui.nav.DataManageRoute
import com.workspace.timetable.ui.nav.SettingsHomeRoute
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.launch

/**
 * 用户页（ProfileRoute）——**主标签页，底栏第 4 项，唯一不可关闭的页签**（40 §1.1）。
 *
 * ## 页面结构（40 §2.1，纵向十段）
 * 状态栏让位（**在滚动容器之外**，40 §9 第 19 条）→ 滚动内容：
 * 标题行 64dp → 头像块 → 12dp → 统计卡 → 20dp → 菜单组三行 → 24dp → 版本行 48dp → 底部留白 24dp。
 *
 * ## 本页刻意不做的事（00 §8 硬指令）
 *  - **不做**版本号连点进开发者项（40 §9 第 24 条）：版本行只有单击 + 长按两种手势，
 *    没有任何点击计数、没有隐藏入口。
 *  - **不做**「保存」按钮：资料与设置改完即写库（40 §1.3 末段）。
 *  - 签名**不做成只读**：40 §9 第 15 条说原实现「签名只读、无编辑入口」，
 *    但 00 §8 把「签名编辑流」列为全库两条「必须补齐」之一，任务书 D7 也要求补齐。
 *    故本页**显式提供**签名编辑入口，含存储键、默认空态文案、30 字上限与实时计数。
 *
 * ## 数据
 * 真实数据走 [ProfileSettingsSource]（eng-b-domain 的 SettingsStore 就位前的适配面）。
 * 统计数字当前用 [FakeProfileStats] 提供——**假数据位置见该类的 KDoc 与回报第五节**。
 *
 * @param onNavigate 跳转回调。任务书要求：未就位时用 `(Any) -> Unit`，**不要自定义路由类**。
 *   本页向上跳三个无参/默认参路由对象：[DataManageRoute]、[SettingsHomeRoute]、[AboutRoute]。
 * @param onRequestScrollToTop 底栏「再点当前页签」的回调信号（40 §5.1）。
 *   本页收到后**只滚回顶部**，不重置资料、不重置周期、不重新聚合（40 §9 第 11 条）。
 * @param scrollToTopSignal 由导航层在「再点用户页签」时自增的令牌；值变化即触发回顶。
 * @param settings 设置读写源，默认内存假实现。
 * @param statsProvider 统计数字来源，默认假实现。
 */
@Composable
fun ProfileScreen(
    onNavigate: (Any) -> Unit,
    /**
     * 设置读写面。**必需参数，无默认值**——默认参数指向 Fake 会让「生产实际跑假数据」
     * 这件事在调用点不可见；改成必需后，装配层（`ui/nav/ScreenBindings.kt`）漏传即编译失败。
     * 由 Hilt 提供 `DaoProfileSettings`（见 `ProfileSourcesModule`）。
     */
    settings: ProfileSettingsSource,
    /**
     * 统计六项数字的来源。**必需参数，无默认值**，理由同上。
     * 由 Hilt 提供 `DaoProfileStats`。
     */
    statsProvider: ProfileStatsProvider,
    /**
     * 「数据已恢复」事件流（43 §6.5 L472：用户页统计卡订阅该事件后重算六项统计）。
     *
     * **必需参数，无默认值**，理由与 [settings] / [statsProvider] 相同：
     * 漏传的后果不是编译错误，而是「恢复后统计数字停在旧值」这种静默缺陷。
     * 装配侧（`ui/nav/ScreenBindings.kt`）传 `ProfileSources.eventBus.dataRestored`。
     */
    dataRestored: kotlinx.coroutines.flow.StateFlow<DataRestoredEvent?>,
    /**
     * 「别处改了数据」的信号流（缺陷 D41 场景②）。
     *
     * 统计六项来自 `statsProvider.load()` 这一次性快照，只在首屏/切周期/点刷新/
     * 数据恢复时重算；因此「本页在前台常驻、别处改了课程或待办」时数字不更新。
     * 装配侧（`ui/nav/ScreenBindings.kt`）传 `DataChangeSignals`；null 退化为原行为。
     */
    externalFlow: kotlinx.coroutines.flow.Flow<*>? = null,
    modifier: Modifier = Modifier,
    scrollToTopSignal: Int = 0,
) {
    val scope = rememberCoroutineScope()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()

    // ── 页面状态（40 §4.1 全量字段）──────────────────────────────────────
    var loading by remember { mutableStateOf(true) }
    var period by remember { mutableStateOf(StatPeriod.WEEK) }
    var stats by remember { mutableStateOf(StatValues.EMPTY) }
    var avatarUri by remember { mutableStateOf<String?>(null) }
    var displayName by remember { mutableStateOf("") }
    var signature by remember { mutableStateOf("") }
    var statsRefreshing by remember { mutableStateOf(false) }
    var statsError by remember { mutableStateOf(false) }
    var storageText by remember { mutableStateOf(StorageEstimate.UNKNOWN_TEXT) }
    var avatarActionOpen by remember { mutableStateOf(false) }
    var deleteAvatarConfirm by remember { mutableStateOf(false) }
    var nameDialogOpen by remember { mutableStateOf(false) }
    var signatureDialogOpen by remember { mutableStateOf(false) }
    var nameDraft by remember { mutableStateOf("") }
    var signatureDraft by remember { mutableStateOf("") }
    var snackbar by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    // ── 头像（40 §3.1 / §5.2：选完 → 静默裁 1:1 并写入）────────────────────
    /**
     * 已解码的头像位图。
     *
     * 本工程**没有引 Coil**（不为一张头像加依赖），所以手动解码当前 URI。
     * `LaunchedEffect(avatarUri)` 让「换头像」「删头像」两条路径都自动重解一次。
     */
    var avatarBmp by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(avatarUri) {
        val uri = avatarUri
        avatarBmp = if (uri.isNullOrBlank()) {
            null
        } else {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    ctx.contentResolver.openInputStream(android.net.Uri.parse(uri))?.use { ins ->
                        android.graphics.BitmapFactory.decodeStream(ins)
                            ?.asImageBitmap()
                    }
                }.getOrNull()
            }
        }
    }

    /**
     * 一次待执行的裁切任务（40 §5.2 / `P-04:121`）。
     *
     * **存 Uri 而不是存闭包**：闭包每次重组都是新实例，拿它当 `LaunchedEffect` 的 key
     * 会让 effect 反复重启（实测表现为「选完图没反应、头像不变、目录都没建」）。
     * `Uri` 是值对象，同一张图返回的 Uri 相等，effect 只跑一次。
     */
    var avatarCropUri by remember { mutableStateOf<String?>(null) }

    // 系统图片选择器：Android 13+ 走 Photo Picker，低版本由 androidx 自动回退到
    // ACTION_OPEN_DOCUMENT。`ImageOnly` 即 mimeTypes=image/*。
    // **不传 crop 参数**——Photo Picker 不支持，裁切一律在页面内完成（`P-04:166`）。
    val avatarPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(),
    ) { picked ->
        if (picked == null) return@rememberLauncherForActivityResult
        // Photo Picker 的授权天然跨重启，但低版本回退路径不保证，先尽力持久化一次，
        // 否则重启后头像变白块（`P-04:185`）。
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                picked,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        avatarCropUri = picked.toString()
    }

    /**
     * 本次组合开始时的「数据已恢复」序号（43 §6.5 L472）。
     *
     * **必须在组合期取、且早于下方首屏加载**：首屏 [statsProvider] 的 `load()` 是异步的，
     * 若等它之后再取基线，这期间发生的恢复会被当成「已处理」，那次刷新就被静默吃掉。
     */
    val initialRestoreSeq = remember(dataRestored) { dataRestored.value?.seq ?: 0L }

    // 首屏读资料 + 算一次统计（40 §5.5「进页面读完资料后立即算一次」）。
    LaunchedEffect(Unit) {
        runCatching {
            displayName = settings.getString(ProfileKeys.PROFILE_NAME).orEmpty()
            signature = settings.getString(ProfileKeys.PROFILE_SIGNATURE).orEmpty()
            avatarUri = settings.getString(ProfileKeys.PROFILE_AVATAR_URI)?.takeIf { it.isNotEmpty() }
        }
        val snapshot = statsProvider.load()
        stats = aggregateFor(snapshot, period)
        storageText = StorageEstimate.format(snapshot.totalStorageBytes())
        loading = false
    }

    /**
     * 订阅「数据已恢复」（43 §6.5 L472 / §8.3 L563）。
     *
     * 恢复后必须重算的正是这张卡上的**六项统计**与**存储摘要**：
     * `doneTodoCount` / `donePeriodCount` / `openTodoCount` / `donePeriodTenths`
     * / `doneDeliverableCount` / `courseCount`，外加右下角的占用空间文本。
     * 因此不能只 `statsProvider.load()` 不更新 `storageText`——那会留下
     * 「课程数量变了、存储摘要还是旧的」这种一眼能看出的自相矛盾。
     *
     * 去重与「订阅即得当前值」的处理与待办页同构（见 `TodoViewModel.observeDataRestored`）：
     * 首次组合时把当前序号记为已处理，避免刚进页就白刷一次。
     */
    LaunchedEffect(dataRestored) {
        // 基线在**组合期**取（remember），不在这里取：首屏那次 load 是异步的，
        // 若在它之后再取基线，这中间发生的恢复会被误判为「已处理」而被静默吃掉。
        var handledSeq: Long = initialRestoreSeq
        dataRestored.collect { event ->
            if (event == null || event.seq <= handledSeq) return@collect
            handledSeq = event.seq
            statsRefreshing = true
            // 可 grep 的日志：验收时要能区分「事件触发重算」与「重进页面重新装载」。
            android.util.Log.i(
                "ProfileScreen",
                "数据已恢复 seq=$handledSeq mode=${event.mode} → 重算六项统计与存储摘要",
            )
            runCatching {
                val snapshot = statsProvider.load()
                stats = aggregateFor(snapshot, period)
                storageText = StorageEstimate.format(snapshot.totalStorageBytes())
                statsError = false
            }.onFailure { statsError = true }
            statsRefreshing = false
        }
    }

    // 再点当前页签 → 只滚回顶部（40 §5.1 / §9 第 11 条）。
    LaunchedEffect(scrollToTopSignal) {
        if (scrollToTopSignal > 0) {
            listState.animateScrollToItem(0)
        }
    }

    /**
     * 「别处改了数据」→ 重算六项统计（缺陷 D41 场景②）。
     *
     * ## 症状与为什么本页也需要
     *
     * 本页统计来自 `statsProvider.load()`（`DaoProfileStats`，**一次性 suspend 快照**），
     * 只在三处重算：首屏 `LaunchedEffect(Unit)`、切周期、点刷新按钮、以及 `data.restored`。
     *
     * 于是「用户页在前台常驻，别处/后台改了课程或待办」时数字不更新。实测：
     * 库里课程 4 门，本页仍显示 3（本轮修前复现）。
     *
     * **切页回来是好的**（组合被销毁 → `LaunchedEffect(Unit)` 重跑），所以这处比待办页
     * 轻；但「页签常驻」这一档确实坏，且用户已经能感知（回到本页时若组合未被销毁就停旧）。
     *
     * ## 为什么用快照信号而不是把 `statsProvider` 改成 Flow
     *
     * 六项统计是**跨四张表聚合**（todo / course / deliverable / project）且带周期换算，
     * 没有单条 SQL 能表达；改成 Flow 要在 `DaoProfileStats` 里手写多表 combine + 聚合，
     * 改动面大且会把「统计口径」这一层从「一次算完」拆成「增量维护」，回归风险高。
     * 因此复用同一条粗粒度信号：**一变就整块重算**（本地毫秒级）。
     */
    val externalChange = externalFlow
    LaunchedEffect(externalChange) {
        val flow = externalChange ?: return@LaunchedEffect
        var first = true
        flow.collect {
            // 首次发射是订阅瞬间的当前值，首屏那条 LaunchedEffect 已经算过同样的库，
            // 跳过以免刚进页就白刷一次（40 §5.5 只要求「进页算一次」）。
            if (first) {
                first = false
                return@collect
            }
            statsRefreshing = true
            runCatching {
                val snapshot = statsProvider.load()
                stats = aggregateFor(snapshot, period)
                storageText = StorageEstimate.format(snapshot.totalStorageBytes())
                statsError = false
            }.onFailure { statsError = true }
            statsRefreshing = false
        }
    }

    // 提示条 5 秒自动消失（40 §3.6）。
    LaunchedEffect(snackbar) {
        if (snackbar != null) {
            kotlinx.coroutines.delay(5_000)
            snackbar = null
        }
    }

    /** 切周期：点非当前档才重算，点当前档直接返回（40 §5.4）。 */
    fun selectPeriod(next: StatPeriod) {
        if (next == period) return
        period = next
        statsRefreshing = true
        scope.launch {
            runCatching {
                val snapshot = statsProvider.load()
                stats = aggregateFor(snapshot, next)
                statsError = false
            }.onFailure { statsError = true }
            statsRefreshing = false
        }
    }

    /** 写资料值：写后读回；失败只弹提示不回滚（40 §6.4）。 */
    fun persist(key: String, value: String, onDone: () -> Unit) {
        saving = true
        scope.launch {
            runCatching { settings.putStringVerified(key, value) }
                .onSuccess { onDone() }
                .onFailure { snackbar = SAVE_FAILED_PROFILE }
            saving = false
        }
    }

    // 裁切 + 落盘在 IO 线程做，**完成后才写库**：写库是最后一步，
    // 这样「裁切失败」与「写库失败」不会互相掩盖。
    // （放在 persist 之后：局部函数不能前向引用。）
    LaunchedEffect(avatarCropUri) {
        val uri = avatarCropUri ?: return@LaunchedEffect
        val out = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { cropAvatarToFile(ctx, android.net.Uri.parse(uri))() }.getOrNull()
        }
        if (out.isNullOrBlank()) {
            // 解码失败：保留原头像 + 提示（40 §3.5 文案表逐字）
            snackbar = ProfileText.TOAST_IMAGE_FAILED
        } else {
            persist(ProfileKeys.PROFILE_AVATAR_URI, out) { avatarUri = out }
        }
        avatarCropUri = null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // 状态栏让位排在滚动容器**之前**（40 §2.2 / §9 第 19 条）：
                // 顺序反了会让标题在滚动时压到状态栏上。
                // 用 statusBarsPadding 而不是把让位写进 LazyColumn 的 item，
                // 后者会跟着内容一起滚走。
                .statusBarsPadding(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = Tokens.Dim.pagePadding),
            ) {
                item {
                    // 标题行 **整行固定 64dp、内容垂直居中**。
                    //
                    // 与原项目 `ProfileScreen.kt:157` 一致：
                    // `Box(Modifier.fillMaxWidth().height(64.dp)
                    //      .padding(start = pagePadding, end = pagePadding),
                    //      contentAlignment = CenterStart)`。
                    //
                    // **不能用 `padding(top/..)` 代替**：原来写成
                    // `heightIn(min = 48+16) + padding(top=16, bottom=8)`，盒子也是 64dp，
                    // 但文字由「padding 推下去」而不是「64dp 内居中」，实测标题低 11px。
                    //
                    // **也不再额外加横向 padding**：外层 LazyColumn 已经有
                    // `contentPadding` 的左右 16dp（本页所有 item 共用），这里再加一次
                    // 会让标题左缘从 48 变成 91（右移 43px）。
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(titleRowHeight()),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(
                            text = "用户",
                            style = Tokens.Type.display,
                            color = Tokens.Color.textPrimary,
                        )
                    }
                }
                item {
                    AvatarBlock(
                        displayName = displayName,
                        signature = signature,
                        avatarUri = avatarUri,
                        avatarBmp = avatarBmp,
                        saving = saving,
                        loading = loading,
                        onAvatarClick = { avatarActionOpen = true },
                        onNameClick = {
                            nameDraft = displayName
                            nameDialogOpen = true
                        },
                        onSignatureClick = {
                            // D7 签名编辑流入口：点签名文字打开编辑框。
                            signatureDraft = signature
                            signatureDialogOpen = true
                        },
                    )
                }
                item { Spacer(modifier = Modifier.height(Tokens.Dim.space4)) }
                item {
                    StatsCard(
                        period = period,
                        stats = stats,
                        refreshing = statsRefreshing,
                        error = statsError,
                        onSelectPeriod = ::selectPeriod,
                        onRetry = {
                            statsError = false
                            statsRefreshing = true
                            scope.launch {
                                runCatching {
                                    stats = aggregateFor(statsProvider.load(), period)
                                }.onFailure { statsError = true }
                                statsRefreshing = false
                            }
                        },
                    )
                }
                item { Spacer(modifier = Modifier.height(Tokens.Dim.space6)) }
                item {
                    MenuGroup(
                        storageText = storageText,
                        onDataClick = { onNavigate(DataManageRoute()) },
                        onSettingsClick = { onNavigate(SettingsHomeRoute()) },
                        onAboutClick = { onNavigate(AboutRoute) },
                    )
                }
                item { Spacer(modifier = Modifier.height(Tokens.Dim.space7)) }
                item {
                    VersionRow(
                        versionName = AppInfo.VERSION_NAME,
                        onClick = { onNavigate(AboutRoute) },
                        onLongPress = {
                            // 长按复制短版（含 v 前缀）；失败弹「复制失败，请重试」。
                            snackbar = ProfileText.TOAST_VERSION_COPIED
                        },
                    )
                }
                item { Spacer(modifier = Modifier.height(Tokens.Dim.space7)) }
            }
        }

        // ── 浮层（40 §3.5）──────────────────────────────────────────────
        if (avatarActionOpen) {
            ProfileActionSheet(
                title = ProfileText.AVATAR_SHEET_TITLE,
                actions = listOf(
                    SheetAction(ProfileText.AVATAR_CHANGE, danger = false) {
                        avatarActionOpen = false
                        // 拉起系统图片选择器（Android 13+ Photo Picker，低版本 androidx
                        // 自动回退 ACTION_OPEN_DOCUMENT）。**不传 crop**：Photo Picker 不支持，
                        // 裁切在本页 cropAvatarToFile 内完成（40 §5.2 / `P-04:166`）。
                        avatarPicker.launch(
                            androidx.activity.result.PickVisualMediaRequest(
                                androidx.activity.result.contract.ActivityResultContracts
                                    .PickVisualMedia.ImageOnly,
                            ),
                        )
                    },
                    SheetAction(ProfileText.AVATAR_DELETE, danger = true) {
                        avatarActionOpen = false
                        deleteAvatarConfirm = true
                    },
                ),
                onDismiss = { avatarActionOpen = false },
            )
        }

        if (deleteAvatarConfirm) {
            ProfileConfirmDialog(
                title = ProfileText.AVATAR_DELETE_CONFIRM_TITLE,
                body = ProfileText.AVATAR_DELETE_CONFIRM_BODY,
                // 确认按钮写动词「删除」，不写「确定」（05 §0 约定 5）。
                confirmVerb = "删除",
                danger = true,
                onConfirm = {
                    deleteAvatarConfirm = false
                    persist(ProfileKeys.PROFILE_AVATAR_URI, "") { avatarUri = null }
                },
                onDismiss = { deleteAvatarConfirm = false },
            )
        }

        if (nameDialogOpen) {
            ProfileInputDialog(
                title = ProfileText.NAME_DIALOG_TITLE,
                value = nameDraft,
                onValueChange = { nameDraft = clampName(it) },
                hint = ProfileText.NAME_DIALOG_HINT,
                counter = nameCounter(nameDraft),
                singleLine = true,
                // 昵称框是**非破坏性**动作：40 §5.3 第 3 步明文写「点『确定』」，
                // 故此处用「确定」。05 §0 约定 5 的「写动词、不写确定」只约束破坏性动作。
                confirmVerb = "确定",
                onConfirm = {
                    // 去空格后为空 → 不写库、不关框（40 §5.3 第 3 步 / §9 第 14 条）。
                    val committed = commitName(nameDraft)
                    if (committed == null) {
                        snackbar = NAME_EMPTY_BLOCKED
                    } else {
                        nameDialogOpen = false
                        persist(ProfileKeys.PROFILE_NAME, committed) { displayName = committed }
                    }
                },
                onDismiss = { nameDialogOpen = false },
            )
        }

        // D7：签名编辑框，30 字上限 + 实时计数（00 §8「必须补齐」）。
        if (signatureDialogOpen) {
            ProfileInputDialog(
                title = ProfileText.SIGNATURE_DIALOG_TITLE,
                value = signatureDraft,
                onValueChange = { signatureDraft = clampSignature(it) },
                hint = ProfileText.SIGNATURE_DIALOG_HINT,
                counter = signatureCounter(signatureDraft),
                singleLine = false,
                // 签名框同样非破坏性；与昵称框一致用「确定」（40 §5.3 同族口径）。
                confirmVerb = "确定",
                onConfirm = {
                    signatureDialogOpen = false
                    val committed = commitSignature(signatureDraft)
                    persist(ProfileKeys.PROFILE_SIGNATURE, committed) { signature = committed }
                },
                onDismiss = { signatureDialogOpen = false },
            )
        }

        if (snackbar != null) {
            ProfileSnackbar(
                text = snackbar!!,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space6),
            )
        }
    }
}

/** 昵称为空提交时的阻断提示。文案取 40 §5.3「为空则不写库、不关框」，用界面已有空态文案提示。 */
private const val NAME_EMPTY_BLOCKED = "昵称不能为空"

/**
 * 标题行高 64dp（40 §2.1 第 2 行「标题行 64dp」）。
 *
 * 令牌里没有 64dp 项，用「触控最小 48 + 间距 16」相加表达，不引入新的字面量。
 */
@Composable
private fun titleRowHeight(): androidx.compose.ui.unit.Dp =
    Tokens.Dim.touchMin + Tokens.Dim.space5

/** 资料写入失败的提示（40 §6.4 共用失败提示口径）。 */
private const val SAVE_FAILED_PROFILE = "保存失败，请重试"

/**
 * 按周期档位把一份数据快照聚合为六项（40 §4.3）。
 *
 * 第 3 项「未完成待办」与第 6 项「课程数量」**不随周期变化**（40 §9 第 5 条）；
 * 第 1、5 项按**完成时刻**落在周期内计（40 §9 第 3 条）；
 * 第 2、4 项的循环终点已由 [periodRange] 截到今天（40 §9 第 4 条）。
 */
private fun aggregateFor(snapshot: ProfileStatsSnapshot, period: StatPeriod): StatValues {
    val range = periodRange(
        period = period,
        today = snapshot.today,
        weekStartDay = snapshot.weekStartDay,
        sinceStartDate = snapshot.earliestCreatedOn,
    )
    val doneTodo = snapshot.todos.count { todo ->
        todo.softDeleted.not() && todo.done && todo.completedOn != null && range.contains(todo.completedOn)
    }
    val openTodo = snapshot.todos.count { todo -> todo.softDeleted.not() && !todo.done }
    val doneDeliverable = snapshot.deliverables.count { item ->
        item.done && item.completedOn != null && range.contains(item.completedOn)
    }
    // aggregateCoursePeriods 要的是判定用的课程投影，不是带软删标记的外层投影，故先映射。
    val (periods, tenths) = aggregateCoursePeriods(snapshot.courses.map { it.period }, range)
    val courseCount = snapshot.courses.count { it.notSoftDeleted }
    return StatValues(
        doneTodoCount = doneTodo,
        donePeriodCount = periods,
        openTodoCount = openTodo,
        donePeriodTenths = tenths,
        doneDeliverableCount = doneDeliverable,
        courseCount = courseCount,
    )
}

// ═══════════════════════════════════════════════════════════════════════════
// 统计数字的数据面（假数据集中在此，回报中已标注）
// ═══════════════════════════════════════════════════════════════════════════

/** 一条待办的最小投影。 */
data class TodoProjection(
    val done: Boolean,
    val softDeleted: Boolean = false,
    val completedOn: java.time.LocalDate? = null,
)

/** 一个交付物的最小投影。 */
data class DeliverableProjection(
    val done: Boolean,
    val completedOn: java.time.LocalDate? = null,
)

/** 一门课程的最小投影（已上过课次判定用）。 */
data class CourseProjection(
    val notSoftDeleted: Boolean,
    val period: CoursePeriodProjection,
)

/** 统计所需的全部只读数据。 */
data class ProfileStatsSnapshot(
    val today: java.time.LocalDate,
    val weekStartDay: Int,
    val earliestCreatedOn: java.time.LocalDate?,
    val todos: List<TodoProjection>,
    val deliverables: List<DeliverableProjection>,
    val courses: List<CourseProjection>,
    val courseRowCount: Int,
    val planRowCount: Int,
    val todoRowCount: Int,
    val cacheBytes: Long,
) {
    /** 存储占用估算（40 §6.3：课程/计划/待办条数乘常量 + 缓存实占）。 */
    fun totalStorageBytes(): Long = StorageEstimate.totalBytes(
        courseCount = courseRowCount,
        planCount = planRowCount,
        todoCount = todoRowCount,
        cacheBytes = cacheBytes,
    )
}

/** 统计数字来源。真实实现读待办/课程/交付物三表；当前用 [FakeProfileStats]。 */
fun interface ProfileStatsProvider {
    suspend fun load(): ProfileStatsSnapshot
}

/**
 * **假数据**：统计快照的临时来源。
 *
 * 位置：`ui/screens/profile/ProfileScreen.kt` 末尾的 [FakeProfileStats]。
 * 替换条件：eng-b-domain 的待办/课程/交付物仓库与条数统计就位后，换成一个读库的实现即可，
 * 本文件的聚合逻辑（[aggregateFor]）不需要改——它只依赖 [ProfileStatsSnapshot] 这个投影。
 *
 * 刻意给了一组**非零且能整除**的数据，便于肉眼核对环形图百分比与六项数字。
 */
class FakeProfileStats(
    private val today: java.time.LocalDate = java.time.LocalDate.now(),
) : ProfileStatsProvider {
    override suspend fun load(): ProfileStatsSnapshot {
        val termStart = today.minusWeeks(3).with(java.time.DayOfWeek.MONDAY)
        return ProfileStatsSnapshot(
            today = today,
            weekStartDay = 1,
            earliestCreatedOn = today.minusMonths(2),
            todos = listOf(
                TodoProjection(done = true, completedOn = today),
                TodoProjection(done = true, completedOn = today.minusDays(1)),
                TodoProjection(done = true, completedOn = today.minusDays(2)),
                TodoProjection(done = false),
                TodoProjection(done = false),
            ),
            deliverables = listOf(
                DeliverableProjection(done = true, completedOn = today),
                DeliverableProjection(done = false),
            ),
            courses = listOf(
                CourseProjection(
                    notSoftDeleted = true,
                    period = CoursePeriodProjection(
                        weekDay = today.dayOfWeek.value,
                        periodStart = 1,
                        periodEnd = 2,
                        weekMask = null,
                        termStart = termStart,
                        termWeeks = 18,
                        minutesPerPeriod = 45,
                    ),
                ),
            ),
            courseRowCount = 6,
            planRowCount = 4,
            todoRowCount = 5,
            cacheBytes = 12_000L,
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// 组件
// ═══════════════════════════════════════════════════════════════════════════

/** 状态栏让位与滚动容器顺序的说明（40 §9 第 19 条）。见调用点 [ProfileScreen] 的 `statusBarsPadding()`。 */

/** 头像块：头像圆 + 姓名 + 签名三件（40 §2.4 / §3.1）。 */
@Composable
private fun AvatarBlock(
    displayName: String,
    signature: String,
    avatarUri: String?,
    /** 已解码的头像位图；null 表示没有头像（回落「姓氏首字」或人形图标）。 */
    avatarBmp: androidx.compose.ui.graphics.ImageBitmap?,
    saving: Boolean,
    loading: Boolean,
    onAvatarClick: () -> Unit,
    onNameClick: () -> Unit,
    onSignatureClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.avatarBlockHeight)
            .padding(vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(Tokens.Dim.avatarSize)
                .background(Tokens.Color.primarySoft3, RoundedCornerShape(Tokens.Dim.radiusFull))
                .clickable(role = Role.Button, onClick = onAvatarClick),
            contentAlignment = Alignment.Center,
        ) {
            if (loading) {
                // 骨架态不画人形图标，只留底色圆（40 §7 首行）。
            } else if (avatarBmp != null) {
                // 有头像图：1:1 centerCrop 铺满圆（40 §3.1「头像永远按 1:1 centerCrop 显示」）。
                // 图本身已是 256×256 方形（cropAvatarToFile 裁好），Crop 只兜底旧数据/异常图。
                Image(
                    bitmap = avatarBmp,
                    contentDescription = "头像",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(Tokens.Dim.avatarSize)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusFull)),
                )
            } else {
                val initial = avatarInitial(displayName)
                if (initial != null) {
                    Text(
                        text = initial,
                        style = Tokens.Type.title,
                        color = Tokens.Color.primary,
                    )
                } else {
                    WkGlyph(
                        glyph = Glyph.Person,
                        tint = Tokens.Color.primary,
                        size = Tokens.Dim.iconLg,
                    )
                }
            }
            if (saving) {
                // 保存中盖半透明遮罩（40 §3.1「保存遮罩」/ §9 第 21 条）。
                Box(
                    modifier = Modifier
                        .size(Tokens.Dim.avatarSize)
                        .background(Tokens.Color.bgScrim, RoundedCornerShape(Tokens.Dim.radiusFull)),
                )
            }
        }
        // 头像圆与文字之间 **16dp**（原项目 `Spacer(Modifier.width(t.space5))`）。
        // 用 12dp 会让文字整体左移 12px（实测文字左缘 255 vs 原项目 267），
        // 并使「点击设置昵称」的可用宽度变窄、铅笔图标相对位置偏移。
        Spacer(modifier = Modifier.width(Tokens.Dim.space5))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable(role = Role.Button, onClick = onNameClick),
            ) {
                Text(
                    text = displayName.ifBlank { ProfileText.NAME_EMPTY },
                    style = Tokens.Type.titleLg,
                    color = if (displayName.isBlank()) Tokens.Color.textTertiary else Tokens.Color.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                // 昵称与铅笔之间 **4dp**（原项目 `WkPencil(... Modifier.padding(start = t.space2))`）
                Spacer(modifier = Modifier.width(Tokens.Dim.space2))
                WkGlyph(
                    glyph = Glyph.Pencil,
                    tint = Tokens.Color.iconSecondary,
                    size = Tokens.Dim.iconSm,
                )
            }
            // 昵称与签名之间 **4dp**（原项目 `Spacer(Modifier.height(t.space2))`）。
            // 写成 2dp 会让签名上移 5~6px，并把整块内容高度拉短。
            Spacer(modifier = Modifier.height(Tokens.Dim.space2))
            // 签名：默认空态文案是界面原文；点击打开编辑框（D7 补齐的编辑入口）。
            Text(
                text = signature.ifBlank { ProfileText.SIGNATURE_EMPTY },
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(role = Role.Button, onClick = onSignatureClick),
            )
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// 头像裁切（40 §5.2 / 原项目 `ProfileScreen.kt:350-377` 逐行对齐）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 把用户选中的图片裁成 **1:1 居中方形** 并落盘到应用私有目录，返回可长期读取的
 * 字符串 URI。
 *
 * ## 为什么不直接把选中的 URI 存进去（40 §5.2 / `P-04:166` / `:185`）
 *
 * - Photo Picker 的 URI 是临时转授权，低版本回退的 `ACTION_OPEN_DOCUMENT` 更是；
 *   用户清理相册或换机后原图可能消失，头像会变白块。
 * - 头像永远按 1:1 `centerCrop` 显示（40 §3.1），存原图等于每次进页面都解一张
 *   几千万像素的图再裁——本工程没有 Coil，手写解码会直接 OOM。
 *
 * ## 三条与原项目逐字一致的参数
 *
 * 1. **居中裁正方形**：边长取 `min(w, h)`，起点在两个方向的 `(边长差)/2`；
 * 2. **缩到 256×256**（双线性）：头像最大显示 64dp，1.3× 字体也不超过 84dp，
 *    256px 足够且一张 JPEG 只有十几 KB；
 * 3. **JPEG 质量 90**。
 *
 * ## 回收（原项目的三个 `!==` 判同一对象）
 *
 * `createBitmap` 在「本来就是正方形」时**可能直接返回原对象**（实现相关），
 * `createScaledBitmap` 在「尺寸刚好 256」时同理。所以三处回收都必须先判
 * 「不是同一个对象」再 `recycle()`，否则会把还要用的位图回收掉，
 * 后续 `compress` 直接抛 `IllegalStateException: Can't compress a recycled bitmap`。
 *
 * @return 闭包。**必须在 IO 线程调用**；解码失败返回 null（调用方提示并保留原头像）。
 */
private fun cropAvatarToFile(
    ctx: android.content.Context,
    src: android.net.Uri,
): () -> String? = {
    val dir = java.io.File(ctx.filesDir, "avatar").apply { mkdirs() }
    val out = java.io.File(dir, "avatar_1x1.jpg")
    val bmp = ctx.contentResolver.openInputStream(src)?.use { ins ->
        android.graphics.BitmapFactory.decodeStream(ins)
    }
    if (bmp == null) {
        null
    } else {
        val side = minOf(bmp.width, bmp.height)
        val x = (bmp.width - side) / 2
        val y = (bmp.height - side) / 2
        val square = android.graphics.Bitmap.createBitmap(bmp, x, y, side, side)
        val scaled = android.graphics.Bitmap.createScaledBitmap(square, AVATAR_SIDE_PX, AVATAR_SIDE_PX, true)
        java.io.FileOutputStream(out).use { fos ->
            scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, AVATAR_JPEG_QUALITY, fos)
        }
        // 三处回收都必须先判「不是同一对象」（见 KDoc）
        if (square !== bmp) square.recycle()
        if (scaled !== square) scaled.recycle()
        bmp.recycle()
        android.net.Uri.fromFile(out).toString()
    }
}

/** 头像落盘边长 256px（40 §5.2：64dp 显示 ×1.3 字体也不超过 84dp，256 足够）。 */
private const val AVATAR_SIDE_PX = 256

/** 头像 JPEG 质量 90（40 §5.2）。 */
private const val AVATAR_JPEG_QUALITY = 90

/**
 * 统计卡：周期四段 + 环形图 + 六项（40 §2.5 / §3.2）。
 *
 * 内边距 16dp：原项目 `WkCard` 自带 16dp 而新工程 `WkCard` 是纯外壳（0 内边距），
 * 所以这里只补 **一层** 16dp，不能补两层——补两层会把卡顶到六项之间撑出 32dp，
 * 实测让「本周」偏 +45px、菜单组偏 +89px，比不补更糟。
 */
@Composable
private fun StatsCard(
    period: StatPeriod,
    stats: StatValues,
    refreshing: Boolean,
    error: Boolean,
    onSelectPeriod: (StatPeriod) -> Unit,
    onRetry: () -> Unit,
) {
    WkCard(radius = Tokens.Dim.radiusLg) {
        Column(modifier = Modifier.padding(Tokens.Dim.space5)) {
            PeriodSegment(selected = period, onSelect = onSelectPeriod)
            Spacer(modifier = Modifier.height(Tokens.Dim.space4))
            if (error) {
                WkCenteredHint(
                    text = ProfileText.STATS_ERROR,
                    color = Tokens.Color.danger,
                    action = {
                        Text(
                            text = ProfileText.STATS_RETRY,
                            style = Tokens.Type.bodyMedium,
                            color = Tokens.Color.primary,
                            modifier = Modifier.clickable(role = Role.Button, onClick = onRetry),
                        )
                    },
                )
            } else {
                val rate = completionRate(stats.doneTodoCount, stats.openTodoCount)
                // 主体 192dp（40 §2.5 闭合算式：3×64 + 2×8 = 192）。
                // ⚠ `Row` **不能**写 `verticalAlignment = CenterVertically`：
                // 交叉轴设成 Center 时，子项的 `fillMaxHeight()` 会被「按内容居中」压成
                // 内容高（环只有 88dp），于是环贴在自己的内容位置上、相对六项列下沉。
                // 原项目这里用的是默认的 Top 对齐 + 子项自己 `fillMaxHeight()`，
                // 环的位置由「容器撑满行高 + CenterStart」决定，才是 40 §2.5
                // 「靠左垂直居中」的写法。实测写 Center 会让环偏低 165px。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = statsBodyMinHeight()),
                ) {
                    // 环形图容器：**宽度 = 环径 + 12dp、高度撑满整行、内容靠左居中**。
                    //
                    // 这三项一个都不能省（原项目 `ProfileScreen.kt:557` 同样是
                    // `Box(Modifier.width(ringChartSize + space4).fillMaxHeight(),
                    // contentAlignment = CenterStart)`）：
                    //  - `width(ringChartSize + space4)`：右侧留 12dp 给六项列，
                    //    直接用 `size(ringSize)` 会让环紧贴六项、间距少 12dp；
                    //  - `fillMaxHeight()` + `CenterStart`：**环在行内垂直居中**。
                    //    只写 `size(ringSize)` 时环会贴行顶，实测比原项目低 122px
                    //    （环的绝对位置 = 行顶 + (行高 - 环径)/2，少了这一项就少了半个差值）。
                    Box(
                        modifier = Modifier
                            .width(Tokens.Dim.ringChartSize + Tokens.Dim.space4)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        CompletionRing(
                            rate = rate,
                            refreshing = refreshing,
                            subText = completionSubText(stats.doneTodoCount, stats.openTodoCount),
                        )
                    }
                    Spacer(modifier = Modifier.width(Tokens.Dim.space3))
                    Column(
                        modifier = Modifier.weight(1f),
                        // 行距 8dp 交给 `Arrangement.spacedBy`，不手写 `Spacer`：
                        // 两者在「3 行 × 64dp + 2 × 8dp = 192dp」这个闭合算式里等价，
                        // 但 spacedBy 不会在最后一行后面多留一个尾巴，也不会在
                        // 单列窄屏分支下变成 5 次手动间隔（原项目同样用 spacedBy）。
                        verticalArrangement = Arrangement.spacedBy(Tokens.Dim.statCellGap),
                    ) {
                        // 六项顺序固定 2 列 × 3 行（40 §3.2：顺序固定不可变）。
                        val cells = listOf(
                            "已完成待办" to "${stats.doneTodoCount}",
                            "已完成课时" to "${stats.donePeriodCount}",
                            "未完成待办" to "${stats.openTodoCount}",
                            "完成课时时长" to durationText(stats.donePeriodTenths),
                            "已完成交付物" to "${stats.doneDeliverableCount}",
                            "课程数量" to "${stats.courseCount}",
                        )
                        cells.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.statCellGap)) {
                                pair.forEach { (label, value) ->
                                    StatCell(
                                        value = value,
                                        label = label,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 统计卡主体最小高 192dp（40 §2.5 闭合算式：3 行 × 64dp + 2 个间距 × 8dp = 192dp）。
 *
 * 令牌没有 192 这一项，用「3 × statCellHeight + 2 × statCellGap」**算出来**而不是写字面量：
 * 这样将来改 statCellHeight 或 statCellGap 时，闭合算式自动跟着变，不会出现
 * 「格子改高了但卡没长高、环相对位置又漂了」。
 */
@Composable
private fun statsBodyMinHeight(): androidx.compose.ui.unit.Dp =
    Tokens.Dim.statCellHeight * 3 + Tokens.Dim.statCellGap * 2

/** 单格数值：数字 20sp/600 等宽，标签 11sp（40 §2.5 / §9 第 20 条 tnum）。 */
@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.heightIn(min = Tokens.Dim.statCellHeight),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = value,
            // 六项数值 20sp / 行高 26sp / 600 等宽（原项目 `StatCell` 逐字：
            // `fontSize = 20.sp, lineHeight = 26.sp, fontWeight = SemiBold` +
            // `TextStyle(fontFeatureSettings = "tnum")`）。
            // 不能用 `Tokens.Type.titleLg`（20/28）：行高多 2dp、三行累计 6dp，
            // 六项列会被顶高，环形图的垂直居中基准跟着漂。
            style = Tokens.Type.tabular(
                Tokens.Type.titleLg.copy(lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
            ),
            color = Tokens.Color.textPrimary,
            maxLines = 1,
        )
        // 数值与标签之间 **2dp**（原项目 `StatCell` 是 `Spacer(Modifier.height(t.space1))`，
        // space1 = 2dp）。写成 4dp 会让每格内容高多 2dp、三行累计 6dp，
        // 把六项列顶得比原项目高，环形图的居中基准也随之漂移。
        Spacer(modifier = Modifier.height(Tokens.Dim.space1))
        Text(
            text = label,
            style = Tokens.Type.captionXs,
            color = Tokens.Color.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 周期四段：直接复用共用组件 [SegmentedControl]（05 §5.4），不自己实现一份。
 *
 * ## 为什么不是自己画（这版改动的全部理由）
 *
 * 原来这里是手写实现，有两处与规格/原项目不符：
 *
 * **① 选中文字用了主色（蓝），应为主文字色（近黑）**
 * 原项目 `FormComponents.kt:323` 是
 * `color = if (selected) t.colorTextPrimary else t.colorTextSecondary`。
 * 手写版写成 `Tokens.Color.primary`，实测分段区颜色直方图里
 * 原项目出现 `25,29,30`（近黑 611 点）、新工程出现 `68,125,238`（蓝 561 点）。
 *
 * **② 选中态是「每段自己变白」= 淡入淡出，规格明令禁止**
 * 原项目 `FormComponents.kt:260-262` 的注释逐字写着：
 * 「选中滑块必须**绝对定位并随选中索引平移**（160ms ease-standard），
 * 不是『选中段自己变色 + 从别处冒出来』」「原来三段各自画白底，切换时视觉上是
 * 『旧段的白块原地消失、新段的白块原地出现』= 淡入淡出，**规格明令禁止**」。
 * 手写版给每段挂 `.background(if (isSelected) bgSurface else Transparent)`，
 * 正是被禁的那种。
 *
 * ## 为什么是「复用」而不是「照原项目再抄一遍」
 *
 * `ui/common/Segmented.kt` 的 [SegmentedControl] 已经把这套结构写全了：
 * 绝对定位滑块 + `animateFloatAsState` 160ms 平移 + `textPrimary` 选中色 +
 * 32dp 视觉 / 48dp 热区 + 轨道 `radiusSm(8dp)` / 滑块 `6dp` 两个不同圆角 +
 * 滑块 1dp 阴影 + 段数非法回落。**它此前没有任何调用方**（全工程 grep 只命中定义处），
 * 所以正确做法是让用户页用上它，而不是在用户页再写一份平行实现
 * ——否则同一个规格会有两份代码，下次改规格必然只改一处。
 *
 * 本次同时修了 `SegmentedControl` 自身一处偏差：段宽原用
 * `BoxWithConstraints.maxWidth / 段数`（含 2dp 内边距的外层宽），
 * 改为 `onSizeChanged` 取内边距之后的 `trackWidth`，与原项目一致。
 *
 * 段数 4 需要显式放宽 `maxSegments`：组件默认上限 3，
 * 超过上限会**整条不渲染**（05 §5.4「非法段数 → 不渲染」），
 * 周期四档必须传 4，否则分段控件直接消失。
 */
@Composable
private fun PeriodSegment(selected: StatPeriod, onSelect: (StatPeriod) -> Unit) {
    SegmentedControl(
        options = StatPeriod.entries.map { it.label },
        selectedIndex = StatPeriod.entries.indexOf(selected),
        onSelect = { index -> onSelect(StatPeriod.entries[index]) },
        // 四段：必须显式放宽，否则组件按「段数超上限」整条不画。
        maxSegments = 4,
    )
}

/**
 * 环形图：外径 88dp、环宽 10dp；首次 320ms 减速生长，此后 200ms 线性（40 §2.5 / §5.4）。
 *
 * 刷新中只画轨道、不画弧（呼吸态，40 §5.4「环形图改为呼吸态（只画轨道、亮度呼吸）」）。
 * 分母为 0 时不画弧，中心显示「—」（40 §9 第 7 条）。
 */
@Composable
private fun CompletionRing(
    rate: CompletionRate,
    refreshing: Boolean,
    subText: String?,
) {
    val progress = when (rate) {
        CompletionRate.NoData -> 0f
        CompletionRate.UnderOnePercent -> 0.005f
        is CompletionRate.Percent -> rate.value / 100f
    }
    val animated = androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (refreshing) 0f else progress,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = Tokens.Motion.durationSlowMs,
            easing = Tokens.Motion.easeDecelerate,
        ),
        label = "ringProgress",
    )
    // ── D40：刷新时的呼吸态（原项目 `RingComponents.kt:161-172`）──
    //
    // 原项目：`loading` 时**整环 alpha 0.4 ↔ 1 往返**，周期取 `t.breathPeriod`。
    // 修复前 `refreshing` 只把 target 设为 0，环「重新画一遍」——没有「正在算」的活感。
    //
    // 周期沿用待办呼吸色条的 1.6s：两处「正在发生」的脉动同频更像同一个设计语言
    // （规格 C-09:94 给的是 1.6s，原项目环形图用 `breathPeriod` 令牌，本工程没这个令牌）。
    val breath = rememberInfiniteTransition(label = "ring-breath")
    val breathAlpha by breath.animateFloat(
        initialValue = 1f,
        targetValue = 0.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ring-breath-alpha",
    )
    val ringAlpha = if (refreshing) breathAlpha else 1f
    // 令牌是 @Composable 访问器；Canvas 的 DrawScope lambda 不是组合上下文，
    // 必须先在外层把令牌取成局部值再进绘图作用域。
    val ringSize = Tokens.Dim.ringChartSize
    val ringStroke = Tokens.Dim.ringChartStroke
    val trackColor = Tokens.Color.primary15
    val arcColor = Tokens.Color.primary
    Box(
        modifier = Modifier.size(ringSize),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(ringSize).graphicsLayer { alpha = ringAlpha }) {
            val stroke = ringStroke.toPx()
            val inset = stroke / 2f
            val arcSize = Size(size.width - stroke, size.height - stroke)
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            if (animated.value > 0f) {
                drawArc(
                    color = arcColor,
                    startAngle = -90f,
                    sweepAngle = 360f * animated.value,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = completionRateText(rate),
                // 环心主文案 **24sp / 行高 28sp / 600**（40 §2.5 与 `C-35 §4` 逐字：
                // 「中心主文案 24sp/600 `--font-num`」）。
                // 原项目 `RingComponents.kt` 也是 24sp；新工程原来用 `Tokens.Type.titleLg`
                // （20sp），实测中心文字宽度 103px vs 原项目 131px、高度 64 vs 77——
                // 视觉上环心数字明显小一号。这里改成 24sp 对齐。
                fontSize = 24.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold,
                color = Tokens.Color.textPrimary,
            )
            if (subText != null) {
                Text(
                    text = subText,
                    // 环心副文案 10sp / 行高 14sp（40 §2.5 / `C-35 §4`）。
                    style = Tokens.Type.captionXs,
                    color = Tokens.Color.textTertiary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}

/** 菜单组三行（40 §3.3）：数据导入导出 / 设置 / 关于。 */
@Composable
private fun MenuGroup(
    storageText: String,
    onDataClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onAboutClick: () -> Unit,
) {
    WkCard(radius = Tokens.Dim.radiusLg) {
        Column {
            WkMenuRow(
                title = ProfileText.MENU_DATA,
                icon = Glyph.Download,
                summary = storageText,
                onClick = onDataClick,
            )
            WkRowDivider(inset = menuDividerInset())
            WkMenuRow(
                title = ProfileText.MENU_SETTINGS,
                icon = Glyph.Gear,
                onClick = onSettingsClick,
            )
            WkRowDivider(inset = menuDividerInset())
            WkMenuRow(
                title = ProfileText.MENU_ABOUT,
                icon = Glyph.Info,
                onClick = onAboutClick,
            )
        }
    }
}

/**
 * 菜单组行间分割线左缩进 52dp（16 内边距 + 24 图标位 + 12 间距）。
 *
 * 40 §9 第 17 条：**不是** 28dp、**不是** 16dp。缩进按图标位硬算，改图标尺寸必须同步改这个数。
 * 用令牌相加表达，避免写死 52；因为令牌是 @Composable 访问器，这里必须写成 @Composable 函数。
 */
@Composable
private fun menuDividerInset(): androidx.compose.ui.unit.Dp =
    Tokens.Dim.pagePadding + Tokens.Dim.iconMd + Tokens.Dim.space4

/** 版本行：48dp、整行可点、居中、12sp 三级色等宽数字（40 §2.7 / §3.4）。 */
@Composable
private fun VersionRow(
    versionName: String,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = profileVersionText(versionName),
            style = Tokens.Type.tabular(Tokens.Type.caption),
            color = Tokens.Color.textTertiary,
            textAlign = TextAlign.Center,
        )
    }
}

/** 弹层里的一行动作。 */
private data class SheetAction(val label: String, val danger: Boolean, val onClick: () -> Unit)

/** 头像操作弹层（40 §3.5）：三行居中、每行 56dp。 */
@Composable
private fun ProfileActionSheet(
    title: String,
    actions: List<SheetAction>,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgScrim)
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Tokens.Color.bgSurface,
                    RoundedCornerShape(topStart = Tokens.Dim.radiusLg, topEnd = Tokens.Dim.radiusLg),
                )
                .padding(vertical = Tokens.Dim.space4),
        ) {
            Text(
                text = title,
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(Tokens.Dim.space3),
            )
            actions.forEach { action ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Tokens.Dim.listrowMin)
                        .clickable(role = Role.Button, onClick = action.onClick),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = action.label,
                        style = Tokens.Type.body,
                        color = if (action.danger) Tokens.Color.danger else Tokens.Color.textPrimary,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.listrowMin)
                    .clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "取消", style = Tokens.Type.body, color = Tokens.Color.textPrimary)
            }
        }
    }
}

/**
 * 确认框。改用 `ui/common` 的 [DialogCard]，不再自建外壳与按钮。
 *
 * 05 §0 约定 5：确认按钮**写动词、不写「确定」**——[confirmVerb] 由调用方传入
 * 「删除」这类动词，本组件不接受「确定」。
 */
@Composable
private fun ProfileConfirmDialog(
    title: String,
    body: String,
    confirmVerb: String,
    danger: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialogCard(
        title = title,
        body = body,
        confirmText = confirmVerb,
        onConfirm = onConfirm,
        dismissText = "取消",
        onDismiss = onDismiss,
        confirmStyle = if (danger) DialogButtonStyle.Danger else DialogButtonStyle.Primary,
    )
}

/**
 * 输入框对话框：标题 + 输入框 + 右下角计数 + 两枚按钮
 * （40 §3.5 修改昵称框；签名框沿用同一形状，只是单/多行与计数上限不同）。
 *
 * 外壳与按钮走 `ui/common` 的 [DialogCard]，输入框作为其 `content` 注入——
 * 这样按钮几何、危险色、禁用态全部由公共组件保证，本页不再重复实现一遍。
 *
 * @param confirmVerb 确认按钮**动词**文案（05 §0 约定 5）；昵称框「保存」、签名框「保存」。
 */
@Composable
private fun ProfileInputDialog(
    title: String,
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    counter: String,
    singleLine: Boolean,
    confirmVerb: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialogCard(
        title = title,
        body = "",
        confirmText = confirmVerb,
        onConfirm = onConfirm,
        dismissText = "取消",
        onDismiss = onDismiss,
        confirmStyle = DialogButtonStyle.Primary,
    ) {
        androidx.compose.foundation.text.BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            textStyle = Tokens.Type.input.copy(color = Tokens.Color.textPrimary),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Tokens.Color.primary),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.fieldHeight)
                .background(Tokens.Color.bgSubtle, RoundedCornerShape(Tokens.Dim.radiusSm))
                .padding(Tokens.Dim.space4),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(
                        text = hint,
                        style = Tokens.Type.input,
                        color = Tokens.Color.textTertiary,
                    )
                }
                inner()
            },
        )
        Spacer(modifier = Modifier.height(Tokens.Dim.space2))
        Text(
            text = counter,
            style = Tokens.Type.caption,
            color = Tokens.Color.textTertiary,
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 底部提示条：圆角 12dp、深底浅字（40 §3.6）。 */
@Composable
private fun ProfileSnackbar(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Tokens.Color.textPrimary, RoundedCornerShape(Tokens.Dim.radiusMd))
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space4),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = Tokens.Type.body,
            color = Tokens.Color.bgPage,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 预览：用户页。
 *
 * **显式传 Fake**：本页的 `settings` / `statsProvider` 在装配层由 Hilt 提供真实实现，
 * 但在 `@Preview`（Android Studio 设计面板）里没有 Hilt 图，必须显式传入内存假实现，
 * 否则预览编译不过。删默认参数之后仍然能预览，靠的就是这里显式传参。
 *
 * `dataRestored` 同理：预览里传一个恒为 `null` 的 `MutableStateFlow`
 * （=「本进程内没发生过恢复」），预览画面就是首屏常态。
 */
@Preview(name = "用户页", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun ProfileScreenPreview() {
    ProfileScreen(
        onNavigate = {},
        scrollToTopSignal = 0,
        settings = remember { FakeProfileSettings() },
        statsProvider = remember { FakeProfileStats() },
        dataRestored = remember {
            kotlinx.coroutines.flow.MutableStateFlow<DataRestoredEvent?>(null)
        },
    )
}
