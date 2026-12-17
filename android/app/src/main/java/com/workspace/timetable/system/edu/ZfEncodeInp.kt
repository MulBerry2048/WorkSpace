package com.workspace.timetable.system.edu

import java.util.Base64

/**
 * 正方教务（ZFSoft）登录凭据编码 `encodeInp`（D69）。
 *
 * ## 这是什么、为什么必须有
 *
 * 正方登录页的 `submitForm1()` 里有这一段（抓自真实站点，`conwork.js` 是 packer 压缩的同一函数）：
 *
 * ```javascript
 * var account = encodeInp(xh);
 * var passwd  = encodeInp(pwd);
 * var encoded = account + "%%%" + passwd;
 * document.getElementById("encoded").value = encoded;
 * document.getElementById("userPassword").value = "";   // ← 密码字段被清空
 * return true;
 * ```
 *
 * 由此得到两个**必须照做**的事实，错一条就永远 login failed：
 *
 * 1. **`userPassword` 提交时必须为空字符串**。真实密码不放这个字段。
 * 2. 真实凭据放 `encoded`，格式是 `encodeInp(账号) + "%%%" + encodeInp(密码)`。
 *
 * `encodeInp` 本体（从 `conwork.js` 解包后确认）就是**标准 BASE64**，
 * 字符表 `A-Za-z0-9+/=`，末尾按需补 `=`。
 *
 * ## 实测
 *
 * 用错格式（直接把密码放 `userPassword`）时：服务端返回 **HTTP 200 + 重新渲染登录页**，
 * 不给任何错误文案 —— 这类失败最难查，因为「看起来登录页也对」。
 * 用本函数的格式时：**HTTP 302**，`Location` 指向 `framework/xsrkxz.jsp`（主框架）。
 *
 * 所以判成功的唯一可靠判据是**看 302 而非页面文案**。
 */
object ZfEncodeInp {

    /** 正方登录表单里 `encoded` 字段的两段分隔符。 */
    const val SEPARATOR = "%%%"

    /**
     * 等价于正方前端的 `encodeInp(input)`：UTF-8 字节 → 标准 BASE64。
     *
     * 用 `java.util.Base64` 而不是自己写位运算：正方那个函数就是教科书式 BASE64，
     * 自己重写只会引入「填充位算错」这类只在特定长度才暴露的 bug。
     */
    fun encode(input: String): String =
        Base64.getEncoder().encodeToString(input.toByteArray(Charsets.UTF_8))

    /**
     * 拼出 `encoded` 字段：`encodeInp(账号) + "%%%" + encodeInp(密码)`。
     *
     * 注意**不要在中间加空格**：正方前端是直接字符串拼接。
     */
    fun encodedField(account: String, password: String): String =
        encode(account) + SEPARATOR + encode(password)
}
