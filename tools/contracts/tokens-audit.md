# 令牌逐项对照表（04 号文档 ↔ Tokens.kt）

> 用途：页面成员据此安全 import。左列是 `04_设计规范.md` 的 kebab-case 原名（可直接 grep 文档核对），中列是 `Tokens.kt` 的 camelCase 字段，右列是该字段所在的 object。
>
> - 包名：`com.workspace.timetable.ui.tokens`
> - 唯一注入方式：CompositionLocal。`Tokens.Local` 由 `WorkspaceTheme(darkTheme: Boolean)` 提供，默认值兜底为亮色。
> - 业务代码里的用法：**在 @Composable 里**写 `Tokens.Color.xxx` / `Tokens.Dim.xxx` / `Tokens.Type.xxx` / `Tokens.Motion.xxx` / `Tokens.Ratio.xxx`。全部是 `@Composable @ReadOnlyComposable` 只读属性，**不可**在非 @Composable 上下文取值（那正是它跟随主题的代价）。
> - 工程铁律：`ui/` 下除 `Tokens.kt` 外**不得出现 `Color(0x...)` 字面量**。要什么色，就从这里取。

## 小计（对照 04 §1 的七组）

| 组 | 04 号文档 | Tokens.kt 实际 | 一致 |
|---|---|---|---|
| 颜色 | 41（Color1 40 + Color2 1） | 41（`ColorTokens` 40 + `ColorTokens2` 1） | ✅ |
| 尺寸 | 109（Size1 + Size2 + Size3） | 109（`SizeTokens1` 39 + `SizeTokens2` 32 + `SizeTokens3` 38） | ✅ |
| 字体 | 17 | 17（`FontTokens`） | ✅ |
| 动效 | 18 | 18（`MotionTokens`） | ✅ |
| 比例 | 4 | 4（`RatioTokens`） | ✅ |
| 字体族 | 1 | 1（`FontFamilyTokens`） | ✅ |
| 缓动 | 4 | 4（`EasingTokens`） | ✅ |
| **合计** | **194** | **194** | ✅ 缺口 0 |

**暗色项数 == 浅色项数核对**：浅色颜色 41 项、暗色颜色 41 项（`DarkTokens` 的 `colors` 40 项 + `colors2` 1 项**全部显式重列**，不是只列变化项）；其余七组暗色下由 `LightTokens.copy(...)` 复用**同一实例**（04 §1「同亮色」、§5.2 规则 2）。→ **41 == 41，且总项数两套都是 194。**

**两处文档小计与行数的出入（按唯一令牌名计，不按小计标题计）**：
1. 「容器与圆角（10 项）」实为 9 行——`--split-gutter` 归在「响应式（4 项）」里，两处标题的小计口径不一致。
2. 「列表与弹层尺寸（16 项）」实为 17 行、「控件尺寸（20 项）」实为 38 行、「滚轮（5 项）」实为 4 行——三者 17+38+4=59，加「课表网格」8、「触控与通用」14、「阴影」7、「间距」9、「容器与圆角」9、「响应式」4 = 110 行，其中 `--grid-col-min-width` 重复出现一次，去重后 **109**，与文档总数一致。

---

## 一、颜色组（41 项，04 §1.1）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--color-primary` | `primary` | `Tokens.Color` |
| `--color-primary-pressed` | `primaryPressed` | `Tokens.Color` |
| `--color-primary-soft` | `primarySoft` | `Tokens.Color` |
| `--color-primary-soft-2` | `primarySoft2` | `Tokens.Color` |
| `--color-primary-soft-3` | `primarySoft3` | `Tokens.Color` |
| `--color-primary-15` | `primary15` | `Tokens.Color` |
| `--color-primary-gradient-end` | `primaryGradientEnd` | `Tokens.Color` |
| `--color-bg-page` | `bgPage` | `Tokens.Color` |
| `--color-bg-surface` | `bgSurface` | `Tokens.Color` |
| `--color-bg-subtle` | `bgSubtle` | `Tokens.Color` |
| `--color-bg-pressed` | `bgPressed` | `Tokens.Color` |
| `--color-bg-scrim` | `bgScrim` | `Tokens.Color` |
| `--color-scrim-drawer` | `scrimDrawer` | `Tokens.Color` |
| `--color-text-primary` | `textPrimary` | `Tokens.Color` |
| `--color-text-secondary` | `textSecondary` | `Tokens.Color` |
| `--color-text-tertiary` | `textTertiary` | `Tokens.Color` |
| `--color-text-disabled` | `textDisabled` | `Tokens.Color` |
| `--color-icon` | `icon` | `Tokens.Color` |
| `--color-icon-secondary` | `iconSecondary` | `Tokens.Color` |
| `--color-divider` | `divider` | `Tokens.Color` |
| `--color-border` | `border` | `Tokens.Color` |
| `--color-now` | `now` | `Tokens.Color` |
| `--color-danger` | `danger` | `Tokens.Color` |
| `--color-danger-pressed` | `dangerPressed` | `Tokens.Color` |
| `--color-danger-soft` | `dangerSoft` | `Tokens.Color` |
| `--color-warning` | `warning` | `Tokens.Color` |
| `--color-warning-soft` | `warningSoft` | `Tokens.Color` |
| `--color-success` | `success` | `Tokens.Color` |
| `--color-handle` | `handle` | `Tokens.Color` |
| `--color-handle-active` | `handleActive` | `Tokens.Color` |
| `--color-skeleton` | `skeleton` | `Tokens.Color` |
| `--color-switch-off` | `switchOff` | `Tokens.Color` |
| `--color-on-accent` | `onAccent` | `Tokens.Color` |
| `--c-blue` | `cBlue` | `Tokens.Color` |
| `--c-red` | `cRed` | `Tokens.Color` |
| `--c-orange` | `cOrange` | `Tokens.Color` |
| `--c-purple` | `cPurple` | `Tokens.Color` |
| `--c-green` | `cGreen` | `Tokens.Color` |
| `--c-teal` | `cTeal` | `Tokens.Color` |
| `--c-pink` | `cPink` | `Tokens.Color` |
| `--c-slate` | `cSlate` | `Tokens.Color` |

## 二、尺寸组 · 间距（9 项，04 §1.2）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--space-0` | `space0` | `Tokens.Dim` |
| `--space-1` | `space1` | `Tokens.Dim` |
| `--space-2` | `space2` | `Tokens.Dim` |
| `--space-3` | `space3` | `Tokens.Dim` |
| `--space-4` | `space4` | `Tokens.Dim` |
| `--space-5` | `space5` | `Tokens.Dim` |
| `--space-6` | `space6` | `Tokens.Dim` |
| `--space-7` | `space7` | `Tokens.Dim` |
| `--space-8` | `space8` | `Tokens.Dim` |

## 三、尺寸组 · 容器与圆角（9 项）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--page-padding` | `pagePadding` | `Tokens.Dim` |
| `--gap-card` | `gapCard` | `Tokens.Dim` |
| `--radius-xs` | `radiusXs` | `Tokens.Dim` |
| `--radius-sm` | `radiusSm` | `Tokens.Dim` |
| `--radius-md` | `radiusMd` | `Tokens.Dim` |
| `--radius-lg` | `radiusLg` | `Tokens.Dim` |
| `--radius-xl` | `radiusXl` | `Tokens.Dim` |
| `--radius-full` | `radiusFull` | `Tokens.Dim` |
| `--border-width` | `borderWidth` | `Tokens.Dim` |

## 四、尺寸组 · 阴影（7 项，值是 elevation 不是阴影串，04 §9 第 5 条）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--shadow-sm` | `shadowSm` | `Tokens.Dim` |
| `--shadow-card` | `shadowCard` | `Tokens.Dim` |
| `--shadow-float` | `shadowFloat` | `Tokens.Dim` |
| `--shadow-sheet` | `shadowSheet` | `Tokens.Dim` |
| `--shadow-popup` | `shadowPopup` | `Tokens.Dim` |
| `--shadow-drawer` | `shadowDrawer` | `Tokens.Dim` |
| `--shadow-header-sticky` | `shadowHeaderSticky` | `Tokens.Dim` |

## 五、尺寸组 · 触控与通用尺寸（14 项）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--touch-min` | `touchMin` | `Tokens.Dim` |
| `--gesture-inset` | `gestureInset` | `Tokens.Dim` |
| `--statusbar-offset` | `statusbarOffset` | `Tokens.Dim` |
| `--icon-sm` | `iconSm` | `Tokens.Dim` |
| `--icon-md` | `iconMd` | `Tokens.Dim` |
| `--icon-lg` | `iconLg` | `Tokens.Dim` |
| `--icon-week-arrow` | `iconWeekArrow` | `Tokens.Dim` |
| `--event-min-px` | `eventMinPx` | `Tokens.Dim` |
| `--event-min-height` | `eventMinHeight` | `Tokens.Dim` |
| `--course-grid-bottom-spacer` | `courseGridBottomSpacer` | `Tokens.Dim` |
| `--topbar-height` | `topbarHeight` | `Tokens.Dim` |
| `--navbar-height` | `navbarHeight` | `Tokens.Dim` |
| `--navbar-indicator` | `navbarIndicator` | `Tokens.Dim` |
| `--navbar-rail-width` | `navbarRailWidth` | `Tokens.Dim` |

## 六、尺寸组 · 课表网格（8 项）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--weekbar-height` | `weekbarHeight` | `Tokens.Dim` |
| `--weekbar-cell` | `weekbarCell` | `Tokens.Dim` |
| `--periodaxis-width` | `periodaxisWidth` | `Tokens.Dim` |
| `--periodaxis-width-wide` | `periodaxisWidthWide` | `Tokens.Dim` |
| `--periodrow-height` | `periodrowHeight` | `Tokens.Dim` |
| `--course-block-gap` | `courseBlockGap` | `Tokens.Dim` |
| `--grid-col-min-width` | `gridColMinWidth` | `Tokens.Dim` |
| `--weekswitch-height` | `weekswitchHeight` | `Tokens.Dim` |

## 七、尺寸组 · 列表与弹层尺寸（17 项）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--listrow-min` | `listrowMin` | `Tokens.Dim` |
| `--listrow-height-2line` | `listrowHeight2line` | `Tokens.Dim` |
| `--listrow-height-3line` | `listrowHeight3line` | `Tokens.Dim` |
| `--listrow-height-slider` | `listrowHeightSlider` | `Tokens.Dim` |
| `--todoline-height` | `todolineHeight` | `Tokens.Dim` |
| `--timelistrow-height` | `timelistrowHeight` | `Tokens.Dim` |
| `--sheet-max-height` | `sheetMaxHeight` | `Tokens.Dim` |
| `--sheet-handle` | `sheetHandle` | `Tokens.Dim` |
| `--dialog-width` | `dialogWidth` | `Tokens.Dim` |
| `--dialog-button-height` | `dialogButtonHeight` | `Tokens.Dim` |
| `--menu-max-height` | `menuMaxHeight` | `Tokens.Dim` |
| `--menu-min-width` | `menuMinWidth` | `Tokens.Dim` |
| `--menu-offset-y` | `menuOffsetY` | `Tokens.Dim` |
| `--drag-threshold` | `dragThreshold` | `Tokens.Dim` |
| `--drag-handle-width` | `dragHandleWidth` | `Tokens.Dim` |
| `--splitter-height` | `splitterHeight` | `Tokens.Dim` |
| `--splitter-touch-h` | `splitterTouchH` | `Tokens.Dim` |

## 八、尺寸组 · 滚轮（4 项）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--wheel-column-width` | `wheelColumnWidth` | `Tokens.Dim` |
| `--wheel-row-height` | `wheelRowHeight` | `Tokens.Dim` |
| `--wheel-row-selected-height` | `wheelRowSelectedHeight` | `Tokens.Dim` |
| `--wheel-viewport-height` | `wheelViewportHeight` | `Tokens.Dim` |

## 九、尺寸组 · 响应式（3 项 + 上表已计的 `--grid-col-min-width` 共 4 项）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--bp-medium` | `bpMedium` | `Tokens.Dim` |
| `--content-max-width` | `contentMaxWidth` | `Tokens.Dim` |
| `--split-gutter` | `splitGutter` | `Tokens.Dim` |

## 十、尺寸组 · 控件尺寸（38 项）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--capsule-height` | `capsuleHeight` | `Tokens.Dim` |
| `--pill-height` | `pillHeight` | `Tokens.Dim` |
| `--pill-min-width` | `pillMinWidth` | `Tokens.Dim` |
| `--chip-date-width` | `chipDateWidth` | `Tokens.Dim` |
| `--chip-time-width` | `chipTimeWidth` | `Tokens.Dim` |
| `--checkbox-size` | `checkboxSize` | `Tokens.Dim` |
| `--checkmark-size` | `checkmarkSize` | `Tokens.Dim` |
| `--calendar-cell` | `calendarCell` | `Tokens.Dim` |
| `--calendar-arrow-hit` | `calendarArrowHit` | `Tokens.Dim` |
| `--field-height` | `fieldHeight` | `Tokens.Dim` |
| `--field-height-multiline` | `fieldHeightMultiline` | `Tokens.Dim` |
| `--slider-track-height` | `sliderTrackHeight` | `Tokens.Dim` |
| `--slider-knob-size` | `sliderKnobSize` | `Tokens.Dim` |
| `--progress-height` | `progressHeight` | `Tokens.Dim` |
| `--progress-height-inline` | `progressHeightInline` | `Tokens.Dim` |
| `--progress-knob-size` | `progressKnobSize` | `Tokens.Dim` |
| `--progress-knob-border` | `progressKnobBorder` | `Tokens.Dim` |
| `--ring-size` | `ringSize` | `Tokens.Dim` |
| `--ring-size-lg` | `ringSizeLg` | `Tokens.Dim` |
| `--ring-stroke` | `ringStroke` | `Tokens.Dim` |
| `--ring-chart-size` | `ringChartSize` | `Tokens.Dim` |
| `--ring-chart-stroke` | `ringChartStroke` | `Tokens.Dim` |
| `--avatar-size` | `avatarSize` | `Tokens.Dim` |
| `--avatar-size-narrow` | `avatarSizeNarrow` | `Tokens.Dim` |
| `--avatar-block-height` | `avatarBlockHeight` | `Tokens.Dim` |
| `--tag-dot-size` | `tagDotSize` | `Tokens.Dim` |
| `--color-dot-size` | `colorDotSize` | `Tokens.Dim` |
| `--color-dot-gap` | `colorDotGap` | `Tokens.Dim` |
| `--tile-height` | `tileHeight` | `Tokens.Dim` |
| `--tile-width` | `tileWidth` | `Tokens.Dim` |
| `--tile-gap` | `tileGap` | `Tokens.Dim` |
| `--timeline-ruler-height` | `timelineRulerHeight` | `Tokens.Dim` |
| `--stat-cell-height` | `statCellHeight` | `Tokens.Dim` |
| `--stat-cell-gap` | `statCellGap` | `Tokens.Dim` |
| `--empty-icon-size` | `emptyIconSize` | `Tokens.Dim` |
| `--empty-icon-size-narrow` | `emptyIconSizeNarrow` | `Tokens.Dim` |
| `--empty-max-height` | `emptyMaxHeight` | `Tokens.Dim` |
| `--period-seg-min-width` | `periodSegMinWidth` | `Tokens.Dim` |

## 十一、字体组（17 项，04 §1.3 / §3.2）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--font-display` | `display` | `Tokens.Type` |
| `--font-title-lg` | `titleLg` | `Tokens.Type` |
| `--font-title` | `title` | `Tokens.Type` |
| `--font-dialog-title` | `dialogTitle` | `Tokens.Type` |
| `--font-body` | `body` | `Tokens.Type` |
| `--font-body-medium` | `bodyMedium` | `Tokens.Type` |
| `--font-input` | `input` | `Tokens.Type` |
| `--font-caption` | `caption` | `Tokens.Type` |
| `--font-caption-xs` | `captionXs` | `Tokens.Type` |
| `--font-caption-xxs` | `captionXxs` | `Tokens.Type` |
| `--font-micro` | `micro` | `Tokens.Type` |
| `--font-weekbar-date` | `weekbarDate` | `Tokens.Type` |
| `--font-date-num` | `dateNum` | `Tokens.Type` |
| `--font-block-title` | `blockTitle` | `Tokens.Type` |
| `--font-nav-label` | `navLabel` | `Tokens.Type` |
| `--font-num` | `num` | `Tokens.Type` |
| `--font-wheel-selected` | `wheelSelected` | `Tokens.Type` |

> `Tokens.Type` 里这些是**已组装好的 `TextStyle`**（字号/行高/字重/字距都配好了）。另有三个派生用法**不是令牌**：`navLabelSelected`（`--font-nav-label` 的 600 选中态，文档写在「10/12/400（选中 600）」里）、`tabular(style)`（给任意样式叠 `tnum`）、`fontFamily` / `monospaceFamily`（字体族，后者是 04 §3.1 指定的三处等宽用法）。

## 十二、动效组（18 项，04 §1.4）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--duration-instant` | `durationInstant`（另 `durationInstantMs`） | `Tokens.Motion` |
| `--duration-fast` | `durationFast`（另 `durationFastMs`） | `Tokens.Motion` |
| `--duration-check` | `durationCheck`（另 `durationCheckMs`） | `Tokens.Motion` |
| `--duration-base` | `durationBase`（另 `durationBaseMs`） | `Tokens.Motion` |
| `--duration-slow` | `durationSlow`（另 `durationSlowMs`） | `Tokens.Motion` |
| `--longpress-delay` | `longpressDelay` | `Tokens.Motion` |
| `--breath-period` | `breathPeriod` | `Tokens.Motion` |
| `--z-content` | `zContent` | `Tokens.Motion` |
| `--z-sticky` | `zSticky` | `Tokens.Motion` |
| `--z-nav` | `zNav` | `Tokens.Motion` |
| `--z-drag` | `zDrag` | `Tokens.Motion` |
| `--z-scrim` | `zScrim` | `Tokens.Motion` |
| `--z-sheet` | `zSheet` | `Tokens.Motion` |
| `--z-menu-scrim` | `zMenuScrim` | `Tokens.Motion` |
| `--z-menu` | `zMenu` | `Tokens.Motion` |
| `--z-dialog-scrim` | `zDialogScrim` | `Tokens.Motion` |
| `--z-dialog` | `zDialog` | `Tokens.Motion` |
| `--z-toast` | `zToast` | `Tokens.Motion` |

> 时长类型是 `kotlin.time.Duration`。Compose 的 `tween(durationMillis: Int)` 用派生的 `…Ms`（Int）。

## 十三、比例组（4 项，04 §1.5）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--timeline-min-span` | `timelineMinSpan` | `Tokens.Ratio` |
| `--timeline-max-span` | `timelineMaxSpan` | `Tokens.Ratio` |
| `--fling-friction` | `flingFriction` | `Tokens.Ratio` |
| `--timeline-px-per-hour-wide` | `timelinePxPerHourWide` | `Tokens.Ratio` |

## 十四、字体族（1 项，04 §1.6）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--font-family` | `fontFamily` | `Tokens.Type`（数据在 `FontFamilyTokens.fontFamily`） |

## 十五、缓动（4 项，04 §1.6）

| 04 号文档令牌名 | Tokens.kt 字段名 | 所在 object |
|---|---|---|
| `--ease-standard` | `easeStandard` | `Tokens.Motion` |
| `--ease-decelerate` | `easeDecelerate` | `Tokens.Motion` |
| `--ease-accelerate` | `easeAccelerate` | `Tokens.Motion` |
| `--ease-spring` | `easeSpring` | `Tokens.Motion` |

---

## 附一、课程色板与课程块常量（非令牌，04 §2.4 / 10 §3.1）

| 用途 | 签名 | 说明 |
|---|---|---|
| 7 个内容色键 | `Course.contentKeys: List<String>` | `blue/red/orange/purple/green/teal/pink`，顺序即 04 §2.4 固定取序 |
| 8 个色板键 | `Course.allKeys: List<String>` | 上 7 个 + `slate`（完成态专用） |
| 渲染归一化 | `Course.renderKey(raw: String?): String` | 未知键回落 `slate`（10 §3.1 渲染口径） |
| 是否内容色 | `Course.isContentKey(raw: String?): Boolean` | 灰不是内容色 |
| 按 key 取色 | `@Composable Tokens.Color.ofKey(key: String): Color` | 未知回落 slate |
| 默认取色 | `@Composable Tokens.Color.contentKeyForSeed(id: Long): String` | `((id%7)+7)%7`，04 §2.4 |
| 默认取色（直出） | `@Composable Tokens.Color.contentColorForSeed(id: Long): Color` | 同上，直接给 Color |
| 文字色四档 | `Course.TextTone`（White=0 / Dark=1 / Auto=2 / Custom=3） | `fromStored(Int)` 兜底 Auto |
| 白字/深字常量 | `Course.inkWhite` / `Course.inkDark` | `#FFFFFF` / `#191D1E`，**不随主题变** |
| 不透明度状态语义 | `Course.OPACITY_DEFAULT` 0.92f / `OPACITY_OTHER_WEEK` 0.45f / `OPACITY_DONE` 0.30f / `OPACITY_PRESSED` 1.00f | 10 §3.1 |
| 自动档对比度门槛 | `Course.AUTO_CONTRAST_THRESHOLD` = 3.0 | 白字与实际可见底色对比度 ≥3.0 用白字 |

## 附二、自检入口（给验收用）

| 用途 | 签名 |
|---|---|
| 亮色令牌集 | `Tokens.Light: DesignTokens` |
| 暗色令牌集 | `Tokens.Dark: DesignTokens` |
| 当前令牌集（非 @Composable） | `Tokens.Local`（`ProvidableCompositionLocal<DesignTokens>`） |
| 当前令牌集（@Composable） | `Tokens.current: DesignTokens` |
| 分组项数 | `TokenAudit.groups: List<Pair<String, Int>>` |
| 总项数常量 | `TokenAudit.TOTAL` = 194 |
| 一致性布尔 | `TokenAudit.isConsistent` |
| 各分组类自带 | `ColorTokens.TOKEN_COUNT`=40、`ColorTokens2.TOKEN_COUNT`=1、`SizeTokens1`=39、`SizeTokens2`=32、`SizeTokens3`=38、`FontTokens`=17、`MotionTokens`=18、`RatioTokens`=4、`FontFamilyTokens`=1、`EasingTokens`=4（`init` 里 `require` 校验，字段数与常量不符**启动即抛**） |

## 附三、几处必须知道的取值口径

1. `--sheet-max-height` 初值 **0.dp**，必须由运行时按屏高 × 0.88 覆盖（04 §9 第 7 条）。
2. `--statusbar-offset` 恒 0，**不要**依赖它做避让（04 §9 第 3 条）。
3. `--gesture-inset` 恒 24dp，不是运行时值（04 §9 第 4 条）。
4. 阴影七项的值是 **elevation（dp）**，不是阴影串（04 §9 第 5 条）。
5. `--handle-active` / `--radius-xl` / `--listrow-height-3line` / `--grid-col-min-width` 当前**无消费点**，但不得删除（04 §9 第 11 条）。
6. 8 个色板**暗色下取值不变**（04 §5.2 规则 4）。
7. `--font-num` **不是独立字号**，是 `tnum` 排版开关，用 `Tokens.Type.num` 或 `Tokens.Type.tabular(style)`。
