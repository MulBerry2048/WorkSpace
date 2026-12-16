package com.workspace.timetable.ui.screens.todo

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import com.workspace.timetable.ui.screens.todo.logic.AgendaItem
import com.workspace.timetable.ui.screens.todo.logic.AgendaKind
import com.workspace.timetable.ui.screens.todo.logic.TodoViewDate
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 待办页顶栏（30_待办页.md §3.1）。
 *
 * 两行结构：第 1 行「待办」28sp 粗体 + 齿轮 + ＋；第 2 行日期文字 + 非今天后缀 + 回到今天胶囊。
 * **顶栏不得套灰底与描边**（第 9 节第 18 条：灰框的语义是「装待办列表的容器」）。
 *
 * ⚠ 本文件不得出现 `Color(0x...)` 字面量：色值全取自 [Tokens]。
 */
@Composable
fun TodoTopBar(
    dateText: String,
    isToday: Boolean,
    onSettings: () -> Unit,
    onNew: () -> Unit,
    onDateClick: () -> Unit,
    onBackToToday: () -> Unit,
    narrow: Boolean = false,
) {
    // 顶栏两行总高：≥96dp，字体缩放 ≥1.25 时 ≥104dp（30 §2.1 L40 / §9 第 478 条）。
    // 第 1 行固定 [Tokens.Dim.topbarHeight]（56dp），第 2 行 40dp（大字号 48dp）。
    //
    // **结构与原项目对齐**（原项目 `TodoScreen.kt:832-841`）：
    //   外层 Column: `.heightIn(min = 96.dp).padding(horizontal, vertical = space2)`
    //   第 1 行 Row:  `.height(t.topbarHeight)`  ← 标题在这 56dp 内居中
    // 修复前第 1 行直接 `.heightIn(min = 96.dp)`，标题在 96dp 内居中，
    // 导致标题 y1 = 205 而原项目 = 160（低 45px，视觉上偏下、与日期行挤）。
    val fontScaleLarge = LocalConfiguration.current.fontScale >= 1.25f
    val headerMinHeight: Dp = if (fontScaleLarge) 104.dp else 96.dp
    val row2MinHeight: Dp = if (fontScaleLarge) 48.dp else (if (narrow) 40.dp else 48.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = headerMinHeight)
            .padding(vertical = Tokens.Dim.space2),
    ) {
        // ── 第 1 行：标题 + 齿轮 + ＋ ───────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(Tokens.Dim.topbarHeight)
                .padding(start = Tokens.Dim.space4, end = Tokens.Dim.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "待办",
                style = Tokens.Type.display,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            TodoIconHit(
                glyph = Glyph.Settings,
                contentDescription = "打开待办设置",
                onClick = onSettings,
            )
            TodoIconHit(
                glyph = Glyph.Plus,
                contentDescription = "新建待办",
                onClick = onNew,
            )
        }

        // ── 第 2 行：日期 + 后缀 + 回到今天 ─────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = row2MinHeight)
                .padding(start = Tokens.Dim.space4, end = Tokens.Dim.space4),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onDateClick)
                    .semantics { contentDescription = "选择日期，当前 $dateText" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = dateText,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textSecondary,
                    maxLines = if (narrow) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!isToday) {
                    Spacer(Modifier.width(Tokens.Dim.space1))
                    Text(
                        text = "· 非今天",
                        style = Tokens.Type.captionXs,
                        color = Tokens.Color.textTertiary,
                        maxLines = 1,
                    )
                }
            }
            if (!isToday) {
                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .widthIn(min = 48.dp)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                        .background(Tokens.Color.primarySoft)
                        .clickable(onClick = onBackToToday)
                        .padding(horizontal = Tokens.Dim.space2),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "回到今天",
                        style = Tokens.Type.captionXs,
                        color = Tokens.Color.primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 48dp 圆形热区的图标按钮（顶栏与时间轴标题行共用）。 */
@Composable
fun TodoIconHit(
    glyph: Glyph,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = Tokens.Color.icon,
    size: Dp = Tokens.Dim.iconMd,
) {
    Box(
        modifier = Modifier
            .size(Tokens.Dim.touchMin)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(
            glyph = glyph,
            size = size,
            tint = tint,
            contentDescription = null,
        )
    }
}

/**
 * 待办行（30_待办页.md §3.5 上半）。
 *
 * 单行 56dp、带副行 72dp；勾选框热区 48dp / 方框 24dp；右侧时间文本五种组合。
 * 已勾选：标题转三级文字色 + 删除线，勾选框绿底白勾。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TodoRow(
    row: AgendaItem.TodoRow,
    effectiveDone: Boolean,
    sideTime: String?,
    onToggle: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val hasSubtitle = row.subtitle != null
    val minHeight = if (hasSubtitle) Tokens.Dim.listrowHeight2line else Tokens.Dim.listrowMin
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(end = Tokens.Dim.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TodoCheckBox(checked = effectiveDone, onToggle = onToggle)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = Tokens.Dim.space2),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = row.title,
                style = if (hasSubtitle) Tokens.Type.body else Tokens.Type.bodyMedium,
                color = if (effectiveDone) Tokens.Color.textTertiary else Tokens.Color.textPrimary,
                maxLines = if (hasSubtitle) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                textDecoration = if (effectiveDone) TextDecoration.LineThrough else null,
            )
            row.subtitle?.let {
                Text(
                    text = it,
                    style = Tokens.Type.captionXs,
                    color = Tokens.Color.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        sideTime?.let {
            Spacer(Modifier.width(Tokens.Dim.space2))
            Text(
                text = it,
                style = Tokens.Type.captionXs,
                color = if (effectiveDone) Tokens.Color.textDisabled else Tokens.Color.textTertiary,
                maxLines = 1,
            )
        }
    }
}

/** 勾选框：热区 48dp，方框 24dp、圆角 4dp；未选 2dp 描边，已选绿底白勾。 */
@Composable
fun TodoCheckBox(checked: Boolean, onToggle: () -> Unit) {
    Box(
        modifier = Modifier
            .size(Tokens.Dim.touchMin)
            .clickable(onClick = onToggle)
            .semantics {
                contentDescription = if (checked) "标记为未完成" else "标记为完成"
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(Tokens.Dim.checkboxSize)
                .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                .then(
                    if (checked) {
                        Modifier.background(Tokens.Color.success)
                    } else {
                        Modifier.border(Tokens.Dim.borderWidth * 2, Tokens.Color.border, RoundedCornerShape(Tokens.Dim.radiusXs))
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                GlyphIcon(
                    glyph = Glyph.Check,
                    size = Tokens.Dim.checkmarkSize,
                    tint = Tokens.Color.onAccent,
                    contentDescription = null,
                )
            }
        }
    }
}

/**
 * 只读议程行（课程 / 日程，30_待办页.md §3.5 下半）。
 *
 * 4dp 色条、56/72dp、**没有勾选框、没有左滑删除**。
 */
@Composable
fun ReadOnlyAgendaRow(
    title: String,
    subtitle: String?,
    sideTime: String,
    barColor: Color,
    onClick: () -> Unit,
) {
    val minHeight = if (subtitle != null) Tokens.Dim.listrowHeight2line else Tokens.Dim.listrowMin
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clickable(onClick = onClick)
            .padding(start = Tokens.Dim.space4, end = Tokens.Dim.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(if (subtitle != null) 40.dp else 32.dp)
                .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                .background(barColor),
        )
        Spacer(Modifier.width(Tokens.Dim.space2))
        Column(
            modifier = Modifier.weight(1f).padding(vertical = Tokens.Dim.space2),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = Tokens.Type.captionXs,
                    color = Tokens.Color.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(Tokens.Dim.space2))
        Text(
            text = sideTime,
            style = Tokens.Type.captionXs,
            color = Tokens.Color.textTertiary,
            maxLines = 1,
        )
    }
}

/**
 * 当前有事项卡（30_待办页.md §3.4）。
 *
 * **卡片高度必须写成硬限**（第 9 节第 23 条）：卡内那根色条按「填满父高」绘制，
 * 父级高度不确定时会一路撑到整屏，把列表与时间轴一起挤掉。
 */
@Composable
fun CurrentEventCardRow(
    card: com.workspace.timetable.ui.screens.todo.state.CurrentEventCard,
    onClick: () -> Unit,
    tall: Boolean = false,
) {
    val cardHeight: Dp = if (tall) 88.dp else 64.dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Tokens.Dim.space1)
            .height(cardHeight)
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
            .background(Tokens.Color.bgSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = Tokens.Dim.space3, vertical = Tokens.Dim.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // ── 呼吸色条（D40，原项目 `TodoScreen.kt:1457-1474` 逐字）──
        //
        // 规格 C-09:94/:131/:141、M-15:88/:121：**1.6s 往返 100% ↔ 45%，
        // 只作用于竖条**，不作用于整卡与文字。
        //
        // 原项目：
        //   val breath = rememberInfiniteTransition(label = "ongoing-breath")
        //   val breathAlpha by breath.animateFloat(
        //       initialValue = 1f, targetValue = 0.45f,
        //       animationSpec = infiniteRepeatable(
        //           animation = tween(1600, easing = LinearEasing),
        //           repeatMode = RepeatMode.Reverse),
        //       label = "ongoing-breath-alpha")
        //   然后那根 3dp 竖条 `.alpha(breathAlpha)`
        //
        // 修复前是静态 `.background(primary)`，注释却自称「呼吸色条」——
        // 卡片的「此刻正在发生」识别特征消失，变成一条普通静态信息条。
        //
        // 为什么必须只作用于竖条、不作用于整卡：整卡闪会像加载失败的重绘，
        // 文字跟着闪则影响阅读；只有色条脉动才表达「正在发生」而不干扰内容。
        val breath = rememberInfiniteTransition(label = "ongoing-breath")
        val breathAlpha by breath.animateFloat(
            initialValue = 1f,
            targetValue = 0.45f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "ongoing-breath-alpha",
        )
        // 呼吸色条：高 = 卡高 − 16dp
        //
        // ⚠ `graphicsLayer` 必须写在 `background` **之前**：
        // modifier 链是从外到内的，写在 background 之后时那一层 alpha
        // 只作用于「本节点之后绘制的子内容」，而这根 Box 没有子内容——
        // 实测 5 帧像素恒为 68,125,238（完全不动），就是这个原因。
        // 原项目用的是 `.alpha(breathAlpha)`（Modifier.alpha，等价于包一层
        // graphicsLayer 再画 background），本处改用 `Modifier.alpha` 同义且更直白。
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(cardHeight - 16.dp)
                .alpha(breathAlpha)
                .clip(CircleShape)
                .background(Tokens.Color.primary),
        )
        Spacer(Modifier.width(Tokens.Dim.space3))
        // D32：weight(1f) 必须放在外层 Column 上、Text 为 wrap content
        // （对齐原项目 TodoScreen.kt:1476-1488：Text 无 weight，宽度 309px）
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = when (card.kind) {
                    AgendaKind.COURSE -> "正在进行 · 课程 " + card.title
                    AgendaKind.PLAN -> "正在进行 · " + card.title
                    AgendaKind.TODO -> "正在进行 · " + card.title
                },
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            card.rangeText?.let {
                Text(
                    text = it,
                    style = Tokens.Type.captionXs,
                    color = Tokens.Color.textSecondary,
                    maxLines = 1,
                )
            }
            card.remainingText?.let {
                Text(
                    text = it,
                    style = Tokens.Type.micro,
                    color = if (card.remainingUrgent) Tokens.Color.danger else Tokens.Color.textTertiary,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 待办列表卡片外壳（30_待办页.md §2.1）。
 *
 * 装饰顺序必须是「**外边距 → 裁圆角 → 底色 → 描边 → 内边距**」（第 9 节第 19 条）：
 * 若把外边距放在裁圆角之后，描边只会在上下露出两条细线，左右看不到框。
 */
@Composable
fun TodoListCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .padding(horizontal = Tokens.Dim.space2) // ① 外边距
            .clip(RoundedCornerShape(Tokens.Dim.radiusLg)) // ② 裁圆角
            .background(Tokens.Color.bgSubtle) // ③ 底色
            .border(Tokens.Dim.borderWidth, Tokens.Color.border, RoundedCornerShape(Tokens.Dim.radiusLg)) // ④ 描边
            .padding(Tokens.Dim.space1), // ⑤ 内边距
    ) {
        content()
    }
}

/** 行间分割线：左缩进 48dp，1dp，颜色 divider。 */
@Composable
fun TodoRowDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Tokens.Dim.touchMin)
            .height(Tokens.Dim.borderWidth)
            .background(Tokens.Color.divider),
    )
}

/** 列表区错误态（§3.2）。 */
@Composable
fun TodoErrorState(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(Tokens.Dim.space4),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "待办读取失败",
            style = Tokens.Type.bodyMedium,
            color = Tokens.Color.textPrimary,
        )
        Spacer(Modifier.height(Tokens.Dim.space1))
        Text(
            text = "请重试，若持续失败可重启应用",
            style = Tokens.Type.captionXs,
            color = Tokens.Color.textTertiary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Tokens.Dim.space3))
        Box(
            modifier = Modifier
                .heightIn(min = Tokens.Dim.touchMin)
                .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
                .border(Tokens.Dim.borderWidth, Tokens.Color.border, RoundedCornerShape(Tokens.Dim.radiusMd))
                .clickable(onClick = onRetry)
                .padding(horizontal = Tokens.Dim.space4),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "重试", style = Tokens.Type.body, color = Tokens.Color.primary)
        }
    }
}

/** 加载骨架：3 条灰条（§3.2），不得与空态同时出现（第 9 节第 24 条）。 */
@Composable
fun TodoSkeleton() {
    Column(modifier = Modifier.fillMaxWidth().padding(Tokens.Dim.space3)) {
        repeat(3) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.listrowMin),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.6f)
                        .height(12.dp)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                        .background(Tokens.Color.skeleton),
                )
            }
        }
    }
}

/** 空态：勾图标 + 「今天没有待办」+「添加一条」（§3.2）。 */
@Composable
fun TodoEmptyState(onAdd: () -> Unit, narrow: Boolean = false) {
    Column(
        modifier = Modifier.fillMaxSize().padding(Tokens.Dim.space4),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        GlyphIcon(
            glyph = Glyph.Check,
            size = if (narrow) Tokens.Dim.emptyIconSizeNarrow else Tokens.Dim.emptyIconSize,
            tint = Tokens.Color.textTertiary.copy(alpha = 0.4f),
            contentDescription = null,
        )
        Spacer(Modifier.height(Tokens.Dim.space3))
        Text(
            text = "今天没有待办",
            style = Tokens.Type.body,
            color = Tokens.Color.textSecondary,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        Spacer(Modifier.height(Tokens.Dim.space4))
        Text(
            text = "添加一条",
            style = Tokens.Type.bodyMedium,
            color = Tokens.Color.primary,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clickable(onClick = onAdd)
                .padding(horizontal = Tokens.Dim.space2, vertical = Tokens.Dim.space1),
        )
    }
}

/** 已完成分组头（§3.2）：`已完成（N）`，箭头展开 0° / 收起 180°。 */
@Composable
fun CompletedGroupHeader(count: Int, expanded: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = Tokens.Dim.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "已完成（$count）",
            style = Tokens.Type.caption,
            color = Tokens.Color.textSecondary,
            modifier = Modifier.weight(1f),
        )
        GlyphIcon(
            glyph = Glyph.ChevronDown,
            size = Tokens.Dim.iconSm,
            tint = Tokens.Color.textTertiary,
            contentDescription = if (expanded) "收起已完成" else "展开已完成",
        )
    }
}

/** 撤销 / 失败提示条（§2.4）：底部居中，圆角 8dp。 */@Composable
fun TodoToastBar(
    text: String,
    undoable: Boolean,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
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
        if (undoable) {
            Text(
                text = "撤销",
                style = Tokens.Type.caption,
                color = Tokens.Color.onAccent,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable(onClick = onUndo).padding(Tokens.Dim.space1),
            )
        }
    }
}

/** 日期文字（供外部预览用）。 */
internal fun todoDateTextOf(viewDate: String): String = TodoViewDate.dateText(viewDate)

/**
 * 开关：轨道 40×22dp、圆点 18dp、热区 48dp。
 *
 * 三页共用（待办页长按菜单、编辑页提醒渠道、设置页全部开关），因此定义在本文件，
 * **不要在页面文件里再写一个同名开关**——两套开关的参数（轨道高、圆点直径、热区）
 * 只要有一处不同，同一个 App 里就会出现两种手感的开关。
 *
 * ## D40：补轨道色过渡 + 圆点位移（原项目 `FormComponents.kt:108-129`）
 *
 * 修复前用 `contentAlignment = if (checked) CenterEnd else CenterStart` 让圆点
 * **瞬移**，轨道 `background(if (checked) primary else switchOff)` **瞬变**。
 * 于是待办页的开关与设置主页的开关（`WorkspaceSwitch`，带 lerp + 滑动）手感不同。
 *
 * 现在与 `WorkspaceSwitch` 同一套写法：
 * - 轨道色 `lerp(switchOff, primary, progress)`，`tween(durationCheck)`；
 * - 圆点位移用 `animateFloatAsState` 的 progress 乘可移动区间，同一个时长。
 *
 * 为什么不用原项目的两个 `animateDpAsState`：Compose 的 DP 动画与 float 动画
 * 在同一时长下视觉效果等价（本工程 `Cards.kt:482` 已用 float 版验收过），
 * 而 float 版能让两个属性**读同一个值**，不会出现「颜色到位了圆点还在路上」。
 */
@Composable
fun TodoSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(
            durationMillis = Tokens.Motion.durationCheckMs,
            easing = Tokens.Motion.easeStandard,
        ),
        label = "todo-switch-progress",
    )
    Box(
        modifier = Modifier
            .size(Tokens.Dim.touchMin)
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(40.dp)
                .height(22.dp)
                .clip(CircleShape)
                .background(lerp(Tokens.Color.switchOff, Tokens.Color.primary, progress)),
            contentAlignment = Alignment.CenterStart,
        ) {
            // 轨道宽 40dp、圆点 18dp、左右各 2dp 内距 → 可移动区间 = 40 − 18 − 4 = 18dp
            Box(
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .offset(x = 18.dp * progress)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Tokens.Color.bgSurface),
            )
        }
    }
}