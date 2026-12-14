# 占位页清单（placeholder-audit）

> 归属：`ui/nav/` 的 owner **eng-g-nav** 维护。
> 替换动作只发生在 `ui/nav/ScreenBindings.kt` 一处（**别的成员不许改该文件**）。
>
> ⚠️ **本表由机器对账**：`临时\检查\placeholder-check.ps1` 会解析 `ScreenBindings.kt`
> 的实际绑定，与本表的逐条勾选与计数表比对，**不一致即 `exit 1`**。
> 手改本表后必须重跑该脚本，否则验收会红。

## 计数

| 项 | 数 |
|---|---|
| 路由总数 | 23 |
| 其中主标签页 | 4 |
| 其中二级页 | 19 |
| **已接真实页面** | **23** |
| **仍是占位页** | **0** |

## 逐条清单

图例：`[x]` = 已接线真实页面｜`[ ]` = 占位中（待替换）
「页面文件」列：`有` = 成员已交付该 composable 文件（只是没接线）｜`无` = 页面确实还没写

### 主标签页（4）

| 勾选 | 路由 | 中文页名 | 归属 | 页面文件 | 真实 composable | 文档 |
|---|---|---|---|---|---|---|
| [x] | `CourseTableRoute` | 课表页 | eng-d1 | 有 | `CourseTableScreen` | 10 / 11 / 12 |
| [x] | `PlanRoute` | 计划页 | eng-e | 有 | `PlanScreen` | 20 |
| [x] | `TodoRoute` | 待办页 | eng-f | 有 | `TodoRouteEntry` | 30 |
| [x] | `ProfileRoute` | 用户页 | eng-h | 有 | `ProfileScreen` | 40 |

### 二级页（19）

| 勾选 | 路由 | 中文页名 | 归属 | 页面文件 | 真实 composable | 文档 |
|---|---|---|---|---|---|---|
| [x] | `CourseEditRoute` | 课程编辑页 | eng-d2 | 有 | `CourseEditScreen` | 13 |
| [x] | `ImportRoute` | 导入页 | eng-d2 | 有 | `ImportScreen` | 17 |
| [x] | `CourseSettingsRoute` | 课表设置页 | eng-d2 | 有 | `CourseSettingsScreen` | 14 |
| [x] | `CourseListRoute` | 课程清单页 | eng-d2 | 有 | `CourseListScreen` | 16（一） |
| [x] | `HolidayListRoute` | 节假日列表页 | eng-d2 | 有 | `HolidayListScreen` | 16（二） |
| [x] | `TimetableListRoute` | 时间表列表页 | eng-d2 | 有 | `TimetableListScreen` | 15（一） |
| [x] | `TimetableEditRoute` | 时间表编辑页 | eng-d2 | 有 | `TimetableEditScreen` | 15（二） |
| [x] | `EduSchoolListRoute` | 学校列表页 | eng-d2 | 有 | `EduSchoolListScreen` | 17（学校列表） |
| [x] | `PlanEditRoute` | 计划编辑页 | eng-e | 有 | `PlanEditScreen` | 21 |
| [x] | `PlanSettingsRoute` | 计划设置页 | eng-e | 有 | `PlanSettingsScreen` | 22 |
| [x] | `ProjectListRoute` | 工程详情页 | eng-e | 有 | `ProjectDetailScreen` | 23 |
| [x] | `TodoEditRoute` | 待办编辑页 | eng-f | 有 | `TodoEditRouteEntry` | 31 |
| [x] | `TodoSettingsRoute` | 待办设置页 | eng-f | 有 | `TodoSettingsRouteEntry` | 32 |
| [x] | `SettingsHomeRoute` | 设置首页 | eng-h | 有 | `SettingsHomeScreen` | 41 |
| [x] | `AppearanceSettingsRoute` | 外观设置页 | eng-h | 有 | `AppearanceSettingsScreen` | 42 |
| [x] | `DataManageRoute` | 数据管理页 | eng-h | 有 | `DataManageScreen` | 43 |
| [x] | `AboutRoute` | 关于页 | eng-h | 有 | `AboutScreen` | 44（一） |
| [x] | `LicenseRoute` | 开源许可页 | eng-h | 有 | `LicenseScreen` | 44（二） |
| [x] | `PrivacyRoute` | 隐私说明页 | eng-h | 有 | `PrivacyScreen` | 44（三） |

## 已接线明细（23 条）

| 路由 | 接线方式 | 路由参数消费情况 |
|---|---|---|
| `CourseTableRoute` | `CourseTableScreen(courseId, weekNumber, onNavigate, resetSignal = reselect.count)` | `courseId > 0` 定位并高亮该课、0 = 不定位；`weekNumber > 0` 跳到该周、0 = 用当前周 |
| `CourseEditRoute` | `CourseEditScreen(timetableId, courseId, mode, sourceCourseId, from, scope, weekOfContext, onNavigate, onClose)` | **7 个参数全传**；`from` 页面侧不读（13 §1.1）；编辑态由 `courseId > 0` 决定 |
| `CourseSettingsRoute` | `CourseSettingsScreen(scheduleId, anchor, onNavigate, onClose)` | `anchor` 是少数**有真实消费点**的参数（`appearance` 滚到外观卡） |
| `CourseListRoute` | `CourseListScreen(weekDay, onNavigate, onClose)` | `weekDay` 1~7 初始筛选，0 = 不筛 |
| `HolidayListRoute` | `HolidayListScreen(year, onNavigate, onClose)` | `year` 声明保留但不消费（01 §3.1、00 §8） |
| `TimetableListRoute` | `TimetableListScreen(timetableId, onNavigate, onClose)` | `timetableId > 0` 选中该行；0 自动落到当前在用行 |
| `TimetableEditRoute` | `TimetableEditScreen(timetableId, mode, name, onNavigate, onClose)` | `mode = edit` 才加载已有数据；`name` 只在 create 有意义 |
| `ImportRoute` | `ImportScreen(defaultSource, returnTo, onNavigate, onClose)` | 两个参数均**声明保留但不消费**，恒停在五来源收起态 |
| `EduSchoolListRoute` | `EduSchoolListScreen(from, onNavigate, onClose)` | `from` **真实消费**：`import` 选校 / `manage` 管理；非法值落回 `import` |
| `ProfileRoute` | `ProfileScreen(onNavigate, scrollToTopSignal = reselect.count)` | 无参；回顶信号接计数器 |
| `PlanRoute` | `PlanScreen(scrollResetSignal = reselect.count, onNavigate)` | `filter` 不消费（01 §3.1） |
| `PlanEditRoute` | `PlanEditScreen(planId, mode, occurrenceDate, anchorDate, ownerProjectId, onClose)` | `mode`/`anchorDate` 收下即弃；编辑态由 `planId > 0` 决定 |
| `PlanSettingsRoute` | `PlanSettingsScreen(onBack)` | `from` 读了不消费 |
| `ProjectListRoute` | `ProjectDetailScreen(projectId, onBack, onNavigate)` | `mode` 不消费；`projectId = 0` 进空态 |
| `TodoRoute` | `TodoRouteEntry(viewDate, onNavigate, resetSignal = reselect.count)` | `viewDate` 空串 = 沿用会话记忆或今天（三层来源第一层） |
| `TodoEditRoute` | `TodoEditRouteEntry(todoId, mode, defaultDate, ownerProjectId, onExit)` | **4 个参数全传**；编辑态以 `todoId > 0` 为准（02 §7.2） |
| `TodoSettingsRoute` | `TodoSettingsRouteEntry(onBack)` | `from` 声明保留但不消费；入口刻意不接收 |
| `SettingsHomeRoute` | `SettingsHomeScreen(onNavigate, onBack)` | `group` 不消费 |
| `AppearanceSettingsRoute` | `AppearanceSettingsScreen(onNavigate, onBack)` | `from` 不消费 |
| `DataManageRoute` | `DataManageScreen(onNavigate, onBack)` | `tab` 不消费 |
| `AboutRoute` | `AboutScreen(onNavigate, onBack)` | 无参 |
| `LicenseRoute` | `LicenseScreen(onBack)` | 无参 |
| `PrivacyRoute` | `PrivacyScreen(onBack)` | 无参 |

## 剩余占位

**无。23 个路由全部接线真实页面，`PlaceholderPage.kt` 与 `PlaceholderScreens.kt` 已删除。**

验证方式：`临时\检查\placeholder-check.ps1` 必须输出 `real=23 placeholder=0` 且 `EXIT=0`。

## 其它必须清零的临时项

| 勾选 | 项 | 位置 | 说明 | 归属 |
|---|---|---|---|---|
| [ ] | **主题接入点 TODO** | `ui/nav/WorkspaceApp.kt`（`// TODO 主题接入点`） | 交接约定：`MainActivity` 写 `setContent { WorkspaceTheme { WorkspaceApp() } }`。WorkspaceApp **不得自套主题**。未套主题时 `Tokens.Local` 默认取亮色，照常渲染。 | eng-a-core + eng-g-nav |
| [x] | **G4 开关接线** | `ui/nav/NavHostStateViewModel.kt` | 已接 `SettingsStore`：键 `ui.navTabs.course` / `ui.navTabs.plan` / `ui.navTabs.todo`（默认 true）；用户页恒开不参与开关；`requestHideTab` 集中做「至少保留两个页签」下限校验 | eng-g-nav |
| [x] | **G4 角标接线** | `ui/nav/NavHostStateViewModel.kt` 的 `overdueTodoCount` | **已接通**：`todoRepository.observeOverdueCount(today)`，口径 `done=0` 且 `deletedAt IS NULL` 且 `ownerDate<=today`（03 §6.4）；`todayFlow + flatMapLatest` 实现 02 §2.6 的跨天重取；0 时 `NavBadge.label()` 返回空串完全不占位 | eng-g-nav |
| [x] | **占位文件删除** | `ui/nav/PlaceholderPage.kt`、`ui/nav/PlaceholderScreens.kt` | **已删除**（23/23 后整体删除，`ui/nav` 从 20 个文件降到 18 个） | eng-g-nav |

## 覆盖完整性自检（防静默失效）

| 勾选 | 项 | 位置 |
|---|---|---|
| [x] | `ALL_ROUTE_CLASSES` 必须列全 23 个路由类 | `ui/nav/NavDispatcher.kt` |
| [x] | `ROUTE_DISPATCH_COUNT == ALL_ROUTE_CLASSES.size`（启动期 `require` 断言） | 同上 |
| [x] | `ALL_ROUTE_CLASSES` 必须与 `RouteTable.all` 集合相等（启动期断言） | 同上 |
| [x] | `dispatchRoute` 的 `else` 分支在 `BuildConfig.DEBUG` 下 `error(...)` 抛错，release 静默返回 false | 同上 |
| [x] | `dispatchRoute` 的 `when` 分支数必须等于 23 | 同上，人工点数：19 二级页 + 4 主标签页 = 23 |

## 替换流程（每次一个）

1. 确认对方已交付：`glob`/`grep` 查文件与 composable 名。
2. `read` 目标页面的**函数签名**（参数名 / 类型 / 默认值 / 回调形态），确认与 `Route` 字段对得上。
3. 在 `ScreenBindings.kt` 里把 `PlaceholderXxxPage(onBack)` 换成真实 composable，
   保留 `entry.toRoute<XxxRoute>()` 取值，跳转出口传 `navController.routeDispatcher()`。
4. 本表对应行打 `[x]`，更新顶部计数。
5. **重跑** `临时\检查\placeholder-check.ps1`，`exit 0` 才算完。
6. 已替换的占位函数在 `PlaceholderScreens.kt` 里删除；23 个全清零后整体删除两个占位文件。
