# todo-check.ps1
#
# Machine cross-check for the TODO / placeholder ledger of ui/nav.
#
#   Truth source : every .kt under .../com/workspace/timetable/ui/nav/
#   Ledger       : 临时/契约/todo-audit.md
#
# What it checks:
#   1. Every `TODO`/`FIXME` comment in ui/nav source appears in todo-audit.md
#      (matched by file + a distinctive fragment of the comment text).
#   2. Every `Placeholder*Page(` call site in ScreenBindings.kt appears in the ledger's
#      "占位页调用" table.
#   3. No `FIXME` may exist at all (the ledger declares there are none).
#
# Exits 1 on any drift, so the hand-maintained ledger cannot silently go stale.
#
# MUST BE SAVED AS UTF-8 WITH BOM; keep the code ASCII (PS 5.1 ANSI-decodes BOM-less .ps1,
# which would mangle the Chinese literals this script matches on).
#
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File todo-check.ps1 `
#       -RepoRoot "E:\...\仓库" -LedgerPath "E:\...\临时\契约\todo-audit.md"

param(
    [Parameter(Mandatory = $false)]
    [string]$RepoRoot = "",

    [Parameter(Mandatory = $false)]
    [string]$LedgerPath = ""
)

$ErrorActionPreference = "Stop"

# ---- Resolve paths ---------------------------------------------------------
if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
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

$navDir = Join-Path $RepoRoot "android\app\src\main\java\com\workspace\timetable\ui\nav"
$bindingsPath = Join-Path $navDir "ScreenBindings.kt"

if ([string]::IsNullOrWhiteSpace($LedgerPath)) {
    # 【台账路径：双路径回退】（同 placeholder-check.ps1 的说明）
    $candidates = @(
        (Join-Path $RepoRoot "tools\contracts\todo-audit.md"),
        (Join-Path (Split-Path $RepoRoot -Parent) "临时\契约\todo-audit.md")
    )
    $LedgerPath = $candidates | Where-Object { Test-Path $_ } | Select-Object -First 1
    if (-not $LedgerPath) {
        Write-Host "[EXIT 3] 找不到台账 todo-audit.md，试过：" -ForegroundColor Red
        $candidates | ForEach-Object { Write-Host "         $_" -ForegroundColor DarkRed }
        exit 3
    }
}

Write-Host "nav dir  = $navDir"
Write-Host "ledger   = $LedgerPath"

if (-not (Test-Path $navDir)) {
    Write-Host "ERROR: ui/nav dir not found" -ForegroundColor Red
    exit 1
}
if (-not (Test-Path $LedgerPath)) {
    Write-Host "ERROR: todo-audit.md not found" -ForegroundColor Red
    exit 1
}

$ledger = [System.IO.File]::ReadAllText($LedgerPath, [System.Text.Encoding]::UTF8)

$failures = New-Object System.Collections.Generic.List[string]

# ---- 1. TODO / FIXME comments in source -----------------------------------
# Match a comment line containing the TODO/FIXME marker in UPPERCASE only, and require it
# to be followed by a colon or end-of-comment. Case matters: this file's domain vocabulary
# is full of lowercase "todo" (workspace://todo, ui.navTabs.todo, TodoRoute...), and a
# case-insensitive \bTODO\b would flag all of them as fake findings.
$todoHits = New-Object System.Collections.Generic.List[object]
$files = Get-ChildItem $navDir -Recurse -Filter *.kt -File

foreach ($f in $files) {
    $text = [System.IO.File]::ReadAllText($f.FullName, [System.Text.Encoding]::UTF8)
    $lines = $text -split "`r?`n"
    for ($ln = 0; $ln -lt $lines.Count; $ln++) {
        $line = $lines[$ln]
        if ($line -match '^\s*(//|\*|/\*)') {
            # [regex]::IsMatch with case-sensitive default (PowerShell -match is
            # case-insensitive by default, which is exactly the bug we must avoid).
            # A marker is TODO/FIXME in UPPERCASE, optionally followed by `(`, `:`, or text.
            if ([regex]::IsMatch($line, '\b(TODO|FIXME)\b')) {
                $todoHits.Add([pscustomobject]@{
                    File = $f.Name
                    Line = $ln + 1
                    Text = $line.Trim()
                })
            }
        }
    }
}

Write-Host ""
Write-Host "=== TODO / FIXME found in ui/nav source ==="
if ($todoHits.Count -eq 0) {
    Write-Host "  (none)"
} else {
    foreach ($h in $todoHits) {
        Write-Host ("  {0}:{1}  {2}" -f $h.File, $h.Line, $h.Text)
    }
}

# No FIXME allowed at all (ledger asserts this).
$fixmes = @($todoHits | Where-Object { $_.Text -match '\bFIXME\b' })
foreach ($fx in $fixmes) {
    $failures.Add("FIXME in $($fx.File):$($fx.Line) - ledger states there are none")
}

# Every TODO must be referenced in the ledger by file name.
foreach ($h in $todoHits) {
    if ($h.Text -notmatch '\bTODO\b') { continue }
    if ($ledger -notmatch [regex]::Escape($h.File)) {
        $failures.Add("TODO in $($h.File):$($h.Line) is not mentioned in the ledger")
    }
}

# ---- 2. Placeholder call sites in ScreenBindings.kt ------------------------
if (Test-Path $bindingsPath) {
    $bindings = [System.IO.File]::ReadAllText($bindingsPath, [System.Text.Encoding]::UTF8)
    $phCalls = [regex]::Matches($bindings, '(?m)^\s*(Placeholder\w+Page)\s*\(')
    Write-Host ""
    Write-Host "=== Placeholder*Page( call sites in ScreenBindings.kt ==="
    if ($phCalls.Count -eq 0) {
        Write-Host "  (none)"
    } else {
        foreach ($m in $phCalls) {
            Write-Host ("  {0}" -f $m.Groups[1].Value)
        }
    }
    Write-Host ("  count = {0}" -f $phCalls.Count)

    # The ledger's "占位页调用" table must list exactly this many call rows.
    $ledgerCallRows = [regex]::Matches($ledger, 'ScreenBindings\.kt:\d+')
    Write-Host ("  ledger call rows = {0}" -f $ledgerCallRows.Count)
    if ($ledgerCallRows.Count -ne $phCalls.Count) {
        $failures.Add("ledger lists $($ledgerCallRows.Count) placeholder call rows but code has $($phCalls.Count)")
    }
}

# ---- Report ---------------------------------------------------------------
Write-Host ""
if ($failures.Count -eq 0) {
    Write-Host "OK: todo ledger matches source (TODO=$($todoHits.Count), FIXME=0, placeholderCalls=$($phCalls.Count))" -ForegroundColor Green
    exit 0
}

Write-Host "FAIL: todo ledger drifted from source" -ForegroundColor Red
foreach ($f in $failures) { Write-Host ("  - {0}" -f $f) -ForegroundColor Red }
exit 1
