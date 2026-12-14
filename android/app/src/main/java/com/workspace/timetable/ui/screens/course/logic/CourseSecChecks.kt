package com.workspace.timetable.ui.screens.course.logic

import com.workspace.timetable.ui.screens.course.model.BG_COLORS
import com.workspace.timetable.ui.screens.course.model.COLOR_BLUE
import com.workspace.timetable.ui.screens.course.model.COLOR_SLATE
import com.workspace.timetable.ui.screens.course.model.COURSE_COLORS
import com.workspace.timetable.ui.screens.course.model.CourseRow
import com.workspace.timetable.ui.screens.course.model.EduSchoolRow
import com.workspace.timetable.ui.screens.course.model.HolidayRow
import com.workspace.timetable.ui.screens.course.model.normalizeCourseColor
import com.workspace.timetable.ui.screens.course.state.CourseColorState
import com.workspace.timetable.ui.screens.course.state.CourseEditState
import com.workspace.timetable.ui.screens.course.state.CourseInfoState
import com.workspace.timetable.ui.screens.course.state.CourseRemindState
import com.workspace.timetable.ui.screens.course.state.CourseWhenState

/**
 * 课表簇二级页的**可执行断言**（不依赖 JUnit —— 本工程按任务书要求禁跑单元测试）。
 *
 * 两条用途：
 *  1. **编译期闸门**：断言里引用的 API 必须存在且签名正确，否则 `compileDebugKotlin` 直接失败。
 *     实现前本文件必然编不过，这就是「先写会失败的断言」。
 *  2. **运行期闸门**：debug 构建首次组合时调用 [requireAll]，任一断言不成立即抛异常，
 *     把「按文档该成立却没成立」的分支在装机时暴露，而不是静默通过。
 */
object CourseSecChecks {

    private val failures = mutableListOf<String>()

    private fun expect(name: String, cond: () -> Boolean) {
        if (!cond()) failures += name
    }

    /** 跑全部断言，返回失败清单；空表示全绿。 */
    fun runAll(): List<String> {
        failures.clear()

        // ── 周次位掩码：唯一真相是集合，不认「起周~止周 + 全/单/双」三态（13 §9 第 5 条）──
        expect("weekBits 空集摘要为未选择周次") { WeekBits.summary(0L) == "未选择周次" }
        expect("weekBits 第 1-3,5 周压缩") {
            WeekBits.summary(WeekBits.of(listOf(1, 2, 3, 5))) == "第 1-3,5 周"
        }
        expect("weekBits 单周不写区间") { WeekBits.summary(WeekBits.of(listOf(7))) == "第 7 周" }
        expect("weekBits 全选 1..19 压缩为 1-19") {
            WeekBits.summary(WeekBits.of((1..19).toList())) == "第 1-19 周"
        }
        expect("weekBits 连续两段压缩") {
            WeekBits.summary(WeekBits.of(listOf(1, 2, 5, 6, 7, 9))) == "第 1-2,5-7,9 周"
        }
        expect("weekBits 越界周序号被丢弃") { WeekBits.of(listOf(0, 31, 32)) == 0L }
        expect("weekBits 翻转可往返") { WeekBits.toggle(WeekBits.toggle(0L, 5), 5) == 0L }
        expect("weekBits 交集判定为真") {
            WeekBits.intersects(WeekBits.of(listOf(1, 3)), WeekBits.of(listOf(3, 5)))
        }
        expect("weekBits 无交集判定为假") {
            !WeekBits.intersects(WeekBits.of(listOf(1)), WeekBits.of(listOf(2)))
        }
        expect("weekBits 按学期周数裁剪掉高位周") {
            WeekBits.truncate(WeekBits.of(listOf(9, 10, 11)), 10) == WeekBits.of(listOf(9, 10))
        }
        expect("weekBits 清空") { WeekBits.clear() == 0L }
        expect("weekBits 转周号列表") {
            WeekBits.toList(WeekBits.of(listOf(2, 4))) == listOf(2, 4)
        }

        // ── 颜色池：课程七色不含灰；灰归一化到七色之一（13 §9 第 11 条）──
        expect("课程配色恰为七色") { COURSE_COLORS.size == 7 }
        expect("课程配色不含灰") { COLOR_SLATE !in COURSE_COLORS }
        expect("灰归一化为七色之一") { normalizeCourseColor(COLOR_SLATE) in COURSE_COLORS }
        expect("非法色归一化为蓝") { normalizeCourseColor("nope") == COLOR_BLUE }
        expect("页面底色八色含灰") { BG_COLORS.size == 8 }
        expect("页面底色含灰") { COLOR_SLATE in BG_COLORS }

        // ── 节次时间：解析、格式化、固定时长重算、冲突判定（15 §9 第 3、4、15 条）──
        expect("HH:mm 解析") { PeriodMath.parseMinutes("08:05") == 8 * 60 + 5 }
        expect("HH:mm 非法解析为 null") { PeriodMath.parseMinutes("8:5") == null }
        expect("HH:mm 越界解析为 null") { PeriodMath.parseMinutes("24:00") == null }
        expect("格式化补零") { PeriodMath.formatMinutes(8 * 60 + 5) == "08:05" }
        expect("固定时长逐节重算步长为时长+课间") {
            val rows = PeriodMath.rebuildFixed(
                firstStartMin = 8 * 60,
                durationMin = 45,
                breakMin = 10,
                count = 3,
            )
            rows.size == 3 &&
                rows[0].start == "08:00" && rows[0].end == "08:45" &&
                rows[1].start == "08:55" && rows[1].end == "09:40" &&
                rows[2].start == "09:50" && rows[2].end == "10:35"
        }
        expect("固定时长重算按 count 决定行数") {
            PeriodMath.rebuildFixed(8 * 60, 45, 10, 8).size == 8
        }
        expect("首尾相接不算冲突") {
            PeriodMath.conflictIndices(
                listOf(PeriodMath.Slot("08:00", "08:45"), PeriodMath.Slot("08:45", "09:30")),
            ).isEmpty()
        }
        expect("重叠算冲突且定位到后一行") {
            PeriodMath.conflictIndices(
                listOf(PeriodMath.Slot("08:00", "08:50"), PeriodMath.Slot("08:45", "09:30")),
            ) == listOf(1)
        }
        expect("结束不晚于开始算冲突") {
            PeriodMath.conflictIndices(listOf(PeriodMath.Slot("09:00", "09:00"))).contains(0)
        }
        expect("时刻解析失败算冲突") {
            PeriodMath.conflictIndices(listOf(PeriodMath.Slot("bad", "09:00"))).contains(0)
        }
        expect("跨天溢出（23:59 之后）算冲突") {
            PeriodMath.conflictIndices(listOf(PeriodMath.Slot("23:30", "23:59"))).isEmpty()
        }
        expect("末节结束时间格式化不越界") {
            PeriodMath.formatMinutes(23 * 60 + 59) == "23:59"
        }
        expect("吸底文案：有节次") {
            PeriodMath.footerText(listOf(PeriodMath.Slot("08:00", "08:45"))) == "共 1 节，最后一节 08:45 结束"
        }
        expect("吸底文案：0 节") { PeriodMath.footerText(emptyList()) == "共 0 节" }

        // ── 冲突检测：同天 + 节次相交 + 周次相交（13 §5.9 第 5 步）──
        expect("相邻节次不算冲突") {
            val a = course(id = 1, day = 1, start = 1, end = 2, weeks = listOf(1, 2, 3))
            val b = course(id = 2, day = 1, start = 3, end = 4, weeks = listOf(1, 2, 3))
            ConflictFinder.find(a, listOf(a, b), excludeIds = setOf(a.id)) == null
        }
        expect("节次相交且周次相交算冲突") {
            val a = course(id = 1, day = 1, start = 1, end = 3, weeks = listOf(1, 2, 3))
            val b = course(id = 2, day = 1, start = 2, end = 4, weeks = listOf(2, 3, 4))
            ConflictFinder.find(a, listOf(a, b), excludeIds = setOf(a.id))?.id == 2L
        }
        expect("周次不重叠不算冲突") {
            val a = course(id = 1, day = 1, start = 1, end = 3, weeks = listOf(1))
            val b = course(id = 2, day = 1, start = 2, end = 4, weeks = listOf(3))
            ConflictFinder.find(a, listOf(a, b), excludeIds = setOf(a.id)) == null
        }
        expect("不同天不算冲突") {
            val a = course(id = 1, day = 1, start = 1, end = 3, weeks = listOf(1))
            val b = course(id = 2, day = 2, start = 1, end = 3, weeks = listOf(1))
            ConflictFinder.find(a, listOf(a, b), excludeIds = setOf(a.id)) == null
        }
        expect("多门冲突只报 id 最小那门") {
            val a = course(id = 1, day = 1, start = 1, end = 3, weeks = listOf(1))
            val b = course(id = 9, day = 1, start = 2, end = 3, weeks = listOf(1))
            val c = course(id = 5, day = 1, start = 2, end = 3, weeks = listOf(1))
            ConflictFinder.find(a, listOf(a, b, c), excludeIds = setOf(a.id))?.id == 5L
        }
        expect("软删课程不参与冲突") {
            val a = course(id = 1, day = 1, start = 1, end = 3, weeks = listOf(1))
            val b = course(id = 2, day = 1, start = 2, end = 3, weeks = listOf(1)).copy(deletedAt = 1L)
            ConflictFinder.find(a, listOf(a, b), excludeIds = setOf(a.id)) == null
        }
        expect("同组兄弟行全部排除") {
            val a = course(id = 1, day = 1, start = 1, end = 3, weeks = listOf(1))
            val b = a.copy(id = 2, dayOfWeek = 3)
            ConflictFinder.find(a, listOf(a, b), excludeIds = setOf(1L, 2L)) == null
        }

        // ── 作用范围：新建/复制恒 allWeeks，编辑取路由 scope（13 §1.2）──
        expect("scope 空串按 allWeeks") { Scope.resolve("", isEdit = true) == Scope.ALL_WEEKS }
        expect("scope thisWeek 在编辑态生效") { Scope.resolve("thisWeek", isEdit = true) == Scope.THIS_WEEK }
        expect("新建态忽略 scope 强制 allWeeks") { Scope.resolve("thisWeek", isEdit = false) == Scope.ALL_WEEKS }
        expect("scope 非法值落 allWeeks") { Scope.resolve("bogus", isEdit = true) == Scope.ALL_WEEKS }
        expect("scope 大小写严格匹配") { Scope.resolve("THISWEEK", isEdit = true) == Scope.ALL_WEEKS }

        // ── 编辑态判定：courseId>0 或 mode==edit（13 §1.1）──
        expect("courseId>0 即编辑态") { EditMode.isEdit(courseId = 5, mode = "create") }
        expect("mode=edit 即编辑态") { EditMode.isEdit(courseId = 0, mode = "edit") }
        expect("默认参数为新建态") { !EditMode.isEdit(courseId = 0, mode = "create") }
        expect("mode 非法值按 create") { !EditMode.isEdit(courseId = 0, mode = "EDIT") }
        expect("复制态只在非编辑态成立") {
            EditMode.isCopy(isEdit = false, sourceCourseId = 7) &&
                !EditMode.isCopy(isEdit = true, sourceCourseId = 7)
        }

        // ── 「本周」取值：路由优先，否则课表当前周（13 §9 第 2 条）──
        expect("weekOfContext 优先") { WeekContext.resolve(routeWeek = 5, currentWeek = 2) == 5 }
        expect("weekOfContext 为 0 取当前周") { WeekContext.resolve(routeWeek = 0, currentWeek = 2) == 2 }
        expect("weekOfContext 负数按 0 处理") { WeekContext.resolve(routeWeek = -3, currentWeek = 4) == 4 }
        expect("当前周也非法时回落 1") { WeekContext.resolve(routeWeek = 0, currentWeek = 0) == 1 }

        // ── 字符串截断（13 §3）──
        expect("课程名截断 16") {
            TextLimits.truncate("一二三四五六七八九十一二三四五六七八", CourseSecDefaults.COURSE_NAME_MAX).length == 16
        }
        expect("备注截断 200") {
            TextLimits.truncate("字".repeat(260), CourseSecDefaults.COURSE_NOTE_MAX).length == 200
        }
        expect("未超长原样返回") { TextLimits.truncate("abc", 5) == "abc" }

        // ── 课表设置：节次数与学期周数收敛（14 §7）──
        expect("节次数收敛 1..20") {
            SettingsBounds.periodCount(0) == 1 && SettingsBounds.periodCount(99) == 20
        }
        expect("学期周数收敛 1..30") {
            SettingsBounds.semesterWeeks(0) == 1 && SettingsBounds.semesterWeeks(31) == 30
        }
        expect("当前周收敛到学期周数内") {
            SettingsBounds.currentWeek(25, semesterWeeks = 19) == 19 &&
                SettingsBounds.currentWeek(0, semesterWeeks = 19) == 1
        }
        expect("不透明度向下取 5 的倍数后收敛") {
            SettingsBounds.opacity(93) == 90 && SettingsBounds.opacity(39) == 40 && SettingsBounds.opacity(101) == 100
        }
        expect("切周方式未知值收敛 seamless") { SettingsBounds.weekSwitchMode("bogus") == "seamless" }
        expect("横竖手势未知值收敛 separate") { SettingsBounds.gestureAxes("bogus") == "separate" }
        expect("文字颜色收敛 0..2（自定义档不写入）") {
            SettingsBounds.textColorOption(3) == 2 && SettingsBounds.textColorOption(-1) == 0
        }
        expect("网格高度收敛 40..80") {
            SettingsBounds.gridHeight(20) == 40 && SettingsBounds.gridHeight(100) == 80
        }
        expect("格子圆角收敛 0..16") {
            SettingsBounds.gridRadius(-1) == 0 && SettingsBounds.gridRadius(20) == 16
        }
        expect("文字大小收敛 11..16") {
            SettingsBounds.gridTextSize(5) == 11 && SettingsBounds.gridTextSize(20) == 16
        }

        // ── 减节数保护：只数未删除且结束节超出的课程（14 §3.1 第 6 项 / §9 第 10 条）──
        expect("减节数受影响的课被正确统计") {
            val courses = listOf(
                course(id = 1, day = 1, start = 1, end = 12, weeks = listOf(1)),
                course(id = 2, day = 1, start = 2, end = 8, weeks = listOf(1)),
                course(id = 3, day = 1, start = 11, end = 14, weeks = listOf(1)).copy(deletedAt = 1L),
            )
            val impact = ReducePeriods.inspect(courses, newPeriodCount = 10)
            impact.count == 1 && impact.minStart == 1 && impact.maxEnd == 12 && impact.hasImpact
        }
        expect("减节数无超出时不弹确认") {
            val courses = listOf(course(id = 1, day = 1, start = 1, end = 8, weeks = listOf(1)))
            !ReducePeriods.inspect(courses, newPeriodCount = 10).hasImpact
        }
        expect("减节数确认文案含门数与区间") {
            val courses = listOf(
                course(id = 1, day = 1, start = 3, end = 12, weeks = listOf(1)),
                course(id = 2, day = 1, start = 4, end = 15, weeks = listOf(1)),
            )
            ReducePeriods.confirmText(ReducePeriods.inspect(courses, 10)) ==
                "有 2 门课程在第 3~15 节，减少节数后它们将不可见，仍要减少？"
        }
        expect("减节数确认文案起止相同时写单节") {
            val courses = listOf(course(id = 1, day = 1, start = 12, end = 12, weeks = listOf(1)))
            ReducePeriods.confirmText(ReducePeriods.inspect(courses, 10)) ==
                "有 1 门课程在第 12 节，减少节数后它们将不可见，仍要减少？"
        }

        // ── 时间表列表：节次行数为 0 时按 1 节课显示（15 §7）──
        expect("节次行为 0 显示 1 节课") { TimetableText.periodCountText(0) == "1 节课" }
        expect("节次数正常显示") { TimetableText.periodCountText(8) == "8 节课" }
        expect("删除确认正文按引用数分支（无引用）") {
            TimetableText.deleteBody(name = "默认时间表", refCount = 0) == "删除后不可恢复。"
        }
        expect("删除确认正文按引用数分支（有引用）") {
            TimetableText.deleteBody(name = "冬季作息", refCount = 2) ==
                "「冬季作息」正被 2 张课表使用，删除后这些课表将改用默认时间表。"
        }
        expect("复制名称首次为原名+副本") {
            TimetableText.copyName("默认时间表", emptySet()) == "默认时间表 副本"
        }
        expect("复制名称重名时递增") {
            TimetableText.copyName("默认时间表", setOf("默认时间表 副本")) == "默认时间表 副本 2"
        }
        expect("在用标记文案两态") {
            TimetableText.usingText(true) == "当前课表在用" && TimetableText.usingText(false) == "未被使用"
        }

        // ── 节假日：年份分组、上限（16 §1.2 / §1.2 上限）──
        expect("节假日年份取日期前四位") { HolidayRow(date = "2027-01-01").year == 2027 }
        expect("节假日日期非法时年份为 0 不崩") { HolidayRow(date = "bad").year == 0 }
        expect("节假日上限 30") { CourseSecDefaults.HOLIDAY_MAX == 30 }
        expect("节假日年份标题带计数") { HolidayText.yearTitle(2026, 3) == "2026 年 （3）" }
        expect("节假日日期段月份不补零、日补零") { HolidayText.dateParts("2026-10-01") == ("10 月" to "01") }
        expect("节假日名称标题月份不补零、日补零") { HolidayText.nameTitle("2026-10-01") == "10 月 01 日" }
        expect("节假日页尾说明") { HolidayText.footer(3) == "共 3 天，课表中这些日期将置灰不上课" }
        expect("节假日名称缺失兜底") { HolidayText.nameOrFallback("") == "名称缺失" }

        // ── 课程清单：分组与副行（16 §6.1）──
        expect("课程清单组标题带计数") { CourseListText.groupTitle(1, 3) == "周一 （3）" }
        expect("课程清单副行单节不带区间") {
            CourseListText.subtitle(start = 3, end = 3, location = "教三 401", teacher = "王老师") ==
                "第 3 节 · 教三 401 · 王老师"
        }
        expect("课程清单副行跨节带区间") {
            CourseListText.subtitle(start = 3, end = 4, location = "", teacher = "") == "第 3-4 节"
        }
        expect("课程清单副行缺项去掉分隔符") {
            CourseListText.subtitle(start = 3, end = 4, location = "教三 401", teacher = "") == "第 3-4 节 · 教三 401"
        }
        expect("课程清单副行无节次时不显示") {
            CourseListText.subtitle(start = 0, end = 0, location = "教三", teacher = "") == ""
        }
        expect("课程清单页尾统计（无筛选）") {
            CourseListText.footer(total = 12, hits = 12, days = 5, filtered = false) == "共 12 门课程，分布在 5 天"
        }
        expect("课程清单页尾统计（有筛选）") {
            CourseListText.footer(total = 12, hits = 3, days = 2, filtered = true) == "命中 3 门 / 共 12 门，分布在 2 天"
        }
        expect("weekDay 0 表示不筛，7 表示周日") {
            CourseListText.weekLabel(0) == "全部星期" && CourseListText.weekLabel(7) == "周日"
        }

        // ── 导入：CSV 列数 7、色轮转、失败清单折叠阈值（17）──
        expect("CSV 七列") { CourseSecDefaults.CSV_COLUMN_COUNT == 7 }
        expect("导入色按顺序轮转") {
            ImportColors.at(0) == "blue" && ImportColors.at(7) == "blue" && ImportColors.at(6) == "pink"
        }
        expect("失败清单默认 5 条") { CourseSecDefaults.FAIL_LIST_PREVIEW == 5 }
        expect("导入色永远在七色内") {
            (0..20).all { ImportColors.at(it) in COURSE_COLORS }
        }

        // ── 学校分组：首字母大写，取不到归 #（17 §5.5）──
        expect("学校分组字母取自拼音首字母") {
            EduSchoolRow(name = "广东大学", pinyin = "guangdong").groupLetter == "G"
        }
        expect("学校分组字母取不到时归 #") { EduSchoolRow(name = "123", pinyin = "").groupLetter == "#" }
        expect("学校 pinyin 为空时回落校名排序") {
            EduSchoolRow(name = "北京大学", pinyin = "").sortKey == "北京大学"
        }

        // ── D1 课程编辑页状态（13 §2.2/§4.3/§4.6/§9）──
        expect("新建态标题为添加课程") {
            CourseEditState(loading = false).title == "添加课程"
        }
        expect("编辑态标题为编辑课程") {
            CourseEditState(loading = false, isEdit = true).title == "编辑课程"
        }
        expect("复制态标题为复制课程") {
            CourseEditState(loading = false, isCopy = true).title == "复制课程"
        }
        expect("课程名为空时不可保存且出红字") {
            val s = CourseEditState(loading = false)
            !s.canSave && s.info.nameError && s.info.nameErrorText == "请填写课程名"
        }
        expect("纯空格课程名视为空") {
            CourseEditState(loading = false, info = CourseInfoState(name = "   ")).info.nameError
        }
        expect("周次为空时不可保存且出红字") {
            val s = CourseEditState(
                loading = false,
                info = CourseInfoState(name = "高数"),
                whenState = CourseWhenState(weekBits = 0L, days = setOf(1)),
            )
            !s.canSave && s.whenState.weeksError && s.whenState.weeksErrorText == "请至少选择一周"
        }
        expect("周次摘要为未选择周次") {
            CourseWhenState(weekBits = 0L).weeksSummary == "未选择周次"
        }
        expect("节次跨节文案无空格") {
            CourseWhenState(startPeriod = 3, endPeriod = 4).periodLabel == "第3节~第4节"
        }
        expect("节次单节文案") {
            CourseWhenState(startPeriod = 3, endPeriod = 3).periodLabel == "第3节"
        }
        expect("共几节换算") {
            CourseWhenState(startPeriod = 3, endPeriod = 5).span == 3
        }
        expect("结束节早于起始节报错") {
            CourseWhenState(startPeriod = 5, endPeriod = 3).periodErrorText == "结束节不能早于起始节"
        }
        expect("超出当日节次范围报错") {
            CourseWhenState(startPeriod = 1, endPeriod = 15, periodCount = 13).periodErrorText == "超出当日节次范围"
        }
        expect("加载中不可保存") { !CourseEditState(loading = true).canSave }
        expect("保存中不可保存（防重入）") {
            val s = CourseEditState(
                loading = false,
                info = CourseInfoState(name = "高数"),
                whenState = CourseWhenState(weekBits = WeekBits.of(listOf(1)), days = setOf(1)),
                saving = true,
            )
            !s.canSave
        }
        expect("条件齐备可保存") {
            CourseEditState(
                loading = false,
                info = CourseInfoState(name = "高数"),
                whenState = CourseWhenState(weekBits = WeekBits.of(listOf(1)), days = setOf(1)),
            ).canSave
        }
        expect("有条次时间表时副行显示时刻") {
            CourseEditState(loading = false, periodTimeText = "08:00 – 08:45").periodTimeHint == "08:00 – 08:45"
        }
        expect("无节次时间表时副行提示可补设置") {
            CourseEditState(loading = false, periodTimeText = null).periodTimeHint == "未设置上课时间"
        }
        expect("随机档判定") {
            CourseColorState(colorKey = null).isRandom && !CourseColorState(colorKey = "blue").isRandom
        }
        expect("提醒默认提前 10 分钟") {
            CourseRemindState().aheadIndex == 3 && CourseRemindState().aheadLabel == "提前 10 分钟"
        }
        expect("不提醒时后三行置灰判定") { CourseRemindState(aheadIndex = 0).notRemind }
        expect("不提醒落库为 NONE/0") {
            val r = CourseRemindState(aheadIndex = 0)
            r.remindMode == com.workspace.timetable.ui.screens.course.model.REMIND_NONE && r.remindAheadMin == 0
        }
        expect("准时落库为 AT_START/0") {
            val r = CourseRemindState(aheadIndex = 1)
            r.remindMode == com.workspace.timetable.ui.screens.course.model.REMIND_AT_START && r.remindAheadMin == 0
        }
        expect("提前 1 天落库 1440 分钟") {
            val r = CourseRemindState(aheadIndex = 7)
            r.remindMode == com.workspace.timetable.ui.screens.course.model.REMIND_AHEAD && r.remindAheadMin == 1440
        }
        expect("双渠道全关且非不提醒时出黄字") {
            CourseRemindState(aheadIndex = 5, vibrate = false, ring = false).bothOffWarning
        }
        expect("不提醒时不出黄字") {
            !CourseRemindState(aheadIndex = 0, vibrate = false, ring = false).bothOffWarning
        }
        expect("震动副说明随开始后三档联动") {
            CourseRemindState(aheadIndex = 3, afterStart = 1).vibrateDesc == "提醒时让手机震动（开始后持续震动）" &&
                CourseRemindState(aheadIndex = 3, afterStart = 2).vibrateDesc == "提醒时让手机震动" &&
                CourseRemindState(aheadIndex = 3, afterStart = 0).vibrateDesc == "提醒时让手机震动（开始后不提醒）"
        }
        expect("闹铃副说明随开始后三档联动") {
            CourseRemindState(aheadIndex = 3, afterStart = 2).ringDesc == "提醒时响铃" &&
                CourseRemindState(aheadIndex = 3, afterStart = 1).ringDesc == "提醒时响铃（开始后不再响铃）"
        }
        expect("不提醒时震动副说明为课程开始后不提醒") {
            CourseRemindState(aheadIndex = 0).vibrateDesc == "提醒时让手机震动（课程开始后不提醒）"
        }

        return failures.toList()
    }

    /** 断言全绿则静默返回，否则抛异常把失败项全部打出来。 */
    fun requireAll() {
        val failed = runAll()
        check(failed.isEmpty()) {
            "课表簇页面断言失败 ${failed.size} 项：\n" + failed.joinToString("\n") { " - $it" }
        }
    }

    private fun course(
        id: Long,
        day: Int,
        start: Int,
        end: Int,
        weeks: List<Int>,
    ): CourseRow = CourseRow(
        id = id,
        scheduleId = 1L,
        name = "课$id",
        dayOfWeek = day,
        startPeriod = start,
        endPeriod = end,
        weekBits = WeekBits.of(weeks),
    )
}
