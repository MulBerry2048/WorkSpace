package com.workspace.timetable.ui.screens.course.state

import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults

/**
 * 17 导入页状态。
 *
 * 两组状态机互斥：文件侧五态（来源列表 / 解析中 / 写库中 / 部分失败待决策 / 已完成）
 * 与教务四步（凭据 / 登录中 / 预览 / 已完成）。同一时刻只允许展开一行。
 */
data class ImportState(
    /** 展开的来来源 key；null = 四行全部收起（初始态恒为此，`defaultSource` 不消费）。 */
    val expanded: String? = null,
    /** 文件侧五态。 */
    val filePhase: ImportFilePhase = ImportFilePhase.Idle,
    /** 教务四步。 */
    val eduStep: EduStep = EduStep.None,
    /** 已选学校（选校模式回写）。 */
    val eduSchoolKey: String? = null,
    val eduSchoolName: String? = null,

    // ── 教务四步流程的输入与结果（D70）──────────────────────────────
    //
    // 注意：**这里没有密码字段**。
    //
    // `03 §1061` 要求「只存 Cookie 不存密码，会话只存内存」。
    // 密码由页面侧用 `rememberSaveable` 之外的普通 `remember` 持有，
    // 且登录成功后立刻置空；它不进 ImportState，因此也不会被
    // 「状态存档 / 日志 / 崩溃报告」带出去。
    /** 学号（非敏感，可以放状态里）。 */
    val eduAccount: String = "",
    /** 验证码输入（4 位）。 */
    val eduCaptcha: String = "",
    /** 验证码图片字节（每次取码刷新）。 */
    val eduCaptchaImage: ByteArray? = null,
    /** 会话句柄；null = 未登录。 */
    val eduSessionId: Int? = null,
    /** 可选学期（登录成功后拿到）。 */
    val eduSemesters: List<com.workspace.timetable.system.edu.EduSemesterOption> = emptyList(),
    /** 当前选中的学期。 */
    val eduSemester: String = "",
    /** 预览结果（预览态与完成态都留着，完成态要显示跳过数）。 */
    val eduPreview: com.workspace.timetable.ui.screens.course.EduPreviewOutcome.Ready? = null,
    /** 教务失败文案；null = 无错误。 */
    val eduError: String? = null,
    /** 冷却剩余秒数（>0 时按钮置灰）。 */
    val eduCooldownSec: Int = 0,
    /** 冲突处置：false = 跳过（默认），true = 覆盖。 */
    val eduOverwriteConflicts: Boolean = false,

    /**
     * 导入模式（2026-12-19 用户需求：覆盖整表 / 增量跳过 / 增量替换）。
     *
     * 默认 [EduImportMode.MERGE_REPLACE]：用户要的「地点不同也算不同、
     * 才导入」在语义上就是「替换重复项」。
     * 选 [EduImportMode.MERGE_SKIP] 则是旧行为（完全相同的跳过、教室变了也跳过）。
     */
    val eduImportMode: com.workspace.timetable.system.edu.EduImportMode =
        com.workspace.timetable.system.edu.EduImportMode.MERGE_REPLACE,

    /**
     * 是否「新建课表导入」（true = 写进一张新课表，原课表不动）。
     *
     * 只在**当前课表已有课程**时才有意义 —— 首次导入建新表等于凭空多一张空表。
     * 所以 UI 上这个选项只在「已存在课程」时出现。
     */
    val eduCreateNewTimetable: Boolean = false,

    /** 当前课表是否已有课程（决定要不要显示「新建课表」与「覆盖整表」选项）。 */
    val eduHasExistingCourses: Boolean = false,
    /** 实际写入条数（完成态）。 */
    val eduWritten: Int = 0,
    /** 跳过条数（完成态）。 */
    val eduSkipped: Int = 0,
    /** 进度遮罩文案；null = 无遮罩。 */
    val progressText: String? = null,
    val progressSubText: String? = null,
    /** 解析/写库的总行数与当前行，用于「正在解析第 N / M 行」。 */
    val progressCurrent: Int = 0,
    val progressTotal: Int = 0,
    /** 结果卡（已完成）。 */
    val result: ImportResult? = null,
    /** 部分失败待决策卡。 */
    val partial: ImportPartial? = null,
    /** 失败清单是否展开全部。 */
    val failListExpanded: Boolean = false,
    /** 离开确认框（解析中/写库中按返回）。 */
    val leaveConfirm: Boolean = false,
    /**
     * 备份恢复确认框（D63）。
     *
     * 备份文件已读入、等用户选「合并 / 覆盖」时置真。
     * 覆盖式恢复会清空现有课表/计划/待办，必须让用户明确选择，
     * 不能读到文件就往下走。
     */
    val restoreConfirm: Boolean = false,
    /** 底部提示文案。 */
    val toast: String? = null,
) {
    /** 导入进行中：整行不响应点击（17 §1.2 展开区互斥）。 */
    val busy: Boolean
        get() = filePhase == ImportFilePhase.Parsing || filePhase == ImportFilePhase.Writing

    val showProgress: Boolean get() = progressText != null

    /** 结果卡是否显示。 */
    val showResult: Boolean get() = result != null

    val showPartial: Boolean get() = partial != null

    /** 失败清单可见条数（默认 5 条，可展开全部）。 */
    fun visibleFailures(): List<ImportFailure> {
        val all = result?.failures ?: partial?.failures ?: emptyList()
        return if (failListExpanded) all else all.take(CourseSecDefaults.FAIL_LIST_PREVIEW)
    }

    fun failureCount(): Int = result?.failures?.size ?: partial?.failures?.size ?: 0
}

/** 文件侧五态（17 §4.1）。 */
enum class ImportFilePhase { Idle, Parsing, Writing, Partial, Done }

/** 教务四步（17 §4.2）。 */
enum class EduStep { None, Credentials, Loading, Preview, Done }

/** 已完成结果。 */
data class ImportResult(
    val successCount: Int,
    val failures: List<ImportFailure>,
    /**
     * 标题覆盖（D63）。
     *
     * 备份恢复成功后数量是「五组分项之和」（课程+计划+待办+工程+交付物），
     * 用默认的「已导入 N 门课程」会把计划/待办也算成「课程」，是事实错误。
     * 恢复路径传「恢复 N 条」，CSV 路径保持 null 走默认文案。
     */
    val titleOverride: String? = null,
) {
    val hasFailure: Boolean get() = failures.isNotEmpty()

    /** 「已导入 N 门课程」/「已导入 N 门，M 行失败」（17 §4.3 文案原文）。 */
    val title: String
        get() = titleOverride
            ?: if (hasFailure) {
                "已导入 $successCount 门，${failures.size} 行失败"
            } else {
                "已导入 $successCount 门课程"
            }
}

/** 部分失败待决策（此时一行都没写库）。 */
data class ImportPartial(
    val importableCount: Int,
    val failures: List<ImportFailure>,
) {
    val title: String get() = "可导入 $importableCount 门，${failures.size} 行失败"
}

/** 失败行明细。 */
data class ImportFailure(
    /** 行号；不可得时为 null，界面显示「—」。 */
    val lineNo: Int?,
    val reason: String,
)

/** 17 学校列表页状态。 */
data class EduSchoolListState(
    /** `import` 选校 / `manage` 管理（决定行尾动作与点行去向）。 */
    val mode: String = "import",
    val loading: Boolean = true,
    val all: List<EduSchoolRowUi> = emptyList(),
    val keyword: String = "",
    /** 移除确认目标 key。 */
    val removeTargetKey: String? = null,
    val toast: String? = null,
) {
    val isImportMode: Boolean get() = mode == "import"

    val filtered: List<EduSchoolRowUi>
        get() {
            val k = keyword.trim()
            if (k.isEmpty()) return all
            return all.filter { it.name.contains(k, ignoreCase = true) }
        }

    /** 分组：按首字母，组内保持注册表顺序；同组数 ≤ 8 时不显示组标题（17 §5.5）。 */
    val groups: List<EduSchoolGroupUi>
        get() = filtered
            .groupBy { it.groupLetter }
            .toSortedMap()
            .map { (letter, rows) ->
                EduSchoolGroupUi(
                    letter = letter,
                    rows = rows,
                    showTitle = rows.size > CourseSecDefaults.SCHOOL_GROUP_TITLE_THRESHOLD,
                )
            }

    /** 空态两套：无模块 vs 搜不到（17 §3.2）。 */
    val emptyTitle: String
        get() = if (keyword.isBlank()) "还没有可用的学校模块" else "没有匹配的学校"

    val emptyDesc: String
        get() = if (keyword.isBlank()) "学校适配是独立模块，可在设置里加入" else "换个关键词试试"

    val removeTargetName: String
        get() = all.firstOrNull { it.key == removeTargetKey }?.name.orEmpty()
}

/** 学校列表的一行。 */
data class EduSchoolRowUi(
    val key: String,
    val name: String,
    val pinyin: String,
    val needCaptcha: Boolean,
    val enabled: Boolean,
) {
    val groupLetter: String
        get() {
            val source = pinyin.ifBlank { name }
            val first = source.firstOrNull() ?: return "#"
            val upper = first.uppercaseChar()
            return if (upper in 'A'..'Z') upper.toString() else "#"
        }
}

/** 一个学校分组。 */
data class EduSchoolGroupUi(
    val letter: String,
    val rows: List<EduSchoolRowUi>,
    val showTitle: Boolean,
)

/** 导入页 4 个来源行（顺序不可变，17 §1.2）。 */
enum class ImportSource(val key: String, val title: String, val subtitle: String, val tag: String?) {
    MANUAL("MANUAL", "手动添加", "一节一节填，适合只加几门", null),
    FILE("FILE", "从 CSV 导入", "表格软件里编好，一次导入多门", null),
    BACKUP("BACKUP", "从备份导入", "从之前的 .bak 备份恢复", null),
    EDU("EDU", "从教务系统添加", "登录教务系统自动拉取，先选学校", "v1 内置"),
}
