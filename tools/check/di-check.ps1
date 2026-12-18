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
            # 【只扫构造函数括号里的那一层参数，不进二级括号】
            # 此前不判深度，`val dataRestored: StateFlow<DataRestoredEvent?> =
            # _dataRestored.asStateFlow()` 之后紧跟的属性初始化里任何
            # `val x: T` 形态都会被当成构造参数。实测踩点：EventBus.kt 的
            # `val dataRestored: StateFlow<...>` 是**属性**（无构造参数），
            # 却被报成「参数不可解析：StateFlow」—— 假阳性，597 sha 之前就有。
            # 规则：出现不含 `val ` 的行且深度回到 0，说明参数列表已结束。
            if ($line -notmatch '\bval\s+\w+\s*:') {
                # 参数块里允许续行（注解行、纯类型行），但一旦遇到
                # 非参数行就说明构造器参数已经写完。
                if ($line -notmatch '^\s*(@|//|\*|\)|$)') { break }
            }
            if ($line -match '\bval\s+(\w+)\s*:\s*([A-Za-z0-9_.<>?]+)') {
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
Write-Host "=== ③ Noop 绑定 vs 真实实现（第 4 类孤儿接线：占位实现未替换）===" -ForegroundColor Cyan
#
# 【它防的是什么】
# 真实实现已经写好，但 DI 绑定还指着 Noop，界面上的日志说「尚未接入」。
# 实例（本工程真实发生过）：DomainModule 的 bindAutoBackupRunner(impl: NoopAutoBackupRunner)
#   而 BackupRepository 的 autoBackup 早已实现
#   → 用户以为有 7 份滚动备份，实际一份都没有，且不会报错、不会崩溃。
#
# 【为什么只 WARN 不阻断】
# 有些 Noop 是有意保留的：实现它需要某个依赖（如 Context / 系统能力），
# 而那个依赖当前不可得。这类「明知故留」不该挡住交付，但必须打印出来，
# 让人知道「这里有个功能没接」，而不是假装它接好了。
$noopBindings = @()
$diDir = Join-Path $pkg "di"
if (Test-Path $diDir) {
    $diFiles = Get-ChildItem $diDir -Recurse -Filter *.kt -ErrorAction SilentlyContinue
    foreach ($df in $diFiles) {
        $dlines = [System.IO.File]::ReadAllLines($df.FullName, [System.Text.Encoding]::UTF8)
        for ($k = 0; $k -lt $dlines.Length; $k++) {
            # 匹配形如：fun bindXxx(impl: NoopYyy): Zzz  /  bindXxx(impl: NoopYyy)
            #         也匹配全限定名：impl: com.x.y.NoopZzz
            #
            # 【为什么要把点号纳入 —— 反向验证暴露的漏判】
            # 我第一版只写 `(Noop\w+|\w*No[Oo]p\w+)`，它匹配不了 `com.a.b.NoopC`，
            # 于是「注入一个合法的 Noop 绑定」时检查器完全没反应（假通过）。
            # 现在把限定名段也吞进来，再取最后一段判 Noop。
            $m = [regex]::Match($dlines[$k], '\b(?:bind\w+)\s*\(\s*\w+\s*:\s*((?:[a-zA-Z_]\w*\.)*(?:Noop\w+|NoOp\w+))\s*\)')
            if (-not $m.Success) { continue }
            $noopFull = $m.Groups[1].Value
            # 取最后一段作为类名（去掉包名）
            $noopClass = ($noopFull -split '\.')[-1]
            $lineNo = $k + 1

            # 从 Noop 类的声明里找出它实现的接口
            $iface = ""
            foreach ($sf in (Get-ChildItem $pkg -Recurse -Filter *.kt -ErrorAction SilentlyContinue)) {
                $slines = [System.IO.File]::ReadAllLines($sf.FullName, [System.Text.Encoding]::UTF8)
                for ($q = 0; $q -lt $slines.Length; $q++) {
                    if ($slines[$q] -match ("\b(?:class|object)\s+" + [regex]::Escape($noopClass) + "\b")) {
                        # 形如 class NoopXxx : SomeInterface {   或  class NoopXxx(...) : SomeInterface
                        $im = [regex]::Match($slines[$q], ':\s*([A-Z]\w*)')
                        if ($im.Success) { $iface = $im.Groups[1].Value }
                        break
                    }
                }
                if ($iface) { break }
            }

            # 找该接口是否存在「非 Noop」的实现类
            #
            # 【正则为什么必须这么宽 —— 一次实测的反向验证】
            # 我第一版用：
            #   '\bclass\s+(\w+)\s*(?:@\w+\s*)?(?:\([^)]*\))?\s*:\s*[^\{]*\bIFACE\b'
            # 结果漏掉了真实实现，把「已修好的孤儿接线」误报成「无真实实现」。
            # 漏的原因是真实声明长这样（Kotlin 的注解可以带包名点号，构造器参数还能跨行）：
            #   class AutoBackupRunnerImpl @Inject constructor(
            #       private val repo: BackupRepository,
            #       ...
            #   ) : AutoBackupRunner
            #   → `\([^)]*\)` 匹配不了跨行参数，且 `:` 与接口之间隔了很多行。
            #
            # 所以改成「按类取整块文本再判」：从 class 声明行开始，累积到出现 `{` 或空行，
            # 在这段里找接口名。这样跨行构造器与多个注解都不影响。
            $realImpls = @()      # ★ 必须在 if 之前初始化：为空时 $realImpls.Contains() 会抛 null 调用
            if ($iface) {
                $escIface = [regex]::Escape($iface)
                foreach ($sf in (Get-ChildItem $pkg -Recurse -Filter *.kt -ErrorAction SilentlyContinue)) {
                    $slines = [System.IO.File]::ReadAllLines($sf.FullName, [System.Text.Encoding]::UTF8)
                    for ($si = 0; $si -lt $slines.Length; $si++) {
                        $cm = [regex]::Match($slines[$si], '\bclass\s+([A-Z]\w*)')
                        if (-not $cm.Success) { continue }
                        $implName = $cm.Groups[1].Value
                        if ($implName -match 'Noop|NoOp') { continue }

                        # 从声明行往后拼最多 12 行，直到遇到 `{`（类体开始）或连续空行
                        $chunk = $slines[$si]
                        for ($sj = $si + 1; $sj -lt [Math]::Min($si + 12, $slines.Length); $sj++) {
                            $chunk += "`n" + $slines[$sj]
                            if ($slines[$sj] -match '\{') { break }
                            if ([string]::IsNullOrWhiteSpace($slines[$sj]) -and $sj -gt $si + 3) { break }
                        }
                        if ($chunk -match ("\b" + $escIface + "\b")) {
                            if (-not $realImpls.Contains($implName)) { $realImpls += $implName }
                        }
                    }
                }
            }

            $noopBindings += [pscustomobject]@{
                File      = $df.Name
                Line      = $lineNo
                NoopClass = $noopClass
                Interface = $(if ($iface) { $iface } else { '(未识别接口)' })
                RealImpls = $realImpls
            }
        }
    }
}

if ($noopBindings.Count -eq 0) {
    Write-Host "  通过：di/ 下没有 Noop 绑定" -ForegroundColor Green
} else {
    $orphan = @($noopBindings | Where-Object { $_.RealImpls.Count -gt 0 })
    Write-Host ("  统计：di/ 下 Noop 绑定 {0} 处，其中「真实实现已存在但绑定仍指 Noop」{1} 处" -f $noopBindings.Count, $orphan.Count) -ForegroundColor DarkGray
    foreach ($nb in $noopBindings) {
        if ($nb.RealImpls.Count -gt 0) {
            Write-Host ("  ⚠ {0}:{1}  {2} 绑定仍指向 {3}" -f $nb.File, $nb.Line, $nb.Interface, $nb.NoopClass) -ForegroundColor Yellow
            Write-Host ("      而真实实现已存在：{0}" -f ($nb.RealImpls -join ', ')) -ForegroundColor Yellow
            Write-Host ("      危害：功能看起来接了，实际走的是空实现；不报错、不崩溃，最难发现") -ForegroundColor DarkYellow
        } else {
            Write-Host ("    · {0}:{1}  {2} → {3}（无真实实现，属有意保留）" -f $nb.File, $nb.Line, $nb.Interface, $nb.NoopClass) -ForegroundColor DarkGray
        }
    }
    if ($orphan.Count -gt 0) {
        Write-Host "  处置：把绑定改指真实实现，或确认 Noop 是有意保留并在 KDoc 写明原因" -ForegroundColor Yellow
        Write-Host "  ★ 本项只 WARN 不阻断（有意保留的 Noop 不该挡住交付，但必须被看见）" -ForegroundColor DarkGray
    }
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
