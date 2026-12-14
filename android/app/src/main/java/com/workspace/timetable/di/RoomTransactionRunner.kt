package com.workspace.timetable.di

import androidx.room.withTransaction
import com.workspace.timetable.data.db.AppDatabase
import com.workspace.timetable.domain.repository.TransactionRunner
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [TransactionRunner] 的唯一实现。
 *
 * ### 为什么它放在 `di/` 而不是 `domain/`
 *
 * 03 §7.1 要求 11 类复合写入必须原子，而「开事务」只有 Room 的
 * `RoomDatabase.withTransaction { }` 能做到——那需要 `AppDatabase` 实例。
 * 任务书的分层铁律规定 **`domain/` 不得 import `data.db.dao` 或 `AppDatabase`**，
 * 因此把实现放在 `di/`（di 层可以依赖 data 层，不属于 domain 的分层约束范围），
 * domain 只持有 [TransactionRunner] 抽象。
 *
 * ### 语义（对齐 03 §7.1 与 03 §10.2）
 * - 同一 `inTransaction` 内所有 DAO 调用共享一个事务；
 * - 块内抛异常 → 整体回滚，不部分提交；
 * - `withTransaction` 本身支持嵌套（内层并入外层），因此仓储实现之间互相调用不会重复开事务。
 */
@Singleton
class RoomTransactionRunner @Inject constructor(
    private val db: AppDatabase,
) : TransactionRunner {

    override suspend fun <T> inTransaction(block: suspend () -> T): T =
        db.withTransaction { block() }
}
