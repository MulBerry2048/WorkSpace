# di-check.ps1 —— Hilt 注入图 L1 静态自查（不占构建锁）
#
# 归属：eng-lead/eng-b-domain
# 由来：2026-12-14 首次 assembleDebug 失败在 hiltJavaCompileDebug：
#   [Dagger/MissingBinding] android.content.Context cannot be provided without an @Provides-annotated method.
#       android.content.Context is injected at ReminderScheduler(context)
# 关键事实：**compileDebugKotlin 完全不检查 Dagger 注入图的完整性**，依赖图校验只在 hiltJavaCompileDebug 做。
#   → 所以前 8 轮「Kotlin 0 错误」都没暴露这个缺口。
#   → 任何 @Inject constructor 的参数类型/限定符错误，都要等 assembleDebug 才暴露。
# 本脚本把这件事提前到 L1：几秒出结果，不排队、不占锁。
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\di-check.ps1"
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\di-check.ps1" -RepoRoot <android 根>
#
# exit code：0 通过 / 1 发现问题 / 4 环境错误
#
# 检查两条：
#   ① 裸 Context 禁令：@Inject constructor 里出现 `Context` 必须带 @ApplicationContext 或 @ActivityContext
#      （Hilt 只提供这两个带限定符的绑定，裸 Context 必然 MissingBinding）
#   ② 参数可解析性：每个参数类型必须满足其一 —— 带 Hilt 限定符 / 有 @Inject 构造器 / 被 @Provides 或 @Binds 提供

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
$allText = (Get-ChildItem $pkg -Recurse -Filter *.kt |
    ForEach-Object { [System.IO.File]::ReadAllText($_.FullName, $utf8) }) -join "`n"

# 有 @Inject 构造器的类（两种写法都收）
$injectClasses = New-Object System.Collections.Generic.HashSet[string]
foreach ($m in [regex]::Matches($allText, 'class\s+(\w+)\s*@Inject constructor')) {
    [void]$injectClasses.Add($m.Groups[1].Value)
}
foreach ($m in [regex]::Matches($allText, '(?m)^(?:@\w+\s+)*class\s+(\w+)[^\r\n]*@Inject\s+constructor')) {
    [void]$injectClasses.Add($m.Groups[1].Value)
}

# @Provides / @Binds 提供的类型
$provided = New-Object System.Collections.Generic.HashSet[string]
foreach ($m in [regex]::Matches($allText, 'fun\s+provide\w*\([^)]*\)\s*:\s*([A-Za-z0-9_.<>?]+)')) {
    [void]$provided.Add((($m.Groups[1].Value -split '<')[0] -split '\.')[-1])
}
foreach ($m in [regex]::Matches($allText, '@Binds[\s\S]{0,400}?fun\s+\w+\([^)]*\)\s*:\s*([A-Za-z0-9_.<>?]+)')) {
    [void]$provided.Add((($m.Groups[1].Value -split '<')[0] -split '\.')[-1])
}

# 框架可直接注入的类型（不归本工程管）
$builtin = @(
    'Long', 'Int', 'Short', 'Byte', 'Float', 'Double', 'Boolean', 'Char', 'String',
    'Unit', 'Flow', 'List', 'Map', 'Set', 'Array', 'CoroutineScope',
    'Function0', 'Function1', 'AppDatabase', 'Context'
)

$bareContext = @()
$unresolved = @()

foreach ($f in (Get-ChildItem $pkg -Recurse -Filter *.kt -File)) {
    $rel = $f.FullName.Substring($pkg.Length).TrimStart('\', '/') -replace '\\', '/'
    $lines = [System.IO.File]::ReadAllLines($f.FullName, $utf8)
    for ($i = 0; $i -lt $lines.Length; $i++) {
        if ($lines[$i] -notmatch '@Inject\s+constructor\s*\(') { continue }
        $j = $i + 1
        while ($j -lt $lines.Length -and $lines[$j] -notmatch '^\s*\)') {
            $line = $lines[$j]
            if ($line -match 'val\s+(\w+)\s*:\s*([A-Za-z0-9_.<>?]+)') {
                $typeFull = $matches[2]
                $typeSimple = ((($typeFull -split '<')[0]) -split '\.')[-1]
                $hasQualifier = $line -match '@(Application|Activity)Context' -or $line -match '@Named\('

                # ① 裸 Context
                if ($typeSimple -eq 'Context' -and -not ($line -match '@(Application|Activity)Context')) {
                    $bareContext += "${rel}:$($j + 1)  $($line.Trim())"
                }
                # ② 参数可解析性
                if (-not $hasQualifier -and
                    -not $injectClasses.Contains($typeSimple) -and
                    -not $provided.Contains($typeSimple) -and
                    -not ($builtin -contains $typeSimple)) {
                    $unresolved += "${rel}:$($j + 1)  $typeSimple"
                }
            }
            $j++
        }
    }
}

$fail = 0
Write-Host ""
Write-Host "=== ① 裸 Context 禁令（Hilt 只有 @ApplicationContext / @ActivityContext 两个绑定）===" -ForegroundColor Cyan
if ($bareContext.Count -eq 0) {
    Write-Host "  通过：0 处裸 Context" -ForegroundColor Green
} else {
    Write-Host "  失败：$($bareContext.Count) 处裸 Context —— 必然在 hiltJavaCompileDebug 报 Dagger/MissingBinding" -ForegroundColor Red
    $bareContext | ForEach-Object { Write-Host "    $_" -ForegroundColor Red }
    Write-Host "  修法：加 @ApplicationContext（应用级单例）或 @ActivityContext（随 Activity 生命周期）" -ForegroundColor Yellow
    $fail++
}

Write-Host ""
Write-Host "=== ② @Inject 构造器参数可解析性 ===" -ForegroundColor Cyan
Write-Host "  统计：有 @Inject 构造器的类 $($injectClasses.Count) 个 / @Provides 或 @Binds 提供 $($provided.Count) 个类型" -ForegroundColor DarkGray
if ($unresolved.Count -eq 0) {
    Write-Host "  通过：全部参数可解析" -ForegroundColor Green
} else {
    Write-Host "  失败：$($unresolved.Count) 个参数无法解析（类型既无 @Inject 构造器，也未被 @Provides/@Binds 提供）" -ForegroundColor Red
    $unresolved | Sort-Object -Unique | ForEach-Object { Write-Host "    $_" -ForegroundColor Red }
    $fail++
}

Write-Host ""
if ($fail -eq 0) {
    Write-Host "DI 注入图自查：通过 ✓" -ForegroundColor Green
    Write-Host "（注意：这是 L1 静态推断，不能替代 hiltJavaCompileDebug 的真实校验；但能提前抓出裸 Context 与漏绑定。）" -ForegroundColor DarkGray
    exit 0
} else {
    Write-Host "DI 注入图自查：$fail 项失败 ✗" -ForegroundColor Red
    exit 1
}
