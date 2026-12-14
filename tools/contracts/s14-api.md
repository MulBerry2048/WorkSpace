# S14 接口契约（备份恢复 + 导入导出）

> 覆盖文档：`51_备份与恢复.md`、`52_导入导出格式.md`
> 代码路径：`com.workspace.timetable.system.backup`、`com.workspace.timetable.system.exporter`
> 交付人：eng-e-plan ｜ 状态：**接口已定、实现已落、待整树编译验证**

---

## 0. 给调用方的三句话

1. **备份/恢复/清空** → 用 `BackupRepository`（`system.backup`），已 `@Singleton` + `@Inject`。
2. **CSV 导出/模板/课程导入** → 用 `ExportRepository`（`system.exporter`），已 `@Singleton` + `@Inject`。
3. **两处都只处理字节**：打开/保存系统选择器、写文件、建目录全部归页面层，本层不碰 `ContentResolver`、不碰 `Activity`。

---

## 0.1 包名裁决（eng-lead 2026-12-14 10:10 定稿）

**包名定为 `system.exporter`，不加 typealias。**

`临时/契约/system-api.md`（B6，eng-b 于 09:40 起草）中的 **`system.io` 为早期草案，已作废**。
理由：该草案起草时尚未确定 52 号由谁接手；后出的正式任务书（eng-b 只做 `reminder`+`worker`，
`backup`+`exporter` 归 eng-e-plan）覆盖先出草案的口径。

**一个例外**：若 eng-b 的 `ReminderRepository` 或 `MaintenanceWorker` 已经 import 了
`system.io.ImportRepository`，需改指向 `system.exporter.ExportRepository`（引用点很少）。

---

## 1. 备份与恢复（`system.backup`）

### 1.1 依赖注入

```kotlin
@Singleton
class BackupRepository @Inject constructor(
    timetableDao: TimetableDao,
    planDao: PlanDao,
    projectDao: ProjectDao,
    todoDao: TodoDao,
    deliverableDao: DeliverableDao,
    settingDao: SettingDao,
    periodDao: PeriodDao,
    holidayDao: HolidayDao,
    courseExceptionDao: CourseExceptionDao,
    alarmCanceller: BackupRepository.AlarmCanceller,   // ← 见 §1.5
)
```

**构造参数 10 个**，远低于 40 参数上限（任务书硬约束 4）。

### 1.2 公开方法签名

```kotlin
/** 生成 .bak 字节。四项全未勾选 → Err("至少选择一项")。（51 §3.1 / 43 §5.1） */
suspend fun buildBackup(scope: Set<BackupScope>): BackupBuildResult

/** 只读 meta.json（恢复确认框用，不做后续校验）。（51 §3.2 第 5 步 / 43 §5.4） */
fun peekMeta(bytes: ByteArray): BackupMeta?

/** 从字节恢复。（51 §3.2 覆盖 / §3.3 合并） */
suspend fun restore(bytes: ByteArray, mode: RestorePlan.Mode): RestorePlan.RestoreOutcome

/** 清空全部数据，保留「上次备份」这一条。（51 §3.5） */
suspend fun clearAllData(): BackupBuildResult

/** 自动备份到 dir，保留最近 7 份。（51 §4.8） */
suspend fun autoBackup(dir: java.io.File): BackupBuildResult

/** 恢复前额外留一份（用户可见语义）。（51 §3.2 第 7 步） */
suspend fun backupBeforeRestore(dir: java.io.File): BackupBuildResult

/** 写「恢复前快照」到 <privateDir>/临时/恢复前快照.bak。（51 §4.9） */
suspend fun writeRestoreSnapshot(privateDir: java.io.File): Boolean
```

### 1.3 类型

```kotlin
/** 备份范围四项（51 §4.3 界面分项）。 */
enum class BackupScope(val wireName: String, val displayName: String) {
    SETTINGS("settings", "用户设置"),
    TIMETABLES("timetables", "课程表"),
    PLANS("plans", "重复计划日程"),
    TODOS("todos", "待办"),
}

/** 生成结果：只生成字节，不写文件。 */
sealed interface BackupBuildResult {
    data class Ok(val fileName: String, val bytes: ByteArray) : BackupBuildResult
    data class Err(val reason: String) : BackupBuildResult
}

/** 恢复模式（51 §3.2 / §3.3 / §3.5）。 */
enum class RestoreMode { OVERWRITE, MERGE, CLEAR }   // 见 §1.4 命名差异

/** 容器元信息（meta.json）。 */
data class BackupMeta(
    val formatVersion: Int = 1,
    val schemaVersion: Int = 1,
    val appVersion: String = "",
    val createdAt: Long = 0L,
    val files: List<BackupFileInfo> = emptyList(),
    val itemCounts: BackupItemCounts = BackupItemCounts(),
    val checksum: String = "",
) {
    val scopes: Set<BackupScope>   // 备份实际含有的分项
}

data class BackupFileInfo(val name: String, val bytes: Long, val sha256: String)

/**
 * 九个计数位置（51 §4.5）。
 * **全部是 Int?**：null = 未包含该分项（硬约束「未包含用空而非 0」）。
 */
data class BackupItemCounts(
    val settings: Int? = null, val timetables: Int? = null, val schedules: Int? = null,
    val courses: Int? = null, val plans: Int? = null, val planInstances: Int? = null,
    val projects: Int? = null, val todos: Int? = null, val deliverables: Int? = null,
) {
    /** 总条数口径：settings + courses + plans + todos（51 §4.5）。 */
    val total: Int
}
```

### 1.4 两处命名保留（eng-lead 10:10 已裁定，不改）

| `system-api.md` 草案 | 我实现的 | 裁定 |
|---|---|---|
| 顶层 `enum class RestoreMode` | `RestorePlan.Mode` | **保留**。整个恢复契约（写入顺序、判重键、结果、预检）收在 `object RestorePlan` 里，语义更聚 |
| `sealed interface BackupResult` | `BackupBuildResult` | **保留**。名字带 Build 以区分「生成结果」与「恢复结果」 |
| `suspend fun clearAllData(): Outcome<Unit>` | `-> BackupBuildResult` | **保留**。接线时可包一层 |
| `system.io` 包 | `system.exporter` 包 | **保留**（见 §0.1 定稿） |

### 1.5 ⚠️ 必须补的注入：`AlarmCanceller`

51 §3.2 第 11 步要求「**先逐条取消系统闹钟、再清空提醒注册表**」（顺序不能反）。
取消闹钟属 `system/reminder/`（eng-b），我**不能**直接依赖它的实现类（会形成双向耦合）。

因此我定了一个端口：

```kotlin
// system/backup/BackupRepository.kt 内部
interface AlarmCanceller {
    suspend fun cancelAll()
}

/** 未接线时的空实现，保证可编译、可单测。 */
object NoopAlarmCanceller : AlarmCanceller { override suspend fun cancelAll() = Unit }
```

**请 eng-b 的 `ReminderScheduler` 实现这个接口**（它已有 `cancelAllAlarms()`），或由 `di/DataModule` 提供绑定：

```kotlin
@Provides @Singleton
fun provideAlarmCanceller(scheduler: ReminderScheduler): BackupRepository.AlarmCanceller =
    object : BackupRepository.AlarmCanceller {
        override suspend fun cancelAll() = scheduler.cancelAllAlarms()
    }
```

**注册表清空**（`reminder_registry` 的 `deleteAll()`）我**没有**做——它属 eng-b 的 DAO。请 eng-b 在恢复/清空路径里接上，或告诉我，我再补一个 `RegistryCleaner` 端口。

### 1.6 八步校验链（51 §4.6，顺序不可调整）

```kotlin
sealed interface BackupFailure {
    object NotZip                // 1 不是有效的压缩包
    object MetaMissing           // 2 缺少 meta.json
    object MetaUnreadable        // 3 meta.json 解析失败
    data class FormatUnsupported(actual: Int)                        // 4
    data class SchemaOutOfRange(actual: Int)                         // 5
    data class PartMissing(name: String)                             // 清单有、包里没有
    data class SizeMismatch(name: String, expected: Long, actual: Long)  // 6
    data class DigestMismatch(name: String)                          // 7
    object ChecksumMismatch                                          // 8
    object TooLarge                                                  // >64MB
    val message: String   // 与 51 §4.6 拒绝原因文案逐字一致
}
```

**补充规则已实现**：`checksum` 空串跳过第 8 项；只读清单登记过的条目；条数清单不依赖分项文件存在。

### 1.7 恢复结果文案（51 §3.2 第 14 步 / §3.3 第 7 步，已内置）

```kotlin
data class RestoreOutcome(
    val mode: Mode, val scopes: Set<BackupScope>, val countsAfter: BackupItemCounts,
    val added: Int = 0, val skipped: Int = 0, val rolledBack: Boolean = false,
    val failureReason: String? = null,
) {
    val ok: Boolean
    val title: String   // 「恢复 N 条」/「新增 X 项，跳过 Y 项（已存在）」/「恢复失败，已还原到恢复前状态」/「<原因>（未能自动还原…）」
    val body: String    // 「数据已从备份恢复」/「已把备份里本地没有的条目补进来…」
}
```

**页面直接读 `title` / `body`，不要另写一套文案。**

---

## 2. 导出与导入（`system.exporter`）

### 2.1 依赖注入

```kotlin
@Singleton
class ExportRepository @Inject constructor(
    timetableDao: TimetableDao,
    planDao: PlanDao,
    todoDao: TodoDao,
    projectDao: ProjectDao,
    deliverableDao: DeliverableDao,
    settingsStore: SettingsStore,
)
```

### 2.2 公开方法签名

```kotlin
/** 生成 CSV zip 字节。**不更新「上次备份」时间**。（52 §3.1 / 43 §5.2） */
suspend fun buildCsvZip(): CsvBuildResult

/** 导入模板字节（3 行、7 列、带 BOM）。（52 §4.1） */
fun templateBytes(): ByteArray

/** 模板文件名 =「课程导入模板.csv」。 */
fun templateFileName(): String

/** 解析课程 CSV，**不写库**，逐行回报进度。（52 §3.2 第 5–7 步） */
suspend fun parseCourseCsv(
    text: String,
    onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
): CsvImport.ParseResult

/** 把已解析成功的行写入当前课表；返回实际写入条数。（52 §3.2 第 8 步） */
suspend fun writeCandidates(result: CsvImport.ParseResult, now: Long = System.currentTimeMillis()): Int
```

### 2.3 类型

```kotlin
sealed interface CsvBuildResult {
    data class Ok(val fileName: String, val bytes: ByteArray) : CsvBuildResult
    data class Err(val reason: String) : CsvBuildResult
}

/** 解析结果（对应 system-api.md 的 CsvImportResult，多带了 candidates）。 */
data class ParseResult(
    val totalRows: Int,
    val candidates: List<CourseCandidate>,   // 成功行（已强类型、已裁周次）
    val errors: List<RowError>,              // 失败行（元素级）
    val parseIssues: List<CsvParser.ParseIssue> = emptyList(),
) {
    val succeeded: Int
    val hasFailures: Boolean
}

/** 元素级失败（52 §6.3）。 */
data class RowError(val row: Int, val column: Int, val reason: String)

/** 一行成功候选。 */
data class CourseCandidate(
    val line: Int, val name: String, val dayOfWeek: Int,
    val startPeriod: Int, val endPeriod: Int,
    val weekBits: Int, val weeks: List<Int>,
    val location: String?, val teacher: String?,
)
```

### 2.4 失败文案（52 §7.1，已内置到 `RowError.reason`）

| 列 | 原因文案 |
|---|---|
| 1 | `课程名为空` |
| 2 | `星期无法识别：<原值>` |
| 3 | `开始节次不是数字：<原值>` |
| 4 | `结束节次不是数字：<原值>` |
| 3+4 | `开始节次大于结束节次` |
| 5 | `周次格式无法识别：<原值>` |
| 引号 | `引号未闭合` / `引号段结束后出现意外字符 '<c>'` |

**页面直接显示 `reason`，不要另写。**

### 2.5 五张 CSV 的列定义（52 §4.2–§4.6，已实现）

| 条目名 | 列数 | 表头 |
|---|---|---|
| `课程.csv` | 10 | 课程名,星期,开始节次,结束节次,周次,地点,教师,课表名,单双周,颜色 |
| `计划日程.csv` | 11 | 标题,频率,间隔,星期,月日,开始日期,结束日期,开始时间,时长分钟,颜色,交付物 |
| `待办.csv` | 10 | 标题,备注,所属日期,开始时间,结束时间,已完成,完成时间,所属工程,提醒方式,提前分钟 |
| `长期工程.csv` | 6 | 工程名,截止日期,手动进度,按交付物自动计算,交付物,颜色 |
| `交付物.csv` | 6 | 所属类型,所属名称,名称,类型,已完成,完成时间 |

编码与转义已按 52 §4.1/§4.7 落地：UTF-8 + 3 字节 BOM / `\r\n` / 半角逗号 / 只对 `,` `"` `\n` `\r` 加引号 / 内部 `"` 写 `""`。

### 2.6 ⚠️ 三处「确定行为」不要改（52 §8 已声明）

1. 导出的 5 个 CSV 直接导入 → **只有 `课程.csv` 能被导入**（第 8–10 列不读）
2. `课程.csv` 导回后**颜色全变**（按循环色池轮转，第 10 列不读）
3. `课程.csv` 导回后**提醒全丢**（一律「不提醒」）

---

## 3. 调用示例

### 3.1 数据管理页「导出全部数据」

```kotlin
val result = backupRepository.buildBackup(scopeSet)   // scopeSet: Set<BackupScope>
when (result) {
    is BackupBuildResult.Err -> showExportFailed(result.reason)   // 43 §5.1 第 2 步
    is BackupBuildResult.Ok -> {
        // 拉起系统「创建文档」选择器，默认文件名 = result.fileName
        val ok = writeToUri(uri, result.bytes)
        if (ok) {
            settingsStore.put(BackupRepository.LAST_BACKUP_KEY, nowMillis().toString())  // 只有 .bak 更新
            toast("已导出 ${result.fileName}")
        } else {
            deleteZeroByteDocument(uri)   // 写失败删 0 字节目标文档（43 §5.1 第 5 步）
        }
    }
}
```

### 3.2 数据管理页「从备份恢复」

```kotlin
// 1) 读字节（页面层判 64MB 上限，再传进来）
val bytes: ByteArray = readUriWithLimit(uri, 64L * 1024 * 1024) ?: return toastTooLarge()

// 2) 取 meta 弹确认框
val meta = backupRepository.peekMeta(bytes)
  ?: return showRestoreFailed("不是有效的备份文件")
val text = buildConfirmText(
    scopes = meta.scopes.map { it.displayName },          // 51 §3.2 第 5 步
    currentTotal = currentCounts.total,
    backupTotal = meta.itemCounts.total,
)

// 3) 用户选「覆盖全部数据」/「合并」后
if (autoBackupBeforeRestore) backupRepository.backupBeforeRestore(backupDir)
backupRepository.writeRestoreSnapshot(filesDir)          // 失败不阻止

val outcome = backupRepository.restore(bytes, RestorePlan.Mode.OVERWRITE)
showResultDialog(title = outcome.title, body = outcome.body)   // 文案已内置
```

### 3.3 导入页「下载模板 / 导入 CSV」

```kotlin
// 模板
val bytes = exportRepository.templateBytes()
val name  = exportRepository.templateFileName()   // 课程导入模板.csv

// 导入
val text = decodeUtf8SkippingBom(fileBytes)       // 52 §4.1
val parsed = exportRepository.parseCourseCsv(text) { done, total ->
    updateProgress(done, total)                   // 52 §5「正在解析第 137 / 1204 行」
}
if (parsed.hasFailures) {
    showPartialFailureCard(
        success = parsed.succeeded,
        failures = parsed.errors,                 // 元素级：row / column / reason
    )
} else {
    showSuccessCard(parsed.succeeded)
}

// 用户点「仅导入成功项」
val written = exportRepository.writeCandidates(parsed)
if (written == 0) {
    appendFailure("没找到可写入的课表，请先在课表设置里新建时间表")   // 52 §7.2
}
```

---

## 4. 与 `system-api.md` 的逐项对照

| `system-api.md` | 本次实现 | 状态 |
|---|---|---|
| `BackupScope`（4 值） | 同，加 `wireName` / `displayName` | ✅ 兼容 |
| `BackupResult.Ok(fileName, bytes)` | `BackupBuildResult.Ok` | ⚠️ 类型名不同 |
| `BackupResult.Err(reason)` | `BackupBuildResult.Err` | ⚠️ 同上 |
| `RestoreMode` | `RestorePlan.Mode` | ⚠️ 嵌套位置不同 |
| `buildBackup(scope)` | 同 | ✅ |
| `buildCsvZip()` | 在 `ExportRepository`（不在 `BackupRepository`） | ⚠️ 归属不同 |
| `buildLogZip()` | **未实现** | ❌ 见 §5 |
| `peekMeta(bytes)` | 同 | ✅ |
| `restore(bytes, mode)` | 同 | ✅ |
| `clearAllData()` | 同，返回 `BackupBuildResult` | ⚠️ 返回类型不同 |
| `autoBackup()` | 同，需传 `dir: File` | ⚠️ 多一参 |
| `backupBeforeRestore()` | 同，需传 `dir: File` | ⚠️ 多一参 |
| `CsvTemplate.FILE_NAME` / `CONTENT` | `CsvTemplate.FILE_NAME` / `CONTENT` / `bytes()` | ✅ 兼容 |
| `ImportRowError(row, column, reason)` | `CsvImport.RowError` | ✅ 兼容 |
| `CsvImportResult` | `CsvImport.ParseResult`（多带 candidates） | ⚠️ 类型名不同 |
| `ImportRepository.parseCsv(text, onProgress)` | `ExportRepository.parseCourseCsv(...)` | ⚠️ 类名不同 |
| `ImportRepository.writeParsed(result)` | `ExportRepository.writeCandidates(result)` | ⚠️ 类名不同 |

**建议**：若组内决定以 `system-api.md` 为准，我加一组 `typealias` 与薄包装即可（约 30 行），**不需要改实现**。

---

## 5. 未实现项（逐条说明，请勿误判为遗漏）

### 5.0 ⚠️ 预演为简化版（eng-lead 2026-12-14 10:10 裁决：接受，但必须显式声明）

51 §3.2 第 10 步原文要求：「**在缓存目录建一个同结构的临时数据库，把备份内容在里面完整写一遍
（表结构、外键、唯一约束全部真实生效），写完即删。预演失败 → 返回失败原因，主库一个字节都没动。**」

**本实现没有做独立临时库。** 原因是它需要新建 `RoomDatabase` 实例 + 同构建表，
必须改动 `data/db/`（不属本任务可写路径）。eng-lead 裁决**接受简化**，并要求把边界写清。

| 能查出（写库**之前**拦下，主库零字节改动） | **查不出**（会在主库事务里才暴露） |
|---|---|
| ① 压缩包损坏 / 不是 zip | ① **外键断裂**：如 `course.scheduleId` 指向不存在的 schedule |
| ② 缺 `meta.json` / 解析失败 | ② **唯一索引冲突**：如 `period` 的 `(timetableId, indexNum)` 重复 |
| ③ `formatVersion` ≠ 1 | ③ `holiday` 的 `(timetableId, date)` 重复 |
| ④ `schemaVersion` 超范围 | ④ `course_exception` 的 `(courseId, weekIndex)` 重复 |
| ⑤ 分项文件缺失 / 字节数不符 | ⑤ `project_item` 的三元组主键冲突 |
| ⑥ 逐文件 SHA-256 不符 | ⑥ 跨表业务约束（如 `todo.projectId` 与 `planRuleId` 同时非空） |
| ⑦ 汇总校验（清单被篡改） | |
| ⑧ 字段类型 / 越界（回落默认值） | |
| ⑨ 枚举白名单（`freq`/`status`/`ownerType` 等未知值回落默认） | |

**查不出时的兜底**：上述 ①–⑥ 会在主库事务里抛错 → Room 自身回滚 → 再用恢复前快照走一次覆盖恢复
（51 §3.2 第 13 步）。**数据安全**，只是错误文案不如真预演精确。

**为此单列了失败分支**（eng-lead 裁决②第 1 条）：`BackupFailure.DataInvalid(detail)` +
`RestoreOutcome.dataInvalid = true`，文案为
「**数据校验未通过，已还原到恢复前状态**」而不是笼统的「恢复失败」。
理由：用户看到「恢复失败」会以为是自己点错了、反复重试；看到「数据校验未通过」才知道是**备份文件本身的问题**，重试无用。

**已登记进占位清单，作为「已知简化项」。** 若最后有余量，改法是让 `data/` 提供一个
`BackupPreflight` 入口（建临时 Room 实例 + 同构建表 + 写一遍 + 删）。**当前不加**（编译未绿、23 路由未接完）。

### 5.1 其余未实现项

| 项 | 原因 | 处置 |
|---|---|---|
| `buildLogZip()`（日志 zip） | 日志目录枚举属 `core/log/AppLogger`，需先有 `listLogFiles(): List<File>` | **登记占位清单**。eng-lead 让 eng-a-core 加该函数后，我 3 行接上 |
| 恢复的独立临时库预演 | 见 §5.0 | **接受简化** |
| `reminder_registry` 清空 | 属 eng-b 的 DAO，未注入（避免越界） | **eng-b 补**。我定的 `AlarmCanceller` 端口已覆盖「先取消闹钟」那半步 |
| **教务抓取导入**（52 §2.3 四步 + §4.10 判重 + §4.11 映射 + 六种失败码） | 需网络链路（`HttpURLConnection`/Cookie/连接 15s 读取 15s 超时）+ 验证码 + 学校适配器，属**另一条独立链路**。E2 写的是「教务导入字段映射（四步的数据形态）」，我给了四步数据形态契约：`Captcha(imageBytes)` → `EduCredential`（密码只在内存）→ `List<EduCourseRaw>`（周次为集合非位掩码）→ `EduPreview(new, existing, conflicts)`，**实际抓取未实现** | **显式登记占位清单**：未实现且为什么。要做需扩大范围 |
| 大文件提示阈值（>500 行）/ 失败清单「展开全部」 | 纯页面展示逻辑；`ParseResult.totalRows` 已提供判据 | 接受未做 |

---

## 6. 硬约束自检

| 约束 | 是否满足 | 证据 |
|---|---|---|
| 父表禁 `@Insert(REPLACE)` | ✅ | 恢复写库全走 DAO 的 `@Upsert`（`upsertRules`/`upsertTodos`/`upsertProjects`…），无一处 `REPLACE` |
| 改设置 `INSERT OR REPLACE` + `SELECT` 核对 | ✅ | 用 `settingDao.putAll()` / `put()`（内部即 INSERT OR REPLACE）；未用 `update` |
| 单类/函数/构造器参数 ≤40 | ✅ | `BackupRepository` 构造 10 参、`ExportRepository` 6 参；`BackupItemCounts` 9 字段；`RestoreOutcome` 8 字段 |
| `ui/` 不 import `data.db.dao` / `AppDatabase` | ✅ | 本任务未写 `ui/`；`system/` 依赖 DAO 属允许范围 |
| 含中文文件用 read/write/edit | ✅ | 全部 10 个文件均由 write 工具生成 |
| `Color(0x` 字面量 | ✅ 不适用 | 本任务不在 `ui/` 下，无色值 |
| 报错误数附「时刻+命令+谁测的」 | ✅ | 见回报 |

---

## 7. 登记

本文件由 eng-e-plan 于 2026-12-14 生成，写入 `临时/契约/s14-api.md`，并在 `临时/临时文件登记.md` 追加一行。
