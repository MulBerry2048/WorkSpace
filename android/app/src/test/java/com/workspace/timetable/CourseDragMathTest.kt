package com.workspace.timetable

import com.workspace.timetable.domain.course.CourseDragLanding
import com.workspace.timetable.domain.course.CourseDragMath
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * D34「课程块长按拖拽换时段」的回归闸门（纯数学 + 落点判定，JVM 上穷举）。
 *
 * ## 为什么必须有这组断言
 *
 * 这项功能的**行为**全发生在连续手势里：长按 400ms → 移动 8dp 以上 → 拖过半格 → 松手。
 * 模拟器无法可靠注入这种输入（`adb shell input` 多条事件会被批到同一毫秒，
 * 实测同一段脚本三次落点差 1~2 格），所以按本工程既有约定
 * （`WeekPagerMath` / `WeekScrub` / `DragReschedule` 同一做法）把判定抽成纯函数钉死。
 *
 * 原项目正是因为**手势层另写了一套判定**，导致单测测的是一个生产上从不执行的实现，
 * 两套阈值语义还分了叉。这里只有一套实现（`CourseDragMath` / `CourseDragLanding`），
 * 单测覆盖的就是线上跑的那段。
 *
 * ## 四组断言分别守什么
 *
 * 1. **三阶段判定**：400ms 前不拖、满 400ms 进待命、8dp 才转拖拽、待命抬手开详情而
 *    拖拽抬手不开详情（这两者混在一起会造成「拖完课表弹详情」）。
 * 2. **坐标 → 目标格**：`toInt()` 截断会让左右拖动在 ±0.5 格处不对称，必须 `round`。
 *    另外必须走**可见列序**——关周末 / 星期日起时「列号 ≠ 星期几 − 1」。
 * 3. **落点判定**：空格 / 有课 / 越界 / 节次超限**四态分开**。
 *    后两者合并会让用户明明站在格子里却被告知「请拖到格子内」。
 * 4. **落地计划**：六种组合（mode × scope）的写入内容，以及三条拒绝规则
 *    （对调后越界、对调后与第三方重叠、落点有课却不给 mode）。
 *
 * ### 方法名一律 ASCII
 * Windows + GBK 下中文反引号方法名会让 JUnit5 装载失败（详见 `AppInfoVersionTest` 类注释）。
 */
class CourseDragMathTest {

    // ══════════════════════════════════════════════════════════════════
    // 1. 三阶段判定（400ms / 8dp）
    // ══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("400ms 未满不得进入待命")
    fun armRequires400ms() {
        val m = CourseDragMath.Machine()
        m.onDown()
        assertFalse(m.onLongPress(399L), "399ms 不该进待命（规格是 400ms）")
        assertEquals(CourseDragMath.Phase.IDLE, m.phase)
    }

    @Test
    @DisplayName("满 400ms 进待命，且只进一次")
    fun armAtExactly400ms() {
        val m = CourseDragMath.Machine()
        m.onDown()
        assertTrue(m.onLongPress(400L), "400ms 整必须进待命")
        assertEquals(CourseDragMath.Phase.ARMED, m.phase)
        assertFalse(m.onLongPress(500L), "已在待命态不得重复触发（否则会重复震动 + 重复置浮起）")
    }

    @Test
    @DisplayName("待命态位移不足 8dp 不转拖拽")
    fun moveBelowThresholdStaysArmed() {
        val m = CourseDragMath.Machine()
        m.onDown()
        m.onLongPress(400L)
        // 分四帧各 3dp：单帧都没到 8dp，但累加会到 —— 必须累加（C35）
        assertFalse(m.onMove(3f, 0f))
        assertFalse(m.onMove(3f, 0f))
        assertEquals(CourseDragMath.Phase.ARMED, m.phase, "累计 6dp 仍不足 8dp")
        assertTrue(m.onMove(3f, 0f), "累计 9dp 必须转拖拽（证明是累加而不是看单帧）")
        assertEquals(CourseDragMath.Phase.DRAGGING, m.phase)
    }

    @Test
    @DisplayName("斜向拖动按欧氏距离判，9dp 必须触发")
    fun moveUsesEuclideanDistance() {
        val m = CourseDragMath.Machine()
        m.onDown()
        m.onLongPress(400L)
        // (6,6) 两轴各不到 8，但 hypot = 8.485 ≥ 8 → 必须触发。
        // 分轴判会漏掉这一支（斜着拖永远不进拖拽）。
        assertTrue(m.onMove(6f, 6f), "斜向 hypot(6,6)=8.49 ≥ 8 必须转拖拽")
    }

    @Test
    @DisplayName("待命抬手 = 开详情；拖拽抬手 = 不开详情")
    fun upSemanticDiffersByPhase() {
        val armed = CourseDragMath.Machine()
        armed.onDown()
        armed.onLongPress(400L)
        assertTrue(armed.onUp(), "待命未动抬手必须返回 true（开详情）")

        val dragging = CourseDragMath.Machine()
        dragging.onDown()
        dragging.onLongPress(400L)
        dragging.onMove(20f, 0f)
        assertFalse(dragging.onUp(), "拖拽中抬手不得返回 true（否则拖完课表会弹详情）")
    }

    @Test
    @DisplayName("cancel 与 onDown 都把状态清回 IDLE")
    fun cancelResetsPhase() {
        val m = CourseDragMath.Machine()
        m.onDown()
        m.onLongPress(400L)
        m.onMove(20f, 0f)
        m.cancel()
        assertEquals(CourseDragMath.Phase.IDLE, m.phase)
        assertFalse(m.onUp(), "cancel 之后抬手不该被当成开详情")
    }

    // ══════════════════════════════════════════════════════════════════
    // 2. 坐标 → 目标格（对称取整 + 可见列序）
    // ══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("格数换算左右对称：±0.5 格镜像")
    fun gridDeltaIsSymmetric() {
        val cell = 100f
        // 关键：toInt() 截断会让 -0.9 与 +0.9 都算 0，但 -1.0 算 -1、+1.0 算 +1，
        // 边界上差整整一格。round 让左右完全镜像。
        for (f in listOf(0.4f, 0.49f)) {
            assertEquals(0, CourseDragMath.gridDelta(f * cell, cell), "右 ${f} 格应为 0")
            assertEquals(0, CourseDragMath.gridDelta(-f * cell, cell), "左 ${f} 格应为 0")
        }
        for (f in listOf(0.51f, 0.6f, 0.9f)) {
            assertEquals(1, CourseDragMath.gridDelta(f * cell, cell), "右 ${f} 格应为 1")
            assertEquals(-1, CourseDragMath.gridDelta(-f * cell, cell), "左 ${f} 格应为 -1")
        }
        assertEquals(2, CourseDragMath.gridDelta(2.4f * cell, cell))
        assertEquals(-2, CourseDragMath.gridDelta(-2.4f * cell, cell))
    }

    @Test
    @DisplayName("几何非法时返回 0 而不是抛异常")
    fun gridDeltaDegradesOnBadGeometry() {
        assertEquals(0, CourseDragMath.gridDelta(100f, 0f), "格宽 0 是退化几何")
        assertEquals(0, CourseDragMath.gridDelta(100f, -5f), "负格宽非法")
        assertEquals(0, CourseDragMath.gridDelta(Float.NaN, 100f), "NaN 位移非法")
        assertEquals(0, CourseDragMath.gridDelta(100f, Float.NaN), "NaN 格宽非法")
        assertEquals(0, CourseDragMath.gridDelta(Float.POSITIVE_INFINITY, 100f))
    }

    @Test
    @DisplayName("极端坏帧不会算出天文数字格")
    fun gridDeltaClampsExtremeValues() {
        val cells = CourseDragMath.gridDelta(Float.MAX_VALUE / 2f, 1f)
        assertTrue(cells in -999..999, "必须夹在 ±999，实际 $cells")
    }

    @Test
    @DisplayName("targetSlot：正常七列下往右一格 = 星期 +1")
    fun targetSlotMovesRightInSevenColumns() {
        val cols = listOf(1, 2, 3, 4, 5, 6, 7)
        val s = CourseDragMath.targetSlot(
            originDay = 3, originStart = 5,
            colDelta = 1, rowDelta = 0,
            visibleColumns = cols, periodCount = 13,
        )
        assertEquals(4, s.dayOfWeek, "周三往右一格 = 周四")
        assertEquals(5, s.startPeriod)
    }

    @Test
    @DisplayName("targetSlot：关掉周六周日时不得算到被隐藏的天")
    fun targetSlotRespectsHiddenWeekend() {
        // 只有周一到周五 5 列。周五（5）再往右一格必须**夹在第 5 列**，
        // 不能算成周六（6）——那天的块被隐藏，课块会凭空消失。
        val cols = listOf(1, 2, 3, 4, 5)
        val s = CourseDragMath.targetSlot(
            originDay = 5, originStart = 3,
            colDelta = 1, rowDelta = 0,
            visibleColumns = cols, periodCount = 13,
        )
        assertEquals(5, s.dayOfWeek, "5 列模式下周五往右必须夹住，不得变成周六")
    }

    @Test
    @DisplayName("targetSlot：星期日起时列序反转，列号不等于星期-1")
    fun targetSlotHandlesWeekStartSunday() {
        // 星期日起：[7,1,2,3,4,5,6]。周日在第 0 列，往右一格是周一（1）。
        // 若实现写 `dayOfWeek + colDelta`，会算成 8（非法）。
        val cols = listOf(7, 1, 2, 3, 4, 5, 6)
        val s = CourseDragMath.targetSlot(
            originDay = 7, originStart = 1,
            colDelta = 1, rowDelta = 0,
            visibleColumns = cols, periodCount = 13,
        )
        assertEquals(1, s.dayOfWeek, "星期日起模式下，周日往右一格是周一")
    }

    @Test
    @DisplayName("targetSlot：节次夹在 1..periodCount")
    fun targetSlotClampsPeriod() {
        val cols = listOf(1, 2, 3, 4, 5, 6, 7)
        assertEquals(
            1,
            CourseDragMath.targetSlot(1, 1, 0, -5, cols, 13).startPeriod,
            "往上拖出顶必须夹到第 1 节",
        )
        assertEquals(
            13,
            CourseDragMath.targetSlot(1, 13, 0, 5, cols, 13).startPeriod,
            "往下拖出底必须夹到第 13 节",
        )
    }

    @Test
    @DisplayName("targetSlot：本块所在天被隐藏时原地不动")
    fun targetSlotStaysWhenOriginHidden() {
        // 周日的课在「关周日」模式下查不到列 → 必须原样返回，不得抛异常、不得跳到别天
        val cols = listOf(1, 2, 3, 4, 5, 6)
        val s = CourseDragMath.targetSlot(7, 4, 1, 0, cols, 13)
        assertEquals(7, s.dayOfWeek)
        assertEquals(4, s.startPeriod)
    }

    @Test
    @DisplayName("snapOffset 吸附到最近整格")
    fun snapOffsetRoundsToCell() {
        val (sx, sy) = CourseDragMath.snapOffset(140f, -60f, 100f, 100f)
        assertEquals(100f, sx, "140px 吸附到 1 格（100px）")
        assertEquals(-100f, sy, "-60px 吸附到 -1 格")
    }

    // ══════════════════════════════════════════════════════════════════
    // 2b. 跟手累加器（坏帧剔除 + 可增可减）
    // ══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("跟手位移可增可减（不得单调递增）")
    fun offsetAllowsGoingBack() {
        var st = CourseDragMath.initialOffsetState(0f, 0f)
        st = CourseDragMath.feedOffset(st, 300f, 0f, 0f, 0f)
        assertEquals(300f, st.outputX, "拖到 300")
        // 往回拖 200：输出必须变成 200，不能停在 300。
        // 值只增不减时块纹丝不动（原项目第 74 轮用户原话「课程不跟手」）。
        st = CourseDragMath.feedOffset(st, 200f, 0f, 0f, 0f)
        assertEquals(200f, st.outputX, "回拖必须跟手，输出要变小")
    }

    @Test
    @DisplayName("孤立坏帧被丢弃：输出保持上一帧")
    fun offsetDropsIsolatedBadFrame() {
        var st = CourseDragMath.initialOffsetState(0f, 0f)
        st = CourseDragMath.feedOffset(st, 100f, 0f, 0f, 0f)
        val before = st.outputX
        // 突然跳到 2000px（> MAX_STEP_PX=400）→ 先挂起，输出不变
        st = CourseDragMath.feedOffset(st, 2000f, 0f, 0f, 0f)
        assertEquals(before, st.outputX, "超限帧必须先挂起，不得立刻采用")
        assertTrue(st.hasPending, "必须留下待确认帧")
        // 下一帧回到轨迹附近（110）→ 判定上帧是孤立坏帧，丢弃
        st = CourseDragMath.feedOffset(st, 110f, 0f, 0f, 0f)
        assertEquals(110f, st.outputX, "坏帧丢弃后本帧正常采用")
        assertFalse(st.hasPending, "待确认帧已裁决完毕")
    }

    @Test
    @DisplayName("连续两帧大幅移动被接受（真实快速拖动）")
    fun offsetAcceptsConsecutiveLargeMove() {
        var st = CourseDragMath.initialOffsetState(0f, 0f)
        st = CourseDragMath.feedOffset(st, 100f, 0f, 0f, 0f)
        // 第一次 1500：超限，挂起
        st = CourseDragMath.feedOffset(st, 1500f, 0f, 0f, 0f)
        assertEquals(100f, st.outputX)
        // 第二次 1550：与待确认帧连续（差 50 ≤ 400）→ 判真实大幅移动，两帧一起接受
        st = CourseDragMath.feedOffset(st, 1550f, 0f, 0f, 0f)
        assertEquals(1550f, st.outputX, "连续两帧一致必须接受，否则快速拖动会掉帧")
        assertFalse(st.hasPending)
    }

    @Test
    @DisplayName("NaN 帧被忽略，输出不变")
    fun offsetIgnoresNaN() {
        var st = CourseDragMath.initialOffsetState(0f, 0f)
        st = CourseDragMath.feedOffset(st, 50f, 0f, 0f, 0f)
        st = CourseDragMath.feedOffset(st, Float.NaN, 0f, 0f, 0f)
        assertEquals(50f, st.outputX, "NaN 不得污染输出")
    }

    // ══════════════════════════════════════════════════════════════════
    // 3. 落点判定（四态分开）
    // ══════════════════════════════════════════════════════════════════

    private fun course(
        id: Long,
        day: Int,
        start: Int,
        end: Int,
        name: String = "课程$id",
    ) = CourseDragLanding.LandingCourse(id, name, day, start, end)

    @Test
    @DisplayName("落点空着 → Hit.Empty")
    fun hitTestEmpty() {
        val blocks = listOf(course(1L, 1, 1, 2))
        val hit = CourseDragLanding.hitTest(blocks, 1L, dayOfWeek = 2, startPeriod = 3, endPeriod = 4, periodCount = 13)
        assertTrue(hit is CourseDragLanding.Hit.Empty, "空格必须是 Empty，实际 $hit")
    }

    @Test
    @DisplayName("落点有课 → Hit.Occupied 且带出对方")
    fun hitTestOccupied() {
        val blocks = listOf(
            course(1L, 1, 1, 2),
            course(2L, 2, 3, 4, name = "线性代数"),
        )
        val hit = CourseDragLanding.hitTest(blocks, 1L, 2, 3, 4, 13)
        assertTrue(hit is CourseDragLanding.Hit.Occupied)
        assertEquals("线性代数", (hit as CourseDragLanding.Hit.Occupied).target.name)
    }

    @Test
    @DisplayName("排除自己：拖到自己原位不算占用")
    fun hitTestExcludesSelf() {
        val blocks = listOf(course(1L, 1, 1, 2))
        val hit = CourseDragLanding.hitTest(blocks, selfId = 1L, dayOfWeek = 1, startPeriod = 1, endPeriod = 2, periodCount = 13)
        assertTrue(hit is CourseDragLanding.Hit.Empty, "自我覆盖是 bug，必须判 Empty")
    }

    @Test
    @DisplayName("星期非法 → Invalid")
    fun hitTestInvalidDay() {
        assertEquals(
            CourseDragLanding.Hit.Invalid,
            CourseDragLanding.hitTest(emptyList(), 1L, 0, 1, 1, 13),
            "星期 0 非法",
        )
        assertEquals(
            CourseDragLanding.Hit.Invalid,
            CourseDragLanding.hitTest(emptyList(), 1L, 8, 1, 1, 13),
            "星期 8 非法",
        )
    }

    @Test
    @DisplayName("节次超限 → OutOfRange（与 Invalid 分开）")
    fun hitTestOutOfRange() {
        // 13 节课表落到第 14 节：必须 OutOfRange 而不是 Invalid。
        // 两者共用一条文案时，用户明明在格子里却被告知「请拖到格子内」，
        // 只能反复重试同一个位置（原项目第 66 轮用户反馈）。
        assertEquals(
            CourseDragLanding.Hit.OutOfRange,
            CourseDragLanding.hitTest(emptyList(), 1L, 1, 14, 14, 13),
            "第 14 节在 13 节课表里必须 OutOfRange",
        )
        assertEquals(
            CourseDragLanding.Hit.OutOfRange,
            CourseDragLanding.hitTest(emptyList(), 1L, 1, 0, 1, 13),
            "第 0 节必须 OutOfRange",
        )
        // 跨节块的尾部越界同样要拦
        assertEquals(
            CourseDragLanding.Hit.OutOfRange,
            CourseDragLanding.hitTest(emptyList(), 1L, 1, 12, 14, 13),
            "12-14 跨出 13 节必须 OutOfRange",
        )
    }

    @Test
    @DisplayName("相邻节次不算冲突")
    fun adjacentPeriodsDoNotOverlap() {
        val a = course(1L, 1, 1, 2)
        assertFalse(CourseDragLanding.overlaps(a, 1, 3, 4), "1-2 与 3-4 相邻不相交")
        assertTrue(CourseDragLanding.overlaps(a, 1, 2, 3), "1-2 与 2-3 共用第 2 节，算重叠")
    }

    // ══════════════════════════════════════════════════════════════════
    // 4. 落地计划（六种组合 + 三条拒绝）
    // ══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("MOVE + 仅本周：只写被拖课，无需撤销")
    fun planMoveThisWeek() {
        val blocks = listOf(course(1L, 1, 1, 2))
        val hit = CourseDragLanding.Hit.Empty(3, 5)
        val plan = CourseDragLanding.plan(
            dragged = blocks[0], hit = hit,
            mode = CourseDragLanding.Mode.MOVE,
            scope = CourseDragLanding.Scope.THIS_WEEK,
            blocks = blocks, periodCount = 13, weekIndex = 7,
        ).getOrThrow()
        assertEquals(3, plan.targetDay)
        assertEquals(5, plan.targetStart)
        assertEquals(6, plan.targetEnd, "跨 2 节的块落地后结束节 = 5+2-1 = 6")
        assertEquals(1, plan.fromDay, "撤销要用原位置")
        assertEquals(1, plan.fromStart)
        assertEquals(7, plan.weekIndex, "仅本周必须带落地当时的周次")
        assertNull(plan.swappedId)
        assertNull(plan.coveredId)
        assertFalse(plan.needsUndo, "落空位不涉及覆盖/对调，不给撤销")
    }

    @Test
    @DisplayName("COVER + 仅本周：带出被覆盖课，要给撤销")
    fun planCoverThisWeek() {
        val dragged = course(1L, 1, 1, 2)
        val target = course(2L, 3, 5, 5, name = "体育")
        val blocks = listOf(dragged, target)
        val hit = CourseDragLanding.hitTest(blocks, 1L, 3, 5, 6, 13)
        val plan = CourseDragLanding.plan(
            dragged, hit, CourseDragLanding.Mode.COVER,
            CourseDragLanding.Scope.THIS_WEEK, blocks, 13, weekIndex = 4,
        ).getOrThrow()
        assertEquals(3, plan.targetDay)
        assertEquals(5, plan.targetStart)
        assertEquals(2L, plan.coveredId, "必须记住被覆盖的那门课")
        assertEquals(4, plan.weekIndex)
        assertTrue(plan.needsUndo, "覆盖是破坏性操作，必须给撤销")
    }

    @Test
    @DisplayName("SWAP + 所有周：两门课各自换起始节、时长不变")
    fun planSwapAllWeeks() {
        val dragged = course(1L, 1, 3, 3)      // 周一第 3 节，1 节长
        val target = course(2L, 3, 6, 7)       // 周三第 6-7 节，2 节长
        val blocks = listOf(dragged, target)
        val hit = CourseDragLanding.hitTest(blocks, 1L, 3, 6, 6, 13)
        val plan = CourseDragLanding.plan(
            dragged, hit, CourseDragLanding.Mode.SWAP,
            CourseDragLanding.Scope.ALL_WEEKS, blocks, 13,
        ).getOrThrow()
        // 被拖课：去周三第 6 节，保持 1 节长
        assertEquals(3, plan.targetDay)
        assertEquals(6, plan.targetStart)
        assertEquals(6, plan.targetEnd, "被拖课 1 节长，结束节仍是 6")
        // 对调课：回周一第 3 节，保持 2 节长
        assertEquals(2L, plan.swappedId)
        assertEquals(1, plan.swappedDay)
        assertEquals(3, plan.swappedStart)
        assertEquals(4, plan.swappedEnd, "对调课 2 节长，3..4")
        assertTrue(plan.needsUndo)
    }

    @Test
    @DisplayName("对调后越界 → 拒绝")
    fun planSwapRejectedWhenOutOfRange() {
        val dragged = course(1L, 1, 12, 13)   // 2 节长，占 12-13
        val target = course(2L, 3, 13, 13)    // 1 节长，占 13
        val blocks = listOf(dragged, target)
        val hit = CourseDragLanding.hitTest(blocks, 1L, 3, 13, 13, 13)
        // 对调：被拖课去周三第 13 节，仍 2 节长 → 13..14 越界
        val err = CourseDragLanding.validateSwap(dragged, target, blocks, 13)
        assertNotNull(err, "对调后越出 13 节必须拒绝")
        assertTrue(err!!.contains("超出"), "拒绝文案要说清是「超出」，实际：$err")
        val res = CourseDragLanding.plan(
            dragged, hit, CourseDragLanding.Mode.SWAP,
            CourseDragLanding.Scope.ALL_WEEKS, blocks, 13,
        )
        assertTrue(res.isFailure, "越界的对调必须在组装计划时就被拦下")
    }

    @Test
    @DisplayName("对调后与第三方重叠 → 拒绝且点名对方")
    fun planSwapRejectedWhenThirdParty() {
        val dragged = course(1L, 1, 1, 1)     // 周一第 1 节
        val target = course(2L, 3, 2, 2)      // 周三第 2 节
        // 第三方占周一第 1-2 节：对调后 target 要搬到周一第 1 节 → 撞上
        val third = course(3L, 1, 1, 2, name = "数据库")
        val blocks = listOf(dragged, target, third)
        val err = CourseDragLanding.validateSwap(dragged, target, blocks, 13)
        assertNotNull(err)
        assertTrue(err!!.contains("数据库"), "拒绝文案必须点名冲突的那门课，实际：$err")
    }

    @Test
    @DisplayName("落点有课却不给 mode → 拒绝")
    fun planOccupiedRequiresMode() {
        val dragged = course(1L, 1, 1, 2)
        val target = course(2L, 3, 5, 6)
        val blocks = listOf(dragged, target)
        val hit = CourseDragLanding.hitTest(blocks, 1L, 3, 5, 6, 13)
        val res = CourseDragLanding.plan(
            dragged, hit, CourseDragLanding.Mode.MOVE,
            CourseDragLanding.Scope.THIS_WEEK, blocks, 13,
        )
        assertTrue(res.isFailure, "落点有课时 MOVE 是非法组合")
    }

    @Test
    @DisplayName("落点非法 → 组装计划失败并带专属文案")
    fun planRejectsInvalidHit() {
        val dragged = course(1L, 1, 1, 2)
        val r1 = CourseDragLanding.plan(
            dragged, CourseDragLanding.Hit.Invalid, CourseDragLanding.Mode.MOVE,
            CourseDragLanding.Scope.THIS_WEEK, listOf(dragged), 13,
        )
        assertEquals(CourseDragLanding.TEXT_INVALID_DROP, r1.exceptionOrNull()?.message)

        val r2 = CourseDragLanding.plan(
            dragged, CourseDragLanding.Hit.OutOfRange, CourseDragLanding.Mode.MOVE,
            CourseDragLanding.Scope.THIS_WEEK, listOf(dragged), 13,
        )
        assertEquals(CourseDragLanding.TEXT_OUT_OF_RANGE, r2.exceptionOrNull()?.message)
    }

    // ══════════════════════════════════════════════════════════════════
    // 5. 结果文案（mode × scope 必须进文案）
    // ══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("结果文案按 mode × scope 有五种不同表述")
    fun resultTextDistinguishesModeAndScope() {
        fun plan(mode: CourseDragLanding.Mode, scope: CourseDragLanding.Scope) =
            CourseDragLanding.Plan(
                mode = mode, scope = scope, draggedId = 1L,
                targetDay = 3, targetStart = 5, draggedSpan = 2,
                fromDay = 1, fromStart = 1,
            )
        val texts = listOf(
            CourseDragLanding.resultText(plan(CourseDragLanding.Mode.MOVE, CourseDragLanding.Scope.THIS_WEEK)),
            CourseDragLanding.resultText(plan(CourseDragLanding.Mode.MOVE, CourseDragLanding.Scope.ALL_WEEKS)),
            CourseDragLanding.resultText(plan(CourseDragLanding.Mode.COVER, CourseDragLanding.Scope.THIS_WEEK)),
            CourseDragLanding.resultText(plan(CourseDragLanding.Mode.COVER, CourseDragLanding.Scope.ALL_WEEKS)),
            CourseDragLanding.resultText(plan(CourseDragLanding.Mode.SWAP, CourseDragLanding.Scope.THIS_WEEK)),
        )
        assertEquals(5, texts.toSet().size, "五种组合必须给五条不同文案，实际 $texts")
        texts.forEach {
            assertTrue(it.contains("周三第 5 节"), "文案必须含目标格，实际：$it")
        }
    }

    @Test
    @DisplayName("weekChar 越界回落空串")
    fun weekCharSafe() {
        assertEquals("一", CourseDragLanding.weekChar(1))
        assertEquals("日", CourseDragLanding.weekChar(7))
        assertEquals("", CourseDragLanding.weekChar(0))
        assertEquals("", CourseDragLanding.weekChar(8))
    }

    // ══════════════════════════════════════════════════════════════════
    // 6. 真机实测发现的两个缺陷的回归闸门
    // ══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("缺陷回归：跨节块落地后时长不得退化成 1 节")
    fun planKeepsSpanOfMultiPeriodBlock() {
        // 真机实测缺陷：`onDragDrop` 里 `pendingSpan = dragSpan` 写在 `resetDragTransient()`
        // 之后，而后者已把 dragSpan 复位成 1 → 跨 2 节的块落地后被算成 1 节（高数 1-2 节变第 1 节）。
        // 这里从 plan 的入参侧钉死「时长必须由被拖块自己决定」：
        // 只要 dragged.span 是 2，targetEnd 就必须是 targetStart + 1。
        val dragged = CourseDragLanding.LandingCourse(
            id = 1L, name = "高等数学",
            dayOfWeek = 1, startPeriod = 1, endPeriod = 2,   // span = 2
        )
        val plan = CourseDragLanding.plan(
            dragged = dragged,
            hit = CourseDragLanding.Hit.Empty(4, 1),
            mode = CourseDragLanding.Mode.MOVE,
            scope = CourseDragLanding.Scope.THIS_WEEK,
            blocks = listOf(dragged),
            periodCount = 13,
            weekIndex = 1,
        ).getOrThrow()
        assertEquals(2, plan.draggedSpan, "跨 2 节的块，计划里的时长必须是 2")
        assertEquals(1, plan.targetStart)
        assertEquals(2, plan.targetEnd, "目标结束节必须是 1+2-1 = 2，不得退化成 1 节")
    }

    @Test
    @DisplayName("缺陷回归：落到表头/行标必须给 Invalid（不是合法格）")
    fun hitTestRejectsHeaderArea() {
        // 真机实测：把块往上拖到表头区，落点却算成「周五第 1 节」合法格 ——
        // 因为 targetSlot 的 coerceIn 把越界行夹回了 1。
        // 现在由 resolveDrop 在坐标→格这一步判三态，这里钉住三条边界。
        val cols = listOf(1, 2, 3, 4, 5, 6, 7)
        val colW = 100f
        val rowH = 100f

        // ① 向上拖出网格顶（-3 格）→ Outside（表头区）
        val up3 = CourseDragMath.resolveDrop(
            originDay = 1, originStart = 3,
            offsetX = 0f, offsetY = -3 * rowH,
            columnWidthPx = colW, rowHeightPx = rowH,
            visibleColumns = cols, periodCount = 13,
        )
        assertTrue(up3 is CourseDragMath.Drop.Outside, "向上拖 3 格（到第 0 节/表头）必须 Outside，实际 $up3")

        // ② 向下拖出最后一节（13 + 3 = 16 > 13）→ BeyondPeriods（文案不同）
        val down3 = CourseDragMath.resolveDrop(
            originDay = 1, originStart = 13,
            offsetX = 0f, offsetY = 3 * rowH,
            columnWidthPx = colW, rowHeightPx = rowH,
            visibleColumns = cols, periodCount = 13,
        )
        assertTrue(down3 is CourseDragMath.Drop.BeyondPeriods, "向下拖出第 13 节必须 BeyondPeriods，实际 $down3")

        // ③ 向右拖出可见列（第 7 列再往右）→ Outside
        val right1 = CourseDragMath.resolveDrop(
            originDay = 7, originStart = 3,
            offsetX = 1 * colW, offsetY = 0f,
            columnWidthPx = colW, rowHeightPx = rowH,
            visibleColumns = cols, periodCount = 13,
        )
        assertTrue(right1 is CourseDragMath.Drop.Outside, "第 7 列再往右必须 Outside，实际 $right1")
    }

    @Test
    @DisplayName("resolveDrop：网格内正常落点给 Inside 且格子正确")
    fun resolveDropInside() {
        val cols = listOf(1, 2, 3, 4, 5, 6, 7)
        val d = CourseDragMath.resolveDrop(
            originDay = 1, originStart = 1,
            offsetX = 3 * 100f, offsetY = 2 * 100f,   // 右 3 格、下 2 行
            columnWidthPx = 100f, rowHeightPx = 100f,
            visibleColumns = cols, periodCount = 13,
        )
        assertTrue(d is CourseDragMath.Drop.Inside)
        assertEquals(4, (d as CourseDragMath.Drop.Inside).slot.dayOfWeek, "周一再右 3 格 = 周四")
        assertEquals(3, d.slot.startPeriod, "第 1 节下 2 行 = 第 3 节")
    }

    // ══════════════════════════════════════════════════════════════════
    // 7. D34 补：底部 120dp 落点区（10 §2.4 L118 / §8 L286 / §9 第 20 条）
    // ══════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("无底垫时拖到最后一节下方 → BeyondPeriods")
    fun dropBeyondWithoutSpacer() {
        val cols = listOf(1, 2, 3, 4, 5, 6, 7)
        // 从第 13 节往下拖 2 行 → 第 15 节，超出 13
        val d = CourseDragMath.resolveDrop(
            originDay = 1, originStart = 11,
            offsetX = 0f, offsetY = 4 * 100f,
            columnWidthPx = 100f, rowHeightPx = 100f,
            visibleColumns = cols, periodCount = 13,
            bottomSpacerPx = 0f,
        )
        assertTrue(d is CourseDragMath.Drop.BeyondPeriods, "无底垫必须判超限，实际 $d")
    }

    @Test
    @DisplayName("有底垫时落在底垫内 → 仍算最后一节")
    fun dropInsideSpacerClampsToLastPeriod() {
        val cols = listOf(1, 2, 3, 4, 5, 6, 7)
        // 第 13 节 + 1 行 = 14，超出 periods；底垫高 120px = 1.2 格 → 应算落在第 13 节
        val d = CourseDragMath.resolveDrop(
            originDay = 1, originStart = 13,
            offsetX = 0f, offsetY = 1 * 100f,
            columnWidthPx = 100f, rowHeightPx = 100f,
            visibleColumns = cols, periodCount = 13,
            bottomSpacerPx = 120f,
        )
        assertTrue(d is CourseDragMath.Drop.Inside, "底垫内必须判 Inside，实际 $d")
        assertEquals(13, (d as CourseDragMath.Drop.Inside).slot.startPeriod, "必须夹到最后一节")
    }

    @Test
    @DisplayName("超出底垫高度仍 → BeyondPeriods（底垫不是无限落点区）")
    fun dropBeyondSpacerStillRejected() {
        val cols = listOf(1, 2, 3, 4, 5, 6, 7)
        // 第 13 节 + 5 行 = 18，底垫只够 1.2 格 → 必须仍判超限
        val d = CourseDragMath.resolveDrop(
            originDay = 1, originStart = 13,
            offsetX = 0f, offsetY = 5 * 100f,
            columnWidthPx = 100f, rowHeightPx = 100f,
            visibleColumns = cols, periodCount = 13,
            bottomSpacerPx = 120f,
        )
        assertTrue(d is CourseDragMath.Drop.BeyondPeriods, "超出底垫必须判超限，实际 $d")
    }

    @Test
    @DisplayName("底垫常量与 Tokens 数值一致（120dp）")
    fun bottomSpacerConstantMatchesToken() {
        // 规格 10 §2.4 L118 定值 120dp；state 里的常量与 Tokens.Dim.courseGridBottomSpacer
        // 必须同值，否则「空出的高度」与「判定的高度」会分叉。
        assertEquals(120f, com.workspace.timetable.ui.screens.timetable.state.CourseTableState.BOTTOM_SPACER_DP)
    }
}
