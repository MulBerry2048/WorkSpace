package com.workspace.timetable.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * **debug-only 的写入广播接收器**（D41 端到端验证用）。
 *
 * 只在 `app/src/debug/AndroidManifest.xml` 里注册，因此 **release 变体内不存在**
 * （该 sourceSet 在 release 编译时根本不参与，manifest 也不会合并）。
 *
 * 收到 [DebugWriteOps.ACTION] 后：解析 `op` / `name` / `todoId` / `done`，
 * 调 [DebugWriteOps.execute] 走 domain 层 repository 写库，并把结果写进
 * `resultCode`（0 = OK，1 = ERR）与 `resultData`，供 `am broadcast` 回读。
 *
 * ## 为什么用有序广播的 result 回传
 *
 * 验收脚本 `adb shell am broadcast` 会打印 `Broadcast completed: result=<code>`。
 * 这样脚本能**确定写库已完成**再去 dump 界面；否则「广播发出去了但库还没写完」
 * 会读到旧界面，把「Flow 慢了一帧」误判成「Flow 没触发」。
 *
 * 注意：`goAsync()` 在广播里更规范，但这里必须同步回读结果，
 * 且写的是本地 Room（毫秒级）、只在 debug 构建存在，故直接用同步返回。
 */
class DebugWriteReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DebugWriteOps.ACTION) return

        val op = intent.getStringExtra(DebugWriteOps.EXTRA_OP).orEmpty()
        val name = intent.getStringExtra(DebugWriteOps.EXTRA_NAME)
        val todoId = if (intent.hasExtra(DebugWriteOps.EXTRA_TODO_ID)) {
            intent.getLongExtra(DebugWriteOps.EXTRA_TODO_ID, -1L)
        } else {
            null
        }
        val done = if (intent.hasExtra(DebugWriteOps.EXTRA_DONE)) {
            intent.getBooleanExtra(DebugWriteOps.EXTRA_DONE, false)
        } else {
            null
        }

        val result = runCatching {
            DebugWriteOps.execute(context, op, name, todoId, done)
        }.getOrElse { t ->
            Log.e(TAG, "DEBUG_WRITE failed op=$op", t)
            "ERR ${t.javaClass.simpleName}: ${t.message}"
        }

        Log.i(TAG, "DEBUG_WRITE op=$op -> $result")

        // 只有 OK 才算成功：am broadcast 的 resultCode 会被脚本直接断言。
        val ok = result.startsWith("OK")
        resultCode = if (ok) 0 else 1
        resultData = result
    }

    private companion object {
        const val TAG = "DebugWriteReceiver"
    }
}
