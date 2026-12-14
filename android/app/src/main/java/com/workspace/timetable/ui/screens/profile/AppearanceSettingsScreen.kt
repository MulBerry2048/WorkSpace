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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.ui.nav.CourseSettingsRoute
import com.workspace.timetable.ui.nav.TodoSettingsRoute
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.launch

/**
 * 外观设置（AppearanceSettingsRoute）——二级页。
 *
 * ## 页面结构（42 §2.1）
 * 状态栏让位 → 顶栏 56dp + 1dp 线 → 读设置失败横幅（条件）→ 滚动内容：
 * 16dp 顶距 → 卡1 主题与字号（3 行）→ 20dp → 卡2 底部导航栏（4 行）→ 20dp →
 * 卡3 课程表（3 行，条件时卡下补一句）→ 20dp → 卡4 时间轴（2 行）→ 24dp → 页脚 → 16dp。
 *
 * 本页卡片**无描边**，只有圆角与底色（42 §2.3）——与设置首页的「圆角 + 描边」不同。
 *
 * ## 「至少保留两个页签」的下限规则（42 §3.3 / §9 第 16 条）
 * 判定集中在 [toggleNavTab] 这**一个入口**里，不在三个开关各自的 setter 里各判一遍。
 * 只剩 1 个可关页签时再关它 → 拒绝、**开关自动回弹**（界面不写库、状态不变）、
 * 弹提示「至少保留两个页签」。用户页签恒锁定，点任意位置只弹「用户页签必须保留」。
 *
 * ## 声明但不消费、以及刻意不做的
 *  - [AppearanceSettingsRoute.from]：**保留但未消费**，本页签名没有 from 形参（42 §9 第 28 条）。
 *  - **不实现**「存为默认模板」与「取消外观默认设置」两个入口（42 §9 第 29 条、00 §8）。
 *  - **不做**「定时」主题档、**不做**强调色选择器、**不做**字号档位滑块——
 *    字号只有「跟随系统」一个布尔开关（42 §9 第 7、8、9 条）。
 */
@Composable
fun AppearanceSettingsScreen(
    onNavigate: (Any) -> Unit,
    onBack: () -> Unit,
    /**
     * 设置读写面。**必需参数，无默认值**——默认参数指向 Fake 会让装配点不可见，
     * 漏传即编译失败。由 Hilt 提供 `DaoProfileSettings`。
     */
    settings: ProfileSettingsSource,
    /**
     * 外观事实与三项写入。**必需参数，无默认值**，理由同上。
     * 由 Hilt 提供 `DaoAppearanceSource`。
     */
    appearanceSource: AppearanceSource,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()

    // ── 状态（42 §4.1 全量字段）────────────────────────────────────────
    var snapshot by remember { mutableStateOf(APPEARANCE_DEFAULTS) }
    var loadError by remember { mutableStateOf(false) }
    var snackbar by remember { mutableStateOf<String?>(null) }
    var themeExpanded by remember { mutableStateOf(false) }
    var switchAnimExpanded by remember { mutableStateOf(false) }
    var timelineExpanded by remember { mutableStateOf(false) }
    var systemInDark by remember { mutableStateOf(false) }
    var narrow by remember { mutableStateOf(false) }

    // 进页面一次性读全量设置成快照（42 §5.7）。
    LaunchedEffect(Unit) {
        runCatching {
            val tabs = NavTabState(
                course = settings.getBoolean(ProfileKeys.NAV_TAB_COURSE, true),
                plan = settings.getBoolean(ProfileKeys.NAV_TAB_PLAN, true),
                todo = settings.getBoolean(ProfileKeys.NAV_TAB_TODO, true),
            )
            snapshot = AppearanceSnapshot(
                themeMode = ThemeMode.fromStorage(settings.getString(ProfileKeys.THEME_MODE)),
                fontFollowSystem = settings.getBoolean(ProfileKeys.FONT_FOLLOW_SYSTEM, true),
                vibration = settings.getBoolean(ProfileKeys.VIBRATION, true),
                navTabs = tabs,
                switchAnim = SwitchAnim.fromStorage(settings.getString(ProfileKeys.SWITCH_ANIM)),
                weekAnim = settings.getBoolean(ProfileKeys.WEEK_ANIM, true),
                hasTimetable = runCatching { appearanceSource.hasTimetable() }.getOrDefault(true),
                timelineTick = normalizeTimelineTick(
                    settings.getInt(ProfileKeys.TIMELINE_TICK, ProfileKeys.DEFAULT_TIMELINE_TICK),
                ),
            )
            systemInDark = appearanceSource.systemInDark()
            narrow = appearanceSource.isNarrowScreen()
            loadError = false
        }.onFailure {
            // 读设置失败：九项全部回落默认值，且**必须**有页面级提示（42 §9 第 23 条）。
            snapshot = APPEARANCE_DEFAULTS
            loadError = true
        }
    }

    LaunchedEffect(snackbar) {
        if (snackbar != null) {
            kotlinx.coroutines.delay(3_000)
            snackbar = null
        }
    }

    /** 写布尔项：失败只弹提示不回滚（42 §9 第 25 条）。 */
    fun persistBoolean(key: String, value: Boolean) {
        scope.launch {
            runCatching { settings.putBooleanVerified(key, value) }
                .onFailure { snackbar = SAVE_FAILED_TOAST }
        }
    }

    /**
     * 页签开关的**统一切换入口**（42 §9 第 16 条：判定只在这一处）。
     *
     * 被拒绝时**不改 snapshot**，因此界面开关自动回弹到原值，只弹提示。
     */
    fun toggleTab(tab: ToggleableTab, target: Boolean) {
        when (val result = toggleNavTab(snapshot.navTabs, tab, target)) {
            is NavTabToggleResult.RejectedKeepTwo -> {
                snackbar = KEEP_TWO_TABS_HINT
            }
            is NavTabToggleResult.Applied -> {
                snapshot = snapshot.copy(navTabs = result.next)
                // 广播整张四页签布尔表（42 §9 第 14 条），profile 恒真（第 15 条）。
                val payload = navTabWritePayload(result.next)
                scope.launch {
                    runCatching {
                        payload.forEach { (key, value) -> settings.putBooleanVerified(key, value) }
                    }.onFailure { snackbar = SAVE_FAILED_TOAST }
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage),
    ) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            WkSecondaryTopBar(title = "外观", onBack = onBack)
            WkTopBarDivider()

            if (loadError) {
                // 读设置失败横幅（42 §4.3）：九项一起回落默认值，界面一句话都没有会让人以为误操作。
                Text(
                    text = APPEARANCE_LOAD_ERROR_HINT,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.warning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space2),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Tokens.Dim.pagePadding),
            ) {
                Spacer(modifier = Modifier.height(Tokens.Dim.space5))

                // ── 卡 1「主题与字号」（42 §3.1）─────────────────────────
                WkGroupTitle("主题与字号")
                WkCard(radius = Tokens.Dim.radiusMd, bordered = false) {
                    Column {
                        // 1. 深浅色模式：就地展开三档，▾ 而不是 ›（42 §9 第 17 条）。
                        SelectRow(
                            title = "深浅色模式",
                            subtitle = "切换即时生效，无需重启",
                            value = themeValueText(snapshot.themeMode, systemInDark),
                            expanded = themeExpanded,
                            onToggle = { themeExpanded = !themeExpanded },
                        )
                        if (themeExpanded) {
                            // 下拉正好三档，与 ThemeMode 枚举逐项对应（42 §3.2）。
                            ThemeMode.entries.forEach { mode ->
                                InlineOptionRow(
                                    label = mode.menuLabel,
                                    selected = mode == snapshot.themeMode,
                                    onSelect = {
                                        themeExpanded = false
                                        snapshot = snapshot.copy(themeMode = mode)
                                        // 先写同步缓存 + 更新进程内主题状态流，再异步写库（42 §9 第 2 条）。
                                        scope.launch {
                                            runCatching {
                                                settings.putStringVerified(ProfileKeys.THEME_MODE, mode.storage)
                                                appearanceSource.applyTheme(mode, systemInDark)
                                            }.onFailure { snackbar = SAVE_FAILED_TOAST }
                                        }
                                    },
                                )
                            }
                        }
                        WkRowDivider(inset = Tokens.Dim.space5)
                        // 2. 字号跟随系统：开关。关闭时全应用锁定 1.0×（42 §9 第 5 条只改字体系数）。
                        SwitchRow(
                            title = "字号跟随系统",
                            subtitle = "关闭后全应用锁定 1.0×",
                            checked = snapshot.fontFollowSystem,
                            onCheckedChange = { next ->
                                snapshot = snapshot.copy(fontFollowSystem = next)
                                persistBoolean(ProfileKeys.FONT_FOLLOW_SYSTEM, next)
                                scope.launch { appearanceSource.applyFontFollowSystem(next) }
                            },
                        )
                        WkRowDivider(inset = Tokens.Dim.space5)
                        // 3. 振动反馈：开关。
                        SwitchRow(
                            title = "振动反馈",
                            checked = snapshot.vibration,
                            onCheckedChange = { next ->
                                snapshot = snapshot.copy(vibration = next)
                                persistBoolean(ProfileKeys.VIBRATION, next)
                                scope.launch { appearanceSource.applyVibration(next) }
                            },
                        )
                    }
                }

                Spacer(modifier = Modifier.height(Tokens.Dim.space6))

                // ── 卡 2「底部导航栏」（42 §3.3）─────────────────────────
                WkGroupTitle("底部导航栏")
                WkCard(radius = Tokens.Dim.radiusMd, bordered = false) {
                    Column {
                        ToggleableTab.entries.forEachIndexed { index, tab ->
                            if (index > 0) WkRowDivider(inset = Tokens.Dim.space5)
                            val locked = isTabLocked(snapshot.navTabs, tab)
                            val checked = when (tab) {
                                ToggleableTab.COURSE -> snapshot.navTabs.course
                                ToggleableTab.PLAN -> snapshot.navTabs.plan
                                ToggleableTab.TODO -> snapshot.navTabs.todo
                            }
                            SwitchRow(
                                title = tab.label,
                                // 锁定态才补副行「至少保留两个页签」；其余行无副行（42 §3.3）。
                                subtitle = tabSubtitle(snapshot.navTabs, tab),
                                checked = checked,
                                // 只剩这一个可关页签时**只把它置灰**，其余保持可点（42 §9 第 12 条）。
                                enabled = !locked,
                                onCheckedChange = { next -> toggleTab(tab, next) },
                            )
                        }
                        WkRowDivider(inset = Tokens.Dim.space5)
                        // 用户页签：整行不透明度 100%、**不置灰**（42 §9 第 11 条）；
                        // 只用 14dp 小锁 + 点击提示表达不可改，点任意位置都只弹提示。
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = Tokens.Dim.listrowMin)
                                .clickable(role = Role.Button) { snackbar = PROFILE_TAB_LOCKED_HINT }
                                .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space3),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "显示「用户」页签",
                                    style = Tokens.Type.bodyMedium,
                                    color = Tokens.Color.textPrimary,
                                )
                                Spacer(modifier = Modifier.height(Tokens.Dim.space1))
                                Text(
                                    text = "必须保留此页签，否则无法回到本页",
                                    style = Tokens.Type.caption,
                                    color = Tokens.Color.textTertiary,
                                )
                            }
                            Spacer(modifier = Modifier.width(Tokens.Dim.space1))
                            WkGlyph(
                                glyph = Glyph.Lock,
                                tint = Tokens.Color.iconSecondary,
                                size = Tokens.Dim.iconSm,
                            )
                            Spacer(modifier = Modifier.width(Tokens.Dim.space1))
                            // 恒为开、不可改：只画视觉，不接回调。
                            WkSwitch(checked = true, onCheckedChange = {}, enabled = false)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(Tokens.Dim.space6))

                // ── 卡 3「课程表」（42 §3.4）─────────────────────────────
                WkGroupTitle("课程表")
                // 无课表时卡内三行**整体置灰不可点**（42 §9 第 19 条），不是只置灰第 3 行。
                val courseEnabled = snapshot.hasTimetable
                WkCard(radius = Tokens.Dim.radiusMd, bordered = false) {
                    Column {
                        // 切换课表动画：就地三档下拉（42 §3.4），用 ▾ 而不是 ›（42 §9 第 17 条）。
                        SelectRow(
                            title = "切换课表动画",
                            value = snapshot.switchAnim.label,
                            expanded = switchAnimExpanded,
                            enabled = courseEnabled,
                            onToggle = { switchAnimExpanded = !switchAnimExpanded },
                        )
                        if (switchAnimExpanded) {
                            SwitchAnim.entries.forEach { anim ->
                                InlineOptionRow(
                                    label = anim.label,
                                    selected = anim == snapshot.switchAnim,
                                    onSelect = {
                                        switchAnimExpanded = false
                                        snapshot = snapshot.copy(switchAnim = anim)
                                        scope.launch {
                                            runCatching {
                                                settings.putStringVerified(ProfileKeys.SWITCH_ANIM, anim.storage)
                                            }.onFailure { snackbar = SAVE_FAILED_TOAST }
                                        }
                                    },
                                )
                            }
                        }
                        WkRowDivider(inset = Tokens.Dim.space5)
                        SwitchRow(
                            title = "切换周次动画",
                            checked = snapshot.weekAnim,
                            enabled = courseEnabled,
                            onCheckedChange = { next ->
                                snapshot = snapshot.copy(weekAnim = next)
                                persistBoolean(ProfileKeys.WEEK_ANIM, next)
                            },
                        )
                        WkRowDivider(inset = Tokens.Dim.space5)
                        WkMenuRow(
                            title = "课程表外观设置",
                            enabled = courseEnabled,
                            // 不传课表号，页面自己退回当前课表（42 §3.4）。
                            onClick = { onNavigate(CourseSettingsRoute()) },
                        )
                    }
                }
                if (!snapshot.hasTimetable) {
                    // 卡下补一句说明（42 §3.4）。
                    Text(
                        text = NO_TIMETABLE_HINT,
                        style = Tokens.Type.caption,
                        color = Tokens.Color.textTertiary,
                        modifier = Modifier.padding(
                            start = Tokens.Dim.space3,
                            top = Tokens.Dim.space2,
                        ),
                    )
                }

                Spacer(modifier = Modifier.height(Tokens.Dim.space6))

                // ── 卡 4「时间轴」（42 §3.5）─────────────────────────────
                WkGroupTitle("时间轴")
                WkCard(radius = Tokens.Dim.radiusMd, bordered = false) {
                    Column {
                        SelectRow(
                            title = "刻度显示间隔",
                            // 说明文字必须写成它**真实影响**什么（42 §9 第 21、22 条），约 23 字以内。
                            subtitle = "影响短刻线密度；主刻度文字按缩放自适应",
                            value = timelineTickText(snapshot.timelineTick),
                            expanded = timelineExpanded,
                            onToggle = { timelineExpanded = !timelineExpanded },
                        )
                        if (timelineExpanded) {
                            TIMELINE_TICK_OPTIONS.forEach { tick ->
                                InlineOptionRow(
                                    label = timelineTickText(tick),
                                    selected = tick == snapshot.timelineTick,
                                    onSelect = {
                                        timelineExpanded = false
                                        snapshot = snapshot.copy(timelineTick = tick)
                                        scope.launch {
                                            runCatching {
                                                settings.putIntVerified(ProfileKeys.TIMELINE_TICK, tick)
                                            }.onFailure { snackbar = SAVE_FAILED_TOAST }
                                        }
                                    },
                                )
                            }
                        }
                        WkRowDivider(inset = Tokens.Dim.space5)
                        WkMenuRow(
                            title = "更多时间轴设置",
                            onClick = { onNavigate(TodoSettingsRoute(from = "appearance")) },
                        )
                    }
                }

                // ── 页脚（42 §2.5）：纯文本、**不可点**（42 §9 第 27 条） ──
                Spacer(modifier = Modifier.height(Tokens.Dim.space7))
                Text(
                    text = appearanceFooterText(AppInfo.VERSION_NAME, narrow),
                    style = Tokens.Type.tabular(Tokens.Type.caption),
                    color = Tokens.Color.textTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Tokens.Dim.space5),
                )
                Spacer(modifier = Modifier.height(Tokens.Dim.space5))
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

/** 就地选择行：标题 + 可选说明 + 右侧当前值 + `▾`（42 §2.4「就地选择用 12dp ▾」）。 */
@Composable
private fun SelectRow(
    title: String,
    value: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (subtitle != null) Tokens.Dim.listrowHeight2line else Tokens.Dim.listrowMin)
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(role = Role.Button, enabled = enabled, onClick = onToggle)
            .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = Tokens.Type.bodyMedium, color = Tokens.Color.textPrimary)
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(Tokens.Dim.space1))
                Text(
                    text = subtitle,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = value,
            style = Tokens.Type.bodyMedium,
            color = Tokens.Color.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.width(Tokens.Dim.space3))
        // 展开 / 收起只改朝向，不换成 ›（42 §9 第 17 条两者严格互斥）。
        Box(
            modifier = Modifier.rotate(if (expanded) 180f else 0f),
        ) {
            WkGlyph(glyph = Glyph.ChevronDown, tint = Tokens.Color.iconSecondary, size = Tokens.Dim.iconSm)
        }
    }
}

/** 就地展开后的单选项行：选中时文字主色 + 行末 14dp 对勾（42 §3.8 同族口径）。 */
@Composable
private fun InlineOptionRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            .clickable(role = Role.Button, onClick = onSelect)
            .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = if (selected) Tokens.Type.bodyMedium else Tokens.Type.body,
            color = if (selected) Tokens.Color.primary else Tokens.Color.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            WkGlyph(glyph = Glyph.Check, tint = Tokens.Color.primary, size = Tokens.Dim.iconSm)
        }
    }
}

/** 开关行：标题 + 可选说明 + 右侧开关（42 §2.4）。 */
@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (subtitle != null) Tokens.Dim.listrowHeight2line else Tokens.Dim.listrowMin)
            .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = Tokens.Type.bodyMedium,
                color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textTertiary,
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(Tokens.Dim.space1))
                Text(
                    text = subtitle,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        WkSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// 预览（无 Hilt 图，显式传 Fake；删默认参数后仍可预览）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 预览：外观设置。
 *
 * 显式传 Fake 的原因见 [ProfileScreenPreview] 的注释：`@Preview` 里没有 Hilt 图，
 * 装配层的真实实现取不到，必须显式注入内存假实现。
 */
@Preview(name = "外观设置", showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun AppearanceSettingsScreenPreview() {
    AppearanceSettingsScreen(
        onNavigate = {},
        onBack = {},
        settings = remember { FakeProfileSettings() },
        appearanceSource = remember { FakeAppearanceSource() },
    )
}

// ═══════════════════════════════════════════════════════════════════════════
// 外观页的外部事实面（假数据集中于此，回报中已标注）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 外观设置页需要的外部事实与生效入口（42 §6.3 三级来源）。
 *
 * 主题、字号、振动三项都有「立即生效」的附带动作，它们归应用级主题来源（eng-c-design 的
 * `ui/tokens/WorkspaceTheme.kt`）与系统层，不在本页。本接口只是那些动作的注入面。
 */
interface AppearanceSource {
    /** 是否有任何课表；决定卡 3 三行是否置灰（读失败按「有课表」处理，42 §9 第 20 条）。 */
    suspend fun hasTimetable(): Boolean

    /** 系统当前是否深色；用于「跟随系统（当前浅色/深色）」文案。 */
    suspend fun systemInDark(): Boolean

    /** 屏宽是否 <320dp；决定页脚是否省掉 `WorkSpace ` 前缀（42 §2.5）。 */
    suspend fun isNarrowScreen(): Boolean

    /** 把新主题推给应用级主题来源（先缓存后库，42 §9 第 2 条）。 */
    suspend fun applyTheme(mode: ThemeMode, systemInDark: Boolean)

    /** 把「字号跟随系统」推给应用级字号来源（只改字体系数，不改密度，42 §9 第 5 条）。 */
    suspend fun applyFontFollowSystem(enabled: Boolean)

    /** 把「振动反馈」推给应用级振动来源。 */
    suspend fun applyVibration(enabled: Boolean)
}

/**
 * **假数据**：外观页外部事实的临时实现。
 *
 * 位置：`ui/screens/profile/AppearanceSettingsScreen.kt` 末尾的 [FakeAppearanceSource]。
 * 替换条件：eng-c-design 的 WorkspaceTheme 暴露运行时主题/字号/振动写入面之后，
 * 换成一个转发到那里的实现；本页逻辑不需要改。
 */
class FakeAppearanceSource(
    private val hasTimetableValue: Boolean = true,
    private val systemInDarkValue: Boolean = false,
    private val narrowScreen: Boolean = false,
) : AppearanceSource {
    override suspend fun hasTimetable(): Boolean = hasTimetableValue
    override suspend fun systemInDark(): Boolean = systemInDarkValue
    override suspend fun isNarrowScreen(): Boolean = narrowScreen
    override suspend fun applyTheme(mode: ThemeMode, systemInDark: Boolean) = Unit
    override suspend fun applyFontFollowSystem(enabled: Boolean) = Unit
    override suspend fun applyVibration(enabled: Boolean) = Unit
}
