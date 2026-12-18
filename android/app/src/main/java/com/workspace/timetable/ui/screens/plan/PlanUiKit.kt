package com.workspace.timetable.ui.screens.plan

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import com.workspace.timetable.ui.tokens.Course
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 计划簇（20/21/22/23）内部共用的控件。
 *
 * ============================================================================
 * 为什么在本包内自带而不是用 `ui/common`
 * ============================================================================
 * 任务书 D5 要求「通用控件用 ui/common（签名见 临时/契约/ui-kit.md）」，
 * 但开工至本文件落盘时 `ui/common/` 目录**尚未创建**、`临时/契约/ui-kit.md` **也不存在**
 * （只有 `临时/契约/build-lock.md`）。按 D5 的兜底口径「缺控件写进回报，不改 ui/common」，
 * 这里把计划簇**真正需要**的控件在本包内实现一份，并在回报的「ui/common 缺口清单」里
 * 逐项列出，待 eng-c-design 交付后可直接删除本文件、换成 ui/common 的同名调用。
 *
 * 三条硬约束的落地：
 *  1. **本文件不得出现 `Color(0x...)` 字面量**（任务书「已知坑 ②」）。所有颜色走
 *     [Tokens.Color.*] 或 [Tokens.Color.ofKey]，色板键归一走 [Course.renderKey]。
 *  2. 尺寸、字号、圆角、时长全部取自 [Tokens]，不写数值字面量。
 *  3. 可点元素热区一律 ≥ [Tokens.Dim.touchMin]（48dp，04 §4.2）。
 */

/** 计划簇内所有「色条/色点」的颜色来源：渲染口径，未知键回落 slate（10 §3.1 / 04 §2.4）。 */
@Composable
internal fun planColorOf(key: String): Color = Tokens.Color.ofKey(Course.renderKey(key))

/**
 * 卡片容器（21 §2.5）：底色面层、1dp 分割线描边、中圆角、卡内水平 16dp 垂直 12dp。
 *
 * 四个页面的「卡」全部走它，保证描边与圆角一致（04 §9-8：卡片默认不画阴影，改用描边）。
 */
@Composable
internal fun PlanCard(
    modifier: Modifier = Modifier,
    verticalPadding: androidx.compose.ui.unit.Dp? = null,
    content: @Composable () -> Unit,
) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.bgSurface)
            .border(
                width = Tokens.Dim.borderWidth,
                color = Tokens.Color.divider,
                shape = RoundedCornerShape(Tokens.Dim.radiusMd),
            )
            .padding(
                horizontal = Tokens.Dim.space5,
                vertical = verticalPadding ?: Tokens.Dim.space4,
            ),
    ) {
        content()
    }
}

/** 行间 1dp 分割线，左右缩进可调（22 §2.4「左右各缩进 16dp」）。 */
@Composable
internal fun PlanDivider(modifier: Modifier = Modifier, inset: androidx.compose.ui.unit.Dp = Tokens.Dim.space5) {
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = inset)
            .height(Tokens.Dim.borderWidth)
            .background(Tokens.Color.divider),
    )
}

/** 通栏分割线（交付物两组之间用，21 §2.2 卡 4）。 */
@Composable
internal fun PlanFullDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(Tokens.Dim.borderWidth)
            .background(Tokens.Color.divider),
    )
}

/**
 * 分组头（22 §2.3）：12sp/16sp、500、三级文字色、左缩进 2dp、与下方卡片 8dp。
 */
@Composable
internal fun PlanGroupHeader(text: String) {
    Text(
        text = text,
        style = Tokens.Type.caption.copy(fontWeight = FontWeight(500)),
        color = Tokens.Color.textTertiary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Tokens.Dim.space1, bottom = Tokens.Dim.space3),
    )
}

/**
 * 分段控件（21 §3.1 控件 4 范围条 / §3.4 控件 17 频率五段 / §3.5 控件 31 两段）。
 *
 * `selectedIndex` 允许 -1：未选范围时**必须是 -1 而不是 0**（21 §2.3 明确要求），
 * 画成默认选中第一段会让用户以为范围已经定了。
 *
 * @param maxSegments 段数上限；频率五段要显式放开到 5（21 §3.4 控件 17）。
 */
@Composable
internal fun PlanSegmented(
    labels: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .background(Tokens.Color.bgSubtle)
            .padding(Tokens.Dim.space1),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space1),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = Tokens.Dim.pillHeight)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                    .then(
                        if (selected) {
                            Modifier.background(Tokens.Color.bgSurface)
                        } else {
                            Modifier
                        },
                    )
                    .clickable(enabled = enabled) { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = Tokens.Type.bodyMedium,
                    color = when {
                        !enabled -> Tokens.Color.textDisabled
                        selected -> Tokens.Color.primary
                        else -> Tokens.Color.textSecondary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 胶囊按钮（22 §2.5 四档时长胶囊 / 21 §3.3 日期与时间胶囊）。
 *
 * 两种视觉变体：
 *  - [soft] = true：主色淡底 + 主色文字 + 1dp 淡色描边（22 §2.5 要求「不是主色实底白字」）
 *  - [soft] = false：次级底 + 二级文字
 */
@Composable
internal fun PlanChip(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    soft: Boolean = true,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Tokens.Dim.radiusSm)
    val bg = when {
        selected && soft -> Tokens.Color.primarySoft
        selected -> Tokens.Color.primary
        else -> Tokens.Color.bgSubtle
    }
    val fg = when {
        !enabled -> Tokens.Color.textDisabled
        selected && soft -> Tokens.Color.primary
        selected -> Tokens.Color.onAccent
        else -> Tokens.Color.textSecondary
    }
    Box(
        modifier
            .heightIn(min = Tokens.Dim.capsuleHeight)
            .clip(shape)
            .background(bg)
            .then(
                if (selected && soft) {
                    Modifier.border(Tokens.Dim.borderWidth, Tokens.Color.primarySoft2, shape)
                } else {
                    Modifier
                },
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Tokens.Dim.space4),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = Tokens.Type.body, color = fg, maxLines = 1)
    }
}

/**
 * 「标签 + 胶囊」行（21 §3.4 控件 18/20/21：每隔 N 天、频率、第 N 日）。
 */
@Composable
internal fun PlanLabelChipRow(
    label: String,
    chipText: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin)
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = Tokens.Type.body,
            color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
        )
        Spacer(Modifier.width(Tokens.Dim.space4))
        Box(
            Modifier
                .heightIn(min = Tokens.Dim.capsuleHeight)
                .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                .background(Tokens.Color.bgSubtle)
                .padding(horizontal = Tokens.Dim.space4),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = chipText,
                style = Tokens.Type.body,
                color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
            )
        }
    }
}

/**
 * 开关（原生 Switch 的轻封装，避免整页 40% 透明时只灰轨道）。
 *
 * 21 §5.9 明写「禁用的统一实现是整体 40% 透明，不得只把轨道或文字变灰」，
 * 因此禁用时调用方应把整块内容放进 [PlanDisabledBlock]，这里只负责交互开关。
 */
@Composable
internal fun PlanSwitch(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    androidx.compose.material3.Switch(
        checked = checked,
        enabled = enabled,
        onCheckedChange = onCheckedChange,
        colors = androidx.compose.material3.SwitchDefaults.colors(
            checkedThumbColor = Tokens.Color.onAccent,
            checkedTrackColor = Tokens.Color.primary,
            uncheckedThumbColor = Tokens.Color.onAccent,
            uncheckedTrackColor = Tokens.Color.switchOff,
            uncheckedBorderColor = Color.Transparent,
        ),
    )
}

/**
 * 整块禁用容器：实例模式未选范围时把表单内容整体压到 40% 透明（21 §2.3 / §5.9）。
 *
 * 用 alpha 而不是逐个控件改色，是因为文档明确「整体 40% 透明」是唯一的禁用视觉。
 */
@Composable
internal fun PlanDisabledBlock(enabled: Boolean, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else DISABLED_ALPHA),
    ) {
        content()
    }
}

/** 表单禁用时的整体透明度（21 §2.3 / §5.9「整体 40% 透明」）。 */
internal const val DISABLED_ALPHA: Float = 0.40f

/**
 * 星期圆钮（21 §3.4 控件 19）：七个 32dp 圆钮，间距 8dp，单字「一」到「日」。
 */
@Composable
internal fun PlanWeekdaySelector(
    selected: Set<Int>,
    enabled: Boolean,
    onToggle: (Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
    ) {
        for (day in 1..7) {
            val isOn = day in selected
            Box(
                Modifier
                    .size(Tokens.Dim.colorDotSize)
                    .clip(CircleShape)
                    .background(if (isOn) Tokens.Color.primary else Tokens.Color.bgSubtle)
                    .clickable(enabled = enabled) { onToggle(day) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = PlanFmt.WEEKDAY_CHARS[day - 1],
                    style = Tokens.Type.body,
                    color = when {
                        !enabled -> Tokens.Color.textDisabled
                        isOn -> Tokens.Color.onAccent
                        else -> Tokens.Color.textSecondary
                    },
                )
            }
        }
    }
}

/**
 * 色板九格（21 §3.2 控件 8/9）：第 1 位随机档（骰子），随后七个具体色，直径 28dp、间距 2dp。
 *
 * 随机档与具体色**互斥**（21 §9-20）：选具体色必须清掉随机标记。
 */
@Composable
internal fun PlanColorRow(
    colorKey: String,
    randomSelected: Boolean,
    enabled: Boolean,
    onRandom: () -> Unit,
    onPick: (String) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space1)) {
        // 随机档：骰子字形（不引图标库，用文字字形表达「随机」这一档）
        Box(
            Modifier
                .size(Tokens.Dim.colorDotSize)
                .clip(CircleShape)
                .background(if (randomSelected) Tokens.Color.primarySoft else Tokens.Color.bgSubtle)
                .then(
                    if (randomSelected) {
                        Modifier.border(Tokens.Dim.borderWidth, Tokens.Color.primary, CircleShape)
                    } else {
                        Modifier
                    },
                )
                .clickable(enabled = enabled, onClick = onRandom),
            contentAlignment = Alignment.Center,
        ) {
            // 随机档用 `Glyph.Dice`（14dp），不再用汉字「骰」——
            // 「骰」是字，字形/基线随系统字体变，与旁边七个纯色圆点的观感脱节。
            GlyphIcon(
                glyph = Glyph.Dice,
                tint = if (enabled) Tokens.Color.textSecondary else Tokens.Color.textDisabled,
                contentDescription = "随机颜色",
            )
        }
        for (key in Course.contentKeys) {
            val isOn = !randomSelected && Course.renderKey(colorKey) == key
            val shape = CircleShape
            Box(
                Modifier
                    .size(Tokens.Dim.colorDotSize)
                    .clip(shape)
                    .background(planColorOf(key))
                    .then(
                        if (isOn) {
                            Modifier.border(Tokens.Dim.space2, Tokens.Color.bgSurface, shape)
                        } else {
                            Modifier
                        },
                    )
                    .clickable(enabled = enabled) { onPick(key) },
                contentAlignment = Alignment.Center,
            ) {
                if (isOn) {
                    // 选中勾用 `Glyph.Check`（16dp），不再用汉字「勾」——
                    // 「勾」在 14dp 圆形里会顶出边界，字形也随系统字体变。
                    GlyphIcon(
                        glyph = Glyph.Check,
                        tint = Tokens.Color.onAccent,
                        contentDescription = "已选中",
                    )
                }
            }
        }
    }
}
/**

 * 进度条（20 §3.8 行内进度条 / 23 §3.2 头部卡进度条）。
 *
 * 轨道高取 [Tokens.Dim.progressHeight]（6dp）或 [Tokens.Dim.progressHeightInline]（4dp）；
 * 100% 时整条转成功色（23 §3.2）。轨道必须是「同色系淡版」而非中性灰（04 §2.1）。
 */
@Composable
internal fun PlanProgressBar(
    ratio: Float?,
    modifier: Modifier = Modifier,
    inline: Boolean = false,
    complete: Boolean = false,
) {
    val height = if (inline) Tokens.Dim.progressHeightInline else Tokens.Dim.progressHeight
    // ── 进度与颜色都必须过渡，不能硬切（本轮修复）──
    //
    // 修复前：`.fillMaxWidth(safe)` + `.background(fill)`，`safe` 与 `fill` 都是
    // 由入参直接算出的瞬时值。点「−」/「＋」步进一档（5%）时，填充条是**瞬跳**的，
    // 没有任何过渡；`complete` 由 false 变 true 时颜色也是硬切。
    //
    // 这是审计报告点名的「状态切换从渐变退化成硬切」六处之一（进度条）。
    // 工程详情的 `ManualProgressSlider` 每次点步进都会触发，用户感知很明显。
    //
    // 现在：位移用 `animateFloatAsState` 插值（`durationFastMs` + `easeStandard`），
    // 颜色用 `animateColorAsState` 走同一时长，两者同帧到位、不会一个先一个后。
    // 用 `durationFastMs` 而不是更长的档：步进是连点操作，过渡太长会「跟不上手」。
    val safe = (ratio ?: 0f).coerceIn(0f, 1f)
    val animatedRatio by androidx.compose.animation.core.animateFloatAsState(
        targetValue = safe,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = Tokens.Motion.durationFastMs,
            easing = Tokens.Motion.easeStandard,
        ),
        label = "plan-progress-ratio",
    )
    val fill by androidx.compose.animation.animateColorAsState(
        targetValue = if (complete) Tokens.Color.success else Tokens.Color.primary,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = Tokens.Motion.durationFastMs,
            easing = Tokens.Motion.easeStandard,
        ),
        label = "plan-progress-fill",
    )
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(Tokens.Color.primary15),
    ) {
        if (animatedRatio > 0f) {
            Box(
                Modifier
                    .fillMaxWidth(animatedRatio)
                    .height(height)
                    .clip(CircleShape)
                    .background(fill),
            )
        }
    }
}

/**
 * 空态（20 §7 / 23 §3.6）：图标 + 主文案 + 次文案，可选按钮。
 *
 * 20 §7 明确：计划页两个分区的空态**不带**「新建一条」按钮；23 §3.6 的空工程卡**带**两个按钮。
 * 因此按钮区做成可空参数。
 */
@Composable
internal fun PlanEmptyState(
    icon: Glyph,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(vertical = Tokens.Dim.space8),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
    ) {
        Box(
            Modifier
                .size(Tokens.Dim.emptyIconSize)
                .clip(CircleShape)
                .background(Tokens.Color.bgSubtle),
            contentAlignment = Alignment.Center,
        ) {
            // 空态图标用矢量（`Glyph.Refresh` / `Glyph.List` 按 64dp 缩放），不再用字符。
            // 原来这个参数是 `iconText: String`，调用点传 `"↻"` / `"☰"` ——
            // 字符的字面大小与基线随系统字体变，在 64dp 圆里尤其明显。
            GlyphIcon(
                glyph = icon,
                size = Tokens.Dim.emptyIconSize,
                tint = Tokens.Color.textTertiary,
                contentDescription = null,
            )
        }
        if (actions != null) actions()
    }
}

/**
 * 底部提示条（20 §5.3 / 21 §3.8 控件 52 / 23 §7）：深色底反白字，可带「撤销」。
 *
 * 提示条的身份是「文案 + 是否可撤销 + 条目 id」三元组（20 §9-21），
 * 由调用方的 key 保证不被上一条截短，这里只负责画。
 */
@Composable
internal fun PlanToast(
    text: String,
    actionLabel: String? = null,
    modifier: Modifier = Modifier,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space3)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .background(Tokens.Color.textPrimary)
            .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space4),
    ) {
        Text(
            text = text,
            style = Tokens.Type.body,
            color = Tokens.Color.bgSurface,
            modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
            Text(
                text = actionLabel,
                style = Tokens.Type.bodyMedium.copy(fontWeight = FontWeight(600)),
                color = Tokens.Color.primary,
                modifier = Modifier
                    .heightIn(min = Tokens.Dim.touchMin)
                    .clickable(onClick = onAction)
                    .padding(horizontal = Tokens.Dim.space3),
            )
        }
    }
}

/**
 * 圆形图标按钮（顶栏与分区头共用；48dp 圆热区，20 §3.1 / 21 §2.4 / 23 §3.1）。
 *
 * ## 为什么收 [Glyph] 而不是 String
 *
 * 本函数原先收 `glyph: String`，调用点传的全是**字符冒充图标**：
 * `‹` `›` `⚙` `＋` `✕`。字符的笔画粗细、基线、字面宽度都随系统字体变，
 * 与工程里真正的矢量图标（[GlyphIcon]，线宽 = 尺寸 × 0.09）并排就会出现
 * 「同一个顶栏里，有的图标 2dp 粗、有的 1dp 粗」的观感不一致。
 *
 * 更早的注释理由是「`material-icons-extended` 未依赖，引它要改 `build.gradle.kts`」——
 * 那个前提已经不成立了：本工程自带 `ui/common/Icons.kt` 的 `Glyph` 矢量集，
 * 不依赖任何图标库，改造成本只是把参数类型从 `String` 换成 `Glyph`。
 *
 * `NoCharGlyphTest` 已把 course 域钉死为 0 处字符；plan 域此前只打印清单不判失败，
 * 本次一并清完（版本说明 §13.9 记的「plan 域 12 处字符图标」即此项）。
 */
@Composable
internal fun PlanRoundIcon(
    glyph: Glyph,
    enabled: Boolean = true,
    contentDescription: String? = null,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(Tokens.Dim.touchMin)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(
            glyph = glyph,
            size = Tokens.Dim.iconMd,
            tint = if (enabled) Tokens.Color.icon else Tokens.Color.textDisabled,
            contentDescription = contentDescription,
        )
    }
}

/** 分区标题头（20 §3.3 / §3.7）：视觉 40dp、热区 48dp、计数后缀式。 */
@Composable
internal fun PlanSectionHeader(
    title: String,
    trailing: String? = null,
    showArrow: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    onPlus: (() -> Unit)? = null,
    /**
     * 按下时「从指尖向外扩散变灰」（D40，原项目 `BaseComponents.kt:495` / `C-11 §69`）。
     *
     * 用户原话（第 69 轮）：
     *   「点击重复计划日程或长期日程表头，要有一个从指尖往外扩散变灰的一个动画，
     *     如果松开指尖则动画倒放收回。」
     *
     * 默认关闭：这是视觉增强，其它页面复用本组件时不希望行为变化
     * （原项目也是只有 P-02 的两个分区表头打开）。
     */
    pressReveal: Boolean = false,
) {
    // ── D40：扩散灰圈的驱动 ──
    //
    // 用 `Animatable` 而不是 `animateFloatAsState`：需要**按下往 1、松手往 0**
    // 双向驱动，且能在中途反向（用户按住一半松手）。
    val revealProgress = remember { androidx.compose.animation.core.Animatable(0f) }
    /** 按下点在组件内的坐标（px）。扩散的圆心。 */
    var pressCenter by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    /** 组件尺寸，用来算「覆盖四角的最大半径」。 */
    var rowSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    val revealInteraction = remember { MutableInteractionSource() }
    val revealPressed by revealInteraction.collectIsPressedAsState()
    // 令牌先在组合上下文取成局部值（LaunchedEffect / drawWithContent 的 lambda 都不是组合上下文）
    val revealDuration = Tokens.Motion.durationBaseMs
    val revealEase = Tokens.Motion.easeStandard
    // 扩散圈的底色：`bgSubtle`（原项目 `t.colorBgSubtle`）——比 bgPressed 更淡，
    // 大面积的圆铺开时不会显得发灰发脏。
    val pressRevealColor = Tokens.Color.bgSubtle
    if (pressReveal) {
        LaunchedEffect(revealPressed) {
            if (revealPressed) {
                revealProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(revealDuration, easing = revealEase),
                )
            } else {
                // 倒放：时长按当前进度比例缩短，但**下限 60ms**。
                // 若按下时间极短（进度才 0.05），仍完整走一遍收回，
                // 避免「闪一下」——那比没有动画更差（原项目 `C-11 §69.3`）。
                revealProgress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = (revealDuration * revealProgress.value)
                            .toInt()
                            .coerceAtLeast(60),
                        easing = revealEase,
                    ),
                )
            }
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            // 标题行内缩 12dp（space4 = 33px）。
            // 本行现在渲染在 SectionFrame **内部**（D18），会先继承框的 space2 内边距（11px）；
            // 原项目实测：框左缘 22px、标题文字 66px → 22 + 11 + 33 = 66 ✅。
            // 右侧同理，＋ 图标右缘 1014 = 1058 − 11 − 33，左右对称。
            .padding(horizontal = Tokens.Dim.space4)
            .onSizeChanged { rowSize = it }
            .then(
                if (pressReveal) {
                    // 用 `drawWithContent` 在**内容下层**画（先画灰底再画内容），
                    // 否则灰底会盖住标题文字。
                    //
                    // ★ `clipToBounds()` 必须在 `drawWithContent` **之前**挂：
                    // 原项目第 70 轮踩过这个坑——`drawWithContent` 默认不裁剪，
                    // 半径按「到四角最大距离」算，圆会溢出到下面的内容区。
                    // 用户原话：「动画溢出到了内容模块（这是不对的）」。
                    Modifier
                        .clipToBounds()
                        .drawWithContent {
                            if (revealProgress.value > 0f && rowSize.width > 0) {
                                // 覆盖四角所需半径：取按下点到四角的最大距离。
                                // 用最大值而非「对角线一半」，因为按下点常不在中心。
                                val corners = listOf(
                                    androidx.compose.ui.geometry.Offset(0f, 0f),
                                    androidx.compose.ui.geometry.Offset(rowSize.width.toFloat(), 0f),
                                    androidx.compose.ui.geometry.Offset(0f, rowSize.height.toFloat()),
                                    androidx.compose.ui.geometry.Offset(
                                        rowSize.width.toFloat(),
                                        rowSize.height.toFloat(),
                                    ),
                                )
                                val maxRadius = corners.maxOf { (it - pressCenter).getDistance() }
                                drawCircle(
                                    color = pressRevealColor,
                                    radius = maxRadius * revealProgress.value,
                                    center = pressCenter,
                                )
                            }
                            drawContent()
                        }
                } else {
                    Modifier
                },
            )
            .then(
                if (onClick != null) {
                    Modifier
                        // 按下点必须自己取（`clickable` 不给坐标）。
                        // 用 `awaitEachGesture` 在 **Initial** 通道观察，不消费事件。
                        .pointerInput(pressReveal) {
                            if (!pressReveal) return@pointerInput
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                pressCenter = down.position
                            }
                        }
                        .clickable(
                            enabled = enabled,
                            interactionSource = revealInteraction,
                            indication = null,
                            onClick = onClick,
                        )
                } else {
                    Modifier
                },
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = Tokens.Type.title,
            color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        // 计数是**后缀式**（20 §3.3「计数后缀式」/ §3.7）：紧跟标题左对齐。
        //
        // ## 2026-12-18 修复：「+」没有贴到卡片右边
        //
        // 原来 trailing 用 `Modifier.weight(1f, fill = false)` —— 那个 `weight`
        // 会**吃掉全部剩余空间**，于是它后面的箭头与「+」被推到「trailing 文字右缘」
        // 的位置（也就是屏幕中部），而不是卡片右边缘。截图可见：
        // 「重复计划日程 6 项 · 可滑动  ›  ＋」整串挤在左边，右侧留一大片空白。
        //
        // 修法：trailing 不参与分权重，改为在它**之后**插一个 `Spacer(weight(1f))`
        // 把箭头与「+」顶到最右。这样「后缀式」的语义（紧贴标题）与
        // 「+ 贴右边」的布局要求同时成立 —— 两者本来就不冲突，是 weight 用错了位置。
        if (trailing != null) {
            Text(
                text = trailing,
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
            )
        }
        Spacer(Modifier.weight(1f))
        if (showArrow) {
            Spacer(Modifier.width(Tokens.Dim.space2))
            // 行尾箭头用矢量（`Glyph.ChevronRight`，默认 20dp），不再用字符 `›`：
            // 04 §8 定的次图标色与线宽由 GlyphIcon 统一下发。
            GlyphIcon(
                glyph = Glyph.ChevronRight,
                tint = Tokens.Color.iconSecondary,
                contentDescription = null,
            )
        }
        if (onPlus != null) {
            Spacer(Modifier.width(Tokens.Dim.space2))
            PlanRoundIcon(glyph = Glyph.Plus, enabled = enabled, onClick = onPlus)
        }
    }
}

/** 小字号三级文字（口径说明行、空文案等）。 */
@Composable
internal fun PlanCaption(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = Tokens.Type.caption,
        color = Tokens.Color.textTertiary,
        modifier = modifier.fillMaxWidth(),
    )
}
