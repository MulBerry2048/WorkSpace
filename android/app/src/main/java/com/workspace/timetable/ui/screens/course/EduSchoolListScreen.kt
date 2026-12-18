package com.workspace.timetable.ui.screens.course

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.state.EduSchoolListState
import com.workspace.timetable.ui.screens.course.state.EduSchoolRowUi
import com.workspace.timetable.ui.screens.course.uikit.SecCard
import com.workspace.timetable.ui.screens.course.uikit.SecDialog
import com.workspace.timetable.ui.screens.course.uikit.SecDivider
import com.workspace.timetable.ui.screens.course.uikit.SecEmptyState
import com.workspace.timetable.ui.screens.course.uikit.SecScaffold
import com.workspace.timetable.ui.screens.course.uikit.SecToast
import com.workspace.timetable.ui.screens.course.uikit.SecTopBar
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.launch

/**
 * 17 学校列表页（EduSchoolListRoute）。
 *
 * **两种模式由 `from` 决定（这是有真实消费点的参数）**：
 *  - `from=import`（默认）选校模式：点行即选中并回导入页；行尾是状态点 +「需验证码」/「已移除」+ 箭头；
 *    已移除行点了只提示「该学校模块已移除」，**不选中**。
 *  - `from=manage` 管理模式：行尾是「移除 / 加入」，点行**留在本页**；移除要弹危险确认，加入不弹。
 *
 * 排序取拼音全拼（未提供回落校名），分组字母取排序键首字符大写、取不到归 `#`；
 * 同组学校数 ≤ 8 时不显示组标题。
 */
@Composable
fun EduSchoolListScreen(
    from: String = "import",
    onNavigate: (Any) -> Unit = {},
    onClose: () -> Unit = {},
    onSchoolPicked: (key: String, name: String) -> Unit = { _, _ -> },
    data: EduSchoolListData = rememberEduSchoolListData(),
) {
    // from 是真实消费的参数：非法值落回 import（02 §7.2）
    val mode = EduSchoolMode.normalize(from)
    var state by remember { mutableStateOf(EduSchoolListState(mode = mode, loading = true)) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(mode) {
        state = data.load(mode)
    }

    SecScaffold {
        SecTopBar(
            title = "选择学校",
            onBack = onClose,
            showDivider = true,
        )

        // 搜索框（全宽减左右 16，高 44，圆角 8，弱底）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space3)
                .heightIn(min = SEARCH_HEIGHT)
                .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                .background(Tokens.Color.bgSubtle)
                .padding(horizontal = Tokens.Dim.space3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 「⌕」是字符，字形随系统字体变；改用矢量 `Glyph.Search`（16dp）。
            GlyphIcon(
                glyph = Glyph.Search,
                tint = Tokens.Color.iconSecondary,
                contentDescription = null,
            )
            Spacer(Modifier.width(Tokens.Dim.space2))
            Box(modifier = Modifier.weight(1f)) {
                BasicTextField(
                    value = state.keyword,
                    onValueChange = {
                        state = state.copy(keyword = it.take(CourseSecDefaults.SCHOOL_SEARCH_MAX))
                    },
                    singleLine = true,
                    textStyle = Tokens.Type.body.copy(color = Tokens.Color.textPrimary),
                    decorationBox = { inner ->
                        if (state.keyword.isEmpty()) {
                            Text(
                                text = "搜索学校",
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
                GlyphIcon(
                    glyph = Glyph.Close,
                    size = SEARCH_CLEAR_HIT,
                    tint = Tokens.Color.iconSecondary,
                    contentDescription = "清除搜索",
                    modifier = Modifier
                        .size(SEARCH_CLEAR_HIT)
                        .clickable { state = state.copy(keyword = "") },
                )
            }
        }

        if (state.filtered.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                SecEmptyState(
                    title = state.emptyTitle,
                    desc = state.emptyDesc,
                    glyph = Glyph.Settings,
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Tokens.Dim.pagePadding),
            ) {
                state.groups.forEach { group ->
                    // 组标题：同组学校数 > 8 才出现
                    if (group.showTitle) {
                        Text(
                            text = group.letter,
                            style = Tokens.Type.caption,
                            color = Tokens.Color.textTertiary,
                            modifier = Modifier.padding(top = Tokens.Dim.space4, bottom = Tokens.Dim.space1),
                        )
                    }
                    SecCard(padding = Tokens.Dim.space0) {
                        group.rows.forEachIndexed { index, row ->
                            if (index > 0) SecDivider()
                            EduSchoolRowView(
                                row = row,
                                isImportMode = state.isImportMode,
                                onClick = {
                                    if (state.isImportMode) {
                                        // 选校模式：启用行点行即选中并回导入页；已移除行只提示、不选中
                                        if (row.enabled) {
                                            // 回写两个值（学校 id 与校名），由 onSchoolPicked 交给导入页；
                                            // 未注入回调时置空，但仍必须返回导入页，不能静默留在本页。
                                            onSchoolPicked(row.key, row.name)
                                            onClose()
                                        } else {
                                            state = state.copy(toast = "该学校模块已移除")
                                        }
                                    } else {
                                        // 管理模式：点行留在本页，启用行弹移除确认
                                        if (row.enabled) {
                                            state = state.copy(removeTargetKey = row.key)
                                        } else {
                                            scope.launch {
                                                data.setEnabled(row.key, true)
                                                state = data.load(mode).copy(toast = "已加入")
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(Tokens.Dim.space3))
                }
                Spacer(Modifier.height(Tokens.Dim.space8))
            }
        }

        SecToast(
            text = state.toast,
            durationMs = 2000L,
            onDismiss = { state = state.copy(toast = null) },
        )
    }

    // 移除确认（管理模式的危险确认框）
    state.removeTargetKey?.let { key ->
        SecDialog(
            title = "移除「${state.removeTargetName}」？",
            body = "移除后这所学校的导入入口会从本机消失，已导入的课程不受影响。随时可以再加回来。",
            leftText = "取消",
            onLeft = { state = state.copy(removeTargetKey = null) },
            rightText = "移除",
            onRight = {
                scope.launch {
                    data.setEnabled(key, false)
                    state = data.load(mode).copy(removeTargetKey = null, toast = "已移除")
                }
            },
            onDismiss = { state = state.copy(removeTargetKey = null) },
            danger = true,
            dismissOnOutside = false,
        )
    }
}

@Composable
private fun EduSchoolRowView(
    row: EduSchoolRowUi,
    isImportMode: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SCHOOL_ROW_HEIGHT)
            .clickable(onClick = onClick)
            .padding(horizontal = Tokens.Dim.space5),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.name,
            style = Tokens.Type.body,
            color = if (row.enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )

        if (isImportMode) {
            // 选校模式行尾：启用行 = 状态点 +「需验证码」+ 箭头；已移除行 =「已移除」
            if (row.enabled) {
                if (row.needCaptcha) {
                    Box(
                        modifier = Modifier
                            .size(STATUS_DOT_SIZE)
                            .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                            .background(Tokens.Color.warning),
                    )
                    Spacer(Modifier.width(Tokens.Dim.space2))
                    Text(text = "需验证码", style = Tokens.Type.caption, color = Tokens.Color.warning)
                    Spacer(Modifier.width(Tokens.Dim.space2))
                }
                GlyphIcon(glyph = Glyph.ChevronRight, size = 16.dp, tint = Tokens.Color.iconSecondary, contentDescription = null)
            } else {
                Text(text = "已移除", style = Tokens.Type.caption, color = Tokens.Color.textDisabled)
            }
        } else {
            // 管理模式行尾：启用行「移除」（危险色）/ 已移除行「加入」（主色）
            Text(
                text = if (row.enabled) "移除" else "加入",
                style = Tokens.Type.caption,
                color = if (row.enabled) Tokens.Color.danger else Tokens.Color.primary,
                modifier = Modifier.padding(horizontal = Tokens.Dim.space3, vertical = Tokens.Dim.space2),
            )
        }
    }
}

private val SEARCH_HEIGHT = 44.dp
private val SEARCH_CLEAR_HIT = 24.dp
private val SCHOOL_ROW_HEIGHT = 56.dp
private val STATUS_DOT_SIZE = 6.dp
