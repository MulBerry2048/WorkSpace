package com.workspace.timetable.core.result

/**
 * 失败原因的分类。数据层向上抛的错误必须落到某一类，
 * 由启动错误页（ui/startup）决定展示口径与是否给「清空重建」出口。
 *
 * 分类依据（03 §11.3 / §8.3）：迁移缺失、schema 校验失败这两类是「应用打不开」的
 * 真实成因；其余两类是运行期故障，可用重试收敛。
 */
enum class FailureKind {
    /** 迁移缺失：迁移链不完整或版本跳版，库无法从低版本升到目标版本。 */
    MIGRATION_MISSING,

    /** 数据库校验失败：迁移建表语句与实体生成的 schema 不一致（含库级默认值与索引名不符）。 */
    SCHEMA_MISMATCH,

    /** 数据库打开失败：文件损坏、磁盘不可写、外键/PRAGMA 执行失败等。 */
    DB_OPEN_FAILED,

    /** 其它未归类的数据层故障（读写异常、约束冲突等）。 */
    DATA_ERROR,
}

/**
 * 数据层统一错误模型（core 供 data 与 domain 共用）。
 *
 * 三条约定：
 * 1. **不吞异常**：原始 [cause] 必须保留，供错误页折叠展示与日志落盘；
 * 2. **不崩进程**：迁移/校验失败一律转成 [Failure] 向上抛，不许在构造器里 throw；
 * 3. **可清空重建**：只有 [FailureKind.MIGRATION_MISSING] 与 [FailureKind.SCHEMA_MISMATCH]
 *    允许走「清空重建」出口，其余类别的破坏性操作会把用户数据误删。
 *
 * @param kind 失败分类，决定错误页的出口按钮
 * @param summary 一句话可读摘要（进错误页标题位，不许为空）
 * @param detail 原始异常摘要与技术细节（进错误页折叠区）
 * @param recoverableByRebuild 是否允许「清空重建」出口
 */
data class Failure(
    val kind: FailureKind,
    val summary: String,
    val detail: String,
    val recoverableByRebuild: Boolean,
    val cause: Throwable? = null,
) {
    companion object {
        fun migrationMissing(detail: String, cause: Throwable? = null): Failure = Failure(
            kind = FailureKind.MIGRATION_MISSING,
            summary = "数据库结构升级失败",
            detail = detail,
            recoverableByRebuild = true,
            cause = cause,
        )

        fun schemaMismatch(detail: String, cause: Throwable? = null): Failure = Failure(
            kind = FailureKind.SCHEMA_MISMATCH,
            summary = "数据库校验失败",
            detail = detail,
            recoverableByRebuild = true,
            cause = cause,
        )

        fun dbOpenFailed(detail: String, cause: Throwable? = null): Failure = Failure(
            kind = FailureKind.DB_OPEN_FAILED,
            summary = "数据库打开失败",
            detail = detail,
            recoverableByRebuild = false,
            cause = cause,
        )

        fun dataError(detail: String, cause: Throwable? = null): Failure = Failure(
            kind = FailureKind.DATA_ERROR,
            summary = "数据读写失败",
            detail = detail,
            recoverableByRebuild = false,
            cause = cause,
        )
    }
}

/**
 * 统一返回值。数据层与领域层的可失败操作一律返回它，
 * 不允许用「返回 null 当失败」或「抛异常让上层兜」两种混写。
 */
sealed interface Outcome<out T> {

    data class Ok<out T>(val value: T) : Outcome<T>

    data class Err(val failure: Failure) : Outcome<Nothing>

    val isOk: Boolean get() = this is Ok

    fun valueOrNull(): T? = (this as? Ok)?.value

    fun failureOrNull(): Failure? = (this as? Err)?.failure
}

/** 把可能抛异常的操作收进 [Outcome]，异常转成 [Failure] 并保留原始堆栈。 */
inline fun <T> runCatchingFailure(
    crossinline onError: (Throwable) -> Failure,
    block: () -> T,
): Outcome<T> = try {
    Outcome.Ok(block())
} catch (t: Throwable) {
    Outcome.Err(onError(t))
}

/** 对 [Outcome] 做变换，失败原样透传。 */
inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> = when (this) {
    is Outcome.Ok -> Outcome.Ok(transform(value))
    is Outcome.Err -> this
}
