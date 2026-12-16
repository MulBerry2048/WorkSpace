package com.workspace.timetable.ui.screens.timetable.logic

import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.min

/**
 * **A 动画**（切周动画）的纯数学（原项目 `domain/course/WeekAnimA.kt` 182 行，逐式照搬）。
 *
 * ## 用户定义（原项目第 87 轮逐句记录，本工程沿用）
 *
 * 1. 「有一个手滑动能滑到的最快速度，以这个速度为起始滑动」
 * 2. 「到结束点之前一秒开始减速，一秒后速度到零且恰好到达目标终点」
 * 3. 「减速的加速度从高到低，速度曲线应当呈现一个二次函数图像的一边」
 * 4. 「当开始滑动到停止滑动的时间不足一秒的时候，按照时间对应的速度为起始速度。
 *    当动画时间只有 0.5 秒则计算从最高速度开始按照变加速度减速到零的过程中
 *    0.5 秒的时候的速度去设定为起始速度」
 *
 * 原项目第 91 轮的补充（关键）：
 * 「我期望的那种效果类似于手拖动的速度反馈，你按照 {人手快速拖动且恰好在目标终点停下来}
 * 这个过程中的动画来做」——手指离开那一刻速度**最大**，之后越来越慢，最后恰好停住。
 *
 * ## 模型（一条曲线，不需要分支）
 *
 * 自变量用「**距终点还剩几秒**」`s`：
 * ```
 * v(s) = Vmax · min(s, 1)²
 * ```
 * - `s >= 1` → `v = Vmax`（**匀速段** = 「以最快速度起始滑动」）
 * - `s < 1`  → `v = Vmax·s²`（**减速段**，加速度 `|a| = 2·Vmax·s` 从 2Vmax 降到 0）
 * - 定义 4 自然满足：总时长 `T < 1` 时整段就是这条曲线的最后 T 秒，
 *   起始速度 = `Vmax·T²`。T=0.5 → `Vmax/4`，与用户举例逐字吻合。
 *
 * ## ★原项目第 91 轮修的致命错误：积分的自变量用反了★
 *
 * 位移必须是 `v` 对**时间**积分：`F(t) = ∫_0^t v(T−τ) dτ`。
 * 原项目第 87~90 轮曾写成 `F(t) = Vmax·[max(0,t−1) + min(t,1)³/3]`（错），
 * 它等于把自变量当成**已用时间 t**，于是动画**前 1 秒在按 t² 加速**、之后才匀速
 * —— 与实际要求恰好相反，用户反馈「慢慢加速了」正是此。
 *
 * ## 正确积分（统一式，对任意 T 成立）
 *
 * 设 `L = min(T, 1)`（减速段总长）、`K = T − L`（匀速段总长）、`s = T − t`（剩余秒）：
 * ```
 * F(t) = Vmax · [ min(t, K) + (L³ − min(s, L)³) / 3 ]
 * ```
 * 校验：
 * - `t=0` → `0`
 * - `t=T` → `Vmax·(K + L³/3)` = 总位移 D
 * - `T>=1`（L=1）：`D = Vmax·(T−1+1/3)` → `T = D/Vmax + 2/3`
 * - `T<1` （L=T）：`D = Vmax·T³/3` → `T = ∛(3D/Vmax)`
 * - 终点速度 `v(T) = 0`
 * - 起始速度 `v(0) = Vmax·min(T,1)²`：`T>=1` 时 = Vmax（**第一帧满速**）
 *
 * ## 为什么抽成 object
 *
 * 有「反解时长 + 单调性 + 用户举例 + 起始满速」四类可验证性质，
 * 纯函数才能 JVM 单测；埋进 `withFrameNanos` 循环就只能靠肉眼。
 */
object WeekAnimA {

    /**
     * 「手滑动能滑到的最快速度」：一屏宽用 **0.10** 秒滑完（Vmax ≈ 10×一屏/秒）。
     *
     * 原项目第 90 轮用户要求「速度要更快」时从 1/0.33 调到 1/0.15，
     * 第 91 轮定为 1/0.10 —— 该轮反馈的问题是**加速度方向**错了，不是速度上限。
     */
    const val SCREEN_PER_SECOND: Float = 1.0f / 0.10f

    /** 减速段时长（秒）—— 用户：「到结束点之前一秒开始减速」。 */
    const val DECEL_SECONDS: Float = 1.0f

    /** 手滑动最快速度（px/s）。@param screenPx 一屏（一周）的像素宽度 */
    fun maxSpeedPx(screenPx: Float): Float {
        if (!screenPx.isFinite() || screenPx <= 0f) return 0f
        return screenPx * SCREEN_PER_SECOND
    }

    /**
     * 给定位移，返回 A 动画总时长（秒）。
     *
     * - `D >= Vmax·L³/3`（长距离，含匀速段）：`T = D/Vmax + 2L/3`
     * - 否则（全程减速）：`T = ∛(3D/Vmax)`
     *
     * @return 秒；位移 0 / 参数不可信时返回 0
     */
    fun durationSeconds(distancePx: Float, screenPx: Float): Float {
        if (!distancePx.isFinite() || !screenPx.isFinite()) return 0f
        val d = abs(distancePx)
        if (d <= 0f || screenPx <= 0f) return 0f
        val vmax = maxSpeedPx(screenPx)
        if (vmax <= 0f) return 0f
        val l = DECEL_SECONDS
        // 分界点：T<1 时 D = Vmax·T³/3，T=1 时 D = Vmax/3 → 分界 D = Vmax/3
        val threshold = vmax * l * l * l / 3f
        return if (d >= threshold) {
            d / vmax + l * 2f / 3f
        } else {
            val x = 3.0 * d.toDouble() / vmax.toDouble()
            if (x <= 0.0) 0f else cbrt(x).toFloat()
        }
    }

    /**
     * 起点走 [tSeconds] 秒后的**累计位移**（px，正值）。
     *
     * `F(t) = Vmax · [ min(t, K) + (L³ − min(T−t, L)³) / 3 ]`，`K = T − L`
     *
     * @param tSeconds 已播放时长
     * @param totalSeconds A 动画总时长（由 [durationSeconds] 得到）
     * @param screenPx 一屏像素宽
     */
    fun displacedPx(tSeconds: Float, totalSeconds: Float, screenPx: Float): Float {
        if (!tSeconds.isFinite() || tSeconds <= 0f) return 0f
        if (!totalSeconds.isFinite() || totalSeconds <= 0f) return 0f
        val vmax = maxSpeedPx(screenPx)
        if (vmax <= 0f) return 0f
        val l = min(totalSeconds, DECEL_SECONDS)   // 减速段时长
        val k = totalSeconds - l                   // **匀速段时长**
        val t = min(tSeconds, totalSeconds)
        val s = totalSeconds - t                   // 剩余秒数
        // 匀速段已走时间 = min(t, K)，**不是** `t − min(t, L)`。
        // 写成后者时 `t < L` 会得 0 → 动画前 L 秒位移恒为 0（原项目实测日志证实），
        // 表现为「先不动、再加速冲」= 用户说的「慢慢加速」。
        val uniformPart = min(t, k)
        val decelRemaining = min(s, l)
        val decelPart = (l * l * l - decelRemaining * decelRemaining * decelRemaining) / 3f
        return vmax * (uniformPart + decelPart)
    }

    /**
     * 距终点还剩 [remainingSeconds] 秒时的速度（px/s）。`v(s) = Vmax · min(s,1)²`
     */
    fun speedAtRemainingPx(remainingSeconds: Float, screenPx: Float): Float {
        val vmax = maxSpeedPx(screenPx)
        if (vmax <= 0f || !remainingSeconds.isFinite()) return 0f
        val s = min(remainingSeconds, DECEL_SECONDS)
        return vmax * s * s
    }

    /**
     * A 动画的**起始速度**（px/s）。
     *
     * 长距离 = Vmax（**满速起步**，人手快速甩动的效果）；短距离按用户第 4 条 = `Vmax·T²`。
     */
    fun startSpeedPx(distancePx: Float, screenPx: Float): Float =
        speedAtRemainingPx(durationSeconds(distancePx, screenPx), screenPx)

    /**
     * **动画进度**（0..1），直接喂给位移计算。`progress(t) = F(t) / D`
     *
     * 位移为 0 时返回 1（已经到位）；播放超时返回 1（**恰好到达目标终点**）。
     */
    fun progress(elapsedSeconds: Float, distancePx: Float, screenPx: Float): Float {
        val d = abs(distancePx)
        if (!d.isFinite() || d <= 0f) return 1f
        if (!elapsedSeconds.isFinite() || elapsedSeconds <= 0f) return 0f
        val total = durationSeconds(d, screenPx)
        if (total <= 0f) return 1f
        if (elapsedSeconds >= total) return 1f
        val moved = displacedPx(elapsedSeconds, total, screenPx)
        val p = moved / d
        if (!p.isFinite()) return 1f
        return p.coerceIn(0f, 1f)
    }

    /**
     * 按「已播放时长」算当前位置（**相对起点**，带符号）。
     */
    fun positionPx(elapsedSeconds: Float, totalDistancePx: Float, screenPx: Float): Float {
        val sign = if (totalDistancePx < 0f) -1f else 1f
        val d = abs(totalDistancePx)
        return sign * d * progress(elapsedSeconds, d, screenPx)
    }

    /**
     * 按**固定总时长**算进度（0..1）—— 这是滑条逐周切换用的压缩版。
     *
     * 原项目第 87 轮定案：滑条是**逐周连续**拖动的，用完整 A 动画（跨 1 周约 1 秒）
     * 会严重滞后于手指。所以「曲线形状照 A 动画、总时长压缩到 [totalSeconds]」。
     *
     * 实现上不用 [progress]（它的时长是反解出来的），而是把 [displacedPx] 里的
     * 减速段公式按 `L = min(T, DECEL)` 重算一遍，再除以总量归一化 —— 形状完全一致。
     *
     * 与 [progress] 的关系：当 `totalSeconds == durationSeconds(d, screenPx)` 时两者相等。
     *
     * @param elapsedSeconds 已播放时长
     * @param totalSeconds 压缩后的总时长（例如滑条的 0.22 秒）
     */
    fun progressAtFixedDuration(elapsedSeconds: Float, totalSeconds: Float): Float {
        if (!totalSeconds.isFinite() || totalSeconds <= 0f) return 1f
        if (!elapsedSeconds.isFinite() || elapsedSeconds <= 0f) return 0f
        if (elapsedSeconds >= totalSeconds) return 1f
        // 归一到「Vmax = 1」的形状函数，分母是同形状下的总位移
        val l = min(totalSeconds, DECEL_SECONDS)
        val k = totalSeconds - l
        val t = elapsedSeconds
        val s = totalSeconds - t
        val uniformPart = min(t, k)
        val decelRemaining = min(s, l)
        val decelPart = (l * l * l - decelRemaining * decelRemaining * decelRemaining) / 3f
        val total = k + l * l * l / 3f
        if (total <= 0f) return 1f
        val p = (uniformPart + decelPart) / total
        if (!p.isFinite()) return 1f
        return p.coerceIn(0f, 1f)
    }
}
