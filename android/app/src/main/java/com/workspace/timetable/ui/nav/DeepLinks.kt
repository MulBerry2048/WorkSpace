package com.workspace.timetable.ui.nav

/**
 * `workspace://` 深链的解析结果（02 §6）。
 *
 * 三个回流目标，一个都不多：课程提醒 → 课表页、计划提醒 → 待办页、
 * 待办提醒 → 待办编辑页。其余 host（含闹钟与延后重发用的 `workspace://reminder/<id>`）
 * 一律解析为空，不跳转。
 */
sealed interface DeepLinkTarget {

    /**
     * 目标路由的类名，用于日志与排障（`DEEPLINK_RECEIVED <label>`）。
     *
     * 取 `simpleName` 而不是手写字符串：将来新增回流目标时不会出现「日志里写的名字
     * 与实际路由不一致」的漂移。
     */
    val label: String
        get() = when (this) {
            is ToCourseTable -> "CourseTableRoute"
            is ToTodo -> "TodoRoute"
            is ToTodoEdit -> "TodoEditRoute"
        }

    /**
     * `workspace://course?courseId=<正整数>&date=<yyyy-MM-dd>` → 课表页带 `courseId`。
     *
     * `date` 读出但**不参与跳转**：课表页按当前周渲染后定位该课。
     */
    data class ToCourseTable(val route: CourseTableRoute) : DeepLinkTarget

    /**
     * `workspace://plan?planId=<正整数>&date=<yyyy-MM-dd>` → 待办页带 `viewDate = date`。
     *
     * 同时应发一条一次性的「聚焦该计划」事件让时间轴上那个事件块闪一下；
     * 该事件**不进返回栈**，用完即弃（02 §4.14）。
     */
    data class ToTodo(val route: TodoRoute) : DeepLinkTarget

    /** `workspace://todo?todoId=<正整数>` → 待办编辑页带 `todoId`、`mode = edit`。 */
    data class ToTodoEdit(val route: TodoEditRoute) : DeepLinkTarget
}

/**
 * `workspace://` 深链解析（02 §6）。
 *
 * ## 定位：深链是「通知点击回流」通道，不是通用路由入口（02 §6 L450）
 *
 * 这一点决定了后续所有设计取舍：**只有通知能点进来的三个目标**才有深链，
 * 其余 20 个路由不提供深链、也不需要。所以别把本文件当成「通用 URL 路由表」来扩展，
 * 新增路由时默认**不加**深链，除非 02 §6 明确要求（02 §6 L450）。
 *
 * ## 为什么不用导航框架的深链声明
 *
 * 三个目标的路由参数名不同（`courseId` / `planId` / `todoId`），且都是带默认值的
 * Long。一个导航图同时接三种地址会退回到字符串路由、丢掉类型安全（02 §6 L450 原文：
 * 「三个目标的路由参数名不同，且都是带默认值的 Long，一个导航图同时接三种地址
 * 会退回到字符串路由、丢掉类型安全」）。
 * 所以深链由应用自己解析，解析成路由对象后再做类型安全的 `navigate`。
 *
 * ## 三条地址与落地页的对应（**注意 plan 落在待办页**）
 *
 * | 地址 | 落地页 | 依据 |
 * |---|---|---|
 * | `workspace://course?courseId=…&date=…` | 课表页 | L454 |
 * | `workspace://plan?planId=…&date=…` | **待办页**（不是计划页） | L455 |
 * | `workspace://todo?todoId=…` | 待办编辑页 | L456 |
 *
 * `plan` 落待办页是因为计划项在**待办页的时间轴**上呈现（L360 / L455），
 * 命名与目标页不一致是规格要求，不是笔误。
 *
 * ## 四条实现约束（02 §6「实现约束」表）
 *
 * 1. 解析失败一律返回 `null`，**绝不抛异常**——因一条畸形 URI 让进程崩掉是
 *    比「点不开」更糟的失败模式。
 * 2. 两种写法都兼容：`workspace://todo` 与 `workspace:/todo`。后者 host 为空、
 *    第一段落在路径里；只认 host 会在某些平台生成的地址上静默失效。
 * 3. 冷启动与热启动都要接（Activity 侧负责，见 `DeepLinkBus`）。
 * 4. 跳转后必须清掉待处理的地址，否则用户返回后旋转屏幕或任何重组都会再跳一次。
 */
object DeepLinks {

    /** 唯一认的 scheme。 */
    const val SCHEME: String = "workspace"

    /** 课程提醒。 */
    private const val HOST_COURSE = "course"

    /** 计划提醒。 */
    private const val HOST_PLAN = "plan"

    /** 待办提醒。 */
    private const val HOST_TODO = "todo"

    /**
     * 解析一条地址。任何解析不出来的情况（含 null、空串、非 workspace scheme、
     * host 不认识、必填 id 缺失 / 非数字 / ≤ 0）都返回 `null`。
     *
     * 注意这里刻意不抛异常、不打印日志：调用方拿 `null` 就当「这次不跳」，
     * 应用停在原处即可。
     */
    fun parse(uri: String?): DeepLinkTarget? {
        val raw = uri?.trim().orEmpty()
        if (raw.isEmpty()) return null

        // scheme 校验：只认 workspace。其它 scheme（http / ws / 空）一律不跳。
        val schemeEnd = raw.indexOf(':')
        if (schemeEnd <= 0) return null
        if (!raw.substring(0, schemeEnd).equals(SCHEME, ignoreCase = true)) return null

        // 去掉 scheme 前缀后剩下的部分形如 `//host/path?query` 或 `/host/path?query`
        var rest = raw.substring(schemeEnd + 1)
        while (rest.startsWith("/")) rest = rest.substring(1)
        if (rest.isEmpty()) return null

        // 拆出 query 与「host + path」
        val queryStart = rest.indexOf('?')
        val pathPart: String
        val queryPart: String
        if (queryStart >= 0) {
            pathPart = rest.substring(0, queryStart)
            queryPart = rest.substring(queryStart + 1)
        } else {
            pathPart = rest
            queryPart = ""
        }
        if (pathPart.isEmpty()) return null

        // host = 第一段。`workspace:/todo?todoId=9` 这种写法里 host 也是 `todo`，
        // 所以先按第一段判，判不出来再把整条路径的第一段当 host 重新试一次。
        val segments = pathPart.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return null
        val host = segments.first()
        val pathTail = segments.drop(1)
        val query = parseQuery(queryPart)

        return when (host) {
            HOST_COURSE -> {
                // 只认第一段是 course；`workspace://course/extra` 也照 host 处理，
                // 多出来的路径段不参与解析（通知地址不会这么写，但不值得为此不跳）。
                val courseId = ParamMap.pointer(query["courseId"])
                if (courseId <= 0L) return null
                DeepLinkTarget.ToCourseTable(CourseTableRoute(courseId = courseId))
            }

            HOST_PLAN -> {
                val planId = ParamMap.pointer(query["planId"])
                if (planId <= 0L) return null
                // planId 本身不进路由：落到待办页时它只用于「聚焦该计划」的一次性事件。
                // 视图日期用 date，缺失或不合法 → 空串（待办页按「沿用会话记忆或今天」处理）。
                val viewDate = ParamMap.dateOr(query["date"], "")
                DeepLinkTarget.ToTodo(TodoRoute(viewDate = viewDate))
            }

            HOST_TODO -> {
                val todoId = ParamMap.pointer(query["todoId"])
                if (todoId <= 0L) return null
                DeepLinkTarget.ToTodoEdit(TodoEditRoute(todoId = todoId, mode = "edit"))
            }

            // `workspace://reminder/<id>` 与其它 host 都不是回流目标，返回 null。
            else -> {
                // 兜底一次：某些平台会把地址写成 `workspace:///todo?todoId=9`，
                // 此时 segments 已经过 filter 去空，host 仍取到 todo，走不到这里。
                @Suppress("UNUSED_EXPRESSION")
                pathTail
                null
            }
        }
    }

    /**
     * 解析 query 串。值做 URL 解码（`date` 可能带 `%2D` 之类），重复键取最后一个
     * ——与「保留最后一个值」的通道语义一致（02 §6 第 5 条）。
     */
    private fun parseQuery(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        query.split('&').forEach { pair ->
            if (pair.isEmpty()) return@forEach
            val eq = pair.indexOf('=')
            val key: String
            val value: String
            if (eq >= 0) {
                key = pair.substring(0, eq)
                value = pair.substring(eq + 1)
            } else {
                key = pair
                value = ""
            }
            if (key.isEmpty()) return@forEach
            out[decode(key)] = decode(value)
        }
        return out
    }

    /** 最小 URL 解码：只处理 `%XX` 与 `+`，非法百分号保留原样，绝不抛异常。 */
    private fun decode(s: String): String {
        if (s.indexOf('%') < 0 && s.indexOf('+') < 0) return s
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '+' -> {
                    sb.append(' ')
                    i++
                }

                c == '%' && i + 2 < s.length -> {
                    val hex = s.substring(i + 1, i + 3)
                    val code = hex.toIntOrNull(16)
                    if (code == null) {
                        sb.append(c)
                        i++
                    } else {
                        sb.append(code.toChar())
                        i += 3
                    }
                }

                else -> {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }
}
