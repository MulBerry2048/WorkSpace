package com.workspace.timetable.domain.repository

/**
 * 事务执行器抽象。
 *
 * 为什么需要它：03 §7.1 列出 11 个「必须原子」的复合写入（保存待办+交付物、拖拽改位置、
 * 拆分系列、恢复各分项、删时间表、整段恢复、清空全部数据）。这些写入跨多个 DAO 方法，
 * 必须落在同一个数据库事务里。而 domain 层**不得 import AppDatabase**，
 * 因此把「开事务」这件事抽象成本接口，实现由 `di/DomainModule.kt` 提供
 * （di 层可以依赖 data 层，不属于 domain 的分层约束范围）。
 *
 * 语义要求（实现方必须满足）：
 * - 同一个 [inTransaction] 内的所有 DAO 调用共享一个事务；
 * - 块内抛异常时**整体回滚**，不得部分提交；
 * - 支持嵌套调用（Room 的 `withTransaction` 本身支持嵌套，内层并入外层）。
 */
interface TransactionRunner {

    /** 在单个事务里执行 [block]；抛异常则整体回滚。 */
    suspend fun <T> inTransaction(block: suspend () -> T): T
}
