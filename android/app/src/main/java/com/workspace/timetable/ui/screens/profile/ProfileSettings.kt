package com.workspace.timetable.ui.screens.profile

/**
 * 用户页对「设置读写」的最小依赖面。
 *
 * 为什么在这里再定义一个接口而不是直接 import 领域层的仓库：本簇（用户与系统簇）的实现
 * 必须能在 eng-b-domain 的 `SettingsStore` / `Repository` 落地之前编译通过并跑起来，
 * 而任务书同时又禁止本成员改 `domain/`。于是把本页**实际用到的那几个键**收成一个窄接口，
 * 由适配层（见 [FakeProfileSettings] 与领域层就位后的真实适配器）注入。
 *
 * 契约缺口已在回报中登记：所需方法与 `临时\契约\data-api.md` 的对齐关系待 eng-b-domain 交付后核对。
 *
 * **写入约定（全局硬约束）**：改设置一律 `INSERT OR REPLACE` 后紧跟 `SELECT` 核对，
 * 不许 `UPDATE`——`UPDATE` 不存在的行会静默成功，写没写进去看不出来。
 * 该约定由真实实现的 SettingsStore 承担；本接口的表达方式保证「写后必有读回」：
 * 写方法一律返回**读回值**而不是 Unit，调用方拿不到读回值就无法把界面置为成功。
 */
interface ProfileSettingsSource {

    /** 读一个字符串键；缺失返回 null。 */
    suspend fun getString(key: String): String?

    /**
     * 写字符串键并**读回核对**。
     *
     * @return 读回值；与写入值不一致时抛异常（由调用方转成「保存失败，请重试」提示，
     *   界面不回滚——40 §6.4「写失败：界面保持新值、只弹提示，不回滚」）。
     */
    suspend fun putStringVerified(key: String, value: String): String

    /** 读一个布尔键；缺失返回 [default]。 */
    suspend fun getBoolean(key: String, default: Boolean): Boolean

    /** 写布尔键并读回核对。 */
    suspend fun putBooleanVerified(key: String, value: Boolean): Boolean

    /** 读一个整型键；缺失或解析失败返回 [default]。 */
    suspend fun getInt(key: String, default: Int): Int

    /** 写整型键并读回核对。 */
    suspend fun putIntVerified(key: String, value: Int): Int
}

/**
 * 本簇用到的全部存储键。**键名字面量只在这里出现一次**（40 §6.1、41 §6.1、42 §6.1、43 §6.1）。
 *
 * 与 `core.AppInfo` 的分工：`AppInfo` 管版本号门面，本对象管存储键名，两者不重叠。
 */
object ProfileKeys {
    // ── 用户页资料三键（40 §6.1）────────────────────────────────────────
    /** 昵称。出厂**不预置**。写入来源标记 `profile`。 */
    const val PROFILE_NAME = "app.profile.name"

    /**
     * 签名。出厂**不预置**。
     *
     * 原实现「无写入点，只读取」（40 §6.1）；按 00 §8 的「必须补齐」要求，
     * 重建时补齐编辑流，因此本页成为它的写入点。
     */
    const val PROFILE_SIGNATURE = "app.profile.signature"

    /** 头像文件 URI。选图裁切成功后写入；删除头像时写入空串。 */
    const val PROFILE_AVATAR_URI = "app.profile.avatarUri"

    // ── 本页只读的键 ─────────────────────────────────────────────────
    /** 每周起始日：决定「本周」的起点。读不到按周一（1）处理（40 §6.2）。 */
    fun weekStartDay(timetableId: Long): String = "timetable.$timetableId.weekStartDay"

    // ── 设置首页读取的键（41 §6.2）──────────────────────────────────────
    /** 待办默认提前提醒分钟数；读不到 15。 */
    const val TODO_DEFAULT_REMIND_AHEAD = "todo.defaultRemindAhead"

    /** 主题模式；读不到 `follow_system`。 */
    const val THEME_MODE = "app.themeMode"

    /** 自动检查更新；读不到真。 */
    const val CHECK_UPDATE = "app.checkUpdate"

    /** 教务模块启用键前缀；读不到视为开（默认 true）。 */
    fun eduEnabled(moduleId: String): String = "edu.enabled.$moduleId"

    // ── 外观设置的九项（42 §6.1）────────────────────────────────────────
    /** 字号跟随系统。 */
    const val FONT_FOLLOW_SYSTEM = "ui.fontFollowSystem"

    /** 振动反馈。 */
    const val VIBRATION = "app.vibration"

    /** 显示「课程表」页签。 */
    const val NAV_TAB_COURSE = "ui.navTabs.course"

    /** 显示「计划日程」页签。 */
    const val NAV_TAB_PLAN = "ui.navTabs.plan"

    /** 显示「待办」页签。 */
    const val NAV_TAB_TODO = "ui.navTabs.todo"

    /**
     * 显示「用户」页签。
     *
     * **恒为真，本页不写**（42 §6.1 末行、§9 第 15 条）。声明出来只为把「这个键存在但不归本页管」
     * 这件事写在代码里，避免后来的人以为漏了一个开关。
     */
    const val NAV_TAB_PROFILE = "ui.navTabs.profile"

    /** 切换课表动画档位。 */
    const val SWITCH_ANIM = "ui.switchAnim"

    /** 切换周次动画。 */
    const val WEEK_ANIM = "ui.weekAnim"

    /** 刻度显示间隔（分钟）。 */
    const val TIMELINE_TICK = "ui.timelineTick"

    // ── 数据管理的键（43 §6.1）──────────────────────────────────────────
    /** 上次备份时刻，毫秒字符串。 */
    const val LAST_BACKUP_AT = "app.lastBackupAt"

    /** 自动备份开关，默认真。 */
    const val AUTO_BACKUP = "app.autoBackup"

    /** 自动备份频率，缺省 `weekly`。 */
    const val AUTO_BACKUP_FREQ = "app.autoBackupFreq"

    /** 恢复前自动备份当前数据，默认真。 */
    const val BACKUP_BEFORE_RESTORE = "app.backupBeforeRestore"

    /** 自动备份频率取值：每天。 */
    const val FREQ_DAILY = "daily"

    /** 自动备份频率取值：每周（默认）。 */
    const val FREQ_WEEKLY = "weekly"

    // ── 出厂默认值（41 §3.1 / 42 §6.1 / 43 §4.1）────────────────────────
    /** 主题出厂默认。 */
    const val DEFAULT_THEME_MODE = "follow_system"

    /** 待办默认提前提醒出厂值：15 分钟。 */
    const val DEFAULT_REMIND_AHEAD = 15

    /** 刻度间隔出厂值：30 分钟。 */
    const val DEFAULT_TIMELINE_TICK = 30

    /** 切换课表动画出厂值：滑动 + 淡入。 */
    const val DEFAULT_SWITCH_ANIM = "slide_fade"
}

/**
 * 领域层设置存储就位之前的**假数据实现**（内存表）。
 *
 * 真实实现（`SettingsStore` + Room）由 eng-b-domain 交付；本类在它就位前让本簇可编译、可跑通、
 * 可装机点开看界面。**假数据位置集中在此文件**，回报中已显式标注。
 *
 * 语义刻意与真实实现对齐：
 *  - 写方法返回读回值，读回不一致即抛异常（等价于 INSERT OR REPLACE 后的 SELECT 核对失败）；
 *  - 读缺失键时给出与文档一致的出厂默认，而不是 null 让页面自己猜。
 */
class FakeProfileSettings(
    initial: Map<String, String> = emptyMap(),
) : ProfileSettingsSource {

    private val store: MutableMap<String, String> = LinkedHashMap(initial)

    /** 供界面调试与回报核对：当前全部键值。 */
    fun snapshot(): Map<String, String> = LinkedHashMap(store)

    override suspend fun getString(key: String): String? = store[key]

    override suspend fun putStringVerified(key: String, value: String): String {
        store[key] = value
        val readBack = store[key]
        check(readBack == value) { "写入 $key 后读回不一致：期望 $value，实际 $readBack" }
        return readBack
    }

    override suspend fun getBoolean(key: String, default: Boolean): Boolean {
        val raw = store[key] ?: return default
        return when (raw.trim().lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> default
        }
    }

    override suspend fun putBooleanVerified(key: String, value: Boolean): Boolean {
        val text = if (value) "true" else "false"
        store[key] = text
        val readBack = store[key]?.trim()?.lowercase() == "true"
        check(readBack == value) { "写入 $key 后读回不一致：期望 $value，实际 $readBack" }
        return readBack
    }

    override suspend fun getInt(key: String, default: Int): Int =
        store[key]?.trim()?.toIntOrNull() ?: default

    override suspend fun putIntVerified(key: String, value: Int): Int {
        store[key] = value.toString()
        val readBack = store[key]?.trim()?.toIntOrNull()
        check(readBack == value) { "写入 $key 后读回不一致：期望 $value，实际 $readBack" }
        return value
    }
}
