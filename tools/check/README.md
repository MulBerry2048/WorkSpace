# 架构约束静态检查

> 归属：`eng-lead/eng-b-domain`（B1 交付的配套固化件）
> 依据：总组长要求「架构约束如果不写成会失败的检查，就只是文档里的一句话，三天后就会被下一个成员破坏」
> 位置：`临时/检查/arch-check.ps1`（会话内可重复执行；归档随 `临时/` 删除）

## 三条断言

| # | 断言 | 失败含义 |
|---|---|---|
| A | `ui/` 下任何 `.kt` 都不得 import `data.db.dao` 或 `AppDatabase` | UI 绕过 Repository 直接操作 DAO，事务与口径会失控 |
| B | `domain/` 下**除 `repository/impl/` 之外**的任何 `.kt` 都不得 import `data.db.dao` 或 `AppDatabase` | domain 纯逻辑失去「可脱离 Android 独立断言」的能力，且侵入 data 层 |
| C | 7 个 Repository 接口与实现一一配对（`<名>` ↔ `<名>Impl`），且实现确实 `: <接口>` | 接口改了实现没跟上，或实现漏写接口导致 Dagger 绑定失败 |

## 为什么放在 `临时/` 而不是 `android/config/`

`android/config/` 属 eng-a-core 的路径范围，我无权写入。若确认要长期保留，请 eng-a-core 迁入 `android/config/`，本脚本无需改动（路径参数化）。

## 用法

```powershell
& "临时\检查\arch-check.ps1"
# 退出码 0 = 三条全绿；1 = 至少一条失败
```

## 三条断言的判定口径（重要）

| # | 断言 | 失败含义 |
|---|---|---|
| A | `ui/` 下任何 `.kt` 都不得 import `data.db.dao` 或 `AppDatabase` | UI 绕过 Repository 直接操作 DAO，事务与口径会失控 |
| B | `domain/` 下**除 `repository/impl/` 之外**的任何 `.kt` 都不得 import `data.db.dao` 或 `AppDatabase` | domain 纯逻辑失去「可脱离 Android 独立断言」的能力，且侵入 data 层 |
| C | 7 个 Repository 接口与实现一一配对（`<名>` ↔ `<名>Impl`），且实现确实 `: <接口>` | 接口改了实现没跟上，或实现漏写接口导致 Dagger 绑定失败 |
| **D** | **同一文件内 `var xxx by mutableStateOf` 与 `fun setXxx(` 不得同名** | **JVM 签名冲突（`Platform declaration clash`），编译期直接失败** |

### 断言 D 的由来（真实事故，不是假想）

`ui/screens/timetable/state/CourseTableState.kt` 曾一次冒出 **6 条**同一个根因的错误：

```
Platform declaration clash: ... setSemesterWeeks(I)V / setWeekStartDay(I)V / setSemesterAnchor(LocalDate;)V
```

根因：`var foo by mutableStateOf(...)` 的属性 **private setter 在 JVM 层同样占用 `setFoo(...)` 签名**，
再手写一个 `fun setFoo(...)` 就撞签名。**23 个页面里再有人写一次就再崩一次**，所以写成会失败的检查。

**修法**：把手写函数改名为 `apply<PascalName>(...)`（语义更准：带校验/归一化的写入，不是裸 setter）。

**关键实现细节（踩过一次坑）**：必须先**剥掉注释**再匹配，否则 KDoc 里写的
「不要写 `fun setSemesterXxx`」这类反面说明会被当成真代码误报。
`eng-d1` 修完后注释里仍保留 `setSemesterAnchor` 作为说明，第一版脚本因此误报 2 处。

### 断言 D 做过反向验证

造一个故意违规的文件（`var semesterWeeks` + `fun setSemesterWeeks` + 注释里提到 `setSemesterWeeks`），
实测输出：
```
失败：1 处冲突
  ui/screens/BadState.kt : var semesterWeeks by mutableStateOf 与 fun setSemesterWeeks( 同名（JVM 签名冲突）
```
—— 抓到真违规 1 处，**注释里那处没有误报**。这证明检查是有效的，不是「永远返回通过」的假检查。

## 2026-12-14 10:40 现状：四条断言首次全绿

```
=== 断言 A：ui/ 不得 import data.db.dao 或 AppDatabase ===      通过：0 处违规
=== 断言 B：domain/（除 repository/impl/）不得 import 同上 ===   通过：0 处违规
=== 断言 C：Repository 接口与实现一一配对 ===                    通过：7 对
=== 断言 D：var by mutableStateOf 与 fun setXxx 不得同名 ===     通过：0 处冲突
架构断言：A/B/C/D 全部通过 ✓  ／ ARCH_EXIT=0
```

---

# build-guard.ps1 —— **以后所有人跑构建都走它，不再直接敲 gradlew**

> 依据：总组长 10:14 实测 `free 0.85GB`（红线 1.5GB）、`java 5 个共 2356MB`。
> 后果不是「慢一点」，而是：Gradle 构建时间成倍增加、模拟器变卡导致装机验证不可靠、
> **最坏：某次 `assembleDebug` 因 OOM 失败，产生损坏的 APK 或损坏的增量缓存，污染最后交付物**。
> 工程已 218 文件 / 57854 行，**内存管理不再是辅助问题，而是主问题**。

## 用法

```powershell
# 默认：编译（最常用）
powershell -NoProfile -ExecutionPolicy Bypass -File "tools\check\build-guard.ps1"

# 打 APK
powershell -NoProfile -ExecutionPolicy Bypass -File "tools\check\build-guard.ps1" -Task ":app:assembleDebug"

# 指定 owner（决定日志文件名与 errors-<owner>.log 的前缀）
powershell -NoProfile -ExecutionPolicy Bypass -File "tools\check\build-guard.ps1" -Owner b

# 临时放宽内存红线（不推荐；只在确认系统空闲时用）
powershell -NoProfile -ExecutionPolicy Bypass -File "tools\check\build-guard.ps1" -MinFreeGb 1.2
```

> ⚠️ **不要**用 `build-guard.ps1 -Task ":app:testDebugUnitTest"` 跑单元测试。
> 它只是转调 Gradle，不处理「中文路径下 classpath 乱码」这个坑——
> 结果会是**零执行**却报 `BUILD SUCCESSFUL`。
> 跑单测请用专用脚本：
>
> ```powershell
> powershell -NoProfile -ExecutionPolicy Bypass -File "tools\check\run-tests.ps1"
> ```
>
> 它有退出码 `2 = 一个测试都没执行` 的防护，并强制打印实际执行数。
> 关于这个坑的完整说明见 `tools/check/run-tests.ps1` 文件头注释。

## exit code 含义（**必须按此判断，不要看终端最后一行**）

| 码 | 含义 | 接下来该做什么 |
|---|---|---|
| **0** | 构建成功 | 可以提交 |
| **1** | 构建失败（编译 / KSP / 测试） | 看 `临时\构建日志\errors-<owner>-<时间戳>.log`，找自己的 owner 文件 |
| **2** | **构建锁被占**（有人正在构建） | **立即去做别的事**（写代码 / 读文档），几十秒后再试。锁文件内容会打印出「谁在跑什么」 |
| **3** | **内存不足**（低于红线 1.8GB） | **不要去排队等**。先去写代码，等内存回落再跑 |
| **4** | 环境错误（找不到 gradlew / 日志目录不可写） | 检查 `-RepoRoot` 参数与目录权限 |

## 两条「为什么」（**不要试图改成别的做法**）

### 为什么构建锁是**全局单锁**，而提交锁是**每人一把**

Gradle 会**真并发写同一个 `build/` 目录与 KSP 输出目录**。两人同时跑必然出现：

```
java.nio.file.FileAlreadyExistsException: ...generated\ksp\debug\java\...\TimetableDao_Impl.java
java.io.StreamCorruptedException: unexpected EOF in middle of data block
```

（eng-c-design 实测三次。其中 `StreamCorruptedException` 会留下**半截 KSP 缓存**，
后续所有构建全部失败，只能手动删 `build/` 下的 ksp 目录才能恢复。）

而 git 提交是**短窗口操作**，只要用「精确 `git add` + `git restore --staged` 越界文件」模板，
就不会互相污染，因此提交锁按人分（`临时/提交锁/<成员>.lock`），**允许并行排队**。

### 为什么内存不足是 `exit 3` 而不是排队等

总组长原话：**「排队的人会一直占着代理上下文，而放弃的人可以先去写代码。」**

排队等待还会造成「所有人都在等同一个锁」的活锁，实际吞吐更低。
所以脚本设计成**快速失败**：立刻退出、立刻释放锁、立刻让代理去做不需要内存的事。

## 跑完会产出什么

1. **控制台摘要**：`BUILD SUCCESSFUL/FAILED` + 耗时 + 错误总数 + KSP 错误数
2. **按文件统计**（降序）：哪个文件有几条错误
3. **按 owner 统计**：`d1 / d2 / e / f / h / b / c-design / g-nav / a-core` 各几条
4. **`临时\构建日志\errors-<owner>-<时间戳>.log`**：每人一个文件，直接贴给责任人；
   内容已去掉冗长的绝对路径前缀，保留 `e: <相对路径>:<行>:<列> <诊断>`

## KSP 错误的特殊性

`e: [ksp]` 行**没有文件路径**，因此从 `Dependency trace` 的
`element (CLASS): com.workspace.timetable.<包>.<类>` 提取包名归属
（`system.*`/`domain.*`/`di.*` → b，`data.*`/`core.*` → a-core，`ui.*` → ui）。
这条口径与 eng-a-core 的 `errors-<owner>.log` 机制一致。

## 一个已实测的行为

**僵尸 java 只报告不杀**：运行 ≥ 20 分钟的 java 进程会被列出来（PID / 分钟 / MB），
但脚本**不会杀**。理由：「20 分钟以上」无法区分「卡死的构建」与「正在编译大模块」，
杀错就会产生上面说的损坏 KSP 缓存。要停自己的构建请用 `.\gradlew.bat --stop`，
**绝不杀别人的进程**。
