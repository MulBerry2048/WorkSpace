package com.workspace.timetable.system.haptic

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.workspace.timetable.ui.common.HapticTier

/**
 * 触觉反馈的**平台侧唯一发震入口**。
 *
 * ============================================================================
 * 为什么必须有这个文件
 * ============================================================================
 * 修复 B1 时核查出一个连带事实：本工程此前**一处发震都没有**。
 * `ui/common/LayoutMetrics.kt` 定义了 [HapticTier] 五档（时长 + 振幅）并写着
 * 「实际发震在 platform 侧实现（`Vibrator`）」，但那个实现从来没被写出来——
 * grep `Vibrator` / `performHapticFeedback` 在全工程零命中。
 *
 * 后果正是 42 §5.3 那条设置**无法被观测**：`app.vibration` 有读点、有开关、能写库，
 * 但没有一个发震点去读它。用户关掉振动开关，与开着时**完全一样**（都不震）。
 *
 * 与「空壳实现被绑定」是同一类缺陷，只是方向相反：那边是「有接口没实现」，
 * 这边是「有设置没消费者」。
 *
 * ============================================================================
 * 为什么不用 `performHapticFeedback`
 * ============================================================================
 * `View.performHapticFeedback(HapticFeedbackType.LongPress)` 的强度由**厂商/系统的
 * 触觉主题**决定，应用侧只能选「类型」不能选「强度」。同一台机器上 `LongPress`
 * 常常只是一次很轻的 tick 级反馈——02 §135 / 05 §702 要求的是
 * **45ms、满振幅**的明确「咚」，用 `performHapticFeedback` 做不到。
 *
 * 因此直接用 `Vibrator` + `VibrationEffect.createOneShot(ms, amplitude)`。
 *
 * ## 兜底顺序（minSdk 26，所以第二档实际不可达，保留是为了将来降 minSdk）
 *
 * 1. API 31+：`VibratorManager.defaultVibrator`；
 * 2. 老系统：`getSystemService(Vibrator)`；
 * 3. API 26+：`VibrationEffect`（本工程 minSdk 26，这一支恒成立）；
 * 4. 更老：已废弃的 `vibrate(long)`，本工程不会出现。
 *
 * **任何一步没有马达（模拟器、部分平板）都静默返回**——不能因为震动失败影响主流交互。
 * 这与 02 §135「无马达的设备静默跳过，不影响切页」逐字一致。
 *
 * ============================================================================
 * 总开关在哪判
 * ============================================================================
 * 规格（42 §5.3、05 §881）要求「所有触感受『振动反馈』总开关控制，关时一次都不发」。
 * `View.performHapticFeedback` 没有系统级总闸，只能在**调用点**判，
 * 因此本文件把判定收在 [vibrate] 的 `enabled` 参数上，并额外提供
 * [HapticsGate] 这个由组合层注入的**已门控**入口，让调用方不必各自记得传值。
 */
object Haptics {

    /**
     * 发一次指定档位的短震。
     *
     * @param context 任意 Context（内部取 applicationContext，不泄漏 Activity）
     * @param tier 档位（时长 + 振幅，见 [HapticTier]）
     * @param enabled 全局「振动反馈」总开关的值。**false 直接 return，一次都不发**
     *                （42 §5.3「关 → 立即关闭全部触觉反馈」）
     */
    fun vibrate(context: Context, tier: HapticTier, enabled: Boolean) {
        if (!enabled) return
        val vibrator = vibratorOf(context) ?: return
        if (!vibrator.hasVibrator()) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createOneShot(
                        tier.durationMs,
                        tier.amplitude.coerceIn(1, 255),
                    ),
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(tier.durationMs)
            }
        }
    }

    /**
     * 取默认马达；没有马达返回 null。
     *
     * 用 `applicationContext` 而不是传入的 Context 本身：调用点常常在 Activity/View 里，
     * 直接持有会在震动异步执行期间泄漏窗口。
     */
    private fun vibratorOf(context: Context): Vibrator? {
        val app = context.applicationContext
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}

/**
 * 组合内的**已门控**触觉入口。
 *
 * 调用方只写 `LocalHaptics.current.fire(HapticTier.Navigation)`，
 * **不需要**自己记得读设置、也不需要在每个调用点重复 `if (enabled)`——
 * 那样迟早漏一处（05 §881 的后果正是「用户明确关掉振动后仍被震」）。
 *
 * 门控发生在注入处（`WorkspaceApp` 订阅 `AppearanceRuntime.vibrationEnabled` 后构造），
 * 而不是在 [Haptics.vibrate] 内部去读设置：发震函数保持纯参数、可测，
 * 设置读取统一在调用方/注入方，符合全工程「设置读取统一在调用方」的约定。
 */
fun interface HapticsGate {
    /** 发一档短震；总开关为关时调用它**什么也不会发生**。 */
    fun fire(tier: HapticTier)
}

/**
 * 触觉入口的 CompositionLocal。
 *
 * 默认值是一个「什么都不做」的 [HapticsGate]：`@Preview` 与单测里没有真实
 * `Context`/马达，默认空实现让预览照常渲染而不是崩。生产装配点只有
 * `ui/nav/WorkspaceApp.kt` 一处，那里注入真实实现。
 */
val LocalHaptics = staticCompositionLocalOf<HapticsGate> { HapticsGate { } }

/** 当前组合的触觉入口（已按「振动反馈」总开关门控）。 */
val haptics: HapticsGate
    @Composable @ReadOnlyComposable get() = LocalHaptics.current
