package com.workspace.timetable.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 图标语义（自绘矢量，04 §7.1 / §7.2）。
 *
 * 04 §7.1 明确要求「不使用文本字形（`›`、`×`、`⌄`、`✓`）」，因为字形基线随字号漂移、
 * 宽度随字体变化。因此本库的图标一律走 [Glyph] 语义枚举，由 [GlyphIcon] 画成矢量。
 *
 * 缺省尺寸取自 04 §7.2：返回 28dp（周次切换 20）、跳页箭头 20dp（设置行 16）、
 * 就地选择 `▾` 12dp、展开收起 `⌄` 16dp（表头 20）、勾 16dp（角标 12）、关闭 18dp（弹层内 24）、
 * 加号 20dp（浮动按钮 24）、锁 14dp、垃圾桶 18dp、提示条图标 16dp。
 */
enum class Glyph(val defaultSizeDp: Int) {
    /** 返回箭头 `‹`，28dp。 */
    Back(28),

    /** 跳页箭头 `›`，20dp（设置行为 16dp）。 */
    ChevronRight(20),

    /** 展开收起 `⌄`，16dp（表头 20dp）。 */
    ChevronDown(16),

    /** 就地选择 `▾`，12dp（与 `›` 严格互斥，05 §1.5）。 */
    ChevronDownSmall(12),

    /** 勾 `✓`，16dp（卡片角标 12dp）。 */
    Check(16),

    /** 关闭 `×`，18dp（弹层内 24dp）。 */
    Close(18),

    /** 加号 `＋`，20dp（浮动按钮 24dp）。 */
    Plus(20),

    /** 锁，14dp（锁定页签、锁定设置项）。 */
    Lock(14),

    /** 垃圾桶，18dp。 */
    Trash(18),

    /** 提示条信息图标，16dp。 */
    Info(16),

    /** 齿轮（设置）。 */
    Settings(24),

    /** 抽屉 / 菜单按钮。 */
    Menu(24),

    /** 导入。 */
    Import(24),

    /** 骰子（颜色「随机」档，14dp）。 */
    Dice(14),
}

/**
 * 绘制一个语义图标（自绘矢量，04 §7.1 / §7.2）。
 *
 * **笔画规则**（04 §7.2，调用点不得改）：线宽 = 尺寸 × 0.09，下限 1.1dp；端点圆头、拐角圆头；
 * 项目自绘图标一律线描。
 *
 * 无障碍（05 §10.1）：纯装饰图标（行内色条、地点小图标、空态图标）传 `contentDescription = null`
 * 不给描述；功能图标必须写**动作结果**，不写图标形状（如「打开课程表设置」，不是「齿轮」）。
 *
 * @param glyph 图标语义。
 * @param modifier 修饰符。
 * @param size 图标尺寸，默认取 [Glyph.defaultSizeDp]。
 * @param tint 着色，默认 `--color-icon`。
 * @param contentDescription 无障碍描述；`null` 表示纯装饰，不朗读。
 */
@Composable
fun GlyphIcon(
    glyph: Glyph,
    modifier: Modifier = Modifier,
    size: Dp = glyph.defaultSizeDp.dp,
    tint: Color = Tokens.Color.icon,
    contentDescription: String? = null,
) {
    val semanticsModifier = if (contentDescription == null) {
        Modifier.clearAndSetSemantics { }
    } else {
        Modifier.semantics { this.contentDescription = contentDescription }
    }
    Canvas(modifier = modifier.size(size).then(semanticsModifier)) {
        // 线宽 = 尺寸 × 0.09，下限 1.1dp（04 §7.2）
        val strokePx = maxOf(this.size.minDimension * 0.09f, 1.1.dp.toPx())
        drawGlyph(glyph, tint, strokePx)
    }
}

/**
 * 各图标的矢量路径（04 §7.2「不允许在调用点改线宽」——线宽由 [GlyphIcon] 统一下发）。
 *
 * 全部在 24×24 的视口里定义，再按实际像素缩放；线描、圆头端点与圆角拐角。
 */
private fun DrawScope.drawGlyph(glyph: Glyph, tint: Color, strokePx: Float) {
    val s = size.minDimension / 24f
    fun p(x: Float, y: Float) = Offset(x * s, y * s)
    val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)

    when (glyph) {
        Glyph.Back -> drawPath(
            Path().apply {
                moveTo(p(15f, 4f).x, p(15f, 4f).y)
                lineTo(p(7f, 12f).x, p(7f, 12f).y)
                lineTo(p(15f, 20f).x, p(15f, 20f).y)
            },
            color = tint,
            style = stroke,
        )

        Glyph.ChevronRight -> drawPath(
            Path().apply {
                moveTo(p(9f, 4f).x, p(9f, 4f).y)
                lineTo(p(17f, 12f).x, p(17f, 12f).y)
                lineTo(p(9f, 20f).x, p(9f, 20f).y)
            },
            color = tint,
            style = stroke,
        )

        Glyph.ChevronDown -> drawPath(
            Path().apply {
                moveTo(p(4f, 9f).x, p(4f, 9f).y)
                lineTo(p(12f, 17f).x, p(12f, 17f).y)
                lineTo(p(20f, 9f).x, p(20f, 9f).y)
            },
            color = tint,
            style = stroke,
        )

        Glyph.ChevronDownSmall -> drawPath(
            Path().apply {
                moveTo(p(5f, 9.5f).x, p(5f, 9.5f).y)
                lineTo(p(12f, 15.5f).x, p(12f, 15.5f).y)
                lineTo(p(19f, 9.5f).x, p(19f, 9.5f).y)
            },
            color = tint,
            style = stroke,
        )

        Glyph.Check -> drawPath(
            Path().apply {
                moveTo(p(4f, 12.5f).x, p(4f, 12.5f).y)
                lineTo(p(9.5f, 18f).x, p(9.5f, 18f).y)
                lineTo(p(20f, 6.5f).x, p(20f, 6.5f).y)
            },
            color = tint,
            style = stroke,
        )

        Glyph.Close -> drawPath(
            Path().apply {
                moveTo(p(5f, 5f).x, p(5f, 5f).y)
                lineTo(p(19f, 19f).x, p(19f, 19f).y)
                moveTo(p(19f, 5f).x, p(19f, 5f).y)
                lineTo(p(5f, 19f).x, p(5f, 19f).y)
            },
            color = tint,
            style = stroke,
        )

        Glyph.Plus -> drawPath(
            Path().apply {
                moveTo(p(12f, 4f).x, p(12f, 4f).y)
                lineTo(p(12f, 20f).x, p(12f, 20f).y)
                moveTo(p(4f, 12f).x, p(4f, 12f).y)
                lineTo(p(20f, 12f).x, p(20f, 12f).y)
            },
            color = tint,
            style = stroke,
        )

        Glyph.Lock -> {
            // 锁体：圆角矩形
            drawPath(
                Path().apply {
                    moveTo(p(6f, 11f).x, p(6f, 11f).y)
                    lineTo(p(18f, 11f).x, p(18f, 11f).y)
                    lineTo(p(18f, 20f).x, p(18f, 20f).y)
                    lineTo(p(6f, 20f).x, p(6f, 20f).y)
                    close()
                },
                color = tint,
                style = stroke,
            )
            // 锁梁
            drawPath(
                Path().apply {
                    moveTo(p(9f, 11f).x, p(9f, 11f).y)
                    lineTo(p(9f, 8f).x, p(9f, 8f).y)
                    cubicTo(p(9f, 5f).x, p(9f, 5f).y, p(15f, 5f).x, p(15f, 5f).y, p(15f, 8f).x, p(15f, 8f).y)
                    lineTo(p(15f, 11f).x, p(15f, 11f).y)
                },
                color = tint,
                style = stroke,
            )
        }

        Glyph.Trash -> {
            drawLine(tint, p(4f, 7f), p(20f, 7f), strokeWidth = strokePx, cap = StrokeCap.Round)
            drawPath(
                Path().apply {
                    moveTo(p(9f, 7f).x, p(9f, 7f).y)
                    lineTo(p(9f, 4f).x, p(9f, 4f).y)
                    lineTo(p(15f, 4f).x, p(15f, 4f).y)
                    lineTo(p(15f, 7f).x, p(15f, 7f).y)
                },
                color = tint,
                style = stroke,
            )
            drawPath(
                Path().apply {
                    moveTo(p(6f, 7f).x, p(6f, 7f).y)
                    lineTo(p(7f, 20f).x, p(7f, 20f).y)
                    lineTo(p(17f, 20f).x, p(17f, 20f).y)
                    lineTo(p(18f, 7f).x, p(18f, 7f).y)
                },
                color = tint,
                style = stroke,
            )
        }

        Glyph.Info -> {
            drawCircle(tint, radius = 9.5f * s, center = p(12f, 12f), style = stroke)
            drawLine(tint, p(12f, 11f), p(12f, 17f), strokeWidth = strokePx, cap = StrokeCap.Round)
            drawCircle(tint, radius = strokePx * 0.7f, center = p(12f, 7.6f))
        }

        Glyph.Settings -> {
            drawCircle(tint, radius = 3.4f * s, center = p(12f, 12f), style = stroke)
            drawCircle(tint, radius = 8.6f * s, center = p(12f, 12f), style = stroke)
        }

        Glyph.Menu -> {
            drawLine(tint, p(4f, 7f), p(20f, 7f), strokeWidth = strokePx, cap = StrokeCap.Round)
            drawLine(tint, p(4f, 12f), p(20f, 12f), strokeWidth = strokePx, cap = StrokeCap.Round)
            drawLine(tint, p(4f, 17f), p(20f, 17f), strokeWidth = strokePx, cap = StrokeCap.Round)
        }

        Glyph.Import -> {
            drawLine(tint, p(12f, 4f), p(12f, 15f), strokeWidth = strokePx, cap = StrokeCap.Round)
            drawPath(
                Path().apply {
                    moveTo(p(7.5f, 10.5f).x, p(7.5f, 10.5f).y)
                    lineTo(p(12f, 15f).x, p(12f, 15f).y)
                    lineTo(p(16.5f, 10.5f).x, p(16.5f, 10.5f).y)
                },
                color = tint,
                style = stroke,
            )
            drawPath(
                Path().apply {
                    moveTo(p(4f, 17f).x, p(4f, 17f).y)
                    lineTo(p(4f, 20f).x, p(4f, 20f).y)
                    lineTo(p(20f, 20f).x, p(20f, 20f).y)
                    lineTo(p(20f, 17f).x, p(20f, 17f).y)
                },
                color = tint,
                style = stroke,
            )
        }

        Glyph.Dice -> {
            drawRoundRect(
                color = tint,
                topLeft = p(4f, 4f),
                size = androidx.compose.ui.geometry.Size(16f * s, 16f * s),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f * s, 3f * s),
                style = stroke,
            )
            drawCircle(tint, radius = 1.3f * s, center = p(9f, 9f))
            drawCircle(tint, radius = 1.3f * s, center = p(15f, 15f))
        }
    }
}

/**
 * 锁定字号 1.0×（04 §8.2 / 05 §0 约定 10）。
 *
 * 只有三处允许/必须锁死不随系统放大：**顶栏标题**、**课表节次列标**、**时间轴刻度**。
 * 理由：顶栏是唯一有硬高度（56dp）约束的标题，28sp 在 1.3× 下变 36.4sp、行高 46.8sp，
 * 会顶破 56dp 并与右侧图标抢空间；节次列标放大会与课程块错位整整一格。
 *
 * 实现：在子树内提供 `fontScale = 1f` 的 [Density]，**`density` 保持原值**——
 * 只锁字号、不改密度（改密度会让所有 dp 一起变，等于换了台设备，04 §8.2 明令禁止）。
 *
 * 用法：`LockFontScale { Text(title, style = Tokens.Type.title) }`
 */
@Composable
fun LockFontScale(content: @Composable () -> Unit) {
    val current = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density = current.density, fontScale = 1f),
    ) {
        content()
    }
}

/**
 * 顶栏图标到 [Glyph] 的映射（`TopBarGlyph` 定义在 TopBar.kt）。
 *
 * 顶栏图标统一 24dp（04 §7.2「顶栏图标 24dp」），纯装饰——描述由外层按钮统一给
 * （05 §10.1：图标按钮的内容描述写动作结果，不写图标形状）。
 */
@Composable
@ReadOnlyComposable
internal fun TopBarGlyphIcon(glyph: TopBarGlyph) {
    val target = when (glyph) {
        TopBarGlyph.Back -> Glyph.Back
        TopBarGlyph.Menu -> Glyph.Menu
        TopBarGlyph.Close -> Glyph.Close
        TopBarGlyph.Settings -> Glyph.Settings
        TopBarGlyph.Add -> Glyph.Plus
        TopBarGlyph.Import -> Glyph.Import
    }
    GlyphIcon(glyph = target, size = 24.dp, contentDescription = null)
}
