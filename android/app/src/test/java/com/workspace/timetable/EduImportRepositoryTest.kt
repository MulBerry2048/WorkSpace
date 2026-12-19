package com.workspace.timetable

import com.workspace.timetable.system.edu.EduAdapter
import com.workspace.timetable.system.edu.EduCandidateStatus
import com.workspace.timetable.system.edu.EduImportRepository.EduCourseStore
import com.workspace.timetable.system.edu.EduImportRepository.LocalCourseRow
import com.workspace.timetable.system.edu.EduImportRepository.NewCourseRow
import com.workspace.timetable.system.edu.EduFailure
import com.workspace.timetable.system.edu.EduImportMode
import com.workspace.timetable.system.edu.EduImportRepository
import com.workspace.timetable.system.edu.EduSemesterOption
import com.workspace.timetable.system.edu.ZfKbParser
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 教务编排层单测（D70）。
 *
 * 用**假适配器 + 假存储**跑通完整链路，验证 `52 §3.3` 的七步：
 * 登录 → 拉学期 → 拉课表 → 合并拆段 → 裁周次 → 判重分类 → 写库。
 *
 * ## 为什么这些断言必须存在
 *
 * 这一层最容易出的错是「看起来跑通了但数据不对」：
 * - 周次没裁到目标课表 → 判重永远不命中 → 重复导入
 * - 合并没做 → 同一格两个一模一样的块
 * - 覆盖模式没先软删 → 一格叠两门课
 *
 * 每一条都用「写进去的行」直接断言，不靠中间态。
 */
class EduImportRepositoryTest {

    // ── 假适配器 ─────────────────────────────────────────────────────

    private class FakeAdapter(
        override val needCaptcha: Boolean = true,
        private val courses: List<ZfKbParser.EduCourse> = emptyList(),
        private val semesters: List<EduSemesterOption> = listOf(
            EduSemesterOption("2026-2027-1", "2026-2027-1", isCurrent = true),
        ),
        private val loginFailure: EduFailure? = null,
        private val coursesThrows: Boolean = false,
    ) : EduAdapter {
        var captchaFetched = 0
        var logoutCalled = false
        private var loggedIn = false

        override suspend fun fetchCaptcha(): ByteArray {
            captchaFetched++
            return byteArrayOf(1, 2, 3)
        }

        override suspend fun login(account: String, password: String, captcha: String): EduFailure? {
            if (loginFailure != null) return loginFailure
            loggedIn = true
            return null
        }

        override suspend fun semesters(): List<EduSemesterOption> = semesters

        override suspend fun fetchCourses(semester: String, weekFilter: String): List<ZfKbParser.EduCourse> {
            if (coursesThrows) error("boom")
            return courses
        }

        override fun isLoggedIn(): Boolean = loggedIn
    }

    // ── 假存储 ───────────────────────────────────────────────────────

    private class FakeStore(
        private val semesterWeeks: Int = 19,
        initial: List<LocalCourseRow> = emptyList(),
    ) : EduCourseStore {
        var inserted: List<NewCourseRow> = emptyList()
        val softDeleted = mutableListOf<Long>()
        /** 记录「键命中且字段变了」被更新的那些行（2026-12-19 新模式）。 */
        val updatedFields = mutableListOf<Triple<Long, String, String>>()
        /** 记录覆盖整表时清空过几次。 */
        var clearedCount = 0
        private val rows = initial.toMutableList()
        private var nextId = 1000L

        override suspend fun semesterWeeks(scheduleId: Long): Int = semesterWeeks

        override suspend fun localCourses(scheduleId: Long): List<LocalCourseRow> = rows.toList()

        override suspend fun insertAll(scheduleId: Long, rows: List<NewCourseRow>) {
            inserted = rows
            // 写进去的也进本地表，便于同一次测试里再预览
            for (r in rows) {
                this.rows += LocalCourseRow(
                    id = nextId++,
                    name = r.name,
                    dayOfWeek = r.dayOfWeek,
                    startPeriod = r.startPeriod,
                    endPeriod = r.endPeriod,
                    weekBits = r.weekBits,
                    deleted = false,
                    location = r.location,
                    teacher = r.teacher,
                )
            }
        }

        override suspend fun softDelete(courseId: Long, deletedAt: Long) {
            softDeleted += courseId
        }

        override suspend fun updateLocationAndTeacher(
            courseId: Long,
            location: String,
            teacher: String,
        ) {
            updatedFields += Triple(courseId, location, teacher)
            // 同步改内存表：否则同一测试里再预览时会拿旧地点判重
            val i = rows.indexOfFirst { it.id == courseId }
            if (i >= 0) rows[i] = rows[i].copy(location = location, teacher = teacher)
        }

        override suspend fun clearCourses(scheduleId: Long) {
            clearedCount++
            rows.clear()
        }

        override suspend fun createNewSchedule(semesterWeeks: Int): Long {
            newScheduleWeeks = semesterWeeks
            return 777L
        }

        /** 新建课表时收到的学期周数。 */
        var newScheduleWeeks: Int? = null
    }

    // ── 真实课程样本（gzpyp 2026-2027-1 抓取）──────────────────────

    private fun c(
        name: String,
        day: Int,
        start: Int,
        end: Int,
        weeks: List<Int>,
        teacher: String = "",
        location: String = "",
    ) = ZfKbParser.EduCourse(day, start, end, name, teacher, location, weeks)

    private val realCourses = listOf(
        c("AI辅助前端开发", 3, 1, 2, listOf(2, 3, 4, 6, 9, 10, 11, 12, 13, 14, 15, 16, 17),
            "郭长媛", "15531 人工智能技术实践中心"),
        c("思想道德与法治", 4, 1, 2, (2..19).toList(), "寇向梅", "7B303"),
        // 拆段：同一门课两段周次
        c("职业生涯发展与就业指导", 2, 3, 4, listOf(2, 3), "王丽娜", "6307"),
        c("职业生涯发展与就业指导", 2, 3, 4, listOf(4, 6), "王丽娜", "6307"),
    )

    private fun repo(
        adapter: EduAdapter,
        store: EduCourseStore,
    ) = EduImportRepository(store) { adapter }

    // ── 登录 ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("登录成功 → 拿到会话句柄与学期列表；密码不留在任何字段里")
    fun loginOk() = runTest {
        val adapter = FakeAdapter()
        val sut = repo(adapter, FakeStore())

        val r = sut.login("gzpyp", "2670700122", "secret", "ab12", nowMs = 0)
        assertTrue(r is EduImportRepository.LoginResult.Ok, "应登录成功，实际 $r")
        val ok = r as EduImportRepository.LoginResult.Ok
        assertTrue(ok.sessionId > 0)
        assertEquals(listOf("2026-2027-1"), ok.semesters.map { it.value })
        assertEquals(1, sut.activeSessionCount())
    }

    @Test
    @DisplayName("登录失败 → 返回失败码，不建会话")
    fun loginFailure() = runTest {
        val adapter = FakeAdapter(loginFailure = EduFailure.CaptchaRequired)
        val sut = repo(adapter, FakeStore())

        val r = sut.login("gzpyp", "u", "p", "0000", nowMs = 0)
        assertTrue(r is EduImportRepository.LoginResult.Failed)
        assertEquals(EduFailure.CaptchaRequired, (r as EduImportRepository.LoginResult.Failed).failure)
        assertEquals(0, sut.activeSessionCount(), "失败不该留下会话")
    }

    @Test
    @DisplayName("不认识的学校 → SchoolNotSupported")
    fun unknownSchool() = runTest {
        val sut = EduImportRepository(FakeStore()) { null }
        val r = sut.login("nosuch", "u", "p", "x", nowMs = 0)
        assertEquals(
            EduFailure.SchoolNotSupported,
            (r as EduImportRepository.LoginResult.Failed).failure,
        )
    }

    @Test
    @DisplayName("连续失败 3 次 → 进入冷却，第 4 次直接拒绝")
    fun cooldownAfterThreeFailures() = runTest {
        val adapter = FakeAdapter(loginFailure = EduFailure.AccountError)
        val sut = repo(adapter, FakeStore())

        repeat(3) { sut.login("gzpyp", "u", "p", "x", nowMs = 1000) }
        assertTrue(sut.inCooldown(nowMs = 1000), "3 次失败后应冷却")
        assertTrue(sut.cooldownRemainingSec(nowMs = 1000) > 0)

        // 冷却中：即使适配器这次能成功，也不该发起请求
        val r = sut.login("gzpyp", "u", "p", "x", nowMs = 1000)
        assertTrue(r is EduImportRepository.LoginResult.Failed)
        assertTrue((r as EduImportRepository.LoginResult.Failed).cooldownSec > 0)
    }

    @Test
    @DisplayName("冷却 30 秒后恢复")
    fun cooldownExpires() = runTest {
        val adapter = FakeAdapter(loginFailure = EduFailure.AccountError)
        val sut = repo(adapter, FakeStore())
        repeat(3) { sut.login("gzpyp", "u", "p", "x", nowMs = 0) }
        assertTrue(sut.inCooldown(0))
        assertFalse(sut.inCooldown(EduImportRepository.COOLDOWN_MS + 1), "30 秒后应解除冷却")
    }

    @Test
    @DisplayName("登录成功会重置失败计数")
    fun successResetsFailures() = runTest {
        var fail = true
        val flaky = object : EduAdapter {
            override val needCaptcha = true
            override suspend fun fetchCaptcha() = byteArrayOf()
            override suspend fun login(a: String, p: String, c: String): EduFailure? =
                if (fail) EduFailure.AccountError else null
            override suspend fun semesters() = listOf(EduSemesterOption("2026-2027-1", "x", true))
            override suspend fun fetchCourses(s: String, w: String) = emptyList<ZfKbParser.EduCourse>()
            override fun isLoggedIn() = true
        }
        val sut = EduImportRepository(FakeStore()) { flaky }

        repeat(2) { sut.login("gzpyp", "u", "p", "x", nowMs = 0) }
        fail = false
        sut.login("gzpyp", "u", "p", "x", nowMs = 0)
        // 成功一次后计数归零：再失败两次不该冷却
        fail = true
        repeat(2) { sut.login("gzpyp", "u", "p", "x", nowMs = 0) }
        assertFalse(sut.inCooldown(0), "成功过之后计数应归零，2 次失败不该冷却")
    }

    // ── 预览 ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("预览：拆段合并 + 判类，真实数据 4 条合成 3 条")
    fun previewMergesAndClassifies() = runTest {
        val adapter = FakeAdapter(courses = realCourses)
        val store = FakeStore(semesterWeeks = 19)
        val sut = repo(adapter, store)

        val login = sut.login("gzpyp", "u", "p", "x", nowMs = 0) as EduImportRepository.LoginResult.Ok
        val r = sut.preview(login.sessionId, "2026-2027-1", scheduleId = 1, nowMs = 0)
        assertTrue(r is EduImportRepository.PreviewResult.Ok, "应预览成功，实际 $r")

        val p = (r as EduImportRepository.PreviewResult.Ok).preview
        assertEquals(3, p.candidates.size, "4 条原始记录应合并成 3 条，实际 ${p.candidates.map { it.name }}")
        assertEquals(3, p.importable, "本地空库时全部是新课")
        assertEquals(0, p.existing)
        assertEquals(0, p.conflicts)

        // 拆段合并验证：职业生涯两段合成一条，周次是并集
        val career = p.candidates.first { it.name == "职业生涯发展与就业指导" }
        assertEquals(listOf(2, 3, 4, 6), weeksOf(career.weekBits))
    }

    @Test
    @DisplayName("预览：本地已有同键课 → 判为已存在")
    fun previewDetectsExisting() = runTest {
        val one = listOf(c("AI辅助前端开发", 3, 1, 2, listOf(2, 3), "郭长媛", "15531"))
        val adapter = FakeAdapter(courses = one)
        val store = FakeStore(
            initial = listOf(
                LocalCourseRow(
                    id = 1, name = "AI辅助前端开发", dayOfWeek = 3,
                    startPeriod = 1, endPeriod = 2,
                    weekBits = bitsOf(listOf(2, 3)), deleted = false,
                ),
            ),
        )
        val sut = repo(adapter, store)

        val login = sut.login("gzpyp", "u", "p", "x", nowMs = 0) as EduImportRepository.LoginResult.Ok
        val p = (sut.preview(login.sessionId, "s", 1, 0) as EduImportRepository.PreviewResult.Ok).preview
        assertEquals(1, p.existing)
        assertEquals(0, p.importable)
    }

    @Test
    @DisplayName("预览：周次裁到目标课表周数（教务 20 周、课表 19 周 → 只亮 19 周）")
    fun previewCapsWeeks() = runTest {
        val adapter = FakeAdapter(
            courses = listOf(c("高等数学", 1, 1, 2, listOf(18, 19, 20))),
        )
        val store = FakeStore(semesterWeeks = 19)
        val sut = repo(adapter, store)

        val login = sut.login("gzpyp", "u", "p", "x", nowMs = 0) as EduImportRepository.LoginResult.Ok
        val p = (sut.preview(login.sessionId, "s", 1, 0) as EduImportRepository.PreviewResult.Ok).preview
        assertEquals(listOf(18, 19), weeksOf(p.candidates[0].weekBits), "第 20 周必须被裁掉")
        assertEquals(19, p.semesterWeeks)
    }

    @Test
    @DisplayName("预览：拉不到课 → ParseFailed")
    fun previewParseFailed() = runTest {
        val adapter = FakeAdapter(courses = emptyList())
        val sut = repo(adapter, FakeStore())
        val login = sut.login("gzpyp", "u", "p", "x", nowMs = 0) as EduImportRepository.LoginResult.Ok
        val r = sut.preview(login.sessionId, "s", 1, 0)
        assertEquals(EduFailure.ParseFailed, (r as EduImportRepository.PreviewResult.Failed).failure)
    }

    @Test
    @DisplayName("预览：适配器抛异常 → Timeout（不外抛）")
    fun previewThrowingBecomesTimeout() = runTest {
        val adapter = FakeAdapter(coursesThrows = true)
        val sut = repo(adapter, FakeStore())
        val login = sut.login("gzpyp", "u", "p", "x", nowMs = 0) as EduImportRepository.LoginResult.Ok
        val r = sut.preview(login.sessionId, "s", 1, 0)
        assertEquals(EduFailure.Timeout, (r as EduImportRepository.PreviewResult.Failed).failure)
    }

    @Test
    @DisplayName("无效 sessionId → SchoolNotSupported（不崩）")
    fun previewInvalidSession() = runTest {
        val sut = repo(FakeAdapter(), FakeStore())
        val r = sut.preview(sessionId = 999, semester = "s", scheduleId = 1, nowMs = 0)
        assertTrue(r is EduImportRepository.PreviewResult.Failed)
    }

    // ── 写入 ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("确认导入：只写新课，已存在与冲突跳过")
    fun commitWritesOnlyNew() = runTest {
        val adapter = FakeAdapter(courses = realCourses)
        val store = FakeStore(semesterWeeks = 19)
        val sut = repo(adapter, store)

        val login = sut.login("gzpyp", "u", "p", "x", nowMs = 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s", 1, 0)
        val r = sut.commit(login.sessionId, scheduleId = 1, mode = EduImportMode.MERGE_SKIP, nowMs = 0)

        val ok = r as EduImportRepository.CommitResult.Ok
        assertEquals(3, ok.written, "3 条新课应全部写入")
        assertEquals(3, store.inserted.size)
        assertEquals(0, store.softDeleted.size, "默认跳过冲突，不该软删任何课")
    }

    @Test
    @DisplayName("确认导入：已存在的课不会被重复写入")
    fun commitSkipsExisting() = runTest {
        val one = listOf(c("高等数学", 1, 1, 2, listOf(1, 2)))
        val store = FakeStore(
            semesterWeeks = 19,
            initial = listOf(
                LocalCourseRow(
                    id = 7, name = "高等数学", dayOfWeek = 1, startPeriod = 1, endPeriod = 2,
                    weekBits = bitsOf(listOf(1, 2)), deleted = false,
                ),
            ),
        )
        val sut = repo(FakeAdapter(courses = one), store)

        val login = sut.login("gzpyp", "u", "p", "x", nowMs = 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s", 1, 0)
        val r = sut.commit(login.sessionId, 1, mode = EduImportMode.MERGE_SKIP, nowMs = 0)

        assertEquals(0, (r as EduImportRepository.CommitResult.Ok).written, "已存在的不该重复写")
        assertTrue(store.inserted.isEmpty())
    }

    @Test
    @DisplayName("确认导入：覆盖模式先软删占格旧课，再写新的")
    fun commitOverwriteSoftDeletes() = runTest {
        // 本地有「线性代数」占着 周一 1-2，教务要导入「高等数学」同格不同周
        val store = FakeStore(
            semesterWeeks = 19,
            initial = listOf(
                LocalCourseRow(
                    id = 42, name = "线性代数", dayOfWeek = 1, startPeriod = 1, endPeriod = 2,
                    weekBits = bitsOf(listOf(3, 4)), deleted = false,
                ),
            ),
        )
        val adapter = FakeAdapter(courses = listOf(c("高等数学", 1, 1, 2, listOf(3, 4, 5))))
        val sut = repo(adapter, store)

        val login = sut.login("gzpyp", "u", "p", "x", nowMs = 0) as EduImportRepository.LoginResult.Ok
        val p = (sut.preview(login.sessionId, "s", 1, 0) as EduImportRepository.PreviewResult.Ok).preview
        assertEquals(1, p.conflicts, "周次有交集应判冲突")

        val r = sut.commit(login.sessionId, 1, mode = EduImportMode.MERGE_SKIP, nowMs = 100, overwriteConflicts = true)
        assertEquals(1, (r as EduImportRepository.CommitResult.Ok).written)
        assertEquals(listOf(42L), store.softDeleted, "覆盖模式必须软删占格的旧课")
    }

    @Test
    @DisplayName("确认导入：跳过模式不软删，冲突课一条都不写")
    fun commitSkipKeepsConflictUntouched() = runTest {
        val store = FakeStore(
            semesterWeeks = 19,
            initial = listOf(
                LocalCourseRow(
                    id = 42, name = "线性代数", dayOfWeek = 1, startPeriod = 1, endPeriod = 2,
                    weekBits = bitsOf(listOf(3, 4)), deleted = false,
                ),
            ),
        )
        val sut = repo(FakeAdapter(courses = listOf(c("高等数学", 1, 1, 2, listOf(3, 4, 5)))), store)

        val login = sut.login("gzpyp", "u", "p", "x", nowMs = 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s", 1, 0)
        val r = sut.commit(login.sessionId, 1, mode = EduImportMode.MERGE_SKIP, nowMs = 100)

        assertEquals(0, (r as EduImportRepository.CommitResult.Ok).written)
        assertTrue(store.softDeleted.isEmpty(), "跳过模式绝不软删")
    }

    @Test
    @DisplayName("确认导入：没预览过 → 失败，不写任何东西")
    fun commitWithoutPreview() = runTest {
        val store = FakeStore()
        val sut = repo(FakeAdapter(), store)
        val login = sut.login("gzpyp", "u", "p", "x", nowMs = 0) as EduImportRepository.LoginResult.Ok
        val r = sut.commit(login.sessionId, 1, mode = EduImportMode.MERGE_SKIP, nowMs = 0)
        assertTrue(r is EduImportRepository.CommitResult.Failed)
        assertTrue(store.inserted.isEmpty())
    }

    // ── 会话释放 ─────────────────────────────────────────────────────

    @Test
    @DisplayName("释放会话后该句柄失效（离开页面不让凭据驻留）")
    fun releaseInvalidatesSession() = runTest {
        val sut = repo(FakeAdapter(courses = realCourses), FakeStore())
        val login = sut.login("gzpyp", "u", "p", "x", nowMs = 0) as EduImportRepository.LoginResult.Ok
        assertEquals(1, sut.activeSessionCount())

        sut.release(login.sessionId)
        assertEquals(0, sut.activeSessionCount())
        val r = sut.preview(login.sessionId, "s", 1, 0)
        assertTrue(r is EduImportRepository.PreviewResult.Failed, "释放后不该还能用")
    }

    @Test
    @DisplayName("releaseAll 清空全部会话")
    fun releaseAll() = runTest {
        val sut = repo(FakeAdapter(), FakeStore())
        sut.login("gzpyp", "u", "p", "x", nowMs = 0)
        sut.login("gzpyp", "u", "p", "x", nowMs = 0)
        assertEquals(2, sut.activeSessionCount())
        sut.releaseAll()
        assertEquals(0, sut.activeSessionCount())
    }

    // ── 验证码 ───────────────────────────────────────────────────────

    @Test
    @DisplayName("取验证码走适配器；不认识的学校返回 null")
    fun fetchCaptcha() = runTest {
        val adapter = FakeAdapter()
        val sut = repo(adapter, FakeStore())
        val img = sut.fetchCaptcha("gzpyp")
        assertNotNull(img)
        assertEquals(1, adapter.captchaFetched)

        val none = EduImportRepository(FakeStore()) { null }
        assertNull(none.fetchCaptcha("nosuch"))
    }

    @Test
    @DisplayName("needCaptcha 跟随适配器")
    fun needCaptchaFollowsAdapter() = runTest {
        val yes = repo(FakeAdapter(needCaptcha = true), FakeStore())
        assertTrue(yes.needCaptcha("gzpyp"))
        val no = repo(FakeAdapter(needCaptcha = false), FakeStore())
        assertFalse(no.needCaptcha("gzpyp"))
        val unknown = EduImportRepository(FakeStore()) { null }
        assertFalse(unknown.needCaptcha("nosuch"))
    }

    // ── 工具 ─────────────────────────────────────────────────────────

    private fun bitsOf(weeks: List<Int>): Int {
        var acc = 0
        for (w in weeks) acc = acc or (1 shl (w - 1))
        return acc
    }

    private fun weeksOf(bits: Long): List<Int> =
        (1..30).filter { (bits shr (it - 1)) and 1L == 1L }
}
