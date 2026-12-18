# commit-guard.ps1
#
# Pre-commit guard for the shared repo. Runs four independent warnings on the STAGED
# index, each targeting a failure mode that has actually happened in this project:
#
#   1. 非我路径      - someone else's `git add -A` swept my files into their commit
#                      (or the reverse). Any staged path outside -OwnPath is flagged.
#   2. 纯删除        - a file shows as deleted with zero insertions. Real deletions are
#                      usually intended and accompanied by edits elsewhere; a bare
#                      deletion is often an index-baseline accident.
#   3. 复活已删文件  - a staged ADD of a path that ALREADY EXISTS in history
#                      (`git log --all --diff-filter=A -- <path>` is non-empty).
#                      A genuinely new file has no add-commit in history, so it stays
#                      silent. This catches "deleted file came back" regressions such as
#                      PlaceholderPage.kt reappearing after being removed.
#   3.5 标准索引污染  - the SHARED main index (`git status --short`) holds staged D/M/A
#                      entries outside -OwnPath. A teammate once had another member's
#                      123-line deletion parked there; anyone running a bare `git commit`
#                      (no pathspec) would have committed it under their own name.
#                      Runs even when the commit-shaped diff is empty.
#   4. HEAD 被推进   - HEAD moved after you captured your index baseline (-BaseSha),
#                      i.e. someone committed between `read-tree HEAD` and `commit`.
#                      That is the real stale-baseline hazard; plain "HEAD == origin/main"
#                      is a NORMAL state and deliberately does NOT warn.
#   +  HEAD 落后      - local HEAD is behind origin/main: fetch+merge before read-tree.
#
# Exit codes:
#   0 = clean (no warnings)
#   1 = at least one warning (review before committing)
#   2 = usage / environment error
#
# MUST BE SAVED AS UTF-8 WITH BOM. Windows PowerShell 5.1 decodes a BOM-less .ps1 as the
# legacy ANSI codepage, mangling the Chinese path literals below.
#
# Usage:
#   powershell -NoProfile -ExecutionPolicy Bypass -File commit-guard.ps1 `
#       -RepoRoot "E:\...\仓库" -OwnPath "android/app/src/main/java/com/workspace/timetable/ui/nav/"
#
#   -OwnPath may be repeated / comma-separated; default is unrestricted (空串 = 不限).

param(
    [Parameter(Mandatory = $false)]
    [string]$RepoRoot = "",

    # Path fragments that belong to me. Anything staged outside them is flagged.
    #
    # 【默认值为什么是全仓】本工程早期是多代理并行开发（组长 > 成员），
    # 这个参数的默认值当时是某一个成员的路径 `ui/nav`。现在已改为单代理串行，
    # 一次提交会合法地涉及 android/、tools/、输出/ 多个目录 ——
    # 沿用 `ui/nav` 会把**自己的文件**全报成「别人的文件」，检查变成噪声。
    # 真正需要收紧时（多代理又回来了）用 -OwnPath 显式传。
    [Parameter(Mandatory = $false)]
    [string[]]$OwnPath = @(""),   # 单个空串 = 匹配一切 = 不限制

    # Skip the network round-trip for the HEAD-vs-origin check.
    [Parameter(Mandatory = $false)]
    [switch]$NoFetch,

    # HEAD sha captured BEFORE `git read-tree HEAD`. When provided, the guard warns if
    # HEAD has since moved (which would make the staged index a stale-baseline diff and
    # could smuggle another member's changes into this commit).
    [Parameter(Mandatory = $false)]
    [string]$BaseSha = ""
)

$ErrorActionPreference = "Stop"

# ---- Resolve repo root -----------------------------------------------------
if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    $probe = $PSScriptRoot
    $found = $null
    for ($i = 0; $i -lt 8 -and $probe; $i++) {
        if (Test-Path (Join-Path $probe ".git")) { $found = $probe; break }
        $parent = Split-Path $probe -Parent
        if ($parent -eq $probe) { break }
        $probe = $parent
    }
    if (-not $found) {
        Write-Host "ERROR: cannot locate repo root (.git). Pass -RepoRoot explicitly." -ForegroundColor Red
        exit 2
    }
    $RepoRoot = $found
}

Push-Location $RepoRoot
try {
    Write-Host "repo    = $RepoRoot"
    Write-Host "ownPath = $($OwnPath -join ", ")"

    # ---- Staged file set ---------------------------------------------------
    # 【core.quotepath=false 是必需的】本仓库有中文文件名（输出/交付说明.md 等）。
    # git 默认把非 ASCII 路径输出成 "\350\276\223\345\207\272/..." 的八进制转义，
    # 于是 -OwnPath '输出' 永远匹配不上，会把**自己暂存的中文文件**报成「别人的文件」。
    $staged = @(& git -c core.quotepath=false diff --cached --name-only)
    if ($LASTEXITCODE -ne 0) {
        Write-Host "ERROR: git diff --cached failed" -ForegroundColor Red
        exit 2
    }

    $warnings = New-Object System.Collections.Generic.List[string]
    # ---- Own-path regexes (shared by Guard 1 and Guard 3.5) -----------------
    # Build a tolerant regex per path: on Windows both \ and / appear, so collapse
    # separators to a character class. This is the exact bug that made an earlier
    # `-notmatch 'ui/nav/'` silently match nothing.
    # 空串 = 不限制：编成「匹配一切」的正则（'' 在 -match 下恒真）。
    # 这样 -OwnPath 留空时，Guard 1 / 3.5 只报真正的索引异常，不报「路径不是我的」。
    $ownRes = @()
    foreach ($p in $OwnPath) {
        $frag = ($p -replace '[\\/]+', '/').Trim('/')
        if ($frag -eq "") { $ownRes += ''; continue }
        $ownRes += ($frag -replace '/', '[\\/]')
    }
    if ($ownRes.Count -eq 0) { $ownRes = @('') }
    if ($staged.Count -eq 0) {
        Write-Host ""
        Write-Host "staged index is EMPTY - no commit-shaped diff to guard." -ForegroundColor Yellow
        Write-Host "  (if you expected staged files, someone else's git add may have reset it)"
        # Guard 3.5 still runs below: the SHARED standard index can hold other members'
        # staged changes even when the commit-shaped diff is empty.
        $stagedEmpty = $true
    } else {
        $stagedEmpty = $false
        Write-Host ""
        Write-Host "=== staged files ($($staged.Count)) ==="
        $staged | ForEach-Object { Write-Host "  $_" }
    }

    # ---- Guard 1: files outside my own path --------------------------------
    foreach ($f in $staged) {
        $norm = $f -replace '[\\/]+', '/'
        $isOwn = $false
        foreach ($re in $ownRes) {
            if ($norm -match $re) { $isOwn = $true; break }
        }
        if (-not $isOwn) {
            $warnings.Add("非我路径: $f")
        }
    }

    # ---- Guard 2: pure deletion --------------------------------------------
    $numstat = @(& git -c core.quotepath=false diff --cached --numstat)
    foreach ($line in $numstat) {
        $parts = $line -split "`t"
        if ($parts.Count -lt 3) { continue }
        $added = $parts[0]
        $deleted = $parts[1]
        $path = $parts[2]
        # Binary files show "-" for both counters; skip those.
        if ($added -eq '-' -or $deleted -eq '-') { continue }
        if ($added -eq '0' -and $deleted -ne '0') {
            $warnings.Add("纯删除: $path (-$deleted 行, +0)")
        }
    }

    # ---- Guard 3: resurrecting a deleted file ------------------------------
    # `--diff-filter=A` on the staged diff = files being ADDED in this commit.
    $addedPaths = @(& git -c core.quotepath=false diff --cached --diff-filter=A --name-only)
    foreach ($path in $addedPaths) {
        # Did this exact path ever exist (as an add) anywhere in history?
        $everExisted = @(& git log --all --oneline --diff-filter=A -- $path 2>$null | Select-Object -First 1)
        if ($everExisted.Count -gt 0 -and -not [string]::IsNullOrWhiteSpace($everExisted[0])) {
            $warnings.Add("疑似复活已删文件: $path (历史上曾被添加过: $($everExisted[0]))")
        }
    }

    # ---- Guard 3.5: standard-index pollution -------------------------------
    # The checks above look at the INDEX `git commit` would use. This one looks at the
    # MAIN working index (`git status --short`) for staged D/M entries outside my path.
    #
    # Why it matters: a teammate once had another member's 123-line deletion sitting in
    # the shared standard index. Anyone running a bare `git commit` (no pathspec) at that
    # moment would have committed that deletion under their own name. The temporary-index
    # workflow avoids it, but a bare `git add -A` + `git commit` still can.
    $statusLines = @(& git -c core.quotepath=false status --short 2>$null)
    $pollution = New-Object System.Collections.Generic.List[string]
    foreach ($line in $statusLines) {
        if ([string]::IsNullOrWhiteSpace($line)) { continue }
        # Staged changes have a non-space in column 1 (X in XY): "M ", "D ", "A ", "R "...
        # " M" / " D" are unstaged and are NOT this guard's business.
        $stagedMark = $line.Substring(0, 1)
        if ($stagedMark -notmatch '[MDRAC]') { continue }
        if ($line.Length -lt 4) { continue }
        $path = $line.Substring(3).Trim().Trim('"')
        $norm = $path -replace '[\\/]+', '/'
        $isOwn = $false
        foreach ($re in $ownRes) {
            if ($norm -match $re) { $isOwn = $true; break }
        }
        if (-not $isOwn) {
            $kind = switch ($stagedMark) {
                'D' { '删除' }
                'M' { '修改' }
                'A' { '新增' }
                default { '变更' }
            }
            $pollution.Add("标准索引污染: [$kind] $path （已在共享索引里暂存，裸 commit 会带走它）")
        }
    }
    foreach ($p in $pollution) { $warnings.Add($p) }


    $headSha = (& git rev-parse HEAD).Trim()
    $fetchFailed = $false
    $fetchMsg = ""
    if (-not $NoFetch) {
        # `$ErrorActionPreference = "Stop"` turns git's stderr (e.g. "Connection was reset")
        # into a terminating error and kills the whole guard, so every later check silently
        # never runs. Wrap it: a flaky proxy must degrade this one check, not the script.
        try {
            $fetchOut = & git -c http.proxy= -c https.proxy= fetch -q origin 2>&1
            if ($LASTEXITCODE -ne 0) { $fetchFailed = $true; $fetchMsg = ($fetchOut | Select-Object -First 1) }
        } catch {
            $fetchFailed = $true
            $fetchMsg = $_.Exception.Message
        }
    }
    $originSha = (& git rev-parse origin/main 2>$null)
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace($originSha)) {
        Write-Host ""
        Write-Host "note: origin/main unresolvable, skipping the HEAD-vs-origin guard." -ForegroundColor Yellow
    } else {
        if ($fetchFailed) {
            # Stale ref is still usable for the behind-check; just say the data is old.
            Write-Host ""
            Write-Host "note: git fetch failed, HEAD-behind check uses the LAST KNOWN origin/main." -ForegroundColor Yellow
            Write-Host "      (network: $fetchMsg)" -ForegroundColor DarkGray
        }
        $originSha = $originSha.Trim()

        # "HEAD == origin/main" is a NORMAL state, not a warning. What actually breaks the
        # index is HEAD moving after the baseline was captured (someone else committed
        # between our `read-tree HEAD` and our `commit`), so that is what we check.
        #
        # Usage: capture `git rev-parse HEAD` BEFORE read-tree, pass it as -BaseSha, then
        # run this guard again right before commit. If HEAD changed, the index baseline is
        # stale and the commit would contain someone else's diff.
        if (-not [string]::IsNullOrWhiteSpace($BaseSha)) {
            $base = $BaseSha.Trim()
            if ($headSha -ne $base) {
                $warnings.Add("HEAD 被推进: 基线 $($base.Substring(0,7)) → 现在 $($headSha.Substring(0,7))，索引基线失效，请重新 read-tree")
            }
        }

        # Local behind upstream: the "read-tree HEAD against a stale baseline" root cause.
        $behind = @(& git rev-list --count "$headSha..origin/main" 2>$null)
        if ($behind.Count -gt 0 -and $behind[0] -match '^\d+$' -and [int]$behind[0] -gt 0) {
            $warnings.Add("HEAD 落后: 落后 origin/main $($behind[0]) 个提交，先 fetch+merge 再 read-tree/commit")
        }
    }

    # ---- Report ------------------------------------------------------------
    Write-Host ""
    if ($warnings.Count -eq 0) {
        Write-Host "OK: no warnings on the staged index." -ForegroundColor Green
        exit 0
    }

    Write-Host "WARN: $($warnings.Count) 条告警（提交前请逐条确认）" -ForegroundColor Yellow
    foreach ($w in $warnings) { Write-Host "  - $w" -ForegroundColor Yellow }
    Write-Host ""
    Write-Host "若告警是别人的文件，退回它们（不要动工作区内容）:"
    Write-Host '  $outside = git diff --cached --name-only | Where-Object { $_ -notmatch "<your path regex>" }'
    Write-Host '  foreach ($f in $outside) { git reset -q HEAD -- $f }'
    exit 1
}
finally {
    Pop-Location
}
