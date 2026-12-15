package com.workspace.timetable.ui.screens.timetable.geometry

/**
 * 一层周底色的绘制矩形（纯数据，供 Canvas 直接画）。
 *
 * @property weekNo  绝对周号（1..maxWeek），用于取色判奇偶
 * @property left    矩形左缘（已裁剪到七列区，>= axisPx）
 * @property right   矩形右缘（已裁剪到视口，<= viewportWidth）
 * @property alpha   该矩形的不透明度（0..1；`unify=0` 时只会是 0 或 1）
 * @property drawLine 是否在这一格左缘画分界线
 * @property lineX   分界线的 x 坐标
 */
data class WeekBand(
    val weekNo: Int,
    val left: Float,
    val right: Float,
    val alpha: Float,
    val drawLine: Boolean,
    val lineX: Float,
)

/**
 * 周交替底色的**纯函数**算法（`10_课表页-布局与渲染.md` §2.8 第 2 层）。
 *
 * 移植自原项目 `domain/course/WeekBandMath.kt`（152 行，第 93 轮抽出以便单测穷举）。
 * **不要自己发明判据** —— 下面每一条都是原项目踩过坑之后定下的。
 *
 * ## 规格（`10 §2.8` L240 / L252，逐字）
 *
 * > | 2 | 周交替底色（内容层） | 通区，按周铺底 | **恒在** |
 * >
 * > **第 2 层**：按绝对周号奇偶铺底，底色 = `colorBgSubtle` 压到 **62% 不透明度**；
 * > 周与周之间画 **2dp** `colorDivider` 分界线。主表头、星期表头、内容层三层共用同一套几何，
 * > 但**相位不同**（主表头与内容层为奇数周铺底，星期表头为偶数周铺底），
 * > 竖着看呈「铺 / 不铺 / 铺」。长按主表头进入滑条态时，三层一起在 240ms 内渐变到「全铺」
 * > （斑马纹被填平），退出时 320ms 淡回交错。
 *
 * ## 为什么不用 `floor(cont + delta)`（原项目第 92→93 轮的坑）
 *
 * 第 92 轮把判据写成连续坐标 `cont = currentWeek − translateX / weekPx` 再取整。
 * 但 `floor` 在整数处是**阶跃**：
 *
 * ```
 * 第 1 周右拖，translateX = 0.001
 *   cont = 1 − 0.001/970 = 0.999999
 *   floor(cont + 0) = 0  → weekNo = 0 → weekNo < 1 → 整层跳过
 * 结果：可见七列区 [axisPx, width] 一个矩形都没有 = 整片底色消失
 * ```
 *
 * 实测覆盖率 100% → **0%**。松手回弹到 0 那一帧整片重现 ——
 * 原项目用户原话：「拖动到第一周开头的限位的时候，背景颜色会跳变」。
 *
 * 同一个 `floor` 还导致普通拖动（第 5 周 → 第 6 周）时，
 * 所有 delta 窗格的 `floor` **同帧 +1** → 奇偶全部翻转 → 整片换色。
 *
 * ## 正确判据：绝对周号
 *
 * `weekNo = currentWeek + delta`。一格的底色只由「它是第几周」决定：
 * - 第 1 周铺、第 2 周不铺、第 3 周铺……（`phase=0`）
 * - 跨周时屏幕上的色带**跟着内容平移**，相邻格本来就是不同色
 *
 * ## 越界窗格：只按几何跳过，不按周号跳过
 *
 * `weekNo < 1` 或 `> maxWeek` 表示这一格不存在，但**不能整层 `continue`** ——
 * 否则第 1 周右拖时那唯一能覆盖可见区的窗格会被跳过。正确做法：
 * 只按**几何**判断是否在屏外（`right <= left`），让仍落在可见区的部分照常绘制。
 *
 * 这样 `currentWeek=1, translateX=+145.5` 时：
 * - `delta=0` → `weekNo=1`（有效）→ 几何覆盖 `[axisPx, axisPx+weekPx]` ✓
 * - `delta=-1` → `weekNo=0`（不存在）→ 跳过
 * - `delta=+1` → `weekNo=2` 但几何上在屏外 → 跳过
 * → 可见区**恒有覆盖** ✓
 *
 * ## 三条不可违反的性质
 *
 * 1. 任何 `translateX` 下可见区**恒有 band 覆盖**（不整片消失）
 * 2. `unify == 0f`（非长按）时 band 的 `(left, right, alpha)` **完全不随 translateX 变化**
 * 3. `unify > 0f`（长按滑条）时才允许 alpha 渐变 —— 用户：「变颜色的时候只是在长按滑条」
 */
object WeekBandMath {

    /** 窗格搜索范围：一屏最多露两周，±2 已覆盖半屏拖动 + 边界余量。 */
    private const val DELTA_RANGE = 2

    /**
     * 算出这一层要画的全部底色矩形。
     *
     * @param currentWeek   已提交的周号（>= 1）—— 必须用**同步基准周** `syncBaseWeek`，
     *                      不得用异步回传的 `currentWeek`（11 §10.6）
     * @param translateX    内容水平位移（左拖为负、右拖为正）
     * @param weekPx        一周宽度（px）
     * @param axisPx        左侧行标列宽（px），七列区从这里开始
     * @param viewportWidth 整个绘图区宽度（px）
     * @param maxWeek       课表总周数
     * @param phase         配色相位（网格 0 / 表头 1）
     * @param unify         长按滑条时的背景统一进度 0..1（非长按恒 0）
     */
    fun bandsFor(
        currentWeek: Int,
        translateX: Float,
        weekPx: Float,
        axisPx: Float,
        viewportWidth: Float,
        maxWeek: Int,
        phase: Int,
        unify: Float,
    ): List<WeekBand> {
        if (weekPx <= 0f || !weekPx.isFinite()) return emptyList()
        if (!translateX.isFinite() || !axisPx.isFinite() || !viewportWidth.isFinite()) {
            return emptyList()
        }
        if (viewportWidth <= axisPx) return emptyList()
        val u = unify.coerceIn(0f, 1f)
        val top = maxWeek.coerceAtLeast(1)
        val out = ArrayList<WeekBand>(DELTA_RANGE * 2 + 1)
        for (delta in -DELTA_RANGE..DELTA_RANGE) {
            // ── 位置：与表头/网格同一几何 ──
            // 直接用 `delta * weekPx + translateX`，保证这一层与表头、网格用同一个坐标式。
            val rawLeft = delta * weekPx + translateX + axisPx
            if (!rawLeft.isFinite()) continue
            // ── 这一格是不是真实存在的一周 ──
            // `absoluteWeek` 是**绝对周号**（不随 translateX 漂移）：
            // 第 1 周右拖时 delta=0 → 1（存在）、delta=-1 → 0（不存在）。
            // 越界窗格直接不画 —— 它本来就不该有颜色。
            // 可见区左端那段「第 0 周的地盘」由 delta=0 的窗格边界补满负责。
            val absoluteWeek = currentWeek + delta
            val exists = absoluteWeek in 1..top
            if (!exists) continue
            // ── 几何裁剪到七列区 ──
            var left = maxOf(rawLeft, axisPx)
            var right = minOf(rawLeft + weekPx, viewportWidth)
            // 边界补满：第 1 周右拖时左侧露出「第 0 周」的地盘（那一周不存在，
            // 但屏幕区域仍在可见区内），用第 1 周的底色填满，避免留下白边。末周左拖对称。
            val pushedRightAtFirst = delta == 0 && currentWeek <= 1 && translateX > 0f
            val pushedLeftAtLast = delta == 0 && currentWeek >= top && translateX < 0f
            if (pushedRightAtFirst) left = axisPx
            if (pushedLeftAtLast) right = viewportWidth
            // ★ 只按几何跳过：没有可见面积才跳过
            if (right <= left) continue
            val weekNo = absoluteWeek
            // 相位决定这一格铺不铺：phase=0 → 奇数周铺；phase=1 → 偶数周铺
            val painted = (weekNo % 2 == 1) != (phase % 2 == 1)
            // unify：本来不铺的格按比例补上，斑马纹被填平
            val alpha = if (painted) 1f else u
            if (alpha <= 0.001f) continue
            // 分界线画在格左缘（且不能画到行标列上）
            val lineX = rawLeft
            val drawLine = lineX >= axisPx && lineX < viewportWidth
            out += WeekBand(
                weekNo = weekNo,
                left = left,
                right = right,
                alpha = alpha,
                drawLine = drawLine,
                lineX = lineX,
            )
        }
        return out
    }
}
