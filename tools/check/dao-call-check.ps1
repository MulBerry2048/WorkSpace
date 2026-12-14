# DAO 调用静态交叉核对
#
# 归属：eng-lead/eng-b-domain。依据总组长要求固化为可重复执行的检查。
# 用途：改了 DAO 方法名/签名后，跑一次即可知道有没有仓储实现在调用已不存在的方法。
#       ——不必等 Gradle 编译，纯文本比对，几秒出结果，且在构建锁被占时也能跑。
#
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File .\dao-call-check.ps1
#   退出码 0 = 全部命中；1 = 有调用找不到定义（会逐条列出）
#
# 检查口径：
#   1. 从 domain/repository/impl/*.kt 与 system/**/*.kt 抽出全部 `<x>Dao.<method>(` 调用
#   2. 从 data/db/dao/*.kt 抽出全部 `fun <method>(`
#   3. 差集即为「调用了不存在的 DAO 方法」，逐个报出文件名与行号

param(
    [string]$RepoRoot = ""
)

$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    # 【路径定位：向上探测】
    # 本工程有两种布局，脚本必须都能适应：
    #   ① 交付后：脚本在 <仓库根>\tools\check\  → "自身/.git" 命中（仓库根是祖先之一）
    #   ② 会话期：脚本在 <对话目录>\临时\检查\  → 祖先链上没有 .git，
    #             .git 在 <对话目录>\仓库\.git（**兄弟目录，不是祖先**）
    # 所以每一层都要同时查 `自身\.git` 和 `自身\仓库\.git`。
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
$pkg = Join-Path $RepoRoot "app\src\main\java\com\workspace\timetable"
$daoDir = Join-Path $pkg "data\db\dao"

if (-not (Test-Path $daoDir)) {
    Write-Host "[FATAL] 找不到 DAO 目录：$daoDir" -ForegroundColor Red
    exit 1
}

$utf8 = [System.Text.Encoding]::UTF8

# ── 1. 收集 DAO 里全部方法名 ──────────────────────────────────
$defined = New-Object System.Collections.Generic.HashSet[string]
foreach ($f in Get-ChildItem $daoDir -Filter *.kt -File) {
    $text = [System.IO.File]::ReadAllText($f.FullName, $utf8)
    foreach ($m in [regex]::Matches($text, '\bfun\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(')) {
        [void]$defined.Add($m.Groups[1].Value)
    }
}

if ($defined.Count -eq 0) {
    Write-Host "[FATAL] 没解析到任何 DAO 方法，正则可能需要更新" -ForegroundColor Red
    exit 1
}

# ── 2. 收集调用点 ─────────────────────────────────────────────
$scanDirs = @(
    (Join-Path $pkg "domain\repository\impl"),
    (Join-Path $pkg "system")
) | Where-Object { Test-Path $_ }

# 变量名形如 todoDao / settingDao / dao / registryDao…
$callPattern = '\b([A-Za-z_][A-Za-z0-9_]*[Dd]ao|[A-Za-z_][A-Za-z0-9_]*Dao)\.([A-Za-z_][A-Za-z0-9_]*)\s*\('

$calls = @{}      # method -> list of "file:line"
$allMethods = New-Object System.Collections.Generic.HashSet[string]

foreach ($dir in $scanDirs) {
    foreach ($f in Get-ChildItem $dir -Recurse -Filter *.kt -File) {
        $rel = $f.FullName.Substring($pkg.Length).TrimStart('\', '/') -replace '\\', '/'
        $lines = [System.IO.File]::ReadAllLines($f.FullName, $utf8)
        for ($i = 0; $i -lt $lines.Length; $i++) {
            foreach ($m in [regex]::Matches($lines[$i], $callPattern)) {
                $method = $m.Groups[2].Value
                [void]$allMethods.Add($method)
                $key = $method
                if (-not $calls.ContainsKey($key)) {
                    $calls[$key] = New-Object System.Collections.Generic.List[string]
                }
                $calls[$key].Add(($rel + ":" + ($i + 1)))
            }
        }
    }
}

# ── 3. 比对 ──────────────────────────────────────────────────
Write-Host ""
Write-Host "DAO 已定义方法数：$($defined.Count)" -ForegroundColor Cyan
Write-Host "仓储/系统层调用到的不同方法数：$($allMethods.Count)" -ForegroundColor Cyan
Write-Host ""

$missing = @()
foreach ($method in ($allMethods | Sort-Object)) {
    if (-not $defined.Contains($method)) {
        $missing += $method
    }
}

if ($missing.Count -eq 0) {
    Write-Host "全部命中：0 处调用找不到定义 ✓" -ForegroundColor Green
    exit 0
} else {
    Write-Host "有 $($missing.Count) 个方法找不到定义 ✗" -ForegroundColor Red
    foreach ($method in $missing) {
        Write-Host "  $method" -ForegroundColor Red
        foreach ($loc in $calls[$method]) {
            Write-Host "      $loc" -ForegroundColor DarkGray
        }
    }
    exit 1
}
