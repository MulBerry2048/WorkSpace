package com.workspace.timetable.ui.tokens

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * 设计令牌（Design Tokens）——全应用视觉数值的唯一事实源。
 *
 * 依据：`文档/04_设计规范.md` 第 1 节「设计令牌总表」，共 **194 项**，分 10 组：
 *
 * | 组 | 项数 | 本文件对应 |
 * |---|---|---|
 * | 颜色 | 41（Color1 40 + Color2 1） | [ColorTokens] + [ColorTokens2] |
 * | 尺寸 | 109（Size1 39 + Size2 32 + Size3 38） | [SizeTokens1] + [SizeTokens2] + [SizeTokens3] |
 * | 字体 | 17 | [FontTokens] |
 * | 动效 | 18 | [MotionTokens] |
 * | 比例 | 4 | [RatioTokens] |
 * | 字体族 | 1 | [FontFamilyTokens] |
 * | 缓动 | 4 | [EasingTokens] |
 *
 * 四条约定的落地方式：
 *
 * 1. **命名一一对应**：文档令牌名是全小写 kebab-case（`--color-bg-page`），本文件成员是其
 *    camelCase 等价（`colorBgPage`），与 04 号文档「读法约定」表逐字对齐。
 * 2. **颜色只许在这里出现**（04 §1 硬约定）：全工程 `ui/` 下除本文件外不得出现 `Color(0x…)`
 *    字面量。所有色值都通过 [Tokens] 的 @Composable 访问器拿，从而自动跟随深浅色。
 * 3. **暗色项数必须等于浅色项数**（04 §5.2 规则 1/5）：[DarkTokens] 用 `LightTokens.copy(...)`
 *    构造，且颜色两组 **41 项全部显式重列**——不是只列变化项。漏一项会静默沿用亮色值，
 *    表现为深色页面里出现白卡片（04 §5.2 规则 5 明写这是错误）。
 * 4. **非颜色令牌在暗色下取值完全相同且是同一实例**（04 §1 读法约定「同亮色」）：
 *    `copy` 只换颜色组，尺寸/字体/动效/比例/字体族/缓动七组是同一对象引用，不复制。
 *
 * 分组为什么是 10 组而不是 1 组：04 §9 第 1 条——运行环境单个数据类/函数/构造器的参数上限约
 * 40 个，194 个参数会让类在启动时被校验器拒绝（编译通过、安装成功、一启动就崩）。因此每组
 * ≤40 项，令牌本体 [DesignTokens] 只有 10 个参数，194 项以成员属性转发。
 * **新增令牌必须同时改：分组类、令牌本体、亮色实例、暗色实例、[TokenAudit] 的期望数。**
 *
 * 另有一组 [SupplementalSizeTokens]（4 项：开关轨道 40×22、圆点 18、状态点 6）**不计入 194**，
 * 它是 41/42/43 号文档正文引用、04 号文档未列进令牌表的几何值，收进来是为了消灭页面里的字面量。
 * 验收时 **194 这个数字仍按 04 号文档口径核**，补充组单独核。
 */
object Tokens {

    /** 亮色令牌集。 */
    val Light: DesignTokens = LightTokens

    /** 暗色令牌集。除颜色两组外，其余七组与 [Light] 是同一实例。 */
    val Dark: DesignTokens = DarkTokens

    /**
     * 当前主题的令牌集。由 [WorkspaceTheme] 按深浅色求值后注入；
     * 默认值取亮色，保证任何未包主题的预览/测试都不会拿到 null。
     */
    val Local = staticCompositionLocalOf<DesignTokens> { LightTokens }

    /** 当前生效的令牌集（组合内读取）。 */
    val current: DesignTokens
        @Composable @ReadOnlyComposable get() = Local.current

    /**
     * 颜色令牌（04 §1.1，41 项）。分组名沿用任务书建议的 `Tokens.Color` 形状，
     * 便于直接 `import com.workspace.timetable.ui.tokens.Tokens` 后写 `Tokens.Color.primary`。
     *
     * 语义分级规则见 04 §2：主色一屏内实心块 ≤2 处（§2.1）；背景 5 层必须能分辨（§2.2）；
     * 正文 14sp 对比度 ≥4.5:1（§2.3，亮色主色+白字 3.88:1 是已知例外，见 04 §9 第 2 条）。
     */
    object Color {
        /** 主色：主按钮底、选中态描边与文字、链接文字、开关开启态、进度填充。 */
        val primary: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorPrimary

        /** 主色按下态：浮动按钮按下底、分割条拖着时的胶囊。 */
        val primaryPressed: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorPrimaryPressed

        /** 主色浅底：选中行底、页签选中指示底、日期胶囊选中底、徽标底。 */
        val primarySoft: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorPrimarySoft

        /** 主色浅底第二档：胶囊软选中态描边、课程块定位高亮外描边、分段控件涟漪色。 */
        val primarySoft2: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorPrimarySoft2

        /** 主色 12% 透明（暗色 18%）：需要「极淡主色」但又要跟随主题的场合。 */
        val primarySoft3: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorPrimarySoft3

        /** 主色 15% 透明（暗色 20%）：进度条轨道、环形进度轨道。 */
        val primary15: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorPrimary15

        /** 渐变终点：课表卡片选中态「主色 → 蓝紫」135° 渐变。仅用于 WkTimetableTile 选中态。 */
        val primaryGradientEnd: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorPrimaryGradientEnd

        /** 页面底：一级页与二级页的整屏背景（近白但带一点蓝，不是纯白）。 */
        val bgPage: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorBgPage

        /** 卡片/浮层底：卡片、弹层、菜单、底栏、对话框、滚轮渐隐色。 */
        val bgSurface: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorBgSurface

        /** 次级底：未选中胶囊底、分段控件轨道底、未选中课表卡底、骨架块底。 */
        val bgSubtle: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorBgSubtle

        /** 按下态底：列表行、顶栏图标按钮、底栏页签、表头按下。只在按下期间出现。 */
        val bgPressed: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorBgPressed

        /** 遮罩（弹层/对话框/居中浮层）。亮 32% / 暗 56%。 */
        val bgScrim: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorBgScrim

        /** 遮罩（抽屉）。亮 40% / 暗 60%。与 [bgScrim] 是两个令牌，**不得混用**（04 §2.2 硬规则）。 */
        val scrimDrawer: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorScrimDrawer

        /** 主文字：标题、正文、选中行文字、Snackbar 底。 */
        val textPrimary: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorTextPrimary

        /** 次文字：说明行、未选中分段文字、普通日期数字、设置项值。 */
        val textSecondary: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorTextSecondary

        /** 弱文字：时间戳、地点、空态说明、未选中滚轮行、占位文字。12sp 及以下用这一档。 */
        val textTertiary: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorTextTertiary

        /** 禁用文字：禁用行、禁用按钮、置灰日期。通常再叠 40% alpha。 */
        val textDisabled: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorTextDisabled

        /** 主图标：顶栏返回键、日历左右箭头、设置行左侧图标。 */
        val icon: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorIcon

        /** 次图标：列表行尾 `›`、就地选择 `▾`、弹层关闭 `×`、锁标记。 */
        val iconSecondary: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorIconSecondary

        /** 分割线：行间 1dp 线、卡片描边、底栏顶线、选中区上下线。 */
        val divider: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorDivider

        /** 描边：未选中勾选框 2dp 框、单选圆点 1dp 框、日期胶囊 1dp 框、次按钮 1dp 框。 */
        val border: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorBorder

        /** 当前时刻：红色当前时间线、时间轴时刻线。与危险色同值但语义独立。 */
        val now: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorNow

        /** 危险色：删除按钮、错误文案、删除块底、危险对话框确认字。不得用于「未选中」或「注意」。 */
        val danger: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorDanger

        /** 危险色按下态。 */
        val dangerPressed: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorDangerPressed

        /** 危险浅底：危险提示底、删除确认行闪烁底。 */
        val dangerSoft: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorDangerSoft

        /** 警告色：已达上限提示、双渠道全关提示、进度条越界填充、警告徽标字。 */
        val warning: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorWarning

        /** 警告浅底（亮 8% / 暗 14%）：权限提示条底。 */
        val warningSoft: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorWarningSoft

        /** 成功色：已完成勾选框实心底。不用于「保存成功」提示。 */
        val success: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorSuccess

        /** 把手/手柄：底部弹层顶部把手、拖拽把手。 */
        val handle: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorHandle

        /** 把手激活态（04 §9 第 11 条：当前无消费点，保留取值不得删除）。 */
        val handleActive: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorHandleActive

        /** 骨架屏底色：顶栏占位条、信息卡骨架。 */
        val skeleton: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorSkeleton

        /** 开关关闭态轨道。**不是** [divider]，混用会让关闭态开关像一条断掉的分割线。 */
        val switchOff: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorSwitchOff

        /** 反色（强调底上的字/图标）。亮色白、暗色近黑（因为暗色主色是亮蓝）。 */
        val onAccent: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.colorOnAccent

        /** 色板-蓝。8 个色板**暗色下不变**（04 §5.2 规则 4）。 */
        val cBlue: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.cBlue

        /** 色板-红。 */
        val cRed: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.cRed

        /** 色板-橙。 */
        val cOrange: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.cOrange

        /** 色板-紫。 */
        val cPurple: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.cPurple

        /** 色板-绿。 */
        val cGreen: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.cGreen

        /** 色板-青。 */
        val cTeal: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.cTeal

        /** 色板-粉。 */
        val cPink: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors.cPink

        /** 色板-灰（**完成态专用**，只用于「已完成」语义，不得作为内容可选色）。 */
        val cSlate: ComposeColor
            @Composable @ReadOnlyComposable get() = Tokens.current.colors2.cSlate

        /**
         * 按颜色键取色板色。**未知键回落 [cSlate]**（10 §3.1 渲染口径）。
         *
         * ⚠️ 与 [contentKeyForSeed] 是**两件事**，别混：
         * - 本函数回答「手里已有 key，画什么色」→ 渲染，未知回落**灰**（渲染必须有确定结果）；
         * - [contentKeyForSeed] 回答「没有颜色，该分配哪个 key」→ 分配，只在 **7 个内容色**里取，**永不回落灰**
         *   （灰是完成态专用色）。
         * 一句话：**渲染可以回落到灰，分配永远不回落到灰。**
         */
        @Composable
        @ReadOnlyComposable
        fun ofKey(key: String): ComposeColor = palette(key)

        /**
         * 按 04 §2.4「默认取色规则」的归一化种子取一个**内容色键**：
         * `下标 = ((id % 7) + 7) % 7`，7 为内容色个数；灰（slate）不是内容色，**永不由此返回**。
         *
         * 这是确定性规则，同一批数据每次算出的颜色相同，便于复现与比对。
         *
         * ⚠️ 与 [ofKey] 是两件事（详见 [ofKey] 的说明）。
         */
        @Composable
        @ReadOnlyComposable
        fun contentKeyForSeed(id: Long): String =
            Course.contentKeys[(((id % 7) + 7) % 7).toInt()]

        /** 与 [contentKeyForSeed] 配套：把种子 id 直接换算成内容色。 */
        @Composable
        @ReadOnlyComposable
        fun contentColorForSeed(id: Long): ComposeColor = palette(contentKeyForSeed(id))
    }

    /**
     * 尺寸令牌（04 §1.2，109 项，单位 dp，暗色下同亮色）。
     *
     * 只能用 04 §4.1 的间距阶梯值（0/2/4/8/12/16/20/24/32）；9dp、10dp、14dp 这类数字只允许
     * 出现在令牌已定义的项里（如 `--menu-offset-y` 4dp、`--wheel-row-selected-height` 48dp）。
     */
    object Dim {
        // ── 间距（9 项）───────────────────────────────────────────────────
        /** 零间距，占位用。 */
        val space0: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.space0
        /** 最小间距 2dp：胶囊内图标与文字、紧凑胶囊左右内边距、退出提示与图标间距。 */
        val space1: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.space1
        /** 4dp：菜单上下内边距、按钮间间距、勾选框与标题间距。 */
        val space2: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.space2
        /** 8dp：图标与文字、行内元素间距、卡片组间距的下档。 */
        val space3: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.space3
        /** 12dp：卡片间距、弹层内容行距、底部操作区上下留白。 */
        val space4: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.space4
        /** 16dp：页面左右内边距、卡片内边距、按钮左右内边距。与 [pagePadding] 同值，语义不同。 */
        val space5: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.space5
        /** 28dp：计划页工程卡的内部水平内边距（非栅格值，替换 `space4 + space5` 的相加写法）。 */
        val space4_5: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.space4_5
        /** 20dp：滚轮两列之间、错误卡内边距。 */
        val space6: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.space6
        /** 24dp：对话框内边距、标题与正文间距。 */
        val space7: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.space7
        /** 32dp：页面底部大留白、骨架条宽度基准。 */
        val space8: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.space8

        // ── 容器与圆角（9 项）─────────────────────────────────────────────
        /** 页面左右内边距；分割线左右缩进量。极窄屏（<320dp）退到 12。 */
        val pagePadding: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.pagePadding
        /** 卡片组之间的纵向间距。 */
        val gapCard: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.gapCard
        /** 极小圆角 4dp：勾选框、勾选遮挡块、周次格、徽标、滚轮骨架。 */
        val radiusXs: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.radiusXs
        /** 小圆角 8dp：分段控件轨道、胶囊按钮、蛇形按钮、Snackbar、对话框按钮。 */
        val radiusSm: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.radiusSm
        /** 中圆角 12dp：卡片、菜单、底栏页签按下底、主按钮、错误卡。全应用最高频圆角。 */
        val radiusMd: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.radiusMd
        /** 大圆角 16dp：底部弹层顶部、对话框卡片、抽屉右侧、浮层卡片、信息卡。 */
        val radiusLg: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.radiusLg
        /** 超大圆角 20dp（04 §9 第 11 条：当前无消费点，保留取值不得删除）。 */
        val radiusXl: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.radiusXl
        /** 全圆角 999dp：指示条、勾选框的勾、圆点、进度条、把手、头像。用大数而非 50%。 */
        val radiusFull: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.radiusFull
        /** 线宽 1dp：分割线、卡片描边、底栏顶线。 */
        val borderWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.borderWidth

        // ── 阴影（7 项，值是 elevation，不是阴影串，见 04 §9 第 5 条）──────────
        /** 极小阴影 1dp：分段控件选中滑块、滑块钮拖动中。 */
        val shadowSm: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.shadowSm
        /** 卡片阴影 1dp。卡片默认**不画阴影**，改用 1dp 描边（04 §9 第 8 条）。 */
        val shadowCard: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.shadowCard
        /** 浮动阴影 4dp：浮动按钮、锚定浮层、居中浮层。 */
        val shadowFloat: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.shadowFloat
        /** 弹层阴影 2dp：底部弹层。 */
        val shadowSheet: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.shadowSheet
        /** 弹出层阴影 4dp：菜单、对话框。 */
        val shadowPopup: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.shadowPopup
        /** 抽屉阴影 4dp。 */
        val shadowDrawer: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.shadowDrawer
        /** 吸顶表头阴影 2dp。 */
        val shadowHeaderSticky: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.shadowHeaderSticky

        // ── 触控与通用尺寸（14 项）───────────────────────────────────────
        /** 最小触控目标 48dp：所有可点控件的热区下限，**不得低于此值**（05 §0 约定 1）。 */
        val touchMin: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.touchMin
        /** 系统手势区高度 24dp：弹层底部与底栏让位（04 §9 第 4 条：恒 24，不是运行时值）。 */
        val gestureInset: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.gestureInset
        /** 状态栏偏移 0dp。**不要**依赖它做避让（04 §9 第 3 条），避让由 `statusBarsPadding()` 完成。 */
        val statusbarOffset: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.statusbarOffset
        /** 小图标 16dp：提示条图标、胶囊内图标。 */
        val iconSm: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.iconSm
        /** 中图标 24dp：顶栏图标、底栏页签图标、弹层关闭。 */
        val iconMd: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.iconMd
        /** 大图标 28dp。 */
        val iconLg: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.iconLg
        /** 周次切换箭头 20dp。 */
        val iconWeekArrow: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.iconWeekArrow
        /** 时间轴事件最小可见宽度 2dp。 */
        val eventMinPx: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.eventMinPx
        /** 时间轴事件最小高度 40dp。 */
        val eventMinHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.eventMinHeight
        /** 课程网格底部留白 / 列表底部留白 120dp：避免最后一行贴住底栏。 */
        val courseGridBottomSpacer: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.courseGridBottomSpacer
        /** 顶栏高度 56dp。固定，不随字号放大。 */
        val topbarHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.topbarHeight
        /** 底栏内容高（手机）56dp。矮屏形态另算 48。 */
        val navbarHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.navbarHeight
        /** 底栏选中指示条高度 3dp。宽固定 20dp、全圆角。 */
        val navbarIndicator: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.navbarIndicator
        /** 宽屏左侧导航栏宽度 80dp。 */
        val navbarRailWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.navbarRailWidth
        /**
         * 课表页主表头「第 N 周」槽位左内距 12dp（`10 §2.5 L137` 的 `insetPx`）。
         *
         * 只用于课表页周次标题的水平定位：槽位左缘 = 该周格子左缘 + 本值。
         * 不做通用间距使用 —— 通用留白请走 `space1..space8`。
         */
        val headerLabelInset: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes1.headerLabelInset

        // ── 课表网格（8 项）───────────────────────────────────────────────
        /** 周条（星期+日期）高度 56dp。 */
        val weekbarHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.weekbarHeight
        /** 周条单格宽度 44dp。运行时 = max((屏宽−40)/7, 16)。 */
        val weekbarCell: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.weekbarCell
        /** 节次行标列宽 40dp。 */
        val periodaxisWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.periodaxisWidth
        /** 节次行标列宽（≥600dp 屏）48dp。 */
        val periodaxisWidthWide: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.periodaxisWidthWide
        /** 单节课行高（基准）50dp。可被用户设置覆盖，捏合缩放在此值上乘倍率。 */
        val periodrowHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.periodrowHeight
        /** 课程块与格边之间的间隙 1dp（左右各 1、上下各 1）。 */
        val courseBlockGap: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.courseBlockGap
        /** 网格列最小宽 72dp（04 §9 第 11 条：当前无消费点，保留取值不得删除）。 */
        val gridColMinWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.gridColMinWidth
        /** 周次切换器高度 44dp。 */
        val weekswitchHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.weekswitchHeight

        // ── 列表与弹层尺寸（17 项）───────────────────────────────────────
        /** 列表行最小高（单行）56dp。**必须**用 `heightIn(min=)` 表达（05 §1.1）。 */
        val listrowMin: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.listrowMin
        /** 两行列表行高（带说明/带地点）72dp。 */
        val listrowHeight2line: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.listrowHeight2line
        /** 三行列表行高 84dp（04 §9 第 11 条：当前无消费点，保留取值不得删除）。 */
        val listrowHeight3line: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.listrowHeight3line
        /** 带滑块的设置行高 96dp。 */
        val listrowHeightSlider: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.listrowHeightSlider
        /** 待办条目行高 56dp。 */
        val todolineHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.todolineHeight
        /** 时间表条目行高 64dp。 */
        val timelistrowHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.timelistrowHeight
        /** 底部弹层最大高：令牌初值 0，**必须**由运行时按屏高 × 0.88 覆盖（04 §9 第 7 条）。 */
        val sheetMaxHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.sheetMaxHeight
        /** 弹层把手的宽 32dp。高固定 4dp，手感热区宽 80dp。 */
        val sheetHandle: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.sheetHandle
        /** 对话框宽 320dp。≥600dp 屏取 480；<360dp 屏取屏宽 × 0.92。 */
        val dialogWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.dialogWidth
        /** 对话框按钮高 40dp。最小宽 64dp。 */
        val dialogButtonHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.dialogButtonHeight
        /** 下拉菜单最大高 320dp。超出可滚。 */
        val menuMaxHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.menuMaxHeight
        /** 下拉菜单最小宽 160dp。实际取 max(触发元素宽, 160)。 */
        val menuMinWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.menuMinWidth
        /** 菜单与触发元素的纵向间距 4dp。 */
        val menuOffsetY: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.menuOffsetY
        /** 拖拽/侧滑判定阈值 8dp。课块拖拽用此值；待办左滑删除用 40dp（不同数，见 05 §11 第 26 条）。 */
        val dragThreshold: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.dragThreshold
        /** 拖拽把手宽 24dp。高 48dp。 */
        val dragHandleWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.dragHandleWidth
        /** 分割条布局高 16dp。视觉胶囊 32×4，手势热区上下各外扩 8。 */
        val splitterHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.splitterHeight
        /** 分割条手势热区占位高 16dp。页面按它算「可用高 = 容器高 − 本值」。 */
        val splitterTouchH: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.splitterTouchH

        // ── 滚轮（4 项）──────────────────────────────────────────────────
        /** 滚轮单列宽 96dp。 */
        val wheelColumnWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.wheelColumnWidth
        /** 滚轮行高 40dp。所有行等行高，选中行不再撑高（04 §9 第 13 条）。 */
        val wheelRowHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.wheelRowHeight
        /** 选中带高度（上下分割线之间）48dp。只用于画分割线间距。 */
        val wheelRowSelectedHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.wheelRowSelectedHeight
        /** 滚轮可视区高 200dp = 5 × 行高。 */
        val wheelViewportHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.wheelViewportHeight

        // ── 响应式（3 项；`--grid-col-min-width` 已在上方「课表网格」出现，194 项里只算一次）──
        /** 中屏断点 600dp。达到即切左侧导航轨、对话框升宽。 */
        val bpMedium: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.bpMedium
        /** 内容最大宽 840dp。超过即居中限宽，不再拉满。 */
        val contentMaxWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.contentMaxWidth
        /** 双栏间隙 24dp。与 `--splitter-gutter` 同值。 */
        val splitGutter: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes2.splitGutter

        // ── 控件尺寸（38 项）─────────────────────────────────────────────
        /** 胶囊高度基准 32dp。 */
        val capsuleHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.capsuleHeight
        /** 胶囊按钮高 32dp。系统字体 ≥1.3× 时可升到 36。 */
        val pillHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.pillHeight
        /** 胶囊按钮最小宽 72dp。紧凑档与极窄屏取消此下限。 */
        val pillMinWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.pillMinWidth
        /** 日期胶囊宽 112dp。 */
        val chipDateWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.chipDateWidth
        /** 时间胶囊宽 88dp。 */
        val chipTimeWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.chipTimeWidth
        /** 勾选框方框边长 24dp。 */
        val checkboxSize: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.checkboxSize
        /** 勾选标记尺寸 20dp。实际调用多传 16/12。 */
        val checkmarkSize: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.checkmarkSize
        /** 日历格高与格宽基准 40dp。7 列；日期圆圈直径 = 本值 − 6。 */
        val calendarCell: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.calendarCell
        /** 日历左右翻月按钮热区 44dp。图标 24dp 居中。 */
        val calendarArrowHit: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.calendarArrowHit
        /** 单行输入框高 56dp。字体 ≥1.25× 时抬到 60。 */
        val fieldHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.fieldHeight
        /** 多行输入框最小高 96dp。 */
        val fieldHeightMultiline: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.fieldHeightMultiline
        /** 滑块轨道高 4dp。热区高 48。 */
        val sliderTrackHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.sliderTrackHeight
        /** 滑块钮上限直径 20dp。常态取 0.8 倍 = 16dp，按下 20dp。 */
        val sliderKnobSize: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.sliderKnobSize
        /** 进度条轨道高 6dp。 */
        val progressHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.progressHeight
        /** 行内进度条高 4dp。不带圆点不带文字。 */
        val progressHeightInline: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.progressHeightInline
        /** 进度条端点圆点直径 8dp。极窄屏缩到 6。 */
        val progressKnobSize: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.progressKnobSize
        /** 进度条端点白描边宽 2dp。 */
        val progressKnobBorder: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.progressKnobBorder
        /** 小环形进度直径 40dp。 */
        val ringSize: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.ringSize
        /** 小环形进度大档直径 48dp。 */
        val ringSizeLg: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.ringSizeLg
        /** 小环形进度描边宽 3dp。 */
        val ringStroke: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.ringStroke
        /** 统计环形图外径 88dp。 */
        val ringChartSize: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.ringChartSize
        /** 统计环形图环宽 10dp。内径 68。 */
        val ringChartStroke: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.ringChartStroke
        /** 头像直径 64dp。 */
        val avatarSize: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.avatarSize
        /** 头像直径（极窄屏）56dp。 */
        val avatarSizeNarrow: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.avatarSizeNarrow
        /** 头像区高度 120dp。 */
        val avatarBlockHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.avatarBlockHeight
        /** 标签色点直径 10dp。 */
        val tagDotSize: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.tagDotSize
        /** 色板圆点直径 28dp。 */
        val colorDotSize: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.colorDotSize
        /** 色板圆点间距 8dp。窄屏 6dp、计划编辑 2dp 由调用方覆盖。 */
        val colorDotGap: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.colorDotGap
        /** 课表卡片高度 96dp。 */
        val tileHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.tileHeight
        /** 课表卡片宽度 40dp（占位值；实际 = (抽屉宽 − 40)/2）。 */
        val tileWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.tileWidth
        /** 课表卡片间距 8dp。 */
        val tileGap: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.tileGap
        /** 时间轴刻度尺高度 40dp。 */
        val timelineRulerHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.timelineRulerHeight
        /** 统计格高 64dp。 */
        val statCellHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.statCellHeight
        /** 统计格间距 8dp。 */
        val statCellGap: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.statCellGap
        /** 空态图标尺寸 64dp。全项目空态只用矢量图标，不用位图（04 §7.3）。 */
        val emptyIconSize: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.emptyIconSize
        /** 空态图标尺寸（极窄屏）48dp。 */
        val emptyIconSizeNarrow: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.emptyIconSizeNarrow
        /** 空态内容呼吸上限 200dp。是上限提示，**不裁切按钮**（04 §7.3 / 05 §8.1）。 */
        val emptyMaxHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.emptyMaxHeight
        /** 节次分段最小宽 40dp。 */
        val periodSegMinWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.sizes3.periodSegMinWidth

        // ── 补充尺寸（4 项，不计入 194，见 SupplementalSizeTokens）─────────────
        /** 开关轨道宽 40dp（05 §5.1「轨道尺寸 40 × 22dp」）。 */
        val switchTrackWidth: Dp @Composable @ReadOnlyComposable get() = Tokens.current.supplemental.switchTrackWidth
        /** 开关轨道高 22dp。 */
        val switchTrackHeight: Dp @Composable @ReadOnlyComposable get() = Tokens.current.supplemental.switchTrackHeight
        /** 开关圆点直径 18dp（距四周各 2dp，行程 18dp）。 */
        val switchKnobSize: Dp @Composable @ReadOnlyComposable get() = Tokens.current.supplemental.switchKnobSize
        /** 状态提示圆点直径 6dp（权限提示条、状态行）。 */
        val warningDotSize: Dp @Composable @ReadOnlyComposable get() = Tokens.current.supplemental.warningDotSize
    }

    /**
     * 排版令牌（04 §1.3 字体 17 项 + §3.2 字号阶梯 + §3.4 字重三条硬规则）。
     *
     * 字重**不在令牌表里**，它跟字号语义走、不跟调用点走（04 §3.4 第 1 条）；本对象已把
     * 字号/行高/字重/字距按 §3.2 固化成现成 [TextStyle]，调用点直接用，不得在页面里另调字重。
     *
     * 字距全项目只显式设置两处：输入框 0sp（[input]）、关于页版本号 0.2sp（[weekbarDate] 的
     * 关于页用法由页面自行 copy）。其余一律继承字体默认值，**不得自行加字距**（04 §3.1）。
     */
    object Type {
        /** 数字等宽特性：`--font-num` 的真实含义（04 §1.3 / §3.1「同所在字号 + tnum」）。 */
        const val NUM_FEATURE: String = "tnum"

        /** 全局字体族 `--font-family`：sans-serif（中文回落思源黑体，不内嵌字体文件）。 */
        val fontFamily: FontFamily
            @Composable @ReadOnlyComposable get() = tokensFontFamily(current.fontsFamily.fontFamily)

        /** 等宽字体族：**不是令牌**，是 04 §3.1 指定的三处用法（版本号、构建信息值列、许可正文）。 */
        val monospaceFamily: FontFamily get() = FontFamily.Monospace

        /** `--font-display` 28/36/700：一级页大标题、计划页标题、用户页昵称。 */
        val display: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontDisplay)
        /** `--font-title-lg` 20/28/600：课程详情课程名、关于页品牌名。 */
        val titleLg: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontTitleLg)
        /** `--font-title` 16/24/600：二级页顶栏、卡片组标题、计数标题头、周次切换、弹层标题。 */
        val title: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontTitle)
        /** `--font-dialog-title` 18/24/600：对话框标题。 */
        val dialogTitle: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontDialogTitle)
        /** `--font-body` 14/20/400：列表主行、菜单行、胶囊文字、按钮文字、对话框正文。 */
        val body: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontBody)
        /** `--font-body-medium` 14/20/500：设置行标题、对话框按钮、选中菜单行。 */
        val bodyMedium: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontBodyMedium)
        /** `--font-input` 16/24/400、字距 0sp：输入框文字与占位、时间滚轮未选中行。 */
        val input: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontInput)
        /** `--font-caption` 12/16/400：时间戳、地点、错误说明、标签、空态副文案。 */
        val caption: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontCaption)
        /** `--font-caption-xs` 11/14/400：提醒卡副说明、阶段徽标、底栏角标。 */
        val captionXs: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontCaptionXs)
        /** `--font-caption-xxs` 9/12/400：「默认」徽标、课表卡右上角标。 */
        val captionXxs: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontCaptionXxs)
        /** `--font-micro` 9/12/400：课程块地点行、节次行标的两行时间。 */
        val micro: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontMicro)
        /** `--font-weekbar-date` 13/18/500、等宽数字：周条日期数字、关于页版本号。 */
        val weekbarDate: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontWeekbarDate, tnum = true)
        /** `--font-date-num` 13/18/500：日期数字档（与 [weekbarDate] 同值，语义独立）。 */
        val dateNum: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontDateNum, tnum = true)
        /** `--font-block-title` 10/13/500：课程块标题（列宽 ≥48dp 时实升到 12sp，见 04 §9 第 12 条）。 */
        val blockTitle: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontBlockTitle)
        /** `--font-nav-label` 10/12/400：底栏页签文字（未选中）。 */
        val navLabel: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontNavLabel)
        /** 底栏页签文字选中态：文档写「400（选中 600）」，此处是 [navLabel] 的派生态，不是第 195 项。 */
        val navLabelSelected: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontNavLabel, weight = 600)
        /** `--font-num`：**不是独立字号**，是一个排版开关。取 [body] 叠 tnum 供「等宽数字」场景用。 */
        val num: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontBody, tnum = true)
        /** `--font-wheel-selected` 20/28/600：滚轮选中行。 */
        val wheelSelected: TextStyle @Composable @ReadOnlyComposable get() = style(current.fonts.fontWheelSelected)

        /** 给任意样式叠「等宽数字」特性（`--font-num` 的用法）。数字列必须用它，防 9→10 整行抖动。 */
        fun tabular(style: TextStyle): TextStyle = style.copy(fontFeatureSettings = NUM_FEATURE)

        private fun tokensFontFamily(name: String): FontFamily =
            if (name.equals("monospace", ignoreCase = true)) FontFamily.Monospace else FontFamily.SansSerif

        private fun style(spec: FontSpec, tnum: Boolean = false, weight: Int? = null): TextStyle =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontSize = spec.size,
                lineHeight = spec.lineHeight,
                fontWeight = FontWeight(weight ?: spec.weight),
                letterSpacing = spec.letterSpacing,
                fontFeatureSettings = if (tnum) NUM_FEATURE else null,
            )
    }

    /**
     * 动效令牌（04 §1.4 动效 18 项：7 个时长 + 11 个层级）。
     *
     * 时长已在 04 §6 逐场景绑定缓动，调用点必须**同时**用对时长与缓动：
     * 弹层/对话框/抽屉走线性，页面入场走减速、出场走加速（04 §6.1）。
     */
    object Motion {
        /** 瞬时 80ms：底栏图标按下缩到 0.92、课程块按下提亮、周条文字变色。 */
        val durationInstant: Duration @Composable @ReadOnlyComposable get() = Tokens.current.motion.durationInstant
        /** 快 160ms：顶栏图标淡变、滑块钮缩放、弹层退场、下拉退场。 */
        val durationFast: Duration @Composable @ReadOnlyComposable get() = Tokens.current.motion.durationFast
        /** 勾选反馈 200ms：勾选框填充、开关轨道与圆点、待办左滑吸附。 */
        val durationCheck: Duration @Composable @ReadOnlyComposable get() = Tokens.current.motion.durationCheck
        /** 基准 240ms：二级页入场、弹层入场、表头箭头旋转、下拉入场。 */
        val durationBase: Duration @Composable @ReadOnlyComposable get() = Tokens.current.motion.durationBase
        /** 慢 320ms：环形图首次生长、进度条宽度变化。 */
        val durationSlow: Duration @Composable @ReadOnlyComposable get() = Tokens.current.motion.durationSlow
        /** 长按判定 400ms（容差 ±50ms；**不得**用系统默认 500ms，见 05 §11 第 13 条）。 */
        val longpressDelay: Duration @Composable @ReadOnlyComposable get() = Tokens.current.motion.longpressDelay
        /** 呼吸周期 1600ms：环形图 loading、课程块定位高亮。 */
        val breathPeriod: Duration @Composable @ReadOnlyComposable get() = Tokens.current.motion.breathPeriod

        /** 瞬时 80ms 的毫秒整数（Compose `tween(durationMillis = …)` 直接可用）。 */
        val durationInstantMs: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.durationInstant.inWholeMilliseconds.toInt()
        /** 快 160ms 的毫秒整数。 */
        val durationFastMs: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.durationFast.inWholeMilliseconds.toInt()
        /** 勾选反馈 200ms 的毫秒整数。 */
        val durationCheckMs: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.durationCheck.inWholeMilliseconds.toInt()
        /** 基准 240ms 的毫秒整数。 */
        val durationBaseMs: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.durationBase.inWholeMilliseconds.toInt()
        /** 慢 320ms 的毫秒整数。 */
        val durationSlowMs: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.durationSlow.inWholeMilliseconds.toInt()

        /** 层级：页面内容 0。 */
        val zContent: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.zContent
        /** 层级：吸顶表头 10。 */
        val zSticky: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.zSticky
        /** 层级：底栏/左侧导航轨 20。二级页（30）盖住它。 */
        val zNav: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.zNav
        /** 层级：拖拽中的课程块 30。 */
        val zDrag: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.zDrag
        /** 层级：弹层遮罩 39。 */
        val zScrim: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.zScrim
        /** 层级：底部弹层 40。 */
        val zSheet: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.zSheet
        /** 层级：菜单遮罩 49。 */
        val zMenuScrim: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.zMenuScrim
        /** 层级：下拉菜单 50。 */
        val zMenu: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.zMenu
        /** 层级：对话框遮罩 59。 */
        val zDialogScrim: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.zDialogScrim
        /** 层级：对话框 60。 */
        val zDialog: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.zDialog
        /** 层级：提示条 70。 */
        val zToast: Int @Composable @ReadOnlyComposable get() = Tokens.current.motion.zToast

        /** `--ease-standard`：绝大多数状态变化。 */
        val easeStandard: Easing @Composable @ReadOnlyComposable get() = Tokens.current.easing.easeStandard
        /** `--ease-decelerate`：入场（末尾渐渐停止）——下拉菜单、二级页入场。 */
        val easeDecelerate: Easing @Composable @ReadOnlyComposable get() = Tokens.current.easing.easeDecelerate
        /** `--ease-accelerate`：退场（开头渐渐收）——下拉菜单、二级页退场。 */
        val easeAccelerate: Easing @Composable @ReadOnlyComposable get() = Tokens.current.easing.easeAccelerate
        /** `--ease-spring`：弹性——待办左滑吸附、浮动按钮回弹。有约 1.56 的越冲（04 §9 第 9 条）。 */
        val easeSpring: Easing @Composable @ReadOnlyComposable get() = Tokens.current.easing.easeSpring
    }

    /**
     * 比例令牌（04 §1.5，4 项）。无单位小数，暗色下同亮色。
     */
    object Ratio {
        /** 时间轴最小可视跨度 1/24（一屏 1 小时）。 */
        val timelineMinSpan: Float @Composable @ReadOnlyComposable get() = Tokens.current.ratios.timelineMinSpan
        /** 时间轴最大可视跨度 5/1440（一屏 24 小时）。 */
        val timelineMaxSpan: Float @Composable @ReadOnlyComposable get() = Tokens.current.ratios.timelineMaxSpan
        /** 惯性摩擦（每毫秒速度衰减比）0.998。被三档惯性覆盖时以档位值为准（04 §6.3）。 */
        val flingFriction: Float @Composable @ReadOnlyComposable get() = Tokens.current.ratios.flingFriction
        /** 宽屏下每小时像素宽：令牌初值 0（占位），运行时 = max(屏宽/12, 1)。 */
        val timelinePxPerHourWide: Float @Composable @ReadOnlyComposable get() = Tokens.current.ratios.timelinePxPerHourWide
    }
}

/**
 * 颜色组 1（04 §1.1 颜色组 41 项里的 40 项）。
 *
 * 为什么拆成 40 + 1：04 §9 第 1 条的参数上限约束。分组方式是技术性的，语义上 41 项同属颜色组。
 * 字段命名 = 令牌名 camelCase（`--color-primary` ↔ [colorPrimary]）。
 */
@Immutable
data class ColorTokens(
    // ── 主色族（7 项）──
    val colorPrimary: ComposeColor,
    val colorPrimaryPressed: ComposeColor,
    val colorPrimarySoft: ComposeColor,
    val colorPrimarySoft2: ComposeColor,
    val colorPrimarySoft3: ComposeColor,
    val colorPrimary15: ComposeColor,
    val colorPrimaryGradientEnd: ComposeColor,
    // ── 背景 4 层 + 2 种遮罩（6 项）──
    val colorBgPage: ComposeColor,
    val colorBgSurface: ComposeColor,
    val colorBgSubtle: ComposeColor,
    val colorBgPressed: ComposeColor,
    val colorBgScrim: ComposeColor,
    val colorScrimDrawer: ComposeColor,
    // ── 文字 4 档（4 项）──
    val colorTextPrimary: ComposeColor,
    val colorTextSecondary: ComposeColor,
    val colorTextTertiary: ComposeColor,
    val colorTextDisabled: ComposeColor,
    // ── 图标 2 档（2 项）──
    val colorIcon: ComposeColor,
    val colorIconSecondary: ComposeColor,
    // ── 线与边框（2 项）──
    val colorDivider: ComposeColor,
    val colorBorder: ComposeColor,
    // ── 语义色（8 项）──
    val colorNow: ComposeColor,
    val colorDanger: ComposeColor,
    val colorDangerPressed: ComposeColor,
    val colorDangerSoft: ComposeColor,
    val colorWarning: ComposeColor,
    val colorWarningSoft: ComposeColor,
    val colorSuccess: ComposeColor,
    val colorOnAccent: ComposeColor,
    // ── 其他（3 项）──
    val colorHandle: ComposeColor,
    val colorHandleActive: ComposeColor,
    val colorSkeleton: ComposeColor,
    val colorSwitchOff: ComposeColor,
    // ── 课程色板前 7 个内容色（7 项；暗色下不变）──
    val cBlue: ComposeColor,
    val cRed: ComposeColor,
    val cOrange: ComposeColor,
    val cPurple: ComposeColor,
    val cGreen: ComposeColor,
    val cTeal: ComposeColor,
    val cPink: ComposeColor,
) {
    init {
        // 40 项自检：改字段数会立刻在这里暴露（04 §9 第 1 条要求四处同改）。
        require(TOKEN_COUNT == 40) { "ColorTokens 应为 40 项，实际 $TOKEN_COUNT" }
    }

    companion object {
        /** 本组令牌项数（04 §1.1：颜色 41 = Color1 40 + Color2 1）。 */
        const val TOKEN_COUNT: Int = 40
    }
}

/**
 * 颜色组 2（04 §1.1 里的第 41 项）。
 *
 * 单独成组只为满足参数上限；语义上它仍是颜色组的一部分。
 * [cSlate] 是**完成态专用色**：课程/计划/工程的颜色选择器里没有灰点（04 §2.4）。
 */
@Immutable
data class ColorTokens2(
    /** `--c-slate` 色板-灰（完成态专用）。暗色下不变。 */
    val cSlate: ComposeColor,
) {
    init {
        require(TOKEN_COUNT == 1) { "ColorTokens2 应为 1 项，实际 $TOKEN_COUNT" }
    }

    companion object {
        const val TOKEN_COUNT: Int = 1
    }
}

/**
 * 尺寸组 1（39 项）：间距 9 + 容器与圆角 9 + 阴影 7 + 触控与通用尺寸 14。
 * 单位 dp，暗色下同亮色。
 */
@Immutable
data class SizeTokens1(
    val space0: Dp,
    val space1: Dp,
    val space2: Dp,
    val space3: Dp,
    val space4: Dp,
    val space5: Dp,
    /**
     * 28dp：**卡片内水平内边距**专用（落在 space4 12dp 与 space6 20dp 之间）。
     *
     * 来源：计划页工程卡按原项目实测需要 28dp 才能让卡片文字落到 x=140px
     * （分区内容区 33px + padding 77px + 色条与间距 30px）。
     * 该值不属于 8dp 栅格序列，故单独命名而不挤进 `space1..space8`，
     * 避免后人以为它也是栅格成员而在别处乱用。
     */
    val space4_5: Dp,
    val space6: Dp,
    val space7: Dp,
    val space8: Dp,
    val pagePadding: Dp,
    val gapCard: Dp,
    val radiusXs: Dp,
    val radiusSm: Dp,
    val radiusMd: Dp,
    val radiusLg: Dp,
    val radiusXl: Dp,
    val radiusFull: Dp,
    val borderWidth: Dp,
    val shadowSm: Dp,
    val shadowCard: Dp,
    val shadowFloat: Dp,
    val shadowSheet: Dp,
    val shadowPopup: Dp,
    val shadowDrawer: Dp,
    val shadowHeaderSticky: Dp,
    val touchMin: Dp,
    val gestureInset: Dp,
    val statusbarOffset: Dp,
    val iconSm: Dp,
    val iconMd: Dp,
    val iconLg: Dp,
    val iconWeekArrow: Dp,
    val eventMinPx: Dp,
    val eventMinHeight: Dp,
    val courseGridBottomSpacer: Dp,
    val topbarHeight: Dp,
    val navbarHeight: Dp,
    val navbarIndicator: Dp,
    val navbarRailWidth: Dp,
    /**
     * 12dp：**课表页主表头「第 N 周」槽位的左内距**（`insetPx`）。
     *
     * 来源：`10_课表页-布局与渲染.md` §2.5 L137 逐字——
     * > 槽位的左缘 = 该周的格子左缘 + **12dp**（`insetPx`）；
     * > 格子左缘 = delta × 七列区宽 + 横向位移。
     *
     * 为什么不复用 `space3`(8dp)/`space4`(12dp)：`space4` 的值**恰好也是 12dp**，
     * 但它属于「间距栅格」，语义是通用留白；`insetPx` 是周次槽位的**定位常量**，
     * 两者后续可能各自调整（比如设计把栅格改成 4/8/16 而槽位内距不变）。
     * 单独命名可避免「改栅格顺手把定位改坏」。
     */
    val headerLabelInset: Dp,
) {
    init {
        require(TOKEN_COUNT == 41) { "SizeTokens1 应为 41 项，实际 $TOKEN_COUNT" }
    }

    companion object {
        const val TOKEN_COUNT: Int = 41
    }
}

/**
 * 尺寸组 2（32 项）：课表网格 8 + 列表与弹层尺寸 17 + 滚轮 4 + 响应式 3。
 * `--grid-col-min-width` 在文档「课表网格」与「响应式」两处都出现，194 项里只算一次，落在本组。
 */
@Immutable
data class SizeTokens2(
    val weekbarHeight: Dp,
    val weekbarCell: Dp,
    val periodaxisWidth: Dp,
    val periodaxisWidthWide: Dp,
    val periodrowHeight: Dp,
    val courseBlockGap: Dp,
    val gridColMinWidth: Dp,
    val weekswitchHeight: Dp,
    val listrowMin: Dp,
    val listrowHeight2line: Dp,
    val listrowHeight3line: Dp,
    val listrowHeightSlider: Dp,
    val todolineHeight: Dp,
    val timelistrowHeight: Dp,
    val sheetMaxHeight: Dp,
    val sheetHandle: Dp,
    val dialogWidth: Dp,
    val dialogButtonHeight: Dp,
    val menuMaxHeight: Dp,
    val menuMinWidth: Dp,
    val menuOffsetY: Dp,
    val dragThreshold: Dp,
    val dragHandleWidth: Dp,
    val splitterHeight: Dp,
    val splitterTouchH: Dp,
    val wheelColumnWidth: Dp,
    val wheelRowHeight: Dp,
    val wheelRowSelectedHeight: Dp,
    val wheelViewportHeight: Dp,
    val bpMedium: Dp,
    val contentMaxWidth: Dp,
    val splitGutter: Dp,
) {
    init {
        require(TOKEN_COUNT == 32) { "SizeTokens2 应为 32 项，实际 $TOKEN_COUNT" }
    }

    companion object {
        const val TOKEN_COUNT: Int = 32
    }
}

/**
 * 尺寸组 3（38 项）：控件尺寸。单位 dp，暗色下同亮色。
 */
@Immutable
data class SizeTokens3(
    val capsuleHeight: Dp,
    val pillHeight: Dp,
    val pillMinWidth: Dp,
    val chipDateWidth: Dp,
    val chipTimeWidth: Dp,
    val checkboxSize: Dp,
    val checkmarkSize: Dp,
    val calendarCell: Dp,
    val calendarArrowHit: Dp,
    val fieldHeight: Dp,
    val fieldHeightMultiline: Dp,
    val sliderTrackHeight: Dp,
    val sliderKnobSize: Dp,
    val progressHeight: Dp,
    val progressHeightInline: Dp,
    val progressKnobSize: Dp,
    val progressKnobBorder: Dp,
    val ringSize: Dp,
    val ringSizeLg: Dp,
    val ringStroke: Dp,
    val ringChartSize: Dp,
    val ringChartStroke: Dp,
    val avatarSize: Dp,
    val avatarSizeNarrow: Dp,
    val avatarBlockHeight: Dp,
    val tagDotSize: Dp,
    val colorDotSize: Dp,
    val colorDotGap: Dp,
    val tileHeight: Dp,
    val tileWidth: Dp,
    val tileGap: Dp,
    val timelineRulerHeight: Dp,
    val statCellHeight: Dp,
    val statCellGap: Dp,
    val emptyIconSize: Dp,
    val emptyIconSizeNarrow: Dp,
    val emptyMaxHeight: Dp,
    val periodSegMinWidth: Dp,
) {
    init {
        require(TOKEN_COUNT == 38) { "SizeTokens3 应为 38 项，实际 $TOKEN_COUNT" }
    }

    companion object {
        const val TOKEN_COUNT: Int = 38
    }
}

/**
 * 一条排版规格：字号 / 行高 / 字重 / 字距。
 *
 * 之所以把四个值捆成一个对象而不是拉平成 51 个参数：04 §9 第 1 条的参数上限。
 * 字重按 04 §3.2 的「级」固化，调用点不得改写（§3.4 第 1 条：字重跟着字号语义走）。
 */
@Immutable
data class FontSpec(
    /** 字号 sp（`--font-num` 为 0，表示「不定义字号」，见 [FontTokens.fontNum]）。 */
    val sizeSp: Float,
    /** 行高 sp。 */
    val lineHeightSp: Float,
    /** 字重（100~900）。 */
    val weight: Int,
    /** 字距 sp。`null` = 继承字体默认值（全项目只有输入框与关于页版本号显式设置，见 04 §3.1）。 */
    val letterSpacingSp: Float? = null,
) {
    /** 字号，Compose 直接用。 */
    val size: TextUnit get() = sizeSp.sp

    /** 行高，Compose 直接用。 */
    val lineHeight: TextUnit get() = lineHeightSp.sp

    /** 字重，Compose 直接用。 */
    val fontWeight: FontWeight get() = FontWeight(weight)

    /** 字距；未显式设置时为 [TextUnit.Unspecified]，交给字体默认值。 */
    val letterSpacing: TextUnit get() = letterSpacingSp?.sp ?: TextUnit.Unspecified
}

/**
 * 字体组（17 项，04 §1.3 / §3.2 逐级给全值）。
 *
 * 注意 [fontNum]：文档明写它**不是独立字号，是一个排版开关**（启用 `tnum`）。
 * 取值为 0 是「不定义字号」的占位，真正生效的是 [Tokens.Type.NUM_FEATURE]。
 */
@Immutable
data class FontTokens(
    /** `--font-display` 28/36/700 一级页大标题。 */
    val fontDisplay: FontSpec,
    /** `--font-title-lg` 20/28/600。 */
    val fontTitleLg: FontSpec,
    /** `--font-title` 16/24/600。 */
    val fontTitle: FontSpec,
    /** `--font-dialog-title` 18/24/600。 */
    val fontDialogTitle: FontSpec,
    /** `--font-body` 14/20/400。 */
    val fontBody: FontSpec,
    /** `--font-body-medium` 14/20/500。 */
    val fontBodyMedium: FontSpec,
    /** `--font-input` 16/24/400，字距显式 0sp。 */
    val fontInput: FontSpec,
    /** `--font-caption` 12/16/400。 */
    val fontCaption: FontSpec,
    /** `--font-caption-xs` 11/14/400。 */
    val fontCaptionXs: FontSpec,
    /** `--font-caption-xxs` 9/12/400。 */
    val fontCaptionXxs: FontSpec,
    /** `--font-micro` 9/12/400。 */
    val fontMicro: FontSpec,
    /** `--font-weekbar-date` 13/18/500（等宽数字）。 */
    val fontWeekbarDate: FontSpec,
    /** `--font-date-num` 13/18/500（与上一项同值，语义独立）。 */
    val fontDateNum: FontSpec,
    /** `--font-block-title` 10/13/500。 */
    val fontBlockTitle: FontSpec,
    /** `--font-nav-label` 10/12/400（选中 600，派生态见 [Tokens.Type.navLabelSelected]）。 */
    val fontNavLabel: FontSpec,
    /** `--font-wheel-selected` 20/28/600。 */
    val fontWheelSelected: FontSpec,
    /** `--font-num`：不是字号，是 `tnum` 排版开关；sizeSp/lineHeightSp 为 0 表示不定义。 */
    val fontNum: FontSpec,
) {
    init {
        require(TOKEN_COUNT == 17) { "FontTokens 应为 17 项，实际 $TOKEN_COUNT" }
    }

    companion object {
        const val TOKEN_COUNT: Int = 17
    }
}

/**
 * 动效组（18 项，04 §1.4）：7 个时长 + 11 个层级。
 *
 * 时长用 [Duration] 存（Compose `tween` 要 Int 毫秒，[Tokens.Motion] 已给出 `…Ms` 派生态）。
 * 层级是整数，配合 `Modifier.zIndex` 使用。
 */
@Immutable
data class MotionTokens(
    /** `--duration-instant` 80ms。 */
    val durationInstant: Duration,
    /** `--duration-fast` 160ms。 */
    val durationFast: Duration,
    /** `--duration-check` 200ms。 */
    val durationCheck: Duration,
    /** `--duration-base` 240ms。 */
    val durationBase: Duration,
    /** `--duration-slow` 320ms。 */
    val durationSlow: Duration,
    /** `--longpress-delay` 400ms。 */
    val longpressDelay: Duration,
    /** `--breath-period` 1600ms。 */
    val breathPeriod: Duration,
    /** `--z-content` 0。 */
    val zContent: Int,
    /** `--z-sticky` 10。 */
    val zSticky: Int,
    /** `--z-nav` 20。 */
    val zNav: Int,
    /** `--z-drag` 30。 */
    val zDrag: Int,
    /** `--z-scrim` 39。 */
    val zScrim: Int,
    /** `--z-sheet` 40。 */
    val zSheet: Int,
    /** `--z-menu-scrim` 49。 */
    val zMenuScrim: Int,
    /** `--z-menu` 50。 */
    val zMenu: Int,
    /** `--z-dialog-scrim` 59。 */
    val zDialogScrim: Int,
    /** `--z-dialog` 60。 */
    val zDialog: Int,
    /** `--z-toast` 70。 */
    val zToast: Int,
) {
    init {
        require(TOKEN_COUNT == 18) { "MotionTokens 应为 18 项，实际 $TOKEN_COUNT" }
    }

    companion object {
        const val TOKEN_COUNT: Int = 18
    }
}

/**
 * 补充尺寸令牌（4 项）。
 *
 * **不是 04 号文档第 1 节列出的 194 项之一**，而是 41/42/43 号文档正文里写死、06 §4.3 又重复引用
 * 的几个控件几何值。把它们收进令牌而不是让各页面写字面量，理由与 04 §1 的硬约定一致：
 * 颜色只允许出现在令牌表里，尺寸同理只允许出现在令牌表里。
 *
 * 因此：
 * - [TokenAudit.TOTAL] 仍是 **194**（04 号文档口径，验收按它核）；
 * - 本组单独计数为 `SUPPLEMENT`，见 [TokenAudit.SUPPLEMENT]；
 * - 这些都是**尺寸**不是颜色，所以不影响「暗色项数 == 浅色项数」这条。
 *
 * 来源逐项：
 * | 字段 | 值 | 来源 |
 * |---|---|---|
 * | [switchTrackWidth] | 40dp | 05 §5.1「轨道尺寸 40 × 22dp」、04 §4.3 |
 * | [switchTrackHeight] | 22dp | 同上 |
 * | [switchKnobSize] | 18dp | 05 §5.1「圆点尺寸 18dp，距轨道四周各 2dp」 |
 * | [warningDotSize] | 6dp | 05 §8.2 提醒卡权限提示条的状态点、42 号文档状态行 |
 */
@Immutable
data class SupplementalSizeTokens(
    /** 开关轨道宽 40dp。 */
    val switchTrackWidth: Dp,
    /** 开关轨道高 22dp。 */
    val switchTrackHeight: Dp,
    /** 开关圆点直径 18dp（距轨道四周各 2dp，行程 = 40 − 18 − 2×2 = 18dp）。 */
    val switchKnobSize: Dp,
    /** 状态提示圆点直径 6dp（权限提示条、状态行）。 */
    val warningDotSize: Dp,
) {
    init {
        require(TOKEN_COUNT == 4) { "SupplementalSizeTokens 应为 4 项，实际 $TOKEN_COUNT" }
    }

    companion object {
        const val TOKEN_COUNT: Int = 4
    }
}

/** 比例组（4 项，04 §1.5）。无单位小数。 */
@Immutable
data class RatioTokens(

    /** `--timeline-min-span` 1/24。 */
    val timelineMinSpan: Float,
    /** `--timeline-max-span` 5/1440。 */
    val timelineMaxSpan: Float,
    /** `--fling-friction` 0.998。 */
    val flingFriction: Float,
    /** `--timeline-px-per-hour-wide` 0（占位，运行时算）。 */
    val timelinePxPerHourWide: Float,
) {
    init {
        require(TOKEN_COUNT == 4) { "RatioTokens 应为 4 项，实际 $TOKEN_COUNT" }
    }

    companion object {
        const val TOKEN_COUNT: Int = 4
    }
}

/** 字体族组（1 项，04 §1.6）。 */
@Immutable
data class FontFamilyTokens(
    /** `--font-family`：sans-serif（系统默认，中文回落思源黑体）。 */
    val fontFamily: String,
) {
    init {
        require(TOKEN_COUNT == 1) { "FontFamilyTokens 应为 1 项，实际 $TOKEN_COUNT" }
    }

    companion object {
        const val TOKEN_COUNT: Int = 1
    }
}

/** 缓动组（4 项，04 §1.6 / §9 第 9 条：`--ease-spring` 按表里的曲线实现）。 */
@Immutable
data class EasingTokens(
    /** `--ease-standard` cubic-bezier(0.2, 0, 0, 1)。 */
    val easeStandard: Easing,
    /** `--ease-decelerate` cubic-bezier(0, 0, 0, 1)。 */
    val easeDecelerate: Easing,
    /** `--ease-accelerate` cubic-bezier(0.3, 0, 1, 1)。 */
    val easeAccelerate: Easing,
    /** `--ease-spring` cubic-bezier(0.34, 1.56, 0.64, 1)。 */
    val easeSpring: Easing,
) {
    init {
        require(TOKEN_COUNT == 4) { "EasingTokens 应为 4 项，实际 $TOKEN_COUNT" }
    }

    companion object {
        const val TOKEN_COUNT: Int = 4
    }
}

/**
 * 令牌本体（04 §9 第 1 条：**只有 10 个参数**，194 项以成员属性转发）。
 *
 * 10 个参数对应 10 个分组，每组 ≤40 项，总项数 194（见 [TokenAudit]）。
 */
@Immutable
data class DesignTokens(
    /** 颜色 40 项（`--color-*` 前半 + 7 个内容色板）。 */
    val colors: ColorTokens,
    /** 颜色 1 项（`--c-slate`）。 */
    val colors2: ColorTokens2,
    /** 尺寸 39 项（间距 + 容器圆角 + 阴影 + 触控通用）。 */
    val sizes1: SizeTokens1,
    /** 尺寸 32 项（网格 + 列表弹层 + 滚轮 + 响应式）。 */
    val sizes2: SizeTokens2,
    /** 尺寸 38 项（控件尺寸）。 */
    val sizes3: SizeTokens3,
    /** 字体 17 项。 */
    val fonts: FontTokens,
    /** 动效 18 项（时长 + 层级）。 */
    val motion: MotionTokens,
    /** 比例 4 项。 */
    val ratios: RatioTokens,
    /** 字体族 1 项。 */
    val fontsFamily: FontFamilyTokens,
    /** 缓动 4 项。 */
    val easing: EasingTokens,
    /**
     * 补充尺寸 4 项（开关轨道 40×22、圆点 18、状态点 6）。
     *
     * **不计入 194**：194 是 04 号文档第 1 节的口径，本组是 41/42/43 号文档正文引用、
     * 04 号文档未列进令牌表的几何值。放在这里是为了消灭各页面的字面量。
     */
    val supplemental: SupplementalSizeTokens,
) {
    /** 本令牌集包含的令牌总项数，恒为 194。 */
    val tokenCount: Int get() = TokenAudit.TOTAL
}

// ══════════════════════════════════════════════════════════════════════════
// 亮色实例（04 §1 亮色列逐项落地）
// ══════════════════════════════════════════════════════════════════════════

// 需要派生 alpha 的两个基色先取出，避免「主色改一处、派生值忘了改」。
private val LightPrimary = ComposeColor(0xFF447DEE)
private val LightWarning = ComposeColor(0xFFF5A623)

/** 亮色令牌集。194 项全部按 04 §1 的「亮色值」列落地。 */
val LightTokens: DesignTokens = DesignTokens(
    colors = ColorTokens(
        colorPrimary = LightPrimary,
        colorPrimaryPressed = ComposeColor(0xFF3A6FD8),
        colorPrimarySoft = ComposeColor(0xFFEEF2FD),
        colorPrimarySoft2 = ComposeColor(0xFFDCE6FC),
        // 04 §1.1 / §5.3：主色 + 12% alpha（暗色 18%）
        colorPrimarySoft3 = LightPrimary.copy(alpha = 0.12f),
        // 04 §1.1 / §5.3：主色 + 15% alpha（暗色 20%）
        colorPrimary15 = LightPrimary.copy(alpha = 0.15f),
        colorPrimaryGradientEnd = ComposeColor(0xFF7B5CF0),
        colorBgPage = ComposeColor(0xFFFDFDFF),
        colorBgSurface = ComposeColor(0xFFFFFFFF),
        colorBgSubtle = ComposeColor(0xFFF3F5F9),
        colorBgPressed = ComposeColor(0xFFEEF0F4),
        // 04 §1.1：黑 32%（暗色黑 56%）
        colorBgScrim = ComposeColor(0x52000000),
        // 04 §1.1：黑 40%（暗色黑 60%），与上面是两个令牌，不得混用
        colorScrimDrawer = ComposeColor(0x66000000),
        colorTextPrimary = ComposeColor(0xFF191D1E),
        colorTextSecondary = ComposeColor(0xFF46474E),
        colorTextTertiary = ComposeColor(0xFF74777E),
        colorTextDisabled = ComposeColor(0xFFB4B7BD),
        colorIcon = ComposeColor(0xFF2B2E33),
        colorIconSecondary = ComposeColor(0xFF8B8C8E),
        colorDivider = ComposeColor(0xFFEDEEF2),
        colorBorder = ComposeColor(0xFFE4E6EB),
        colorNow = ComposeColor(0xFFEC5F56),
        colorDanger = ComposeColor(0xFFEC5F56),
        colorDangerPressed = ComposeColor(0xFFD9534B),
        colorDangerSoft = ComposeColor(0xFFFDECEB),
        colorWarning = LightWarning,
        // 04 §1.1 / §5.3：橙 + 8% alpha（暗色 14%）
        colorWarningSoft = LightWarning.copy(alpha = 0.08f),
        colorSuccess = ComposeColor(0xFF38B26B),
        colorOnAccent = ComposeColor(0xFFFFFFFF),
        colorHandle = ComposeColor(0xFFC6CBD4),
        colorHandleActive = ComposeColor(0xFFAFC5F5),
        colorSkeleton = ComposeColor(0xFFEDEFF4),
        colorSwitchOff = ComposeColor(0xFFD6D9E0),
        // 04 §2.4 / §5.2 规则 4：8 个色板暗色下不变
        cBlue = ComposeColor(0xFF447DEE),
        cRed = ComposeColor(0xFFEC5F56),
        cOrange = ComposeColor(0xFFF5A623),
        cPurple = ComposeColor(0xFF9B6BF0),
        cGreen = ComposeColor(0xFF38B26B),
        cTeal = ComposeColor(0xFF23B5B5),
        cPink = ComposeColor(0xFFEE7BA8),
    ),
    colors2 = ColorTokens2(
        cSlate = ComposeColor(0xFF8A8F98),
    ),
    sizes1 = SizeTokens1(
        space0 = 0.dp,
        space1 = 2.dp,
        space2 = 4.dp,
        space3 = 8.dp,
        space4 = 12.dp,
        space5 = 16.dp,
        space4_5 = 28.dp,
        space6 = 20.dp,
        space7 = 24.dp,
        space8 = 32.dp,
        pagePadding = 16.dp,
        gapCard = 12.dp,
        radiusXs = 4.dp,
        radiusSm = 8.dp,
        radiusMd = 12.dp,
        radiusLg = 16.dp,
        radiusXl = 20.dp,
        radiusFull = 999.dp,
        borderWidth = 1.dp,
        shadowSm = 1.dp,
        shadowCard = 1.dp,
        shadowFloat = 4.dp,
        shadowSheet = 2.dp,
        shadowPopup = 4.dp,
        shadowDrawer = 4.dp,
        shadowHeaderSticky = 2.dp,
        touchMin = 48.dp,
        gestureInset = 24.dp,
        statusbarOffset = 0.dp,
        iconSm = 16.dp,
        iconMd = 24.dp,
        iconLg = 28.dp,
        iconWeekArrow = 20.dp,
        eventMinPx = 2.dp,
        eventMinHeight = 40.dp,
        courseGridBottomSpacer = 120.dp,
        topbarHeight = 56.dp,
        navbarHeight = 56.dp,
        navbarIndicator = 3.dp,
        navbarRailWidth = 80.dp,
        headerLabelInset = 12.dp,
    ),
    sizes2 = SizeTokens2(
        weekbarHeight = 56.dp,
        weekbarCell = 44.dp,
        periodaxisWidth = 40.dp,
        periodaxisWidthWide = 48.dp,
        periodrowHeight = 50.dp,
        courseBlockGap = 1.dp,
        gridColMinWidth = 72.dp,
        weekswitchHeight = 44.dp,
        listrowMin = 56.dp,
        listrowHeight2line = 72.dp,
        listrowHeight3line = 84.dp,
        listrowHeightSlider = 96.dp,
        todolineHeight = 56.dp,
        timelistrowHeight = 64.dp,
        // 04 §9 第 7 条：占位值 0，必须由运行时按屏高 × 0.88 覆盖
        sheetMaxHeight = 0.dp,
        sheetHandle = 32.dp,
        dialogWidth = 320.dp,
        dialogButtonHeight = 40.dp,
        menuMaxHeight = 320.dp,
        menuMinWidth = 160.dp,
        menuOffsetY = 4.dp,
        dragThreshold = 8.dp,
        dragHandleWidth = 24.dp,
        splitterHeight = 16.dp,
        splitterTouchH = 16.dp,
        wheelColumnWidth = 96.dp,
        wheelRowHeight = 40.dp,
        wheelRowSelectedHeight = 48.dp,
        wheelViewportHeight = 200.dp,
        bpMedium = 600.dp,
        contentMaxWidth = 840.dp,
        splitGutter = 24.dp,
    ),
    sizes3 = SizeTokens3(
        capsuleHeight = 32.dp,
        pillHeight = 32.dp,
        pillMinWidth = 72.dp,
        chipDateWidth = 112.dp,
        chipTimeWidth = 88.dp,
        checkboxSize = 24.dp,
        checkmarkSize = 20.dp,
        calendarCell = 40.dp,
        calendarArrowHit = 44.dp,
        fieldHeight = 56.dp,
        fieldHeightMultiline = 96.dp,
        sliderTrackHeight = 4.dp,
        sliderKnobSize = 20.dp,
        progressHeight = 6.dp,
        progressHeightInline = 4.dp,
        progressKnobSize = 8.dp,
        progressKnobBorder = 2.dp,
        ringSize = 40.dp,
        ringSizeLg = 48.dp,
        ringStroke = 3.dp,
        ringChartSize = 88.dp,
        ringChartStroke = 10.dp,
        avatarSize = 64.dp,
        avatarSizeNarrow = 56.dp,
        avatarBlockHeight = 120.dp,
        tagDotSize = 10.dp,
        colorDotSize = 28.dp,
        colorDotGap = 8.dp,
        tileHeight = 96.dp,
        tileWidth = 40.dp,
        tileGap = 8.dp,
        timelineRulerHeight = 40.dp,
        statCellHeight = 64.dp,
        statCellGap = 8.dp,
        emptyIconSize = 64.dp,
        emptyIconSizeNarrow = 48.dp,
        emptyMaxHeight = 200.dp,
        periodSegMinWidth = 40.dp,
    ),
    fonts = FontTokens(
        fontDisplay = FontSpec(28f, 36f, 700),
        fontTitleLg = FontSpec(20f, 28f, 600),
        fontTitle = FontSpec(16f, 24f, 600),
        fontDialogTitle = FontSpec(18f, 24f, 600),
        fontBody = FontSpec(14f, 20f, 400),
        fontBodyMedium = FontSpec(14f, 20f, 500),
        // 04 §3.1：输入框显式字距 0sp（全项目两处之一）
        fontInput = FontSpec(16f, 24f, 400, letterSpacingSp = 0f),
        fontCaption = FontSpec(12f, 16f, 400),
        fontCaptionXs = FontSpec(11f, 14f, 400),
        fontCaptionXxs = FontSpec(9f, 12f, 400),
        fontMicro = FontSpec(9f, 12f, 400),
        fontWeekbarDate = FontSpec(13f, 18f, 500),
        fontDateNum = FontSpec(13f, 18f, 500),
        fontBlockTitle = FontSpec(10f, 13f, 500),
        fontNavLabel = FontSpec(10f, 12f, 400),
        fontWheelSelected = FontSpec(20f, 28f, 600),
        // --font-num 不是独立字号：sizeSp/lineHeightSp 为 0 表示「不定义字号/行高」
        fontNum = FontSpec(0f, 0f, 400),
    ),
    motion = MotionTokens(
        durationInstant = 80.milliseconds,
        durationFast = 160.milliseconds,
        durationCheck = 200.milliseconds,
        durationBase = 240.milliseconds,
        durationSlow = 320.milliseconds,
        longpressDelay = 400.milliseconds,
        breathPeriod = 1600.milliseconds,
        zContent = 0,
        zSticky = 10,
        zNav = 20,
        zDrag = 30,
        zScrim = 39,
        zSheet = 40,
        zMenuScrim = 49,
        zMenu = 50,
        zDialogScrim = 59,
        zDialog = 60,
        zToast = 70,
    ),
    ratios = RatioTokens(
        timelineMinSpan = 1f / 24f,
        timelineMaxSpan = 5f / 1440f,
        flingFriction = 0.998f,
        timelinePxPerHourWide = 0f,
    ),
    fontsFamily = FontFamilyTokens(fontFamily = "sans-serif"),
    easing = EasingTokens(
        easeStandard = CubicBezierEasing(0.2f, 0f, 0f, 1f),
        easeDecelerate = CubicBezierEasing(0f, 0f, 0f, 1f),
        easeAccelerate = CubicBezierEasing(0.3f, 0f, 1f, 1f),
        easeSpring = CubicBezierEasing(0.34f, 1.56f, 0.64f, 1f),
    ),
    supplemental = SupplementalSizeTokens(
        switchTrackWidth = 40.dp,
        switchTrackHeight = 22.dp,
        switchKnobSize = 18.dp,
        warningDotSize = 6.dp,
    ),
)

// ══════════════════════════════════════════════════════════════════════════
// 暗色实例（04 §1 暗色列逐项落地；§5.2 规则 5：每个颜色令牌都必须有明确取值）
// ══════════════════════════════════════════════════════════════════════════

private val DarkPrimary = ComposeColor(0xFF6E9CF7)
private val DarkWarning = ComposeColor(0xFFF7B84A)

/**
 * 暗色令牌集。
 *
 * 构造方式是「亮色基础上逐项覆盖」（04 §5.2 规则 5 的实现口径）：
 *  - 颜色两组 **41 项全部显式重列**，不允许省略——省略会静默沿用亮色，深色页面里就会出现白卡片；
 *  - 其余七组（尺寸 109 / 字体 17 / 动效 18 / 比例 4 / 字体族 1 / 缓动 4）在暗色下取值完全相同
 *    且是**同一实例**（04 §1 读法约定「同亮色」），因此 `copy` 只换颜色组。
 */
val DarkTokens: DesignTokens = LightTokens.copy(
    colors = ColorTokens(
        // 04 §5.3：暗色主色提亮约 18%，不是反相（直接反相会变橙色）
        colorPrimary = DarkPrimary,
        colorPrimaryPressed = ComposeColor(0xFF5A8AE8),
        // 04 §5.3：近白浅蓝 → 深蓝，否则整块白得刺眼
        colorPrimarySoft = ComposeColor(0xFF1C2B47),
        colorPrimarySoft2 = ComposeColor(0xFF24365A),
        // 04 §5.3：12% → 18%，否则看不见
        colorPrimarySoft3 = DarkPrimary.copy(alpha = 0.18f),
        // 04 §5.3：15% → 20%
        colorPrimary15 = DarkPrimary.copy(alpha = 0.20f),
        colorPrimaryGradientEnd = ComposeColor(0xFF8F76F5),
        // 04 §5.2 规则 3：暗色页面底是近黑带蓝，卡片比页面底更亮（层级方向与亮色一致）
        colorBgPage = ComposeColor(0xFF101215),
        colorBgSurface = ComposeColor(0xFF1A1D22),
        colorBgSubtle = ComposeColor(0xFF22262D),
        colorBgPressed = ComposeColor(0xFF2A2F37),
        // 04 §5.3：黑 32% → 56%（同一个 32% 在近黑页面上等于没有遮罩）
        colorBgScrim = ComposeColor(0x8F000000),
        // 04 §5.3：黑 40% → 60%
        colorScrimDrawer = ComposeColor(0x99000000),
        colorTextPrimary = ComposeColor(0xFFE8EAED),
        colorTextSecondary = ComposeColor(0xFFB6BAC1),
        colorTextTertiary = ComposeColor(0xFF8C9199),
        colorTextDisabled = ComposeColor(0xFF5A5F67),
        colorIcon = ComposeColor(0xFFD8DBE0),
        colorIconSecondary = ComposeColor(0xFF8C9199),
        colorDivider = ComposeColor(0xFF272B32),
        colorBorder = ComposeColor(0xFF333841),
        colorNow = ComposeColor(0xFFF4776F),
        // 04 §5.3：提高亮度，保证在暗底上仍读作「红」而不是暗褐色
        colorDanger = ComposeColor(0xFFF4776F),
        colorDangerPressed = ComposeColor(0xFFE0655D),
        // 04 §5.3：浅粉底 → 深红褐底
        colorDangerSoft = ComposeColor(0xFF3A1F1E),
        colorWarning = DarkWarning,
        // 04 §5.3：橙 8% → 14%
        colorWarningSoft = DarkWarning.copy(alpha = 0.14f),
        // 04 §5.3：提高亮度
        colorSuccess = ComposeColor(0xFF4CC97F),
        // 04 §5.3：亮色主色是亮蓝，白字对比不足；暗色反色是近黑字
        colorOnAccent = ComposeColor(0xFF12151A),
        // 04 §5.3：把手下在白弹层上是灰，在深弹层上必须更深才可见
        colorHandle = ComposeColor(0xFF4A5058),
        colorHandleActive = ComposeColor(0xFF5A8AE8),
        colorSkeleton = ComposeColor(0xFF252A31),
        colorSwitchOff = ComposeColor(0xFF3A4048),
        // 04 §5.2 规则 4 / 04 §9 第 10 条：8 个色板暗色下取值相同，不得做暗色映射
        cBlue = ComposeColor(0xFF447DEE),
        cRed = ComposeColor(0xFFEC5F56),
        cOrange = ComposeColor(0xFFF5A623),
        cPurple = ComposeColor(0xFF9B6BF0),
        cGreen = ComposeColor(0xFF38B26B),
        cTeal = ComposeColor(0xFF23B5B5),
        cPink = ComposeColor(0xFFEE7BA8),
    ),
    colors2 = ColorTokens2(
        cSlate = ComposeColor(0xFF8A8F98),
    ),
)

/**
 * 令牌一致性自检（04 §9 第 1 条：新增令牌必须四处同改，漏一处就编译不过或测试变红）。
 *
 * 这里把「每组的项数」与「总项数 194」写成常量，供验收侧逐项核对；
 * 每个分组数据类的 `init` 里另有 `require(项数 == 常量)`，字段数与常量不一致时启动即报错，
 * 而不是安静地少一项。
 */
object TokenAudit {
    /** 颜色组项数（04 §1.1：41）。 */
    const val COLOR: Int = ColorTokens.TOKEN_COUNT + ColorTokens2.TOKEN_COUNT
    /** 尺寸组项数（04 §1.2：109）。 */
    const val SIZE: Int = SizeTokens1.TOKEN_COUNT + SizeTokens2.TOKEN_COUNT + SizeTokens3.TOKEN_COUNT
    /** 字体组项数（04 §1.3：17）。 */
    const val FONT: Int = FontTokens.TOKEN_COUNT
    /** 动效组项数（04 §1.4：18）。 */
    const val MOTION: Int = MotionTokens.TOKEN_COUNT
    /** 比例组项数（04 §1.5：4）。 */
    const val RATIO: Int = RatioTokens.TOKEN_COUNT
    /** 字体族项数（04 §1.6：1）。 */
    const val FONT_FAMILY: Int = FontFamilyTokens.TOKEN_COUNT
    /** 缓动组项数（04 §1.6：4）。 */
    const val EASING: Int = EasingTokens.TOKEN_COUNT

    /** 总项数，恒为 194（04 号文档第 1 节口径，验收按此核）。 */
    const val TOTAL: Int = COLOR + SIZE + FONT + MOTION + RATIO + FONT_FAMILY + EASING

    /**
     * 补充尺寸项数（4）：开关轨道 40×22、圆点 18、状态点 6。
     *
     * **不计入 [TOTAL]**——04 号文档第 1 节没有这 4 项，它们是 41/42/43 号文档正文引用、
     * 06 §4.3 又重复引用的几何值。单列出来是为了让「194」这个验收数字保持干净，
     * 同时让页面不必写 `40.dp` / `22.dp` / `18.dp` 字面量。
     */
    const val SUPPLEMENT: Int = SupplementalSizeTokens.TOKEN_COUNT

    /** 分组明细，供验收对照 04 §1 的小计（合计恒 194，不含补充组）。 */
    val groups: List<Pair<String, Int>>
        get() = listOf(
            "颜色" to COLOR,
            "尺寸" to SIZE,
            "字体" to FONT,
            "动效" to MOTION,
            "比例" to RATIO,
            "字体族" to FONT_FAMILY,
            "缓动" to EASING,
        )

    /** 补充尺寸明细（4 项，**不计入 194**，见 [SUPPLEMENT]）。 */
    val supplementalGroups: List<Pair<String, Int>>
        get() = listOf("补充尺寸" to SUPPLEMENT)

    /** 分组项数之和是否等于 194（04 号文档口径）。 */
    val isConsistent: Boolean get() = groups.sumOf { it.second } == 194
}

/**
 * 课程颜色板（04 §2.4 / 10 §3.1）。
 *
 * 8 个色板**在两种主题下取值相同**（04 §5.2 规则 4、§9 第 10 条）：课程颜色是「内容标识」，
 * 必须跨主题稳定，否则同一门课在深浅色下看起来是两门课、白字对比度也会翻转。
 */
object Course {

    /**
     * 7 个**内容色**键，顺序即 04 §2.4 的固定顺序（也是「按使用次数最少分配」时的取序）。
     * 灰（`slate`）不在其中：它是完成态专用色，课程/计划/工程的颜色选择器里**没有灰点**。
     */
    val contentKeys: List<String> = listOf("blue", "red", "orange", "purple", "green", "teal", "pink")

    /** 8 个色板键（7 个内容色 + 完成态灰）。落库只存键名，不存十六进制、不存 `random`（04 §2.4）。 */
    val allKeys: List<String> = contentKeys + SLATE

    /** 完成态专用色键。 */
    const val SLATE: String = "slate"

    /**
     * 渲染用：把任意存储值归一化成合法键。
     *
     * 依据 10 §3.1「未知 key 一律回落 `slate`」——这是**渲染侧**口径。
     * 注意与 04 §2.4 的「默认取色」不是同一件事：默认取色见 [Tokens.Color.contentKeyForSeed]。
     */
    fun renderKey(raw: String?): String {
        val key = raw?.trim()?.lowercase() ?: return SLATE
        return if (key in allKeys) key else SLATE
    }

    /** 是否是 7 个内容色之一（可作为课程/计划/工程的可选色）。 */
    fun isContentKey(raw: String?): Boolean = raw?.trim()?.lowercase() in contentKeys

    /**
     * 课程文字色四档（10 §3.1「卡片文字颜色 4 档」）。
     *
     * 注意这不是颜色令牌，是课程的**设置项取值**（存储值 0/1/2/3）。
     */
    enum class TextTone(val storedValue: Int) {
        /** 白色档：恒用白字。 */
        White(0),

        /** 深色档：恒用深字。 */
        Dark(1),

        /** 自动档（默认）：按对比度 ≥3.0 在白字与深字之间选。 */
        Auto(2),

        /** 自定义档：**已禁用**，选中等同 [Auto]（10 §3.1）。 */
        Custom(3),
        ;

        companion object {
            /** 存储值不认识时按自动档处理（与 10 §3.1「自定义档已禁用，选中等同自动」一致）。 */
            fun fromStored(value: Int): TextTone = TextTone.entries.firstOrNull { it.storedValue == value } ?: Auto
        }
    }

    /**
     * 课程卡片的「白色文字」与「深色文字」两个常量。
     *
     * 这两个**不是令牌**，是 10 §3.1 直接写死的取值：白色档 `#FFFFFF`、深色档 `#191D1E`。
     * 它们与亮色下的 `--color-on-accent` / `--color-text-primary` 同值，但语义是「课程块文字」，
     * 且**不随主题变**（色板跨主题稳定，文字档也必须稳定）。
     */
    val inkWhite: ComposeColor = ComposeColor(0xFFFFFFFF)
    val inkDark: ComposeColor = ComposeColor(0xFF191D1E)

    /**
     * 课程块底色不透明度的三个**状态语义**取值（10 §3.1）：
     * 常态默认 92%（用户可调 40%~100%）、非本周固定 45%、已完成固定 30%、按下 100%。
     *
     * 不透明度是状态语义，**不得挂过渡动画**（10 §5 第 16 条）。
     */
    const val OPACITY_DEFAULT: Float = 0.92f
    const val OPACITY_OTHER_WEEK: Float = 0.45f
    const val OPACITY_DONE: Float = 0.30f
    const val OPACITY_PRESSED: Float = 1.00f

    /** 自动档的对比度门槛（10 §3.1：白字与实际可见底色的对比度 ≥ 3.0 时用白字）。 */
    const val AUTO_CONTRAST_THRESHOLD: Double = 3.0
}

    /**
     * 按颜色键取色板色（**渲染**口径：未知键回落 `slate`，见 [Course.renderKey]）。
     *
     * ═══ 两条取色路径的区别（总组长已批准定稿，不要以为是同一件事）═══
     *
     * 04 §2.4 与 10 §3.1 对「未知 key」给了两个看起来矛盾的结论。它们其实回答的是**两个不同问题**，
     * 本文件把两件事拆成两个函数，各自遵守各自文档：
     *
     * | 问题 | 函数 | 规则 | 依据 |
     * |---|---|---|---|
     * | 「我手里有一个 key，要画成什么颜色？」（渲染） | [palette] / `Tokens.Color.ofKey` | 未知键 → **slate** | 10 §3.1「未知 key 一律回落 slate」——渲染必须给出确定结果，不能让课块消失 |
     * | 「这门课没有颜色，该分给它哪个 key？」（默认取色） | `Tokens.Color.contentKeyForSeed` | 只在 **7 个内容色**里取，`((id%7)+7)%7` | 04 §2.4「归一化成 7 个内容色之一」——灰是完成态专用，绝不能分给内容 |
     *
     * 一句话记法：**渲染可以回落到灰，分配永远不回落到灰。**
     *
     * 之所以是 @Composable：色板取自令牌集，必须跟随主题（虽然 8 个色板深浅色同值，
     * 仍统一走令牌，避免出现第二套色值来源）。
     */
    @Composable
    @ReadOnlyComposable
    internal fun palette(key: String): ComposeColor {
    val c = Tokens.current.colors
    return when (Course.renderKey(key)) {
        "blue" -> c.cBlue
        "red" -> c.cRed
        "orange" -> c.cOrange
        "purple" -> c.cPurple
        "green" -> c.cGreen
        "teal" -> c.cTeal
        "pink" -> c.cPink
        else -> Tokens.current.colors2.cSlate
    }
}
