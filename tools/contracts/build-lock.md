# 全组构建锁约定（build-lock）

> 维护人：eng-a-core ｜ 适用范围：本工程全部 9 个成员 ｜ 本文件只有 eng-a-core 能改

## 0. 为什么要有这把锁

本机空闲物理内存不足以并发跑两个 Gradle（一个 `:app:assembleDebug` 峰值接近 2GB。
`gradle.properties` 已把 `org.gradle.jvmargs` 定到 `-Xmx2048m`）。同时跑两个构建的
真实后果不是「慢一点」，而是：① 第二个进程卡在 `waiting to acquire exclusive lock`
上白等；② 两个 KSP 同时写同一份 `app/build/generated/ksp/` 与 `app/build/tmp/kapt3/`，
产出**指向对方的半成品**，编译错误会指向根本没错的文件；③ 内存耗尽时 Windows 直接
杀掉其中一个 JVM，表现为「构建莫名其妙 exit 1，没有任何 Java 报错」。

所以本项目**同一时刻只许一个成员跑 Gradle**，其余人排队。这不是礼貌问题，是正确性问题。

## 1. 锁的规则（四条）

| # | 规则 |
|---|---|
| 1 | 同一时刻**只许一个成员**跑 Gradle（含 `assembleDebug`、`compileDebugKotlin`、`kspDebugKotlin`、`lint`、任何 `gradlew` 调用） |
| 2 | 抢锁必须**原子创建**，不许「先查再建」（查与建之间别人可能已经进来） |
| 3 | 构建结束**立刻释放**，不许「等会儿顺手放」；无论成功、失败、被 Ctrl-C 都要放 |
| 4 | **绝不许删别人的 lock**。看到别人的 lock 只许等或上报，不许替人清理 |

**不需要抢锁的情况**：纯读写源码、read/grep、git 操作、adb 操作、跑 SQLite、写文档。

## 2. 抢锁步骤

锁目录：`E:\软件输出\DSHN\261213_课程表软件需求文档编写\临时\构建锁\`
锁文件：`<成员名>.lock`（成员名用你的代理名，如 `eng-a-core.lock`）

```powershell
$lockDir = "E:\软件输出\DSHN\261213_课程表软件需求文档编写\临时\构建锁"
New-Item -ItemType Directory -Force -Path $lockDir | Out-Null

$me   = "eng-a-core"           # 换成你的成员名
$mine = Join-Path $lockDir "$me.lock"
$deadline = (Get-Date).AddMinutes(20)
$waited = 0

while ($true) {
    # 原子抢锁：New-Item 在文件已存在时抛异常，这就是我们要的「失败即有人占着」
    try {
        New-Item -ItemType File -Path $mine -ErrorAction Stop | Out-Null
        Set-Content -Path $mine -Value "$me|$(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')" -Encoding ASCII
        break     # 抢到了
    } catch {
        # 没抢到：看是谁占着、还占着多久了
        $others = Get-ChildItem $lockDir -Filter *.lock -ErrorAction SilentlyContinue |
                  Where-Object { $_.Name -ne "$me.lock" }
        if ($others) {
            foreach ($o in $others) {
                $age = [int]((Get-Date) - $o.LastWriteTime).TotalMinutes
                Write-Host ("[WAIT] {0} 占着锁，已 {1} 分钟" -f $o.Name, $age)
            }
        } else {
            Write-Host "[WAIT] 没看到别人的 lock，可能是瞬时竞争，30 秒后重试"
        }
        if ((Get-Date) -gt $deadline) {
            Write-Host "[TIMEOUT] 等满 20 分钟仍未拿到锁，停止等待并上报 eng-lead，不许删别人的 lock"
            throw "build-lock timeout"
        }
        Start-Sleep -Seconds 30
        $waited += 30
    }
}

# ── 拿到锁之后才有资格跑 Gradle ───────────────────────────────
try {
    $env:JAVA_HOME = "D:\D\app\JDK"
    $logDir = "E:\软件输出\DSHN\261213_课程表软件需求文档编写\临时\构建日志"
    New-Item -ItemType Directory -Force -Path $logDir | Out-Null
    $log = Join-Path $logDir ("{0}-{1}.log" -f $me, (Get-Date -Format 'yyyyMMdd-HHmmss'))

    Set-Location "E:\软件输出\DSHN\261213_课程表软件需求文档编写\仓库\android"
    .\gradlew.bat :app:assembleDebug --no-daemon --stacktrace *>&1 | Tee-Object -FilePath $log
    $code = $LASTEXITCODE
    Write-Host "EXITCODE=$code  LOG=$log"
}
finally {
    # ── 释放锁：无论成败都要执行 ─────────────────────────────
    Remove-Item $mine -Force -ErrorAction SilentlyContinue
    Write-Host "[RELEASE] 已释放 $mine"
}
```

要点：

- `New-Item -ErrorAction Stop` 是**唯一**可靠的原子原语：文件已存在时它抛异常，成功时创建。
  `Test-Path` 之后再建会有竞态窗口，两个人可能同时通过检查。
- `try/finally` 保证 Ctrl-C、编译失败、异常退出都会释放锁。
- 锁文件内容是 `<成员名>|<抢锁时刻>`，供别人判断占用时长。

## 3. 释放步骤

```powershell
Remove-Item "E:\软件输出\DSHN\261213_课程表软件需求文档编写\临时\构建锁\eng-a-core.lock" -Force
```

- 构建结束（成功 / 失败 / 中断）**立刻**删除自己的 lock。
- 删之前不需要确认，因为那是你自己的锁。
- 释放后不需要写任何汇总文件，别人看到目录空了自然会抢到。

## 4. 超时处理

| 情形 | 做法 |
|---|---|
| 别人的锁存在但进程已死（age > 30 分钟且 `Get-Process java` 里没有对应 gradle） | **不是你去删**。把「谁、什么时候、多旧、你等了几分钟」写清上报给 eng-lead，由 eng-lead 决定 |
| 等满 20 分钟仍拿不到锁 | 停止等待，上报 eng-lead（含你等的过程日志）。**不许强抢、不许删别人的 lock、不许绕过锁直接跑 Gradle** |
| 自己的构建卡在 `waiting to acquire exclusive lock` | 说明 Gradle 自己还有一层工程级锁（另一个 Gradle 正在同一工程跑）。这不是本约定的锁能解决的，退出重来，先把本约定的锁释放，再等 30 秒重新抢 |

**总原则**：锁是为了让「构建失败」这个信号可信。绕过锁得到的构建结果不可信，比没构建更糟。

## 5. 构建日志归档

所有 Gradle 输出重定向到 `临时\构建日志\<成员名>-<yyyyMMdd-HHmmss>.log`：

- 目的：eng-lead 与总组长核对证据时不必再让大家重跑构建。
- 日志里的路径含中文属正常（工程根就在中文目录下）。
- 日志文件属临时产物，归档对话时随 `临时\` 整体删除。
- 登记：本文件与 `临时\构建锁\` 目录已记入 `临时\临时文件登记.md`。
