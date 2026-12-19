package com.workspace.timetable

import com.workspace.timetable.system.edu.EduAdapter
import com.workspace.timetable.system.edu.EduCandidateStatus
import com.workspace.timetable.system.edu.EduFailure
import com.workspace.timetable.system.edu.EduImportDedup
import com.workspace.timetable.system.edu.EduImportMode
import com.workspace.timetable.system.edu.EduImportRepository
import com.workspace.timetable.system.edu.EduImportRepository.EduCourseStore
import com.workspace.timetable.system.edu.EduImportRepository.LocalCourseRow
import com.workspace.timetable.system.edu.EduImportRepository.NewCourseRow
import com.workspace.timetable.system.edu.EduSemesterOption
import com.workspace.timetable.system.edu.ZfKbParser
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 三种导入模式 + 新建课表（2026-12-19 用户需求）。
 *
 * ## 用户原话
 *
 * > 「当我原来已经导入过一次课程了的时候（且课程列表是完整的原课表），
 * >   那我再次进行导入操作，是否能选择覆盖原课表还是新建课表导入？」
 * > 「我能否选择增量导入（就是在原课表的基础上再导入一次，然后还有个选择就是
 * >   跳过原课表相同课程的课程不导入，但是原课表不相同的课程
 * >   （包括地点，上课时间不相同也算）的才导入」」
 *
 * ## 用户确认的四个口径
 *
 * 1. 覆盖整表 = **清空整张课表后重建**
 * 2. 地点不同 → **替换旧那条**（不并存）
 * 3. 判重键含周次，所以「同名 + 同星期 + 同节次 + 同周次」才算同一条
 * 4. 覆盖时**不保留**手动改动
 *
 * ## 为什么这些断言必须存在
 *
 * 「覆盖整表」是**破坏性**操作。写错了不是显示不对，而是用户的课表没了。
 * 三个模式的差异又只在很细的地方（键命中后跳过还是更新），
 * 光看代码很难确认，必须用「写进库里到底是什么」来钉。
 */
class EduImportModesTest {

    // ── 假适配器（只提供固定的候选） ────────────────────────────────

    private class FakeAdapter(
        private val courses: List<ZfKbParser.EduCourse>,
    ) : EduAdapter {
        override val needCaptcha: Boolean = false
        override suspend fun fetchCaptcha(): ByteArray = ByteArray(0)
        override suspend fun login(account: String, password: String, captcha: String): EduFailure? = null
        override suspend fun semesters(): List<EduSemesterOption> =
            listOf(EduSemesterOption("s1", "2026-2027-1", isCurrent = true))
        override suspend fun fetchCourses(semester: String, weekFilter: String) = courses
        override fun isLoggedIn(): Boolean = true
    }

    // ── 假存储（记录每个动作） ──────────────────────────────────────

    private class FakeStore(
        initial: List<LocalCourseRow> = emptyList(),
        private val semesterWeeks: Int = 19,
    ) : EduCourseStore {
        var insertedRows: List<NewCourseRow> = emptyList()
        val updatedRows = mutableListOf<Triple<Long, String, String>>()
        val softDeletedIds = mutableListOf<Long>()
        var clearCount = 0
        var newScheduleWeeks: Int? = null
        private val rows = initial.toMutableList()

        override suspend fun semesterWeeks(scheduleId: Long): Int = semesterWeeks

        override suspend fun localCourses(scheduleId: Long) = rows.toList()

        override suspend fun insertAll(scheduleId: Long, rows: List<NewCourseRow>) {
            insertedRows = rows
            for (r in rows) {
                this.rows += LocalCourseRow(
                    id = 5000L + this.rows.size,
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
            softDeletedIds += courseId
        }

        override suspend fun updateLocationAndTeacher(courseId: Long, location: String, teacher: String) {
            updatedRows += Triple(courseId, location, teacher)
        }

        override suspend fun clearCourses(scheduleId: Long) {
            clearCount++
            rows.clear()
        }

        override suspend fun createNewSchedule(semesterWeeks: Int): Long {
            newScheduleWeeks = semesterWeeks
            return NEW_SCHEDULE_ID
        }

        companion object {
            const val NEW_SCHEDULE_ID = 888L
        }
    }

    private fun repo(adapter: EduAdapter, store: EduCourseStore) =
        EduImportRepository(store = store, adapterFactory = { adapter })

    /** 造一条教务课程。 */
    private fun c(
        name: String,
        day: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weeks: List<Int> = listOf(1, 2),
        teacher: String = "张老师",
        location: String = "理科楼-201",
    ) = ZfKbParser.EduCourse(day, start, end, name, teacher, location, weeks)

    private fun bits(weeks: List<Int>): Int =
        weeks.fold(0) { acc, w -> acc or (1 shl (w - 1)) }

    /** 本地已有的一行（与 [c] 的默认参数同键）。 */
    private fun local(
        id: Long = 7L,
        name: String = "高等数学",
        day: Int = 1,
        start: Int = 1,
        end: Int = 2,
        weeks: List<Int> = listOf(1, 2),
        location: String = "理科楼-201",
        teacher: String = "张老师",
    ) = LocalCourseRow(
        id = id,
        name = name,
        dayOfWeek = day,
        startPeriod = start,
        endPeriod = end,
        weekBits = bits(weeks),
        deleted = false,
        location = location,
        teacher = teacher,
    )

    // ══ 模式 1：增量 · 只加新课程 ══════════════════════════════════

    @Test
    @DisplayName("MERGE_SKIP：键相同且地点也相同 → 不写、不更新")
    fun mergeSkipIgnoresIdentical() = runTest {
        val store = FakeStore(initial = listOf(local()))
        val sut = repo(FakeAdapter(listOf(c("高等数学"))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s1", 1L, 0)
        val r = sut.commit(login.sessionId, 1L, EduImportMode.MERGE_SKIP, 0) as
            EduImportRepository.CommitResult.Ok

        assertEquals(0, r.written, "完全相同的课不该重复写")
        assertTrue(store.insertedRows.isEmpty())
        assertTrue(store.updatedRows.isEmpty(), "MERGE_SKIP 不更新任何字段")
    }

    @Test
    @DisplayName("MERGE_SKIP：键相同但**地点变了** → 仍然跳过（旧行为，教室不会更新）")
    fun mergeSkipIgnoresLocationChange() = runTest {
        // 教务说这门课换到 305 了，但用户选了「只加新课程」
        val store = FakeStore(initial = listOf(local(location = "理科楼-201")))
        val sut = repo(FakeAdapter(listOf(c("高等数学", location = "理科楼-305"))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s1", 1L, 0)
        val r = sut.commit(login.sessionId, 1L, EduImportMode.MERGE_SKIP, 0) as
            EduImportRepository.CommitResult.Ok

        assertEquals(0, r.written)
        assertTrue(
            store.updatedRows.isEmpty(),
            "MERGE_SKIP 下教室变了也不更新 —— 这是它区别于 MERGE_REPLACE 的地方",
        )
    }

    // ══ 模式 2：增量 · 替换变化 ════════════════════════════════════

    @Test
    @DisplayName("MERGE_REPLACE：地点变了 → 更新旧行的地点，不新增一行")
    fun mergeReplaceUpdatesLocation() = runTest {
        val store = FakeStore(initial = listOf(local(id = 7L, location = "理科楼-201")))
        val sut = repo(FakeAdapter(listOf(c("高等数学", location = "理科楼-305"))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s1", 1L, 0)
        val r = sut.commit(login.sessionId, 1L, EduImportMode.MERGE_REPLACE, 0) as
            EduImportRepository.CommitResult.Ok

        assertEquals(0, r.written, "不该新增 —— 它是同一条课的教室变更")
        assertEquals(1, r.updated)
        assertEquals(
            listOf(Triple(7L, "理科楼-305", "张老师")),
            store.updatedRows,
            "必须更新主键 7 那一行，地点换成教务的新值",
        )
        assertTrue(store.insertedRows.isEmpty(), "不得新增行（否则课表里两门同时间的课叠着）")
    }

    @Test
    @DisplayName("MERGE_REPLACE：教师变了 → 也更新")
    fun mergeReplaceUpdatesTeacher() = runTest {
        val store = FakeStore(initial = listOf(local(id = 9L, teacher = "张老师")))
        val sut = repo(FakeAdapter(listOf(c("高等数学", teacher = "李老师"))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s1", 1L, 0)
        val r = sut.commit(login.sessionId, 1L, EduImportMode.MERGE_REPLACE, 0) as
            EduImportRepository.CommitResult.Ok

        assertEquals(1, r.updated)
        assertEquals("李老师", store.updatedRows.single().third)
    }

    @Test
    @DisplayName("MERGE_REPLACE：地点与教师都没变 → 不更新（不产生无意义的写库）")
    fun mergeReplaceSkipsWhenNothingChanged() = runTest {
        val store = FakeStore(initial = listOf(local()))
        val sut = repo(FakeAdapter(listOf(c("高等数学"))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s1", 1L, 0)
        val r = sut.commit(login.sessionId, 1L, EduImportMode.MERGE_REPLACE, 0) as
            EduImportRepository.CommitResult.Ok

        assertEquals(0, r.updated)
        assertTrue(store.updatedRows.isEmpty())
    }

    @Test
    @DisplayName("MERGE_REPLACE：同名但**换了星期** → 键不同 → 算新课程，与旧课并存")
    fun mergeReplaceTreatsDifferentDayAsNewCourse() = runTest {
        // 旧课在周一，教务现在说周三 —— 用户口径：这算新课程
        val store = FakeStore(initial = listOf(local(id = 7L, day = 1)))
        val sut = repo(FakeAdapter(listOf(c("高等数学", day = 3))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s1", 1L, 0)
        val r = sut.commit(login.sessionId, 1L, EduImportMode.MERGE_REPLACE, 0) as
            EduImportRepository.CommitResult.Ok

        assertEquals(1, r.written, "换了星期 = 键不同 = 新课程")
        assertEquals(0, r.updated, "不该去改旧那行")
        assertEquals("高等数学", store.insertedRows.single().name)
        assertEquals(3, store.insertedRows.single().dayOfWeek)
    }

    // ══ 模式 3：覆盖整张课表 ══════════════════════════════════════

    @Test
    @DisplayName("OVERWRITE_ALL：先清空，再把**全部候选**写进去（含原本判为已存在的）")
    fun overwriteAllClearsThenWritesEverything() = runTest {
        // 3 条候选，其中「高等数学」与本地同键（预演时会判成 Existing）
        val store = FakeStore(
            initial = listOf(
                local(id = 7L),
                // 旧课表里还有一门教务这次没提到的课 —— 覆盖后它应该消失
                local(id = 8L, name = "已取消的选修课", day = 5, weeks = listOf(3)),
            ),
        )
        val incoming = listOf(
            c("高等数学"),
            c("大学英语", day = 2, weeks = listOf(1, 2, 3)),
            c("线性代数", day = 4, weeks = listOf(1)),
        )
        val sut = repo(FakeAdapter(incoming), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s1", 1L, 0)
        val r = sut.commit(login.sessionId, 1L, EduImportMode.OVERWRITE_ALL, 0) as
            EduImportRepository.CommitResult.Ok

        assertEquals(1, store.clearCount, "覆盖整表必须先清空一次")
        assertEquals(3, r.written, "3 条候选全部写入，不能因为「已存在」漏掉")
        assertEquals(3, store.insertedRows.size)
        assertEquals(
            listOf("高等数学", "大学英语", "线性代数"),
            store.insertedRows.map { it.name },
            "顺序与教务一致",
        )
    }

    @Test
    @DisplayName("OVERWRITE_ALL：已存在的课也会重写（这是与增量最关键的差别）")
    fun overwriteAllRewritesExisting() = runTest {
        val store = FakeStore(initial = listOf(local(id = 7L, location = "旧教室")))
        val sut = repo(FakeAdapter(listOf(c("高等数学", location = "新教室"))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        val p = (sut.preview(login.sessionId, "s1", 1L, 0) as
            EduImportRepository.PreviewResult.Ok).preview
        assertEquals(1, p.existing, "预演阶段它确实被判成「已存在」")

        val r = sut.commit(login.sessionId, 1L, EduImportMode.OVERWRITE_ALL, 0) as
            EduImportRepository.CommitResult.Ok

        assertEquals(
            1,
            r.written,
            "预演说是「已存在」，但覆盖模式下清空后必须重写 —— " +
                "照预演的分类走会漏写，这是本模式最容易错的地方",
        )
        assertEquals("新教室", store.insertedRows.single().location)
    }

    @Test
    @DisplayName("OVERWRITE_ALL：不做软删（整表清空已经涵盖，再软删是多余动作）")
    fun overwriteAllDoesNotSoftDelete() = runTest {
        val store = FakeStore(initial = listOf(local(id = 7L)))
        val sut = repo(FakeAdapter(listOf(c("别的课", day = 2))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s1", 1L, 0)
        sut.commit(login.sessionId, 1L, EduImportMode.OVERWRITE_ALL, 0)

        assertTrue(store.softDeletedIds.isEmpty(), "清空已涵盖旧课，不需要逐条软删")
    }

    @Test
    @DisplayName("OVERWRITE_ALL：空学期 → 拒绝导入，**绝不清空**（比清空更安全）")
    fun overwriteAllWithNoCourses() = runTest {
        // 空学期时 preview 阶段就失败了，`holder.preview` 为 null，commit 直接返回 Failed。
        // 这是**正确**的行为：覆盖整表是破坏性操作，
        // 「什么都没拉到」绝不能理解成「用户想清空课表」。
        val store = FakeStore(initial = listOf(local(id = 7L)))
        val sut = repo(FakeAdapter(emptyList()), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s1", 1L, 0)
        val r = sut.commit(login.sessionId, 1L, EduImportMode.OVERWRITE_ALL, 0)

        assertTrue(r is EduImportRepository.CommitResult.Failed, "没有预览结果 → 拒绝写库")
        assertEquals(0, store.clearCount, "关键：不许清空 —— 否则空学期会把课表抹掉")
        assertTrue(store.insertedRows.isEmpty())
    }

    // ══ 新建课表 ══════════════════════════════════════════════════

    @Test
    @DisplayName("新建课表：写进新 schedule，且不碰原课表（不清空、不软删）")
    fun createNewTimetableWritesElsewhere() = runTest {
        val store = FakeStore(initial = listOf(local(id = 7L)))
        val sut = repo(FakeAdapter(listOf(c("高等数学"), c("大学英语", day = 2))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        sut.preview(login.sessionId, "s1", 1L, 0)
        val r = sut.commit(
            sessionId = login.sessionId,
            scheduleId = 1L,
            mode = EduImportMode.MERGE_REPLACE,
            nowMs = 0,
            targetScheduleId = 888L,
        ) as EduImportRepository.CommitResult.Ok

        assertEquals(888L, r.scheduleId, "结果要报告写进了哪张课表")
        assertEquals(0, store.clearCount, "新建课表**不许**清空原课表")
        assertTrue(store.softDeletedIds.isEmpty(), "也不许软删原课表的课")
    }

    @Test
    @DisplayName("新建课表：学期周数按教务传入，不写死默认 19")
    fun createNewTimetableUsesIncomingSemesterWeeks() = runTest {
        val store = FakeStore()
        val sut = repo(FakeAdapter(listOf(c("高等数学"))), store)

        // 教务实际 20 周
        val id = sut.createNewSchedule(semesterWeeks = 20)
        assertEquals(888L, id)
        assertEquals(20, store.newScheduleWeeks, "不能写死 19 —— 会裁掉第 20 周的课")
    }

    /**
     * ## 真机复现的那个 bug（2026-12-19）
     *
     * 场景：用户已经导过一次（原课表 17 门全是教务的课），再选「导入到一张新课表」。
     *
     * 现象：新课表建出来了（`schedule 992`），但 `course where scheduleId=992` 是 **0 行**，
     * 界面报「已导入 0 门，17 门已存在已跳过」。
     *
     * 根因：`preview` 的判重是对**原课表**算的，17 条候选全被判成 `Existing`；
     * 而 `commit` 的增量分支过滤掉 `Existing`，于是新表什么都没写。
     * **新表是空的，对它的判重结论必然全是「新课」。**
     *
     * 修法：`targetScheduleId != null` 时一律按全量写，不看 preview 的分类。
     */
    @Test
    @DisplayName("新建课表：原课表已全部存在时，新表仍必须写入全部候选（真机 bug 回归）")
    fun createNewTimetableWritesAllEvenWhenOriginalHasThem() = runTest {
        // 原课表已有这两门（与候选同键）→ preview 会把它们判成 Existing
        val store = FakeStore(initial = listOf(local(id = 7L), local(id = 8L, name = "大学英语", day = 2)))
        val sut = repo(FakeAdapter(listOf(c("高等数学"), c("大学英语", day = 2))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        val p = (sut.preview(login.sessionId, "s1", 1L, 0) as
            EduImportRepository.PreviewResult.Ok).preview
        assertEquals(2, p.existing, "预演阶段两条都被判成已存在 —— 这正是 bug 的前提")

        val r = sut.commit(
            sessionId = login.sessionId,
            scheduleId = 1L,
            mode = EduImportMode.MERGE_REPLACE,
            nowMs = 0,
            targetScheduleId = 888L,
        ) as EduImportRepository.CommitResult.Ok

        assertEquals(
            2,
            r.written,
            "新表是空的，2 门都必须写进去。若照 preview 的 Existing 过滤，这里会是 0"
                + "（真机就是这样：新课表建出来了但一门课都没有）",
        )
        assertEquals(2, store.insertedRows.size)
        assertEquals(888L, r.scheduleId)
    }

    @Test
    @DisplayName("新建课表：不清空、不软删原课表（无论模式是什么）")
    fun createNewTimetableNeverTouchesOriginalCourses() = runTest {
        EduImportMode.entries.forEach { mode ->
            val store = FakeStore(initial = listOf(local(id = 7L)))
            val sut = repo(FakeAdapter(listOf(c("高等数学"))), store)
            val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
            sut.preview(login.sessionId, "s1", 1L, 0)
            sut.commit(login.sessionId, 1L, mode, 0, targetScheduleId = 888L)

            assertEquals(0, store.clearCount, "$mode + 新建课表：不许清空原课表")
            assertTrue(store.softDeletedIds.isEmpty(), "$mode + 新建课表：不许软删原课表的课")
        }
    }

    // ══ 判重差异计算（纯逻辑） ════════════════════════════════════

    @Test
    @DisplayName("diffOf：地点变了 → 返回待更新；地点教师都没变 → 返回 null")
    fun diffOfDetectsFieldChanges() {
        val base = EduImportDedup.LocalCourse(
            name = "高等数学",
            dayOfWeek = 1,
            startPeriod = 1,
            endPeriod = 2,
            weekBits = 0b11,
            courseId = 7L,
            location = "201",
            teacher = "张",
        )
        val moved = EduImportDedup.Incoming(
            name = "高等数学",
            dayOfWeek = 1,
            startPeriod = 1,
            endPeriod = 2,
            weekBits = 0b11,
            location = "305",
            teacher = "张",
        )
        val same = moved.copy(location = "201")

        assertNotNull(EduImportDedup.diffOf(base, moved), "换教室要算变化")
        assertNull(EduImportDedup.diffOf(base, same), "完全一样不该算变化")
        assertEquals(7L, EduImportDedup.diffOf(base, moved)?.localCourseId)
        assertEquals("305", EduImportDedup.diffOf(base, moved)?.location)
    }

    @Test
    @DisplayName("classifyDetailed：键命中且地点变了 → 状态仍是 Existing，但出现在 updates 里")
    fun classifyDetailedReportsUpdatesButKeepsExistingStatus() {
        // 状态保持 Existing 是刻意的：UI 上「已存在」才符合用户直觉，
        // 「已存在但地点要更新」这种细分不该漏到界面上让用户理解。
        val local = EduImportDedup.LocalCourse(
            name = "高等数学", dayOfWeek = 1, startPeriod = 1, endPeriod = 2,
            weekBits = 0b11, courseId = 7L, location = "201", teacher = "张",
        )
        val incoming = listOf(
            EduImportDedup.Incoming(
                name = "高等数学", dayOfWeek = 1, startPeriod = 1, endPeriod = 2,
                weekBits = 0b11, location = "305", teacher = "张",
            ),
        )
        val r = EduImportDedup.classifyDetailed(incoming, listOf(local))

        assertEquals(listOf(EduCandidateStatus.Existing), r.statuses)
        assertEquals(1, r.updates.size, "差异要单独报告，供 MERGE_REPLACE 使用")
        assertEquals(7L, r.updates.single().localCourseId)
    }

    // ══ localCourseCount：模式选择的显示判据 ══════════════════════

    /**
     * ## 真机 bug（2026-12-19）
     *
     * 库里明明有 22 门种子课，但因为教务这 17 门与它们**判重键一条都对不上**，
     * `existing == 0` → UI 据此判定「首次导入」→ 隐藏了整组「导入方式」选项。
     *
     * 用户看着一张有课的课表，却选不了「覆盖 / 新建 / 增量」。
     *
     * 判据必须是**本地课程数**，不是「这批候选命中几条」。
     */
    @Test
    @DisplayName("localCourseCount：本地有课但对不上判重键 → 仍报告有课（真机 bug 回归）")
    fun localCourseCountCountsLocalRowsNotMatches() = runTest {
        // 本地有一门完全不相干的课（种子数据的情形）
        val store = FakeStore(initial = listOf(local(id = 7L, name = "种子课程", day = 5)))
        val sut = repo(FakeAdapter(listOf(c("高等数学"))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        val p = (sut.preview(login.sessionId, "s1", 1L, 0) as
            EduImportRepository.PreviewResult.Ok).preview

        assertEquals(0, p.existing, "候选与本地对不上，判重命中数确实是 0")
        assertEquals(
            1,
            p.localCourseCount,
            "但本地确实有 1 门课 —— 模式选择必须出现。若用 existing 判，这里会错判成「首次导入」",
        )
    }

    @Test
    @DisplayName("localCourseCount：软删的课不算（用户删光了就该按首次导入处理）")
    fun localCourseCountIgnoresSoftDeleted() = runTest {
        val store = FakeStore(
            initial = listOf(
                local(id = 7L, name = "已删的课", day = 5).copy(deleted = true),
                local(id = 8L, name = "在用的课", day = 6),
            ),
        )
        val sut = repo(FakeAdapter(listOf(c("高等数学"))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        val p = (sut.preview(login.sessionId, "s1", 1L, 0) as
            EduImportRepository.PreviewResult.Ok).preview

        assertEquals(1, p.localCourseCount, "软删行不参与计数")
    }

    @Test
    @DisplayName("localCourseCount：空课表 → 0（首次导入，模式选择不该出现）")
    fun localCourseCountZeroOnEmptyTable() = runTest {
        val store = FakeStore()
        val sut = repo(FakeAdapter(listOf(c("高等数学"))), store)

        val login = sut.login("s", "u", "p", "x", 0) as EduImportRepository.LoginResult.Ok
        val p = (sut.preview(login.sessionId, "s1", 1L, 0) as
            EduImportRepository.PreviewResult.Ok).preview

        assertEquals(0, p.localCourseCount)
    }
}
