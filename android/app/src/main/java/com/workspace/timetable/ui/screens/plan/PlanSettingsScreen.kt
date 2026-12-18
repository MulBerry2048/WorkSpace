package com.workspace.timetable.ui.screens.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import com.workspace.timetable.ui.tokens.Tokens
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon

/**
 * 计划日程设置页（`文档/22_计划设置.md`）。
 *
 * ============================================================================
 * 路由参数 `from` 的核对（22 §5.4 / 02 §3 第 16a 行 / 00 §8）
 * ============================================================================
 * `from` 默认 `"settings"`，取值 `plan-list` / `settings`。文档两种说法并存：
 * 「有读取点但无消费点」（02 §3）与「只被读进一个公开字段，无任何分支」（22 §5.4 / §9-1）。
 * 收敛口径：**收下即弃，不影响任何行为**——7 个设置项、读写的键、确认逻辑、返回动作
 * 在两个入口下完全相同。因此本函数**不接收** `from` 参数，避免给它造消费点。
 *
 * ============================================================================
 * 7 个设置项的键与出厂默认（22 §3.1 / §6.1 逐字）
 * ============================================================================
 * | 设置项 | 键 | 出厂默认 | 档位 |
 * |---|---|---|---|
 * | 默认时长 | `plan.defaultDuration` | `60` | 30/60/90/120 四档胶囊 |
 * | 默认提醒 | `plan.defaultRemindAhead` | `15` | 0/5/10/15/30 五档下拉 |
 * | 默认重复 | `plan.defaultRepeat` | `NONE` | NONE/DAILY/WEEKLY/MONTHLY 四档下拉 |
 * | 显示地点 | `plan.showLocation` | `true` | 开关 |
 * | 默认排序 | `plan.defaultSort` | `DEADLINE` | DEADLINE/PROGRESS/CREATED |
 * | 显示进度条 | `plan.showProgress` | `true` | 开关 |
 * | 进度自动计算 | `plan.autoProgress` | `true` | 开关（**需确认**） |
 *
 * 三条硬约束：
 *  1. **没有保存按钮**：每次改动立即写库（22 §9-15）
 *  2. **`from` 不改变任何行为**（22 §9-1）
 *  3. 「进度自动计算」是先登记待确认值、弹框、确认后才改写；**取消后开关回弹**（22 §9-10）
 */
@Composable
fun PlanSettingsScreen(
    onBack: () -> Unit = {},
) {
    // ── 绑真库（一次性；重复组合只比对实例）──────────────────────────────
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    remember(appContext) { PlanData.bindFrom(appContext) }

    // ── 状态（22 §4.1）─────────────────────────────────────────────────
    var loadFailed by remember { mutableStateOf(false) }
    var defaultDuration by remember { mutableStateOf(60) }
    var defaultRemind by remember { mutableStateOf(15) }
    var defaultRepeat by remember { mutableStateOf(PlanFmt.FREQ_NONE) }
    var showLocation by remember { mutableStateOf(true) }
    var defaultSort by remember { mutableStateOf(ProjectSort.DEADLINE) }
    var showProgress by remember { mutableStateOf(true) }
    var autoProgress by remember { mutableStateOf(true) }
    /** 待确认自动计算值：非空表示确认框开着，此时开关显示仍是旧值（22 §4.1）。 */
    var pendingAuto by remember { mutableStateOf<Boolean?>(null) }
    var projectCount by remember { mutableStateOf(0) }
    var countKnown by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    /** 下拉浮层当前展开的是哪一行；null 表示都没有。 */
    var openDropdown by remember { mutableStateOf<SettingsDropdown?>(null) }

    // ── 进入时读一次快照（22 §6.3；不订阅，22 §9-14）────────────────────
    LaunchedEffect(Unit) {
        try {
            defaultDuration = readDuration()
            defaultRemind = readRemind()
            defaultRepeat = readRepeat()
            showLocation = readBool(PlanKeys.SHOW_LOCATION, true)
            defaultSort = readSort()
            showProgress = readBool(PlanKeys.SHOW_PROGRESS, true)
            autoProgress = readBool(PlanKeys.AUTO_PROGRESS, true)
            projectCount = PlanData.projectCount()
            countKnown = true
        } catch (e: Exception) {
            // 读设置抛错：全部值回落出厂默认并提示（22 §4.3 / §7-1）
            loadFailed = true
            countKnown = false
        }
    }

    /** 一次性提示 3 秒自动消失（22 §2.1 L5）。 */
    LaunchedEffect(toast) {
        if (toast != null) {
            kotlinx.coroutines.delay(3_000)
            toast = null
        }
    }

    /** 写一个设置项：先就地改状态，再写库；写失败补提示（22 §9-11 要求重建时补上）。 */
    fun writeSetting(key: String, value: String, onState: () -> Unit) {
        onState()
        val ok = try {
            PlanData.putSetting(key, value)
            true
        } catch (e: Exception) {
            false
        }
        if (!ok) toast = "保存失败，请重试"
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage)
            .statusBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            // ── L1 顶栏：‹ + 居中标题，右侧无任何动作（22 §2.1 / §9-12）────
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.topbarHeight)
                    .padding(horizontal = Tokens.Dim.space3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlanRoundIcon(glyph = "‹", onClick = onBack)
                Text(
                    text = "计划日程设置",
                    style = Tokens.Type.title,
                    color = Tokens.Color.textPrimary,
                    modifier = Modifier.weight(1f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 右端留出与左侧返回钮等宽的空白，保证标题真正居中
                Spacer(Modifier.width(Tokens.Dim.touchMin))
            }
            PlanFullDivider()

            // ── L2 加载失败提示行（22 §2.1 / §4.3）─────────────────────────
            if (loadFailed) {
                Text(
                    text = "设置已重置为默认",
                    style = Tokens.Type.caption,
                    color = Tokens.Color.warning,
                    modifier = Modifier.padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space1),
                )
            }

            // ── L3 三个分组头 + 三张卡 ─────────────────────────────────────
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = Tokens.Dim.space5,
                        end = Tokens.Dim.space5,
                        top = Tokens.Dim.space5,
                        bottom = Tokens.Dim.space7,
                    ),
                verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space6),
            ) {
                // 卡 1：新建默认值（三项）
                Column {
                    PlanGroupHeader("新建默认值")
                    PlanCard {
                        Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4)) {
                            // 默认时长：四档胶囊，选中态主色淡底 + 主色文字（22 §2.5）
                            Text(
                                text = "默认时长（分钟）",
                                style = Tokens.Type.bodyMedium,
                                color = Tokens.Color.textPrimary,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2)) {
                                DurationOptions.forEach { value ->
                                    PlanChip(
                                        text = value.toString(),
                                        selected = defaultDuration == value,
                                        enabled = true,
                                        onClick = {
                                            // 22 §5.1：点已选中的那一档，写入被相同值比较挡掉
                                            writeSetting(
                                                PlanKeys.DEFAULT_DURATION,
                                                value.toString(),
                                            ) { defaultDuration = value }
                                        },
                                    )
                                }
                            }
                            PlanDivider(inset = Tokens.Dim.space0)
                            // 默认提醒：五档下拉，常驻副说明「与待办设置的默认值互不影响」
                            SettingDropdownRow(
                                title = "默认提醒",
                                hint = "与待办设置的默认值互不影响",
                                valueText = remindLabel(defaultRemind),
                                expanded = openDropdown == SettingsDropdown.REMIND,
                                options = RemindOptions.map { remindLabel(it) },
                                selectedIndex = RemindOptions.indexOf(defaultRemind),
                                onToggle = {
                                    openDropdown = if (openDropdown == SettingsDropdown.REMIND) {
                                        null
                                    } else {
                                        SettingsDropdown.REMIND
                                    }
                                },
                                onPick = { index ->
                                    openDropdown = null
                                    RemindOptions.getOrNull(index)?.let { value ->
                                        writeSetting(
                                            PlanKeys.DEFAULT_REMIND_AHEAD,
                                            value.toString(),
                                        ) { defaultRemind = value }
                                    }
                                },
                            )
                            PlanDivider(inset = Tokens.Dim.space0)
                            // 默认重复：四档下拉，**没有「每年」**（22 §9-3 / §5.8.3）
                            SettingDropdownRow(
                                title = "默认重复",
                                hint = null,
                                valueText = repeatLabel(defaultRepeat),
                                expanded = openDropdown == SettingsDropdown.REPEAT,
                                options = RepeatOptions.map { repeatLabel(it) },
                                selectedIndex = RepeatOptions.indexOf(defaultRepeat),
                                onToggle = {
                                    openDropdown = if (openDropdown == SettingsDropdown.REPEAT) {
                                        null
                                    } else {
                                        SettingsDropdown.REPEAT
                                    }
                                },
                                onPick = { index ->
                                    openDropdown = null
                                    RepeatOptions.getOrNull(index)?.let { value ->
                                        writeSetting(PlanKeys.DEFAULT_REPEAT, value) {
                                            defaultRepeat = value
                                        }
                                    }
                                },
                            )
                        }
                    }
                }

                // 卡 2：显示与排列（一项）
                Column {
                    PlanGroupHeader("显示与排列")
                    PlanCard {
                        SwitchSettingRow(
                            title = "日程卡片显示地点",
                            hint = null,
                            checked = showLocation,
                            onChange = { on ->
                                writeSetting(PlanKeys.SHOW_LOCATION, on.toString()) {
                                    showLocation = on
                                }
                            },
                        )
                    }
                }

                // 卡 3：长期工程（三项）
                Column {
                    PlanGroupHeader("长期工程")
                    PlanCard {
                        Column {
                            SettingDropdownRow(
                                title = "默认排序",
                                hint = null,
                                valueText = sortLabel(defaultSort),
                                expanded = openDropdown == SettingsDropdown.SORT,
                                options = SortOptions.map { sortLabel(it) },
                                selectedIndex = SortOptions.indexOf(defaultSort),
                                onToggle = {
                                    openDropdown = if (openDropdown == SettingsDropdown.SORT) {
                                        null
                                    } else {
                                        SettingsDropdown.SORT
                                    }
                                },
                                onPick = { index ->
                                    openDropdown = null
                                    SortOptions.getOrNull(index)?.let { value ->
                                        writeSetting(PlanKeys.DEFAULT_SORT, value) {
                                            defaultSort = value
                                        }
                                    }
                                },
                            )
                            PlanDivider(inset = Tokens.Dim.space5)
                            SwitchSettingRow(
                                title = "卡片显示进度条",
                                hint = null,
                                checked = showProgress,
                                // 拨动后必须给提示，交代生效位置（22 §9-21）
                                onChange = { on ->
                                    writeSetting(PlanKeys.SHOW_PROGRESS, on.toString()) {
                                        showProgress = on
                                    }
                                    toast = if (on) {
                                        "已开启：生效位置在计划日程页的工程卡片"
                                    } else {
                                        "已关闭：计划日程页不再显示工程进度条"
                                    }
                                },
                            )
                            PlanDivider(inset = Tokens.Dim.space5)
                            // 进度自动计算：带两行副说明的开关行（22 §5.8.7）
                            SwitchSettingRow(
                                title = "进度自动计算",
                                hint = "关闭后进度由手动填写\n口径：已完成(待办+计划)/全部，交付物不计入",
                                checked = autoProgress,
                                onChange = { on ->
                                    when {
                                        // 工程数确知为 0 → 免确认直接生效（22 §9-8 反面：不得按初值 0 免确认）
                                        countKnown && projectCount == 0 -> {
                                            applyAuto(on)
                                        }
                                        // 其余（含计数未完成）一律弹框
                                        else -> pendingAuto = on
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }

        // ── L4 确认浮层（22 §3.4）────────────────────────────────────────
        pendingAuto?.let { target ->
            val countText = if (countKnown) "共 $projectCount 个工程" else "所有工程"
            PlanConfirmDialog(
                title = if (target) {
                    "所有工程改为自动计算进度？"
                } else {
                    "所有工程改为手动填写进度？"
                },
                body = if (countKnown) {
                    "$countText 的进度计算方式会一起改掉；已经手动填过的进度值会保留，切回来时还能看到。"
                } else {
                    "所有工程的进度计算方式会一起改掉；已经手动填过的进度值会保留，切回来时还能看到。"
                },
                confirmText = "全部改掉",
                cancelText = "取消",
                onCancel = {
                    // 取消后开关必须回弹：状态本来就没改，清空待确认值即可（22 §9-10）
                    pendingAuto = null
                },
                onConfirm = {
                    pendingAuto = null
                    applyAuto(target)
                },
            )
        }

        // ── L5 一次性提示条 ──────────────────────────────────────────────
        toast?.let { text ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = Tokens.Dim.space8),
            ) {
                PlanToast(text = text)
            }
        }
    }
}

// ────────────────────────────────────────────────────────────── 行控件

/** 下拉行（22 §2.6）：左标题（可带副说明）+ 右当前值 + 行尾 `▾`。 */
@Composable
private fun SettingDropdownRow(
    title: String,
    hint: String?,
    valueText: String,
    expanded: Boolean,
    options: List<String>,
    selectedIndex: Int,
    onToggle: () -> Unit,
    onPick: (Int) -> Unit,
) {
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (hint == null) Tokens.Dim.listrowMin else Tokens.Dim.listrowHeight2line)
                .clickable(onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(text = title, style = Tokens.Type.bodyMedium, color = Tokens.Color.textPrimary)
                if (hint != null) {
                    Text(text = hint, style = Tokens.Type.caption, color = Tokens.Color.textTertiary)
                }
            }
            Text(
                text = valueText,
                style = Tokens.Type.body,
                color = Tokens.Color.textTertiary,
                maxLines = 1,
            )
            Spacer(Modifier.width(Tokens.Dim.space2))
            // 行尾必须是 ▾ 而不是 ›：› 表示跳页、▾ 表示就地弹层（22 §9-18）
            GlyphIcon(
                glyph = Glyph.ChevronDownSmall,
                size = Tokens.Dim.iconSm,
                tint = Tokens.Color.iconSecondary,
                contentDescription = null,
            )
        }
        // 浮层锚定到触发的那一行：就地展开在其下方，不用整窗坐标（22 §9-19）
        if (expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = Tokens.Dim.menuMaxHeight)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                    .background(Tokens.Color.bgSubtle)
                    .verticalScroll(rememberScrollState()),
            ) {
                options.forEachIndexed { index, label ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = Tokens.Dim.touchMin)
                            .background(
                                if (index == selectedIndex) Tokens.Color.primarySoft else Tokens.Color.bgSubtle,
                            )
                            .clickable { onPick(index) }
                            .padding(horizontal = Tokens.Dim.space3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            style = if (index == selectedIndex) {
                                Tokens.Type.bodyMedium
                            } else {
                                Tokens.Type.body
                            },
                            color = if (index == selectedIndex) {
                                Tokens.Color.primary
                            } else {
                                Tokens.Color.textPrimary
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (index == selectedIndex) {
                            GlyphIcon(
                                glyph = Glyph.Check,
                                size = Tokens.Dim.iconSm,
                                tint = Tokens.Color.primary,
                                contentDescription = null,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 开关设置行（22 §2.4：普通行 56dp，带副说明 72dp）。 */
@Composable
private fun SwitchSettingRow(
    title: String,
    hint: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = if (hint == null) Tokens.Dim.listrowMin else Tokens.Dim.listrowHeight2line),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = Tokens.Type.bodyMedium, color = Tokens.Color.textPrimary)
            if (hint != null) {
                Text(text = hint, style = Tokens.Type.captionXs, color = Tokens.Color.textTertiary)
            }
        }
        PlanSwitch(checked = checked, enabled = true, onCheckedChange = onChange)
    }
}

// ────────────────────────────────────────────────────────────── 取值与文案

/** 三个下拉行的身份，保证同一时刻只展开一个。 */
private enum class SettingsDropdown { REMIND, REPEAT, SORT }

/** 默认时长四档，顺序固定（22 §2.5 / §3.3）。 */
private val DurationOptions = listOf(30, 60, 90, 120)

/** 默认提醒五档存值，顺序固定（22 §3.3）。 */
private val RemindOptions = listOf(0, 5, 10, 15, 30)

/** 默认重复四档存值，**不含 YEARLY**（22 §3.3 / §9-3）。 */
private val RepeatOptions = listOf(
    PlanFmt.FREQ_NONE,
    PlanFmt.FREQ_DAILY,
    PlanFmt.FREQ_WEEKLY,
    PlanFmt.FREQ_MONTHLY,
)

/** 默认排序三档存值（22 §5.8.5）。 */
private val SortOptions = listOf(ProjectSort.DEADLINE, ProjectSort.PROGRESS, ProjectSort.CREATED)

/**
 * 提醒行右侧值（22 §4.2）。
 *
 * 保留了「1 小时提前」「提前 1 天」两个分支：本页档位里没有 60 与 1440，
 * 但库里可能存着历史值，界面必须显示成人话。
 */
private fun remindLabel(minutes: Int): String = when (minutes) {
    0 -> "不提醒"
    1440 -> "提前 1 天"
    60 -> "1 小时提前"
    else -> "$minutes 分钟提前"
}

/** 重复行右侧值：未知存值一律按「不重复」（22 §4.2）。 */
private fun repeatLabel(wire: String): String = when (wire) {
    PlanFmt.FREQ_DAILY -> "每天"
    PlanFmt.FREQ_WEEKLY -> "每周"
    PlanFmt.FREQ_MONTHLY -> "每月"
    else -> "不重复"
}

/** 排序行右侧值：未知存值一律按「截止日近的在前」（22 §4.2 / §7-6）。 */
private fun sortLabel(wire: String): String = when (wire) {
    ProjectSort.PROGRESS -> "进度高的在前"
    ProjectSort.CREATED -> "创建时间新的在前"
    else -> "截止日近的在前"
}

/** 默认时长：只认四档；越界值让四枚胶囊全不选中（22 §7-3）。 */
private fun readDuration(): Int {
    val raw = PlanData.getSetting(PlanKeys.DEFAULT_DURATION)?.toIntOrNull() ?: return 60
    return if (raw in DurationOptions) raw else -1 // -1 使任何胶囊都不选中
}

/** 默认提醒：越界值按分钟数直出（22 §7-4）。 */
private fun readRemind(): Int =
    PlanData.getSetting(PlanKeys.DEFAULT_REMIND_AHEAD)?.toIntOrNull() ?: 15

/** 默认重复：`YEARLY` 在本页显示「不重复」（22 §7-5 已知分裂）。 */
private fun readRepeat(): String =
    PlanData.getSetting(PlanKeys.DEFAULT_REPEAT)
        ?.takeIf { it in RepeatOptions }
        ?: PlanFmt.FREQ_NONE

/** 排序：未知串回落 DEADLINE（22 §7-6）。 */
private fun readSort(): String =
    PlanData.getSetting(PlanKeys.DEFAULT_SORT)?.takeIf { it in SortOptions } ?: ProjectSort.DEADLINE

/** 布尔键：非 `true`/`false` 按出厂默认渲染（22 §7-7）。 */
private fun readBool(key: String, fallback: Boolean): Boolean =
    when (PlanData.getSetting(key)) {
        "true" -> true
        "false" -> false
        else -> fallback
    }

/**
 * 应用「进度自动计算」：写全局键 + 批量改写每个工程的持久化字段（22 §5.3 / §6.4）。
 *
 * 容错方向必须是「全局键已写、工程字段未改也不报错」：
 * 全局键是兜底来源，工程字段是持久化副本（22 §5.3 第 6 步 / §9-22）。
 */
private fun applyAuto(target: Boolean) {
    try {
        PlanData.putSetting(PlanKeys.AUTO_PROGRESS, target.toString())
    } catch (e: Exception) {
        // 全局键写失败也继续尝试批量改写
    }
    try {
        PlanData.setAllProjectsAutoProgress(target)
    } catch (e: Exception) {
        // 批量改写失败不提示、不回滚全局键
    }
}
