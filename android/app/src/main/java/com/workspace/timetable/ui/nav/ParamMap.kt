package com.workspace.timetable.ui.nav

/**
 * 参数校验与兜底的**统一入口**（02 §7）。所有函数都遵守同一条铁律：
 *
 * > 非法输入一律返回兜底值，**绝不抛异常**。
 *
 * 原因（02 §9 第 18 条）：这类输入来自通知地址与外部文件，不受应用控制；
 * 一条畸形地址或一条坏数据让页面崩掉，比「点不开」糟得多。
 *
 * ## 「有默认值」≠「调用方给过值」
 *
 * 框架在构建返回栈条目时会把路由字段的**默认值一并写进条目**，所以页面侧
 * 「读出来不是空」恒成立。把默认值当成用户意图，会出现「编辑任何一条记录都进
 * 实例模式」「复制时把所有周都改掉」这类错误（02 §7.1 硬规则、§9 第 19 条）。
 * 因此本文件的判定口径统一为：**空串 / 0 / 负数视为没给**。
 */
object ParamMap {

    // ── Long 类（实体指针）──────────────────────────────────────────────────

    /**
     * 实体指针解析（`courseId`、`timetableId`、`scheduleId`、`planId`、`todoId`、
     * `projectId`、`sourceCourseId`、`ownerProjectId`）。
     *
     * 全部是 Long，`0` 一律表示「没给 / 不指定」；**不得用 -1 或 null 表达同一含义**
     * （02 §3.1）。负数按 0 处理（02 §7.2）。
     */
    fun pointer(raw: String?): Long {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return 0L
        val v = trimmed.toLongOrNull() ?: return 0L // 非数字 → 0，禁止抛异常、禁止取 -1
        return if (v < 0L) 0L else v
    }

    // ── Int 类（数值）───────────────────────────────────────────────────────

    /**
     * 数值解析（`weekNumber`、`weekOfContext`、`weekDay`、`year`）。
     *
     * 缺失 / 非数字 / 负数一律 0，0 表示「不指定 / 用当前值」（02 §7.2）。
     */
    fun number(raw: String?): Int {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return 0
        val v = trimmed.toIntOrNull() ?: return 0
        return if (v < 0) 0 else v
    }

    // ── 日期（yyyy-MM-dd）───────────────────────────────────────────────────

    /**
     * 日期串是否可用。格式固定 `yyyy-MM-dd`，**解析失败按「没给」处理**。
     *
     * 只做格式与月日范围校验，不引入 java.time（本文件的调用方可能在任何线程、
     * 任何 SDK 级别调用，且深链解析发生在导航图构建之前）。
     *
     * @return `true` 表示可用；`false` 表示按「缺失」同一处理。
     */
    fun isIsoDate(raw: String?): Boolean {
        val s = raw?.trim().orEmpty()
        if (s.length != 10) return false
        if (s[4] != '-' || s[7] != '-') return false
        val year = s.substring(0, 4).toIntOrNull() ?: return false
        val month = s.substring(5, 7).toIntOrNull() ?: return false
        val day = s.substring(8, 10).toIntOrNull() ?: return false
        if (year < 1 || month !in 1..12 || day !in 1..31) return false
        val maxDay = when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            else -> if (isLeapYear(year)) 29 else 28
        }
        return day <= maxDay
    }

    private fun isLeapYear(year: Int): Boolean =
        (year % 4 == 0 && year % 100 != 0) || year % 400 == 0

    /**
     * 日期串兜底：合法就用原值，不合法返回 `fallback`。
     *
     * 各字段的 fallback 不同（02 §7.2）：`defaultDate` → 今天；
     * `viewDate` → 先沿用会话记忆再退回今天（这一层由调用方传入）；
     * `occurrenceDate` → 整条规则（空串）；`anchorDate` → 忽略（空串）。
     */
    fun dateOr(raw: String?, fallback: String): String =
        if (isIsoDate(raw)) raw!!.trim() else fallback

    // ── 枚举式字符串（白名单）───────────────────────────────────────────────

    /**
     * 枚举式字符串白名单校验。
     *
     * 不在白名单 → 落到该参数的默认值；**大小写不符（`EDIT`、`Appearance`）按
     * 「不在白名单」处理，不得自动转小写去猜用户意思**（02 §7.2）。
     */
    fun flag(raw: String?, allowed: Set<String>, default: String): String {
        val s = raw?.trim().orEmpty()
        return if (s in allowed) s else default
    }

    /** `mode` 白名单：`create` / `edit`，默认 `create`。 */
    private val MODES = setOf("create", "edit")

    /** `mode` 兜底。 */
    fun mode(raw: String?): String = flag(raw, MODES, "create")

    /** `scope` 白名单：`thisWeek` / `allWeeks`；空串按 `allWeeks`（02 §7.2）。 */
    private val SCOPES = setOf("thisWeek", "allWeeks")

    /** `scope` 兜底：空串与非法值都落 `allWeeks`。 */
    fun scope(raw: String?): String = flag(raw, SCOPES, "allWeeks")

    /** 学校列表页 `from` 白名单：`import`（选校）/ `manage`（管理），默认 `import`。 */
    private val SCHOOL_SOURCES = setOf("import", "manage")

    /** 学校列表页 `from` 兜底。 */
    fun schoolFrom(raw: String?): String = flag(raw, SCHOOL_SOURCES, "import")

    /**
     * 其余设置页 `from` 白名单。
     *
     * 注意：这四个页面的 `from` 都是「声明保留但不消费」，白名单只用于
     * 入口语义的记录，不驱动任何显示（01 §3.1、00 §8）。
     */
    private val SETTINGS_SOURCES = setOf("settings", "plan-list", "todo-list", "appearance")

    /** 其余设置页 `from` 兜底：不在白名单一律 `settings`（02 §7.2）。 */
    fun settingsFrom(raw: String?): String = flag(raw, SETTINGS_SOURCES, "settings")

    /** 数据管理页 `tab` 白名单。 */
    private val DATA_TABS = setOf("backup")

    /** 数据管理页 `tab` 兜底：`backup`（02 §7.2）。 */
    fun dataTab(raw: String?): String = flag(raw, DATA_TABS, "backup")

    /** 导入页 `defaultSource` 白名单。 */
    private val IMPORT_SOURCES = setOf("FILE", "CSV", "BACKUP", "EDU", "SHARE")

    /** 导入页 `defaultSource` 兜底：`FILE`（02 §7.2）。 */
    fun defaultSource(raw: String?): String = flag(raw, IMPORT_SOURCES, "FILE")

    /** 导入页 `returnTo` 白名单。 */
    private val RETURN_TARGETS = setOf("course")

    /** 导入页 `returnTo` 兜底：`course`（02 §7.2）。 */
    fun returnTo(raw: String?): String = flag(raw, RETURN_TARGETS, "course")

    /** 计划页 `filter` 白名单。 */
    private val PLAN_FILTERS = setOf("ALL")

    /** 计划页 `filter` 兜底：`ALL`（02 §7.2）。 */
    fun planFilter(raw: String?): String = flag(raw, PLAN_FILTERS, "ALL")

    /** 课表设置页 `anchor` 白名单：只有 `appearance` 一个取值算数。 */
    private val ANCHORS = setOf("appearance")

    /** 课表设置页 `anchor` 兜底：空串 = 不定位（02 §7.2）。 */
    fun anchor(raw: String?): String = flag(raw, ANCHORS, "")

    // ── 组合判定（02 §7.2 的几条跨字段规则）─────────────────────────────────

    /**
     * 编辑态判定。02 §3 说「`courseId > 0` 与 `mode = edit` 任一成立即视为编辑态」，
     * 而 02 §7.2 又规定「`mode = edit` 但指针为 0 时按**新建**处理」——两条合起来
     * 的净效果只有一句：
     *
     * > **编辑态由实体指针是否大于 0 决定，`mode` 不改变它。**
     *
     * 指针为 0 时无论 `mode` 写什么都进新建态（不加载任何已有记录，保存走新增）；
     * 指针大于 0 时无论 `mode` 写什么都进编辑态（记录存在，当然要编辑它）。
     * 这条口径对课程 / 计划 / 待办 / 时间表四个实体共用。
     */
    @Suppress("UNUSED_PARAMETER")
    fun isEditMode(entityPointer: Long, mode: String?): Boolean = entityPointer > 0L
}
