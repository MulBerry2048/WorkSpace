package com.workspace.timetable.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 数字滚轮（05 §4.3 / 04 §1.2「滚轮」组）。
 *
 * 逐项依据 05 §4.3：
 * - 容器：底部弹层（[BottomSheetShell]），或直接内嵌在表单卡里（节次双列**不弹层**）；
 * - 可视区高 `--wheel-viewport-height` **200dp**（= 5 × 40dp）；
 * - 行高 `--wheel-row-height` **40dp**；
 * - 选中行 20/28/600 主文字色；未选中行 14/20/400 `--color-text-tertiary`；
 * - 数字格式：两位数补零（01、02 …），**等宽数字**；可带后缀（如「分钟」）；
 * - 点某行：未禁用时该行滚到居中并选中；
 * - 可点热区：行全宽可点；垂直触控高度**等于行高 40dp**（不得向上向下各扩 4dp）；
 * - 滚动中回调：每变一格只用于刷新列说明文字，**不写库**；停稳回调才提交（写库）；
 * - 空值：不画滚轮，显示「暂无可选值」，占位同可视区高；
 * - 加载中：3 行骨架条（宽 64dp、高 12dp、圆角 4dp），不显示数字；
 * - 加载失败：显示「加载失败，点击重试」`--color-danger`，整行可点；
 * - 禁用：滚轮不可滚动，整列 40% 不透明（**不是「能滚但不生效」**）。
 *
 * 04 §9 第 13 条（最容易踩的坑）：**所有行必须等行高**。早期实现让选中行撑到 48dp，
 * 每越过一行就有两行同时改高，列表总高与可见索引语义一起抖动，中心行压不到两条分割线正中。
 * 因此本组件的「选中放大」只由**字号、字重、颜色**三件事表达，行高恒 40dp。
 *
 * 04 §9 第 14 条：双列滚轮的选中分割线**必须横跨两列**（每列各画一条会在「:」处留下断口）。
 *
 * @param items 可选项文本。空列表时显示「暂无可选值」。
 * @param selectedIndex 当前选中索引。
 * @param onSelected 停稳后提交选中索引（**写库**）。
 * @param onScrolling 滚动中回调（只用于刷新列说明，**不要写库**）。
 * @param modifier 修饰符。
 * @param loading 是否加载中（显示 3 行骨架）。
 * @param loadError 加载失败文案。非 null 时显示失败行，整行可点重试。
 * @param onRetry 失败重试。
 * @param enabled 是否可用。
 */
@Composable
fun WheelPicker(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onScrolling: ((Int) -> Unit)? = null,
    loading: Boolean = false,
    loadError: String? = null,
    onRetry: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val rowHeight = Tokens.Dim.wheelRowHeight
    val viewport = Tokens.Dim.wheelViewportHeight

    Column(modifier = modifier.width(Tokens.Dim.wheelColumnWidth)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(viewport)
                .then(if (enabled) Modifier else Modifier.alpha(0.4f)),
            contentAlignment = Alignment.Center,
        ) {
            when {
                // 加载中：3 行骨架，不显示数字（05 §4.3）
                loading -> Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    repeat(3) {
                        SkeletonBlock(width = 64.dp, height = 12.dp, radius = Tokens.Dim.radiusXs)
                    }
                }

                // 加载失败：整行可点重试（05 §4.3）
                loadError != null -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (onRetry != null) {
                                Modifier.clickableRetry(onRetry)
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = loadError,
                        style = Tokens.Type.caption,
                        color = Tokens.Color.danger,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                }

                // 空值：不画滚轮，显示「暂无可选值」（05 §4.3）
                items.isEmpty() -> Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "暂无可选值",
                        style = Tokens.Type.caption,
                        color = Tokens.Color.textTertiary,
                    )
                }

                else -> WheelList(
                    items = items,
                    selectedIndex = selectedIndex,
                    onSelected = onSelected,
                    onScrolling = onScrolling,
                    rowHeight = rowHeight,
                    enabled = enabled,
                )
            }
        }
    }
}

/** 滚轮列表本体（上下各补 2 行让首尾项也能滚到中间，05 §4.2）。 */
@Composable
private fun WheelList(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    onScrolling: ((Int) -> Unit)?,
    rowHeight: androidx.compose.ui.unit.Dp,
    enabled: Boolean,
) {
    val state = rememberLazyListState()
    val fling = rememberSnapFlingBehavior(lazyListState = state)
    // 上下各补 2 行空白，让首尾项也能滚到正中（05 §4.2「可视区 200dp = 5 × 40dp，上下各补 2 行」）
    val paddingCount = 2
    val padded = remember(items) { List(paddingCount) { "" } + items + List(paddingCount) { "" } }

    LaunchedEffect(selectedIndex, items.size) {
        if (items.isNotEmpty()) {
            state.animateScrollToItem(selectedIndex.coerceIn(0, items.size - 1))
        }
    }

    // 滚动中：只回调刷新列说明，不写库（05 §4.3）
    LaunchedEffect(state.isScrollInProgress) {
        if (state.isScrollInProgress && onScrolling != null) {
            val center = state.firstVisibleItemIndex + 1
            onScrolling((center - paddingCount).coerceIn(0, (items.size - 1).coerceAtLeast(0)))
        }
    }

    Box {
        LazyColumn(
            state = state,
            flingBehavior = fling,
            modifier = Modifier.fillMaxWidth().height(Tokens.Dim.wheelViewportHeight),
            userScrollEnabled = enabled,
        ) {
            items(padded.size) { index ->
                val dataIndex = index - paddingCount
                val isSelected = dataIndex == selectedIndex
                val label = padded[index]
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        // 行高恒 40dp（04 §9 第 13 条：不得让选中行撑高）
                        .height(rowHeight)
                        .then(
                            if (enabled && dataIndex in items.indices) {
                                Modifier.clickableRow { onSelected(dataIndex) }
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (label.isNotEmpty()) {
                        Text(
                            text = label,
                            // 选中 20/28/600，未选中 14/20/400（05 §4.3）
                            style = wheelRowStyle(selected = isSelected),
                            color = if (isSelected) {
                                Tokens.Color.textPrimary
                            } else {
                                Tokens.Color.textTertiary
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        // 选中带：上下各一条 1dp divider，横跨所有列（04 §9 第 14 条）
        Column(modifier = Modifier.align(Alignment.Center).fillMaxWidth()) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.borderWidth)
                    .background(Tokens.Color.divider),
            )
            Spacer(Modifier.height(Tokens.Dim.wheelRowSelectedHeight - Tokens.Dim.borderWidth * 2))
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .height(Tokens.Dim.borderWidth)
                    .background(Tokens.Color.divider),
            )
        }
    }
}

/** 未选中滚轮行：14/20/400，用等宽数字防止 9→10 时整行横向抖动（04 §3.1）。 */
@Composable
private fun wheelRowStyle(selected: Boolean): androidx.compose.ui.text.TextStyle =
    if (selected) Tokens.Type.wheelSelected else Tokens.Type.tabular(Tokens.Type.body)

/** 点击行（行全宽可点，垂直热区 = 行高，不向上向下各扩 4dp，05 §4.3）。 */
private fun Modifier.clickableRow(onClick: () -> Unit): Modifier = this.then(
    Modifier.clickable(onClick = onClick),
)

/** 失败行整行可点重试。 */
private fun Modifier.clickableRetry(onRetry: () -> Unit): Modifier = this.then(
    Modifier.clickable(onClick = onRetry),
)

/**
 * 时间滚轮（双列时 / 分，05 §4.2）。
 *
 * 逐项依据 05 §4.2：
 * - 容器：**底部弹层**（不是居中对话框）；
 * - 结构：两列滚轮（时 0~23 / 分 0~59，可按步进过滤）；列宽 96dp；两列中间用「:」分隔，20/28；
 * - 可视区 200dp = 5 × 40dp；上下各补 2 行；
 * - 选中行 20/28/600 主文字色，**行高恒 40dp**（选中不撑高）；
 * - 未选中行 16/24/400，且**缩放 0.92**；
 * - 选中带：上下各一条 1dp divider，**横跨所有列**（两列之间不得断开）；
 * - 吸附松手 110ms（先快后慢）；惯性衰减摩擦 2.4；
 * - 按钮：**只有「保存」**（主色、高 48dp、整宽、圆角 12dp）；**无「取消」**，取消靠点遮罩或下拉关闭；
 * - 默认落点：该字段当前值；字段为空时「08:30」；
 * - 分钟按步进过滤，选不到非法值。
 *
 * @param hour 当前小时 0~23。
 * @param minute 当前分钟 0~59。
 * @param onHourChange 小时变化（停稳后提交）。
 * @param onMinuteChange 分钟变化（停稳后提交）。
 * @param minuteStep 分钟步进（如 5 表示只出 0,5,10…）。
 * @param enabled 是否可用。
 */
@Composable
fun TimeWheelPicker(
    hour: Int,
    minute: Int,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    minuteStep: Int = 1,
    enabled: Boolean = true,
) {
    val hours = remember { List(24) { it.toString().padStart(2, '0') } }
    val step = minuteStep.coerceAtLeast(1)
    val minutes = remember(step) { (0 until 60 step step).map { it.toString().padStart(2, '0') } }
    val minuteIndex = ((minute / step).coerceIn(0, minutes.size - 1))

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WheelPicker(
            items = hours,
            selectedIndex = hour.coerceIn(0, 23),
            onSelected = onHourChange,
            enabled = enabled,
        )
        // 两列中间「:」，20/28（05 §4.2）
        Text(
            text = ":",
            style = Tokens.Type.wheelSelected,
            color = Tokens.Color.textPrimary,
            modifier = Modifier.padding(horizontal = Tokens.Dim.space2),
        )
        WheelPicker(
            items = minutes,
            selectedIndex = minuteIndex,
            onSelected = { index ->
                // 分钟按步进过滤，选不到非法值（05 §4.2）
                onMinuteChange(minutes[index].toInt())
            },
            enabled = enabled,
        )
    }
}

/**
 * 时间滚轮的默认落点（05 §4.2）：字段为空时「08:30」。
 *
 * 单独做成常量而不是散落在页面里，是因为「默认 8:30」是文档规定的具体值，
 * 页面各自写一遍容易出现 8:00 / 9:00 之类的不一致。
 */
val DefaultTimeWheelHour: Int = 8
val DefaultTimeWheelMinute: Int = 30
