# delete-semantics-check.ps1 —— 删除语义与顺序的规格一致性检查（L1，不占构建锁）
#
# 归属：eng-lead/eng-b-domain
#
# 由来：eng-e 接 plan 簇真库时发现 4 个 domain 方法缺失，只能降级成空操作，
#   导致「删计划不生效」「删工程不生效」「勾交付物不生效」—— 全是「用户以为成功了、
#   实际没生效」的静默失效。补齐方法之后，**删除的语义与顺序**才是真正的风险点：
#   顺序反了会留下孤儿行（仍被导出与统计），或者级联连锁删掉不该删的数据。
#
# 本脚本核对三件事，逐条挂到文档行号上：
#   ① 删工程：必须先显式删交付物、再删工程行（03 §3.1 L471 + §10 第 23 条 L1103）
#   ② 删工程：**不得**删待办（03 §3.1 L467「置空（不删子行）」+ §10 第 23 条）
#   ③ 删规则：硬删除、例外级联、交付物显式清理、清工程关联行
#             （03 §3.1 L466 + §9 L950 + §10 第 21 条 L1101 + §3.1 L472）
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\delete-semantics-check.ps1"
# exit code：0 通过 / 1 发现问题 / 4 环境错误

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
$utf8 = [System.Text.Encoding]::UTF8

$projImpl = Join-Path $pkg "domain\repository\impl\ProjectRepositoryImpl.kt"
$planImpl = Join-Path $pkg "domain\repository\impl\PlanRepositoryImpl.kt"

$fail = 0

# ── 抽函数体（从 override ... fun 名 到下一个 override 或类结尾）
function Get-FnBody([string]$path, [string]$fnName) {
    $text = [System.IO.File]::ReadAllText($path, $utf8)
    $m = [regex]::Match($text, "override\s+(?:suspend\s+)?fun\s+$fnName\s*\([\s\S]*?(?=\n\s*override\s|\n\}\s*$)")
    if ($m.Success) { return $m.Value }
    return $null
}

Write-Host ""
Write-Host "=== ① 删工程：交付物必须显式删，且顺序在删工程行之前 ===" -ForegroundColor Cyan
Write-Host "    依据 03 §3.1 L471（deliverable 无外键，删归属不自动删）+ 23 §9 第 3 条 L574" -ForegroundColor DarkGray
if (-not (Test-Path $projImpl)) {
    Write-Host "  失败 找不到 ProjectRepositoryImpl.kt" -ForegroundColor Red
    $fail++
} else {
    $body = Get-FnBody $projImpl "deleteProject"
    if ($null -eq $body) {
        Write-Host "  失败 找不到 deleteProject 实现（eng-e 会退回空操作）" -ForegroundColor Red
        $fail++
    } else {
        $iDel = $body.IndexOf("deleteByOwner")
        $iProj = $body.IndexOf("projectDao.deleteProject")
        if ($iDel -lt 0) {
            Write-Host "  失败 没有 deleteByOwner(DeliverableOwnerType.PROJECT, ...) —— 会留下孤儿交付物" -ForegroundColor Red
            Write-Host "        孤儿行仍会被交付物导出与「自开始使用」统计（23 §9 第 3 条）" -ForegroundColor Yellow
            $fail++
        } elseif ($iProj -lt 0) {
            Write-Host "  失败 没有 projectDao.deleteProject —— 工程行本身没删（这正是 eng-e 报的 bug）" -ForegroundColor Red
            $fail++
        } elseif ($iDel -lt $iProj) {
            Write-Host "  ok   先删交付物、再删工程行（顺序正确）" -ForegroundColor DarkGray
        } else {
            Write-Host "  失败 顺序反了：先删工程行，就再也查不到该清哪些交付物" -ForegroundColor Red
            $fail++
        }
        if ($body -match 'tx\.inTransaction') {
            Write-Host "  ok   包在事务里（不会留半截状态）" -ForegroundColor DarkGray
        } else {
            Write-Host "  失败 没有事务包裹" -ForegroundColor Red
            $fail++
        }
    }
}

Write-Host ""
Write-Host "=== ② 删工程不得删待办（03 §3.1 L467 置空、§10 第 23 条）===" -ForegroundColor Cyan
if (Test-Path $projImpl) {
    $body = Get-FnBody $projImpl "deleteProject"
    if ($body) {
        if ($body -match 'todoDao|TodoDao|deleteTodo') {
            Write-Host "  失败 deleteProject 里调用了待办删除 —— 违反「删工程不得删待办」" -ForegroundColor Red
            Write-Host "        待办外键是 SET NULL，应自动脱钩保留" -ForegroundColor Yellow
            $fail++
        } else {
            Write-Host "  ok   未删待办（依赖 todo.projectId 外键置空脱钩）" -ForegroundColor DarkGray
        }
    }
}

Write-Host ""
Write-Host "=== ③ 删规则：硬删除 + 交付物显式清理 + 清工程关联行 ===" -ForegroundColor Cyan
Write-Host "    依据 03 §3.1 L466（例外级联）+ L472（project_item 无外键需清理）+ §9 L950" -ForegroundColor DarkGray
if (-not (Test-Path $planImpl)) {
    Write-Host "  失败 找不到 PlanRepositoryImpl.kt" -ForegroundColor Red
    $fail++
} else {
    $body = Get-FnBody $planImpl "deleteRule"
    if ($null -eq $body) {
        Write-Host "  失败 找不到 deleteRule 实现（eng-e 会退回空操作 → 删计划不生效）" -ForegroundColor Red
        $fail++
    } else {
        if ($body -match 'planDao\.deleteRule') {
            Write-Host "  ok   真的删规则行（硬删除）" -ForegroundColor DarkGray
        } else {
            Write-Host "  失败 没有 planDao.deleteRule" -ForegroundColor Red
            $fail++
        }
        if ($body -match 'deleteByOwner\(\s*DeliverableOwnerType\.PLAN') {
            Write-Host "  ok   显式删该计划的交付物" -ForegroundColor DarkGray
        } else {
            Write-Host "  失败 没清计划归属的交付物 → 孤儿行仍被导出与统计" -ForegroundColor Red
            $fail++
        }
        if ($body -match 'getProjectsReferencing\(\s*ProjectItemType\.PLAN') {
            Write-Host "  ok   清「其它工程把本计划挂上」的关联行（03 §3.1 L472）" -ForegroundColor DarkGray
            Write-Host "        不清的话：工程页会列出已删除的计划，用户点进去看到空" -ForegroundColor DarkGray
        } else {
            Write-Host "  失败 没清 project_item 里指向本计划的关联行（无外键，不会自动消失）" -ForegroundColor Red
            $fail++
        }
        if ($body -match 'tx\.inTransaction') {
            Write-Host "  ok   包在事务里" -ForegroundColor DarkGray
        } else {
            Write-Host "  失败 没有事务包裹" -ForegroundColor Red
            $fail++
        }
    }

    # deleteInstancesOfRule 必须是真删，不能是改状态
    $instBody = Get-FnBody $planImpl "deleteInstancesOfRule"
    if ($null -eq $instBody) {
        Write-Host "  失败 找不到 deleteInstancesOfRule 实现" -ForegroundColor Red
        $fail++
    } else {
        if ($instBody -match 'planDao\.deleteInstancesOfRule') {
            Write-Host "  ok   deleteInstancesOfRule 是真删（不是写 RESET）" -ForegroundColor DarkGray
        } elseif ($instBody -match 'upsertInstance|status\s*=') {
            Write-Host "  失败 用「改状态」冒充删除 → 展开时该日期可能重新生成，用户看到「删掉的又回来了」" -ForegroundColor Red
            $fail++
        } else {
            Write-Host "  失败 未见真删调用" -ForegroundColor Red
            $fail++
        }
    }
}

Write-Host ""
if ($fail -eq 0) {
    Write-Host "删除语义检查：通过 ✓" -ForegroundColor Green
    exit 0
} else {
    Write-Host "删除语义检查：$fail 项失败 ✗" -ForegroundColor Red
    exit 1
}
