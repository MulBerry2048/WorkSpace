package com.workspace.timetable.system.edu

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

/**
 * 正方教务的 HTTP 会话（D70）。
 *
 * ## 为什么自己实现 Cookie 而不是用 OkHttp
 *
 * 需求只有三件：表单 POST、Cookie 回传、超时。正方站点不压缩、不分块、不用 HTTP/2。
 * 为这三件事引一个几百 KB 的依赖不划算，而 `HttpURLConnection` 是 JDK 自带的。
 *
 * ## Cookie 只在内存、密码用完即弃
 *
 * `03 §1061` 要求「只存 Cookie 不存密码，会话只存内存，进程被杀全部丢失」。
 * 本类：
 * - Cookie 存在 [cookies]（一个 `HashMap` 字段），**不落盘、不进 SharedPreferences**
 * - 登录成功后**立刻把密码字段置空**，[login] 内部不留任何密码副本
 * - 没有任何 `toString` / 日志会打印 Cookie 值
 *
 * ## 超时（`52 §4.11`）
 *
 * 单次请求 15 秒。整体 45 秒由调用方（`EduImportRepository`）用协程 `withTimeout` 兜。
 */
internal class EduHttpSession(
    private val baseUrl: String,
    private val userAgent: String = DEFAULT_UA,
) {

    companion object {
        /** 单次请求超时（`52 §4.11`：15 秒）。 */
        const val TIMEOUT_MS = 15_000

        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
    }

    /** name → value。只存内存。 */
    private val cookies = HashMap<String, String>()

    /** 响应是否是 302（正方登录成功判据）。 */
    var lastStatus: Int = 0
        private set

    /** 上一次响应的 `Location` 头（判 302 后跳去哪）。 */
    var lastLocation: String? = null
        private set

    /**
     * GET，返回响应体字节 + 文本。
     *
     * 二进制（验证码图片）用 [getBytes]；HTML 用 [getText]。
     */
    suspend fun getBytes(path: String, referer: String? = null): ByteArray =
        withContext(Dispatchers.IO) { request(path, method = "GET", body = null, referer = referer) }

    /** GET 并解成 UTF-8 文本。 */
    suspend fun getText(path: String, referer: String? = null): String =
        String(getBytes(path, referer), Charsets.UTF_8)

    /**
     * 表单 POST。
     *
     * **不自动跟随重定向**：正方登录成功是 302，必须让调用方看到这个 302
     * 才能判成功（跟随之后拿到的 200 是主框架页，与「失败时重渲染登录页」的 200 难以区分）。
     */
    suspend fun postForm(
        path: String,
        form: Map<String, String>,
        referer: String? = null,
    ): String = withContext(Dispatchers.IO) {
        String(request(path, method = "POST", body = encodeForm(form), referer = referer), Charsets.UTF_8)
    }

    private fun encodeForm(form: Map<String, String>): ByteArray =
        form.entries.joinToString("&") { (k, v) ->
            URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
        }.toByteArray(Charsets.UTF_8)

    private fun request(
        path: String,
        method: String,
        body: ByteArray?,
        referer: String?,
    ): ByteArray {
        val url = if (path.startsWith("http")) path else baseUrl + path
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = false          // 见 postForm 的注释
            setRequestProperty("User-Agent", userAgent)
            if (referer != null) setRequestProperty("Referer", referer)
            if (cookies.isNotEmpty()) {
                setRequestProperty("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                setRequestProperty("Content-Length", body.size.toString())
            }
        }

        try {
            if (body != null) conn.outputStream.use { it.write(body) }

            lastStatus = conn.responseCode
            lastLocation = conn.getHeaderField("Location")

            // 收集 Set-Cookie（可能有多个）
            conn.headerFields["Set-Cookie"]?.forEach { absorbCookie(it) }

            val stream = if (lastStatus in 200..299) conn.inputStream else conn.errorStream
            val bytes = stream?.use { readAll(it) } ?: ByteArray(0)
            return bytes
        } finally {
            conn.disconnect()
        }
    }

    /**
     * 吸收一条 `Set-Cookie`。
     *
     * 只取 `name=value`，**忽略属性**（`Path` / `Domain` / `HttpOnly` / `SameSite`）。
     * 理由：正方全站同一个域、同一个 `Path=/jsxsd`，没有跨路径同名 Cookie，
     * 解析属性只会引入「Path 不匹配时该不该发」这类难以验证的分支。
     */
    private fun absorbCookie(raw: String) {
        val first = raw.substringBefore(';').trim()
        val eq = first.indexOf('=')
        if (eq <= 0) return
        val name = first.substring(0, eq).trim()
        val value = first.substring(eq + 1).trim()
        if (name.isEmpty()) return
        cookies[name] = value
    }

    private fun readAll(stream: java.io.InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** 当前持有的 Cookie 名（**只给测试与诊断用，不返回值**）。 */
    internal fun cookieNames(): Set<String> = cookies.keys.toSet()
}

/**
 * HTTPS 证书处理：**不做任何放宽**。
 *
 * 正方站点用的是正规 CA 证书。这里显式写出来是为了留一条痕迹：
 * 如果将来某校用自签证书，**不要**在这加 `TrustAllCerts` ——
 * 那等于把「教务密码」交给任何能做中间人的设备。
 * 正确做法是让学校换证书，或在设置里让用户显式导入该证书。
 */
internal fun HttpsURLConnection.applyDefaultTrust() {
    // 默认 SSLSocketFactory 即系统信任库，不覆盖。
}
