package com.workspace.timetable.data.db.entity

/**
 * 设置键空间的唯一常量表（03 §2.10 逐条落全）。
 *
 * 前缀共 8 类：`app.` / `ui.` / `todo.` / `plan.` / `reminder.` / `timetable.` / `course.` / `defaultTemp.`
 *
 * **两处 id 空间不得混用**（03 §10.4 第 59、60、64 条）：
 * - `timetable.<timetableId>.*` 的 `<id>` 是**时间表** id；
 * - `ui.currentWeek.<scheduleId>` 的 `<scheduleId>` 是**课表** id；
 * - `app.currentTimetableId` 存的是**时间表** id（键名叫 timetable 就别塞课表 id）。
 */
object SettingKeys {

    // ─────────────────────────────── 应用级
    const val APP_THEME_MODE = "app.themeMode"
    const val APP_VIBRATION = "app.vibration"
    const val APP_CHECK_UPDATE = "app.checkUpdate"
    const val APP_FIRST_LAUNCH_DONE = "app.firstLaunchDone"

    /** 当前选中的**时间表**主键，注意不是课表主键。 */
    const val APP_CURRENT_TIMETABLE_ID = "app.currentTimetableId"

    const val APP_PROFILE_NAME = "app.profile.name"
    const val APP_PROFILE_SIGNATURE = "app.profile.signature"

    /** 头像 Uri；空串表示清除。 */
    const val APP_PROFILE_AVATAR_URI = "app.profile.avatarUri"

    /** 上次备份时刻，十进制 epoch 毫秒。 */
    const val APP_LAST_BACKUP_AT = "app.lastBackupAt"
    const val APP_AUTO_BACKUP = "app.autoBackup"
    const val APP_AUTO_BACKUP_FREQ = "app.autoBackupFreq"
    const val APP_BACKUP_BEFORE_RESTORE = "app.backupBeforeRestore"

    /** 最近一次自动备份失败原因。 */
    const val APP_AUTO_BACKUP_ERROR = "app.autoBackupError"

    // ─────────────────────────────── 界面级
    const val UI_NAV_TABS_COURSE = "ui.navTabs.course"
    const val UI_NAV_TABS_PLAN = "ui.navTabs.plan"
    const val UI_NAV_TABS_TODO = "ui.navTabs.todo"

    /** 用户页恒为 "true"，不允许关（02 §2.5）。 */
    const val UI_NAV_TABS_PROFILE = "ui.navTabs.profile"

    const val UI_FONT_FOLLOW_SYSTEM = "ui.fontFollowSystem"

    /** 页面切换动画三档：none / fade / slide_fade。 */
    const val UI_SWITCH_ANIM = "ui.switchAnim"

    const val UI_WEEK_ANIM = "ui.weekAnim"

    /** 时间轴刻度间隔，分钟："15" / "30" / "60"。 */
    const val UI_TIMELINE_TICK = "ui.timelineTick"

    /** 某页某条分割条的比例，十进制小数。 */
    fun uiSplitter(page: String, index: Int): String = "ui.splitter.$page.$index"

    /** 工程详情页某分区是否折叠。 */
    fun uiProjectCollapse(projectId: Long, zone: String): String =
        "ui.projectCollapse.$projectId.$zone"

    /**
     * 某张课表的当前周，十进制周号；读取不到时回落第 1 周。
     *
     * **当前周只有一处写入口**（03 §10.4 第 63 条）：设置页与课表手势各写一份会导致
     * 「设置页改成第 8 周、返回课表仍停在第 3 周」。
     */
    fun uiCurrentWeek(scheduleId: Long): String = "ui.currentWeek.$scheduleId"

    // ─────────────────────────────── 待办
    /** 待办默认排序档：CREATED / DUE / DATE。 */
    const val TODO_DEFAULT_SORT = "todo.defaultSort"
    const val TODO_SHOW_DONE = "todo.showDone"
    const val TODO_AUTO_COLLAPSE = "todo.autoCollapse"

    /** 时间轴一屏时长，小时："6" / "12" / "24"。 */
    const val TODO_DEFAULT_TIMELINE_HOURS = "todo.defaultTimelineHours"
    const val TODO_SHOW_NOW_LINE = "todo.showNowLine"
    const val TODO_SHOW_COURSE_BLOCK = "todo.showCourseBlock"

    /** 列表与下区的比例，十进制小数。 */
    const val TODO_SPLITTER_RATIO = "todo.splitterRatio"

    /** 时间轴在剩余空间里的比例，与上一个键是两个独立的量。 */
    const val TODO_SPLITTER_RATIO_B = "todo.splitterRatioB"

    /** 新建待办的默认提前量，分钟："5" / "10" / "15" / "30"。 */
    const val TODO_DEFAULT_REMIND_AHEAD = "todo.defaultRemindAhead"

    /** 时间轴事件块最小高度，十进制整数。 */
    const val TODO_EVENT_MIN_HEIGHT = "todo.eventMinHeight"

    // ─────────────────────────────── 计划日程
    /** 新建计划默认时长，分钟，十进制整数。 */
    const val PLAN_DEFAULT_DURATION = "plan.defaultDuration"

    /** 新建计划默认提前量，分钟，十进制整数（-1 表示不提醒）。 */
    const val PLAN_DEFAULT_REMIND_AHEAD = "plan.defaultRemindAhead"

    /** 新建计划默认重复频率：NONE / DAILY / WEEKLY / MONTHLY / YEARLY。 */
    const val PLAN_DEFAULT_REPEAT = "plan.defaultRepeat"

    const val PLAN_FALL_ON_SELECTED_DAY = "plan.fallOnSelectedDay"
    const val PLAN_OVERLAP_SIDE_BY_SIDE = "plan.overlapSideBySide"
    const val PLAN_ALL_DAY_TOP = "plan.allDayTop"
    const val PLAN_SHOW_LOCATION = "plan.showLocation"

    /** 计划默认排序档：DEADLINE / PROGRESS / CREATED。 */
    const val PLAN_DEFAULT_SORT = "plan.defaultSort"
    const val PLAN_SHOW_PROGRESS = "plan.showProgress"
    const val PLAN_AUTO_PROGRESS = "plan.autoProgress"

    // ─────────────────────────────── 提醒
    const val REMINDER_MASTER = "reminder.master"

    /** 全局「开始后不响铃」默认值。 */
    const val REMINDER_NO_RING_AFTER_START = "reminder.noRingAfterStart"

    /** 延后提醒间隔，分钟："5" / "10" / "15" / "30"。 */
    const val REMINDER_SNOOZE_INTERVAL = "reminder.snoozeInterval"

    // ─────────────────────────────── 课表级（键里必须是**时间表** id）
    /** 该时间表的开学日 `yyyy-MM-dd`；决定第几周。 */
    fun timetableStartDate(timetableId: Long): String = "timetable.$timetableId.startDate"

    fun timetableWeekStartDay(timetableId: Long): String = "timetable.$timetableId.weekStartDay"
    fun timetableShowSaturday(timetableId: Long): String = "timetable.$timetableId.showSaturday"
    fun timetableShowSunday(timetableId: Long): String = "timetable.$timetableId.showSunday"
    fun timetableShowNonCurrentWeek(timetableId: Long): String =
        "timetable.$timetableId.showNonCurrentWeek"

    /** 网格线可见："0" 表示关，其余或缺省表示开。 */
    fun timetableGridLine(timetableId: Long): String = "timetable.$timetableId.gridLine"

    fun timetableWeekSwitchMode(timetableId: Long): String = "timetable.$timetableId.weekSwitchMode"
    fun timetableGestureAxes(timetableId: Long): String = "timetable.$timetableId.gestureAxes"

    /** 网格行高，单位 dp，十进制整数。 */
    fun timetableGridHeight(timetableId: Long): String = "timetable.$timetableId.gridHeight"

    /** 课程块圆角，单位 dp，十进制整数。 */
    fun timetableGridRadius(timetableId: Long): String = "timetable.$timetableId.gridRadius"

    /** 课程块字号，单位 sp，十进制整数。 */
    fun timetableGridTextSize(timetableId: Long): String = "timetable.$timetableId.gridTextSize"

    /** 课程块不透明度，0~100，十进制整数。 */
    fun timetableGridOpacity(timetableId: Long): String = "timetable.$timetableId.gridOpacity"

    /** 网格背景色，颜色键。 */
    fun timetableBgColorKey(timetableId: Long): String = "timetable.$timetableId.bgColorKey"

    /** 文字颜色方案序号，十进制整数。 */
    fun timetableTextColorOption(timetableId: Long): String =
        "timetable.$timetableId.textColorOption"

    fun timetableShowPeriodTime(timetableId: Long): String =
        "timetable.$timetableId.showPeriodTime"

    /** 课表设置「更多」分区展开态。 */
    fun timetableMoreOpen(timetableId: Long): String = "timetable.$timetableId.moreOpen"

    fun timetableGridBottomSpacer(timetableId: Long): String =
        "timetable.$timetableId.gridBottomSpacer"

    /** 是否固定上课时长；不落库会让手工排好的逐节时间被重算覆盖。 */
    fun timetableFixedDuration(timetableId: Long): String =
        "timetable.$timetableId.fixedDuration"

    /** 仅作事件载荷出现，不作为值读取：节假日变化通知的键名。 */
    fun timetableHolidaysEvent(timetableId: Long): String = "timetable.$timetableId.holidays"

    /** 仅作事件载荷出现：节次变化通知的键名，值为节数。 */
    fun timetablePeriodsEvent(timetableId: Long): String = "timetable.$timetableId.periods"

    // ─────────────────────────────── 课程 / 临时快照
    /** 上次保存课程用过的颜色键；新建课程默认取它，必须归一化否则会传染灰色。 */
    const val COURSE_LAST_COLOR_KEY = "course.lastColorKey"

    /** 计划设置页的「存为默认」快照，序列化文本。 */
    const val DEFAULT_TEMP_P18 = "defaultTemp.P-18"

    /** 待办设置页的「存为默认」快照。 */
    const val DEFAULT_TEMP_P19 = "defaultTemp.P-19"

    /** 外观设置页的「存为默认」快照。 */
    const val DEFAULT_TEMP_P20 = "defaultTemp.P-20"

    /** 五个键前缀，供「恢复默认」按域统计差异项（41 §6 的四个域 + 课表域）。 */
    const val PREFIX_APP = "app."
    const val PREFIX_UI = "ui."
    const val PREFIX_TODO = "todo."
    const val PREFIX_PLAN = "plan."
    const val PREFIX_REMINDER = "reminder."
    const val PREFIX_TIMETABLE = "timetable."
    const val PREFIX_COURSE = "course."
    const val PREFIX_DEFAULT_TEMP = "defaultTemp."
}
