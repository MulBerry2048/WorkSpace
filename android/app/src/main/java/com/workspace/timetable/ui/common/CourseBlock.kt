package com.workspace.timetable.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Course
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 进度条（05 §7.2 / 04 §1.2「进度条」组）。
 *
 * 逐项依据 04 §1.2 与 05 §7：
 * - 线性轨道高 `--progress-height` 4dp、全圆角；填充同高、全圆角；
 * - 轨道色 `--color-bg-subtle`；填充色 `--color-primary`（完成态可传 `success`）；
 * - 不做不确定态（无转圈）；不确定时长用骨架或转圈，**不用进度条**；
 * - 分值 0~1 由调用方保证，越界在此夹取（避免数据漂移造成负宽或溢出）。
 *
 * 关于动画：04 §6 没有为进度条单列时长，因此本组件**不内建动画**——
 * 进度条的「增长」通常来自数据变化，硬塞 160ms 会让快速刷新时的进度条看起来在抖动。
 * 需要动画的调用点在外面用 `animateFloatAsState` 包一层即可。
 *
 * @param progress 0f~1f，越界自动夹取。
 * @param modifier 修饰符。
 * @param color 填充色，默认主色。完成态传 `Tokens.Color.success`。
 * @param trackColor 轨道色，默认 `bgSubtle`。
 */
@Composable
fun ProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color? = null,
    trackColor: Color? = null,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val radius = RoundedCornerShape(Tokens.Dim.radiusFull)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(Tokens.Dim.progressHeight)
            .clip(radius)
            .background(trackColor ?: Tokens.Color.bgSubtle),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(clamped)
                .height(Tokens.Dim.progressHeight)
                .clip(radius)
                .background(color ?: Tokens.Color.primary),
        )
    }
}

/**
 * 带百分比的进度行（05 §7.2「完成度」）。
 *
 * 版式：左侧标签（14/400 二级色）+ 右侧百分比（14/600 主文字色、**等宽数字**），
 * 下方 4dp 进度条，标签与条之间 8dp。
 *
 * 百分比固定整数不带小数：小数会让同一行数字宽度来回变，四张卡并排时会左右跳（04 §3.1）。
 *
 * @param label 左侧标签（如「完成度」）。
 * @param progress 0f~1f。
 * @param modifier 修饰符。
 * @param doneColor 进度到 100% 时的填充色，默认 `success`。
 */
@Composable
fun ProgressRow(
    label: String,
    progress: Float,
    modifier: Modifier = Modifier,
    doneColor: Color? = null,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val complete = clamped >= 1f
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = Tokens.Type.body,
                color = Tokens.Color.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${(clamped * 100).toInt()}%",
                // 等宽数字（04 §3.1）
                style = Tokens.Type.num,
                color = Tokens.Color.textPrimary,
                fontWeight = FontWeight.W600,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(Tokens.Dim.space2))
        ProgressBar(
            progress = clamped,
            color = if (complete) (doneColor ?: Tokens.Color.success) else null,
        )
    }
}

/**
 * 课程色块（05 §7.3 / 04 §2.2 / §2.3）—— 课表格子里的那一块。
 *
 * **这是本项目最容易做错的一个组件**，规则密集，逐条列出：
 *
 * 形状（04 §2.2）：圆角 6dp（取 `radiusSm` 与 6dp 中更接近块尺度的一档，本实现用 6dp 常量注释说明）；
 * 内边距 **4dp**（上下左右统一，不是 8dp）；块间距 2dp 由网格层给，不在本组件内。
 *
 * 三种透明度（04 §2.3，**含义不同、不得混用**）：
 * | 状态 | 透明度 | 常量 |
 * |---|---|---|
 * | 常态 | 92% | `Course.OPACITY_DEFAULT` |
 * | 其他周 | 45% | `Course.OPACITY_OTHER_WEEK` |
 * | 已完成 | 30% | `Course.OPACITY_DONE` |
 * | 按下 | **100%** | `Course.OPACITY_PRESSED`（按下反而更实，这是「确认选中」的反馈） |
 *
 * 92% 常态不是「半透明好看」，而是为了让 2dp 缝隙透出一点页面底，避免相邻同色块糊成一体。
 *
 * 文字（04 §2.3 / 05 §7.3）：
 * - 课程名 `--font-block-title`（12/14/600），**最多 2 行**尾部截断；
 * - 地点 `--font-micro`（11/13/400），1 行尾部截断；
 * - **大字号（fontScale ≥1.25×）时整行隐藏地点**——地点是可省信息，课程名不能省（04 §8.2）；
 * - 同时有地点与节次时**只显示地点**（05 §7.3 明确的取舍）；
 * - 文字色：白字 / 深字两档，用 [Course.TextTone] 表达，默认 `Auto` 由相对亮度算。
 *
 * @param name 课程名。
 * @param colorKey 颜色键。未知键由 `Tokens.Color.ofKey` 回落 slate（渲染口径，见 ui-kit §0.2）。
 * @param modifier 修饰符。
 * @param location 地点（大字号时自动隐藏）。
 * @param periodLabel 节次文字（有地点时不显示）。
 * @param otherWeek 是否其他周（45%）。
 * @param done 是否已完成（30%）。
 * @param pressed 是否按下（100%）。
 * @param tone 文字色档位。
 * @param weekParity 单双周角标：`null` 不显示、`"单"`/`"双"` 显示。
 */
@Composable
fun CourseBlock(
    name: String,
    colorKey: String,
    modifier: Modifier = Modifier,
    location: String? = null,
    periodLabel: String? = null,
    otherWeek: Boolean = false,
    done: Boolean = false,
    pressed: Boolean = false,
    tone: Course.TextTone = Course.TextTone.Auto,
    weekParity: String? = null,
) {
    val metrics = rememberScreenMetrics()
    val baseColor = Tokens.Color.ofKey(colorKey)

    // 四种透明度互斥，优先级 按下 > 已完成 > 其他周 > 常态（04 §2.3）
    val alpha = when {
        pressed -> Course.OPACITY_PRESSED
        done -> Course.OPACITY_DONE
        otherWeek -> Course.OPACITY_OTHER_WEEK
        else -> Course.OPACITY_DEFAULT
    }
    val textColor = resolveCourseTextColor(tone, baseColor)

    // 大字号时隐藏地点行（04 §8.2）
    val showLocation = location != null && !metrics.fontScaleTier.isLarge

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(baseColor.copy(alpha = alpha))
            // 内边距 4dp（04 §2.2，不是 8dp）
            .padding(4.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = name,
                style = Tokens.Type.blockTitle,
                color = textColor,
                fontWeight = FontWeight.W600,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            when {
                showLocation -> Text(
                    text = location,
                    style = Tokens.Type.micro,
                    color = textColor.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 无地点时才显示节次（05 §7.3）
                periodLabel != null && location == null -> Text(
                    text = periodLabel,
                    style = Tokens.Type.micro,
                    color = textColor.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // 单双周角标：右上角（05 §7.3）
        if (weekParity != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Tokens.Color.bgSurface.copy(alpha = 0.9f))
                    .padding(horizontal = 2.dp, vertical = 1.dp),
            ) {
                Text(
                    text = weekParity,
                    style = Tokens.Type.captionXxs,
                    color = Tokens.Color.textPrimary,
                    maxLines = 1,
                )
            }
        }
        // 已完成勾：右下角 12dp（05 §7.3）
        if (done) {
            Box(modifier = Modifier.align(Alignment.BottomEnd)) {
                GlyphIcon(
                    glyph = Glyph.Check,
                    size = 12.dp,
                    tint = textColor,
                    contentDescription = null,
                )
            }
        }
    }
}

/**
 * 课程块文字取色（04 §2.3）。
 *
 * `Auto` 的口径：用 WCAG 相对亮度公式算底色亮度，**对比度选白字还是深字**，
 * 阈值取 [Course.AUTO_CONTRAST_THRESHOLD]（3.0）。不靠硬编码「哪个色配白字」——
 * 色板会随主题与后续调整变化，硬编码必错。
 *
 * `White` / `Dark` 是用户显式指定，直接采用；`Custom` 在本组件里按 `Auto` 处理
 * （自定义色需要调用方自己传色，本组件不接收任意 Color 以守住「颜色只来自令牌」）。
 */
@Composable
private fun resolveCourseTextColor(tone: Course.TextTone, background: Color): Color =
    when (tone) {
        Course.TextTone.White -> Course.inkWhite
        Course.TextTone.Dark -> Course.inkDark
        Course.TextTone.Custom, Course.TextTone.Auto -> {
            val contrastWithWhite = contrastRatio(background, Course.inkWhite)
            val contrastWithDark = contrastRatio(background, Course.inkDark)
            if (contrastWithWhite >= contrastWithDark) Course.inkWhite else Course.inkDark
        }
    }

/**
 * WCAG 2.1 相对亮度（sRGB 传输函数，**不是**简单 gamma 2.2 近似）。
 *
 * 公式：每个通道先按 c ≤ 0.03928 ? c/12.92 : ((c+0.055)/1.055)^2.4 线性化，
 * 再取 0.2126·R + 0.7152·G + 0.0722·B。
 */
private fun relativeLuminance(color: Color): Float {
    fun channel(c: Float): Float {
        val v = c.coerceIn(0f, 1f)
        return if (v <= 0.03928f) v / 12.92f else {
            val base = (v + 0.055f) / 1.055f
            // base^2.4 = exp(2.4 · ln base)，用 Math.pow 保证精度
            Math.pow(base.toDouble(), 2.4).toFloat()
        }
    }
    return 0.2126f * channel(color.red) + 0.7152f * channel(color.green) + 0.0722f * channel(color.blue)
}

/** WCAG 对比度：(L_lighter + 0.05) / (L_darker + 0.05)，范围 1~21。 */
private fun contrastRatio(a: Color, b: Color): Float {
    val la = relativeLuminance(a)
    val lb = relativeLuminance(b)
    val lighter = maxOf(la, lb)
    val darker = minOf(la, lb)
    return (lighter + 0.05f) / (darker + 0.05f)
}

/**
 * 统计卡数值块（05 §7.1 / 10 §5）。
 *
 * 版式：上方数值（`--font-display` 28/36/700、**等宽数字**）+ 单位（14/400 三级色，贴数值底部），
 * 下方标签（12/400 三级色）；数值与标签间距 4dp。
 *
 * 数值用等宽数字是硬要求：统计页四张卡并排，`,` / `%` / 位数变化会让数字左右跳。
 *
 * @param value 数值文字（已格式化好，如「12」「83」）。
 * @param label 标签（如「本周课程」）。
 * @param modifier 修饰符。
 * @param unit 单位（如「门」「%」）。`null` 不显示。
 * @param valueColor 数值色，默认主文字色。
 */
@Composable
fun StatValueBlock(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    valueColor: Color? = null,
) {
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                // 等宽数字（04 §3.1）
                style = Tokens.Type.tabular(Tokens.Type.display),
                color = valueColor ?: Tokens.Color.textPrimary,
                fontWeight = FontWeight.W700,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (unit != null) {
                Spacer(Modifier.width(2.dp))
                Text(
                    text = unit,
                    style = Tokens.Type.body,
                    color = Tokens.Color.textTertiary,
                    maxLines = 1,
                    // 贴数值底部（05 §7.1）
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = Tokens.Type.caption,
            color = Tokens.Color.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
