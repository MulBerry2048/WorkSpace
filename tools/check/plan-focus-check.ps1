# plan-focus-check.ps1 —— 「plan 深链聚焦事件」链路完整性检查（L1，不占构建锁）
#
# ╔══════════════════════════════════════════════════════════════════════════╗
# ║ ⚠️ 这是「已知缺口检查」，不是回归检查。                                   ║
# ║    **EXIT=1 是本脚本当前的正常输出**，代表一个已被 eng-lead 裁定         ║
# ║    「记为已知缺口、本轮不修」的真实需求未实现，**不是**回归失败。        ║
# ║    跑它看到 EXIT=1 不需要修，也不要当成新增缺陷上报。                    ║
# ╚══════════════════════════════════════════════════════════════════════════╝
#
# 归属：eng-lead/eng-b-domain（只读检查，不改别人代码）
#
# 已有缺口（已知、已裁定不修）：
#   02 §6 L455 后半句「另发一次性事件让该计划在时间轴上闪一下」**未实现**。
#   证据链（三处全断）：
#     DeepLinks.kt:147   val planId = ParamMap.pointer(query["planId"])
#     DeepLinks.kt:148   if (planId <= 0L) return null
#     DeepLinks.kt:152   DeepLinkTarget.ToTodo(TodoRoute(viewDate = viewDate))  ← planId 被完全丢弃
#     DeepLinks.kt:38    data class ToTodo(val route: TodoRoute)               ← 只有 route，无处承载 planId
#     下游 ui/screens/todo/** 全目录无 focusPlanId / focusPlan / planFocusId
#   而 DeepLinks.kt:35 的 KDoc 自己写着「同时**应**发一条一次性的『聚焦该计划』事件」
#   → 「KDoc 承诺了、代码没做」，属「文档与实现分叉」。
#
# 严重度定性（eng-lead 裁定）：
#   主功能已通（能正确落到待办页 + 带 viewDate，用户能看到待办页与正确日期），
#   缺的是「那一块闪一下」这个视觉增强 → 属「不觉得坏、只会觉得怪」级别，
#   不是「点了没反应」级别。收尾期跨 3 文件 + 事件投递机制，风险与收益不成比例。
#
# 若要修，三步（属 ui/nav + ui/screens/todo，即 eng-g-nav / eng-f 归属）：
#   1) DeepLinks.kt：DeepLinkTarget.ToTodo 增加 focusPlanId: Long? 字段
#   2) 导航层：把 focusPlanId 作为一次性事件投给待办页，用完即弃、不进返回栈（02 §4.14）
#   3) 待办页：收到后让时间轴上 AgendaItem.planId == focusPlanId 的块闪一下
#
# 为什么仍然保留这个脚本：它是该缺口的**可复现证据**，比文字描述强——
#   修好之后脚本会自动转 EXIT=0（已用「已修好」样本反向验证过）。
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\plan-focus-check.ps1"
# exit code：0 链路完整（缺口已修）/ 1 已知缺口仍存在 / 4 环境错误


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

Write-Host ""
Write-Host "=== 02 §6 L455：plan 深链必须 「落到待办页」+「发一次性聚焦事件」 两件事都做到 ===" -ForegroundColor Cyan

# ── 环节 1：解析端是否取出 planId
$deepLinks = Join-Path $pkg "ui\nav\DeepLinks.kt"
$parseOk = $false
$carryOk = $false
if (Test-Path $deepLinks) {
    $dt = [System.IO.File]::ReadAllText($deepLinks, $utf8)
    $hostPlan = [regex]::Match($dt, 'HOST_PLAN\s*->\s*\{[\s\S]{0,700}?\n\s{8,}\}')
    if ($hostPlan.Success) {
        $block = $hostPlan.Value
        $parseOk = ($block -match 'planId\s*=\s*ParamMap\.pointer') -or ($block -match 'val\s+planId\s*=')
        # 承载：planId 必须出现在 ToTodo(...) 的构造实参里，而不是解析完就丢
        $carryOk = $block -match 'ToTodo\s*\([\s\S]{0,200}?\bplanId\b'
    }
    if ($parseOk) {
        Write-Host "  [环节1] ok   HOST_PLAN 解析出了 planId" -ForegroundColor DarkGray
    } else {
        Write-Host "  [环节1] 失败 没能解析出 planId" -ForegroundColor Red
        $fail++
    }
    if ($carryOk) {
        Write-Host "  [环节2] ok   planId 被带进 ToTodo(...) 构造实参（可传给页面）" -ForegroundColor DarkGray
    } else {
        Write-Host "  [环节2] 失败 planId 解析后**被丢弃**：ToTodo(...) 里没有 planId" -ForegroundColor Red
        Write-Host "           → 待办页拿不到「该聚焦哪个计划」，02 §6 L455 的「闪一下」无法实现" -ForegroundColor Yellow
        $fail++
    }
} else {
    Write-Host "  [环节1] 失败 找不到 DeepLinks.kt" -ForegroundColor Red
    $fail++
}

# ── 环节 3：页面端是否有接收「聚焦计划」的入口
Write-Host ""
Write-Host "=== 环节3：待办页是否已具备接收「聚焦计划」的入口 ===" -ForegroundColor Cyan
$todoDir = Join-Path $pkg "ui\screens\todo"
$entryHits = @()
if (Test-Path $todoDir) {
    foreach ($f in (Get-ChildItem $todoDir -Recurse -Filter *.kt -File)) {
        $rel = $f.FullName.Substring($pkg.Length).TrimStart('\', '/') -replace '\\', '/'
        $lines = [System.IO.File]::ReadAllLines($f.FullName, $utf8)
        for ($i = 0; $i -lt $lines.Length; $i++) {
            if ($lines[$i] -match '^\s*(\*|//)') { continue }
            if ($lines[$i] -match 'focusPlanId|focusPlan|planFocusId|highlightPlanId') {
                $entryHits += ("{0}:{1}  {2}" -f $rel, ($i + 1), $lines[$i].Trim())
            }
        }
    }
}
if ($entryHits.Count -gt 0) {
    Write-Host "  ok   找到接收入口：" -ForegroundColor DarkGray
    $entryHits | ForEach-Object { Write-Host "        $_" -ForegroundColor DarkGray }
} else {
    Write-Host "  未实现：待办页没有任何「聚焦计划」入参（focusPlanId / focusPlan / planFocusId）" -ForegroundColor Yellow
    Write-Host "          这是环节2 的连带结果：上游没传，下游也就没有接收的必要" -ForegroundColor Yellow
}

# ── 结论
Write-Host ""
if ($fail -eq 0) {
    Write-Host "plan 深链聚焦链路：通过 ✓" -ForegroundColor Green
    exit 0
} else {
    Write-Host "plan 深链聚焦链路：$fail 处缺口 ✗" -ForegroundColor Red
    Write-Host ""
    Write-Host "修法（属 ui/nav + ui/screens/todo，即 eng-g-nav / eng-f 归属，本脚本只报不改）：" -ForegroundColor Yellow
    Write-Host "  1) DeepLinks.kt: DeepLinkTarget.ToTodo 增加 focusPlanId: Long? 字段，" -ForegroundColor Yellow
    Write-Host "     解析 HOST_PLAN 时 ToTodo(TodoRoute(viewDate), focusPlanId = planId)" -ForegroundColor Yellow
    Write-Host "  2) 导航层: 把 focusPlanId 作为一次性事件（SavedStateHandle 或 Channel）投给待办页，用完即弃、不进返回栈（02 §4.14）" -ForegroundColor Yellow
    Write-Host "  3) 待办页: 收到后让时间轴上 AgendaItem.planId == focusPlanId 的块闪一下" -ForegroundColor Yellow
    exit 1
}
