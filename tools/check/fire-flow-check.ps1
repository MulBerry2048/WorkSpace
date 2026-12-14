# fire-flow-check.ps1 —— 到点十步流程（50 §3.2）完整性检查（L1，不占构建锁）
#
# 归属：eng-lead/eng-b-domain
#
# 检查 50 §3.2 的十步是否都在代码里、且顺序正确。
# 顺序是这个流程的关键：任一步提前或挪后，都会导致「重复弹通知」或「永远不提醒」，
# 而两种后果都是静默的（用户只表现为「收到了两次」或「没收到」，无法归因）。
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\fire-flow-check.ps1"
# exit code：0 通过 / 1 发现问题 / 4 环境错误 / 2 有「待规格裁定」项（不一定是错）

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
$receiver = Join-Path $pkg "system\reminder\ReminderReceiver.kt"
if (-not (Test-Path $receiver)) {
    Write-Host "[ERROR] 找不到 ReminderReceiver.kt（exit 4）" -ForegroundColor Red
    exit 4
}

$utf8 = [System.Text.Encoding]::UTF8
$text = [System.IO.File]::ReadAllText($receiver, $utf8)
$lines = [System.IO.File]::ReadAllLines($receiver, $utf8)

# 抽出 handleFire 函数体
$fireMatch = [regex]::Match($text, 'private fun handleFire\([\s\S]*?\n    \}')
if (-not $fireMatch.Success) {
    Write-Host "[ERROR] 找不到 handleFire 函数（正则需随代码更新）（exit 4）" -ForegroundColor Red
    exit 4
}
$body = $fireMatch.Value

$fail = 0
$pending = 0

Write-Host ""
Write-Host "=== 50 §3.2 十步逐条核对 ===" -ForegroundColor Cyan

# 步骤 → (说明, 正则, 是否必须)
$steps = @(
    @{ N = 2;  Desc = "id 为 0 → 直接返回";                    Re = 'rowId\s*<=\s*0L' },
    @{ N = 3;  Desc = "阻塞式读取（广播预算 ~10s，不能起协程就返回）"; Re = 'runBlocking' },
    @{ N = 4;  Desc = "行不存在 → 记日志后返回";                Re = 'row\s*==\s*null' },
    @{ N = 5;  Desc = "已触发过 → 记日志后返回（防补发重复弹）"; Re = 'row\.firedAt\s*!=\s*null' },
    @{ N = 6;  Desc = "读延后间隔分钟数";                       Re = 'snoozeIntervalMinutes' },
    @{ N = 7;  Desc = "发通知（id/渠道/标题/正文/深链/响震全取自快照）"; Re = 'ReminderNotifications\.post' },
    @{ N = 9;  Desc = "写已触发时刻 + 回收 24 小时前";           Re = 'markFired' },
    @{ N = 10; Desc = "记一条日志（含行 id 与标题）";            Re = 'Log\.i\(TAG' }
)

foreach ($s in $steps) {
    if ($body -match $s.Re) {
        Write-Host ("  ok   步骤{0,-2} {1}" -f $s.N, $s.Desc) -ForegroundColor DarkGray
    } else {
        Write-Host ("  失败 步骤{0,-2} {1}  ← 代码里找不到对应实现" -f $s.N, $s.Desc) -ForegroundColor Red
        $fail++
    }
}

# ── 顺序核对：步骤 5 必须在步骤 7 之前（否则会重复弹通知）
Write-Host ""
Write-Host "=== 关键顺序：步骤5（已触发检查）必须早于步骤7（发通知）===" -ForegroundColor Cyan
$iStep5 = $body.IndexOf("firedAt != null")
$iStep7 = $body.IndexOf("ReminderNotifications.post")
$iStep9 = $body.IndexOf("markFired")
if ($iStep5 -ge 0 -and $iStep7 -ge 0) {
    if ($iStep5 -lt $iStep7) {
        Write-Host "  ok   「已触发」检查在发通知之前（不会重复弹）" -ForegroundColor DarkGray
    } else {
        Write-Host "  失败 「已触发」检查在发通知之后 → 低电耗补发时会重复弹通知" -ForegroundColor Red
        $fail++
    }
}
if ($iStep7 -ge 0 -and $iStep9 -ge 0) {
    if ($iStep7 -lt $iStep9) {
        Write-Host "  ok   发通知在写「已触发」之前" -ForegroundColor DarkGray
    } else {
        Write-Host "  失败 先写「已触发」再发通知 → 发失败时该条永远不再提醒" -ForegroundColor Red
        $fail++
    }
}

# ── 规格冲突项：通知发送失败时是否仍写「已触发」
Write-Host ""
Write-Host "=== 待规格裁定：通知发送失败（posted=false）时是否仍写「已触发」===" -ForegroundColor Cyan
Write-Host "  文档内部存在张力：" -ForegroundColor Yellow
Write-Host "    50 §2.11 字段表 L123：「已触发时刻 = 发通知**成功后**写入当前毫秒」" -ForegroundColor Yellow
Write-Host "    50 §3.2 步骤 9 L171：「写『已触发时刻』为当前毫秒」（无「成功后」限定）" -ForegroundColor Yellow
Write-Host "    50 §7 失败表：**没有**「通知发送失败」这一行" -ForegroundColor Yellow
Write-Host ""
# 检测代码是否把 posted 用于控制 markFired
$guardedByPosted = $body -match 'if\s*\(\s*posted' -or $body -match 'posted\s*\)\s*\{[\s\S]{0,120}markFired'
$ifPostedBlock = [regex]::Match($body, 'if\s*\(\s*posted\s*\)[\s\S]{0,200}?markFired')
if ($ifPostedBlock.Success) {
    Write-Host "  当前实现：仅当 posted=true 才写「已触发」（符合 L123 的「成功后」）" -ForegroundColor DarkGray
} else {
    Write-Host "  当前实现：**无条件**写「已触发」（posted=false 也写）" -ForegroundColor Magenta
    Write-Host ""
    Write-Host "  两种选择的后果（需规格主体裁定，本脚本不判对错）：" -ForegroundColor Magenta
    Write-Host "    A. 无条件写（当前）：权限被拒时该条被标记已触发 → 用户补授权后**这条永远不会再提醒**；" -ForegroundColor Magenta
    Write-Host "       但好处是「一次到点只尝试一次」，不会在没权限时反复重试耗电。" -ForegroundColor Magenta
    Write-Host "    B. 仅成功写（合 L123 字面）：权限被拒时不写 → 但闹钟已消耗、注册表行仍 pending，" -ForegroundColor Magenta
    Write-Host "       要等下一次全量重排才会重新注册（触发时刻已过 → 造行阶段丢弃）→ 实际仍收不到；" -ForegroundColor Magenta
    Write-Host "       除非额外实现「无权限时的补偿重试」，那是规格未定义的新机制。" -ForegroundColor Magenta
    Write-Host ""
    Write-Host "  → 结论：A 与 B 在「权限被拒」这一场景下**用户结果相同**（都收不到），" -ForegroundColor Magenta
    Write-Host "    差别只在「是否留下 pending 行」这个内部状态。因此当前实现不构成用户可见缺陷，" -ForegroundColor Magenta
    Write-Host "    但应在 50 §7 失败表补一行把它明确下来。" -ForegroundColor Magenta
    $pending++
}

# ── 回收判据
Write-Host ""
Write-Host "=== 步骤9 附带：回收「已触发超过 24 小时」的行 ===" -ForegroundColor Cyan
if ($body -match 'purgeFiredBefore') {
    Write-Host "  ok   有回收调用" -ForegroundColor DarkGray
    if ($body -match 'FIRED_RETENTION_MS') {
        Write-Host "  ok   保留时长取自常量（不是硬编码 24 小时）" -ForegroundColor DarkGray
    } else {
        Write-Host "  警告 回收时长未用常量，硬编码容易与 50 §4.1 不一致" -ForegroundColor Yellow
    }
} else {
    Write-Host "  失败 没有回收调用 → 注册表会无限增长" -ForegroundColor Red
    $fail++
}

# ── 权限失败不抛异常
Write-Host ""
Write-Host "=== 步骤8：发送失败不抛异常（权限被拒时静默失败）===" -ForegroundColor Cyan
$notifFile = Join-Path $pkg "system\reminder\ReminderNotifications.kt"
if (Test-Path $notifFile) {
    $nt = [System.IO.File]::ReadAllText($notifFile, $utf8)
    if ($nt -match 'canPostNotifications' -and $nt -match 'return false') {
        Write-Host "  ok   权限不足时返回 false 而非抛异常" -ForegroundColor DarkGray
    } else {
        Write-Host "  失败 未见权限判定后返回 false 的路径" -ForegroundColor Red
        $fail++
    }
} else {
    Write-Host "  失败 找不到 ReminderNotifications.kt" -ForegroundColor Red
    $fail++
}

Write-Host ""
if ($fail -eq 0) {
    if ($pending -gt 0) {
        Write-Host "到点流程检查：结构通过，但有 $pending 项待规格裁定（见上）" -ForegroundColor Yellow
        exit 2
    }
    Write-Host "到点流程检查：通过 ✓" -ForegroundColor Green
    exit 0
} else {
    Write-Host "到点流程检查：$fail 项失败 ✗" -ForegroundColor Red
    exit 1
}
