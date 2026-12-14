# system 层与 data 层的接口契约（B6）

> 归属：`eng-lead/eng-b-domain`（domain + system S14-50/51/52）
> 生成时间：2026-12-14 09:40
> **修订 2026-12-14 10:12**：包名 `system.io` **作废**，正式实现为 **`system.exporter`**（后出的任务书覆盖先出草案，51/52 已由 eng-e 落在该包）；`system-api.md` §4.3 的签名以 `ExportRepository` 为准。S14 分工调整：51 备份 + 52 导入导出归 eng-e-plan，本成员只保留 `system/reminder/**` + `system/worker/**`。
> 消费者：**eng-a-core**（写 `AndroidManifest.xml` 的 receiver / worker / 权限声明）、**页面成员**（调用点）
> 真相源：`文档/50_提醒与通知.md`、`文档/51_备份与恢复.md`、`文档/52_导入导出格式.md`、`文档/02_信息架构与导航.md` §6、`文档/03_数据模型.md`

---

## 0. 一句话总览

| 类别 | 包 | 由谁声明 | 需要 eng-a-core 做什么 |
|---|---|---|---|
| 广播接收器（2 个） | `com.workspace.timetable.system.reminder` | 本契约 | Manifest 里 `<receiver>` 声明（**已存在，核对 action 清单**） |
| 周期任务（1 个 Worker） | `com.workspace.timetable.system.worker` | 本契约 | 无需 Manifest 声明（WorkManager 自注册）；需 Hilt 的 `@HiltWorker` 编译期生成 |
| 通知渠道（8 条） | `com.workspace.timetable.system.reminder` | 本契约 | 无需声明；`POST_NOTIFICATIONS` 权限已在 Manifest |
| 备份 / 恢复 / 导入导出入口 | `com.workspace.timetable.system.backup`、`system.io` | 本契约 | 页面成员按签名调用 |

---

## 1. 广播接收器（**eng-a-core 必须核对 Manifest**）

现有 `AndroidManifest.xml` 已声明两个 receiver，**类名与本契约一致，无需改动类名**。请核对 action 清单逐条对上：

### 1.1 `ReminderReceiver`

- **全限定类名**：`com.workspace.timetable.system.reminder.ReminderReceiver`
- **Manifest 写法**：`android:name=".system.reminder.ReminderReceiver"`，`android:exported="false"`
- **两类职责**（50 §6 系统广播清单 + §3.2 到点触发）：

| 职责 | 触发来源 | 需要的 action |
|---|---|---|
| 到点发通知 | 自家 AlarmManager 的 PendingIntent | **无需 IntentFilter**（显式 intent，直接命中组件） |
| 系统状态变化后**全量重排** | 系统广播 | 见下表五个 action |

必须注册的 5 个系统 action（50 §2.3 「会触发全量重排的条件」逐条）：

| action 常量 | 触发源 | 50 号文档依据 |
|---|---|---|
| `android.intent.action.BOOT_COMPLETED` | 开机完成 | §2.3 系统广播行、§8 设备重启 |
| `android.intent.action.LOCKED_BOOT_COMPLETED` | 锁定状态开机完成（解锁前也尝试重排） | §8 设备重启「开机广播同时注册了锁定状态开机完成」 |
| `android.intent.action.TIMEZONE_CHANGED` | 时区变化 | §2.3、§8 时区变化 |
| `android.intent.action.TIME_SET` | 用户手动修改系统时间 | §2.3、§8 用户手动修改系统时间 |
| `android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` | 精确闹钟权限授予 / 撤销 | §2.3、§8 精确闹钟权限被授予 / 撤销 |

> 现有 Manifest 的 `<intent-filter>` 已含这 5 条，**核对即通过**。

**权限要求**（Manifest 已有，核对即可）：`RECEIVE_BOOT_COMPLETED`、`POST_NOTIFICATIONS`、`SCHEDULE_EXACT_ALARM`、`VIBRATE`。

### 1.2 `ReminderSnoozeReceiver`

- **全限定类名**：`com.workspace.timetable.system.reminder.ReminderSnoozeReceiver`
- **Manifest 写法**：`android:name=".system.reminder.ReminderSnoozeReceiver"`，`android:exported="false"`
- **无需 IntentFilter**：只接受自家通知动作按钮与自家闹钟的显式 intent。
- **两个动作**（50 §3.3：延后与重发必须是两个动作，不用通知超时自动重发）：

| 动作常量（定义在 `ReminderSnoozeReceiver` 伴生对象） | 含义 |
|---|---|
| `com.workspace.timetable.action.REMINDER_SNOOZE` | 用户点通知上的「延后 N 分钟」 |
| `com.workspace.timetable.action.REMINDER_RESEND` | 延后闹钟到点，重新发同一条通知 |

---

## 2. 周期任务（WorkManager，无需 Manifest）

- **全限定类名**：`com.workspace.timetable.system.worker.MaintenanceWorker`
- **唯一任务名**：`workspace_maintenance`（51 §2.2，**改它等于放弃对旧任务的取消能力**）
- **排期器**：`com.workspace.timetable.system.worker.MaintenanceScheduler`
  - `fun schedule(context: Context)` —— 应用启动时排一次；**保留已有排期**（`KEEP`），不替换、不重置倒计时（51 §2.2）
  - `fun cancel(context: Context)` —— v1 只用于测试；**生产代码不得调用**（取消会连带停掉提醒补排，50 §10 第 14 条）
- **单次执行内容（固定顺序，51 §2.2）**：① 全量重排提醒 → ② 物理清理超过宽限期的软删行 → ③ 自动备份（开关为开且今天尚未备份时）
- **返回值恒为成功**（51 §2.2、50 §7：失败重试只会让系统反复唤醒）
- **周期**：1 天；**首次延迟**：15 分钟；**网络约束**：不需要（51 §2.2、50 §4.1）

**eng-a-core 需要注意**：`MaintenanceWorker` 用 `@HiltWorker` + `@AssistedInject`，需要 `androidx.hilt:hilt-work` 与 `hilt-compiler`（`build.gradle.kts` 已有），且 **`App` 类必须实现 `Configuration.Provider` 或提供 `HiltWorkerFactory` 注入**。这一处属于 `App.kt`（eng-a-core 归属），请按 Hilt 文档接线；本契约只提供 Worker 类。

---

## 3. 通知渠道常量（8 条，50 §4.3）

渠道 id、名称、重要度、震动与声音**必须逐字对上**；**四种响铃/震动组合必须用四个不同 id**（渠道创建后配置不可改）。

| 渠道 id | 渠道名（用户可见） | 重要度 | 震动 | 声音 | 说明文案 |
|---|---|---|---|---|---|
| `course` | 课程提醒 | 高（`IMPORTANCE_HIGH`） | 开 | 默认 | 上课前的提醒 |
| `course_vibrate` | 课程提醒（仅震动） | 高 | 开 | 无 | 只震动，不响铃 |
| `course_sound` | 课程提醒（仅响铃） | 高 | 关 | 默认 | 只响铃，不震动 |
| `course_silent` | 课程提醒（静默） | 低（`IMPORTANCE_LOW`） | 关 | 无 | 不响铃也不震动 |
| `todo` | 待办提醒 | 默认（`IMPORTANCE_DEFAULT`） | 开 | 默认 | 待办与计划日程的提醒 |
| `todo_vibrate` | 待办提醒（仅震动） | 默认 | 开 | 无 | 只震动，不响铃 |
| `todo_sound` | 待办提醒（仅响铃） | 默认 | 关 | 默认 | 只响铃，不震动 |
| `todo_silent` | 待办提醒（静默） | 低 | 关 | 无 | 不响铃也不震动 |

**domain 侧已落地的选择器**（`domain/reminder/ReminderTime.kt` → `ReminderChannels.pick`）：
`pick(kind, ring, vibrate)` 返回上表某个 id。计划提醒**走 `todo` 渠道**（50 §10 第 5 条，不新建计划渠道）。

**通知外观**（50 §4.4）：
- 小图标：`R.drawable.ic_stat_reminder`（单色时钟，**由 eng-a-core 放进 `res/drawable/`**，本成员不碰 `res/`）
- 样式：`BigTextStyle`
- 点击行为：自动取消（`setAutoCancel(true)`）
- 动作按钮：一个「延后 N 分钟」，intent 指向 `ReminderSnoozeReceiver` 的 `REMINDER_SNOOZE`
- 通知 id：`注册表行 id and 0x7FFFFFFF`

---

## 4. 公开入口函数签名（页面成员按此调用）

### 4.1 提醒（`system/reminder/`）

```kotlin
package com.workspace.timetable.system.reminder

/** 提醒重排门面：单目标与全量两种粒度。 */
@Singleton
class ReminderScheduler @Inject constructor(...) {
    /** 全量重排：先逐条取消系统闹钟，再清空注册表，再按当前数据重算并注册。（50 §3.1 / §10 第 11 条） */
    suspend fun rescheduleAll(reason: String): Int

    /** 单目标重排：删该目标旧行 → 按最新数据重算 → 入库 → 注册。返回注册成功条数。（50 §2.3） */
    suspend fun rescheduleCourse(courseId: Long): Int
    suspend fun reschedulePlan(planId: Long): Int
    suspend fun rescheduleTodo(todoId: Long): Int

    /** 未触发条数（页面「已注册 N 条」用它，50 §6.2 / 03 §9.1）。 */
    suspend fun pendingCount(): Int

    /** 精确闹钟是否可用（权限每次现查、不缓存，50 §2.6）。 */
    fun canScheduleExact(): Boolean

    /** 取消全部系统闹钟（恢复 / 清空数据前必须先调，50 §8 末行 / 51 §3.2 第 11 步）。 */
    suspend fun cancelAllAlarms()
}
```

**权限缺失降级路径**（页面成员做只读提示时按此判断）：

| 情况 | 系统行为 | 页面可见（50 §5.3） |
|---|---|---|
| `POST_NOTIFICATIONS` 未授权（API 33+） | 系统静默丢弃通知，应用不抛异常 | 权限行显示「被拒」/「未申请」 |
| `SCHEDULE_EXACT_ALARM` 未授权 | 降级为 10 分钟窗口闹钟（**只往后延**） | 提示「精确提醒未授权，提醒可能偏差 10 分钟左右」 |
| 渠道被用户在系统里关闭 | 应用读不到用户选择，只能读渠道重要度 | 提示「系统里「课程提醒」渠道被关闭」 |
| 未加入电池优化白名单 | 无代码可读状态 | 提示「后台限制可能导致提醒延迟，建议加入电池优化白名单」 |

> 三条提示**互斥，只显示一条**，优先级从高到低：渠道被关闭 → 未加白名单 → 精确闹钟未授权（50 §5.3）。

### 4.2 备份与恢复（`system/backup/`）

```kotlin
package com.workspace.timetable.system.backup

/** 备份范围四项（51 §4.3）。 */
enum class BackupScope { SETTINGS, TIMETABLES, PLANS, TODOS }

/** 备份结果：只生成字节，不写文件（51 §1「只生成字节，不写文件」）。 */
sealed interface BackupResult {
    data class Ok(val fileName: String, val bytes: ByteArray) : BackupResult
    data class Err(val reason: String) : BackupResult
}

/** 恢复模式（51 §3.2 / §3.3 / §3.5）。 */
enum class RestoreMode { OVERWRITE, MERGE, CLEAR }

@Singleton
class BackupRepository @Inject constructor(...) {
    /** 生成 .bak 字节；四项全未勾选返回 Err("至少选择一项")。（51 §3.1） */
    suspend fun buildBackup(scope: Set<BackupScope>): BackupResult

    /** 生成 CSV zip 字节（5 表打包，不算备份、不更新上次备份时间）。（52 §3.1） */
    suspend fun buildCsvZip(): BackupResult

    /** 生成日志 zip 字节。 */
    suspend fun buildLogZip(): BackupResult

    /** 只读 meta 取分项清单与条数，不落库（恢复确认框用）。（51 §3.2 第 5 步） */
    suspend fun peekMeta(bytes: ByteArray): Outcome<BackupMeta>

    /** 从备份恢复（含预演 + 快照兜底 + 回滚）。（51 §3.2 / §3.3） */
    suspend fun restore(bytes: ByteArray, mode: RestoreMode): Outcome<RestoreResult>

    /** 清空全部数据（保留「上次备份」）。（51 §3.5） */
    suspend fun clearAllData(): Outcome<Unit>

    /** 自动备份（供 MaintenanceWorker 调用）。 */
    suspend fun autoBackup(): Outcome<Unit>

    /** 恢复前自动备份当前数据（开关为开时由页面调用）。 */
    suspend fun backupBeforeRestore(): Outcome<Unit>
}
```

**四项校验链顺序（51 §4.6，**不得调整顺序**）**：

1. 压缩包本身可逐条目读出 → `不是有效的压缩包`
2. 条目里有 `meta.json` → `缺少 meta.json`
3. `meta.json` 可解析 → `meta.json 解析失败`
4. `formatVersion` 恰等于 `1` → `备份格式版本不支持`（附实际值）
5. `schemaVersion` 落在 `1..1` → `数据库版本超出支持范围`（附实际值）
6. 清单里每条 `bytes` 与实读字节数相等 → `分项文件大小不符`
7. 清单里每条 `sha256` 与实读字节的 SHA-256 相等 → `分项文件校验失败`
8. 各条 `sha256` 按顺序用 `\n` 连接后再取 SHA-256，等于 `checksum` → `整体校验失败（文件清单被篡改）`

补充：清单登记但压缩包里没有 → `缺少分项文件`；`checksum` 为空串时**跳过第 8 项**（兼容早期备份）。

### 4.3 导入导出（`system/io/`）

> **【已作废 2026-12-14 10:12】本小节包名 `system.io` 与类名 `ImportRepository` 为早期草案。**
> 正式实现由 eng-e-plan 落在 **`system.exporter`**，入口类为 **`ExportRepository`**，
> 配套 `CsvCodec` / `CsvExporter` / `CsvImport` / `CsvTables`。
> 保留本小节只为留痕；**调用方请按 `system.exporter` 的实际签名调用**，不要按下面这份草案写代码。

```kotlin
package com.workspace.timetable.system.io

/** CSV 模板内容与文件名（52 §4.1）。 */
object CsvTemplate {
    const val FILE_NAME: String = "课程导入模板.csv"
    /** 3 行：表头 + 两行示例，带 BOM。 */
    val CONTENT: String
}

/** 元素级失败（52 §6.3：失败载荷必须是元素级结构）。 */
data class ImportRowError(val row: Int, val column: Int, val reason: String)

/** CSV 课程导入结果（52 §3.2）。 */
data class CsvImportResult(
    val totalRows: Int,
    val succeeded: Int,
    val writtenCount: Int,
    val errors: List<ImportRowError>,
)

@Singleton
class ImportRepository @Inject constructor(...) {
    /** 解析 CSV 文本（不写库）；进度回调按行回报。（52 §3.2） */
    suspend fun parseCsv(
        text: String,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): CsvImportResult

    /** 把已解析成功的行写入当前课表；没有课表时先新建一张。（52 §3.2 第 8 步） */
    suspend fun writeParsed(result: CsvImportResult): Outcome<Int>
}
```

**教务导入字段映射四步**（52 §2.3 / §4.11，页面成员按此组织状态机）：

| 步 | 动作 | 数据形态 |
|---|---|---|
| 1 取验证码 | 进入教务展开区时自动取一张 | `Captcha(imageBytes)` |
| 2 登录 | 学号 + 密码 + 验证码 → 会话句柄 | `EduCredential`，**密码只在内存** |
| 3 拉学期 + 拉课 | 拉学期列表 → 选学期 → 拉课表；**只进内存，不写库** | `List<EduCourseRaw>`（周次为集合，非位掩码） |
| 4 预览 + 确认写入 | 先预览分类（新课/已存在/冲突），用户点「确认导入」才写库 | `EduPreview(new, existing, conflicts)` |

**判重键**（52 §4.10）：`课程名 | 星期 | 起始节次 | 结束节次 | 周次位掩码`（地点与教师**不进**键）。
**CSV 导入不判重**（52 §10 第 2 条：同一份文件导两次，课程翻倍）。

---

## 5. eng-a-core 需要补的两处（本成员无权碰）

| # | 位置 | 需要做什么 | 依据 |
|---|---|---|---|
| 1 | `res/drawable/ic_stat_reminder.xml` | 放一个单色时钟图标（24×24，纯白填充） | 50 §4.4、50 源码依据第 67 条 |
| 2 | `App.kt` | 接 `HiltWorkerFactory`（`Configuration.Provider`）并调 `MaintenanceScheduler.schedule(this)` | 51 §2.2「排期时机：应用每次启动时排一次」、Hilt Work 接线要求 |

---

## 6. 本成员对 domain 的承诺（页面成员可直接用）

以下**已在 `domain/` 落地并通过 190 条断言**（无 Android 依赖，可被任何层调用）：

| 能力 | 文件 | 关键入口 |
|---|---|---|
| 时间格式解析/格式化 | `domain/time/TimeFormats.kt` | `parseDate` / `parseTime`（含带 `T` 容错）/ `formatTime` |
| 周次锚点与第几周 | `domain/time/WeekMath.kt` | `anchorOf` / `weekIndexOf` / `daysOfWeek` |
| 周次位掩码全部运算 | `domain/week/WeekBits.kt` | `contains` / `and` / `clipTo` / `compactText` / `parityLabel` / `parse` |
| 课程冲突检测 | `domain/course/ConflictDetector.kt` | `findFirst(existing, candidate)` |
| 每节起止时刻换算 | `domain/timetable/TimetableTimes.kt` | `resolve` / `startOf` / `summaryText` |
| 计划重复规则展开 | `domain/plan/RecurrenceExpander.kt` | `expand(rule, from, to, overrides)` |
| 统计卡六项聚合 | `domain/stats/StatsCalculator.kt` | `compute(input, period, today)` |
| 工程进度 | `domain/project/ProjectProgress.kt` | `ProjectProgress.compute(input)` |
| 提醒时刻与渠道 | `domain/reminder/ReminderTime.kt` | `ReminderFireTime.compute` / `ReminderChannels.pick` |
