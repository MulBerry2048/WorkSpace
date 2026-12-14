# 提交锁 + 独立索引（全组标准提交模板）

> 维护人：eng-a-core ｜ 适用范围：本工程全部 9 个成员 ｜ 本文件只有 eng-a-core 能改
> 配套文件：[build-lock.md](build-lock.md)（Gradle 构建锁）

## 0. 为什么需要两套机制

9 个代理同时写同一棵工作区，`.git/index` 是**单个文件**。已有的两次事故实证：

| 事故 | 现象 |
|---|---|
| `2e198cd` | message 写「S9 课表簇」，实际含 29 个文件、横跨 6 个成员归属路径 |
| `6b7f43e` | message 写「S1 通知小图标…」，实际内容全是 `ui/nav/` 的 9 个文件，作者自己的 6 个文件**一个都没进去** |
| 另一例 | `git commit --only <paths>` 因未跟踪路径被 pathspec 拒绝而退化，提交了索引里别人的暂存 |

根因是**两个不同的竞态**，所以需要**两套机制**：

| 竞态 | 机制 | 解决什么 |
|---|---|---|
| 「同时」：A 的 `add` 与 B 的 `add` 交错，互相冲掉暂存 | **提交锁**（串行化 add→commit→push 窗口） | 时间维度 |
| 「共享」：两个人即使不同时，也在改同一个 `.git/index` 文件 | **独立索引**（`GIT_INDEX_FILE`） | 空间维度 |

只用锁：依赖所有人守规矩，一人漏掉就串。
只用索引：`HEAD` 更新仍有竞态（两个提交同指一个 parent，一个 fast-forward 成功、另一个被拒）。
**两个一起上才彻底。**

---

## 1. 提交锁规则（7 条）

| # | 规则 |
|---|---|
| 1 | 抢锁：`New-Item 临时\提交锁\<成员名>.lock` —— **原子创建**，成功者获得提交权 |
| 2 | 抢不到：等 **5 秒**重试，最多等 **10 分钟**（提交窗口很短，比构建锁的 20 分钟短） |
| 3 | 持有期间**只做**：`git add <自己的具体文件>` → `git diff --cached --name-only` 核对 → `git commit` → `git push` → **立刻释放** |
| 4 | 释放：`Remove-Item 临时\提交锁\<成员名>.lock` |
| 5 | **绝不许删别人的锁**；锁超 10 分钟未释放由 eng-lead 判定清理并说明理由 |
| 6 | 提交锁与构建锁**互相独立**，但**不许同时持两把**（避免死锁） |
| 7 | 拿到提交锁后**第一件事**是 `git status --short`，确认没有别人的半截 `add`；若有 → `git reset -q` 清掉再开始自己的 |
| 8 | **任何 `git add` 之前都必须持有提交锁。没锁就 add = 违规。** |

### 规则 8 的理由（本轮最重要的根因定位）

`git add` 与 `git commit` **都写同一个 `.git/index`**，两步之间没有原子性保证：

```
我：  restore --staged（清空索引） → git add App.kt → git diff --cached（只有 App.kt ✓）
                                                    ↑
                                         别人在这期间 git add 自己的文件（不需要锁！）
                                                    ↓
我：                                              git commit（把别人的一起提交）
```

**锁只保护 `commit`，但污染发生在 `add`。** 这是锁设计的根本漏洞。实证（本工程）：
- 前一次运行：`最终索引 = App.kt` ✓、`无纯删除` ✓、`11/6`
- 下一次运行：`提交前索引 = App.kt + 11 个他人文件`，最终提交 12 个文件

`add` 是毫秒级操作，纳入锁内的排队代价极小；而不纳入的代价是「归属记录错乱 + 可能回退别人的文件」。

**不需要抢锁的情况**：纯读写源码、read/grep、`git status` / `git log` / `git diff`（只读）、adb 操作、写文档。

---

## 2. 标准提交模板（**最终版 A+C 双保险**，照抄，只改 `<...>`）

> **两个机制缺一不可**：
> - **A：`add` 也必须持锁** —— 解决「我的 `add` 与 `commit` 之间被别人插入」
> - **C：独立索引 `GIT_INDEX_FILE` + `git read-tree HEAD`** —— 解决「别人在锁外 `add` 写到我的索引」
>
> 只用 A：别人违规在锁外 `add`（或抢锁时序有缝）仍会污染。
> 只用 C：我的 `add` 与 `commit` 之间若有人动 `HEAD`，隔离索引与 `HEAD` 会不一致。
> **两者并用才闭环。**

```powershell
$me   = "eng-a-core"                                                  # 换成你的成员名
$proj = "E:\软件输出\DSHN\261213_课程表软件需求文档编写"
$repo = "$proj\仓库"
$lockDir  = "$proj\临时\提交锁"
$lockMine = Join-Path $lockDir "$me.lock"
$tmpIndex = "$proj\临时\.git-index-$me"

# 我的归属路径容错正则（按任务书改；宁可窄，不可宽）
$minePattern = 'app[\\/]src[\\/]main[\\/]java[\\/]com[\\/]workspace[\\/]timetable[\\/](data[\\/]|core[\\/]|di[\\/]DataModule|ui[\\/]startup[\\/]|App\.kt|MainActivity\.kt)|app[\\/]src[\\/]main[\\/]res[\\/]|app[\\/]src[\\/]test[\\/]|app[\\/]schemas[\\/]|app[\\/]src[\\/]main[\\/]AndroidManifest\.xml'

New-Item -ItemType Directory -Force -Path $lockDir | Out-Null

# ══ 1) 抢提交锁（**在 add 之前**，规则 8）══════════════════════
$deadline = (Get-Date).AddMinutes(10)
while ($true) {
    try {
        New-Item -ItemType File -Path $lockMine -ErrorAction Stop | Out-Null
        Set-Content -Path $lockMine -Value "$me|$(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')" -Encoding ASCII
        break
    } catch {
        $others = Get-ChildItem $lockDir -Filter *.lock -EA SilentlyContinue |
                  Where-Object { $_.Name -ne "$me.lock" }
        foreach ($o in $others) {
            Write-Host ("[WAIT] {0} 占着提交锁，已 {1} 分钟" -f $o.Name, [int]((Get-Date) - $o.LastWriteTime).TotalMinutes)
        }
        if (-not $others) { Write-Host "[WAIT] 瞬时竞争，5 秒后重试" }
        if ((Get-Date) -gt $deadline) {
            Write-Host "[TIMEOUT] 等满 10 分钟仍未拿到提交锁，上报 eng-lead，不许删别人的锁"
            throw "commit-lock timeout"
        }
        Start-Sleep -Seconds 5
    }
}

try {
    Set-Location $repo

    # ══ 2) 先同步远端，让 HEAD 尽量新（★ E2 新增，关键）═══════════
    #     顺序不能变：先 merge 再 read-tree。
    #     f197a08 事故就是「基线旧 + 没先同步」两个因素叠加，
    #     把别人的新代码回退掉了。
    git fetch origin
    git merge origin/main --no-edit

    # ══ 3) 记录基线，供第 8 步校验 HEAD 未变 ═══════════════════
    $base = git rev-parse HEAD

    # ══ 4) 独立索引 + read-tree HEAD（★ 必须在持锁且已同步之后）═════
    #     read-tree HEAD 把索引填成「HEAD 的完整快照」。
    #     少了这一步：新索引是空的，git 会认为你要删除全树所有文件，
    #     提交出来就是「全树新增 + 其余记为删除」的灾难。
    if (Test-Path $tmpIndex) { Remove-Item $tmpIndex -Force }
    $env:GIT_INDEX_FILE = $tmpIndex
    git read-tree HEAD

    # ══ 5) 精确 add：逐个文件，或只 add 自己独占的子目录 ══════════
    #     **禁止** git add -A / git add . / git add <目录> / git commit -a
    git add -- android/app/src/main/java/com/workspace/timetable/App.kt
    #  ……按需追加

    # ══ 6) 四条告警检查（缺一不可）═══════════════════════════════

    # ① 纯删除告警：add=0 且 del>0 → 疑似误删
    git diff --cached --numstat | ForEach-Object {
        $p = $_ -split "`t"
        if ($p.Count -ge 3 -and $p[0] -eq '0' -and $p[1] -ne '0' -and $p[1] -ne '-') {
            Write-Host "⚠ ① 纯删除: $($p[2]) 删 $($p[1]) 行"
        }
    }

    # ② 复活告警：暂存里"新增"但历史上存在过的文件 → 疑似复活已删文件
    #    真正的新文件不会命中（git log --all --diff-filter=A 返回空）。
    #    这条是为 f197a08 那种「PlaceholderPage.kt 129/0 纯新增」设计的——
    #    纯删除告警抓不到纯新增，只能靠这条。
    git diff --cached --diff-filter=A --name-only | ForEach-Object {
        $path = $_
        $everExisted = git log --all --oneline --diff-filter=A -- $path | Select-Object -First 1
        if ($everExisted) { Write-Host "⚠ ② 疑似复活已删文件: $path" }
    }

    # ③ 非我路径告警：一律退回（不动工作区）
    $outside = git diff --cached --name-only | Where-Object { $_ -notmatch $minePattern }
    if ($outside) {
        foreach ($f in $outside) {
            Write-Host "⚠ ③ 非我路径，restore --staged: $f"
            git restore --staged --source=HEAD -- $f
        }
    }

    # ④ HEAD 未变校验：确保 add 期间没人改动 HEAD
    $headNow = git rev-parse HEAD
    if ($headNow -ne $base) { Write-Host "⚠ ④ HEAD 在 add 期间发生变化：$base -> $headNow，请重跑" }

    # ══ 7) 逐行核对：此时只应剩自己的路径 ═══════════════════════
    Write-Host "=== 最终暂存清单 ==="
    git diff --cached --name-only

    # ══ 8) 提交（多条 -m，避免 here-string 的行首 @ 坑）════════════
    git commit `
        -m "S1: 一句话做了什么" `
        -m "- 改动1" `
        -m "- 改动2" `
        -m "验证: <命令> -> <结果>"

    # ══ 9) 提交后立刻核对（D 条）═════════════════════════════════
    Write-Host "=== 提交内容核对（必须只含自己的路径）==="
    git show --name-only --pretty=format:"" HEAD

    # ══ 10) 退出独立索引，回到共享索引并同步 ════════════════════
    Remove-Item Env:\GIT_INDEX_FILE -EA SilentlyContinue
    git reset -q                       # mixed，只清暂存不动工作区
    git fetch origin
    git merge origin/main --no-edit
    git push
} finally {
    # ══ 11) 无条件清理 ══════════════════════════════════════════
    Remove-Item Env:\GIT_INDEX_FILE -EA SilentlyContinue
    Remove-Item $tmpIndex -Force -EA SilentlyContinue
    Remove-Item $lockMine -Force -EA SilentlyContinue
    Write-Host "[RELEASE] 已释放提交锁与临时索引"
}
```

### ★ 为什么 `git read-tree HEAD` 必须在「持锁 + 已同步」之后

**顺序错了会出事，实证 `f197a08`**：那次是「基线旧 + 没先同步」两个因素叠加，把别人的新代码回退掉了。

- 若在**未同步**时 `read-tree HEAD`：索引基线是旧 HEAD，提交后 `origin/main` 的新提交在你的树上看起来像"被删除"
- 若在**未持锁**时 `read-tree`：填好索引到 `commit` 之间，`HEAD` 可能被别人推进，索引与 `HEAD` 不一致

**正确顺序**：抢锁 → `fetch` + `merge` → 记 `$base` → `read-tree HEAD` → `add` → 四条告警 → `commit` → `show` 核对 → `push` → 释放锁。

### ★ 四条告警为什么缺一不可

| # | 告警 | 抓什么 | 为什么别的抓不到 |
|---|---|---|---|
| ① | 纯删除 | `add=0, del>0` | 抓「文件被整体删掉」 |
| ② | **复活已删文件** | 暂存里「新增」但历史上存在过 | **纯删除告警抓不到纯新增**。`f197a08` 的 `PlaceholderPage.kt` 是 `129/0`，靠这条才发现它是「复活了已删的占位页 + 退回了真实接线」 |
| ③ | 非我路径 | 路径正则不匹配 | 抓「别人的文件混进来」 |
| ④ | HEAD 未变 | `add` 前后 `HEAD` 比对 | 抓「add 期间别人推了新提交」 |

**②的判据为何无误报**：`git log --all --diff-filter=A -- <path>` 对「从未存在过的真新文件」返回空，只有「曾经存在、后来被删、现在又被加回」才会返回记录。

---

## 3. 与构建锁的关系（**已纠错：构建锁是全局单锁**）

| | 构建锁 | 提交锁 |
|---|---|---|
| 文件名 | **`临时\构建锁\GLOBAL.lock`（固定名，不带成员名）** | `临时\提交锁\<成员>.lock`（每人一把） |
| 保护对象 | Gradle 的 `build/` 目录与 KSP 输出目录 | `.git/index` 与 HEAD |
| 最长等待 | 15 分钟（超时由 eng-lead 判定清理） | 10 分钟 |
| 是否可同时持有 | **不许同时持两把** | 同左 |

### 为什么构建锁必须是全局单锁

**Gradle 真的会并发写同一份 `build/` 与 KSP 输出目录。** 两人同时跑的实证后果（本工程已发生）：
```
e: java.nio.file.FileAlreadyExistsException: ...generated\ksp\debug\java\...\TimetableDao_Impl.java
kspDebugKotlin FAILED — java.io.StreamCorruptedException: unexpected EOF in middle of data block
```

「每人一把锁」只能防「同一个人重复跑」，**防不了两个人同时跑**——因为 A 抢的是 `a.lock`、B 抢的是 `b.lock`，两把都建成功，两个 Gradle 照样并行。本工程实测曾出现 `c-design.lock` + `f-todo.lock` 两把并存、java 4 个、free 掉到 1.32 GB。

**唯一合法写法**：
```powershell
$lock="E:\软件输出\DSHN\261213_课程表软件需求文档编写\临时\构建锁\GLOBAL.lock"
New-Item $lock -ItemType File -ErrorAction Stop     # 失败 = 有人在跑，等 30 秒重试
Set-Content $lock "eng-a-core @ $(Get-Date -Format HH:mm:ss) :app:compileDebugKotlin" -Encoding utf8
try {
  cmd /c "gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain > `"$log`" 2>&1"
} finally {
  Remove-Item $lock -ErrorAction SilentlyContinue
}
```
1. 文件名**固定 `GLOBAL.lock`，不带成员名**
2. 抢到后写入 `<成员名> @ <时刻> <命令>`，便于诊断谁在跑
3. 跑完在 `finally` 里删除
4. **绝不删别人的锁**；超 15 分钟未释放由 eng-lead 判定清理并说明理由
5. **提交锁仍是每人一把**（短窗口可并行排队，配合「精确 add + `restore --staged`」不会互相污染）

### 为什么提交锁可以是每人一把

git 提交是**短窗口**（秒级），且只要遵守「只 `add` 自己的具体路径 + 核对后把越界的 `restore --staged` 掉」，各人暂存内容不会互相污染。即便两人同时提交，最坏结果是其中一个 push 被拒，`git pull --rebase` 即可。**没有「共享文件被并发写坏」的风险**，这与 Gradle 的情形本质不同。

### 构建日志必须加 `-Width 800`（或改用 `cmd /c`）

**PowerShell 的 `Out-File` / `>` 默认按控制台缓冲区宽度（约 119 字符）折行**，会把每条 `e:` 砍在 119 字符处，导致路径后半段与错误消息正文读不出来（本工程实测：91 条 `e:` **全部**被砍成恰好 119 字符）。

```powershell
# ❌ 会截断
.\gradlew.bat ... --console=plain 2>&1 | Out-File -FilePath $log -Encoding utf8

# ✅ 方案一（推荐，最简洁）：加 -Width 800
.\gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain 2>&1 |
    Out-File -FilePath $log -Encoding utf8 -Width 800

# ✅ 方案二（等价，绕过 PowerShell 管道）：cmd 重定向
cmd /c "gradlew.bat :app:compileDebugKotlin --no-daemon --console=plain > `"$log`" 2>&1"
```

`-Width 800` 的实测效果：路径与消息正文全部完整（最大行长从 119 → 120+ 且不截断）。它比 `cmd /c` 更简洁——不用嵌套引号、不用处理 `cmd` 的转义。

### 内存阈值：`free ≥ 2.5 GB`（不是 1.8）

**一次 `compileDebugKotlin` 会起 2–3 个 java 进程**（Gradle wrapper ~64MB + Kotlin 编译器 ~500MB + KSP ~400MB）；`--no-daemon` **并不能**限制单次构建只起 1 个进程。

实测：`free 2.78 GB → 一次构建后 1.52 GB`，**吃掉约 1.2 GB**。

所以 `1.8 GB` 的阈值偏低：跑完会掉到 0.2–0.6 GB，有 OOM 风险。**OOM 的后果不是「构建失败」这么简单**——它会产生**损坏的 APK 或损坏的增量缓存**，污染最终交付物。

**`assembleDebug` 比 `compileDebugKotlin` 更吃内存**，启动前请确保 **`free ≥ 2.5 GB`**：一次完整 `assembleDebug` 需约 1.5 GB 余量，留 1.0 GB 给系统与模拟器（qemu 常驻 ~717 MB – 1.5 GB）才安全。

---

## 4. 事故后的补救口径

| 情形 | 做法 |
|---|---|
| 发现提交里混入别人文件，但**内容没被改** | **不 reset、不 rebase**（会伤已推送的公共提交）。记一次事件，在实现清单里补一行说明即可 |
| 发现自己的文件**没进**提交但工作区还在 | 用本模板重提一次即可，文件不会丢 |
| 发现自己的文件**从工作区消失** | 立刻报 eng-lead；**不许 `git checkout --` 或 `git clean`**（会覆盖别人的在途改动） |
| `git index.lock` 存在 | 等 5 秒重试最多 10 次，**不许删锁文件** |
| push 被 reject | `git pull --rebase` 后重推；**只解决自己路径下的冲突** |

**全员禁用（违反一次即本次提交作废，需回滚重提）**：
- `git add -A` —— `2e198cd`（29 文件跨 6 成员）的直接成因
- `git add .` —— 等价于 `-A` 但更隐蔽
- `git add <目录>` —— 目录里混有别人的新文件（`data/` 有我和 eng-b 的，`ui/screens/` 有 5 个成员的，`system/` 有 eng-b 和 eng-e 的）
- **`git commit -a`** —— 比 `-A` 更隐蔽：`-a` 只加**已跟踪文件的修改**，而「已跟踪文件的修改」恰恰是最容易互相覆盖的部分（`c523030` 事故成因）
- `git reset --hard`
- `git push --force`
- `git clean -fd`

允许的回滚方式：`git reset -q`（mixed）、`git reset -q --soft HEAD~1`、`git restore --staged <file>`、`git restore <自己的文件>`。

---

## 5. B 方案：`git commit -- <paths>` 的场景分工（实测结论）

有一类提交**根本不需要碰索引**：`git commit -- <pathspec>` 直接按路径提交，绕开暂存区。但它**不是对所有场景都有效**。

### 五组对照实验（本工程实测）

| # | 场景 | 结果 |
|---|---|---|
| 1 | **未跟踪的新文件** | ❌ 报 `pathspec ... did not match any file(s) known to git`，**完全无效** |
| 2 | 已跟踪文件已修改、**未 add** | ✅ 有效，且不需要先 add |
| 3 | 已跟踪文件**先 add 再 commit --** | ✅ 有效 |
| 4 | **已跟踪文件已修改未 add + 索引里有别人已 add 的 12 个文件** | ✅ **HEAD 只有我的 1 个文件，别人的 12 个仍在索引里** |
| 5 | 混合（既有新增又有修改） | ❌ 新增部分被 pathspec 拒绝，须走 A+C |

### 定稿的场景分工

```
纯修改（无新文件）      → git commit -m "..." -- <我的具体路径>      单命令，绕开索引，无竞态
含新文件 / 混合场景     → A + C + E2 协议（提交锁 + 独立索引 + read-tree + 四条告警）
```

**为什么 B 方案对纯修改是安全的**：它不读也不写暂存区，直接从工作区取指定路径的当前内容做提交，索引里别人的东西完全不受影响。

**为什么必须限定「纯修改」**：`pathspec` 只认 git 已跟踪的路径。新文件不在 `HEAD` 里，`commit --` 无法把它纳入，会直接报错退出（实验 1、5）。

### 测试 4 的原始输出（决定性证据）

```
前置：HEAD=f197a08，索引里已有 12 个别人的文件（自然形成的「别人已 add」状态）
步骤1  造文件A（我的，已修改未 add）→ git status 显示 " M ..."  ✓
步骤2  确认索引里有 12 个他人暂存  ✓
步骤3  git commit -m "B-PLAN-EXPERIMENT..." -- <只有文件A>
   →   [main 58c9679] 1 file changed, 2 insertions(+)
步骤4  git show --name-only --pretty=format:"" 58c9679
   →   android/app/src/test/java/com/workspace/timetable/AppDatabaseVersionTest.kt
   →   文件数 = 1                          ← 只有我的文件 ✓
步骤5  检查那 12 个别人的文件
   →   TodoOverlays.kt 是否在 58c9679 里 → 不在 ✓
   →   索引条目数仍 = 12                   ← 别人的暂存完好保留 ✓
```

实验后已完整清理（`git reset -q --soft HEAD~1` + `git checkout --` + 确认无实验提交 + 未推送）。
