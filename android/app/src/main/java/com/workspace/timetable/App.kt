package com.workspace.timetable

import android.app.Application
import com.workspace.timetable.core.AppInfo
import com.workspace.timetable.core.log.AppLogger
import com.workspace.timetable.core.log.installCrashHandler
import dagger.hilt.android.HiltAndroidApp

/**
 * 应用入口。
 *
 * 只做三件事，不含任何业务逻辑：
 * 1. **挂全局未捕获异常兜底**：崩溃栈落本机文件供「导出日志」带走，
 *    然后把异常交回默认处理器（**不吞崩溃**，吞掉会让进程停在未定义状态）；
 * 2. **写一条启动日志**：带完整版本串与库版本，供排查「用户报的版本与真实库对不上」这类问题；
 * 3. Hilt 组件挂载（`@HiltAndroidApp`）。
 *
 * 业务规则归 domain 层、数据访问归 data 层、界面归 ui 层，这里一概不碰。
 *
 * 提醒全量重排与每日维护排期属于 system 层职责，由 `system/**` 的调度器在
 * 界面就绪后触发，不在 Application.onCreate 里做同步重活（会拖慢冷启动首帧）。
 */
@HiltAndroidApp
class App : Application() {

    override fun onCreate() {
        super.onCreate()

        // ① 崩溃兜底：先装，保证后面任何一步出问题都能留下证据
        installCrashHandler(this)

        // ② 启动日志：版本串与库版本同源取自 AppInfo，不写字面量
        AppLogger.i(
            this,
            "APP_START version=${AppInfo.VERSION_FULL} " +
                "versionName=${AppInfo.VERSION_NAME} " +
                "dbVersion=${AppInfo.DB_VERSION} " +
                "stage=${AppInfo.BUILD_STAGE} " +
                "buildTime=${AppInfo.BUILD_TIME} " +
                "git=${AppInfo.GIT_HASH}",
        )
    }
}
