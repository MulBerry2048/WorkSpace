package com.workspace.timetable.ui.screens.profile

/**
 * 关于 / 开源许可 / 隐私说明三页（AboutRoute / LicenseRoute / PrivacyRoute）的**纯逻辑层**。
 *
 * 三页共用一套版本、许可清单、隐私正文的事实源；三者的正文全是**应用内常量**，
 * 离线可读、不联网（44 §6.2 第二部分 / 第三部分）。
 *
 * 文档依据：`44_关于与许可.md`。
 */

// ═══════════════════════════════════════════════════════════════════════════
// 一、版本串与阶段徽标（44 第一部分 · §5.2 / §6.2 / §9 第 1~3 条）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 构建阶段五态。
 *
 * [UNKNOWN] 用「未知」而不是 null：44 §4 的 `stage` 初值就是「未知」，
 * 且白名单外的词（`dev`、`nightly`）也落这一档，界面显示灰底灰字「未知」，不报错。
 */
enum class BuildStage(val label: String) {
    ALPHA("alpha"),
    BETA("beta"),
    RC("rc"),
    RELEASE("release"),
    UNKNOWN("未知"),
    ;

    /** release 阶段**整块徽标不渲染**（44 §3 / §9 第 6 条区域）。 */
    val showsBadge: Boolean get() = this != RELEASE

    companion object {
        /**
         * 由完整版本串的**末段**解析阶段，白名单外落 [UNKNOWN]。
         *
         * **必须**用正则捕获组精确比对，**不得**用「字符串包含」（44 §9 第 3 条：
         * `rc` 是 `release` 的子串，包含判断会把正式版标成候选版）。
         */
        fun fromVersionFull(full: String?): BuildStage = parseVersion(full).stage
    }
}

/**
 * 版本串解析结果。
 *
 * @param valid 完整串是否符合正则。为 false 时版本号末尾追加「??」、徽标落「未知」
 *   ——两处症状同源（44 §7「两处症状同源：同一个解析结果为空」）。
 * @param stage 解析出的阶段。
 * @param datePart 日期段（`yyMMdd`）。
 * @param semverPart 语义版本段（`v0.0.1`）。
 */
data class VersionParse(
    val valid: Boolean,
    val stage: BuildStage,
    val datePart: String? = null,
    val semverPart: String? = null,
)

/**
 * 完整版本串的正则。
 *
 * 形状：`<yyMMdd>_v<主>.<次>.<修订>[_预发布段]_<阶段>`
 *
 * 任务书给出的收尾约束是「必须被正则 `..._([A-Za-z]+)$` 收尾匹配到 `alpha`」，
 * 即**末段必须是下划线后接纯字母阶段名并到串尾**。本正则把这条约束与日期段、
 * 语义版本段一起写死：
 *  - 日期段 6 位数字；
 *  - `_v` 后三段数字；
 *  - 可选的 `-预发布段`（44 §7「正则必须接受『修订号后紧跟 `-预发布段`』的形状」）；
 *  - 末段 `_([A-Za-z]+)$` 收尾。
 *
 * 阶段判定从第 3 个捕获组精确比对白名单，不做包含判断。
 */
private val VERSION_FULL_REGEX =
    Regex("^(\\d{6})_v(\\d+\\.\\d+\\.\\d+(?:-[A-Za-z0-9.]+)?)_([A-Za-z]+)$")

/** 解析完整版本串（44 §6.2）。 */
fun parseVersion(full: String?): VersionParse {
    if (full.isNullOrBlank()) return VersionParse(valid = false, stage = BuildStage.UNKNOWN)
    val match = VERSION_FULL_REGEX.matchEntire(full.trim())
        ?: return VersionParse(valid = false, stage = BuildStage.UNKNOWN)
    val (datePart, semverPart, stageRaw) = match.destructured
    // 精确比对白名单；白名单外（dev / nightly 等）落「未知」，不阻断、不报错。
    val stage = BuildStage.entries.firstOrNull {
        it != BuildStage.UNKNOWN && it.label.equals(stageRaw, ignoreCase = true)
    } ?: BuildStage.UNKNOWN
    return VersionParse(
        valid = true,
        stage = stage,
        datePart = datePart,
        semverPart = "v$semverPart",
    )
}

/** 品牌区版本号行文本：完整串；空值显示「—」（44 §7 边界表）。 */
fun aboutVersionLineText(full: String?): String = if (full.isNullOrBlank()) "—" else full.trim()

/**
 * 版本号解析失败时末尾追加的「??」（44 §3 表 / §7）。
 * 返回 [text] 原样或追加后的文本；[valid] 为 false 时才追加。
 */
fun aboutVersionLineWithInvalidMark(text: String, valid: Boolean): String =
    if (valid) text else "$text ??"

/** 信息卡「版本号」值：与品牌区同一串，空值「—」（44 §3）。 */
fun aboutVersionCardValue(full: String?): String = aboutVersionLineText(full)

/** 信息卡「构建时间」值：空值显示「未知」（44 §7）。 */
fun aboutBuildTimeValue(buildTime: String?): String =
    if (buildTime.isNullOrBlank()) "未知" else buildTime.trim()

/** 信息卡「数据库版本」值：`v<整数>`（44 §4 派生量）。 */
fun aboutDbVersionValue(dbVersion: Int): String = "v$dbVersion"

/** 构建信息卡「构建类型」值：debug / release（44 §4 派生量）。 */
fun buildTypeValue(isDebug: Boolean): String = if (isDebug) "debug" else "release"

/** 构建信息卡「最低支持」值：固定文本，与构建脚本最低 SDK 一致（44 §3）。 */
const val MIN_SDK_TEXT = "Android 8.0 (26)"

/** 构建信息卡「屏幕密度」值：保留 1 位小数（44 §4 派生量）。 */
fun densityText(density: Float): String = String.format(java.util.Locale.US, "%.1f", density)

/** 阶段徽标文案：release 不渲染，故返回 null（44 §4「是否显示阶段徽标」）。 */
fun stageBadgeText(stage: BuildStage): String? = if (stage.showsBadge) stage.label else null

// ═══════════════════════════════════════════════════════════════════════════
// 二、连点展开构建信息卡（44 §5.2 / §9 第 4、5、6 条）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 版本号连点的判定参数：**600 毫秒窗口、5 次触发**（44 §5.2）。
 *
 * 前 4 次**不给任何可见反馈**（44 §9 第 5 条）：给反馈等于把隐藏入口公开，
 * 用户会误以为这是「刷新版本」或「检查更新」，反复点。
 */
object BuildInfoTap {
    /** 判定窗口：两次点击间隔小于本值即累加，否则重新从 1 计。 */
    const val WINDOW_MS: Long = 600L

    /** 触发次数。 */
    const val REQUIRED_TAPS: Int = 5

    /** 展开 / 折叠动画时长（160 毫秒，44 §5.2）。 */
    const val ANIM_MS: Int = 160

    /** 展开后滚动到卡的延迟（180 毫秒）。 */
    const val SCROLL_DELAY_MS: Long = 180L

    /** 版本号行高亮脉冲时长（400 毫秒）。 */
    const val PULSE_MS: Int = 400
}

/**
 * 连点计数器的**纯状态机**：不进页面状态、不参与重组（44 §4「连点计数器不进页面状态」）。
 *
 * 单独抽出来是为了让「600ms 窗口 + 5 次触发」这条规则可被断言钉住——
 * 它是最容易写成「连续点 5 次就展开」而漏掉时间窗的一处。
 *
 * @param lastTapMs 上次点击时刻（毫秒时间戳）。
 * @param count 当前累计次数。
 */
data class BuildInfoTapState(
    val lastTapMs: Long = 0L,
    val count: Int = 0,
) {
    /**
     * 记一次点击，返回新状态与「本次是否触发」。
     *
     * 规则：与上次间隔 < [BuildInfoTap.WINDOW_MS] 则累加，否则重置为 1；
     * 累加后达到 [BuildInfoTap.REQUIRED_TAPS] 即触发，并把计数清零（下次重新累计 5 次）。
     */
    fun tap(nowMs: Long): Pair<BuildInfoTapState, Boolean> {
        val withinWindow = lastTapMs > 0L && (nowMs - lastTapMs) in 0 until BuildInfoTap.WINDOW_MS
        val nextCount = if (withinWindow) count + 1 else 1
        return if (nextCount >= BuildInfoTap.REQUIRED_TAPS) {
            BuildInfoTapState(lastTapMs = nowMs, count = 0) to true
        } else {
            BuildInfoTapState(lastTapMs = nowMs, count = nextCount) to false
        }
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// 三、复制诊断信息（44 §5.3 / §9 第 12 条）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 诊断信息的**固定 5 行**（44 §5.3）。
 *
 * **多一项都不行**：多抄设备标识、账号、路径等信息会把隐私内容送进剪贴板，
 * 用户随手粘到公开渠道就泄露了（44 §9 第 12 条）。
 *
 * @param versionFull 完整版本串。
 * @param buildTime 构建时间。
 * @param dbVersion 数据库版本整数。
 * @param androidVersion 系统版本号。
 * @param deviceModel 设备型号。
 */
fun diagnosticInfo(
    versionFull: String,
    buildTime: String,
    dbVersion: Int,
    androidVersion: String,
    deviceModel: String,
): String = buildString {
    append("版本号：").append(versionFull).append('\n')
    append("构建时间：").append(buildTime).append('\n')
    append("数据库版本：").append(aboutDbVersionValue(dbVersion)).append('\n')
    append("Android 版本：").append(androidVersion).append('\n')
    append("机型：").append(deviceModel)
}

/** 诊断信息的剪贴板标签（44 §5.3）。 */
const val DIAGNOSTIC_CLIP_LABEL = "诊断信息"

/** 复制成功 / 失败提示（44 §5.3）。 */
const val DIAGNOSTIC_COPIED = "已复制版本与设备信息"
const val COPY_FAILED = "复制失败，请重试"

/** 构建信息卡字段长按复制的成功 / 失败提示（44 §5.4）。 */
const val FIELD_COPIED = "已复制"
const val FIELD_COPY_FAILED = "复制失败"

// ═══════════════════════════════════════════════════════════════════════════
// 四、关于页文案常量（44 第一部分 · §3 / §5.7 / §9 第 10、11 条）
// ═══════════════════════════════════════════════════════════════════════════

/** 关于页全部界面原文。 */
object AboutText {
    /** 顶栏标题。 */
    const val TITLE = "关于"

    /** 应用名。 */
    const val APP_NAME = "WorkSpace"

    /** 应用图标占位首字母（本版本无独立图标资源）。 */
    const val ICON_LETTER = "W"

    /** 信息卡三行只读的键名。 */
    const val KEY_VERSION = "版本号"
    const val KEY_BUILD_TIME = "构建时间"
    const val KEY_DB_VERSION = "数据库版本"

    /** 信息卡三行动作行的键名。 */
    const val KEY_LICENSE = "开源许可"
    const val KEY_PRIVACY = "隐私说明"
    const val KEY_COPY_DIAGNOSTIC = "复制诊断信息"

    /** 构建信息卡四行的键名。 */
    const val KEY_BUILD_TYPE = "构建类型"
    const val KEY_GIT = "Git"
    const val KEY_MIN_SDK = "最低支持"
    const val KEY_DENSITY = "屏幕密度"

    /**
     * 底部灰字文案。
     *
     * **它不可点、不是隐私说明的入口**（44 §9 第 10 条）：原实现只置了一个没有消费方的标志位，
     * 点了毫无反应；真正的隐私入口在信息卡第 5 行 [KEY_PRIVACY]。
     * 重建时仍显示这句文案，但不挂任何跳转。
     */
    const val BOTTOM_NOTE = "课程表数据仅保存在本机，不会上传"
}

// ═══════════════════════════════════════════════════════════════════════════
// 五、开源许可 15 条（44 第二部分 · §3.2 / §9 第 1、9 条）
// ═══════════════════════════════════════════════════════════════════════════

/**
 * 一条第三方库条目。
 *
 * @param name 库名，同时是列表稳定标识（44 §9 第 6 条：**必须**用库名且不得重复）。
 */
data class LicenseEntry(val name: String, val version: String, val license: String)

/**
 * 15 条许可清单，**顺序即渲染顺序**，不得排序、去重、按字母重排（44 §3.2 末段）。
 *
 * 清单必须与构建脚本里声明的依赖逐条对应（44 §9 第 1 条）。
 */
val LICENSE_ENTRIES: List<LicenseEntry> = listOf(
    LicenseEntry("AndroidX Core KTX", "1.13.1", "Apache-2.0"),
    LicenseEntry("AndroidX AppCompat", "1.7.0", "Apache-2.0"),
    LicenseEntry("AndroidX Activity Compose", "1.9.3", "Apache-2.0"),
    LicenseEntry("AndroidX Lifecycle", "2.8.7", "Apache-2.0"),
    LicenseEntry("Jetpack Compose", "BOM 2024.09.03", "Apache-2.0"),
    LicenseEntry("Jetpack Compose Material 3", "1.3.1", "Apache-2.0"),
    LicenseEntry("Jetpack Navigation Compose", "2.8.4", "Apache-2.0"),
    LicenseEntry("Room", "2.6.1", "Apache-2.0"),
    LicenseEntry("WorkManager", "2.9.1", "Apache-2.0"),
    LicenseEntry("Hilt / Dagger", "2.52", "Apache-2.0"),
    LicenseEntry("Kotlin Stdlib & Coroutines", "2.0.21 / 1.9.0", "Apache-2.0"),
    LicenseEntry("kotlinx.serialization", "1.7.3", "Apache-2.0"),
    LicenseEntry("JUnit 5", "5.10.2", "EPL-2.0"),
    LicenseEntry("Turbine", "1.1.0", "Apache-2.0"),
    LicenseEntry("Robolectric", "4.13", "MIT"),
)

/** 许可页引导语（44 第二部分 · §3，逐字）。 */
const val LICENSE_INTRO = "以下库随应用一起打包，全部在本机运行，不上传任何数据。"

/** 许可页空态文案（44 第二部分 · §3）。 */
const val LICENSE_EMPTY = "暂无第三方库"

/** 许可页标题。 */
const val LICENSE_TITLE = "开源许可"

/**
 * 按许可证简称给出展开后的正文（44 第二部分 · §3.3）。
 *
 * 四类前缀分支 + 1 个兜底。**前缀判定区分大小写**（44 第二部分 · §7）：
 * `apache-2.0` 与 `Apache-2.0` 判定结果不同，清单里统一写规范简称。
 *
 * 兜底句本身就是最终展示内容——**不做猜测、不伪造条款正文**。
 * 现状事实：`EPL-2.0`（第 13 条 JUnit 5）不匹配四类前缀，因此走兜底句，
 * 属**已知缺口**（44 第二部分 · §9 第 4 条），验收时按已知缺口对待。
 */
fun licenseBody(license: String): String = when {
    license.startsWith("Apache") ->
        "Apache License 2.0\n\n" +
            "允许商业使用、修改、分发，需保留版权声明与许可证副本；分发时须注明修改过的文件。" +
            "不提供任何担保。\n\n全文见 https://www.apache.org/licenses/LICENSE-2.0"
    license.startsWith("MIT") ->
        "MIT License\n\n" +
            "允许商业使用、修改、分发，需保留版权声明与许可证副本。不提供任何担保。\n\n" +
            "全文见 https://opensource.org/licenses/MIT"
    license.startsWith("BSD") ->
        "BSD 3-Clause License\n\n" +
            "允许商业使用、修改、分发，需保留版权声明与许可证副本，且不得用作者名义为衍生产品背书。" +
            "不提供任何担保。\n\n全文见 https://opensource.org/licenses/BSD-3-Clause"
    license.startsWith("OFL") ->
        "SIL Open Font License 1.1\n\n" +
            "允许自由使用、修改、分发，但衍生字体不得单独以原名发布。\n\n" +
            "全文见 https://opensource.org/licenses/OFL-1.1"
    else -> "该库的许可证全文见其官方仓库。"
}

// ═══════════════════════════════════════════════════════════════════════════
// 六、隐私说明五段（44 第三部分 · §3.1 / §9 第 2、5、6、7 条）
// ═══════════════════════════════════════════════════════════════════════════

/** 隐私说明的一个分区。 */
data class PrivacySection(val title: String, val body: String)

/** 隐私页标题。 */
const val PRIVACY_TITLE = "隐私说明"

/**
 * 五段正文，**前 4 段逐字**（44 第三部分 · §3.1），第 5 段按语义落地并**保留指向**
 * 「完整清单见『开源许可』」这一句（44 第三部分 · §9 第 7 条：
 * 这一句是隐私页与许可页之间唯一的关联，删掉后用户不知道第三方组件清单在哪）。
 *
 * 正文里提到的「我的数据」「开源许可」都是**纯文本，不可点、不跳转**
 * （44 第三部分 · §9 第 3 条：加了链接就等于有两个入口指向同一页，返回路径不同）。
 *
 * 本页**无同意控件、无同意记录**（44 第三部分 · §9 第 2 条）——应用本身没有账号、
 * 不联网、不收集数据，凭空长出一套同意流程会反过来暗示「不同意就不能用」。
 */
val PRIVACY_SECTIONS: List<PrivacySection> = listOf(
    PrivacySection(
        title = "数据存在哪里",
        body = "所有课程表、计划日程、待办与工程数据都保存在本机的应用私有目录里。" +
            "卸载应用会一并删除，卸载前请先在「我的数据」中导出备份。",
    ),
    PrivacySection(
        title = "我们收集什么",
        body = "什么都不收集。应用不联网、不含统计 SDK、不含广告 SDK、不采集设备标识，也没有账号体系。",
    ),
    PrivacySection(
        title = "读取哪些系统信息",
        body = "仅在你主动点击「复制诊断信息」时读取 Android 版本与机型名称，并只写入本机剪贴板，" +
            "不会发送到任何地方。",
    ),
    PrivacySection(
        title = "权限用来做什么",
        body = "通知权限用于按时提醒；精确闹钟权限用于让提醒准点触发，系统拒绝时会自动降级为大致时间提醒；" +
            "读写文件通过系统文件选择器完成，不申请全盘存储权限。",
    ),
    PrivacySection(
        title = "第三方组件",
        body = "应用随包打包了若干开源库，它们全部在本机运行、不上传任何数据。完整清单见「开源许可」。",
    ),
)
