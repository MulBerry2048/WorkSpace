package com.workspace.timetable.ui.screens.timetable

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.TopBarAction
import com.workspace.timetable.ui.common.WorkspaceHomeTopBar
import com.workspace.timetable.ui.screens.timetable.model.CourseBlock
import com.workspace.timetable.ui.screens.timetable.model.PageUiState
import com.workspace.timetable.ui.screens.timetable.render.OverflowBanner
import com.workspace.timetable.ui.screens.timetable.render.TimetableEmptyCard
import com.workspace.timetable.ui.screens.timetable.render.TimetableErrorCard
import com.workspace.timetable.ui.screens.timetable.sheet.CourseDetailSheet
import com.workspace.timetable.ui.screens.timetable.sheet.DeleteConfirmDialog
import com.workspace.timetable.ui.screens.timetable.sheet.DiscardNoteDialog
import com.workspace.timetable.ui.screens.timetable.sheet.dialogWidthFor
import com.workspace.timetable.ui.screens.timetable.state.rememberCourseTableState
import com.workspace.timetable.ui.tokens.Tokens
import com.workspace.timetable.ui.tokens.runtimeDims

/**
 * 课表页主入口（`CourseTableRoute`，主标签页，10/11/12 三份文档）。
 *
 * 入口签名由 eng-g-nav 接线约定固定：
 * `CourseTableScreen(courseId, weekNumber, onNavigate, resetSignal)`
 *
 * @param courseId 进来后要**定位并高亮**的课程 id；**0 = 不定位**（02 §3）。
 *   一次性参数：消费后必须清除，否则下次复用该目的地会重放上次的高亮（10 §8.1）。
 * @param weekNumber 进来后要**跳到第几周**；**0 = 用当前周**（02 §3）。
 *   同样是一次性参数。
 * @param onNavigate 页面级跳转回调。收 `Any`（将来传 eng-g-nav 的路由对象）。
 *   **本文件不 import 任何 Routes 类型**，也不自定义路由类。
 * @param resetSignal 底栏点击「已选中」页签时递增。用途只有「网格滚回顶部」，
 *   **不改周次、不改日期**（10 §2.9 最后一行）。
 */
@Composable
fun CourseTableScreen(
    courseId: Long = 0L,
    weekNumber: Int = 0,
    onNavigate: (Any) -> Unit = {},
    resetSignal: Int = 0,
) {
    val state = rememberCourseTableState()
    val dims = runtimeDims

    // ── 一次性路由参数消费（10 §8.1 / 12 §5）───────────────────────────
    // 两个参数都是「一次性」：读一次就清，否则从返回栈复用目的地会重放。
    LaunchedEffect(courseId, weekNumber) {
        if (weekNumber > 0) state.jumpToWeek(weekNumber)
        if (courseId > 0L) state.highlightCourse(courseId)
        state.consumeRouteParams()
    }
    // 底栏再点当前页签 → 滚回顶部（不改周次、不改日期）
    LaunchedEffect(resetSignal) {
        if (resetSignal > 0) state.scrollToTop()
    }

    // 返回键分流：浮层 → 删除确认 → 放弃修改确认，逐个先关（12 §3.3）。
    // 浮层**不进返回栈**，所以这里必须自己拦；只有全部关闭后才放行给导航层。
    BackHandler(enabled = state.backKeyConsumable) {
        state.handleBack()
    }

    // 整页最外层用 Box：网格与浮层是**同一层的兄弟节点**，浮层才能盖住整屏。
    // 把浮层放在 Column 里会变成「列在网格下方」，遮不住顶栏与网格。
    Box(modifier = Modifier.fillMaxSize().background(Tokens.Color.bgPage)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                // 整列先加状态栏内边距，第 1 块从状态栏下沿开始（10 §2.1）
                .statusBarsPadding(),
        ) {
            CourseTableTopBar(
                settingsEnabled = state.topBarActionsEnabled,
                onOpenDrawer = { state.requestDrawer() },
                onOpenSettings = { onNavigate(state.routeForSettings()) },
                onImport = { onNavigate(state.routeForImport()) },
                onAddCourse = { onNavigate(state.routeForNewCourse()) },
            )

            // 节数溢出提示条（10 §2.1 第 2 块，条件出现）
            if (state.showOverflowBanner) {
                OverflowBanner(text = state.overflowText)
            }

            when (state.pageState) {
                // 加载中：顶栏与星期表头正常，网格区换骨架（10 §4）
                PageUiState.Loading -> {
                    TimetableBody(state = state, showSkeleton = true)
                }

                // 读取失败：网格区换错误卡，且**必须给重试与降级路径**
                is PageUiState.Failed -> {
                    TimetableErrorCard(
                        onRetry = { state.retry() },
                        onRestoreFromBackup = { onNavigate(state.routeForDataManage()) },
                    )
                }

                // 空课表：主表头、星期表头、网格、节次轴**全部不渲染**（10 §4）
                is PageUiState.Empty -> {
                    TimetableEmptyCard(
                        onAddCourse = { onNavigate(state.routeForNewCourse()) },
                    )
                }

                // 有数据：主表头 + 星期表头 + 网格 + 课程块
                PageUiState.Ready -> {
                    TimetableBody(state = state, showSkeleton = false)
                }
            }
        }

        // ══ 详情浮层（盖住整屏，不进返回栈）══
        val detailBlock = state.blocks.firstOrNull { it.courseId == state.detailCourseId }
        if (detailBlock != null) {
            // 遮罩：点外部关闭（本页不传「禁止点外部关闭」，12 §2.1）
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Tokens.Color.bgScrim)
                    .clickable(onClick = { state.closeDetail() }),
            )
            CourseDetailSheet(
                block = detailBlock,
                scope = state.detailScope,
                semesterWeeks = state.semesterWeeks,
                noteValue = state.detailNoteCurrent,
                noteDirty = state.detailNoteDirty,
                maxHeight = dims.sheetMaxHeight,
                onScopeChange = { state.switchScope(it) },
                onNoteChange = { state.updateNote(it) },
                onNoteBlur = { state.commitNote { _, _ -> } },
                onEdit = {
                    state.editFromDetail(alreadyOnBackStack = false, onNavigate = onNavigate)
                },
                onCopy = {
                    state.copyFromDetail(alreadyOnBackStack = false, onNavigate = onNavigate)
                },
                onDelete = { state.requestDelete(detailBlock) },
                onClose = { state.closeDetail() },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        // 删除确认（浮层之上的第二层，12 §2.4 / §3.3）
        val pending = state.pendingDelete
        if (pending != null) {
            DeleteConfirmDialog(
                courseName = pending.courseName,
                scope = pending.scope,
                dialogWidth = dialogWidthFor(state.screenWidthDp),
                onConfirm = { state.confirmDelete { } },
                onCancel = { state.cancelDelete() },
            )
        }

        // 放弃修改确认（★ 00 §8 必须补齐②）
        if (state.showDiscardConfirm) {
            DiscardNoteDialog(
                dialogWidth = dialogWidthFor(state.screenWidthDp),
                onConfirm = { state.confirmDiscardNote() },
                onCancel = { state.cancelDiscardNote() },
            )
        }
    }
}

/**
 * 顶栏（10 §2.2）：☰ + 标题「课程表」+ ⚙ + 导入 + ＋。
 *
 * **没有「今日」按钮、没有「更多动作」按钮**（00 §8 硬指令）。
 * 回今天只走主表头的蓝圆。
 */
@Composable
private fun CourseTableTopBar(
    settingsEnabled: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenSettings: () -> Unit,
    onImport: () -> Unit,
    onAddCourse: () -> Unit,
) {
    val actions = listOf(
        TopBarAction.Icon(
            icon = Glyph.Settings,
            contentDescription = TEXT_ACTION_SETTINGS,
            onClick = onOpenSettings,
            enabled = settingsEnabled,
        ),
        TopBarAction.Icon(
            icon = Glyph.Import,
            contentDescription = TEXT_ACTION_IMPORT,
            onClick = onImport,
            enabled = settingsEnabled,
        ),
        TopBarAction.Icon(
            icon = Glyph.Plus,
            contentDescription = TEXT_ACTION_ADD,
            onClick = onAddCourse,
            enabled = settingsEnabled,
        ),
    )
    WorkspaceHomeTopBar(
        title = TEXT_PAGE_TITLE,
        modifier = Modifier
            .fillMaxWidth()
            .height(Tokens.Dim.topbarHeight)
            .padding(horizontal = Tokens.Dim.pagePadding),
        // 动作数量上限 3 枚（00 §8：顶栏动作控制在 3 枚以内，无溢出菜单）
        actions = actions.take(3),
        onLeadingClick = onOpenDrawer,
    )
}

// ═══ 文案（10 §2.2 / 02 §3 逐字）════════════════════════════════════════
internal const val TEXT_PAGE_TITLE: String = "课程表"
internal const val TEXT_ACTION_SETTINGS: String = "周数卡"
internal const val TEXT_ACTION_IMPORT: String = "导入"
internal const val TEXT_ACTION_ADD: String = "新建课程"
