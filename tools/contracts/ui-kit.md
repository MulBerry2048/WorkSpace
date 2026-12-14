# ui-kit 组件索引（给 ui/screens 的 d/e/f/h 成员）

> 包名统一：`com.workspace.timetable.ui.tokens`（令牌/主题）与 `com.workspace.timetable.ui.common`（控件）。
>
> **接口已定稳，不再改名。** 需要改名必须先改本文件并通知 eng-lead 转达下游。
>
> 令牌全量表见同目录 `tokens-audit.md`（194 行逐项对照）。本文件只给**控件签名**。

## 0. 三条接线前提

1. **颜色一律走令牌**：`ui/` 下除 `Tokens.kt` 外不得出现 `Color(0x...)` 字面量。要什么色就 `Tokens.Color.xxx`。
2. **所有令牌访问器都是 `@Composable` 只读属性**，只能在 `@Composable` 上下文取值（这是它跟随主题的代价）。非组合环境用 `Tokens.Light` / `Tokens.Dark` 直接取。
3. **`ui/common` 不持有业务状态**。所有选中/展开/开关状态由页面持有，控件只接 value + 回调——避免出现两个真相源。

## 0.1 令牌计数口径（验收时看这里）

- **194** = 04 号文档第 1 节口径（颜色 41 / 尺寸 109 / 字体 17 / 动效 18 / 比例 4 / 字体族 1 / 缓动 4），由 `TokenAudit.TOTAL` 给出，`isConsistent` 为 true。
- **+4 补充尺寸** = `SupplementalSizeTokens`（开关轨道 40×22、圆点 18、状态点 6），来自 41/42/43 号文档正文，**04 号文档令牌表未列**，故单列 `TokenAudit.SUPPLEMENT`，不混进 194。
- 页面要用开关几何值时请用 `Tokens.Dim.switchTrackWidth` / `switchTrackHeight` / `switchKnobSize` / `warningDotSize`，**不要写 40.dp / 22.dp / 18.dp 字面量**。

## 0.2 两条取色路径（别混，总组长已定稿）

| 问题 | 用哪个 | 未知 key 怎么办 | 依据 |
|---|---|---|---|
| 手里已有 key，要画成什么色？（**渲染**） | `Tokens.Color.ofKey(key)` | 回落 **slate 灰** | 10 §3.1「未知 key 一律回落 slate」 |
| 没有颜色，该分配哪个 key？（**分配**） | `Tokens.Color.contentKeyForSeed(id)` | 不会出现；只在 **7 个内容色**里取 | 04 §2.4「归一化成 7 个内容色之一」 |

一句话记法：**渲染可以回落到灰，分配永远不回落到灰。**（灰是完成态专用色）

## 1. 主题入口（唯一）

```kotlin
@Composable
fun WorkspaceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    fontFollowSystem: Boolean = true,
    content: @Composable () -> Unit,
)
```

- 三档：跟随系统（默认）/ 始终浅色 / 始终深色。求值口径：`follow_system` → `isSystemInDarkTheme()`；`light` → false；`dark` → true。存储值认不出按跟随系统（42 §8）。
- **只有一套注入方式**：内部 `CompositionLocalProvider(Tokens.Local, LocalRuntimeDims, LocalDensity) { MaterialTheme(...) }`。`MainActivity` 套一层，`WorkspaceApp` 内部**不再套**。
- 字号只做「跟随系统」；`fontFollowSystem = false` 时锁 `fontScale = 1.0`，**不改 density**。

```kotlin
// 运行时令牌（依赖屏幕尺寸，不能编译期定死）
@Immutable data class RuntimeDims(
    val sheetMaxHeight: Dp,            // 屏高 * 0.88，下限 96dp
    val weekbarCellWidth: Dp,          // max((屏宽-40)/7, 16)
    val timelinePxPerHourWide: Dp,     // max(屏宽/12, 1)
    val statusbarOffset: Dp,           // 恒 0dp，不要拿它避让
    val screenWidthDp: Int,
    val screenHeightDp: Int,
    val density: Float,
)
val LocalRuntimeDims: ProvidableCompositionLocal<RuntimeDims>
val runtimeDims: RuntimeDims   // @Composable 读取
```

## 2. 度量与分档（`ui/common/LayoutMetrics.kt`）

```kotlin
@Composable fun rememberScreenMetrics(): ScreenMetrics
fun screenMetricsOf(screenWidthDp: Int, screenHeightDp: Int, fontScale: Float): ScreenMetrics

enum class ScreenWidthTier { ExtraNarrow, Narrow, Regular, Medium }   // <320 / 320~359 / 360~599 / >=600
enum class FontScaleTier { Normal, Large, ExtraLarge }                // <1.25 / >=1.25 / >=1.3

data class ScreenMetrics(widthTier, fontScaleTier, screenWidthDp, screenHeightDp) {
    val m: Metrics
}

data class Metrics(widthTier, fontScaleTier) {
    val narrowPadding: Boolean
    fun fieldHeight(base: Dp): Dp              // >=1.25x -> 60dp
    fun pillHeight(base: Dp): Dp               // >=1.3x  -> 36dp
    fun listRowMinHeight(base: Dp): Dp         // >=1.25x -> 64dp
    fun listRow2LineHeight(base: Dp): Dp       // >=1.25x -> 88dp
    fun rowHorizontalPadding(base: Dp): Dp     // 极窄 -> 12dp
    fun emptyIconSize(wide: Dp, narrow: Dp): Dp
    fun avatarSize(wide: Dp, narrow: Dp): Dp
    fun pillMinWidth(base: Dp): Dp             // 极窄 -> Dp.Unspecified（取消下限）
    fun dialogWidth(base: Dp, screenWidthDp: Int): Dp      // >=600 -> 480 / <360 -> *0.92 / else base
    fun sheetMaxHeight(screenHeightDp: Int): Dp            // *0.88，下限 96
    fun centerOverlayWidth(screenWidthDp: Int): Dp         // min(屏宽-32,320)，>=200
    fun anchoredOverlayWidth(screenWidthDp: Int): Dp       // min(屏宽-32,400)，>=240
    fun drawerWidth(screenWidthDp: Int): Dp                // >=600 -> 320 / <360 -> *0.82 / else 300
    fun emptyVerticalPadding(screenHeightDp: Int): Dp      // >=600 -> 32 / else 20
    fun contentMaxWidth(screenWidthDp: Int): Dp            // >=840 -> 840 / else Unspecified
}
```

```kotlin
fun squareDp(size: Dp): DpSize
enum class HapticTier(val durationMs: Long, val amplitude: Int) {
    Light(14,120), Tick(28,160), Medium(22,190), Heavy(34,255), Navigation(45,255)
}
```

## 3. 图标（`ui/common/Icons.kt`）

```kotlin
enum class Glyph(val defaultSizeDp: Int) {
    Back(28), ChevronRight(20), ChevronDown(16), ChevronDownSmall(12),
    Check(16), Close(18), Plus(20), Lock(14), Trash(18), Info(16),
    Settings(24), Menu(24), Import(24), Dice(14)
}

@Composable fun GlyphIcon(
    glyph: Glyph,
    modifier: Modifier = Modifier,
    size: Dp = glyph.defaultSizeDp.dp,
    tint: Color = Tokens.Color.icon,
    contentDescription: String? = null,   // null = 纯装饰，不朗读
)

@Composable fun LockFontScale(content: @Composable () -> Unit)
```

线宽由 `GlyphIcon` 统一按「尺寸 × 0.09，下限 1.1dp」下发，**调用点不得改线宽**（04 §7.2）。

## 4. 顶栏（`ui/common/TopBar.kt`）

```kotlin
@Composable fun WorkspaceTopBar(                    // 二级页形态
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,                   // null 时左侧仍留 48dp 空槽
    subtitle: String? = null,                       // 极窄屏自动隐藏
    action: TopBarAction? = null,                   // 最多 1 枚
    showDivider: Boolean = false,
)

@Composable fun WorkspaceHomeTopBar(                // 一级页形态
    title: String,
    modifier: Modifier = Modifier,
    actions: List<TopBarAction.Icon> = emptyList(), // 最多 3 枚，超出截断
    onLeadingClick: (() -> Unit)? = null,           // ☰ 抽屉
    showDivider: Boolean = false,
)

sealed interface TopBarAction {
    data class Text(val label: String, val onClick: () -> Unit,
                    val enabled: Boolean = true, val loading: Boolean = false) : TopBarAction
    data class Icon(val icon: Glyph, val contentDescription: String,        // ← 就是 Glyph
                    val onClick: () -> Unit, val enabled: Boolean = true) : TopBarAction
}
```

> ### ⚠️ 图标类型只有一个：`Glyph`
>
> **`TopBarGlyph` 已删除**（曾短暂存在）。`ui/common` 是图标类型的唯一 owner，`TopBarAction.Icon.icon`
> 直接收 `Glyph`。因此：
> ```kotlin
> // ✅ 正确
> TopBarAction.Icon(icon = Glyph.Settings, contentDescription = "打开课程表设置", onClick = ::openSettings)
> TopBarAction.Icon(icon = Glyph.Plus,     contentDescription = "新建课程",       onClick = ::newCourse)
> TopBarAction.Icon(icon = Glyph.Import,   contentDescription = "导入课表",       onClick = ::import)
>
> // ❌ 已不存在，不要写
> TopBarGlyph.Settings / TopBarGlyph.Add / TopBarGlyph.Import
> ```
> 顶栏常用：`Glyph.Back`（返回）、`Glyph.Menu`（抽屉）、`Glyph.Close`、`Glyph.Settings`、
> `Glyph.Plus`（新建）、`Glyph.Import`（导入）。
>
> 这样改的理由：页面手里拿到的本来就是 `Glyph`，如果顶栏再要一个更窄的类型，每个页面都得写一次
> `when` 转换——同一个适配问题会复制到 23 个页面。公共 API 不好用是 owner 的责任。

## 5. 卡片与列表（`ui/common/Cards.kt`）

```kotlin
@Composable fun SectionCard(
    modifier: Modifier = Modifier,
    style: SectionCardStyle = SectionCardStyle.Single,   // Single / Grouped
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
)
enum class SectionCardStyle { Single, Grouped }

@Composable fun SectionRow(
    modifier: Modifier = Modifier,
    showDivider: Boolean = false,
    dividerStartInset: Boolean = true,
    content: @Composable RowScope.() -> Unit,
)

@Composable fun SectionCardEmpty(modifier: Modifier = Modifier)

@Composable fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    completed: Boolean = false,
    enabled: Boolean = true,
    longTextAllowed: Boolean = false,     // true 时标题可 2 行
)

@Composable fun ValueRow(
    title: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    summary: String? = null,
    affordance: RowAffordance = RowAffordance.Chevron,
    leadingIcon: Glyph? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
)
enum class RowAffordance { None, Chevron, Disclosure, TrailingContent }

@Composable fun SwitchRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
)

@Composable fun WorkspaceSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
)

@Composable fun Chip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ChipStyle = ChipStyle.Solid,     // Solid / Soft
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
)
enum class ChipStyle { Solid, Soft }

@Composable fun ChipGroup(
    options: List<String>,
    selected: Set<Int>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    style: ChipStyle = ChipStyle.Solid,
    enabled: Boolean = true,
)
```

## 6. 分段控件与单选（`ui/common/Segmented.kt`）

```kotlin
@Composable fun SegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxSegments: Int = 3,          // 周期四档传 4、频率五档传 5
    enabled: Boolean = true,
)   // 段数 < 2 或 > maxSegments 时**不渲染**

@Composable fun SegmentedControlOrFallback(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxSegments: Int = 3,
    enabled: Boolean = true,
    fallbackContent: @Composable () -> Unit,   // 非法段数时渲染这个（通常是一串 RadioRow）
)

@Composable fun RadioRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
)
```

## 7. 空态 / 错误态 / 提示（`ui/common/States.kt`）

```kotlin
@Composable fun EmptyState(
    title: String,
    reason: String,                    // 必填：说明「为什么空」
    actionLabel: String,               // 必填：可点的下一步
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    glyph: Glyph = Glyph.Info,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
)

@Composable fun ErrorState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    retryLabel: String? = "重试",      // 重试与降级至少要给一个
    onRetry: (() -> Unit)? = null,
    degradedLabel: String? = null,     // 如「从备份恢复」
    onDegraded: (() -> Unit)? = null,
    glyph: Glyph = Glyph.Info,
)

@Composable fun CardLoadFailedRow(
    modifier: Modifier = Modifier,
    message: String = "加载失败，点击重试",
    onRetry: () -> Unit,
)

@Composable fun InlineHint(
    text: String,                      // 空串时**不渲染任何东西**
    modifier: Modifier = Modifier,
    warning: Boolean = false,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
)

@Composable fun SnackBar(
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,       // 「撤销」
    onAction: (() -> Unit)? = null,
    restartKey: Any? = null,           // 计时重启依据（目标 id），不要只看文案
)

@Composable fun SnackBarHost(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    undoLabel: String? = null,         // 非 null 表示可撤销 → 5000ms；否则 3000ms
    onUndo: (() -> Unit)? = null,
    restartKey: Any? = null,
)
enum class SnackBarDurationMs(val millis: Long) { Undoable(5000), Informational(3000) }

@Composable fun SkeletonBlock(
    modifier: Modifier = Modifier,
    width: Dp = Dp.Unspecified,
    height: Dp = 12.dp,
    radius: Dp = Tokens.Dim.radiusXs,
)
```

## 8. 对话框与浮层（`ui/common/Overlays.kt`）

> ### ⚠️ 第一批替换必读（ConfirmDialog / DialogButton）
>
> **确认按钮文案必须写动词，不许写「确定」。** 依据 05 §0 约定 5：「破坏性动作必须二次确认；
> 确认按钮文案写动词，不写「确定」。**违反的后果**：用户不知道自己确认了什么。」
>
> 本库的 `ConfirmDialog(confirmVerb: String)` **刻意不给默认值**——就是为了逼调用方每次写动词
>（「删除」「清空全部数据」「放弃修改」「恢复」）。`DialogCard(confirmText: String)` 同理必填。
>
> 已发现违规：`profile/ProfileScreen.kt:1017` 写的是 `DialogButton(text = "确定", ...)`。
> 同一文件 `:943` 那处有动词，说明是同文件内两套实现不一致。
>
> **替换方式（一行级）**：
> - 私有 `DialogButton(text=, color=, onClick=)` → 用 `DialogButton(label=, style=, onClick=)`，
>   `style` 取 `DialogButtonStyle.Primary / Secondary / Danger`，**不要自己传 Color**（那会绕开令牌）。
> - 私有 `ConfirmDialog(...)` / `*ConfirmDialog(...)` → 用 `ConfirmDialog(title=, body=, confirmVerb=, onConfirm=, onCancel=, dangerous=)`。
> - 需要自定义正文内容（不是纯文字）时用 `DialogCard(..., content = { ... })`。

### 📋 替换前后对照（照抄即可，零思考）

#### 对照 1：`profile/ProfileScreen.kt:1017` 的「确定」——**这是必改的那处**

**替换前**（现状，违规）：
```kotlin
Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
    DialogButton(text = "取消", color = Tokens.Color.textSecondary, onClick = onDismiss)
    Spacer(modifier = Modifier.width(Tokens.Dim.space2))
    DialogButton(text = "确定", color = Tokens.Color.primary, onClick = onConfirm)
}
```

**替换后**（用公共按钮，文案写动词）：
```kotlin
DialogButtons(
    confirmText = "保存",              // ← 动词。改昵称的场景写「保存」，删除场景写「删除」
    onConfirm = onConfirm,
    dismissText = "取消",
    onDismiss = onDismiss,
    confirmStyle = DialogButtonStyle.Primary,
)
```
> 「确定」→「保存」的依据：这个对话框是**输入框对话框**（同文件 953 行注释「输入框对话框：标题 + 输入框 +
> 右下角计数 + 两枚按钮」），场景是「修改昵称」，所以动词是「保存」而不是「删除」。
> 若你判断另一处 `:943` 是删除场景，那处动词用「删除」+ `DialogButtonStyle.Danger`。

#### 对照 2：`ProfileConfirmDialog`（`ProfileScreen.kt:912`）整体替换

**替换前**（现状，自己拼 Box + Column + 两枚按钮，且遮罩点击无 250ms 保护）：
```kotlin
private fun ProfileConfirmDialog(
    title: String, body: String, confirmText: String, danger: Boolean,
    onConfirm: () -> Unit, onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize().background(Tokens.Color.bgScrim).clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.width(Tokens.Dim.dialogWidth)
                .background(Tokens.Color.bgSurface, RoundedCornerShape(Tokens.Dim.radiusLg))
                .padding(Tokens.Dim.space7),
        ) { /* 标题 / 正文 / 按钮行 ... */ }
    }
}
```

**替换后**（调用点直接换成公共组件，删掉整个私有实现）：
```kotlin
ConfirmDialog(
    title = title,
    body = body,
    confirmVerb = confirmText,        // 调用方传进来的必须已经是动词
    onConfirm = onConfirm,
    onCancel = onDismiss,
    dangerous = danger,
)
```

#### 对照 3：`ui/screens/timetable/sheet/ConfirmDialogs.kt:38` 的 `ConfirmDialog`

**替换前**：内部自拼遮罩 + 卡片 + 按钮。
**替换后**：
```kotlin
DialogCard(
    title = title,
    body = body,
    confirmText = confirmVerb,
    onConfirm = onConfirm,
    dismissText = "取消",
    onDismiss = onDismiss,
    confirmStyle = if (dangerous) DialogButtonStyle.Danger else DialogButtonStyle.Primary,
    confirmEnabled = confirmEnabled,
)
```
只需保留调用点原有的语义参数映射，**卡片结构、内边距 24dp、按钮 40dp/64dp/8dp 圆角、置灰 40% 全部由 ui/common 保证**。

#### 对照 4：`plan/PlanContainers.kt:183` / `profile/SettingsHomeScreen.kt:432`

同对照 2 的形态：把 `PlanConfirmDialog` / `ResetConfirmDialog` 的函数体替换为一次 `ConfirmDialog(...)` 调用。
`PlanContainers` 那处若是「将修改整个系列」的范围升级语义（05 §2.8 例外），动词用「继续」，`dangerous = true`。

> ### 替换时必须保留的行为（不要因为换组件而丢）
> 1. **遮罩点击 = 取消**（`ConfirmDialog` 的 `onCancel` 已经接上，不用额外写）。
> 2. **危险确认态遮罩吃掉点击但不关闭**（05 §11 第 18 条）——若某处需要「危险态锁死遮罩」，
>    用 `DialogCard` 外套 `Scrim(onClick = null)` 表达；`ConfirmDialog` 默认允许遮罩关闭。
> 3. **对话框弹出后前 250ms 不响应遮罩点击**（05 §11 第 17 条）——这属于宿主（`WorkspaceDialog`）职责，
>    若页面自己拼了 `Box + clickable` 遮罩，**现在是没有这个保护的**，换成公共组件后由宿主补上。

```kotlin
@Composable fun DialogCard(
    title: String?,                    // null 时不渲染标题与其下间距，卡片高度收紧
    body: String,
    confirmText: String,               // 必填
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String? = null,       // 安全关闭位（最左）
    onDismiss: (() -> Unit)? = null,
    thirdText: String? = null,         // 破坏性动作位（中间）
    onThird: (() -> Unit)? = null,
    confirmStyle: DialogButtonStyle = DialogButtonStyle.Primary,
    confirmEnabled: Boolean = true,    // 置灰不隐藏
    content: (@Composable ColumnScope.() -> Unit)? = null,
)

@Composable fun DialogButtons(
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String? = null,
    onDismiss: (() -> Unit)? = null,
    thirdText: String? = null,
    onThird: (() -> Unit)? = null,
    confirmStyle: DialogButtonStyle = DialogButtonStyle.Primary,
    confirmEnabled: Boolean = true,
)
enum class DialogButtonStyle { Primary, Secondary, Danger }

@Composable fun DialogButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: DialogButtonStyle = DialogButtonStyle.Primary,   // ← 用样式枚举，不要传 Color
    enabled: Boolean = true,
)

@Composable fun ConfirmDialog(
    title: String,
    body: String,
    confirmVerb: String,               // 必填动词，无「确定」默认值
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    dangerous: Boolean = true,
    confirmEnabled: Boolean = true,
    cancelText: String = "取消",
)

@Composable fun BottomSheetShell(
    modifier: Modifier = Modifier,
    title: String? = null,
    showHandle: Boolean = true,
    onHandleClick: (() -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
)

@Composable fun SheetActionRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dangerous: Boolean = false,
    enabled: Boolean = true,
)

@Composable fun Scrim(
    modifier: Modifier = Modifier,
    drawer: Boolean = false,           // 决定用 bgScrim 还是 scrimDrawer，两者不得混用
    onClick: (() -> Unit)? = null,     // null = 危险态，吃掉点击但不关闭
)
```

## 8.5 表单字段（`ui/common/FormFields.kt`）

```kotlin
@Composable fun TextFieldRow(
    value: String,
    onValueChange: (String) -> Unit,            // 已按 maxLength 截断，回调拿到的一定合法
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    error: String? = null,                      // null 时不占位
    maxLength: Int = Int.MAX_VALUE,
    maxLines: Int = 1,                          // >1 为多行（最小高 96dp）
    counterMode: CounterMode = CounterMode.None,
    enabled: Boolean = true,
    imeAction: ImeAction = ImeAction.Done,
    trailingContent: (@Composable () -> Unit)? = null,
)
enum class CounterMode { None, OnFocus, Always, OnLimit }

@Composable fun SliderRow(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    valueText: String? = null,
    onValueChangeFinished: (() -> Unit)? = null,   // 松手才落库
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
)

@Composable fun TodoCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
)

@Composable fun TrailingChevron(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
)
```

## 8.6 其它（`ui/common/LayoutMetrics.kt` 里附带）

```kotlin
@Composable fun rememberScreenMetrics(): ScreenMetrics
fun screenMetricsOf(screenWidthDp: Int, screenHeightDp: Int, fontScale: Float): ScreenMetrics
fun squareDp(size: Dp): DpSize
enum class HapticTier(val durationMs: Long, val amplitude: Int) {
    Light(14,120), Tick(28,160), Medium(22,190), Heavy(34,255), Navigation(45,255)
}
```

## 8.6 滚轮（`ui/common/WheelPicker.kt`）

```kotlin
@Composable fun WheelPicker(
    items: List<String>,                  // 空列表 → 显示「暂无可选值」
    selectedIndex: Int,
    onSelected: (Int) -> Unit,            // 停稳后提交（写库）
    modifier: Modifier = Modifier,
    onScrolling: ((Int) -> Unit)? = null, // 滚动中回调：只刷新列说明，不写库
    loading: Boolean = false,             // 显示 3 行骨架
    loadError: String? = null,            // 显示「加载失败，点击重试」
    onRetry: (() -> Unit)? = null,
    enabled: Boolean = true,
)

@Composable fun TimeWheelPicker(
    hour: Int, minute: Int,
    onHourChange: (Int) -> Unit,
    onMinuteChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    minuteStep: Int = 1,                  // 5 表示只出 0,5,10…
    enabled: Boolean = true,
)

val DefaultTimeWheelHour: Int = 8
val DefaultTimeWheelMinute: Int = 30
```
> 行高**恒 40dp**，选中行只靠字号/字重/颜色表达，**不撑高**（04 §9 第 13 条的坑）。
> 可视区 200dp = 5×40dp，上下各补 2 行让首尾项也能滚到正中。
> 时间滚轮是**双列**（时 / 分），中间「:」；选中带上下两条 1dp divider **横跨两列不断开**（04 §9 第 14 条）。

## 8.7 色点与周次（`ui/common/Pickers.kt`）

```kotlin
@Composable fun ColorDotPicker(
    selectedKey: String?,                 // null = 选中「随机」档
    onSelect: (String?) -> Unit,          // null = 选了随机档
    modifier: Modifier = Modifier,
    includeRandom: Boolean = true,        // 随机档固定在第一位
    includeSlate: Boolean = false,        // 只有课表设置「背景色」传 true
    gap: Dp? = null,                      // 课程编辑 8dp(窄屏6) / 计划编辑 2dp
    ring: ColorDotRing = ColorDotRing.Course,
    enabled: Boolean = true,
)
enum class ColorDotRing { Course, Plan, Background }

@Composable fun WeekGridPicker(
    selected: Set<Int>,                   // 周次集合，1 起。空集合合法
    onToggle: (Int) -> Unit,
    totalWeeks: Int,                      // 1~30 夹取
    modifier: Modifier = Modifier,
    error: String? = null,                // 如「请至少选择一周」
    onSelectAll: (() -> Unit)? = null,    // true = 显示「全选」
    onClear: (() -> Unit)? = null,
    enabled: Boolean = true,
)

fun weekSummary(weeks: Set<Int>): String // 「第 1-19 周」/「第 1,3,5 周」/「未选择」
```
> **周次只能用集合表达**，不得用「起始周+结束周+单双周」反算（05 §4.5 硬规则）。
> 网格固定 7 列、末行补空位保列宽、格 36dp。**不提供单双周独立选择器**（05 §4.6）。

## 8.8 下拉与日历（`ui/common/Dropdown.kt`）

```kotlin
@Composable fun DropdownMenuCard(
    options: List<String>,
    selectedIndex: Int,                   // -1 = 无选中
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    maxVisibleRows: Int = 8,              // 超出内部滚动
)

@Composable fun DropdownField(            // 字段侧触发器外观（只画 ▾，与 › 互斥）
    label: String?,
    value: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "请选择",
    enabled: Boolean = true,
)

@Composable fun CalendarMonthGrid(
    year: Int, month: Int,                // month 1~12
    selectedDay: Int?,                    // null = 未选
    onMonthChange: (Int) -> Unit,         // delta -1 / +1
    onDayClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    todayDay: Int? = null,
    minDay: Int? = null,
    maxDay: Int? = null,
)
```
> 下拉菜单**无遮罩**（锚定浮层，05 §3.1），点外部关闭由宿主负责。
> 日历**固定 6 行**（04 §9 第 16 条：不固定会让弹层高度逐月跳动）。
> 辅助纯函数（`internal`）：`weekdayOfMonthStart`、`daysInMonth`、`isDaySelectable`。

## 8.9 课块、进度、统计（`ui/common/CourseBlock.kt`）

```kotlin
@Composable fun CourseBlock(
    name: String,
    colorKey: String,                     // 未知键回落 slate（渲染口径，见 §0.2）
    modifier: Modifier = Modifier,
    location: String? = null,             // 大字号（≥1.25×）时自动隐藏
    periodLabel: String? = null,          // 有 location 时不显示（05 §7.3）
    otherWeek: Boolean = false,           // 45%
    done: Boolean = false,                // 30%
    pressed: Boolean = false,             // 100%（按下反而更实）
    tone: Course.TextTone = Course.TextTone.Auto,
    weekParity: String? = null,           // "单" / "双" / null
)

@Composable fun ProgressBar(
    progress: Float,                      // 0f~1f，越界夹取
    modifier: Modifier = Modifier,
    color: Color? = null,                 // 默认主色
    trackColor: Color? = null,            // 默认 bgSubtle
)

@Composable fun ProgressRow(
    label: String,
    progress: Float,
    modifier: Modifier = Modifier,
    doneColor: Color? = null,             // 100% 时用，默认 success
)

@Composable fun StatValueBlock(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    unit: String? = null,
    valueColor: Color? = null,
)
```
> **四种透明度互斥**：常态 92% / 其他周 45% / 已完成 30% / 按下 100%。92% 不是「好看」，
> 是为了让 2dp 缝隙透出页面底，避免相邻同色块糊成一体（04 §2.3）。
> 文字取色用 **WCAG 2.1 相对亮度**算对比度选白/深字，**不要硬编码「哪个色配白字」**。
> 课程名 `--font-block-title` 最多 2 行；地点 `--font-micro` 1 行且大字号隐藏（地点可省，课程名不能省）。
> `ProgressBar` **不内建动画**（快速刷新会抖）；要动画在外面包 `animateFloatAsState`。

## 9. 六术语边界（01 §术语表，不要混用）

| 术语 | 是什么 | 用本库的哪个 | 不得用在哪 |
|---|---|---|---|
| **浮层** | 盖在当前页之上、**不进返回栈**的一层；打开时返回键先关它 | `Scrim` + 自排容器 | 需要模态表态时 |
| **对话框** | 必须做选择的模态框，按钮区**最多三枚**，危险动作用危险色 | `DialogCard` / `ConfirmDialog` | 连续操作的滚轮或列表 |
| **底部弹层** | 从底部上滑、可下滑关闭，用于**「选一个动作」不是「填一张表」** | `BottomSheetShell` + `SheetActionRow` | 是非问句的二次确认 |
| **顶栏** | 二级页顶部：左返回、中标题、右**最多一个文字动作** | `WorkspaceTopBar` / `WorkspaceHomeTopBar` | 用户页（无顶栏，顶部直接是页面标题） |
| **空态** | 数据为空时的占位，**必须说明为什么空 + 给可点下一步** | `EmptyState` | 加载中（必须不显示空态） |
| **错误态** | 读写失败时的提示，**必须给重试或降级路径** | `ErrorState` / `CardLoadFailedRow` | 只显示一句报错 |

## 10. 明确不做的通用项（00 §8 第 14 行，落地时一律不做，且**不得自造文案**）

1. 列表滚动条（挂了会压掉右侧 16dp 内边距）
2. 必填星号 `*`
3. 数字键盘 / 电话键盘 / 邮箱键盘
4. 「下一项」跳转键
5. 跨字段焦点顺序
6. 单双周独立选择器（单双周 = 周次集合里勾奇数/偶数周）
7. 顶栏动作溢出菜单（动作数由设计收敛到 3 枚以内）
8. 下拉刷新
9. 硬件键盘 Tab 遍历
10. 焦点框可视化
11. 回车提交表单

## 11. 尚未提供（页面成员请留空位，不要自造）

以下控件**当前还没有**，页面里请留一个待接线位置，**不要**在页面里自己拼一份（会造成两套实现）：

> ⚠️ 已发现下游在自造同名实现（`SwitchRow` ×5 份、`ConfirmDialog` ×4 份、`Chip`/`EmptyState`/`ErrorState` ×7 份、`DialogButton` ×1 份）。**这些 ui/common 里都有，请直接 import，不要复制。** 自造版已经出过实质缺陷：`profile/ProfileScreen.kt:1017` 的确认按钮写成「确定」，违反 05 §0 约定 5「确认按钮文案写动词，不写『确定』」。

- 课表卡片 / 课程色块（课块渲染、地点行、已完成删除线、单双周角标）
- 进度条（线性 4dp 轨道 / 环形）
- 统计卡数值块（大数字 + 单位 + 环比）
- 环形图（时间分布）
- 触感发震实现（`HapticTier` 数值已给，`Vibrator` 调用归 platform 侧）
- 拖拽排序外壳（长按 400ms 起拖、位置交换动画）
- 课表网格本身（列宽、时间轴刻度、拖选矩形）—— 属 `ui/screens/timetable/render`
