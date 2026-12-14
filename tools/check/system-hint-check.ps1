# system-hint-check.ps1 —— 「三条系统事实提示」链路完整性检查（L1，不占构建锁）
#
# 归属：eng-lead/eng-b-domain（只读检查，不改别人代码；缺口报 eng-lead 派给负责人）
#
# ╔══════════════════════════════════════════════════════════════════════════╗
# ║ ⚠️ 这是「已知缺口检查」。EXIT=1 代表一个真实需求未接通，               ║
# ║    不是回归失败。修好之后会自动转 EXIT=0。                               ║
# ╚══════════════════════════════════════════════════════════════════════════╝
#
# 规格：50 §4.6 L292 / L295 / L363 + 50 第 9 节第 15 条
#   提醒设置页权限行下应显示**一行提示**，三条互斥、优先级：
#     渠道被关闭 → 电池优化白名单 → 精确闹钟未授权
#   文案分别为：
#     「系统里「课程提醒」渠道被关闭」
#     「后台限制可能导致提醒延迟，建议加入电池优化白名单」
#     「精确提醒未授权，提醒可能偏差 10 分钟左右」
#
# 现状（2026-12-14 11:18 核查）：**整条链路四处断裂，提示行永远不会显示**
#   ① system/reminder/ReminderNotificationChannels.isBaseChannelDisabled()  —— 已实现，**零调用**
#   ② ui/screens/todo/logic/TodoSettingsLogic.pickSystemHint(...)            —— 已实现，**零调用**
#   ③ ui/screens/todo/state/TodoSettingsUiState.systemHint                   —— 字段默认 null，**无任何赋值**
#   ④ ui/screens/todo/TodoSettingsScreen L253                                —— 会渲染 state.systemHint
#   → 因为 ③ 永远为 null，④ 的分支永远走不到 → 用户永远看不到那三条提示
#
# 影响：用户关闭了系统通知渠道后，「到点没有通知」且**应用内没有任何解释**。
#   用户会认为「这软件提醒坏了」，而实际上是他自己的系统设置。
#   这属「静默失效 + 无解释」类，比单纯不提醒更伤体验。
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\system-hint-check.ps1"
# exit code：0 链路完整 / 1 有缺口 / 4 环境错误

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

# 收集全工程源码（去掉注释后再判断调用，避免 KDoc 里提到函数名造成假阳性）
function Get-CodeOnly([string]$path) {
    $t = [System.IO.File]::ReadAllText($path, $utf8)
    $t = [regex]::Replace($t, '/\*[\s\S]*?\*/', '')
    $t = [regex]::Replace($t, '(?m)//.*$', '')
    return $t
}

$allFiles = Get-ChildItem $pkg -Recurse -Filter *.kt -File
$allCode = ($allFiles | ForEach-Object { Get-CodeOnly $_.FullName }) -join "`n"

$fail = 0
Write-Host ""
Write-Host "=== 50 §4.6：三条系统事实提示链路（互斥、优先级 渠道关闭→白名单→精确闹钟）===" -ForegroundColor Cyan

# ── 环节1：判定函数存在
Write-Host ""
Write-Host "环节1：渠道被关的只读判定" -ForegroundColor DarkCyan
$chFile = Join-Path $pkg "system\reminder\ReminderNotificationChannels.kt"
if (Test-Path $chFile) {
    if ((Get-CodeOnly $chFile) -match 'fun isBaseChannelDisabled') {
        Write-Host "  ok   已实现 isBaseChannelDisabled()" -ForegroundColor DarkGray
    } else {
        Write-Host "  失败 缺少 isBaseChannelDisabled()（50 §4.6 要求只能读渠道重要度）" -ForegroundColor Red
        $fail++
    }
} else {
    Write-Host "  失败 找不到 ReminderNotificationChannels.kt" -ForegroundColor Red
    $fail++
}

# ── 环节2：是否被调用
Write-Host ""
Write-Host "环节2：isBaseChannelDisabled() 是否被实际调用" -ForegroundColor DarkCyan
$callCount = ([regex]::Matches($allCode, 'isBaseChannelDisabled\s*\(')).Count
# 减去定义本身（fun isBaseChannelDisabled(）
$defCount = ([regex]::Matches($allCode, 'fun\s+isBaseChannelDisabled\s*\(')).Count
$realCalls = $callCount - $defCount
if ($realCalls -gt 0) {
    Write-Host ("  ok   被调用 $realCalls 处") -ForegroundColor DarkGray
} else {
    Write-Host "  失败 **零调用** —— 判定实现了但没人用，等于没实现" -ForegroundColor Red
    $fail++
}

# ── 环节3：pickSystemHint 是否被调用
Write-Host ""
Write-Host "环节3：pickSystemHint(...) 是否被实际调用" -ForegroundColor DarkCyan
$pickCalls = ([regex]::Matches($allCode, 'pickSystemHint\s*\(')).Count
$pickDefs = ([regex]::Matches($allCode, 'fun\s+pickSystemHint\s*\(')).Count
if (($pickCalls - $pickDefs) -gt 0) {
    Write-Host "  ok   被调用" -ForegroundColor DarkGray
} else {
    Write-Host "  失败 **零调用** —— 互斥优先级逻辑写了但没人用" -ForegroundColor Red
    $fail++
}

# ── 环节4：UiState.systemHint 是否被赋值
Write-Host ""
Write-Host "环节4：TodoSettingsUiState.systemHint 是否被赋值" -ForegroundColor DarkCyan
$assignments = ([regex]::Matches($allCode, 'systemHint\s*=')).Count
# 减去字段声明本身（val systemHint: ... = null）
$declarations = ([regex]::Matches($allCode, 'val\s+systemHint\s*:')).Count
$realAssigns = $assignments - $declarations
if ($realAssigns -gt 0) {
    Write-Host ("  ok   有 $realAssigns 处赋值") -ForegroundColor DarkGray
} else {
    Write-Host "  失败 **无任何赋值** —— 字段永远 null，界面提示分支永远走不到" -ForegroundColor Red
    $fail++
}

# ── 环节5：界面是否消费（这条通常已通，确认没被删）
Write-Host ""
Write-Host "环节5：界面是否消费 systemHint" -ForegroundColor DarkCyan
$screen = Join-Path $pkg "ui\screens\todo\TodoSettingsScreen.kt"
if (Test-Path $screen) {
    if ((Get-CodeOnly $screen) -match 'systemHint') {
        Write-Host "  ok   界面会渲染 systemHint" -ForegroundColor DarkGray
    } else {
        Write-Host "  失败 界面不消费 systemHint" -ForegroundColor Red
        $fail++
    }
} else {
    Write-Host "  警告 找不到 TodoSettingsScreen.kt（路径可能已变，需同步本检查）" -ForegroundColor Yellow
}

Write-Host ""
if ($fail -eq 0) {
    Write-Host "三条系统事实提示链路：通过 ✓" -ForegroundColor Green
    exit 0
} else {
    Write-Host "三条系统事实提示链路：$fail 处断裂 ✗" -ForegroundColor Red
    Write-Host ""
    Write-Host "接通方式（属 ui/screens/todo 归属，本脚本只报不改）：" -ForegroundColor Yellow
    Write-Host "  1) TodoSettingsViewModel 初始化时读三个事实：" -ForegroundColor Yellow
    Write-Host "       ReminderNotificationChannels.isBaseChannelDisabled(context)" -ForegroundColor Yellow
    Write-Host "       PowerManager.isIgnoringBatteryOptimizations(packageName) 取反" -ForegroundColor Yellow
    Write-Host "       AlarmManager.canScheduleExactAlarms() 取反" -ForegroundColor Yellow
    Write-Host "  2) state.copy(systemHint = TodoSettingsLogic.pickSystemHint(那三个))" -ForegroundColor Yellow
    Write-Host "  3) 三个事实应在 onResume 时重读（用户可能刚去系统设置里改过）" -ForegroundColor Yellow
    exit 1
}
