package com.workspace.timetable

import java.io.File
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 周卡「跳转到」必须真的能选周（D73）。
 *
 * ## 缺陷是什么
 *
 * `TimetableWeekCard` 的「跳转到」是个 `onOpenWeekPicker` 回调。第一版接成：
 *
 *     onOpenWeekPicker = {
 *         state.toggleWeekCard(false)
 *         state.jumpToWeek(state.visualWeek)   // ← visualWeek 就是当前周
 *     }
 *
 * 也就是「关掉卡片 + 跳到当前周」—— **点了等于没动**。注释写的是
 * 「复用抽屉里的周次选择」，但代码既没开抽屉、也没开任何选择器。
 *
 * 原工程 `CourseTableScreen.kt:5238` 是 `weekPickerOpen = true` 开弹层，
 * 弹层标题「跳转到第几周」、周次胶囊 6 个一行、底部「共 N 周」。
 *
 * ## 为什么用源码断言
 *
 * 「点一下有没有弹窗」是运行时行为，JVM 单测起不了 Compose 运行时。
 * 但这个 bug 的特征是**凭代码就能看出**：回调体里如果只有
 * `toggleWeekCard(false)` + `jumpToWeek(...)`，它不可能打开任何东西。
 *
 * 所以钉住两件事：
 * 1. 源码里存在一个周选择弹层（标题「跳转到第几周」）
 * 2. `onOpenWeekPicker` 的回调体里要出现「打开选择器」的赋值，而不是只有 jumpToWeek
 */
class WeekPickerTest {

    private fun src(rel: String): String {
        val f = File("src/main/java/com/workspace/timetable/$rel")
        assertTrue(f.isFile, "找不到被测源文件：${f.absolutePath}")
        return f.readText()
    }

    private fun stripComments(text: String): String =
        text.replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("""//[^\n]*"""), "")

    @Test
    @DisplayName("存在「跳转到第几周」选择弹层")
    fun weekPickerDialogExists() {
        val body = stripComments(src("ui/screens/timetable/CourseTableScreen.kt"))
        assertTrue(
            body.contains("跳转到第几周"),
            "周卡「跳转到」必须真的打开一个周选择弹层（标题「跳转到第几周」，" +
                "对齐原工程 CourseTableScreen.kt:5401）；当前源码里找不到。",
        )
    }

    @Test
    @DisplayName("onOpenWeekPicker 不能只做「关卡片 + 跳当前周」")
    fun weekPickerCallbackOpensSomething() {
        val body = stripComments(src("ui/screens/timetable/CourseTableScreen.kt"))
        val idx = body.indexOf("onOpenWeekPicker")
        assertTrue(idx >= 0, "找不到 onOpenWeekPicker")
        // 取出回调体（到配对的 } 为止）
        val open = body.indexOf("{", idx)
        assertTrue(open > idx, "onOpenWeekPicker 后面没有 lambda")
        var depth = 0
        var end = open
        for (i in open until body.length) {
            when (body[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) { end = i; break }
                }
            }
        }
        val lambdaBody = body.substring(open, end + 1)
        // 「打开选择器」的几种合法写法：直接置状态，或调状态机上的开启函数。
        // 不能只认 `weekPickerOpen = true` —— 本工程把状态封在 CourseTableState 里，
        // 页面侧只能通过 `toggleWeekPicker(true)` 这种函数调用表达（属性是 private set）。
        val opensPicker = listOf(
            "weekPickerOpen = true",
            "toggleWeekPicker(true)",
            "WeekPickerDialog(",
            "showWeekPicker = true",
        ).any { lambdaBody.contains(it) }
        assertTrue(
            opensPicker,
            "onOpenWeekPicker 的回调体里没有任何「打开选择器」的语句，" +
                "只关卡片 + jumpToWeek 等于点了不动。实际内容：\n$lambdaBody",
        )
    }

    @Test
    @DisplayName("弹层里周次按 6 个一行排（原工程 chunked(6)）")
    fun weekPickerRowsOfSix() {
        val body = stripComments(src("ui/screens/timetable/CourseTableScreen.kt"))
        assertTrue(
            body.contains("chunked(6)"),
            "原工程周选择弹层用 `(1..totalWeeks).chunked(6)` 排成六枚一行，并在末行补空位保持列宽一致。",
        )
    }

    @Test
    @DisplayName("未设置开学时间时，弹层要给「第 1 周从本周算起」的解释")
    fun weekPickerExplainsNoStartDate() {
        val body = stripComments(src("ui/screens/timetable/CourseTableScreen.kt"))
        assertTrue(
            body.contains("还没设置开学时间"),
            "原工程 `CourseTableScreen.kt:5402` 在 `startDate == null` 时显示" +
                "「还没设置开学时间，第 1 周从本周算起」—— 否则用户会以为自己选错了。",
        )
        assertFalse(
            body.contains("学期进度") && !body.contains("未设置开学时间"),
            "「学期进度」与「未设置开学时间」必须是两种状态，不能只显示前者",
        )
    }
}
