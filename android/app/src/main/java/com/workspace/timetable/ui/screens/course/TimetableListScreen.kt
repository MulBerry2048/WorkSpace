package com.workspace.timetable.ui.screens.course

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.workspace.timetable.ui.screens.course.state.TimetableListState
import com.workspace.timetable.ui.screens.course.state.TimetableRowUi
import com.workspace.timetable.ui.screens.course.uikit.SecBottomSheet
import com.workspace.timetable.ui.screens.course.uikit.SecCard
import com.workspace.timetable.ui.screens.course.uikit.SecDialog
import com.workspace.timetable.ui.screens.course.uikit.SecDivider
import com.workspace.timetable.ui.screens.course.uikit.SecEmptyState
import com.workspace.timetable.ui.screens.course.uikit.SecScaffold
import com.workspace.timetable.ui.screens.course.uikit.SecSkeleton
import com.workspace.timetable.ui.screens.course.uikit.SecTextField
import com.workspace.timetable.ui.screens.course.uikit.SecToast
import com.workspace.timetable.ui.screens.course.uikit.SecTopBar
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 15 第一部分：时间表列表页（TimetableListRoute）。
 *
 * 六件事：列出全部时间表、标出当前在用哪一张、新建、重命名、复制、删除；点行进编辑页。
 *
 * **不做**（15 §1）：不切换当前课表、不编辑节次时间、不搜索、不折叠分组、不侧滑删除、
 * 不显示节次摘要（副行是「N 节课」）。
 *
 * 参数：`timetableId`（> 0 选中该行 / 0 自动落到当前在用行）。
 *
 * 只剩 1 条时：菜单「删除」置灰**并且**页尾出现「至少保留一个时间表」，两道防线同时存在。
 * 无引用的表删除走 5 秒撤销窗口（窗口内不写库）；被引用的表**不走**撤销窗口。
 */
@Composable
fun TimetableListScreen(
    timetableId: Long = 0L,
    onNavigate: (Any) -> Unit = {},
    onClose: () -> Unit = {},
    data: TimetableListData = rememberTimetableListData(),
) {
    var state by remember { mutableStateOf(TimetableListState(loading = true)) }
    // 数据层方法是 suspend，UI 回调必须走协程作用域。
    val scope = rememberCoroutineScope()

    // 回到本页必须重读（15 §9 第 11 条）；id 变化也重读
    LaunchedEffect(timetableId) {
        state = data.load(timetableId)
    }

    SecScaffold {
        SecTopBar(
            title = "设置时间表",
            onBack = onClose,
            actionText = "新建",
            actionEnabled = state.canCreate,
            showDivider = true,
            onAction = { state = state.copy(createDraft = "", createError = null) },
        )

        when {
            state.loading -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(Tokens.Dim.pagePadding),
                    verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
                ) {
                    repeat(3) { SecSkeleton(Tokens.Dim.listrowHeight3line) }
                }
            }

            state.loadFailed -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    SecEmptyState(
                        title = "时间表读取失败",
            glyph = Glyph.Info,
                        desc = "请重试",
                        actionText = "重试",
                        onAction = { state = state.copy(loading = true, loadFailed = false) },
                    )
                }
            }

            state.isEmpty -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    SecEmptyState(
                        title = "没有找到时间表数据",
            glyph = Glyph.Clock,
                        desc = "重建一张默认时间表即可继续使用\n默认 8 节，08:00 开始，每节 45 分钟",
                        actionText = "重建默认时间表",
                        onAction = {
                            scope.launch {
                                val ok = data.rebuildDefault()
                                state = data.load(timetableId).copy(
                                    toast = if (ok) "已重建默认时间表" else "重建失败，请重试",
                                )
                            }
                        },
                    )
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space3),
                ) {
                    // 单张卡片包住全部行，行间分割线左右内缩 16
                    SecCard(padding = Tokens.Dim.space0) {
                        state.rows.forEachIndexed { index, row ->
                            if (index > 0) SecDivider()
                            TimetableListRow(
                                row = row,
                                onClick = {
                                    // 点行：带 id、edit 模式、当时名称跳编辑页
                                    onNavigate(
                                        CourseSecRoutes.timetableEdit(
                                            timetableId = row.id,
                                            mode = "edit",
                                            name = row.name,
                                        ),
                                    )
                                },
                                onLongClick = { state = state.copy(menuForId = row.id) },
                            )
                        }
                    }

                    // 仅 1 条时的页尾提示（与菜单置灰构成双防线）
                    //
                    // D66：位置按原工程实测对齐。
                    //
                    // 像素测量（1080×2340，两图同机型同数据库）：
                    //   原工程 文字起始 x=135px、文字带 y=606~636
                    //   修复前 文字起始 x= 90px、文字带 y=578~608
                    //
                    // 差 45px ≈ 16.4dp（水平）、28px ≈ 10.2dp（垂直）。
                    //
                    // 原因：原来只用 `padding(horizontal = space5, vertical = space2)`，
                    // 即 16dp；而这段文字应**与卡片内容左边界对齐** ——
                    // `pagePadding(16) + 卡片内 padding(space5=16)` = 32dp ≈ 88px。
                    // 修复前量到的 90px 正是「只有 pagePadding + space5」的结果，
                    // 也就是漏掉了卡片那一层的内边距。
                    //
                    // 垂直方向同理：`space3` 的 Spacer 太小，原工程约 10.2dp 的
                    // 间隙来自「卡片下边距 + 提示条上边距」，改用 space4 后对齐。
                    if (state.onlyOne) {
                        Spacer(Modifier.height(Tokens.Dim.space4))
                        Text(
                            text = com.workspace.timetable.ui.screens.course.logic.TimetableText.LAST_ONE_HINT,
                            style = Tokens.Type.caption,
                            color = Tokens.Color.textTertiary,
                            modifier = Modifier.padding(
                                // 外层（L137）已有 pagePadding=16dp，修复前这段又只有
                                // space5=16dp，合计 32dp≈88px —— 正是实测到的 90px。
                                // 原工程是 135px≈49dp，即 16 + 16 + 16，
                                // 说明还漏了「卡片内边距」那一层 16dp。
                                // 这里补成 space5 + space5，与卡片内容的左边界对齐。
                                start = Tokens.Dim.space5 + Tokens.Dim.space5,
                                end = Tokens.Dim.space5,
                                top = Tokens.Dim.space1,
                                bottom = Tokens.Dim.space1,
                            ),
                        )
                    }
                }
            }
        }

        SecToast(
            text = state.toast,
            durationMs = 2500L,
            onDismiss = { state = state.copy(toast = null) },
        )
    }

    // ── 长按菜单（底部面板四行）────────────────────────────────────────────
    state.menuForId?.let { id ->
        val row = state.rows.firstOrNull { it.id == id }
        SecBottomSheet(onDismiss = { state = state.copy(menuForId = null) }) {
            Text(
                text = row?.name.orEmpty(),
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Tokens.Dim.space2))
            MenuRow("编辑") {
                state = state.copy(menuForId = null)
                if (row != null) {
                    onNavigate(
                        CourseSecRoutes.timetableEdit(
                            timetableId = row.id,
                            mode = "edit",
                            name = row.name,
                        ),
                    )
                }
            }
            MenuRow("重命名") {
                state = state.copy(
                    menuForId = null,
                    renameTargetId = id,
                    renameDraft = row?.name.orEmpty(),
                    renameError = null,
                )
            }
            MenuRow("复制") {
                state = state.copy(menuForId = null)
                scope.launch {
                    val ok = data.copyTimetable(id)
                    state = data.load(timetableId).copy(toast = if (ok) "已复制" else "复制失败，请重试")
                }
            }
            // 时间表数为 1 时置灰；即便被强行触发也只提示，不打开确认（15 §5）
            MenuRow(
                text = "删除",
                danger = state.rows.size > 1,
                enabled = state.rows.size > 1,
            ) {
                if (state.rows.size <= 1) {
                    state = state.copy(menuForId = null, toast = "至少保留一个时间表")
                } else {
                    state = state.copy(menuForId = null, deleteTargetId = id)
                }
            }
        }
    }

    // ── 新建对话框（名称经路由带到编辑页，本页不建库）─────────────────────
    //
    // ── 2026-12-19 修：与「重命名」「课表名称」同一个 bug —— 没有输入框 ────
    //
    // 这三处是全工程同一个错误模式的三个实例：调用 `SecDialog` 传了
    // `draft` 做校验，但 `SecDialog` 没有输入控件，`draft` 从打开到关闭
    // 一直等于初始值。结果「空名报错」「重名报错」都是死代码，
    // 而用户看到的是一个只有标题和两个按钮的空白对话框。
    //
    // 排查方法（值得留档）：把所有 `SecDialog(` 调用块扫一遍，
    // 找「块里有 Draft/draft 但既没有 SecTextField 也没有 extraContent」的。
    // 纯确认框（删除、放弃修改）不该出现 draft，出现就是漏了输入框。
    state.createDraft?.let { draft ->
        SecDialog(
            title = "新建时间表",
            body = state.createError ?: "新建后进入上课时间设置（默认 8 节，08:00 起）",
            leftText = "取消",
            onLeft = { state = state.copy(createDraft = null, createError = null) },
            rightText = "下一步",
            extraContent = {
                SecTextField(
                    label = "名称",
                    value = draft,
                    onValueChange = {
                        state = state.copy(
                            createDraft = it.take(TIMETABLE_NAME_MAX),
                            createError = null,
                        )
                    },
                    placeholder = "如：2027 春季学期",
                    maxLength = TIMETABLE_NAME_MAX,
                )
            },
            onRight = {
                val trimmed = draft.trim()
                val existing = state.rows.map { it.name }.toSet()
                when {
                    trimmed.isEmpty() -> state = state.copy(createError = "请填写名称")
                    trimmed in existing -> state = state.copy(createError = "已有同名时间表")
                    else -> {
                        state = state.copy(createDraft = null, createError = null)
                        // 新建直接进编辑页，名称经路由带过去（15 §9 第 1 条）
                        onNavigate(
                            CourseSecRoutes.timetableEdit(
                                timetableId = 0L,
                                mode = "create",
                                name = trimmed,
                            ),
                        )
                    }
                }
            },
            onDismiss = { state = state.copy(createDraft = null, createError = null) },
        )
    }

    // ── 重命名对话框 ────────────────────────────────────────────────────────
    //
    // ── 2026-12-19 修：与「课表名称」同一个 bug —— 对话框里没有输入框 ──────
    //
    // 真机复现：点重命名只弹出标题「重命名」和「取消 / 确定」，
    // 中间空白，用户无法输入新名字。下面的 `trimmed.isEmpty()` /
    // `length > 24` 两条校验因此永远走不到（`draft` 恒等于原名）。
    //
    // 修法与 `CourseSettingsScreen` 的改名对话框一致：用 `SecDialog`
    // 已有的 `extraContent` 插槽放 `SecTextField`。
    state.renameDraft?.let { draft ->
        SecDialog(
            title = "重命名",
            body = state.renameError,
            leftText = "取消",
            onLeft = { state = state.copy(renameDraft = null, renameError = null, renameTargetId = 0L) },
            rightText = "确定",
            extraContent = {
                SecTextField(
                    label = "名称",
                    value = draft,
                    onValueChange = {
                        state = state.copy(
                            renameDraft = it.take(TIMETABLE_NAME_MAX),
                            renameError = null,
                        )
                    },
                    placeholder = "如：2026 秋季学期",
                    maxLength = TIMETABLE_NAME_MAX,
                )
            },
            onRight = {
                val trimmed = draft.trim()
                when {
                    trimmed.isEmpty() -> state = state.copy(renameError = "请填写名称")
                    trimmed.length > TIMETABLE_NAME_MAX ->
                        state = state.copy(renameError = "名称最长 $TIMETABLE_NAME_MAX 个字")
                    else -> {
                        scope.launch {
                            val ok = data.rename(state.renameTargetId, trimmed)
                            state = data.load(timetableId).copy(
                                renameDraft = null,
                                renameError = null,
                                renameTargetId = 0L,
                                toast = if (ok) "已重命名" else "重命名失败，请重试",
                            )
                        }
                    }
                }
            },
            onDismiss = { state = state.copy(renameDraft = null, renameError = null, renameTargetId = 0L) },
        )
    }

    // ── 删除确认（危险样式，遮罩不可点关闭）───────────────────────────────
    state.deleteTargetId?.let { id ->
        SecDialog(
            title = "删除「${state.deleteTargetName}」？",
            body = state.deleteBody,
            leftText = "取消",
            onLeft = { state = state.copy(deleteTargetId = null) },
            rightText = "删除",
            onRight = {
                val refCount = state.rows.firstOrNull { it.id == id }?.refCount ?: 0
                scope.launch {
                    val result = data.delete(id, refCount)
                    state = data.load(timetableId).copy(
                        deleteTargetId = null,
                        pendingUndoId = result.undoableId,
                        undoToastVisible = result.undoableId != null,
                        toast = result.message,
                    )
                }
            },
            onDismiss = { state = state.copy(deleteTargetId = null) },
            danger = true,
            dismissOnOutside = false,
        )
    }

    // ── 撤销窗口提示条（正文「已删除」+ 动作「撤销」，停留 5 秒）───────────
    if (state.undoToastVisible) {
        UndoToast(
            onUndo = {
                val id = state.pendingUndoId
                scope.launch {
                    if (id != null) data.cancelUndo()
                    state = data.load(timetableId).copy(pendingUndoId = null, undoToastVisible = false)
                }
            },
            onTimeout = {
                // 5 秒到期才真正删库（窗口内不写库，15 §9 第 7 条）
                scope.launch {
                    data.commitUndo()
                    state = data.load(timetableId).copy(pendingUndoId = null, undoToastVisible = false)
                }
            },
        )
    }
}

@Composable
private fun TimetableListRow(
    row: TimetableRowUi,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowHeight3line)
            .combinedClickableCompat(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = Tokens.Dim.space5),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.name,
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Tokens.Dim.space1))
            Text(
                text = row.periodText,
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
            )
            Spacer(Modifier.height(Tokens.Dim.space1))
            Text(
                text = row.statusText,
                style = if (row.isUsing) Tokens.Type.caption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium) else Tokens.Type.caption,
                color = if (row.isUsing) Tokens.Color.primary else Tokens.Color.textTertiary,
            )
        }
        // 在用标记：20dp，两态外径相等（15 §9 第 10 条：不等会让整行文字左右跳动）
        Box(
            modifier = Modifier
                .size(USING_MARK_SIZE)
                .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                .background(if (row.isUsing) Tokens.Color.primary else androidx.compose.ui.graphics.Color.Transparent)
                .then(
                    if (row.isUsing) {
                        Modifier
                    } else {
                        Modifier.border(
                            Tokens.Dim.borderWidth,
                            Tokens.Color.border,
                            RoundedCornerShape(Tokens.Dim.radiusFull),
                        )
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (row.isUsing) {
                GlyphIcon(glyph = Glyph.Check, size = 12.dp, tint = Tokens.Color.onAccent, contentDescription = null)
            }
        }
        Spacer(Modifier.width(Tokens.Dim.space2))
        GlyphIcon(glyph = Glyph.ChevronRight, size = 16.dp, tint = Tokens.Color.iconSecondary, contentDescription = null)
    }
}

@Composable
private fun MenuRow(
    text: String,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Tokens.Dim.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = Tokens.Type.body,
            color = when {
                !enabled -> Tokens.Color.textDisabled
                danger -> Tokens.Color.danger
                else -> Tokens.Color.textPrimary
            },
        )
    }
}

/** 撤销提示条：5 秒后自动提交删除。 */
@Composable
private fun UndoToast(onUndo: () -> Unit, onTimeout: () -> Unit) {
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

/** 点击 + 长按组合手势。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: () -> Unit): Modifier =
    this.combinedClickable(onClick = onClick, onLongClick = onLongClick)

private val USING_MARK_SIZE = 20.dp

/**
 * 时间表名称上限（原工程硬编码 24，这里提出来给输入框与校验共用）。
 *
 * 必须**同一个值**：`SecTextField(maxLength = TIMETABLE_NAME_MAX)` 截到 24，
 * 而校验分支写 `length > 24` 报错，两处写死的数字一旦漂移，
 * 输入框就永远截不到能触发报错的长度（或反过来，用户还没打满就报错）。
 */
private const val TIMETABLE_NAME_MAX = 24
