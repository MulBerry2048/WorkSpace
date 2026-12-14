package com.workspace.timetable.domain.reminder

/**
 * 「开始之后怎么办」三值字面量（**domain 侧常量**）。
 *
 * 为什么不直接引用 `data.db.entity.AfterStartPolicy`：那个对象所在文件带 Room 注解
 * （`@Entity` / `@ColumnInfo`），在纯 JVM 环境无法编译，会让 domain 纯逻辑失去
 * 「可脱离 Android 独立断言」的能力。
 *
 * 字面量与 03 §2.3 逐字一致，两边必须同步；由
 * `ReminderPolicyTest` 之外的回归断言与 data 侧常量做字符串比对保证不漂移。
 */
object AfterStartPolicyValues {

    /** 已过开始时刻仍照常提醒。 */
    const val CONTINUE: String = "CONTINUE"

    /** 已过开始时刻只震动，不出声。 */
    const val VIBRATE_ONLY: String = "VIBRATE_ONLY"

    /** 已过开始时刻不提醒，该条提醒不注册。 */
    const val SILENT: String = "SILENT"

    /** 三值全集（校验用）。 */
    val ALL: Set<String> = setOf(CONTINUE, VIBRATE_ONLY, SILENT)
}

/**
 * 提醒方式三值字面量（domain 侧常量，字面量与 03 §2.3 / §2.8 一致）。
 */
object RemindModeValues {

    const val NONE: String = "NONE"
    const val AT_START: String = "AT_START"
    const val AHEAD: String = "AHEAD"

    /** 历史常量：写路径不产生，读取侧按 AHEAD 同档处理（03 §10.6）。 */
    const val CUSTOM: String = "CUSTOM"
}
