package com.workspace.timetable

import java.io.File
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 列表吸顶的**静态断言**（D71）。
 *
 * ## 为什么用源码扫描而不是 Compose UI 测试
 *
 * 「年份标题是否吸顶」是一个**运行时滚动行为**，JVM 单测起不了 Compose 运行时
 * （需要 `createComposeRule` + Robolectric/设备）。而这条需求真正容易回归的点
 * 不是「吸顶算错了几像素」，而是更朴素的一步：
 *
 * > 有人为了省事把 `LazyColumn` 换回 `Column + verticalScroll`，
 * > 吸顶就整个没了，而且**编译通过、界面上看起来「只是不吸顶」**，极易漏掉。
 *
 * 所以这里钉住结构约束（`05 §1.6`：「**必须**用列表自身的吸顶表头能力，
 * 不得自己算偏移」），真机滚动效果由验收环节量像素。
 *
 * 两条约束各自对应一个真实后果：
 * - 用了 `verticalScroll` → 做不出吸顶，且自身算偏移会闪一帧
 * - 没有 `stickyHeader` → 滚两屏后看不到「这是哪一年」（`16 §L350` 第 11 条）
 */
class ListStickyHeaderTest {

    // ── 被测源码 ────────────────────────────────────────────────────

    private fun src(rel: String): String {
        // Gradle 测试的工作目录是 app/，源码在 src/main/java 下
        val f = File("src/main/java/com/workspace/timetable/$rel")
        assertTrue(f.isFile, "找不到被测源文件：${f.absolutePath}")
        return f.readText()
    }

    /** 去掉注释，避免「注释里提到 stickyHeader」被误判成实现。 */
    private fun stripComments(text: String): String =
        text.replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("""//[^\n]*"""), "")

    // ── 节假日页 ────────────────────────────────────────────────────

    @Test
    @DisplayName("节假日页：用 LazyColumn + stickyHeader 吸顶，不用 verticalScroll 自己算")
    fun holidayUsesStickyHeader() {
        val body = stripComments(
            src("ui/screens/course/HolidayListScreen.kt"),
        )
        assertTrue(
            body.contains("LazyColumn"),
            "节假日列表必须是 LazyColumn —— 只有列表自带的滚动容器才有 stickyHeader",
        )
        assertTrue(
            body.contains("stickyHeader"),
            "年份标题必须走 stickyHeader（05 §1.6：不得自己算偏移）",
        )
        assertTrue(
            body.contains("HolidayYearHeader"),
            "年份标题应抽成 HolidayYearHeader（要挂不透明底 + 下沿 1dp 线）",
        )
    }

    @Test
    @DisplayName("节假日页：列表区不得再用 verticalScroll")
    fun holidayDoesNotScrollManually() {
        val body = stripComments(
            src("ui/screens/course/HolidayListScreen.kt"),
        )
        // 日历弹窗内部可以有自己的滚动；这里只约束「列表区」这一段。
        // 判据：一旦出现 verticalScroll，说明列表容器被换回 Column 了。
        assertFalse(
            body.contains("verticalScroll(rememberScrollState())"),
            "列表区出现 verticalScroll 说明吸顶已被破坏（05 §1.6）",
        )
    }

    @Test
    @DisplayName("节假日页：年份标题不透明底 + 固定 40dp + 下沿 1dp 线")
    fun holidayYearHeaderSpec() {
        val body = stripComments(
            src("ui/screens/course/HolidayListScreen.kt"),
        )
        // 16 §2.2：高 40dp、不透明页面底色、下沿 1dp 分割线、右侧无箭头
        assertTrue(
            body.contains("YEAR_HEADER_HEIGHT"),
            "年份标题高必须是常量 YEAR_HEADER_HEIGHT（40dp）",
        )
        assertTrue(
            body.contains("drawLine"),
            "下沿 1dp 分割线用 drawLine 画（16 §2.2 / L664 要求常驻）",
        )
        assertTrue(
            body.contains("bgPage"),
            "吸顶时底色必须不透明（bgPage），半透明会让下行文字透上来叠字（16 §L664）",
        )
    }

    // ── 课程清单页 ──────────────────────────────────────────────────

    @Test
    @DisplayName("课程清单页：星期分组头必须吸顶")
    fun courseListUsesStickyHeader() {
        val body = stripComments(
            src("ui/screens/course/CourseListScreen.kt"),
        )
        assertTrue(
            body.contains("LazyColumn"),
            "课程清单必须是 LazyColumn（16 §L89 / L350 第 11 条：组标题吸顶）",
        )
        assertTrue(
            body.contains("stickyHeader"),
            "星期分组头必须走 stickyHeader",
        )
    }

    @Test
    @DisplayName("课程清单页：列表区不得再用 verticalScroll")
    fun courseListDoesNotScrollManually() {
        val body = stripComments(
            src("ui/screens/course/CourseListScreen.kt"),
        )
        assertFalse(
            body.contains("verticalScroll(rememberScrollState())"),
            "课程清单列表区出现 verticalScroll 说明吸顶已被破坏",
        )
    }
}
