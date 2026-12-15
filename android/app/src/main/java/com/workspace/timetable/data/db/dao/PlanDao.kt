package com.workspace.timetable.data.db.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.workspace.timetable.data.db.entity.PlanInstanceEntity
import com.workspace.timetable.data.db.entity.PlanRuleEntity
import kotlinx.coroutines.flow.Flow

/**
 * 计划 DAO：重复规则与单次例外。（03 §6.2，全部方法语义逐条兑现）
 *
 * 设计要点：规则**不物化实例**，只在出现例外时写 plan_instance。
 * 因此「取全部规则（备份与统计用）」**不得过滤已结束**——用「只取未结束」的口径做备份
 * 会让历史计划从备份里消失，用户拿去恢复后永久丢失（03 §10.1 第 11 条）。
 *
 * 父表（plan_rule）一律 `@Upsert`，**禁用 REPLACE**：REPLACE 会先删父行，
 * 级联把该规则的 plan_instance 静默删光。
 */
@Dao
interface PlanDao {

    // ───────────────────────────────────────────── 规则

    /** 订阅全部规则，创建时刻升序。（Flow 实时） */
    @Query("SELECT * FROM plan_rule ORDER BY createdAt ASC")
    fun observeRules(): Flow<List<PlanRuleEntity>>

    /** 订阅单条规则。（Flow 实时） */
    @Query("SELECT * FROM plan_rule WHERE id = :id")
    fun observeRule(id: Long): Flow<PlanRuleEntity?>

    /** 取单条规则（一次性）。 */
    @Query("SELECT * FROM plan_rule WHERE id = :id")
    suspend fun getRule(id: Long): PlanRuleEntity?

    /** 取全部规则（备份与统计用，**不得过滤已结束**），无显式排序。 */
    @Query("SELECT * FROM plan_rule")
    suspend fun getAllRules(): List<PlanRuleEntity>

    /** 整行写入规则。父表用 @Upsert。 */
    @Upsert
    suspend fun upsertRule(rule: PlanRuleEntity): Long

    /** 按主键删规则；例外由级联删除。删前必须先快照例外（03 §10.2 第 21 条）。 */
    @Query("DELETE FROM plan_rule WHERE id = :id")
    suspend fun deleteRule(id: Long)

    /** 物理清空全部规则（清空全部数据用；级联带走 plan_instance）。 */
    @Query("DELETE FROM plan_rule")
    suspend fun deleteAllRules()

    // ───────────────────────────────────────────── 例外

    /** 取某规则的全部例外，无显式排序。 */
    @Query("SELECT * FROM plan_instance WHERE ruleId = :ruleId")
    suspend fun getInstances(ruleId: Long): List<PlanInstanceEntity>

    /** 取某规则某日的例外（只取一条）；同一规则同一天只能有一条例外。 */
    @Query(
        """
        SELECT * FROM plan_instance
        WHERE ruleId = :ruleId AND occurrenceDate = :occurrenceDate
        LIMIT 1
        """,
    )
    suspend fun getInstance(ruleId: Long, occurrenceDate: String): PlanInstanceEntity?

    /** 订阅某规则的全部例外，发生日期升序。（Flow 实时） */
    @Query("SELECT * FROM plan_instance WHERE ruleId = :ruleId ORDER BY occurrenceDate ASC")
    fun observeInstances(ruleId: Long): Flow<List<PlanInstanceEntity>>

    /** 整行写入例外。 */
    @Upsert
    suspend fun upsertInstance(instance: PlanInstanceEntity): Long

    /** 批量整行写入例外（恢复用）。 */
    @Upsert
    suspend fun upsertInstances(instances: List<PlanInstanceEntity>)

    /** 删某规则全部例外。 */
    @Query("DELETE FROM plan_instance WHERE ruleId = :ruleId")
    suspend fun deleteInstancesOfRule(ruleId: Long)

    /** 取全部例外（备份用），无显式排序。 */
    @Query("SELECT * FROM plan_instance")
    suspend fun getAllInstances(): List<PlanInstanceEntity>

    /**
     * 取某一日期在**全部规则**下的例外行（一次查询，供时间轴/议程按日展开用）。
     *
     * 替代调用方「按规则逐条 `getInstance(ruleId, date)`」的 N+1 模式。
     *
     * **用不上 `(ruleId, occurrenceDate)` 复合索引**（其前缀是 `ruleId`，按日期单查是整表扫描）。
     * 这是刻意接受的：`plan_instance` 只存例外（用户改过的单次），不存每次发生，
     * 量级个位到十位；为它加单列索引要改实体、升 schema、写迁移，代价大于收益。
     */
    @Query("SELECT * FROM plan_instance WHERE occurrenceDate = :date")
    suspend fun getInstancesOfDay(date: String): List<PlanInstanceEntity>

    /** 删某规则自某日起的例外（拆分点及之后）。 */
    @Query("DELETE FROM plan_instance WHERE ruleId = :ruleId AND occurrenceDate >= :fromDate")
    suspend fun deleteInstancesFrom(ruleId: Long, fromDate: String)

    /** 清空全部例外。 */
    @Query("DELETE FROM plan_instance")
    suspend fun deleteAllInstances()

    // ───────────────────────────────────────────── 组合事务

    /**
     * 拆分系列（「此后全部」，单事务）。
     *
     * 顺序固定（03 §7.1）：
     * ① 写回截断后的旧规则（结束日收到拆分点前一天、写 seriesKey）；
     * ② 删旧规则拆分点及之后的例外；
     * ③ 写入新规则（主键为 0、seriesKey 同上、previousEndDate 取旧结束日、代数加 1）。
     *
     * 只截断不写新规则 → 改完从此不再出现；只写新规则不截断 → 一段时间里新旧两条规则各出一次。
     */
    @Transaction
    suspend fun splitSeries(
        truncatedOldRule: PlanRuleEntity,
        newRule: PlanRuleEntity,
        splitDate: String,
    ): Long {
        upsertRule(truncatedOldRule)
        deleteInstancesFrom(truncatedOldRule.id, splitDate)
        return upsertRule(newRule)
    }

    /** 恢复计划分项（覆盖语义，单事务）：先清子表再清父表，先写父表再写子表。 */
    @Transaction
    suspend fun restorePlanSection(
        rules: List<PlanRuleEntity>,
        instances: List<PlanInstanceEntity>,
    ) {
        deleteAllInstances()
        deleteAllRules()
        if (rules.isNotEmpty()) upsertRules(rules)
        if (instances.isNotEmpty()) upsertInstances(instances)
    }

    /** 批量写规则（恢复用）。 */
    @Upsert
    suspend fun upsertRules(rules: List<PlanRuleEntity>)

    /**
     * 撤销删除：写回规则与其全部例外（单事务，**不清空别处数据**）。
     * 先父后子。若同主键已存在则放弃写入（幂等，避免把新数据覆盖成旧快照）。
     */
    @Transaction
    suspend fun restoreDeletedPlan(rule: PlanRuleEntity, instances: List<PlanInstanceEntity>) {
        if (getRule(rule.id) == null) {
            upsertRule(rule)
        }
        instances.forEach { instance ->
            if (getInstance(instance.ruleId, instance.occurrenceDate) == null) {
                upsertInstance(instance)
            }
        }
    }

    /**
     * 「全部实例」重写：先删该规则全部例外，再整行写规则（单事务）。
     *
     * 与「仅这一次」严格区分：写例外之后**不得**再整行覆盖规则模板，
     * 否则用户把今天这一节课挪到 10:00，整个系列的历史与未来会全部跟着挪（03 §10.2 第 20 条）。
     */
    @Transaction
    suspend fun overwriteAllInstances(rule: PlanRuleEntity): Long {
        deleteInstancesOfRule(rule.id)
        return upsertRule(rule)
    }
}
