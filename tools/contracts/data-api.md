# 数据层接口契约（data-api）

> 归属：**eng-a-core**（data / core / di/DataModule / ui/startup / res）
> 生成时间：2026-12-14 09:50 ｜ 版本：v1（对齐 03_数据模型.md）
> 消费者：eng-b（domain）、eng-d1/d2、eng-e、eng-f、eng-g、eng-h
> **这是全工程数据层接口的唯一来源。** 需要新增字段或方法时找 eng-a-core，不要在页面里自己造。

## 0. 三条先读

1. **实体字段一律原始类型**（`Long` / `Int` / `String` / `Boolean` 及其可空版），**不用类型转换器**。03 §5.6 明令：给恒等映射注册转换器会被判重复转换而编译失败；把实体字段改成转换器类型会让列类型从 INTEGER 变 TEXT、索引与迁移全失效。
2. **枚举一律存英文常量字符串**，不存序号。字面量见各实体配套的 `object`（如 `RemindMode.NONE`）。
3. **`0` 一律表示「没给 / 不指定」**，不用 `-1` 或 `null` 表达同一含义（02 §3.1）。

---

## 1. 数据库总览

| 项 | 值 | 取法 |
|---|---|---|
| 库名 | `workspace.db` | `AppDatabase.DB_NAME` |
| schema 版本 | **8** | `AppDatabase.DB_VERSION`（转发 `AppInfo.DB_VERSION`，全项目只有 `AppInfo` 一处写 8） |
| 表数 | **14** | `AppDatabase.TABLE_COUNT` |
| DAO 访问器 | **10** | `AppDatabase.DAO_ACCESSOR_COUNT` |
| 迁移链 | 1→2 … 7→8，**7 段** | `Migrations.ALL` |
| 外键 | 每次打开库 `PRAGMA foreign_keys = ON` | `AppDatabase.Callback` |
| 是否加密 | 否（明文 SQLite） | — |

`AppInfo`（`core/AppInfo.kt`）还提供：`VERSION_NAME`（`0.0.1-alpha`）、`VERSION_DISPLAY`（`v0.0.1-alpha`）、`VERSION_FULL`（`261214_v0.0.1_alpha`）、`BUILD_STAGE`、`BUILD_NO`、`BUILD_TIME`、`GIT_HASH`、`APP_NAME`。**页面不得自己写字面量版本号。**

---

## 2. 14 个 Entity（逐表字段）

> 包：`com.workspace.timetable.data.db.entity`
> 所有 `id` 主键均为 `Long = 0L`（自增，0 表示新建）；表中标注「可空」的字段类型带 `?`。

### 2.1 `TimetableEntity` → `timetable`（7 字段）
| 字段 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `id` | `Long` | `0L` | 主键 |
| `name` | `String` | 必填 | 最长 24 |
| `isDefault` | `Boolean` | `false` | 全局只应一张为 true |
| `periodCount` | `Int` | `13` | 1~30，编辑页上限 20 |
| `periodDurationMin` | `Int` | `45` | 30~90，步长 5 |
| `breakMin` | `Int` | `5` | 0~120 |
| `createdAt` | `Long` | 必填 | epoch 毫秒 |

常量：`MAX_NAME_LENGTH=24`、`MAX_PERIOD_COUNT=30`、`MAX_EDITABLE_PERIOD_COUNT=20`、`MAX_TIMETABLE_COUNT=20`。

### 2.2 `ScheduleEntity` → `schedule`（6 字段）
| 字段 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `id` | `Long` | `0L` | 主键 |
| `name` | `String` | 必填 | 最长 24 |
| `timetableId` | `Long` | 必填 | 外键→timetable，级联删 |
| `semesterWeeks` | `Int` | `19` | 1~30 |
| `weekStartDay` | `Int` | `1` | **1=周一 … 7=周日**（03 §10.6 第 73 条：注释里写周日的那句是错的） |
| `createdAt` | `Long` | 必填 | epoch 毫秒 |

### 2.3 `CourseEntity` → `course`（18 字段）
| 字段 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `id` | `Long` | `0L` | 主键 |
| `scheduleId` | `Long` | 必填 | 外键→schedule，级联删 |
| `name` | `String` | 必填 | 最长 16 |
| `location` | `String?` | `null` | 最长 20，空串写 null |
| `teacher` | `String?` | `null` | 最长 12 |
| `dayOfWeek` | `Int` | 必填 | 1=周一…7=周日，恒 ISO |
| `startPeriod` | `Int` | 必填 | 1 起 |
| `endPeriod` | `Int` | 必填 | ≥ startPeriod |
| `weekBits` | `Int` | 必填 | 位掩码，第 N 周=第 N−1 位；19 周全选 `0x7FFFF` |
| `colorKey` | `String` | `"blue"` | 七色之一 |
| `note` | `String?` | `null` | 最长 200 |
| `remindMode` | `String` | `"NONE"` | 见 `RemindMode` |
| `remindAheadMin` | `Int` | `0` | 0/5/10/15/30/60/1440 |
| `noRingAfterStart` | `Boolean` | `false` | **历史列**，仅供 6→7 迁移读；新写入写 `afterStartPolicy` |
| `remindVibrate` | `Boolean` | `true` | 渠道开关 |
| `remindRing` | `Boolean` | `true` | 渠道开关 |
| `afterStartPolicy` | `String` | `"VIBRATE_ONLY"` | 见 `AfterStartPolicy` |
| `deletedAt` | `Long?` | `null` | 软删；非空不参与渲染与计数 |

枚举 `object`：`RemindMode`（`NONE`/`AT_START`/`AHEAD`/`CUSTOM`）、`AfterStartPolicy`（`CONTINUE`/`VIBRATE_ONLY`/`SILENT`）。
常量：`MAX_NAME_LENGTH=16`、`MAX_LOCATION_LENGTH=20`、`MAX_TEACHER_LENGTH=12`、`MAX_NOTE_LENGTH=200`、`SOFT_DELETE_GRACE_MS=60_000L`、`MAX_COURSE_COUNT_PER_SCHEDULE=500`。

### 2.4 `PlanRuleEntity` → `plan_rule`（25 字段）
| 字段 | 类型 | 默认 |
|---|---|---|
| `id` | `Long` | `0L` |
| `title` | `String` | 必填（最长 24） |
| `freq` | `String` | `"DAILY"` |
| `interval` | `Int` | `1` |
| `byDay` | `String` | `""`（英文逗号分隔，1~7 升序） |
| `monthDay` | `Int?` | `null`（1~31） |
| `yearMonth` | `Int?` | `null`（1~12，仅 YEARLY） |
| `startDate` | `String` | 必填（`yyyy-MM-dd`） |
| `endDate` | `String?` | `null` |
| `startTime` | `String` | 必填（`HH:mm`） |
| `durationMin` | `Int` | `60` |
| `colorKey` | `String` | `"blue"` |
| `missingDayPolicy` | `String` | `"SKIP"` |
| `remindAheadMin` | `Int` | `10`（`-1` 表示不提醒） |
| `remindEnabled` | `Boolean` | `true` |
| `noRingAfterStart` | `Boolean` | `false`（历史列） |
| `remindVibrate` | `Boolean` | `true` |
| `remindRing` | `Boolean` | `true` |
| `afterStartPolicy` | `String` | `"VIBRATE_ONLY"` |
| `location` | `String?` | `null`（最长 20） |
| `note` | `String?` | `null`（最长 200） |
| `seriesKey` | `String?` | `null` |
| `previousEndDate` | `String?` | `null` |
| `generation` | `Int` | `1` |
| `createdAt` | `Long` | 必填 |

枚举 `object`：`Frequency`（`NONE`/`DAILY`/`WEEKLY`/`MONTHLY`/`YEARLY`）、`MissingDayPolicy`（`LAST_DAY`/`SKIP`）。
常量：`REMIND_AHEAD_NONE=-1`、`MAX_EXPAND_COUNT=400`、`MAX_SCAN_DAYS_DAILY=4000`、`MAX_SCAN_MONTHS_MONTHLY=600`、`MAX_SCAN_YEARS_YEARLY=300`。

### 2.5 `PlanInstanceEntity` → `plan_instance`（8 字段）
`id: Long=0`、`ruleId: Long`（外键→plan_rule 级联）、`occurrenceDate: String`、`occurrenceIndex: Int=0`、`overrideTitle: String?=null`、`overrideStart: String?=null`、`overrideEnd: String?=null`、`status: String="NORMAL"`。
枚举 `PlanInstanceStatus`：`NORMAL`/`SKIPPED`/`RESCHEDULED`/`TRUNCATED`/`RESET`/`FIRED`。

### 2.6 `ProjectEntity` → `project`（8 字段）
`id: Long=0`、`name: String`、`deadline: String?=null`、`manualProgress: Int?=null`（0~100）、`autoProgressFromItems: Boolean=true`、`archivedAt: Long?=null`、`createdAt: Long`、`colorKey: String="slate"`。
**`colorKey` 是全库唯一一处库级 `DEFAULT 'slate'`，实体默认值也是 slate，两处必须一致。**
常量：`DEFAULT_COLOR_KEY="slate"`、`NEW_PROJECT_COLOR_KEYS`（七色，不含 slate）。

### 2.7 `DeliverableEntity` → `deliverable`（8 字段）
`id: Long=0`、`ownerType: String`、`ownerId: Long`、`title: String`（最长 40）、`kind: String?=null`、`done: Boolean=false`、`doneAt: Long?=null`、`createdAt: Long`。
枚举 `object`：`DeliverableOwnerType`（`plan`/`project`/`todo`，**小写**）、`DeliverableKind`（`START`/`END`，**大写**）。
**无外键**：删归属行不会级联，必须显式清理。

### 2.8 `TodoEntity` → `todo`（19 字段）
| 字段 | 类型 | 默认 |
|---|---|---|
| `id` | `Long` | `0L` |
| `title` | `String` | 必填（最长 60） |
| `note` | `String?` | `null`（最长 500） |
| `ownerDate` | `String` | 必填（`yyyy-MM-dd`） |
| `startAt` | `String?` | `null`（`HH:mm`；null 则不产生提醒） |
| `endAt` | `String?` | `null` |
| `done` | `Boolean` | `false` |
| `doneAt` | `Long?` | `null` |
| `place` | `String?` | `null`（最长 40） |
| `projectId` | `Long?` | `null`（外键→project，**删父置空**） |
| `planRuleId` | `Long?` | `null`（**无外键**） |
| `remindMode` | `String` | `"NONE"` |
| `remindAheadMin` | `Int` | `0` |
| `remindVibrate` | `Boolean` | `true` |
| `remindRing` | `Boolean` | `true` |
| `afterStartPolicy` | `String` | `"VIBRATE_ONLY"` |
| `deletedAt` | `Long?` | `null` |
| `sortIndex` | `Int` | `0` |
| `createdAt` | `Long` | 必填 |

方法：`fun remindActive(): Boolean`。
**`projectId` 与 `planRuleId` 至多一个非空。**

### 2.9 `ProjectItemEntity` → `project_item`（4 字段，**三列复合主键**）
`projectId: Long`、`itemType: String`、`itemId: Long`、`createdAt: Long`。
`@Entity(primaryKeys = ["projectId","itemType","itemId"])` —— **不得改成自增单主键**（03 §10.1 第 3 条）。
枚举 `ProjectItemType`：`todo`/`plan`/`deliverable`（小写）。

### 2.10 `SettingEntity` → `setting`（3 字段，文本主键）
`key: String`（主键）、`value: String`、`updatedAt: Long`。
键常量全部在 **`SettingKeys`**（`data/db/entity/SettingKeys.kt`），见第 4 节。

### 2.11 `ReminderRegistryEntity` → `reminder_registry`（15 字段）
`id: Long=0`、`targetType: String`、`targetId: Long`、`fireAt: Long`、`wakeGroupKey: Long`、`title: String`、`body: String`、`channel: String`、`routeUri: String`、`alarmRequestCode: Int`、`firedAt: Long?=null`、`occurrenceAt: Long=0`、`vibrate: Boolean=true`、`ring: Boolean=true`、`afterStartPolicy: String="CONTINUE"`。
枚举 `object`：`ReminderTargetType`（`COURSE`/`PLAN`/`TODO`）、`ReminderChannel`（`course`/`todo`）。
常量/工具：`ROLLING_WINDOW_DAYS=30`、`FIRED_RETENTION_MS=24h`、`fun wakeGroupKeyOf(fireAt: Long): Long`。

### 2.12 `HolidayEntity` → `holiday`（5 字段）
`id: Long=0`、`timetableId: Long`（外键→timetable 级联）、`date: String`、`name: String`（最长 20）、`createdAt: Long`。
唯一索引 `(timetableId, date)`。常量 `MAX_COUNT_PER_TIMETABLE=30`。

### 2.13 `PeriodEntity` → `period`（5 字段）
`id: Long=0`、`timetableId: Long`（外键→timetable 级联）、`indexNum: Int`（1~30）、`startTime: String`、`endTime: String`。
唯一索引 `(timetableId, indexNum)`。
常量：`DEFAULT_FIRST_PERIOD_START="08:00"`、`DEFAULT_PERIOD_DURATION_MIN=45`、`DEFAULT_BREAK_MIN=10`（**注意：这是「重建默认时间表」生成节次时的间隔，与 `timetable.breakMin` 默认 5 是两件事，03 §10.6 第 74 条**）。

### 2.14 `CourseExceptionEntity` → `course_exception`（7 字段）
`id: Long=0`、`courseId: Long`（外键→course 级联）、`weekIndex: Int`、`dayOfWeek: Int`、`startPeriod: Int`、`endPeriod: Int`、`skipped: Boolean=false`。
唯一索引 `(courseId, weekIndex)`。
**叠加语义（渲染与提醒都必须遵守）**：有该周例外→用例外的星期与节次；`skipped=true`→这一周整块不出现；无例外→用主表。

---

## 3. 10 个 DAO 全部方法签名

> 包：`com.workspace.timetable.data.db.dao` ｜ 注入：`@Inject constructor` 由 Hilt 从 `AppDatabase` 取
> 约定：`Flow<T>` = 实时订阅；`suspend` = 一次性/写操作

### 3.1 `TimetableDao`（时间表 / 课表 / 课程）
```kotlin
// 时间表
fun observeTimetables(): Flow<List<TimetableEntity>>                    // createdAt ASC
fun observeTimetable(id: Long): Flow<TimetableEntity?>
suspend fun getTimetable(id: Long): TimetableEntity?
suspend fun countTimetables(): Int
suspend fun upsertTimetable(timetable: TimetableEntity): Long           // @Upsert，禁 REPLACE
suspend fun deleteTimetable(id: Long)                                   // 级联 period/holiday/schedule
suspend fun getAllTimetablesSnapshot(): List<TimetableEntity>           // 备份，无条数限制
suspend fun clearOtherDefaults(keepId: Long)
suspend fun markDefault(id: Long)

// 课表
fun observeSchedules(): Flow<List<ScheduleEntity>>                      // createdAt ASC
suspend fun getSchedule(id: Long): ScheduleEntity?
suspend fun getSchedulesByTimetable(timetableId: Long): List<ScheduleEntity>
suspend fun upsertSchedule(schedule: ScheduleEntity): Long
suspend fun deleteSchedule(id: Long)                                    // 级联 course/exception
suspend fun deleteSchedulesByTimetable(timetableId: Long)
suspend fun updateScheduleTimetable(scheduleId: Long, timetableId: Long) // 删时间表前的改引用
suspend fun updateSemesterWeeks(id: Long, semesterWeeks: Int)
suspend fun getAllSchedulesSnapshot(): List<ScheduleEntity>
suspend fun earliestScheduleCreatedAt(): Long?                          // 「自开始使用」起点候选

// 课程
fun observeCourses(scheduleId: Long): Flow<List<CourseEntity>>          // 软删为空，dayOfWeek ASC, startPeriod ASC
suspend fun getCourse(id: Long): CourseEntity?                          // 含软删行，调用方自判 deletedAt
suspend fun getCourses(scheduleId: Long): List<CourseEntity>            // 软删为空
suspend fun getCoursesIncludingDeleted(scheduleId: Long): List<CourseEntity>
suspend fun upsertCourse(course: CourseEntity): Long
suspend fun upsertCourses(courses: List<CourseEntity>)
suspend fun softDeleteCourse(id: Long, deletedAt: Long)
suspend fun restoreCourse(id: Long)
suspend fun deleteCourse(id: Long)                                      // 物理删，级联例外
suspend fun purgeSoftDeletedCourses(before: Long): Int                  // 宽限必须 ≥60s
suspend fun deleteCoursesBySchedule(scheduleId: Long)
suspend fun countCoursesIncludingDeleted(scheduleId: Long): Int         // 含软删，仅供一致性检查
suspend fun countCourses(scheduleId: Long): Int                         // 渲染/清单口径
suspend fun getAllCoursesSnapshot(): List<CourseEntity>                 // 备份，含软删
suspend fun deleteAllCourses()

// 组合事务
suspend fun restoreTimetableSection(timetables: List<TimetableEntity>, schedules: List<ScheduleEntity>, courses: List<CourseEntity>)  // @Transaction
suspend fun upsertTimetables(timetables: List<TimetableEntity>)
suspend fun upsertSchedules(schedules: List<ScheduleEntity>)
suspend fun deleteAllSchedules()
suspend fun deleteAllTimetables()
```

### 3.2 `PlanDao`（重复规则 / 单次例外）
```kotlin
fun observeRules(): Flow<List<PlanRuleEntity>>                          // createdAt ASC
fun observeRule(id: Long): Flow<PlanRuleEntity?>
suspend fun getRule(id: Long): PlanRuleEntity?
suspend fun getAllRules(): List<PlanRuleEntity>                         // 备份/统计，**不得过滤已结束**
suspend fun upsertRule(rule: PlanRuleEntity): Long
suspend fun deleteRule(id: Long)                                        // 级联例外；删前先快照
suspend fun deleteAllRules()

suspend fun getInstances(ruleId: Long): List<PlanInstanceEntity>
suspend fun getInstance(ruleId: Long, occurrenceDate: String): PlanInstanceEntity?
fun observeInstances(ruleId: Long): Flow<List<PlanInstanceEntity>>      // occurrenceDate ASC
suspend fun upsertInstance(instance: PlanInstanceEntity): Long
suspend fun upsertInstances(instances: List<PlanInstanceEntity>)
suspend fun deleteInstancesOfRule(ruleId: Long)
suspend fun getAllInstances(): List<PlanInstanceEntity>
suspend fun deleteInstancesFrom(ruleId: Long, fromDate: String)
suspend fun deleteAllInstances()

// 组合事务
suspend fun splitSeries(truncatedOldRule: PlanRuleEntity, newRule: PlanRuleEntity, splitDate: String): Long  // @Transaction
suspend fun restorePlanSection(rules: List<PlanRuleEntity>, instances: List<PlanInstanceEntity>)
suspend fun upsertRules(rules: List<PlanRuleEntity>)
suspend fun restoreDeletedPlan(rule: PlanRuleEntity, instances: List<PlanInstanceEntity>)  // 撤销删除
suspend fun overwriteAllInstances(rule: PlanRuleEntity): Long           // 「全部实例」重写
```

### 3.3 `ProjectDao`（工程 / 工程关联 / 进度）
```kotlin
fun observeActiveProjects(): Flow<List<ProjectEntity>>                  // archivedAt IS NULL, createdAt DESC
fun observeAllProjects(): Flow<List<ProjectEntity>>                     // createdAt DESC
suspend fun getProject(id: Long): ProjectEntity?
suspend fun getAllProjects(): List<ProjectEntity>
suspend fun upsertProject(project: ProjectEntity): Long
suspend fun upsertProjects(projects: List<ProjectEntity>)
suspend fun deleteProject(id: Long)                                     // 级联关联；todo.projectId 置空
suspend fun deleteAllProjects()
suspend fun countByName(name: String, excludeId: Long = 0L): Int        // 同名判重
suspend fun updateManualProgress(id: Long, manualProgress: Int?)
suspend fun updateAutoProgress(id: Long, auto: Boolean)
suspend fun setAutoProgressForAll(auto: Boolean)                        // @Transaction，调用前须确认工程数

suspend fun getItems(projectId: Long): List<ProjectItemEntity>
fun observeItems(projectId: Long): Flow<List<ProjectItemEntity>>
suspend fun getProjectsReferencing(itemType: String, itemId: Long): List<ProjectItemEntity>
suspend fun upsertItem(item: ProjectItemEntity)                         // 三元组幂等
suspend fun upsertItems(items: List<ProjectItemEntity>)
suspend fun deleteItem(projectId: Long, itemType: String, itemId: Long)
suspend fun deleteItemsOfProject(projectId: Long)
suspend fun getAllItems(): List<ProjectItemEntity>
suspend fun deleteAllItems()

// 进度
suspend fun countDoneTodos(projectId: Long): Int                        // 分子
suspend fun countActiveTodos(projectId: Long): Int                      // 分母之一
suspend fun countLinkedPlans(projectId: Long): Int                      // 分母之二
suspend fun getProgress(projectId: Long): ProjectProgress               // @Transaction
suspend fun restoreProjectSection(projects: List<ProjectEntity>, items: List<ProjectItemEntity>)
```

### 3.4 `TodoDao`
```kotlin
fun observeDayList(date: String): Flow<List<TodoListRow>>              // 9 列投影！done ASC, sortIndex ASC, createdAt ASC
fun observeOverdueCount(today: String): Flow<Int>                      // 未完成 + 未软删 + ownerDate <= today
fun observeDoneCount(date: String): Flow<Int>
fun observeDayCount(date: String): Flow<Int>
suspend fun getDayTodos(date: String): List<TodoEntity>
suspend fun getDayUndoneTodos(date: String): List<TodoEntity>          // 议程区用；已完成不得进议程
suspend fun getTodo(id: Long): TodoEntity?
suspend fun getTodosByProject(projectId: Long): List<TodoEntity>
suspend fun getTodosByPlanRule(planRuleId: Long): List<TodoEntity>

suspend fun upsertTodo(todo: TodoEntity): Long
suspend fun upsertTodos(todos: List<TodoEntity>)
suspend fun updateProjectId(id: Long, projectId: Long?)
suspend fun updatePlanRuleId(id: Long, planRuleId: Long?)
suspend fun updateDone(id: Long, done: Boolean, doneAt: Long?)
suspend fun updateOwnerDate(id: Long, date: String)
suspend fun softDeleteTodo(id: Long, deletedAt: Long)
suspend fun restoreTodo(id: Long)
suspend fun deleteTodo(id: Long)

suspend fun purgeSoftDeletedTodos(before: Long): Int
suspend fun getSoftDeletedTodos(): List<TodoEntity>
suspend fun getAllTodos(): List<TodoEntity>                            // 备份，含软删
suspend fun countDoneTodos(): Int
suspend fun purgeAllDoneTodos(): Int                                   // 不区分软删
suspend fun earliestCreatedAt(): Long?
suspend fun deleteAllTodos()
suspend fun restoreTodoSection(todos: List<TodoEntity>)                 // @Transaction，不动 project/deliverable
```

### 3.5 `DeliverableDao`
```kotlin
fun observeByOwner(ownerType: String, ownerId: Long): Flow<List<DeliverableEntity>>  // createdAt ASC
suspend fun getByOwner(ownerType: String, ownerId: Long): List<DeliverableEntity>
suspend fun getByOwnerType(ownerType: String): List<DeliverableEntity>
suspend fun getById(id: Long): DeliverableEntity?
suspend fun getAll(): List<DeliverableEntity>
suspend fun countByOwner(ownerType: String): List<OwnerCount>           // 分组计数，页面不得逐行查
suspend fun upsert(deliverable: DeliverableEntity): Long
suspend fun upsertAll(deliverables: List<DeliverableEntity>)
suspend fun updateDone(id: Long, done: Boolean, doneAt: Long?)
suspend fun deleteById(id: Long)
suspend fun deleteByOwner(ownerType: String, ownerId: Long)
suspend fun deleteAll()
suspend fun earliestCreatedAt(): Long?
```

### 3.6 `SettingDao`（**一般不要直接用，用 SettingsStore**）
```kotlin
suspend fun getValue(key: String): String?
fun observeValue(key: String): Flow<String?>
fun observeByPrefix(prefix: String): Flow<List<SettingEntity>>
suspend fun getByPrefix(prefix: String): List<SettingEntity>
suspend fun getAll(): List<SettingEntity>
fun observeAll(): Flow<List<SettingEntity>>
suspend fun put(entity: SettingEntity)                                  // @Upsert = INSERT OR REPLACE
suspend fun putAndVerify(key: String, value: String, now: Long): Boolean // 写后 SELECT 核对
suspend fun putIfChanged(key: String, value: String, now: Long): Boolean // 先比较后写
suspend fun delete(key: String)
suspend fun deleteByPrefix(prefix: String)
suspend fun deleteAll()
suspend fun putAll(entities: List<SettingEntity>)
```

### 3.7 `ReminderRegistryDao`
```kotlin
suspend fun getByTarget(targetType: String, targetId: Long): List<ReminderRegistryEntity>
suspend fun getInRange(from: Long, to: Long): List<ReminderRegistryEntity>   // fireAt ASC
suspend fun getByWakeGroup(wakeGroupKey: Long): List<ReminderRegistryEntity>
suspend fun getAll(): List<ReminderRegistryEntity>                      // fireAt ASC
suspend fun getById(id: Long): ReminderRegistryEntity?
suspend fun upsert(entity: ReminderRegistryEntity): Long
suspend fun upsertAll(entities: List<ReminderRegistryEntity>)
suspend fun deleteById(id: Long)
suspend fun deleteByTarget(targetType: String, targetId: Long)          // 重排：成组删旧
suspend fun deleteAll()                                                 // 先取消系统闹钟再调
suspend fun markFired(id: Long, firedAt: Long)
suspend fun purgeFiredBefore(before: Long): Int
suspend fun countPending(): Int                                         // 「已注册 N 条」唯一口径
suspend fun countAll(): Int                                             // 仅内部检查，不得用于显示
```

### 3.8 `HolidayDao`
```kotlin
fun observeHolidays(timetableId: Long): Flow<List<HolidayEntity>>        // date ASC（字典序即时间序）
suspend fun getHolidays(timetableId: Long): List<HolidayEntity>
suspend fun getByDate(timetableId: Long, date: String): HolidayEntity?
suspend fun countHolidays(timetableId: Long): Int
suspend fun getDates(timetableId: Long): List<String>
fun observeDates(timetableId: Long): Flow<List<String>>
suspend fun upsert(holiday: HolidayEntity): Long
suspend fun upsertAll(holidays: List<HolidayEntity>)
suspend fun deleteById(id: Long)
suspend fun deleteByTimetable(timetableId: Long)
suspend fun getAllSnapshot(): List<HolidayEntity>
suspend fun deleteAll()
```

### 3.9 `PeriodDao`
```kotlin
fun observePeriods(timetableId: Long): Flow<List<PeriodEntity>>          // indexNum ASC
suspend fun getPeriods(timetableId: Long): List<PeriodEntity>
suspend fun getPeriod(timetableId: Long, indexNum: Int): PeriodEntity?
suspend fun upsertAll(periods: List<PeriodEntity>)
suspend fun deleteByTimetable(timetableId: Long)
suspend fun getAllSnapshot(): List<PeriodEntity>
suspend fun deleteAll()
```

### 3.10 `CourseExceptionDao`
```kotlin
fun observeBySchedule(scheduleId: Long): Flow<List<CourseExceptionEntity>>  // 联接 course，courseId ASC, weekIndex ASC
suspend fun getBySchedule(scheduleId: Long): List<CourseExceptionEntity>
suspend fun getException(courseId: Long, weekIndex: Int): CourseExceptionEntity?
suspend fun getByCourse(courseId: Long): List<CourseExceptionEntity>
suspend fun upsert(exception: CourseExceptionEntity): Long
suspend fun upsertAll(exceptions: List<CourseExceptionEntity>)
suspend fun deleteByCourse(courseId: Long)
suspend fun deleteException(courseId: Long, weekIndex: Int)
suspend fun deleteBySchedule(scheduleId: Long)
suspend fun getAllSnapshot(): List<CourseExceptionEntity>
suspend fun deleteAll()
```

### 3.11 三个投影模型
> 包：`com.workspace.timetable.data.db.model`

```kotlin
data class TodoListRow(id: Long, title: String, note: String?, ownerDate: String,
                       startAt: String?, endAt: String?, done: Boolean, doneAt: Long?, sortIndex: Int)  // 9 列

data class OwnerCount(ownerId: Long, count: Int)

data class ProjectProgress(doneCount: Int, totalCount: Int) {
    val isEmpty: Boolean          // totalCount == 0
    val percent: Int?             // 空工程返回 null → 页面显示破折号，不是 0%
}
```

---

## 4. `SettingsStore`（设置的唯一读写入口）

> 位置：`data/settings/SettingsStore.kt` ｜ `@Singleton`，`@Inject constructor(settingDao: SettingDao)`
> **页面请一律用它，不要直接注入 `SettingDao`。**

### 4.1 读写方法
```kotlin
// 读
suspend fun getString(key: String): String?
suspend fun getString(key: String, def: String): String
suspend fun getBoolean(key: String, def: Boolean = false): Boolean
suspend fun getInt(key: String, def: Int): Int
suspend fun getFloat(key: String, def: Float): Float
fun observeString(key: String): Flow<String?>
fun observeBoolean(key: String, def: Boolean = false): Flow<Boolean>
fun observeInt(key: String, def: Int): Flow<Int>
fun observePrefix(prefix: String): Flow<Map<String, String>>
fun observeAll(): Flow<Map<String, String>>
suspend fun snapshotPrefix(prefix: String): Map<String, String>
suspend fun snapshotAll(): Map<String, String>

// 写（内部一律 INSERT OR REPLACE + 写后 SELECT 核对，**不用 UPDATE**）
suspend fun put(key: String, value: String): Boolean            // 会广播；返回核对是否成功
suspend fun putSilent(key: String, value: String): Boolean      // 滑块拖动用：只落库，不因值未变而跳过
suspend fun putIfChanged(key: String, value: String): Boolean   // 幂等：值相同则不写、不广播
suspend fun putBoolean(key: String, value: Boolean): Boolean
suspend fun putInt(key: String, value: Int): Boolean
suspend fun putFloat(key: String, value: Float): Boolean        // 保留两位
suspend fun remove(key: String)
suspend fun removePrefix(prefix: String)
suspend fun putAll(values: Map<String, String>)                 // 恢复备份用

// 便捷域
suspend fun currentTimetableId(): Long                          // 缺失返回 0
suspend fun setCurrentTimetableId(timetableId: Long): Boolean   // 存的是**时间表** id
suspend fun currentWeek(scheduleId: Long): Int                  // 缺失回落 1
suspend fun setCurrentWeek(scheduleId: Long, week: Int): Boolean // 当前周唯一写入口
suspend fun lastCourseColorKey(): String                        // 缺失回落 "blue"
suspend fun setLastCourseColorKey(colorKey: String)
```

### 4.2 写作答（关于「写后核对」的分工，回 eng-d2 的 B 问）
**`put` / `putSilent` / `putIfChanged` 内部已经做了 `INSERT OR REPLACE` + 立刻 `SELECT` 回读比对**，并返回 `Boolean` 告知核对结果。**页面不需要再自己「写后读回校验」**，那样是重复劳动且有竞态。
页面只需：`if (!store.put(key, value)) { 提示"设置未能保存，请重试" }`。

### 4.3 键常量（全部在 `SettingKeys`，**不要写字面量**）
```kotlin
// 应用级
APP_THEME_MODE, APP_VIBRATION, APP_CHECK_UPDATE, APP_FIRST_LAUNCH_DONE,
APP_CURRENT_TIMETABLE_ID, APP_PROFILE_NAME, APP_PROFILE_SIGNATURE, APP_PROFILE_AVATAR_URI,
APP_LAST_BACKUP_AT, APP_AUTO_BACKUP, APP_AUTO_BACKUP_FREQ, APP_BACKUP_BEFORE_RESTORE, APP_AUTO_BACKUP_ERROR

// 界面级
UI_NAV_TABS_COURSE, UI_NAV_TABS_PLAN, UI_NAV_TABS_TODO, UI_NAV_TABS_PROFILE,
UI_FONT_FOLLOW_SYSTEM, UI_SWITCH_ANIM, UI_WEEK_ANIM, UI_TIMELINE_TICK
fun uiSplitter(page: String, index: Int): String
fun uiProjectCollapse(projectId: Long, zone: String): String
fun uiCurrentWeek(scheduleId: Long): String

// 待办
TODO_DEFAULT_SORT, TODO_SHOW_DONE, TODO_AUTO_COLLAPSE, TODO_DEFAULT_TIMELINE_HOURS,
TODO_SHOW_NOW_LINE, TODO_SHOW_COURSE_BLOCK, TODO_SPLITTER_RATIO, TODO_SPLITTER_RATIO_B,
TODO_DEFAULT_REMIND_AHEAD, TODO_EVENT_MIN_HEIGHT

// 计划
PLAN_DEFAULT_DURATION, PLAN_DEFAULT_REMIND_AHEAD, PLAN_DEFAULT_REPEAT, PLAN_FALL_ON_SELECTED_DAY,
PLAN_OVERLAP_SIDE_BY_SIDE, PLAN_ALL_DAY_TOP, PLAN_SHOW_LOCATION, PLAN_DEFAULT_SORT,
PLAN_SHOW_PROGRESS, PLAN_AUTO_PROGRESS

// 提醒
REMINDER_MASTER, REMINDER_NO_RING_AFTER_START, REMINDER_SNOOZE_INTERVAL

// 课表级（**键里必须是时间表 id**，不是课表 id）
fun timetableStartDate(timetableId: Long): String
fun timetableWeekStartDay(timetableId: Long): String
fun timetableShowSaturday(timetableId: Long): String
fun timetableShowSunday(timetableId: Long): String
fun timetableShowNonCurrentWeek(timetableId: Long): String
fun timetableGridLine(timetableId: Long): String          // "0" 表示关，其余或缺省表示开
fun timetableWeekSwitchMode(timetableId: Long): String
fun timetableGestureAxes(timetableId: Long): String
fun timetableGridHeight(timetableId: Long): String
fun timetableGridRadius(timetableId: Long): String
fun timetableGridTextSize(timetableId: Long): String
fun timetableGridOpacity(timetableId: Long): String
fun timetableBgColorKey(timetableId: Long): String
fun timetableTextColorOption(timetableId: Long): String
fun timetableShowPeriodTime(timetableId: Long): String
fun timetableMoreOpen(timetableId: Long): String
fun timetableGridBottomSpacer(timetableId: Long): String
fun timetableFixedDuration(timetableId: Long): String
fun timetableHolidaysEvent(timetableId: Long): String     // 仅事件载荷
fun timetablePeriodsEvent(timetableId: Long): String      // 仅事件载荷

// 其它
COURSE_LAST_COLOR_KEY, DEFAULT_TEMP_P18, DEFAULT_TEMP_P19, DEFAULT_TEMP_P20

// 前缀（「恢复默认」按域统计）
PREFIX_APP / PREFIX_UI / PREFIX_TODO / PREFIX_PLAN / PREFIX_REMINDER
PREFIX_TIMETABLE / PREFIX_COURSE / PREFIX_DEFAULT_TEMP
```
出厂值见 `AppSeed.entries`（33 项），**「恢复默认设置」请复用它，不要另抄一份**。

---

## 5. 回 eng-d2-coursesec 的三个问题

**A. 能不能先写 `CourseSecRepo` + `FakeCourseSecRepo` 内存占位？**
**可以，字段名不会大改。** 但有三条约束：
1. 接口放 `ui/screens/course/` 内、标 `@Deprecated("假数据，接线时替换")` 或注释「假数据」即可。**不要在 `data/` 或 `domain/` 下建 Fake**——那两个包归我和 eng-b。
2. **字段名必须与上面第 2 节逐字一致**（`weekBits` 不是 `weeks`、`semesterWeeks` 不是 `totalWeeks`、`periodDurationMin` 不是 `duration`）。这是硬约束，改名会导致接线时大面积返工。
3. 接线时你不用改我的层：真实实现由 eng-b 的 `TimetableRepository` 提供，你只要把 `FakeCourseSecRepo` 换成它。

**B. 「写后读回校验」谁做？**
**`SettingsStore` 内部已做**（`INSERT OR REPLACE` + 立刻 `SELECT` 比对，返回 `Boolean`）。**你不需要再自己读回校验。** 只要 `if (!store.put(k, v)) 提示失败` 即可。README 里写「改设置一律 INSERT OR REPLACE 并紧跟 SELECT 核对」这条要求，落点就是 `SettingsStore`。

**C. Repository 的准确签名 / 是否存在 `TimetableRepository` / `CourseRepository` / `HolidayRepository` / `EduRepository`？**
**不在我的交付范围**——Repository 归 **eng-b（domain）**。我这层只到 DAO。你要的那批方法（保存课程组、仅本周写 `course_exception`、冲突检测、自动建默认课表、删时间表改引用、重建默认时间表、复制时间表）**全都属于 `TimetableRepository`**，请找 eng-b 要签名。
我这边能直接支撑它们的原语都在 `TimetableDao` / `CourseExceptionDao` / `PeriodDao` 里（见第 3 节），具体对应关系：
- 保存课程组（多天多行 + 复用主键）→ `upsertCourses(...)` 传主键非 0 的行
- 取消勾选的天做软删 → `softDeleteCourse(id, deletedAt)`
- 仅本周 → `CourseExceptionDao.getException` 查主键 → `upsert(...)`
- 撤销拖拽 → `CourseExceptionDao.deleteException(courseId, weekIndex)`
- 自动建默认课表 → `TimetableDao.upsertTimetable` → `upsertSchedule` → `setCurrentTimetableId`
- 删时间表改引用 → `TimetableDao.updateScheduleTimetable` + `markDefault` + `deleteTimetable`（三步同事务，由 eng-b 用 `withTransaction` 包）
- 重建默认时间表 → `PeriodDao.deleteByTimetable` → `upsertAll(...)` → `TimetableDao.updateSemesterWeeks` 之外还要改 `periodCount`（用 `upsertTimetable` 整行写）
- 复制时间表 → `getTimetable` → `upsertTimetable(copy(id=0, name=" 副本"))` → `PeriodDao.getPeriods` → `upsertAll(id=0, timetableId=newId)`

---

## 5A. 「按日期取当天课程」契约（eng-f 与 eng-d1 的共同依赖）

> 提出方：eng-lead（10:1x）。消费者：**eng-f**（`TodoViewModel.getDayCourses`，当前返回空表）、**eng-d1**（`DaoCourseTableDataSource`）。实现方：**eng-b**（`TimetableRepository`）。我这层只提供数据原语。

### 5A.1 需要的接口（归 eng-b 的 `TimetableRepository`）

```kotlin
/**
 * 取指定日期当天的全部课程（已按「周次 + 单周例外 + 节假日」结算过）。
 *
 * 语义要点（缺一条就会出错）：
 * 1. **返回的是「那一天的课」**，不是「整个学期这门课的所有周」——必须先用
 *    `startDate` + `weekStartDay` 算出该日期落在第几周，再用 `weekBits` 做位判定。
 * 2. **必须叠加 `course_exception`**：该周有例外则用例外的 `dayOfWeek/startPeriod/endPeriod`，
 *    `skipped=true` 的整块剔除；无例外才用 `course` 主表字段。
 * 3. **必须排除软删课程**（`course.deletedAt IS NOT NULL`）。
 * 4. **必须跳过节假日**：该 `timetableId` 下 `holiday.date == 该日期` 时，当天不排课。
 * 5. 排序：`startPeriod ASC`，同节次按 `course.id ASC`（保证渲染稳定，不抖动）。
 */
suspend fun getDayCourses(date: String): List<DayCourse>

/**
 * 同上的订阅版（课表页与待办页都需要随数据变化刷新）。
 */
fun observeDayCourses(date: String): Flow<List<DayCourse>>
```

`DayCourse` 的最小字段集（**建议放 `domain/timetable/`，由 eng-b 定义**，此处只列语义）：
```kotlin
courseId: Long、name: String、location: String?、teacher: String?、
startPeriod: Int、endPeriod: Int、colorKey: String、
startTime: String、endTime: String      // 由 period 表 + timetable 配置算出的实际时刻（HH:mm）
```

### 5A.2 我这层能给的原语（**不需要新增 DAO 方法**，现有已够）

| 需要的数据 | 现有方法 |
|---|---|
| 某课表全部课程（软删已滤） | `TimetableDao.getCourses(scheduleId)` / `observeCourses(scheduleId)` |
| 含软删（调试/备份用） | `TimetableDao.getCoursesIncludingDeleted(scheduleId)` |
| 全部单周例外 | `CourseExceptionDao.getBySchedule(scheduleId)` / `observeBySchedule(scheduleId)` |
| 单条例外（写前查主键） | `CourseExceptionDao.getException(courseId, weekIndex)` |
| 节次时间 | `PeriodDao.getPeriods(timetableId)` / `observePeriods(timetableId)` |
| 节假日日期集 | `HolidayDao.getDates(timetableId)` / `observeDates(timetableId)` |
| 课表本身（学期周数、周起始日） | `TimetableDao.getSchedule(id)` → `semesterWeeks` / `weekStartDay` |
| 日期工具 | `DateTimeFormats.parseDateOrNull` / `plusDays` / `daysBetween` / `parseMinuteOfDayOrNull` / `formatMinuteOfDay` |

**「日期 → 第几周」的换算我校验过一处易错点**：`weekStartDay` 的 `1` 表示**周一**（03 §10.6 第 73 条明确纠正过注释里「1=周日」的错误）。`dayOfWeek` 也恒用 ISO 口径 1~7。两处必须同口径，否则整周错位一天。

### 5A.3 两侧的接入方式（给 eng-f / eng-d1）

- **eng-f**：`TodoViewModel.getDayCourses(date)` 目前返回空表是**占位**，接线时注入 `TimetableRepository` 调 `getDayCourses(date)`，不要在 UI 层自己算周次。
- **eng-d1**：`DaoCourseTableDataSource` 若已直接用 DAO，请在「周次 + 例外 + 节假日」三件事上**复用同一个 domain 函数**，不要各写一份——两份实现必然在某个边界（学期末多出一天、例外 skipped、节假日调休）上分叉。

### 5A.4 若 eng-b 认为需要我加 DAO 方法

报 eng-lead 转我，我**追加式**加（不改现有签名）。目前我判断**不需要**：上面 7 原语足以拼出 `getDayCourses`，且「周次判定」是纯逻辑，放 DAO 里会让 SQL 变复杂、难测。

---

## 6. core / 启动错误页 / 日志

### 6.1 `AppInfo`（`core/AppInfo.kt`）
见第 1 节。**全项目禁写版本字面量。**

### 6.2 统一错误模型（`core/result/Failure.kt`）
```kotlin
enum class FailureKind { MIGRATION_MISSING, SCHEMA_MISMATCH, DB_OPEN_FAILED, DATA_ERROR }

data class Failure(kind: FailureKind, summary: String, detail: String,
                   recoverableByRebuild: Boolean, cause: Throwable? = null) {
    companion object {
        fun migrationMissing(detail: String, cause: Throwable? = null): Failure
        fun schemaMismatch(detail: String, cause: Throwable? = null): Failure
        fun dbOpenFailed(detail: String, cause: Throwable? = null): Failure
        fun dataError(detail: String, cause: Throwable? = null): Failure
    }
}

sealed interface Outcome<out T> {
    data class Ok<T>(value: T) : Outcome<T>
    data class Err(failure: Failure) : Outcome<Nothing>
    val isOk: Boolean; fun valueOrNull(): T?; fun failureOrNull(): Failure?
}
inline fun <T> runCatchingFailure(onError: (Throwable) -> Failure, block: () -> T): Outcome<T>
inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R>
```

### 6.3 启动错误页（`ui/startup/`）
```kotlin
@Composable fun StartupErrorScreen(
    failure: Failure, onRebuild: () -> Unit, onCopyDiagnostics: () -> Unit,
    onRetry: (() -> Unit)? = null, rebuilt: Boolean = false,
    rebuildInProgress: Boolean = false, copyResult: String? = null)

@Composable fun RebuildConfirmDialog(onConfirm: () -> Unit, onDismiss: () -> Unit)
fun buildStartupDiagnostics(failure, versionFull, dbVersionText, buildTime): String
const val STARTUP_DIAGNOSTICS_CLIP_LABEL: String   // "诊断信息"

@Singleton class StartupStateHolder {
    enum class Phase { CHECKING, READY, FAILED, REBUILT }
    val phase: Phase; val failure: Failure?; val rebuildInProgress: Boolean; val copyResult: String?
    fun markReady(); fun markFailed(f); fun beginRebuild(); fun finishRebuild(); fun failRebuild(f)
    fun setCopyResult(t); fun currentFailure(): Failure?; fun diagnosticsText(): String
}
@Singleton class StartupCoordinator {
    fun onDatabaseReady(); fun onDatabaseFailed(f); fun onDatabaseException(t)
    fun phase(): Phase; fun classify(t: Throwable): Failure
}
```
**`StartupErrorScreen` 归我，页面成员不要另造错误页。**

### 6.4 日志（`core/log/AppLogger.kt`）
```kotlin
object AppLogger {
    fun d/i/w/e(context: Context?, message: String, throwable: Throwable? = null)
    fun stackTraceOf(throwable: Throwable): String
    fun listLogFiles(context: Context): List<File>       // 「导出日志」用，新→旧
    fun totalLogBytes(context: Context): Long            // 「占用空间」分项
    fun clearAll(context: Context): Boolean              // 「清除缓存」用
    const val LOG_DIR_NAME = "logs"; const val MAX_LOG_BYTES; const val MAX_LOG_FILES
}
fun installCrashHandler(context: Context)   // App.onCreate 已调用
```
日志落 `filesDir/logs/`，**不需要任何运行时权限**。

---

## 7. Hilt 注入清单（`di/DataModule.kt`）

已提供、可直接 `@Inject` 的：
```kotlin
AppDatabase            @Singleton
TimetableDao / PlanDao / ProjectDao / TodoDao / DeliverableDao
SettingDao / ReminderRegistryDao / HolidayDao / PeriodDao / CourseExceptionDao
SettingsStore          @Singleton
StartupStateHolder     @Singleton
StartupCoordinator     @Singleton
String                 // 数据库版本文案 "v8"（@Named 未加，如需区分请告知）
```
**`di/DomainModule.kt` 归 eng-b**，Repository 的 `@Provides`/`@Binds` 不在这里。

---

## 8. 迁移与兼容（给需要判断「库是否可用」的人）
- 迁移链 `Migrations.ALL` 共 7 段，**1→2 … 7→8 一条不缺**，已由 `AppDatabaseVersionTest` 钉住。
- **没有破坏性重建兜底**（`.fallbackToDestructiveMigration()` 未调用，03 §11.7 第 2 条禁止）。
- 迁移/校验失败时：**不崩进程**，由 `StartupCoordinator.classify(t)` 分类成 `Failure`，交 `StartupErrorScreen` 显示，「清空重建」只在 `MIGRATION_MISSING` / `SCHEMA_MISMATCH` 两类出现。
- 旧库不兼容：重建版本首次启动建新库、不读旧库文件（03 §11.4）。
- 备份 `schemaVersion` 是 **1**，**不是**数据库版本 8，两者不可混用（03 §11.5）。

### 8.1 已实测的 schema 证据（供验收核对）

`app/schemas/com.workspace.timetable.data.db.AppDatabase/8.json`（41070 B，KSP 导出）里：
- `timetable` / `schedule` / `course` / `plan_rule` / `plan_instance` / `project` / `deliverable` / `todo` / `project_item` / `setting` / `reminder_registry` / `holiday` / `period` / `course_exception` **14 张表全在**。
- **全库唯一一处 `DEFAULT` 子句**：`project` 表的 `` `colorKey` TEXT NOT NULL DEFAULT 'slate' `` —— 与 `ProjectEntity.DEFAULT_COLOR_KEY = "slate"` 一致，符合 03 §2.6「全库唯一一处显式 DEFAULT」。
- 其余列一律无 `DEFAULT`。特别核实过 `course_exception.skipped`：导出 schema 里是 `` `skipped` INTEGER NOT NULL ``，**不带 DEFAULT**（`false` 由应用层构造实体时给）。这一点与 `project.colorKey` 不同，是有意的：只有给「已存在的非空表加列」时才必须带库级默认值。

下面这段是 `project` 的实际建表 SQL（从 8.json 实读）：
```sql
CREATE TABLE IF NOT EXISTS `project` (
  `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
  `name` TEXT NOT NULL,
  `deadline` TEXT,
  `manualProgress` INTEGER,
  `autoProgressFromItems` INTEGER NOT NULL,
  `archivedAt` INTEGER,
  `createdAt` INTEGER NOT NULL,
  `colorKey` TEXT NOT NULL DEFAULT 'slate'
)
```

---

## 8A. 验证数据层时已踩过的六个坑（真机实操记录）

> 这一节不是设计，是**取证方法**。写下来的原因：错的方法会得到相反结论，而数据层的结论一旦错，会误导整个验收。

### 8A.1 查 Room 库必须五步，缺一步结果不可信

```powershell
$adb = "D:\D\app\Android\SDK\platform-tools\adb.exe"
$pkg = "com.workspace.timetable"
$db  = "/data/user/0/$pkg/databases/workspace.db"

# ① 必须 force-stop，让 WAL checkpoint 落盘
& $adb shell am force-stop $pkg
# ② 确认只剩单个 .db（无 -wal / -shm）
& $adb shell run-as $pkg ls -l /data/user/0/$pkg/databases/
# ③ 用【绝对路径】查询
& $adb shell "run-as $pkg sqlite3 $db 'select count(*) from course'"
# ④ 判断「首次启动行为」必须走干净安装（install -r 会保留旧数据目录）
& $adb uninstall $pkg ; & $adb install <apk>
# ⑤ 界面内容用 uiautomator dump 提，不要只看截图
& $adb shell uiautomator dump /sdcard/ui.xml ; & $adb shell cat /sdcard/ui.xml
```

**四个反例（全部实际踩过）**：

| 错误做法 | 得到的错误结论 |
|---|---|
| 不 `force-stop` 直查主库 | 读到 WAL 幻影：查到 `course=8`，实际 0 |
| 用相对路径 `databases/workspace.db` | 时而报 `unable to open database file`（`run-as` 的 cwd 解析不稳） |
| 忽略同目录的旧备份 `retestbak.db` | 张冠李戴，误报「13 张业务表全空」 |
| 用 `install -r` 判断首次启动 | 看到旧数据，误以为「界面用的是写死的示例数据」 |

### 8A.2 `pm clear` 不杀进程 —— 单例会持旧数据

`CourseTableDataSourceHolder` 是 `@Volatile` **进程内单例**：

```kotlin
object CourseTableDataSourceHolder {
    @Volatile private var instance: CourseTableDataSource? = null
    fun of(context: Context): CourseTableDataSource = instance ?: synchronized(this) { ... }
}
```

`adb shell pm clear <pkg>` **只清磁盘数据，不杀进程**。进程还活着 → 单例仍持旧数据源与旧内存态 → 界面继续显示旧数据。

**验证「空库行为」必须冷启动**：`am force-stop` → `pm clear` → `am start`。否则会得出「清库后仍有数据」的错误结论。

### 8A.3 测试 XML 会残留，别把上次的结果当本次

`app\build\test-results\testDebugUnitTest\TEST-*.xml` **失败时不会被删除**。若本次构建在 `compileDebugKotlin` 就失败（测试根本没跑），旧 XML 还在，会被误读成「本次跑了 N 个用例」。

**判据**：对比 XML 的 `time` 与 `mtime`，或干脆**跑测试前先删目录**：

```powershell
Remove-Item "app\build\test-results\testDebugUnitTest" -Recurse -Force -ErrorAction SilentlyContinue
```

### 8A.4 JUnit 5 单测需要 `junit-platform-launcher`（否则假性 `ClassNotFoundException`）

只加 `junit-jupiter` + `useJUnitPlatform()` **不够**。缺 `junit-platform-launcher` 时，Gradle 的 test worker 无法按类名装载测试类，报：

```
Caused by: java.lang.ClassNotFoundException: com.workspace.timetable.AppDatabaseVersionTest
```

**极具误导性**——类明明编译出来了、也确实在 `debugUnitTestRuntimeClasspath` 里，看起来像「类没编译」。实际是**缺装载器**。

修复（`app/build.gradle.kts`）：
```kotlin
testRuntimeOnly(libs.junit.platform.launcher)   // 版本须与 junit5 配套：5.10.x ↔ 1.10.x
```

### 8A.5 「界面有数据」不能证明 Data→UI 通，「空态正确」反而能

本次实测的正确判据顺序：

| 观察 | 能证明什么 |
|---|---|
| 界面显示 8 门课 | ❌ **什么都证明不了** —— 可能是旧库数据、可能是写死的示例、可能是单例缓存 |
| `uninstall` + 全新安装 → 显示「还没有课程」 | ✅ **证明 UI 真的在读库**（库空 → 界面空） |
| 库里 `setting=33` 行、其余 13 表 0 行 | ✅ 证明 schema 正确 + 种子写入正确 + `onCreate` 不预置课表（03 §11.7 第 18 条） |
| 手工往库插一门课 → 重启显示它 | ✅ **证明反向：有数据 → 显示数据**（与上一条合起来才闭环） |

**结论**：验证数据层要「空态 → 插数据 → 显示」三段，只看「界面好看」会被假数据骗过。

### 8A.6 构建日志里的错误会过期 —— 报错误前必须核对源文件 mtime

本工程多人并行改代码，**一条构建日志的有效期只有几十秒**。

实测事故（2026-12-14）：

```
11:46:35  :app:assembleDebug 报
            domain/repository/impl/ProjectRepositoryImpl.kt:20:1
            Class 'ProjectRepositoryImpl' is not abstract and does not implement
            abstract member 'deleteProject'.
          → 我据此认为 eng-b 漏了实现，准备上报

11:46:16  ProjectRepository.kt       mtime（接口先加 deleteProject）
11:47:24  ProjectRepositoryImpl.kt   mtime（实现晚 68 秒补上）
          → 实现文件的 mtime 晚于我那次构建 49 秒
          → 我拿的是「接口已加、实现未加」那 68 秒窗口里的过期结论
```

**若无 mtime 核对，就会去追一个已经不存在的 bug**，引发一轮无意义往返与互相怀疑。

固定动作：

```powershell
# 报错误给他人之前，先查该文件的 mtime 与构建日志的 mtime
Get-Item <报错文件> | Select-Object Name, LastWriteTime
# 源文件 mtime 晚于构建时刻 → 该错误可能已被修，必须复跑一次再报
```

`临时\检查\run-tests-ascii.ps1` 已内置此提示：构建完成后若发现扫描期间有 `.kt` 被改动，会打印

```
⚠ 本次构建期间有 N 个 .kt 被改动（mtime 晚于构建开始 HH:mm:ss）
   → 下面的结果可能已过期。若要下结论，请复跑一次；要报错误给他人，先核对该文件 mtime。
```

### 8A.7 六个坑的共同形状 —— 「残留物/滞后快照让本次结果不可信」

上面前六个坑其实是同一类问题的六个面孔：

| # | 残留物 | 造成的错误结论 |
|---|---|---|
| 1 | `install -r` 保留旧数据目录 | 「首次启动就有数据」 |
| 2 | `pm clear` 不杀进程，`@Volatile` 单例持旧数据 | 「清库后仍有数据」 |
| 3 | `test-results` 残留 XML | 「跑了 N 个用例」（实际 0 个） |
| 4 | 截图/dump 抢在首帧前 | 「深链没跳转」 |
| 5 | 未跟踪文件未入库 | 「本地能编译、HEAD 也能」（实际破窗） |
| 6 | 构建日志早于源码修改 | 「某某没实现」（实际已实现） |

**通用处置三原则**：

1. **每次验证前删掉可能残留的产物**（测试结果目录、副本目录、App 数据）
2. **验证结果的 mtime 必须晚于本次操作开始时刻**（XML、日志、截图都适用）
3. **状态类验证必须冷启动**（`am force-stop` 后再 `pm clear`，不要依赖热启动）

---

## 9. 本契约的变更纪律
- 我（eng-a-core）只做**追加式**变更：加字段给默认值、加方法。
- **改名 / 删字段 / 改类型**属于破坏性变更，我一定先在 `临时\契约\` 更新本文件并通知 eng-lead 转达全体，再动代码。
- 你发现缺字段/缺方法 → 报 eng-lead 转我，**不要在页面里自己拼 SQL 或另建 Entity**。
