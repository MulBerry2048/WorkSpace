package com.workspace.timetable.debug

import android.content.Context
import com.workspace.timetable.data.db.entity.AfterStartPolicy
import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.RemindMode
import com.workspace.timetable.domain.repository.ProjectRepository
import com.workspace.timetable.domain.repository.TimetableRepository
import com.workspace.timetable.domain.repository.TodoRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking

/**
 * **debug-only 的库写入触发器**（D41 端到端验证用）。
 *
 * ## 为什么需要它
 *
 * D41 修的是「页面**前台常驻**时，别处改了数据 → Room Flow 应把它推到页面」。
 * 上一轮验证卡在这一点：单设备上无法让两个页面同时活跃，也没有从进程外触发
 * **应用内写库**的入口。
 *
 * 关键事实（上一轮实测确认）：**从进程外用 `sqlite3` 改库不会触发 Room 的失效通知**。
 * 所以「用 adb shell 改库 → 看页面变不变」这种测法对 Flow 链路**根本无效**——
 * 它测的是「页面有没有重进」，不是「Flow 有没有发射」。D27 当时能用改库验证，
 * 是因为它走的是事件总线（应用内 fire），与 Room 失效通知无关。
 *
 * 本类因此提供一条**真正走 repository 写库**的通路，写库发生在应用进程内，
 * Room 的 `InvalidationTracker` 会正常通知所有观察者。
 *
 * ## 隔离方式（必须编译期隔离，不是运行期判断）
 *
 * 本文件位于 `app/src/debug/java/`，即 Gradle 的 **debug sourceSet**。
 * `assembleRelease` 时该 sourceSet **根本不参与编译**，因此：
 * - release 包里没有本类的字节码；
 * - `src/debug/AndroidManifest.xml` 里的 receiver 声明也不会被合并进 release manifest。
 *
 * **不要**改成 `src/main` + `if (BuildConfig.DEBUG)`：那样代码仍在 release 包里，
 * 只是运行时跳过，反编译可见、也可被动态改标志绕过。
 *
 * ## 调用方式（验收脚本用）
 *
 * ```bash
 * adb shell am broadcast -a com.workspace.timetable.DEBUG_WRITE \
 *     --es op rename_course --es name "新课程名"
 * adb shell am broadcast -a com.workspace.timetable.DEBUG_WRITE \
 *     --es op toggle_todo --ei todoId 1 --ez done true
 * adb shell am broadcast -a com.workspace.timetable.DEBUG_WRITE \
 *     --es op add_course --es name "新增课"
 * adb shell am broadcast -a com.workspace.timetable.DEBUG_WRITE --es op reset
 * ```
 *
 * ## 与 D41 修复的关系
 *
 * 本类**只写库**，不碰任何刷新逻辑：它模拟的就是「用户在别的页面正常操作了一次」。
 * 页面能否刷新，完全取决于 D41 的订阅链是否接通——这正是要验证的东西。
 */
internal object DebugWriteOps {

    /** 广播 action（与 `DebugWriteReceiver` 的 manifest 声明同值）。 */
    const val ACTION: String = "com.workspace.timetable.DEBUG_WRITE"

    const val EXTRA_OP: String = "op"
    const val EXTRA_NAME: String = "name"
    const val EXTRA_TODO_ID: String = "todoId"
    const val EXTRA_DONE: String = "done"

    /** 把验收期间写进去的东西记下来，供 `reset` 精确还原（避免污染基准数据）。 */
    private val touchedCourseNames = mutableListOf<String>()
    private var touchedTodoId: Long = -1L
    private var touchedTodoPrevDone: Boolean = false

    /**
     * 执行一次写入。所有分支都**走 domain 层 repository**，不碰 DAO、
     * 不用 `sqlite3`（进程外写入不会触发 Room 失效通知，见类 KDoc）。
     *
     * 用 `runBlocking`：广播接收器的 `onReceive` 本身在主线程且必须尽快返回，
     * 但这里必须等写库完成才能回 `resultCode` 给 `am broadcast`——
     * 验收脚本要能确定「写完了」再去读界面。写的是本地 Room，毫秒级。
     * （仅 debug 构建存在，不影响 release 的主线程纪律。）
     */
    fun execute(context: Context, op: String, name: String?, todoId: Long?, done: Boolean?): String =
        runBlocking {
            val entry = EntryPointAccessors.fromApplication(
                context.applicationContext,
                DebugWriteEntryPoint::class.java,
            )
            val timetableRepo = entry.timetableRepository()
            val todoRepo = entry.todoRepository()
            val projectRepo = entry.projectRepository()

            when (op) {
                "rename_course" -> renameFirstCourse(timetableRepo, name)
                "toggle_todo" -> toggleTodo(todoRepo, todoId, done)
                "add_course" -> addCourse(timetableRepo, name)
                "set_todo_done_by_project" -> setTodoDoneByProject(projectRepo, todoRepo, done)
                "reset" -> reset(timetableRepo, todoRepo)
                else -> "ERR unknown op=$op"
            }
        }

    /** 改第一门课的名字（验证 D41 场景①：待办页议程里的课程名）。 */
    private suspend fun renameFirstCourse(repo: TimetableRepository, name: String?): String {
        val schedule = repo.ensureWritableSchedule()
        val course = repo.getCourses(schedule.id).firstOrNull()
            ?: return "ERR no course in schedule=${schedule.id}"
        val newName = name?.takeIf { it.isNotBlank() } ?: (course.name + "改")
        repo.upsertCourse(course.copy(name = newName))
        synchronized(touchedCourseNames) { touchedCourseNames += newName }
        return "OK rename_course id=${course.id} ${course.name} -> $newName"
    }

    /** 勾选/取消某条待办（验证 D41 场景②：计划页工程进度的分子）。 */
    private suspend fun toggleTodo(repo: TodoRepository, todoId: Long?, done: Boolean?): String {
        val id = todoId ?: return "ERR todoId required"
        val row = repo.getTodo(id) ?: return "ERR todo id=$id not found"
        val target = done ?: !row.done
        val now = System.currentTimeMillis()
        repo.setDone(id = id, done = target, doneAt = if (target) now else null)
        touchedTodoId = id
        touchedTodoPrevDone = row.done
        return "OK toggle_todo id=$id done=${row.done} -> $target"
    }

    /** 新增一门课（验证 D41 场景③：用户页课程数）。 */
    private suspend fun addCourse(repo: TimetableRepository, name: String?): String {
        val schedule = repo.ensureWritableSchedule()
        val newName = name?.takeIf { it.isNotBlank() } ?: "调试新增课"
        // 节次要落在该时间表真实存在的节次范围内，否则课表页渲染会取不到行高。
        // 取「该时间表节次数」，至少给 1..2；节次不足 2 时退化为 1..1。
        val periodCount = runCatching {
            repo.getPeriods(schedule.timetableId).size
        }.getOrDefault(0)
        val end = if (periodCount >= 2) 2 else 1
        val id = repo.upsertCourse(
            CourseEntity(
                scheduleId = schedule.id,
                name = newName,
                location = null,
                teacher = null,
                // 周日：避开基准数据里周一/三/五已有的课，不干扰既有截图
                dayOfWeek = 7,
                startPeriod = 1,
                endPeriod = end,
                // 第 1..19 周全上（weekBits 是位掩码，位 i 对应第 i+1 周）
                weekBits = 0x7FFFF,
                colorKey = "teal",
                note = null,
                remindMode = RemindMode.NONE,
                remindAheadMin = 0,
                noRingAfterStart = false,
                remindVibrate = true,
                remindRing = true,
                afterStartPolicy = AfterStartPolicy.VIBRATE_ONLY,
                deletedAt = null,
            ),
        )
        synchronized(touchedCourseNames) { touchedCourseNames += newName }
        return "OK add_course id=$id name=$newName periods=1-$end"
    }

    /**
     * 把「挂在某个工程下的第一条待办」设成指定完成态。
     *
     * 比 `toggle_todo` 更贴近场景②的验收：不需要预先知道 todoId，
     * 由钩子自己找出「工程关联的那一条」，保证计划页进度一定会变。
     */
    private suspend fun setTodoDoneByProject(
        projectRepo: ProjectRepository,
        todoRepo: TodoRepository,
        done: Boolean?,
    ): String {
        val target = done ?: true
        val projects = projectRepo.getAllProjects()
        for (p in projects) {
            val items = projectRepo.getItems(p.id).filter { it.itemType == "todo" }
            for (item in items) {
                val row = todoRepo.getTodo(item.itemId) ?: continue
                if (row.done == target) continue
                todoRepo.setDone(
                    id = row.id,
                    done = target,
                    doneAt = if (target) System.currentTimeMillis() else null,
                )
                touchedTodoId = row.id
                touchedTodoPrevDone = row.done
                return "OK set_todo_done_by_project project=${p.id} todo=${row.id} ${row.done} -> $target"
            }
        }
        return "ERR no project-linked todo needs done=$target"
    }

    /** 还原验收期间写进去的东西（尽量精确，不整库回滚）。 */
    private suspend fun reset(timetableRepo: TimetableRepository, todoRepo: TodoRepository): String {
        val sb = StringBuilder("OK reset")
        if (touchedTodoId > 0L) {
            todoRepo.setDone(
                id = touchedTodoId,
                done = touchedTodoPrevDone,
                doneAt = if (touchedTodoPrevDone) System.currentTimeMillis() else null,
            )
            sb.append(" todo=$touchedTodoId restored=${touchedTodoPrevDone}")
            touchedTodoId = -1L
        }
        val schedule = runCatching { timetableRepo.ensureWritableSchedule() }.getOrNull()
        if (schedule != null) {
            val toDelete = synchronized(touchedCourseNames) { touchedCourseNames.toList() }
            if (toDelete.isNotEmpty()) {
                // 只软删「名字等于我们写进去的那些」的课程，绝不误删基准数据。
                val rows = timetableRepo.getCourses(schedule.id).filter { it.name in toDelete }
                val now = System.currentTimeMillis()
                for (r in rows) {
                    timetableRepo.softDeleteCourse(r.id, now)
                    sb.append(" deleted=${r.id}(${r.name})")
                }
                synchronized(touchedCourseNames) { touchedCourseNames.clear() }
            }
        }
        return sb.toString()
    }

    /** 只暴露仓储层，不碰 DAO（与 `arch-check.ps1` 断言 A 的口径一致）。 */
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface DebugWriteEntryPoint {
        fun timetableRepository(): TimetableRepository
        fun todoRepository(): TodoRepository
        fun projectRepository(): ProjectRepository
    }
}
