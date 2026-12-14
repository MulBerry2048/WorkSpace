package com.workspace.timetable.ui.screens.plan

/**
 * 计划编辑页的表单状态。
 *
 * ============================================================================
 * 为什么拆成多个小 State 类（任务书「已知坑 ①」）
 * ============================================================================
 * 21 号文档 §4.1 列了 **28 个表单字段**，加上 §4.2 的 8 个界面状态共 36 个。运行环境对
 * 单个数据类/构造函数/函数的参数上限约 40 个，一次全塞进一个 `PlanEditUiState` 极易踩线
 * （编译通过、安装成功、一进页面就崩）。因此按「六张卡」的物理分组切成 6 个自治小状态：
 *
 * | 状态类 | 对应卡片 | 字段来源 |
 * |---|---|---|
 * | [PlanTextState] | 卡 1 标题/地点/颜色 | 21 §3.2 |
 * | [PlanTimeState] | 卡 2 日期时间 | 21 §3.3 |
 * | [PlanRepeatState] | 卡 3 重复（五种频率的全部参数） | 21 §3.4 |
 * | [PlanDeliverableState] | 卡 4 交付物 | 21 §3.5 |
 * | [PlanRemindState] | 卡 5 提醒 | 21 §3.6 |
 * | [PlanMetaState] | 卡 6 备注 + 页面级界面状态 | 21 §3.7 / §4.2 |
 *
 * 这样每个类 4~12 个字段，既远低于 40 的上限，也让「切换频率不丢子参数」这件事天然成立：
 * 五种频率的子参数**同时存在于 [PlanRepeatState]**，切频率只是换渲染分支，不清值（21 §5.3）。
 */

/** 卡 1：标题 / 地点 / 颜色（21 §3.2 控件 5–9）。 */
internal data class PlanTextState(
    /** 标题，上限 24 字符（21 §3.2 控件 5）。 */
    val title: String = "",
    /** 地点，上限 20 字符（21 §3.2 控件 6/7）。 */
    val location: String = "",
    /** 色键，七色之一；默认 blue（21 §3.2 控件 9）。 */
    val colorKey: String = DEFAULT_COLOR_KEY,
    /** 随机档标记：只置标记不改色值，保存时结算（21 §3.2 控件 8 / §5.7.4）。 */
    val randomColor: Boolean = false,
    /** 地点行是否处于输入态（21 §5.5 两态）。 */
    val locationEditing: Boolean = false,
    /** 「已获得过焦点」闸门：只在进入输入态时复位（21 §5.5 / §9-20）。 */
    val locationEverFocused: Boolean = false,
) {
    companion object {
        /** 新建默认色（21 §3.2 控件 9「默认 blue」）。 */
        const val DEFAULT_COLOR_KEY: String = "blue"
        /** 标题上限（21 §3.2 控件 5）。 */
        const val TITLE_MAX: Int = 24
        /** 地点上限（21 §3.2 控件 6）。 */
        const val LOCATION_MAX: Int = 20
        /** 备注上限（21 §3.7 控件 42）。 */
        const val NOTE_MAX: Int = 200
    }
}

/** 卡 2：日期时间（21 §3.3 控件 10–16）。 */
internal data class PlanTimeState(
    /** 开始日期，ISO 文本；解析失败回落今天（21 §5.2）。 */
    val startDate: String = "",
    /** 开始时间「HH:mm」，默认 09:00（21 §5.2）。 */
    val startTime: String = "09:00",
    /** 结束开关；新建态默认开（21 §4.1「结束开关 真」）。 */
    val endEnabled: Boolean = true,
    /** 结束日期；开关关闭时保留在状态里但不落库（21 §5.3）。 */
    val endDate: String = "",
    /** 结束时间；不直接落库，只折算进时长（21 §6.3）。 */
    val endTime: String = "10:00",
) {
    /** 时间倒挂判定：开关开 + 结束 ≤ 开始（21 §3.3 三条同时成立）。 */
    val inverted: Boolean
        get() {
            if (!endEnabled) return false
            val sd = PlanFmt.parseDate(startDate)
            val ed = PlanFmt.parseDate(endDate)
            if (sd == null || ed == null) return false
            val sm = PlanFmt.parseHhmm(startTime) ?: return false
            val em = PlanFmt.parseHhmm(endTime) ?: return false
            if (ed.isBefore(sd)) return true
            return ed.isEqual(sd) && em <= sm
        }
}

/**
 * 卡 3：重复 —— **五种频率的全部参数同时在此**。
 *
 * 这是任务书点名的「极易踩 40 参数上限」的地方，所以刻意把每种频率的子参数
 * 平铺成独立字段（而不是一个 `Map<String, Any>` 或 sealed 子状态数组），
 * 好处是：切频率不清值（21 §5.3 / §9-19「频率切换不丢子参数」）。
 */
internal data class PlanRepeatState(
    /** 频率存值，五档公历；**不做农历**（00 §8 / 21 §3.4.1）。 */
    val freq: String = PlanFmt.FREQ_DAILY,

    // ── 每天：间隔 1..30（21 §3.4 控件 18）──
    val dayInterval: Int = 1,

    // ── 每周：星期集合 1..7，空集拦保存（21 §3.4 控件 19）──
    val weekDays: Set<Int> = emptySet(),

    // ── 每月：间隔 1..24（界面 1..30，写库约束到 1..24）、月内日 1..31、缺日处理两档 ──
    val monthInterval: Int = 1,
    val monthDay: Int = 1,
    /** 缺日处理：仅当 monthDay > 28 时渲染（21 §3.4 控件 22）。 */
    val missingDayPolicy: String = PlanFmt.POLICY_LAST_DAY,

    // ── 每年：年重复月 1..12、年重复日 1..31（日借 monthDay 一列存，21 §3.4.1）──
    val yearMonth: Int = 1,
    val yearDay: Int = 1,

    /** 年间隔：界面无入口，保存恒取 1（21 §4.1 / §3.4.1）。 */
    val yearInterval: Int = 1,
) {
    /** 每周一天都没选（21 §3.4 控件 19 / §4.3「每周未选天」）。 */
    val weekEmpty: Boolean get() = freq == PlanFmt.FREQ_WEEKLY && weekDays.isEmpty()

    /** 缺日处理两行是否出现（21 §4.3「缺日处理可见」）。 */
    val missingDayVisible: Boolean
        get() = freq == PlanFmt.FREQ_MONTHLY && monthDay > 28

    /**
     * 落库用的月内日（21 §4.3「落库用的月内日」）：
     * 每月取月内日、每年取年重复日、其余频率写 null。
     */
    val wireMonthDay: Int?
        get() = when (freq) {
            PlanFmt.FREQ_MONTHLY -> monthDay
            PlanFmt.FREQ_YEARLY -> yearDay
            else -> null
        }

    /**
     * 落库用的间隔（21 §6.3 / §9-7）：
     * 每天取天间隔、每月取月间隔、每年取 1、每周取 1、不重复取 1。
     * **不重复也必须写 1 而不是 0**，否则展开算法除零。
     */
    val wireInterval: Int
        get() = when (freq) {
            PlanFmt.FREQ_DAILY -> dayInterval.coerceIn(1, 30)
            PlanFmt.FREQ_MONTHLY -> monthInterval.coerceIn(1, 24)
            else -> 1
        }

    /** 落库用的年重复月（仅每年，21 §6.3）。 */
    val wireYearMonth: Int?
        get() = if (freq == PlanFmt.FREQ_YEARLY) yearMonth.coerceIn(1, 12) else null

    /** 落库用的星期串（仅每周，升序逗号串，21 §6.3）。 */
    val wireByDay: String
        get() = if (freq == PlanFmt.FREQ_WEEKLY) PlanFmt.formatByDay(weekDays) else ""

    /** 预览条可否渲染：不重复时整段不渲染（21 §3.4 控件 25 / §9-23）。 */
    val previewVisible: Boolean get() = freq != PlanFmt.FREQ_NONE
}

/** 卡 4：交付物（21 §3.5 控件 26–33）。 */
internal data class PlanDeliverableState(
    /** 交付物草稿，两组混存，用 [DeliverableModel.type] 区分。 */
    val items: List<DeliverableModel> = emptyList(),
    /** 添加对话框打开时的预选类型；null 表示对话框关闭（21 §4.2）。 */
    val dialogType: String? = null,
    /** 对话框标题缓冲。 */
    val dialogTitle: String = "",
) {
    /** 开始交付物组（21 §3.5：两组必须各自独立计数）。 */
    val startItems: List<DeliverableModel> get() = items.filter { it.isStart }

    /** 结束交付物组。 */
    val endItems: List<DeliverableModel> get() = items.filterNot { it.isStart }

    /** 对话框「添加」按钮可用性：标题非空才可点（21 §7「只有空白则禁用」）。 */
    val canConfirm: Boolean get() = dialogTitle.isNotBlank()
}

/** 卡 5：提醒（21 §3.6 控件 34–41）。 */
internal data class PlanRemindState(
    /** 提醒提前量，八档之一；-1 = 不提醒（21 §3.6.2）。 */
    val aheadMin: Int = -1,
    /** 震动渠道，新建默认真（21 §4.1）。 */
    val vibrate: Boolean = true,
    /** 响铃渠道，新建默认真。 */
    val ring: Boolean = true,
    /** 开始后档位，新建默认 VIBRATE_ONLY（21 §4.1）。 */
    val afterStart: String = PlanFmt.AFTER_VIBRATE_ONLY,
) {
    /** 提醒是否开启：唯一口径是提前量 ≥ 0（21 §9-11）。 */
    val enabled: Boolean get() = aheadMin >= 0

    /** 双渠道全关提示：不为「不提醒」且两个渠道都关时才出现（21 §3.6 控件 39）。 */
    val bothChannelsOff: Boolean get() = enabled && !vibrate && !ring

    /** 副说明联动（21 §3.6.1 四行表）。 */
    val vibrateHint: String
        get() = when {
            !enabled || afterStart == PlanFmt.AFTER_SILENT -> "提醒时让手机震动（开始后不提醒）"
            afterStart == PlanFmt.AFTER_VIBRATE_ONLY -> "提醒时让手机震动（开始后持续震动）"
            else -> "提醒时让手机震动"
        }

    val ringHint: String
        get() = if (enabled && afterStart == PlanFmt.AFTER_CONTINUE) {
            "提醒时响铃"
        } else {
            "提醒时响铃（开始后不再响铃）"
        }

    /** 提前量的人话文案（21 §3.6.2 八档）。 */
    val aheadLabel: String get() = aheadLabelOf(aheadMin)

    companion object {
        /** 八档存值，顺序固定（21 §3.6.2 控件 35）。 */
        val AHEAD_VALUES: List<Int> = listOf(-1, 0, 5, 10, 15, 30, 60, 1440)

        /** 八档文案，与存值一一对应。 */
        val AHEAD_LABELS: List<String> =
            listOf("不提醒", "准时", "5 分钟", "10 分钟", "15 分钟", "30 分钟", "1 小时", "1 天")

        fun aheadLabelOf(minutes: Int): String = when (minutes) {
            -1 -> "不提醒"
            0 -> "准时"
            5 -> "5 分钟"
            10 -> "10 分钟"
            15 -> "15 分钟"
            30 -> "30 分钟"
            60 -> "1 小时"
            1440 -> "1 天"
            else -> if (minutes < 0) "不提醒" else "$minutes 分钟"
        }

        /** 开始后三档存值与文案（21 §3.6.2）。 */
        val AFTER_VALUES: List<String> = listOf(
            PlanFmt.AFTER_SILENT, PlanFmt.AFTER_VIBRATE_ONLY, PlanFmt.AFTER_CONTINUE,
        )
        val AFTER_LABELS: List<String> = listOf("不提醒", "仅震动", "提醒")
    }
}

/**
 * 页面级状态：卡 6 备注 + 21 §4.2 的界面状态 + 三种范围。
 *
 * 单独一类，避免把「表单字段」与「界面开关」混在一个巨型类里。
 */
internal data class PlanMetaState(
    /** 备注，上限 200 字符（21 §3.7）。 */
    val note: String = "",
    /** 加载中（21 §4.1）。 */
    val loading: Boolean = true,
    /** 编辑态：**只由 planId > 0 决定**（21 §5.8 / 00 §8）。 */
    val editMode: Boolean = false,
    /** 实例模式：由 occurrenceDate 非空决定（**空串＝没给**，21 §5.8 / §9-5）。 */
    val instanceMode: Boolean = false,
    /** 实例日期原文，作为例外行日期与拆分点（21 §5.8）。 */
    val occurrenceDate: String = "",
    /** 三种作用范围；null = 未选（21 §4.1「范围 空」）。 */
    val scope: PlanScope? = null,
    /** 有改动，返回时据此弹放弃确认（21 §4.2）。 */
    val dirty: Boolean = false,
    /** 放弃确认框可见。 */
    val discardDialog: Boolean = false,
    /** 全部实例确认框可见。 */
    val allScopeDialog: Boolean = false,
    /** 例外条数：null 表示仍在统计（21 §4.2）。 */
    val instanceCount: Int? = null,
    /** 已保存标志，消费一次后出栈（21 §4.2）。 */
    val saved: Boolean = false,
    /** Toast 文案，null 表示不显示（21 §4.2）。 */
    val toast: String? = null,
    /** 当前弹层目标，null 表示没有弹层（21 §4.2 九个目标）。 */
    val picker: PlanPicker? = null,
    /** 保存进行中，防重入锁（21 §5.7.3）。 */
    val saving: Boolean = false,
) {
    /**
     * 表单可用（21 §4.3）：非实例模式，或实例模式且已选范围。
     * 为假时整片 40% 透明、控件不可点、保存禁用。
     */
    val formEnabled: Boolean
        get() = !instanceMode || scope != null
}

/** 三种编辑范围（21 §4.4 / §5.7.5）。 */
internal enum class PlanScope(val label: String) {
    /** 仅这一次：只写一条例外，规则模板一个字段都不动。 */
    THIS_ONLY("仅这一次"),

    /** 此后全部：拆分系列，历史保留旧规则、未来用新规则。 */
    THIS_AND_FUTURE("此后全部"),

    /** 全部实例：先弹二次确认，确认后先删全部例外再覆盖整行。 */
    ALL("全部实例"),
    ;

    companion object {
        val LABELS: List<String> = entries.map { it.label }

        fun ofIndex(index: Int): PlanScope? = entries.getOrNull(index)
    }
}

/** 九个弹层目标（21 §3.8 / §4.2「当前弹层」）。 */
internal enum class PlanPicker { START_DATE, END_DATE, START_TIME, END_TIME, INTERVAL, MONTH_DAY, YEAR_MONTH, YEAR_DAY, AHEAD }

/**
 * 保存前的校验结果（21 §5.7.1 优先级从上到下，只弹第一条）。
 */
internal enum class PlanBlockReason(val message: String) {
    SCOPE_MISSING("请先选择这次改动的范围"),
    TITLE_EMPTY("请填写标题"),
    WEEK_EMPTY("请至少选择一天"),
    TIME_INVERTED("结束时间必须晚于开始时间"),
    GENERIC("请检查表单"),
}
