package com.workspace.timetable.ui.screens.timetable.gesture

/**
 * 手势仲裁（11 §2.2 / §2.5，源码依据 `GestureArbitration.kt`）。
 *
 * 五种手势轴，两轴严格互斥（`分开` 模式）或允许同时（`允许同时` 模式）。
 * 本文件是**纯逻辑**：不引用 Compose，可在 JVM 上断言。
 */
object GestureArbitration {

    /** 五种手势轴（11 源码依据 GestureArbitration.kt:22-28）。 */
    enum class Axis {
        NONE,
        HORIZONTAL,
        VERTICAL,
        PINCH,
        COURSE_DRAG,
        ;
    }

    /** 横竖两轴策略（14 §「横竖手势」设置行，默认「分开」）。 */
    enum class AxesMode(val wire: String) {
        /** 两轴严格互斥：先过死区那轴独占（默认）。 */
        SEPARATE("separate"),

        /** 允许同时：两轴各自独立生效。 */
        SIMULTANEOUS("simultaneous"),
        ;

        companion object {
            fun fromWire(raw: String?): AxesMode =
                if (raw?.trim() == SIMULTANEOUS.wire) SIMULTANEOUS else SEPARATE
        }
    }

    /**
     * 判定方向（11 §2.2 硬约束）：**不是角度，而是两轴累计位移的比较**。
     *
     * - 两轴都过死区（斜向拖动）→ 取累计位移绝对值更大者；
     * - 两轴绝对位移**完全相等** → 偏向**横向**（换周是课表页的主操作）；
     * - 只有一轴过死区 → 该轴直接胜出；
     * - 两轴都未过死区 → NONE。
     */
    fun decideAxis(
        dxPx: Float,
        dyPx: Float,
        touchSlopPx: Float,
    ): Axis {
        val absX = kotlin.math.abs(dxPx)
        val absY = kotlin.math.abs(dyPx)
        val xPassed = absX > touchSlopPx
        val yPassed = absY > touchSlopPx
        return when {
            xPassed && yPassed -> if (absX >= absY) Axis.HORIZONTAL else Axis.VERTICAL
            xPassed -> Axis.HORIZONTAL
            yPassed -> Axis.VERTICAL
            else -> Axis.NONE
        }
    }

    /**
     * 已持有独占权时是否允许另一轴接管（11 §2.5：独占权**不可被夺走**）。
     *
     * 「分开」模式下一旦某轴独占，另一轴整段让路，直到**所有**手指抬起
     * （按单指释放会让第二根手指重新进入竞争）。
     */
    fun canTakeOver(held: Axis, candidate: Axis, mode: AxesMode): Boolean = when {
        held == Axis.NONE -> true
        // 横滑中第二根手指落下：独占权不可被夺走，捏合不生效（11 §2.5）
        held == Axis.HORIZONTAL || held == Axis.VERTICAL -> mode == AxesMode.SIMULTANEOUS &&
            candidate != Axis.PINCH
        // 课块拖拽整段独占，网格手势让路（11 §2.2 第 3 条）
        held == Axis.COURSE_DRAG -> false
        // 捏合持有期间，其它轴不得抢
        held == Axis.PINCH -> false
        else -> true
    }

    /**
     * 捏合是否允许开始（11 §2.5 / 源码依据 GestureArbitration.kt:83-92）：
     * **仅在无人持锁时**才能开始。
     */
    fun canStartPinch(held: Axis): Boolean = held == Axis.NONE

    /**
     * 课块处于非空闲状态时，网格手势是否整段让路（11 §2.2 第 3 条）：
     * 待命 / 拖拽 / 选落点 / 落地中 / 回弹中任一，都要让路。
     */
    fun gridGestureYields(courseDragActive: Boolean): Boolean = courseDragActive

    /**
     * 「已过死区」标记是否在本帧撤销（11 §2.2 末段）：
     * 逐轴累计量在每次生效后清零，但**已过死区标记不在手势内撤销**，
     * 只有手指全部抬起才清除。否则该轴会间歇性失效（一顿一顿的段落感）。
     */
    fun clearPassedFlagOnFrame(): Boolean = false

    /** 只有所有手指抬起才释放独占权（11 §2.5）。 */
    fun releaseOnlyWhenAllPointersUp(remainingPointerCount: Int): Boolean =
        remainingPointerCount <= 0

    /**
     * 捏合结束后多久内不响应横移（04 §6.3：100ms）。
     *
     * 目的：防止松手瞬间画面横飞。
     */
    const val PINCH_LOCK_MS: Long = 100L

    /** 捏合死区：单帧缩放倍数偏离 1 小于此值视为噪声（04 §6.3：0.008）。 */
    const val PINCH_NOISE_THRESHOLD: Float = 0.008f

    /**
     * 捏合单帧缩放是否生效（04 §6.3）。
     *
     * @param frameScale 本帧两指间距比
     */
    fun isPinchEffective(frameScale: Float): Boolean =
        kotlin.math.abs(frameScale - 1f) >= PINCH_NOISE_THRESHOLD

    /**
     * 捏合缩放的行高倍率上下限（10 §2.4：0.4 ~ 1.6）。
     *
     * 注意「可用下限 0.15」是另一件事（源码依据 GridZoomBounds.kt）：0.4 是用户可达区间，
     * 0.15 是内部可用区间下限。这里只暴露用户可达区间。
     */
    const val ZOOM_MIN: Float = 0.4f
    const val ZOOM_MAX: Float = 1.6f

    /** 把捏合倍率夹到 0.4~1.6。 */
    fun clampZoom(scale: Float): Float = scale.coerceIn(ZOOM_MIN, ZOOM_MAX)

    /**
     * 捏合锚点（10 §2.4「捏合缩放以什么为锚点」）。
     *
     * 锚点 = 两指中心所在的那一节的行号；缩放后应保持锚点那一行在视口中的位置不变。
     * 返回需要补偿的纵向滚动量 px（正值表示内容需上移）。
     */
    fun pinchScrollCompensation(
        anchorRowBefore: Float,
        scaleBefore: Float,
        scaleAfter: Float,
        viewportTopRowPx: Float,
    ): Float {
        if (scaleBefore <= 0f) return 0f
        val ratio = scaleAfter / scaleBefore
        // 锚点行相对视口顶的像素距离按缩放比放大，差额需要滚动补偿
        return viewportTopRowPx * (ratio - 1f)
    }

    /**
     * 双击复位（00 §8 / 11 §8 硬指令）。
     *
     * 11 §8 明确：课表页**不存在双击手势**——「双击不复位、不换周」，
     * 源码全文 `onDoubleTap` 命中 0 处。若误加双击，会与单击跳周、长按进滑块三者互抢，
     * 长按永远进不去。
     *
     * 因此这里恒返回 false，且**不得**注册任何双击识别器。
     */
    fun doubleTapRegistered(): Boolean = false
}
