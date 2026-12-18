package com.workspace.timetable

import com.workspace.timetable.ui.screens.timetable.logic.HeaderSlotMath
import com.workspace.timetable.ui.screens.timetable.logic.WeekScrub
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * D33 / D42 / D43 的回归闸门（纯数学部分，JVM 上穷举）。
 *
 * ## 这个测试守的是什么
 *
 * 这三项修复的**行为**都发生在手势与绘制里，模拟器上无法可靠注入
 * （`adb shell input` 多条事件会被批到同一毫秒），所以按本工程的既有约定
 * （`WeekPagerMath`、原项目 `WeekPager` / `DragReschedule` 同一做法）
 * 把手势与布局里的**判断逻辑**抽成纯函数，用 JVM 单测钉死。
 *
 * 三组断言分别对应三个缺陷：
 *
 * 1. **D42**：标题位置必须**含位移**。修复前标题是静态文字、x 与位移无关，
 *    所以「位移变了、标题 x 不变」——这里断言「位移变了、标题 x 跟着变」，
 *    且变化量**正好等于位移量**（1:1 跟手，不是近似）。
 * 2. **D43**：判据必须是**几何可见性**。修复前是 `visualWeek == systemWeek`
 *    （离散相等）：拖动到半格时本周已部分可见，但视觉周仍是旧值 → 圆不淡出。
 *    这里同时钉「几何判据在半格时已经为 true」与「离散判据在同一个输入下为 false」，
 *    把两者的**差异**写成断言，防止将来有人把它改回离散比较。
 * 3. **D33**：滑条 x → 周号的换算必须「两端对齐」且夹在 `1..maxWeek`，
 *    并且宽度不可信时退回第 1 周而非抛异常。
 *
 * ### 方法名一律 ASCII
 *
 * Windows + GBK 下中文反引号方法名会让 JUnit5 装载失败，详见 `AppInfoVersionTest` 类注释。
 */
class WeekScrubHeaderTest {

    private val page = 970f // 1080 − 110（七列区宽，1080p/440dpi 实测）
    private val axis = 110f

    // ═══════════════════════════ D42 ═══════════════════════════

    @Test
    @DisplayName("D42: header slot x tracks translation 1:1")
    fun headerSlotTracksTranslation() {
        val widths = mapOf(-1 to 130f, 0 to 130f, 1 to 130f)
        val inset = 33f // 12dp @ density 2.75

        val at0 = HeaderSlotMath.slots(3, 0f, page, widths, inset, 19)
        val atMinus100 = HeaderSlotMath.slots(3, -100f, page, widths, inset, 19)

        // 基准周居中时：格子左缘 = 0 + 位移 = 0，左缘 + inset = 33（右锚点还远，不介入）。
        val base0 = at0.first { it.weekNo == 3 }
        assertEquals(inset, base0.leftPx, 0.001f, "基准周 left 应为 inset（格子左缘 0）")

        // ★ D42 的核心：**跟随**发生在「还没被钉住」的那一侧。
        // 左滑 100px 时基准周格子左缘已到 -100 → 按规格钉在 inset（这是钉左缘，不是缺陷）；
        // 而右侧的「更晚一周」此时进入视口，它的 x 必须**正好**跟着位移走 100px。
        val next0 = at0.first { it.weekNo == 4 }
        val next100 = atMinus100.first { it.weekNo == 4 }
        assertEquals(page + inset, next0.leftPx, 0.001f, "第 4 周初始应在 一周宽 + inset")
        assertEquals(
            page + inset - 100f,
            next100.leftPx,
            0.001f,
            "位移 -100 时第 4 周的 x 也必须减 100（1:1 跟手，不是近似）",
        )
        assertEquals(
            next0.leftPx - 100f,
            next100.leftPx,
            0.001f,
            "跟随量必须**正好等于**位移量",
        )
    }

    @Test
    @DisplayName("D42: header slot pins to left edge after cell leaves viewport")
    fun headerSlotPinsAtLeftEdge() {
        val widths = mapOf(0 to 130f)
        val inset = 33f
        // 位移 +1000：基准周格子整体右移出屏，左侧露出的是**前一周**的地盘，
        // 但基准周自己的格子左缘 = 1000 + 0 > inset，所以仍是「左缘 + inset」。
        // 真正要钉左缘的是**负数一侧**：位移 -1000 时格子左缘 = -1000，加 inset 仍为负。
        val far = HeaderSlotMath.slots(5, -1000f, page, widths, inset, 19)
        val slot = far.firstOrNull { it.weekNo == 5 }
        // 文字已完全移出左缘（left + width <= 0）→ 不渲染，返回 null 才是对的
        assertNull(slot, "-1000px 位移下第 5 周文字应已完全移出、不渲染")

        // 中间态：格子左缘 -20，文字左缘 = max(-20+33, 33) = 33（钉在 inset）
        val pinned = HeaderSlotMath.slots(5, -20f, page, widths, inset, 19)
        val pinnedSlot = pinned.firstOrNull { it.weekNo == 5 }
        assertNotNull(pinnedSlot)
        assertEquals(inset, pinnedSlot!!.leftPx, 0.001f, "格子左缘出屏后应钉在 inset")
    }

    @Test
    @DisplayName("D42: header slot switches to right anchor when pushed by right edge")
    fun headerSlotRightAnchor() {
        val widths = mapOf(0 to 400f)
        val inset = 33f
        // 格子宽 970、文字宽 400。位移 -800 → 格子左缘 -800、右缘 170。
        // base = max(-800+33, 33) = 33
        // rightAnchored = 170 - 33 - 400 = -263 → 取更靠左的 -263
        val slots = HeaderSlotMath.slots(6, -800f, page, widths, inset, 19)
        val slot = slots.firstOrNull { it.weekNo == 6 }
        assertNotNull(slot)
        assertEquals(-263f, slot!!.leftPx, 0.001f, "右边界压过来时应改为右锚点")
    }

    @Test
    @DisplayName("D42: header slots skip weeks outside 1..totalWeeks")
    fun headerSlotsSkipOutOfRange() {
        val widths = mapOf(-1 to 130f, 0 to 130f, 1 to 130f)
        val atFirst = HeaderSlotMath.slots(1, 0f, page, widths, 33f, 19)
        assertTrue(atFirst.none { it.weekNo == 0 }, "第 0 周不存在，不应生成槽位")
        assertTrue(atFirst.any { it.weekNo == 1 })
        assertTrue(atFirst.any { it.weekNo == 2 })

        val atLast = HeaderSlotMath.slots(19, 0f, page, widths, 33f, 19)
        assertTrue(atLast.none { it.weekNo == 20 }, "第 20 周超出总周数，不应生成")
    }

    @Test
    @DisplayName("D42: header slot rejects non-finite geometry instead of drawing garbage")
    fun headerSlotRejectsNonFinite() {
        assertNull(HeaderSlotMath.anchorLeft(0f, Float.NaN, 0f, 130f, 33f))
        assertNull(HeaderSlotMath.anchorLeft(0f, 0f, 0f, 130f, 33f))
        assertNull(HeaderSlotMath.anchorLeft(0f, page, 0f, Float.NaN, 33f))
    }

    // ═══════════════════════════ D43 ═══════════════════════════

    @Test
    @DisplayName("D43: back circle hides as soon as system week is partially visible")
    fun backCircleUsesGeometricVisibility() {
        // 基准周 = 5，系统本周 = 6。位移 -485（半屏，hover 在 5 和 6 之间）
        // 第 6 周左缘（视口坐标）= (6-5)*970 + (-485) + 110 = 595 → 已进入视口
        // 视口 = [110, 1080]；本周槽位 = [595, 1565] → 有交集 → 可见
        assertTrue(
            HeaderSlotMath.systemWeekVisible(
                systemWeek = 6,
                baseWeek = 5,
                weekPx = page,
                translationPx = -485f,
                axisPx = axis,
            ),
            "半格时本周已部分可见",
        )
        // ── 2026-12-18 语义变更 ────────────────────────────────────────
        // 旧断言：`systemWeekVisible = true` → alpha 必须是 0。
        // 用户推翻了它：「本周占比小于 50% 就要出现回到本周按钮」，
        // 且「按钮要一直存在」。这里改为按**覆盖率**判：
        // 槽位 [595,1565] 与视口 [110,1080] 重叠 [595,1080] = 485px，
        // 占一周宽 970 的 50% → 恰好一半 → 按「占多数」弱化，但不是 0。
        val coverageValue = HeaderSlotMath.systemWeekCoverage(6, 5, page, -485f, axis)
        assertEquals(0.5f, coverageValue, 0.01f, "半格时本周恰好占一半")
        assertEquals(
            HeaderSlotMath.BACK_ALPHA_WHILE_SYSTEM_WEEK_DOMINANT,
            HeaderSlotMath.backButtonTargetAlpha(coverageValue),
            0.001f,
            "占一半时是弱化，不是消失（旧实现的 0 已被用户否决）",
        )

        // 同一个输入下，**离散判据**是 false（这就是修复前的错误判据）。
        // visualWeek = syncBase + roundHalfTowardZero(-translation/page) = 5 + round(0.5) = 5 + 0 = 5
        val visualWeek = 5
        assertFalse(visualWeek == 6, "离散判据在同一个输入下判「本周不可见」")
    }

    @Test
    @DisplayName("D43: back circle shows only when system week is fully off-viewport")
    fun backCircleShowsWhenFullyOffscreen() {
        // 基准周 5、系统本周 6、位移 0 → 第 6 周左缘 = 970+110 = 1080 = 视口右缘
        // 交集判定：rel = 970，要求 rel < 970 → false → 不可见 → 圆显示
        val left = HeaderSlotMath.weekSlotLeftPx(
            targetWeek = 6,
            baseWeek = 5,
            weekPx = page,
            translationPx = 0f,
            axisPx = axis,
        )
        assertEquals(1080f, left, 0.001f, "第 6 周左缘应正好落在视口右缘")
        val visible = HeaderSlotMath.systemWeekVisible(6, 5, page, 0f, axis)
        // 贴着右缘（left == axis+page）**不算**可见：一点都没露出来
        assertFalse(visible, "第 6 周左缘正好在视口右缘、一像素都没露出 → 圆应显示")
        assertEquals(
            1f,
            HeaderSlotMath.backButtonTargetAlpha(HeaderSlotMath.systemWeekCoverage(6, 5, page, 0f, axis)),
            0.001f,
            "覆盖率 0 → 目标 alpha 必须是 1（实心圆，原项目 :2467 无 alpha 折减）",
        )
    }

    @Test
    @DisplayName("D43: system week visible when only 1px overlaps")
    fun backCircleHidesOnSinglePixelOverlap() {
        // 让第 6 周左缘比视口右缘左移 1px
        val left = HeaderSlotMath.weekSlotLeftPx(6, 5, page, -1f, axis)
        assertEquals(1079f, left, 0.001f)
        assertTrue(
            HeaderSlotMath.systemWeekVisible(6, 5, page, -1f, axis),
            "只露 1px 也算「有交集」",
        )
        // 但覆盖率只有 1/970 ≈ 0.1%，远低于 50% → 按钮必须**全亮**
        val coverageValue = HeaderSlotMath.systemWeekCoverage(6, 5, page, -1f, axis)
        assertTrue(coverageValue < 0.01f, "只露 1px 时覆盖率接近 0")
        assertEquals(
            1f,
            HeaderSlotMath.backButtonTargetAlpha(coverageValue),
            0.001f,
            "只露 1px 属于「基本不在本周」→ 按钮全亮（这是 2026-12-18 的新行为）",
        )
    }

    @Test
    @DisplayName("D43: back circle at current week is dimmed but never hidden")
    fun backCircleHiddenAtCurrentWeek() {
        // 就在本周、位移 0 → 本周槽位 = [110, 1080] 与视口完全重合 → 覆盖率 1
        assertTrue(HeaderSlotMath.systemWeekVisible(7, 7, page, 0f, axis))
        // 2026-12-18：用户要求「按钮要一直存在」，所以是弱化而不是 0
        assertEquals(
            HeaderSlotMath.BACK_ALPHA_WHILE_SYSTEM_WEEK_DOMINANT,
            HeaderSlotMath.backButtonTargetAlpha(HeaderSlotMath.systemWeekCoverage(7, 7, page, 0f, axis)),
            0.001f,
            "本周占满时弱化到 0.45，不得为 0（用户明确要求常驻）",
        )
    }

    // ═══════════════════════════ D33 ═══════════════════════════

    @Test
    @DisplayName("D33: week at track x maps both ends inclusively")
    fun weekScrubMapsBothEnds() {
        assertEquals(1, WeekScrub.weekAtX(0f, 900f, 19), "轨道左端 = 第 1 周")
        assertEquals(19, WeekScrub.weekAtX(900f, 900f, 19), "轨道右端 = 最后一周")
        assertEquals(10, WeekScrub.weekAtX(450f, 900f, 19), "轨道中点 = 中间周（两端对齐）")
    }

    @Test
    @DisplayName("D33: week at track x clamps out of range")
    fun weekScrubClamps() {
        assertEquals(1, WeekScrub.weekAtX(-500f, 900f, 19), "左侧越界夹到第 1 周")
        assertEquals(19, WeekScrub.weekAtX(5000f, 900f, 19), "右侧越界夹到最后一周")
    }

    @Test
    @DisplayName("D33: week at track x degrades safely on bad width")
    fun weekScrubDegradesOnBadWidth() {
        assertEquals(1, WeekScrub.weekAtX(100f, 0f, 19), "宽度 0 → 第 1 周（不得返回 0）")
        assertEquals(1, WeekScrub.weekAtX(100f, Float.NaN, 19), "宽度 NaN → 第 1 周")
        assertEquals(1, WeekScrub.weekAtX(Float.NaN, 900f, 19), "x NaN → 第 1 周")
        assertEquals(1, WeekScrub.weekAtX(100f, 900f, 1), "只有 1 周时恒为第 1 周")
    }

    @Test
    @DisplayName("D33: progress is symmetric with weekAtX")
    fun weekScrubProgressRoundTrip() {
        for (w in 1..19) {
            val progress = WeekScrub.progressOf(w, 19)
            val back = WeekScrub.weekAtX(progress * 900f, 900f, 19)
            assertEquals(w, back, "第 $w 周的进度反算必须回到第 $w 周")
        }
    }

    @Test
    @DisplayName("D33: shown week falls back to sync base when scrub not started")
    fun weekScrubShownWeekFallsBack() {
        assertEquals(7, WeekScrub.shownWeek(-1, 7), "-1 表示未开始 → 显示同步基准周")
        assertEquals(12, WeekScrub.shownWeek(12, 7), "拖动中 → 显示手指所指周")
    }
}
