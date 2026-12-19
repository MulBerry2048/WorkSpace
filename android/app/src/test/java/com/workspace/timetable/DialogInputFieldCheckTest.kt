package com.workspace.timetable

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 静态检查：`SecDialog` 里读了草稿，就必须真的把输入框接上（2026-12-19）。
 *
 * ## 为什么需要这条检查
 *
 * 真机测试发现**同一个 bug 在三个地方各犯一次**：
 *
 * | 位置 | 症状 |
 * |---|---|
 * | 课表设置 → 课表名称 | 弹出的对话框只有标题和「取消/保存」，中间空白，改不了名 |
 * | 时间表列表 → 重命名 | 同上 |
 * | 时间表列表 → 新建时间表 | 同上，还导致「空名报错」「重名报错」全成死代码 |
 *
 * 三处的写法完全一样：调 `SecDialog(title, body, ...)` 传一个 `draft` 进来做校验，
 * 但 `SecDialog` 的 `body` 是**只读文本**，没有输入控件 —— 于是 `draft`
 * 从打开到关闭恒等于初始值，所有基于它的校验都是永远走不到的死代码，
 * 而用户看到的是一张空白对话框。
 *
 * ## 为什么 368 条单测一条都没抓到
 *
 * 这类缺陷**只存在于 Compose 装配层**：`draft` 的读写逻辑（trim、长度、
 * 重名判断）全是纯函数，单测覆盖得很完整且全绿；坏掉的是「谁把
 * `onValueChange` 接到 `draft` 上」这一环，而它只在真机点开对话框时才暴露。
 *
 * ## 判据（**这一版是重写过的**）
 *
 * 老版本的判据是「块里出现 draft 一词，且没有 SecTextField/extraContent」，
 * 但它有一行提前返回：只要块里出现 `draft.trim()`，就判定为「只是只读消费」
 * 而直接放过。三个真实 bug 的对话框**恰恰都在校验里写着 `draft.trim()`**，
 * 于是这条检查对它所防御的模式完全不敏感。
 *
 * 实测证据（2026-12-19）：把「重命名」对话框的 `extraContent` 整块删掉，
 * 老版本仍然 1/1 全部通过。它是一段只会报绿的装饰。
 *
 * 现在的判据分三步，逐 `SecDialog(` 调用块判断：
 * 1. **读**草稿了吗？—— 草稿变量出现在被读取的位置（`draft.trim()`、
 *    `value = draft`、`state.renameDraft?.let {`）都算读；
 *    只有 `xxxDraft = null` 这种纯清空不算读（「修改开学时间」确认框就是这种）。
 * 2. 读了草稿，就**必须有输入控件**（`SecTextField` 或 `extraContent`）。
 * 3. 读了却没有 → 违规。这是唯一会被报出来的情况。
 *
 * ## 为什么这条不会误报
 *
 * 全工程 20+ 处 `SecDialog` 调用里，纯确认框（删除、隐藏周末、减少节数、
 * 修改开学时间）**都不读草稿**，只写 `null` 清空，因此第 1 步就放过。
 * 带可编辑草稿的三处（课表名称、新建时间表、重命名）都已接上 `extraContent`。
 *
 * 若将来新增对话框只想**展示**草稿的派生值（如「当前名称：xxx」），
 * 请先把草稿取进局部变量（如 `pending`）再展示，不要直接读草稿变量本身 ——
 * 否则会被本检查拦下，而那正是我们想要的：那种对话框多半也缺输入框。
 */
class DialogInputFieldCheckTest {

    /** 源码根目录的候选位置（单测工作目录在不同环境下不一致，逐个试）。 */
    private fun sourceRootCandidates(): List<File> = listOf(
        File("src/main/java/com/workspace/timetable"),
        File("app/src/main/java/com/workspace/timetable"),
        File("../app/src/main/java/com/workspace/timetable"),
        File("../../app/src/main/java/com/workspace/timetable"),
        File("../../../app/src/main/java/com/workspace/timetable"),
    )

    @Test
    @DisplayName("每个 SecDialog 调用块：读了草稿就必须给输入框")
    fun everyDialogWithDraftHasInputField() {
        val root = sourceRootCandidates().firstOrNull { it.isDirectory }
        assertTrue(
            root != null,
            "找不到源码目录，候选：${sourceRootCandidates().joinToString { it.absolutePath }}。" +
                "若构建脚本改了工作目录，请把新路径加进 sourceRootCandidates()",
        )
        requireNotNull(root)

        val offenders = mutableListOf<String>()
        var scannedCalls = 0
        var readableCalls = 0

        root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val lines = file.readLines()
                for (i in lines.indices) {
                    if (!lines[i].contains("SecDialog(")) continue
                    // 跳过 SecDialog 自己的声明
                    if (lines[i].trimStart().startsWith("fun ")) continue

                    val block = collectCallBlock(lines, i)
                    scannedCalls++

                    // 注释里出现 draft 是必然的（修 bug 时写了大量说明），先剔除
                    val code = stripComments(block)
                    val draftRead = draftsRead(code)
                    if (draftRead.isEmpty()) continue
                    readableCalls++
                    if (hasInputSlot(code)) continue

                    val title = Regex("""title\s*=\s*"([^"]*)"""")
                        .find(code)?.groupValues?.get(1) ?: "?"
                    offenders += "${file.name}:${i + 1} → 「$title」读了草稿 ${draftRead.joinToString()} 却没有输入框"
                }
            }

        assertTrue(
            scannedCalls >= 15,
            "只扫到 $scannedCalls 处 SecDialog 调用，明显少于实际的 20+ 处。" +
                "多半是 sourceRootCandidates() 指错了目录，这条检查等于没生效",
        )
        assertTrue(
            readableCalls >= 3,
            "只认到 $readableCalls 处「读草稿」的 SecDialog，至少应有 3 处" +
                "（课表名称、新建时间表、重命名）。少了说明判据把真实调用漏掉了，" +
                "这条检查对目标 bug 不敏感。",
        )
        assertTrue(
            offenders.isEmpty(),
            "以下 SecDialog 读了草稿却没给输入框 —— 用户点开会看到一张改不了的空白对话框，" +
                "而所有基于草稿的校验都是死代码。修法：用 extraContent = { SecTextField(" +
                "value = 草稿, onValueChange = { state = state.copy(xxxDraft = it.take(上限), " +
                "xxxError = null) }) }：\n" + offenders.joinToString("\n") { "  $it" },
        )
    }

    /**
     * 块里被**读取**的草稿变量名。
     *
     * 判定：草稿标识符后面紧跟 `=`（且不是 `==`）说明它在左侧被赋值，是写；
     * 其余位置（跟在 `.` 前、作为实参、作为 `let` 的形参）都是读。
     *
     * 唯一要排除的写是 `xxxDraft = null`（清空草稿）——它不是「想收集输入」，
     * 而是「关掉输入态」。「修改开学时间」确认框就是三处 `startDateDraft = null`。
     */
    private fun draftsRead(code: String): Set<String> {
        val out = linkedSetOf<String>()
        // 必须同时匹配 `draft`（let 解构出来的裸名）与 `xxxDraft`（状态字段）。
        // 早先的写法 `[A-Za-z_]\w*[Dd]raft\w*` 要求 raft 前至少一个字符，
        // 于是裸 `draft` 一个都认不到，三个真实对话框全部漏检 —— 实测踩过。
        Regex("""\b[dD]raft\b|\b[A-Za-z_]\w*[Dd]raft\w*\b""").findAll(code).forEach { m ->
            val name = m.value
            val after = code.substring(m.range.last + 1).trimStart()
            val isWrite = after.startsWith("=") && !after.startsWith("==")
            if (isWrite) {
                val rhs = after.removePrefix("=").trimStart()
                if (rhs.startsWith("null")) return@forEach  // 清空不算读
                // 其它赋值（如 renameDraft = it.take(...)）是回写，
                // 回写本身只在有输入框时才可能出现，不单独作为「读」的证据
                return@forEach
            }
            out += name
        }
        return out
    }

    /** 调用块里有没有输入控件的插槽。 */
    private fun hasInputSlot(code: String): Boolean =
        code.contains("SecTextField") || code.contains("extraContent")

    /**
     * 去掉行注释与块注释。
     *
     * 必须做：修 bug 时写了大量注释解释这个缺陷，
     * 注释里出现 "draft" 是必然的，不剔除就会把自己写的说明当成代码命中。
     */
    private fun stripComments(code: String): String {
        var inBlock = false
        return code.lineSequence().joinToString("\n") { raw ->
            var line = raw
            if (inBlock) {
                val end = line.indexOf("*/")
                if (end < 0) return@joinToString ""
                line = line.substring(end + 2)
                inBlock = false
            }
            val blockStart = line.indexOf("/*")
            if (blockStart >= 0 && !line.substring(0, blockStart).contains("//")) {
                val blockEnd = line.indexOf("*/", blockStart)
                line = if (blockEnd > blockStart) {
                    line.removeRange(blockStart, blockEnd + 2)
                } else {
                    inBlock = true
                    line.substring(0, blockStart)
                }
            }
            val lineComment = line.indexOf("//")
            if (lineComment >= 0) line = line.substring(0, lineComment)
            line.trimEnd()
        }
    }

    /**
     * 从 `SecDialog(` 那一行起，按括号配平取出整个调用块。
     *
     * 不能简单地「往下读 N 行」：块内可能嵌 `if`、lambda、字符串模板，
     * 行数是不可预测的。配平虽然也不完美（字符串里的括号会计错），
     * 但这里扫的是源码文本、字符串里几乎没有裸括号，实测够用。
     */
    private fun collectCallBlock(lines: List<String>, start: Int): String {
        val sb = StringBuilder()
        var depth = 0
        var i = start
        while (i < lines.size) {
            val line = lines[i]
            sb.appendLine(line)
            depth += line.count { it == '(' } - line.count { it == ')' }
            if (depth <= 0 && i > start) break
            // 兜底：防止某个畸形调用把整文件吞掉
            if (i - start > 120) break
            i++
        }
        return sb.toString()
    }
}
