# doc-test-baseline-check.ps1 —— 文档里写的单测规模 vs 实际执行的单测规模
#
# ═══════════════════════════════════════════════════════════════════════════
# 为什么需要这个脚本
# ═══════════════════════════════════════════════════════════════════════════
#
# 本工程的「用例数」被写死在三份公开文档里（README / 交付说明 / 版本说明），
# 而这个数字**每加一条测试就会变**。
#
# 实测结果：这个数字已经连续过期三次 ——
#     19 → 70（9 类） → 88（12 类） → 267（29 类）
# 前两次过期的注释里都写着「文档结论没跟上代码」，然后又落后了。
#
# 同一个错犯三次，说明这不是疏忽，是**流程缺口**：
# check-all.ps1 原有的 14 项 BLOCK 里没有任何一项会去比「文档里的数字」和「实际数字」。
# run-tests 能证明「测试跑过了」（tests > 0），但不能证明「文档里写的那个数是对的」。
#
# 这个脚本补的就是这个洞。
#
# ═══════════════════════════════════════════════════════════════════════════
# 判定逻辑
# ═══════════════════════════════════════════════════════════════════════════
#
# 1) 从 test-results XML 读出实际规模（类数 + 用例数）。
#    —— 没有 XML 就退 2（「没跑」不等于「通过」）。
#
# 2) 在三份文档里找「当前基线」形态的断言：
#       · 形如 `267/267`、`267 个用例`、`29 个测试类`、`29 类 / 267 用例`
#    **只认「当前基线」上下文里的数字**，历史记录段（含「已作废」「过期」「历史」）
#    里的旧数字不判失败 —— 那些是刻意保留的考古记录，改掉反而丢失信息。
#
# 3) 必须找到至少一处当前基线断言；一处都找不到 → 退 3。
#    「文档里没写数字」比「写错了」更难发现，所以也判失败。
#
# 退码：0 通过 / 1 文档数字与实际不符 / 2 没有测试结果 / 3 文档里没有基线断言
#
# ═══════════════════════════════════════════════════════════════════════════
# 用法
# ═══════════════════════════════════════════════════════════════════════════
#   .\doc-test-baseline-check.ps1
#   .\doc-test-baseline-check.ps1 -RepoRoot <仓库根>

param(
    [string]$RepoRoot = "",
    # ASCII 副本的测试结果目录（run-tests-ascii 跑完会回拷到主工程的 build/）
    [string]$ResultsDir = ""
)

$ErrorActionPreference = "Stop"
$utf8 = [System.Text.Encoding]::UTF8

# ═══════════════════════════════════════════════ 1) 定位仓库根
if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    $probe = $PSScriptRoot
    while ($probe) {
        if (Test-Path (Join-Path $probe ".git")) { $RepoRoot = $probe; break }
        $parent = Split-Path $probe -Parent
        if ($parent -eq $probe) { break }
        $probe = $parent
    }
}
if ([string]::IsNullOrWhiteSpace($RepoRoot) -or -not (Test-Path $RepoRoot)) {
    Write-Host "[EXIT 3] 找不到仓库根" -ForegroundColor Red
    exit 3
}

Write-Host "════════════════════════════════════════════════════════════"
Write-Host " doc-test-baseline-check.ps1  (文档单测规模 vs 实际)"
Write-Host "════════════════════════════════════════════════════════════"
Write-Host "仓库: $RepoRoot"

# ═══════════════════════════════════════════════ 2) 读实际规模
if ([string]::IsNullOrWhiteSpace($ResultsDir)) {
    $ResultsDir = Join-Path $RepoRoot "android\app\build\test-results\testDebugUnitTest"
}
if (-not (Test-Path $ResultsDir)) {
    Write-Host "[EXIT 2] 没有测试结果目录：$ResultsDir" -ForegroundColor Red
    Write-Host "         先跑 tools\check\run-tests.ps1（或用 run-tests-ascii.ps1 后回拷）。" -ForegroundColor Yellow
    Write-Host "         **『没跑』不等于『通过』** —— 本脚本不会在无凭证时给绿。" -ForegroundColor Yellow
    exit 2
}

$xmlFiles = Get-ChildItem $ResultsDir -Filter "TEST-*.xml" -File
if ($xmlFiles.Count -eq 0) {
    Write-Host "[EXIT 2] $ResultsDir 下没有 TEST-*.xml（零执行）" -ForegroundColor Red
    exit 2
}

$actualClasses = $xmlFiles.Count
$actualTests = 0
foreach ($f in $xmlFiles) {
    $raw = [System.IO.File]::ReadAllText($f.FullName, $utf8)
    $m = [regex]::Match($raw, '<testsuite\s[^>]*>')
    if (-not $m.Success) { continue }
    $t = [regex]::Match($m.Value, 'tests="(\d+)"')
    if ($t.Success) { $actualTests += [int]$t.Groups[1].Value }
}

if ($actualTests -le 0) {
    Write-Host "[EXIT 2] XML 存在但用例数为 0 —— 与『零执行』同处理" -ForegroundColor Red
    exit 2
}

Write-Host "实际规模: $actualClasses 个测试类 / $actualTests 个用例" -ForegroundColor Cyan

# ═══════════════════════════════════════════════ 3) 三份公开文档
$docs = @(
    @{ Path = (Join-Path $RepoRoot "README.md");             Label = "README.md" },
    @{ Path = (Join-Path $RepoRoot "输出\交付说明.md");      Label = "输出/交付说明.md" },
    @{ Path = (Join-Path $RepoRoot "输出\版本说明.md");      Label = "输出/版本说明.md" }
)

# 历史记录段的标记词：命中任一即认为该行是考古内容。
# 这些段落里出现旧数字是**故意的**，不能判失败。
$historyMarkers = @(
    '已作废', '过期', '历史记录', '历史结论', '旧结论', '此前', '曾写', '三者均',
    '再更正', '三更正', '当时结论', '当时', '曾多次写', '反复引用', '被十几份',
    '只有 2 个类', '没有时间戳', '❌', '✅「', '考古'
)

# 「当前基线」的特征词：同一行必须出现这些，才把它当成**现行断言**。
# —— 这是本脚本最关键的一处收窄。
#
# 第一版没有这个门槛，只按「N/N 分数 + 含『通过』」判，结果把交付说明里
# 十几处**刻意保留的历史考古**全报成失败（19/19、70/70、88/88、「2 个类」…）。
# 那些数字是故意留着的：文档专门写了「保留 70 这段是为了留下『结论连续三次过期』的记录」。
# 一个把正确的文档判成错的检查，比没有检查更糟 —— 它会被关掉。
#
# 所以现在只认显式的现行断言词。历史段即便漏了 marker，也不会因为出现旧分数就被判红。
$currentMarkers = @('当前基线', '当前真实结果', '通过情况')

$findings = @()
$baselineHits = 0

foreach ($doc in $docs) {
    if (-not (Test-Path $doc.Path)) {
        Write-Host "  ⚠ 跳过（不存在）：$($doc.Label)" -ForegroundColor Yellow
        continue
    }
    $lines = [System.IO.File]::ReadAllLines($doc.Path, $utf8)

    for ($i = 0; $i -lt $lines.Length; $i++) {
        $line = $lines[$i]

        # 考古段：整行带历史标记 → 跳过
        $isHistory = $false
        foreach ($mk in $historyMarkers) {
            if ($line.Contains($mk)) { $isHistory = $true; break }
        }
        if ($isHistory) { continue }

        # 【收窄】必须是「现行基线」断言才判。取本行 + 上两行，凑「表格值行」的情形
        # （README / 交付说明里「测试类 | 29 个」「用例数 | 267 个」「通过情况 | 267/267」
        #   是分成几行的表格，特征词在 key 列而不是值列）。
        $window = @()
        for ($k = [Math]::Max(0, $i - 2); $k -le $i; $k++) { $window += $lines[$k] }
        $ctx = $window -join "`n"

        $isCurrent = $false
        foreach ($mk in $currentMarkers) {
            if ($ctx.Contains($mk)) { $isCurrent = $true; break }
        }
        if (-not $isCurrent) { continue }

        $checked = 0

        # 找形如 `267/267` 的分数断言
        foreach ($f in [regex]::Matches($line, '(\d{2,4})\s*/\s*(\d{2,4})')) {
            $a = [int]$f.Groups[1].Value
            $b = [int]$f.Groups[2].Value
            if ($a -ne $b) { continue }
            if ($a -lt 10) { continue }
            $checked++
            if ($a -ne $actualTests) {
                $findings += [pscustomobject]@{ Doc = $doc.Label; Line = $i + 1; Found = "$a/$b"; Kind = '分数断言'; Text = $line.Trim() }
            }
        }

        # 找形如 `N 个测试类` / `N 类 / M 用例`
        foreach ($c in [regex]::Matches($line, '(\d{1,3})\s*(?:个测试类|个类|类\s*/\s*\d+\s*用例)')) {
            $n = [int]$c.Groups[1].Value
            if ($n -lt 2) { continue }
            $checked++
            if ($n -ne $actualClasses) {
                $findings += [pscustomobject]@{ Doc = $doc.Label; Line = $i + 1; Found = "$n 类"; Kind = '类数断言'; Text = $line.Trim() }
            }
        }

        # 找形如 `M 个用例` / `M 用例`
        foreach ($c in [regex]::Matches($line, '(\d{2,4})\s*(?:个用例|用例(?!数))')) {
            $n = [int]$c.Groups[1].Value
            if ($n -lt 10) { continue }
            $checked++
            if ($n -ne $actualTests) {
                $findings += [pscustomobject]@{ Doc = $doc.Label; Line = $i + 1; Found = "$n 用例"; Kind = '用例数断言'; Text = $line.Trim() }
            }
        }

        if ($checked -gt 0) { $baselineHits += $checked }
    }
}

# ═══════════════════════════════════════════════ 4) 结论
Write-Host ""
if ($baselineHits -eq 0) {
    Write-Host "[EXIT 3] 三份文档里一处「当前基线」断言都没找到" -ForegroundColor Red
    Write-Host "         「文档里没写数字」比「写错了」更难发现 —— 同样判失败。" -ForegroundColor Yellow
    Write-Host "         至少在一处写下：当前基线 $actualClasses 个测试类 / $actualTests 个用例，$actualTests/$actualTests 通过。" -ForegroundColor Yellow
    exit 3
}

Write-Host "扫描到 $baselineHits 处「当前基线」类断言（已排除历史记录段）" -ForegroundColor DarkGray

# 同一 (doc,line) 上可能同时命中分数与类数/用例数，去重后报
# 【必须用 @() 包一层】：只有一条命中时 Sort-Object -Unique 返回**标量**而不是数组，
# 标量没有 .Count（PowerShell 5.1 下是真的没有，不是 1），
# 于是报错信息里会印出「失败： 处」—— 计数凭空消失。
# 这是本脚本第一版的实际 bug：判定对了，但输出是坏的。
$distinct = @($findings | Sort-Object Doc, Line -Unique)
$failCount = $distinct.Count

if ($failCount -eq 0) {
    Write-Host "文档单测规模自检：通过 ✓（文档与实测一致）" -ForegroundColor Green
    exit 0
}

Write-Host "失败：$failCount 处文档断言与实测不符" -ForegroundColor Red
Write-Host ""
foreach ($f in $distinct) {
    Write-Host "  $($f.Doc):$($f.Line)  [$($f.Kind)] 写的是 $($f.Found)" -ForegroundColor Red
    $t = $f.Text
    if ($t.Length -gt 110) { $t = $t.Substring(0, 110) + "…" }
    Write-Host "      $t" -ForegroundColor DarkGray
}
Write-Host ""
Write-Host "  实测：$actualClasses 个测试类 / $actualTests 个用例" -ForegroundColor Yellow
Write-Host "  修法：把上述位置的数字改成实测值（历史记录段里的旧数字**不要改**，那是考古记录）" -ForegroundColor Yellow
Write-Host ""
Write-Host "文档单测规模自检：$failCount 项失败 ✗" -ForegroundColor Red
exit 1
