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
    Copy(20),
    List(20),
    Clock(20),
    Bell(20),
    Search(16),
    Pencil(24),
    Calendar(24),
    Palette(20),

    /** 刷新/循环 `↻`，20dp（空态大图标处缩放到 64dp 使用）。 */
    Refresh(20),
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
 * @param expanded 仅对 `Glyph.ChevronDown` 有意义：`true` 画成**向上**的箭头（展开态）。
 *
 *   D59 新增。原来课程列表页的分组折叠箭头是**字符** `"›"` / `"⌄"`
 *   （`CourseListScreen.kt:455`），方向、粗细、字形全都不可控，
 *   实测截图里折叠态是一个「›」，与原工程的 `^` 完全不同。
 *
 *   原工程的做法（`GlyphIcons.kt:129-146` 的 `WkChevronDown`）是把两态**做进同一个
 *   图标**，注释写得很清楚：「一处实现两态，避免调用方自己算旋转角（算错就是
 *   『折叠态显示成箭头』那类 bug）」。这里照同一思路，用路径端点翻转实现，
 *   不引入 `rotate` 修饰符（旋转会让线宽在非 90° 时出现视觉粗细不均）。
 */
@Composable
fun GlyphIcon(
    glyph: Glyph,
    modifier: Modifier = Modifier,
    size: Dp = glyph.defaultSizeDp.dp,
    tint: Color = Tokens.Color.icon,
    contentDescription: String? = null,
    expanded: Boolean = false,
) {
    val semanticsModifier = if (contentDescription == null) {
        Modifier.clearAndSetSemantics { }
    } else {
        Modifier.semantics { this.contentDescription = contentDescription }
    }
    Canvas(modifier = modifier.size(size).then(semanticsModifier)) {
        // 线宽 = 尺寸 × 0.09，下限 1.1dp（04 §7.2）
        val strokePx = maxOf(this.size.minDimension * 0.09f, 1.1.dp.toPx())
        drawGlyph(glyph, tint, strokePx, expanded)
    }
}

/**
 * 各图标的矢量路径（04 §7.2「不允许在调用点改线宽」——线宽由 [GlyphIcon] 统一下发）。
 *
 * 全部在 24×24 的视口里定义，再按实际像素缩放；线描、圆头端点与圆角拐角。
 */
private fun DrawScope.drawGlyph(glyph: Glyph, tint: Color, strokePx: Float, expanded: Boolean = false) {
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

        Glyph.ChevronDown -> {
            // D59：两态做进同一个图标（`expanded = true` → 向上箭头）。
            //
            // 原工程 `GlyphIcons.kt:129-146` 的 `WkChevronDown` 注释：
            // 「一处实现两态，避免调用方自己算旋转角（算错就是『折叠态显示成箭头』那类 bug）」。
            // 端点 y 翻转而不是加 `rotate` 修饰符：旋转在非 90° 时会让线宽视觉粗细不均。
            //
            // 展开态（向上）：两端 y=9，顶点 y=5（在端点上方）
            // 折叠态（向下）：两端 y=9，顶点 y=17（在端点下方）
            // 只翻转顶点，两端不动 —— 这样两态的视觉重心一致，切换时不会「跳一下」。
            val tipY = if (expanded) 5f else 17f
            drawPath(
                Path().apply {
                    moveTo(p(4f, 9f).x, p(4f, 9f).y)
                    lineTo(p(12f, tipY).x, p(12f, tipY).y)
                    lineTo(p(20f, 9f).x, p(20f, 9f).y)
                },
                color = tint,
                style = stroke,
            )
        }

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
            // D57：按原工程 `GlyphIcons.kt:330-350` 的 `WkTrash` 重画。
            //
            // 原工程用 `S = 整个边长` 作基准，本文件用 24×24 视口（`p()` 内已乘 s=size/24），
            // 所以把原比例直接乘 24 换算过来即可：
            //   桶盖   y = 0.28·24 = 6.72，x 从 0.18·24 = 4.32 到 0.82·24 = 19.68
            //   提手   x 从 0.38·24 = 9.12 到 0.62·24 = 14.88，y 从 0.18·24 = 4.32 到 6.72
            //   桶身   上宽下窄：(6.72,8.16) → (8.16,19.68) → (15.84,19.68) → (17.28,8.16)
            //   竖纹   两道 x≈10.56 / 13.44，y 从 10.56 到 17.28
            //
            // **竖纹是关键**：原工程注释写着「避免小尺寸下看着像个空杯子」。
            // 此前本工程画的是「矩形桶身 + 瓶盖式提手」且无竖纹，20dp 下是个方盒子。
            // 桶盖
            drawLine(tint, p(4.32f, 6.72f), p(19.68f, 6.72f), strokeWidth = strokePx, cap = StrokeCap.Round)
            // 提手（三段折线形成凸起）
            drawPath(
                Path().apply {
                    moveTo(p(9.12f, 6.72f).x, p(9.12f, 6.72f).y)
                    lineTo(p(9.12f, 4.32f).x, p(9.12f, 4.32f).y)
                    lineTo(p(14.88f, 4.32f).x, p(14.88f, 4.32f).y)
                    lineTo(p(14.88f, 6.72f).x, p(14.88f, 6.72f).y)
                },
                color = tint,
                style = stroke,
            )
            // 桶身（上宽下窄）
            drawPath(
                Path().apply {
                    moveTo(p(6.72f, 8.16f).x, p(6.72f, 8.16f).y)
                    lineTo(p(8.16f, 19.68f).x, p(8.16f, 19.68f).y)
                    lineTo(p(15.84f, 19.68f).x, p(15.84f, 19.68f).y)
                    lineTo(p(17.28f, 8.16f).x, p(17.28f, 8.16f).y)
                },
                color = tint,
                style = stroke,
            )
            // 两道竖纹
            drawLine(tint, p(10.56f, 10.56f), p(10.8f, 17.28f), strokeWidth = strokePx, cap = StrokeCap.Round)
            drawLine(tint, p(13.44f, 10.56f), p(13.2f, 17.28f), strokeWidth = strokePx, cap = StrokeCap.Round)
        }

        Glyph.Info -> {
            drawCircle(tint, radius = 9.5f * s, center = p(12f, 12f), style = stroke)
            drawLine(tint, p(12f, 11f), p(12f, 17f), strokeWidth = strokePx, cap = StrokeCap.Round)
            drawCircle(tint, radius = strokePx * 0.7f, center = p(12f, 7.6f))
        }

        Glyph.Settings -> {
            // D55：改成**齿轮**，不是「两个同心圆」。
            //
            // 原工程 `GlyphIcons.kt:201-222` 的 `WkGear` 注释逐字记着一个真实事故：
            // 「旧画法『细圆环 + 8 根 1 倍粗射线』与 `WkSun` 几乎像素级相同，于是
            // 『设置』和『日间模式』在页面上长成同一个图标」。
            // 结论是：**齿轮的辨识特征是「粗短方齿 + 厚轮体 + 小中心孔」，
            // 太阳是「细长射线 + 细圆环」，两者必须靠粗细和长短区分。**
            //
            // 此前这里只画了两个同心圆（半径 3.4 / 8.6，都是细描边），
            // 既没有齿、也没有内外粗细对比，截图上看就是一个「◎」——
            // 与用户要求的「齿轮设置按钮」不是一个东西（实测顶栏三枚图标里它最扎眼）。
            //
            // 下面按原工程的比例重画（`s` = 画布边长，`strokePx` = 统一线宽）：
            //   · 8 根齿：沿 45° 分布，从 0.29s 到 0.44s，**线宽 ×2.1、平头**
            //   · 轮体：半径 0.26s 的圆环，**线宽 ×1.7**（比齿略细，但明显比默认粗）
            // 中心孔由轮体圆环的内圈自然形成，不再额外画。
            // 原工程以 `s = 整个边长` 为基准；本文件以 `s = size/24`、坐标经 `p()` 缩放，
            // 所以原工程的 `0.29·S` 在这里等于 `0.29 · 24 · s = 6.96·s`。下面统一用 `u(比例)`
            // 换算，避免两套基准混用出错。
            fun r(frac: Float) = 24f * s * frac
            val c = p(12f, 12f)
            repeat(8) { i ->
                val a = Math.toRadians((i * 45).toDouble())
                val dx = kotlin.math.cos(a).toFloat()
                val dy = kotlin.math.sin(a).toFloat()
                drawLine(
                    color = tint,
                    start = androidx.compose.ui.geometry.Offset(c.x + dx * r(0.29f), c.y + dy * r(0.29f)),
                    end = androidx.compose.ui.geometry.Offset(c.x + dx * r(0.44f), c.y + dy * r(0.44f)),
                    strokeWidth = strokePx * 2.1f,
                    cap = StrokeCap.Butt,
                )
            }
            drawCircle(
                color = tint,
                radius = r(0.26f),
                center = c,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokePx * 1.7f),
            )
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

        Glyph.Search -> {
            // D59：课程列表页搜索框的放大镜。
            //
            // 此前那里直接写了个**字符** `"⌕"`（`CourseListScreen.kt:285`）——
            // 字形取决于系统字体、粗细不可控，实测截图里渲染成一个小圆圈，
            // 与原工程的放大镜完全不同。
            //
            // 标准放大镜：镜片是圆环（半径 0.30S，圆心略偏左上），
            // 柄是 45° 的短线段（从镜片边缘 0.52S 处到 0.80S 处）。
            drawCircle(
                tint,
                radius = 24f * s * 0.30f,
                center = p(24f * 0.42f, 24f * 0.42f),
                style = stroke,
            )
            drawLine(
                tint,
                p(24f * 0.62f, 24f * 0.62f),
                p(24f * 0.82f, 24f * 0.82f),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )
        }

        Glyph.Palette -> {
            // D64：课程编辑页「颜色标签」第 1 位（随机色档）。
            //
            // 修复前那里画的是字符 `"?"` —— 单个问号表达不出「多彩/随机」的意思。
            // 原工程用的是彩色四宫格图标（代表调色板）。这里按同一语义画：
            // 2×2 四个圆角小方块，中间留一条缝。
            //
            // 尺寸按 24 视口：每格 9×9，缝 2；整体 20×20 居中（左右各留 2）。
            val cell = 9f
            val gap = 2f
            val radius = 2f
            for (col in 0..1) {
                for (row in 0..1) {
                    val x = 2f + col * (cell + gap)
                    val y = 2f + row * (cell + gap)
                    drawRoundRect(
                        color = tint,
                        topLeft = p(x, y),
                        size = androidx.compose.ui.geometry.Size(cell * s, cell * s),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius * s, radius * s),
                    )
                }
            }
        }

        Glyph.Refresh -> {
            // 空态大图标：一段圆弧 + 一个箭头尖，语义「循环 / 重复」。
            //
            // 原来空态直接用字符 `↻`（`PlanScreen.kt` 的 `iconText = "↻"`），
            // 而那个参数类型是 String —— 字符在 64dp 空态圆里的字面大小、基线、
            // 笔画粗细全由系统字体决定，换个 ROM 就会忽大忽小。
            //
            // 画法：以 (12,12) 为心、半径 7 的圆弧，从 -30° 顺时针扫 280°（留 80° 缺口），
            // 缺口上端补一个箭头尖。arcTo 用 useCenter=false 画开口弧。
            val cx = 12f
            val cy = 12f
            val r = 7f
            drawArc(
                color = tint,
                startAngle = -30f,
                sweepAngle = 280f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(p(cx - r, cy - r).x, p(cx - r, cy - r).y),
                size = androidx.compose.ui.geometry.Size(r * 2 * s, r * 2 * s),
                style = stroke,
            )
            // 箭头尖：在弧的起点（-30°）外侧画两笔，指向切线方向
            val ax = cx + r * kotlin.math.cos(Math.toRadians(-30.0)).toFloat()
            val ay = cy + r * kotlin.math.sin(Math.toRadians(-30.0)).toFloat()
            drawLine(tint, p(ax, ay), p(ax - 3.2f, ay - 1.2f), strokeWidth = strokePx, cap = StrokeCap.Round)
            drawLine(tint, p(ax, ay), p(ax - 1.0f, ay - 3.4f), strokeWidth = strokePx, cap = StrokeCap.Round)
        }

        Glyph.Pencil -> {
            // D61：导入页「手动添加」入口。按原工程 `GlyphIcons.kt:226-238` 的 `WkPencil`：
            // 笔身斜线 + 笔尖三角 + 笔尾短横。原比例 ×24 换算到 24 视口：
            //   笔身 (17.28,6.72) → (9.12,14.88)
            //   笔尖三角 (9.12,14.88) → (5.28,18.72) → (10.56,17.28) 闭合
            //   笔尾 (15.84,5.28) → (18.72,8.16)
            drawLine(tint, p(17.28f, 6.72f), p(9.12f, 14.88f), strokeWidth = strokePx, cap = StrokeCap.Round)
            drawPath(
                Path().apply {
                    moveTo(p(9.12f, 14.88f).x, p(9.12f, 14.88f).y)
                    lineTo(p(5.28f, 18.72f).x, p(5.28f, 18.72f).y)
                    lineTo(p(10.56f, 17.28f).x, p(10.56f, 17.28f).y)
                    close()
                },
                color = tint,
            )
            drawLine(tint, p(15.84f, 5.28f), p(18.72f, 8.16f), strokeWidth = strokePx, cap = StrokeCap.Round)
        }

        Glyph.Calendar -> {
            // D61：导入页「从备份导入」入口。按 Material `Icons.Filled.DateRange` 的语义画：
            // 圆角矩形外框 + 顶部两枚挂环 + 内部三个小圆点（代表「日期格子」）。
            drawRoundRect(
                color = tint,
                topLeft = p(4f, 6.5f),
                size = androidx.compose.ui.geometry.Size(16f * s, 14f * s),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f * s, 2f * s),
                style = stroke,
            )
            // 两枚挂环
            drawLine(tint, p(8.5f, 4f), p(8.5f, 8f), strokeWidth = strokePx, cap = StrokeCap.Round)
            drawLine(tint, p(15.5f, 4f), p(15.5f, 8f), strokeWidth = strokePx, cap = StrokeCap.Round)
            // 内部三个点（横向一排，与原工程 Material 图标同位置）
            drawCircle(tint, radius = 24f * s * 0.05f, center = p(9f, 13.5f))
            drawCircle(tint, radius = 24f * s * 0.05f, center = p(12f, 13.5f))
            drawCircle(tint, radius = 24f * s * 0.05f, center = p(15f, 13.5f))
        }

        Glyph.List -> {
            // D58：周次卡片「已添课程」入口。按原工程 `GlyphIcons.kt:528-535` 的 `WkList`：
            // 三行「小圆点 + 横线」，行间距 0.20S，圆点半径 0.045S，横线从 0.38S 到 0.76S。
            // 换算到 24 视口：y = 7.2 / 12.0 / 16.8；圆点 x=6.24 r=1.08；横线 9.12→18.24。
            for (i in 0 until 3) {
                val y = 24f * (0.30f + i * 0.20f)
                drawCircle(tint, radius = 24f * s * 0.045f, center = p(24f * 0.26f, y))
                drawLine(
                    tint,
                    p(24f * 0.38f, y),
                    p(24f * 0.76f, y),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
            }
        }

        Glyph.Clock -> {
            // D58：周次卡片「上课时间」入口。按原工程 `GlyphIcons.kt:381-387` 的 `WkClock`：
            // 圆环半径 0.36S，两根指针分别指 12 点方向（到 0.30S）与 3 点方向（到 0.68S）。
            drawCircle(tint, radius = 24f * s * 0.36f, center = p(12f, 12f), style = stroke)
            drawLine(tint, p(12f, 12f), p(12f, 24f * 0.30f), strokeWidth = strokePx, cap = StrokeCap.Round)
            drawLine(tint, p(12f, 12f), p(24f * 0.68f, 12f), strokeWidth = strokePx, cap = StrokeCap.Round)
        }

        Glyph.Bell -> {
            // D58：周次卡片「上课提醒」入口。按原工程 `GlyphIcons.kt:391-405` 的 `WkBell`：
            // 钟体是「梯形底 + 三次贝塞尔顶」的闭合路径，外加底下一段铃舌。
            // 换算到 24 视口：(5.76,16.8) → (7.2,13.92) → (7.2,10.08) →
            //                 cubic (7.2,5.28)-(16.8,5.28)-(16.8,10.08) →
            //                 (16.8,13.92) → (18.24,16.8) → close
            drawPath(
                Path().apply {
                    moveTo(p(5.76f, 16.8f).x, p(5.76f, 16.8f).y)
                    lineTo(p(7.2f, 13.92f).x, p(7.2f, 13.92f).y)
                    lineTo(p(7.2f, 10.08f).x, p(7.2f, 10.08f).y)
                    cubicTo(
                        p(7.2f, 5.28f).x, p(7.2f, 5.28f).y,
                        p(16.8f, 5.28f).x, p(16.8f, 5.28f).y,
                        p(16.8f, 10.08f).x, p(16.8f, 10.08f).y,
                    )
                    lineTo(p(16.8f, 13.92f).x, p(16.8f, 13.92f).y)
                    lineTo(p(18.24f, 16.8f).x, p(18.24f, 16.8f).y)
                    close()
                },
                color = tint,
                style = stroke,
            )
            // 铃舌
            drawLine(tint, p(10.56f, 19.2f), p(13.44f, 19.2f), strokeWidth = strokePx, cap = StrokeCap.Round)
        }

        Glyph.Copy -> {
            // D57：新增「复制」图标。按原工程 `GlyphIcons.kt:359-378` 的 `WkCopy`：
            // 两张叠放的纸 —— 后面那张只画左上+右边+下边（留出前面的缺口），
            // 前面那张是完整方框、略偏左下。原比例乘 24 换算到本文件的 24×24 视口：
            //   后张  (0.30,0.24)→(7.2,5.76)  (0.78,0.24)→(18.72,5.76)  (0.78,0.58)→(18.72,13.92)
            //   前张  (0.22,0.42)→(5.28,10.08) … (0.56,0.76)→(13.44,18.24)
            //
            // 在此之前，课程详情浮层的「复制」按钮借用的是 `Glyph.Dice`（圆角方框+
            // 两个点，即骰子），截图上看是个带点的方框、与原工程的叠纸图标完全不同。
            drawPath(
                Path().apply {
                    moveTo(p(7.2f, 5.76f).x, p(7.2f, 5.76f).y)
                    lineTo(p(18.72f, 5.76f).x, p(18.72f, 5.76f).y)
                    lineTo(p(18.72f, 13.92f).x, p(18.72f, 13.92f).y)
                },
                color = tint,
                style = stroke,
            )
            drawPath(
                Path().apply {
                    moveTo(p(5.28f, 10.08f).x, p(5.28f, 10.08f).y)
                    lineTo(p(5.28f, 18.24f).x, p(5.28f, 18.24f).y)
                    lineTo(p(13.44f, 18.24f).x, p(13.44f, 18.24f).y)
                    lineTo(p(13.44f, 10.08f).x, p(13.44f, 10.08f).y)
                    close()
                },
                color = tint,
                style = stroke,
            )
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
 * 顶栏图标（04 §7.2「顶栏图标 24dp」）。
 *
 * **类型边界说明（重要，避免调用方各写一套适配）**：
 * `ui/common` 只有**一个**图标语义枚举 [Glyph]，顶栏不引入第二个窄类型。
 * 因此顶栏的图标参数一律写 `Glyph.Plus` / `Glyph.Back` / `Glyph.Settings` 等，
 * **不存在** `TopBarGlyph` 这个类型（它曾经存在，已按公共 API 责任原则删除——
 * 让调用方在 `Glyph` 与 `TopBarGlyph` 之间来回转换，会把同一个适配问题复制到每个页面）。
 *
 * 绘制由 [GlyphIcon] 承担，尺寸固定 24dp；纯装饰，描述由外层按钮统一给
 * （05 §10.1：图标按钮的内容描述写动作结果，不写图标形状）。
 */
@Composable
internal fun TopBarGlyphIcon(glyph: Glyph) {
    GlyphIcon(glyph = glyph, size = 24.dp, contentDescription = null)
}
