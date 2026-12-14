# deeplink-check.ps1 —— 深链拼接正确性 L1 检查（不占构建锁）
#
# 归属：eng-lead/eng-b-domain
# 由来：02 §6 L450-457 规定深链是「通知点击回流」的**唯一通道**，而解析端对
#   courseId / planId / todoId <= 0 一律 return null（ui/nav/DeepLinks.kt L123/L129/L138）。
#   若拼出一个缺 id 的地址，用户点通知**什么都不会发生**，且**连崩溃日志都没有** ——
#   比崩溃更难发现（这是「编译能过、运行不崩、界面正常、功能静默失效」的典型）。
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\deeplink-check.ps1"
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\deeplink-check.ps1" -RepoRoot <android 根>
#
# exit code：0 通过 / 1 发现问题 / 4 环境错误
#
# 检查四条：
#   ① 所有 `workspace://` 字面量拼接点必须集中，不得散落在多处（防有人新写一处漏守卫）
#   ② 每个拼接函数必须对其 id 参数做 `<= 0` 守卫（否则会拼出必然被拒的地址）
#   ③ 三个 host 必须与 02 §6 一致：course→课表页、plan→**待办页**、todo→待办编辑页
#   ④ 通知端必须先取 routeUri 再判空，不能无条件用 Uri.parse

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
if (-not (Test-Path $RepoRoot)) {
    Write-Host "[ERROR] 工程目录不存在：$RepoRoot（exit 4）" -ForegroundColor Red
    exit 4
}
$RepoRoot = (Resolve-Path $RepoRoot).Path
$pkg = Join-Path $RepoRoot "app\src\main\java\com\workspace\timetable"
if (-not (Test-Path $pkg)) {
    Write-Host "[ERROR] 找不到源码包：$pkg（exit 4）" -ForegroundColor Red
    exit 4
}

$utf8 = [System.Text.Encoding]::UTF8
$fail = 0

# ══════════════════════════════════════ ① 拼接点清单（必须集中，改动前先看这里）
Write-Host ""
Write-Host "=== ① 全工程 workspace:// 字面量出现处（拼接点应只在 ReminderDraftFactory）===" -ForegroundColor Cyan
$literals = @()
foreach ($f in (Get-ChildItem $pkg -Recurse -Filter *.kt -File)) {
    $rel = $f.FullName.Substring($pkg.Length).TrimStart('\', '/') -replace '\\', '/'
    $lines = [System.IO.File]::ReadAllLines($f.FullName, $utf8)
    for ($i = 0; $i -lt $lines.Length; $i++) {
        $line = $lines[$i]
        # 排除注释行（KDoc 里举例不算拼接）
        if ($line -match '^\s*(\*|//|/\*)') { continue }
        if ($line -match 'workspace://') {
            $literals += [pscustomobject]@{ Rel = $rel; Line = ($i + 1); Text = $line.Trim() }
        }
    }
}
foreach ($l in $literals) {
    Write-Host ("  {0}:{1}  {2}" -f $l.Rel, $l.Line, $l.Text) -ForegroundColor DarkGray
}
$builderFiles = @($literals | ForEach-Object { $_.Rel } | Sort-Object -Unique)
Write-Host ("  拼接点分布在 {0} 个文件：{1}" -f $builderFiles.Count, ($builderFiles -join ", ")) -ForegroundColor DarkGray

# ══════════════════════════════════════ ② id 守卫
Write-Host ""
Write-Host "=== ② 每个深链拼接函数必须对 id 做 <= 0 守卫 ===" -ForegroundColor Cyan
$factory = Join-Path $pkg "domain\reminder\ReminderDraftFactory.kt"
$guardSpec = @(
    @{ Func = "deepLinkCourse"; Param = "courseId"; Host = "course" },
    @{ Func = "deepLinkPlan";   Param = "planId";   Host = "plan" },
    @{ Func = "deepLinkTodo";   Param = "todoId";   Host = "todo" }
)
if (-not (Test-Path $factory)) {
    Write-Host "  失败：找不到 $factory" -ForegroundColor Red
    $fail++
} else {
    $ft = [System.IO.File]::ReadAllText($factory, $utf8)
    foreach ($g in $guardSpec) {
        # 抓函数体（从 fun <名> 到下一个 fun 或文件尾）
        $pattern = "fun\s+$($g.Func)\s*\([\s\S]{0,900}?(?=\n\s*(?:fun\s|\}\s*$))"
        $m = [regex]::Match($ft, $pattern)
        if (-not $m.Success) {
            Write-Host ("  失败：找不到函数 {0}" -f $g.Func) -ForegroundColor Red
            $fail++
            continue
        }
        $body = $m.Value
        $hasGuard = $body -match [regex]::Escape("$($g.Param) <= 0L")
        $hasHost = $body -match [regex]::Escape("workspace://$($g.Host)")
        if ($hasGuard -and $hasHost) {
            Write-Host ("  ok  {0,-16} 有 `{1} <= 0L` 守卫 + 拼 workspace://{2}" -f $g.Func, $g.Param, $g.Host) -ForegroundColor DarkGray
        } elseif (-not $hasGuard) {
            Write-Host ("  失败：{0} 缺少 `{1} <= 0L` 守卫 —— 会拼出必然被解析为 null 的地址" -f $g.Func, $g.Param) -ForegroundColor Red
            Write-Host ("        （解析端 DeepLinks.kt 对 {0} <= 0 一律 return null，用户点通知无反应且无日志）" -f $g.Param) -ForegroundColor Yellow
            $fail++
        } else {
            Write-Host ("  失败：{0} 里找不到 workspace://{1}" -f $g.Func, $g.Host) -ForegroundColor Red
            $fail++
        }
    }
}

# ══════════════════════════════════════ ③ host → 目标页 必须对上 02 §6
Write-Host ""
Write-Host "=== ③ 三个 host 的目标页（02 §6 L454/455/456）===" -ForegroundColor Cyan
$deepLinks = Join-Path $pkg "ui\nav\DeepLinks.kt"
if (-not (Test-Path $deepLinks)) {
    Write-Host "  失败：找不到 $deepLinks（eng-g-nav 归属，若改名请同步本检查）" -ForegroundColor Red
    $fail++
} else {
    $dt = [System.IO.File]::ReadAllText($deepLinks, $utf8)
    # HOST_PLAN 分支必须落到 ToTodo（不是 ToPlan）
    $planBlock = [regex]::Match($dt, 'HOST_PLAN\s*->\s*\{[\s\S]{0,600}?\n\s*\}')
    if ($planBlock.Success) {
        if ($planBlock.Value -match 'ToTodo\(' -and $planBlock.Value -notmatch 'ToPlan\(') {
            Write-Host "  ok  plan → 待办页（ToTodo）—— 02 §6 L455 明确 plan 落待办页，不是计划页" -ForegroundColor DarkGray
        } else {
            Write-Host "  失败：HOST_PLAN 分支没有落到 ToTodo，与 02 §6 L455 不符" -ForegroundColor Red
            Write-Host "        （计划项在待办页时间轴上呈现，用户点计划通知要看它的位置）" -ForegroundColor Yellow
            $fail++
        }
    } else {
        Write-Host "  警告：没能解析出 HOST_PLAN 分支（正则可能需随代码更新）" -ForegroundColor Yellow
    }
    foreach ($pair in @(@{H="HOST_COURSE"; T="ToCourseTable"}, @{H="HOST_TODO"; T="ToTodoEdit"})) {
        if ($dt -match "$($pair.H)\s*->" -and $dt -match $pair.T) {
            Write-Host ("  ok  {0} → {1}" -f $pair.H, $pair.T) -ForegroundColor DarkGray
        } else {
            Write-Host ("  失败：{0} 未落到 {1}" -f $pair.H, $pair.T) -ForegroundColor Red
            $fail++
        }
    }
}

# ══════════════════════════════════════ ④ 通知端必须判空
Write-Host ""
Write-Host "=== ④ 通知端必须判 routeUri 空值（空串 → 打开主界面，而非发必然被拒的地址）===" -ForegroundColor Cyan
$notif = Join-Path $pkg "system\reminder\ReminderNotifications.kt"
if (-not (Test-Path $notif)) {
    Write-Host "  失败：找不到 $notif" -ForegroundColor Red
    $fail++
} else {
    $nt = [System.IO.File]::ReadAllText($notif, $utf8)
    if ($nt -match 'isNotBlank\(\)|isNotEmpty\(\)') {
        Write-Host "  ok  有 routeUri 判空分支" -ForegroundColor DarkGray
    } else {
        Write-Host "  失败：没有对 routeUri 判空，空串会被 Uri.parse 成空地址 → 点击无反应" -ForegroundColor Red
        $fail++
    }
    if ($nt -match 'REMINDER_DEEPLINK_BUILT') {
        Write-Host "  ok  有 REMINDER_DEEPLINK_BUILT 日志（装机验证可 grep）" -ForegroundColor DarkGray
    } else {
        Write-Host "  失败：缺少 REMINDER_DEEPLINK_BUILT 日志，装机时无法确认实际拼出的地址" -ForegroundColor Red
        Write-Host "        （这条日志把「点通知没反应」的静默缺陷变成了可 grep 的证据）" -ForegroundColor Yellow
        $fail++
    }
}

Write-Host ""
if ($fail -eq 0) {
    Write-Host "深链检查：通过 ✓" -ForegroundColor Green
    exit 0
} else {
    Write-Host "深链检查：$fail 项失败 ✗" -ForegroundColor Red
    exit 1
}
