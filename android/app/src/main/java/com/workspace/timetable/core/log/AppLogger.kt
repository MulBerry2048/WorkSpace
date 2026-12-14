package com.workspace.timetable.core.log

import android.content.Context
import com.workspace.timetable.core.AppInfo
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 文件日志门面与全局未捕获异常兜底。
 *
 * ### 为什么要有它
 * 「关于」页的「复制诊断信息」只抄五项环境信息（44 §5.3 固定 5 项，不得多抄）。
 * 崩溃栈进不了剪贴板，所以必须落成本机文件，用户报障时能导出报表；
 * 「导出日志」这条通道（43 数据管理页）读的就是这里写出的文件。
 *
 * ### 三条约束
 * 1. **写应用私有目录**：`filesDir/logs/`，不写外部存储、不需要任何运行时权限。
 * 2. **日志绝不抛异常**：日志本身失败不能变成第二个崩溃源。所有 IO 都吞异常。
 * 3. **不做崩溃上报**：本应用不接崩溃上报 SDK（01 §1.1「不做开发者服务端联网」），
 *    日志只留在本机供用户主动导出。
 */
object AppLogger {

    /** 日志目录名（相对于 `filesDir`）。 */
    const val LOG_DIR_NAME: String = "logs"

    /** 单个日志文件的大小上限：超过就轮转，避免磁盘被写满。 */
    const val MAX_LOG_BYTES: Long = 512L * 1024

    /** 保留的日志文件份数（当前 + 2 份历史）。 */
    const val MAX_LOG_FILES: Int = 3

    private const val TAG = "WorkSpace"

    private fun logDir(context: Context): File = File(context.filesDir, LOG_DIR_NAME)

    private fun currentLogFile(context: Context): File = File(logDir(context), "workspace.log")

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())

    /** 写一行日志。任何异常都被吞掉（日志失败不允许影响业务）。 */
    fun log(context: Context?, level: String, message: String, throwable: Throwable? = null) {
        val ctx = context ?: return
        try {
            val dir = logDir(ctx)
            if (!dir.exists()) dir.mkdirs()
            val file = currentLogFile(ctx)

            // 轮转：超上限就把当前文件改成 .1、旧的 .1 改成 .2……
            if (file.exists() && file.length() > MAX_LOG_BYTES) {
                rotate(ctx)
            }

            val builder = StringBuilder()
            builder.append(timestamp()).append(' ').append(level).append(' ').append(message)
            if (throwable != null) {
                builder.append('\n').append(stackTraceOf(throwable))
            }
            builder.append('\n')
            file.appendText(builder.toString())
        } catch (t: Throwable) {
            // 故意吞掉：日志写入失败不能变成第二个崩溃源
        }
    }

    fun d(context: Context?, message: String) = log(context, "D", message)

    fun i(context: Context?, message: String) = log(context, "I", message)

    fun w(context: Context?, message: String, throwable: Throwable? = null) =
        log(context, "W", message, throwable)

    fun e(context: Context?, message: String, throwable: Throwable? = null) =
        log(context, "E", message, throwable)

    /** 取异常堆栈文本（诊断信息与日志共用）。 */
    fun stackTraceOf(throwable: Throwable): String {
        val writer = StringWriter()
        PrintWriter(writer).use { throwable.printStackTrace(it) }
        return writer.toString()
    }

    /** 列出全部日志文件（「导出日志」用），按修改时间新→旧。 */
    fun listLogFiles(context: Context): List<File> {
        val dir = logDir(context)
        if (!dir.exists()) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    /** 全部日志的总字节数（数据管理页「占用空间」分项用）。 */
    fun totalLogBytes(context: Context): Long =
        listLogFiles(context).sumOf { it.length() }

    /** 清空全部日志（数据管理页「清除缓存」用）。失败返回答 false。 */
    fun clearAll(context: Context): Boolean = try {
        listLogFiles(context).forEach { it.delete() }
        true
    } catch (t: Throwable) {
        false
    }

    private fun rotate(context: Context) {
        try {
            val dir = logDir(context)
            // .2 先删，然后 .1 → .2，当前 → .1
            File(dir, "workspace.2.log").delete()
            File(dir, "workspace.1.log").renameTo(File(dir, "workspace.2.log"))
            currentLogFile(context).renameTo(File(dir, "workspace.1.log"))
            // 超过保留份数的老文件一并清掉
            listLogFiles(context).drop(MAX_LOG_FILES).forEach { it.delete() }
        } catch (t: Throwable) {
            // 轮转失败不影响主流程
        }
    }
}

/**
 * 全局未捕获异常兜底。
 *
 * 把崩溃栈写进文件日志后**交回默认处理器**：不吞掉崩溃。
 * 理由：吞掉未捕获异常会让进程处于未定义状态（线程死了但界面还在），
 * 用户看到的是一个"点了没反应"的应用，比直接崩溃更难排查。
 * 这里只负责"崩溃前留下证据"。
 */
class CrashHandler(
    private val context: Context,
    private val previous: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        try {
            AppLogger.e(
                context,
                "UNCAUGHT_EXCEPTION thread=${thread.name} " +
                    "version=${AppInfo.VERSION_FULL} dbVersion=${AppInfo.DB_VERSION}",
                throwable,
            )
        } catch (t: Throwable) {
            // 记录失败也必须继续走默认处理
        }
        // 交回默认处理器：不吞崩溃
        if (previous != null) {
            previous.uncaughtException(thread, throwable)
        } else {
            android.os.Process.killProcess(android.os.Process.myPid())
            kotlin.system.exitProcess(10)
        }
    }
}

/** 安装全局未捕获异常兜底（[com.workspace.timetable.App] 的 onCreate 调用一次）。 */
fun installCrashHandler(context: Context) {
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    if (previous is CrashHandler) return // 幂等，避免重复包一层
    Thread.setDefaultUncaughtExceptionHandler(CrashHandler(context, previous))
}
