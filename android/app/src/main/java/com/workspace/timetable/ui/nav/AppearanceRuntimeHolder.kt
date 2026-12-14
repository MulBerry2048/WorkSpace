package com.workspace.timetable.ui.nav

import android.content.Context
import com.workspace.timetable.ui.tokens.AppearanceRuntime
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * `ui/tokens/AppearanceRuntime` 的装配入口（`ui/nav` 侧）。
 *
 * ============================================================================
 * 为什么需要这个文件
 * ============================================================================
 * `AppearanceRuntime` 是 Hilt `@Singleton`，`MainActivity` 用字段注入拿它（Activity
 * 由系统创建，构造器注入不可用）。但 [WorkspaceApp] 是**普通 Composable**，
 * 没有注入点，而它需要读 `vibrationEnabled` 来门控触觉反馈（42 §5.3）。
 *
 * 三种可行做法里选了第三种：
 *
 * 1. 把状态传参从 `MainActivity` 一路穿到 `WorkspaceApp`：会让导航外壳多一个
 *    与它职责无关的参数，且将来任何一个深层组件要读都得再加一层穿参；
 * 2. 改成 `hiltViewModel()`：得为「只取一个状态源」多造一个 ViewModel，
 *    还会引入 `NavBackStackEntry` 作用域问题（状态会随页面销毁而丢）；
 * 3. **`@EntryPoint` + `EntryPointAccessors`**：与既有 `ProfileSourcesHolder`
 *    **完全同构**——本工程三个簇都用这一种方式取实例，后来者不用猜。
 *
 * ## 为什么缓存一份引用
 *
 * `AppearanceRuntime` 是 `@Singleton`，`EntryPointAccessors` 每次调用都会做一次
 * 组件查找；缓存一份 `@Volatile` 引用可避免每帧重组都查一次。
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AppearanceRuntimeEntryPoint {
    /** 外观三项（主题 / 字号 / 振动）的应用级状态源。 */
    fun appearanceRuntime(): AppearanceRuntime
}

/** [AppearanceRuntime] 的进程内取用入口（缓存一份 `@Singleton` 引用）。 */
object AppearanceRuntimeHolder {

    @Volatile
    private var instance: AppearanceRuntime? = null

    /**
     * 取应用级外观状态源。
     *
     * @param context 任意 Context；内部用 `applicationContext` 查组件，不泄漏 Activity
     */
    fun of(context: Context): AppearanceRuntime =
        instance ?: synchronized(this) {
            instance ?: EntryPointAccessors.fromApplication(
                context.applicationContext,
                AppearanceRuntimeEntryPoint::class.java,
            ).appearanceRuntime().also { instance = it }
        }
}
