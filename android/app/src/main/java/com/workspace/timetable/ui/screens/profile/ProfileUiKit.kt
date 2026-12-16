package com.workspace.timetable.ui.screens.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 用户与系统簇的**本地最小控件集**。
 *
 * 为什么放在本簇内而不是 `ui/common`：`ui/common` 归 eng-c-design 且本成员无权写入
 * （纪律三「共享路径独占归属」），交付时该目录与契约 `临时\契约\ui-kit.md` 均未出现。
 * 按任务书「缺控件写进回报，不改 ui/common」的口径，这里只实现本簇 8 个路由**实际用到**
 * 的那几个控件，形状与取值全部取自 [Tokens]，**没有任何颜色/字号/圆角/时长字面量**（04 §1 硬约束）。
 *
 * 缺口已在回报第九节登记：eng-c-design 的 `ui/common` 就位后，这些控件可原样替换为同名控件，
 * 调用点参数形状刻意保持一致（`WkMenuRow` / `WkSwitch` / `WkSecondaryTopBar` / `WkCard` 等）。
 */

/** 本簇用到的图形符号。用 Canvas 画而不引图标库：工程未声明 material-icons 依赖（工程根 gradle 不归本成员）。 */
enum class Glyph {
    /** 右向折角 `›`：跳页行。 */
    ChevronRight,

    /** 下向折角 `▾`：就地下拉 / 展开指示。 */
    ChevronDown,

    /** 左向折角 `‹`：顶栏返回。 */
    Back,

    /** 人形：头像占位、用户页签。 */
    Person,

    /** 齿轮：设置行、教务模块行。 */
    Gear,

    /** 信息圆：关于行。 */
    Info,

    /** 下载箭头：数据导入导出行。 */
    Download,

    /** 日历：课程设置行。 */
    Calendar,

    /** 循环箭头：计划日程设置行。 */
    Cycle,

    /** 对勾：待办设置行、复选项、选中标记。 */
    Check,

    /** 铅笔：外观行、昵称编辑。 */
    Pencil,

    /** 分享：数据行。 */
    Share,

    /** 小锁：锁定页签。 */
    Lock,
}

/**
 * 开关圆点与轨道之间的内边距：`(22 − 18) / 2 = 2dp`。
 *
 * 这不是一个独立令牌——`Tokens.Dim.switchKnobSize` 与 `Tokens.Dim.switchTrackHeight`
 * 已经定义了圆点与轨道，2dp 是两者的**算术差**，由这两个令牌算出即可，
 * 不需要也不能再补第 5 个令牌（04 §9 第 11 条：不得让令牌表膨胀出可推导的项）。
 */
@Composable
private fun switchKnobInset(): androidx.compose.ui.unit.Dp =
    (Tokens.Dim.switchTrackHeight - Tokens.Dim.switchKnobSize) / 2

/**
 * 画一个 [Glyph]。
 *
 * @param size 视觉尺寸；热区由调用方外扩到 [Tokens.Dim.touchMin]（05 §0 约定 1）。
 * @param tint 颜色，必须是令牌值。
 * @param stroke 线宽；默认由函数体按图形尺寸算出并夹在 [1dp, 2dp]，保证小图标不糊。
 *   注意：**不能在默认参数里读令牌**——令牌是 @Composable 访问器，默认参数求值处不是
 *   组合上下文，会编译不过。因此这里用 `null` 表示「按默认算法取」，在函数体内解析。
 */
@Composable
fun WkGlyph(
    glyph: Glyph,
    tint: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    stroke: Dp? = null,
) {
    val resolvedStroke: Dp = stroke
        ?: (size / 12).coerceIn(Tokens.Dim.borderWidth, Tokens.Dim.borderWidth * 2)
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val sw = resolvedStroke.toPx()
        // 统一按 24 单位设计格缩放，图形在任意 size 下比例一致。
        val u = w / 24f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, p(x1, y1), p(x2, y2), strokeWidth = sw, cap = StrokeCap.Round)

        when (glyph) {
            Glyph.ChevronRight -> {
                line(10f, 6f, 16f, 12f)
                line(16f, 12f, 10f, 18f)
            }
            Glyph.ChevronDown -> {
                line(6f, 10f, 12f, 16f)
                line(12f, 16f, 18f, 10f)
            }
            Glyph.Back -> {
                line(14f, 6f, 8f, 12f)
                line(8f, 12f, 14f, 18f)
            }
            Glyph.Person -> {
                // **实心人形**，不是描边人形。
                //
                // 原项目头像位用的是 `Icons.Filled.Person`（Material 实心），
                // 新工程原来画「描边圆头 + 描边肩弧」，实测同尺寸下蓝色像素
                // 1345 → 812（少 40%），并排能一眼看出是两种图标。
                //
                // 这里按 Material `Person` 的 24 网格比例**填充**画：头是实心圆
                // （圆心 (12,8)、半径 4），肩是实心半圆（从 y=13 起、宽 16）。
                // 不直接塞 `Icon` 是因为本函数在 Canvas 里按 `size` 缩放，
                // 混一个固定 28dp 的 Icon 会与其它 glyph 的缩放口径不一致。
                drawCircle(tint, radius = 4f * u, center = p(12f, 8f))
                val shoulders = Path().apply {
                    moveTo(4f * u, 20f * u)
                    // 肩弧：以 (12,20) 为底、半径 8 的上半圆
                    quadraticBezierTo(12f * u, 10f * u, 20f * u, 20f * u)
                    close()
                }
                drawPath(shoulders, tint)
            }
            Glyph.Gear -> {
                drawCircle(tint, radius = 4f * u, center = p(12f, 12f), style = Stroke(sw))
                // 八根齿按 45° 均匀分布在半径 7~9.5 之间。
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val c = Math.cos(a).toFloat()
                    val s = Math.sin(a).toFloat()
                    line(12f + c * 7f, 12f + s * 7f, 12f + c * 9.5f, 12f + s * 9.5f)
                }
            }
            Glyph.Info -> {
                drawCircle(tint, radius = 8.5f * u, center = p(12f, 12f), style = Stroke(sw))
                drawCircle(tint, radius = sw * 0.8f, center = p(12f, 7.6f))
                line(12f, 11f, 12f, 16.5f)
            }
            Glyph.Download -> {
                line(12f, 4f, 12f, 15f)
                line(7.5f, 10.5f, 12f, 15f)
                line(12f, 15f, 16.5f, 10.5f)
                line(5f, 19f, 19f, 19f)
            }
            Glyph.Calendar -> {
                drawRoundRect(
                    color = tint,
                    topLeft = p(3.5f, 6f),
                    size = Size(17f * u, 14f * u),
                    cornerRadius = CornerRadius(2.5f * u),
                    style = Stroke(sw),
                )
                line(3.5f, 10.5f, 20.5f, 10.5f)
                line(8f, 3.5f, 8f, 7f)
                line(16f, 3.5f, 16f, 7f)
            }
            Glyph.Cycle -> {
                drawArc(
                    color = tint,
                    startAngle = 40f,
                    sweepAngle = 280f,
                    useCenter = false,
                    topLeft = p(4f, 4f),
                    size = Size(16f * u, 16f * u),
                    style = Stroke(sw, cap = StrokeCap.Round),
                )
                line(17f, 3.5f, 20f, 6.5f)
                line(17f, 9.5f, 20f, 6.5f)
            }
            Glyph.Check -> {
                line(5f, 12.5f, 10f, 17.5f)
                line(10f, 17.5f, 19f, 6.5f)
            }
            Glyph.Pencil -> {
                line(4f, 20f, 7f, 19f)
                line(7f, 19f, 19.5f, 6.5f)
                line(19.5f, 6.5f, 17.5f, 4.5f)
                line(17.5f, 4.5f, 5f, 17f)
                line(5f, 17f, 4f, 20f)
            }
            Glyph.Share -> {
                drawCircle(tint, radius = 2.6f * u, center = p(6f, 12f), style = Stroke(sw))
                drawCircle(tint, radius = 2.6f * u, center = p(18f, 6f), style = Stroke(sw))
                drawCircle(tint, radius = 2.6f * u, center = p(18f, 18f), style = Stroke(sw))
                line(8.4f, 10.8f, 15.6f, 7.2f)
                line(8.4f, 13.2f, 15.6f, 16.8f)
            }
            Glyph.Lock -> {
                drawRoundRect(
                    color = tint,
                    topLeft = p(5.5f, 10.5f),
                    size = Size(13f * u, 9.5f * u),
                    cornerRadius = CornerRadius(1.6f * u),
                    style = Stroke(sw),
                )
                drawArc(
                    color = tint,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = p(8f, 4.5f),
                    size = Size(8f * u, 9f * u),
                    style = Stroke(sw, cap = StrokeCap.Round),
                )
            }
        }
    }
}

/**
 * 二级页顶栏：56dp 高、`‹` + 标题 + 右侧 48dp 占位
 * （41 §2.2 / 42 §2.2 / 43 §3.1 / 44 §3）。
 *
 * @param leftAlign 标题是否左对齐。**两种都在文档里写死了，不能统一**：
 *   关于 / 许可 / 隐私三页是「居中，左对齐」的写法（44 §3 明写「顶栏中部，左对齐」），
 *   而 41 §2.2 与 43 §3.1 明写「居中」。因此由调用方选择。
 * @param trailing 右侧动作。默认 null——文档明确本簇顶栏右侧无控件。
 */
@Composable
fun WkSecondaryTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    leftAlign: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(Tokens.Dim.topbarHeight)
            .background(Tokens.Color.bgPage),
    ) {
        Row(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = Tokens.Dim.space2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(Tokens.Dim.touchMin)
                    .clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                WkGlyph(glyph = Glyph.Back, tint = Tokens.Color.icon, size = Tokens.Dim.iconMd)
            }
            if (leftAlign) {
                Text(
                    text = title,
                    style = Tokens.Type.title,
                    color = Tokens.Color.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!leftAlign) {
            // 居中形态单独画一层，保证与左右 48dp 占位无关地真正居中。
            Text(
                text = title,
                style = Tokens.Type.title,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        Box(modifier = Modifier.align(Alignment.CenterEnd).padding(end = Tokens.Dim.space2)) {
            if (trailing != null) {
                trailing()
            } else {
                // 右侧 48dp 空白占位，保证标题视觉居中（43 §3.1「仅用于标题视觉居中」）。
                Spacer(modifier = Modifier.size(Tokens.Dim.touchMin))
            }
        }
    }
}

/** 顶栏下沿 1dp 分割线（41 §2.2 / 42 §2.2 / 44 §3）。 */
@Composable
fun WkTopBarDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(Tokens.Dim.borderWidth)
            .background(Tokens.Color.divider),
    )
}

/**
 * 卡片外壳：圆角 + 底色 + 1dp 描边（40 §2.5 统计卡 / 41 §2.3 组卡）。
 *
 * 描边用 [drawBehind] 画，不占内容宽度——用「外框 padding + 内底色」的写法会挤掉
 * 1dp 内容宽，长行文字会因此提前一位换行。
 *
 * @param bordered 是否画描边。外观设置页的卡**无描边**（42 §2.3），传 false。
 */
@Composable
fun WkCard(
    modifier: Modifier = Modifier,
    radius: Dp = Tokens.Dim.radiusMd,
    bordered: Boolean = true,
    content: @Composable () -> Unit,
) {
    // 令牌是 @Composable 访问器，而 drawBehind 的 lambda 是普通绘图作用域，
    // 在 lambda 里读令牌会报「@Composable invocations can only happen from the context of
    // a @Composable function」。因此在 Box 这一层先把颜色与线宽取出来。
    val dividerColor = Tokens.Color.divider
    val borderWidth = Tokens.Dim.borderWidth
    Box(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                if (bordered) {
                    drawRoundRect(
                        color = dividerColor,
                        cornerRadius = CornerRadius(radius.toPx()),
                        style = Stroke(width = borderWidth.toPx()),
                    )
                }
            }
            .background(Tokens.Color.bgSurface, RoundedCornerShape(radius)),
    ) {
        content()
    }
}

/** 组内行间分割线，左右各缩进 [inset]（41 §2.3「左右各缩进 16dp」）。 */
@Composable
fun WkRowDivider(inset: Dp = Tokens.Dim.pagePadding, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = inset)
            .height(Tokens.Dim.borderWidth)
            .background(Tokens.Color.divider),
    )
}

/**
 * 菜单 / 入口行：最小高 56dp、左右内边距 16dp、可选左图标、标题 14sp/500、
 * 可选副行 12sp、右侧摘要、行尾箭头（40 §2.6 / 41 §2.4）。
 *
 * 行高一律用 `heightIn(min=)` 表达，**不用固定高**——固定高在系统字体放大时会裁字（05 §1.1）。
 *
 * @param onClick null = 只读行（不响应点击，也不画箭头）。
 * @param showChevron 是否画行尾箭头。危险行传 false（43 §2.4「危险行不画 ›」）。
 * @param summaryMaxWidth 摘要最大宽；41 §2.4 要求 140dp，放开会让长课表名把箭头挤出屏幕。
 * @param enabled false = 整组 40% 透明且不响应（05 §0 约定 3）。
 */
@Composable
fun WkMenuRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    summary: String? = null,
    summaryMaxWidth: Dp? = null,
    icon: Glyph? = null,
    iconTint: Color? = null,
    danger: Boolean = false,
    showChevron: Boolean = true,
    warningDot: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    // 先落成不可变局部量：可空形参在 lambda 里做智能转换会失败，
    // 而 `onClick!!` 在组合期一旦判空失手就是崩溃。这里一次判空、一次使用。
    val action = onClick?.takeIf { enabled }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowMin)
            .alpha(if (enabled) 1f else 0.4f)
            .then(
                if (action != null) Modifier.clickable(role = Role.Button, onClick = action)
                else Modifier,
            )
            .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            WkGlyph(glyph = icon, tint = iconTint ?: Tokens.Color.icon, size = Tokens.Dim.iconMd)
            Spacer(modifier = Modifier.width(Tokens.Dim.space4))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = Tokens.Type.bodyMedium,
                color = when {
                    danger -> Tokens.Color.danger
                    !enabled -> Tokens.Color.textDisabled
                    else -> Tokens.Color.textPrimary
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(Tokens.Dim.space1))
                Text(
                    text = subtitle,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (warningDot) {
            Spacer(modifier = Modifier.width(Tokens.Dim.space3))
            Box(
                modifier = Modifier
                    .size(Tokens.Dim.warningDotSize)
                    .background(Tokens.Color.warning, RoundedCornerShape(Tokens.Dim.radiusFull)),
            )
        }
        if (summary != null) {
            Spacer(modifier = Modifier.width(Tokens.Dim.space3))
            Text(
                text = summary,
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = if (summaryMaxWidth != null) {
                    Modifier.width(summaryMaxWidth)
                } else {
                    Modifier
                },
            )
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(Tokens.Dim.space4))
            trailing()
        }
        if (action != null && showChevron) {
            Spacer(modifier = Modifier.width(Tokens.Dim.space3))
            WkGlyph(
                glyph = Glyph.ChevronRight,
                tint = Tokens.Color.iconSecondary,
                size = Tokens.Dim.iconSm,
            )
        }
    }
}

/**
 * 开关：轨道 40×22dp、圆点 18dp、热区 48dp
 * （41 §2.6 / 42 §2.4「开关 40×22dp、18dp 圆点，热区 48×48dp」）。
 *
 * 不持有状态：状态由调用方传入，写入成功后由数据回流更新（42 §9 第 25 条写失败不回滚）。
 *
 * @param enabled false 时整组 40% 透明且不响应（05 §0 约定 3）。
 */
@Composable
fun WkSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    // ── 开关的过渡必须走动画，不能硬切（本轮修复）──
    //
    // 修复前：轨道色 `if (checked) primary else switchOff`、圆点靠
    // `contentAlignment = if (checked) CenterEnd else CenterStart` 直接跳位。
    // 两个属性都是**无过渡的瞬时切换**，点一下就是「啪」地变色 + 圆点瞬移。
    //
    // 这是全工程四个开关实现里唯一没有动画的一个（另三个：
    // `WorkspaceSwitch` / `TodoSwitch` 用 `animateFloatAsState` + `lerp` + `offset`，
    // `PlanSwitch` 直接用 Material3 `Switch` 自带过渡），
    // 而它恰好挂在**用户页 → 设置**这条最常走的路径上。
    //
    // 现在与 [TodoSwitch] 同款实现：单一 `progress` 驱动
    //   ①轨道色 `lerp(switchOff, primary, progress)`
    //   ②圆点位移 `offset(x = 18.dp * progress)`
    // 可移动区间 = 轨道宽 40 − 圆点 18 − 左右内距各 2 = **18dp**（05 §5.1）。
    //
    // 用 `offset` 而不是 `contentAlignment`：后者是布局参数，切换会触发重新测量、
    // 无法插值；`offset` 是绘制阶段的位移，能逐帧插值。
    val progress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = Tokens.Motion.durationCheckMs,
            easing = Tokens.Motion.easeStandard,
        ),
        label = "wk-switch-progress",
    )
    Box(
        modifier = modifier
            .size(Tokens.Dim.touchMin)
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(role = Role.Switch, enabled = enabled) { onCheckedChange(!checked) },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(Tokens.Dim.switchTrackWidth)
                .height(Tokens.Dim.switchTrackHeight)
                .background(
                    color = androidx.compose.ui.graphics.lerp(
                        Tokens.Color.switchOff,
                        Tokens.Color.primary,
                        progress,
                    ),
                    shape = RoundedCornerShape(Tokens.Dim.radiusFull),
                )
                .padding(switchKnobInset()),
            // 固定 CenterStart，位移完全交给 offset —— 避免对齐方式参与切换
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .offset(x = (Tokens.Dim.switchTrackWidth -
                        Tokens.Dim.switchKnobSize -
                        switchKnobInset() * 2) * progress)
                    .size(Tokens.Dim.switchKnobSize)
                    .background(Tokens.Color.bgSurface, RoundedCornerShape(Tokens.Dim.radiusFull)),
            )
        }
    }
}

/** 居中提示块：空态、加载中、错误态共用（05 §8）。 */
@Composable
fun WkCenteredHint(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Tokens.Color.textTertiary,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(Tokens.Dim.space6),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = text, style = Tokens.Type.body, color = color)
        if (action != null) {
            Spacer(modifier = Modifier.height(Tokens.Dim.space3))
            action()
        }
    }
}

/** 分组标题：12sp/500、三级色、左内边距 2dp、下间距 4dp（42 §2.3 / 43 §2.3）。 */
@Composable
fun WkGroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = Tokens.Type.caption,
        color = Tokens.Color.textTertiary,
        modifier = modifier.padding(
            start = Tokens.Dim.space1,
            bottom = Tokens.Dim.space2,
        ),
    )
}
