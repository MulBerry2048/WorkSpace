package com.workspace.timetable.core

import com.workspace.timetable.BuildConfig

/**
 * 版本信息的唯一门面。
 *
 * 硬约束（44 §6.2）：全项目**只有这里**能读 [BuildConfig] 的版本字段，
 * 任何页面、仓库、日志都不得自己写字面量版本号或直接引用 BuildConfig 的版本常量。
 * 业务落点三处（用户页版本行 / 设置首页页脚 / 关于页版本行）必须取同一个值。
 */
object AppInfo {

    /** 数据库文件名。全项目只此一处定义，AppDatabase 反向引用它。（03 §1.1） */
    const val DB_NAME: String = "workspace.db"

    /**
     * 数据库 schema 版本。
     *
     * 必须与 [com.workspace.timetable.data.db.AppDatabase] 的 `version` 注解参数相等，
     * 两处不等时「关于」页会向用户展示错误的库版本（03 §11.7 第 3 条）。
     */
    const val DB_VERSION: Int = 8

    /** 短版本名，形如 `0.0.1-alpha`。用户页版本行与设置首页页脚取它并加 `v` 前缀。 */
    val VERSION_NAME: String get() = BuildConfig.VERSION_NAME

    /** 界面显示的短版本号，形如 `v0.0.1-alpha`。 */
    val VERSION_DISPLAY: String get() = "v$VERSION_NAME"

    /**
     * 完整版本串，形如 `261214_v0.0.1_alpha`。
     *
     * 关于页版本行显示它；末尾 `_<阶段>` 形状被 AboutViewModel 的正则收尾匹配，
     * 正则解析失败时版本行末尾显示 `??`、阶段徽标落「未知」。
     */
    val VERSION_FULL: String get() = BuildConfig.APP_VERSION_FULL

    /** 构建阶段：alpha / beta / rc / release 白名单内，其余落 unknown。 */
    val BUILD_STAGE: String get() = BuildConfig.BUILD_STAGE

    /** 构建序号。只喂「关于」页诊断信息，不驱动 versionCode。 */
    val BUILD_NO: Int get() = BuildConfig.BUILD_NO

    /** 构建时间，格式 `yyyy-MM-dd HH:mm`。 */
    val BUILD_TIME: String get() = BuildConfig.BUILD_TIME

    /** 构建时的 Git 短哈希；取不到时为 `unknown`。 */
    val GIT_HASH: String get() = BuildConfig.GIT_HASH

    /** 构建类型文案：调试构建 `debug`，否则 `release`。 */
    val BUILD_TYPE_DISPLAY: String get() = if (BuildConfig.DEBUG) "debug" else "release"

    /** 应用名（关于页品牌区、设置页页脚）。 */
    const val APP_NAME: String = "WorkSpace"
}
