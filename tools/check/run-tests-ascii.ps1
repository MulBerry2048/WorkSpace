# run-tests-ascii.ps1 —— 在 ASCII 路径副本里跑单元测试
#
# 归属：eng-lead/eng-a-core
#
# ═══════════════════════════════════════════════════════════════════════
# 【这不是 hack，是绕开一个已定位的环境缺陷】
#
# 主仓库路径含中文（E:\软件输出\DSHN\261213_课程表软件需求文档编写\仓库\android），
# 而本机 JDK 的 sun.jnu.encoding = GBK（code page 936）。
# JVM 用 sun.jnu.encoding 解码 classpath 里的文件路径，不是 file.encoding。
# Gradle 写 test worker 的 classpath 文件时内容为 UTF-8，worker 按 GBK 解码后路径全成乱码：
#     E:\\软件输出\\...  →  E:\\杞欢杈撳嚭\\...
# 于是 JVM 在这些不存在的路径下找不到任何测试类，报：
#     Caused by: java.lang.ClassNotFoundException: com.workspace.timetable.AppInfoVersionTest
# 而类其实编译得好好的（javap 能读出全部方法，class 文件就在 build 目录里）。
#
# 实测结论（2026-12-14）：
#   - 主仓库（中文路径）跑 :app:testDebugUnitTest → BUILD FAILED / ClassNotFoundException
#   - 同一份代码 copy 到 ASCII 路径跑同样的命令 → BUILD SUCCESSFUL / 19 用例全绿
#   - 在 jvmArgs 里加 -Dsun.jnu.encoding=UTF-8 **无效**：该属性在 VM init 阶段
#     由 launcher 从 OS locale 决定，命令行 -D 应用得太晚。
#
# 根因、排查过程与实测证据已记录在提交 4d16b91 的 message 与
# app/build.gradle.kts 的注释里。本脚本只是把这个已验证的流程固化，供全组复用。
#
# 想彻底解决（收尾期不建议做，会导致全组脚本硬编码的 build 路径失效）：
#   把整个工程克隆到纯 ASCII 路径，而不是只挪 buildDirectory。
# ═══════════════════════════════════════════════════════════════════════
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\run-tests-ascii.ps1"
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\run-tests-ascii.ps1" -Task ":app:testDebugUnitTest"
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\run-tests-ascii.ps1" -KeepCopy
#
# 退出码：
#   0  全部测试通过（BUILD SUCCESSFUL 且 0 failures / 0 errors）
#   1  有失败用例（编译通过，测试跑了但有 FAILED）
#   2  编译失败（kotlin/ksp 报错，测试根本没跑）
#   3  环境不成立（找不到工程 / gradlew / robocopy / adb 无关；或复制失败）
#
# 注意：脚本以 UTF-8 with BOM 保存。本机只有 PowerShell 5.1，
#       无 BOM 时会按 GBK 解析本文件里的中文，导致语法错误。

param(
    [string]$RepoRoot = "",
    # 留空则自动用 <系统临时目录>\_ws_verify（不写死盘符，换台机器也能跑）
    [string]$WorkDir  = "",
    [string]$Task     = ":app:testDebugUnitTest",
    [switch]$KeepCopy
)

$ErrorActionPreference = "Stop"
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$utf8Bom   = New-Object System.Text.UTF8Encoding($true)

# ═══════════════════════════════════════════════ 1) 定位工程
if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    # 【路径定位：向上探测 .git】
    # 旧写法取「脚本目录的上两级」当会话目录再拼 "仓库\android"，依赖脚本位于
    # <对话文件夹>\临时\检查\。脚本移到 仓库\tools\check\ 后会拼成 仓库\仓库\android → 失效。
    # 改成向上找 .git，放哪一层都能定位。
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

# ASCII 副本目录：默认放系统临时目录，**不写死盘符**
# （买方的盘符与本机不同，写死 E:\_ws_verify 会让脚本在别处直接失效）
if ([string]::IsNullOrWhiteSpace($WorkDir)) {
    $workRoot = if ($env:TEMP) { $env:TEMP } else { [System.IO.Path]::GetTempPath() }
    $WorkDir = Join-Path $workRoot "_ws_verify"
}

Write-Host "════════════════════════════════════════════════════════════"
Write-Host " run-tests-ascii.ps1  (ASCII 副本跑单测)"
Write-Host "════════════════════════════════════════════════════════════"
Write-Host "工程根: $RepoRoot"
Write-Host "副本根: $WorkDir"
Write-Host "任务:   $Task"

if (-not (Test-Path $RepoRoot)) {
    Write-Host "[EXIT 3] 工程目录不存在：$RepoRoot" -ForegroundColor Red
    exit 3
}
$gradlew = Join-Path $RepoRoot "gradlew.bat"
if (-not (Test-Path $gradlew)) {
    Write-Host "[EXIT 3] 找不到 gradlew.bat：$gradlew" -ForegroundColor Red
    exit 3
}
if (-not (Get-Command robocopy.exe -ErrorAction SilentlyContinue)) {
    Write-Host "[EXIT 3] 找不到 robocopy.exe" -ForegroundColor Red
    exit 3
}

# ═══════════════════════════════════════════════ 2) 清空副本（防残留污染）
# 【为什么必须清空】本工程反复出现「残留物让本次结果不可信」：
#   ① install -r 保留旧数据目录 → 误判「首次启动就有数据」
#   ② pm clear 不杀进程，@Volatile 单例持旧数据 → 误判「清库后仍有数据」
#   ③ test-results 残留 XML → 误判「跑了 N 个用例」
# 这里是第 ③ 类的预防：副本目录若残留上一轮的 build/，测试可能命中旧 class 或旧 XML。
if (Test-Path $WorkDir) {
    Write-Host "清空旧副本：$WorkDir"
    Remove-Item $WorkDir -Recurse -Force -ErrorAction SilentlyContinue
}
New-Item -ItemType Directory -Force -Path $WorkDir | Out-Null

$dst = Join-Path $WorkDir "android"

# ═══════════════════════════════════════════════ 3) robocopy 复制（排除产物）
# /E  含子目录（含空目录）
# /XD 排除 build / .gradle / .kotlin / .git —— 否则会复制几十万个中间文件，耗时且无意义
Write-Host "复制工程到 ASCII 路径（排除 build / .gradle / .kotlin / .git）..."
$roboArgs = @(
    "`"$RepoRoot`"", "`"$dst`"",
    "/E",
    "/XD", "build", ".gradle", ".kotlin", ".git",
    "/NFL", "/NDL", "/NJH", "/NJS", "/NP"
)
$roboLog = Join-Path $WorkDir "robocopy.log"
$roboOut = & robocopy.exe @roboArgs 2>&1
$roboCode = $LASTEXITCODE
$roboOut | Out-File -FilePath $roboLog -Encoding utf8 -Width 800
# robocopy 退出码：0-7 都算成功（1=复制了文件，2=有额外文件，3=1+2 …）
if ($roboCode -gt 7) {
    Write-Host "[EXIT 3] robocopy 失败，退出码 $roboCode，详见 $roboLog" -ForegroundColor Red
    exit 3
}
Write-Host "复制完成（robocopy 退出码 $roboCode 属正常）"

if (-not (Test-Path (Join-Path $dst "gradlew.bat"))) {
    Write-Host "[EXIT 3] 复制后找不到 gradlew.bat" -ForegroundColor Red
    exit 3
}

# ═══════════════════════════════════════════════ 4) 跑测试
$env:JAVA_HOME = "D:\D\app\JDK"
$log = Join-Path $WorkDir ("test-" + (Get-Date -Format "yyyyMMdd-HHmmss") + ".log")
$buildStart = Get-Date
Write-Host "开始构建：$Task"
$sw = [Diagnostics.Stopwatch]::StartNew()

Push-Location $dst
try {
    # 用 cmd 重定向：PowerShell 的管道会按控制台宽度折行，把每条 e: 砍在 119 字符
    cmd /c "gradlew.bat $Task --no-daemon --console=plain > `"$log`" 2>&1"
    $gradleExit = $LASTEXITCODE
} finally {
    Pop-Location
    $sw.Stop()
}

Write-Host ("构建耗时 {0:N0} 秒，gradle 退出码 {1}" -f $sw.Elapsed.TotalSeconds, $gradleExit)

# ═══════════════════════════════════════════════ 5) 解析结果
$lines = @()
if (Test-Path $log) { $lines = [System.IO.File]::ReadAllLines($log) }

$compileErrors = @($lines | Where-Object { $_ -match '^e: ' })
$buildOk = @($lines | Where-Object { $_ -match 'BUILD SUCCESSFUL' }).Count -gt 0

Write-Host ""
Write-Host "════════════════════════════════════════════════════════════"

# ── 过期提示：扫描期间是否有源文件被改动 ──────────────────────
# 本工程 6 人并行改代码，构建日志的有效期只有几十秒。
# 实测踩过一次：某次构建报 ProjectRepositoryImpl 缺 deleteProject，
# 而实现文件在构建完成后 49 秒就补上了 —— 若不复核 mtime 就去追别人，是一轮无意义往返。
# 这里在结果输出前统一提示，比事后人工核对可靠。
$staleFiles = @()
try {
    $mainSrc = Join-Path $RepoRoot "app\src\main\java"
    if (Test-Path $mainSrc) {
        $staleFiles = @(Get-ChildItem $mainSrc -Recurse -Filter *.kt -ErrorAction SilentlyContinue |
                        Where-Object { $_.LastWriteTime -gt $buildStart })
    }
} catch { }
if ($staleFiles.Count -gt 0) {
    Write-Host ""
    Write-Host ("⚠ 本次构建期间有 {0} 个 .kt 被改动（mtime 晚于构建开始 {1}）" -f $staleFiles.Count, $buildStart.ToString('HH:mm:ss')) -ForegroundColor Yellow
    Write-Host "   → 下面的结果可能已过期。若要下结论，请复跑一次；要报错误给他人，先核对该文件 mtime。" -ForegroundColor Yellow
    $staleFiles | Select-Object -First 8 | ForEach-Object {
        Write-Host ("     {0}  {1}" -f $_.LastWriteTime.ToString('HH:mm:ss'), $_.Name) -ForegroundColor DarkYellow
    }
}

if ($compileErrors.Count -gt 0) {
    Write-Host ("结果：编译失败，{0} 条错误" -f $compileErrors.Count) -ForegroundColor Red
    $compileErrors | Select-Object -First 15 | ForEach-Object {
        # 去掉长路径前缀，只留 timetable/ 之后的部分，便于阅读
        ($_ -replace '.*timetable/', 'timetable/')
    }
    Write-Host "日志：$log"
    Write-Host "════════════════════════════════════════════════════════════"
    exit 2
}

# 读 test-results XML（先清主仓库对应目录，避免把主仓库旧 XML 当成这次的结果）
$resDir = Join-Path $dst "app\build\test-results\testDebugUnitTest"
$xmlFiles = @()
if (Test-Path $resDir) { $xmlFiles = Get-ChildItem $resDir -Filter "TEST-*.xml" -ErrorAction SilentlyContinue }

$totalTests = 0; $totalFail = 0; $totalErr = 0; $totalSkip = 0
$failNames = @()
$suites = @()

foreach ($xf in $xmlFiles) {
    # ★ 新鲜度校验：XML 的 mtime 必须晚于本次构建开始时刻，
    #   否则它是上一轮的残留（本工程踩过这个坑）
    if ($xf.LastWriteTime -lt $buildStart) {
        Write-Host ("[跳过旧 XML] {0}（mtime {1} 早于构建开始 {2}）" -f $xf.Name, $xf.LastWriteTime, $buildStart) -ForegroundColor Yellow
        continue
    }
    try {
        [xml]$x = Get-Content $xf.FullName -Encoding UTF8
        $ts = $x.testsuite
        $totalTests += [int]$ts.tests
        $totalFail  += [int]$ts.failures
        $totalErr   += [int]$ts.errors
        $totalSkip  += [int]$ts.skipped
        $suites += [pscustomobject]@{
            Suite   = $ts.name
            Tests   = [int]$ts.tests
            Fails   = [int]$ts.failures
            Errors  = [int]$ts.errors
            Skipped = [int]$ts.skipped
        }
        foreach ($tc in @($ts.testcase)) {
            if ($tc.failure -or $tc.error) { $failNames += $tc.name }
        }
    } catch {
        Write-Host ("[XML 解析失败] {0}: {1}" -f $xf.Name, $_.Exception.Message) -ForegroundColor Yellow
    }
}

Write-Host ""
Write-Host "── 测试套件 ──────────────────────────────────────────────"
if ($suites.Count -eq 0) {
    Write-Host "(没有找到本次的测试结果 XML)" -ForegroundColor Yellow
} else {
    $suites | ForEach-Object {
        Write-Host ("  {0}" -f $_.Suite)
        Write-Host ("      tests={0}  failures={1}  errors={2}  skipped={3}" -f $_.Tests, $_.Fails, $_.Errors, $_.Skipped)
    }
}

Write-Host ""
Write-Host ("合计：tests={0}  failures={1}  errors={2}  skipped={3}" -f $totalTests, $totalFail, $totalErr, $totalSkip)

if ($failNames.Count -gt 0) {
    Write-Host "失败用例：" -ForegroundColor Red
    $failNames | ForEach-Object { Write-Host "  - $_" -ForegroundColor Red }
}

# ═══════════════════════════════════════════════ 6) 把证据复制回主仓库
$mainRes = Join-Path $RepoRoot "app\build\test-results\testDebugUnitTest"
$evidenceOk = $false
try {
    if ($xmlFiles.Count -gt 0) {
        New-Item -ItemType Directory -Force -Path $mainRes | Out-Null
        foreach ($xf in $xmlFiles) { Copy-Item $xf.FullName (Join-Path $mainRes $xf.Name) -Force }
        $evidenceOk = $true
    }
} catch {
    Write-Host ("[警告] XML 回拷失败：{0}" -f $_.Exception.Message) -ForegroundColor Yellow
}

# 6b) 另在主仓库 临时\构建日志\ 落一份完整摘要（含 19 个用例名），
#     这样证据在主仓库可查，不必依赖 E:\ 下的副本（副本跑完即删）。
$summaryOk = $false
$summaryPath = ""
try {
    # 摘要落盘位置：双路径回退
    #   ① 交付后位置：<仓库根>\..\临时\构建日志 —— 不存在（买方没有「临时/」）
    #   ② 回退位置：系统临时目录下的 workspace-check-logs
    # 这样买方拿到仓库（无「临时/」）时摘要也能落盘，不会因为建目录失败而中断。
    $convRoot = Split-Path -Parent (Split-Path -Parent $RepoRoot)   # 仓库\android → 仓库 → 对话文件夹
    $logDir = $null
    foreach ($cand in @(
        (Join-Path $convRoot "临时\构建日志"),
        (Join-Path $WorkDir "logs")
    )) {
        try {
            if (-not (Test-Path $cand)) { New-Item -ItemType Directory -Force -Path $cand | Out-Null }
            if (Test-Path $cand) { $logDir = $cand; break }
        } catch { }
    }
    if (-not $logDir) { $logDir = $WorkDir }
    if (-not (Test-Path $logDir)) { New-Item -ItemType Directory -Force -Path $logDir | Out-Null }
    $summaryPath = Join-Path $logDir ("ascii-test-" + (Get-Date -Format "yyyyMMdd-HHmmss") + ".log")

    $sb = New-Object System.Text.StringBuilder
    # ── 三样「缺一即无效」的元信息 + 自动作废自检 ──────────────────
    #
    # 为什么必须记这三样：
    # 本工程曾把「09:30 那次测试通过」当成「当前代码通过」引用了十几份报告，
    # 而那之后测试文件在 11:07 被改过、修复提交 4d16b91 在 11:14 才落地。
    # 结论是「曾经通过」，但被当成了「现在通过」。
    #
    # 光写「时刻 + commit」还要人去比对，不构成机制。
    # 所以这里让脚本自己算「被测源码 mtime 最大值」，
    # 若它晚于本次构建开始时刻 → 直接打「结果可能过期」。
    $headNow = ""
    try {
        Push-Location $RepoRoot
        $headNow = (& git rev-parse HEAD 2>$null | Select-Object -First 1)
        Pop-Location
    } catch { try { Pop-Location } catch { } }
    if ([string]::IsNullOrWhiteSpace($headNow)) { $headNow = "(git 不可用)" }

    $srcMaxMtime = $null
    try {
        $srcRoot = Join-Path $RepoRoot "app\src"
        if (Test-Path $srcRoot) {
            $newest = Get-ChildItem $srcRoot -Recurse -Filter *.kt -ErrorAction SilentlyContinue |
                      Sort-Object LastWriteTime -Descending | Select-Object -First 1
            if ($newest) { $srcMaxMtime = $newest.LastWriteTime }
        }
    } catch { }

    $staleWarn = ""
    if ($srcMaxMtime -and $srcMaxMtime -gt $buildStart) {
        $staleWarn = "⚠ 结果可能已过期：被测源码 mtime 最大值 $($srcMaxMtime.ToString('HH:mm:ss')) 晚于构建开始 $($buildStart.ToString('HH:mm:ss'))"
    }

    [void]$sb.AppendLine("# run-tests-ascii.ps1 运行摘要")
    [void]$sb.AppendLine("# ============================================================")
    [void]$sb.AppendLine("# 本摘要的三样元信息缺一即视为无效：")
    [void]$sb.AppendLine("#   ① 验证时刻（精确到秒）")
    [void]$sb.AppendLine("#   ② 当时 HEAD（代码变了结论就作废）")
    [void]$sb.AppendLine("#   ③ 被测源码 mtime 最大值（证明测的是定稿后的代码）")
    [void]$sb.AppendLine("# ============================================================")
    [void]$sb.AppendLine("验证时刻  : $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')")
    [void]$sb.AppendLine("当时 HEAD : $headNow")
    if ($srcMaxMtime) {
        [void]$sb.AppendLine("源码 mtime: $($srcMaxMtime.ToString('yyyy-MM-dd HH:mm:ss'))  (app\src 下最新 .kt)")
    } else {
        [void]$sb.AppendLine("源码 mtime: (无法获取)")
    }
    [void]$sb.AppendLine("构建开始  : $($buildStart.ToString('yyyy-MM-dd HH:mm:ss'))")
    if ($staleWarn) {
        [void]$sb.AppendLine("")
        [void]$sb.AppendLine("# ★★★ $staleWarn")
        [void]$sb.AppendLine("# ★★★ 处置：复跑一次；在此之前的任何「通过」结论不可用于交付说明。")
    } else {
        [void]$sb.AppendLine("新鲜度    : OK（源码 mtime 早于构建开始，测的是当前代码）")
    }
    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("# 【为什么在 ASCII 副本跑】主仓库路径含中文 + JDK sun.jnu.encoding=GBK，")
    [void]$sb.AppendLine("#   Gradle 写入 test worker 的 classpath 文件路径会乱码，JVM 找不到测试类。")
    [void]$sb.AppendLine("#   根因与实测证据见提交 4d16b91。这不是绕过问题，是绕开一个已定位的环境缺陷。")
    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("副本路径: $dst")
    [void]$sb.AppendLine("任务:     $Task")
    [void]$sb.AppendLine("命令:     gradlew.bat $Task --no-daemon --console=plain")
    [void]$sb.AppendLine("耗时:     $([math]::Round($sw.Elapsed.TotalSeconds,0)) 秒")
    [void]$sb.AppendLine("gradle 退出码: $gradleExit")
    [void]$sb.AppendLine("BUILD 成功: $buildOk")
    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("## 套件与用例")
    foreach ($s in $suites) {
        [void]$sb.AppendLine("")
        [void]$sb.AppendLine("$($s.Suite)")
        [void]$sb.AppendLine("  tests=$($s.Tests)  failures=$($s.Fails)  errors=$($s.Errors)  skipped=$($s.Skipped)")
    }
    foreach ($xf in $xmlFiles) {
        try {
            [xml]$x = Get-Content $xf.FullName -Encoding UTF8
            foreach ($tc in @($x.testsuite.testcase)) {
                $mark = if ($tc.failure -or $tc.error) { "FAIL" } else { "OK" }
                [void]$sb.AppendLine("    [$mark] $($tc.name)")
            }
        } catch { }
    }
    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("## 合计")
    [void]$sb.AppendLine("  tests=$totalTests  failures=$totalFail  errors=$totalErr  skipped=$totalSkip")
    if ($failNames.Count -gt 0) {
        [void]$sb.AppendLine("  失败用例: " + ($failNames -join ', '))
    }
    [void]$sb.AppendLine("")
    [void]$sb.AppendLine("## XML 三值（每套）")
    foreach ($s in $suites) {
        [void]$sb.AppendLine("  $($s.Suite): tests=$($s.Tests) failures=$($s.Fails) errors=$($s.Errors)")
    }
    [System.IO.File]::WriteAllText($summaryPath, $sb.ToString(), $utf8Bom)
    $summaryOk = $true
} catch {
    Write-Host ("[警告] 摘要落盘失败：{0}" -f $_.Exception.Message) -ForegroundColor Yellow
}

Write-Host ""
Write-Host "── 证据 ──────────────────────────────────────────────────"
Write-Host "  副本日志:  $log"
Write-Host ("  XML 回拷:  {0}  ({1})" -f $mainRes, $(if ($evidenceOk) { "已回拷" } else { "未回拷/无 XML" }))
Write-Host ("  摘要:      {0}  ({1})" -f $summaryPath, $(if ($summaryOk) { "已落盘" } else { "落盘失败" }))

# ═══════════════════════════════════════════════ 7) 清理副本
if (-not $KeepCopy) {
    Write-Host "清理副本：$WorkDir"
    Remove-Item $WorkDir -Recurse -Force -ErrorAction SilentlyContinue
} else {
    Write-Host "保留副本（-KeepCopy）：$WorkDir"
}

Write-Host "════════════════════════════════════════════════════════════"

# ═══════════════════════════════════════════════ 8) 退出码
if ($totalFail -gt 0 -or $totalErr -gt 0) {
    Write-Host "结果：有失败用例（exit 1）" -ForegroundColor Red
    exit 1
}
if (-not $buildOk) {
    Write-Host "结果：BUILD 未成功（exit 2）" -ForegroundColor Red
    exit 2
}
if ($totalTests -eq 0) {
    Write-Host "结果：BUILD 成功但没有任何测试用例被执行（exit 1）" -ForegroundColor Yellow
    exit 1
}
Write-Host ("结果：全部通过，{0} 个用例（exit 0）" -f $totalTests) -ForegroundColor Green
exit 0
