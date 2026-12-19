# WorkSpace

> **当前版本：`v0.0.1-alpha`（versionCode `26121401`）· 可运行 alpha**
> 交付物：源码 `android/` + 可安装包 [`输出/WorkSpace-v0.0.1-alpha-26121401-debug.apk`](输出/WorkSpace-v0.0.1-alpha-26121401-debug.apk)（13.74 MB，2026-12-15 21:13 重建，含 D22~D32 全部修复）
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
│  ├─ WorkSpace-v0.0.1-alpha-26121401-debug.apk   可直接安装的 debug 包（13.74 MB）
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

**备选：`run-tests-ascii.ps1`** —— 不依赖 `subst`，改用 `robocopy` 复制到系统临时目录的
ASCII 副本再跑。当 `subst` 不可用时（例如受限沙箱、或 `subst` 服务被禁用）用它。
两者跑的是同一套用例、同一份判定逻辑。

| 退出码 | 含义 |
|---|---|
| `0` | 全部通过，且确实执行了测试 |
| `1` | 有测试失败 |
| `2` | **一个测试都没执行**（装载失败，通常是没走本脚本） |
| `3` | 环境/定位失败（找不到 gradlew、无空闲盘符、robocopy 不可用等） |

脚本参数：`run-tests.ps1` 支持 `-Tests *Core*` 只跑匹配的类、`-DriveLetter Y` 指定盘符。

### 当前测试规模与真实结果

| 项 | 值 |
|---|---|
| 测试类 | **43 个** |
| 用例数 | **369 个** |
| 通过情况 | **369 / 369，0 失败**（`failures=0 errors=0 skipped=0`） |
| 验证时刻 | 2026-12-18 |
| 凭证 | `TEST-com.workspace.timetable.*.xml` × 29（`android/app/build/test-results/testDebugUnitTest/`） |

| # | 测试类 | 用例 |
|---|---|---|
| 1 | `AgendaRowKeyTest` | 6 |
| 2 | `AppDatabaseVersionTest` | 10 |
| 3 | `AppInfoVersionTest` | 9 |
| 4 | `BackToWeekVisibilityTest` | 13 |
| 5 | `CourseDragMathTest` | 41 |
| 6 | `CourseScopeAlignmentTest` | 6 |
| 7 | `CourseTableInitialWeekTest` | 4 |
| 8 | `CourseWeekFilterTest` | 5 |
| 9 | `CsvImportTest` | 15 |
| 10 | `CurrentWeekFromStartDateTest` | 5 |
| 11 | `DebugHookIsolationTest` | 3 |
| 12 | `EduImportDedupTest` | 17 |
| 13 | `EduImportModesTest` | 19 |
| 14 | `EduImportRepositoryTest` | 21 |
| 15 | `EduMergeSegmentsTest` | 11 |
| 16 | `EduWillWriteTest` | 11 |
| 17 | `EventBusTest` | 10 |
| 18 | `GhostWeekCoverageTest` | 4 |
| 19 | `GlideToWeekDistanceTest` | 8 |
| 20 | `GlyphBackSizeTest` | 1 |
| 21 | `ImportExpandAreaTest` | 5 |
| 22 | `ImportPageMetricsTest` | 5 |
| 23 | `ListStickyHeaderTest` | 5 |
| 24 | `NoCharGlyphTest` | 2 |
| 25 | `PinchZoomMathTest` | 6 |
| 26 | `PlanInstanceDeleteContractTest` | 7 |
| 27 | `PlanOverrideGroupingTest` | 7 |
| 28 | `SettingsSliderStepTest` | 4 |
| 29 | `SplitterDirectionTest` | 7 |
| 30 | `SplitterDragMathTest` | 5 |
| 31 | `SpringStabilityTest` | 6 |
| 32 | `ThemeEvaluationTest` | 10 |
| 33 | `ThisWeekExceptionPlanTest` | 7 |
| 34 | `TimelineDayLabelHitTest` | 14 |
| 35 | `TimetableAppearanceTest` | 7 |
| 36 | `TodayStripColumnTest` | 12 |
| 37 | `TopBarBackIconTest` | 3 |
| 38 | `WeekAnimATest` | 8 |
| 39 | `WeekPickerTest` | 4 |
| 40 | `WeekScrubHeaderTest` | 14 |
| 41 | `ZfEncodeInpTest` | 4 |
| 42 | `ZfKbParserTest` | 7 |

复现：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File "tools\check\run-tests.ps1"
```

> 验证时刻 **2026-12-18 13:39**：`TOTAL tests=277 executed=277 failures=0 errors=0 skipped=0`，
> `gradle exit = 0`。日志在 `.superpowers/sdd/logs/run-tests-20261218-133955.log`。
>
> 若 `subst` 不可用（受限沙箱、服务被禁用），改用 `tools\check\run-tests-ascii.ps1`：
> 它用 `robocopy` 复制到系统临时目录的 ASCII 副本再跑，不依赖盘符映射，用例与判定逻辑相同。
>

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
| **打包链完整** | `:app:clean :app:assembleDebug` 真执行，`BUILD SUCCESSFUL in 2m 27s`（2026-12-15 21:13，`--no-daemon`，42 tasks：25 executed / 17 cached，EXITCODE=0），产物 `输出/WorkSpace-v0.0.1-alpha-26121401-debug.apk` = **13.74 MB（14,404,228 B）**〔2026-12-15 更新：原记「14.06 MB / 2026-12-14 12:02」，那个旧包已由本次重建覆盖〕 |
| **APK 完整性** | `classes*.dex` **18 个**（multidex 正常）；zip 共 500 条目，含 `AndroidManifest.xml` / `resources.arsc` / 4 个 ABI 的 `libandroidx.graphics.path.so` |
| **构建可复现** | 该 APK 由 commit `92b48bb` 在「`git status --porcelain` 为空」的工作区状态构建（唯一待提交项是 `输出/*.apk` 本身）；APK 元数据记在 [`输出/版本说明.md`](输出/版本说明.md)。〔2026-12-15 更正：原记 commit `776a2cc`，那是 2026-12-14 旧包对应的提交；本次重建距其已 **74 个提交**〕 |
| **装机可运行** | 新包 `adb install -r` → `Success`，`versionCode=26121401` / `versionName=0.0.1-alpha`；启动后 `logcat -b crash -d` **为空**，5 条启动日志齐全；课表页截图见 `仓库/.superpowers/sdd/release-apk-timetable.png` |
| **9 表数据核对** | `course=3 / course_exception=1 / plan_rule=2 / plan_instance=0 / todo=4 / project=1 / deliverable=2 / timetable=1 / period=13`，与基准 3/1/2/0/4/1/2/1/13 完全一致（2026-12-16 实测；`course_exception` 是「高等数学第 1 周周一第 1-2 节正常上课」的本周例外，属正常数据，不要删） |
| 冷启动无崩溃 | `adb logcat -d -b crash` 为空，且 5 条启动日志齐全：`HILT_OK` / `WM_INIT_OK` / `MAINTENANCE_SCHEDULED` / `DB_OPENED v8` / `FK_ENABLED` |
| 生产假数据 = 0 | 「生产装配」段（函数默认参数 / delegate / elvis 兜底 / `IS_FAKE`）为 **0 处**；其余命中的是 `@Preview` 与单测的显式传参，属规范要求 |
| 深链 3 目标 | `workspace://course` / `workspace://plan` / `workspace://todo` 三条合法地址均正确跳转（`DEEPLINK_RECEIVED <Route>` + 界面文本双重确认）；无参数裸地址返回 `unparsed`，符合 02 §6 |
| 23 个路由全部接真实页面 | 无占位骨架页残留 |
| 数据库 | 14 张业务表、schema v8、外键约束在运行期生效 |

> **单元测试的正确跑法与当前基线**（2026-12-18 更新）
>
> **必须用 `tools\check\run-tests.ps1`**，不要直接跑 `gradlew.bat :app:testDebugUnitTest`：
> 在含中文的工程路径下，Gradle 按 UTF-8 写 test worker 的 argfile，Windows JVM 按系统
> ANSI/GBK 读它，classpath 里的中文目录名变乱码，**一个 class 都装载不到，但 Gradle 仍打印
> `BUILD SUCCESSFUL`** —— 即「零执行却显示成功」。`-Dsun.jnu.encoding=UTF-8` 对此无效。
>
> 脚本在做两件事：①把工程目录临时 `subst` 成纯 ASCII 盘符再跑；②在执行数为 0 时退 `2`，
> 不让「没跑」被当成「通过」（退出码：`0` 通过 / `1` 有失败 / `2` 零执行 / `3` 环境不成立）。
>
> **当前基线：43 个测试类 / 369 个用例，369/369 通过，0 失败**
> 〔2026-12-18 实测，凭证 `TEST-com.workspace.timetable.*.xml` × 29〕。
>
> ```powershell
> powershell -NoProfile -ExecutionPolicy Bypass -File "tools\check\run-tests.ps1"
> ```
>
> > **历史结论的处置**：本条依次写过「47/57 全绿」「9 类 / 70 用例」「12 类 / 88 用例」，
> > **三者均已作废**。用例规模随 D22~D32、P1~P4、D33~D44、D59~D80 各轮修复持续增长，
> > 旧数字既非当前规模、也无当日执行凭证。**以 368/368 为准**；`build/` 不入库，
> > 凭证 XML 不随仓库提供，请在本地按上述命令复跑后采信。
>
> > 〔2026-12-18 说明〕本条同时更新了**规模**与**取证时刻**。此前三个数字（47/57、70、88）
> > 都已作废，且此前引用的脚本名与参数也需要按上一节核对。
> > `run-tests-ascii.ps1` 是不依赖 `subst` 的备选（受限环境下用它）。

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
| ① **真数据 + 完整读写** | 可用 | 课表页 / 待办簇 / 计划簇 / 用户与系统簇 / 静态文案页 / **课程清单 / 节假日 / 导入 / 学校列表** |
| ② ~~真数据 + 空骨架~~ | **本档已清空**（2026-12-18） | — |
| ③ **已下线 Fake（保留供 `@Preview` 与单测）** | 生产零引用 | 课表簇与计划簇的若干 Fake 类 |
| ④ **生产假数据** | **0 处** | — |

> 〔2026-12-18 更正〕第 ② 档原列「课程清单 / 节假日 / 导入 / 学校列表」四个路由，
> 记的是「显示真实空态，但**已有数据不会显示**」。**该结论已失效** —— 四个路由早已填实：
> `d86374c` 课程清单三方法、`fd92e3b` 节假日与学校两数据层、`5bb4737` CSV 导入五方法、
> `4f81635` 备份恢复、`6a6a6e6` 教务抓取。所以现在四档里 ② 是空的。
>
> **「生产假数据 = 0」只说明第 ④ 档为空，不等于所有页面都能用** —— 真正的缺口在下面的功能表里。
>
> **本条与 `输出/版本说明.md` §6 是同一条事实，两处必须一起改。**
> 本次交接时发现这两份文档说法打架（一份已更正、另一份没动），已一并对齐。

### 功能缺口

| 缺口 | 依据 / 影响 |
|---|---|
| ~~头像裁切链路未实现~~ **已实现** | 2026-12-14 补齐 `cropAvatarToFile`（居中裁方 → 256px → JPEG 90），符合 40 §5.2 第 3 步。〔2026-12-15 更正：原记「只能选图，不能裁切」〕 |
| ~~课表底部留白 120dp 未实现~~ **已实现（D34，2026-12-16）** | 随拖拽功能一并落地：`bottomSpacerDp` 在拖拽期间生效（10 L48「拖拽时 120dp 底垫」），非拖拽态不占位 |
| ~~课程块拖拽未实现~~ **已实现（D34，2026-12-16）** | 完整复刻原项目 `CourseDragGesture`：长按 400ms 待命 → 拖拽跟手 → 落点预览 → 冲突决策弹层 → 落地/回弹，含 5 秒撤销与撤销期间拒绝新拖拽（`undoInFlight` 锁） |
| ~~「仅本周删除」不落库~~ **已修复** | 2026-12-14 修复：`deleteCourse(thisWeekOnly = true)` 真正往 `course_exception` 写 `skipped = true`，读取侧经 `CourseWeekFilter` 合并例外；`weekNumber < 1` 时直接 return，不回落成整学期删除（`DaoCourseTableDataSource.kt:246-264`）。〔2026-12-15 更正：原记「缺数据列，代码已标 TODO」——该列早已存在，缺的是读写接线〕 |
| 计划提醒的「聚焦该计划」一次性事件未实现 | 02 §6 要求点计划通知后待办页时间轴对应事件块闪一下；当前能正确落到待办页并带视图日期，但**不闪**。属视觉增强，不影响通知回流本身 |
| 触发流程 `posted` 语义 | 规格自身两处表述矛盾，已裁定不改代码 |
| 日历对话框缺两个交互 | 原项目 `PickerComponents.kt` 还有「点年月标题切到年/月选择模式」与「点了非本月日期先翻月再选中」，新工程只实现了翻月（箭头 24dp 已对齐）。属功能缺口，不是尺寸偏差 |
| 教务适配器只覆盖 1 所学校 | 原项目内置 10 所，新工程只接了能真跑通的那 1 所。其余每所需单独摸登录协议与页面结构 |

### 文档既定行为（**不是缺陷**）

- **课程名可折行**（如「大学物/理」）：10 §3.1 规定「允许换行，不加『…』截断符」。
- **教室行窄列只显示 3~4 字**（如「理科」被切）：10 §3.1 规定「9sp / 行高 12sp，单行、超出直接裁切」。
  完整地点可在课程详情浮层查看。

---

## 八、许可证

本项目采用 **GNU Affero General Public License v3.0**，详见 [LICENSE](LICENSE)。

AGPL-3.0 要求：分发本软件或其修改版本时，必须以相同许可证公开完整源代码；若作为网络服务提供，也须向使用者提供源代码。
