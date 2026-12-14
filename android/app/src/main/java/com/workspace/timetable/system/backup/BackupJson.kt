package com.workspace.timetable.system.backup

/**
 * 备份容器的 JSON 编解码（51 §4.1「序列化器行为」四条逐条落地）。
 *
 * ============================================================================
 * 为什么不直接用 kotlinx.serialization 的实体序列化
 * ============================================================================
 * 51 §4.1 对输出形状有六条硬约束，与「把 Entity 直接序列化」不兼容：
 *
 * | 约束 | 直接序列化 Entity 的问题 |
 * |---|---|
 * | 无缩进、无换行美化 | `Json.encodeToString` 默认就是紧凑的，这条能对上 |
 * | **不输出 `null` 字段** | 默认会输出 `"location": null`，必须配 `explicitNulls = false` |
 * | 跳过未知键 | 需要 `ignoreUnknownKeys = true` |
 * | 输入值越界回落默认值 | 需要逐字段 `?.coerceIn(...)`，序列化器不做 |
 * | 键名固定为 camelCase 的 13 个归组键 | 与 Entity 的 14 个表名不是一一对应（`course_exception`→`courseExceptions`） |
 * | `afterStartPolicy` 空串要按 `noRingAfterStart` 回退 | 属跨字段业务回退，序列化器不管 |
 *
 * 因此这里写一个**最小的专用编解码器**：只处理对象、数组、字符串、整数、布尔、null 六种形态。
 * 它不引入任何第三方依赖，也不碰 `data/` 之外的包。
 *
 * 三条实现约束：
 *  1. 输出：**紧凑**（无空格无换行）、**不输出 null**、非 ASCII 直接写 UTF-8（不 `\uXXXX`）
 *  2. 输入：**跳过未知键**、缺失键取默认值、类型不符当缺失
 *  3. 只做容器层：`meta.json` 的读写在本文件；四个分项的逐字段编解码在 [BackupPayload]
 */
object BackupJson {

    // ──────────────────────────────────────────────────────────── meta.json

    /** 序列化 `meta.json`（51 §4.1 的 7 个字段）。 */
    fun encodeMeta(meta: BackupMeta): String {
        val sb = StringBuilder(512)
        sb.append('{')
        var first = true
        fun key(name: String) {
            if (!first) sb.append(',')
            first = false
            sb.append('"').append(name).append("\":")
        }
        key("formatVersion"); sb.append(meta.formatVersion)
        key("schemaVersion"); sb.append(meta.schemaVersion)
        key("appVersion"); writeString(sb, meta.appVersion)
        key("createdAt"); sb.append(meta.createdAt)

        // files：文件清单，每条三个字段
        key("files")
        sb.append('[')
        meta.files.forEachIndexed { index, info ->
            if (index > 0) sb.append(',')
            sb.append('{')
            sb.append("\"name\":")
            writeString(sb, info.name)
            sb.append(",\"bytes\":").append(info.bytes)
            sb.append(",\"sha256\":")
            writeString(sb, info.sha256)
            sb.append('}')
        }
        sb.append(']')

        // itemCounts：九个计数位，**未包含的写 null 吗？不——不写该键**
        // 但 51 §4.5 要求「未包含用空而非 0」，而 JSON 里「空」就是 null 或缺键。
        // 这里选择**缺键**，因为它同时满足「不输出 null 字段」这条硬约束。
        key("itemCounts")
        sb.append('{')
        var countFirst = true
        fun count(name: String, value: Int?) {
            if (value == null) return // 未包含 → 不写该键
            if (!countFirst) sb.append(',')
            countFirst = false
            sb.append('"').append(name).append("\":").append(value)
        }
        count("settings", meta.itemCounts.settings)
        count("timetables", meta.itemCounts.timetables)
        count("schedules", meta.itemCounts.schedules)
        count("courses", meta.itemCounts.courses)
        count("plans", meta.itemCounts.plans)
        count("planInstances", meta.itemCounts.planInstances)
        count("projects", meta.itemCounts.projects)
        count("todos", meta.itemCounts.todos)
        count("deliverables", meta.itemCounts.deliverables)
        sb.append('}')

        key("checksum"); writeString(sb, meta.checksum)
        sb.append('}')
        return sb.toString()
    }

    /**
     * 解析 `meta.json`。
     *
     * 缺失字段取默认值、类型不符当缺失（51 §4.1：输入值越界时回落到默认值）。
     * 解析失败抛异常，由 [BackupZip.verify] 第 3 步转成 `meta.json 解析失败`。
     */
    fun decodeMeta(text: String): BackupMeta {
        val root = JsonReader(text).readRootObject()

        val formatVersion = root.intOf("formatVersion") ?: BackupMeta.FORMAT_VERSION
        val schemaVersion = root.intOf("schemaVersion") ?: BackupMeta.SCHEMA_VERSION
        val appVersion = root.stringOf("appVersion") ?: ""
        val createdAt = root.longOf("createdAt") ?: 0L
        val checksum = root.stringOf("checksum") ?: ""

        val files = root.arrayOf("files").mapNotNull { element ->
            val obj = element as? Map<*, *> ?: return@mapNotNull null
            val name = obj.stringOf("name") ?: return@mapNotNull null
            BackupFileInfo(
                name = name,
                bytes = obj.longOf("bytes") ?: 0L,
                sha256 = obj.stringOf("sha256") ?: "",
            )
        }

        val countsObj = root["itemCounts"] as? Map<*, *>
        val counts = BackupItemCounts(
            settings = countsObj?.intOf("settings"),
            timetables = countsObj?.intOf("timetables"),
            schedules = countsObj?.intOf("schedules"),
            courses = countsObj?.intOf("courses"),
            plans = countsObj?.intOf("plans"),
            planInstances = countsObj?.intOf("planInstances"),
            projects = countsObj?.intOf("projects"),
            todos = countsObj?.intOf("todos"),
            deliverables = countsObj?.intOf("deliverables"),
        )

        return BackupMeta(
            formatVersion = formatVersion,
            schemaVersion = schemaVersion,
            appVersion = appVersion,
            createdAt = createdAt,
            files = files,
            itemCounts = counts,
            checksum = checksum,
        )
    }

    // ──────────────────────────────────────────────────────── 通用写入原语

    /**
     * 写一个字符串值：含 `"` 或 `\` 或控制字符时转义，其余**原样写 UTF-8**。
     *
     * 51 §4.1：「JSON 内非 ASCII 字符按 UTF-8 直接写出（不做 `\uXXXX` 转义）」，
     * 所以中文不转义。
     */
    fun writeString(sb: StringBuilder, value: String) {
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (ch < ' ') {
                    sb.append("\\u")
                    val code = ch.code
                    sb.append(HEX[(code ushr 12) and 0xF])
                    sb.append(HEX[(code ushr 8) and 0xF])
                    sb.append(HEX[(code ushr 4) and 0xF])
                    sb.append(HEX[code and 0xF])
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }

    /** 写一个可选字符串：null 时**整条键不写**（51 §4.1「不输出 null 字段」）。 */
    fun writeOptionalString(sb: StringBuilder, name: String, value: String?, trailingComma: Boolean) {
        if (value == null) return
        sb.append('"').append(name).append("\":")
        writeString(sb, value)
        if (trailingComma) sb.append(',')
    }

    private val HEX = "0123456789abcdef".toCharArray()

    // ──────────────────────────────────────────────────────── 通用读取原语

    /** 从 `Map` 里取 Int；类型不符或缺失返回 null（不抛异常）。 */
    fun Map<*, *>.intOf(name: String): Int? = when (val v = this[name]) {
        is Int -> v
        is Long -> v.toInt()
        is Double -> v.toInt()
        is String -> v.toIntOrNull()
        else -> null
    }

    /** 从 `Map` 里取 Long。 */
    fun Map<*, *>.longOf(name: String): Long? = when (val v = this[name]) {
        is Long -> v
        is Int -> v.toLong()
        is Double -> v.toLong()
        is String -> v.toLongOrNull()
        else -> null
    }

    /** 从 `Map` 里取 Boolean；`1`/`0` 也接受（52 §4.1 布尔表示在 CSV 侧，这里防御）。 */
    fun Map<*, *>.boolOf(name: String): Boolean? = when (val v = this[name]) {
        is Boolean -> v
        is Int -> v != 0
        is Long -> v != 0L
        is String -> when (v.lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> null
        }
        else -> null
    }

    /** 从 `Map` 里取 String；非字符串返回 null。 */
    fun Map<*, *>.stringOf(name: String): String? = when (val v = this[name]) {
        is String -> v
        else -> null
    }

    /** 从 `Map` 里取列表；缺失或类型不符返回空列表。 */
    fun Map<*, *>.arrayOf(name: String): List<Any?> = when (val v = this[name]) {
        is List<*> -> v
        else -> emptyList()
    }

    /**
     * 一个最小 JSON 读取器：把文本解析成由 `Map<String, Any?>` / `List<Any?>` /
     * `String` / `Long` / `Double` / `Boolean` / `null` 组合成的树。
     *
     * 之所以自己写：容器层只需要「树」，不需要把 JSON 映射到强类型；
     * 而 `kotlinx.serialization` 的 `JsonElement` 也能做，但那要求 `system/` 依赖
     * 序列化运行时并在缺失键、越界回落这些地方写大量样板，反而不如这个 60 行的读取器直接。
     */
    class JsonReader(private val text: String) {
        private var pos = 0

        /** 读根对象；根不是对象时抛异常（meta.json 必须是对象）。 */
        fun readRootObject(): Map<String, Any?> {
            skipWhitespace()
            val value = readValue()
            skipWhitespace()
            @Suppress("UNCHECKED_CAST")
            return value as? Map<String, Any?>
                ?: throw IllegalStateException("meta.json 根不是对象")
        }

        private fun readValue(): Any? {
            skipWhitespace()
            if (pos >= text.length) throw IllegalStateException("意外结束")
            return when (val ch = text[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't', 'f' -> readBoolean()
                'n' -> readNull()
                else -> if (ch == '-' || ch.isDigit()) readNumber() else throw IllegalStateException("非法字符 $ch")
            }
        }

        private fun readObject(): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                map[key] = readValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> throw IllegalStateException("对象内缺逗号")
                }
            }
        }

        private fun readArray(): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(readValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> throw IllegalStateException("数组内缺逗号")
                }
            }
        }

        private fun readString(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                if (pos >= text.length) throw IllegalStateException("字符串未闭合")
                when (val ch = text[pos++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= text.length) throw IllegalStateException("转义未闭合")
                        when (val esc = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) throw IllegalStateException("\\u 不完整")
                                val hex = text.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalStateException("非法转义 $esc")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
        }

        private fun readNumber(): Any {
            val start = pos
            if (peek() == '-') pos++
            while (pos < text.length && (text[pos].isDigit() || text[pos] == '.' ||
                    text[pos] == 'e' || text[pos] == 'E' || text[pos] == '+' || text[pos] == '-')
            ) {
                pos++
            }
            val raw = text.substring(start, pos)
            return raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: throw IllegalStateException("非法数字 $raw")
        }

        private fun readBoolean(): Boolean = when {
            text.startsWith("true", pos) -> { pos += 4; true }
            text.startsWith("false", pos) -> { pos += 5; false }
            else -> throw IllegalStateException("非法布尔")
        }

        private fun readNull(): Any? {
            if (!text.startsWith("null", pos)) throw IllegalStateException("非法字面量")
            pos += 4
            return null
        }

        private fun peek(): Char = if (pos < text.length) text[pos] else '\u0000'

        private fun expect(ch: Char) {
            if (pos >= text.length || text[pos] != ch) {
                throw IllegalStateException("期望 $ch 实际 ${peek()}")
            }
            pos++
        }

        private fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }
    }
}
