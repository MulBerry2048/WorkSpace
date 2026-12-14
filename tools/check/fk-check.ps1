# fk-check.ps1 —— 外键约束实测（CASCADE / SET_NULL 是否真的在拦）
#
# 归属：eng-lead/eng-a-core
#
# ═══════════════════════════════════════════════════════════════════════
# 【为什么需要这个脚本：日志不等于约束生效】
#
# App 启动时打 `FK_ENABLED`，那条日志只证明 `db.execSQL("PRAGMA foreign_keys = ON")`
# 被**执行**了，不证明约束真的在拦。
#
# 而且有一个极易踩的取证陷阱（我本人踩过并差点误报 P0）：
#
#     $ adb shell run-as <pkg> sqlite3 <db> 'PRAGMA foreign_keys'
#     0                              ← 这让人以为「外键没启用」
#
# 真相：**SQLite 的 PRAGMA foreign_keys 是「每连接」（per-connection）的**，
# 每个新建连接默认 OFF。`sqlite3` CLI 是一个全新连接，与 App 自己的连接无关。
# App 的连接由 RoomDatabase.Callback.onOpen 设 ON；CLI 的连接当然还是 OFF。
#
# 所以：
#   · 不能用 CLI 的 PRAGMA 值判断 App 是否启用外键
#   · 要验约束是否真的在拦，必须在【自己开了外键的 CLI 连接】里测**语义**
#   · 判据是「子表行数是否变化」与「关联列是否变 NULL」，不是 PRAGMA 的返回值
#
# 本脚本就做这件事：造测试行 → 删父表 → 验子表 → 清理。
#
# ═══════════════════════════════════════════════════════════════════════
#
# 验的两条约束（对应 03 §3.1 L468 / §3.1 L467 + §10 第 23 条）：
#   course.scheduleId   → schedule.id    ON DELETE CASCADE
#   period.timetableId  → timetable.id   ON DELETE CASCADE
#   todo.projectId      → project.id     ON DELETE SET NULL
#
# SET_NULL 失效 = 「删了工程连带待办也没了」= 用户数据丢失，最严重。
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\fk-check.ps1"
#   powershell -NoProfile -ExecutionPolicy Bypass -File "临时\检查\fk-check.ps1" -Package com.workspace.timetable
#
# 退出码：
#   0  CASCADE 与 SET_NULL 均生效
#   1  至少一条约束未生效（详见输出）
#   3  环境不成立（adb / 设备 / 库文件不存在）
#
# 注意：脚本以 UTF-8 with BOM 保存。本机只有 PowerShell 5.1，
#       无 BOM 时会按 GBK 解析本文件里的中文，导致语法错误。
#
# ⚠ 本脚本会**写入并删除测试行**（id 段 900-999），结束后清理。
#    不要在用户有真实数据的库上跑；跑完请核对基线行数。

param(
    [string]$Adb       = "D:\D\app\Android\SDK\platform-tools\adb.exe",
    [string]$Package   = "com.workspace.timetable",
    [string]$DbName    = "workspace.db",
    [switch]$Quiet
)

$ErrorActionPreference = "Stop"

# ═══════════════════════════════════════════════ 1) 环境检查
if (-not (Test-Path $Adb)) {
    Write-Host "[EXIT 3] 找不到 adb：$Adb" -ForegroundColor Red
    exit 3
}
$devices = & $Adb devices 2>$null | Select-String "device$"
if (-not $devices) {
    Write-Host "[EXIT 3] 没有在线设备" -ForegroundColor Red
    exit 3
}

$dbPath = "/data/user/0/$Package/databases/$DbName"
# adb 的失败信息也走 stderr，在 Stop 模式下会抛异常，这里临时放宽
$prevEap0 = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
& $Adb shell "run-as $Package ls $dbPath" 2>&1 | Out-Null
$lsExit = $LASTEXITCODE
$ErrorActionPreference = $prevEap0
if ($lsExit -ne 0) {
    Write-Host "[EXIT 3] 库文件不存在：$dbPath（App 是否至少启动过一次？）" -ForegroundColor Red
    exit 3
}

if (-not $Quiet) {
    Write-Host "════════════════════════════════════════════════════════════"
    Write-Host " fk-check.ps1  (外键约束实测：CASCADE / SET_NULL)"
    Write-Host "════════════════════════════════════════════════════════════"
    Write-Host "包名: $Package"
    Write-Host "库:   $dbPath"
}

# ═══════════════════════════════════════════════ 2) 让 Room 释放连接（WAL checkpoint）
# 不 force-stop 的话，App 的 WAL 未合并，CLI 读到的是旧快照。
& $Adb shell am force-stop $Package 2>&1 | Out-Null
Start-Sleep -Seconds 2

# ═══════════════════════════════════════════════ 3) 准备 SQL 文件
# 通过 push 文件执行，避开 adb shell 的引号转义问题
# （PowerShell 的 "..." 里再嵌 SQL 的单引号，经过 adb shell 一层会被吃掉）
$tmpLocal = Join-Path $env:TEMP ("fk-check-" + [Guid]::NewGuid().ToString("N").Substring(0,8) + ".sql")
$tmpRemote = "/data/local/tmp/fk-check.sql"

$sql = @'
PRAGMA foreign_keys=ON;
.bail on

SELECT '=== 0) 基线 ===';
SELECT 'timetable=' || (SELECT count(*) FROM timetable)
    || ' period='  || (SELECT count(*) FROM period)
    || ' schedule='|| (SELECT count(*) FROM schedule)
    || ' course='  || (SELECT count(*) FROM course)
    || ' project=' || (SELECT count(*) FROM project)
    || ' todo='    || (SELECT count(*) FROM todo);

SELECT '=== 1) CASCADE: timetable -> period / schedule ===';
INSERT INTO timetable(id,name,isDefault,periodCount,periodDurationMin,breakMin,createdAt)
  VALUES(991,'FKCHECK-表',0,8,45,10,1765700000000);
INSERT INTO period(id,timetableId,indexNum,startTime,endTime) VALUES(991,991,1,'08:00','08:45');
INSERT INTO schedule(id,name,timetableId,semesterWeeks,weekStartDay,createdAt)
  VALUES(991,'FKCHECK-学期',991,20,1,1765700000000);
SELECT '插入后: period(991)=' || (SELECT count(*) FROM period WHERE timetableId=991)
    || ' schedule(991)=' || (SELECT count(*) FROM schedule WHERE timetableId=991);
DELETE FROM timetable WHERE id=991;
SELECT '删父表后: period(991)=' || (SELECT count(*) FROM period WHERE timetableId=991)
    || ' schedule(991)=' || (SELECT count(*) FROM schedule WHERE timetableId=991);

SELECT '=== 2) SET_NULL: project -> todo ===';
INSERT INTO project(id,name,colorKey,autoProgressFromItems,createdAt)
  VALUES(992,'FKCHECK-工程','slate',0,1765700000000);
INSERT INTO todo(id,title,ownerDate,done,remindMode,remindAheadMin,remindVibrate,remindRing,afterStartPolicy,sortIndex,createdAt,projectId)
  VALUES(992,'FKCHECK-待办','2026-12-14',0,'NONE',10,1,1,'VIBRATE_ONLY',0,1765700000000,992);
SELECT '插入后: project(992)=' || (SELECT count(*) FROM project WHERE id=992)
    || ' todo(992)=' || (SELECT count(*) FROM todo WHERE id=992)
    || ' projectId=' || ifnull((SELECT projectId FROM todo WHERE id=992),'NULL');
DELETE FROM project WHERE id=992;
SELECT '删父表后: project(992)=' || (SELECT count(*) FROM project WHERE id=992)
    || ' todo(992)=' || (SELECT count(*) FROM todo WHERE id=992)
    || ' projectId=' || ifnull((SELECT projectId FROM todo WHERE id=992),'NULL');

SELECT '=== 3) 清理 ===';
DELETE FROM todo    WHERE id BETWEEN 990 AND 999;
DELETE FROM project WHERE id BETWEEN 990 AND 999;
DELETE FROM course  WHERE id BETWEEN 990 AND 999;
DELETE FROM schedule WHERE id BETWEEN 990 AND 999;
DELETE FROM period  WHERE id BETWEEN 990 AND 999;
DELETE FROM timetable WHERE id BETWEEN 990 AND 999;

SELECT '=== 4) 清理后基线（应与 0) 相同）===';
SELECT 'timetable=' || (SELECT count(*) FROM timetable)
    || ' period='  || (SELECT count(*) FROM period)
    || ' schedule='|| (SELECT count(*) FROM schedule)
    || ' course='  || (SELECT count(*) FROM course)
    || ' project=' || (SELECT count(*) FROM project)
    || ' todo='    || (SELECT count(*) FROM todo);
'@

# 写成 UTF-8（无 BOM 也可以，SQL 里全 ASCII）
[System.IO.File]::WriteAllText($tmpLocal, $sql, (New-Object System.Text.UTF8Encoding($false)))

# ═══════════════════════════════════════════════ 4) 推送并执行
# 注意：adb 会把「成功信息」也写到 stderr（"1 file pushed..."），
# 在 $ErrorActionPreference='Stop' 下会被当成异常。必须临时放宽。
$prevEap = $ErrorActionPreference
$ErrorActionPreference = 'Continue'

& $Adb push $tmpLocal $tmpRemote 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) {
    $ErrorActionPreference = $prevEap
    Remove-Item $tmpLocal -Force -ErrorAction SilentlyContinue
    Write-Host "[EXIT 3] push 失败" -ForegroundColor Red
    exit 3
}

$out = & $Adb shell "run-as $Package sh -c 'sqlite3 $dbPath < $tmpRemote'" 2>&1
$sqlExit = $LASTEXITCODE
& $Adb shell rm -f $tmpRemote 2>&1 | Out-Null
Remove-Item $tmpLocal -Force -ErrorAction SilentlyContinue

$ErrorActionPreference = $prevEap

Write-Host ""
$out | ForEach-Object { Write-Host $_ }

if ($sqlExit -ne 0) {
    Write-Host ""
    Write-Host ("[注意] sqlite3 退出码 $sqlExit（可能有 NOT NULL 等约束错误，见上）") -ForegroundColor Yellow
}

# ═══════════════════════════════════════════════ 5) 判定
$lines = $out -join "`n"

# CASCADE：删父表后子表应为 0
$cascadeOk = ($lines -match '删父表后:\s*period\(991\)=0\s+schedule\(991\)=0')
# SET_NULL：todo 保留且 projectId=NULL
$setNullOk = ($lines -match '删父表后:\s*project\(992\)=0\s+todo\(992\)=1\s+projectId=NULL')

Write-Host ""
Write-Host "════ 判定 ══════════════════════════════════════════════════"
if ($cascadeOk) {
    Write-Host "  CASCADE   (timetable -> period / schedule)  ✅ 生效（子表被级联删除）" -ForegroundColor Green
} else {
    Write-Host "  CASCADE   (timetable -> period / schedule)  ❌ 未生效" -ForegroundColor Red
    Write-Host "     失效表现：删了课表但节次还在 → 孤儿行累积" -ForegroundColor DarkGray
}
if ($setNullOk) {
    Write-Host "  SET_NULL  (project -> todo)                 ✅ 生效（待办保留、projectId 置 NULL）" -ForegroundColor Green
} else {
    Write-Host "  SET_NULL  (project -> todo)                 ❌ 未生效" -ForegroundColor Red
    Write-Host "     失效表现：删工程连带待办也没了 → 用户数据丢失（最严重）" -ForegroundColor DarkGray
}

Write-Host ""
if ($cascadeOk -and $setNullOk) {
    Write-Host "结果：两条外键约束均真的在拦（exit 0）" -ForegroundColor Green
    Write-Host "════════════════════════════════════════════════════════════"
    exit 0
}
Write-Host "结果：至少一条外键约束未生效（exit 1）" -ForegroundColor Red
Write-Host "排查方向：AppDatabase.Callback 是否在 onOpen/onCreate 都调用 execSQL(SQL_ENABLE_FOREIGN_KEYS)" -ForegroundColor DarkGray
Write-Host "════════════════════════════════════════════════════════════"
exit 1
