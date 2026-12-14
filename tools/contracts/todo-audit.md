# TODO / 占位 审计（ui/nav）

> 归属：eng-g-nav。范围：`仓库/android/app/src/main/java/com/workspace/timetable/ui/nav/**`。
> 扫描关键词：`TODO(`、`TODO `、`FIXME`、`not implemented`、`占位`、`待实现`、`待 eng`。
> 最近核对：2026-12-14 10:18
>
> ⚠️ **本表由机器对账**：`临时\检查\todo-check.ps1` 会扫描 `ui/nav/**` 源码与
> `ScreenBindings.kt` 的占位调用，与本表比对，**不一致即 `exit 1`**。

## 一、必须清零的 TODO（代码级）

| 文件:行号 | 内容摘要 | 归属 | 说明 |
|---|---|---|---|
| `WorkspaceApp.kt:71` | `// TODO 主题接入点：由 MainActivity 在外层套 WorkspaceTheme（本函数不得自套）` | eng-a-core + eng-g-nav | 交接约定：`MainActivity` 写 `setContent { WorkspaceTheme { WorkspaceApp() } }`。WorkspaceApp 刻意不自套主题（否则两层）。未套主题时 `Tokens.Local` 默认取亮色令牌集，本函数照常渲染，不会空白或崩。**MainActivity 接线完成后勾掉。** |

**这是 `ui/nav` 下唯一的 `TODO` 注释。** 无 `FIXME`、无 `not implemented`。

## 二、占位页调用（`ScreenBindings.kt`，**0 处**）

**无。23 个路由全部接线真实页面。** 曾经的 23 处占位调用已随页面交付全部清零：

| 阶段 | 占位数 | commit |
|---|---|---|
| 骨架期 | 23 | `992cdd8` / `6b7f43e` |
| 用户与系统簇接线后 | 12 | `1acd735` |
| 课程簇接线后 | 7 | `fc17cf7` |
| 导入/学校/节假日接线后 | 4 | `b337f25` |
| 待办簇接线后 | 1 | `f7b6dab` |
| **课表页接线后** | **0** | 本次 |

## 三、占位页定义文件（**已整体删除**）

| 文件 | 状态 |
|---|---|
| `PlaceholderPage.kt` | **已删除** |
| `PlaceholderScreens.kt` | **已删除** |

`ui/nav` 从 20 个文件降到 18 个。`ScreenBindings.kt` 里已无任何 `Placeholder*Page` 引用。

## 四、KDoc 里出现的「占位」字样（**不是缺陷，是规格描述**）

命中分布在 `NavBadge.kt`、`NavHostState.kt`、`BottomBarScaffold.kt`，
全部是 `02 §2.6`「角标数量为 0 或缺省时**完全不占位**、不留白」这条规格的正常行文。
**验收时不应把它们当作遗留问题。**

## 五、`NavDispatcher` 覆盖完整性（防静默失效）

| 项 | 状态 |
|---|---|
| `ALL_ROUTE_CLASSES` 列全 23 个路由类 | ✅ 已写 |
| `ROUTE_DISPATCH_COUNT = 23` 且启动期 `require` 断言 | ✅ 已写 |
| 断言 `ALL_ROUTE_CLASSES.toSet() == RouteTable.all.toSet()` | ✅ 已写 |
| `else` 分支在 `BuildConfig.DEBUG` 下 `error(...)`，release 静默返回 `false` | ✅ 已写 |
| `dispatchRoute` 的 `when` 分支数 == 23 | ✅ 人工点数：19 二级页 + 4 主标签页 = 23 |

## 六、明确不在本文件范围

- `ui/tokens/**`、`ui/common/**` 的 TODO 归 eng-c-design（另出一份）
- `ui/screens/**` 的 TODO 归各页面 owner
- `data/**`、`core/**`、`di/**`、`system/**` 归 eng-a-core / eng-b
