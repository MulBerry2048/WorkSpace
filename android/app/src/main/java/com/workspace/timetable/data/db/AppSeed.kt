package com.workspace.timetable.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import com.workspace.timetable.data.db.entity.SettingKeys

/**
 * 出厂设置种子（03 §11.6，33 个键逐条落全）。
 *
 * ### 三条规则
 * 1. **只在建库回调 `onCreate` 里执行一次**。用户删光课表后再启动不会重新种。
 * 2. **不预置课表、不预置节次行**：课表级键与当前周键由用户建成第一张课表时再写。
 *    预置会让用户永远看不到空态，也就没有入口知道自己该建课表（03 §11.7 第 18 条）。
 * 3. **「恢复默认设置」必须复用这张表**（[entries]），不得在页面上另抄一份——
 *    抄一份会让「恢复默认」把值改回更早的字面量（03 §11.7 第 19 条）。
 *
 * 写入方式「存在即跳过」：用 `INSERT OR IGNORE`，所以重复执行幂等。
 */
object AppSeed {

    /**
     * 33 个出厂设置键值对，域分组与 03 §11.6 一致。
     *
     * 顺序即写入顺序（`updatedAt` 取种入那一刻的毫秒值，顺序不影响语义）。
     */
    val entries: List<Pair<String, String>> = listOf(
        // ── 应用级（4）──
        SettingKeys.APP_THEME_MODE to "follow_system",
        SettingKeys.APP_VIBRATION to "true",
        SettingKeys.APP_CHECK_UPDATE to "true",
        SettingKeys.APP_FIRST_LAUNCH_DONE to "false",

        // ── 界面级（8）──
        SettingKeys.UI_NAV_TABS_COURSE to "true",
        SettingKeys.UI_NAV_TABS_PLAN to "true",
        SettingKeys.UI_NAV_TABS_TODO to "true",
        SettingKeys.UI_NAV_TABS_PROFILE to "true",
        SettingKeys.UI_FONT_FOLLOW_SYSTEM to "true",
        SettingKeys.UI_SWITCH_ANIM to "slide_fade",
        SettingKeys.UI_WEEK_ANIM to "true",
        SettingKeys.UI_TIMELINE_TICK to "30",

        // ── 待办（8）──
        SettingKeys.TODO_DEFAULT_SORT to "CREATED",
        SettingKeys.TODO_SHOW_DONE to "true",
        SettingKeys.TODO_AUTO_COLLAPSE to "true",
        SettingKeys.TODO_DEFAULT_TIMELINE_HOURS to "24",
        SettingKeys.TODO_SHOW_NOW_LINE to "true",
        SettingKeys.TODO_SHOW_COURSE_BLOCK to "true",
        SettingKeys.TODO_SPLITTER_RATIO to "0.60",
        SettingKeys.TODO_DEFAULT_REMIND_AHEAD to "15",

        // ── 计划日程（10）──
        SettingKeys.PLAN_DEFAULT_DURATION to "60",
        SettingKeys.PLAN_DEFAULT_REMIND_AHEAD to "15",
        SettingKeys.PLAN_DEFAULT_REPEAT to "NONE",
        SettingKeys.PLAN_FALL_ON_SELECTED_DAY to "false",
        SettingKeys.PLAN_OVERLAP_SIDE_BY_SIDE to "true",
        SettingKeys.PLAN_ALL_DAY_TOP to "true",
        SettingKeys.PLAN_SHOW_LOCATION to "true",
        SettingKeys.PLAN_DEFAULT_SORT to "DEADLINE",
        SettingKeys.PLAN_SHOW_PROGRESS to "true",
        SettingKeys.PLAN_AUTO_PROGRESS to "true",

        // ── 提醒（3）──
        SettingKeys.REMINDER_MASTER to "true",
        SettingKeys.REMINDER_NO_RING_AFTER_START to "true",
        SettingKeys.REMINDER_SNOOZE_INTERVAL to "15",
    )

    /** 种子键总数（03 §11.6 合计 33）。供断言测试钉住，防止后来人删项。 */
    const val SEED_KEY_COUNT: Int = 33

    /**
     * 把种子写进 setting 表。**存在即跳过**，因此可重复执行。
     *
     * 直接走 SQL 而不是 DAO：这是建库回调（`onCreate`）里同步执行的，
     * 此时 Room 的 DAO 还没准备好。
     */
    fun seed(db: SupportSQLiteDatabase, now: Long = System.currentTimeMillis()) {
        entries.forEach { (key, value) ->
            db.execSQL(
                "INSERT OR IGNORE INTO `setting` (`key`, `value`, `updatedAt`) VALUES (?, ?, ?)",
                arrayOf<Any>(key, value, now),
            )
        }
    }
}
