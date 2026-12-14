# 架构约束静态检查（四条断言）
#
# 归属：eng-lead/eng-b-domain。依据总组长要求把架构约束写成会失败的检查。
# 用法：& .\arch-check.ps1            （退出码 0=全绿，1=有失败）
# 可选：-RepoRoot <路径> 指定 android 工程根目录
#
# 断言 A：ui/ 下任何 .kt 不得 import data.db.dao 或 AppDatabase
# 断言 B：domain/ 下除 repository/impl/ 之外的 .kt 不得 import 同上
# 断言 C：7 个 Repository 接口与实现一一配对，且实现真的继承了接口
# 断言 D：同一文件内 `var xxx by mutableStateOf` 与 `fun setXxx(` 不得同名（JVM 签名冲突）

param(
    [string]$RepoRoot = ""
)

$ErrorActionPreference = "Stop"

# ── 定位工程根 ────────────────────────────────────────────────
if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    # 脚本位于 <对话>/临时/检查/，工程在 <对话>/仓库/android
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

if (-not (Test-Path $pkg)) {
    Write-Host "[FATAL] 找不到源码包目录：$pkg" -ForegroundColor Red
    exit 1
}

$fail = 0
$utf8 = New-Object System.Text.UTF8Encoding($false)

# 只匹配以 import 开头的行的模式（注释里提到类名不算）
$forbidden = '^\s*import\s+.*\bdata\.db\.dao\b|^\s*import\s+.*\bAppDatabase\b'

function Get-ImportViolations {
    param([string]$Dir, [string[]]$ExcludeDirs = @())

    if (-not (Test-Path $Dir)) { return @() }
    $files = Get-ChildItem $Dir -Recurse -Filter *.kt -File
    $hits = @()
    foreach ($f in $files) {
        $rel = $f.FullName.Substring($pkg.Length).TrimStart('\', '/') -replace '\\', '/'
        $skip = $false
        foreach ($ex in $ExcludeDirs) {
            if ($rel -like "$ex*") { $skip = $true; break }
        }
        if ($skip) { continue }

        $lines = [System.IO.File]::ReadAllLines($f.FullName, [System.Text.Encoding]::UTF8)
        for ($i = 0; $i -lt $lines.Length; $i++) {
            if ($lines[$i] -match $forbidden) {
                $hits += "{0}:{1}  {2}" -f $rel, ($i + 1), $lines[$i].Trim()
            }
        }
    }
    return $hits
}

# ── 断言 A：ui/ 不得碰 DAO ────────────────────────────────────
Write-Host ""
Write-Host "=== 断言 A：ui/ 不得 import data.db.dao 或 AppDatabase ===" -ForegroundColor Cyan
$aHits = Get-ImportViolations -Dir (Join-Path $pkg "ui")
if ($aHits.Count -eq 0) {
    Write-Host "  通过：0 处违规" -ForegroundColor Green
} else {
    Write-Host "  失败：$($aHits.Count) 处违规" -ForegroundColor Red
    $aHits | ForEach-Object { Write-Host "    $_" -ForegroundColor Red }
    $fail++
}

# ── 断言 B：domain/ 除 repository/impl/ 外不得碰 DAO ──────────
Write-Host ""
Write-Host "=== 断言 B：domain/（除 repository/impl/）不得 import data.db.dao 或 AppDatabase ===" -ForegroundColor Cyan
$bHits = Get-ImportViolations -Dir (Join-Path $pkg "domain") -ExcludeDirs @("domain/repository/impl")
if ($bHits.Count -eq 0) {
    Write-Host "  通过：0 处违规" -ForegroundColor Green
} else {
    Write-Host "  失败：$($bHits.Count) 处违规" -ForegroundColor Red
    $bHits | ForEach-Object { Write-Host "    $_" -ForegroundColor Red }
    $fail++
}

# ── 断言 C：Repository 接口与实现一一配对 ─────────────────────
Write-Host ""
Write-Host "=== 断言 C：Repository 接口与实现一一配对 ===" -ForegroundColor Cyan
$repoDir = Join-Path $pkg "domain\repository"
$implDir = Join-Path $repoDir "impl"

if (-not (Test-Path $repoDir) -or -not (Test-Path $implDir)) {
    Write-Host "  失败：仓库目录不存在（$repoDir / $implDir）" -ForegroundColor Red
    $fail++
} else {
    # 接口 = 以 Repository 结尾且不是 TransactionRunner 的 .kt
    $ifaceNames = Get-ChildItem $repoDir -Filter "*Repository.kt" -File |
        Where-Object { $_.BaseName -ne "TransactionRunner" } |
        ForEach-Object { $_.BaseName }

    $cFail = 0
    foreach ($name in $ifaceNames) {
        $implFile = Join-Path $implDir "$($name)Impl.kt"
        if (-not (Test-Path $implFile)) {
            Write-Host "  失败：缺少实现文件 $($name)Impl.kt" -ForegroundColor Red
            $cFail++
            continue
        }
        # 实现类必须真的继承接口（防「文件在、忘了写 : XxxRepository」）
        $text = [System.IO.File]::ReadAllText($implFile, [System.Text.Encoding]::UTF8)
        if ($text -notmatch ":\s*$([regex]::Escape($name))\b") {
            Write-Host "  失败：$($name)Impl 未继承 $name" -ForegroundColor Red
            $cFail++
            continue
        }
        Write-Host "  ok  $name -> $($name)Impl" -ForegroundColor DarkGray
    }
    if ($ifaceNames.Count -eq 0) {
        Write-Host "  失败：没有找到任何 Repository 接口" -ForegroundColor Red
        $cFail++
    }
    if ($cFail -eq 0) {
        Write-Host "  通过：$($ifaceNames.Count) 对接口-实现齐全且继承正确" -ForegroundColor Green
    } else {
        Write-Host "  失败：$cFail 处问题" -ForegroundColor Red
        $fail++
    }
}

# ── 断言 D：Compose 属性 setter 禁令 ─────────────────────────
#
# 由来：`ui/screens/timetable/state/CourseTableState.kt` 曾出 6 条
#   Platform declaration clash: ... setSemesterWeeks(I)V / setWeekStartDay(I)V / setSemesterAnchor(LocalDate;)V
# 根因：`var foo by mutableStateOf(...)` 的属性 private setter 在 JVM 层已占用 `setFoo(...)` 签名，
# 再手写 `fun setFoo(...)` 就撞签名，**编译期直接失败**（不是警告）。
# 23 个页面里再有人写一次就再崩一次，因此写成会失败的检查。
Write-Host ""
Write-Host "=== 断言 D：同一文件内 var xxx by mutableStateOf 与 fun setXxx( 不得同名 ===" -ForegroundColor Cyan
$dHits = @()
if (Test-Path (Join-Path $pkg "ui")) {
    $uiFiles = Get-ChildItem (Join-Path $pkg "ui") -Recurse -Filter *.kt -File
    foreach ($f in $uiFiles) {
        $rel = $f.FullName.Substring($pkg.Length).TrimStart('\', '/') -replace '\\', '/'
        $text = [System.IO.File]::ReadAllText($f.FullName, [System.Text.Encoding]::UTF8)
        # **先剥掉注释**，否则 KDoc 里写的「不要写 fun setXxx」会被当成真代码误报。
        # 这一步是必须的：eng-d1 修完 CourseTableState 后，注释里仍保留 `setSemesterAnchor` 作为反面说明。
        $code = [regex]::Replace($text, '/\*[\s\S]*?\*/', '')      # 块注释（含 KDoc）
        $code = [regex]::Replace($code, '(?m)//.*$', '')          # 行注释
        # 属性名集合
        $propNames = @()
        foreach ($m in [regex]::Matches($code, 'var\s+([A-Za-z_][A-Za-z0-9_]*)\s*(?::\s*[^=\r\n]+)?\s+by\s+mutableStateOf')) {
            $propNames += $m.Groups[1].Value
        }
        if ($propNames.Count -eq 0) { continue }
        # 手写 setter 名集合
        $setterNames = @()
        foreach ($m in [regex]::Matches($code, '\bfun\s+(set[A-Za-z0-9_]*)\s*\(')) {
            $setterNames += $m.Groups[1].Value
        }
        if ($setterNames.Count -eq 0) { continue }
        foreach ($p in $propNames) {
            $expect = "set" + $p.Substring(0, 1).ToUpper() + $(if ($p.Length -gt 1) { $p.Substring(1) } else { "" })
            if ($setterNames -contains $expect) {
                $dHits += "$rel : var $p by mutableStateOf 与 fun $expect( 同名（JVM 签名冲突）"
            }
        }
    }
}
if ($dHits.Count -eq 0) {
    Write-Host "  通过：0 处冲突" -ForegroundColor Green
} else {
    Write-Host "  失败：$($dHits.Count) 处冲突" -ForegroundColor Red
    $dHits | ForEach-Object { Write-Host "    $_" -ForegroundColor Red }
    Write-Host "  修法：把手写函数改名为 apply<PascalName>(...)（语义更准：带校验/归一化的写入，不是裸 setter）" -ForegroundColor Yellow
    $fail++
}

# ── 汇总 ─────────────────────────────────────────────────────
Write-Host ""
if ($fail -eq 0) {
    Write-Host "架构断言：A/B/C/D 全部通过 ✓" -ForegroundColor Green
    exit 0
} else {
    Write-Host "架构断言：$fail 条失败 ✗" -ForegroundColor Red
    exit 1
}
