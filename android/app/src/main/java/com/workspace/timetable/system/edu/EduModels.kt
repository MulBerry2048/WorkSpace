package com.workspace.timetable.system.edu

/**
 * 教务抓取的**领域模型与失败码**（D70）。
 *
 * 与 UI 层的 `EduPreviewOutcome` 分开的理由：
 * - 本文件是「教务系统说什么」，属于基础层，不依赖 Compose、不依赖页面状态；
 * - `EduPreviewOutcome` 是「页面怎么显示」，带计数与列表。
 *
 * 两者之间由 `EduImportRepository` 转换。这样解析与网络可以独立单测，
 * 而页面文案的改动不会牵动解析逻辑。
 */

/**
 * 教务抓取失败的六种原因（`52 §4.11` 的表，是**唯一来源**）。
 *
 * 页面不得另写一套文案：所有失败都必须落到这六种之一，
 * `reason` 就是给用户看的那句话。
 */
enum class EduFailure(val reason: String) {
    /** 学号或密码不正确（两者合并，不区分 —— 避免帮攻击者试探账号是否存在）。 */
    AccountError("账号错误"),

    /** 教务要求验证码，且本次没给对。 */
    CaptchaRequired("需要验证码"),

    /** 服务端 5 级错误，或页面含「维护」。 */
    Maintenance("教务维护中"),

    /** 拿到响应但解析不出任何课（页面结构变了）。 */
    ParseFailed("解析失败"),

    /** 单次 15 秒 / 整体 45 秒超时（`52 §4.11`）。 */
    Timeout("网络超时"),

    /** 适配器不认识这所学校。 */
    SchoolNotSupported("学校不支持"),
}

/**
 * 一次登录会话。
 *
 * ## 为什么用句柄而不是把 Cookie 塞进各处
 *
 * `03 §1061` 要求「会话句柄与持有 Cookie 的客户端实例的映射，**只存内存**；
 * 句柄释放、登录失败丢弃、进程被杀全部丢失；**只存 Cookie 不存密码**」。
 *
 * 于是：登录成功后**立刻丢弃明文密码**，只保留 [sessionId]（进程内自增整数）
 * 与内部 Cookie 容器。页面手上只有 `sessionId`，`ImportData` 用它在内存表里换回会话。
 *
 * 这样即使页面状态被 Compose 快照序列化、被日志打印，也**不会带出任何凭据**。
 */
data class EduSession(
    /** 进程内自增句柄，从 1 开始。 */
    val sessionId: Int,
    /** 学校 key（`gzpyp` 等），用于选适配器。 */
    val schoolKey: String,
    /** 教务侧「当前学期」，如 `2026-2027-1`。可能是 null（教务没标）。 */
    val currentSemester: String?,
    /** 可选学期列表（如 `2026-2027-1`、`2025-2026-2`…）。 */
    val semesters: List<String>,
)

/** 教务侧一个可选的学期。 */
data class EduSemesterOption(
    /** 提交给教务的值（如 `2026-2027-1`）。 */
    val value: String,
    /** 显示名（通常与 value 相同，但保留独立字段以防教务给中文名）。 */
    val label: String,
    /** 是否为教务标记的「当前学期」。 */
    val isCurrent: Boolean,
)

/**
 * 预览候选的一条（已合并、已分类前的原始形态）。
 *
 * 与 `ZfKbParser.EduCourse` 的区别：那个是「解析器看到的」，
 * 这个是「归类后要落库的」，多了 [status] 与稳定 id。
 */
data class EduCandidate(
    val name: String,
    val teacher: String,
    val location: String,
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    /** 周次位掩码（已裁到目标课表的学期周数，`52 §4.10` 补充规则 2）。 */
    val weekBits: Long,
    /** 分类结果。 */
    val status: EduCandidateStatus,
)

/**
 * 导入模式（2026-12-19 用户需求）。
 *
 * ## 用户原话
 *
 * > 「当我原来已经导入过一次课程了的时候……那我再次进行导入操作，
 * >   是否能选择覆盖原课表还是新建课表导入？」
 * > 「我能否选择增量导入……还有个选择就是跳过原课表相同课程的课程不导入，
 * >   但是原课表不相同的课程（包括地点，上课时间不相同也算）的才导入」
 *
 * 于是有三种写入语义：
 *
 * | 模式 | 旧课表里键相同的课 | 旧课表里键不同的课 | 旧课表里新数据没提到的课 |
 * |---|---|---|---|
 * | [MERGE_SKIP] | 跳过 | 保留 | 保留 |
 * | [MERGE_REPLACE] | **用新数据更新地点/教师** | 保留 | 保留 |
 * | [OVERWRITE_ALL] | 清空后重写 | 清空 | **删除** |
 *
 * ## 为什么 MERGE_REPLACE 只更新地点与教师，不新增一行
 *
 * 判重键是「课名 + 星期 + 起止节次 + 周次」。键相同说明**教务认为这是同一门课**，
 * 只是教室或老师变了。若新增一行，课表里会出现两门同名同时间的课叠在一起。
 * 用户已明确选「地点不同 → 替换旧的那条」。
 *
 * 反之，**键不同**（换了星期或节次）说明教务那边真的换时间了 ——
 * 用户确认此时「算同一条之外的新课程」，所以保留旧行、新增一行。
 */
enum class EduImportMode {
    /** 增量·跳过重复：只写全新的课。 */
    MERGE_SKIP,

    /** 增量·替换重复：全新的写进去，键命中但地点/教师变了的**更新旧行**。 */
    MERGE_REPLACE,

    /** 覆盖整表：清空该课表全部课程后重写（含手动改动，用户已确认不保留）。 */
    OVERWRITE_ALL,
    ;

    /**
     * 这个模式下，键相同但地点/教师不同的候选要怎么处理。
     *
     * [MERGE_SKIP] 是旧行为（跳过后教室永远学不到教务的新值）；
     * 另外两个都会更新。
     */
    val updatesChangedFields: Boolean
        get() = this == MERGE_REPLACE || this == OVERWRITE_ALL
}

/** 候选的三类（`52 §4.10`）。 */
enum class EduCandidateStatus {
    /** 判重键不命中任何本地课，也不与他人占格冲突 → 直接写入。 */
    New,

    /** 判重键命中本地已有课或本批已出现的一条 → 静默跳过。 */
    Existing,

    /** 不重复，但同一天、节次相交、周次位与不为 0 → 按冲突处置。 */
    Conflict,
}

/**
 * 预览结果（已分类、已计数）。
 *
 * @param candidates 全部候选，**含**已存在与冲突（页面要灰显它们）
 * @param semesterWeeks 教务侧实际出现过的最大周次，用来对齐目标课表
 */
data class EduPreview(
    val candidates: List<EduCandidate>,
    val semesterWeeks: Int,
    val semester: String,
    /**
     * 目标课表里**已有多少门课**（未软删），即「用户之前导过 / 手动建过课表」的判据。
     *
     * ## 为什么不能用 `existing > 0` 代替（2026-12-19 真机踩到）
     *
     * 首次真机验证时，库里明明有 22 门种子课，但教务这批 17 门与它们
     * **判重键一条都对不上**，所以 `existing == 0` —— UI 据此隐藏了「导入方式」，
     * 用户看到的仍是「没有旧课表」的界面，与他实际状态（已有完整课表）不符。
     *
     * `existing` 回答的是「这批候选里有几条与本地重复」，
     * 而模式选择要问的是「**课表里有没有课**」。两个问题不同：
     * 前者依赖候选内容，后者只依赖本地状态。
     *
     * 默认 0 保持向后兼容（旧测试的构造调用不用改）。
     */
    val localCourseCount: Int = 0,
) {
    val importable: Int get() = candidates.count { it.status == EduCandidateStatus.New }
    val existing: Int get() = candidates.count { it.status == EduCandidateStatus.Existing }
    val conflicts: Int get() = candidates.count { it.status == EduCandidateStatus.Conflict }

    /** 真正会写入的条数：新课 + （冲突处置为覆盖时的冲突）。 */
    fun willWrite(overwriteConflicts: Boolean): Int =
        importable + if (overwriteConflicts) conflicts else 0
}
