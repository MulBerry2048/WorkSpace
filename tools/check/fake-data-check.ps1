# fake-data-check.ps1 —— 假数据常驻检查
#
# 归属：eng-lead/eng-a-core
#
# ═══════════════════════════════════════════════════════════════════════
# 【这是常驻检查，不是一次性排查】
#
# 背景：本工程 UI 层用「函数参数默认值」的方式注入假数据：
#     fun ProfileScreen(
#         onNavigate: ...,
#         statsProvider: ProfileStatsProvider = remember { FakeProfileStats() },   ← 危险形态
#     )
# 生产调用方（ScreenBindings.kt）**没有传**这个参数，于是 Fake 成了生产实现。
# 而编译器不报错、静态检查不报错、真机冒烟也看不出——界面渲染得完全正常。
#
# 「默认参数」是假数据最好的藏身之处：
#   - 它让 UI 层「不用改签名就能跑」，看似优雅
#   - 但它让假数据成为**生产默认行为**
#   - 检测手段只有两条：① grep（本脚本）② 清库看界面是否变空
#     而 ② 只对「真的读库」的页面有效，所以 ① 必须先做、且必须常驻。
#
# 2026-12-14 实测基线（8 处生产装配，全部被下面四条判据命中）：
#   ui/screens/plan/PlanData.kt:618                              by FakePlanData            [判据二 + 四]
#   ui/screens/course/CourseSecData.kt:397                       ?: remember { Fake... }    [判据三]
#   ui/screens/profile/ProfileScreen.kt:82                       = remember { Fake... }     [判据一]
#   ui/screens/profile/ProfileScreen.kt:83                       = remember { Fake... }     [判据一]
#   ui/screens/profile/SettingsHomeScreen.kt:81                  = remember { Fake... }     [判据一]
#   ui/screens/profile/SettingsHomeScreen.kt:82                  = remember { Fake... }     [判据一]
#   ui/screens/profile/AppearanceSettingsScreen.kt:68            = remember { Fake... }     [判据一]
#   ui/screens/profile/AppearanceSettingsScreen.kt:69            = remember { Fake... }     [判据一]
#   ui/screens/profile/DataManageScreen.kt:71                    = remember { Fake... }     [判据一]
#   ui/screens/profile/DataManageScreen.kt:72                    = remember { Fake... }     [判据一]
#   ui/screens/profile/AboutScreen.kt:80                         = remember { Fake... }     [判据一]
#
# 合法例外（白名单，不算违规）：
#   ui/screens/timetable/state/CourseTableDataSource.kt:107  SampleCourseTableDataSource
#     —— 该类 KDoc 自写「只用于 Compose 预览与离线断言，不得出现在生产装配里」，
#        且生产走 CourseTableDataSourceHolder → DaoCourseTableDataSource。
#     —— 它前面没有 `= remember {` / `?:` / `by`，本身不会被四条判据命中；
#        但 `rememberSampleDataSource()` 出现在文件里，需要白名单排除，否则误报。
#
# ═══════════════════════════════════════════════════════════════════════
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\fake-data-check.ps1"
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\fake-data-check.ps1" -Verbose
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\fake-data-check.ps1" -NoAllowList
#
# 退出码：
#   0  生产装配 0 处假数据（白名单除外）
#   1  有假数据（详见输出清单）
#   3  环境不成立（找不到工程目录 / 没有 .kt 文件）
#
# 注意：脚本以 UTF-8 with BOM 保存。本机只有 PowerShell 5.1，
#       无 BOM 时会按 GBK 解析本文件里的中文，导致语法错误。

param(
    [string]$RepoRoot = "",
    [switch]$NoAllowList,
    [switch]$Verbose
)

$ErrorActionPreference = "Stop"

# ═══════════════════════════════════════════════ 1) 定位工程
if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    # 【路径定位：向上探测 .git】
    # 旧写法取「脚本目录的上两级」当会话目录再拼 "仓库\android"，
    # 它依赖脚本位于 <对话目录>\临时\检查\。脚本移到 仓库\tools\check\ 后会拼成
    # 仓库\仓库\android → 失效。改成向上找 .git，放哪一层都能定位。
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
$srcRoot = Join-Path $RepoRoot "app\src\main\java\com\workspace\timetable"

Write-Host "════════════════════════════════════════════════════════════"
Write-Host " fake-data-check.ps1  (假数据常驻检查)"
Write-Host "════════════════════════════════════════════════════════════"
Write-Host "扫描根: $srcRoot"

if (-not (Test-Path $srcRoot)) {
    Write-Host "[EXIT 3] 源码目录不存在：$srcRoot" -ForegroundColor Red
    exit 3
}

$ktFiles = @(Get-ChildItem $srcRoot -Recurse -Filter *.kt -ErrorAction SilentlyContinue |
             Where-Object { $_.FullName -match '\\src\\main\\' -and $_.FullName -notmatch '\\build\\' })
if ($ktFiles.Count -eq 0) {
    Write-Host "[EXIT 3] 没找到任何 .kt 文件" -ForegroundColor Red
    exit 3
}
Write-Host ("待扫文件: {0} 个" -f $ktFiles.Count)

# ═══════════════════════════════════════════════ 2) 四条判据
# 判据一（最危险）：Fake 出现在函数参数的默认值里
#   `statsProvider: ProfileStatsProvider = remember { FakeProfileStats() }`
#   注意要容忍多空格、泛型、显式类型标注
$P1 = ':\s*[\w\.<>]+\s*=\s*remember\s*\{\s*Fake\w+'

# 判据二：delegate 到 Fake
#   `internal object PlanData : PlanDataPort by FakePlanData`
$P2 = ':\s*[\w\.<>]+\s+by\s+Fake\w+'

# 判据三：elvis 兜底到 Fake
#   `data ?: remember { FakeCourseSecRepo() }`
$P3 = '\?:\s*remember\s*\{\s*Fake\w+'

# 判据四（修正版）：**按「Fake 类是否被生产路径引用」判，而不是「IS_FAKE 常量是否存在」**
#
# 为什么改：`IS_FAKE = true` 是「Fake 类的自证标注」，不是「假数据在产线上」。
# 而且按本工程规范「假数据必须自证」，**Fake 类就必须带这个常量** ——
# 它带着标注是规范执行到位，不是缺陷。
#
# 旧版把两者混在一个数字里，导致「以为还有 16 处要改，实际只有 9 处」，浪费人力。
# 新版分三段输出：
#   A. 生产假数据点（真问题，必须修）
#   B. 已下线 Fake 类（带 IS_FAKE 自证，保留供 @Preview / 单测，不删）
#   C. 白名单合法例外
$P4 = 'IS_FAKE\s*=\s*true'

# 白名单（合法例外）：文件路径 + 必须匹配的行内容
$allowList = @(
    @{
        Path    = 'CourseTableDataSource.kt'
        Pattern = 'SampleCourseTableDataSource|rememberSampleDataSource'
        Why     = '预览/离线断言专用；KDoc 自写「不得出现在生产装配里」，生产走 Holder → DaoCourseTableDataSource'
    }
)

# ═══════════════════════════════════════════════ 3) 扫描
# 三段分类：
#   $findA  生产假数据点（真问题）—— 判据一/二/三命中，且引用的 Fake 类**在生产代码里被引用**
#   $findB  已下线 Fake 类（带 IS_FAKE 自证，保留供预览/单测，不删）
#   $allowed 白名单合法例外
$findA   = New-Object System.Collections.ArrayList
$findB   = New-Object System.Collections.ArrayList
$allowed = New-Object System.Collections.ArrayList

function Get-RelPath([string]$full) {
    return $full.Replace($srcRoot, '').TrimStart('\')
}

# ---- 3a) 先收集全部 Fake 类定义名 ----
#   匹配 `class FakeXxx` / `object FakeXxx`（含 internal / private / abstract 等修饰）
$fakeClassNames = New-Object System.Collections.ArrayList
foreach ($file in $ktFiles) {
    $lines = [System.IO.File]::ReadAllLines($file.FullName)
    foreach ($text in $lines) {
        $m = [regex]::Match($text, '\b(?:class|object)\s+(Fake\w+)')
        if ($m.Success) {
            $nm = $m.Groups[1].Value
            if (-not $fakeClassNames.Contains($nm)) { [void]$fakeClassNames.Add($nm) }
        }
    }
}

# ---- 3b) 判断每个 Fake 类是否「被生产路径引用」----
#   规则：在该类**定义文件之外**的非注释行里出现 `FakeXxx` → 视为被引用。
#   另外：出现在 @Preview 函数体内 / test 目录里的引用不算生产引用。
$fakeIsLive = @{}
foreach ($nm in $fakeClassNames) {
    $fakeIsLive[$nm] = $false
    foreach ($file in $ktFiles) {
        $lines = [System.IO.File]::ReadAllLines($file.FullName)
        for ($i = 0; $i -lt $lines.Count; $i++) {
            $text = $lines[$i]
            $trim = $text.Trim()
            if ($trim.StartsWith('*') -or $trim.StartsWith('//') -or $trim.StartsWith('/*')) { continue }
            # 定义行本身不算
            if ($text -match "\b(?:class|object)\s+$([regex]::Escape($nm))\b") { continue }
            if ($text -notmatch "\b$([regex]::Escape($nm))\b") { continue }

            # @Preview 上下文：向上看 20 行是否有 @Preview，若有则跳过
            $inPreview = $false
            for ($k = [Math]::Max(0, $i - 20); $k -lt $i; $k++) {
                if ($lines[$k] -match '@Preview') { $inPreview = $true; break }
            }
            if ($inPreview) { continue }

            $fakeIsLive[$nm] = $true
            break
        }
        if ($fakeIsLive[$nm]) { break }
    }
}

# ---- 3c) 逐行分类 ----
foreach ($file in $ktFiles) {
    $rel = Get-RelPath $file.FullName
    $lines = [System.IO.File]::ReadAllLines($file.FullName)

    for ($i = 0; $i -lt $lines.Count; $i++) {
        $text = $lines[$i]
        $ln = $i + 1

        # 纯注释行不算（避免文档里举例被误报）
        $trim = $text.Trim()
        if ($trim.StartsWith('*') -or $trim.StartsWith('//') -or $trim.StartsWith('/*')) { continue }

        $cats = @()
        if ($text -match $P1) { $cats += '判据一·默认参数' }
        if ($text -match $P2) { $cats += '判据二·delegate' }
        if ($text -match $P3) { $cats += '判据三·elvis兜底' }
        $isMark = ($text -match $P4)
        if ($cats.Count -eq 0 -and -not $isMark) { continue }

        # 白名单判定（先做，最高优先）
        $isAllowed = $false
        $allowWhy = ''
        if (-not $NoAllowList) {
            foreach ($a in $allowList) {
                if ($rel -like "*$($a.Path)" -and ($text -match $a.Pattern -or $rel -match $a.Pattern)) {
                    $isAllowed = $true
                    $allowWhy = $a.Why
                    break
                }
            }
        }
        if ($isAllowed) {
            [void]$allowed.Add([pscustomobject]@{ File=$rel; Line=$ln; Cat=($cats -join ' + '); Text=$trim; Why=$allowWhy })
            continue
        }

        # 判据一/二/三命中 → 看引用的 Fake 类是否还活着
        if ($cats.Count -gt 0) {
            # 找出本行引用的 Fake 类名
            $refd = [regex]::Matches($text, '\b(Fake\w+)\b') | ForEach-Object { $_.Groups[1].Value } | Select-Object -Unique
            $live = $false
            foreach ($r in $refd) { if ($fakeIsLive.ContainsKey($r) -and $fakeIsLive[$r]) { $live = $true; break } }
            # 若该 Fake 类已无生产引用（说明这行本身是最后一处引用 → 也应算活）
            # 保守起见：判据一/二/三命中的行一律归 A（它就是引用点）
            [void]$findA.Add([pscustomobject]@{ File=$rel; Line=$ln; Cat=($cats -join ' + '); Text=$trim; FakeRef=($refd -join ',') })
            continue
        }

        # 仅判据四命中（IS_FAKE = true）→ 归 B（自证标注，不是生产假数据）
        $cls = ''
        for ($k = $i; $k -ge [Math]::Max(0, $i - 40); $k--) {
            $m = [regex]::Match($lines[$k], '\b(?:class|object)\s+(Fake\w+)')
            if ($m.Success) { $cls = $m.Groups[1].Value; break }
        }
        [void]$findB.Add([pscustomobject]@{
            File = $rel; Line = $ln; Cat = '判据四·自证标注'; Text = $trim; FakeClass = $cls
            Live = $(if ($cls -and $fakeIsLive.ContainsKey($cls)) { $fakeIsLive[$cls] } else { $false })
        })
    }
}

# ═══════════════════════════════════════════════ 4) 输出（三段分开，不许混成一个数字）
Write-Host ""
Write-Host "════ A. 生产假数据点（真问题，必须修）════════════════════════"
if ($findA.Count -eq 0) {
    Write-Host "  A = 0 处 ✓" -ForegroundColor Green
} else {
    $byFile = $findA | Group-Object File | Sort-Object Name
    foreach ($g in $byFile) {
        Write-Host ("  {0}" -f $g.Name) -ForegroundColor Yellow
        foreach ($f in $g.Group) {
            Write-Host ("    L{0,-5} [{1}]" -f $f.Line, $f.Cat)
            Write-Host ("           {0}" -f $f.Text)
        }
    }
    Write-Host ""
    Write-Host ("  A = {0} 处，分布 {1} 个文件" -f $findA.Count, $byFile.Count) -ForegroundColor Yellow
}

Write-Host ""
Write-Host "════ B. 已下线 Fake 类（带自证标注，保留供 @Preview/单测，不删）════"
if ($findB.Count -eq 0) {
    Write-Host "  B = 0 处"
} else {
    $bLive = @($findB | Where-Object { $_.Live })
    foreach ($f in ($findB | Sort-Object File, Line)) {
        $tag = if ($f.Live) { '⚠ 仍有生产引用' } else { '已下线' }
        Write-Host ("  {0}:{1}  {2}  [{3}]" -f $f.File, $f.Line, $f.FakeClass, $tag)
    }
    Write-Host ""
    Write-Host ("  B = {0} 处（其中仍有生产引用 {1} 处）" -f $findB.Count, $bLive.Count) -ForegroundColor DarkGray
    if ($bLive.Count -gt 0) {
        Write-Host "  ⚠ B 段出现「仍有生产引用」说明该 Fake 类被生产代码用到，应改判据或接入真库" -ForegroundColor Yellow
    }
}

if ($allowed.Count -gt 0) {
    Write-Host ""
    Write-Host "════ C. 白名单（合法例外，已忽略）══════════════════════════"
    foreach ($a in $allowed) {
        Write-Host ("  {0}:{1}  {2}" -f $a.File, $a.Line, $a.Text)
        Write-Host ("      理由：{0}" -f $a.Why) -ForegroundColor DarkGray
    }
    Write-Host ("  C = {0} 处" -f $allowed.Count) -ForegroundColor DarkGray
} else {
    Write-Host ""
    Write-Host "════ C. 白名单（合法例外，已忽略）══════════════════════════"
    Write-Host "  C = 0 处"
}

Write-Host ""
Write-Host "════ 三段汇总 ══════════════════════════════════════════════"
Write-Host ("  A. 生产假数据点（必须修）      = {0}" -f $findA.Count) -ForegroundColor $(if ($findA.Count -gt 0) { "Red" } else { "Green" })
Write-Host ("  B. 已下线 Fake 类（保留不删）  = {0}" -f $findB.Count) -ForegroundColor DarkGray
Write-Host ("  C. 白名单合法例外              = {0}" -f $allowed.Count) -ForegroundColor DarkGray
Write-Host ""
Write-Host "  ★ 行动清单只看 A 段。B 段是「假数据必须自证」规范执行到位，不是技术债。" -ForegroundColor Cyan

# ═══════════════════════════════════════════════ 5) 按 owner 归类（辅助分派，只看 A 段）
if ($findA.Count -gt 0) {
    Write-Host ""
    Write-Host "── A 段按归属统计 ────────────────────────────────────────"
    function Get-Owner([string]$p) {
        if ($p -match 'ui/screens/course/|ui\\screens\\course\\')      { return 'eng-d2' }
        if ($p -match 'ui/screens/timetable/|ui\\screens\\timetable\\') { return 'eng-d1' }
        if ($p -match 'ui/screens/todo/|ui\\screens\\todo\\')          { return 'eng-f' }
        if ($p -match 'ui/screens/plan/|ui\\screens\\plan\\')          { return 'eng-e' }
        if ($p -match 'ui/screens/profile/|ui\\screens\\profile\\')    { return 'eng-h' }
        if ($p -match 'ui/nav/|ui\\nav\\')                             { return 'eng-g-nav' }
        if ($p -match 'ui/tokens/|ui/common/|ui\\tokens\\|ui\\common\\') { return 'eng-c-design' }
        return 'other'
    }
    $findA | ForEach-Object { Get-Owner $_.File } | Group-Object |
        Sort-Object Count -Descending |
        ForEach-Object { Write-Host ("  {0,-14} {1} 处" -f $_.Name, $_.Count) }
}

Write-Host ""
Write-Host "════════════════════════════════════════════════════════════"

# ═══════════════════════════════════════════════ 6) 退出码（只看 A 段；B/C 不算问题）
if ($findA.Count -gt 0) {
    Write-Host ("结果：A 段（生产假数据点）仍有 {0} 处（exit 1）" -f $findA.Count) -ForegroundColor Red
    Write-Host "说明：假数据在 UI 上完全看不出差别；替换点是各页面函数的默认参数或 delegate。" -ForegroundColor DarkGray
    exit 1
}
Write-Host ("结果：A 段 0 处（生产假数据已清零）；B 段 {0} 处为预览/单测保留（exit 0）" -f $findB.Count) -ForegroundColor Green
exit 0
