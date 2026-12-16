package com.workspace.timetable.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 居中对话框（01 术语表「对话框」/ 05 §3.2「居中对话框」/ 04 §4.5）。
 *
 * 术语边界（01 §术语表）：对话框 = **一种必须做选择的模态框**，按钮区最多三枚，
 * 危险动作的按钮用危险色。这与「浮层」「底部弹层」是三个不同容器，不得互相顶替（05 §3.1 必须）。
 *
 * 尺寸（05 §3.2 / 04 §4.5）：屏宽 ≥600dp 取 480dp；<360dp 取屏宽 × 0.92；其余 320dp。
 * 圆角 16dp；阴影 4dp（`--shadow-popup`）；四边内边距 24dp。
 *
 * 内部间距（05 §3.2）：
 * - 标题 18/24/600 主文字色，最多 2 行；正文与标题间距 12dp，14/20 二级色；
 * - 正文 / 按钮区间距 24dp；
 * - 按钮区右对齐，按钮间 4dp；
 * - 按钮高 40dp、最小宽 64dp、左右内边距 16dp、圆角 8dp；
 * - 按钮文字 14/20；确认按钮 **500（非 600）**，取消按钮二级色、危险按钮危险色、主按钮主色；
 * - **无标题时不渲染标题、也不渲染标题下的那段固定间距**（卡片高度随之收紧，不留死白）。
 *
 * 按钮位置约定（05 §2.8）：三选一时从左到右固定顺序 `dismissText` / `thirdText` / `confirmText`，
 * 即「安全关闭位 / 破坏性动作位 / 最终动作位」。破坏性动作在中间、安全关闭在最左、
 * 最终动作用主色或危险色在最右。本应用四张编辑页统一为两颗：左「放弃修改」、右「保存并返回」。
 *
 * 置灰（05 §3.2）：文字转 `--color-text-disabled` + 整按钮 40% 不透明 + 不响应点击，
 * **不得隐藏按钮**。
 *
 * 不在本组件的范围内（由 [ModalOverlay] / [WorkspaceDialog] 宿主承担）：
 * - 遮罩点击关闭（默认关闭，危险态锁死）、
 * - 弹出后前 250ms 不响应遮罩点击（05 §11 第 17 条）、
 * - 返回键拦截。
 *
 * @param title 标题。`null` 表示无标题（此时不渲染标题与其下间距）。
 * @param body 正文。
 * @param confirmText 最终动作文案。必填。
 * @param onConfirm 最终动作回调。
 * @param dismissText 安全关闭位文案（如「取消」「继续编辑」）。`null` 表示单动作形态。
 * @param onDismiss 安全关闭回调。
 * @param thirdText 破坏性动作位文案（如「放弃修改」）。位于中间。
 * @param onThird 破坏性动作回调。
 * @param confirmStyle 最终动作样式：主色 / 危险色。
 * @param confirmEnabled 最终动作是否可用（置灰而非隐藏）。
 */
@Composable
fun DialogCard(
    title: String?,
    body: String,
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    thirdText: String? = null,
    onThird: (() -> Unit)? = null,
    confirmStyle: DialogButtonStyle = DialogButtonStyle.Primary,
    confirmEnabled: Boolean = true,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val metrics = rememberScreenMetrics()
    val width = metrics.m.dialogWidth(Tokens.Dim.dialogWidth, metrics.screenWidthDp)

    // ── D40：危险确认框的「注意」脉冲（原项目 `OverlayComponents.kt:562-574` / `C-27:76`）──
    //
    // 原项目场景：删除类确认框**首次出现**时，遮罩先暗一下再亮回来
    // （0.96 → 1，120ms + 160ms），提醒用户「这是危险操作」。
    // 修复前危险框与普通框长得一模一样，没有任何视觉强调。
    //
    // 为什么脉冲做在**卡片**上而不是遮罩上：
    // 新工程的 `ConfirmDialog` 没有自带遮罩（遮罩在调用方的 `Dialog`/`ModalOverlay` 里），
    // 而 `Scrim` 组件全库 0 调用点。把脉冲做在遮罩上要改 21 个调用点；
    // 做在卡片上只改这一个共同壳，且「卡片轻微暗一下」的观感与原项目一致
    // （原项目也是让遮罩与卡片读同一个 progress，视觉上是整块暗一下）。
    //
    // 只有**危险**动作才脉冲（`confirmStyle == Danger`）：普通保存确认不该有警示感。
    val isDanger = confirmStyle == DialogButtonStyle.Danger
    val pulse = remember { androidx.compose.animation.core.Animatable(1f) }
    if (isDanger) {
        LaunchedEffect(Unit) {
            // 首次出现：先压到 0.96（120ms），再回 1（160ms）。原项目参数逐字。
            pulse.animateTo(
                targetValue = 0.96f,
                animationSpec = tween(120),
            )
            pulse.animateTo(
                targetValue = 1f,
                animationSpec = tween(160),
            )
        }
    }

    Column(
        modifier = modifier
            .width(width)
            .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
            .background(Tokens.Color.bgSurface)
            // 用 `alpha` 而不是 `graphicsLayer`：这里要连背景一起变暗，
            // 且必须放在 background **之后**作用整块（与 TodoComponents 那次相反——
            // 那次是给「无子内容的色条」加 alpha，必须前置）。
            .alpha(pulse.value)
            .padding(Tokens.Dim.space7),
    ) {
        if (title != null) {
            Text(
                text = title,
                style = Tokens.Type.dialogTitle,
                color = Tokens.Color.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            // 无标题时不渲染这段固定间距（05 §3.2 必须）
            Spacer(Modifier.height(Tokens.Dim.space4))
        }
        // 正文不限行、不截断（04 §3.5「对话框正文不限」）
        Text(
            text = body,
            style = Tokens.Type.body,
            color = Tokens.Color.textSecondary,
        )
        if (content != null) {
            Spacer(Modifier.height(Tokens.Dim.space4))
            content()
        }
        Spacer(Modifier.height(Tokens.Dim.space7))
        DialogButtons(
            confirmText = confirmText,
            onConfirm = onConfirm,
            dismissText = dismissText,
            onDismiss = onDismiss,
            thirdText = thirdText,
            onThird = onThird,
            confirmStyle = confirmStyle,
            confirmEnabled = confirmEnabled,
        )
    }
}

/**
 * 对话框按钮区（05 §3.2 / §2.8）。
 *
 * 右对齐、按钮间 4dp；按钮高 40dp、最小宽 64dp、左右内边距 16dp、圆角 8dp；
 * 顺序固定：安全关闭位（左）/ 破坏性动作位（中）/ 最终动作位（右）。
 */
@Composable
fun DialogButtons(
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    thirdText: String? = null,
    onThird: (() -> Unit)? = null,
    confirmStyle: DialogButtonStyle = DialogButtonStyle.Primary,
    confirmEnabled: Boolean = true,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (dismissText != null && onDismiss != null) {
            DialogButton(
                label = dismissText,
                onClick = onDismiss,
                style = DialogButtonStyle.Secondary,
            )
        }
        if (thirdText != null && onThird != null) {
            DialogButton(
                label = thirdText,
                onClick = onThird,
                style = DialogButtonStyle.Danger,
            )
        }
        DialogButton(
            label = confirmText,
            onClick = onConfirm,
            style = confirmStyle,
            enabled = confirmEnabled,
        )
    }
}

/** 对话框按钮样式（05 §3.2：取消二级色、危险危险色、主按钮主色）。 */
enum class DialogButtonStyle {
    /** 最终动作（主色）。 */
    Primary,

    /** 安全关闭位（二级色）。 */
    Secondary,

    /** 破坏性动作（危险色）。 */
    Danger,
}

/**
 * 对话框按钮（05 §3.2）：高 40dp、最小宽 64dp、左右内边距 16dp、圆角 8dp、文字 14/20/500。
 */
@Composable
fun DialogButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: DialogButtonStyle = DialogButtonStyle.Primary,
    enabled: Boolean = true,
) {
    val color = when {
        // 置灰：文字转禁用色 + 整按钮 40% 不透明（05 §3.2），不得隐藏按钮
        !enabled -> Tokens.Color.textDisabled
        style == DialogButtonStyle.Secondary -> Tokens.Color.textSecondary
        style == DialogButtonStyle.Danger -> Tokens.Color.danger
        else -> Tokens.Color.primary
    }
    Box(
        modifier = modifier
            .heightIn(min = Tokens.Dim.dialogButtonHeight)
            .widthIn(min = 64.dp)
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .then(
                if (enabled) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier.alpha(0.4f)
                },
            )
            .padding(horizontal = Tokens.Dim.space5),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = Tokens.Type.body,
            color = color,
            // 确认按钮 500，非 600（05 §3.2）
            fontWeight = androidx.compose.ui.text.font.FontWeight.W500,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 确认框（05 §0 约定 5：破坏性动作必须二次确认，**确认按钮文案写动词，不写「确定」**）。
 *
 * 这是 [DialogCard] 的一个语义收窄版本，不引入新的视觉：
 * - 标题与正文照常；
 * - 最终动作使用危险色（删除类）；
 * - 安全关闭位文案默认「取消」。
 *
 * 约定 5 的落地方式：[confirmText] 由调用方传入**动词**（如「删除」「清空」「放弃修改」），
 * 本组件不提供「确定」这个默认值，避免把「用户不知道自己确认了什么」的坑留在默认参数里。
 *
 * @param title 标题。
 * @param body 正文。
 * @param confirmVerb **动词**文案（必填，无默认值）。
 * @param onConfirm 确认回调。
 * @param onCancel 取消回调。
 * @param dangerous 是否危险动作（决定确认按钮颜色）。
 */
@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmVerb: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    dangerous: Boolean = true,
    confirmEnabled: Boolean = true,
    cancelText: String = "取消",
) {
    DialogCard(
        title = title,
        body = body,
        confirmText = confirmVerb,
        onConfirm = onConfirm,
        modifier = modifier,
        dismissText = cancelText,
        onDismiss = onCancel,
        confirmStyle = if (dangerous) DialogButtonStyle.Danger else DialogButtonStyle.Primary,
        confirmEnabled = confirmEnabled,
    )
}

/**
 * 底部弹层外壳（01 术语表「底部弹层」/ 05 §3.2 / §3.7 / 04 §4.5）。
 *
 * 术语边界（01 §术语表）：底部弹层 = 从屏幕底部上滑出现、可下滑关闭的一种浮层，
 * 用于**「选一个动作」而不是「填一张表」**。05 §3.1 又补一句：不得用于「是非问句的二次确认」
 * （那是居中对话框）。
 *
 * 尺寸（05 §3.2）：满屏宽、左右无外边距；高上限 = 屏高 × 0.88；仅左上/右上 16dp 圆角；
 * 阴影 2dp（`--shadow-sheet`）；内容区左右 16dp；底栏四边 16dp。
 *
 * 把手（05 §3.7）：可见把手 32×4dp、全圆角、`--color-handle`、上边距 8dp；
 * 热区 **80dp × 48dp**（不得用 32dp 做热区，命中率极低）。
 *
 * 三条「必须」（05 §3.2 / §11 第 15 条）：
 * 1. 内容区必须有**确定的高度上限**（屏高 × 0.88 − 标题行 − 底栏 − 手势区），且**不小于 96dp**
 *    ——给滚动容器不受限的高度约束会直接崩溃（长内容必现，表现为「一点进去就闪退」）；
 * 2. 底栏高 72dp（上下各 16dp + 按钮 40dp），与内容区之间 1dp `--color-divider` 上边线，
 *    **底栏不随内容滚动**；
 * 3. 标题行 56dp。
 *
 * 不在本组件范围内（由宿主 [ModalOverlay] 承担）：遮罩、进出动画、返回键拦截、下滑关闭手势。
 *
 * @param title 标题。`null` 表示无标题行。
 * @param content 内容区（可滚动）。
 * @param footer 底部操作区（高 72dp 由本组件保证）。
 */
@Composable
fun BottomSheetShell(
    modifier: Modifier = Modifier,
    title: String? = null,
    showHandle: Boolean = true,
    onHandleClick: (() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val metrics = rememberScreenMetrics()
    val maxHeight = metrics.m.sheetMaxHeight(metrics.screenHeightDp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .clip(RoundedCornerShape(topStart = Tokens.Dim.radiusLg, topEnd = Tokens.Dim.radiusLg))
            .background(Tokens.Color.bgSurface),
    ) {
        if (showHandle) {
            // 把手 32×4dp，热区 80×48dp（05 §3.7）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .then(
                        if (onHandleClick != null) {
                            Modifier.clickable(role = Role.Button, onClick = onHandleClick)
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(Tokens.Dim.sheetHandle)
                        .height(4.dp)
                        .clip(RoundedCornerShape(Tokens.Dim.radiusFull))
                        .background(Tokens.Color.handle),
                )
            }
        }
        if (title != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = Tokens.Type.title,
                    color = Tokens.Color.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        // 内容区：必须有确定的高度上限（05 §11 第 15 条），上下限都在这里给死
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .heightIn(min = 96.dp)
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(horizontal = Tokens.Dim.space5),
            content = content,
        )
        if (footer != null) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.borderWidth)
                    .background(Tokens.Color.divider),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp)
                    .padding(Tokens.Dim.space5),
                contentAlignment = Alignment.Center,
            ) {
                footer()
            }
        }
    }
}

/** 内容区可滚动（底部弹层的内容超出时滚动，标题与底栏固定）。 */
/**
 * 底部弹层的动作行（01 §术语表：「用户页头像操作弹层（标题「头像」，行「更换头像」「删除头像」）」）。
 *
 * 05 §3.1 的用途约束是「选一个动作」，所以这里只提供**动作行**，不提供表单字段。
 *
 * @param label 动作文案。
 * @param onClick 点击。
 * @param dangerous 是否危险动作（删除类用危险色）。
 */
@Composable
fun SheetActionRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dangerous: Boolean = false,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.touchMin)
            .then(
                if (enabled) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = label,
            style = Tokens.Type.body,
            color = when {
                !enabled -> Tokens.Color.textDisabled
                dangerous -> Tokens.Color.danger
                else -> Tokens.Color.textPrimary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 遮罩（05 §3.3）。
 *
 * **硬规则**（04 §2.2）：遮罩只有两种，弹层与对话框用 `--color-bg-scrim`（亮 32% / 暗 56%），
 * 抽屉用 `--color-scrim-drawer`（亮 40% / 暗 60%）。**两者不得混用**，也不得「拿一个令牌再改 alpha」
 * ——那会让颜色无法追溯。
 *
 * 锚定浮层**无遮罩**（05 §3.3 必须：遮罩会把「弹出的卡」与「触发它的按钮」切成两块）。
 *
 * @param drawer 是否抽屉遮罩（决定用哪个令牌）。
 * @param onClick 点击遮罩。
 * @param onScrimClickEnabled 危险确认态下遮罩要**吃掉点击但什么都不做**（05 §11 第 18 条），
 *   因此这里用「可点但不回调」表达；传 `null` 表示完全消费点击。
 */
@Composable
fun Scrim(
    modifier: Modifier = Modifier,
    drawer: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val color = if (drawer) Tokens.Color.scrimDrawer else Tokens.Color.bgScrim
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(color)
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    // 危险态：吃掉点击但什么都不做（不得穿透到下面页面）
                    Modifier.clickable(role = Role.Button) { }
                },
            ),
    )
}
