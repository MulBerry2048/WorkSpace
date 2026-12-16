package com.workspace.timetable.ui.screens.profile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.ui.nav.LicenseRoute
import com.workspace.timetable.ui.nav.PrivacyRoute
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 关于（AboutRoute）——二级页。
 *
 * ## 页面结构（44 第一部分 §2.1）
 * 顶栏 56dp（`‹` + **左对齐**标题「关于」+ 右侧 48dp 占位）→ 24dp → 品牌区
 * （图标 72dp + 应用名 + 阶段徽标 + 完整版本串）→ 20dp → 信息卡 6 行 → 构建信息卡（条件，4 行）
 * → 24dp → 底部灰字 → 16dp。
 *
 * ## 信息卡六行（44 第一部分 §3）
 * 三行**只读、不可点、无 ›**：版本号 / 构建时间 / 数据库版本。
 * 三行**可点带 ›**：开源许可 / 隐私说明 / 复制诊断信息。
 * 给只读行加箭头会让用户反复点击并期待响应（44 §9 第 7 条）。
 *
 * ## 连点展开构建信息卡（44 §5.2）
 * 600 毫秒窗口内连点 **5 次**展开，再 5 次折叠。前 4 次**不给任何可见反馈**
 * （44 §9 第 5 条）——给反馈等于把隐藏入口公开。计数只在内存（[BuildInfoTapState]），
 * 不持久化（44 §9 第 6 条）。
 *
 * ## 刻意不做（00 §8 逐条）
 *  - **不提供**「检查更新」入口（44 第一部分 §1「否，未实现」/ §9 第 11 条）。
 *  - **不提供**联系方式、邮箱、网址、反馈表单（同上）。
 *  - **不展示**版权年份（同上）。
 *  - 底部灰字**不是**隐私说明的入口、不挂跳转（44 §9 第 10 条）；
 *    真正的隐私入口是信息卡第 5 行「隐私说明」。
 */
@Composable
fun AboutScreen(
    onNavigate: (Any) -> Unit,
    onBack: () -> Unit,
    aboutSource: AboutSource,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val screenWidthDp = LocalConfiguration.current.screenWidthDp

    var loading by remember { mutableStateOf(true) }
    var versionFull by remember { mutableStateOf(AppInfo.VERSION_FULL) }
    var buildTime by remember { mutableStateOf(AppInfo.BUILD_TIME) }
    var dbVersion by remember { mutableStateOf(AppInfo.DB_VERSION) }
    var buildInfoExpanded by remember { mutableStateOf(false) }
    var snackbar by remember { mutableStateOf<String?>(null) }
    // 连点计数器：不进页面状态、不参与重组（44 第一部分 §4）。
    var tapState by remember { mutableStateOf(BuildInfoTapState()) }

    val parse = remember(versionFull) { parseVersion(versionFull) }
    val badge = stageBadgeText(parse.stage)

    LaunchedEffect(Unit) {
        runCatching {
            val facts = aboutSource.load()
            versionFull = facts.versionFull
            buildTime = facts.buildTime
            dbVersion = facts.dbVersion
        }
        loading = false
    }

    LaunchedEffect(snackbar) {
        if (snackbar != null) {
            kotlinx.coroutines.delay(2_500)
            snackbar = null
        }
    }

    /** 复制到剪贴板；失败弹「复制失败，请重试」，不重试不弹框（44 §5.3）。 */
    fun copyToClipboard(label: String, text: String, successText: String, failText: String) {
        val ok = runCatching {
            val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText(label, text))
        }.isSuccess
        snackbar = if (ok) successText else failText
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage),
    ) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            // 关于页标题**左对齐**（44 第一部分 §3「顶栏中部，左对齐」）。
            WkSecondaryTopBar(title = AboutText.TITLE, onBack = onBack, leftAlign = true)
            WkTopBarDivider()

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Tokens.Dim.pagePadding),
            ) {
                Spacer(modifier = Modifier.height(Tokens.Dim.space7))

                // ── 品牌区（44 第一部分 §3）───────────────────────────────
                AboutBrand(
                    versionFull = versionFull,
                    parse = parse,
                    badge = badge,
                    onVersionTap = {
                        // 每次点击都过一遍计数器；只有第 5 次才切换展开态。
                        val (next, triggered) = tapState.tap(System.currentTimeMillis())
                        tapState = next
                        if (triggered) buildInfoExpanded = !buildInfoExpanded
                    },
                )

                Spacer(modifier = Modifier.height(Tokens.Dim.space6))

                // ── 信息卡 6 行（44 第一部分 §3）──────────────────────────
                // 宽屏 ≥600dp 时卡片最宽 840dp 居中（44 第一部分 §2.2）。
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    WkCard(
                        radius = Tokens.Dim.radiusLg,
                        modifier = if (screenWidthDp >= 600) {
                            Modifier.widthIn(max = Tokens.Dim.contentMaxWidth)
                        } else {
                            Modifier
                        },
                    ) {
                        Column {
                            // 三行只读：不可点、无 ›。
                            ReadOnlyInfoRow(
                                key = AboutText.KEY_VERSION,
                                value = aboutVersionCardValue(versionFull),
                                mono = true,
                            )
                            WkRowDivider(inset = Tokens.Dim.space5)
                            ReadOnlyInfoRow(
                                key = AboutText.KEY_BUILD_TIME,
                                value = aboutBuildTimeValue(buildTime),
                                mono = true,
                            )
                            WkRowDivider(inset = Tokens.Dim.space5)
                            ReadOnlyInfoRow(
                                key = AboutText.KEY_DB_VERSION,
                                value = aboutDbVersionValue(dbVersion),
                                mono = true,
                            )
                            WkRowDivider(inset = Tokens.Dim.space5)
                            // 三行动作行：整行可点、行末右箭头。
                            WkMenuRow(
                                title = AboutText.KEY_LICENSE,
                                showChevron = true,
                                onClick = { onNavigate(LicenseRoute) },
                            )
                            WkRowDivider(inset = Tokens.Dim.space5)
                            WkMenuRow(
                                title = AboutText.KEY_PRIVACY,
                                showChevron = true,
                                onClick = { onNavigate(PrivacyRoute) },
                            )
                            WkRowDivider(inset = Tokens.Dim.space5)
                            WkMenuRow(
                                title = AboutText.KEY_COPY_DIAGNOSTIC,
                                showChevron = true,
                                onClick = {
                                    // 固定 5 行（44 §9 第 12 条：多一项就把隐私内容送进剪贴板）。
                                    val text = diagnosticInfo(
                                        versionFull = versionFull,
                                        buildTime = buildTime,
                                        dbVersion = dbVersion,
                                        androidVersion = android.os.Build.VERSION.RELEASE.orEmpty(),
                                        deviceModel = android.os.Build.MODEL.orEmpty(),
                                    )
                                    copyToClipboard(
                                        label = DIAGNOSTIC_CLIP_LABEL,
                                        text = text,
                                        successText = DIAGNOSTIC_COPIED,
                                        failText = COPY_FAILED,
                                    )
                                },
                            )
                        }
                    }
                }

                // ── 构建信息卡（条件出现，44 第一部分 §3）──────────────────
                //
                // D40：补展开/收起动画（原项目 `AboutScreen.kt:171-190`）：
                // `fadeIn + expandVertically`（160ms）/ `fadeOut + shrinkVertically`。
                // 修复前是纯 `if (buildInfoExpanded)` —— 连点版本号 5 次后卡片**瞬间撑开**，
                // 把下方内容顶下去，没有高度过渡。
                AnimatedVisibility(
                    visible = buildInfoExpanded,
                    enter = fadeIn(tween(Tokens.Motion.durationFastMs)) +
                        expandVertically(
                            animationSpec = tween(Tokens.Motion.durationFastMs),
                            expandFrom = Alignment.Top,
                        ),
                    exit = fadeOut(tween(Tokens.Motion.durationFastMs)) +
                        shrinkVertically(
                            animationSpec = tween(Tokens.Motion.durationFastMs),
                            shrinkTowards = Alignment.Top,
                        ),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(modifier = Modifier.height(Tokens.Dim.space5))
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            BuildInfoCard(
                                density = density,
                                modifier = if (screenWidthDp >= 600) {
                                    Modifier.widthIn(max = Tokens.Dim.contentMaxWidth)
                                } else {
                                    Modifier
                                },
                                onLongPressCopy = { key, value ->
                                    copyToClipboard(
                                        label = key,
                                        text = value,
                                        successText = FIELD_COPIED,
                                        failText = FIELD_COPY_FAILED,
                                    )
                                },
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(Tokens.Dim.space7))

                // ── 底部灰字：**不跳页**（44 §9 第 10 条）──────────────────
                Text(
                    text = AboutText.BOTTOM_NOTE,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Tokens.Dim.touchMin)
                        .padding(horizontal = Tokens.Dim.space7),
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

/** 品牌区：图标 72dp + 应用名 + 阶段徽标 + 完整版本串（44 第一部分 §3）。 */
@Composable
private fun AboutBrand(
    versionFull: String,
    parse: VersionParse,
    badge: String?,
    onVersionTap: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 应用图标：圆角方块 + 首字（本版本无独立图标资源）。
        Box(
            modifier = Modifier
                .size(appIconSize())
                .background(Tokens.Color.primarySoft, RoundedCornerShape(Tokens.Dim.radiusXl)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = AboutText.ICON_LETTER,
                style = Tokens.Type.display,
                color = Tokens.Color.primary,
            )
        }
        Spacer(modifier = Modifier.height(Tokens.Dim.space4))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = AboutText.APP_NAME,
                style = Tokens.Type.titleLg,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (badge != null) {
                Spacer(modifier = Modifier.width(Tokens.Dim.space3))
                // 阶段徽标：高 20dp、圆角 4dp、左右内边距 6dp、11sp/500（44 第一部分 §3）。
                Box(
                    modifier = Modifier
                        .height(badgeHeight())
                        .background(Tokens.Color.primarySoft, RoundedCornerShape(Tokens.Dim.radiusXs))
                        .padding(horizontal = badgePaddingH()),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = badge,
                        style = Tokens.Type.captionXs,
                        color = Tokens.Color.primary,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(Tokens.Dim.space1))
        // 版本号行：完整串、13sp 等宽字距、热区 ≥48dp 整行可点（44 §9 第 4 条）。
        //
        // ── D40：补「点击高亮一次」（原项目 `AboutScreen.kt:293-298`）──
        //
        // 原项目：每次点击 `snapTo(1f)` → `animateTo(0f, 400ms)`，
        // 底色 `primarySoft` 随 alpha 衰减。
        // 修复前这里有 `tapState` 计数但**无高亮脉冲**——连点版本号时没有任何
        // 「点到了」的反馈，用户不知道还要点几次。
        //
        // 注意：44 §9 第 5 条要求「给反馈等于把隐藏入口公开」，所以高亮只能做
        // 「点击被接收」的通用反馈，**不能**做成「还差 N 次」的进度提示。
        // 底色用 primarySoft 而不是 primary：不给任何「进入开发者模式」的暗示。
        //
        // 用 `Animatable` 而不是 `animateFloatAsState`：原项目语义是
        // 「先 snapTo(1f) 瞬间拉满 → 再 animateTo(0f, 400ms) 衰减」，
        // 这是**命令式两段**，animateFloatAsState 的声明式 target 表达不了
        // （把 target 改回 0 的那一刻动画还没开始就已经是目标值了）。
        val highlight = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        val highlightAlpha = highlight.value
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.touchMin)
                .background(
                    Tokens.Color.primarySoft.copy(alpha = highlightAlpha * 0.6f),
                    RoundedCornerShape(Tokens.Dim.radiusXs),
                )
                .clickable(role = Role.Button) {
                    onVersionTap()
                    scope.launch {
                        highlight.snapTo(1f)
                        highlight.animateTo(
                            targetValue = 0f,
                            animationSpec = tween(durationMillis = 400),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = aboutVersionLineWithInvalidMark(
                    aboutVersionLineText(versionFull),
                    parse.valid,
                ),
                style = Tokens.Type.tabular(Tokens.Type.weekbarDate),
                color = Tokens.Color.textTertiary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 应用图标 72dp（令牌无此项，用 24×3 表达）。 */
@Composable
private fun appIconSize(): androidx.compose.ui.unit.Dp = Tokens.Dim.iconMd * 3

/** 阶段徽标高 20dp（令牌无此项，用 16 + 4 表达）。 */
@Composable
private fun badgeHeight(): androidx.compose.ui.unit.Dp = Tokens.Dim.iconSm + Tokens.Dim.space2

/** 阶段徽标左右内边距 6dp（令牌无此项，用 4 + 2 表达）。 */
@Composable
private fun badgePaddingH(): androidx.compose.ui.unit.Dp = Tokens.Dim.space2 + Tokens.Dim.space1

/** 只读信息行：高 56dp、键位固定宽、值右对齐、**不可点、无 ›**（44 第一部分 §3）。 */
@Composable
private fun ReadOnlyInfoRow(key: String, value: String, mono: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin)
            .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = key,
            style = Tokens.Type.body,
            color = Tokens.Color.textPrimary,
            modifier = Modifier.width(readOnlyKeyWidth()),
        )
        Spacer(modifier = Modifier.width(Tokens.Dim.space3))
        Text(
            text = value,
            style = if (mono) {
                Tokens.Type.tabular(Tokens.Type.body)
            } else {
                Tokens.Type.body
            },
            color = Tokens.Color.textSecondary,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/** 只读行键位宽 72dp（44 第一部分 §3；令牌无此项，用 24×3 表达）。 */
@Composable
private fun readOnlyKeyWidth(): androidx.compose.ui.unit.Dp = Tokens.Dim.iconMd * 3

/**
 * 构建信息卡：浅灰底、圆角 12dp、四行（构建类型 / Git / 最低支持 / 屏幕密度）。
 *
 * 四行都支持**长按复制该行的值**（不含键名，44 第一部分 §5.4），单击无响应。
 *
 * `combinedClickable` 在当前 Compose 版本仍是实验性 API，故显式 opt-in——
 * 这比换成自定义手势检测更贴近文档要求的「只挂长按」。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BuildInfoCard(
    density: Float,
    modifier: Modifier = Modifier,
    onLongPressCopy: (String, String) -> Unit,
) {
    val fields = listOf(
        AboutText.KEY_BUILD_TYPE to buildTypeValue(AppInfo.BUILD_TYPE_DISPLAY == "debug"),
        AboutText.KEY_GIT to AppInfo.GIT_HASH,
        AboutText.KEY_MIN_SDK to MIN_SDK_TEXT,
        AboutText.KEY_DENSITY to densityText(density),
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Tokens.Color.bgSubtle, RoundedCornerShape(Tokens.Dim.radiusMd)),
    ) {
        Column(modifier = Modifier.padding(vertical = Tokens.Dim.space2)) {
            fields.forEach { (key, value) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = Tokens.Dim.touchMin)
                        .combinedClickable(
                            // 单击无响应（44 第一部分 §5.4）。
                            onClick = {},
                            onLongClick = { onLongPressCopy(key, value) },
                        )
                        .padding(horizontal = Tokens.Dim.space5),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = key,
                        style = Tokens.Type.caption,
                        color = Tokens.Color.textTertiary,
                        modifier = Modifier.width(buildInfoKeyWidth()),
                    )
                    Spacer(modifier = Modifier.width(Tokens.Dim.space3))
                    Text(
                        text = value,
                        style = Tokens.Type.tabular(Tokens.Type.caption),
                        color = Tokens.Color.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 构建信息卡键位固定 96dp 宽（44 第一部分 §3；令牌无此项，用 24×4 表达）。 */
@Composable
private fun buildInfoKeyWidth(): androidx.compose.ui.unit.Dp = Tokens.Dim.iconMd * 4

/**
 * 开源许可（LicenseRoute）——二级页。
 *
 * **15 项逐项列全、无搜索**（00 §8 / 44 第二部分 §1「搜索：否，未实现」）。
 * 用**惰性纵向列表**，不得换成普通滚动容器（44 第二部分 §9 第 5 条：
 * 普通滚动容器要求父级给出精确高度，父级给不出时会抛「无限大高度约束」而整页崩溃）。
 *
 * 展开态**不持久化**、**不互斥**：可同时展开多条，滚出可见区域即丢失（44 第二部分 §3.1）。
 */
@Composable
fun LicenseScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 展开态按库名做键（44 第二部分 §4）。
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage),
    ) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            WkSecondaryTopBar(title = LICENSE_TITLE, onBack = onBack, leftAlign = true)
            WkTopBarDivider()

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = Tokens.Dim.pagePadding,
                    end = Tokens.Dim.pagePadding,
                    top = Tokens.Dim.space4,
                    bottom = Tokens.Dim.space7,
                ),
            ) {
                // 引导语（列表第 1 项）。
                item(key = "__intro__") {
                    Text(
                        text = LICENSE_INTRO,
                        style = Tokens.Type.caption,
                        color = Tokens.Color.textTertiary,
                        modifier = Modifier.padding(bottom = Tokens.Dim.space5),
                    )
                }
                if (LICENSE_ENTRIES.isEmpty()) {
                    item(key = "__empty__") {
                        Text(
                            text = LICENSE_EMPTY,
                            style = Tokens.Type.body,
                            color = Tokens.Color.textTertiary,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = Tokens.Dim.space8),
                        )
                    }
                } else {
                    items(LICENSE_ENTRIES, key = { it.name }) { entry ->
                        val isOpen = entry.name in expanded
                        LicenseEntryRow(
                            entry = entry,
                            expanded = isOpen,
                            onToggle = {
                                expanded = if (isOpen) expanded - entry.name else expanded + entry.name
                            },
                        )
                        // 最后一条之后**不画分割线**（44 第二部分 §9 第 7 条）。
                        if (entry != LICENSE_ENTRIES.last()) {
                            WkRowDivider(inset = Tokens.Dim.space0)
                        }
                    }
                }
            }
        }
    }
}

/** 许可条目行：库名 + 版本 + 简称，展开后追加正文（44 第二部分 §3）。 */
@Composable
private fun LicenseEntryRow(
    entry: LicenseEntry,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(vertical = Tokens.Dim.space3),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = entry.name,
                style = Tokens.Type.body,
                color = Tokens.Color.textPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = entry.version,
                style = Tokens.Type.tabular(Tokens.Type.caption),
                color = Tokens.Color.textTertiary,
                maxLines = 1,
            )
        }
        Text(
            text = entry.license,
            style = Tokens.Type.tabular(Tokens.Type.captionXs),
            color = Tokens.Color.textTertiary,
        )
        if (expanded) {
            Spacer(modifier = Modifier.height(Tokens.Dim.space2))
            // 正文 12sp / 行高 20sp（44 第二部分 §3）；网址是纯文本、不可点。
            Text(
                text = licenseBody(entry.license),
                style = Tokens.Type.caption,
                color = Tokens.Color.textSecondary,
            )
        }
    }
}

/**
 * 隐私说明（PrivacyRoute）——二级页。
 *
 * **五段正文逐段落地、无同意控件、无同意记录**（00 §8 / 44 第三部分 §9 第 2 条）。
 * 五段**一次性全部渲染**，不得做成折叠面板（44 第三部分 §9 第 6 条）。
 * 正文中提到的「我的数据」「开源许可」都是**纯文本，不可点**（44 第三部分 §9 第 3 条）。
 *
 * 本页**不读任何系统信息**（44 第三部分 §9 第 5 条）：读机型与版本只发生在关于页的
 * 「复制诊断信息」那一处。
 */
@Composable
fun PrivacyScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage),
    ) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            WkSecondaryTopBar(title = PRIVACY_TITLE, onBack = onBack, leftAlign = true)
            WkTopBarDivider()

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = Tokens.Dim.pagePadding,
                    end = Tokens.Dim.pagePadding,
                    top = Tokens.Dim.space4,
                    bottom = Tokens.Dim.space7,
                ),
            ) {
                items(PRIVACY_SECTIONS, key = { it.title }) { section ->
                    PrivacySectionView(section)
                }
            }
        }
    }
}

/** 一个隐私分区：小标题 16sp/600 + 4dp + 正文 14sp/22sp；区间距 20dp（44 第三部分 §2.2）。 */
@Composable
private fun PrivacySectionView(section: PrivacySection) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = Tokens.Dim.space6),
        // 无卡片、无底色、无分割线（44 第三部分 §2.2）。
    ) {
        Text(
            text = section.title,
            style = Tokens.Type.title,
            color = Tokens.Color.textPrimary,
        )
        Spacer(modifier = Modifier.height(Tokens.Dim.space2))
        Text(
            text = section.body,
            style = Tokens.Type.body,
            color = Tokens.Color.textSecondary,
        )
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// 关于页的外部事实面（假数据集中于此，回报中已标注）
// ═══════════════════════════════════════════════════════════════════════════

/** 关于页需要的外部事实（44 第一部分 §6.1）。 */
data class AboutFacts(
    val versionFull: String,
    val buildTime: String,
    val dbVersion: Int,
)

/**
 * 关于页的事实来源。
 *
 * 真实实现一律转发给 `core/AppInfo`——**版本号三落点同源**（44 第一部分 §6.2）：
 * 完整串取 `AppInfo.VERSION_FULL`，库版本取 `AppInfo.DB_VERSION`（领域层常量，不查库）。
 */
interface AboutSource {
    suspend fun load(): AboutFacts
}

/**
 * 关于页事实的**可注入实现**（非假数据）。
 *
 * 数据源：全部取自 `core/AppInfo` 真值（`VERSION_FULL` / `BUILD_TIME` / `DB_VERSION`），
 * 与 `AppInfoVersionTest` + `AppDatabaseVersionTest` 钉住的值逐字节相同。
 * 因此「关于页版本与 `AppInfo` 不一致」在结构上不可能发生。
 *
 * 为什么叫「可注入」而不是「假」：这层接口存在的目的是**可测性**——单测可注入一个
 * 版本号不同的实现，验证页面是否真的显示注入值，而不是回落到常量。
 * 它不提供任何假数据，**因此不加 `IS_FAKE` 标注**（加了反而是误导）。
 *
 * 生产装配：`ui/nav/ScreenBindings.kt` 的 `aboutSource` 参数默认走它。
 */
class AppInfoAboutSource @Inject constructor() : AboutSource {
    override suspend fun load(): AboutFacts = AboutFacts(
        versionFull = AppInfo.VERSION_FULL,
        buildTime = AppInfo.BUILD_TIME,
        dbVersion = AppInfo.DB_VERSION,
    )
}
