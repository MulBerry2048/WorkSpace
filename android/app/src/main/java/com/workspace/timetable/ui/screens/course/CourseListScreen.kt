package com.workspace.timetable.ui.screens.course

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.workspace.timetable.ui.screens.course.logic.CourseListText
import com.workspace.timetable.ui.screens.course.model.COURSE_COLORS
import com.workspace.timetable.ui.screens.course.model.colorLabel
import com.workspace.timetable.ui.screens.course.state.CourseGroupUi
import com.workspace.timetable.ui.screens.course.state.CourseListState
import com.workspace.timetable.ui.screens.course.state.CourseRowUi
import com.workspace.timetable.ui.screens.course.uikit.SecCard
import com.workspace.timetable.ui.screens.course.uikit.SecDialog
import com.workspace.timetable.ui.screens.course.uikit.SecDivider
import com.workspace.timetable.ui.screens.course.uikit.SecEmptyState
import com.workspace.timetable.ui.screens.course.uikit.SecScaffold
import com.workspace.timetable.ui.screens.course.uikit.SecSkeleton
import com.workspace.timetable.ui.screens.course.uikit.SecToast
import com.workspace.timetable.ui.screens.course.uikit.SecTopBar
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 16 第一部分：课程清单页（CourseListRoute）。
 *
 * 搜索（课程名/教室/教师，不区分大小写包含）+ 两枚筛选胶囊（星期 / 颜色）组合为**与**关系；
 * 按星期分组、组标题吸顶、可就地折叠。
 *
 * 参数：`weekDay`（1~7 预置筛选 / 0 不筛）。注意 **0 是「不筛」哨兵，不是周日**，
 * 真实星期 1…7，7 才是周日（16 §9 第 1 条）。
 *
 * 三套空态互不共用文案，且筛选空态**禁止**出现「添加课程」按钮（16 §9 第 6 条）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CourseListScreen(
    weekDay: Int = 0,
    onNavigate: (Any) -> Unit = {},
    onClose: () -> Unit = {},
    data: CourseListData = rememberCourseListData(),
) {
    var state by remember { mutableStateOf(CourseListState(loading = true)) }
    var undoCourseId by remember { mutableStateOf<Long?>(null) }
    // 数据层方法是 suspend，UI 回调必须走协程作用域。
    val scope = rememberCoroutineScope()

    LaunchedEffect(weekDay) {
        state = data.load(weekDay)
    }

    SecScaffold {
        SecTopBar(
            title = "课程列表",
            onBack = onClose,
            actionText = "添加",
            actionEnabled = state.addEnabled,
            onAction = {
                // 达 500 门时按钮转禁用色且点击无任何反应（不发提示，16 §7）
                if (state.addEnabled) onNavigate(CourseSecRoutes.courseEdit(mode = "create"))
            },
        )

        // 工具区：全空时整块隐藏（16 §4.3）
        if (!state.isAllEmpty) {
            CourseListToolbar(
                state = state,
                onKeyword = { state = state.copy(keyword = it) },
                onToggleDropdown = { which ->
                    state = state.copy(openDropdown = if (state.openDropdown == which) null else which)
                },
                onPickDay = { day -> state = state.copy(filterDay = day, openDropdown = null) },
                onPickColor = { color -> state = state.copy(filterColor = color, openDropdown = null) },
                onReset = { state = state.copy(filterDay = 0, filterColor = "", openDropdown = null) },
            )
        }

        when {
            state.loading -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(Tokens.Dim.pagePadding),
                    verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
                ) {
                    repeat(3) { SecSkeleton(Tokens.Dim.listrowHeight2line) }
                }
            }

            state.loadFailed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                SecEmptyState(
                    title = "课程读取失败",
            glyph = Glyph.Info,
                    desc = "请重试，若持续失败可重启应用",
                    actionText = "重试",
                    onAction = { scope.launch { state = data.load(weekDay) } },
                )
            }

            state.isAllEmpty -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                SecEmptyState(
                    title = "这张课表还没有课程",
            glyph = Glyph.List,
                    desc = "点右上角「添加」新建一门课程",
                    actionText = "添加课程",
                    onAction = { onNavigate(CourseSecRoutes.courseEdit(mode = "create")) },
                )
            }

            state.isFilterEmpty -> {
                // 筛选空：动作按钮按三套文案各清各的，不出现「添加课程」（16 §9 第 6 条）
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    SecEmptyState(
                        title = CourseListText.emptyTitle(state.keyword, state.hasFilter),
                        desc = CourseListText.emptyDesc(state.keyword, state.hasFilter),
                        glyph = Glyph.Search,
                        actionText = CourseListText.emptyAction(state.keyword, state.hasFilter),
                        actionTinted = true,
                        onAction = {
                            state = state.copy(
                                keyword = "",
                                filterDay = 0,
                                filterColor = "",
                            )
                        },
                    )
                }
            }

            else -> {
                // ── 分组列表：组标题用 stickyHeader 吸顶 ──────────────────────────
                //
                // `05 §1.6`：**吸顶必须用列表自身的吸顶表头能力，不得自己算偏移**。
                // `16 §2.2` / L350 第 11 条：长列表下翻时看不到当前是星期几，
                // 只能靠回忆定位 —— 所以星期组标题必须吸在工具区下沿。
                //
                // 原来这里是 `Column + verticalScroll`，做不出吸顶；整体换成 `LazyColumn`。
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = Tokens.Dim.space4),
                ) {
                    state.groups.forEach { group ->
                        stickyHeader(key = "h-${group.dayOfWeek}") {
                            CourseGroupHeader(
                                group = group,
                                onToggleCollapse = {
                                    state = state.copy(
                                        collapsedGroups =
                                        if (group.dayOfWeek in state.collapsedGroups) {
                                            state.collapsedGroups - group.dayOfWeek
                                        } else {
                                            state.collapsedGroups + group.dayOfWeek
                                        },
                                    )
                                },
                            )
                        }
                        // 折叠只影响渲染，不影响页尾统计（`16 §6.1`）
                        if (!group.collapsed) {
                            item(key = "g-${group.dayOfWeek}") {
                                CourseGroupBody(
                                    group = group,
                                    onRowClick = { row ->
                                        onNavigate(
                                            CourseSecRoutes.courseEdit(
                                                courseId = row.id,
                                                mode = "edit",
                                            ),
                                        )
                                    },
                                    onRowLongClick = { row ->
                                        state = state.copy(pendingDeleteId = row.id)
                                    },
                                )
                                // 组间间距 12dp
                                Spacer(Modifier.height(Tokens.Dim.space3))
                            }
                        }
                    }

                    // 页尾统计：灰底圆角胶囊（`16 §2.2`，对齐原工程 `FooterStat`）
                    item(key = "footer") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = Tokens.Dim.pagePadding,
                                    end = Tokens.Dim.pagePadding,
                                    top = Tokens.Dim.space4,
                                    bottom = Tokens.Dim.space4,
                                )
                                .height(FOOTER_HEIGHT)
                                .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                                .background(Tokens.Color.bgSubtle),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = state.footerText,
                                style = Tokens.Type.caption,
                                color = Tokens.Color.textTertiary,
                            )
                        }
                    }
                }
            }
        }

        SecToast(
            text = state.toast,
            durationMs = 3000L,
            onDismiss = { state = state.copy(toast = null) },
        )
    }

    // 删除确认（长按触发；范围恒为全部周次，文案写明）
    state.pendingDeleteId?.let { id ->
        val row = state.all.firstOrNull { it.id == id }
        SecDialog(
            title = "删除「${row?.name.orEmpty()}」？",
            body = "将从这张课表的全部周次中移除",
            leftText = "取消",
            onLeft = { state = state.copy(pendingDeleteId = null) },
            rightText = "删除",
            onRight = {
                scope.launch {
                    val ok = data.deleteAllWeeks(id)
                    undoCourseId = if (ok) id else null
                    state = data.load(weekDay).copy(
                        pendingDeleteId = null,
                        undoToastVisible = ok,
                        toast = if (ok) null else "删除失败，请重试",
                    )
                }
            },
            onDismiss = { state = state.copy(pendingDeleteId = null) },
            danger = true,
            dismissOnOutside = false,
        )
    }

    // 撤销窗口：5 秒后提示条消失，删除保持（软删已立即生效）
    if (state.undoToastVisible) {
        UndoBar(
            onUndo = {
                val id = undoCourseId
                scope.launch {
                    if (id != null) {
                        val ok = data.undoDelete(id)
                        state = data.load(weekDay).copy(
                            undoToastVisible = false,
                            toast = if (ok) "已恢复" else "撤销失败，请重试",
                        )
                    } else {
                        state = state.copy(undoToastVisible = false)
                    }
                    undoCourseId = null
                }
            },
            onTimeout = {
                undoCourseId = null
                state = state.copy(undoToastVisible = false)
            },
        )
    }
}

// ── 工具区（搜索 + 两枚筛选胶囊 + 重置）────────────────────────────────────

@Composable
private fun CourseListToolbar(
    state: CourseListState,
    onKeyword: (String) -> Unit,
    onToggleDropdown: (String) -> Unit,
    onPickDay: (Int) -> Unit,
    onPickColor: (String) -> Unit,
    onReset: () -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = Tokens.Dim.pagePadding)) {
        Spacer(Modifier.height(Tokens.Dim.space3))
        // 搜索框
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.fieldHeight)
                .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                .background(Tokens.Color.bgSubtle)
                .padding(horizontal = Tokens.Dim.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // D59：放大镜由**字符** `"⌕"` 改成矢量图标 —— 字符字形随系统字体走，
            // 实测渲染成一个小圆圈，与原工程的放大镜不是一个东西。
            GlyphIcon(
                glyph = Glyph.Search,
                size = Tokens.Dim.iconSm,
                tint = Tokens.Color.iconSecondary,
                contentDescription = null,
            )
            Spacer(Modifier.width(Tokens.Dim.space2))
            Box(modifier = Modifier.weight(1f)) {
                androidx.compose.foundation.text.BasicTextField(
                    value = state.keyword,
                    onValueChange = onKeyword,
                    singleLine = true,
                    textStyle = Tokens.Type.body.copy(color = Tokens.Color.textPrimary),
                    decorationBox = { inner ->
                        if (state.keyword.isEmpty()) {
                            Text(
                                text = "搜索课程名 / 教室 / 教师",
                                style = Tokens.Type.body,
                                color = Tokens.Color.textTertiary,
                                maxLines = 1,
                            )
                        }
                        inner()
                    },
                )
            }
            if (state.keyword.isNotEmpty()) {
                // D59：清除按钮由字符 `"✕"` 改成矢量图标（同理由：字形不可控）。
                Box(
                    modifier = Modifier
                        .size(Tokens.Dim.touchMin)
                        .clickable { onKeyword("") },
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(
                        glyph = Glyph.Close,
                        size = Tokens.Dim.iconSm,
                        tint = Tokens.Color.iconSecondary,
                        contentDescription = null,
                    )
                    // 注：清除只清搜索，不清两枚筛选（16 §5）
                }
            }
        }

        Spacer(Modifier.height(Tokens.Dim.space3))

        // 两枚筛选胶囊 + 重置
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilterCapsule(
                text = state.weekCapsuleText,
                active = state.filterDay != 0,
                onClick = { onToggleDropdown("week") },
            )
            Spacer(Modifier.width(Tokens.Dim.space2))
            FilterCapsule(
                text = state.colorCapsuleText,
                active = state.filterColor.isNotBlank(),
                onClick = { onToggleDropdown("color") },
            )
            Spacer(Modifier.weight(1f))
            if (state.hasFilter) {
                Text(
                    text = "重置",
                    style = Tokens.Type.bodyMedium,
                    color = Tokens.Color.primary,
                    modifier = Modifier
                        .heightIn(min = Tokens.Dim.touchMin)
                        .clickable(onClick = onReset)
                        .padding(horizontal = Tokens.Dim.space3),
                )
            }
        }

        // 下拉：同一时刻只允许一个打开
        when (state.openDropdown) {
            "week" -> DropdownPanel {
                DropdownItem(text = "全部星期", selected = state.filterDay == 0) { onPickDay(0) }
                (1..7).forEach { day ->
                    DropdownItem(
                        text = CourseListText.weekLabel(day),
                        selected = state.filterDay == day,
                    ) { onPickDay(day) }
                }
            }

            "color" -> DropdownPanel {
                DropdownItem(text = "全部颜色", selected = state.filterColor.isBlank()) { onPickColor("") }
                COURSE_COLORS.forEach { key ->
                    DropdownItem(
                        text = colorLabel(key),
                        selected = state.filterColor == key,
                    ) { onPickColor(key) }
                }
            }
        }
        Spacer(Modifier.height(Tokens.Dim.space3))
    }
}

@Composable
private fun FilterCapsule(text: String, active: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .heightIn(min = Tokens.Dim.capsuleHeight)
            .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
            .background(if (active) Tokens.Color.primarySoft else Tokens.Color.bgSubtle)
            .clickable(onClick = onClick)
            .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = if (active) Tokens.Type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium) else Tokens.Type.caption,
            color = if (active) Tokens.Color.primary else Tokens.Color.textSecondary,
        )
        Spacer(Modifier.width(Tokens.Dim.space1))
        // 行尾是 ▾ 不是 ›：› 表示跳页、▾ 表示就地弹层（05 §1.5）
        GlyphIcon(
            glyph = Glyph.ChevronDownSmall,
            size = Tokens.Dim.iconSm,
            tint = Tokens.Color.iconSecondary,
            contentDescription = null,
        )
    }
}

@Composable
private fun DropdownPanel(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Tokens.Dim.menuOffsetY)
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.bgSurface)
            .border(Tokens.Dim.borderWidth, Tokens.Color.divider, RoundedCornerShape(Tokens.Dim.radiusMd)),
        content = content,
    )
}

@Composable
private fun DropdownItem(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            .clickable(onClick = onClick)
            .padding(horizontal = Tokens.Dim.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = if (selected) Tokens.Type.bodyMedium else Tokens.Type.body,
            color = if (selected) Tokens.Color.primary else Tokens.Color.textPrimary,
        )
        Spacer(Modifier.weight(1f))
        if (selected) {
            GlyphIcon(glyph = Glyph.Check, size = 12.dp, tint = Tokens.Color.primary, contentDescription = null)
        }
    }
}

// ── 分组与行 ────────────────────────────────────────────────────────────────

/**
 * 星期组标题（吸顶载体）。
 *
 * 40dp、可点折叠、箭头随状态翻转；计数与标题**同色同字重同字号**（`C-11` 硬规则）。
 *
 * ## 为什么必须有不透明底
 *
 * 原工程这个标题**没有底色**，靠外层白色卡片兜底；一旦挂到 `stickyHeader` 上，
 * 底下滚过的课程行会直接透过标题显出来，字叠字。
 * 这里显式铺 `colorBgPage`（页面底色），与节假日页年份标题同一处理。
 */
@Composable
private fun CourseGroupHeader(
    group: CourseGroupUi,
    onToggleCollapse: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 吸顶时必须不透明
            .background(Tokens.Color.bgPage)
            .height(GROUP_HEADER_HEIGHT)
            .clickable(onClick = onToggleCollapse)
            .padding(horizontal = Tokens.Dim.pagePadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = group.title,
            style = Tokens.Type.title,
            color = Tokens.Color.textPrimary,
            modifier = Modifier.weight(1f),
        )
        // 箭头由**矢量图标**承载（D59）：字符 `›` / `⌄` 的方向、粗细、基线
        // 都取决于系统字体，实测与原工程的 `^` 完全不同。
        GlyphIcon(
            glyph = Glyph.ChevronDown,
            size = Tokens.Dim.iconMd,
            tint = Tokens.Color.iconSecondary,
            contentDescription = null,
            expanded = !group.collapsed,
        )
    }
}

/**
 * 星期组内容（课程行）。
 *
 * `D59`：**没有卡片外壳、没有行间分隔线**。
 * 原工程 `CourseRow` 直接铺在页面底色上，唯一视觉锚点是「左 3dp 满高色条」
 * （`P-16 §6`）；行与行之间靠 72dp 行高本身留白。
 * 多一层白卡会让页面变成「一叠卡片」，与原工程「一条条清单」的观感差别明显。
 */
@Composable
private fun CourseGroupBody(
    group: CourseGroupUi,
    onRowClick: (CourseRowUi) -> Unit,
    onRowLongClick: (CourseRowUi) -> Unit,
) {
    Column(Modifier.padding(horizontal = Tokens.Dim.pagePadding)) {
        group.rows.forEach { row ->
            CourseRowView(
                row = row,
                onClick = { onRowClick(row) },
                onLongClick = { onRowLongClick(row) },
            )
        }
    }
}

@Composable
private fun CourseRowView(
    row: CourseRowUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    // ── D40：长按「已抓住」视觉反馈（原项目 `CourseListScreen.kt:563-572`）──
    //
    // 原项目：`highlighted` 时行底色转 `primarySoft`（`animateColorAsState` +
    // `tween(durationFast)`），同处还有 1dp 内缩 `animateDpAsState`。
    // 修复前这里只有 `combinedClickable`，**按住行时没有任何视觉反馈**——
    // 用户不确定是否触发成功，只能等对话框弹出。
    //
    // 用 `interactionSource.collectIsPressedAsState()` 而不是自己记 `pressed` 状态：
    // 后者在手指滑出行的边界时不会复位，会留下「一直高亮」的残留。
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val highlight by animateColorAsState(
        targetValue = if (pressed) Tokens.Color.primarySoft else Color.Transparent,
        animationSpec = tween(durationMillis = Tokens.Motion.durationFastMs),
        label = "course-row-highlight",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 无节次数据时行降为单行（16 §7）
            .heightIn(min = if (row.hasSubtitle) Tokens.Dim.listrowHeight2line else Tokens.Dim.listrowMin)
            .background(highlight)
            .combinedClickableCompat(
                onClick = onClick,
                onLongClick = onLongClick,
                interactionSource = interactionSource,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左侧色条：宽 3dp、满行高、圆角 2dp、颜色随课程
        Box(
            modifier = Modifier
                .width(COLOR_BAR_WIDTH)
                .heightIn(min = Tokens.Dim.listrowHeight2line)
                .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                .background(Tokens.Color.ofKey(row.colorKey)),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space2),
        ) {
            Text(
                text = row.name,
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.hasSubtitle) {
                Spacer(Modifier.height(Tokens.Dim.space1))
                Text(
                    text = row.subtitle,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        GlyphIcon(glyph = Glyph.ChevronRight, size = 16.dp, tint = Tokens.Color.iconSecondary, contentDescription = null)
        Spacer(Modifier.width(Tokens.Dim.space3))
    }
}

@Composable
private fun UndoBar(onUndo: () -> Unit, onTimeout: () -> Unit) {
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(5000L)
        onTimeout()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space4)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .background(Tokens.Color.textPrimary.copy(alpha = 0.92f))
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = "已删除", style = Tokens.Type.body, color = Tokens.Color.bgPage)
        Spacer(Modifier.weight(1f))
        Text(
            text = "撤销",
            style = Tokens.Type.body,
            color = Tokens.Color.bgPage,
            modifier = Modifier.clickable(onClick = onUndo),
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    interactionSource: MutableInteractionSource? = null,
): Modifier = this.combinedClickable(
    interactionSource = interactionSource,
    indication = null,
    onClick = onClick,
    onLongClick = onLongClick,
)

private val GROUP_HEADER_HEIGHT = 40.dp
private val FOOTER_HEIGHT = 44.dp
private val COLOR_BAR_WIDTH = 3.dp
