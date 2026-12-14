package com.workspace.timetable.system.reminder

import android.util.Log
import com.workspace.timetable.data.db.entity.ReminderRegistryEntity
import com.workspace.timetable.data.db.entity.ReminderTargetType
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 提醒门面：**只做编排**，把「取数造行」与「写表注册」串起来（50 §1 / §3.1）。
 *
 * ### 重构由来（总组长判据）
 * 判据：**一个类的构造器依赖超过 5 个类型，就说明它承担了多个职责**。
 * 重构前本类是 9 个构造参数（`Context` + 6 个 Repository + `SettingsStore` + `Scheduler`），
 * 同时干「读业务表 / 造时刻 / 写注册表 / 注册闹钟」四件事，是 KSP 崩掉的直接原因
 * （25 个 import 里大量是尚未交付的类型，Hilt 处理器拿不到真实类型）。
 *
 * 现在拆成三个各司其职的类：
 * | 类 | 构造器依赖 | 职责 |
 * |---|---|---|
 * | [ReminderSourceService] | 5 个 Repository | 读业务表 → 产出 `List<ReminderDraft>`，零写操作 |
 * | [ReminderWriteService] | 3 个（注册表 + 设置 + 调度器） | 写注册表 + 注册闹钟，零业务表读取 |
 * | 本类 | 2 个（两个服务） | 只编排顺序，不含业务规则 |
 *
 * ### 本类依赖数 = 2，远低于 5 的判据
 *
 * ### 00 §8 合规
 * 「同刻分组键只写不读」按现状实现：`wakeGroupKey` 照常写入注册表以便将来批处理入口使用，
 * 但**读取侧不按它合并**——同一分钟的 N 条提醒各自唤醒、各自发通知。要做合并必须新增
 * 批处理入口（一次唤醒后按组取出全部行），不能只改这个字段。
 */
@Singleton
class ReminderRepository @Inject constructor(
    private val sources: ReminderSourceService,
    private val writer: ReminderWriteService,
) {

    // ───────────────────────────────────────────── 读（透传写侧服务，便于接收器只注入一个门面）

    /** 提醒总开关；缺失视为开启。 */
    suspend fun isMasterEnabled(): Boolean = writer.isMasterEnabled()

    /** 延后间隔分钟数；读不到或 ≤ 0 用 15 分钟兜底。 */
    suspend fun snoozeIntervalMinutes(): Int = writer.snoozeIntervalMinutes()

    /** 单行查询（到点接收器用）。 */
    suspend fun getById(id: Long): ReminderRegistryEntity? = writer.getById(id)

    /** 写「已触发时刻」。 */
    suspend fun markFired(id: Long, firedAt: Long) = writer.markFired(id, firedAt)

    /** 回收已触发超过 24 小时的行。 */
    suspend fun purgeFiredBefore(before: Long): Int = writer.purgeFiredBefore(before)

    /** 页面「已注册 N 条」。 */
    suspend fun pendingCount(): Int = writer.pendingCount()

    /** 精确闹钟是否可用。 */
    fun canScheduleExact(): Boolean = writer.canScheduleExact()

    /** 取消全部系统闹钟（恢复 / 清空数据前必须先调，50 §8 末行、51 §3.2 第 11 步）。 */
    suspend fun cancelAllAlarms() = writer.cancelAllAlarms()

    // ───────────────────────────────────────────── 全量重排

    /**
     * 全量重排（50 §3.1 完整流程 / §2.3 全量重排定义）。
     *
     * 顺序由 [ReminderWriteService.replaceAll] 保证：**先逐条取消系统闹钟 → 再清空注册表
     * → 再按当前数据重算 → 入库 → 注册**。
     *
     * @param reason 原因标记（appStart / systemBroadcast / dataImported / dataRestored / dailyMaintenance…）
     * @return 本次注册成功的条数
     */
    suspend fun rescheduleAll(reason: String): Int {
        Log.i(TAG, "全量重排开始，原因=$reason")
        // 总开关为关时仍需「取消闹钟 + 清表」，因此不能提前 return，交给写侧判断
        if (!writer.isMasterEnabled()) {
            val cleared = writer.replaceAll(emptyList())
            Log.i(TAG, "提醒总开关为关，注册表已清空，原因=$reason")
            return cleared
        }
        val ctx = sources.context()
        val drafts = buildList {
            addAll(sources.allCourseDrafts(ctx))
            addAll(sources.allPlanDrafts(ctx))
            addAll(sources.allTodoDrafts(ctx))
        }
        val registered = writer.replaceAll(drafts)
        Log.i(TAG, "全量重排完成，原因=$reason，候选 ${drafts.size} 条，注册 $registered 条")
        return registered
    }

    // ───────────────────────────────────────────── 单目标重排

    /** 重排一条课程（50 §2.3 单目标重排）。 */
    suspend fun rescheduleCourse(courseId: Long): Int {
        if (!writer.isMasterEnabled()) {
            return writer.replaceTarget(ReminderTargetType.COURSE, courseId, emptyList())
        }
        val drafts = sources.courseDrafts(courseId, sources.context())
        return writer.replaceTarget(ReminderTargetType.COURSE, courseId, drafts)
    }

    /** 重排一个计划系列（50 §2.3 单目标重排）。 */
    suspend fun reschedulePlan(planId: Long): Int {
        if (!writer.isMasterEnabled()) {
            return writer.replaceTarget(ReminderTargetType.PLAN, planId, emptyList())
        }
        val drafts = sources.planDrafts(planId, sources.context())
        return writer.replaceTarget(ReminderTargetType.PLAN, planId, drafts)
    }

    /** 重排一条待办（50 §2.3 单目标重排）。 */
    suspend fun rescheduleTodo(todoId: Long): Int {
        if (!writer.isMasterEnabled()) {
            return writer.replaceTarget(ReminderTargetType.TODO, todoId, emptyList())
        }
        val drafts = sources.todoDrafts(todoId, sources.context())
        return writer.replaceTarget(ReminderTargetType.TODO, todoId, drafts)
    }

    companion object {
        private const val TAG = "ReminderRepository"

        /** 重排原因标记（50 §2.3）。 */
        const val REASON_APP_START: String = "appStart"
        const val REASON_DAILY_MAINTENANCE: String = "dailyMaintenance"
        const val REASON_DATA_IMPORTED: String = "dataImported"
        const val REASON_DATA_RESTORED: String = "dataRestored"
        const val REASON_TIMETABLE_SWITCHED: String = "timetableSwitched"
    }
}
