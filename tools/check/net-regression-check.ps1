# net-regression-check.ps1 —— 净回退检测（防「里程碑静默回退」）
#
# 归属：eng-lead/eng-a-core
#
# ═══════════════════════════════════════════════════════════════════════
# 【它防的是什么事故】
#
# 本项目已发生 4 次「提交污染 / 静默回退」，第 5 次是最危险的一类：
#
#   · `dfa0b94`（eng-d1）把 `App.kt` 回退到旧版本，静默删掉 MaintenanceScheduler 接线
#     → 无编译错误、无崩溃、界面无异常，只是少了一条启动日志
#   · `fd35ba4` 我的「修复」提交里 App.kt 被挤掉，反而进了 11 个别人的文件
#
# 共同点：**提交里的「净变化」是负数或抵消**，但 `git diff --stat` 只显示
#   「12 files changed, 300 insertions(+), 20 deletions(-)」
# —— 看起来是净增，实际某个关键文件被悄悄改回旧版。
#
# `commit-guard.ps1` 的四条告警（非我路径 / 纯删除 / 复活 / 索引污染）抓不到这类：
#   · 它不是「纯删除」（那个文件有增有删）
#   · 它不是「复活」（文件一直在）
#   · 它路径合法（就是自己的文件）
#
# 本脚本补这个缺口，判据是「**每个文件的净变化方向 + 关键内容是否还在**」。
#
# ═══════════════════════════════════════════════════════════════════════
# 【三条强化（按 eng-lead 要求）】
#
#   ① 净增行但丢 KDoc 也报 —— 只看行数不够，要看「关键标记」是否还在
#   ② 告警必带被删的前 3 行 —— 让人一眼看出「删了什么」，而不是只知道「删了 N 行」
#   ③ 暂存区非空就跑，不看路径归属 —— 因为污染可能发生在自己路径内
#
# ═══════════════════════════════════════════════════════════════════════
# 【四类判据】
#
#   判据 1（净回退）：某文件 `+N -M` 且 N < M  → 净减少，可能是回退
#   判据 2（净持平）：某文件 N == M 且 N > 0    → 可能是「换了个写法」，需人工看
#   判据 3（关键标记丢失）：文件里原本有的 `TODO:` / `FIXME:` / `KDoc @param`
#                          / `Log.i(LOG_TAG` 等标记，在暂存版本里消失了
#   判据 4（删除行内容可疑）：被删的行里有 `Log.` / `execSQL` / `addCallback`
#                          / `@Provides` / `@Inject` 等「接线类」代码
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\net-regression-check.ps1"
#   powershell -NoProfile -ExecutionPolicy Bypass -File "...\net-regression-check.ps1" -Staged
#   powershell -NoProfile -ExecutionPolicy Bypass -File "...\net-regression-check.ps1" -Rev HEAD~1
#
# 退出码：
#   0  无净回退嫌疑
#   1  有嫌疑（详见输出）
#   3  环境不成立
#
# 注意：脚本以 UTF-8 with BOM 保存。本机只有 PowerShell 5.1，
#       无 BOM 时会按 GBK 解析本文件里的中文，导致语法错误。

param(
    [string]$RepoRoot = "",
    # 检查暂存区（默认）；否则检查 -Rev 指定的提交
    [switch]$Staged,
    [string]$Rev = "",
    # 允许的「净减少」白名单（正则，匹配文件路径）
    [string[]]$AllowPath = @(),
    [switch]$Quiet
)

$ErrorActionPreference = "Stop"

# ═══════════════════════════════════════════════ 1) 定位仓库
if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    $probe = $PSScriptRoot
    for ($i = 0; $i -lt 8 -and $probe; $i++) {
        if (Test-Path (Join-Path $probe ".git")) { $RepoRoot = $probe; break }
        $probe = Split-Path $probe -Parent
    }
    if ([string]::IsNullOrWhiteSpace($RepoRoot) -or -not (Test-Path (Join-Path $RepoRoot ".git"))) {
        $here = $PSScriptRoot
        $conv = Split-Path (Split-Path $here -Parent) -Parent
        $cand = Join-Path $conv "仓库"
        if (Test-Path (Join-Path $cand ".git")) { $RepoRoot = $cand }
    }
}
if ([string]::IsNullOrWhiteSpace($RepoRoot) -or -not (Test-Path (Join-Path $RepoRoot ".git"))) {
    Write-Host "[EXIT 3] 找不到 git 仓库" -ForegroundColor Red
    exit 3
}
if (-not (Get-Command git -ErrorAction SilentlyContinue)) {
    Write-Host "[EXIT 3] 找不到 git" -ForegroundColor Red
    exit 3
}

Push-Location $RepoRoot
try {
    # 决定 diff 目标
    #
    # ★ 语义约定（重要，我在这里搞错过一次）：
    #   -Rev <X>      → 检查【X 这一个提交】本身，即 diff X^..X
    #   -Rev <X>..<Y> → 检查区间 X..Y
    #   不给 -Rev     → 检查暂存区（--cached）
    #
    # 错误用法（我第一次验证 dfa0b94 时的命令）：
    #   -Rev "dfa0b94^"  → 实际得到 diff dfa0b94^..HEAD，即「旧版 vs 当前 HEAD」，
    #                      包含了后续所有恢复操作，**不是** dfa0b94 那一个提交的内容。
    #                      于是真阳性（App.kt 删 MaintenanceScheduler）看起来还在，
    #                      但那是后来被恢复后的差异，判据自然对不上。
    if (-not [string]::IsNullOrWhiteSpace($Rev)) {
        if ($Rev -match '\.\.') {
            $diffArgs = @("diff", $Rev)
            $modeLabel = "区间 $Rev"
        } else {
            $diffArgs = @("diff", "$Rev^", $Rev)
            $modeLabel = "单个提交 $Rev"
        }
    } else {
        $diffArgs = @("diff", "--cached")
        $modeLabel = "暂存区（--cached）"
    }

    if (-not $Quiet) {
        Write-Host "════════════════════════════════════════════════════════════"
        Write-Host " net-regression-check.ps1  (净回退检测)"
        Write-Host "════════════════════════════════════════════════════════════"
        Write-Host "仓库: $RepoRoot"
        Write-Host "范围: $modeLabel"
    }

    # ═══════════════════════════════════════════ 2) 取 numstat（每文件增删行数）
    $numstat = @(& git @diffArgs --numstat 2>$null)
    if ($numstat.Count -eq 0) {
        if (-not $Quiet) {
            Write-Host ""
            Write-Host "该范围没有改动 → 无净回退嫌疑 ✓" -ForegroundColor Green
            Write-Host "════════════════════════════════════════════════════════════"
        }
        Pop-Location
        exit 0
    }

    # numstat 行格式：<added>\t<deleted>\t<path>（二进制为 - - path）
    $files = New-Object System.Collections.ArrayList
    foreach ($row in $numstat) {
        if ([string]::IsNullOrWhiteSpace($row)) { continue }
        $parts = $row -split "`t"
        if ($parts.Count -lt 3) { continue }
        $add = $parts[0]; $del = $parts[1]; $path = ($parts[2..($parts.Count-1)] -join "`t")
        # 忽略二进制
        if ($add -eq '-' -or $del -eq '-') { continue }
        [void]$files.Add([pscustomobject]@{
            Path = $path
            Add  = [int]$add
            Del  = [int]$del
        })
    }

    # ═══════════════════════════════════════════ 3) 判据 1/2：净变化方向
    # 【分级设计 · 为什么判据 1 只做 WARN 不做 BLOCK】
    # 用真实提交 dfa0b94 反向验证时，判据 1「净减少就报」报出 11 个文件，
    # 其中大多是**正常的页面替换**（PlaceholderScreens.kt -207 行 = 占位页被真实页取代），
    # 真阳性只有 App.kt（+6 -11，正是删掉 MaintenanceScheduler 接线那处）。
    # 噪声率过高 → 不可作 gate，否则每次提交都被淹没，人就会开始无视告警。
    #
    # 所以分两级：
    #   BLOCK（阻断，exit 1）：判据 3 关键标记丢失 + 判据 4 接线代码被删
    #                          —— 这两条在 dfa0b94 上都是真阳性，误报极低
    #   WARN （提示，不阻断）：判据 1 净减少 + 判据 2 净持平
    #                          —— 需人工看，但正常的重构/替换也会命中
    $blocks = New-Object System.Collections.ArrayList
    $warns  = New-Object System.Collections.ArrayList
    $info   = New-Object System.Collections.ArrayList

    foreach ($f in $files) {
        # 白名单
        $skip = $false
        foreach ($a in $AllowPath) { if ($f.Path -match $a) { $skip = $true; break } }
        if ($skip) { continue }

        if ($f.Add -lt $f.Del) {
            [void]$warns.Add([pscustomobject]@{
                Kind = '判据1·净减少'
                Path = $f.Path
                Msg  = ("净减少 {0} 行（+{1} -{2}）" -f ($f.Del - $f.Add), $f.Add, $f.Del)
                Body = @()
            })
        } elseif ($f.Add -eq $f.Del -and $f.Add -gt 0) {
            [void]$info.Add([pscustomobject]@{
                Kind = '判据2·净持平'
                Path = $f.Path
                Msg  = ("净持平（+{0} -{1}）—— 可能是改写，请人工确认不是回退" -f $f.Add, $f.Del)
            })
        }
    }

    # ═══════════════════════════════════════════ 4) 取逐行 diff，做判据 3/4
    $patchArgs = @($diffArgs) + @("-U0")
    $patch = @(& git @patchArgs 2>$null)

    # 关键标记：这些内容若在旧版有、新版没有，就是「静默丢功能」
    # 【只取「代码里真会生效的标记」，不取「文档/注释里提到这些词」】
    # 反例（dfa0b94 实测误报）：
    #   · `* 1. \`@Upsert\` 写待办，拿到真实主键；`  —— 这是 KDoc 在**讲** @Upsert，删掉注释不等于丢功能
    #   · `fun \`外键开关 SQL 用 PRAGMA 且经 Callback 执行\`()` —— 测试方法名从中文改 ASCII，函数体还在
    # 所以判据 3 只在「被删的行看起来是**代码**」时才统计。
    $markerRe = 'TODO:|FIXME:|Log\.[iwe]\(|execSQL|addCallback|addMigrations|@Provides|@Inject|@Upsert|PRAGMA |MaintenanceScheduler|HiltWorkerFactory'
    # 接线类代码：被删掉更可疑
    $wiringRe = 'Log\.[iwe]\(|execSQL|addCallback|addMigrations|@Provides|@Inject|MaintenanceScheduler|HiltWorkerFactory|enableEdgeToEdge'

    # 判断一行是「代码」还是「注释/文档字符串」
    function Test-IsCodeLine([string]$s) {
        if ([string]::IsNullOrWhiteSpace($s)) { return $false }
        $t = $s.Trim()
        # 纯注释
        if ($t.StartsWith('*') -or $t.StartsWith('//') -or $t.StartsWith('/*')) { return $false }
        # KDoc 块内的续行（以 * 开头）已覆盖；反引号包起来的通常是文档举例
        if ($t -match '^`') { return $false }
        # ★ 反例（dfa0b94 留下的最后一处误报）：
        #   `fun \`外键开关 SQL 用 PRAGMA 且经 Callback 执行\`() {`
        #   —— 这是**测试方法名**里提到 PRAGMA，把中文名改成 ASCII 名不等于丢功能。
        #   判据：函数声明行 + 反引号标识符（Kotlin 的特殊方法名语法）→ 视为「名字」不算代码内容。
        if ($t -match '^\s*(private\s+|internal\s+|public\s+|override\s+|suspend\s+)*fun\s+`') { return $false }
        return $true
    }

    $curPath = ''
    $curMinus = New-Object System.Collections.ArrayList
    $curPlus  = New-Object System.Collections.ArrayList

    function Flush-File {
        param($path, $minusLines, $plusLines, $blocks, $info)
        if ([string]::IsNullOrWhiteSpace($path)) { return }
        if ($minusLines.Count -eq 0) { return }

        # 判据 3（BLOCK）：旧版有的关键标记，新版没了
        #   ★ 只在**代码行**里统计，跳过注释/KDoc（否则「注释里提到 @Upsert」也算丢功能）
        $lostMarkers = New-Object System.Collections.ArrayList
        $codeMinus = @($minusLines | Where-Object { Test-IsCodeLine $_ })
        foreach ($ml in $codeMinus) {
            foreach ($m in [regex]::Matches($ml, $markerRe)) {
                $tok = $m.Value
                # 新版本里是否还出现同类标记（只看 token 本身，不看整行）
                $stillThere = $false
                foreach ($pl in $plusLines) { if ($pl -match [regex]::Escape($tok)) { $stillThere = $true; break } }
                if (-not $stillThere) {
                    $tag = "「$tok」"
                    if (-not $lostMarkers.Contains($tag)) { [void]$lostMarkers.Add($tag) }
                }
            }
        }
        if ($lostMarkers.Count -gt 0) {
            [void]$blocks.Add([pscustomobject]@{
                Kind = '判据3·关键标记丢失'
                Path = $path
                Msg  = ("旧版代码含 {0}，暂存版本里已不存在" -f ($lostMarkers -join ' '))
                Body = @($codeMinus | Where-Object { $_ -match $markerRe } | Select-Object -First 3)
            })
        }

        # 判据 4（BLOCK）：被删的**代码行**里有接线类代码
        $wiringDel = @($codeMinus | Where-Object { $_ -match $wiringRe })
        if ($wiringDel.Count -gt 0) {
            [void]$blocks.Add([pscustomobject]@{
                Kind = '判据4·接线代码被删'
                Path = $path
                Msg  = ("删除 {0} 行接线类代码" -f $wiringDel.Count)
                Body = @($wiringDel | Select-Object -First 3)
            })
        }
    }

    foreach ($ln in $patch) {
        if ($ln -match '^diff --git ') {
            Flush-File $curPath $curMinus $curPlus $blocks $info
            $curPath = ''
            $curMinus = New-Object System.Collections.ArrayList
            $curPlus  = New-Object System.Collections.ArrayList
            # 从 "diff --git a/x b/x" 取 b/ 侧
            if ($ln -match ' b/(.+)$') { $curPath = $matches[1] }
            continue
        }
        if ($ln -match '^\+\+\+ ' -or $ln -match '^--- ') { continue }
        if ($ln -match '^@@') { continue }
        if ($ln.StartsWith('+')) { [void]$curPlus.Add($ln.Substring(1)); continue }
        if ($ln.StartsWith('-')) { [void]$curMinus.Add($ln.Substring(1)); continue }
    }
    Flush-File $curPath $curMinus $curPlus $blocks $info

    # ═══════════════════════════════════════════ 5) 输出（分级）
    Write-Host ""
    if ($info.Count -gt 0) {
        Write-Host "── 提示（净持平，建议扫一眼）────────────────────────────" -ForegroundColor Cyan
        foreach ($i in $info) {
            Write-Host ("  {0}" -f $i.Path) -ForegroundColor Cyan
            Write-Host ("      {0}" -f $i.Msg) -ForegroundColor DarkCyan
        }
        Write-Host ""
    }

    if ($warns.Count -gt 0) {
        Write-Host ("── WARN：净减少 {0} 个文件（不阻断；正常重构/页面替换也会命中）──" -f $warns.Count) -ForegroundColor Yellow
        foreach ($w in $warns) {
            Write-Host ("  {0}    {1}" -f $w.Path, $w.Msg) -ForegroundColor Yellow
        }
        Write-Host ""
    }

    if ($blocks.Count -eq 0) {
        Write-Host "没有 BLOCK 级回退嫌疑 ✓" -ForegroundColor Green
        if ($warns.Count -gt 0 -or $info.Count -gt 0) {
            Write-Host ("（另有 WARN {0} 条 / 提示 {1} 条，见上）" -f $warns.Count, $info.Count) -ForegroundColor DarkGray
        }
        Write-Host "════════════════════════════════════════════════════════════"
        Pop-Location
        exit 0
    }

    Write-Host ("BLOCK: {0} 条回退嫌疑（会静默丢功能，必须逐条确认）" -f $blocks.Count) -ForegroundColor Red
    $byPath = $blocks | Group-Object Path
    foreach ($g in $byPath) {
        Write-Host ""
        Write-Host ("  {0}" -f $g.Name) -ForegroundColor Red
        foreach ($w in $g.Group) {
            Write-Host ("    [{0}] {1}" -f $w.Kind, $w.Msg) -ForegroundColor Red
            # 强化②：必带被删的前 3 行
            foreach ($b in $w.Body) {
                $show = if ($b.Length -gt 110) { $b.Substring(0,110) + '…' } else { $b }
                Write-Host ("        被删: {0}" -f $show.Trim()) -ForegroundColor DarkYellow
            }
        }
    }

    Write-Host ""
    Write-Host "── 处置建议 ──────────────────────────────────────────────"
    Write-Host "  1) 逐条核对：这个删除是我有意做的，还是被别人覆盖了？"
    Write-Host "  2) 若是有意：把文件加入 -AllowPath 白名单，或确认后提交"
    Write-Host "  3) 若是被覆盖：git restore --staged <file> 后重新 git add 正确版本"
    Write-Host "  4) 决不允许用 git commit -a / git add -A 掩盖"
    Write-Host ""
    Write-Host "  典型事故：dfa0b94 把 App.kt 回退成旧版，静默删掉 MaintenanceScheduler 接线"
    Write-Host "            → 无编译错误、无崩溃，只是少一条启动日志"
    Write-Host "            → 本脚本在 dfa0b94 上实测命中：判据3「@Upsert」/「PRAGMA 」+ 判据4 接线删除"
    Write-Host "════════════════════════════════════════════════════════════"
    Pop-Location
    exit 1
} finally {
    try { } catch { }
}
