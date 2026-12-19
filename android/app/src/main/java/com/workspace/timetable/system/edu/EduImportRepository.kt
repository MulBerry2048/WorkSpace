package com.workspace.timetable.system.edu

import kotlinx.coroutines.withTimeout

/**
 * 教务抓取的**编排层**（D70）。
 *
 * 把一次完整的「登录 → 拉学期 → 拉课表 → 合并拆段 → 裁周次 → 判重分类 → 预览 → 写库」
 * 串起来。界面只跟本类打交道，不直接碰适配器与解析器。
 *
 * ## 会话只存内存
 *
 * `03 §1061`：句柄与持有 Cookie 的客户端实例的映射**只存内存**。
 * [sessions] 就是那张表：`sessionId -> 适配器实例`。
 * 页面手里只有 `sessionId`（一个 Int），拿不到任何 Cookie 或密码。
 * 进程被杀时这个表自然消失，符合「进程被杀全部丢失」。
 *
 * ## 整体超时 45 秒
 *
 * `52 §4.11` 给了两个数：单次 15 秒（在 `EduHttpSession` 里）、整体 45 秒（在这里）。
 * 为什么要两层：单次超时只保护「一次请求」，而登录要 3~4 次请求，
 * 教务一旦每次都在 14 秒才回，单次都不超时但整体已经 50 秒 —— 用户会以为卡死。
 */
class EduImportRepository(
    private val store: EduCourseStore,
    /** 适配器工厂：按 schoolKey 建。测试可注入假适配器。 */
    private val adapterFactory: (schoolKey: String) -> EduAdapter? = ::defaultAdapter,
) {

    /**
     * 窄接口：编排层**只需要**这四个能力。
     *
     * 为什么不直接依赖 `TimetableRepository`（29 个方法）：
     * 单测要 stub 的话 29 个都得写，而其中 25 个与本模块无关；
     * 一旦 `TimetableRepository` 加方法，所有测试假实现全要跟着改。
     * 收敛到 4 个方法后，单测只需一个 20 行的假实现。
     */
    interface EduCourseStore {
        /** 目标课表的学期周数（用来裁周次）。 */
        suspend fun semesterWeeks(scheduleId: Long): Int

        /** 该课表全部课程，**含软删行**（判重需要按规则 1 自行过滤）。 */
        suspend fun localCourses(scheduleId: Long): List<LocalCourseRow>

        /** 整批写入（同一事务）。@param scheduleId 目标课表 id */
        suspend fun insertAll(scheduleId: Long, rows: List<NewCourseRow>)

        /** 软删一门课（覆盖模式用）。 */
        suspend fun softDelete(courseId: Long, deletedAt: Long)

        /**
         * 更新一门课的**地点与教师**（键命中但字段变了时用，见 [EduImportMode.MERGE_REPLACE]）。
         *
         * 为什么单独一个方法而不是复用 `insertAll`：
         * 这是「改已有行」，主键不变、颜色不变、单周例外不变。
         * 走插入路径会生成新主键，等于删一条加一条，那些关联数据全断。
         */
        suspend fun updateLocationAndTeacher(courseId: Long, location: String, teacher: String)

        /**
         * 清空某课表的**全部课程**（覆盖整表用）。
         *
         * 硬删还是软删由实现决定：编排层只要求「清空后这张表里看不到旧课」。
         * 实现应当用**硬删**（`deleteCoursesBySchedule`）而不是逐条软删 ——
         * 软删行会留着占主键、也会被 `getCoursesIncludingDeleted` 读出来，
         * 而下一次导入的判重规则 1 会忽略软删行，于是「清空」看起来成功、
         * 实际上库里堆着几千条死行。用户已确认覆盖时不保留手动改动。
         */
        suspend fun clearCourses(scheduleId: Long)

        /**
         * 新建一张课表（课表 + 时间表），返回可写的 scheduleId（[EduImportMode] 之外的
         * 「新建课表导入」用）。
         *
         * 实现要负责：建 timetable（沿用当前时间表的节次配置）+ 建 schedule
         * （学期周数按教务的 [semesterWeeks]）+ 把 `app.currentTimetableId` 切到新的这张。
         *
         * @param semesterWeeks 教务侧实际出现过的最大周次
         */
        suspend fun createNewSchedule(semesterWeeks: Int): Long
    }

    /** 读出来的本地课（只带判重与占格需要的字段）。 */
    data class LocalCourseRow(
        val id: Long,
        val name: String,
        val dayOfWeek: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val weekBits: Int,
        val deleted: Boolean,
        /** 地点。不进判重键，但「键命中、地点变了」要更新（见 [EduImportMode.MERGE_REPLACE]）。 */
        val location: String = "",
        /** 教师。同 [location]。 */
        val teacher: String = "",
    )

    /** 要写进去的新课。 */
    data class NewCourseRow(
        val name: String,
        val location: String,
        val teacher: String,
        val dayOfWeek: Int,
        val startPeriod: Int,
        val endPeriod: Int,
        val weekBits: Int,
    )

    companion object {
        /** 工厂返回 null 时的占位，避免每次重试都重新探测。 */
        private val MISSING: EduAdapter = object : EduAdapter {
            override val needCaptcha = false
            override suspend fun fetchCaptcha(): ByteArray = ByteArray(0)
            override suspend fun login(
                account: String,
                password: String,
                captcha: String,
            ) = EduFailure.SchoolNotSupported
            override suspend fun semesters() = emptyList<EduSemesterOption>()
            override suspend fun fetchCourses(
                semester: String,
                weekFilter: String,
            ) = emptyList<ZfKbParser.EduCourse>()
            override fun isLoggedIn() = false
        }

        /** 整体超时（`52 §4.11`：45 秒）。 */
        const val TOTAL_TIMEOUT_MS = 45_000L

        /** 连续失败 3 次后冷却 30 秒（`52 §2.3`）。 */
        const val MAX_CONSECUTIVE_FAILURES = 3
        const val COOLDOWN_MS = 30_000L

        /** 教务侧周次上限（与 `WeekParser.MAX_WEEK` 一致）。 */
        private const val MAX_WEEK = 30

        /** 默认适配器工厂。 */
        fun defaultAdapter(schoolKey: String): EduAdapter? {
            val base = ZfEduAdapter.KNOWN_SCHOOLS[schoolKey] ?: return null
            return ZfEduAdapter(schoolKey, base)
        }
    }

    /** 会话表：**只存内存**，键是进程内自增句柄。 */
    private val sessions = HashMap<Int, SessionHolder>()

    /**
     * 按 schoolKey 缓存的适配器实例。
     *
     * ## 为什么必须缓存（D70 实测踩到的坑）
     *
     * `ZfEduAdapter` 把 HTTP 会话（`http`）与登录态（`loggedIn`）放在**实例字段**里：
     * 取验证码时建会话、登录时复用同一个会话 —— 这是正方协议的要求
     * （验证码与登录必须同 JSESSIONID）。
     *
     * 而第一版每次调用都 `adapterFactory(schoolKey)` **新建一个实例**，于是：
     * - `fetchCaptcha` 在实例 A 上建了会话
     * - `login` 在实例 B 上跑，B 的 `http` 是 null
     * - `ZfEduAdapter.login` 里 `val session = http ?: return SchoolNotSupported`
     * - 用户看到「学校不支持」—— 一个完全误导的文案
     *
     * 实测日志：`login schoolKey=[gzpyp]` / `scheduleId=1` 都正常，然后弹「学校不支持」。
     */
    private val adapters = HashMap<String, EduAdapter>()

    private fun adapterFor(schoolKey: String): EduAdapter? =
        adapters.getOrPut(schoolKey) { adapterFactory(schoolKey) ?: MISSING }
            .takeIf { it !== MISSING }

    private var nextSessionId = 1

    private class SessionHolder(
        val adapter: EduAdapter,
        val schoolKey: String,
        var semesters: List<EduSemesterOption> = emptyList(),
        /** 当前预览（未写库）。 */
        var preview: EduPreview? = null,
        /** 冲突处置为覆盖时用。 */
        var overwriteConflicts: Boolean = false,
        /**
         * 键命中但地点/教师变了的待更新项（[EduImportDedup.classifyDetailed] 产出）。
         *
         * 放在会话里而不是塞进 [EduPreview]：预览是**展示**用的，
         * 里面每条候选只有三个状态（新/已存在/冲突），
         * 而「已存在但地点变了」在 UI 上仍然显示为「已存在」（用户不需要理解这个差别），
         * 只有写库时才按模式决定要不要更新。两者粒度不同，混在一起会让 UI 多背一个概念。
         */
        var pendingUpdates: List<EduImportDedup.CourseUpdate> = emptyList(),
    )

    // ── 连续失败冷却 ─────────────────────────────────────────────────

    private var consecutiveFailures = 0
    private var cooldownUntilMs = 0L

    /** 是否处于冷却中。 */
    fun inCooldown(nowMs: Long): Boolean = nowMs < cooldownUntilMs

    /** 冷却剩余秒数（用于按钮文案）。 */
    fun cooldownRemainingSec(nowMs: Long): Int =
        ((cooldownUntilMs - nowMs).coerceAtLeast(0L) / 1000L).toInt()

    private fun recordFailure(nowMs: Long) {
        consecutiveFailures += 1
        if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
            cooldownUntilMs = nowMs + COOLDOWN_MS
            consecutiveFailures = 0
        }
    }

    private fun recordSuccess() {
        consecutiveFailures = 0
        cooldownUntilMs = 0L
    }

    // ── 步骤 1：取验证码 ─────────────────────────────────────────────

    /**
     * 取一张验证码图片。
     *
     * @return 图片字节；学校不支持时返回 null
     */
    suspend fun fetchCaptcha(schoolKey: String): ByteArray? {
        val adapter = adapterFor(schoolKey) ?: return null
        return try {
            withTimeout(TOTAL_TIMEOUT_MS) { adapter.fetchCaptcha() }
        } catch (t: Throwable) {
            // 协程取消必须继续抛出，否则会吞掉 CancellationException
            if (t is kotlinx.coroutines.CancellationException) throw t
            null
        }
    }

    /** 该校是否需要验证码（页面据此决定是否渲染验证码行）。 */
    fun needCaptcha(schoolKey: String): Boolean =
        adapterFor(schoolKey)?.needCaptcha ?: false

    // ── 步骤 2：登录 ─────────────────────────────────────────────────

    /**
     * 登录并建立会话。
     *
     * ## 密码的生命周期
     *
     * [password] 只在本函数内存在，传给适配器后**不再被任何字段持有**。
     * 适配器内部只在拼 `encoded` 的那一刻用它，之后随局部变量被回收。
     *
     * @return 成功时给 (sessionId, 学期列表)；失败时给失败码
     */
    suspend fun login(
        schoolKey: String,
        account: String,
        password: String,
        captcha: String,
        nowMs: Long,
    ): LoginResult {
        if (inCooldown(nowMs)) {
            return LoginResult.Failed(EduFailure.Maintenance, cooldownRemainingSec(nowMs))
        }
        val adapter = adapterFor(schoolKey)
            ?: return LoginResult.Failed(EduFailure.SchoolNotSupported, 0)

        val failure = try {
            withTimeout(TOTAL_TIMEOUT_MS) { adapter.login(account, password, captcha) }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            EduFailure.Timeout
        }

        if (failure != null) {
            recordFailure(nowMs)
            return LoginResult.Failed(failure, cooldownRemainingSec(nowMs))
        }

        // 登录成功：拉学期
        val semesters = try {
            withTimeout(TOTAL_TIMEOUT_MS) { adapter.semesters() }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            recordFailure(nowMs)
            return LoginResult.Failed(EduFailure.Timeout, cooldownRemainingSec(nowMs))
        }
        if (semesters.isEmpty()) {
            // 「拉不到学期」= 页面结构变了，判 ParseFailed（`52 §3.3` 第 3 步）
            recordFailure(nowMs)
            return LoginResult.Failed(EduFailure.ParseFailed, cooldownRemainingSec(nowMs))
        }

        recordSuccess()
        val id = nextSessionId++
        sessions[id] = SessionHolder(adapter, schoolKey, semesters)
        return LoginResult.Ok(id, semesters)
    }

    sealed interface LoginResult {
        data class Ok(val sessionId: Int, val semesters: List<EduSemesterOption>) : LoginResult
        /**
         * @param cooldownSec 剩余冷却秒数，0 表示不在冷却
         */
        data class Failed(val failure: EduFailure, val cooldownSec: Int) : LoginResult
    }

    // ── 步骤 3：拉课表并预览 ─────────────────────────────────────────

    /**
     * 拉取指定学期的课表、合并、分类，产出预览。
     *
     * ## 为什么必须先裁周次再判重
     *
     * `52 §4.10` 补充规则 2：判重前必须把候选周次裁到目标课表的学期周数，
     * 否则「教务说 20 周、课表只有 19 周」会让同一条记录算出两个不同位掩码，
     * 判重永远不命中 —— 现象是「明明已经导入过，再导一次还是全部显示新课」。
     *
     * @return 预览；失败时给失败码
     */
    suspend fun preview(
        sessionId: Int,
        semester: String,
        scheduleId: Long,
        nowMs: Long,
    ): PreviewResult {
        if (inCooldown(nowMs)) {
            return PreviewResult.Failed(EduFailure.Maintenance)
        }
        val holder = sessions[sessionId] ?: return PreviewResult.Failed(EduFailure.SchoolNotSupported)

        val raw = try {
            withTimeout(TOTAL_TIMEOUT_MS) { holder.adapter.fetchCourses(semester) }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            recordFailure(nowMs)
            return PreviewResult.Failed(EduFailure.Timeout)
        }
        if (raw.isEmpty()) {
            recordFailure(nowMs)
            return PreviewResult.Failed(EduFailure.ParseFailed)
        }

        // ① 拆段合并（52 §4.11）
        val merged = EduMergeSegments.merge(
            raw.map {
                EduMergeSegments.Segment(
                    name = it.name,
                    teacher = it.teacher,
                    location = it.location,
                    dayOfWeek = it.dayOfWeek,
                    startPeriod = it.startPeriod,
                    endPeriod = it.endPeriod,
                    weeks = it.weeks,
                )
            },
        )

        // ② 学期周数 = 教务侧实际出现过的最大周次
        val semesterWeeks = merged.asSequence()
            .flatMap { it.weeks.asSequence() }.maxOrNull() ?: 0

        // ③ 目标课表的学期周数（用来裁）
        val targetWeeks = runCatching { semesterWeeksOf(scheduleId) }.getOrDefault(0)
        val capWeeks = if (targetWeeks in 1..MAX_WEEK) targetWeeks else semesterWeeks

        // ④ 裁周次 + 转位掩码
        val incoming = merged.map { seg ->
            val capped = seg.weeks.filter { it in 1..capWeeks }
            EduImportDedup.Incoming(
                name = seg.name,
                dayOfWeek = seg.dayOfWeek,
                startPeriod = seg.startPeriod,
                endPeriod = seg.endPeriod,
                weekBits = bitsOf(capped),
                // 地点/教师不参与判重键，但要参与「键命中后字段变没变」的判断
                location = seg.location,
                teacher = seg.teacher,
            )
        }

        // ⑤ 读本地课程（含软删，由判重自行按规则 1 过滤）
        val local = try {
            store.localCourses(scheduleId).map {
                EduImportDedup.LocalCourse(
                    name = it.name,
                    dayOfWeek = it.dayOfWeek,
                    startPeriod = it.startPeriod,
                    endPeriod = it.endPeriod,
                    // store 给的是 Int（30 周，1 shl 29 不溢出符号位），
                    // 内部判重用 Long：toLong() 是非负扩展，不会有符号位污染
                    weekBits = it.weekBits.toLong(),
                    deleted = it.deleted,
                    courseId = it.id,
                    location = it.location,
                    teacher = it.teacher,
                )
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            return PreviewResult.Failed(EduFailure.ParseFailed)
        }

        // ⑥ 分类（同时算出「键命中但地点/教师变了」的待更新项）
        val classification = EduImportDedup.classifyDetailed(incoming, local)
        val statuses = classification.statuses
        holder.pendingUpdates = classification.updates

        val candidates = merged.zip(statuses).map { (seg, status) ->
            val capped = seg.weeks.filter { it in 1..capWeeks }
            EduCandidate(
                name = seg.name,
                teacher = seg.teacher,
                location = seg.location,
                dayOfWeek = seg.dayOfWeek,
                startPeriod = seg.startPeriod,
                endPeriod = seg.endPeriod,
                weekBits = bitsOf(capped),
                status = status,
            )
        }

        val preview = EduPreview(
            candidates = candidates,
            semesterWeeks = capWeeks,
            semester = semester,
            // 「课表里有没有课」= 未软删的行数。判重已经把软删行过滤掉了，
            // 这里同样只数活着的行 —— 用户全删光了就该按「首次导入」处理。
            localCourseCount = local.count { !it.deleted },
        )
        holder.preview = preview
        return PreviewResult.Ok(preview)
    }

    sealed interface PreviewResult {
        data class Ok(val preview: EduPreview) : PreviewResult
        data class Failed(val failure: EduFailure) : PreviewResult
    }

    // ── 步骤 4：确认写入 ─────────────────────────────────────────────

    /**
     * 把预览里的候选写入数据库。
     *
     * ## 2026-12-19：三种导入模式（用户需求）
     *
     * 原来是布尔 `overwriteConflicts`（只处理「冲突占格」的局部替换）。
     * 现在扩展成 [EduImportMode] 三档，详见该枚举 KDoc。
     *
     * 关键差别在**键命中（Existing）**的候选：
     * - 旧布尔参数下：一律跳过 → 教务换过的教室永远学不到；
     * - [EduImportMode.MERGE_REPLACE]：更新旧行的地点/教师（主键不变）。
     *
     * ## 为什么 OVERWRITE_ALL 不依赖 preview 的分类
     *
     * `preview` 是在**清空之前**算的。清空后本地一门课都没有，
     * 按旧分类「已有」的那些候选本应全部写成新课 —— 但 preview 里它们被标成
     * `Existing`，照它写就会漏掉。所以覆盖模式**直接把全部候选写进去**。
     *
     * ## 为什么 targetScheduleId != null（新建课表）也不依赖 preview 的分类
     *
     * 同一个道理，而且更严重。preview 的判重是对**原课表**算的：
     * 假如原课表已有 17 门（用户导过一次），这 17 条候选全被判成 `Existing`；
     * 而新建的那张课表**是空的**，它们本该全部写入。
     * 照 preview 的分类过滤，新课表会得到 0 门课 —— 界面还报
     * 「已导入 0 门，17 门已存在已跳过」，看起来像正常结果。
     *
     * 2026-12-19 真机复现：新建课表 992 建出来了，但 `course where scheduleId=992`
     * 是 0 行。所以新建课表时**一律按全量写**，与覆盖整表同一处理。
     *
     * @param mode 导入模式
     * @param targetScheduleId `null` = 写回传入的 [scheduleId]；
     *   非 null = 写到这张（新建课表流程预先建好的 schedule）
     * @return 写入/更新/跳过条数与生效的 scheduleId
     */
    suspend fun commit(
        sessionId: Int,
        scheduleId: Long,
        mode: EduImportMode,
        nowMs: Long,
        targetScheduleId: Long? = null,
        overwriteConflicts: Boolean = false,
    ): CommitResult {
        val holder = sessions[sessionId] ?: return CommitResult.Failed(EduFailure.SchoolNotSupported)
        val preview = holder.preview ?: return CommitResult.Failed(EduFailure.ParseFailed)
        val dest = targetScheduleId ?: scheduleId
        holder.overwriteConflicts = overwriteConflicts
        // 写到「另一张表」= 原表的判重结果全都不适用，按全量处理
        val writingIntoFreshTable = targetScheduleId != null

        try {
            // ── 覆盖整表 / 写进新表：全量写 ───────────────────────────
            if (mode == EduImportMode.OVERWRITE_ALL || writingIntoFreshTable) {
                // 只有「覆盖**原**课表」才需要清空。
                //
                // 写进新表时不必清：那张表刚由 `createNewSchedule` 建出来，
                // 本来就是空的。清了也无害（清的是新表、不是原表），
                // 但会多一次全表扫描，而且容易让人误读成「它在动原课表」——
                // 单测 `createNewTimetableNeverTouchesOriginalCourses`
                // 就是在守这条：新建课表时 `clearCourses` 一次都不该被调。
                if (mode == EduImportMode.OVERWRITE_ALL && !writingIntoFreshTable) {
                    store.clearCourses(dest)
                }
                val rows = preview.candidates.map { it.toNewCourseRow() }
                if (rows.isNotEmpty()) store.insertAll(dest, rows)
                return CommitResult.Ok(
                    written = rows.size,
                    updated = 0,
                    skipped = preview.candidates.size - rows.size,
                    scheduleId = dest,
                )
            }

            // ── 增量两档 ─────────────────────────────────────────────
            //
            // 写哪些：
            // - New：一定要写；
            // - Conflict：由会话内的 `overwriteConflicts` 决定，**与旧行为一致**。
            //
            // ## 为什么冲突处置没并进 EduImportMode
            //
            // 「冲突」与「重复」是两件事：
            // - 重复（Existing）= 同一个键已经存在 → 模式决定跳过/更新；
            // - 冲突（Conflict）= 键不同，但占了同一个格子 → 是**破坏性**操作。
            //
            // 用户这次要求的是前者（增量导入的口径），没有要求改后者。
            // 把破坏性操作固定成「总是覆盖」会踩到「我只是想加两门选修课，
            // 结果把高数从格子里挤掉了」。所以它是独立勾选框。
            val writing = preview.candidates.filter {
                it.status == EduCandidateStatus.New ||
                    (holder.overwriteConflicts && it.status == EduCandidateStatus.Conflict)
            }

            // 更新哪些：只有 MERGE_REPLACE 才更新键命中但字段变了的行
            val updates = if (mode.updatesChangedFields) holder.pendingUpdates else emptyList()

            if (writing.isNotEmpty()) {
                // 冲突占格的旧课先软删（同旧实现：软删而非硬删，
                // 硬删会连带删掉该课的单周例外，且撤销接不上）
                softDeleteOccupied(dest, writing.filter { it.status == EduCandidateStatus.Conflict }, nowMs)
                store.insertAll(dest, writing.map { it.toNewCourseRow() })
            }
            for (u in updates) {
                store.updateLocationAndTeacher(u.localCourseId, u.location, u.teacher)
            }

            return CommitResult.Ok(
                written = writing.size,
                updated = updates.size,
                skipped = preview.candidates.size - writing.size - updates.size,
                scheduleId = dest,
            )
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            return CommitResult.Failed(EduFailure.ParseFailed)
        }
    }

    /** 候选 → 可写入的新行（两处调用共用，避免字段漏填）。 */
    private fun EduCandidate.toNewCourseRow(): NewCourseRow = NewCourseRow(
        name = name,
        location = location,
        teacher = teacher,
        dayOfWeek = dayOfWeek,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        // 反向转换：内部 Long → 实体 Int。30 周内不会溢出
        weekBits = weekBits.toInt(),
    )

    /**
     * 新建一张课表（供「新建课表导入」用）。
     *
     * 只是把 [EduCourseStore.createNewSchedule] 转出来：
     * `store` 是 private，UI 层的 `DaoEduImportRepo` 拿不到它。
     * 不在编排层做更多事，因为「建表」是存储细节，本层只关心导入流程。
     *
     * @param semesterWeeks 教务侧实际周数
     * @return 新 schedule 主键
     */
    suspend fun createNewSchedule(semesterWeeks: Int): Long =
        store.createNewSchedule(semesterWeeks)

    sealed interface CommitResult {
        /**
         * @param written 新增条数
         * @param updated 更新条数（键命中且地点/教师变了的）
         * @param skipped 跳过条数（真重复，或 MERGE_SKIP 下字段变了的）
         * @param scheduleId 实际写入的课表（新建课表时与传入的不同）
         */
        data class Ok(
            val written: Int,
            val updated: Int,
            val skipped: Int,
            val scheduleId: Long,
        ) : CommitResult
        data class Failed(val failure: EduFailure) : CommitResult
    }

    private suspend fun softDeleteOccupied(scheduleId: Long, conflicts: List<EduCandidate>, nowMs: Long) {
        // 只取未删的：已经在软删状态的行不需要再删一次
        val locals = store.localCourses(scheduleId).filter { !it.deleted }
        for (c in conflicts) {
            locals.firstOrNull { local ->
                local.dayOfWeek == c.dayOfWeek &&
                    local.startPeriod <= c.endPeriod &&
                    local.endPeriod >= c.startPeriod &&
                    (local.weekBits.toLong() and c.weekBits) != 0L
            }?.let { store.softDelete(it.id, nowMs) }
        }
    }

    // ── 释放会话 ─────────────────────────────────────────────────────

    /** 离开页面时释放（`52 §2.3`「离开页面释放会话，不让凭据长期驻留内存」）。 */
    fun release(sessionId: Int) {
        sessions.remove(sessionId)
    }

    /** 释放全部（进程级清理 / 测试用）。 */
    fun releaseAll() {
        sessions.clear()
    }

    /** 当前活跃会话数（测试用）。 */
    fun activeSessionCount(): Int = sessions.size

    // ── 工具 ─────────────────────────────────────────────────────────

    /** 周集合 → 位掩码（第 N 周 = 左移 N-1 位）。 */
    internal fun bitsOf(weeks: List<Int>): Long {
        var acc = 0L
        for (w in weeks) if (w in 1..MAX_WEEK) acc = acc or (1L shl (w - 1))
        return acc
    }

    private suspend fun semesterWeeksOf(scheduleId: Long): Int = store.semesterWeeks(scheduleId)
}
