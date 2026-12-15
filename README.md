# WorkSpace

> **当前版本：`v0.0.1-alpha`（versionCode `26121401`）· 可运行 alpha**
> 交付物：源码 `android/` + 可安装包 [`输出/WorkSpace-v0.0.1-alpha-26121401-debug.apk`](输出/WorkSpace-v0.0.1-alpha-26121401-debug.apk)（14.06 MB）
> 功能完备度与已知缺口见 [七、已知缺口](#七已知缺口)。

此工程由Deepseek建立，目前使用的版本是Deepseek v4.1 falsh
vibecoding记录：
  - 20261214-至今：Deepseek v4.1 falsh

一个用来管理**课程、日程与待办**的跨平台工具。计划覆盖 Web、Windows、Android、iOS、macOS、Linux。

本仓库当前处于 **Android 端首个内测版（v0.0.1-alpha）** 的开发阶段。

---

## 一、仓库结构

```
WorkSpace/
├─ android/              Android 客户端（当前开发重点，可直接用 Android Studio 打开）
│  ├─ app/               主模块（Compose + Room + Hilt）
│  ├─ gradle/            版本目录（libs.versions.toml）与 wrapper
│  ├─ build.gradle.kts   根构建脚本
│  ├─ settings.gradle.kts
│  ├─ gradlew / gradlew.bat
│  └─ local.properties   本地 SDK 路径（本机生成，不入库）
├─ docs/                 30 份需求文档（页面设计 / 交互逻辑 / 技术选型 / 数据模型等）
├─ 输出/                 交付产物
│  ├─ WorkSpace-v0.0.1-alpha-26121401-debug.apk   可直接安装的 debug 包（14.06 MB）
│  └─ 版本说明.md                                  版本 / commit / SHA256 / 可复现性 / 安装方法
├─ LICENSE               GNU AGPL-3.0
├─ README.md             本文件
└─ .gitignore
```

`输出/` 下的 APK 是**随源码一同入库**的（`.gitignore` 里有 `!输出/*.apk` 放行规则），
因为本版本按「源码 + 可安装包」一起交付。`版本说明.md` 记录了它的构建 commit 与
SHA256，可用于校验「这个包确实来自这份源码」。

后续新增平台时，在本仓库根下并列建立 `web/`、`windows/`、`ios/`、`macos/`、`linux/` 目录，各自独立成子项目。

---

## 二、Android 端概览

| 项 | 值 |
|---|---|
| 包名（applicationId） | `com.workspace.timetable` |
| 最低支持版本 | Android 8.0（API 26） |
| 目标 SDK | API 34 |
| 语言与 UI | Kotlin + Jetpack Compose（Material 3） |
| 本地存储 | Room |
| 依赖注入 | Hilt |
| 导航 | Navigation Compose |
| 构建 | Gradle + AGP |

### 功能范围

四个主标签页，共 23 个页面路由：

- **课程表** —— 周视图网格、横滑切周、缩放手势、课程详情浮层、课程编辑、课表设置、时间表管理、课程清单、节假日、课程导入
- **计划** —— 重复计划日程、五档频率规则、长期工程详情与进度
- **待办** —— 议程列表、当前事项卡、24 小时时间轴、待办编辑、提醒设置
- **用户** —— 头像与昵称、统计卡、设置首页、外观设置、数据管理、关于与许可

跨页面机制：提醒与通知调度、备份与恢复、CSV 导入导出。

---

## 三、构建与运行

### 环境要求

| 组件 | 版本 |
|---|---|
| JDK | 17 |
| Android SDK | API 34（含 Build-Tools 34.0.0） |
| Gradle | 由 `gradle/wrapper/gradle-wrapper.properties` 指定，无需单独安装 |
| Android Studio | Ladybug 或更新（支持 AGP 8.7+） |

### 方式一：Android Studio

1. 打开 Android Studio，选择 **Open**，指向本仓库的 `android/` 目录（不是仓库根目录）。
2. 等待 Gradle Sync 完成。首次会自动下载依赖。
3. 连接真机或启动模拟器，点击 Run。

### 方式二：命令行

**Windows（PowerShell）**

```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"   # 改成你的 JDK 17 路径
Set-Location android
.\gradlew.bat :app:assembleDebug
```

**macOS / Linux**

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 17)   # macOS
cd android
./gradlew :app:assembleDebug
```

产物位置：`android/app/build/outputs/apk/debug/app-debug.apk`

### 跑单元测试（**工程路径含中文时必须用脚本**）

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File "tools\check\run-tests.ps1"
```

**不要**直接 `.\gradlew.bat :app:testDebugUnitTest` —— 如果工程所在的路径里含中文（本仓库默认如此），
JVM 会**一个测试类都装载不到**，但 Gradle 仍会打印 `BUILD SUCCESSFUL`，看起来像是通过了。

原因：Gradle 把 test worker 的 classpath 写进一个 argfile（`@...`）并按 UTF-8 写入，
而 Windows 上的 JVM 读 argfile 时按系统 ANSI 代码页解码，中文目录名因此变成乱码。
`-Dsun.jnu.encoding=UTF-8` 对此**无效**（实测无效，不要试）。

`run-tests.ps1` 的做法：把工程目录临时 `subst` 成一个纯 ASCII 盘符，让 classpath 全 ASCII，
跑完自动 `subst /D`。它还会**强制打印实际执行的测试数**——执行数为 0 时直接退 `2`，
不会让你把「没跑」当成「通过」。

| 退出码 | 含义 |
|---|---|
| `0` | 全部通过，且确实执行了测试 |
| `1` | 有测试失败 |
| `2` | **一个测试都没执行**（装载失败，通常是没走本脚本） |
| `3` | 环境/定位失败（找不到 gradlew、无空闲盘符等） |

脚本参数：`-Tests *Core*` 只跑匹配的类、`-DriveLetter Y` 指定盘符。

### 当前测试规模与真实结果

| 项 | 值 |
|---|---|
| 测试类 | **9 个** |
| 用例数 | **70 个** |
| 通过情况 | **70 / 70，0 失败**（`executed=70 failures=0 errors=0 skipped=0`） |
| 验证时刻 | 2026-12-15 |
| 凭证 | `TEST-com.workspace.timetable.*.xml` × 9（`android/app/build/test-results/testDebugUnitTest/`） |

| # | 测试类 | 用例 |
|---|---|---|
| 1 | `AgendaRowKeyTest` | 6 |
| 2 | `AppDatabaseVersionTest` | 10 |
| 3 | `AppInfoVersionTest` | 9 |
| 4 | `CourseScopeAlignmentTest` | 6 |
| 5 | `CourseWeekFilterTest` | 5 |
| 6 | `EventBusTest` | 10 |
| 7 | `PlanOverrideGroupingTest` | 7 |
| 8 | `ThemeEvaluationTest` | 10 |
| 9 | `ThisWeekExceptionPlanTest` | 7 |

复现：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File "tools\check\run-tests.ps1"
```

> **不要**直接跑 `gradlew.bat :app:testDebugUnitTest` —— 会零执行却显示成功（原因见上一节）。

### 安装到设备

```bash
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

### local.properties

`android/local.properties` 保存本机 SDK 路径，**已被 .gitignore 排除**，需要本机生成：

```properties
sdk.dir=/path/to/Android/Sdk
```

用 Android Studio 打开时会自动生成，通常无需手动创建。

---

## 四、版本号规则

版本号形如 `v<大版本>.<小版本>.<测试序号>-<阶段>`：

| 位置 | 含义 |
|---|---|
| 第一个数 | 大版本 |
| 第二个数 | 小版本，**已发行** |
| 第三个数 | 测试版序号或开发半途版本 |
| 后缀 `alpha` | 内测 |
| 后缀 `beta` | 公测 |
| 无后缀 | 正式发行 |

示例：`v0.0.1-alpha` = 大版本 0、小版本 0、第 1 个内测版。

**版本号变更必须经过项目负责人审批，不得自行迭代。**

关于 `versionCode`：本工程使用**日期码**（形如 `26121401`）而非语义公式计算。原因是语义公式会让新版本号小于历史版本（例如 `0.0.1` 算出 101，而历史上的 `0.1.89` 是 18901），导致 Android 系统以 `VERSION_DOWNGRADE` 拒绝覆盖安装。日期码保证单调递增，任何新包都能覆盖安装。

---

## 五、开发约定

- 提交粒度：**每完成一个可编译的小目标提交一次**，提交信息写清本次做了什么。
- 提交前必须保证 `assembleDebug` 通过，不提交编译不过的代码。
- 提交信息格式：

```
<范围>: <一句话做了什么>

- 具体改动
- 具体改动

验证: <执行的命令> -> <结果>
```

- 不提交构建产物、IDE 配置与本机路径文件。
- 不使用 `git push --force`。

---

## 六、自检与验证

本工程把「架构约束」和「交付标准」写成了**会失败的检查脚本**，而不是写在文档里靠自觉。
检查脚本由开发方维护、随源码迭代，覆盖分层架构、依赖注入、数据库外键、假数据、
深链、删除语义、构建守卫、单元测试等维度。

### 已验证项

下表每一项都有可复核的证据（命令输出 / 日志 / APK 元数据），不是自我声明：

| 项 | 证据 |
|---|---|
| **打包链完整** | `:app:packageDebug` 与 `:app:assembleDebug` 真执行，`BUILD SUCCESSFUL in 1m 35s`（2026-12-14 12:02），产物 `输出/WorkSpace-v0.0.1-alpha-26121401-debug.apk` = 14.06 MB |
| **构建可复现** | 该 APK 由 commit `776a2cc` 在「`git status --porcelain` 为空」的工作区状态构建；SHA256 与构建 commit 记在 [`输出/版本说明.md`](输出/版本说明.md) |
| 冷启动无崩溃 | `adb logcat -d -b crash` 为空，且 5 条启动日志齐全：`HILT_OK` / `WM_INIT_OK` / `MAINTENANCE_SCHEDULED` / `DB_OPENED v8` / `FK_ENABLED` |
| 生产假数据 = 0 | 「生产装配」段（函数默认参数 / delegate / elvis 兜底 / `IS_FAKE`）为 **0 处**；其余命中的是 `@Preview` 与单测的显式传参，属规范要求 |
| 深链 3 目标 | `workspace://course` / `workspace://plan` / `workspace://todo` 三条合法地址均正确跳转（`DEEPLINK_RECEIVED <Route>` + 界面文本双重确认）；无参数裸地址返回 `unparsed`，符合 02 §6 |
| 23 个路由全部接真实页面 | 无占位骨架页残留 |
| 数据库 | 14 张业务表、schema v8、外键约束在运行期生效 |

> **说明**：单元测试的规模与结果见上文「当前测试规模与真实结果」一节
> （9 个测试类 / 70 个用例 / 70 通过 / 2026-12-15）。
> 该结论**有条件**：必须在纯 ASCII 路径下运行（用 `tools\check\run-tests.ps1`），
> 中文路径会让 test worker 的 classpath 解析失败**且不报错**。
> 请在本地按上述命令复跑后采信；`build/` 不入库，凭证 XML 不随仓库提供。

### 已知的「非零退出」有两种，含义不同

如果你自行运行检查脚本，看到非零退出码时请先区分：

| 退出码 | 含义 | 处置 |
|---|---|---|
| `0` | 通过 | — |
| `1` | **确实发现问题**，需要修 | 修代码或修规格 |
| `2` | 环境不成立（缺 SDK / 缺设备 / 路径不对） | 补环境后重跑 |
| `3` / `4` | 前置条件不满足（找不到源码包、仓库根探测失败等） | 检查 `-RepoRoot` 参数 |

另有少数检查属于「**规格留白已裁定**」：即规格本身自相矛盾或明确保留，已由项目负责人
裁定「不改代码」，这类检查会以非零退出但**不算缺陷**。相关依据见 `docs/` 下对应文档。

---

## 七、已知缺口

**本版本是可运行的 alpha，不是功能完备版。** 以下缺口如实申报，避免把「未实现」误判成 bug。

### 数据实现态（四档）

| 档 | 含义 | 涉及范围 |
|---|---|---|
| ① **真数据 + 完整读写** | 可用 | 课表页 / 待办簇 / 计划簇 / 用户与系统簇 / 静态文案页 |
| ② **真数据 + 空骨架** | 显示真实空态，但**已有数据不会显示** | 课程清单 / 节假日 / 导入 / 学校列表 |
| ③ **已下线 Fake（保留供 `@Preview` 与单测）** | 生产零引用 | 课表簇与计划簇的若干 Fake 类 |
| ④ **生产假数据** | **0 处** | — |

> **「生产假数据 = 0」只说明第 ④ 档为空，不等于所有页面都能用。**
> 第 ② 档的页面能打开、能显示空态，但库里已存在的数据不会呈现。

### 功能缺口

| 缺口 | 依据 / 影响 |
|---|---|
| 头像裁切链路未实现 | 40 §5.2 第 3 步要求；当前只能选图，不能裁切 |
| 课程块拖拽未实现 | 仅完成手势仲裁分支；长按 400ms → 拖拽 → 选落点 → 落地/回弹未做 |
| 课表底部留白 120dp 未实现 | 10 号文档要求「拖拽时」才有，依赖拖拽功能 |
| 「仅本周删除」不落库 | 缺「某周取消」数据列，代码已标 TODO |
| 计划提醒的「聚焦该计划」一次性事件未实现 | 02 §6 要求点计划通知后待办页时间轴对应事件块闪一下；当前能正确落到待办页并带视图日期，但**不闪**。属视觉增强，不影响通知回流本身 |
| 触发流程 `posted` 语义 | 规格自身两处表述矛盾，已裁定不改代码 |

### 文档既定行为（**不是缺陷**）

- **课程名可折行**（如「大学物/理」）：10 §3.1 规定「允许换行，不加『…』截断符」。
- **教室行窄列只显示 3~4 字**（如「理科」被切）：10 §3.1 规定「9sp / 行高 12sp，单行、超出直接裁切」。
  完整地点可在课程详情浮层查看。

---

## 八、许可证

本项目采用 **GNU Affero General Public License v3.0**，详见 [LICENSE](LICENSE)。

AGPL-3.0 要求：分发本软件或其修改版本时，必须以相同许可证公开完整源代码；若作为网络服务提供，也须向使用者提供源代码。
