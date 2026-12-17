package com.workspace.timetable.ui.screens.timetable.sheet

import androidx.compose.foundation.background
import androidx.compose.ui.draw.shadow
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import com.workspace.timetable.ui.screens.timetable.logic.CourseDetailLogic
import com.workspace.timetable.ui.screens.timetable.logic.WeekBits
import com.workspace.timetable.ui.screens.timetable.model.CourseBlock
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 课程详情浮层（12 号文档）。
 *
 * 结构（12 §2.2）：把手区 / 标题行 56dp / 内容区（滚动）/ 底栏操作区（固定）。
 * 最大高 = 屏高 × 0.88，内容不足时按内容高（12 §2.1）。
 *
 * **不进返回栈**：返回键先关它，由页面层的 handleBack() 分流（12 §3.3）。
 *
 * 页内私有实现：`ui/common` 目前没有 BottomSheet 外壳，按 D5 口径先页内实现并标注
 * 「待替换为 ui/common」。
 */
@Composable
internal fun CourseDetailSheet(
    block: CourseBlock,
    scope: CourseDetailLogic.Scope,
    semesterWeeks: Int,
    periodSchedule: List<com.workspace.timetable.ui.screens.timetable.logic.PeriodTime>,
    noteValue: String,
    noteDirty: Boolean,
    maxHeight: Dp,
    onScopeChange: (CourseDetailLogic.Scope) -> Unit,
    onNoteChange: (String) -> Unit,
    onNoteBlur: () -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            // ── D56：`heightIn(max)` + 内容自适应，不是 `height(固定值)` ──────────
            //
            // 原来这里是 `.height(maxHeight)`，把浮层**钉死**在 88% 屏高。
            // 实测（1080×2340）：原工程这个浮层的顶边在 y=1042（占下方 45%），
            // 新工程的顶边在 y=229（几乎顶到标题栏）——明明是同一个「四行信息 +
            // 备注 + 三个按钮」的内容，新工程却凭空多出一大片空白。
            //
            // 原因不在 `maxHeight` 的取值，而在 `height(...)` 这个动词：
            // 它给的是**确定高度**，内容再少也撑满；原工程 `WkBottomSheet` 的
            // `maxHeightRatio` 只是**上限**，实际高度按内容走。
            //
            // 本工程内部已有正确写法可参照：`TodoEditOverlays.SheetShell` 用的是
            // `.heightIn(max = Tokens.Dim.sheetMaxHeight)` + `verticalScroll`。
            // 这里改成同一口径，并把内容区的 `weight(1f)`（会吃掉剩余高度，
            // 同样会把浮层顶到最大）换成 `heightIn(max)` 内的自然高度。
            .heightIn(max = maxHeight)
            .background(
                Tokens.Color.bgSurface,
                RoundedCornerShape(
                    topStart = Tokens.Dim.radiusLg,
                    topEnd = Tokens.Dim.radiusLg,
                    bottomStart = 0.dp,
                    bottomEnd = 0.dp,
                ),
            ),
    ) {
        // ── 1 把手区：视觉宽取令牌 `sheetHandle`(32dp)、高 4dp 圆角条，热区 48dp 高（12 §2.2）──
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.touchMin),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(Tokens.Dim.sheetHandle)
                    .height(Tokens.Dim.space2)
                    .background(Tokens.Color.handle, RoundedCornerShape(Tokens.Dim.radiusFull)),
            )
        }

        // ── 2 标题行 56dp：标题「课程详情」16sp/600 + 右端 48×48 关闭按钮 ──
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(SHEET_TITLE_HEIGHT)
                .padding(start = Tokens.Dim.space5, end = Tokens.Dim.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = CourseDetailLogic.TEXT_SHEET_TITLE,
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(Tokens.Dim.touchMin)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                GlyphIcon(
                    glyph = Glyph.Close,
                    size = Tokens.Dim.iconMd,
                    tint = Tokens.Color.iconSecondary,
                    contentDescription = TEXT_CLOSE,
                )
            }
        }

        // ── 3 内容区（可滚动）──
        //
        // D56：原为 `.weight(1f)`。`weight` 在 Column 里的语义是「把剩余空间全给我」，
        // 于是哪怕只有四行信息也会被拉满，浮层跟着顶到最大高度 —— 这正是
        // 「新工程浮层几乎全屏、原工程只占下半屏」的第二个成因（第一个是外层
        // `.height(maxHeight)` 固定高度）。
        // 换成 `heightIn(max = …)` 内的自然高度：内容少就贴内容，内容多才滚动。
        Column(
            modifier = Modifier
                .heightIn(max = maxHeight)
                .verticalScroll(rememberScrollState())
                // 外壳左右 16dp + 内容再套 16dp = 正文距屏边 32dp（12 §2.2）
                .padding(horizontal = Tokens.Dim.space5),
        ) {
            DetailHeaderRow(
                block = block,
                scope = scope,
                onScopeChange = onScopeChange,
            )
            Spacer(Modifier.height(Tokens.Dim.space4))

            // 周次行（12 §2.3 第 3 行）
            InfoRow(
                label = CourseDetailLogic.LABEL_WEEK,
                value = WeekBits.describe(block.weekBits, semesterWeeks),
            )
            // 节次行（恒显示，不因缺字段消失）
            InfoRow(
                label = CourseDetailLogic.LABEL_PERIOD,
                value = CourseDetailLogic.periodText(
                    startPeriod = block.startPeriod,
                    endPeriod = block.endPeriod,
                    table = periodSchedule,
                ),
            )
            // 教室行：缺失或全空白时**整行不渲染**（12 §2.3 第 5 行）
            if (CourseDetailLogic.shouldShowRow(block.location)) {
                InfoRow(
                    label = CourseDetailLogic.LABEL_LOCATION,
                    value = block.location.orEmpty(),
                )
            }
            if (CourseDetailLogic.shouldShowRow(block.teacher)) {
                InfoRow(
                    label = CourseDetailLogic.LABEL_TEACHER,
                    value = block.teacher.orEmpty(),
                )
            }

            Spacer(Modifier.height(Tokens.Dim.space2))
            // 分割线：左右再各内缩 16dp（12 §2.3 第 7 行）
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Tokens.Dim.space5)
                    .height(1.dp)
                    .background(Tokens.Color.divider),
            )

            // 备注区（12 §2.3 第 8 行）：1~4 行，占位「备注（可不填）」，最多 200 字
            NoteField(
                value = noteValue,
                dirty = noteDirty,
                onChange = onNoteChange,
                onBlur = onNoteBlur,
            )

            // ── D57：这里原来还有「一条分隔线 + space6 空白」共两段 ────────────
            //
            // 删掉的理由：底栏操作区（下方第 4 段）自己**已经**带一条顶部分隔线，
            // 于是在这两条线之间凭空多出一块 24dp 的空白 —— 像素实测新工程浮层在
            // 备注行下方有一整片约 100px 的空白，原工程没有。
            // 原工程是「备注行 → 一条分隔线 → 按钮区」，只有一条线、没有额外留白。
            //
            // 去掉后内容区自然收高，浮层高度也更贴近原工程（实测顶边 975 → 更接近 1042）。
        }

        // ── 4 底栏操作区（固定不滚动）：编辑 + 复制 + 删除（12 §2.3 第 10 行）──
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = Tokens.Dim.space5, end = Tokens.Dim.space5)
                .padding(top = Tokens.Dim.space5, bottom = Tokens.Dim.space8),
        ) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Tokens.Color.divider),
            )
            Spacer(Modifier.height(Tokens.Dim.space5))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 「编辑」主按钮：高 44dp、圆角 8dp、主色实底、白字 14sp/500
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(EDIT_BUTTON_HEIGHT)
                        .background(
                            Tokens.Color.primary,
                            RoundedCornerShape(Tokens.Dim.radiusMd),
                        )
                        .clickable(onClick = onEdit),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = CourseDetailLogic.TEXT_EDIT,
                        style = Tokens.Type.bodyMedium,
                        color = Tokens.Color.onAccent,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(Tokens.Dim.space4))
                // 复制图标按钮 48dp 圆热区、24dp 图标
                //
                // D57：图标由 `Glyph.Dice` 改为 `Glyph.Copy`。原工程这里是「两张叠放的
                // 纸」（`WkCopy`），而 `Glyph.Dice` 是「圆角方框 + 两个点」的骰子 ——
                // 截图上看是个带点的方框，与原工程完全不是一个东西。
                RoundIconButton(
                    glyph = Glyph.Copy,
                    tint = Tokens.Color.icon,
                    description = CourseDetailLogic.TEXT_COPY,
                    onClick = onCopy,
                )
                Spacer(Modifier.width(Tokens.Dim.space4))
                // 删除图标按钮：危险色
                RoundIconButton(
                    glyph = Glyph.Trash,
                    tint = Tokens.Color.danger,
                    description = CourseDetailLogic.TEXT_DELETE,
                    onClick = onDelete,
                )
            }
        }
    }
}

/** 头部行（12 §2.3 第 1 行）：3×28dp 色条 + 课程名 20/28/600 + 右侧 152×32dp 分段控件。 */
@Composable
private fun DetailHeaderRow(
    block: CourseBlock,
    scope: CourseDetailLogic.Scope,
    onScopeChange: (CourseDetailLogic.Scope) -> Unit,
) {
    Row(verticalAlignment = Alignment.Top) {
        // 3dp 宽 × 28dp 高圆角色条（12 §2.3），颜色 = colorKey 对应色板实色
        Box(
            modifier = Modifier
                .width(Tokens.Dim.borderWidth * 3)
                .height(Tokens.Dim.iconLg)
                .background(
                    Tokens.Color.ofKey(block.colorKey),
                    RoundedCornerShape(Tokens.Dim.radiusFull),
                ),
        )
        Spacer(Modifier.width(Tokens.Dim.space3))
        Text(
            text = block.name,
            style = Tokens.Type.titleLg,
            color = Tokens.Color.textPrimary,
            // 最多 2 行，超出末尾截断（00 §8：中文中间截断不实现，按尾部截断）
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(Tokens.Dim.space3))
        ScopeSegment(
            scope = scope,
            onScopeChange = onScopeChange,
        )
    }
}

/**
 * 详情分段控件（12 §2.3：152dp 宽 × 32dp 高，选项固定「仅本周」「所有周」）。
 *
 * 单周课程时「仅本周」**仍可选可删**（00 §8 明确不实现「禁用」分支）。
 * 页内私有实现，待替换为 ui/common 的分段控件。
 */
@Composable
private fun ScopeSegment(
    scope: CourseDetailLogic.Scope,
    onScopeChange: (CourseDetailLogic.Scope) -> Unit,
) {
    Row(
        modifier = Modifier
            .width(SEGMENT_WIDTH)
            .height(SEGMENT_HEIGHT)
            .background(Tokens.Color.bgSubtle, RoundedCornerShape(Tokens.Dim.radiusMd)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScopeSegmentItem(
            text = CourseDetailLogic.TEXT_SCOPE_THIS_WEEK,
            selected = scope == CourseDetailLogic.Scope.THIS_WEEK,
            onClick = { onScopeChange(CourseDetailLogic.Scope.THIS_WEEK) },
            modifier = Modifier.weight(1f),
        )
        ScopeSegmentItem(
            text = CourseDetailLogic.TEXT_SCOPE_ALL_WEEKS,
            selected = scope == CourseDetailLogic.Scope.ALL_WEEKS,
            onClick = { onScopeChange(CourseDetailLogic.Scope.ALL_WEEKS) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ScopeSegmentItem(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(SEGMENT_INNER_HEIGHT)
            .padding(horizontal = 2.dp)
            // ── D57：选中态 = **白底 + 1dp 阴影**，不是浅蓝底 ──────────────────
            //
            // 原来这里用 `Tokens.Color.primarySoft`（浅蓝），像素实测与原工程不符：
            // 原工程分段控件的选中段是「白色浮起块压在 bgSubtle 轨道上」。
            //
            // 本工程 `ui/common/Segmented.kt` 的公共分段控件早就写对了，它的注释逐字写着：
            //   「选中段必须有 1dp 阴影（05 §5.4 必须二）：
            //     白底压在 bgSubtle 上几乎看不出浮起。」
            // 而本文件是**页内私有实现**（函数上方注释自己写着「待替换为 ui/common
            // 的分段控件」），当初照抄时漏了阴影、且把底色写成了 primarySoft。
            //
            // 这里与公共控件对齐：底色 `bgSurface` + `shadow(1.dp)` + 圆角 6dp，
            // 选中文字主文本色（下方 Text 已按 selected 取色，无需再改）。
            .shadow(
                elevation = if (selected) 1.dp else 0.dp,
                shape = RoundedCornerShape(SEGMENT_INNER_RADIUS),
                clip = false,
            )
            .background(
                if (selected) Tokens.Color.bgSurface else Tokens.Color.bgSubtle,
                RoundedCornerShape(SEGMENT_INNER_RADIUS),
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = Tokens.Type.caption,
            color = if (selected) Tokens.Color.primary else Tokens.Color.textSecondary,
            maxLines = 1,
        )
    }
}

/** 信息行（12 §2.3：标签 72dp 宽、上下各 4dp、值最多 2 行尾部截断）。 */
@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Tokens.Dim.space2),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = Tokens.Type.body,
            color = Tokens.Color.textTertiary,
            maxLines = 1,
            modifier = Modifier.width(LABEL_WIDTH),
        )
        Text(
            text = value,
            style = Tokens.Type.body,
            color = Tokens.Color.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * 备注输入（12 §2.3 第 8 行）：单行起、最多 4 行，空且未聚焦时显示
 * 「备注（可不填）」，最多 200 字，失焦即保存。
 *
 * 用 `BasicTextField` 而不是 Material `TextField`：后者的内边距、光标与下划线
 * 都自带一套硬编码尺寸，违反「尺寸只取自令牌」。这里只用令牌控制外观。
 *
 * TODO(ui/common): 待 ui/common 提供统一输入框后替换。
 */
@Composable
private fun NoteField(
    value: String,
    dirty: Boolean,
    onChange: (String) -> Unit,
    onBlur: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Tokens.Dim.space3, bottom = Tokens.Dim.space3),
        verticalAlignment = Alignment.Top,
    ) {        Box(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = NOTE_MIN_HEIGHT)
                // 失焦即保存（12 §3.1：备注只失焦保存）
                .onFocusChanged { if (!it.isFocused) onBlur() },
        ) {
            if (value.isEmpty()) {
                Text(
                    text = CourseDetailLogic.TEXT_NOTE_HINT,
                    style = Tokens.Type.body,
                    color = Tokens.Color.textTertiary,
                    maxLines = 1,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                textStyle = Tokens.Type.body.copy(color = Tokens.Color.textPrimary),
                cursorBrush = SolidColor(Tokens.Color.primary),
                maxLines = 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = NOTE_MIN_HEIGHT),
            )
        }
        // 未保存标记：只表达「有未落库改动」，不新增任何文案（12 §9.5）
        if (dirty) {
            Spacer(Modifier.width(Tokens.Dim.space2))
            Box(
                modifier = Modifier
                    .padding(top = Tokens.Dim.space2)
                    .size(6.dp)
                    .background(Tokens.Color.warning, RoundedCornerShape(Tokens.Dim.radiusFull)),
            )
        }
    }
}

/** 48dp 圆热区图标按钮（12 §2.3 第 10 行）。 */
@Composable
private fun RoundIconButton(
    glyph: Glyph,
    tint: androidx.compose.ui.graphics.Color,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(Tokens.Dim.touchMin)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(
            glyph = glyph,
            size = Tokens.Dim.iconMd,
            tint = tint,
            contentDescription = description,
        )
    }
}

/** 弹层标题行 56dp（04 §4.3，令牌 weekbarHeight 同为 56dp 档）。 */
// ═══ 12 号文档明确规定、但令牌表里没有单列的尺寸 ══════════════════════════
// 这些不是「我发明的数值」，而是 12 §2.2 / §2.3 / §2.4 逐条写死的尺寸。
// 集中放在文件底部并注明出处，便于审阅时逐条对照；若 eng-c-design 后续把它们
// 收进 Tokens.kt，只需改这几行。
/** 弹层标题行 56dp（12 §2.2 第 2 行）。 */
private val SHEET_TITLE_HEIGHT: Dp = 56.dp
/** 「编辑」主按钮高 44dp（12 §2.3 第 10 行）。 */
private val EDIT_BUTTON_HEIGHT: Dp = 44.dp
/** 详情分段控件宽 152dp（12 §2.3 第 1 行）。 */
private val SEGMENT_WIDTH: Dp = 152.dp
/** 详情分段控件高 32dp（12 §2.3 第 1 行）。 */
private val SEGMENT_HEIGHT: Dp = 32.dp
/** 分段控件内段高 28dp（04 §4.3「分段控件 32dp（内段 28dp）」）。 */
private val SEGMENT_INNER_HEIGHT: Dp = 28.dp

/** 分段控件内块圆角 6dp —— 与 `ui/common/Segmented.kt` 的 `innerRadius` 同值。 */
private val SEGMENT_INNER_RADIUS: Dp = 6.dp
/** 信息行标签宽 72dp（12 §2.3 第 3 行）。 */
private val LABEL_WIDTH: Dp = 72.dp

/** 备注输入最小高 = 单行正文 20dp + 上下各 4dp（12 §2.3 行高说明）。 */
private val NOTE_MIN_HEIGHT: Dp = 28.dp

private const val TEXT_CLOSE: String = "关闭"
