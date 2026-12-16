package com.workspace.timetable

import java.io.File
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * **debug 测试钩子不得进入 release 包**的源码级断言（D41 端到端验证的基础设施）。
 *
 * ### 为什么这是单测而不是「靠自觉」
 *
 * 钩子（`DebugWriteReceiver` / `DebugWriteOps`）是一条能**写库**的广播入口。
 * 它必须只存在于 debug 构建；一旦有人把它挪到 `src/main`（哪怕用
 * `if (BuildConfig.DEBUG)` 包一层），release 包里就会有这个类——
 * 反编译可见、也可被动态改标志绕过。这类回归**编译不报错、运行不报错**，
 * 只能靠断言拦住，所以放在单测里。
 *
 * ### 判据是「编译期 sourceSet 隔离」，不是「运行期 flag」
 *
 * | 做法 | release 包内有该类吗 |
 * |---|---|
 * | 文件放 `src/debug/`（本项目） | **没有**（该 sourceSet 不参与 release 编译） |
 * | 文件放 `src/main/` + `if (BuildConfig.DEBUG)` | **有**（只是不执行） |
 *
 * 因此本测试查三件事：
 * 1. 钩子文件确实在 `src/debug/` 下；
 * 2. `src/main/` 下**没有任何 .kt 引用** `com.workspace.timetable.debug`
 *    （有引用则 release 编译会失败，但提前发现更好）；
 * 3. `src/main/AndroidManifest.xml` 里**没有** receiver 声明
 *    （有则 release 也会注册它）。
 *
 * ### 与 `tools/check/debug-hook-check.ps1` 的分工
 *
 * 两者判据相同、互相兜底：脚本给验收者看（带颜色与明细），本单测进 CI。
 * 任一失效都说明隔离被破坏。
 *
 * ### 方法名一律 ASCII
 *
 * 中文方法名在 Windows + GBK 区域设置下会让 JUnit 5 反射装载失败
 * （见 `AppDatabaseVersionTest` 的同类注释）。中文只写在注释与断言消息里。
 */
class DebugHookIsolationTest {

    /** 从测试工作目录向上找模块根（Gradle 单测的 cwd 通常是 `app/`）。 */
    private fun moduleDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main")
            if (candidate.isDirectory) return dir
            dir = dir.parentFile
        }
        throw IllegalStateException("找不到模块根（含 src/main 的目录），cwd=${System.getProperty("user.dir")}")
    }

    @Test
    fun debugHookFilesExistOnlyInDebugSourceSet() {
        val module = moduleDir()
        val debugDir = File(module, "src/debug")

        for (name in listOf("DebugWriteOps.kt", "DebugWriteReceiver.kt")) {
            val inDebug = debugDir.walkTopDown().filter { it.isFile && it.name == name }.toList()
            assertTrue(
                inDebug.isNotEmpty(),
                "$name 必须存在于 src/debug/（钩子没落地则端到端验证无法进行）",
            )

            val inMain = File(module, "src/main").walkTopDown()
                .filter { it.isFile && it.name == name }.toList()
            assertTrue(
                inMain.isEmpty(),
                "$name 不得出现在 src/main/（那会被编进 release 包）：${inMain.map { it.path }}",
            )
        }
    }

    @Test
    fun mainSourceSetDoesNotReferenceDebugPackage() {
        val mainDir = File(moduleDir(), "src/main")
        val offenders = mainDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { f -> f.readText().contains("com.workspace.timetable.debug") }
            .map { it.relativeTo(mainDir).path }
            .toList()

        assertTrue(
            offenders.isEmpty(),
            "src/main 下不得引用 com.workspace.timetable.debug（release 编译会碰到它）：$offenders",
        )
    }

    @Test
    fun mainManifestDoesNotDeclareDebugReceiver() {
        val manifest = File(moduleDir(), "src/main/AndroidManifest.xml")
        assertTrue(manifest.isFile, "src/main/AndroidManifest.xml 不存在")

        val text = manifest.readText()
        assertFalse(
            text.contains("DebugWriteReceiver"),
            "src/main/AndroidManifest.xml 不得声明 DebugWriteReceiver（release 也会注册它）",
        )
        assertFalse(
            text.contains("DEBUG_WRITE"),
            "src/main/AndroidManifest.xml 不得出现 DEBUG_WRITE action",
        )
    }
}
