package com.workspace.timetable.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 分组卡 / 卡片容器（04 §4.4 / 05 §1.4、§1.9）。
 *
 * 依据 04 §9 第 8 条：**卡片默认不画阴影**，用 12dp 圆角 + 1dp `--color-divider` 描边表达边界，
 * 刻意不用 `--shadow-card`，避免描边与阴影形成双边界。
 *
 * 两种形态（04 §4.4）：
 * - [SectionCardStyle.Single]（单卡型）：卡片自身 16dp 四边内边距，内容自带内边距也 16dp；
 *   屏宽 <320dp 时内边距退到 12dp。
 * - [SectionCardStyle.Grouped]（组卡型）：卡片自身 **0** 内边距；每一行自带左右 16dp、上下 8dp，
 *   行间插 1dp 分割线且左右各缩进 16dp（05 §1.4「不得只缩进左侧」）。
 *
 * 空态（05 §1.9「卡片空态」）：卡片内 0 条时**保留卡片外壳**，内部一行 56dp 居中「暂无内容」，
 * 14sp `--color-text-tertiary`，不塌陷。用 [SectionCardEmpty] 表达。
 *
 * @param style 单卡型 / 组卡型。
 * @param title 卡片组标题（16/24/600，恒 1 行尾部截断）。`null` 表示无标题。
 * @param modifier 修饰符。
 * @param content 卡片内容。组卡型请用 [SectionRow] 逐行放入，或自行处理分割线。
 */
@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    style: SectionCardStyle = SectionCardStyle.Single,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val metrics = rememberScreenMetrics()
    val horizontal = if (metrics.widthTier.isNarrowPadding) 12.dp else Tokens.Dim.space5

    Column(modifier = modifier.fillMaxWidth()) {
        if (title != null) {
            Text(
                text = title,
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = horizontal, vertical = Tokens.Dim.space3),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // 12dp 圆角 + 1dp 描边，无阴影（04 §9 第 8 条）
                .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
                .background(Tokens.Color.bgSurface)
                .border(
                    width = Tokens.Dim.borderWidth,
                    color = Tokens.Color.divider,
                    shape = RoundedCornerShape(Tokens.Dim.radiusMd),
                )
                .then(
                    if (style == SectionCardStyle.Single) {
                        Modifier.padding(horizontal = horizontal, vertical = horizontal)
                    } else {
                        Modifier
                    },
                ),
            content = content,
        )
    }
}

/** 卡片形态（04 §4.4）。 */
enum class SectionCardStyle {
    /** 单卡型：卡片自身 16dp（窄屏 12dp）四边内边距。 */
    Single,

    /** 组卡型：卡片自身 0，每行自带左右 16dp、上下 8dp，行间 1dp 分割线。 */
    Grouped,
}

/**
 * 组卡型里的一行（05 §1.2 / §1.4）。
 *
 * 行高**必须用最小高表达**（05 §1.1「必须：行高用 `heightIn(min=)`」）——用固定高会在 1.3× 字号
 * 或长副说明时裁掉半行，且裁切位置随文案长度变化。
 *
 * 分割线：组内行间 1dp `--color-divider`，左右各缩进 16dp（窄屏 12dp）；
 * **不画在最后一行之后**（05 §1.4）——由调用方用 [showDivider] 控制。
 *
 * @param showDivider 是否在本行**上方**画分割线（第一行传 false）。
 * @param content 行内容。
 */
@Composable
fun SectionRow(
    modifier: Modifier = Modifier,
    showDivider: Boolean = false,
    dividerStartInset: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val metrics = rememberScreenMetrics()
    val inset = if (metrics.widthTier.isNarrowPadding) 12.dp else Tokens.Dim.space5
    Column(modifier = modifier.fillMaxWidth()) {
        if (showDivider) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.borderWidth)
                    .padding(start = if (dividerStartInset) inset else 0.dp)
                    .background(Tokens.Color.divider),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Tokens.Dim.listrowMin)
                .padding(horizontal = inset, vertical = Tokens.Dim.space3),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/**
 * 卡片空态（05 §1.9「卡片空态」）：卡片内 0 条时**保留卡片外壳**，内部一行 56dp 居中
 * 「暂无内容」，14sp `--color-text-tertiary`，**不塌陷**。
 *
 * 注意这是「卡片内 0 条」，与整页 0 条的 [EmptyState] 是两件事，不得互相顶替。
 */
@Composable
fun SectionCardEmpty(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "暂无内容",
            style = Tokens.Type.body,
            color = Tokens.Color.textTertiary,
        )
    }
}

/**
 * 列表行（05 §1.1–§1.3、§1.8）。
 *
 * 行高用**最小高**表达，档位按 05 §1.1：
 * - 单行 `--listrow-min` 56dp；
 * - 两行（带说明/带地点）`--listrow-height-2line` 72dp；
 * - 三行 `--listrow-height-3line` 84dp（**当前无消费点**，令牌保留但本组件不默认使用）；
 * - 大字号（fontScale ≥1.25）时单行 56→64、两行 72→88（05 §10.3）。
 *
 * 字号与颜色（05 §1.3，两条「必须」）：
 * - 副行用 `--color-text-tertiary`（三级色），**不得**用二级色——否则视线先落到时间而不是内容；
 * - 已完成条目的时间用**禁用色**而不是三级色——否则完成项反而比未完成项更清晰。
 *
 * 点行与点勾选框是两件事（05 §5.3「必须」）：本组件只管「点行进详情」，
 * 勾选框由 [TodoCheckbox] 单独提供，两者互不干扰。
 *
 * @param title 主行标题（14/20/400，1 行尾部截断）。
 * @param subtitle 副行（12/16/400，三级色，1 行尾部截断）。
 * @param trailing 行尾内容（时间、值、开关、箭头等）。
 * @param leading 行首内容（勾选框、色点、图标）。
 * @param onClick 点击进入详情。`null` 表示不可点。
 * @param onLongClick 长按（400ms，容差 ±50ms，05 §1.8）。`null` 表示无长按。
 * @param completed 已完成：标题三级色 + 删除线，副行时间用禁用色。
 * @param enabled 禁用：整组 40% 不透明 + 不响应点击（05 §0 约定 3：**不是**把颜色刷灰）。
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    completed: Boolean = false,
    enabled: Boolean = true,
    longTextAllowed: Boolean = false,
) {
    val metrics = rememberScreenMetrics()
    val twoLine = subtitle != null || longTextAllowed
    val minHeight = if (twoLine) {
        metrics.m.listRow2LineHeight(Tokens.Dim.listrowHeight2line)
    } else {
        metrics.m.listRowMinHeight(Tokens.Dim.listrowMin)
    }
    val inset = metrics.m.rowHorizontalPadding(Tokens.Dim.space5)
    val interaction = androidx.compose.runtime.remember { MutableInteractionSource() }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .then(
                if (onClick != null && enabled) {
                    Modifier
                        .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
                        .clickable(
                            interactionSource = interaction,
                            indication = androidx.compose.material3.ripple(
                                color = Tokens.Color.bgPressed,
                            ),
                            role = Role.Button,
                            onClick = onClick,
                        )
                } else {
                    Modifier
                },
            )
            .padding(horizontal = inset, vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(Tokens.Dim.space3))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = Tokens.Type.body,
                color = when {
                    !enabled -> Tokens.Color.textDisabled
                    completed -> Tokens.Color.textTertiary
                    else -> Tokens.Color.textPrimary
                },
                maxLines = if (longTextAllowed) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (completed) {
                    androidx.compose.ui.text.style.TextDecoration.LineThrough
                } else {
                    null
                },
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = Tokens.Type.caption,
                    // 已完成用禁用色，其余用三级色（05 §1.3 两条必须）
                    color = when {
                        !enabled || completed -> Tokens.Color.textDisabled
                        else -> Tokens.Color.textTertiary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(Tokens.Dim.space3))
            trailing()
        }
    }
}

/**
 * 值行 / 设置行（05 §2.1「设置项（标题 + 值）」、05 §1.3）。
 *
 * 左标题、右值，单行。标题 14sp/500 主色（05 §1.3「设置项标题」）；值 14sp/400 三级色。
 * 整行可点，右侧可带 `›`（跳页）或 `▾`（就地选择），**两者严格互斥**（05 §1.5）。
 *
 * 值文字截断：1 行；窄屏最多 4 字（04 §8.1）。
 *
 * @param title 设置项标题。
 * @param value 右侧当前值。`null` 表示无值（纯动作行）。
 * @param summary 值下方的说明（可选，两行，05 §1.3「设置行说明」）。
 * @param affordance 右侧指示：跳页箭头 / 就地选择 / 无。
 * @param onClick 整行点击。
 * @param enabled 禁用：整组 40% 且不响应。
 */
@Composable
fun ValueRow(
    title: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    summary: String? = null,
    affordance: RowAffordance = RowAffordance.Chevron,
    leadingIcon: Glyph? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val metrics = rememberScreenMetrics()
    val inset = metrics.m.rowHorizontalPadding(Tokens.Dim.space5)
    val minHeight = if (summary != null) {
        metrics.m.listRow2LineHeight(Tokens.Dim.listrowHeight2line)
    } else {
        metrics.m.listRowMinHeight(Tokens.Dim.listrowMin)
    }
    val maxValueChars = if (metrics.widthTier.isNarrowPadding) 4 else Int.MAX_VALUE

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .then(
                if (onClick != null && enabled) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = inset, vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            GlyphIcon(glyph = leadingIcon, size = Tokens.Dim.iconMd, contentDescription = null)
            Spacer(Modifier.width(Tokens.Dim.space5))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                // 设置项标题统一 500（04 §3.4 第 3 条：上游冲突取 500）
                style = Tokens.Type.bodyMedium,
                color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary != null) {
                Text(
                    text = summary,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (value != null) {
            Spacer(Modifier.width(Tokens.Dim.space3))
            Text(
                text = if (value.length > maxValueChars) value.take(maxValueChars) else value,
                style = Tokens.Type.body,
                color = Tokens.Color.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when (affordance) {
            RowAffordance.None -> Unit
            RowAffordance.Chevron -> {
                Spacer(Modifier.width(Tokens.Dim.space3))
                GlyphIcon(glyph = Glyph.ChevronRight, size = 16.dp, tint = Tokens.Color.iconSecondary, contentDescription = null)
            }
            RowAffordance.Disclosure -> {
                Spacer(Modifier.width(Tokens.Dim.space3))
                GlyphIcon(glyph = Glyph.ChevronDownSmall, tint = Tokens.Color.iconSecondary, contentDescription = null)
            }
            RowAffordance.TrailingContent -> Unit
        }
    }
}

/**
 * 行尾指示形态（05 §1.5 / §2.1）。
 *
 * `›`（跳页）与 `▾`（就地选择）**严格互斥**（05 §1.5 明写），不要同时出现。
 */
enum class RowAffordance {
    /** 无指示（纯展示或自带 trailing）。 */
    None,

    /** 跳页箭头 `›`，20dp（设置行 16dp）。 */
    Chevron,

    /** 就地选择 `▾`，12dp。 */
    Disclosure,

    /** 由调用方自己在 trailing 里放内容。 */
    TrailingContent,
}

/**
 * 开关行（05 §5.1 / 04 §4.3）。
 *
 * 尺寸（05 §5.1）：轨道 40×22dp 全圆角、圆点 18dp 距四周各 2dp、圆点行程 18dp、
 * 点击热区 48×48dp（轨道小于热区下限，**必须外扩**）。
 *
 * 状态：开态轨道 `--color-primary` 圆点在右；关态轨道 `--color-switch-off` 圆点在左。
 * **不是** `--color-divider`：混用会让关闭态开关像一条断掉的分割线（04 §1.1）。
 *
 * 切换动画：圆点位移 + 轨道色渐变同时 200ms（`--duration-check`），标准缓动，两者同时进行。
 *
 * 禁用：整组 40% 不透明、不响应点击、不产生动画；**只压一次**透明度，不得与父级叠加
 * （05 §11 第 12 条：压两次会变成 16%）。
 *
 * 是否立即生效：是，无保存按钮、无二次确认（05 §5.1）。
 *
 * @param checked 当前值。
 * @param onCheckedChange 切换回调。
 * @param title 行标题。
 * @param summary 说明副行。
 * @param enabled 是否可用。
 */
@Composable
fun SwitchRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin)
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space3)
            // 禁用只压整组 40%，不刷灰（05 §0 约定 3）
            .then(if (enabled) Modifier else Modifier.alpha(0.4f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary != null) {
                Text(
                    text = summary,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(Tokens.Dim.space3))
        WorkspaceSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

/**
 * 开关本体（05 §5.1）：轨道 40×22dp 全圆角、圆点 18dp、行程 18dp、热区 48dp。
 *
 * 用 `animateFloatAsState` 把圆点位移与轨道色放在**同一段 200ms 标准缓动**里，两者同时进行，
 * 不分两段（05 §5.1「切换动画」）。
 */
@Composable
fun WorkspaceSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val progress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = Tokens.Motion.durationCheckMs,
            easing = Tokens.Motion.easeStandard,
        ),
        label = "switch",
    )
    val trackColor = androidx.compose.ui.graphics.lerp(
        Tokens.Color.switchOff,
        Tokens.Color.primary,
        progress,
    )
    Box(
        modifier = modifier
            .size(width = Tokens.Dim.touchMin, height = Tokens.Dim.touchMin)
            .then(
                if (enabled) {
                    Modifier.clickable(role = Role.Switch) { onCheckedChange(!checked) }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                // 轨道 40×22dp（05 §5.1，令牌 Tokens.Dim.switchTrackWidth/Height）
                .size(width = Tokens.Dim.switchTrackWidth, height = Tokens.Dim.switchTrackHeight)
                .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                .background(trackColor),
        ) {
            Box(
                modifier = Modifier
                    // 圆点 18dp、距四周各 2dp、行程 18dp（05 §5.1）
                    .padding(
                        start = 2.dp + (Tokens.Dim.switchKnobSize * progress),
                        top = 2.dp,
                    )
                    .size(Tokens.Dim.switchKnobSize)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                    .background(Tokens.Color.bgSurface),
            )
        }
    }
}

/**
 * 胶囊选择按钮（05 §5.5 / 04 §4.6）。
 *
 * 关键四条（05 §5.5 的「必须」）：
 * 1. 高度**只有两档**：常态 32dp、系统字体 ≥1.3× 时 36dp；
 * 2. 圆角 **8dp 矩形圆角，不是全圆角**——刻意区分「胶囊按钮（可选值）」与「标签/指示条（状态）」；
 * 3. 未选中底用 `--color-bg-subtle`，**不得**用 `--color-bg-surface`（胶囊常坐在 surface 底的卡片里，
 *    用 surface 等于与父容器同色，边界完全消失）；
 * 4. 软选中用 1dp `--color-primary-soft-2` 描边，**不得**用实色主色描边（否则四个胶囊变成一排主色按钮）。
 *
 * 文字：单行尾部截断加「…」，不换行、不缩字号。
 *
 * @param label 按钮文字。
 * @param selected 是否选中。
 * @param onClick 点击回调。
 * @param style 实心选中 / 软选中 / 普通未选中。
 * @param enabled 是否可用。
 */
@Composable
fun Chip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ChipStyle = ChipStyle.Solid,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
) {
    val metrics = rememberScreenMetrics()
    val height = metrics.m.pillHeight(Tokens.Dim.pillHeight)
    val minWidth = metrics.m.pillMinWidth(Tokens.Dim.pillMinWidth)
    val radius = RoundedCornerShape(Tokens.Dim.radiusSm)

    val bg = when {
        !enabled -> Tokens.Color.bgSubtle
        !selected -> Tokens.Color.bgSubtle
        style == ChipStyle.Solid -> Tokens.Color.primary
        else -> Tokens.Color.primarySoft
    }
    val fg = when {
        !enabled -> Tokens.Color.textDisabled
        !selected -> Tokens.Color.textSecondary
        style == ChipStyle.Solid -> Tokens.Color.onAccent
        else -> Tokens.Color.primary
    }

    Row(
        modifier = modifier
            .heightIn(min = height)
            .then(if (minWidth != androidx.compose.ui.unit.Dp.Unspecified) Modifier.widthIn(min = minWidth) else Modifier)
            .clip(radius)
            .background(bg)
            .then(
                // 软选中：1dp 浅色描边（不得用实色主色）
                if (selected && style == ChipStyle.Soft && enabled) {
                    Modifier.border(Tokens.Dim.borderWidth, Tokens.Color.primarySoft2, radius)
                } else {
                    Modifier
                },
            )
            .then(
                if (enabled) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(Tokens.Dim.space1))
        }
        Text(
            text = label,
            style = Tokens.Type.body,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 胶囊选中形态（05 §5.5）。 */
enum class ChipStyle {
    /** 实心：底 `--color-primary`，字 `--color-on-accent`。 */
    Solid,

    /** 软选中：底 `--color-primary-soft` + 1dp `--color-primary-soft-2` 描边，字 `--color-primary`。 */
    Soft,
}

/**
 * 胶囊组（05 §5.5「排列：横向流式；屏宽 <320dp 时改为每行 2 枚、间距 4dp」）。
 *
 * 单选与多选**只差回调语义**，视觉一致：
 * - 单选：调用方在 [onSelect] 里把整组状态改成单一索引；
 * - 多选：调用方在 [onSelect] 里切换该索引。
 *
 * 本组件不持有状态（不做「内部记住谁被选中」），避免与页面状态出现两个真相源。
 *
 * @param options 选项文字。
 * @param selected 选中项索引集合（单选传单元素集合）。
 * @param onSelect 点击某项。
 * @param style 实心 / 软选中。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ChipGroup(
    options: List<String>,
    selected: Set<Int>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    style: ChipStyle = ChipStyle.Solid,
    enabled: Boolean = true,
) {
    val metrics = rememberScreenMetrics()
    val perRow = if (metrics.widthTier.isNarrowPadding) 2 else Int.MAX_VALUE
    val gap = if (metrics.widthTier.isNarrowPadding) 4.dp else Tokens.Dim.space3

    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalArrangement = Arrangement.spacedBy(gap),
        maxItemsInEachRow = perRow,
    ) {
        options.forEachIndexed { index, label ->
            Chip(
                label = label,
                selected = index in selected,
                onClick = { onSelect(index) },
                style = style,
                enabled = enabled,
            )
        }
    }
}
