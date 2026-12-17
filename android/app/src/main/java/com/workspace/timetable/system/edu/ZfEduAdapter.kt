package com.workspace.timetable.system.edu

/**
 * 正方教务（ZFSoft）适配器（D70）。
 *
 * ## 站点信息（真实抓取确认，2026-12-17）
 *
 * | 项 | 值 |
 * |---|---|
 * | 登录页 | `/jsxsd/framework/xsrkxz.jsp`（标题「登录」） |
 * | 验证码 | `/jsxsd/verifycode.servlet`（80×40 JPEG，4 位字母数字） |
 * | 登录提交 | `POST /jsxsd/xk/LoginToXk` |
 * | 登录成功 | **HTTP 302** → `/jsxsd/framework/xsrkxz.jsp`（标题「入口选择」） |
 * | 学生首页 | `/jsxsd/framework/xsMain.jsp`（61128 字符，含「我的课表」菜单） |
 * | 课表页 | `/jsxsd/xskb/xskb_list.do`（46658 字符，`table#kbtable`） |
 *
 * ## 登录成功后**必须**做的两件事
 *
 * 1. **302 才算成功**。失败时正方返回 200 + 重新渲染登录页，且**不给错误文案**
 *    （页面里只有 `alt="加载失败"` 这种图片占位符），只能靠状态码区分。
 * 2. **立刻清掉密码**。本类不在任何字段里保存密码，`login()` 的参数用完即弃。
 */
class ZfEduAdapter(
    private val schoolKey: String,
    private val baseUrl: String,
) : EduAdapter {

    override val needCaptcha: Boolean = true

    private var http: EduHttpSession? = null

    /** 是否已完成登录（302 已拿到）。 */
    private var loggedIn = false

    // ── 步骤 1：取验证码 ─────────────────────────────────────────────

    override suspend fun fetchCaptcha(): ByteArray {
        val session = http ?: EduHttpSession(baseUrl).also { http = it }
        // 先取登录页建立 JSESSIONID，再取码 —— 顺序不能反：
        // 反了的话验证码会绑在一个还没有会话的请求上，登录时对不上
        session.getText(PATH_LOGIN_PAGE)
        return session.getBytes(PATH_CAPTCHA, referer = baseUrl + PATH_LOGIN_PAGE)
    }

    // ── 步骤 2：登录 ─────────────────────────────────────────────────

    override suspend fun login(account: String, password: String, captcha: String): EduFailure? {
        val session = http ?: return EduFailure.SchoolNotSupported

        val form = mapOf(
            "userAccount" to account,
            // ★ 正方前端在 submitForm1() 里**把这个字段清空**，
            //   真实凭据放 encoded。写成真密码就永远登不上（见 ZfEncodeInp 的 KDoc）
            "userPassword" to "",
            "RANDOMCODE" to captcha,
            "encoded" to ZfEncodeInp.encodedField(account, password),
        )

        session.postForm(PATH_LOGIN_SUBMIT, form, referer = baseUrl + PATH_LOGIN_PAGE)

        loggedIn = session.lastStatus == 302
        if (!loggedIn) {
            // 正方失败时不区分「账号错」与「验证码错」，统一给 AccountError 之外的可能性：
            // 若本次带了验证码还失败，优先判 CaptchaRequired（用户最容易做错的就是验证码）
            return if (session.getText(PATH_LOGIN_PAGE).contains("验证码", ignoreCase = false)) {
                EduFailure.CaptchaRequired
            } else {
                EduFailure.AccountError
            }
        }
        return null
    }

    // ── 步骤 3：拉学期 ───────────────────────────────────────────────

    override suspend fun semesters(): List<EduSemesterOption> {
        val session = http ?: return emptyList()
        val html = session.getText(PATH_KB_PAGE, referer = baseUrl + PATH_STUDENT_MAIN)
        return parseSemesters(html)
    }

    // ── 步骤 4：拉课表 ───────────────────────────────────────────────

    override suspend fun fetchCourses(
        semester: String,
        weekFilter: String,
    ): List<ZfKbParser.EduCourse> {
        val session = http ?: return emptyList()
        val referer = baseUrl + PATH_KB_PAGE

        // 课表页有三个下拉：zc(周次) / xnxq01id(学年学期) / kbjcmsid(节次模式)。
        // 只切学期时，用 GET 带查询串即可（正方三个下拉的 onchange 都是提交同一个 Form1，
        // 服务端接受 GET 与 POST 两种）。
        val query = buildString {
            append(PATH_KB_PAGE)
            if (weekFilter.isNotEmpty()) append("?zc=").append(weekFilter)
            if (weekFilter.isNotEmpty()) append("&xnxq01id=") else append("?xnxq01id=")
            append(weekFilterSemester(semester))
        }
        val html = session.getText(query, referer = referer)
        return ZfKbParser.parse(html)
    }

    private fun weekFilterSemester(s: String): String = s

    /** 是否已登录。 */
    override fun isLoggedIn(): Boolean = loggedIn

    /** 解析学期下拉。 */
    internal fun parseSemesters(html: String): List<EduSemesterOption> {
        val out = ArrayList<EduSemesterOption>()
        // 只取形如 2026-2027-1 的 option（周次那些 1..30 的 option 不属于学期）
        val re = Regex(
            "<option[^>]*value=\"(20\\d\\d-20\\d\\d-[12])\"[^>]*>([^<]*)</option>",
            RegexOption.IGNORE_CASE,
        )
        val selectedRe = Regex(
            "<option[^>]*value=\"(20\\d\\d-20\\d\\d-[12])\"[^>]*selected[^>]*>",
            RegexOption.IGNORE_CASE,
        )
        val selected = selectedRe.find(html)?.groupValues?.get(1)
        for (m in re.findAll(html)) {
            val value = m.groupValues[1]
            val label = m.groupValues[2].trim().ifEmpty { value }
            out += EduSemesterOption(
                value = value,
                label = label,
                isCurrent = value == selected,
            )
        }
        return out
    }

    companion object {
        const val PATH_LOGIN_PAGE = "/jsxsd/framework/xsrkxz.jsp"
        const val PATH_CAPTCHA = "/jsxsd/verifycode.servlet"
        const val PATH_LOGIN_SUBMIT = "/jsxsd/xk/LoginToXk"
        const val PATH_STUDENT_MAIN = "/jsxsd/framework/xsMain.jsp"
        const val PATH_KB_PAGE = "/jsxsd/xskb/xskb_list.do"

        /** 已知的正方站点。新增学校在这里加一行。 */
        val KNOWN_SCHOOLS: Map<String, String> = mapOf(
            "gzpyp" to "https://jiaowu.gzpyp.edu.cn",
        )
    }
}

/** 教务适配器接口。每所学校一个实现。 */
interface EduAdapter {
    /** 该校是否需要验证码（决定页面是否渲染验证码行）。 */
    val needCaptcha: Boolean

    suspend fun fetchCaptcha(): ByteArray

    /** @return null = 成功；非 null = 失败码（`52 §4.11` 六种之一） */
    suspend fun login(account: String, password: String, captcha: String): EduFailure?

    suspend fun semesters(): List<EduSemesterOption>

    suspend fun fetchCourses(
        semester: String,
        weekFilter: String = "",
    ): List<ZfKbParser.EduCourse>

    fun isLoggedIn(): Boolean
}
