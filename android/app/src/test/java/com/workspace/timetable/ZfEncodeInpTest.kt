package com.workspace.timetable.system.edu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 正方登录凭据编码单测（D69）。
 *
 * 期望值取自**真实登录成功那一次**抓到的 POST 表单：
 * 账号 `2670700122` / 密码（略）拼出的 `encoded`
 * 形如 `MjY3MDcwMDEyMg==%%%TUJjcy4xNzgw`。
 *
 * 这里不写真实密码，用等长且能验证 BASE64 语义的替身串，
 * 但**第一段用真实学号的 BASE64**，因为它能钉死「学号这一段怎么编码」。
 */
class ZfEncodeInpTest {

    @Test
    @DisplayName("encodeInp 就是标准 BASE64（学号那一段实测值固定）")
    fun encodesStandardBase64() {
        // 实测：2670700122 → MjY3MDcwMDEyMg==
        assertEquals("MjY3MDcwMDEyMg==", ZfEncodeInp.encode("2670700122"))
    }

    @Test
    @DisplayName("encodeInp 按 UTF-8 编码后再 BASE64（中文不能按平台默认编码）")
    fun encodesUtf8() {
        // "中文" 的 UTF-8 字节是 E4 B8 AD E6 96 87
        assertEquals("5Lit5paH", ZfEncodeInp.encode("中文"))
    }

    @Test
    @DisplayName("encoded 字段 = encode(账号) + %%% + encode(密码)，分隔符不能变形")
    fun buildsEncodedField() {
        val field = ZfEncodeInp.encodedField("2670700122", "abc")
        val parts = field.split(ZfEncodeInp.SEPARATOR)
        assertEquals(2, parts.size, "必须恰好两段，实际 $field")
        assertEquals("MjY3MDcwMDEyMg==", parts[0])
        assertEquals("YWJj", parts[1])
        assertEquals("%%%", ZfEncodeInp.SEPARATOR)
    }

    @Test
    @DisplayName("空密码也不抛异常，仍拼成两段")
    fun handlesEmptyPassword() {
        val field = ZfEncodeInp.encodedField("1", "")
        assertEquals("MQ==%%%", field)
    }
}
