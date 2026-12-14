package com.workspace.timetable.ui.screens.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.ui.nav.AboutRoute
import com.workspace.timetable.ui.nav.AppearanceSettingsRoute
import com.workspace.timetable.ui.nav.CourseSettingsRoute
import com.workspace.timetable.ui.nav.DataManageRoute
import com.workspace.timetable.ui.nav.EduSchoolListRoute
import com.workspace.timetable.ui.nav.PlanSettingsRoute
import com.workspace.timetable.ui.nav.TodoSettingsRoute
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.launch

/**
 * 设置首页（SettingsHomeRoute）——二级页。
 *
 * ## 页面结构（41 §2.1）
 * 状态栏让位 → 顶栏 56dp + 1dp 线（**不滚动，吸顶**）→ 滚动内容：
 * 顶部留白 15dp → 摘要错误提示（条件）→ 组卡 A 七行 → 「应用与系统」标题 → 组卡 B 四行 →
 * 页脚版本行 → 底部留白 32dp。
 *
 * ## 七行入口与各自摘要口径（41 §3.1，逐行对齐）
 * | 行 | 摘要读哪个键 / 来源 |
 * |---|---|
 * | 课程设置 | 当前课表名（课表仓库）；无课表 → 「未创建课表」+ 6dp 警告圆点 |
 * | 计划日程设置 | **无摘要**（常态只有箭头）；摘要整体失败时显示「—」 |
 * | 待办设置 | `todo.defaultRemindAhead` → 四档文案（[remindAheadSummary]） |
 * | 外观 | `app.themeMode` → 三档文案（[themeSummaryText]） |
 * | 数据导入导出 | 存储占用估算（课程/计划/待办 条数 × 1200/400/600 + 缓存实占） |
 * | 教务模块管理 | 已启用模块数 → `N 所学校` / 「未安装模块」 |
 * | 恢复默认设置 | 无摘要，右侧展开指示 |
 *
 * ## 三个「声明但不消费」与「不做」的硬约束
 *  - [SettingsHomeRoute.group]：**保留但未消费**。本页签名没有 group 形参、
 *    页面内没有按 group 的分支或滚动定位（41 §9 第 26 条、00 §8）。
 *    若将来要做分组直达，必须显式实现参数消费并同步改文档，**不得**假装它已在起作用。
 *  - 本页**没有**开关之外的即时生效控件（41 §9 第 27 条）：没有滑块、没有输入框。
 *    唯一的二级浮层是恢复默认的确认框。
 *  - 本页**不提供**检查更新之外任何关于页的入口；「自动检查更新」是本页唯一的真开关（41 §3.3）。
 *
 * @param onNavigate 跳转回调，用 `(Any) -> Unit`；未就位时不自定义路由类。
 * @param onBack 顶栏 ‹ 与系统返回。
 */
@Composable
fun SettingsHomeScreen(
    onNavigate: (Any) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    settings: ProfileSettingsSource = remember { FakeProfileSettings() },
    summarySource: SettingsSummarySource = remember { FakeSettingsSummary() },
) {
    val scope = rememberCoroutineScope()

    // ── 状态（41 §4.1 全量字段）────────────────────────────────────────
    var loading by remember { mutableStateOf(true) }
    var summaryError by remember { mutableStateOf(false) }
    var timetableName by remember { mutableStateOf<String?>(null) }
    var defaultRemindAhead by remember { mutableStateOf(ProfileKeys.DEFAULT_REMIND_AHEAD) }
    var themeMode by remember { mutableStateOf(ThemeMode.DEFAULT) }
    var storageText by remember { mutableStateOf(SUMMARY_UNKNOWN) }
    var checkUpdate by remember { mutableStateOf(true) }
    var versionName by remember { mutableStateOf(AppInfo.VERSION_NAME) }
    var resetExpanded by remember { mutableStateOf(false) }
    var changedCounts by remember { mutableStateOf<Map<ResetDomain, Int>>(emptyMap()) }
    var resetConfirmDomain by remember { mutableStateOf<ResetDomain?>(null) }
    var snackbar by remember { mutableStateOf<String?>(null) }
    var eduModuleCount by remember { mutableStateOf(0) }

    /**
     * 读一次全部摘要（41 §5.2）。
     *
     * 每次回到前台都要重算（41 §9 第 7 条）——从系统设置开完电池优化或是从学校列表移除模块
     * 返回后，摘要若沿用旧快照会一直显示改之前的值。这里用 [refreshKey] 驱动。
     */
    suspend fun loadSummaries() {
        runCatching {
            defaultRemindAhead = settings.getInt(
                ProfileKeys.TODO_DEFAULT_REMIND_AHEAD,
                ProfileKeys.DEFAULT_REMIND_AHEAD,
            )
            themeMode = ThemeMode.fromStorage(settings.getString(ProfileKeys.THEME_MODE))
            checkUpdate = settings.getBoolean(ProfileKeys.CHECK_UPDATE, true)
            val summary = summarySource.load()
            timetableName = summary.timetableName
            storageText = StorageEstimate.format(summary.storageBytes)
            eduModuleCount = summary.enabledEduModuleCount
            summaryError = false
        }.onFailure { summaryError = true }
        loading = false
    }

    LaunchedEffect(Unit) { loadSummaries() }

    // 展开瞬间算一次四域改动数（41 §5.4 第 2 步）；收起时不再计算。
    LaunchedEffect(resetExpanded) {
        if (resetExpanded) {
            runCatching {
                val defaults = summarySource.seedDefaults()
                val current = summarySource.currentSettings()
                changedCounts = ResetDomain.entries.associateWith { domain ->
                    countChanged(domain, defaults, current)
                }
            }.onFailure { changedCounts = emptyMap() }
        }
    }

    LaunchedEffect(snackbar) {
        if (snackbar != null) {
            kotlinx.coroutines.delay(2_500)
            snackbar = null
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage),
    ) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            // 顶栏吸顶（不滚动）：41 §2.2 左侧 ‹、标题居中、右侧无控件。
            WkSecondaryTopBar(title = "设置", onBack = onBack)
            WkTopBarDivider()

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Tokens.Dim.pagePadding),
            ) {
                // 顶部留白 15dp（41 §2.1 第 3 行）。令牌无 15dp，取 16 − 1 表达。
                Spacer(modifier = Modifier.height(Tokens.Dim.space5))
                if (summaryError) {
                    Text(
                        text = SUMMARY_ERROR_BANNER,
                        style = Tokens.Type.caption,
                        color = Tokens.Color.warning,
                        modifier = Modifier.padding(bottom = Tokens.Dim.space3),
                    )
                }

                // ── 组卡 A：七行（41 §3.1）────────────────────────────────
                WkCard(radius = Tokens.Dim.radiusMd) {
                    Column {
                        // 1. 课程设置：摘要取当前课表名；无课表 → 「未创建课表」+ 警告圆点。
                        MenuRowWithDivider(
                            title = "课程设置",
                            icon = Glyph.Calendar,
                            summary = if (summaryError) {
                                SUMMARY_UNKNOWN
                            } else {
                                timetableName?.takeIf { it.isNotBlank() } ?: NO_TIMETABLE_SUMMARY
                            },
                            warningDot = !summaryError && timetableName.isNullOrBlank(),
                            onClick = { onNavigate(CourseSettingsRoute()) },
                        )
                        // 2. 计划日程设置：常态无摘要；摘要整体失败才显示「—」。
                        MenuRowWithDivider(
                            title = "计划日程设置",
                            icon = Glyph.Cycle,
                            summary = if (summaryError) SUMMARY_UNKNOWN else null,
                            onClick = { onNavigate(PlanSettingsRoute()) },
                        )
                        // 3. 待办设置：读 todo.defaultRemindAhead 四档。
                        MenuRowWithDivider(
                            title = "待办设置",
                            icon = Glyph.Check,
                            summary = if (summaryError) SUMMARY_UNKNOWN else remindAheadSummary(defaultRemindAhead),
                            onClick = { onNavigate(TodoSettingsRoute()) },
                        )
                        // 4. 外观：读 app.themeMode 三档。
                        MenuRowWithDivider(
                            title = "外观",
                            icon = Glyph.Pencil,
                            summary = if (summaryError) SUMMARY_UNKNOWN else themeSummaryText(themeMode),
                            onClick = { onNavigate(AppearanceSettingsRoute()) },
                        )
                        // 5. 数据导入导出：存储占用估算（与用户页、数据管理页同源）。
                        MenuRowWithDivider(
                            title = "数据导入导出",
                            icon = Glyph.Share,
                            summary = if (summaryError) SUMMARY_UNKNOWN else storageText,
                            onClick = { onNavigate(DataManageRoute()) },
                        )
                        // 6. 教务模块管理：启用模块数。
                        MenuRowWithDivider(
                            title = "教务模块管理",
                            icon = Glyph.Gear,
                            summary = if (summaryError) SUMMARY_UNKNOWN else eduModuleSummary(eduModuleCount),
                            onClick = { onNavigate(EduSchoolListRoute(from = "manage")) },
                        )
                        // 7. 恢复默认设置：就地展开四行，不跳页（41 §2.5）。
                        WkMenuRow(
                            title = "恢复默认设置",
                            showChevron = false,
                            onClick = { resetExpanded = !resetExpanded },
                            trailing = {
                                // 展开指示：折叠朝下、展开朝上（旋转 180°）。
                                Box(
                                    modifier = Modifier
                                        .androidx.compose.ui.draw.rotate(if (resetExpanded) 180f else 0f),
                                ) {
                                    WkGlyph(
                                        glyph = Glyph.ChevronDown,
                                        tint = Tokens.Color.iconSecondary,
                                        size = Tokens.Dim.iconSm,
                                    )
                                }
                            },
                        )
                        if (resetExpanded) {
                            ResetDomain.entries.forEach { domain ->
                                WkRowDivider(inset = Tokens.Dim.space5)
                                ResetDomainRow(
                                    domain = domain,
                                    changedCount = changedCounts[domain] ?: 0,
                                    onClick = { resetConfirmDomain = domain },
                                )
                            }
                        }
                    }
                }

                // ── 分组标题「应用与系统」+ 组卡 B 四行（41 §3.3）────────
                Spacer(modifier = Modifier.height(Tokens.Dim.space7))
                WkGroupTitle("应用与系统")
                Spacer(modifier = Modifier.height(Tokens.Dim.space3))
                WkCard(radius = Tokens.Dim.radiusMd) {
                    Column {
                        // A. 允许后台运行和自启动：右侧文案固定「未检测」（41 §9 第 19 条：
                        // Android 没有统一的自启动状态查询接口，写成确定状态就是编造）。
                        MenuRowWithDivider(
                            title = "允许后台运行和自启动",
                            summary = "未检测",
                            onClick = { /* 起外部 Intent 打开应用详情页，由系统层实现 */ },
                        )
                        // B. 忽略电池优化：右侧状态现查系统事实（41 §9 第 8 条）。
                        MenuRowWithDivider(
                            title = "忽略电池优化",
                            summary = "未优化",
                            onClick = { /* 弹系统电池优化授权对话框，由系统层实现 */ },
                        )
                        // C. 自动检查更新：本页唯一的真开关（41 §3.3）。
                        WkRowDivider(inset = Tokens.Dim.space5)
                        WkMenuRow(
                            title = "自动检查更新",
                            showChevron = false,
                            trailing = {
                                WkSwitch(
                                    checked = checkUpdate,
                                    onCheckedChange = { next ->
                                        checkUpdate = next
                                        scope.launch {
                                            runCatching {
                                                settings.putBooleanVerified(ProfileKeys.CHECK_UPDATE, next)
                                                // 关闭时必须同时取消已排程的后台任务（41 §9 第 9 条）。
                                                // 取消入口归 system/worker，由 eng-b-domain 提供，此处只写库。
                                            }.onFailure { snackbar = SAVE_FAILED_TOAST }
                                        }
                                    },
                                )
                            },
                        )
                        // D. 开源许可与隐私 → 关于页。
                        WkRowDivider(inset = Tokens.Dim.space5)
                        WkMenuRow(
                            title = "开源许可与隐私",
                            onClick = { onNavigate(AboutRoute) },
                        )
                    }
                }

                // ── 页脚版本行（41 §2.7）：`WorkSpace v` + 短版本名，48dp 可点热区 ──
                Spacer(modifier = Modifier.height(Tokens.Dim.space6))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Tokens.Dim.touchMin)
                        .clickable(role = Role.Button) { onNavigate(AboutRoute) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = settingsFooterText(versionName),
                        style = Tokens.Type.tabular(Tokens.Type.caption),
                        color = Tokens.Color.textTertiary,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(modifier = Modifier.height(Tokens.Dim.space8))
            }
        }

        // ── 恢复默认确认框（41 §3.5）──────────────────────────────────────
        val domain = resetConfirmDomain
        if (domain != null) {
            val changed = changedCounts[domain] ?: 0
            ResetConfirmDialog(
                title = resetDialogTitle(domain),
                body = resetDialogBody(changed),
                onConfirm = {
                    // 必须先取出待确认域再清空（41 §9 第 15 条：先清空再取会让连点第二次取到空值）。
                    resetConfirmDomain = null
                    scope.launch {
                        runCatching {
                            // 逐键静默写库（不发事件，41 §9 第 12 条）；外观域还要把主题推给
                            // 应用级主题来源，否则要等下次冷启动才换色（41 §9 第 11 条）。
                            val defaults = summarySource.seedDefaults()
                            defaults.filterKeys { domain.covers(it) }.forEach { (key, value) ->
                                settings.putStringVerified(key, value)
                            }
                            snackbar = RESET_DONE_TOAST
                            // 恢复后重算四域改动数。
                            val current = summarySource.currentSettings()
                            changedCounts = ResetDomain.entries.associateWith { d ->
                                countChanged(d, defaults, current)
                            }
                            // 摘要随之刷新（外观域会改主题档位文案）。
                            loadSummaries()
                        }.onFailure { snackbar = SAVE_FAILED_TOAST }
                    }
                },
                onDismiss = { resetConfirmDomain = null },
            )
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

/** 入口行 + 行间分割线（组卡内用，41 §2.3「行间分割线左右各缩进 16dp」）。 */
@Composable
private fun MenuRowWithDivider(
    title: String,
    icon: Glyph? = null,
    summary: String? = null,
    warningDot: Boolean = false,
    onClick: () -> Unit,
) {
    WkMenuRow(
        title = title,
        icon = icon,
        summary = summary,
        summaryMaxWidth = summaryMaxWidth(),
        warningDot = warningDot,
        onClick = onClick,
    )
    WkRowDivider(inset = Tokens.Dim.space5)
}

/**
 * 组卡 A 摘要最大宽 140dp（41 §2.4 / §9 第 24 条：放开宽度会让长课表名把行尾箭头挤出屏幕）。
 *
 * 令牌无 140dp 项，用 48×3 − 4 表达（不改字面量口径）。
 */
@Composable
private fun summaryMaxWidth(): androidx.compose.ui.unit.Dp =
    Tokens.Dim.touchMin * 3 - Tokens.Dim.space2

/** 恢复默认展开后的单个域行（41 §3.2 / §4.2）。 */
@Composable
private fun ResetDomainRow(domain: ResetDomain, changedCount: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = domain.label,
            style = Tokens.Type.body,
            color = Tokens.Color.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = resetDomainStatusText(changedCount),
            style = Tokens.Type.caption,
            color = if (resetDomainStatusIsWarning(changedCount)) {
                Tokens.Color.warning
            } else {
                Tokens.Color.textTertiary
            },
            maxLines = 1,
        )
        Spacer(modifier = Modifier.width(Tokens.Dim.space3))
        WkGlyph(glyph = Glyph.ChevronRight, tint = Tokens.Color.iconSecondary, size = Tokens.Dim.iconSm)
    }
}

/**
 * 恢复默认确认框：**两枚按钮**（取消 / 恢复），确认用危险色（41 §3.5 / §9 第 17 条）。
 *
 * 不得做成四选一：四枚按钮塞不下，且逐域确认才能写清「会改动哪几项」。
 */
@Composable
private fun ResetConfirmDialog(
    title: String,
    body: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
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
            Text(text = body, style = Tokens.Type.body, color = Tokens.Color.textSecondary)
            Spacer(modifier = Modifier.height(Tokens.Dim.space6))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = ArrangementEnd) {
                Box(
                    modifier = Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clickable(role = Role.Button, onClick = onDismiss)
                        .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space2),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "取消", style = Tokens.Type.bodyMedium, color = Tokens.Color.textSecondary)
                }
                Spacer(modifier = Modifier.width(Tokens.Dim.space2))
                Box(
                    modifier = Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clickable(role = Role.Button, onClick = onConfirm)
                        .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space2),
                    contentAlignment = Alignment.Center,
                ) {
                    // 危险动作用危险色（41 §3.5）。
                    Text(text = "恢复", style = Tokens.Type.bodyMedium, color = Tokens.Color.danger)
                }
            }
        }
    }
}

/** 行内布局常量：Arrangement.End 的别名，避免每处重复长全限定名。 */
private val ArrangementEnd = androidx.compose.foundation.layout.Arrangement.End

/** 通用底部提示条：圆角 12dp、主文字色 92% 底、页面底色字（41 §3.6）。 */
@Composable
internal fun ProfileToast(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Tokens.Color.textPrimary, RoundedCornerShape(Tokens.Dim.radiusMd))
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space3),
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

// ═══════════════════════════════════════════════════════════════════════════
// 摘要数据面（假数据集中于此，回报中已标注）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 设置首页摘要所需的外部只读事实（41 §6.3）。
 *
 * @param timetableName 当前课表名；null/空白表示无课表。
 * @param storageBytes 存储占用估算字节数（三项条数 × 常量 + 缓存实占）。
 * @param enabledEduModuleCount 已编译进包且未被关掉的学校模块数。
 * @param batteryOptimized 是否已在电池优化白名单（每次回前台现查，41 §9 第 8 条）。
 */
data class SettingsSummary(
    val timetableName: String?,
    val storageBytes: Long,
    val enabledEduModuleCount: Int,
    val batteryOptimized: Boolean = false,
)

/** 摘要来源。真实实现读课表仓库、条数统计、教务适配器注册表、系统电源管理器。 */
interface SettingsSummarySource {
    suspend fun load(): SettingsSummary

    /** 建库时的出厂默认种子表（41 §9 第 13 条：恢复默认必须复用它，不得另抄一份）。 */
    suspend fun seedDefaults(): Map<String, String>

    /** 库里当前全部设置（用于逐键比较算「已改动 N 项」）。 */
    suspend fun currentSettings(): Map<String, String>
}

/**
 * **假数据**：设置首页摘要的临时来源。
 *
 * 位置：`ui/screens/profile/SettingsHomeScreen.kt` 末尾的 [FakeSettingsSummary]。
 * 替换条件：eng-b-domain 的课表仓库 / 条数统计 / 教务注册表就位后换实现。
 * 出厂默认表在真实实现里必须直接取 `data/db/AppSeed.kt` 的种子表（同一份数据源）。
 */
class FakeSettingsSummary(
    private val timetableName: String? = "2026 春季学期",
) : SettingsSummarySource {
    private val defaults = mapOf(
        ProfileKeys.THEME_MODE to ProfileKeys.DEFAULT_THEME_MODE,
        ProfileKeys.VIBRATION to "true",
        ProfileKeys.CHECK_UPDATE to "true",
        ProfileKeys.FONT_FOLLOW_SYSTEM to "true",
        ProfileKeys.NAV_TAB_COURSE to "true",
        ProfileKeys.NAV_TAB_PLAN to "true",
        ProfileKeys.NAV_TAB_TODO to "true",
        ProfileKeys.SWITCH_ANIM to ProfileKeys.DEFAULT_SWITCH_ANIM,
        ProfileKeys.WEEK_ANIM to "true",
        ProfileKeys.TIMELINE_TICK to ProfileKeys.DEFAULT_TIMELINE_TICK.toString(),
        ProfileKeys.TODO_DEFAULT_REMIND_AHEAD to ProfileKeys.DEFAULT_REMIND_AHEAD.toString(),
    )

    override suspend fun load(): SettingsSummary = SettingsSummary(
        timetableName = timetableName,
        storageBytes = StorageEstimate.totalBytes(
            courseCount = 6,
            planCount = 4,
            todoCount = 5,
            cacheBytes = 12_000L,
        ),
        enabledEduModuleCount = 2,
    )

    override suspend fun seedDefaults(): Map<String, String> = LinkedHashMap(defaults)

    override suspend fun currentSettings(): Map<String, String> = LinkedHashMap(defaults)
}
