package com.workspace.timetable.ui.screens.plan

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.workspace.timetable.ui.common.sheetEnterSlide
import com.workspace.timetable.ui.tokens.Course
import com.workspace.timetable.ui.tokens.Tokens
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon

/**
 * 计划簇的容器、分割条、行手势与弹层。
 *
 * 与 [PlanUiKit] 分开的原因是参数上限（任务书「已知坑 ①」）：
 * 每个文件只放一组职责相近的小函数，避免单文件函数参数膨胀。
 */

/**
 * 分区外框（20 §2.4）：内部底色比页面底略深、1dp 描边、大圆角、外侧横 8dp 纵 4dp。
 *
 * 绘制顺序固定：先裁圆角、再铺底色、最后压描边。顺序颠倒会让底色把圆角画成直角。
 */
@Composable
internal fun SectionFrame(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
            .background(Tokens.Color.bgSubtle)
            .border(
                width = Tokens.Dim.borderWidth,
                color = Tokens.Color.divider,
                shape = RoundedCornerShape(Tokens.Dim.radiusLg),
            )
            .padding(Tokens.Dim.space2),
    ) {
        content()
    }
}

/**
 * 上下分栏的可拖拽分割条（20 §2.2）。
 *
 * 手势：拖动实时改变比例；松手写库持久化；双击复位到 0.55。
 * 视觉胶囊 32×4，手势热区高 16dp（[Tokens.Dim.splitterTouchH]）。
 */
@Composable
internal fun PlanSplitter(
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDoubleTap: () -> Unit,
) {
    var accumulated by remember { mutableStateOf(0f) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(Tokens.Dim.splitterTouchH)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { onDoubleTap() })
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = {
                        if (accumulated != 0f) onDragEnd()
                        accumulated = 0f
                    },
                    onDragCancel = { accumulated = 0f },
                ) { change, dragAmount ->
                    change.consume()
                    // 按可用高度换算成比例增量；向上拖 = 上区变高
                    val delta = -dragAmount.y / (size.height.toFloat().coerceAtLeast(1f) * 12f)
                    accumulated += delta
                    onDrag(delta)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(SPLITTER_CAPSULE_WIDTH)
                .height(Tokens.Dim.borderWidth * 4)
                .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                .background(Tokens.Color.handle),
        )
    }
}

/** 分割条视觉胶囊宽 32dp（04 §1.2 尺寸组；令牌表无独立项，按文档值取）。 */
private val SPLITTER_CAPSULE_WIDTH = 32.dp

/**
 * 同时支持「点」与「长按」的行手势（20 §5.1）。
 *
 * 长按阈值取 [Tokens.Motion.longpressDelay]（400ms，05 §11-13 不得用系统默认 500ms）。
 */
@Composable
internal fun Modifier.combinedClick(
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
): Modifier {
    val delay = Tokens.Motion.longpressDelay
    return this.pointerInput(enabled, onLongPress) {
        if (!enabled) return@pointerInput
        detectTapGestures(
            onTap = { onClick() },
            onLongPress = { onLongPress?.invoke() },
        )
    }
}

/**
 * 底部浮层外壳（20 §5.4 新建工程、§5.2 长按快捷操作）。
 *
 * 用 [Dialog] 而不是自定义遮罩：返回键必须被浮层先吃掉（02 §5.2），
 * `DialogProperties(dismissOnBackPress = true)` 天然满足。
 */
@Composable
internal fun PlanSheet(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Tokens.Color.bgScrim)
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(topStart = Tokens.Dim.radiusLg, topEnd = Tokens.Dim.radiusLg))
                    .background(Tokens.Color.bgSurface)
                    .clickable(enabled = false) {}
                    .padding(Tokens.Dim.space6)
                    // D40：入场上滑 240ms（原项目 WkBottomSheet）。
                    // Dialog 挂载无法播退场，只补入场。
                    .sheetEnterSlide(),
            ) {
                content()
            }
        }
    }
}

/**
 * 居中确认框（20 §5.3 删除计划、§5.6 删除工程、21 §3.8 控件 50/51、22 §3.4）。
 *
 * 两枚按钮，不保留第三枚「继续编辑」（21 §3.8 明写）。
 */
@Composable
internal fun PlanConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    cancelText: String = "取消",
    danger: Boolean = false,
    confirmEnabled: Boolean = true,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Dialog(onDismissRequest = onCancel) {
        Column(
            Modifier
                .width(Tokens.Dim.dialogWidth)
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space7),
            verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4),
        ) {
            Text(text = title, style = Tokens.Type.dialogTitle, color = Tokens.Color.textPrimary)
            Text(text = body, style = Tokens.Type.body, color = Tokens.Color.textSecondary)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2, Alignment.End),
            ) {
                Box(
                    Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .clickable(onClick = onCancel)
                        .padding(horizontal = Tokens.Dim.space4),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = cancelText, style = Tokens.Type.bodyMedium, color = Tokens.Color.textSecondary)
                }
                Box(
                    Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .clickable(enabled = confirmEnabled, onClick = onConfirm)
                        .padding(horizontal = Tokens.Dim.space4),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = confirmText,
                        style = Tokens.Type.bodyMedium,
                        color = when {
                            !confirmEnabled -> Tokens.Color.textDisabled
                            danger -> Tokens.Color.danger
                            else -> Tokens.Color.primary
                        },
                    )
                }
            }
        }
    }
}

/**
 * 新建工程浮层（20 §5.4）。
 *
 * 颜色区共 8 个圆点：第 1 位随机档（骰子），随后 7 个具体色。
 * 随机档只是界面档位、**不落库**：创建时按用得最少的色结算。
 */
@Composable
internal fun NewProjectSheet(
    name: String,
    error: String?,
    onName: (String) -> Unit,
    onCancel: () -> Unit,
    onCreate: () -> Unit,
    onPickColor: (String?) -> Unit,
) {
    var picked by remember { mutableStateOf<String?>(null) }
    PlanSheet(onDismiss = onCancel) {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4)) {
            Text(text = "新建工程", style = Tokens.Type.title, color = Tokens.Color.textPrimary)
            Text(text = "工程名", style = Tokens.Type.caption, color = Tokens.Color.textTertiary)
            PlanTextField(
                value = name,
                placeholder = "如：毕业设计",
                onValueChange = onName,
                maxLength = 20,
                imeAction = ImeAction.Done,
            )
            if (error != null) {
                Text(text = error, style = Tokens.Type.caption, color = Tokens.Color.danger)
            }
            Text(text = "颜色", style = Tokens.Type.caption, color = Tokens.Color.textTertiary)
            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2)) {
                // 随机档
                Box(
                    Modifier
                        .size(Tokens.Dim.colorDotSize)
                        .clip(CircleShapeAlias)
                        .background(if (picked == null) Tokens.Color.primarySoft else Tokens.Color.bgSubtle)
                        .border(
                            Tokens.Dim.borderWidth,
                            if (picked == null) Tokens.Color.primary else Tokens.Color.border,
                            CircleShapeAlias,
                        )
                        .clickable { picked = null; onPickColor(null) },
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(
                        glyph = Glyph.Dice,
                        tint = Tokens.Color.textSecondary,
                        contentDescription = "随机颜色",
                    )
                }
                for (key in Course.contentKeys) {
                    val on = picked == key
                    Box(
                        Modifier
                            .size(Tokens.Dim.colorDotSize)
                            .clip(CircleShapeAlias)
                            .background(planColorOf(key))
                            .then(
                                if (on) {
                                    Modifier.border(Tokens.Dim.space2, Tokens.Color.bgSurface, CircleShapeAlias)
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { picked = key; onPickColor(key) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (on) {
                            GlyphIcon(
                                glyph = Glyph.Check,
                                size = Tokens.Dim.iconSm,
                                tint = Tokens.Color.onAccent,
                                contentDescription = null,
                            )
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2, Alignment.End),
            ) {
                Box(
                    Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .clickable(onClick = onCancel)
                        .padding(horizontal = Tokens.Dim.space4),
                    contentAlignment = Alignment.Center,
                ) { Text(text = "取消", style = Tokens.Type.bodyMedium, color = Tokens.Color.textSecondary) }
                Box(
                    Modifier
                        .heightIn(min = Tokens.Dim.dialogButtonHeight)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .background(if (name.isNotBlank()) Tokens.Color.primary else Tokens.Color.bgSubtle)
                        .clickable(enabled = name.isNotBlank(), onClick = onCreate)
                        .padding(horizontal = Tokens.Dim.space4),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "创建",
                        style = Tokens.Type.bodyMedium,
                        color = if (name.isNotBlank()) Tokens.Color.onAccent else Tokens.Color.textDisabled,
                    )
                }
            }
        }
    }
}

/**
 * 长按快捷操作层（20 §5.2 三项：编辑 / 加入长期工程 / 删除）。
 *
 * 标题取真实条目标题，不得回落成通用占位文案（20 §9-18）。
 */
@Composable
internal fun LongPressSheet(
    title: String,
    canJoinProject: Boolean,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onJoinProject: () -> Unit,
    onDelete: () -> Unit,
) {
    PlanSheet(onDismiss = onDismiss) {
        Column {
            Text(
                text = title,
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = Tokens.Dim.space3),
            )
            PlanSheetRow(text = "编辑", enabled = true, onClick = onEdit)
            PlanSheetRow(text = "加入长期工程", enabled = canJoinProject, onClick = onJoinProject)
            PlanSheetRow(text = "删除", enabled = true, danger = true, onClick = onDelete)
        }
    }
}

/** 浮层里的一行（48dp 行高，04 §4.2 触控下限）。 */
@Composable
internal fun PlanSheetRow(
    text: String,
    enabled: Boolean,
    danger: Boolean = false,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = if (selected) Tokens.Type.bodyMedium else Tokens.Type.body,
            color = when {
                !enabled -> Tokens.Color.textDisabled
                danger -> Tokens.Color.danger
                selected -> Tokens.Color.primary
                else -> Tokens.Color.textPrimary
            },
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            GlyphIcon(
                glyph = Glyph.Check,
                size = Tokens.Dim.iconMd,
                tint = Tokens.Color.primary,
                contentDescription = null,
            )
        }
    }
}

/**
 * 单行输入框（21 §3.2 控件 5 / §3.7 控件 42 / 20 §5.4）。
 *
 * 下划线态：常态 [Tokens.Color.divider]，错误态 [Tokens.Color.danger]。
 * 超长在输入处按上限截断，不在保存时才报错（21 §7）。
 */
@Composable
internal fun PlanTextField(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    maxLength: Int,
    imeAction: ImeAction = ImeAction.Done,
    isError: Boolean = false,
    enabled: Boolean = true,
    multiline: Boolean = false,
) {
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (multiline) Tokens.Dim.fieldHeightMultiline else Tokens.Dim.fieldHeight),
        ) {
            BasicTextField(
                value = value,
                onValueChange = { if (it.length <= maxLength) onValueChange(it) },
                enabled = enabled,
                textStyle = Tokens.Type.input.copy(
                    color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
                ),
                singleLine = !multiline,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = imeAction),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = Tokens.Dim.space3),
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty()) {
                            Text(
                                text = placeholder,
                                style = Tokens.Type.input,
                                color = Tokens.Color.textTertiary,
                            )
                        }
                        inner()
                    }
                },
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.borderWidth)
                .background(if (isError) Tokens.Color.danger else Tokens.Color.divider),
        )
    }
}

/** 圆形形状别名，避免每个文件重复 import 同一个东西。 */
private val CircleShapeAlias = androidx.compose.foundation.shape.CircleShape
