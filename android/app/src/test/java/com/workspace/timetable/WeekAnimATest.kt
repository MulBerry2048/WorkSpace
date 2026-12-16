package com.workspace.timetable

import com.workspace.timetable.ui.screens.timetable.logic.WeekAnimA
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * **A 动画**（切周动画，W27）的回归闸门。
 *
 * ## 守的是什么
 *
 * 原项目第 87~90 轮把积分自变量写反过（`v(t)` 而不是 `v(T−t)`），
 * 表现为「动画前 1 秒在加速、之后才匀速」，用户反馈「你现在的情况是慢慢加速了」。
 * 第 91 轮修正后要求：**满速起步 → 末尾减速到 0 → 恰好到达终点**。
 *
 * 这类缺陷编译通过、页面不崩、动画「看起来有在动」，唯一能拦住它的形状
 * 就是把「速度曲线形状」写成断言。所以这里钉四类可验证性质：
 *
 * 1. **起点满速**（长距离时起始速度 = Vmax，不是 0）；
 * 2. **单调不减**（位移不能回头）；
 * 3. **终点精确到位**（`progress(T) == 1`，且 `progress(T+ε)` 仍是 1）；
 * 4. **用户举例逐字吻合**（T=0.5 时起始速度 = Vmax/4）。
 *
 * 另外补一条「短距离/长距离两段公式在分界点连续」，防止有人把 if 分支写歪。
 *
 * ### 方法名一律 ASCII
 *
 * Windows + GBK 下中文反引号方法名会让 JUnit5 装载失败，详见 `AppInfoVersionTest` 类注释。
 */
class WeekAnimATest {

    private val screenPx = 970f // 1080 − 110

    @Test
    @DisplayName("W27: long distance starts at max speed, not from zero")
    fun longDistanceStartsAtMaxSpeed() {
        val vmax = WeekAnimA.maxSpeedPx(screenPx)
        // 分界点 = Vmax/3 ≈ 3233px（≈ 3.33 周）。取跨 5 周 = 4850px，
        // 明确落在「含匀速段」一侧，起始速度才是满速。
        // （跨 3 周只有 2910px，仍属全程减速、T ≈ 0.97s —— 这一点本身也是正确行为，
        //   见 durationContinuousAtBoundary。）
        val d = 5f * screenPx
        val total = WeekAnimA.durationSeconds(d, screenPx)
        assertTrue(total > WeekAnimA.DECEL_SECONDS, "跨 5 周应有匀速段，总时长 > 1s，实测 $total")
        val startSpeed = WeekAnimA.startSpeedPx(d, screenPx)
        assertEquals(vmax, startSpeed, vmax * 0.01f, "长距离必须满速起步（这是 A 动画的定义 1）")

        // 反证：第 91 轮之前的错误实现会让「前 1 秒位移恒为 0」。
        // 这里断言「第一个 16ms 帧就有位移」，把那类回归挡在门外。
        val firstFrame = WeekAnimA.displacedPx(0.016f, total, screenPx)
        assertTrue(firstFrame > 0f, "第一帧必须有位移（错误实现会得 0 = 先不动再加速冲）")
    }

    @Test
    @DisplayName("W27: displacement is monotonically non-decreasing and ends exactly at distance")
    fun displacementMonotonicAndExact() {
        val d = 2.5f * screenPx
        val total = WeekAnimA.durationSeconds(d, screenPx)
        assertTrue(total > 0f)
        var prev = 0f
        var t = 0f
        while (t <= total) {
            val cur = WeekAnimA.displacedPx(t, total, screenPx)
            assertTrue(cur >= prev - 0.01f, "位移不得回头：t=$t 时 $cur < $prev")
            prev = cur
            t += total / 200f
        }
        // 终点：累计位移必须正好 = D（定义 2「恰好到达目标终点」）
        val atEnd = WeekAnimA.displacedPx(total, total, screenPx)
        assertEquals(d, atEnd, d * 0.005f, "终点位移必须等于总距离")
    }

    @Test
    @DisplayName("W27: progress reaches 1 exactly at total duration and stays 1")
    fun progressReachesOneAndStays() {
        val d = 1.4f * screenPx
        val total = WeekAnimA.durationSeconds(d, screenPx)
        assertEquals(0f, WeekAnimA.progress(0f, d, screenPx), 0.0001f, "t=0 进度必须为 0")
        assertEquals(1f, WeekAnimA.progress(total, d, screenPx), 0.0001f, "t=T 进度必须为 1")
        assertEquals(1f, WeekAnimA.progress(total * 3f, d, screenPx), 0.0001f, "超时后仍为 1")
        assertEquals(1f, WeekAnimA.progress(0.5f, 0f, screenPx), 0.0001f, "位移 0 视为已到位")
    }

    @Test
    @DisplayName("W27: short duration start speed matches the user's 0.5s example")
    fun shortDurationMatchesUserExample() {
        // 用户第 4 条：「当动画时间只有 0.5 秒则计算从最高速度开始按照变加速度减速到零的
        // 过程中 0.5 秒的时候的速度去设定为起始速度」→ Vmax · 0.5² = Vmax/4
        val vmax = WeekAnimA.maxSpeedPx(screenPx)
        assertEquals(vmax / 4f, WeekAnimA.speedAtRemainingPx(0.5f, screenPx), vmax * 0.001f)
        assertEquals(vmax, WeekAnimA.speedAtRemainingPx(1f, screenPx), vmax * 0.001f)
        assertEquals(0f, WeekAnimA.speedAtRemainingPx(0f, screenPx), 0.001f, "终点速度必须为 0")
        // 减速段之外（还剩 >1s）速度封顶在 Vmax
        assertEquals(vmax, WeekAnimA.speedAtRemainingPx(5f, screenPx), vmax * 0.001f)
    }

    @Test
    @DisplayName("W27: duration is continuous across the long/short formula boundary")
    fun durationContinuousAtBoundary() {
        val vmax = WeekAnimA.maxSpeedPx(screenPx)
        // 分界点 D = Vmax·L³/3
        val threshold = vmax / 3f
        val below = WeekAnimA.durationSeconds(threshold * 0.999f, screenPx)
        val above = WeekAnimA.durationSeconds(threshold * 1.001f, screenPx)
        assertEquals(below, above, 0.01f, "两段公式在分界点必须连续（否则时长会跳）")
        // 分界点两侧都应接近 1 秒
        assertEquals(1f, below, 0.02f)
        assertEquals(1f, above, 0.02f)
    }

    @Test
    @DisplayName("W27: positionPx keeps the sign of the requested distance")
    fun positionKeepsSign() {
        val d = 2f * screenPx
        val total = WeekAnimA.durationSeconds(d, screenPx)
        val forward = WeekAnimA.positionPx(total * 0.5f, d, screenPx)
        val backward = WeekAnimA.positionPx(total * 0.5f, -d, screenPx)
        assertTrue(forward > 0f, "正向位移应为正")
        // 对称性：|正向| 与 |反向| 在同一时刻相等
        assertEquals(forward, -backward, 0.01f, "反向位移应严格对称")
    }

    @Test
    @DisplayName("W27: fixed-duration progress matches the A curve shape at 220ms")
    fun fixedDurationProgressShape() {
        // 滑条逐周切换用 220ms 压缩版：形状必须与 A 动画同源
        val total = 0.22f
        assertEquals(0f, WeekAnimA.progressAtFixedDuration(0f, total), 0.0001f)
        assertEquals(1f, WeekAnimA.progressAtFixedDuration(total, total), 0.0001f)
        assertEquals(1f, WeekAnimA.progressAtFixedDuration(total * 2f, total), 0.0001f)
        // 单调不减
        var prev = 0f
        var t = 0f
        while (t <= total) {
            val cur = WeekAnimA.progressAtFixedDuration(t, total)
            assertTrue(cur >= prev - 0.0001f, "压缩版进度也不得回头")
            prev = cur
            t += total / 50f
        }
        // 起点速度不为 0（形状上是「先快后慢」而不是「先慢后快」）：
        // 前 25% 时长应走掉明显多于 25% 的距离
        val quarter = WeekAnimA.progressAtFixedDuration(total * 0.25f, total)
        assertTrue(quarter > 0.25f, "A 曲线的前 25% 时间应走掉超过 25% 的距离（先快后慢）")
    }

    @Test
    @DisplayName("W27: bad inputs degrade safely instead of producing NaN")
    fun badInputsDegradeSafely() {
        assertEquals(0f, WeekAnimA.durationSeconds(Float.NaN, screenPx), 0f)
        assertEquals(0f, WeekAnimA.durationSeconds(screenPx, 0f), 0f)
        assertEquals(0f, WeekAnimA.maxSpeedPx(Float.NaN), 0f)
        assertEquals(0f, WeekAnimA.displacedPx(Float.NaN, 1f, screenPx), 0f)
        assertEquals(1f, WeekAnimA.progress(0.1f, Float.NaN, screenPx), 0f)
        assertTrue(WeekAnimA.progress(Float.NaN, screenPx, screenPx).isFinite())
    }
}
