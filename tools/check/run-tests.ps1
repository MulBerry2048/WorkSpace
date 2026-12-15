# 单测运行器：绕开「项目路径含中文导致测试 worker 装载不到 class」的坑
#
# 归属：eng-e-plan（技术债清理轮）。依据 lead 裁决「选 A：文档化 + 一个可复用脚本，不改路径」。
#
# 用法：
#   & .\run-tests.ps1                         # 跑全部单测
#   & .\run-tests.ps1 -Tests *AgendaRowKey*   # 只跑匹配的测试类
#   & .\run-tests.ps1 -DriveLetter Y          # 指定盘符（默认自动找空闲的）
#
# 退出码：0 = 全部通过且确实执行了测试；1 = 有测试失败；
#         2 = 测试一个都没执行（装载失败，本脚本的核心防护）；3 = 环境/定位失败
#
# ────────────────────────────────────────────────────────────────
# 为什么需要这个脚本（**不要删**）
# ────────────────────────────────────────────────────────────────
# 现象：在含中文的工程路径下直接 `gradlew :app:testDebugUnitTest`，会得到：
#
#     Could not execute test class 'com.workspace.timetable.AppInfoVersionTest'
#     Caused by: java.lang.ClassNotFoundException: com.workspace.timetable.AppInfoVersionTest
#
# 而 class 文件其实好好躺在 build/ 目录里，javap 也能读出来。
#
# 真因（实测定位，见 .superpowers/sdd/debt-a-report.md 附录）：
#   Gradle 把 test worker 的 classpath 写进一个 **argfile**（`@...`）再传给 forked JVM，
#   该文件按 **UTF-8** 写入；而 Windows 上的 JVM 读 argfile 时按**系统 ANSI 代码页**
#   （本机 936/GBK）解码 → classpath 里的中文目录名全成乱码 → 一个 class 都加载不到。
#
#   **注意：`-Dsun.jnu.encoding=UTF-8` 对此完全无效。** 实测：
#     · argfile 用 UTF-8 写 + 中文 classpath → ClassNotFoundException
#     · argfile 用 GBK 写 + 同样 classpath  → 正常
#     · 无论加不加 -Dsun.jnu.encoding，UTF-8 argfile 都失败
#   该属性在 JVM 启动后由系统 code page 决定，改变不了 argfile 的解码方式。
#   `build.gradle.kts` 里那段「设 sun.jnu.encoding 修此问题」的注释**是错的**，
#   它从没起过作用 —— 保留它的说明价值，但别再指望它。
#
# 解法：把工程目录 `subst` 成一个纯 ASCII 盘符，让 classpath 全 ASCII，
#       argfile 编码就不再是问题。跑完自动 `subst /D`。
#
# ⚠️ 危险提示：本项目历史上多个「57 个单测全绿」的结论，实际是**零执行**——
#    报告里只有 1 个 `TEST-Gradle#20Test#20Executor#201.xml`（内容 "failed to execute tests"），
#    根本没有 `TEST-com.workspace.timetable.*.xml`。
#    **因此：只看 `BUILD SUCCESSFUL` 不能判定测试通过；必须看实际执行数。**
#    本脚本会强制打印「实际执行测试数」，执行数为 0 直接退 2。

param(
    [string]$RepoRoot = "",
    [string]$Tests = "",
    [string]$DriveLetter = ""
)

$ErrorActionPreference = "Stop"

# ── 定位工程根（与 arch-check.ps1 同样的双布局探测）──────────────
if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    # 两种布局：
    #   ① 交付后：脚本在 <仓库根>\tools\check\   → 自身/.git 命中
    #   ② 会话期：脚本在 <对话目录>\临时\检查\   → .git 在 <对话目录>\仓库\.git（兄弟目录）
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
    if (-not $repoRootFound) {
        Write-Host "[EXIT 3] 找不到仓库根（从 $PSScriptRoot 向上探测 .git 失败）" -ForegroundColor Red
        exit 3
    }
    $RepoRoot = Join-Path $repoRootFound "android"
}
$RepoRoot = (Resolve-Path $RepoRoot).Path

$gradlew = Join-Path $RepoRoot "gradlew.bat"
if (-not (Test-Path $gradlew)) {
    Write-Host "[EXIT 3] 找不到 gradlew.bat：$gradlew" -ForegroundColor Red
    exit 3
}

# ── 挑一个空闲盘符 ──────────────────────────────────────────────
# 已被占用（真实盘 / 已有 subst）的一律跳过，绝不覆盖用户的映射。
function Find-FreeDrive {
    param([string]$Preferred)
    $used = @()
    # 真实存在的盘符
    $used += (Get-PSDrive -PSProvider FileSystem | Select-Object -ExpandProperty Name)
    # 已存在的 subst 映射（Get-PSDrive 未必能列出，单独查）
    $substOut = cmd /c "subst" 2>$null
    if ($substOut) {
        foreach ($line in $substOut) {
            if ($line -match '^\s*([A-Za-z]):') { $used += $Matches[1].ToUpper() }
        }
    }
    $used = $used | ForEach-Object { $_.ToString().ToUpper() } | Sort-Object -Unique

    if ($Preferred) {
        $p = $Preferred.TrimEnd(':').ToUpper()
        if ($used -contains $p) { return $null }
        return $p
    }
    # 从 X 往后找（X/Y/Z 较少被真实盘占用）
    foreach ($c in @('X', 'Y', 'Z', 'W', 'V', 'U', 'T', 'S', 'R', 'Q', 'P')) {
        if ($used -notcontains $c) { return $c }
    }
    return $null
}

$drive = Find-FreeDrive -Preferred $DriveLetter
if (-not $drive) {
    Write-Host "[EXIT 3] 没有可用盘符（X..P 全被占用）。请用 -DriveLetter 指定一个空闲盘符。" -ForegroundColor Red
    exit 3
}
$driveRoot = "${drive}:\"

Write-Host "工程根 : $RepoRoot"
Write-Host "临时盘符: $driveRoot  ->  $RepoRoot"

# ── 建立映射 ────────────────────────────────────────────────────
$mapped = $false
try {
    # subst 语法：`subst X: <绝对路径>`（盘符必须带冒号，目标**不能带尾反斜杠**）
    $r = cmd /c "subst $drive`: `"$RepoRoot`"" 2>&1
    if ($LASTEXITCODE -ne 0) {
        Write-Host "[EXIT 3] subst 失败：$r" -ForegroundColor Red
        exit 3
    }
    $mapped = $true
    Write-Host "subst 成功"

    # 清掉上一次的测试结果，避免「旧 XML 冒充新结果」
    $resultsDir = Join-Path $RepoRoot "app\build\test-results\testDebugUnitTest"
    if (Test-Path $resultsDir) {
        Remove-Item $resultsDir -Recurse -Force -ErrorAction SilentlyContinue
        Write-Host "已清空旧测试结果：$resultsDir"
    }

    # ── 组命令 ──────────────────────────────────────────────────
    # --rerun-tasks：**必须加**。测试源码改了但任务被判 up-to-date 时，
    # 会拿旧 class 跑出旧结果；本脚本的价值在于「结果真的是这次源码的」，
    # 因此宁可多花几十秒重编，也不复用可能陈旧的产物。
    $gradleArgs = @(":app:testDebugUnitTest", "--no-daemon", "--console=plain", "--rerun-tasks")
    if ($Tests) { $gradleArgs += "--tests"; $gradleArgs += $Tests }

    # 日志落在**仓库内**（不放系统临时目录：本机 `%TEMP%` 位于用户主目录下，
    # 而本项目的路径纪律要求产物只能落在工作区内）。
    $logDir = Join-Path $RepoRoot "..\.superpowers\sdd\logs"
    if (-not (Test-Path $logDir)) { New-Item -ItemType Directory -Path $logDir -Force | Out-Null }
    $stamp = Get-Date -Format "yyyyMMdd-HHmmss"
    $logPath = Join-Path $logDir "run-tests-$stamp.log"

    # **必须先把当前目录切到映射盘**：gradlew 会从「当前工作目录」向上找 settings.gradle，
    # 不切就会在调用者所在的任意目录（如会话工作区）里找不到 Gradle 构建。
    $cmdLine = "cd /d `"$driveRoot`" && gradlew.bat " + ($gradleArgs -join " ") + " > `"$logPath`" 2>&1"

    Write-Host ""
    Write-Host "运行: $cmdLine"
    Write-Host ""
    cmd /c $cmdLine
    $gradleExit = $LASTEXITCODE
    Write-Host ""
    Write-Host "gradle exit = $gradleExit"

    # ── 统计「实际执行的测试数」← 本脚本存在的意义 ──────────────
    $xmls = @()
    if (Test-Path $resultsDir) {
        $xmls = Get-ChildItem $resultsDir -Filter "TEST-com.workspace.timetable.*.xml" -ErrorAction SilentlyContinue
    }

    $total = 0; $fails = 0; $errors = 0; $skipped = 0
    $perClass = @()
    foreach ($x in $xmls) {
        $raw = Get-Content $x.FullName -Raw
        if ($raw -match '<testsuite[^>]*tests="(\d+)"[^>]*skipped="(\d+)"[^>]*failures="(\d+)"[^>]*errors="(\d+)"') {
            $t = [int]$Matches[1]; $s = [int]$Matches[2]
            $f = [int]$Matches[3]; $e = [int]$Matches[4]
            $total += $t; $skipped += $s; $fails += $f; $errors += $e
            $n = $x.Name.Replace("TEST-com.workspace.timetable.", "").Replace(".xml", "")
            $perClass += [pscustomobject]@{
                Class = $n; Tests = $t; Fail = $f; Error = $e
                LastWrite = $x.LastWriteTime.ToString("HH:mm:ss")
            }
        }
    }

    Write-Host ""
    Write-Host "================ 实际执行结果 ================"
    if ($perClass.Count -gt 0) {
        $perClass | Sort-Object Class | Format-Table -AutoSize | Out-String | Write-Host
    } else {
        Write-Host "（没有任何 TEST-com.workspace.timetable.*.xml）" -ForegroundColor Red
    }
    $executed = $total - $skipped
    Write-Host ("TOTAL tests={0}  executed={1}  failures={2}  errors={3}  skipped={4}" -f `
        $total, $executed, $fails, $errors, $skipped)

    # ── 把统计摘要**同时写进日志文件**（本脚本存在的第二重意义）──────────
    #
    # 为什么必须写进日志：
    #   `$logPath` 里原本只有 Gradle 的输出。**Gradle 的输出无法自证执行数**——
    #   `BUILD SUCCESSFUL` 在「零执行」时同样成立（中文路径下 argfile 乱码导致一个类都
    #   装载不到，Gradle 依然成功）。真正能自证的是 `executed=N` 这个数字。
    #   所以这个数字必须落在日志文件里，否则「凭证」缺了最关键的一页：
    #   把日志发给别人、或过几周自己回看，都看不出到底跑了多少个测试。
    #
    # 为什么用 `Add-Content` 而不是 `Tee-Object`：
    #   `Tee-Object -Append` 在 PS 5.1 下对**已由 cmd 重定向写入的文件**行为不稳
    #   （可能与 cmd 的写指针交叉），而 `Add-Content` 是「打开→追加→关闭」，
    #   不与 cmd 的句柄竞争。此处在 `cmd /c` 已返回之后才执行，写入是安全的。
    #
    # 为什么用 `-Encoding UTF8`：
    #   本仓库所有 `*.ps1` 与文本产物统一 UTF-8。日志含中文（「实际执行结果」等），
    #   不指定编码时 PS 5.1 会按 ANSI(GBK) 写，别的工具读会乱码。
    try {
        $summary = @()
        $summary += ""
        $summary += "================ 实际执行结果（由 run-tests.ps1 追加）================"
        $summary += ("验证时刻 : {0}" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"))
        if ($perClass.Count -gt 0) {
            foreach ($row in ($perClass | Sort-Object Class)) {
                $summary += ("  {0,-30} tests={1,-3} failures={2}  errors={3}" -f `
                    $row.Class, $row.Tests, $row.Fail, $row.Error)
            }
        } else {
            $summary += "  （没有任何 TEST-com.workspace.timetable.*.xml）"
        }
        $summary += ("TOTAL tests={0}  executed={1}  failures={2}  errors={3}  skipped={4}" -f `
            $total, $executed, $fails, $errors, $skipped)
        $summary += ("gradle exit = {0}" -f $gradleExit)
        Add-Content -Path $logPath -Value $summary -Encoding UTF8
    } catch {
        # 追加失败不影响测试结论，但必须让人看见「日志没写全」
        Write-Host "警告：统计摘要未能追加进日志（$($_.Exception.Message)）" -ForegroundColor Yellow
    }

    # 检查有没有「装载失败」的假 XML
    $fakeXml = Join-Path $resultsDir "TEST-Gradle#20Test#20Executor#201.xml"
    if (Test-Path $fakeXml) {
        Write-Host ""
        Write-Host "!! 检测到 'Gradle Test Executor' 级的错误 XML —— 说明测试类装载失败，不是断言失败。" -ForegroundColor Red
        $rawFake = Get-Content $fakeXml -Raw
        $missing = [regex]::Matches($rawFake, 'ClassNotFoundException: ([\w\.]+)') |
            ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique
        if ($missing) {
            Write-Host "   装载不到的类（前 5 个）：" -ForegroundColor Red
            $missing | Select-Object -First 5 | ForEach-Object { Write-Host "     - $_" -ForegroundColor Red }
        }
    }

    # ── 决定退出码，但**不在这里 exit** ────────────────────────────
    # `exit` 在 try 块里会终止整个管道，PowerShell 5.1 下 finally 的清理
    # 在某些路径上不可靠（实测曾留下 X:/Y:/Z: 三个 subst 映射）。
    # 因此：先把结论写成变量，统一在 try/finally 结束后再 exit。
    if ($executed -eq 0) {
        Write-Host ""
        Write-Host "[EXIT 2] 实际执行测试数 = 0：一个测试都没跑。这不是通过，是没跑！" -ForegroundColor Red
        Write-Host "         日志：$logPath" -ForegroundColor Red
        $script:finalExitCode = 2
    } elseif ($fails -gt 0 -or $errors -gt 0) {
        Write-Host ""
        Write-Host "[EXIT 1] 有失败：failures=$fails errors=$errors  （日志：$logPath）" -ForegroundColor Red
        $script:finalExitCode = 1
    } else {
        Write-Host ""
        Write-Host "[EXIT 0] 全部通过：实际执行 $executed 个测试，0 失败。" -ForegroundColor Green
        Write-Host "         日志：$logPath"
        $script:finalExitCode = 0
    }

} finally {
    # 无论成功失败都拆掉映射，绝不留在宿主上。
    # 注意 `subst X: /D` 里的盘符不带反斜杠；并**复核**是否真的拆掉了。
    if ($mapped) {
        # 语法要点：删除**必须写成 `subst X: /D`（盘符带冒号）**。
        # 写成 `subst X /D` 会报 `Invalid parameter - X`，映射拆不掉、静默残留。
        cmd /c "subst ${drive}: /D" 2>$null | Out-Null
        Start-Sleep -Milliseconds 400
        # 复核：**直接看盘符是否还存在**，比解析 `subst` 的文本输出可靠
        # （`subst` 的输出形如 `X:\: => <路径>`，用正则匹配容易被 `\` 与变量插值坑）。
        if (Test-Path "${drive}:\") {
            Start-Sleep -Milliseconds 600
            cmd /c "subst ${drive}: /D" 2>$null | Out-Null
            Start-Sleep -Milliseconds 400
        }
        if (Test-Path "${drive}:\") {
            Write-Host "警告：临时盘符 ${drive}: 未能拆除，请手动执行 subst ${drive}: /D" -ForegroundColor Yellow
        } else {
            Write-Host "已清理临时盘符 ${drive}:"
        }
    }
}

# 清理完成后再退出，确保映射一定被拆除
exit $script:finalExitCode
