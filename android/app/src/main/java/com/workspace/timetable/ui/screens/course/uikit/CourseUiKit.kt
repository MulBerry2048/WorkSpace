package com.workspace.timetable.ui.screens.course.uikit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.workspace.timetable.ui.common.dialogEnterScale
import com.workspace.timetable.ui.common.sheetEnterSlide
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.delay

/**
 * 课表簇二级页的自包含组件库。
 *
 * 为什么放在 `ui/screens/course/uikit` 而不是 `ui/common`：`ui/common` 归 eng-c-design，
 * 本任务**不得**触碰；同批其它成员（plan/profile）也各自建了 `PlanUiKit` / `ProfileUiKit`。
 * 因此这里只放本簇 8 个页面共用的部分，不追求跨簇通用。
 *
 * 硬规则：**不使用任何 `Color(0x...)` 字面量**，所有色/字号/尺寸/圆角/时长取自 [Tokens]。
 */

/** 页面骨架：页面底色 + 状态栏避让 + 全屏容器。 */
@Composable
fun SecScaffold(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Tokens.Color.bgPage)
            .statusBarsPadding(),
        content = content,
    )
}

/**
 * 二级页顶栏：左返回 / 居中标题 / 右文字按钮，高 [Tokens.Dim.topbarHeight]。
 *
 * @param actionText 传 null 表示右侧不放按钮（仍占位，保证标题真正居中）。
 */
@Composable
fun SecTopBar(
    title: String,
    onBack: () -> Unit,
    actionText: String? = null,
    actionEnabled: Boolean = true,
    /**
     * 左侧图标语义：`false` = 返回（`‹`），`true` = 关闭（`✕`）。
     *
     * ## 为什么要有这个区分（而不是一种图标打天下）
     *
     * 原工程是**两种**：
     * - 纯导航二级页 → `WkBackButton`，画 `WkChevronLeft` 28dp（`‹`）
     * - 有未保存修改的编辑页 → `Text("✕")`，`CourseEditScreen.kt:199` /
     *   `PlanEditScreen.kt:354` / `TodoEditScreen.kt:245` 三处一致
     *
     * 语义差别是真实的：`‹` 是「退回上一页」，`✕` 是「关掉这个正在编辑的东西」。
     * 编辑页点左上角会弹「放弃未保存的修改？」，用 `‹` 会让用户以为只是退栈、
     * 不会丢东西。
     *
     * ## 为什么不再是 `backGlyph: String = "‹"`
     *
     * 原来这个参数的类型是 `String`，默认值直接写字形 —— 用字符冒充图标：
     * 字形、粗细、基线全由系统字体决定，不同 ROM 上长得不一样，TalkBack 读作
     * 「单左书名号字符」。工程里 `Glyph.Back`（28dp）与 `Glyph.Close`（18dp）
     * 本来就有，没有理由再用字符。
     */
    closeMode: Boolean = false,
    showDivider: Boolean = false,
    /**
     * 右侧文字动作**刚刚失败**（D52）。
     *
     * 置 true 会让动作文字左右抖一轮（±2dp × 2 次 + 回位，约 400ms），然后自动归位。
     * 抖动参数逐字照搬 [com.workspace.timetable.ui.common] 里顶栏图标的同款实现
     * （原项目 `TopBarComponents.kt:211-222` / 规格 `C-02:72`），两处观感一致。
     *
     * ## 为什么在这里加，而不是等 `TopBarAction.Icon` 接线
     *
     * `TopBarAction.Icon` 的 `failed` 参数早就有了，但它的 3 处构造点全在课表页、
     * 且都是**导航动作**（菜单 / 回到本周 / 导入 / 新建），没有任何失败语义 ——
     * 所以那套抖动机制「已就位、永远不触发」，等于没有。
     *
     * 而课程编辑页的「保存」是**真有失败分支**的：`CourseSaveResult.Failure` 会落成
     * `saveError` 并弹「保存失败」对话框。把抖动接在这里，用户点保存被拒时，
     * 顶栏那个他刚点的「保存」自己抖一下，比只看对话框更直接。
     *
     * 调用方用法：失败时置 true，播完自行复位（见 `CourseEditScreen` 的 `saveFailedShake`）。
     */
    actionFailed: Boolean = false,
    onAction: () -> Unit = {},
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(Tokens.Dim.topbarHeight),
    ) {
        // 左侧返回/关闭热区 48dp
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = Tokens.Dim.space2)
                .size(Tokens.Dim.touchMin)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            GlyphIcon(
                glyph = if (closeMode) Glyph.Close else Glyph.Back,
                // 24dp（`Tokens.Dim.iconMd`）。
                //
                // ## 为什么必须显式写 size
                //
                // `Glyph.Back` 的默认尺寸是 **28dp**（`Glyph` 枚举里 `Back(28)`），
                // 不传就会静默用 28dp。
                //
                // ## 24 还是 28：规范自身矛盾，用户裁定 24
                //
                // | 来源 | 规格 |
                // |---|---|
                // | `04_设计规范.md` L700 | 返回箭头 `‹` = 28dp |
                // | `04_设计规范.md` §7.2 | 「顶栏图标 24dp」 |
                // | `17_导入.md` L90 / L232 | 28dp |
                // | `15` L89 / `16` L110 / `23` L75 / `32` L53 / `41` L413 / `43` L116 / `44` L68 … | **24dp**（共 11 处） |
                //
                // 24dp 是压倒性多数；原工程 7 个手写顶栏的页面也全是
                // `WkChevronLeft(size = 24.dp)`（AboutScreen:230 / LicenseScreen:183 /
                // PlanScreen:734,1012 / ProjectDetailScreen:463 / SettingsHomeScreen:718 /
                // TimetableEditScreen:298 / TimetableListScreen:283）。
                // 只有通用组件 `WkBackButton`（`TopBarComponents.kt:450`）用 28dp ——
                // 而它的 KDoc 自己写的是「`‹`：24dp 图标 + 48dp 热区」，注释与实现就不一致。
                //
                // 全工程一级页顶栏走 `TopBarGlyphIcon`（固定 24dp），这里对齐同一尺寸。
                size = Tokens.Dim.iconMd,
                tint = Tokens.Color.icon,
                contentDescription = if (closeMode) "关闭" else "返回",
            )
        }

        Text(
            text = title,
            style = Tokens.Type.title,
            color = Tokens.Color.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = Tokens.Dim.touchMin * 2),
        )

        if (actionText != null) {
            // D52：失败抖动。五段位移 +2dp(60) → -2dp(60)，重复 2 次 → 0(80)，
            // 与公共顶栏图标那条完全同参数，保证两处手感一致。
            // 用 `Animatable` 而非 `animateFloatAsState`：这是命令式多段，声明式 target 表达不了。
            // 缓动令牌必须先在组合里取成局部值——`LaunchedEffect` 的协程体不是 @Composable 上下文。
            val shakeEase = Tokens.Motion.easeStandard
            val shake = remember { androidx.compose.animation.core.Animatable(0f) }
            LaunchedEffect(actionFailed) {
                if (actionFailed) {
                    repeat(2) {
                        shake.animateTo(2f, androidx.compose.animation.core.tween(60, easing = shakeEase))
                        shake.animateTo(-2f, androidx.compose.animation.core.tween(60, easing = shakeEase))
                    }
                    shake.animateTo(0f, androidx.compose.animation.core.tween(80, easing = shakeEase))
                } else {
                    // 复位用 snapTo：否则每次重组都会从上次位置滑回 0
                    shake.snapTo(0f)
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = Tokens.Dim.space3)
                    .heightIn(min = Tokens.Dim.touchMin)
                    // 抖动只位移、不改尺寸，不影响左侧标题的居中计算
                    .offset(x = shake.value.dp)
                    .clickable(enabled = actionEnabled, onClick = onAction)
                    .padding(horizontal = Tokens.Dim.space3),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = actionText,
                    style = Tokens.Type.bodyMedium,
                    color = if (actionEnabled) Tokens.Color.primary else Tokens.Color.textDisabled,
                )
            }
        }

        if (showDivider) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(Tokens.Dim.borderWidth)
                    .background(Tokens.Color.divider),
            )
        }
    }
}

/** 白卡：底 surface + 1dp 描边 + 圆角（默认 md）。 */
@Composable
fun SecCard(
    modifier: Modifier = Modifier,
    padding: androidx.compose.ui.unit.Dp = Tokens.Dim.space5,
    /**
     * 圆角，默认 `radiusMd`（12dp）。
     *
     * 需要单独指定的场合：导入页的「来源组卡」按 `17 §2.1` L76 是 **16dp**
     * （`radiusLg`），比一般白卡大一档。整组只有一张卡，首行圆上两角、
     * 末行圆下两角 —— 由整卡裁剪达成，内部行不需要各自圆角。
     */
    radius: androidx.compose.ui.unit.Dp = Tokens.Dim.radiusMd,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(radius))
            .background(Tokens.Color.bgSurface)
            .border(Tokens.Dim.borderWidth, Tokens.Color.divider, RoundedCornerShape(radius))
            .padding(padding),
        content = content,
    )
}

/** 分组标签（12sp 三级色）。 */
@Composable
fun SecGroupLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = Tokens.Type.caption,
        color = Tokens.Color.textTertiary,
        modifier = modifier.padding(vertical = Tokens.Dim.space3),
    )
}

/** 字段级红字：12sp、上 2 下 4、无左边距（13 §源码依据 1028–1042）。 */
@Composable
fun SecFieldError(text: String) {
    Text(
        text = text,
        style = Tokens.Type.caption,
        color = Tokens.Color.danger,
        modifier = Modifier.padding(top = Tokens.Dim.space1, bottom = Tokens.Dim.space2),
    )
}

/** 单行 / 多行输入框（表单用）。 */
@Composable
fun SecTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    singleLine: Boolean = true,
    maxLength: Int = Int.MAX_VALUE,
    error: String? = null,
    /**
     * 是否遮蔽（密码框）。用 `PasswordVisualTransformation` 而不是把真值换成 "•"：
     * 后者会让 `value` 与显示不一致，光标位置、删除行为全乱。
     */
    masked: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = Tokens.Type.caption,
            color = Tokens.Color.textTertiary,
            modifier = Modifier.padding(bottom = Tokens.Dim.space1),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (singleLine) Tokens.Dim.fieldHeight else Tokens.Dim.fieldHeightMultiline)
                .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                .background(Tokens.Color.bgSubtle)
                .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space3),
            contentAlignment = Alignment.CenterStart,
        ) {
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = { raw ->
                    onValueChange(if (raw.length > maxLength) raw.substring(0, maxLength) else raw)
                },
                singleLine = singleLine,
                textStyle = Tokens.Type.input.copy(color = Tokens.Color.textPrimary),
                visualTransformation = if (masked) {
                    androidx.compose.ui.text.input.PasswordVisualTransformation()
                } else {
                    androidx.compose.ui.text.input.VisualTransformation.None
                },
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = Tokens.Type.input,
                            color = Tokens.Color.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    inner()
                },
            )
        }
        if (error != null) SecFieldError(error)
    }
}

/** 设置行：标题 + 值 + `›`。值可为只读摘要。 */
@Composable
fun SecSettingRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    valueColor: Color = Tokens.Color.textSecondary,
    showDot: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    /** D65：行尾画 `▾`（就地弹层）而不是 `›`（跳页）。 */
    dropdown: Boolean = false,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = Tokens.Type.bodyMedium,
            color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
            modifier = Modifier.weight(1f),
        )
        if (showDot) {
            Box(
                modifier = Modifier
                    .size(Tokens.Dim.tagDotSize * 0.6f)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                    .background(Tokens.Color.warning),
            )
            Spacer(Modifier.width(Tokens.Dim.space2))
        }
        if (value.isNotEmpty()) {
            Text(
                text = value,
                style = Tokens.Type.body,
                color = if (enabled) valueColor else Tokens.Color.textDisabled,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.heightIn(max = Tokens.Dim.listrowMin),
            )
            Spacer(Modifier.width(Tokens.Dim.space2))
        }
        // D65：行尾箭头区分语义 —— `›` 表示跳页，`▾` 表示就地弹层（22 §9-18）。
        //
        // 修复前这里恒画 `›`。而课表设置页的「当前周 / 一天课程节数 / 学期周数」
        // 三行其实是**就地展开的选项列表**，画 `›` 会让用户以为点了会跳页，
        // 与原工程的 `DropdownSettingRow`（画 `▾`）语义相反。
        GlyphIcon(
            glyph = if (dropdown) Glyph.ChevronDown else Glyph.ChevronRight,
            size = 16.dp,
            tint = Tokens.Color.iconSecondary,
            contentDescription = null,
        )
    }
}

/** 开关行：标题 + 可选副说明 + 右侧开关。 */
/**
 * 复选框行（D70）。教务展开区「覆盖冲突」用它而不是开关：
 *
 * 开关表达的是「这个功能开/关」，复选框表达的是「这次操作要不要带上这个选项」。
 * 覆盖冲突是一次性选择，用开关会让人以为它是个持久设置。
 */
@Composable
fun SecCheckRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    desc: String? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier.clickable { onCheckedChange(!checked) } else Modifier)
            .padding(vertical = Tokens.Dim.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
    ) {
        Box(
            modifier = Modifier
                .size(Tokens.Dim.iconSm)
                .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                .background(if (checked) Tokens.Color.primary else Tokens.Color.bgSubtle)
                .border(
                    width = 1.dp,
                    color = if (checked) Tokens.Color.primary else Tokens.Color.border,
                    shape = RoundedCornerShape(Tokens.Dim.radiusXs),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                GlyphIcon(
                    glyph = Glyph.Check,
                    size = Tokens.Dim.iconSm,
                    tint = Tokens.Color.onAccent,
                    contentDescription = null,
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = Tokens.Type.caption,
                color = if (enabled) Tokens.Color.textSecondary else Tokens.Color.textDisabled,
            )
            if (desc != null) {
                Text(
                    text = desc,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                )
            }
        }
    }
}

@Composable
fun SecSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    desc: String? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (desc != null) Tokens.Dim.listrowHeight2line else Tokens.Dim.listrowMin)
            .padding(vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = Tokens.Type.bodyMedium,
                color = if (enabled) Tokens.Color.textPrimary else Tokens.Color.textDisabled,
            )
            if (desc != null) {
                Text(
                    text = desc,
                    style = Tokens.Type.captionXs,
                    color = Tokens.Color.textTertiary,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = { if (enabled) onCheckedChange(it) },
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Tokens.Color.onAccent,
                checkedTrackColor = Tokens.Color.primary,
                uncheckedThumbColor = Tokens.Color.bgSurface,
                uncheckedTrackColor = Tokens.Color.switchOff,
            ),
        )
    }
}

/** 1dp 行间分割线，左右各内缩 [inset]。 */
@Composable
fun SecDivider(inset: androidx.compose.ui.unit.Dp = Tokens.Dim.space5, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = inset)
            .height(Tokens.Dim.borderWidth)
            .background(Tokens.Color.divider),
    )
}

/** 列表/交互行（可点，带按下态）。 */
@Composable
fun SecRow(
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    height: androidx.compose.ui.unit.Dp = Tokens.Dim.listrowMin,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = height)
            .then(
                if (onClick != null || onLongClick != null) {
                    Modifier.combinedClickableCompat(onClick = onClick, onLongClick = onLongClick)
                } else {
                    Modifier
                },
            )
            .padding(horizontal = Tokens.Dim.space5),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 长按 + 点击：用 combinedClickable 一次接管两种手势。 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Modifier.combinedClickableCompat(
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
): Modifier = this.then(
    Modifier.combinedClickable(
        onClick = { onClick?.invoke() },
        onLongClick = onLongClick?.let { { it() } },
    ),
)

/** 纯文本一次性提示条（底对齐，2 秒自动消失）。 */
@Composable
fun SecToast(
    text: String?,
    modifier: Modifier = Modifier,
    durationMs: Long = 2000L,
    onDismiss: () -> Unit = {},
) {
    if (text.isNullOrEmpty()) return
    LaunchedEffect(text) {
        delay(durationMs)
        onDismiss()
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Tokens.Dim.space5)
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.textPrimary.copy(alpha = 0.92f))
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space4),
    ) {
        Text(
            text = text,
            style = Tokens.Type.body,
            color = Tokens.Color.bgPage,
        )
    }
}

/**
 * 居中对话框（统一规格：宽 [Tokens.Dim.dialogWidth]、圆角 lg、内边距 24）。
 *
 * @param danger 确认按钮用危险色（删除类）
 * @param dismissOnOutside 危险对话框传 false：遮罩不可点关闭
 * @param rightEnabled 确认按钮置灰（放弃修改的「保存并返回」不满足条件时）
 * @param leftText 传 null 表示单按钮
 */
@Composable
fun SecDialog(
    title: String,
    body: String?,
    rightText: String,
    onRight: () -> Unit,
    onDismiss: () -> Unit,
    leftText: String? = null,
    onLeft: () -> Unit = {},
    danger: Boolean = false,
    dismissOnOutside: Boolean = true,
    rightEnabled: Boolean = true,
    /**
     * 中间按钮文案（D63）。
     *
     * 备份恢复确认框需要**三个**选项：「取消 → 合并 → 覆盖全部数据」。
     * 只有两个按钮时，合并模式整条链路都不存在，而恢复是最不可逆的操作之一
     * （原工程 `DataManageScreen.kt:979-991` 的注释同此理由）。
     *
     * 按钮顺序从左到右固定 `leftText → thirdText → rightText`：
     * 破坏性动作放最右、常规色放中间、取消放最左 ——
     * 取消在最左可避免被当成默认安全项顺手点掉。
     */
    thirdText: String? = null,
    onThird: () -> Unit = {},
    /**
     * 正文与按钮之间的自定义内容（D73）。
     *
     * 周次选择弹层需要一块「周次胶囊网格」，纯文字 `body` 装不下。
     * 原工程用的是 `WkDialog(extraContent = { … })`（`CourseTableScreen.kt:5411`），
     * 这里补同一个插槽，避免为了一个弹层另写一套 Dialog（那会丢掉本组件的
     * 入场缩放、圆角、按钮配色与顺序约定）。
     *
     * 约定：`extraContent` 渲染在 `body` **之后**、按钮行**之前**；
     * 自带上下间距时不要再套 `Spacer`，本组件已在两侧留了 `space4/space6`。
     */
    extraContent: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Dialog(
        onDismissRequest = { if (dismissOnOutside) onDismiss() },
        properties = DialogProperties(
            dismissOnClickOutside = dismissOnOutside,
            dismissOnBackPress = dismissOnOutside,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Column(
            modifier = Modifier
                .width(Tokens.Dim.dialogWidth)
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space7)
                // D40：入场缩放 0.94 → 1 + 淡入，160ms（原项目 WkDialog）。
                // Dialog 挂载无法播退场（窗口被移除即消失），只补入场。
                .dialogEnterScale(),
        ) {
            Text(text = title, style = Tokens.Type.dialogTitle, color = Tokens.Color.textPrimary)
            if (!body.isNullOrEmpty()) {
                Spacer(Modifier.height(Tokens.Dim.space4))
                Text(text = body, style = Tokens.Type.body, color = Tokens.Color.textSecondary)
            }
            if (extraContent != null) {
                Spacer(Modifier.height(Tokens.Dim.space4))
                extraContent()
            }
            Spacer(Modifier.height(Tokens.Dim.space6))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (leftText != null) {
                    // D63：左侧（取消）**永远用常规色**，不吃 `danger`。
                    //
                    // 原来三个按钮共用 `danger` 时，「取消」也会被染成红色 ——
                    // 实测截图里「取消」和「覆盖全部数据」都是红的，
                    // 用户无法一眼分出哪个是危险动作。
                    // 取消是安全出口，必须与危险动作在颜色上清楚分开。
                    DialogTextButton(text = leftText, enabled = true, danger = false, onClick = onLeft)
                    Spacer(Modifier.width(Tokens.Dim.space2))
                }
                // D63：中间按钮（「合并」）。常规色 —— 合并不丢数据，
                // 上危险色会让用户不敢用（原工程同一处注释）。
                if (thirdText != null) {
                    DialogTextButton(
                        text = thirdText,
                        enabled = true,
                        danger = false,
                        onClick = onThird,
                    )
                    Spacer(Modifier.width(Tokens.Dim.space2))
                }
                DialogTextButton(
                    text = rightText,
                    enabled = rightEnabled,
                    danger = danger,
                    primary = !danger,
                    onClick = onRight,
                )
            }
        }
    }
}

@Composable
private fun DialogTextButton(
    text: String,
    enabled: Boolean,
    danger: Boolean,
    onClick: () -> Unit,
    primary: Boolean = false,
) {
    val color = when {
        !enabled -> Tokens.Color.textDisabled
        danger -> Tokens.Color.danger
        primary -> Tokens.Color.primary
        else -> Tokens.Color.textSecondary
    }
    Box(
        modifier = Modifier
            .heightIn(min = Tokens.Dim.dialogButtonHeight)
            .widthInCompat(Tokens.Dim.dialogButtonHeight)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Tokens.Dim.space4, vertical = Tokens.Dim.space2),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = Tokens.Type.bodyMedium, color = color)
    }
}

private fun Modifier.widthInCompat(min: androidx.compose.ui.unit.Dp): Modifier =
    this.then(Modifier.widthIn(min = min))

/** 空态三件套：图标位 + 标题 + 说明 + 可选动作按钮。 */
@Composable
fun SecEmptyState(
    title: String,
    desc: String,
    actionText: String? = null,
    onAction: () -> Unit = {},
    modifier: Modifier = Modifier,
    actionTinted: Boolean = false,
    /**
     * 空态图标（D67）。
     *
     * 修复前这里恒画一个**空 `Box`** —— 只画浅灰圆角底，从不画图标。
     * 结果是每一处空态顶上都是「一个空白灰方块」，用户看不出这是图标位，
     * 只像渲染坏了（原工程在假期页画的是一个大号日历图标）。
     *
     * 现在：给了图标就画图标（灰底仍在）；不给就**不画图标位**，
     * 不留空方块 —— 空方块比没有更糟。
     */
    glyph: Glyph? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(Tokens.Dim.space8),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (glyph != null) {
            // D67：**不画灰底方块**。
            //
            // 像素测量（原工程假期页空态）：图标外框 (474,1111)-(605,1258)，
            // 即 131×147px ≈ 48×53dp，周围直接是页面白底 —— 没有底色块。
            // 而本工程原来画的是 175×175px 的 `bgSubtle` 圆角方块，
            // 里面还是空的。
            //
            // 尺寸用 `emptyIconSize`（64dp）而不是 48dp：
            // `GlyphIcon` 的画布边长是 64dp，但日历的**绘制内容**只占画布约 75%
            // （24 视口里 16 宽的外框 + 挂环余量），所以 64dp 画布实测出 99px 内容宽。
            // 目标 131px 需要画布 131 / (99/48) ≈ 63.5dp，即 64dp。
            GlyphIcon(
                glyph = glyph,
                size = Tokens.Dim.emptyIconSize,
                tint = Tokens.Color.iconSecondary,
                contentDescription = null,
            )
            Spacer(Modifier.height(Tokens.Dim.space4))
        }
        Text(
            text = title,
            style = Tokens.Type.body,
            color = Tokens.Color.textPrimary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Tokens.Dim.space2))
        Text(
            text = desc,
            style = Tokens.Type.caption,
            color = Tokens.Color.textTertiary,
            textAlign = TextAlign.Center,
        )
        if (actionText != null) {
            Spacer(Modifier.height(Tokens.Dim.space4))
            val bg = if (actionTinted) Tokens.Color.primarySoft else Color.Transparent
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                    .background(bg)
                    .clickable(onClick = onAction)
                    .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space3),
            ) {
                Text(
                    text = actionText,
                    style = Tokens.Type.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Tokens.Color.primary,
                )
            }
        }
    }
}

/** 骨架块。 */
@Composable
fun SecSkeleton(height: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.skeleton),
    )
}

/** 实底主按钮。 */
@Composable
fun SecPrimaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .heightIn(min = Tokens.Dim.touchMin)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .background(if (enabled) Tokens.Color.primary else Tokens.Color.bgSubtle)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space3),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = Tokens.Type.bodyMedium,
            color = if (enabled) Tokens.Color.onAccent else Tokens.Color.textDisabled,
        )
    }
}

/** 描边次按钮。 */
@Composable
fun SecOutlineButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .heightIn(min = Tokens.Dim.touchMin)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .border(Tokens.Dim.borderWidth, Tokens.Color.border, RoundedCornerShape(Tokens.Dim.radiusSm))
            .clickable(onClick = onClick)
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space3),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, style = Tokens.Type.bodyMedium, color = Tokens.Color.textSecondary)
    }
}

/** 底部弹层（带遮罩、点遮罩关闭）。 */
@Composable
fun SecBottomSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxSize(),
            verticalArrangement = Arrangement.Bottom,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(
                        RoundedCornerShape(
                            topStart = Tokens.Dim.radiusLg,
                            topEnd = Tokens.Dim.radiusLg,
                        ),
                    )
                    .background(Tokens.Color.bgSurface)
                    .padding(Tokens.Dim.space5)
                    // D40：入场从屏外上滑，240ms（原项目 WkBottomSheet）。
                    // Dialog 挂载无法播退场（窗口被移除即消失），只补入场。
                    .sheetEnterSlide(),
            ) {
                Column(content = content)
            }
        }
    }
}

/** 竖排小标题 + 内容的分组容器。 */
@Composable
fun SecFieldGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4),
        content = content,
    )
}
