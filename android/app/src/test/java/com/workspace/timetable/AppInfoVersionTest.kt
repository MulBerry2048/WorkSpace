package com.workspace.timetable

import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.data.db.entity.CourseEntity
import com.workspace.timetable.data.db.entity.ScheduleEntity
import com.workspace.timetable.data.db.entity.TimetableEntity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 版本与常量一致性断言。
 *
 * 钉住三件事（03 §11.7 第 3 条）：
 * 1. 构建产物里的 versionCode 与版本号是硬约束值（日期码 26121401 / 0.0.1-alpha），
 *    改动必须经用户审批，本测试是防止「顺手改一版」的闸门；
 * 2. 完整版本串的末段形状 `_<阶段>` 可被关于页正则 `_([A-Za-z]+)$` 收尾匹配；
 * 3. 数据库 schema 版本常量等于 8，且实体默认值与文档默认值一致。
 *
 * ### 为什么方法名全用 ASCII，不用中文反引号
 *
 * 原先方法名是 Kotlin 的反引号中文（例如 `` `versionCode 是日期码 26121401` ``），
 * 在 Windows + 默认 GBK 区域设置下会导致 JUnit 5 装载测试类失败，症状是：
 * ```
 * Could not execute test class 'com.workspace.timetable.AppInfoVersionTest'
 * Caused by: java.lang.ClassNotFoundException: com.workspace.timetable.AppInfoVersionTest
 * ```
 * 极具误导性——类明明编译出来了（`javap` 能看到全部方法），却在运行期「找不到」。
 * 用 `javap` 一照就露馅：方法签名里的中文是乱码，JUnit 5 按名字反射时失配。
 *
 * 结论：**测试方法名一律 ASCII**，中文说明写进 `@DisplayName` 或注释里。
 * 断言消息可以用中文（那是运行时字符串，不参与装载）。
 */
class AppInfoVersionTest {

    @Test
    fun versionCode_isDateCode_26121401_notSemanticFormula101() {
        assertEquals(26121401, BuildConfig.VERSION_CODE)
    }

    @Test
    fun versionName_isStrictly_0_0_1_alpha() {
        assertEquals("0.0.1-alpha", BuildConfig.VERSION_NAME)
        assertEquals("v0.0.1-alpha", AppInfo.VERSION_DISPLAY)
    }

    /**
     * 完整版本串的形状。
     *
     * **不得断言具体日期**：`APP_VERSION_FULL` 的日期段由 `build.gradle.kts` 用
     * `SimpleDateFormat("yyMMdd").format(Date())` 在**构建当天**生成，把日期写死会让
     * 第二天（乃至以后每一次）构建必然红——这是典型的「噪音测试」，
     * 一旦有人习惯性忽略它，真正的版本号漂移就再也拦不住。
     *
     * 因此这里只钉**形状**：`<6 位数字日期>_v<主>.<次>.<修订>_<阶段>`，
     * 且日期段必须是合法日历日（`yyMMdd` 能被解析，"261332" 这种非法值要拦下）。
     *
     * 版本号本身（`0.0.1-alpha`）仍由 [versionName_isStrictly_0_0_1_alpha] 逐字钉住，
     * 版本码仍由 [versionCode_isDateCode_26121401_notSemanticFormula101] 钉住——
     * 该拦的硬约束一个没松，松掉的只是「构建日期」这个每天都变的量。
     */
    @Test
    fun versionFull_endsWithUnderscoreStage_andMatchesAboutPageRegex() {
        val full = AppInfo.VERSION_FULL

        // AboutViewModel 的口径：..._([A-Za-z]+)$ 收尾
        val regex = Regex("""^(\d{6})_v(\d+\.\d+\.\d+)_([A-Za-z]+)$""")
        val match = regex.matchEntire(full)
        assertTrue(match != null, "完整版本串形状不符，关于页会显示 ?? 与「未知」徽标：$full")
        assertEquals("alpha", match!!.groupValues[3])

        // 日期段必须是合法日历日（yyMMdd）。写死具体日期会在次日必红，只校验可解析性。
        val dateDigits = match.groupValues[1]
        val parsed = runCatching {
            java.time.LocalDate.parse(
                "20${dateDigits.substring(0, 2)}-" +
                    "${dateDigits.substring(2, 4)}-${dateDigits.substring(4, 6)}",
            )
        }.getOrNull()
        assertTrue(parsed != null, "版本串里的日期段不是合法日历日（yyMMdd）：$dateDigits")

        // 版本号部分必须与 VERSION_NAME 同源（防两处各写一份漂移）。
        // 口径：VERSION_FULL = <yyMMdd>_v<主>.<次>.<修订>_<阶段>，
        //       VERSION_NAME = <主>.<次>.<修订>-<阶段>，
        // 因此「VERSION_NAME 把最后一个 '-' 换成 '_'」应等于「版本号段 + '_' + 阶段段」。
        assertEquals(
            AppInfo.VERSION_NAME.replaceFirst("-", "_"),
            match.groupValues[2] + "_" + match.groupValues[3],
            "版本串里的版本号/阶段与 VERSION_NAME 不同源：$full vs ${AppInfo.VERSION_NAME}",
        )
    }

    @Test
    fun buildStage_matchesFullSuffix_andBuildNoIsZero() {
        assertEquals("alpha", AppInfo.BUILD_STAGE)
        assertEquals(0, AppInfo.BUILD_NO)
        assertTrue(AppInfo.VERSION_FULL.endsWith("_${AppInfo.BUILD_STAGE}"))
    }

    @Test
    fun dbVersionConstant_is8() {
        assertEquals(8, AppInfo.DB_VERSION)
    }

    @Test
    fun dbName_is_workspace_db() {
        assertEquals("workspace.db", AppInfo.DB_NAME)
    }

    @Test
    fun timetableDefaults_matchDocument() {
        val timetable = TimetableEntity(name = "默认时间表", createdAt = 0L)
        assertEquals(13, timetable.periodCount)
        assertEquals(45, timetable.periodDurationMin)
        assertEquals(5, timetable.breakMin)
        assertFalse(timetable.isDefault)
    }

    @Test
    fun scheduleDefaults_matchDocument() {
        val schedule = ScheduleEntity(name = "我的课表", timetableId = 1L, createdAt = 0L)
        assertEquals(19, schedule.semesterWeeks)
        assertEquals(1, schedule.weekStartDay)
    }

    @Test
    fun courseDefaults_blueColor_andReminderOff() {
        val course = CourseEntity(
            scheduleId = 1L,
            name = "高等数学",
            dayOfWeek = 1,
            startPeriod = 1,
            endPeriod = 2,
            weekBits = 0x7FFFF,
        )
        assertEquals("blue", course.colorKey)
        assertEquals("NONE", course.remindMode)
        assertEquals(0, course.remindAheadMin)
        assertEquals("VIBRATE_ONLY", course.afterStartPolicy)
        assertTrue(course.remindVibrate)
        assertTrue(course.remindRing)
        assertFalse(course.noRingAfterStart)
    }
}
