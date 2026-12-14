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

    @Test
    fun versionFull_endsWithUnderscoreStage_andMatchesAboutPageRegex() {
        val full = AppInfo.VERSION_FULL
        assertEquals("261214_v0.0.1_alpha", full)

        // AboutViewModel 的口径：..._([A-Za-z]+)$ 收尾
        val regex = Regex("""^(\d{6})_v(\d+\.\d+\.\d+)_([A-Za-z]+)$""")
        val match = regex.matchEntire(full)
        assertTrue(match != null, "完整版本串形状不符，关于页会显示 ?? 与「未知」徽标：$full")
        assertEquals("alpha", match!!.groupValues[3])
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
