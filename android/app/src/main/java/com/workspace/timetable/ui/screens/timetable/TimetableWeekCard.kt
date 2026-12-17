package com.workspace.timetable.ui.screens.timetable

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import com.workspace.timetable.ui.common.ProgressBar
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 周次卡片（M-06）——D58 补，原工程 `CourseTableScreen.kt:6396-6622`。
 *
 * ## 为什么要有这张卡
 *
 * 原工程点顶栏齿轮弹出的是**这张卡**，而不是直接进课表设置页。
 * 卡片把「现在在第几周 / 学期进度 / 当前课表 / 四个常用入口」收在一处，
 * 用户的说法是「在课程表点开的设置里」——它承担的正是「课表页设置」这个角色。
 *
 * 本工程此前点齿轮**直接跳课表设置页**，于是这张卡里的四宫格入口
 * （已添课程 / 上课时间 / 课表设置 / 上课提醒）中有几个完全没有其它入口可达。
 *
 * ## 卡片结构（自上而下，与原工程逐项对应）
 *
 * 1. 标题带：「未设置开学时间」或「学期进度」+（非本周时）「回到本周」+「跳转到」
 * 2. 「第 X 周」居中大字
 * 3. 可拖拽进度条：拖动时跟手指切周、每换一周震一次、松手对齐
 * 4. 课表摘要小卡：左侧 3dp 主色条 + 课表名 + 「切换」
 * 5. 1dp 分隔线
 * 6. 四宫格入口
 *
 * ## 与原工程的一处刻意差异
 *
 * 原工程用 `WkProgressBar` + 自己挂 `pointerInput`；本工程 `ProgressBar` 是纯展示组件，
 * 手势同样挂在外层。两者等价，因此没有新增进度条实现。
 *
 * @param currentWeek 当前显示周（拖动中传手指所指那一周）
 * @param semesterWeeks 学期总周数
 * @param hasStartDate 是否设置了开学时间（决定标题带文案与进度条是否可拖）
 * @param isThisWeek 当前周是否就是系统本周（决定「回到本周」是否渲染）
 * @param timetableName 当前课表名（空串显示「未创建课表」）
 * @param onScrubWeek 拖动中逐周回调（要求**立刻**把课表滑到该周，无动画）
 * @param onPickWeek 松手/点按回调（走带快速动画的跳周）
 * @param onBackToThisWeek 回到系统本周
 * @param onOpenWeekPicker 打开周选择弹层
 * @param onOpenDrawer 打开课表切换抽屉
 * @param onOpenCourseList 已添课程
 * @param onOpenTimetableList 上课时间
 * @param onOpenCourseSettings 课表设置
 * @param onOpenReminderSettings 上课提醒
 * @param onHaptic 每换一周触发一次震动（由调用点决定是否启用）
 */
@Composable
fun TimetableWeekCard(
    currentWeek: Int,
    semesterWeeks: Int,
    hasStartDate: Boolean,
    isThisWeek: Boolean,
    timetableName: String,
    onScrubWeek: (Int) -> Unit,
    onPickWeek: (Int) -> Unit,
    onBackToThisWeek: () -> Unit,
    onOpenWeekPicker: () -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenCourseList: () -> Unit,
    onOpenTimetableList: () -> Unit,
    onOpenCourseSettings: () -> Unit,
    onOpenReminderSettings: () -> Unit,
    onHaptic: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val total = semesterWeeks.coerceIn(1, 30)
    // 未设置开学时间时进度条压在 0（原工程 `ratio = if (noStartDate) 0f else …`）
    val ratio = if (hasStartDate) (currentWeek.toFloat() / total).coerceIn(0f, 1f) else 0f

    // 拖动中的周号：null = 没在拖，显示的周跟 currentWeek 走。
    // 拖动时**显示手指所指那一周**（原工程用户原话「滑条上面要显示当前滑条对应的位置是
    // 『X周』」），松手后自然回到真实周。
    var dragWeek by remember { mutableStateOf<Int?>(null) }
    val shownRatio = dragWeek?.let { (it.toFloat() / total).coerceIn(0f, 1f) } ?: ratio

    Column(modifier = modifier.fillMaxWidth()) {
        // ── 1 标题带 ──────────────────────────────────────────────────
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (hasStartDate) "学期进度" else "未设置开学时间",
                style = Tokens.Type.caption,
                color = Tokens.Color.textSecondary,
                modifier = Modifier.weight(1f),
            )
            // 「回到本周」仅非本周时渲染：是本周时不占位，标题带布局不跳动
            // （原工程 `M-06 §3/§4`，第 21 轮用户 m32988）。
            if (!isThisWeek) {
                CardTextAction(text = "回到本周", onClick = onBackToThisWeek)
                Spacer(Modifier.width(Tokens.Dim.space4))
            }
            // 原工程第 54 轮把「修改当前周」改口径为「跳转到」：
            // 这个动作是「跳到某一周」，不是「修改」某个持久配置。
            CardTextAction(text = "跳转到", onClick = onOpenWeekPicker)
        }

        Spacer(Modifier.height(Tokens.Dim.space4))

        // ── 2 「第 X 周」 ────────────────────────────────────────────
        Text(
            text = "第 ${dragWeek ?: currentWeek} 周",
            style = Tokens.Type.bodyMedium,
            color = Tokens.Color.textPrimary,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Tokens.Dim.space2))

        // ── 3 可拖拽进度条 ───────────────────────────────────────────
        //
        // 手势换算只写一次：`x / 宽 × 总周数 + 1`，夹到 1..total。
        //
        // 拖动与点按分两个 pointerInput：
        //   · 拖动走 `onScrubWeek`（**直接定位、无动画**）——原工程口径是
        //     「在滑动滑块的时候就同步滑动课程表」，要的是即时跟手；
        //   · 点按走 `onPickWeek`（带快速动画）。
        //   两者同时跑会打架，所以必须分开。
        //
        // 震动只在**周号真的变化**时触发，不是每个像素位移都触发
        // （原工程：「每个像素都回调会让振动连成一片、课表抖成筛子」）。
        ProgressBar(
            progress = shownRatio,
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(total) {
                    if (total <= 0) return@pointerInput
                    fun weekAt(x: Float): Int =
                        ((x / size.width) * total).toInt().plus(1).coerceIn(1, total)
                    detectHorizontalDragGestures(
                        onDragStart = { off ->
                            val w = weekAt(off.x)
                            if (w != dragWeek) {
                                dragWeek = w
                                onScrubWeek(w)
                                onHaptic()
                            }
                        },
                        onDragEnd = {
                            dragWeek?.let { w ->
                                dragWeek = null
                                // 松手后再走一次对齐动画，把可能差半格的位移摆正
                                onPickWeek(w)
                            }
                        },
                        onDragCancel = { dragWeek = null },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val w = weekAt(change.position.x)
                            if (w != dragWeek) {
                                dragWeek = w
                                onScrubWeek(w)
                                onHaptic()
                            }
                        },
                    )
                }
                .pointerInput(total) {
                    if (total <= 0) return@pointerInput
                    detectTapGestures { off ->
                        val w = ((off.x / size.width) * total).toInt().plus(1).coerceIn(1, total)
                        onPickWeek(w)
                    }
                },
        )

        Spacer(Modifier.height(Tokens.Dim.space4))

        // ── 4 课表摘要小卡（C-30）────────────────────────────────────
        // 高 56dp、radiusMd、bgSubtle 底 + 左侧 3dp 主色条 + 名称 + 「切换」。
        //
        // 色条用主色而不是「课表配色」：`TimetableEntity` **没有 colorKey 字段**，
        // 课表本身没有颜色概念（颜色只存在于 course / project）。
        // 这一点原工程第 66 轮也踩过并留了注记。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
                .background(Tokens.Color.bgSubtle)
                .clickable(onClick = onOpenDrawer),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(Tokens.Color.primary),
            )
            Spacer(Modifier.width(Tokens.Dim.space4))
            Text(
                text = timetableName.ifBlank { "未创建课表" },
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "切换",
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
                modifier = Modifier.padding(end = Tokens.Dim.space4),
            )
        }

        Spacer(Modifier.height(Tokens.Dim.space4))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Tokens.Color.divider),
        )

        Spacer(Modifier.height(Tokens.Dim.space4))

        // ── 5 四宫格入口 ────────────────────────────────────────────
        //
        // 原工程第 54 轮从八宫格砍到四宫格，砍掉的四个各有其因（不是随手删）：
        //   · 小组件   —— v1 不做桌面小组件，原本就是 disabled 灰格
        //   · 联系我们 —— onClick 是空实现，点不动的按钮
        //   · 日间模式 —— 与外观页的主题三档重复
        //   · 切换课表 —— 抽屉本身就是入口，这里再放一个是同义重复
        // 这四个都不该为本工程补回来。
        val entries = listOf(
            WeekCardEntry("已添课程", Glyph.List, onOpenCourseList),
            WeekCardEntry("上课时间", Glyph.Clock, onOpenTimetableList),
            WeekCardEntry("课表设置", Glyph.Settings, onOpenCourseSettings),
            WeekCardEntry("上课提醒", Glyph.Bell, onOpenReminderSettings),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            entries.forEach { entry ->
                WeekCardGridCell(entry = entry, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** 标题带上的文字动作（主色 12sp，点击热区靠 padding 撑开）。 */
@Composable
private fun CardTextAction(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        style = Tokens.Type.caption,
        color = Tokens.Color.primary,
        modifier = Modifier
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .clickable(onClick = onClick)
            .padding(horizontal = Tokens.Dim.space1, vertical = 2.dp),
    )
}

/** 四宫格的一格。 */
private data class WeekCardEntry(
    val label: String,
    val glyph: Glyph,
    val onClick: () -> Unit,
)

/**
 * 四宫格单元：图标 + 文字，整格可点。
 *
 * 图标尺寸统一 24dp（原工程 `DrawingGridCell` 同口径），
 * 文字 12sp、主文本色、单行。
 */
@Composable
private fun WeekCardGridCell(entry: WeekCardEntry, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
            .clickable(onClick = entry.onClick)
            .padding(vertical = Tokens.Dim.space2),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        GlyphIcon(
            glyph = entry.glyph,
            size = 24.dp,
            tint = Tokens.Color.icon,
            contentDescription = null,
        )
        Spacer(Modifier.height(Tokens.Dim.space1))
        Text(
            text = entry.label,
            style = Tokens.Type.caption,
            color = Tokens.Color.textPrimary,
            maxLines = 1,
        )
    }
}
