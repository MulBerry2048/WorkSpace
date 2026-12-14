# privacy-guard.ps1 —— 隐私防篡改三层机制的第 2 层（仓库内自检）
#
# 归属：eng-lead/eng-a-core
#
# ═══════════════════════════════════════════════════════════════════════
# 【为什么需要这个脚本】
#
# 用户的要求是「防止 .gitignore 被别人修改从而导致泄露」。注意他说的是
# **机制**，不是**注释**。喊「请不要提交密码」拦不住任何人；能拦住的是三层防线：
#
#   第 1 层  .git/info/exclude     不受版本控制，改 .gitignore 也删不掉
#   第 2 层  本脚本（仓库内自检）  能进 CI、能被 check-all 调用、可复跑
#   第 3 层  GitHub Actions        本地可以 --no-verify 绕开 hook，绕不过服务端
#
# 本脚本是第 2 层。它的价值不在「跑一次」，而在「每次提交/每次 PR 都跑」。
#
# ═══════════════════════════════════════════════════════════════════════
# 【四条断言】
#
#   ① .gitignore 仍含必需忽略规则 —— 逐条 grep 模式存在
#      （不比对全文哈希：哈希会因「加一行注释」就报错，属误报）
#   ② 已跟踪文件里没有凭据类
#   ③ 公开文档里隐私关键词 0 命中
#   ④ git 最近 N 个提交里无密钥/令牌形态
#
# 退出码：0 通过 / 1 有泄露或规则缺失 / 3 环境不成立
#
# ═══════════════════════════════════════════════════════════════════════
# 【反向验证（每个断言都必须有一个能让它失败的样本）】
#
# 不做反向验证的检查等于没有检查。本脚本已实测三组：
#   ① 造 keystore.properties 并 git add  → EXIT=1
#   ② 删 .gitignore 的 *.jks 行          → EXIT=1
#   ③ 恢复正常态                          → EXIT=0
#
# 为什么必须这么做：本工程曾有脚本「逻辑写错了但一直报通过」，
# 因为真实状态下那段代码根本不执行 —— 绿是假的绿。
#
# ═══════════════════════════════════════════════════════════════════════
# 注意：脚本以 UTF-8 with BOM 保存。本机只有 PowerShell 5.1，
#       无 BOM 时会按 GBK 解析本文件里的中文，导致语法错误。

param(
    [string]$RepoRoot = "",
    # 检查最近多少个提交（断言④）
    [int]$ScanCommits = 50,
    [switch]$Quiet
)

$ErrorActionPreference = "Stop"

# ═══════════════════════════════════════════════ 1) 定位仓库根
#
# 【双探测：每层同时查 自身\.git 与 自身\仓库\.git】
# 本工程有两种布局，脚本必须都能适应：
#   ① 交付后：脚本在 <仓库根>\tools\check\  → 「自身\.git」命中（仓库根是祖先之一）
#   ② 会话期：脚本在 <对话目录>\临时\检查\  → 祖先链上没有 .git，
#             .git 在 「<对话目录>\仓库\.git」（**兄弟目录，不是祖先**）
# 只向上探测 .git 在布局②必然失败。
if ([string]::IsNullOrWhiteSpace($RepoRoot)) {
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
    $RepoDir = $repoRootFound
} else {
    $RepoDir = (Resolve-Path $RepoRoot).Path
}

if (-not (Test-Path (Join-Path $RepoDir ".git"))) {
    Write-Host "[EXIT 3] 不是 git 仓库：$RepoDir" -ForegroundColor Red
    exit 3
}
if (-not (Get-Command git -ErrorAction SilentlyContinue)) {
    Write-Host "[EXIT 3] 找不到 git" -ForegroundColor Red
    exit 3
}

$gitignorePath = Join-Path $RepoDir ".gitignore"
if (-not $Quiet) {
    Write-Host "════════════════════════════════════════════════════════════"
    Write-Host " privacy-guard.ps1  (隐私防篡改 · 第 2 层仓库内自检)"
    Write-Host "════════════════════════════════════════════════════════════"
    Write-Host "仓库: $RepoDir"
}

# 必需规则清单 —— 与 .git/info/exclude、.githooks/pre-commit、
# .github/workflows/privacy-guard.yml 保持一致。改这里必须四处同步。
#
# ═══════════════════════════════════════════════════════════════════════
# 【为什么 .gitignore 里保留 *.jks / *.keystore 这些规则名，而公开 README 里一个字都不提】
#
# 这是本机制里最容易被误解、也最容易被「好心改坏」的一处。下一个维护者会想：
#   「既然不能提 keystore，为什么 .gitignore 里还明写着 `*.jks`？删掉更彻底吧？」
# —— 这个想法一旦执行，签名文件就真有可能被误提交。所以先把道理写在这里：
#
#   .gitignore 的规则名是**排除指令**（给 git 看的机器指令）。
#     删掉它们 → 签名文件可能被误提交 → 真实风险。
#
#   README 的描述是**指示信息**（给人看的自然语言）。
#     写「密钥叫什么、放在哪、含哪几个键」→ 等于给攻击者一份「该去找哪个文件」的清单。
#
#   **同一批字符串，在 .gitignore 里是防护，在 README 里是泄露。**
#
#   → 所以：规则行必须留，解释性注释必须删（改成中性表述）。
#   → 删任何一条规则之前，先读完这段。
# ═══════════════════════════════════════════════════════════════════════
$requiredRules = @(
    'keystore.properties',
    'signing.properties',
    '*.jks',
    '*.keystore',
    '*.p12',
    '*.pem',
    '*.key'
)

# 凭据类文件的路径形态（断言②）
$credPathPattern = '(?i)(\.jks|\.keystore|\.p12|\.pem|\.key)$|(^|/)(keystore\.properties|signing\.properties)$'

# 公开文档里的隐私关键词（断言③）
# 与 eng-g-nav 清理 README 时用的是同一组词，两边必须一致。
$privacyKeywords = @(
    '密码', '密钥', '口令',
    'keystore', 'jks', 'storePassword', 'keyPassword',
    '签名文件', 'signing'
)

$fail = 0
$skipWarnings = @()      # 记录「因环境原因跳过」的项目，最后统一提示
Push-Location $RepoDir
try {
    # ═══════════════════════════════════════ 断言① .gitignore 必需规则齐全
    Write-Host ""
    Write-Host "=== ① .gitignore 必需忽略规则 ===" -ForegroundColor Cyan
    if (-not (Test-Path $gitignorePath)) {
        Write-Host "  失败：.gitignore 不存在" -ForegroundColor Red
        $fail++
    } else {
        $giLines = [System.IO.File]::ReadAllLines($gitignorePath, [System.Text.Encoding]::UTF8) |
                   ForEach-Object { $_.Trim() }
        $missing = @()
        foreach ($rule in $requiredRules) {
            # 精确匹配整行（忽略大小写不必要，gitignore 区分大小写但这里规则全是 ASCII）
            if (-not ($giLines -contains $rule)) { $missing += $rule }
        }
        if ($missing.Count -eq 0) {
            Write-Host ("  通过：{0} 条必需规则全在" -f $requiredRules.Count) -ForegroundColor Green
        } else {
            Write-Host ("  失败：缺 {0} 条规则 —— 有人把它们删了" -f $missing.Count) -ForegroundColor Red
            $missing | ForEach-Object { Write-Host ("    缺失: {0}" -f $_) -ForegroundColor Red }
            Write-Host "  修法：从 .git/info/exclude 或 tools/contracts/ 恢复到 .gitignore" -ForegroundColor Yellow
            $fail++
        }
    }

    # ═══════════════════════════════════════ 断言② 已跟踪文件无凭据类
    Write-Host ""
    Write-Host "=== ② 已跟踪文件里没有凭据类 ===" -ForegroundColor Cyan
    $tracked = @(& git -c core.quotepath=false ls-files 2>$null)
    $trackedCred = @($tracked | Where-Object { $_ -match $credPathPattern })
    if ($trackedCred.Count -eq 0) {
        Write-Host ("  通过：0 个凭据类文件被跟踪（共检查 {0} 个文件）" -f $tracked.Count) -ForegroundColor Green
    } else {
        Write-Host ("  失败：{0} 个凭据类文件已入库" -f $trackedCred.Count) -ForegroundColor Red
        $trackedCred | ForEach-Object { Write-Host ("    $_") -ForegroundColor Red }
        Write-Host "  处置：git rm --cached <file> 并从历史中评估是否需要清理（本脚本不改历史）" -ForegroundColor Yellow
        $fail++
    }

    # ═══════════════════════════════════════ 断言③ 公开文档无隐私关键词
    Write-Host ""
    Write-Host "=== ③ 公开文档里隐私关键词 0 命中 ===" -ForegroundColor Cyan
    #
    # 【检查范围：只查「对外公开」的文档，不查内部维护者文档】
    #
    # 我第一版把 tools/README.md 也纳进来了，结果脚本立刻报自己 34 处违规 ——
    # 因为那一章的任务恰恰是「把权衡讲清楚」，不得不写出 *.jks、keystore、密码这些词。
    #
    # 这不是文档写错，是**检查范围划错了**。两类文档的性质根本不同：
    #   · 对外公开（根 README.md、输出/*.md）
    #       读者 = 用户 / 买方 / 潜在攻击者。要求：对隐私闭口不谈，
    #       不写「密钥叫什么、放哪、含哪几个键」，否则等于给攻击者一份清单。
    #   · 内部维护者（tools/README.md、tools/contracts/*.md）
    #       读者 = 本项目维护者。要求：必须把机制、权衡、陷阱讲清楚，
    #       否则下一个人会「好心改坏」（比如觉得 .gitignore 里不该写 *.jks 而删掉）。
    #
    # 判据是**读者是谁**，不是**文件在哪**。所以这里只查对外公开的两类。
    #
    # 关键词清单与 eng-g-nav 清理根 README 时用的是同一组，两边必须一致。
    $docTargets = @()
    $rootReadme = Join-Path $RepoDir "README.md"
    if (Test-Path $rootReadme) { $docTargets += $rootReadme }

    # ── 输出/ 目录：跨平台降级处理 ───────────────────────────────────
    # 「输出/」是中文目录名。Windows 文件系统是 UTF-16、pwsh 在 Windows 上按系统
    # 代码页/UTF-16 处理路径；Linux 上是 UTF-8、pwsh Core 默认也是 UTF-8，
    # 理论上能对上，但**我没有 Linux 环境实测过**，所以这里必须做降级。
    #
    # 降级原则（重要）：**路径解析不到时打印 WARN 并继续，绝不静默通过。**
    # 静默跳过 = 「看起来检查过了」= 第 3 类孤儿接线（脚本死了但报成功）。
    # 同时也不能因此 exit 1 —— 否则 CI 会因为「目录没找到」而红，
    # 让人误以为是「真泄露」，又是一个「信号对了，原因错了」。
    $outDir = Join-Path $RepoDir "输出"
    if (Test-Path $outDir) {
        $docTargets += @(Get-ChildItem $outDir -Filter *.md -Recurse -ErrorAction SilentlyContinue |
                         Select-Object -ExpandProperty FullName)
    } else {
        Write-Host ""
        Write-Host "  ⚠ WARN：未找到 输出/ 目录，跳过该目录下的 *.md 检查" -ForegroundColor Yellow
        Write-Host ("         尝试的路径: {0}" -f $outDir) -ForegroundColor Yellow
        Write-Host ("         仓库实际内容（前 12 项）:") -ForegroundColor Yellow
        Get-ChildItem $RepoDir -ErrorAction SilentlyContinue |
            Select-Object -First 12 | ForEach-Object { Write-Host ("           " + $_.Name) -ForegroundColor Yellow }
        Write-Host "         若这是 CI 上的中文路径编码差异，请对照 workflow 的 smoke step 输出" -ForegroundColor Yellow
        Write-Host "         注意：本项「跳过」不等于「通过」" -ForegroundColor Yellow
        $skipWarnings += '输出/ 目录未找到（跳过其中的 *.md 检查）'
    }
    # 注意：**故意不包含 tools/README.md 与 tools/contracts/**。
    # 若将来新增对外文档（如 docs/ 下的用户手册），需要手工加进 $docTargets。

    $docHits = @()
    $docHitLines = @()      # 命中「行数」口径，用于和「次数」口径并列报告

    # ── 相对路径的统一算法（跨平台）─────────────────────────────────
    # 【为什么不能用 $doc.Replace($RepoDir + "\", "")】
    # 那样写死反斜杠，在 Linux 上 $RepoDir 是 "/path/to/repo"，
    # 里面根本没有 "\" → Replace 找不到目标 → 路径不会变相对 → 日志里打出绝对路径。
    # 不影响判断逻辑，但会让 Linux 上的排障信息误导人（以为是别处的文件）。
    #
    # 正确做法：先补一个目录分隔符（用 [IO.Path]::DirectorySeparatorChar 取平台值），
    # 再 Replace。这样 Windows（\）与 Linux（/）都对。
    $dirSep = [System.IO.Path]::DirectorySeparatorChar
    $repoPrefix = $RepoDir
    if (-not $repoPrefix.EndsWith([string]$dirSep)) { $repoPrefix = $repoPrefix + $dirSep }
    function Get-RelPath([string]$full, [string]$prefix) {
        # 先按平台分隔符替换；再兜底替换另一种（防止混合分隔符的输入）
        $p = $full.Replace($prefix, "")
        $p = $p.Replace($prefix.Replace('\', '/'), "")
        $p = $p.TrimStart('\', '/')
        return $p
    }

    foreach ($doc in $docTargets) {
        $dl = [System.IO.File]::ReadAllLines($doc, [System.Text.Encoding]::UTF8)
        for ($i = 0; $i -lt $dl.Length; $i++) {
            $lineHit = $false
            # 【口径：按「出现次数」计，不按「行数」计】
            # 理由：一行里出现两个隐私关键词（如「密码放 keystore.properties」）
            # 用行数口径只算 1，会低估。次数口径能抓住这种一行多处的情况。
            # 报数时明确写「N 处（M 行）」，两个口径都给。
            foreach ($kw in $privacyKeywords) {
                $cnt = [regex]::Matches($dl[$i], [regex]::Escape($kw)).Count
                for ($n = 0; $n -lt $cnt; $n++) {
                    $rel = Get-RelPath $doc $repoPrefix
                    $docHits += [pscustomobject]@{
                        File = $rel; Line = $i + 1; Keyword = $kw; Text = $dl[$i].Trim()
                    }
                    $lineHit = $true
                }
            }
            if ($lineHit) { $docHitLines += ((Get-RelPath $doc $repoPrefix) + ":" + ($i + 1)) }
        }
    }
    if ($docHits.Count -eq 0) {
        Write-Host ("  通过：0 处命中（检查了 {0} 个公开文档）" -f $docTargets.Count) -ForegroundColor Green
    } else {
        Write-Host ("  失败：{0} 处命中隐私关键词，分布在 {1} 行" -f $docHits.Count, $docHitLines.Count) -ForegroundColor Red
        foreach ($h in $docHits) {
            $show = if ($h.Text.Length -gt 90) { $h.Text.Substring(0, 90) + '…' } else { $h.Text }
            Write-Host ("    {0}:{1}  [{2}]  {3}" -f $h.File, $h.Line, $h.Keyword, $show) -ForegroundColor Red
        }
        Write-Host "  要求：公开 README 对隐私部分闭口不谈（不写位置、不写字段名、不写文件名）" -ForegroundColor Yellow
        Write-Host "  注意：.gitignore 里的规则名必须保留 —— 那是排除指令；README 里的描述才是指示信息" -ForegroundColor Yellow
        $fail++
    }

    # ═══════════════════════════════════════ 断言④ 最近提交无密钥形态
    Write-Host ""
    Write-Host ("=== ④ 最近 {0} 个提交里无密钥/令牌形态 ===" -f $ScanCommits) -ForegroundColor Cyan
    #
    # 只扫最近 N 个提交（不扫全历史）：全历史扫描在 CI 上太慢，
    # 而且历史里已确认无真实密钥（总组长排查结论）。滚动窗口能抓住新引入的。
    $secretPattern = 'BEGIN (RSA |OPENSSH |EC |DSA )?PRIVATE KEY|ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|AKIA[0-9A-Z]{16}|xoxb-[A-Za-z0-9\-]{20,}'
    $commitHits = @()
    $diffText = @(& git log -n $ScanCommits -p --pretty=format:"COMMIT:%H" 2>$null)
    $curCommit = ""
    foreach ($ln in $diffText) {
        if ($ln -match '^COMMIT:([0-9a-f]+)') { $curCommit = $matches[1].Substring(0,7); continue }
        # 只看新增行：以 + 开头且不是 +++
        if ($ln.StartsWith('+') -and -not $ln.StartsWith('+++')) {
            if ($ln -match $secretPattern) {
                $commitHits += [pscustomobject]@{ Commit = $curCommit; Text = $ln.Substring(1).Trim() }
            }
        }
    }
    if ($commitHits.Count -eq 0) {
        Write-Host ("  通过：0 命中（扫了最近 {0} 个提交的新增行）" -f $ScanCommits) -ForegroundColor Green
    } else {
        Write-Host ("  失败：{0} 处密钥形态" -f $commitHits.Count) -ForegroundColor Red
        foreach ($h in $commitHits) {
            $show = if ($h.Text.Length -gt 90) { $h.Text.Substring(0, 90) + '…' } else { $h.Text }
            Write-Host ("    {0}  {1}" -f $h.Commit, $show) -ForegroundColor Red
        }
        Write-Host "  处置：立即轮换该凭据，再决定是否清理历史（本脚本不改历史、不 force push）" -ForegroundColor Yellow
        $fail++
    }

    # ═══════════════════════════════════════ 汇总
    Write-Host ""
    if ($fail -eq 0) {
        Write-Host "隐私防篡改自检：通过 ✓" -ForegroundColor Green
        # ★ 关键：把「因环境原因跳过」的项目在通过结论之后紧跟列出。
        # 否则「通过」二字会被误读成「全都检查过了」。
        if ($skipWarnings.Count -gt 0) {
            Write-Host ""
            Write-Host ("  ⚠ 但注意：有 {0} 项因环境原因被跳过，未实际检查 ——" -f $skipWarnings.Count) -ForegroundColor Yellow
            $skipWarnings | ForEach-Object { Write-Host ("     · {0}" -f $_) -ForegroundColor Yellow }
            Write-Host "     「通过」仅覆盖实际执行到的断言，不含以上跳过项。" -ForegroundColor Yellow
        }
        Write-Host "（注意：本脚本是第 2 层。第 1 层 .git/info/exclude 不受版本控制；" -ForegroundColor DarkGray
        Write-Host "  第 3 层 GitHub Actions 在服务端强制，本地 --no-verify 绕不过。）" -ForegroundColor DarkGray
        exit 0
    }
    Write-Host ("隐私防篡改自检：{0} 项失败 ✗" -f $fail) -ForegroundColor Red
    if ($skipWarnings.Count -gt 0) {
        Write-Host ("  另有 {0} 项因环境原因跳过：{1}" -f $skipWarnings.Count, ($skipWarnings -join '；')) -ForegroundColor Yellow
    }
    exit 1
} finally {
    Pop-Location
}
