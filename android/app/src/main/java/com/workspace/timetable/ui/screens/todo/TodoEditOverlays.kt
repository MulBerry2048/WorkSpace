package com.workspace.timetable.ui.screens.todo

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.common.OverlayMotion
import com.workspace.timetable.ui.screens.todo.logic.DeliverableRules
import com.workspace.timetable.ui.screens.todo.logic.RemindAheadSteps
import com.workspace.timetable.ui.screens.todo.logic.TodoViewDate
import com.workspace.timetable.ui.screens.todo.state.EditOverlays
import com.workspace.timetable.ui.screens.todo.state.TimeEnd
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 待办编辑页的六类浮层（31_待办编辑.md §3.3–§3.9）。
 *
 * | 浮层 | 触发点 | 关键约束 |
 * |---|---|---|
 * | 日期选择 | 开始/结束的日期胶囊 | 选完即关闭并回填 |
 * | 时间滚轮 | 开始/结束的时间胶囊 | **未点「保存」不写回** |
 * | 提醒档位 | 「提前」行 | 八档全列，含「不提醒」「准时」 |
 * | 添加交付物 | 交付物卡「添加」 | 名称空白时「添加」置灰 |
 * | 删除交付物确认 | 删除 id>0 的交付物 | id=0 直接删，不确认 |
 * | 放弃修改确认 | 点 ✕ / 返回键且 dirty | 三选一：保存 / 不保存 / 取消 |
 *
 * ⚠ 本文件不得出现 `Color(0x...)` 字面量：色值全取自 [Tokens]。
 */

/**
 * 浮层关闭的统一入口（D51）。
 *
 * 由 [SheetScrim] / [DialogScrim] 注入，浮层内容里**所有**关闭回调都应当走它：
 * 取消、确定、选某一档、点遮罩 —— 四条路径行为一致，都是「先播退场、播完再落库/关层」。
 *
 * ## 为什么要用 CompositionLocal 而不是给 content 加参数
 *
 * 最直接的写法是把 `content` 改成 `@Composable (close: (() -> Unit) -> Unit) -> Unit`，
 * 但那样 `content(close)` 必须在一个 `@Composable` lambda 里调用，而 scrim 内部
 * 既要在 `Box { }` 里给 `content` 传参、又要让 `close` 在 `clickable { }` 这类
 * **非 composable** 位置可用 —— 实测直接编译不过：
 * `@Composable invocations can only happen from the context of a @Composable function`。
 *
 * `CompositionLocal` 没有这个问题：注入一次，任意深度的子组合都能读到，
 * 而且它只在**组合期**读一次、调用发生在事件回调里，不涉及 composable 上下文。
 *
 * 默认值是一个「直接执行」的透传实现 —— 万一某个浮层不在 scrim 里渲染
 * （例如预览、单测），行为退化为原来的「立即关闭」，不会崩。
 */
private val LocalOverlayClose = androidx.compose.runtime.staticCompositionLocalOf<
    (() -> Unit) -> Unit,
    > { { it() } }

/**
 * 取当前浮层的关闭函数：`close { onConfirm(...) }` = 先播退场再执行 [block]。
 *
 * 用法约定见 [LocalOverlayClose]。
 */
@Composable
private fun rememberOverlayClose(): (() -> Unit) -> Unit = LocalOverlayClose.current

/**
 * 统一遮罩容器：点遮罩关闭。
 *
 * ## D40：补进场动画（原项目 `WkBottomSheet`，`OverlayComponents.kt:92`）
 *
 * 原项目：面板 240ms 从屏外上移 + 遮罩 `alpha(progress)` 淡入，**关闭 = 入场倒放**。
 * 修复前这里是纯 `Box(fillMaxSize().background(bgScrim))` + 贴底面板，硬现硬消。
 *
 * 为什么改这两个容器而不是逐个改 6 个调用点：
 * 待办编辑页/待办页的所有浮层都走 `SheetScrim` / `DialogScrim`（共 6 处调用点），
 * 在这两个函数里加一次，6 处**同时**获得一致的手感，且不会出现
 * 「改了这个漏了那个」——原项目也是靠统一的 `WkBottomSheet` 壳保证一致性的。
 *
 * ## D51：取消 / 确定 / 选某一档 三条路径也补上了退场
 *
 * D48 只做了「点遮罩」一条路径（见下），因为其余入口不在本函数的控制范围内。
 * D51 通过 [LocalOverlayClose] 把 `close` 注入给内容，5 个浮层把每个关闭回调
 * 都过一遍 `close { ... }` 即可，**调用点签名不变**。
 */
@Composable
private fun SheetScrim(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    // 入场：从屏外上滑 + 淡入，240ms（原项目 WkBottomSheet 的 enter）
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val density = LocalDensity.current
    val fromPx = with(density) { 240.dp.toPx() }

    // ── D48：补退场（原项目「关闭 = 入场倒放」）──
    //
    // 修复前只有入场、没有退场：这些浮层由页面里的 `if (xxx != null)` 控制挂载，
    // 组合被移除时没有退场播放窗口，所以点「取消」/ 点遮罩时是**瞬间消失**的。
    // 原项目 `WkBottomSheet` 的语义是「关闭 = 入场倒放」，两者观感差别很大。
    //
    // ## 覆盖范围（D51 已补齐四条路径）
    //
    // 点遮罩 / 取消 / 确定 / 选某一档 —— 统统先播 240ms 倒放，播完再执行真正的动作
    // （写库 + 关层）。四条路径共用下面这一个 `close`，行为完全一致。
    var closing by remember { mutableStateOf(false) }
    // 退场播完后再真正执行调用方给的动作。
    //
    // ⚠ 时长必须在**组合里**先取出来（`val closeMs = ...`），不能在 `LaunchedEffect`
    // 的挂起块里直接写 `Tokens.Motion.durationBaseMs`：`Tokens.Motion.*` 是
    // `@Composable @ReadOnlyComposable` 属性，在挂起块里访问会报
    // "Composable invocations can only happen from the context of a @Composable function"
    // ——本轮为此连续踩了三次编译错误（同时也排除了 `scope.launch{}` 方案，
    // 那个是同一报错的另一个来源：尾部 lambda 被当成 @Composable lambda）。
    val closeMs = Tokens.Motion.durationBaseMs
    // 待执行的真实动作。用 `remember` 持有可变引用而不是在 `LaunchedEffect` 里
    // 直接捕获 lambda：后者每次重组都会以新 lambda 重启 effect，退场被反复打断。
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val close: (() -> Unit) -> Unit = remember {
        { real ->
            if (!closing) {
                closing = true
                shown = false
                pendingAction = real
            }
        }
    }
    LaunchedEffect(closing) {
        if (closing) {
            delay(closeMs.toLong())
            val act = pendingAction
            pendingAction = null
            act?.invoke()
        }
    }
    val offsetY by animateFloatAsState(
        targetValue = if (shown) 0f else fromPx,
        animationSpec = tween(Tokens.Motion.durationBaseMs),
        label = "sheet-scrim-slide",
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(Tokens.Motion.durationBaseMs),
        label = "sheet-scrim-alpha",
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            // ⚠ 淡入淡出必须**乘**在原 alpha 上，不能直接 `copy(alpha = scrimAlpha)`。
            //
            // `bgScrim` 令牌本身带 alpha：亮色 `0x52000000`（32%）、暗色 `0x8F000000`（56%）。
            // `.copy(alpha = 1f)` 会把令牌的 32% **覆盖成 100%** —— 遮罩变成纯黑不透明，
            // 面板再好看也全被盖住。实测截图整屏 `(0,0,0)` 就是这个原因。
            //
            // 正确做法：新 alpha = 令牌 alpha × 动画进度，这样 0 → 0.32 才是「淡入到设计值」。
            .background(
                Tokens.Color.bgScrim.copy(
                    alpha = Tokens.Color.bgScrim.alpha * scrimAlpha,
                ),
            )
            .clickable { close(onDismiss) },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .clickable(enabled = false) { }
                .graphicsLayer { translationY = offsetY },
        ) {
            CompositionLocalProvider(LocalOverlayClose provides close) {
                content()
            }
        }
    }
}

/**
 * 对话框容器：居中。
 *
 * ## D40：补进场动画（原项目 `WkDialog`，`OverlayComponents.kt:487-500`）
 *
 * 原项目：卡片 `scale 0.94 → 1` 160ms + 同长同曲线 `alpha` 淡入。
 * 修复前卡片直接出现/消失。
 */
@Composable
private fun DialogScrim(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    // 退场：与 [SheetScrim] 同一套实现（四条关闭路径共用 close）
    var closing by remember { mutableStateOf(false) }
    val closeMs = OverlayMotion.DIALOG_MS
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val close: (() -> Unit) -> Unit = remember {
        { real ->
            if (!closing) {
                closing = true
                shown = false
                pendingAction = real
            }
        }
    }
    LaunchedEffect(closing) {
        if (closing) {
            delay(closeMs.toLong())
            val act = pendingAction
            pendingAction = null
            act?.invoke()
        }
    }
    val scale by animateFloatAsState(
        targetValue = if (shown) 1f else OverlayMotion.DIALOG_SCALE_FROM,
        animationSpec = tween(OverlayMotion.DIALOG_MS),
        label = "dialog-scrim-scale",
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(OverlayMotion.DIALOG_MS),
        label = "dialog-scrim-alpha",
    )
    Box(
        modifier = Modifier
            .fillMaxSize()
            // 同 [SheetScrim]：alpha 必须乘在令牌原值上，否则遮罩变纯黑不透明
            .background(
                Tokens.Color.bgScrim.copy(
                    alpha = Tokens.Color.bgScrim.alpha * scrimAlpha,
                ),
            )
            .clickable { close(onDismiss) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clickable(enabled = false) { }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
        ) {
            CompositionLocalProvider(LocalOverlayClose provides close) {
                content()
            }
        }
    }
}

@Composable
private fun SheetShell(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = Tokens.Dim.sheetMaxHeight)
            .clip(RoundedCornerShape(topStart = Tokens.Dim.radiusLg, topEnd = Tokens.Dim.radiusLg))
            .background(Tokens.Color.bgSurface)
            .verticalScroll(rememberScrollState())
            .padding(Tokens.Dim.space4),
    ) {
        Text(
            text = title,
            style = Tokens.Type.bodyMedium,
            color = Tokens.Color.textPrimary,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(Tokens.Dim.space3))
        content()
        Spacer(Modifier.height(Tokens.Dim.space4))
    }
}

/** 底部按钮行：取消 | 确定（确定用主色，可禁用）。 */
@Composable
private fun SheetActions(
    confirmText: String,
    confirmEnabled: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        Text(
            text = "取消",
            style = Tokens.Type.captionXs,
            color = Tokens.Color.textSecondary,
            modifier = Modifier
                .clickable(onClick = onCancel)
                .padding(horizontal = Tokens.Dim.space3, vertical = Tokens.Dim.space2),
        )
        Text(
            text = confirmText,
            style = Tokens.Type.captionXs,
            color = if (confirmEnabled) Tokens.Color.primary else Tokens.Color.textDisabled,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clickable(enabled = confirmEnabled, onClick = onConfirm)
                .padding(horizontal = Tokens.Dim.space3, vertical = Tokens.Dim.space2),
        )
    }
}

/**
 * 日期选择浮层（§3.3）。
 *
 * 与待办页日历的差别：这里**选完即回填并关闭**，没有「今天」快捷之外的其它动作。
 */
@Composable
fun TodoEditDatePicker(
    anchorDate: String,
    today: String,
    title: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val anchor = TodoViewDate.parse(anchorDate) ?: TodoViewDate.parse(today) ?: return
    var yearMonth by remember(anchorDate) { mutableIntStateOf(anchor.year * 12 + (anchor.monthValue - 1)) }
    val year = yearMonth / 12
    val month = yearMonth % 12 + 1
    val leadingBlanks = firstWeekdayOffset(year, month)
    val dayCount = TodoViewDate.daysInMonth(year, month)

    SheetScrim(onDismiss = onDismiss) {
        // D51：选日期也是「关闭」的一种，必须与取消走同一条退场路径，
        // 否则点一下日期面板瞬间消失、点取消却滑下去，两种手感不一致。
        val close = rememberOverlayClose()
        SheetShell(title = title) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TodoIconHit(
                    glyph = com.workspace.timetable.ui.common.Glyph.ChevronRight,
                    contentDescription = "上个月",
                    onClick = { yearMonth -= 1 },
                )
                Text(
                    text = TodoViewDate.monthTitle(year, month),
                    style = Tokens.Type.bodyMedium,
                    color = Tokens.Color.textPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                TodoIconHit(
                    glyph = com.workspace.timetable.ui.common.Glyph.ChevronRight,
                    contentDescription = "下个月",
                    onClick = { yearMonth += 1 },
                )
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("一", "二", "三", "四", "五", "六", "日").forEach {
                    Text(
                        text = it,
                        style = Tokens.Type.micro,
                        color = Tokens.Color.textTertiary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            var day = 1
            for (row in 0 until 6) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    for (col in 0 until 7) {
                        val cell = row * 7 + col
                        if (cell < leadingBlanks || day > dayCount) {
                            Box(modifier = Modifier.weight(1f).height(Tokens.Dim.calendarCell))
                        } else {
                            val date = "%04d-%02d-%02d".format(year, month, day)
                            val selected = date == anchorDate
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(Tokens.Dim.calendarCell)
                                    .clickable { close { onPick(date) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(Tokens.Dim.calendarCell)
                                        .height(Tokens.Dim.calendarCell)
                                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                                        .background(
                                            if (selected) Tokens.Color.primary else androidx.compose.ui.graphics.Color.Transparent,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = day.toString(),
                                        style = Tokens.Type.captionXs,
                                        color = if (selected) Tokens.Color.onAccent else Tokens.Color.textPrimary,
                                    )
                                }
                            }
                            day += 1
                        }
                    }
                }
            }
        }
    }
}

/**
 * 时间滚轮浮层（§3.4）。
 *
 * **拖动只改暂存值，点「保存」才写回**（这正是 `onWheelChange` / `onConfirmWheel` 的分工）。
 * 无初值时定位 08:30（与 ViewModel 一致）。
 */
@Composable
fun TodoEditTimePicker(
    hour: Int,
    minute: Int,
    onWheelChange: (Int, Int) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    SheetScrim(onDismiss = onDismiss) {
        // D51：取消与保存都先播退场再执行（保存写库也在退场之后，
        // 这样面板滑走的 240ms 里列表不会先跳一下）。
        val close = rememberOverlayClose()
        SheetShell(title = "选择时间") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "%02d : %02d".format(hour, minute),
                    style = Tokens.Type.display,
                    color = Tokens.Color.textPrimary,
                )
            }
            Spacer(Modifier.height(Tokens.Dim.space3))
            // 小时步进（-1/+1）与分钟步进（-5/+5）：滚轮控件的精确手感依赖上层布局，
            // 此处用步进保证「能改到任意档」；见回报「控件缺口」。
            StepperRow(label = "时", value = hour, step = 1, range = 0..23) { onWheelChange(it, minute) }
            Spacer(Modifier.height(Tokens.Dim.space2))
            StepperRow(label = "分", value = minute, step = 5, range = 0..59) { onWheelChange(hour, it) }
            Spacer(Modifier.height(Tokens.Dim.space3))
            SheetActions(
                confirmText = "保存",
                confirmEnabled = true,
                onCancel = { close(onDismiss) },
                onConfirm = { close(onConfirm) },
            )
        }
    }
}

@Composable
private fun StepperRow(label: String, value: Int, step: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(text = label, style = Tokens.Type.captionXs, color = Tokens.Color.textSecondary)
        Spacer(Modifier.width(Tokens.Dim.space3))
        StepButton("−") { onChange(if (value - step < range.first) range.last else value - step) }
        Text(
            text = "%02d".format(value),
            style = Tokens.Type.title,
            color = Tokens.Color.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(56.dp),
        )
        StepButton("+") { onChange(if (value + step > range.last) range.first else value + step) }
    }
}

@Composable
private fun StepButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .width(Tokens.Dim.touchMin)
            .height(Tokens.Dim.touchMin)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .background(Tokens.Color.bgSubtle)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = Tokens.Type.title, color = Tokens.Color.textPrimary)
    }
}

/**
 * 提醒档位浮层（§3.6）。
 *
 * **八档全列**：不提醒 / 准时 / 提前 5·10·15·30 分钟 / 提前 1 小时 / 提前 1 天。
 * 选任意一档即写入并关闭（`onPick` 内部同时关弹层）。
 */
@Composable
fun TodoEditRemindPicker(
    selectedMinutes: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    SheetScrim(onDismiss = onDismiss) {
        // D51：选某一档也是关闭，同样走退场。
        val close = rememberOverlayClose()
        SheetShell(title = "提前提醒") {
            RemindAheadSteps.ALL.forEach { step ->
                val selected = step.minutes == selectedMinutes
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { close { onPick(step.minutes) } },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = step.label,
                        style = Tokens.Type.captionXs,
                        color = when {
                            selected -> Tokens.Color.primary
                            step.minutes < 0 -> Tokens.Color.textSecondary
                            else -> Tokens.Color.textPrimary
                        },
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected) {
                        com.workspace.timetable.ui.common.GlyphIcon(
                            glyph = com.workspace.timetable.ui.common.Glyph.Check,
                            size = Tokens.Dim.iconSm,
                            tint = Tokens.Color.primary,
                            contentDescription = null,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 添加交付物浮层（§3.7）。
 *
 * 名称空白时「添加」置灰；类型二选一（开始 / 结束）。
 */
@Composable
fun TodoEditAddDeliverable(
    overlays: EditOverlays,
    onNameChange: (String) -> Unit,
    onKindChange: (String) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    DialogScrim(onDismiss = onCancel) {
        // D51：取消与添加都先播退场（160ms 缩放淡出）再执行。
        val close = rememberOverlayClose()
        Column(
            modifier = Modifier
                .width(Tokens.Dim.dialogWidth)
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space4),
        ) {
            Text(text = "添加交付物", style = Tokens.Type.dialogTitle, color = Tokens.Color.textPrimary)
            Spacer(Modifier.height(Tokens.Dim.space3))
            BasicTextField(
                value = overlays.newDeliverableName,
                onValueChange = onNameChange,
                singleLine = true,
                textStyle = Tokens.Type.body.merge(
                    androidx.compose.ui.text.TextStyle(color = Tokens.Color.textPrimary),
                ),
                cursorBrush = SolidColor(Tokens.Color.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = Tokens.Dim.fieldHeight),
                decorationBox = { inner ->
                    Box {
                        if (overlays.newDeliverableName.isEmpty()) {
                            Text(
                                text = "交付物名称",
                                style = Tokens.Type.body,
                                color = Tokens.Color.textTertiary,
                            )
                        }
                        inner()
                    }
                },
            )
            Spacer(Modifier.height(Tokens.Dim.space3))
            Text(text = "类型", style = Tokens.Type.micro, color = Tokens.Color.textTertiary)
            Spacer(Modifier.height(Tokens.Dim.space1))
            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2)) {
                listOf(
                    DeliverableRules.KIND_START to DeliverableRules.kindLabel(DeliverableRules.KIND_START),
                    DeliverableRules.KIND_END to DeliverableRules.kindLabel(DeliverableRules.KIND_END),
                ).forEach { (kind, label) ->
                    val selected = overlays.newDeliverableKind == kind
                    Box(
                        modifier = Modifier
                            .height(Tokens.Dim.capsuleHeight)
                            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                            .background(if (selected) Tokens.Color.primary else Tokens.Color.bgSubtle)
                            .clickable { onKindChange(kind) }
                            .padding(horizontal = Tokens.Dim.space3),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = Tokens.Type.captionXxs,
                            color = if (selected) Tokens.Color.onAccent else Tokens.Color.textSecondary,
                        )
                    }
                }
            }
            Spacer(Modifier.height(Tokens.Dim.space4))
            SheetActions(
                confirmText = "添加",
                confirmEnabled = overlays.canAddDeliverable,
                onCancel = { close(onCancel) },
                onConfirm = { close(onConfirm) },
            )
        }
    }
}

/** 通用确认对话框（删除交付物 / 放弃修改 / 删除待办共用）。 */
@Composable
fun TodoEditConfirmDialog(
    title: String,
    message: String?,
    confirmText: String,
    confirmIsDanger: Boolean = false,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    extraAction: Pair<String, () -> Unit>? = null,
) {
    DialogScrim(onDismiss = onCancel) {
        // D51：取消 / 第二动作 / 确认 三条路径都先播退场再执行。
        val close = rememberOverlayClose()
        Column(
            modifier = Modifier
                .width(Tokens.Dim.dialogWidth)
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space4),
        ) {
            Text(text = title, style = Tokens.Type.dialogTitle, color = Tokens.Color.textPrimary)
            message?.let {
                Spacer(Modifier.height(Tokens.Dim.space2))
                Text(text = it, style = Tokens.Type.captionXs, color = Tokens.Color.textSecondary)
            }
            Spacer(Modifier.height(Tokens.Dim.space4))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = "取消",
                    style = Tokens.Type.captionXs,
                    color = Tokens.Color.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clickable { close(onCancel) }
                        .padding(horizontal = Tokens.Dim.space2, vertical = Tokens.Dim.space2),
                )
                extraAction?.let { (label, action) ->
                    Text(
                        text = label,
                        style = Tokens.Type.captionXs,
                        color = Tokens.Color.textSecondary,
                        maxLines = 1,
                        modifier = Modifier
                            .clickable { close(action) }
                            .padding(horizontal = Tokens.Dim.space2, vertical = Tokens.Dim.space2),
                    )
                }
                Text(
                    text = confirmText,
                    style = Tokens.Type.captionXs,
                    color = if (confirmIsDanger) Tokens.Color.danger else Tokens.Color.primary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier
                        .clickable { close(onConfirm) }
                        .padding(horizontal = Tokens.Dim.space2, vertical = Tokens.Dim.space2),
                )
            }
        }
    }
}

/** 底部撤销条（删除待办后停留本页 5 秒）。 */
@Composable
fun TodoEditUndoBar(text: String, onUndo: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Dim.space4)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .background(Tokens.Color.bgPressed)
            .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = Tokens.Type.caption,
            color = Tokens.Color.onAccent,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "撤销",
            style = Tokens.Type.caption,
            color = Tokens.Color.onAccent,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(onClick = onUndo).padding(Tokens.Dim.space1),
        )
    }
}

/** 时间胶囊对应的是哪一端（供浮层标题用）。 */
internal fun timeEndLabel(end: TimeEnd): String = if (end == TimeEnd.START) "开始" else "结束"
