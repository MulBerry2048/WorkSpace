package com.workspace.timetable

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * 应用入口。
 *
 * 只做 Hilt 组件挂载与全局初始化，不含任何业务逻辑：
 * 业务规则归 domain 层，数据访问归 data 层，界面归 ui 层。
 *
 * 后续补齐项（S1/S2 由本模块负责，此处先立骨架）：
 *  - 全局未捕获异常兜底与文件日志（core/log）
 *  - 数据库打开失败的启动错误页接线（ui/startup）
 */
@HiltAndroidApp
class App : Application()
