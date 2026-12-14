# build-guard.ps1 —— 构建的标准入口（内存与并发治理）
#
# 归属：eng-lead/eng-b-domain（复用，见复用表）
# 依据：总组长 10:14 实测 free 0.85GB / java 5 个共 2356MB，内存已成主问题：
#   Gradle 构建时间成倍增加、模拟器变卡装机验证不可靠、最坏 OOM 产出损坏 APK 或损坏增量缓存。
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\build-guard.ps1"
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\build-guard.ps1" -Task ":app:testDebugUnitTest"
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\build-guard.ps1" -Task ":app:assembleDebug" -Owner b
#
# exit code：
#   0 构建成功
#   1 构建失败（编译/KSP/测试失败）
#   2 构建锁被占（有人正在构建，立即退出，不等待）
#   3 内存不足（低于红线，立即退出，不排队）
#   4 环境错误（找不到工程 / 找不到 gradlew / 日志目录不可写）

param(
    [string]$RepoRoot = "",
    [string]$Task = ":app:compileDebugKotlin",
    [string]$Owner = "b",
    [double]$MinFreeGb = 1.8,
    [int]$ZombieMinutes = 20,
    [int]$ZombieLockMinutes = 15
)

$ErrorActionPreference = "Stop"
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

# ═══════════════════════════════════════════════════ 定位工程与日志目录
#
# 【命名规范（总组长要求）：不许用裸 $RepoRoot】
# 同一个 `$RepoRoot` 在本工程历史上有两种语义，已造成 3 次错误传递：
#   · arch-check 等      ：$RepoRoot = <仓库>\android   （指 android/）
#   · placeholder-check  ：$RepoRoot = <仓库>           （指仓库根）
# 现在统一用带语义后缀的变量，`$RepoRoot` 仅作临时别名并标注 deprecated：
#   $RepoDir    仓库根（含 .git 的那层）
#   $AndroidDir android/ 目录（含 gradlew.bat 的那层）
#   $SessionDir 会话目录（临时/ 所在的那层；交付后可能不存在，本脚本会自建）
#   $PkgDir     包根 com\workspace\timetable
if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    # 【双探测：每层同时查 自身\.git 与 自身\仓库\.git】
    # 本工程有两种布局：
    #   ① 交付后：脚本在 <仓库根>\tools\check\  → 祖先链上「自身\.git」命中
    #   ② 会话期：脚本在 <对话目录>\临时\检查\  → 祖先链上没有 .git，
    #             .git 在 「<对话目录>\仓库\.git」（**兄弟目录，不是祖先**）
    # 只向上探测 .git 在布局②必然失败，必须同时查兄弟目录。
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
        Write-Host "[ERROR] 找不到仓库根（从 $PSScriptRoot 向上探测 .git 失败，exit 4）" -ForegroundColor Red
        exit 4
    }
    $RepoDir = $repoRootFound
} else {
    # 调用方显式传了 -RepoRoot：兼容「传 android 目录」与「传仓库根」两种历史习惯
    $given = (Resolve-Path $RepoRoot -ErrorAction SilentlyContinue)
    if (-not $given) {
        Write-Host "[ERROR] 指定目录不存在：$RepoRoot（exit 4）" -ForegroundColor Red
        exit 4
    }
    $givenPath = $given.Path
    if (Test-Path (Join-Path $givenPath "gradlew.bat")) {
        # 传的是 android/
        $AndroidDir = $givenPath
        $RepoDir    = Split-Path $AndroidDir -Parent
    } else {
        # 传的是仓库根
        $RepoDir    = $givenPath
        $AndroidDir = Join-Path $RepoDir "android"
    }
}
if (-not $AndroidDir) { $AndroidDir = Join-Path $RepoDir "android" }
$SessionDir = Split-Path $RepoDir -Parent
$PkgDir     = Join-Path $AndroidDir "app\src\main\java\com\workspace\timetable"
$RepoRoot   = $AndroidDir   # @deprecated 仅为兼容旧代码，新代码请用 $RepoDir / $AndroidDir

if (-not (Test-Path $AndroidDir)) {
    Write-Host "[ERROR] 工程目录不存在：$AndroidDir（exit 4）" -ForegroundColor Red
    exit 4
}
$AndroidDir = (Resolve-Path $AndroidDir).Path
$gradlew = Join-Path $AndroidDir "gradlew.bat"
if (-not (Test-Path $gradlew)) {
    Write-Host "[ERROR] 找不到 gradlew.bat：$gradlew（exit 4）" -ForegroundColor Red
    exit 4
}

# 锁与日志：从 $SessionDir 派生，**找不到就自建**
# 交付后买方没有 临时/ 目录，必须能自建，否则第一次构建就失败。
$logDir  = Join-Path $SessionDir "临时\构建日志"
$lockDir = Join-Path $SessionDir "临时\构建锁"
try {
    foreach ($d in @($logDir, $lockDir)) {
        if (-not (Test-Path $d)) { New-Item -ItemType Directory -Force -Path $d | Out-Null }
    }
} catch {
    Write-Host "[ERROR] 日志/锁目录创建失败：$($_.Exception.Message)（exit 4）" -ForegroundColor Red
    exit 4
}
if (-not (Test-Path $logDir)) {
    Write-Host "[ERROR] 日志目录不可写：$logDir" -ForegroundColor Red
    exit 4
}

# ═══════════════════════════════════════════════════ 1) 抢全局构建锁
#
# 【为什么构建锁必须「全局单锁」，而提交锁是「每人一把」】
# Gradle 会真并发写同一个 build/ 目录与 KSP 输出目录。两人同时跑必然出现
#   java.nio.file.FileAlreadyExistsException: ...TimetableDao_Impl.java
#   java.io.StreamCorruptedException: unexpected EOF in middle of data block
# （eng-c-design 实测三次，其中 StreamCorruptedException 会留下半截 KSP 缓存，
#   后续构建全部失败，只能手动删 build/ksp 目录）。
# 而 git 提交是短窗口操作，只要用「精确 add + restore --staged」模板就不会互相污染，
# 因此提交锁按人分（临时/提交锁/<成员>.lock），允许并行排队。
$lock = Join-Path $lockDir "GLOBAL.lock"
try {
    New-Item $lock -ItemType File -ErrorAction Stop | Out-Null
} catch {
    $holder = ""
    try { $holder = (Get-Content $lock -Raw -ErrorAction SilentlyContinue) } catch { }
    Write-Host "有人正在构建，退出（exit 2）。锁文件内容：$holder" -ForegroundColor Yellow

    # ═══════════════════════════════════════════════ 僵尸锁告警（不改退出码）
    #
    # 【为什么需要这条告警】
    # `exit 4` 的语义是「环境不成立」（工程目录不存在 / 找不到 gradlew），
    # 而「锁文件残留、持有者已退出」不属环境不成立，仍是「有人正在构建」的语义 → 必须 exit 2。
    # 但若锁真的成了僵尸，后面所有人都会一直 exit 2，且不知道为什么——所以要有告警。
    #
    # 【为什么只告警、不自动清理】
    # 总组长定的原则「不删别人的锁」。自动删除的风险是：持有者可能只是还没写锁内容
    # （我们已实测过「锁文件存在但内容为空」的瞬间），或 Java 进程恰好在这一瞬还没起来。
    # 误删一把正在使用的锁，会让两个构建并发写 KSP 输出目录，产生
    # StreamCorruptedException 并使后续全部构建失败——代价远大于等一会儿。
    # 因此这里只打印提示，由人确认后自行删除。
    # 【空内容窗口的判据修正（总组长 10:39 指示）】
    # 从「抢锁成功」到「写入锁内容」之间有几秒内容为空。实测过「锁文件存在但内容为空」的瞬间，
    # 我自己也遇到过（看到 b @ 10:37:51 的锁以为是残留，其实那个实例正在跑）。
    # 因此：**空内容 + age < 2 分钟 → 视为「正在启动」，绝不当僵尸锁告警**，
    # 否则会在最正常的启动瞬间误报，把「正在正常抢锁的人」说成僵尸。
    $isEmptyContent = [string]::IsNullOrWhiteSpace($holder)
    $startupWindowMin = 2.0
    try {
        $lockItem = Get-Item $lock -ErrorAction Stop
        $lockAgeMin = ((Get-Date) - $lockItem.LastWriteTime).TotalMinutes
        $javaCount = @(Get-Process java -ErrorAction SilentlyContinue).Count

        if ($isEmptyContent -and $lockAgeMin -lt $startupWindowMin) {
            # 正在启动：空内容 + 很新 → 正常，不告警
            Write-Host ("   （锁内容为空但仅存在 {0:N1} 分钟 < {1} 分钟，视为「正在启动」，不是僵尸锁）" -f $lockAgeMin, $startupWindowMin) -ForegroundColor DarkGray
        } elseif ($lockAgeMin -gt $ZombieLockMinutes -and $javaCount -eq 0) {
            Write-Host ""
            Write-Host ("⚠ 疑似僵尸锁：{0}" -f $(if ($isEmptyContent) { "(空内容)" } else { $holder -replace "`r?`n", " / " })) -ForegroundColor Magenta
            Write-Host ("   已存在 {0:N1} 分钟（阈值 {1} 分钟），但当前 java 进程数 = 0。" -f $lockAgeMin, $ZombieLockMinutes) -ForegroundColor Magenta
            Write-Host "   请人工确认持有者确实已退出后再删除：" -ForegroundColor Magenta
            Write-Host ("     Remove-Item `"{0}`"" -f $lock) -ForegroundColor Magenta
            Write-Host "   本脚本不会自动删除（不删别人的锁）。仍以 exit 2 退出。" -ForegroundColor Magenta
            Write-Host ""
        } elseif ($lockAgeMin -gt $ZombieLockMinutes) {
            Write-Host ("   （锁已存在 {0:N1} 分钟，但检测到 {1} 个 java 进程在跑，视为正常构建，不是僵尸锁）" -f $lockAgeMin, $javaCount) -ForegroundColor DarkGray
        } else {
            Write-Host ("   （锁已存在 {0:N1} 分钟，未达僵尸阈值 {1} 分钟）" -f $lockAgeMin, $ZombieLockMinutes) -ForegroundColor DarkGray
        }
    } catch {
        # 锁在读完前一瞬被释放：属正常竞争，不必告警
    }
    exit 2
}

try {
    # ═══════════════════════════════════════════════ 2) 内存预检
    #
    # 【为什么 exit 3 而不是排队等内存释放】
    # 总组长原话：「排队的人会一直占着代理上下文，而放弃的人可以先去写代码。」
    # 排队等待还会造成「所有人都在等同一个锁」的活锁，实际吞吐更低。
    #
    # 【默认阈值 1.8GB 的来历（公式，不是拍的）】
    #   实测构建峰值        1.8 – 2.0 GB（单个 Gradle 进程可达 1143 MB）
    # + 系统与模拟器余量     1.0 GB
    # + 代理体系占用         2.9 GB（15 个 DSH 进程）
    # ─────────────────────────────────
    # = 最低安全启动需求     2.5 GB
    #
    # 注意：上面的 2.5GB 是「全系统可用内存」口径的低限；本脚本的 1.8GB 是
    # 「FreePhysicalMemory 读数」口径（Windows 会把一部分算进 standby/cache），
    # 两者不是同一测量口径。实测表明 FreePhysicalMemory < 1.8GB 时构建极易 OOM，
    # 因此以 1.8 作为放弃阈值；需要更保守时用 -MinFreeGb 2.5。
    $os = Get-CimInstance Win32_OperatingSystem
    $freeGb = $os.FreePhysicalMemory / 1MB
    if ($freeGb -lt $MinFreeGb) {
        Write-Host ("内存不足：{0:N2} GB < {1:N2} GB，放弃本次构建（exit 3）" -f $freeGb, $MinFreeGb) -ForegroundColor Yellow
        Write-Host "建议：先去写代码，等别人构建完内存回落再跑。" -ForegroundColor Yellow
        exit 3
    }
    Write-Host ("内存预检通过：free {0:N2} GB" -f $freeGb) -ForegroundColor Green

    # ═══════════════════════════════════════════════ 3) 僵尸 java 检测（只报告，不杀）
    #
    # 【为什么只报告不杀】
    # 「运行超过 20 分钟」无法区分「卡死的构建」与「正在编译大模块」。
    # 杀错会留下损坏的 KSP 缓存（见上 StreamCorruptedException），代价远大于收益。
    # 因此这里只打印可疑进程，由人判断。
    $now = Get-Date
    $suspects = @()
    foreach ($p in (Get-Process java -ErrorAction SilentlyContinue)) {
        if (-not $p.StartTime) { continue }
        $mins = ($now - $p.StartTime).TotalMinutes
        if ($mins -ge $ZombieMinutes) {
            $suspects += [pscustomobject]@{
                Id       = $p.Id
                Minutes  = [math]::Round($mins, 1)
                MemoryMb = [math]::Round($p.WorkingSet64 / 1MB, 0)
            }
        }
    }
    if ($suspects.Count -gt 0) {
        Write-Host ""
        Write-Host "可疑 java 进程（运行 ≥ $ZombieMinutes 分钟，仅报告不杀，请人工判断）：" -ForegroundColor Yellow
        foreach ($s in $suspects) {
            Write-Host ("  PID {0,-7} 已运行 {1,6} 分钟  占用 {2,6} MB" -f $s.Id, $s.Minutes, $s.MemoryMb) -ForegroundColor Yellow
        }
        Write-Host "  若确认是卡死构建：请它的人自己 .\gradlew.bat --stop（不要杀别人的进程）" -ForegroundColor Yellow
        Write-Host ""
    }

    # ═══════════════════════════════════════════════ 4) 写锁内容（便于诊断谁在跑）
    $stamp = Get-Date -Format "yyyyMMdd-HHmmss"
    $log = Join-Path $logDir "guard-$Owner-$stamp.log"
    $lockContent = "$Owner @ $(Get-Date -Format 'HH:mm:ss') $Task`nlog: $log"
    [System.IO.File]::WriteAllText($lock, $lockContent, $utf8NoBom)

    Write-Host "开始构建：$Task（owner=$Owner）" -ForegroundColor Cyan
    Write-Host "日志：$log" -ForegroundColor DarkGray

    # 活跃代理数：抢锁困难的直接原因是「N 个代理抢 1 把锁」，
    # 把 N 打进日志与锁内容，事后能判断「某次构建为什么等了这么久」。
    $agentCount = @(Get-Process -Name 'DSH NEXT' -ErrorAction SilentlyContinue).Count
    Write-Host "活跃代理进程数（DSH NEXT）：$agentCount" -ForegroundColor DarkGray

    # ═══════════════════════════════════════════════ 5) 跑构建
    #
    # 【为什么必须 cmd /c 重定向，不用 Out-File / Tee-Object】
    # PowerShell 的 Out-File 会按控制台宽度折行，实测把所有 `e: file:...` 行硬切在 119 字符，
    # 中文路径与错误正文被切断，读不出诊断。cmd /c 的原生重定向不折行。
    $env:JAVA_HOME = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "D:\D\app\JDK" }
    Push-Location $RepoRoot
    try {
        $cmd = "gradlew.bat $Task --no-daemon --console=plain > `"$log`" 2>&1"
        cmd /c $cmd
        $buildExit = $LASTEXITCODE
    } finally {
        Pop-Location
    }

    # ═══════════════════════════════════════════════ 6) 摘要
    Write-Host ""
    Write-Host "══════════════════════════════════════════════════" -ForegroundColor Cyan
    if (-not (Test-Path $log)) {
        Write-Host "[ERROR] 没有产生日志文件：$log" -ForegroundColor Red
        exit 4
    }
    $raw = [System.IO.File]::ReadAllText($log, [System.Text.Encoding]::UTF8)

    # 日志头部补一行环境快照（便于事后复盘：这次构建是在多少代理、多少内存下跑的）
    $header = @(
        "# build-guard 环境快照",
        "# owner=$Owner  task=$Task",
        "# 开始时刻=$stamp",
        "# 活跃代理进程数（DSH NEXT）=$agentCount",
        "# 构建前可用内存=$([math]::Round($freeGb,2)) GB",
        "# 僵尸 java 可疑数=$($suspects.Count)（阈值 $ZombieMinutes 分钟）",
        ""
    ) -join "`r`n"
    [System.IO.File]::WriteAllText($log, $header + $raw, $utf8NoBom)

    $ok = $raw -match "BUILD SUCCESSFUL"
    if ($ok) {
        Write-Host "结果：BUILD SUCCESSFUL ✓" -ForegroundColor Green
        # 打印耗时行
        foreach ($m in [regex]::Matches($raw, "BUILD SUCCESSFUL in [^\r\n]+")) {
            Write-Host ("  " + $m.Value) -ForegroundColor Green
        }
        Write-Host "══════════════════════════════════════════════════" -ForegroundColor Cyan
        exit 0
    }

    Write-Host "结果：BUILD FAILED ✗" -ForegroundColor Red
    foreach ($m in [regex]::Matches($raw, "BUILD FAILED in [^\r\n]+")) {
        Write-Host ("  " + $m.Value) -ForegroundColor Red
    }

    # ── 按 owner 分文件统计 ──────────────────────────────────
    #
    # owner 归属表（eng-a-core 定的口径）：
    #   ui/screens/course/**        -> d2
    #   ui/screens/timetable/**     -> d1
    #   ui/screens/todo/**          -> f
    #   ui/screens/plan/**          -> e
    #   ui/screens/profile/**       -> h
    #   system/** + domain/**       -> b
    #   ui/tokens/** + ui/common/** -> c-design
    #   data/** + core/** + res/** + App.kt + MainActivity.kt + ui/startup/** -> a-core
    #   ui/nav/**                   -> g-nav
    #   其他 ui/**                  -> ui
    function Get-Owner([string]$path) {
        if ($path -like "ui/screens/course/*") { return "d2" }
        if ($path -like "ui/screens/timetable/*") { return "d1" }
        if ($path -like "ui/screens/todo/*") { return "f" }
        if ($path -like "ui/screens/plan/*") { return "e" }
        if ($path -like "ui/screens/profile/*") { return "h" }
        if ($path -like "system/*" -or $path -like "domain/*" -or $path -like "di/*") { return "b" }
        if ($path -like "ui/tokens/*" -or $path -like "ui/common/*") { return "c-design" }
        if ($path -like "ui/nav/*") { return "g-nav" }
        if ($path -like "data/*" -or $path -like "core/*" -or $path -like "res/*") { return "a-core" }
        if ($path -like "ui/startup/*") { return "a-core" }
        if ($path -eq "App.kt" -or $path -eq "MainActivity.kt") { return "a-core" }
        if ($path -like "ui/*") { return "ui" }
        return "other"
    }

    # 抽出所有 "e: file:///...timetable/<相对路径>.kt:<行>:<列> <消息>"
    # 中文路径在日志里是 UTF-8，用 /timetable/ 之后的相对路径定位，避开中文段。
    $ownerCount = @{}
    $fileCount = @{}
    $totalErrors = 0

    # 先按行扫 Kotlin 错误（这类有文件路径）
    foreach ($line in ($raw -split "`r?`n")) {
        if ($line -notmatch "^e: file:") { continue }
        $totalErrors++
        $m = [regex]::Match($line, "timetable/(.+?\.kt):(\d+)")
        if ($m.Success) {
            $rel = $m.Groups[1].Value
            if ($fileCount.ContainsKey($rel)) { $fileCount[$rel]++ } else { $fileCount[$rel] = 1 }
            $o = Get-Owner $rel
            if ($ownerCount.ContainsKey($o)) { $ownerCount[$o]++ } else { $ownerCount[$o] = 1 }
        } else {
            if ($ownerCount.ContainsKey("unparsed")) { $ownerCount["unparsed"]++ } else { $ownerCount["unparsed"] = 1 }
        }
    }

    # KSP 错误没有文件路径，从 Dependency trace 的包名归属
    #   => element (CLASS): com.workspace.timetable.<包>.<类>
    $kspBlocks = [regex]::Matches($raw, "e: \[ksp\][^\r\n]*")
    if ($kspBlocks.Count -gt 0) {
        Write-Host ""
        Write-Host "KSP 阶段错误：$($kspBlocks.Count) 条（无文件路径，按 Dependency trace 的包名归属）" -ForegroundColor Magenta
        foreach ($t in [regex]::Matches($raw, "element \(CLASS\): com\.workspace\.timetable\.([a-zA-Z0-9_.]+)")) {
            $fq = $t.Groups[1].Value
            $seg = ($fq -split '\.')[0]
            $o = switch ($seg) {
                "system" { "b" }
                "domain" { "b" }
                "di" { "b" }
                "data" { "a-core" }
                "core" { "a-core" }
                "ui" { "ui" }
                default { "other" }
            }
            if ($ownerCount.ContainsKey($o)) { $ownerCount[$o]++ } else { $ownerCount[$o] = 1 }
        }
    }

    Write-Host ""
    Write-Host "错误总数（e: file: 行）：$totalErrors" -ForegroundColor Red
    if ($kspBlocks.Count -gt 0) {
        Write-Host "KSP 错误：$($kspBlocks.Count) 条" -ForegroundColor Magenta
    }

    Write-Host ""
    Write-Host "── 按文件统计（降序） ─────────────────────────" -ForegroundColor Cyan
    $fileCount.GetEnumerator() | Sort-Object Value -Descending | ForEach-Object {
        Write-Host ("  {0,4}  {1}" -f $_.Value, $_.Key)
    }

    Write-Host ""
    Write-Host "── 按 owner 统计 ─────────────────────────────" -ForegroundColor Cyan
    $ownerCount.GetEnumerator() | Sort-Object Value -Descending | ForEach-Object {
        Write-Host ("  {0,-10} {1,4} 条" -f $_.Key, $_.Value)
    }

    # 产出 errors-<owner>.log（每人一个，便于直接贴给责任人）
    foreach ($o in $ownerCount.Keys) {
        if ($o -eq "unparsed" -or $o -eq "other") { continue }
        $ownerLines = @()
        foreach ($line in ($raw -split "`r?`n")) {
            if ($line -notmatch "^e: file:") { continue }
            $m = [regex]::Match($line, "timetable/(.+?\.kt):")
            if ($m.Success -and (Get-Owner $m.Groups[1].Value) -eq $o) {
                # 只保留相对路径与诊断正文，去掉冗长的绝对路径前缀
                $ownerLines += ($line -replace "^e: file:///[^ ]*?/timetable/", "e: ")
            }
        }
        if ($ownerLines.Count -gt 0) {
            $outFile = Join-Path $logDir ("errors-{0}-{1}.log" -f $o, $stamp)
            [System.IO.File]::WriteAllText($outFile, ($ownerLines -join "`r`n"), $utf8NoBom)
            Write-Host ("  -> 已写 {0}（{1} 条）" -f $outFile, $ownerLines.Count) -ForegroundColor DarkGray
        }
    }

    Write-Host "══════════════════════════════════════════════════" -ForegroundColor Cyan
    exit 1
} finally {
    Remove-Item $lock -ErrorAction SilentlyContinue
}
