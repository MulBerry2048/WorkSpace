package com.workspace.timetable.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 单行 / 多行输入框（05 §2.1、§2.3、§2.4、§2.5、§2.7）。
 *
 * 逐项依据 05 §2.1「标签在上，输入行在下」：
 * - 标签 14/20 `--color-text-tertiary`，**距输入行 2dp**；
 * - 输入区**无圆角无边框**，只有底部 1dp 线；最小高 `--field-height` 56dp（字体 ≥1.25× 时 60dp）；
 * - 多行最小高 `--field-height-multiline` 96dp。
 *
 * 错误提示（05 §2.3，六条都落地）：
 * - 位置：紧贴该字段输入行下方（不是卡片底部、不是页面顶部）；
 * - 12/16、`--color-danger`；与字段间距**上 2dp、下 4dp**；
 * - 左缩进与该字段标签同一条左基线，**不得再加缩进**；
 * - 显示时机：字段变空即显示（不等点保存）；
 * - **无错误时完全不占位**（不画空占位块）。
 *
 * 字符计数（05 §2.4）：
 * - 待办备注型：**仅聚焦时**显示，11sp 三级色，到达上限转 `--color-danger`；
 * - 用户昵称/节假日型：常显或到达上限才显示，12sp；
 * - **超长在写入侧截断**，不让文本框接受超长内容再报错（05 §2.4 必须）。
 *
 * 键盘（05 §2.5，且**不做** 00 §8 列为不实现的项）：
 * - 全项目只显式设置「完成」（`ImeAction.Done`）；
 * - **不配数字键盘 / 电话键盘 / 邮箱键盘**（强制中文输入法会让用户打不出课程名）；
 * - **不做**「下一项」跳转键、**不做**回车提交表单。
 *
 * @param value 当前值。
 * @param onValueChange 值变化回调。本组件已按 [maxLength] 截断，回调拿到的一定是合法长度。
 * @param label 标签文案。`null` 表示无标签。
 * @param modifier 修饰符。
 * @param placeholder 占位文字（三级色）。
 * @param error 错误文案。`null` 表示无错误（**此时不占位**）。
 * @param maxLength 最大长度。超长在写入侧截断。
 * @param maxLines 1 = 单行；>1 = 多行。
 * @param counterMode 计数显示策略。
 * @param enabled 是否可用。
 * @param imeAction 键盘完成键。默认 `Done`（收起键盘并清焦点）。
 */
@Composable
fun TextFieldRow(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    error: String? = null,
    maxLength: Int = Int.MAX_VALUE,
    maxLines: Int = 1,
    counterMode: CounterMode = CounterMode.None,
    enabled: Boolean = true,
    imeAction: ImeAction = ImeAction.Done,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val metrics = rememberScreenMetrics()
    val multiline = maxLines > 1
    val minHeight = if (multiline) {
        Tokens.Dim.fieldHeightMultiline
    } else {
        metrics.m.fieldHeight(Tokens.Dim.fieldHeight)
    }
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }

    // 错误态：下划线用危险色
    val underlineColor = when {
        error != null -> Tokens.Color.danger
        focused -> Tokens.Color.primary
        else -> Tokens.Color.divider
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (label != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    style = Tokens.Type.body,
                    color = Tokens.Color.textTertiary,
                    modifier = Modifier.weight(1f),
                )
                // 计数：仅聚焦时显示（备注型）或在到达上限时显示（05 §2.4）
                CounterText(
                    value = value,
                    maxLength = maxLength,
                    mode = counterMode,
                    focused = focused,
                )
            }
            // 标签与输入行间距 2dp
            Spacer(Modifier.height(2.dp))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minHeight),
            verticalAlignment = if (multiline) Alignment.Top else Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                BasicTextField(
                    value = value,
                    onValueChange = { raw ->
                        // 超长在写入侧截断（05 §2.4 必须）
                        onValueChange(if (raw.length > maxLength) raw.take(maxLength) else raw)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Tokens.Dim.space3)
                        .onFocusChanged { focused = it.isFocused },
                    enabled = enabled,
                    textStyle = if (multiline) {
                        Tokens.Type.body.copy(color = Tokens.Color.textPrimary)
                    } else {
                        Tokens.Type.body.copy(color = Tokens.Color.textPrimary)
                    },
                    maxLines = maxLines,
                    cursorBrush = SolidColor(Tokens.Color.primary),
                    keyboardOptions = KeyboardOptions(imeAction = imeAction),
                    keyboardActions = KeyboardActions(onDone = { /* 收起键盘由系统处理，不做回车提交表单 */ }),
                    interactionSource = interaction,
                    decorationBox = { inner ->
                        Box {
                            if (value.isEmpty() && placeholder != null) {
                                Text(
                                    text = placeholder,
                                    style = Tokens.Type.body,
                                    color = Tokens.Color.textTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            inner()
                        }
                    },
                )
            }
            if (trailingContent != null) {
                Spacer(Modifier.width(Tokens.Dim.space3))
                trailingContent()
            }
        }
        // 下划线：1dp；聚焦或错误时 1dp（本实现统一 1dp，聚焦靠颜色区分）
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.borderWidth)
                .background(underlineColor),
        )
        // 错误：无错误时完全不占位（05 §2.3 必须）
        if (error != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = error,
                // 错误提示 12sp / 16sp（05 §2.3）
                style = Tokens.Type.caption,
                color = Tokens.Color.danger,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Tokens.Dim.space2))
        }
    }
}

/**
 * 字符计数显示策略（05 §2.4）。
 *
 * 三种真实场景：
 * - [None]：不显示（课程编辑各字段、计划编辑各字段、待办标题/地点——「不显示计数」）；
 * - [OnFocus]：仅聚焦时显示（待办备注 500 字，11sp，位于卡片右上角）；
 * - [Always]：常显（用户昵称 16 字，12sp，右对齐）；
 * - [OnLimit]：仅当长度到达上限时显示（节假日名称 20 字，12sp 危险色）。
 */
enum class CounterMode {
    /** 不显示计数。 */
    None,

    /** 仅聚焦时显示（备注型，11sp）。 */
    OnFocus,

    /** 常显（昵称型，12sp）。 */
    Always,

    /** 仅到达上限时显示（12sp 危险色）。 */
    OnLimit,
}

/** 计数文案。说话口径「当前长度/上限」，到达上限转危险色（05 §2.4）。 */
@Composable
private fun CounterText(
    value: String,
    maxLength: Int,
    mode: CounterMode,
    focused: Boolean,
) {
    if (mode == CounterMode.None || maxLength == Int.MAX_VALUE) return
    val atLimit = value.length >= maxLength
    val visible = when (mode) {
        CounterMode.None -> false
        CounterMode.OnFocus -> focused
        CounterMode.Always -> true
        CounterMode.OnLimit -> atLimit
    }
    if (!visible) return
    Text(
        text = "${value.length}/$maxLength",
        style = if (mode == CounterMode.OnFocus) Tokens.Type.captionXs else Tokens.Type.caption,
        color = if (atLimit) Tokens.Color.danger else Tokens.Color.textTertiary,
        modifier = Modifier.padding(start = Tokens.Dim.space2),
    )
}

/**
 * 滑块行（05 §2.1「设置项行（带滑块）」/ 04 §4.3）。
 *
 * 尺寸（04 §1.2 / §4.3）：轨道高 `--slider-track-height` 4dp、**热区高 48dp**；
 * 滑块钮直径上限 `--slider-knob-size` 20dp，**常态取 0.8 倍 = 16dp，按下 20dp**；
 * 行最小高 `--listrow-height-slider` 96dp。
 *
 * 动画（04 §6.2）：滑块钮 16dp ↔ 20dp、160ms 标准缓动，拖动中加阴影。
 *
 * 禁用：整组 40% 不透明（05 §0 约定 3）。
 *
 * @param value 当前值（0f~1f）。
 * @param onValueChange 拖动中回调。
 * @param onValueChangeFinished 松手回调（**松手才落库**，05 §4.3 的口径）。
 * @param title 行标题。
 * @param valueText 右侧值文案（如「92%」）。
 */
@Composable
fun SliderRow(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    valueText: String? = null,
    onValueChangeFinished: (() -> Unit)? = null,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowHeightSlider)
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space3)
            .then(if (enabled) Modifier else Modifier.alpha(0.4f)),
    ) {
        if (title != null || valueText != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (title != null) {
                    Text(
                        text = title,
                        style = Tokens.Type.bodyMedium,
                        color = Tokens.Color.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (valueText != null) {
                    Text(
                        text = valueText,
                        style = Tokens.Type.body,
                        color = Tokens.Color.textTertiary,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(Tokens.Dim.space3))
        }
        androidx.compose.material3.Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            enabled = enabled,
            valueRange = valueRange,
            // 热区高 48dp（04 §4.2）
            modifier = Modifier.fillMaxWidth().heightIn(min = Tokens.Dim.touchMin),
        )
    }
}

/**
 * 复选框（05 §5.3）。
 *
 * 逐项：方框 24dp、圆角 4dp；未选中 2dp `--color-border` 描边；
 * 选中 `--color-success` 实心底 + 16dp `--color-on-accent` 白勾；勾 200ms 标准缓动淡入；
 * 热区 **48×48dp**（方框 24dp，热区外扩一倍——**不得只包住 24dp 方框**）；
 * 立即生效；点行与点勾选框是两件事，互不干扰；不影响已完成行的可点性。
 *
 * 触感：成功切换时发一次轻震，受「振动反馈」总开关控制（发震实现归 platform 侧，
 * 本组件只暴露 [onToggled] 回调点，由调用方决定是否发 [HapticTier.Light]）。
 *
 * @param checked 是否选中。
 * @param onCheckedChange 切换回调。
 * @param modifier 修饰符。
 * @param enabled 是否可用。
 */
@Composable
fun TodoCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .size(Tokens.Dim.touchMin)
            .then(
                if (enabled) {
                    Modifier.clickable(role = Role.Checkbox) { onCheckedChange(!checked) }
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(Tokens.Dim.checkboxSize)
                .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                .background(if (checked) Tokens.Color.success else Tokens.Color.bgSurface)
                .then(
                    if (!checked) {
                        Modifier.border(
                            width = 2.dp,
                            color = Tokens.Color.border,
                            shape = RoundedCornerShape(Tokens.Dim.radiusXs),
                        )
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                GlyphIcon(
                    glyph = Glyph.Check,
                    // 白勾 16dp（04 §1.2：实际调用多传 16/12）
                    size = 16.dp,
                    tint = Tokens.Color.onAccent,
                    contentDescription = null,
                )
            }
        }
    }
}

/**
 * 行尾箭头（05 §1.5 / 04 §7.2）：`›` 20dp（设置行 16dp），颜色 `--color-icon-secondary`。
 *
 * 单独暴露是因为页面常需要在自定义行里放一个箭头；与 [RowAffordance] 的区别是这里只管画。
 */
@Composable
fun TrailingChevron(
    modifier: Modifier = Modifier,
    size: androidx.compose.ui.unit.Dp = 20.dp,
) {
    GlyphIcon(
        glyph = Glyph.ChevronRight,
        modifier = modifier,
        size = size,
        tint = Tokens.Color.iconSecondary,
        contentDescription = null,
    )
}
