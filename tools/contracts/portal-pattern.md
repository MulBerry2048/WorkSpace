# 端口装配模式（待办簇 3/3 全真，可作模板）

> 归属：eng-f-todo。适用：`ui/screens/<簇>/` 要从"假数据"改成"真 Dao"的簇（plan 4 / course 8 / profile 5）。
> 待办簇是唯一 **3/3 全真**：清库后三个页面全部正确显示空态，无一处假数据。

## 五步（照抄即可）

```kotlin
// ① 端口接口：只声明页面要什么，不暴露 Dao / Entity
//    ui/screens/<簇>/data/<簇>DataPort.kt
interface TodoDataPort {
    fun observeDayList(date: String): Flow<List<TodoListRow>>
    suspend fun saveTodoWithDeliverables(todo: TodoEntity, ...): Long
}

// ② 实现类：构造参数全是 Repository（+ SettingsStore），零 import data.db.dao
//    ⚠ 断言 A（arch-check.ps1）会拦 ui/ 里出现 data.db.dao / AppDatabase
class DaoTodoDataPort(
    private val todoRepository: TodoRepository,
    private val settingsStore: SettingsStore,
) : TodoDataPort {
    override suspend fun getDayTodos(date: String) = todoRepository.getDayTodos(date)
}

// ③ Hilt 入口点：只暴露 Repository，绝不暴露 Dao
@EntryPoint @InstallIn(SingletonComponent::class)
interface TodoDiEntryPoint {
    fun todoRepository(): TodoRepository
}
// ④ @Volatile 单例持有：整个进程只建一个 Port，避免每页各建一套
private object TodoPortHolder {
    @Volatile private var instance: TodoDataPort? = null
    fun of(context: Context): TodoDataPort = instance ?: synchronized(this) {
        instance ?: build(context).also { instance = it }
    }
    private fun build(context: Context): TodoDataPort {
        val entry = EntryPointAccessors.fromApplication(context.applicationContext, TodoDiEntryPoint::class.java)
        return DaoTodoDataPort(todoRepository = entry.todoRepository(), ...)
    }
}
// ⑤ 路由级入口：port 作为**参数**（默认 null = 自取），页面只认 port
@Composable fun TodoRouteEntry(viewDate: String, onNavigate: (Any) -> Unit, port: TodoDataPort? = null) {
    val vm: TodoViewModel = viewModel(factory = viewModelFactoryOf {
        TodoViewModel(port ?: TodoPortHolder.of(context), routeViewDate = viewDate)
    })
}
```

## 四条要点

1. **`ui/` 不许 import `data.db.dao`**——`arch-check.ps1` 断言 A 会拦。要数据就经 Repository。
2. **`port` 必须是**参数**，不能让页面自己 `Holder.of()`**：预览与单测才能注入假实现；页面代码一行不改就能换数据源。
3. **事务边界在 Repository 层**，不在 ui：`saveTodoWithDeliverables` 一行委托，`project_item` 回填也在仓储里。
4. **三态互斥**（05 §0 约定 4）：`when { loading -> 骨架; error -> 错误; isEmpty -> 空态; else -> 列表 }`。
   骨架屏与空态**不得共存**，否则清库后看到的不是"没有待办"而是永久骨架。

## 命名（反面教材）

接口名、实现名、文件名三者一致：`TodoDataPort` / `DaoTodoDataPort` / `TodoDataPort.kt`。
反例：`CourseSecData.kt` 里放接口 `CourseEditData`、假实现叫 `FakeCourseSecRepo`——三个名字互不相干，改真数据源时极易改错文件。

## 清库验证（改完后必做）

```powershell
adb shell am force-stop com.workspace.timetable   # 必须先杀进程：pm clear 不杀，旧 Room 连接指向已删库文件
adb shell pm clear com.workspace.timetable
adb shell am start -n com.workspace.timetable/.MainActivity
adb logcat -d -s AndroidRuntime:E                 # 必须为空
```
判据：页面显示该簇的空态文案（不是骨架、不是旧数据）；底栏对应角标不画。
