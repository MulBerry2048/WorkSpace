# ref-window-check.ps1 —— 「HEAD 破窗」检查（未跟踪文件被已暂存/已修改文件引用）
#
# 归属：eng-lead/eng-a-core
#
# ═══════════════════════════════════════════════════════════════════════
# 【这是最阴的一类事故】
#
# 场景（本项目真实发生过，2026-12-14 11:46）：
#   ui/nav/ScreenBindings.kt      ← 已 M（工作区改了，引用了新类型 ProfileSources）
#   ui/nav/WorkspaceApp.kt        ← 已 M（同上，引用了 ProfileSourcesHolder）
#   ui/nav/ProfileSourcesEntry.kt ← ?? 未跟踪（定义 ProfileSources / ProfileSourcesHolder）
#
# 危险在于：
#   · 提交者本地**永远能编译** —— 因为未跟踪文件还在磁盘上
#   · 但它一 `git commit -- ScreenBindings.kt`，HEAD 就**破窗**
#   · 任何人 git clone / checkout / stash 后，编译报 `Unresolved reference: ProfileSources`
#   · 看起来像「谁删了我的文件」，实际是「没人加进来」
#   · **它不会立刻暴露** —— 要等下一个拉代码的人撞上
#
# 为什么现有的 commit-guard.ps1 挡不住：
#   它的四条告警全是「**多了**不该提交的东西」（非我路径 / 纯删除 / 复活 / 索引污染）。
#   本问题是「**少了**本该一起提交的东西」，方向相反。
#
# 本脚本补这个缺口，并额外覆盖「暂存区为空」的形态：
#   形态 A：引用方在**暂存区**，被引用方未跟踪  → 立刻会破窗
#   形态 B：引用方在**工作区已修改**，被引用方未跟踪 → 一提交就破窗
# ═══════════════════════════════════════════════════════════════════════
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\ref-window-check.ps1"
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\ref-window-check.ps1" -Quiet
#
# 退出码：
#   0  没有破窗风险
#   1  有破窗风险（详见输出）
#   3  环境不成立（不是 git 仓库 / 找不到 git）
#
# 注意：脚本以 UTF-8 with BOM 保存。本机只有 PowerShell 5.1，
#       无 BOM 时会按 GBK 解析本文件里的中文，导致语法错误。

param(
    [string]$RepoRoot = "",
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
        # 兜底：脚本在 <对话>\临时\检查\，仓库在 <对话>\仓库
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
    if (-not $Quiet) {
        Write-Host "════════════════════════════════════════════════════════════"
        Write-Host " ref-window-check.ps1  (HEAD 破窗检查)"
        Write-Host "════════════════════════════════════════════════════════════"
        Write-Host "仓库: $RepoRoot"
    }

    # ═══════════════════════════════════════════ 2) 收集三类文件集
    #
    # ⚠️ 这里**不能**写成 `& git ... 2>$null | Where-Object ...`。
    #
    # 本脚本顶部是 `$ErrorActionPreference = "Stop"`。PowerShell 5.1 里，
    # 原生命令往 stderr 写的**任何**内容（哪怕只是 git 的
    # "CRLF will be replaced by LF" 警告）都会先被包成一个 ErrorRecord；
    # Stop 模式随即把它当致命错误抛出，`2>$null` 根本拦不住
    # （重定向发生在包装之后）。
    #
    # 实测后果（2026-12-19）：只要工作区**有已修改的 .kt**，git diff 就会
    # 对它们发 CRLF 警告 → 本检查无条件 exit 1，报「破窗」，
    # 但它其实一个文件都没分析到。HEAD 干净时反而正常通过 ——
    # 于是这条检查变成「一改代码就红」，属于纯误报。
    #
    # 解法：把这些 git 调用包进一个局部把 ErrorActionPreference 降为
    # Continue 的函数里，只取 stdout。判据只依赖 stdout 的文件名列表，
    # stderr 上的警告与本次检查无关。
    function Invoke-GitLines([string[]]$GitArgs) {
        $prev = $ErrorActionPreference
        $ErrorActionPreference = "Continue"
        try {
            $out = & git @GitArgs 2>$null
            if ($null -eq $out) { return @() }
            return @($out | Where-Object { $_ -match '\.kt$' })
        } catch {
            Write-Host "[EXIT 3] git $($GitArgs -join ' ') 失败：$($_.Exception.Message)" -ForegroundColor Red
            exit 3
        } finally {
            $ErrorActionPreference = $prev
        }
    }

    # ① 未跟踪文件（git ls-files --others --exclude-standard）
    $untracked = @(Invoke-GitLines @('ls-files', '--others', '--exclude-standard'))
    # ② 暂存区文件（git diff --cached --name-only）
    $staged = @(Invoke-GitLines @('diff', '--cached', '--name-only'))
    # ③ 工作区已修改但未暂存的文件（git diff --name-only）
    $modified = @(Invoke-GitLines @('diff', '--name-only'))

    if (-not $Quiet) {
        Write-Host ("未跟踪 .kt : {0} 个" -f $untracked.Count)
        Write-Host ("暂存区 .kt : {0} 个" -f $staged.Count)
        Write-Host ("已修改 .kt : {0} 个" -f $modified.Count)
    }

    if ($untracked.Count -eq 0) {
        if (-not $Quiet) {
            Write-Host ""
            Write-Host "没有未跟踪的 .kt 文件 → 不存在破窗风险 ✓" -ForegroundColor Green
            Write-Host "════════════════════════════════════════════════════════════"
        }
        Pop-Location
        exit 0
    }

    # ═══════════════════════════════════════════ 3) 提取「只在未跟踪文件里定义」的类型名
    # 只关心可能被跨文件引用的声明：class / object / interface / typealias / enum class
    # 排除：同名也存在于已跟踪文件里的（那种不算「只在未跟踪里」）
    $declRegex = '\b(?:internal\s+|private\s+|public\s+|abstract\s+|open\s+|sealed\s+|data\s+|value\s+)*(?:class|object|interface|typealias)\s+([A-Z]\w*)'

    function Get-DeclaredTypes([string[]]$paths) {
        $set = @{}
        foreach ($p in $paths) {
            if (-not (Test-Path $p)) { continue }
            try {
                $lines = [System.IO.File]::ReadAllLines((Resolve-Path $p).Path)
            } catch { continue }
            foreach ($ln in $lines) {
                $trim = $ln.Trim()
                if ($trim.StartsWith('*') -or $trim.StartsWith('//') -or $trim.StartsWith('/*')) { continue }
                foreach ($m in [regex]::Matches($ln, $declRegex)) {
                    $set[$m.Groups[1].Value] = $p
                }
            }
        }
        return $set
    }

    # 未跟踪文件定义的类型
    $untrackedTypes = Get-DeclaredTypes $untracked

    # 已跟踪文件（HEAD 里的）定义的类型 —— 用于排除「同名也存在于 HEAD」的误报
    $tracked = @(& git ls-files 2>$null | Where-Object { $_ -match '\.kt$' })
    $trackedTypes = Get-DeclaredTypes $tracked

    # 真正「只在未跟踪文件里」的类型
    $onlyUntracked = @{}
    foreach ($k in $untrackedTypes.Keys) {
        if (-not $trackedTypes.ContainsKey($k)) { $onlyUntracked[$k] = $untrackedTypes[$k] }
    }

    if ($onlyUntracked.Count -eq 0) {
        if (-not $Quiet) {
            Write-Host ""
            Write-Host "未跟踪文件里的类型都已在 HEAD 中有同名定义 → 不存在破窗风险 ✓" -ForegroundColor Green
            Write-Host "════════════════════════════════════════════════════════════"
        }
        Pop-Location
        exit 0
    }

    # ═══════════════════════════════════════════ 4) 检查引用方
    # 形态 A（最危险）：引用方在暂存区
    # 形态 B：引用方在工作区已修改
    $hitsA = New-Object System.Collections.ArrayList
    $hitsB = New-Object System.Collections.ArrayList

    function Find-Refs([string[]]$referrers, $typeMap) {
        $res = New-Object System.Collections.ArrayList
        foreach ($r in $referrers) {
            if (-not (Test-Path $r)) { continue }
            try { $lines = [System.IO.File]::ReadAllLines((Resolve-Path $r).Path) } catch { continue }
            for ($i = 0; $i -lt $lines.Count; $i++) {
                $ln = $lines[$i]
                $trim = $ln.Trim()
                if ($trim.StartsWith('*') -or $trim.StartsWith('//') -or $trim.StartsWith('/*')) { continue }
                foreach ($t in $typeMap.Keys) {
                    # 用词边界匹配，避免 ProfileSources 命中 ProfileSourcesHolder 时重复
                    if ($ln -match "\b$([regex]::Escape($t))\b") {
                        [void]$res.Add([pscustomobject]@{
                            Referrer = $r
                            Line     = $i + 1
                            Type     = $t
                            Definer  = $typeMap[$t]
                            Text     = $trim
                        })
                    }
                }
            }
        }
        # ★ 必须用 ,$res 包裹：PowerShell 在函数返回时会把「只含 1 个元素的
        #   ArrayList」自动展开成那个元素本身（经典陷阱），导致调用方拿到的是
        #   PSCustomObject 而不是集合，.Count 为空 → 判定恒为「无风险」。
        #   前置逗号构造单元素数组，保住 ArrayList 不被展开。
        return , $res
    }

    if ($staged.Count -gt 0)   { $hitsA = Find-Refs $staged   $onlyUntracked }
    if ($modified.Count -gt 0) { $hitsB = Find-Refs $modified $onlyUntracked }

    # ═══════════════════════════════════════════ 5) 输出
    $hasA = $hitsA.Count -gt 0
    $hasB = $hitsB.Count -gt 0

    if (-not $hasA -and -not $hasB) {
        if (-not $Quiet) {
            Write-Host ""
            Write-Host ("未跟踪文件定义了 {0} 个类型，但没有任何暂存/已修改文件引用它们 → 无破窗风险 ✓" -f $onlyUntracked.Count) -ForegroundColor Green
            Write-Host "════════════════════════════════════════════════════════════"
        }
        Pop-Location
        exit 0
    }

    Write-Host ""
    if ($hasA) {
        Write-Host "════ 形态 A：暂存区文件引用了未跟踪文件定义的类型（立刻破窗）════" -ForegroundColor Red
        $byRef = $hitsA | Group-Object Referrer
        foreach ($g in $byRef) {
            Write-Host ("  {0}" -f $g.Name) -ForegroundColor Red
            foreach ($h in $g.Group) {
                Write-Host ("    L{0,-5} 引用 {1}   ← 定义在未跟踪的 {2}" -f $h.Line, $h.Type, $h.Definer)
            }
        }
        Write-Host ""
        Write-Host "  ★ 你一旦 git commit，HEAD 就破窗：别人拉下来会报 Unresolved reference" -ForegroundColor Red
        Write-Host "  ★ 处置：先单独提交被引用的新文件，再提交引用方" -ForegroundColor Yellow
    }

    if ($hasB) {
        Write-Host ""
        Write-Host "════ 形态 B：工作区已修改文件引用了未跟踪文件定义的类型（一提交就破窗）════" -ForegroundColor Yellow
        $byRef = $hitsB | Group-Object Referrer
        foreach ($g in $byRef) {
            Write-Host ("  {0}" -f $g.Name) -ForegroundColor Yellow
            foreach ($h in $g.Group) {
                Write-Host ("    L{0,-5} 引用 {1}   ← 定义在未跟踪的 {2}" -f $h.Line, $h.Type, $h.Definer)
            }
        }
        Write-Host ""
        Write-Host "  ★ 处置：提交引用方之前，先把被引用的新文件 git add 进去" -ForegroundColor Yellow
    }

    Write-Host ""
    Write-Host "════ 正确提交顺序 ══════════════════════════════════════════"
    Write-Host "  提交 A：只提交「被引用的新文件」（新增，不破坏任何人）"
    Write-Host "  提交 B：提交「引用方」（此时被引用方已在 HEAD）"
    Write-Host ""
    Write-Host "  判据：任何「文件 X 引用文件 Y」的场景，Y 必须先入 HEAD。"
    Write-Host "  理由：提交者本地永远能编译（文件在磁盘上），别人拉下来才红。"
    Write-Host "════════════════════════════════════════════════════════════"

    Pop-Location
    exit 1
} finally {
    # Pop-Location 在各分支已调用；若中途异常，这里兜底
    try { if ((Get-Location).Path -ne (Get-Location -PSProvider FileSystem).Path) { } } catch { }
}
