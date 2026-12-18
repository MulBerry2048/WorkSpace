# check-all.ps1 —— 里程碑持久性检查（交付前的验收单）
#
# 归属：eng-lead/eng-a-core
#
# ═══════════════════════════════════════════════════════════════════════
# 【这个脚本解决什么问题】
#
# 本项目已经发生过 4 次「提交污染 / 里程碑静默回退」。每一次的问题都不是
# 「没人检查」，而是「检查过，但检查结果散落在十几个脚本里，没人每次都全跑」。
#
# 典型后果：
#   · 某个里程碑某一轮被回退（如 dfa0b94 删掉 MaintenanceScheduler 接线）
#   · 下一次有人重新实现了它，但没人知道「这个曾经坏过」
#   · 到了交付才发现「以为已达成，其实没达成」
#
# 本脚本把每个里程碑绑到一个可复跑的检查上，一次跑完给出总表：
#
#   | 里程碑 | 脚本 | EXIT | 说明 |
#
# 判定规则（三类）：
#   BLOCK    —— 非 0 就整体失败（已达成且必须守住的里程碑）
#   ADJUDGED —— 非 0 但不阻断（规格空白/已知缺口，已由 eng-lead 裁定保留）
#   SKIP     —— 本次不跑（-SkipBuild 跳过的慢检查）
#
# ═══════════════════════════════════════════════════════════════════════
# 【用法】
#
#   # 快速模式：只跑静态检查（约 5-30 秒），跳过构建与单测
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\check-all.ps1" -SkipBuild
#
#   # 全量模式：含 build-guard 与 run-tests-ascii（可能需要 3-5 分钟）
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\check-all.ps1"
#
#   # 只看某一类
#   powershell -NoProfile -ExecutionPolicy Bypass -File "...\check-all.ps1" -Only fk,fake,arch
#
#   # 跳过需要设备的检查（无模拟器时）
#   powershell -NoProfile -ExecutionPolicy Bypass -File "...\check-all.ps1" -SkipDevice
#
# 退出码：
#   0  所有 BLOCK 项为 0（ADJUDGED 项非 0 也不影响）
#   1  至少一个 BLOCK 项非 0
#   3  环境不成立（找不到脚本目录等）
#
# 注意：脚本以 UTF-8 with BOM 保存。本机只有 PowerShell 5.1，
#       无 BOM 时会按 GBK 解析本文件里的中文，导致语法错误。

param(
    [string]$RepoRoot = "",
    [string]$ScriptDir = "",
    # 跳过慢检查：build-guard（构建）与 run-tests-ascii（单测）
    [switch]$SkipBuild,
    # 跳过需要设备的检查：fk-check（读设备库）
    [switch]$SkipDevice,
    # 只跑指定项（逗号分隔的关键字，匹配 Name 或 Script）
    [string[]]$Only = @(),
    # 单项超时秒数（默认 180）
    [int]$TimeoutSec = 180
)

$ErrorActionPreference = "Continue"

# ═══════════════════════════════════════════════ 1) 定位路径
if ([string]::IsNullOrWhiteSpace($ScriptDir)) {
    $ScriptDir = $PSScriptRoot
}
if (-not (Test-Path $ScriptDir)) {
    Write-Host "[EXIT 3] 找不到脚本目录：$ScriptDir" -ForegroundColor Red
    exit 3
}

if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
    # 【路径定位：向上探测】
    # 本工程有两种布局，两种都要能命中：
    #   ① 交付后：脚本在 <仓库根>\tools\check\  → 祖先链上「自身\.git」命中
    #   ② 会话期：脚本在 <对话目录>\临时\检查\  → 祖先链上没有 .git，
    #             .git 在「<对话目录>\仓库\.git」（**兄弟目录，不是祖先**）
    # 所以每层同时查 自身\.git 与 自身\仓库\.git。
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
        Write-Host "[EXIT 3] 找不到 git 仓库（从 $PSScriptRoot 向上探测失败，可用 -RepoRoot 指定）" -ForegroundColor Red
        exit 3
    }
    $RepoRoot = $repoRootFound
}
if (-not (Test-Path (Join-Path $RepoRoot ".git"))) {
    Write-Host "[EXIT 3] 找不到 git 仓库：$RepoRoot（可用 -RepoRoot 指定）" -ForegroundColor Red
    exit 3
}

# ═══════════════════════════════════════════════ 2) 里程碑清单
# 每一项：里程碑名 / 脚本 / 参数 / 类别 / 说明
# 类别：BLOCK（非 0 即失败）/ ADJUDGED（非 0 但不阻断，已裁定保留）
$items = @(
    @{ Name = '23/23 路由接线';   Script = 'placeholder-check.ps1';      Args = @(); Kind = 'BLOCK';    Note = '占位页已全部替换为真实页' }
    @{ Name = '生产假数据=0';     Script = 'fake-data-check.ps1';        Args = @(); Kind = 'BLOCK';    Note = 'A 段必须 0；B 段为已下线等保留' }
    @{ Name = '外键真在拦';       Script = 'fk-check.ps1';               Args = @(); Kind = 'BLOCK';    Note = 'CASCADE / SET_NULL 行为实证'; Device = $true }
    @{ Name = '单测全绿';         Script = 'run-tests-ascii.ps1';        Args = @(); Kind = 'BLOCK';    Note = 'ASCII 副本跑 testDebugUnitTest'; Slow = $true }
    # 【为什么需要这一项】「用例数」会随每次新增测试变化，而它被写死在三份文档里
    # （README / 交付说明 / 版本说明）。实测已连续过期三次：19 → 70 → 88 → 267。
    # run-tests 只能证明「测试跑过了」，证明不了「文档里写的那个数是对的」。
    # 本项把两者对起来。它读 run-tests 留下的 XML，所以放它后面。
    @{ Name = '文档单测规模同步';  Script = 'doc-test-baseline-check.ps1'; Args = @(); Kind = 'BLOCK';   Note = '三份文档写的用例数/类数 == 实测' }
    @{ Name = '14表/10DAO';       Script = 'dao-call-check.ps1';         Args = @(); Kind = 'BLOCK';    Note = '表数与 DAO 访问器数' }
    @{ Name = '深链 4 例';        Script = 'deeplink-check.ps1';         Args = @(); Kind = 'BLOCK';    Note = '三合法 + 一非法（unparsed）' }
    @{ Name = 'DI 图完整';        Script = 'di-check.ps1';               Args = @(); Kind = 'BLOCK';    Note = 'Hilt 绑定与注入点' }
    @{ Name = '架构分层';         Script = 'arch-check.ps1';             Args = @(); Kind = 'BLOCK';    Note = 'ui 不碰 Dao / domain 不碰 ui' }
    @{ Name = '删除语义';         Script = 'delete-semantics-check.ps1';  Args = @(); Kind = 'BLOCK';    Note = '软删/硬删/级联语义' }
    @{ Name = '系统提示链路';     Script = 'system-hint-check.ps1';      Args = @(); Kind = 'BLOCK';    Note = '三条系统事实 → 提示行' }
    @{ Name = '无破窗';           Script = 'ref-window-check.ps1';       Args = @(); Kind = 'BLOCK';    Note = '未跟踪文件被已暂存/已改文件引用' }
    @{ Name = '无净回退';         Script = 'net-regression-check.ps1';   Args = @(); Kind = 'BLOCK';    Note = 'BLOCK 级必须 0（WARN 不阻断）' }
    @{ Name = '无索引污染';       Script = 'commit-guard.ps1';           Args = @('-NoFetch'); Kind = 'BLOCK'; Note = '暂存区无他人文件/纯删除/复活' }
    # 隐私防篡改是 BLOCK 而非 WARN：任一断言失败都意味着「凭据可能进库」，没有「先放过去、以后再说」的余地。
    @{ Name = '隐私防篡改';       Script = 'privacy-guard.ps1';          Args = @(); Kind = 'BLOCK';    Note = '.gitignore 规则齐全/无凭据入库/公开文档无隐私词/近期提交无密钥形态' }
    @{ Name = '触发流程';         Script = 'fire-flow-check.ps1';        Args = @(); Kind = 'ADJUDGED'; Note = '规格空白已裁定：posted=false 时是否写已触发' }
    @{ Name = '计划聚焦';         Script = 'plan-focus-check.ps1';       Args = @(); Kind = 'ADJUDGED'; Note = '已知缺口已裁定保留' }
    @{ Name = '待办规则';         Script = 'todo-check.ps1';             Args = @(); Kind = 'ADJUDGED'; Note = '台账逐条对照' }
)

# 追加：构建（只在全量模式，且放在最后）
if (-not $SkipBuild) {
    $items += @{ Name = '打包链可跑'; Script = 'build-guard.ps1'; Args = @('-Task','assembleDebug'); Kind = 'BLOCK'; Note = 'hilt→dex→package→assemble 全链'; Slow = $true }
}

# ═══════════════════════════════════════════════ 3) 过滤
function Test-Selected($item) {
    if ($Only.Count -eq 0) { return $true }
    foreach ($o in $Only) {
        if ([string]::IsNullOrWhiteSpace($o)) { continue }
        if ($item.Name -match [regex]::Escape($o)) { return $true }
        if ($item.Script -match [regex]::Escape($o)) { return $true }
    }
    return $false
}

$run = New-Object System.Collections.ArrayList
foreach ($it in $items) {
    if (-not (Test-Selected $it)) { continue }
    $path = Join-Path $ScriptDir $it.Script
    if (-not (Test-Path $path)) {
        [void]$run.Add([pscustomobject]@{
            Name = $it.Name; Script = $it.Script; Kind = $it.Kind; Note = $it.Note
            Exit = -1; Status = 'MISSING'; Detail = '脚本不存在'
        })
        continue
    }
    if ($SkipBuild -and $it.ContainsKey('Slow') -and $it.Slow) {
        [void]$run.Add([pscustomobject]@{
            Name = $it.Name; Script = $it.Script; Kind = $it.Kind; Note = $it.Note
            Exit = $null; Status = 'SKIP'; Detail = '-SkipBuild'
        })
        continue
    }
    if ($SkipDevice -and $it.ContainsKey('Device') -and $it.Device) {
        [void]$run.Add([pscustomobject]@{
            Name = $it.Name; Script = $it.Script; Kind = $it.Kind; Note = $it.Note
            Exit = $null; Status = 'SKIP'; Detail = '-SkipDevice'
        })
        continue
    }
    [void]$run.Add([pscustomobject]@{
        Name = $it.Name; Script = $it.Script; Kind = $it.Kind; Note = $it.Note
        Args = $it.Args; Exit = $null; Status = 'PENDING'; Detail = ''
    })
}

$executed = @($run | Where-Object { $_.Status -eq 'PENDING' })
Write-Host "════════════════════════════════════════════════════════════"
Write-Host (" check-all.ps1  本次将检查 {0} 项已达成里程碑，任一 BLOCK 退步即 EXIT≠0" -f $executed.Count)
Write-Host "════════════════════════════════════════════════════════════"
Write-Host ("仓库: {0}" -f $RepoRoot)
Write-Host ("脚本: {0}" -f $ScriptDir)
Write-Host ("模式: {0}" -f $(if ($SkipBuild) { '快速（-SkipBuild，跳过构建与单测）' } else { '全量' }))
Write-Host ""

# ═══════════════════════════════════════════════ 4) 逐项执行
$idx = 0
foreach ($r in $executed) {
    $idx++
    Write-Host ("── [{0}/{1}] {2}  ({3}) ──────────────────────" -f $idx, $executed.Count, $r.Name, $r.Script) -ForegroundColor Cyan

    $path = Join-Path $ScriptDir $r.Script
    $argList = @('-NoProfile','-ExecutionPolicy','Bypass','-File',$path)
    # ★ 故意【不传】-RepoRoot。
    #
    # 原因：本工程两类脚本的 $RepoRoot 语义不同，统一传会有一半出错：
    #   · 语义 A（$RepoRoot = 仓库\android）：arch / dao-call / deeplink / delete-semantics
    #     / di / fire-flow / plan-focus / system-hint / fake-data / run-tests-ascii
    #   · 语义 B（$RepoRoot = 仓库根）    ：placeholder / todo / ref-window / net-regression
    # 传 A 则 B 类脚本找不到路径，传 B 则 A 类脚本找不到源码。
    # 而这些脚本现在都能自己「向上探测（含兄弟目录 仓库\）」定位，
    # 所以让它们各自探测最稳，也让 check-all 与它们的内部约定解耦。
    if ($r.Args) { $argList += $r.Args }

    $sw = [Diagnostics.Stopwatch]::StartNew()
    $outText = ''
    try {
        # 用 cmd 包装避免 PowerShell 把子进程 stderr 当异常
        $outText = & powershell @argList 2>&1 | Out-String
        $code = $LASTEXITCODE
    } catch {
        $outText = $_.Exception.Message
        $code = -2
    }
    $sw.Stop()
    $r.Exit = $code
    # ★ 不能直接 $r.Elapsed = ... —— [pscustomobject] 只允许给「已存在的属性」赋值，
    #   构造时没声明 Elapsed，直接赋值会抛 SetValueInvocationException。
    #   所以用 Add-Member，存在则改、不存在则加。
    if ($r.PSObject.Properties.Match('Elapsed').Count -gt 0) {
        $r.Elapsed = [math]::Round($sw.Elapsed.TotalSeconds, 1)
    } else {
        $r | Add-Member -NotePropertyName 'Elapsed' -NotePropertyValue ([math]::Round($sw.Elapsed.TotalSeconds, 1)) -Force
    }

    if ($code -eq 0) {
        $r.Status = 'PASS'
        Write-Host ("   结果: PASS  exit=0  用时 {0}s" -f $r.Elapsed) -ForegroundColor Green
    } else {
        $r.Status = 'FAIL'
        Write-Host ("   结果: FAIL  exit={0}  用时 {1}s" -f $code, $r.Elapsed) -ForegroundColor Red
        # 贴出尾部关键行，便于当场定位
        $tail = ($outText -split "`n" | Where-Object { $_.Trim() } | Select-Object -Last 8)
        foreach ($t in $tail) { Write-Host ("     | {0}" -f $t.TrimEnd()) -ForegroundColor DarkRed }
    }
    Write-Host ""
}

# ═══════════════════════════════════════════════ 5) 总表
Write-Host "════════════════════════════════════════════════════════════"
Write-Host " 里程碑总表"
Write-Host "════════════════════════════════════════════════════════════"
Write-Host ("  {0,-20} {1,-26} {2,-6} {3,-9} {4}" -f '里程碑', '脚本', 'EXIT', '类别', '说明')
Write-Host ("  {0,-20} {1,-26} {2,-6} {3,-9} {4}" -f ('-'*20), ('-'*26), ('-'*6), ('-'*9), ('-'*30))

foreach ($r in $run) {
    $exitStr = if ($null -eq $r.Exit) { '-' } else { "$($r.Exit)" }
    $kindStr = switch ($r.Kind) { 'BLOCK' { 'BLOCK' } 'ADJUDGED' { '已裁定' } default { $r.Kind } }
    $color = switch ($r.Status) {
        'PASS'    { 'Green' }
        'FAIL'    { if ($r.Kind -eq 'ADJUDGED') { 'DarkYellow' } else { 'Red' } }
        'SKIP'    { 'DarkGray' }
        'MISSING' { 'Magenta' }
        default   { 'Gray' }
    }
    $line = ("  {0,-20} {1,-26} {2,-6} {3,-9} {4}" -f $r.Name, $r.Script, $exitStr, $kindStr, $r.Note)
    Write-Host $line -ForegroundColor $color
}

# ═══════════════════════════════════════════════ 6) 汇总判定
$blockFail = @($run | Where-Object { $_.Kind -eq 'BLOCK' -and $_.Status -eq 'FAIL' })
$blockMissing = @($run | Where-Object { $_.Kind -eq 'BLOCK' -and $_.Status -eq 'MISSING' })
$adjFail = @($run | Where-Object { $_.Kind -eq 'ADJUDGED' -and $_.Status -eq 'FAIL' })
$skipped = @($run | Where-Object { $_.Status -eq 'SKIP' })

Write-Host ""
Write-Host "════════════════════════════════════════════════════════════"
if ($blockFail.Count -eq 0 -and $blockMissing.Count -eq 0) {
    Write-Host ("结果：{0} 项 BLOCK 全部通过（exit 0）" -f @($run | Where-Object { $_.Kind -eq 'BLOCK' }).Count) -ForegroundColor Green
    if ($adjFail.Count -gt 0) {
        Write-Host ("      另有 {0} 项「已裁定保留」非 0（不阻断）：{1}" -f $adjFail.Count, (($adjFail | ForEach-Object { $_.Name }) -join '、')) -ForegroundColor DarkYellow
    }
    if ($skipped.Count -gt 0) {
        Write-Host ("      本次跳过 {0} 项：{1}" -f $skipped.Count, (($skipped | ForEach-Object { $_.Name }) -join '、')) -ForegroundColor DarkGray
    }
    Write-Host "════════════════════════════════════════════════════════════"
    exit 0
}

Write-Host ("结果：{0} 项 BLOCK 退步（exit 1）" -f ($blockFail.Count + $blockMissing.Count)) -ForegroundColor Red
foreach ($r in $blockFail) {
    Write-Host ("      ✗ {0}  ({1})  exit={2}" -f $r.Name, $r.Script, $r.Exit) -ForegroundColor Red
}
foreach ($r in $blockMissing) {
    Write-Host ("      ✗ {0}  ({1})  脚本缺失" -f $r.Name, $r.Script) -ForegroundColor Magenta
}
if ($adjFail.Count -gt 0) {
    Write-Host ("      另有 {0} 项「已裁定保留」非 0（不阻断）：{1}" -f $adjFail.Count, (($adjFail | ForEach-Object { $_.Name }) -join '、')) -ForegroundColor DarkYellow
}
Write-Host "════════════════════════════════════════════════════════════"
exit 1
