# placeholder-check.ps1
#
# Machine cross-check for the placeholder ledger.
#
#   Truth source : app/src/main/java/com/workspace/timetable/ui/nav/ScreenBindings.kt
#   Ledger       : 临时/契约/placeholder-audit.md
#
# It parses every `composable<XxxRoute>` block of ScreenBindings.kt, decides whether that
# block still calls a `Placeholder*Page(...)` function, and then compares:
#   * the set of placeholder routes   vs. ledger rows marked [ ]
#   * the set of wired routes         vs. ledger rows marked [x]
#   * the "已接真实页面" / "仍是占位页" counts vs. the actual split
#
# Any mismatch exits 1: a hand-maintained ledger must not be able to drift away from code.
#
# MUST BE SAVED AS UTF-8 WITH BOM and must stay pure ASCII in its code: Windows
# PowerShell 5.1 decodes .ps1 without BOM as the legacy ANSI codepage, which mangles the
# Chinese path/ledger text this script has to read.
#
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File placeholder-check.ps1 `
#       -RepoRoot "E:\...\仓库" -LedgerPath "E:\...\临时\契约\placeholder-audit.md"

param(
    [Parameter(Mandatory = $false)]
    [string]$RepoRoot = "",

    [Parameter(Mandatory = $false)]
    [string]$LedgerPath = ""
)

$ErrorActionPreference = "Stop"

# ---- Resolve paths ---------------------------------------------------------
if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    # .../仓库/android/... -> walk up until a .git dir is found
    $probe = $PSScriptRoot
    $found = $null
    # 每一层同时查「自身\.git」与「自身\仓库\.git」：
    #   交付后脚本在 <仓库根>\tools\check\  → 祖先链上有 .git
    #   会话期脚本在 <对话目录>\临时\检查\  → 祖先链上没有，.git 在兄弟目录 仓库\
    for ($i = 0; $i -lt 12 -and $probe; $i++) {
        if (Test-Path (Join-Path $probe ".git")) { $found = $probe; break }
        $sibling = Join-Path $probe "仓库"
        if (Test-Path (Join-Path $sibling ".git")) { $found = $sibling; break }
        $parent = Split-Path $probe -Parent
        if ($parent -eq $probe) { break }
        $probe = $parent
    }
    if (-not $found) {
        Write-Host "ERROR: cannot locate repo root (.git). Pass -RepoRoot explicitly." -ForegroundColor Red
        exit 1
    }
    $RepoRoot = $found
}

$bindingsPath = Join-Path $RepoRoot "android\app\src\main\java\com\workspace\timetable\ui\nav\ScreenBindings.kt"

if ([string]::IsNullOrWhiteSpace($LedgerPath)) {
    # 【台账路径：双路径回退】
    # 交付后台账在 <仓库根>\tools\contracts\（永久位置）；
    # 会话期在 <仓库根>\..\临时\契约\（临时位置，归档时会被删）。
    # 两个都试，优先永久位置 —— 这样买方只拿到仓库也能跑通。
    $candidates = @(
        (Join-Path $RepoRoot "tools\contracts\placeholder-audit.md"),
        (Join-Path (Split-Path $RepoRoot -Parent) "临时\契约\placeholder-audit.md")
    )
    $LedgerPath = $candidates | Where-Object { Test-Path $_ } | Select-Object -First 1
    if (-not $LedgerPath) {
        Write-Host "[EXIT 3] 找不到台账 placeholder-audit.md，试过：" -ForegroundColor Red
        $candidates | ForEach-Object { Write-Host "         $_" -ForegroundColor DarkRed }
        exit 3
    }
}

Write-Host "repo   = $RepoRoot"
Write-Host "bindings = $bindingsPath"
Write-Host "ledger   = $LedgerPath"

if (-not (Test-Path $bindingsPath)) {
    Write-Host "ERROR: ScreenBindings.kt not found" -ForegroundColor Red
    exit 1
}
if (-not (Test-Path $LedgerPath)) {
    Write-Host "ERROR: placeholder-audit.md not found" -ForegroundColor Red
    exit 1
}

# ---- Parse ScreenBindings.kt ----------------------------------------------
# Read as UTF-8 (file has Chinese KDoc; default Get-Content would use ANSI).
$bindings = [System.IO.File]::ReadAllText($bindingsPath, [System.Text.Encoding]::UTF8)

# Every binding block starts at `composable<XxxRoute>(`. A block ends at the next such
# start (or EOF). Deciding "is this block a placeholder" = does it reference Placeholder*Page.
# NOTE: do NOT name this $matches - PowerShell has an automatic $Matches variable
# (case-insensitive), and assigning to it corrupts regex state.
$bindingMatches = [regex]::Matches($bindings, 'composable<(\w+)>\s*\(')
if ($bindingMatches.Count -eq 0) {
    Write-Host "ERROR: no composable<...> bindings parsed - pattern drift?" -ForegroundColor Red
    exit 1
}

$actual = @{}
$order = New-Object System.Collections.Generic.List[string]

for ($i = 0; $i -lt $bindingMatches.Count; $i++) {
    $route = $bindingMatches[$i].Groups[1].Value
    $start = $bindingMatches[$i].Index
    if ($i -lt $bindingMatches.Count - 1) {
        $end = $bindingMatches[$i + 1].Index
    } else {
        $end = $bindings.Length
    }
    $block = $bindings.Substring($start, $end - $start)
    $isPlaceholder = $block -match 'Placeholder\w*Page\s*\('
    $actual[$route] = -not $isPlaceholder
    $order.Add($route)
}

$actualReal = @($order | Where-Object { $actual[$_] })
$actualPlaceholder = @($order | Where-Object { -not $actual[$_] })

Write-Host ""
Write-Host "=== ACTUAL (from ScreenBindings.kt) ==="
foreach ($r in $order | Sort-Object) {
    $state = if ($actual[$r]) { "REAL" } else { "PLACEHOLDER" }
    Write-Host ("  {0,-28} {1}" -f $r, $state)
}
Write-Host ("  total={0}  real={1}  placeholder={2}" -f $order.Count, $actualReal.Count, $actualPlaceholder.Count)

# ---- Parse the ledger ------------------------------------------------------
$ledger = [System.IO.File]::ReadAllText($LedgerPath, [System.Text.Encoding]::UTF8)

# Rows look like:  | [x] | `RouteName` | ...   or   | [ ] | `RouteName` | ...
# Only the two per-route tables (主标签页 / 二级页) count. The coverage-audit section also
# uses `| [x] | `Name` |` rows for non-route items (ALL_ROUTE_CLASSES, dispatchRoute), so we
# slice the ledger to the region between 逐条清单 and 已接线明细.
$routeSectionStart = $ledger.IndexOf('逐条清单')
$routeSectionEnd = $ledger.IndexOf('已接线明细')
if ($routeSectionStart -lt 0) {
    Write-Host "ERROR: ledger section '逐条清单' not found - ledger structure drift?" -ForegroundColor Red
    exit 1
}
$routeSection = if ($routeSectionEnd -gt $routeSectionStart) {
    $ledger.Substring($routeSectionStart, $routeSectionEnd - $routeSectionStart)
} else {
    $ledger.Substring($routeSectionStart)
}

$rowMatches = [regex]::Matches($routeSection, '(?m)^\|\s*\[(x| )\]\s*\|\s*`(\w+)`')
$ledgerWired = New-Object System.Collections.Generic.List[string]
$ledgerPlaceholder = New-Object System.Collections.Generic.List[string]

foreach ($m in $rowMatches) {
    $mark = $m.Groups[1].Value
    $route = $m.Groups[2].Value
    if ($mark -eq 'x') { $ledgerWired.Add($route) } else { $ledgerPlaceholder.Add($route) }
}

Write-Host ""
Write-Host "=== LEDGER (from placeholder-audit.md) ==="
Write-Host ("  wired rows      = {0}" -f $ledgerWired.Count)
Write-Host ("  placeholder rows= {0}" -f $ledgerPlaceholder.Count)

# Ledger counts table: | **已接真实页面** | **22** |
$cntReal = $null
$cntPlaceholder = $null
$mReal = [regex]::Match($ledger, '已接真实页面\*{0,2}\s*\|\s*\*{0,2}(\d+)')
$mPh = [regex]::Match($ledger, '仍是占位页\*{0,2}\s*\|\s*\*{0,2}(\d+)')
if ($mReal.Success) { $cntReal = [int]$mReal.Groups[1].Value }
if ($mPh.Success) { $cntPlaceholder = [int]$mPh.Groups[1].Value }

Write-Host ("  count table     : 已接真实页面={0}  仍是占位页={1}" -f $cntReal, $cntPlaceholder)

# ---- Compare ---------------------------------------------------------------
$failures = New-Object System.Collections.Generic.List[string]

# 1. Route sets must match exactly (both directions).
$realMissingInLedger = @($actualReal | Where-Object { $ledgerWired -notcontains $_ })
$realMissingInCode = @($ledgerWired | Where-Object { $actualReal -notcontains $_ })

$phMissingInLedger = @($actualPlaceholder | Where-Object { $ledgerPlaceholder -notcontains $_ })
$phMissingInCode = @($ledgerPlaceholder | Where-Object { $actualPlaceholder -notcontains $_ })

foreach ($r in $realMissingInLedger) {
    $failures.Add("route $r is REAL in code but NOT marked [x] in ledger")
}
foreach ($r in $realMissingInCode) {
    $failures.Add("route $r is marked [x] in ledger but is a PLACEHOLDER in code")
}
foreach ($r in $phMissingInLedger) {
    $failures.Add("route $r is a PLACEHOLDER in code but NOT marked [ ] in ledger")
}
foreach ($r in $phMissingInCode) {
    $failures.Add("route $r is marked [ ] in ledger but is REAL in code")
}

# 2. Count table must match reality.
if ($null -eq $cntReal) {
    $failures.Add("ledger count row '已接真实页面' not found / unparsable")
} elseif ($cntReal -ne $actualReal.Count) {
    $failures.Add("ledger count says 已接真实页面=$cntReal but code has $($actualReal.Count)")
}
if ($null -eq $cntPlaceholder) {
    $failures.Add("ledger count row '仍是占位页' not found / unparsable")
} elseif ($cntPlaceholder -ne $actualPlaceholder.Count) {
    $failures.Add("ledger count says 仍是占位页=$cntPlaceholder but code has $($actualPlaceholder.Count)")
}

# 3. Ledger must cover all 23 routes total (no route silently dropped).
$ledgerTotal = $ledgerWired.Count + $ledgerPlaceholder.Count
if ($ledgerTotal -ne $order.Count) {
    $failures.Add("ledger covers $ledgerTotal routes but code binds $($order.Count)")
}

# ---- Report ---------------------------------------------------------------
Write-Host ""
if ($failures.Count -eq 0) {
    Write-Host "OK: ledger matches code (real=$($actualReal.Count), placeholder=$($actualPlaceholder.Count))" -ForegroundColor Green
    if ($actualPlaceholder.Count -gt 0) {
        Write-Host ("remaining placeholders: {0}" -f ($actualPlaceholder -join ", "))
    }
    exit 0
}

Write-Host "FAIL: ledger drifted from code" -ForegroundColor Red
foreach ($f in $failures) { Write-Host ("  - {0}" -f $f) -ForegroundColor Red }
exit 1
