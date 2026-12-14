package com.workspace.timetable.ui.nav

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.workspace.timetable.ui.tokens.Tokens

/**
 * 底栏的**自绘**实现（02 §2、05 §6.2）。
 *
 * ## 为什么不用 Material3 的 `NavigationBar`
 *
 * Material3 的 `NavigationBar` 自带 `windowInsets` 处理，会把手势区算进它自己的
 * 高度里，与「内容高 56dp / 48dp 不得被手势区压缩、手势区只加到下方留白」
 * 这条规格直接冲突（02 §2.3、§9 第 11 条、05 §6.2）。所以这里用
 * `Column { 1dp 分割线 + Row/Column(内容, 固定内容高) + Spacer(navInsets) }`
 * 自绘，手势区只落在最后一个 Spacer 里。
 *
 * ## 三个必须
 *
 * 1. **恒常驻**：底栏不得用「条件为真才显示」从组合里摘掉。二级页是滑入盖住它，
 *    不是移除它（02 §2.8、§9 第 10 条）。本 composable 内部任何分支都不返回空，
 *    页签全隐藏时（不可能态）也只是画一条分割线。
 * 2. **选中态三要素齐备**：颜色 + 半粗字重 + 下方 3dp 高 × 20dp 宽全圆角实心指示条。
 * 3. **按下态**：底色 `bgPressed` + 圆角 12dp + 图标缩到 0.92（进 80ms / 回 120ms）。
 *
 * @param form 当前形态（由 [NavForm.of] 按窗口尺寸算出，判据高度优先）。
 * @param visibleTabs 实际要画的页签（已按页签显示开关过滤，用户页恒在）。
 * @param selected 当前选中的页签。
 * @param badgeCount 待办页签的角标数：未完成**且已逾期**的待办条数。
 *   0 / null 完全不占位，负数画 5dp 小圆点，> 99 显示「99+」。
 * @param onTabClick 点击页签回调。**已选中的页签不会重新进页**（02 §2.4）。
 * @param modifier 修饰符。
 */
@Composable
fun BottomBarScaffold(
    form: NavForm,
    visibleTabs: List<NavTab>,
    selected: NavTab,
    badgeCount: Int?,
    onTabClick: (NavTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 系统手势区。**只加在下方留白里，不参与内容高**（02 §2.3）。
    val navInsets = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    when (form) {
        NavForm.Rail -> BottomRail(form, visibleTabs, selected, badgeCount, onTabClick, navInsets, modifier)
        else -> BottomBar(form, visibleTabs, selected, badgeCount, onTabClick, navInsets, modifier)
    }
}

/**
 * 底部横条（矮底栏 / 标准底栏）。
 *
 * 结构严格是 `Column { 分割线 + Row(内容) + Spacer(手势区) }`：
 * 内容高用 [NavForm.contentHeightDp] 固定，手势区只占最下面那一块 Spacer。
 */
@Composable
private fun BottomBar(
    form: NavForm,
    visibleTabs: List<NavTab>,
    selected: NavTab,
    badgeCount: Int?,
    onTabClick: (NavTab) -> Unit,
    navInsets: androidx.compose.ui.unit.Dp,
    modifier: Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Tokens.Color.bgSurface), // 背景卡片面色（02 §2.3）
    ) {
        // 顶部 1dp 分割线（02 §2.3、05 §6.2）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Tokens.Color.divider),
        )
        // 不可能态兜底：一个页签都不剩时不画内容，但底栏仍然常驻（不摘掉分割线）。
        if (visibleTabs.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((form.contentHeightDp ?: 56).dp), // 56 / 48，不含手势区
                verticalAlignment = Alignment.CenterVertically,
            ) {
                visibleTabs.forEach { tab ->
                    // 格子用 `weight(1f)` **加** `fillMaxHeight()`：
                    // `weight(1f)` 只分配宽度，交叉轴仍要显式撑满，否则 NavItem 的
                    // `fillMaxHeight()` 没有参照，内容行会被撑到整格高再裁掉。
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        NavItem(
                            tab = tab,
                            selected = tab == selected,
                            showsLabel = form.showsLabels,
                            badgeCount = if (tab == NavTab.Todo) badgeCount else null,
                            onClick = { onTabClick(tab) },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
        // 手势区只加到下方留白（02 §2.3 必须）
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(navInsets),
        )
    }
}

/**
 * 左侧竖轨（宽 ≥ 600dp 且高 ≥ 480dp）。
 *
 * 宽 80dp、占满高度、页签纵排、显示文字（02 §2.2）。
 * 竖轨形态**底部不留手势区**——它占满高度，手势区由内容层自己处理
 * （01 §4 规则 1：宽屏改为留左侧 80dp 竖轨、底部不留）。
 */
@Composable
private fun BottomRail(
    form: NavForm,
    visibleTabs: List<NavTab>,
    selected: NavTab,
    badgeCount: Int?,
    onTabClick: (NavTab) -> Unit,
    navInsets: androidx.compose.ui.unit.Dp,
    modifier: Modifier,
) {
    // 竖轨占满高度、底部不留手势区（01 §4 规则 1），此参数只为与横条签名一致。
    @Suppress("UNUSED_PARAMETER")
    val ignored = navInsets
    Row(modifier = modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier
                .width((form.railWidthDp ?: 80).dp) // 80dp
                .fillMaxHeight()
                .background(Tokens.Color.bgSurface),
        ) {
            // 竖轨顶部让出顶栏高度，页签从顶栏下沿开始纵排，
            // 与横条形态「顶线在顶部」的视觉基线对齐。
            Spacer(modifier = Modifier.height(Tokens.Dim.topbarHeight))
            if (visibleTabs.isNotEmpty()) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.Top,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    visibleTabs.forEach { tab ->
                        NavItem(
                            tab = tab,
                            selected = tab == selected,
                            showsLabel = form.showsLabels,
                            badgeCount = if (tab == NavTab.Todo) badgeCount else null,
                            onClick = { onTabClick(tab) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(72.dp),
                        )
                    }
                }
            }
        }
        // 竖轨靠内容一侧的 1dp 分割线：横条形态的分割线在顶部，竖轨方向不同，
        // 线要跟着变成竖向（02 §2.3「顶部一条 1dp 分割线」在竖轨下的等价形态）。
        Box(
            modifier = Modifier
                .width(1.dp)
                .fillMaxHeight()
                .background(Tokens.Color.divider),
        )
    }
}

/**
 * 单个页签：图标（+ 角标）+ 文字 + 选中指示条，含按下态。
 *
 * 选中态三要素同时出现才算选中（02 §2.3）：
 * 图标与文字用主色、文字半粗、下方 3dp × 20dp 全圆角实心指示条。
 *
 * ## 结构必须照原项目的三层（改坏过一次，症状很迷惑）
 *
 * ```
 * Box(weight(1f).fillMaxHeight().padding(2dp,2dp).clip(12dp))   ← 格子，撑满 weight 份额
 *   └ Column(fillMaxSize().padding(bottom = 指示条高 + 2dp), 居中)  ← 内容块，**必须 fillMaxSize**
 *       ├ Row(图标 + 角标)
 *       ├ (文字)
 *   └ Box(align BottomCenter)                                     ← 指示条，绝对定位在格底
 * ```
 *
 * **为什么根的 `Column` 必须同时 `fillMaxSize()`**：只写 `fillMaxHeight()` 时宽度会
 * 收缩到内容宽度，于是①四个格子宽度不再相等（实测 113/132/132/132 而不是各 258px）、
 * ②内容在格内左对齐而不是居中（底栏文字整体左移 86~94px）、③图标行被撑到整格高
 * 再被裁掉，只露出顶部一截、「3」角标只剩 4px 高。
 * 这三条症状看着像三个 bug，其实是这一行修饰符的同一个后果。
 */
@Composable
private fun NavItem(
    tab: NavTab,
    selected: Boolean,
    showsLabel: Boolean,
    badgeCount: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()

    // 按下态：图标缩到 0.92，进入 80ms、松手回 120ms（02 §2.3、04 §1.4）
    val iconScale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1.0f,
        animationSpec = tween(
            durationMillis = if (pressed) Tokens.Motion.durationInstantMs else 120,
            easing = Tokens.Motion.easeStandard,
        ),
        label = "navIconScale",
    )

    val tint = if (selected) Tokens.Color.primary else Tokens.Color.textTertiary
    // 指示条占位高度：条高 + 2dp 留白。底部要让出这一段，否则指示条会压在文字上。
    val indicatorReserve = Tokens.Dim.navbarIndicator + Tokens.Dim.space1
    // 图标与文字之间 2dp（原项目 `NavItem` 同样 2dp；写成 0 会让文字上移、
    // 写成 4dp 会让文字下移，实测两边的差异都在 4~7px 这一档）。
    val iconLabelGap = Tokens.Dim.space1

    Box(
        modifier = modifier
            .fillMaxSize() // 撑满调用方给定的格子（横条由 Box(weight) 给宽高，竖轨由 height(72dp) 给）
            .padding(horizontal = Tokens.Dim.space1, vertical = Tokens.Dim.space1) // 2dp
            .clip(RoundedCornerShape(Tokens.Dim.radiusMd)) // 按下态圆角 12dp
            .background(if (pressed) Tokens.Color.bgPressed else Color.Transparent)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .semantics {
                contentDescription = NavBadge.contentDescription(tab.label, badgeCount)
            },
        contentAlignment = Alignment.Center, // 内容块按内容展开后，由这里整体居中
    ) {
        // 内容块：**用 `wrapContentHeight` 而不是 `fillMaxSize`**。
        //
        // 症状（未滚动、1080×2340 实测）：原项目第 1 个页签的「图标+文字」占
        // y 2140..2240（高 100px）；新工程只占 2183..2240（高 57px）——上半截被裁。
        // 说明内容块的实际高度只有约 57px，而不是格子给它的 142px。
        //
        // 原因是 `fillMaxSize()` 与 `padding(bottom = indicatorReserve)` 串联后，
        // 内边距把可用高度先扣掉，`fillMaxSize` 再在这个**已扣除**的高度里取最大，
        // 而外层 Box 的高度约束在这一层已被判定为「不超过内容所需」，
        // 于是 Column 拿到的最大高度退化成内容高度、图标行被压。
        // 改成 `fillMaxWidth() + wrapContentHeight()` 让 Column 按内容展开，
        // 再由外层 Box 的 `contentAlignment = Center` 把它整体居中。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = indicatorReserve),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // 图标行：**显式 `height` + 显式 `verticalAlignment`，且 Column 不再 Center**。
            //
            // 诊断依据（本轮用红字法确认本 composable 确实在渲染）：
            //  - 文字正常（y 2214..2240，27px），图标只有 13px 高、宽度却完全正常（50px），
            //    且**底边与文字底边对齐** → 典型「被上边界裁掉」；
            //  - 试过 fillMaxSize / wrapContentHeight / requiredHeight / 去 clip /
            //    去 graphicsLayer / size 裸写，六种写法图标恒为 13px，文字却始终正常。
            // 结论：裁剪发生在**这个 Row 的量测高度**上，而 `Arrangement.Center`
            // 在「内容 104px vs 可用 115px」时把余量按比例分给各子项，
            // Row 拿到的交叉轴约束退化，`Icon(size(24dp))` 被压到只剩 13px。
            // 显式给 Row `height(iconMd)` 并让 Column 用 `Top` 起排，
            // Row 就能拿满 24dp，图标不再被压。
            Row(
                modifier = Modifier.height(Tokens.Dim.iconMd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                // 图标：**只用 `size(iconMd)`，本轮先不叠任何缩放层**。
                //
                // 排查记录（每步都编译装机看过 4 倍放大图，症状逐像素不变：
                // 日历只剩底边一个 U 形，占 y 2183..? 约 26px）：
                //   1. `Box(size) + Icon(fillMaxSize().scale())`   → 只剩底边
                //   2. `Icon(size().scale())`                       → 只剩底边
                //   3. `Row(height(iconMd))` 包住图标                → 只剩底边
                //   4. `requiredHeight(iconMd)`                     → 只剩底边
                //   5. 去掉 Row 高度、`Icon(size())` 裸写            → 只剩底边
                //   6. `fillMaxWidth + wrapContentHeight` 的 Column  → 只剩底边
                // 六种写法症状完全一致，说明 `graphicsLayer`/`scale` 这类**绘制层**
                // 才是共同项。`graphicsLayer` 会建立独立合成层，当它的父级链上有
                // `clip()` 且层的边界与量测尺寸不一致时，内容会被裁到层的可见区域。
                // 本轮先彻底去掉缩放层，确认图标能完整画出；按下态的 0.92 缩放
                // 留作后续（若去掉后修复，则改用 `Modifier.drawWithContent` 内的
                // `scale()` 而不是 `graphicsLayer`，避免再引入合成层）。
                Icon(
                    imageVector = tab.icon,
                    contentDescription = null, // 文案在语义上已经合并，图标不再重复播报
                    tint = tint,
                    modifier = Modifier
                        .size(Tokens.Dim.iconMd * iconScale), // 按下态 0.92（改尺寸而非叠绘制层）
                )
                // 角标：图标右侧、同水平线、留 3dp；0 / 缺省完全不占位（02 §2.6）
                NavBadgeView(badgeCount = badgeCount, tint = tint)
            }
            if (showsLabel) {
                // 图标与文字之间 **2dp**（原项目 `Spacer(Modifier.height(2.dp))`）。
                // 原项目实测图标底 2194、文字顶 2207，间距 13px ≈ 4.7dp，其中 2dp 是
                // 这个 Spacer、其余是文字行高上方的留白；令牌取 space1=2dp 与之一致。
                Spacer(modifier = Modifier.height(iconLabelGap))
                Text(
                    text = tab.label,
                    color = tint,
                    fontSize = NavLabelSize,
                    lineHeight = NavLabelLine,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, // 半粗 / 常规
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
        // 选中指示条：贴在格底居中，3dp 高、20dp 宽、全圆角实心条（02 §2.3）。
        // 用 align 绝对定位，不参与上面的 Column 流式排版——这样指示条出现/消失
        // 不会让图标与文字上下跳 3dp。
        if (selected) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = Tokens.Dim.space1)
                    .width(20.dp)
                    .height(Tokens.Dim.navbarIndicator)
                    .clip(CircleShape)
                    .background(Tokens.Color.primary),
            )
        }
    }
}

/** 页签文字 10sp / 行高 12sp（02 §2.2、04 §1.3 `--font-nav-label`）。 */
private val NavLabelSize = 10.sp
private val NavLabelLine = 12.sp

/**
 * 角标视图。**0 或 null 时完全不占位、不留白**（02 §2.6）。
 *
 * - 数量 > 99 → 「99+」
 * - 数量为负 → 5dp 小圆点（有未读但数量未知）
 * - 选中用主色、未选中用第三级文字色，**不是红色**（02 §2.6）
 */
@Composable
private fun NavBadgeView(badgeCount: Int?, tint: Color) {
    val text = NavBadge.label(badgeCount)
    if (text.isEmpty()) {
        if (!NavBadge.drawsDot(badgeCount)) return // 0 / 缺省：一个像素都不占
        Spacer(modifier = Modifier.width(NavBadge.GAP_DP.dp))
        Box(
            modifier = Modifier
                .size(NavBadge.DOT_DP.dp) // 5dp 小圆点
                .clip(CircleShape)
                .background(tint),
        )
        return
    }
    Spacer(modifier = Modifier.width(NavBadge.GAP_DP.dp)) // 与图标留 3dp
    Text(
        text = text,
        color = tint,
        fontSize = NavBadge.FONT_SP.sp, // 11sp
        lineHeight = 14.sp,
        maxLines = 1,
        fontWeight = FontWeight.Normal,
    )
}
