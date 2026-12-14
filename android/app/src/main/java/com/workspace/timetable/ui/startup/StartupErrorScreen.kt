package com.workspace.timetable.ui.startup

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.workspace.timetable.core.result.Failure
import com.workspace.timetable.core.result.FailureKind

/**
 * 启动失败错误页（00 号索引 §8 明确标「必须补齐」的一项）。
 *
 * ### 为什么必须有这一页
 *
 * 03 号文档 §11.3 记录的原始缺口：
 * > 「迁移缺失或校验失败时没有降级界面，按实现推断是启动即异常，表现为应用无法打开。」
 *
 * 重建版本**不得让应用静默打不开**。迁移缺失、数据库校验失败、初始化异常时，
 * 启动路径必须捕获失败并显示一个可读错误页，给出两条明确出口。
 *
 * ### 三条设计要求
 * 1. **列失败原因**：一句话摘要 + 可折叠的原始异常明细（用户报障时能抄走）。
 * 2. **明确出口「清空重建」**：只在 [Failure.recoverableByRebuild] 为真时出现
 *    （只有迁移缺失与 schema 校验失败允许，其余类别的破坏性操作会误删用户数据）。
 * 3. **「复制诊断信息」**：把失败分类、摘要、明细与版本信息写进系统剪贴板。
 *
 * 文案口径取自 00 §8「列出失败原因与「清空重建」出口」与 03 §11.3。
 * 不造与该两处无关的文案。
 */
@Composable
fun StartupErrorScreen(
    failure: Failure,
    onRebuild: () -> Unit,
    onCopyDiagnostics: () -> Unit,
    onRetry: (() -> Unit)? = null,
    rebuilt: Boolean = false,
    rebuildInProgress: Boolean = false,
    copyResult: String? = null,
) {
    var detailExpanded by remember { mutableStateOf(false) }

    // 令牌取 MaterialTheme.colorScheme，不写字面色值（04 §1 硬约定：颜色只允许出现在令牌表里）。
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        // ── 标题区 ──
        Text(
            text = "无法启动",
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onBackground,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = failure.summary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = colors.error,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "应用在打开本地数据库时失败，当前无法进入。你的数据仍在本机，" +
                "没有被删除；下面列出了失败原因与可用的处理方式。",
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = colors.onSurfaceVariant,
        )

        Spacer(Modifier.height(20.dp))
        HorizontalDivider(color = colors.outlineVariant)
        Spacer(Modifier.height(16.dp))

        // ── 失败原因（可折叠明细）──
        Text(
            text = "失败原因",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onBackground,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = kindLabel(failure.kind),
            fontSize = 13.sp,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { detailExpanded = !detailExpanded }
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (detailExpanded) "收起原始异常摘要" else "展开原始异常摘要",
                fontSize = 13.sp,
                color = colors.primary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (detailExpanded) "▴" else "▾",
                fontSize = 13.sp,
                color = colors.primary,
            )
        }

        if (detailExpanded) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surfaceVariant)
                    .padding(12.dp),
            ) {
                Text(
                    text = failure.detail.ifBlank { "（没有更多细节）" },
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(24.dp))
        HorizontalDivider(color = colors.outlineVariant)
        Spacer(Modifier.height(16.dp))

        // ── 出口 ──
        Text(
            text = "可以这样处理",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onBackground,
        )
        Spacer(Modifier.height(12.dp))

        if (failure.recoverableByRebuild) {
            Text(
                text = "清空重建会删除本机数据库并新建一个空库。若你之前导出过备份文件，" +
                    "重建后可在「我的数据」页用「从备份恢复」把数据带回来。",
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            if (rebuilt) {
                Text(
                    text = "已重建数据库，请重新进入应用。",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.primary,
                )
                Spacer(Modifier.height(12.dp))
            }

            Button(
                onClick = onRebuild,
                enabled = !rebuildInProgress,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.error,
                    contentColor = colors.onError,
                ),
            ) {
                if (rebuildInProgress) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = colors.onError,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(text = if (rebuildInProgress) "正在重建…" else "清空重建", fontSize = 15.sp)
            }
        } else {
            Text(
                text = "这一类失败不允许清空重建：它可能只是文件被占用或磁盘暂时不可写，" +
                    "清空会丢掉本来还能救回来的数据。请先重试；若反复失败，" +
                    "点下面的「复制诊断信息」把环境信息发给开发者。",
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = colors.onSurfaceVariant,
            )
            if (onRetry != null) {
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(text = "重试", fontSize = 15.sp)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = onCopyDiagnostics,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text(text = "复制诊断信息", fontSize = 15.sp)
        }

        if (copyResult != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = copyResult,
                fontSize = 12.sp,
                color = colors.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(24.dp))

        // ── 兜底提示：明确告诉用户数据还在 ──
        Text(
            text = "课程表数据仅保存在本机，不会上传。",
            fontSize = 12.sp,
            color = colors.outline,
        )
        Spacer(Modifier.height(16.dp))
    }
}

/** 失败分类的中文标签，口径与 [FailureKind] 的 KDoc 一致。 */
private fun kindLabel(kind: FailureKind): String = when (kind) {
    FailureKind.MIGRATION_MISSING -> "数据库结构升级失败（迁移缺失或版本跳版）"
    FailureKind.SCHEMA_MISMATCH -> "数据库校验失败（表结构与代码不一致）"
    FailureKind.DB_OPEN_FAILED -> "数据库打开失败（文件损坏或被占用）"
    FailureKind.DATA_ERROR -> "数据读写失败"
}

/** 复制诊断信息时的固定行组装，供调用方在剪贴板回调里复用。 */
fun buildStartupDiagnostics(
    failure: Failure,
    versionFull: String,
    dbVersionText: String,
    buildTime: String,
): String = buildString {
    appendLine("失败分类：${kindLabel(failure.kind)}")
    appendLine("失败摘要：${failure.summary}")
    appendLine("版本号：$versionFull")
    appendLine("数据库版本：$dbVersionText")
    appendLine("构建时间：$buildTime")
    appendLine("是否可清空重建：${if (failure.recoverableByRebuild) "是" else "否"}")
    appendLine("原始异常摘要：")
    append(failure.detail.ifBlank { "（没有更多细节）" })
}

/** 诊断信息的剪贴板标签，与关于页的「诊断信息」保持同口径。 */
const val STARTUP_DIAGNOSTICS_CLIP_LABEL: String = "诊断信息"

/** 「清空重建」前的确认对话框标题与按钮文案（危险动作，按钮用危险色）。 */
@Composable
fun RebuildConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "清空重建数据库？", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Text(
                text = "这会删除本机数据库并新建一个空库，课程、计划、待办与设置都会清空。" +
                    "若导出过备份文件，重建后可用「从备份恢复」带回数据。",
                fontSize = 14.sp,
                lineHeight = 21.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = "清空重建",
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}
