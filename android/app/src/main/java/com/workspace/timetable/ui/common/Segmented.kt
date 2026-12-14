package com.workspace.timetable.ui.common

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Tokens
import kotlin.math.roundToInt

/**
 * 分段控件（05 §5.4）。
 *
 * 逐项依据 05 §5.4：
 * - 整条视觉高 32dp，热区外扩到 48dp（上下各 8dp 透明）；
 * - 整条圆角 8dp；内边距 2dp（内段高 28dp、内段圆角 6dp）；
 * - 段宽等宽；
 * - 段数限制：2 段起，默认上限 3，可按调用方放宽到 4（周期四档）或 5（频率五档）；
 * - **非法段数（少于 2 段或超过上限）→ 不渲染，回落到单选行**；
 * - 选中滑块：白色底 + 1dp 阴影，**绝对定位**，按「段宽 × 索引」平移，160ms 标准缓动；
 * - 选中文字 14/600 主文字色；未选中 14/400 次文字色；
 * - 文字降档：屏宽 <320dp、或段数 ≥3 时降到 12sp；
 * - 段内左右内边距：屏宽 <320dp 取 4dp；段数 ≥5 取 2dp；其余 6dp；
 * - 立即生效；禁用整条 40% 不透明。
 *
 * 两条「必须」（05 §5.4）：
 * 1. 选中滑块必须是**一个整体平移的块**，不得让各段自己变白（淡入淡出与跟手平移是两种操作语言）；
 * 2. 选中段必须有 **1dp 阴影**（白底压在 `--color-bg-subtle` 上几乎看不出浮起）。
 *
 * @param options 段文字。**少于 2 段时不渲染**（返回 null 语义，见 [SegmentedControlOrFallback]）。
 * @param selectedIndex 当前选中索引。
 * @param onSelect 选择回调。
 * @param maxSegments 段数上限，默认 3；周期四档传 4、频率五档传 5。
 * @param enabled 是否可用。
 */
@Composable
fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxSegments: Int = 3,
    enabled: Boolean = true,
) {
    // 非法段数 → 不渲染（05 §5.4）。调用点应改用单选行。
    if (options.size < 2 || options.size > maxSegments) return

    val metrics = rememberScreenMetrics()
    val narrow = metrics.widthTier.isNarrowPadding
    // 文字降档：屏宽 <320dp 或段数 ≥3 时 12sp
    val textStyle = if (narrow || options.size >= 3) Tokens.Type.caption else Tokens.Type.body
    val innerPadding = when {
        narrow -> 4.dp
        options.size >= 5 -> 2.dp
        else -> 6.dp
    }
    val trackHeight = 32.dp
    val innerHeight = 28.dp
    val trackRadius = RoundedCornerShape(Tokens.Dim.radiusSm)
    val innerRadius = RoundedCornerShape(6.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            // 禁用：整条 40% 不透明（05 §5.4），不是隐藏
            .then(if (enabled) Modifier else Modifier.alpha(0.4f)),
        contentAlignment = Alignment.Center,
    ) {
        // 段宽必须由**扣掉 2dp 内边距之后**的实测宽度算出来。
        //
        // 原来写的是 `BoxWithConstraints { val segmentWidth = maxWidth / options.size }`，
        // 而 `maxWidth` 是**含内边距**的外层宽。滑块又画在 `padding(2.dp)` 之内，
        // 于是滑块每段比格子宽 `4dp / 段数`，四段时宽约 1dp——边界上会看到滑块
        // 左右各探出一点、最后一格向右溢出。原项目用
        // `Box(...padding(2.dp).onSizeChanged { trackWidth = it.width })` 取的是
        // 内边距之后的值，段宽自然贴合。这里照做：`onSizeChanged` 记 `trackWidth`。
        val density = LocalDensity.current
        var trackWidth by remember { mutableStateOf(0) }
        val segWidthPx = if (trackWidth > 0) trackWidth.toFloat() / options.size else 0f

        // 滑块位移：段宽 × 索引，160ms 标准缓动（05 §5.4 必须·绝对定位平移）。
        val targetOffset = if (trackWidth > 0) trackWidth.toFloat() * selectedIndex / options.size else 0f
        val animatedOffset by animateFloatAsState(
            targetValue = targetOffset,
            animationSpec = tween(
                durationMillis = Tokens.Motion.durationFastMs, // 160ms，与原项目 durationFast 一致
                easing = Tokens.Motion.easeStandard,
            ),
            label = "segment-slider",
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .clip(trackRadius)
                .background(Tokens.Color.bgSubtle)
                .padding(2.dp)
                .onSizeChanged { trackWidth = it.width },
        ) {
            // ── 底层：滑块（绝对定位、随索引平移）────────────────────────
            // 原项目 L293「滑块在下层、文字在上层：滑块是背景，不能让 shadow 盖住文字」。
            if (segWidthPx > 0f) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(animatedOffset.roundToInt(), 0) }
                        .width(with(density) { segWidthPx.toDp() })
                        .fillMaxHeight()
                        // 选中段必须有 1dp 阴影（05 §5.4 必须二）：
                        // 白底压在 bgSubtle 上几乎看不出浮起。
                        .shadow(elevation = 1.dp, shape = innerRadius, clip = false)
                        // 滑块圆角 **6dp**，与轨道圆角（radiusSm=8dp）**不同**，不要统一
                        .clip(innerRadius)
                        .background(Tokens.Color.bgSurface),
                )
            }
            // ── 上层：文字（每段等宽、整段可点）──────────────────────────
            Row(Modifier.fillMaxSize()) {
                options.forEachIndexed { index, label ->
                    val selected = index == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .then(
                                if (enabled) {
                                    Modifier.clickable(role = Role.Tab) { onSelect(index) }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(horizontal = innerPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = textStyle,
                            color = if (selected) {
                                Tokens.Color.textPrimary
                            } else {
                                Tokens.Color.textSecondary
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            // 选中 600 / 未选中 400（05 §5.4）
                            fontWeight = if (selected) {
                                androidx.compose.ui.text.font.FontWeight.W600
                            } else {
                                androidx.compose.ui.text.font.FontWeight.W400
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * 分段控件 + 非法段数回落（05 §5.4「非法段数 → 不渲染，回落到单选行」）。
 *
 * 段数合法时渲染 [SegmentedControl]；不合法时渲染一组单选行，保证调用点不必自己判段数。
 *
 * @param fallbackContent 回落内容（通常是一串单选行）。
 */
@Composable
fun SegmentedControlOrFallback(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxSegments: Int = 3,
    enabled: Boolean = true,
    fallbackContent: @Composable () -> Unit,
) {
    if (options.size < 2 || options.size > maxSegments) {
        fallbackContent()
    } else {
        SegmentedControl(
            options = options,
            selectedIndex = selectedIndex,
            onSelect = onSelect,
            modifier = modifier,
            maxSegments = maxSegments,
            enabled = enabled,
        )
    }
}

/**
 * 单选行（05 §5.2）：圆点 20dp、未选中 1dp `--color-border` 描边、选中主色实心 + 6dp 反色白心；
 * 文字 12sp，选中主色、未选中主文本色、禁用禁用色；**整行可点**；立即生效；同组互斥。
 *
 * 分段控件段数非法时的回落形态用它（05 §5.4）。
 *
 * @param label 文字。
 * @param selected 是否选中。
 * @param onClick 点击。
 * @param enabled 是否可用。
 */
@Composable
fun RadioRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            .then(if (enabled) Modifier.clickable(role = Role.RadioButton, onClick = onClick) else Modifier)
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 圆点 20dp：未选中 1dp 描边；选中主色实心 + 6dp 反色白心
        Box(
            modifier = Modifier
                .width(20.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                .background(if (selected) Tokens.Color.primary else Tokens.Color.bgSurface)
                .then(
                    if (!selected) {
                        Modifier.border(
                            width = Tokens.Dim.borderWidth,
                            color = Tokens.Color.border,
                            shape = RoundedCornerShape(Tokens.Dim.radiusFull),
                        )
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .width(6.dp)
                        .height(6.dp)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                        .background(Tokens.Color.onAccent),
                )
            }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.width(Tokens.Dim.space3))
        Text(
            text = label,
            style = Tokens.Type.caption,
            color = when {
                !enabled -> Tokens.Color.textDisabled
                selected -> Tokens.Color.primary
                else -> Tokens.Color.textPrimary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 圆角描边便捷（避免各处重复写 shape 参数）。 */
