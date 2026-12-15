# 自检工具（tools/）

本目录是「里程碑持久性检查」的实现。**任一检查退步，即代表对应里程碑被破坏。**

本工程已发生过 4 次「提交污染 / 里程碑静默回退」。问题从来不是「没人检查」，而是「检查过，但结果散在十几个脚本里，没人每次都全跑」。本目录把每个里程碑绑到一个可复跑的检查上。

---

## 一、快速开始

```powershell
# 全量（含构建 + 单测，约 3-5 分钟）
powershell -ExecutionPolicy Bypass -File tools\check\check-all.ps1

# 仅静态检查（跳过构建与单测，约 10-30 秒）
powershell -ExecutionPolicy Bypass -File tools\check\check-all.ps1 -SkipBuild

# 无模拟器时（跳过读设备库的外键检查）
powershell -ExecutionPolicy Bypass -File tools\check\check-all.ps1 -SkipBuild -SkipDevice

# 单个脚本
powershell -ExecutionPolicy Bypass -File tools\check\fake-data-check.ps1
powershell -ExecutionPolicy Bypass -File tools\check\arch-check.ps1
```

**从任何目录调用都可以**——所有脚本会自动向上探测仓库根（见第四节）。

---

## 二、脚本清单与退出码语义

| 脚本 | 检查什么 | 退出码语义 | 阻断交付 |
|---|---|---|---|
| `arch-check` | 架构分层：ui 不得 import `data.db.dao` / `AppDatabase` | 0 通过 / 1 违规 | 是 |
| `dao-call-check` | DAO 调用一致性、表数与访问器数 | 0 / 1 | 是 |
| `di-check` | 裸 `Context` 注入、`@Inject` 参数可解析 | 0 / 1 | 是 |
| `deeplink-check` | 深链解析（三合法 + 一非法） | 0 / 1 | 是 |
| `delete-semantics-check` | 软删 / 硬删 / 级联语义顺序 | 0 / 1 | 是 |
| `system-hint-check` | 三条系统事实 → 提示行是否真能显示 | 0 / 1 | 是 |
| `placeholder-check` | 23/23 路由无占位页（对照 `contracts/placeholder-audit.md`） | 0 / 1 | 是 |
| `todo-check` | `TODO` / `FIXME` 与台账一致（对照 `contracts/todo-audit.md`） | 0 / 1 | 否（提示） |
| `fake-data-check` | A 段生产假数据=0 / B 段已下线 Fake / C 段白名单 | 0 通过 / 1 A段>0 / 3 路径不存在 | 是 |
| `fk-check` | 外键 CASCADE + SET_NULL 是否**真的在拦** | 0 / 1 / 3 | 是 |
| `net-regression-check` | 净回退检测（BLOCK / WARN 分级） | 0 无 BLOCK / 1 有 BLOCK | 是（仅 BLOCK） |
| `ref-window-check` | 破窗风险：引用方已暂存、被引用方未跟踪 | 0 / 1 / 3 | 是 |
| `commit-guard` | 索引污染、纯删除、复活已删文件、HEAD 被推进 | 0 / 1 / 2 | 是 |
| `build-guard` | 构建守卫（全局锁 + 内存阈值 + 日志） | **0 成功 / 1 构建失败 / 2 锁被占 / 3 内存低 / 4 环境非法** | 是 |
| `run-tests` | 单测（`subst` 成 ASCII 盘符后跑，强制打印实际执行数） | **0 通过且确有执行 / 1 有失败 / 2 零执行 / 3 环境不成立** | 是 |
| `run-tests-ascii` | 单测（旧版：`robocopy` 到 ASCII 路径副本） | **0 全绿 / 1 有失败 / 2 编译失败 / 3 环境不成立** | 是（已被 `run-tests` 取代，保留备查） |
| `fire-flow-check` | 到点触发十步流程 + 顺序 | **2 = 结构通过但有待规格裁定项**（已裁定不改） | 否（已裁定） |
| `plan-focus-check` | 计划深链聚焦链路 | **1 = 已知缺口，已裁定保留** | 否（已裁定） |
| `check-all` | 汇总上面全部，出总表 | 0 全 BLOCK 通过 / 1 有 BLOCK 退步 / 3 环境不成立 | — |
| `privacy-guard` | 隐私防篡改：`.gitignore` 规则齐全 / 无凭据入库 / 公开文档无隐私词 / 近期提交无密钥形态 | 0 通过 / 1 有泄露或规则缺失 / 3 环境不成立 | **是（BLOCK）** |

### 退出码通用约定

| 码 | 含义 |
|---|---|
| `0` | 通过 |
| `1` | 检查发现问题（或构建失败） |
| `2` | 语义分歧 / 规格空白，需人裁定（或锁被占） |
| `3` | 环境不成立（路径不存在、设备不在线、内存不足） |
| `4` | 环境非法（`build-guard` 专用：找不到工程 / gradlew / 日志不可写） |

**「已裁定保留」的项非 0 不算失败**：`fire-flow-check` 的 exit 2 与 `plan-focus-check` 的 exit 1 是**已知并已裁定**的规格空白，`check-all.ps1` 会把它们列在「已裁定」类别下，不影响总 EXIT。

---

## 三、契约台账（contracts/）

| 文件 | 内容 |
|---|---|
| `data-api.md` | 数据层接口台账：14 表逐表字段、10 个 DAO 全签名、SettingsStore、SettingKeys、迁移与取证七坑 |
| `s14-api.md` | 备份恢复 / 导入导出接口契约 |
| `system-api.md` | 系统能力接口（提醒、通知渠道、闹钟） |
| `tokens-audit.md` | 设计令牌清单 |
| `ui-kit.md` | UI 组件契约 |
| `placeholder-audit.md` | 占位页审计台账（23 路由 / 0 占位） |
| `todo-audit.md` | `TODO` / `FIXME` 台账 |
| `todo-cluster-audit.md` | 待办簇验收台账 |
| `pending-audits.md` | 待审清单 |
| `smoke-audit.md` | 冒烟验证记录 |
| `build-lock.md` | 构建锁协议 |
| `commit-lock.md` | 提交协议（A+C+E）与 7 条禁止命令 |
| `portal-pattern.md` | 装配模式（Holder / EntryPoint 三块模板） |

### 台账的双路径回退机制（重要）

`placeholder-check.ps1` 与 `todo-check.ps1` 需要读台账，它们按这个顺序找：

```
① <仓库根>\tools\contracts\<台账>.md      ← 永久位置（本目录），优先
② <仓库根>\..\临时\契约\<台账>.md          ← 会话期位置，回退
```

**所以：只拿到仓库（没有 `临时/` 目录）也能跑通。** 两个都找不到时抛 `exit 3` 并打印全部尝试过的路径。

---

## 四、路径定位：为什么脚本能从任何目录运行

本工程有两种目录布局，脚本必须都能适应：

| 布局 | 脚本位置 | `.git` 在哪 |
|---|---|---|
| 交付后 | `<仓库根>\tools\check\` | 祖先链上（`<仓库根>\.git`） |
| 会话期 | `<对话目录>\临时\检查\` | **兄弟目录**（`<对话目录>\仓库\.git`） |

**注意第二行**：`.git` 不在祖先链上，而是当前目录的**兄弟目录**里。所以「只向上探测 `.git`」在会话期必然失败。

正确做法是每层同时查两个位置：

```powershell
$probe = $PSScriptRoot
$repoRootFound = $null
while ($probe) {
    if (Test-Path (Join-Path $probe ".git")) { $repoRootFound = $probe; break }
    $sibling = Join-Path $probe "仓库"
    if (Test-Path (Join-Path $sibling ".git")) { $repoRootFound = $sibling; break }
    $parent = Split-Path $probe -Parent
    if ($parent -eq $probe) { break }
    $probe = $parent
}
```

### 变量命名规范（强制）

历史上同一个 `$RepoRoot` 在不同脚本里指不同目录，已造成 3 次错误传递。**不许再用裸 `$RepoRoot`**：

| 变量 | 指向 | 判定 |
|---|---|---|
| `$RepoDir` | 仓库根（含 `.git` 的那层） | `Test-Path "$RepoDir\.git"` |
| `$AndroidDir` | `android/`（含 `gradlew.bat` 的那层） | `Test-Path "$AndroidDir\gradlew.bat"` |
| `$SessionDir` | 会话目录（`临时/` 所在的那层） | `Split-Path $RepoDir -Parent` |
| `$PkgDir` | 包根 | `Join-Path $AndroidDir "app\src\main\java\com\workspace\timetable"` |

---

## 五、交付前必做清单（七条全过才算「可交付」）

| # | 检查项 | 命令 | 通过标准 |
|---|---|---|---|
| ① | 工作区 == HEAD | `git diff HEAD --stat` | 输出为空 |
| ② | 与远端同步 | `git rev-list --left-right --count HEAD...origin/main` | `0	0`（两个 0） |
| ③ | 单测有实测证据 | 查 `app/build/test-results/testDebugUnitTest/*.xml` | `tests=N failures=0`，**XML 的 mtime 晚于被测源码 mtime**，且摘要里记了当时的 HEAD |
| ④ | **干净 clone 全量自检** | `git clone <repo> <新目录>`，再 `tools\check\check-all.ps1 -SkipBuild` | 总 `EXIT=0`（「已裁定保留」项非 0 不阻断） |
| ⑤ | **脚本 BOM 保留** | `git check-attr text -- tools/check/arch-check.ps1` | 输出 `text: unset`；且 blob 前 3 字节 = `EF BB BF` |
| ⑥ | APK 可复现 | 比对 `输出/*.apk` 的 SHA256 | 与 `输出/版本说明.md` 记录的值一致 |
| ⑦ | 台账双路径 | 把 `临时/` 改名后跑 `placeholder-check` 与 `todo-check` | 仍 `EXIT=0`（自动用 `tools/contracts/`） |

### 第 ⑤ 条的关键陷阱：不能用 PowerShell 管道判 BOM

```powershell
# ❌ 错：管道会丢掉 BOM，导致误判「BOM 丢了」
git cat-file blob <sha> | Out-String        # 结果里首字符不是 U+FEFF

# ✅ 对：用 cmd /c 重定向取原始字节
cmd /c "git cat-file blob <sha> > $tmp"
$b = [System.IO.File]::ReadAllBytes($tmp)
$b[0] -eq 0xEF -and $b[1] -eq 0xBB -and $b[2] -eq 0xBF       # True 才算有 BOM
```

这跟「`adb exec-out screencap -p` 必须用 `cmd /c` 重定向」是同一个陷阱：**PowerShell 的管道与 `>` 重定向会破坏二进制与 BOM**。用错工具会把好文件判成坏的。

### 为什么第 ④ ⑤ 两条不可省

本工程实测过一次「只有交付才暴露」的缺陷：

```
本地：18 个 .ps1 全部 UTF-8 with BOM，跑得好好的 → 本地测试永远绿
入库：.gitattributes 里 `*.ps1 text eol=crlf` 让 git 做文本规范化，
      而规范化会连 BOM 一起剥掉 → 索引里存的是无 BOM 内容
买方：clone 出来 → PS 5.1 见无 BOM → 按系统 ANSI 代码页（GBK）解析中文
      → 满屏「意外的标记」「字符串缺少终止符」→ 18 个脚本一个都跑不起来
修复：`.gitattributes` 改 `*.ps1 -text`（禁止任何规范化，保原始字节）
```

> 注：当时是 18 个脚本；现在 19 个（后来新增了 `privacy-guard.ps1`）。这处保留「18」是因为它记录的是**事故发生时的数量**。

它与另一个已知事故构成一对：

| 事故 | 形状 |
|---|---|
| 未跟踪文件被引用方提交 | 本地能**编译** ≠ 别人能编译（HEAD 破窗） |
| `.ps1` BOM 被 git 剥掉 | 本地能**运行** ≠ 别人能运行 |

**共同形状：「本地状态」与「仓库状态」不一致，而本地测试无法发现。唯一检测方法是「从干净 clone 跑一遍」。**

### 诚实声明

本工程曾把「源码里 19 个 `@Test`」当作「19/19 通过」引用了十几份报告，后经核查发现证据链断裂（最后一次真实成功早于测试文件的修改），于 **2026-12-14 12:20:09** 补做实测才使该声明成立。

> 【已作废】该结论无执行凭证；2026-12-15 用 `run-tests.ps1` 重跑得 **70/70**（9 个类）。
> 上面这条「12:20:09 补做实测」也站不住：中文项目路径下单测可能零执行而 Gradle 仍报 `BUILD SUCCESSFUL`，
> 且当时的 `tests=19` 只覆盖 2 个类、不是全量。当前真实规模是 **9 个测试类 / 70 个用例**。

同类情况还有：`build-guard` 的 5 个退出码中，`exit 0` 与 `exit 1` 在交付时**尚未全部实测**——我们明确标注「未测」而不是「通过」。

**原则：任何「通过」类结论，必须附「验证时刻 + 当时 HEAD + 实际执行数」；若源码在那之后变过，结论自动作废。**
（原为「验证时刻 + 当时 HEAD」。补「实际执行数」是因为：`failures=0` 在「零执行」时也成立，
只有 `executed=N` 这个数值本身能区分「跑过且全过」与「根本没跑」。）

---

## 六、隐私防篡改三层机制

用户的要求是「**防止 `.gitignore` 被别人修改从而导致泄露**」。注意他要的是**机制**，不是**注释**——喊「请不要提交密码」拦不住任何人。所以做了三层：

| 层 | 位置 | 能力 | 局限 |
|---|---|---|---|
| 1 | `.git/info/exclude` | **不受版本控制**。别人清空 `.gitignore` 也删不掉它 | 只在本机生效，别人 clone 下来没有这个文件 |
| 2 | `tools/check/privacy-guard.ps1` | 四条断言，可复跑、能进 `check-all` | 需要有人主动跑 |
| 3 | `.github/workflows/privacy-guard.yml` | **服务端强制**，push / PR 时自动跑，跑不过就红 | 需要仓库在 GitHub 上 |

### 为什么需要三层，一层不够

```
第 1 层拦住的情况：有人把 .gitignore 的 *.jks 删了，然后误提交签名文件
  → .git/info/exclude 仍然把它挡住（本机）
  → 但如果他在别处 clone、改完直接 push，第 1 层不在那个环境里 → 挡不住

第 2 层拦住的情况：本地跑 check-all 时发现规则缺失
  → 但没人强制你跑 → 靠自觉

第 3 层拦住的情况：任何 push / PR 都会被服务端检查
  → 本地可以 --no-verify 绕开钩子和脚本，但绕不过 GitHub Actions
```

**核心区别：前两层是「防手滑」，第 3 层才是「防恶意」。**

### pre-commit 钩子的启用方式（新克隆后必须执行一次）

```powershell
git config core.hooksPath .githooks
```

不执行这一句，`.githooks/pre-commit` **不会生效**。

验证是否已启用：
```powershell
git config core.hooksPath        # 应输出 .githooks
git ls-files -s .githooks/pre-commit   # mode 应为 100755
```

### ⚠️ 钩子的能力边界（必须知道，否则会有虚假安全感）

```
`--no-verify` 可绕过本钩子。钩子的作用是「防手滑」，不是「防恶意」。
真正的强制在 GitHub Actions（.github/workflows/privacy-guard.yml）。
```

具体能绕过的情形：
- `git commit --no-verify` —— 直接跳过钩子
- 在别处 clone 改完直接 push —— 本机钩子不参与
- `git update-index --assume-unchanged` 藏文件 —— 钩子看不到

**不承认局限的防护会造成虚假安全感，比没有防护更糟。**

### 为什么 `.gitignore` 里保留 `*.jks`，而公开 README 里一个字都不提

这是本机制最容易被「好心改坏」的一处。下一个维护者会想：「既然不能提 keystore，为什么 `.gitignore` 里还明写着 `*.jks`？删掉更彻底吧？」——这个想法一旦执行，签名文件就真可能被误提交。

```
.gitignore 的规则名 = 排除指令（给 git 看的机器指令）
  删掉 → 签名文件可能被误提交 → 真实风险

README 的描述 = 指示信息（给人看的自然语言）
  写「密钥叫什么、放在哪、含哪几个键」
  → 等于给攻击者一份「该去找哪个文件」的清单

**同一批字符串，在 .gitignore 里是防护，在 README 里是泄露。**
```

所以：**规则行必须留，解释性注释必须删（改成中性表述）**。

### 关键词清单（四处必须一致）

`privacy-guard.ps1`、`.githooks/pre-commit`、`.gitignore`、`.git/info/exclude` 用的是同一套：

```
规则名：keystore.properties / signing.properties / *.jks / *.keystore / *.p12 / *.pem / *.key
文档词：密码 / 密钥 / 口令 / keystore / jks / storePassword / keyPassword / 签名文件 / signing
```

改任何一处都要同步另外三处。

### 每一层都做过反向验证

| 层 | 注入的违规 | 结果 |
|---|---|---|
| 1 | 从 `.gitignore` 删掉全部 7 条凭据规则，造 `test-probe.jks` | `git check-ignore -v` 显示来源是 `.git/info/exclude:11:*.jks` → 仍被拦住 |
| 2 断言① | 删 `.gitignore` 的 `*.jks` 行 | `EXIT=1`，报「缺失: *.jks」 |
| 2 断言② | 造 `keystore.properties` 并 `git add -f` | `EXIT=1`，报「1 个凭据类文件已入库」 |
| 2 断言③ | 往 `输出/` 放一份含「密码 / 口令 / keystore」的 md | `EXIT=1`，报「3 处命中，分布在 1 行」 |
| 3 | 暂存 `test-probe.jks` 后 `git commit` | 钩子拒绝，报「暂存区出现疑似凭据文件」，提交未生成 |
| 3 | 删 `.gitignore` 的 `*.jks` 后 `git commit` | 钩子拒绝，报「被删: *.jks」，提交未生成 |

**不做反向验证的检查等于没有检查**——本工程已经吃过教训：曾有脚本「逻辑写错了但一直报通过」，因为真实状态下那段代码根本不执行，绿是假的绿。

### ⚠️ 第 3 层的实际执行结果：**尚未验证**

这是本机制里唯一「写完了但没真正跑过」的部分，必须明说：

```
privacy-guard.ps1 在 Windows + PowerShell 5.1 上：已实测（5 组反向验证全过）
privacy-guard.ps1 在 ubuntu-latest + pwsh 7 上：**从未执行过**
  → 本地环境无 Linux、无 WSL、无 Docker、无 PowerShell 7（已逐一确认）
```

**首次 push 后请到仓库的 Actions 页面确认 `privacy-guard` 是否变绿。**

若变红，**先看 smoke step 的输出，再判断是「真泄露」还是「跨平台路径问题」**：

| smoke step 会打印 | 用途 |
|---|---|
| `PSVersion` / `PSEdition` / `OS` / `DirSep` | 确认跑在 Linux + Core，分隔符是 `/` |
| 仓库顶层内容列表 | 对照「输出」目录名是否以正确编码出现 |
| `Test-Path 输出` 的布尔值 | 直接回答「中文目录名能否被识别」 |
| `.ps1` 的 BOM / CRLF / LF 计数 | 确认 `-text` 规则下 checkout 出来的字节与仓库里一致（当前应为 `BOM=True` / `CRLF=0`） |
| `git rev-parse HEAD` / `git status --porcelain` | 确认 checkout 干净 |

**三种可能的结果及其含义：**

```
① smoke 里 Test-Path '输出' = True  → 中文路径无问题，后续红就是真泄露
② smoke 里 Test-Path '输出' = False → 断言③降级（打 WARN 并跳过 输出/*.md）
   → 这时 privacy-guard 仍会 exit 0（不因环境问题变红），
     但汇总里会明确写「有 1 项因环境原因被跳过，未实际检查」
   → **「通过」只覆盖实际执行到的断言**，这一点在输出里说清了
③ privacy-guard 报 exit 3 → 环境不成立（找不到仓库根 / 找不到 git）
   → 与泄露无关，是脚本运行环境问题
```

**已知的跨平台隐患（已修或已绕过）：**

| 位置 | 问题 | 处置 |
|---|---|---|
| 相对路径计算 | 原写 `$doc.Replace($RepoDir + "\", "")`，Linux 上 `$RepoDir` 用 `/`，Replace 找不到目标 → 日志打绝对路径 | 改为按 `[IO.Path]::DirectorySeparatorChar` 取平台分隔符，并兜底替换另一种 |
| `输出/` 目录 | 中文目录名，Linux 上能否识别**未实测** | 加降级：找不到时打 WARN + 打印尝试路径 + 打印仓库顶层内容，且**不静默通过**（汇总里显式列「跳过项」） |
| `*.ps1` 的 `-text` 规则 | git **原样存储 blob**，不做任何规范化（既不改换行、也不剥 BOM）。当前 19 个脚本的实际字节是 **BOM + 纯 LF（CRLF=0）**；`-text` 保证它们 checkout 到任何平台都是这个字节。 | 无需处置。但要理解 `-text` 的语义是「禁止规范化」，不是「保 CRLF」——见下方警告 |
| 大小写敏感 | Linux 文件系统大小写敏感、Windows 不敏感；若有仅大小写不同的路径会冲突 | 已检查：338 个跟踪文件**无大小写重复**，此风险为零 |
| `core.hooksPath` | 是**本地配置**，CI 里不会自动设，钩子不在 CI 生效 | 无影响：CI 靠 workflow 强制，钩子只服务本地「防手滑」 |
| `.githooks/pre-commit` | 是 `#!/bin/sh` 脚本：**绝不能有 BOM，也必须是 LF**（BOM 会让 sh 把 `\xEF\xBB\xBF#!/bin/sh` 当成命令名；CRLF 会让 `sh` 报 `\r: not found`） | 已实测：前 8 字节 `23 21 2F 62 69 6E 2F 73`（`#!/bin/sh`），BOM=False，CRLF=0 ✅ |

> ⚠️ **不要把这些 `.ps1` 改成 CRLF。**
> 它们现在是 **BOM + 纯 LF**（19 个逐个实测，CRLF 全为 0），Windows 的 PS 5.1 与 Linux 的 pwsh 7 都能正确执行；
> 改 CRLF 只会制造整文件 diff，且没有任何收益。**真正必须保的是 BOM**（PS 5.1 解析中文的前提），不是 CRLF。
>
> 两种脚本对换行的要求不同，别混：
> | 脚本类型 | BOM | 换行 | 为什么 |
> |---|---|---|---|
> | `.ps1`（PowerShell） | **必须** | LF 即可 | BOM 是 PS 5.1 按 UTF-8 而非 GBK 解析中文的前提；换行两种都吃 |
> | `.githooks/pre-commit`（sh） | **绝不能有** | **必须 LF** | sh 会把 BOM 当成命令的一部分；CRLF 会报 `\r: not found` |

> **这一节存在的理由**：我们反复吃过「本地能跑 ≠ 别人那能跑」的亏——未跟踪文件未入库（本地能编译、HEAD 破窗）、`.gitattributes` 剥 BOM（本地能跑、clone 后 18 个脚本全炸）、钩子 shebang 坏了（「拦住了」但钩子从未运行）。第 3 层要跨操作系统跑，是同一类风险的放大版。**承认「没验证过」比假装验证过安全。**

---

## 七、几个检查背后的「为什么」

### `fake-data-check` 为什么分三段

```
A 段 = 生产假数据点（必须修）
B 段 = 已下线 Fake 类（带 IS_FAKE 自证，保留供 @Preview / 单测，不删）
C 段 = 白名单合法例外
```
把三者混成一个数字会导致「以为还有 16 处要改，实际只有 8 处」，浪费人力。**行动清单只看 A 段。**

B 段带 `[已下线]` / `[⚠ 仍有生产引用]` 标记，是**防回退钩子**：将来有人把某个 `FakeXxx` 接回生产，B 段会立刻标出。

### `fk-check` 为什么不查 `PRAGMA foreign_keys` 的返回值

`PRAGMA foreign_keys` 是**每连接**的，每个新建连接默认 `OFF`。`sqlite3` 命令行是一个全新连接，与 App 的连接无关。

```
$ sqlite3 workspace.db 'PRAGMA foreign_keys'
0                       ← 这不代表 App 没启用外键！
```

`FK_ENABLED` 日志只证明「执行了 `PRAGMA foreign_keys = ON`」，**不证明约束真的在拦**。所以 `fk-check` 的做法是：在自己开了外键的连接里造测试行 → 删父表 → 验子表行数变化与关联列是否变 NULL。

### `net-regression-check` 为什么分 BLOCK / WARN

用真实回退事故 `dfa0b94` 反向验证时，「净减少就报」会报出 11 个文件，其中 8 个是**正常的页面替换**（占位页被真实页取代），真阳性只有 1 个（`App.kt` 删掉 `MaintenanceScheduler.schedule()` 接线）。

误报率 73% 的 gate 会被绕过——人会习惯性忽略告警，比没有 gate 更糟。

```
BLOCK（exit 1）：关键标记丢失（@Upsert / PRAGMA / @Inject / MaintenanceScheduler…）
                  + 接线代码被删（Log.* / execSQL / addCallback…）
WARN （不阻断） ：净减少 —— 正常重构/替换也会命中，打印但不拦
```

### `run-tests` 为什么要 `subst` 成别的盘符

本工程路径含中文。Gradle 把 test worker 的 classpath 写进一个 **argfile**（`@...`）并按 **UTF-8** 写入，
而 Windows 上的 JVM 读 argfile 时按**系统 ANSI 代码页**（本机 936/GBK）解码，
classpath 里的中文目录名全成乱码 → **一个 class 都装载不到** → 报假性 `ClassNotFoundException`，
但 Gradle **仍会打印 `BUILD SUCCESSFUL`**。

`-Dsun.jnu.encoding=UTF-8` 对此**完全无效**（该属性在 JVM 启动后由系统 code page 决定，
改变不了 argfile 的解码方式）。`build.gradle.kts` 里那段「设 sun.jnu.encoding 修此问题」的注释是错的。

`run-tests.ps1` 的解法：把工程目录 `subst` 成一个纯 ASCII 盘符（如 `X:`），让 classpath 全 ASCII，
跑完自动 `subst /D`。脚本会**强制打印实际执行数**，执行数为 0 时退 `2`，不会让「没跑」被当成「通过」。

> **历史**：`run-tests-ascii.ps1` 是旧版，用 `robocopy` 复制出 ASCII 路径副本。两版都能跑，
> 但 `subst` 版不需要复制整个工程、也不会因副本与源不同步而误判，故以 `run-tests.ps1` 为准。

摘要日志会记录「验证时刻 + 当时 HEAD + 被测源码 mtime 最大值」，
**若 mtime 晚于构建开始会自报「结果可能过期」**——这是对「曾经通过被当成现在通过」的机器化防御。

---

## 八、维护约定

1. 新增检查脚本时，**必须**：
   - UTF-8 **with BOM** 保存（本机只有 PowerShell 5.1，无 BOM 会按 GBK 解析中文导致语法错误）
   - 用第四节的「双探测」定位仓库根
   - 退出码遵守第二节的通用约定
   - 在 `check-all.ps1` 的 `$items` 里登记（含 `Kind = 'BLOCK'` 或 `'ADJUDGED'`）
2. 任何检查脚本**必须做反向验证**：造一个已知违规的样本，确认它真的报错；再删掉，确认回到 0。**不做反向验证的检查，等于没有检查。**
3. 台账只做**追加式**变更。改名 / 删字段属于破坏性变更，须先通知全组。
4. **已知技术债：17 个脚本仍用裸 `$RepoRoot`（两种语义并存）**

   `$RepoRoot` 在早期脚本里指 `android/` 目录，在后期脚本里指仓库根 —— 两种语义并存。
   新脚本请用 `$AndroidDir`（`android/`）与 `$RepoDir`（仓库根）两个明确变量名。

   **`check-all.ps1` 刻意不向子脚本传 `-RepoRoot`**，由各脚本自行双探测 ——
   **请勿「统一」这个参数。** 「统一传参」看起来像改进，实际会让两类脚本各有一半报「找不到目录」。

   当前状态：`build-guard.ps1` 已改为 `$RepoDir` / `$AndroidDir` / `$SessionDir` / `$PkgDir`
   （旧 `$RepoRoot` 保留为 `@deprecated` 别名）；其余 17 个脚本仍用裸 `$RepoRoot`。

   本项为 **P3 已知技术债**，不在 v0.0.1-alpha 处理。理由：这 17 个脚本功能全部正常
   （干净 clone 后 13/13 BLOCK 全绿、从 `C:\` 调用通过、台账双路径通过），
   改名属纯重构，**交付前动已验证资产的风险高于收益**。
   下一轮处理时须逐个改 + 逐个复跑，不许一次性批量替换后就交。
