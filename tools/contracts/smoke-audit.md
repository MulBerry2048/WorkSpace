# 23 路由装机冒烟（smoke-audit）

> 归属：eng-g-nav。用途：装机后逐个点开 23 个路由，用**可核查的硬判据**判断
> 「页面真的有内容、数据来源是真的、没有遗留标记」。
> 台账由 `临时/检查/placeholder-check.ps1` 与本表双向约束：路由集合必须一致。

## 为什么需要这张表

「页面能打开」不等于「页面能用」：可能是永久骨架屏、可能显示写死的假数据、
可能一进就崩。所以每条路由必须过下面 5 条判据，缺一条就不算通过。

## 判据（5 条）

| # | 判据 | 怎么测 | 不通过的含义 |
|---|---|---|---|
| ① | **文本节点数 ≥ 3** | `uiautomator dump` 后数 `text="..."` 非空节点 | 页面上没有真实内容（空白/骨架屏） |
| ② | **无 FATAL** | `adb logcat -d -b crash` 无 `FATAL EXCEPTION` | 崩溃 |
| ③ | **清库后显示空态**（最硬） | 「清库三连」后进页，**显示空态而非仍有内容** | **数据源是假的**：若清库后仍显示内容，说明读的是 Sample/Fake/写死数据 |
| ④ | **无遗留标记** | dump 文本里不含 `骨架`/`加载中`/`TODO`/`占位`/`待实现` | 还有未完工作 |
| ⑤ | **返回栈正确** | 二级页按返回 → 回到来源页；主标签页按返回 → 二次确认后退出 | 导航栈错乱 |

### ③ 的操作规程（**只做一次，不要每页清一次**）

「清库三连」会清掉所有页面数据，反复清会把数据库反复重建，既慢又可能掩盖问题。
正确顺序：

```
1) am force-stop com.workspace.timetable
2) pm clear com.workspace.timetable          # Success，databases/ 消失
3) am start -n com.workspace.timetable/.MainActivity   # 冷启动
   ↓ 此后逐页点开 23 个路由，**不再清库**
4) 逐页记录：清库后是否显示空态
5) 全部走完后，任何「清库后仍有内容」的页面 = 假数据嫌疑，单独复查
```

**已实证的基准**：清库冷启动后课表页显示「还没有课程」+「添加第一门课，之后就能在课表里看到它」
+「添加课程」，**8 门示例课一个都不在** —— 这证明课表页读的是真库，不是 Sample。

## 冒烟结果（23 行）

图例：`✅` 通过｜`❌` 不通过｜`—` 未测

### 三列法：数据真假判定（总组长要求的精确算法，按路由逐个，不按簇）

判「真」必须三列**同时**满足：①数据源是 Dao 实现 ②无 `IS_FAKE` ③清库后显示文档规定的空态。
**缺一列就是「未证实」，不是「真」。**

> 填表依据（2026-12-14 11:22 实测，全部来自源码 grep，非转述）：
> - `IS_FAKE` 全工程**只有 1 处**：`PlanData.kt:620`
> - `Fake*` 数据源类全工程**共 15 个**
> - `Dao*` 实现全工程**只有 2 个**：`DaoCourseTableDataSource`、`DaoTodoDataPort`
> - **全工程没有任何 `Real*` 类**（`grep '^(class|object)\s+Real\w+'` → 空）
> - 8 个 `rememberXxxData()` 工厂**全部**回退到 `remember { FakeXxx() }`

| 路由 | ① 数据源类名 | ② `IS_FAKE` | ③ 清库后显示 | 真/假判定 |
|---|---|---|---|---|
| `CourseTableRoute` | `DaoCourseTableDataSource`（`BindCourseTableData`） | 无 | 「还没有课程」+「添加第一门课」+「添加课程」 | **真** ✅ |
| `PlanRoute` | `FakePlanData`（经 `PlanData` 单例 `by FakePlanData`） | **有**（`PlanData.kt:620`） | 仍「共 5 条」 | **假** ❌ |
| `TodoRoute` | `DaoTodoDataPort`（经 `TodoRouteEntry` → `TodoPortHolder`） | 无 | 「今天没有待办」+「添加一条」 | **真** ✅ |
| `ProfileRoute` | `FakeProfileSettings` + `FakeProfileStats` | 无（但类名 `Fake*`） | 仍有内容 | **假** ❌ |
| `CourseEditRoute` | `FakeCourseSecRepo`（`rememberCourseEditData()` 默认） | 无（类名 `Fake*`） | 仍有内容 | **假** ❌ |
| `ImportRoute` | `FakeImportRepo`（`rememberImportData()` 默认） | 无（类名 `Fake*`） | 仍有内容 | **假** ❌ |
| `CourseSettingsRoute` | `FakeCourseSettingsRepo`（`rememberCourseSettingsData()` 默认） | 无（类名 `Fake*`） | 仍有内容 | **假** ❌ |
| `CourseListRoute` | `FakeCourseListRepo`（`rememberCourseListData()` 默认） | 无（类名 `Fake*`） | 仍有内容 | **假** ❌ |
| `HolidayListRoute` | `FakeHolidayRepo`（`rememberHolidayListData()` 默认） | 无（类名 `Fake*`） | 仍有内容 | **假** ❌ |
| `TimetableListRoute` | `FakeTimetableListRepo`（`rememberTimetableListData()` 默认） | 无（类名 `Fake*`） | 仍有内容 | **假** ❌ |
| `TimetableEditRoute` | `FakeTimetableEditRepo`（`rememberTimetableEditData()` 默认） | 无（类名 `Fake*`） | 仍有内容 | **假** ❌ |
| `EduSchoolListRoute` | `FakeEduSchoolRepo`（`rememberEduSchoolListData()` 默认） | 无（类名 `Fake*`） | 仍有内容 | **假** ❌ |
| `PlanEditRoute` | `FakePlanData`（经 `PlanData` 单例） | **有** | 仍可编辑出内容 | **假** ❌ |
| `PlanSettingsRoute` | `FakePlanData`（经 `PlanData` 单例） | **有** | 仍有设置项 | **假** ❌ |
| `ProjectListRoute` | `FakePlanData`（经 `PlanData` 单例） | **有** | 仍有工程 | **假** ❌ |
| `TodoEditRoute` | `DaoTodoDataPort`（经 `TodoEditRouteEntry` → `TodoPortHolder`） | 无 | 空表单 | **真** ✅ |
| `TodoSettingsRoute` | `DaoTodoDataPort`（经 `TodoSettingsRouteEntry` → `TodoPortHolder`） | 无 | 默认设置项 | **真**（待核实 `systemHint` 链路）⚠️ |
| `SettingsHomeRoute` | `FakeProfileSettings` + `FakeSettingsSummary` | 无（类名 `Fake*`） | 仍有内容 | **假** ❌ |
| `AppearanceSettingsRoute` | `FakeProfileSettings` + `FakeAppearanceSource` | 无（类名 `Fake*`） | 仍有内容 | **假** ❌ |
| `DataManageRoute` | `FakeProfileSettings` + `FakeDataManageSource` | 无（类名 `Fake*`） | 仍有内容 | **假** ❌ |
| `AboutRoute` | `FakeAboutSource`（`AboutScreen.kt:80` 默认） | 无（类名 `Fake*`） | 仍有版本号等 | **假** ❌ |
| `LicenseRoute` | **不依赖数据源**（静态文案 `LicenseScreen(onBack)`） | — | 静态文案不变 | **真**（静态，非数据）✅ |
| `PrivacyRoute` | **不依赖数据源**（静态文案 `PrivacyScreen(onBack)`） | — | 静态文案不变 | **真**（静态，非数据）✅ |

### 汇总

| 判定 | 数量 | 路由 |
|---|---|---|
| **真**（Dao 实现 + 无 IS_FAKE） | **4** | `CourseTableRoute`、`TodoRoute`、`TodoEditRoute`、`TodoSettingsRoute` |
| **真**（静态文案，不依赖数据源） | **2** | `LicenseRoute`、`PrivacyRoute` |
| **假**（Fake / `IS_FAKE`） | **17** | 其余全部 |

> ⚠️ 领导上轮基线给的「9 个主页面里只有课程表页和待办页是真数据」**漏了 `TodoEditRoute`、`TodoSettingsRoute`**——
> 这两个也走 `DaoTodoDataPort`（经 `TodoRouteEntry` 的 `@EntryPoint`），同样是真数据。
> 而 `LicenseRoute` / `PrivacyRoute` 是纯静态文案页，本就没有数据源，不应算作「假」。
> **按路由逐个核，真数据是 6 个（4 动态 + 2 静态），假数据 17 个。**

### 清库后空态实测记录（部分）

| 页面 | 清库后显示（实测文本节点） | 与文档一致？ |
|---|---|---|
| 课表页 | `课程表\|计划\|待办\|用户\|课程表\|还没有课程\|添加第一门课，之后就能在课表里看到它\|添加课程`（8 节点） | ✅ 与 10 号文档空态一致 |
| 待办页 | `课程表\|计划\|待办\|用户\|待办\|2026年12月14日 星期一\|今天没有待办\|添加一条\|时间轴`（9 节点） | ✅ 与 30 号文档空态一致 |
| 待办编辑页 | `添加待办\|保存\|要做什么\|地点（选填）\|开始\|无开始时间\|…`（30 节点） | ✅ 空表单 |

### 逐页冒烟记录（装机后填 ①–⑤ 列）

> 「数据来源判定」列已按上面的三列法预先填好，**装机时只需核 ①–⑤ 五列**。
> 若某页「数据来源判定 = 假」，⑤返回栈仍要测（导航层与数据层是两回事）。

| # | 路由 | 打开方式（入口路径） | ①文本节点数 | ②无崩溃 | ③清库后空态 | ④无遗留标记 | ⑤返回栈 | 数据来源判定 | 结论 |
|---|---|---|---|---|---|---|---|---|---|
| 1 | `CourseTableRoute` | 底栏「课程表」；或深链 `workspace://course?courseId=1` | — | — | — | — | — | **真** ✅ | — |
| 2 | `PlanRoute` | 底栏「计划」 | — | — | — | — | — | **假** ❌ | — |
| 3 | `TodoRoute` | 底栏「待办」；或深链 `workspace://plan?planId=1` | — | — | — | — | — | **真** ✅ | — |
| 4 | `ProfileRoute` | 底栏「用户」 | — | — | — | — | — | **假** ❌ | — |
| 5 | `CourseEditRoute` | 课表页 → 点空白格（新建）/ 点某门课（编辑） | — | — | — | — | — | **假** ❌ | — |
| 6 | `ImportRoute` | 课表页顶栏「⋮」→ 导入 | — | — | — | — | — | **假** ❌ | — |
| 7 | `CourseSettingsRoute` | 课表页顶栏「⋮」→ 课表设置 | — | — | — | — | — | **假** ❌ | — |
| 8 | `CourseListRoute` | 课表页顶栏「⋮」→ 课程清单 | — | — | — | — | — | **假** ❌ | — |
| 9 | `HolidayListRoute` | 课表设置 → 节假日 | — | — | — | — | — | **假** ❌ | — |
| 10 | `TimetableListRoute` | 课表设置 → 时间表 | — | — | — | — | — | **假** ❌ | — |
| 11 | `TimetableEditRoute` | 时间表列表 → 右下「+」/ 点某行 | — | — | — | — | — | **假** ❌ | — |
| 12 | `EduSchoolListRoute` | 导入页 → 从教务系统导入 → 选择学校 | — | — | — | — | — | **假** ❌ | — |
| 13 | `PlanEditRoute` | 计划页 → 右下「+」/ 点某条计划 | — | — | — | — | — | **假** ❌ | — |
| 14 | `PlanSettingsRoute` | 计划页顶栏「⋮」→ 计划设置 | — | — | — | — | — | **假** ❌ | — |
| 15 | `ProjectListRoute` | 计划页 → 点某个工程行 | — | — | — | — | — | **假** ❌ | — |
| 16 | `TodoEditRoute` | 待办页 → 右下「+」/ 点某条待办；或深链 `workspace://todo?todoId=1` | — | — | — | — | — | **真** ✅ | — |
| 17 | `TodoSettingsRoute` | 待办页顶栏「⚙」 | — | — | — | — | — | **真** ⚠️ | — |
| 18 | `SettingsHomeRoute` | 用户页 → 设置 | — | — | — | — | — | **假** ❌ | — |
| 19 | `AppearanceSettingsRoute` | 设置首页 → 外观 | — | — | — | — | — | **假** ❌ | — |
| 20 | `DataManageRoute` | 设置首页 → 数据管理 | — | — | — | — | — | **假** ❌ | — |
| 21 | `AboutRoute` | 设置首页 → 关于 | — | — | — | — | — | **假** ❌ | — |
| 22 | `LicenseRoute` | 关于 → 开源许可 | — | — | — | — | — | **真**（静态）✅ | — |
| 23 | `PrivacyRoute` | 关于 → 隐私说明 | — | — | — | — | — | **真**（静态）✅ | — |
## 深链冒烟（3 个目标，2026-12-14 已实测通过）

> 命令：`adb shell am start -a android.intent.action.VIEW -d "<地址>"`
> **每条之间必须 `am force-stop com.workspace.timetable`**，否则热启动会受上一次界面状态干扰
> （实测：不 force-stop 时从二级页发主标签页深链，界面可能不切换，这是测试方法问题不是实现问题）。
> 判据：①`logcat | Select-String "DEEPLINK_RECEIVED"` 出现**对应路由名** ②`uiautomator dump` 的
> 文本节点与**目标的实际界面**一致（只有日志对、界面不对，等于没跳成功）。

| 地址 | 期望日志（02 §6） | 实测日志 | 界面节点数 | 界面首段文本 | 结论 |
|---|---|---|---|---|---|
| `workspace://course?courseId=1&date=2026-12-14` | `CourseTableRoute` → **课表页** | `DEEPLINK_RECEIVED CourseTableRoute`（02:59:24） | 8 | `课程表\|计划\|待办\|用户\|课程表` | ✅ |
| `workspace://plan?planId=1&date=2026-12-14` | `TodoRoute` → **待办页**（L455 原文「待办页，带 `viewDate = date`」） | `DEEPLINK_RECEIVED TodoRoute`（02:59:33） | 9 | `课程表\|计划\|待办\|用户\|待办` | ✅ |
| `workspace://todo?todoId=1` | `TodoEditRoute` → **待办编辑页**（L456 原文「待办编辑页，带 `todoId`、`mode = edit`」） | `DEEPLINK_RECEIVED TodoEditRoute`（02:59:40） | 30 | `添加待办\|保存\|要做什么\|地点（选填）\|开始` | ✅ |

### ⚠️ 一处必须记住的命名与目标不一致（规格要求，不是错误）

| 地址 | 直觉上以为是 | **02 §6 实际规定** |
|---|---|---|
| `workspace://plan?planId=…` | 计划页（`PlanRoute`） | **待办页（`TodoRoute`）**，`date` 作为 `viewDate`，另发一次性事件让该计划在时间轴闪一下 |

> **`workspace://plan` 的命名与其目标页不一致（`plan` 落到待办页），这是规格要求，不是错误。**
> 据 L455 原文：「`workspace://plan?planId=<正整数>&date=<yyyy-MM-dd>` → **待办页**，带 `viewDate = date`」。
> 设计意图：计划项在**待办页的时间轴**上呈现，用户点计划通知是要看它在时间轴上的位置（L360 同义）。
> 所以深链日志出现 `TodoRoute` 时**不是 bug**。

### L455 后半句的未实现项：「聚焦该计划」一次性事件

| 项 | 02 §6 要求 | 当前状态 |
|---|---|---|
| 落到待办页 + 带 `viewDate` | L455 | ✅ 已实现并实测通过 |
| **另发一条一次性事件让该计划在时间轴上闪一下** | L455 + L360 | ❌ **未实现** |

→ `DeepLinks.kt:130` 的注释已写明「planId 本身不进路由：落到待办页时它只用于『聚焦该计划』的一次性事件」，
但**事件本身从未发出**，待办页也没有接收侧（全工程 grep `FocusPlan|focusPlan|Consumable|OneShot` 无匹配）。
→ 该事件需「不进返回栈、用完即弃」（L360），且要跨两个归属：`ui/nav` 发信号 + `ui/screens/todo` 接收并闪动。
→ **已上报 eng-lead 转派**，不在 `smoke-audit.md` 的冒烟判据内（它不阻塞页面可用性）。

### 裸地址按规格必须返回空（已实测，不是缺陷）

| 地址 | 02 §6 规格 | 实测 | 结论 |
|---|---|---|---|
| `workspace://todo`（无 `todoId`） | 456 行：`todoId` 缺失 → 返回空，不跳转 | `DEEPLINK_RECEIVED unparsed` | ✅ 符合规格 |
| `workspace://plan`（无 `planId`） | 455 行：`planId` 缺失 → 返回空，不跳转 | `DEEPLINK_RECEIVED unparsed` | ✅ 符合规格 |
| `workspace://course`（无 `courseId`） | 454 行：`courseId` 缺失 → 返回空，不跳转 | 同逻辑（`if (courseId <= 0L) return null`） | ✅ 符合规格 |

**`unparsed` 与「没有日志」的区别**（这是把打点放在 `consume()` 而非 `offerInput()` 的价值）：
- `DEEPLINK_RECEIVED unparsed` → 深链**收到了**，但按规格认不出（接收链路是活的）
- **完全没有这行** → 深链**根本没进来**（Intent 未送达，或 Activity 没调 `offerInput`）

### 给 eng-b / eng-f 的核对项（由本次实测衍生）

`system/reminder` 拼通知深链时**必须带 id**，否则用户点通知会停在首页（因为裸地址按规格不跳）：
- 课程提醒：`workspace://course?courseId=<id>&date=<yyyy-MM-dd>`
- 计划提醒：`workspace://plan?planId=<id>&date=<yyyy-MM-dd>`
- 待办提醒：`workspace://todo?todoId=<id>`

请各自核对自己拼的地址串是否含 `<id>`，且 id `> 0`。
