package com.workspace.timetable.ui.startup

import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.core.result.Failure
import com.workspace.timetable.core.result.FailureKind
import com.workspace.timetable.core.result.Outcome
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 启动状态：数据库能否打开、失败原因、是否已重建。
 *
 * 设计口径（对应 00 §8 与 03 §11.3「必须补齐降级界面」）：
 * 启动路径**不得让异常直接冒到进程**。数据库构造 / 首次查询失败时，
 * 把异常收成一个 [Failure] 存进本状态，界面据 [phase] 决定渲染错误页还是正常内容。
 *
 * 线程约束：`phase` 是 `@Volatile` 的简单状态机，只在主线程写；
 * 数据库打开动作在 IO 线程做，结果回主线程落状态。
 */
@Singleton
class StartupStateHolder @Inject constructor() {

    /** 启动阶段。 */
    enum class Phase {
        /** 还没开始检查（首帧）。 */
        CHECKING,

        /** 数据库可用，可以进主界面。 */
        READY,

        /** 数据库不可用，必须显示 [StartupErrorScreen]。 */
        FAILED,

        /** 已执行清空重建，等待用户重进。 */
        REBUILT,
    }

    @Volatile
    var phase: Phase = Phase.CHECKING
        private set

    @Volatile
    var failure: Failure? = null
        private set

    /** 重建是否正在进行（防连点）。 */
    @Volatile
    var rebuildInProgress: Boolean = false
        private set

    /** 复制诊断信息的回执（「已复制诊断信息」/「复制失败，请重试」），null 表示没提示。 */
    @Volatile
    var copyResult: String? = null
        private set

    /** 标记就绪。 */
    fun markReady() {
        phase = Phase.READY
        failure = null
    }

    /** 标记失败。 */
    fun markFailed(failure: Failure) {
        this.failure = failure
        phase = Phase.FAILED
    }

    /** 开始重建。 */
    fun beginRebuild() {
        rebuildInProgress = true
        copyResult = null
    }

    /** 重建成功。 */
    fun finishRebuild() {
        rebuildInProgress = false
        phase = Phase.REBUILT
        failure = null
    }

    /** 重建失败（保留新原因，回到 FAILED）。 */
    fun failRebuild(failure: Failure) {
        rebuildInProgress = false
        this.failure = failure
        phase = Phase.FAILED
    }

    /** 设置复制回执文案。 */
    fun setCopyResult(text: String?) {
        copyResult = text
    }

    /** 当前应展示的失败（仅 FAILED 阶段有值）。 */
    fun currentFailure(): Failure? = if (phase == Phase.FAILED) failure else null

    /** 诊断信息文本（复制到剪贴板的内容）。 */
    fun diagnosticsText(): String {
        val f = failure ?: Failure(
            kind = FailureKind.DATA_ERROR,
            summary = "未记录到失败原因",
            detail = "",
            recoverableByRebuild = false,
        )
        return buildStartupDiagnostics(
            failure = f,
            versionFull = AppInfo.VERSION_FULL,
            dbVersionText = "v${AppInfo.DB_VERSION}",
            buildTime = AppInfo.BUILD_TIME,
        )
    }
}

/**
 * 把数据库打开结果转成启动状态。
 *
 * 这是"库打开失败不崩应用"的唯一收口处：调用方拿到 [Outcome] 后交给它，
 * 由它决定落 READY 还是 FAILED，界面据此渲染。
 */
@Singleton
class StartupCoordinator @Inject constructor(
    private val holder: StartupStateHolder,
) {

    /** 收到成功结果。 */
    fun onDatabaseReady() {
        holder.markReady()
    }

    /** 收到失败结果：按分类落到错误页。 */
    fun onDatabaseFailed(failure: Failure) {
        holder.markFailed(failure)
    }

    /** 直接把异常转成失败并落状态（供 catch 块调用）。 */
    fun onDatabaseException(t: Throwable) {
        holder.markFailed(classify(t))
    }

    /** 当前阶段。 */
    fun phase(): StartupStateHolder.Phase = holder.phase

    /**
     * 异常分类：把 Room 抛出的异常文本映射到四类失败。
     *
     * 判定依据是 Room/SQLite 实际会抛的消息片段：
     * - `Migration didn't properly handle` / `A migration from` → 迁移或 schema 问题
     * - `Room cannot verify the data integrity` → schema 校验失败
     * - `unable to open database` / `SQLiteException` → 打开失败
     * - 其余 → 数据层故障
     */
    fun classify(t: Throwable): Failure {
        val message = buildString {
            append(t::class.java.simpleName)
            append(": ")
            append(t.message.orEmpty())
            var cause = t.cause
            var depth = 0
            while (cause != null && depth < 4) {
                append(" | caused by ")
                append(cause::class.java.simpleName)
                append(": ")
                append(cause.message.orEmpty())
                cause = cause.cause
                depth++
            }
        }
        val lower = message.lowercase()

        return when {
            lower.contains("migration didn't properly handle") ||
                lower.contains("a migration from") ||
                lower.contains("no migration") ||
                lower.contains("cannot find implementation for") -> {
                Failure.migrationMissing(message, t)
            }

            lower.contains("cannot verify the data integrity") ||
                lower.contains("expects the database to have") ||
                lower.contains("identity hash") -> {
                Failure.schemaMismatch(message, t)
            }

            lower.contains("unable to open database") ||
                lower.contains("sqliteexception") ||
                lower.contains("disk i/o error") ||
                lower.contains("database is locked") -> {
                Failure.dbOpenFailed(message, t)
            }

            else -> Failure.dataError(message, t)
        }
    }
}
