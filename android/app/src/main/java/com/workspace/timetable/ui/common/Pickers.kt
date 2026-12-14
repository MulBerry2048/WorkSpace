package com.workspace.timetable.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Course
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 色点选择器（05 §4.4 / 04 §2.4）。
 *
 * 逐项依据 05 §4.4：
 * - 色点直径 `--color-dot-size` 28dp，圆形；
 * - 色点数量：课程编辑 = **随机档 1 枚 + 7 个色点**（蓝红橙紫绿青粉）；计划编辑同上；
 *   课表设置「背景色」= 8 个色点（上述 7 个 + 灰）；
 * - 色点间距：课程编辑 8dp（窄屏 6dp）、计划编辑 2dp、课表设置 8dp；
 * - 随机档外观：底色 `--color-bg-subtle`，中间 14dp 骰子图标；选中 2dp 主色描边，未选中 1dp `--color-border` 描边；
 * - **随机档位置：第一枚**（它是新建默认值，放最后等于把默认项藏起来）；
 * - 选中环三种形态：课程编辑 = 2dp 白描边 + 12dp 白勾；计划编辑 = 2dp 底色描边 + 4dp 主色外环 + 12dp 白勾；
 *   课表设置背景色 = 2dp 底色描边（内缩外环效果）；
 * - **8 色点一行平铺不换行、不横向滚动**（换行会让「颜色」这一行变两行高，与相邻卡片高度不一致）。
 *
 * 05 §4.4 两条「必须」：
 * 1. **随机档与具体色点的选中态互斥**（两份高亮同时亮着，用户不知道最后会存哪个颜色）；
 * 2. **8 色点一行平铺不换行**。
 *
 * 与 04 §2.4 的关系：灰（`slate`）是**完成态专用色**，课程/计划/工程的颜色选择器里**没有灰点**。
 * 只有课表设置「背景色」才用 8 色。
 *
 * @param selectedKey 当前选中键。`null` 表示选中「随机」档。
 * @param onSelect 选择回调。`null` = 选了随机档。
 * @param includeRandom 是否显示随机档（默认显示，且固定在第一位）。
 * @param includeSlate 是否允许选灰（只有课表设置背景色传 true）。
 * @param gap 色点间距。课程编辑 8dp（窄屏 6）、计划编辑 2dp、课表设置 8dp。
 * @param ring 选中环形态。
 */
@Composable
fun ColorDotPicker(
    selectedKey: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    includeRandom: Boolean = true,
    includeSlate: Boolean = false,
    gap: androidx.compose.ui.unit.Dp? = null,
    ring: ColorDotRing = ColorDotRing.Course,
    enabled: Boolean = true,
) {
    val metrics = rememberScreenMetrics()
    val dotGap = gap ?: if (metrics.widthTier.isNarrowPadding) 6.dp else Tokens.Dim.colorDotGap
    // 7 个内容色（无灰）；课表设置背景色时才加灰
    val keys = if (includeSlate) Course.allKeys else Course.contentKeys

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(dotGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (includeRandom) {
            RandomDot(
                selected = selectedKey == null,
                onClick = { onSelect(null) },
                ring = ring,
                enabled = enabled,
            )
        }
        keys.forEach { key ->
            // 随机档与具体色点互斥：selectedKey 非 null 时才算这个色点选中
            ColorDot(
                color = Tokens.Color.ofKey(key),
                selected = selectedKey != null && Course.renderKey(selectedKey) == key,
                onClick = { onSelect(key) },
                ring = ring,
                enabled = enabled,
            )
        }
    }
}

/** 色点选中环三种形态（05 §4.4 明确分了三档，不得混用）。 */
enum class ColorDotRing {
    /** 课程编辑：2dp 白描边 + 12dp 白勾。 */
    Course,

    /** 计划编辑：2dp 底色描边 + 4dp 主色外环 + 12dp 白勾。 */
    Plan,

    /** 课表设置背景色：2dp 底色描边（内缩外环效果），无勾。 */
    Background,
}

/**
 * 单个色点（28dp 圆）。
 *
 * 选中环按 [ColorDotRing] 三档分别实现，因为三种调用点的视觉验收口径不同。
 */
@Composable
private fun ColorDot(
    color: androidx.compose.ui.graphics.Color,
    selected: Boolean,
    onClick: () -> Unit,
    ring: ColorDotRing,
    enabled: Boolean,
) {
    Box(
        modifier = Modifier
            // 28dp 圆（04 §1.2 colorDotSize）
            .size(Tokens.Dim.colorDotSize)
            .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
            .background(color)
            .then(
                when {
                    !selected -> Modifier
                    // 课程编辑：2dp 白描边
                    ring == ColorDotRing.Course -> Modifier.border(
                        width = 2.dp,
                        color = Course.inkWhite,
                        shape = RoundedCornerShape(Tokens.Dim.radiusFull),
                    )
                    // 计划编辑：2dp 底色描边 + 4dp 主色外环（外环用外层 Box 的 padding 表达）
                    ring == ColorDotRing.Plan -> Modifier.border(
                        width = 2.dp,
                        color = Tokens.Color.bgSurface,
                        shape = RoundedCornerShape(Tokens.Dim.radiusFull),
                    )
                    // 课表设置：2dp 底色描边（内缩外环）
                    else -> Modifier.border(
                        width = 2.dp,
                        color = Tokens.Color.bgSurface,
                        shape = RoundedCornerShape(Tokens.Dim.radiusFull),
                    )
                },
            )
            .then(
                if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // 计划编辑的 4dp 主色外环：用比色点略大的描边圆表达
        if (selected && ring == ColorDotRing.Plan) {
            Box(
                modifier = Modifier
                    .size(Tokens.Dim.colorDotSize)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                    .border(
                        width = 4.dp,
                        color = Tokens.Color.primary.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(Tokens.Dim.radiusFull),
                    ),
            )
        }
        // 勾：课程与计划两档有，背景色档没有（05 §4.4）
        if (selected && ring != ColorDotRing.Background) {
            GlyphIcon(
                glyph = Glyph.Check,
                // 12dp 白勾
                size = 12.dp,
                tint = Course.inkWhite,
                contentDescription = null,
            )
        }
    }
}

/**
 * 随机档（05 §4.4）：底色 `--color-bg-subtle`，中间 14dp 骰子；选中 2dp 主色描边，未选中 1dp `--color-border`。
 *
 * **固定在第一位**（它是新建默认值，放最后等于把默认项藏起来）。
 */
@Composable
private fun RandomDot(
    selected: Boolean,
    onClick: () -> Unit,
    ring: ColorDotRing,
    enabled: Boolean,
) {
    Box(
        modifier = Modifier
            .size(Tokens.Dim.colorDotSize)
            .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
            .background(Tokens.Color.bgSubtle)
            .border(
                width = if (selected) 2.dp else Tokens.Dim.borderWidth,
                color = if (selected) Tokens.Color.primary else Tokens.Color.border,
                shape = RoundedCornerShape(Tokens.Dim.radiusFull),
            )
            .then(
                if (enabled) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        // 中间 14dp 骰子
        GlyphIcon(
            glyph = Glyph.Dice,
            size = 14.dp,
            tint = Tokens.Color.textTertiary,
            contentDescription = null,
        )
    }
}

/**
 * 周次多选网格（05 §4.5「A. 课程编辑里的周次多选网格」）。
 *
 * 逐项依据 05 §4.5-A：
 * - 结构：行首「周次」标签 + 右侧摘要；下方 **7 列网格**，按学期周数逐行铺；
 * - 格尺寸：高 36dp、圆角 4dp、列间距 4dp；**末行不足 7 个补空位保持列宽对齐**；
 * - 选中格：主色实心底 + `--color-on-accent` 字，12sp，**半粗**；
 * - 未选中格：`--color-bg-subtle` 底 + `--color-text-secondary` 字，12sp；
 * - 摘要文案：连续区间写「第 1-19 周」，离散写「第 1,3,5 周」；14sp 等宽数字；
 * - 摘要错误态：有错误时摘要转 12sp `--color-danger` 并改用普通字体（**去掉等宽**）；
 * - 快捷入口：「全选」「清空」，12sp 主色，位于网格下方左侧，两者间距 8dp；
 * - 错误位置：网格下方同行的**右侧**，12sp `--color-danger`，文案「请至少选择一周」；
 * - 可选范围：1 ~ 该课表学期周数（上限 30）。
 *
 * 05 §4.5 硬规则：**周次用「周次集合」表达，不得用「起始周 + 结束周 + 单双周」反算**。
 * 因此本组件的入参就是 `Set<Int>`，不留任何区间表达的口子。
 *
 * 05 §4.6：**不提供单双周独立选择器**。要「只上单周」就逐格勾奇数周（本组件不提供「一键奇数周」按钮，
 * 因为源码未提供，00 §8 也把它列为不实现）。
 *
 * @param selected 已选周次集合（1 起）。**空集合是合法状态**，由 [error] 表达错误。
 * @param onToggle 切换某一周。
 * @param totalWeeks 学期总周数（上限 30，越界夹取）。
 * @param error 错误文案（如「请至少选择一周」）。`null` 表示无错误。
 * @param onSelectAll 全选。
 * @param onClear 清空。
 */
@Composable
fun WeekGridPicker(
    selected: Set<Int>,
    onToggle: (Int) -> Unit,
    totalWeeks: Int,
    modifier: Modifier = Modifier,
    error: String? = null,
    onSelectAll: (() -> Unit)? = null,
    onClear: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    // 可选范围 1 ~ 学期周数，上限 30（05 §4.5-A）
    val weeks = totalWeeks.coerceIn(1, 30)
    val columns = 7
    val rows = (weeks + columns - 1) / columns

    Column(modifier = modifier.fillMaxWidth()) {
        // 行首标签 + 右侧摘要
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "周次",
                style = Tokens.Type.body,
                color = Tokens.Color.textSecondary,
                modifier = Modifier.weight(1f),
            )
            if (error != null) {
                // 错误态：12sp 危险色，去掉等宽（05 §4.5-A）
                Text(
                    text = error,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.danger,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                // 摘要：14sp 等宽数字（05 §4.5-A）
                Text(
                    text = weekSummary(selected),
                    style = Tokens.Type.tabular(Tokens.Type.body),
                    color = Tokens.Color.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(Tokens.Dim.space3))

        // 7 列网格，末行补空位保持列宽对齐
        for (row in 0 until rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (col in 0 until columns) {
                    val week = row * columns + col + 1
                    if (week <= weeks) {
                        val isSelected = week in selected
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                // 格高 36dp、圆角 4dp（05 §4.5-A）
                                .height(36.dp)
                                .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                                .background(
                                    if (isSelected) Tokens.Color.primary else Tokens.Color.bgSubtle,
                                )
                                .then(
                                    if (enabled) {
                                        Modifier.clickable(role = Role.Checkbox) { onToggle(week) }
                                    } else {
                                        Modifier
                                    },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = week.toString(),
                                style = Tokens.Type.caption,
                                color = if (isSelected) {
                                    Tokens.Color.onAccent
                                } else {
                                    Tokens.Color.textSecondary
                                },
                                // 选中半粗（05 §4.5-A）
                                fontWeight = if (isSelected) {
                                    androidx.compose.ui.text.font.FontWeight.W600
                                } else {
                                    androidx.compose.ui.text.font.FontWeight.W400
                                },
                                textAlign = TextAlign.Center,
                            )
                        }
                    } else {
                        // 末行补空位：占位保证列宽对齐
                        Spacer(Modifier.weight(1f).height(36.dp))
                    }
                }
            }
            if (row < rows - 1) Spacer(Modifier.height(4.dp))
        }

        // 快捷入口：全选 / 清空，12sp 主色，左侧，间距 8dp（05 §4.5-A）
        if (onSelectAll != null || onClear != null) {
            Spacer(Modifier.height(Tokens.Dim.space3))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onSelectAll != null) {
                    Text(
                        text = "全选",
                        style = Tokens.Type.caption,
                        color = Tokens.Color.primary,
                        modifier = Modifier.clickable(role = Role.Button, onClick = onSelectAll),
                    )
                }
                if (onClear != null) {
                    Text(
                        text = "清空",
                        style = Tokens.Type.caption,
                        color = Tokens.Color.primary,
                        modifier = Modifier.clickable(role = Role.Button, onClick = onClear),
                    )
                }
            }
        }
    }
}

/**
 * 周次摘要文案（05 §4.5-A）：
 * 连续区间写「第 1-19 周」，离散写「第 1,3,5 周」。
 *
 * 这是**唯一**允许把集合渲染成区间的地方——只做展示，不回写数据。
 * （05 §4.5 的核心禁令是「不得用区间反算集合」，展示时压缩成区间是合规的。）
 *
 * @param weeks 周次集合（1 起）。
 */
fun weekSummary(weeks: Set<Int>): String {
    if (weeks.isEmpty()) return "未选择"
    val sorted = weeks.sorted()
    // 判断是否连续：= 首尾之间没有断口
    val contiguous = sorted.last() - sorted.first() + 1 == sorted.size
    return if (contiguous) {
        if (sorted.size == 1) "第 ${sorted.first()} 周" else "第 ${sorted.first()}-${sorted.last()} 周"
    } else {
        "第 ${sorted.joinToString(",")} 周"
    }
}
