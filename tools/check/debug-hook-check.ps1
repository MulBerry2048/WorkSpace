# debug-hook-check.ps1 —— 「debug 测试钩子不进 release 包」的静态断言（L1，不占构建锁）
#
# ═══════════════════════════════════════════════════════════════════════════
# 本脚本回答一个问题：**`DebugWriteReceiver` / `DebugWriteOps` 会不会被
# 打进 release 包？**
#
# 判据是「编译期 sourceSet 隔离」，不是「运行期 if 判断」。两种做法的差别：
#   · sourceSet 隔离（本项目采用）：文件在 app/src/debug/，release 变体根本
#     不编译它 → release 包里**没有这个类**；
#   · 运行期判断（被否掉）：文件在 src/main/，用 if (BuildConfig.DEBUG) 包一层
#     → 类**仍在** release 包里，反编译可见，也可被动态改标志绕过。
#
# 因此本脚本查三件事：
#   ① 钩子文件只在 src/debug/ 下，**src/main 与 src/release 里零副本**；
#   ② **src/main 里没有任何代码引用 `com.workspace.timetable.debug`**
#      （一旦有引用，release 编译会失败——这是好事，但也要提前发现）；
#   ③ 钩子的 action / 类名在 `src/main/AndroidManifest.xml` 里**不出现**
#      （出现即意味着 release 也会注册它）。
#
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File tools\check\debug-hook-check.ps1
# exit code：0 全部通过 / 1 发现泄漏 / 4 环境错误
# ═══════════════════════════════════════════════════════════════════════════

param(
    [string]$RepoRoot = ""
)

$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    # 向上探测仓库根（脚本可能在 <仓库>/tools/check/ 或 <对话>/仓库/tools/check/）
    $dir = $PSScriptRoot
    while ($dir -and -not (Test-Path (Join-Path $dir "android\app\build.gradle.kts"))) {
        $parent = Split-Path $dir -Parent
        if ($parent -eq $dir -or [string]::IsNullOrWhiteSpace($parent)) { break }
        $dir = $parent
    }
    $RepoRoot = $dir
}

if ([string]::IsNullOrWhiteSpace($RepoRoot) -or -not (Test-Path (Join-Path $RepoRoot "android\app\build.gradle.kts"))) {
    Write-Host "[EXIT 4] 定位不到仓库根（找不到 android\app\build.gradle.kts）" -ForegroundColor Red
    exit 4
}

$srcRoot = Join-Path $RepoRoot "android\app\src"
$mainDir = Join-Path $srcRoot "main"
$debugDir = Join-Path $srcRoot "debug"
$releaseDir = Join-Path $srcRoot "release"

Write-Host "仓库根 : $RepoRoot"
Write-Host "源码根 : $srcRoot"
Write-Host ""

$bad = @()

# ─────────────────────────────────────────────────────────────
# ① 钩子文件只在 src/debug/ 下
# ─────────────────────────────────────────────────────────────
Write-Host "[1] 钩子文件位置"

$hookNames = @('DebugWriteOps.kt', 'DebugWriteReceiver.kt')
foreach ($n in $hookNames) {
    $inDebug = Get-ChildItem -Path $debugDir -Recurse -Filter $n -File -ErrorAction SilentlyContinue
    if (-not $inDebug) {
        $bad += "src/debug 下找不到 $n（钩子没落地，或放错了 sourceSet）"
        Write-Host "    $n : 缺失 ❌"
        continue
    }
    Write-Host ("    {0} : src/debug 内 {1} 处 ✅" -f $n, $inDebug.Count)
}

# main / release 里出现同名文件 = 泄漏（会被编进对应变体）
foreach ($n in $hookNames) {
    foreach ($d in @($mainDir, $releaseDir)) {
        if (-not (Test-Path $d)) { continue }
        $found = Get-ChildItem -Path $d -Recurse -Filter $n -File -ErrorAction SilentlyContinue
        if ($found) {
            $bad += "$n 出现在了 $(Split-Path $d -Leaf)/ 下（应只在 debug/）：$($found[0].FullName)"
        }
    }
}
if ($bad.Count -eq 0) { Write-Host "    main/ 与 release/ 下无同名副本 ✅" }

# ─────────────────────────────────────────────────────────────
# ② src/main 里不得引用 debug 包
# ─────────────────────────────────────────────────────────────
Write-Host ""
Write-Host "[2] src/main 是否引用 com.workspace.timetable.debug"

$mainRefs = Get-ChildItem -Path $mainDir -Recurse -Filter *.kt -File |
    Select-String -Pattern 'com\.workspace\.timetable\.debug' -ErrorAction SilentlyContinue

if ($mainRefs) {
    foreach ($m in $mainRefs) {
        $bad += "src/main 引用了 debug 包：$(Split-Path $m.Path -Leaf):$($m.LineNumber)  $($m.Line.Trim())"
    }
    Write-Host "    发现 $($mainRefs.Count) 处引用 ❌"
} else {
    Write-Host "    零引用 ✅（release 编译不会碰到 debug 包）"
}

# 另外查 release sourceSet（若存在）
if (Test-Path $releaseDir) {
    $relRefs = Get-ChildItem -Path $releaseDir -Recurse -Filter *.kt -File |
        Select-String -Pattern 'com\.workspace\.timetable\.debug' -ErrorAction SilentlyContinue
    if ($relRefs) {
        foreach ($m in $relRefs) {
            $bad += "src/release 引用了 debug 包：$(Split-Path $m.Path -Leaf):$($m.LineNumber)"
        }
        Write-Host "    src/release 有 $($relRefs.Count) 处引用 ❌"
    } else {
        Write-Host "    src/release 零引用 ✅"
    }
} else {
    Write-Host "    （无 src/release，跳过）"
}

# ─────────────────────────────────────────────────────────────
# ③ main manifest 不得声明钩子
# ─────────────────────────────────────────────────────────────
Write-Host ""
Write-Host "[3] src/main/AndroidManifest.xml 是否声明了钩子"

$mainManifest = Join-Path $mainDir "AndroidManifest.xml"
if (-not (Test-Path $mainManifest)) {
    $bad += "找不到 src/main/AndroidManifest.xml"
} else {
    $mf = Get-Content $mainManifest -Raw
    $hits = @()
    if ($mf -match 'DebugWriteReceiver') { $hits += 'DebugWriteReceiver' }
    if ($mf -match 'DEBUG_WRITE')        { $hits += 'DEBUG_WRITE' }
    if ($mf -match 'timetable\.debug')   { $hits += 'timetable.debug' }

    if ($hits.Count -gt 0) {
        $bad += "src/main/AndroidManifest.xml 含钩子声明：$($hits -join ', ')（release 也会注册它）"
        Write-Host "    命中 $($hits -join ', ') ❌"
    } else {
        Write-Host "    零命中 ✅"
    }
}

# ─────────────────────────────────────────────────────────────
# ④ 正向确认：debug manifest 确实声明了它
# ─────────────────────────────────────────────────────────────
Write-Host ""
Write-Host "[4] src/debug/AndroidManifest.xml 是否声明了钩子（正向断言）"

$dbgManifest = Join-Path $debugDir "AndroidManifest.xml"
if (-not (Test-Path $dbgManifest)) {
    $bad += "src/debug/AndroidManifest.xml 不存在（receiver 不会被注册，钩子无法触发）"
} else {
    $dm = Get-Content $dbgManifest -Raw
    $okClass = $dm -match 'DebugWriteReceiver'
    $okAct   = $dm -match 'com\.workspace\.timetable\.DEBUG_WRITE'
    if ($okClass -and $okAct) {
        Write-Host "    类名 + action 均声明 ✅"
    } else {
        $bad += "src/debug/AndroidManifest.xml 缺类名或 action（class=$okClass action=$okAct）"
        Write-Host "    类名=$okClass action=$okAct ❌"
    }
}

# ─────────────────────────────────────────────────────────────
# 汇总
# ─────────────────────────────────────────────────────────────
Write-Host ""
if ($bad.Count -gt 0) {
    Write-Host "──── 失败明细 ────" -ForegroundColor Red
    foreach ($b in $bad) { Write-Host "  · $b" -ForegroundColor Red }
    Write-Host ""
    Write-Host "[EXIT 1] debug 钩子隔离检查未通过（存在泄漏或未落地）" -ForegroundColor Red
    exit 1
}

Write-Host "[EXIT 0] 隔离检查通过：钩子只在 src/debug，main/release 零引用，main manifest 零声明"
exit 0
