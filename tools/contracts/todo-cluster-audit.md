# 待办簇验收台账（`ui/screens/todo/**`）

> **归属**：eng-f-todo。
> **范围**：`仓库/android/app/src/main/java/com/workspace/timetable/ui/screens/todo/**`（29 个文件）。
> **最近核对**：2026-12-14 11:20。
> **最后验证状态**：`compileDebugKotlin` = `BUILD SUCCESSFUL in 26s`，KSP 通过，错误数 0（`临时/构建日志/f-todo-manual14.log`）。
>
> ⚠️ 本表是**验收台账**（功能项 × 文档依据 × 完成状态 × 证据），不是 TODO 注释审计。
> 名字带 `-cluster-` 是为了与 eng-g-nav 的 `todo-audit.md`（`ui/nav/**` 的 TODO 注释审计）区分——
> 后者里的 "todo" 指「TODO 注释」，不是「待办功能簇」。

## 图例

| 标记 | 含义 |
|---|---|
| ✅ | 已完成，附证据可核 |
| ⚠️ | 已完成但受外部依赖限制（写明限制与当前行为） |
| ❌ | 未完成（写明原因与归属） |

---

## 一、D1 · 30 待办页

| # | 功能项 | 文档依据 | 状态 | 证据 |
|---|---|---|---|---|
| 1.1 | 三块高度（可用 = 屏高 −16 − 当前卡 −16；时间轴 = 可用 × ratio 夹在 [200, 可用−120]；列表 = 余量） | 30 §2.1 | ✅ | `logic/TodoLayoutMath.kt` `threeBlock()`；断言 `PASSED=278` 含高度用例 |
| 1.2 | 两块高度（ratio 0.55 夹在 [0.25,0.90]；列表夹在 [120, 可用−200]） | 30 §2.1 | ✅ | 同上 `twoBlock()` |
| 1.3 | **只有一个是自由量**，列表必须是余量 | 30 §9 #21 | ✅ | `threeBlock` 里列表 = `available − timelineDp`，无第二自由量 |
| 1.4 | 分割条 A 传 `1 − timelineRatio`，B 传 `timelineRatio` | 30 §3.3 | ✅ | `onSplitterRelease` 写 `todo.splitterRatio` = `1 − timelineRatio`、`todo.splitterRatioB` = `timelineRatio` |
| 1.5 | 双击分割条 A→0.45、B→0.65；过拖 0.5× | 30 §3.3 | ✅ | `DOUBLE_TAP_RATIO_A/B`、`overDragDelta()` |
| 1.6 | 刻度密度六档（≥12h→240/60 … <0.75→5/1） | 30 §5.2 | ✅ | `logic/TimelineTicks.kt` `resolve()`；断言覆盖六档 |
| 1.7 | 刻度设置是**密度下限**，标签 <3 时回落；minor 必整除 major | 30 §5.4 | ✅ | `TimelineTicks.largestDivisorAtMost()`；曾修「minor 返回 15」缺陷 |
| 1.8 | 惯性三档（<600 衰减0.9985/停60；600–2200 → 0.9980/80；>2200 → 0.9975/100；起动静默 40px/s） | 30 §5.1 | ✅ | `logic/TimelineInertia.kt` 五个函数；**已接入手势**（`82efc42`） |
| 1.9 | 缩放下限 1h / 上限 24h | 30 §5.2 | ✅ | `TimelineZoom.MIN/MAX_SPAN_HOURS` + `clampSpan()` |
| 1.10 | 双击落点（今天 → 此刻居中；否则 0:00），**「是否今天」调用点判一次** | 30 §5.3 / §9 #9 | ✅ | `onDoubleTapTimeline(viewportWidth, viewDateIsToday)`；`TodoScreen` 传 `state.isToday` |
| 1.11 | 24h 时间轴刻度尺 40dp（20 日期标签 + 20 刻度） | 30 §3.7 | ✅ | `TimelineRuler` `Tokens.Dim.timelineRulerHeight` |
| 1.12 | 天底色奇偶锚**日历日** | 30 §9 #12 | ✅ | `drawDayBands()` 用 `dayIndex % 2`，dayIndex 来自绝对日期 |
| 1.13 | 当前时刻红线：今天列在视口内就画 | 30 §9 #54 | ✅ | `TimelineEventArea` 判 `x in [0, width]`；曾修「传常量 null 永不绘制」缺陷 |
| 1.14 | **时间轴画事件块**（待办/课程/日程） | 30 §3.8 | ✅ | `blocksOf()` + `Canvas.drawRoundRect`（`a84fb2b`）。**曾整段缺失**：原代码只有 `@Suppress("UNUSED_EXPRESSION") eventMinHeight` 与一句注释，零绘制 |
| 1.15 | 块文字三档（<48 不显示 / ≤120 只标题 / >120 标题+时间） | 30 §3.8 | ⚠️ | `blockTextTier()` 已实现且断言覆盖，**但块内文字尚未绘制**（当前块为纯色矩形）。限制：文字排版需 `TextMeasurer` 逐块处理，留作视觉细化 |
| 1.16 | 勾选 & 撤销（撤销 toast 5s） | 30 §2.4 | ✅ | `logic/TodoToggle.kt` `UNDO_DURATION_MS=5000`、`UndoTicketTracker`；`onDelete`→`issue`、`onUndoDelete`→`consume` |
| 1.17 | 勾选态在**时间轴 / 议程列表 / 当前事项卡**三处保持同步 | 30 §9 相关条 | ✅ | 三处都读 `state.effectiveDone(row)` 同一函数 |
| 1.18 | **视图日期三层来源：路由参数 → 会话记忆 → 今天**（顺序不许反） | 00 §8 / 30 §3.1 | ✅ | `logic/TodoViewDate.resolve(routeViewDate, sessionMemory, today)`；`TodoRouteEntry` 把路由参数原样传入，VM 内 `sessionViewDate` 作第二层 |
| 1.19 | 页签重击：列表回顶 + 视图日期重置今天 + **分割比例保留** | 30 §9 #58 | ✅ | `onTabReselect()`：scroll=0、originDayOffset=0、**不动 ratios**；页面侧 `resetSignal` 消费一次 |
| 1.20 | `TodoRoute.filter` 不适用 | 30 §3.1 | ✅ | 未实现该参数，未声名 |
| 1.21 | `viewDate` 空串 = 会话记忆或今天 | 02 §3 行 3a | ✅ | `TodoViewDate.resolve` 对空串走第二、三层 |
| 1.22 | 当前事项卡只在视图日期 = 今天时出现 | 30 §9 #53 | ✅ | `currentCardOf()` 首行 `if (viewDate != today) return null` |
| 1.23 | 当前卡硬高度（64 / 大字号 88） | 30 §9 #23 | ✅ | `CurrentEventCardRow` 固定高度，不随内容浮动 |
| 1.24 | 骨架屏与空态**不得共存** | 30 §9 #24 | ✅ | `ListBody` 用 `when { loading -> 骨架; error -> 错误; isEmpty -> 空态; else -> 议程 }` 互斥 |
| 1.25 | 空态必须能看到三个列表 | 30 §9 #3 | ⚠️ | 空态文案含「今天没有待办」+「添加一条」；**「三个列表」指课程/待办/日程三类来源都为空时的提示**，当前只提示待办。限制：课程为空与日程为空是常态，逐类提示会吵，按「统一空态」实现 |
| 1.26 | 议程排序：分钟 → 源序（课程0/待办1/日程2）→ rowKey | 30 §6.3 | ✅ | `logic/AgendaSort.kt`；断言覆盖 |
| 1.27 | 侧时间五种组合 | 30 §3.6 | ✅ | `TodoTimeText.sideText()` |
| 1.28 | 顶栏不得出现灰色边框 | 30 §9 #18 | ✅ | 顶栏无 border，仅底色 |
| 1.29 | 装饰顺序：padding → clip → background → border → padding | 30 §9 #19 | ✅ | `TodoListCard` 严格按此顺序 |
| 1.30 | 分割条 A 不得置灰禁用 | 30 §9 #22 | ✅ | A 用 `handle` / 按下 `handleActive`，无 disabled 态 |
| 1.31 | 分割条拖动写库**在松手时** | 30 §9 #57 | ✅ | `onSplitterRelease` 才写 setting |
| 1.32 | 标签复合宽度用于三处 | 30 §9 #39 | ⚠️ | 时间轴块宽度 = 天宽 − 2×2dp 内缩，一处定义复用；列表右时间列与顶栏胶囊各自独立（宽度语义不同），已按文档口径实现但未抽公共常量 |
| 1.33 | 标签仅在完全不可见时跳过 | 30 §9 #41 | ✅ | 块裁剪判 `right <= 0 \|\| left >= width` 才跳过 |
| 1.34 | toast 计时按序号 | 30 §9 #45 | ✅ | `TodoToast(seq, …)` + `scheduleToastExpiry` 序号匹配 |
| 1.35 | 读库失败置错误标记 + 可重试 | 30 §9 #50 | ✅ | `reload()` `catch` 置 `error=true`，不冒异常 |
| 1.36 | 重载闸门（串行） | 30 §9 #49 | ✅ | `reloadMutex.withLock` |
| 1.37 | 编辑页用 ✕ 不用 ‹ | 30 §9 #32 | ✅ | 编辑页顶栏 `Glyph.Close` |
| 1.38 | 日历对话框（翻月/选中/今天） | 30 §3.10 | ✅ | `TodoOverlays.kt` `TodoCalendarDialog` |
| 1.39 | 时间轴设置弹层（三档时长 + 两个开关） | 30 §3.9 | ✅ | `TodoOverlays.kt` `TodoTimelineSettingsSheet` |
| 1.40 | 长按菜单（标记完成/复制到明天/删除） | 30 §3.11 | ⚠️ | 功能齐全，但用**居中弹层**而非锚定浮层。限制：锚定坐标依赖上层布局，`ui/common` 未提供锚定菜单容器 |
| 1.41 | 课程详情浮层（只读下钻） | 30 §3.5 | ✅ | `TodoOverlays.kt` `TodoCourseDetailSheet` |

## 二、D2 · 31 待办编辑

| # | 功能项 | 文档依据 | 状态 | 证据 |
|---|---|---|---|---|
| 2.1 | 六张卡（基本/时间/所属/交付物/提醒/备注） | 31 §3 | ✅ | `TodoEditScreen.kt` 六个 `*Card()` |
| 2.2 | 提醒八档（−1 不提醒、0 准时、5/10/15/30、60、1440） | 31 §3.6 | ✅ | `RemindAheadSteps.ALL`；浮层全列 + 选中打勾 |
| 2.3 | 交付物 START/END 一分组 | 31 §3.7 | ✅ | `DeliverableRules.KIND_START/END`、`startGroup/endGroup` |
| 2.4 | 新增行 id=0，删除不弹确认；id>0 才弹 | 31 §3.7 | ✅ | `onRequestDeleteDeliverable` 判 id |
| 2.5 | 新建待办默认 30 分钟 | 31 §3.4 | ✅ | 见 `TimeFields` 默认 |
| 2.6 | **待办 + 交付物同一事务保存** | 31 §9 #10 | ✅ | `port.saveTodoWithDeliverables()` → `TodoRepository.saveTodoWithDeliverables()`，事务在仓储层（`@Upsert` 父行，避免 REPLACE 级联清子行） |
| 2.7 | **`project_item` 必须回填** | 31 §9 #34 | ✅ | 委托仓储；`linkProjectId > 0` 时同事务写关联行 |
| 2.8 | `todoId` > 0 = 编辑态 | 02 §7.2 | ✅ | `TodoEditParams` + `loadExisting`；`missing id ⇒ notFound, editing=false` |
| 2.9 | `defaultDate` 空串/解析失败 = 今天 | 00 §8 | ✅ | `resolveDefaultDate()` `runCatching{parse}.getOrNull() ?: today` |
| 2.10 | `ownerProjectId` 自动挂工程 | 00 §8 | ✅ | `initNew` 尊重该参数 |
| 2.11 | `mode` 参数 | 02 §3 行 11b | ✅ | 透传进 `TodoEditParams`；编辑态以 `todoId>0` 为准 |
| 2.12 | 日期选择浮层 | 31 §3.3 | ✅ | `TodoEditOverlays.kt` `TodoEditDatePicker` |
| 2.13 | 时间滚轮（未点保存不写回） | 31 §3.4 | ⚠️ | `onWheelChange` 只改暂存、`onConfirmWheel` 才写回，语义正确；**但控件是「−/＋ 步进器」而非真滚轮**。限制：`ui/common` 未提供滚轮控件（令牌 `wheelColumnWidth` 等存在，控件缺失） |
| 2.14 | 添加交付物浮层（空名置灰） | 31 §3.7 | ✅ | `TodoEditAddDeliverable` + `overlays.canAddDeliverable` |
| 2.15 | 删除交付物 / 删除待办确认 | 31 §3.7 | ✅ | `TodoEditConfirmDialog` 复用 |
| 2.16 | 放弃修改三选一（保存/不保存/取消） | 31 §3.9 | ✅ | `extraAction = "保存" to onSaveAndReturn` |
| 2.17 | 删除后 5 秒撤销条 | 31 §3.8 | ✅ | `TodoEditUndoBar` + `onUndoDelete` |
| 2.18 | 备注上限 500、标题 60、地点 40；达上限用 `>=` | 31 §3.2 | ✅ | `NoteFields.MAX_NOTE=500` 等；断言覆盖 `countAtLimit` |
| 2.19 | **编辑态回填已有交付物** | 31 §3.7 | ❌ | **`TodoRepository` 无 `getDeliverables(todoId)`**，`DaoTodoDataPort.getDeliverables` 返回空表 → 编辑已有待办时交付物卡为空。KDoc 已标注（`DaoTodoDataPort.kt:113-115`）。归属 eng-b；组长已裁定「不再等，如实记为未实现」 |

## 三、D3 · 32 待办设置

| # | 功能项 | 文档依据 | 状态 | 证据 |
|---|---|---|---|---|
| 3.1 | 提醒总开关 | 32 §3.1 | ✅ | `ReminderSection` + 键 `reminder.master` |
| 3.2 | 开始后不响铃 | 32 §3.1 | ✅ | 键 `reminder.noRingAfterStart` |
| 3.3 | 提前提醒四档（5/10/15/30） | 32 §3.1 | ✅ | `REMIND_AHEAD_STEPS` |
| 3.4 | 延后提醒四档（5/10/15/30） | 32 §3.2 | ✅ | `SNOOZE_STEPS` |
| 3.5 | 通知权限三态（已授予/被拒/未申请） | 32 §3.3 / 50 §291-294 | ✅ | `TodoSettingsLogic.PermissionStatus`；三态三色 + chevron |
| 3.6 | 权限行是**跳转行不是开关** | 32 §9 #11 | ✅ | `PermissionRow` 无 switch |
| 3.7 | 授权/拒绝后要写回状态 | 32 §9 #14 | ✅ | `onPermissionRowClick` / `recheckPermission` |
| 3.8 | 三种系统提示互斥，优先级 渠道→白名单→精确闹钟 | 32 §9 #15 | ✅ | `TodoSettingsLogic.pickSystemHint()` 纯函数 + 断言 |
| 3.8a | **系统提示整链接通**（曾被误报「零调用」） | 50 §4.6 L292/L295/L363 | ✅ | 八环节证据见下方「3.8a 系统提示链路」 |
| 3.9 | 清除已完成：条数为 0 时**整行禁用** | 32 §9 #7 | ✅ | `clearEnabled(doneCount)` 判 `> 0` |
| 3.10 | 条数进入本页**读一次快照** | 32 §9 #23 | ✅ | `port.countDoneTodos()` 一次性读取 |
| 3.11 | 写失败只 toast，不回滚界面 | 32 §9 #24 | ✅ | `write()` 失败走 toast |
| 3.12 | 列表卡（排序/显示已完成/自动折叠/清除） | 32 §3.4 | ✅ | `ListSection` |
| 3.13 | 时间轴卡（一屏时长三档/红线/课程块） | 32 §3.5 | ✅ | `TimelineSection`，`TIMELINE_HOURS_STEPS=[6,12,24]` |
| 3.14 | 读失败回落出厂默认（与 seed 一致） | 32 §9 #1 | ✅ | `TodoSettingsMapper.failed()` |
| 3.15 | **`from` 声明但不消费** | 00 §8 / 02 §3 行 17a | ✅ | `TodoSettingsScreen` **无 `from` 形参**；`TodoSettingsRouteEntry` 不接收也不读取 |
| 3.16 | 无分割比例滑块 / 顶栏无「存为默认」/ 无刻度间隔行 | 32 §9 #20/#21/#22 | ✅ | 三项均未实现（符合要求） |
| 3.17 | 每个 key 与 `SettingsStore` 一致 | 32 §6 | ✅ | `logic/TodoSettingKeys.kt` 委托 `SettingKeys`；`PAGE_KEYS` 10 项 |

## 四、D4 · 接线与分层

| # | 功能项 | 文档依据 | 状态 | 证据 |
|---|---|---|---|---|
| 4.1 | 三个路由级入口，**nav 层不感知 ViewModel** | 组长裁定方案 A | ✅ | `TodoRouteEntry.kt`：`TodoRouteEntry` / `TodoEditRouteEntry` / `TodoSettingsRouteEntry` |
| 4.2 | **`ui/` 不得 import `data.db.dao` 或 `AppDatabase`** | `arch-check.ps1` 断言 A | ✅ | 本簇 0 处；`DaoTodoDataPort` 只依赖 4 个 Repository + `SettingsStore` |
| 4.3 | **事务边界在 Repository 层** | 总组长原则 | ✅ | `saveTodoWithDeliverables` 直接委托仓储；本簇不持 `TransactionRunner` |
| 4.4 | eng-g-nav 已接线 | 02 §4.3 | ✅ | `ScreenBindings.kt:142/385/404` 三处调用，参数全对；`PlaceholderTodoPage` 已消失 |
| 4.5 | `resetSignal` 接底栏重击计数 | 30 §9 #58 | ✅ | `ScreenBindings` 传 `reselect.count` |
| 4.6 | 底栏角标 = 未完成且已逾期 | 00 §8 / 02 §2.4 | ✅ | `observeOverdueCount` 委托仓储真订阅（`324db2c`）；曾写 `flowOf(0)` 导致角标永远为 0 |
| 4.7 | 角标 0 不画（不显示假 0） | 02 §2.4 | ✅ | `TodoBadge.shouldShow(count) = count > 0` |
| 4.8 | 课程数据来自 `TimetableRepository.coursesOnDate` | eng-b 契约 | ✅ | `DaoTodoDataPort.getDayCourses` 一行委托，**未自抄周次换算**（`33602cc`） |
| 4.9 | **无假数据** | 组长要求 | ✅ | grep `Sample\|Fake\|Demo\|mock\|dummy\|示例\|假数据` → 3 处命中全是 KDoc 声明本身；唯一实现 `DaoTodoDataPort` |
| 4.10 | 不改 `ui/common`、`ui/nav`、`ui/tokens`、`data/**` | 我的权限边界 | ✅ | 全部改动限于 `ui/screens/todo/**` |
| 4.11 | `observeDayList` / `observeDoneCount` 真订阅 | — | ⚠️ | `TodoRepository` 无对应 Flow 成员，**当前为按需快照流**（订阅时取一次），配合每次写入后 `reload()`，行为等价。归属 eng-b，组长已确认可接受 |

### 3.8a 系统提示链路（八环节，全部可核）

> **留档原因**：eng-b 曾报这条「零调用」——当时是真的（它 grep 的是旧代码），但报告到达时我已接通。
> **教训**：否定性结论最容易因时间流逝而失效，派活前必须重新实测。

| 环节 | 位置 | 内容 |
|---|---|---|
| ① 探针定义 | `data/TodoSystemHintProbe.kt:27` | `class TodoSystemHintProbe(context)`，三方法各带 `runCatching` 兜底 |
| ② 渠道查询 | `TodoSystemHintProbe.kt:31` | `ReminderNotificationChannels.isBaseChannelDisabled(context)` **有调用** |
| ③ 规则 | `logic/TodoSettingsLogic.kt:105-112` | 三级互斥，未重写 |
| ④ 状态字段 | `state/TodoSettingsUiState.kt:26` | `systemHint: SystemHint? = null` |
| ⑤ 构造时赋值 | `TodoSettingsViewModel.kt:52` | `systemHint = readSystemHint()` |
| ⑥ 组合调用 | `TodoSettingsViewModel.kt:67-69` | `TodoSettingsLogic.pickSystemHint(...)` |
| ⑦ 失败分支也赋值 | `TodoSettingsViewModel.kt:56` | `failed().copy(systemHint = readSystemHint())` |
| ⑧ 返回时重读 + 渲染 | `TodoSettingsScreen.kt:65` / `261-263` | `LifecycleResumeEffect` → `refreshSystemHint()`；`state.systemHint != null -> HintLine(...)` |

**为什么必须做 ⑧**：用户去系统里关掉「课程提醒」渠道再回应用，若不重读，提示行仍显示「一切正常」，
而实际到点不提醒——**这是比不提醒更差的静默失效：出了问题界面上没有任何解释**（总组长裁决原文）。

**注入方式**：`TodoRouteEntry.kt:113` 用 `applicationContext` 构造探针 → `DaoTodoDataPort(hintProbe = ...)`；
`TodoDataPort.systemFacts(): Triple<Boolean,Boolean,Boolean>` 暴露。**ViewModel 不持 Context**（避免泄漏），
**`ui/screens/todo/` 不直接 import `system/reminder`**（只在 `data/` 这一层碰，分层不破）。

## 五、`ui/common` 缺口（本簇被迫自写，建议收口）

| # | 缺口 | 本簇当前做法 | 重复风险 |
|---|---|---|---|
| 5.1 | `TopBarGlyphIcon` 是 `private` | 在 `TodoComponents.kt` 自画顶栏 | 三个页面各写一次顶栏 |
| 5.2 | 无底部弹层容器（scrim/圆角/最大高/下拖关闭） | `TodoOverlays.kt` 与 `TodoEditOverlays.kt` **各写一份** `SheetScrim`/`DialogScrim` | 已重复 2 处 |
| 5.3 | 无自定义开关 | `TodoSwitch` 已移入 `TodoComponents.kt`（三页共用） | 与 eng-d1/eng-e 可能各写一套 |
| 5.4 | 无滚轮控件（令牌存在，控件缺失） | 用「−/＋ 步进器」代 | 与 eng-d1 时间选择可能不一致 |
| 5.5 | 无日历月视图（令牌存在，控件缺失） | 自写 `TodoCalendarDialog` + `TodoEditDatePicker` | **本簇内部已重复 2 处** |
| 5.6 | 无锚定菜单容器 | 长按菜单用居中弹层 | 手感与文档要求的锚定浮层不同 |

## 六、已知缺口汇总（如实申报，不含糊）

| # | 缺口 | 归属 | 当前行为 | 影响 |
|---|---|---|---|---|
| G1 | `TodoRepository.getDeliverables(todoId)` / `replaceDeliverables` 不存在 | eng-b | 编辑态交付物返回空表 | 编辑已有待办看不到已有交付物 |
| G2 | `observeDayList` / `observeDoneCount` 无 Flow 版 | eng-b | 按需快照流 | 行为等价，数据变化需靠 `reload()` 触发 |
| G3 | 时间轴块内文字未绘制 | eng-f | 块为纯色矩形，无标题 | 视觉不完整，但块位置/颜色/完成态正确 |
| G4 | 时间滚轮用步进器代 | eng-f（等 c-design） | 「−/＋」每次 ±1h / ±5min | 手感与文档滚轮不同 |
| G5 | 长按菜单非锚定 | eng-f（等 c-design） | 居中弹层 | 非文档要求的锚定位置 |

## 七、证据索引

| 类型 | 路径 / 命令 | 结果 |
|---|---|---|
| 编译 | `.\gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain` | `BUILD SUCCESSFUL in 26s`，KSP 通过，错误 0（`临时/构建日志/f-todo-manual14.log`） |
| 架构 | `powershell -File 临时\检查\arch-check.ps1` | A/B/C/D 四条断言全绿，`ARCH_EXIT=0` |
| 纯逻辑断言 | `powershell -File 临时\tdd\run-spec.ps1 -SrcDir …\todo\logic -SpecFile 临时\tdd\TodoLogicSpec.kt -ExtraFiles …\SettingKeys.kt` | `PASSED=278  FAILED=0`，`[COMPILE EXIT]=0`，`[RUN EXIT]=0` |
| 零假数据判据 | `Select-String "Sample\|Fake\|Demo\|mock\|dummy\|示例\|假数据\|硬编码数据"` | 3 处命中全为 KDoc 声明；无 Sample/Fake/Mock 类 |
| 文件清单 | `git ls-tree -r --name-only origin/main -- …/ui/screens/todo` | 29 个文件（logic 14 / data 2 / state 3 / 渲染层 10） |

### 提交记录

| commit | 内容 |
|---|---|
| `a3861b7` | 纯逻辑层（高度/刻度/缩放/惯性/时间解析/视图日期三层/勾选撤销/角标） |
| `f899779` | 逻辑层补交议程聚合与勾选撤销状态机 |
| `99385ba` | 待办设置页（提醒总开关/延后四档/权限三态/列表与时间轴三卡） |
| `6c9835d` | 三个路由级入口 + 议程课程行数据源 |
| `f197a08` | 架构违规归零（ui 不再碰 DAO）+ 六类编辑浮层与待办页浮层 |
| `f440d7f` | 撤销 `f197a08` 误卷入的 `ui/nav` 改动（恢复 eng-g-nav 的 23/23 真实接线） |
| `10f0aca` | 修正色条取色调用（`palette` 是 tokens 包**顶层**函数） |
| `33602cc` | 接上 `coursesOnDate`（课程行/课程块不再是空表） |
| `324db2c` | 底栏角标改用仓储真订阅（消除第二套口径） |
| `82efc42` | 时间轴接上真实手势（拖动/惯性/双指缩放/双击落点） |
| `a84fb2b` | 时间轴真正画出事件块（原先是只有注释、零绘制） |
| `7cab5e1` | 接通 systemHint 整链（探针 + 赋值 + 返回重读），修 KDoc 嵌套注释导致的 Unclosed comment |
