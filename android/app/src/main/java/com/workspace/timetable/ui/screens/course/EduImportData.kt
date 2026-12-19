package com.workspace.timetable.ui.screens.course

import com.workspace.timetable.system.edu.EduCandidate
import com.workspace.timetable.system.edu.EduFailure
import com.workspace.timetable.system.edu.EduSemesterOption
import com.workspace.timetable.ui.screens.course.state.EduStep

/**
 * 教务四步流程的数据契约（D70）。
 *
 * ## 为什么把 `eduPreview(schoolKey, schoolName)` 换掉
 *
 * 旧签名是骨架轮留下的：**它收不到学号、密码、验证码**，
 * 实现只能恒返回「教务模块暂未接入抓取通道」。
 * 即使接上真实现，用它也永远登不进任何教务系统 —— 这是一个「签名本身写错了」的例子，
 * 而不是「实现没写」。
 *
 * 新契约按 `52 §3.3` 的七步拆成四个方法：
 * `fetchCaptcha` → `login` → `preview(semester)` → `commit(overwriteConflicts)`。
 *
 * ## 会话句柄
 *
 * 登录成功后拿到 [EduSessionHandle.sessionId]，后续预览与写入都靠它。
 * **页面手上没有密码、没有 Cookie**，只有这个 Int（见 `03 §1061`）。
 */
interface EduImportData {

    /** 该校是否需要验证码（决定是否渲染验证码行）。 */
    fun needCaptcha(schoolKey: String): Boolean

    /** 取一张验证码图片。返回 null 表示该校不支持或取码失败。 */
    suspend fun fetchCaptcha(schoolKey: String): ByteArray?

    /**
     * 登录。
     *
     * @param account 学号
     * @param password 密码 —— **只在本方法内使用，不落盘、不进状态、不进日志**
     * @param captcha 验证码（该校不需要时传空串）
     */
    suspend fun login(
        schoolKey: String,
        account: String,
        password: String,
        captcha: String,
    ): EduLoginOutcome

    /** 拉指定学期课表并算好分类，产出预览。 */
    suspend fun preview(sessionId: Int, semester: String): EduPreviewOutcome

    /**
     * 确认导入。
     *
     * ## 2026-12-19 用户需求：三种模式 + 新建课表
     *
     * 用户原话：
     * > 「是否能选择覆盖原课表还是新建课表导入？」
     * > 「我能否选择增量导入……跳过原课表相同课程的课程不导入，
     * >   但是原课表不相同的课程（包括地点，上课时间不相同也算）的才导入」
     *
     * @param mode 写入语义（见 `EduImportMode`）
     * @param createNewTimetable true = 新建一张课表再写（写进新表，原课表不动）；
     *   false = 写回当前课表
     * @param semesterWeeks 新建课表时用的学期周数（教务侧实际周数）；不新建时忽略
     */
    suspend fun commit(
        sessionId: Int,
        mode: com.workspace.timetable.system.edu.EduImportMode,
        createNewTimetable: Boolean,
        semesterWeeks: Int,
        /** 冲突占格的旧课是否先软删（独立的破坏性开关，与 [mode] 正交）。 */
        overwriteConflicts: Boolean = false,
    ): ImportOutcome

    /** 离开页面时释放会话（`52 §2.3`）。 */
    fun releaseSession(sessionId: Int)
}

/** 登录结果。 */
sealed interface EduLoginOutcome {
    data class Ok(val sessionId: Int, val semesters: List<EduSemesterOption>) : EduLoginOutcome
    /**
     * @param cooldownSec 剩余冷却秒数；>0 时按钮应显示「冷却中 N 秒」并置灰
     */
    data class Failed(val failure: EduFailure, val cooldownSec: Int = 0) : EduLoginOutcome
}

/**
 * 教务预览结果（带课程明细，页面要渲染最多 6 行列表）。
 *
 * 旧版只有三个计数，**渲染不出预览列表** —— 也是签名不足。
 */
sealed interface EduPreviewOutcome {
    data class Ready(
        val candidates: List<EduCandidate>,
        val importable: Int,
        val existing: Int,
        val conflicts: Int,
        /** 学期周数（「共 M 周」）。 */
        val semesterWeeks: Int,
        val semester: String,
        /**
         * 目标课表已有的课程数（未软删）。
         *
         * 决定「导入方式」那组选项是否出现：课表里已有课才需要问
         * 「覆盖 / 新建 / 增量」。**不能用 [existing]** —— 后者是
         * 「这批候选有几条与本地重复」，首次导入真实课表时它常常是 0
         * （种子课与教务课名完全不同），导致模式选择被错误隐藏。
         */
        val localCourseCount: Int = 0,
    ) : EduPreviewOutcome

    data class Failed(val failure: EduFailure) : EduPreviewOutcome
}

/**
 * 教务展开区要显示的步骤。
 *
 * 已有 `EduStep`（None / Credentials / Loading / Preview / Done），
 * 这里不重复定义，直接引用，避免两套枚举漂移。
 */
typealias EduUiStep = EduStep
