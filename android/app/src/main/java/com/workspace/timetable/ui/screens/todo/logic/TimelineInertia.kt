package com.workspace.timetable.ui.screens.todo.logic

/**
 * 时间轴惯性三档。依据 30_待办页.md §5.1 与第 9 节第 27–31 条：
 * - 三档各自带衰减，**不得**给所有速度传同一个摩擦系数
 * - 起滑阈值 40px/s（不是 150px/s）；初速上限 16000px/s
 * - 抬手速度系数一律 1.00，不得在松手瞬间砍掉初速
 * - 衰减按「每毫秒」折算，每帧按经过毫秒数取幂，不得当成「每帧」衰减
 */
object TimelineInertia {

    const val START_THRESHOLD_PX_S: Double = 40.0
    const val MAX_VELOCITY_PX_S: Double = 16000.0

    /** 轻推：< 600px/s */
    private const val LIGHT_DECAY = 0.9985
    private const val LIGHT_STOP = 60.0

    /** 中速：600~2200px/s */
    private const val MEDIUM_DECAY = 0.9980
    private const val MEDIUM_STOP = 80.0

    /** 快甩：> 2200px/s */
    private const val FAST_DECAY = 0.9975
    private const val FAST_STOP = 100.0

    fun decayFor(velocityPxPerSec: Double): Double = when {
        velocityPxPerSec < 600.0 -> LIGHT_DECAY
        velocityPxPerSec <= 2200.0 -> MEDIUM_DECAY
        else -> FAST_DECAY
    }

    fun stopThresholdFor(velocityPxPerSec: Double): Double = when {
        velocityPxPerSec < 600.0 -> LIGHT_STOP
        velocityPxPerSec <= 2200.0 -> MEDIUM_STOP
        else -> FAST_STOP
    }

    fun shouldStart(velocityPxPerSec: Double): Boolean =
        kotlin.math.abs(velocityPxPerSec) >= START_THRESHOLD_PX_S

    /** 初速系数 1.00 + 16000px/s 封顶。 */
    fun initialVelocity(releasePxPerSec: Double): Double {
        val clamped = releasePxPerSec.coerceIn(-MAX_VELOCITY_PX_S, MAX_VELOCITY_PX_S)
        return clamped
    }

    /** 按经过毫秒数取幂衰减（每毫秒折算）。 */
    fun advanceVelocity(velocityPxPerSec: Double, elapsedMillisPerFrame: Long): Double {
        if (elapsedMillisPerFrame <= 0L) return velocityPxPerSec
        val decay = decayFor(kotlin.math.abs(velocityPxPerSec))
        return velocityPxPerSec * Math.pow(decay, elapsedMillisPerFrame.toDouble())
    }

    /** 本帧位移（像素）= 速度 × 毫秒 / 1000。 */
    fun frameDeltaPx(velocityPxPerSec: Double, elapsedMillisPerFrame: Long): Double =
        velocityPxPerSec * elapsedMillisPerFrame.toDouble() / 1000.0

    /** 是否已到停止阈值。 */
    fun isStopped(velocityPxPerSec: Double): Boolean =
        kotlin.math.abs(velocityPxPerSec) < stopThresholdFor(kotlin.math.abs(velocityPxPerSec))
}
