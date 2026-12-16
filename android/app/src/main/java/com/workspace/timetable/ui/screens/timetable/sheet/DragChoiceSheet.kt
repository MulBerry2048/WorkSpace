package com.workspace.timetable.ui.screens.timetable.sheet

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.workspace.timetable.domain.course.CourseDragLanding
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 拖拽调课的**两级决策弹层**（`F-04 §5` / `SM-01` P6~P13）。
 *
 * 顺序固定，不得跳级：
 * - 落点**有课** → 先问「覆盖 / 对调」，选完才出现「仅本周 / 所有周」；
 * - 落点**空位** → 跳过第一级，直接问「仅本周 / 所有周」。
 *
 * ## 为什么用底部弹层而不是居中对话框
 *
 * 05 §3.1：底部弹层用于**「选一个动作」**，居中对话框用于「是非问句的二次确认」。
 * 这里两级都是「从几个并列动作里选一个」，不是「你确定吗」，所以用弹层。
 *
 * ## 为什么第二级取消直接回原位、不返回第一级
 *
 * `SM-01` P14 明令如此。返回第一级会让用户在两屏之间来回跳，
 * 而他真正想做的往往是「算了不调了」——直接回原位少一次操作。
 */
@Composable
internal fun DragChoiceSheet(
    hit: CourseDragLanding.Hit,
    mode: CourseDragLanding.Mode?,
    onChooseMode: (CourseDragLanding.Mode) -> Unit,
    onChooseScope: (CourseDragLanding.Scope) -> Unit,
    onCancel: () -> Unit,
) {
    val occupied = (hit as? CourseDragLanding.Hit.Occupied)?.target
    // 落点有课且还没选方式 → 第一级；否则第二级
    val needsMode = occupied != null && mode == null
    val targetDay = when (hit) {
        is CourseDragLanding.Hit.Empty -> hit.dayOfWeek
        is CourseDragLanding.Hit.Occupied -> hit.target.dayOfWeek
        else -> 0
    }
    val targetStart = when (hit) {
        is CourseDragLanding.Hit.Empty -> hit.startPeriod
        is CourseDragLanding.Hit.Occupied -> hit.target.startPeriod
        else -> 0
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 遮罩：点外部 = 取消整个调课（12 §2.1「本页不传禁止点外部关闭」）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Tokens.Color.bgScrim)
                .clickable(onClick = onCancel),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Tokens.Color.bgSurface,
                    RoundedCornerShape(
                        topStart = Tokens.Dim.radiusLg,
                        topEnd = Tokens.Dim.radiusLg,
                    ),
                )
                .padding(top = Tokens.Dim.space2),
        ) {
            // 把手（视觉 32×4dp，热区 48dp；05 §3.7）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.touchMin)
                    .clickable(onClick = onCancel),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(Tokens.Dim.sheetHandle)
                        .height(Tokens.Dim.space2)
                        .background(Tokens.Color.handle, RoundedCornerShape(Tokens.Dim.radiusFull)),
                )
            }
            // 标题行
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(start = Tokens.Dim.space5, end = Tokens.Dim.space2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    // 非占用分支用疑问句（「是否调整到周三第 9 节？」），
                    // 与用户读到的语义一致；占用分支陈述事实「落点已有课程」。
                    text = if (needsMode) {
                        TEXT_OCCUPIED_TITLE
                    } else {
                        "是否调整到${slotLabel(targetDay, targetStart)}？"
                    },
                    style = Tokens.Type.title,
                    color = Tokens.Color.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(Tokens.Dim.touchMin)
                        .clickable(onClick = onCancel),
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(
                        glyph = Glyph.Close,
                        size = Tokens.Dim.iconMd,
                        tint = Tokens.Color.iconSecondary,
                        contentDescription = "取消调整",
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = Tokens.Dim.pagePadding)) {
                if (needsMode && occupied != null) {
                    Text(
                        text = "「${occupied.name}」已占用这个位置",
                        style = Tokens.Type.caption,
                        color = Tokens.Color.textTertiary,
                    )
                    Spacer(Modifier.height(Tokens.Dim.space4))
                    DragChoiceRow(
                        title = TEXT_COVER,
                        subtitle = "原来那门课从这一格移除，可撤销",
                        danger = true,
                        onClick = { onChooseMode(CourseDragLanding.Mode.COVER) },
                    )
                    DragChoiceRow(
                        title = TEXT_SWAP,
                        subtitle = "两门课交换位置，时长各自不变",
                        danger = false,
                        onClick = { onChooseMode(CourseDragLanding.Mode.SWAP) },
                    )
                } else {
                    // 第二级：作用范围。
                    //
                    // 文案必须把「其他周」写明确（原项目第 87 轮用户原话）：
                    // 写「这门课以后每周都在新位置」容易被读成「所有天、所有节次一起改」，
                    // 而真实语义是「所有周里这个时间点一起改」。
                    DragChoiceRow(
                        title = TEXT_THIS_WEEK,
                        subtitle = "只有这一周改到新位置，其他周不动",
                        danger = false,
                        onClick = { onChooseScope(CourseDragLanding.Scope.THIS_WEEK) },
                    )
                    DragChoiceRow(
                        title = TEXT_ALL_WEEKS,
                        subtitle = "其他周的${slotLabel(targetDay, targetStart)}也一起调整",
                        danger = false,
                        onClick = { onChooseScope(CourseDragLanding.Scope.ALL_WEEKS) },
                    )
                }
                Spacer(Modifier.height(Tokens.Dim.space4))
            }
            // 手势条让位
            Spacer(Modifier.height(Tokens.Dim.gestureInset))
        }
    }
}

/** 一行可点动作：标题 + 副标题 + 右箭头。 */
@Composable
private fun DragChoiceRow(
    title: String,
    subtitle: String,
    danger: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin)
            .clickable(onClick = onClick)
            .padding(vertical = Tokens.Dim.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = Tokens.Type.body,
                color = if (danger) Tokens.Color.danger else Tokens.Color.textPrimary,
            )
            Text(
                text = subtitle,
                style = Tokens.Type.captionXs,
                color = Tokens.Color.textTertiary,
            )
        }
        GlyphIcon(
            glyph = Glyph.ChevronRight,
            size = Tokens.Dim.iconSm,
            tint = Tokens.Color.iconSecondary,
        )
    }
}

/** 「周X第 N 节」/ 越界时回落到空串（不抛异常）。 */
private fun slotLabel(dayOfWeek: Int, startPeriod: Int): String {
    if (dayOfWeek !in 1..7 || startPeriod < 1) return "该位置"
    return "周${CourseDragLanding.weekChar(dayOfWeek)}第 $startPeriod 节"
}

// ── 文案常量（12 §5 / 原项目 UI 逐字）──
private const val TEXT_OCCUPIED_TITLE: String = "落点已有课程"
private const val TEXT_COVER: String = "覆盖"
private const val TEXT_SWAP: String = "对调"
private const val TEXT_THIS_WEEK: String = "只调这一天"
private const val TEXT_ALL_WEEKS: String = "调同时间的所有课"
