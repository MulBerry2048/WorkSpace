package com.workspace.timetable.ui.screens.course

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import java.io.InputStream
import androidx.compose.foundation.background
import com.workspace.timetable.ui.common.Glyph
import com.workspace.timetable.ui.common.GlyphIcon
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.workspace.timetable.ui.screens.course.logic.CourseSecDefaults
import com.workspace.timetable.ui.screens.course.logic.eduWillWrite
import com.workspace.timetable.ui.screens.course.state.EduStep
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.workspace.timetable.system.edu.EduCandidate
import com.workspace.timetable.system.edu.EduCandidateStatus
import com.workspace.timetable.system.edu.EduSemesterOption
import com.workspace.timetable.ui.screens.course.EduLoginOutcome
import com.workspace.timetable.ui.screens.course.rememberEduImportData
import com.workspace.timetable.ui.screens.course.EduPreviewOutcome
import com.workspace.timetable.ui.screens.course.uikit.SecCheckRow
import com.workspace.timetable.ui.screens.profile.RestoreMode
import com.workspace.timetable.ui.screens.course.state.ImportFailure
import com.workspace.timetable.ui.screens.course.state.ImportFilePhase
import com.workspace.timetable.ui.screens.course.state.ImportSource
import com.workspace.timetable.ui.screens.course.state.ImportState
import com.workspace.timetable.ui.screens.course.uikit.SecCard
import com.workspace.timetable.ui.screens.course.uikit.SecDialog
import com.workspace.timetable.ui.screens.course.uikit.SecDivider
import com.workspace.timetable.ui.screens.course.uikit.SecGroupLabel
import com.workspace.timetable.ui.screens.course.uikit.SecOutlineButton
import com.workspace.timetable.ui.screens.course.uikit.SecPrimaryButton
import com.workspace.timetable.ui.screens.course.uikit.SecScaffold
import com.workspace.timetable.ui.screens.course.uikit.SecTextField
import com.workspace.timetable.ui.screens.course.uikit.SecToast
import com.workspace.timetable.ui.screens.course.uikit.SecTopBar
import com.workspace.timetable.ui.tokens.Tokens
import kotlinx.coroutines.launch

/**
 * 17 导入页（ImportRoute）。
 *
 * 四个来源行同屏可见、同一样式，点开哪一行就在该行下方就地展开该来源的参数区；
 * 同一时刻只允许一行展开。手动添加与教务两行**不就地展开**（分别跳课程编辑页、学校列表页）。
 *
 * 参数：`defaultSource` / `returnTo` **声明保留但不消费** —— 页面侧无读取点，
 * 初始态恒为「四行全部收起」。
 *
 * 进度与部分失败二选一：解析后「有成功行且失败清单非空」时进待决策态，**此时一行都没写库**，
 * 由「仅导入成功项」或「全部放弃」决定，绝不静默只写一半。
 */
@Composable
fun ImportScreen(
    defaultSource: String = "FILE",
    returnTo: String = "course",
    /** 教务四步流程数据面（D70）。与 [data] 分开：教务有自己的会话与网络，不属于文件导入。 */
    eduData: com.workspace.timetable.ui.screens.course.EduImportData = rememberEduImportData(),
    /**
     * 学校列表页选完学校后回填的学校（D38）。两个都非空时本页**自动展开教务行**
     * 并把校名显示出来——这是教务导入链路的唯一入口，缺了它用户选了学校回来
     * 校名仍是「未选择学校」，`eduPreview` 收到空串永远登不进教务。
     */
    pickedSchoolKey: String = "",
    pickedSchoolName: String = "",
    onNavigate: (Any) -> Unit = {},
    onClose: () -> Unit = {},
    data: ImportData = rememberImportData(),
) {
    // 两个路由参数**不读取**（00 §8 硬指令：声明保留但不消费，不得自造按参数展开的行为）。
    @Suppress("UNUSED_VARIABLE")
    val unusedParams = defaultSource to returnTo

    var state by remember { mutableStateOf(ImportState()) }
    // 已选中的学校：初值来自路由参数（D38）。本页不写这两个值——「换一所」走的是
    // 「弹掉本页 → 用新参数重建本页」，所以 `remember` 每次重建都会拿到新初值。
    val pickedKey: String? = pickedSchoolKey.ifEmpty { null }
    val pickedName: String? = pickedSchoolName.ifEmpty { null }
    var eduUser by remember { mutableStateOf("") }
    var eduPass by remember { mutableStateOf("") }
    /**
     * D63：已读入、等用户选「合并 / 覆盖」的备份字节。
     *
     * 放在 `remember` 里而不是 `ImportState`：它是 `ByteArray`（可能几十 MB），
     * 塞进 data class 会让每次 `state.copy` 都复制一次引用语义的字段、
     * 也让 `equals`/`hashCode` 变得没意义。UI 只要知道「有没有待恢复的字节」。
     */
    var pendingRestoreBytes by remember { mutableStateOf<ByteArray?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // ── D62：三个真实文件选择器 ─────────────────────────────────────────
    //
    // 修复前这里的三个「选文件」全是假的：
    //  · CSV  → `data.importCsv(SAMPLE_CSV)`，导入的永远是**内置样本**，
    //           用户选不了自己的文件（而且那个样本第 2 行课程名为空，必然走部分失败）；
    //  · 备份 → `data.restoreBackup(true)`，布尔值是**写死的 true**，
    //           等于「不管有没有文件，一律按成功往下走」；
    //  · 模板 → 只弹一个 `toast("已保存到所选位置")`，**根本没写文件**。
    //
    // 原工程（`ui/page/ImportScreen.kt:730-770`）用的是
    // `ActivityResultContracts.OpenDocument()` / `CreateDocument("text/csv")` +
    // `contentResolver.openInputStream/openOutputStream`，本工程照同一口径实现。
    //
    // MIME 用 `*/*` 而不是 `text/csv`：Android 的文件选择器对 CSV 的 MIME 判定
    // 极不一致（不同文件管理器给 `text/csv` / `text/comma-separated-values` /
    // `application/vnd.ms-excel` / `text/plain`），限定 `text/csv` 会让大量真实文件
    // 在选择器里变灰选不中。
    val csvPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = readTextFromUri(context, uri)
        if (text == null) {
            state = state.copy(toast = "文件无法读取，可能已被移动或删除")
        } else {
            scope.launch {
                state = state.copy(
                    expanded = ImportSource.FILE.key,
                    filePhase = ImportFilePhase.Parsing,
                    progressText = "正在解析…",
                    progressSubText = "请勿关闭页面",
                )
                state = applyOutcome(state, data.importCsv(text))
            }
        }
    }

    val templateSaver = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                // UTF-8 **带 BOM**：Excel 打开无 BOM 的 CSV 会按系统 ANSI 解中文，
                // 表头会变乱码。带 BOM 是 Excel 能正确识别的唯一稳妥写法。
                out.write(CSV_TEMPLATE_TEXT.toByteArray(Charsets.UTF_8))
                out.flush()
            } != null
        }.getOrDefault(false)
        state = state.copy(toast = if (ok) "已保存到所选位置" else "保存失败，换个位置试试")
    }

    val backupPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val readable = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull()
        if (readable == null) {
            state = state.copy(toast = "文件无法读取，可能已被移动或删除")
        } else if (readable.isEmpty()) {
            state = state.copy(toast = "备份文件是空的")
        } else {
            // D63：读到字节后**不立刻恢复**，先把字节挂起等用户选模式。
            //
            // 覆盖式恢复会清空现有课表/计划/待办，事后找不回来（除非快照回滚成功）。
            // 所以必须给用户「合并 / 覆盖」二选一，且把破坏性那个标成危险色。
            pendingRestoreBytes = readable
            state = state.copy(
                expanded = ImportSource.BACKUP.key,
                restoreConfirm = true,
            )
        }
    }

    // D38：选校回来（路由参数非空）→ 展开教务行。只在**选校回写真的给了值**时展开，
    // 普通「课表页顶栏 → 导入」进来仍是「全部收起」的初始态（01 §3.1）。
    LaunchedEffect(pickedSchoolKey, pickedSchoolName) {
        if (pickedSchoolKey.isNotEmpty() && pickedSchoolName.isNotEmpty()) {
            state = state.copy(expanded = ImportSource.EDU.key, eduSchoolName = pickedSchoolName)
        }
    }

    // D38：系统返回键 / 返回手势必须与顶栏 `‹` 走同一条拦截（17 §5.2）。
    // 修复前本页**完全没有 `BackHandler`**：解析 1200 行或写库途中手滑返回，
    // 直接离开页面，既不弹确认也不中断——进度遮罩上「请勿关闭页面」成了空话。
    // `enabled` 用 `state.busy` 而不是恒 `true`：没有进行中的导入时把返回交还给系统，
    // 与平时完全一致。
    androidx.activity.compose.BackHandler(enabled = state.busy) {
        state = state.copy(leaveConfirm = true)
    }

    SecScaffold {
        SecTopBar(
            title = "导入课程",
            onBack = {
                // 解析中/写库中按返回先弹离开确认；其余直接返回（17 §5.2）
                if (state.busy) {
                    state = state.copy(leaveConfirm = true)
                } else {
                    onClose()
                }
            },
            showDivider = true,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Tokens.Dim.pagePadding, vertical = Tokens.Dim.space4),
            verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4),
        ) {
            // 结果卡 / 部分失败卡（有条件，顶部）
            state.result?.let { result ->
                ResultCard(
                    title = result.title,
                    body = if (result.hasFailure) null else null,
                    failures = state.visibleFailures(),
                    totalFailures = state.failureCount(),
                    expanded = state.failListExpanded,
                    onToggleExpand = { state = state.copy(failListExpanded = !state.failListExpanded) },
                    primaryText = "查看",
                    onPrimary = {
                        state = ImportState()
                        onNavigate(CourseSecRoutes.courseList())
                    },
                    secondaryText = "继续导入",
                    onSecondary = { state = ImportState() },
                )
            }

            state.partial?.let { partial ->
                ResultCard(
                    title = partial.title,
                    body = "失败的行不会被写入，其余 ${partial.importableCount} 门可以导入",
                    failures = state.visibleFailures(),
                    totalFailures = state.failureCount(),
                    expanded = state.failListExpanded,
                    onToggleExpand = { state = state.copy(failListExpanded = !state.failListExpanded) },
                    primaryText = "仅导入成功项",
                    onPrimary = {
                        scope.launch {
                            state = state.copy(progressText = "正在写入…")
                            val outcome = data.importPartial()
                            state = applyOutcome(state, outcome)
                        }
                    },
                    secondaryText = "全部放弃",
                    onSecondary = {
                        state = ImportState().copy(toast = "已放弃本次导入，课表没有变化")
                    },
                )
            }

            SecGroupLabel("选择一种导入方式")

            // 来源组卡：四行，行高 72，行间分割线，展开区在所属行下方
            // 圆角 16dp（17 §2.1 L76：整组圆角 16dp）。一般白卡是 12dp，这里大一档。
            SecCard(padding = Tokens.Dim.space0, radius = Tokens.Dim.radiusLg) {
                ImportSource.entries.forEachIndexed { index, source ->
                    if (index > 0) SecDivider(inset = Tokens.Dim.space0)
                    ImportSourceRow(
                        source = source,
                        expanded = state.expanded == source.key,
                        enabled = !state.busy,
                        onClick = {
                            when (source) {
                                // 手动添加不展开，直接跳课程编辑页新建态
                                ImportSource.MANUAL -> onNavigate(CourseSecRoutes.courseEdit(mode = "create"))
                                // 教务先跳学校列表页选校
                                ImportSource.EDU -> onNavigate(CourseSecRoutes.eduSchoolList("import"))
                                else -> {
                                    // 就地展开；展开时先收起另一行
                                    state = state.copy(
                                        expanded = if (state.expanded == source.key) null else source.key,
                                    )
                                }
                            }
                        },
                    )

                    // 展开区（互斥，只渲染当前展开那一行）
                    if (state.expanded == source.key) {
                        when (source) {
                            ImportSource.FILE -> CsvExpandArea(
                                // D62：改为**拉起系统文件选择器**。
                                // 原来这里是 `data.importCsv(SAMPLE_CSV)` —— 直接吃内置样本，
                                // 用户根本没有选文件的机会。
                                onPickFile = { csvPicker.launch(arrayOf("*/*")) },
                                // D62：改为**真正写文件**。原来只弹 toast「已保存到所选位置」，
                                // 磁盘上什么都没有。
                                onDownloadTemplate = {
                                    templateSaver.launch(CourseSecDefaults.CSV_TEMPLATE_FILE_NAME)
                                },
                            )

                            ImportSource.BACKUP -> BackupExpandArea(
                                // D62：拉起文件选择器。原来直接 `data.restoreBackup(true)`，
                                // 布尔值写死 —— 等于「不选文件也当恢复成功」。
                                onPickFile = { backupPicker.launch(arrayOf("*/*")) },
                            )

                            ImportSource.EDU -> EduExpandArea(
                                state = state,
                                schoolName = pickedName ?: state.eduSchoolName,
                                needCaptcha = eduData.needCaptcha(pickedKey ?: ""),
                                onAccount = { state = state.copy(eduAccount = it) },
                                onCaptcha = { state = state.copy(eduCaptcha = it.take(4)) },
                                onRefreshCaptcha = {
                                    scope.launch {
                                        val img = eduData.fetchCaptcha(pickedKey ?: "")
                                        state = state.copy(
                                            eduCaptchaImage = img,
                                            eduCaptcha = "",
                                            eduError = if (img == null) {
                                                "取验证码失败，检查网络后重试"
                                            } else {
                                                null
                                            },
                                        )
                                    }
                                },
                                onSwitchSchool = { onNavigate(CourseSecRoutes.eduSchoolList("import")) },
                                onLogin = {
                                    scope.launch {
                                        state = state.copy(
                                            eduStep = EduStep.Loading,
                                            eduError = null,
                                            progressText = "正在连接教务系统…",
                                        )
                                        val outcome = eduData.login(
                                            schoolKey = pickedKey ?: "",
                                            account = state.eduAccount,
                                            // ★ 密码只在这一次调用里传出去，登录后立刻清空。
                                            //   不放进 ImportState、不写日志、不落盘（03 §1061）
                                            password = eduPass,
                                            captcha = state.eduCaptcha,
                                        )
                                        eduPass = ""
                                        state = when (outcome) {
                                            is EduLoginOutcome.Ok -> {
                                                val current = outcome.semesters
                                                    .firstOrNull { it.isCurrent }
                                                    ?: outcome.semesters.first()
                                                val pre = eduData.preview(
                                                    outcome.sessionId,
                                                    current.value,
                                                )
                                                applyEduPreviewTo(
                                                    state.copy(
                                                        eduStep = EduStep.Preview,
                                                        progressText = null,
                                                        eduSessionId = outcome.sessionId,
                                                        eduSemesters = outcome.semesters,
                                                        eduSemester = current.value,
                                                        eduCaptcha = "",
                                                    ),
                                                    pre,
                                                )
                                            }
                                            is EduLoginOutcome.Failed -> state.copy(
                                                eduStep = EduStep.Credentials,
                                                progressText = null,
                                                eduError = outcome.failure.reason,
                                                eduCooldownSec = outcome.cooldownSec,
                                                eduCaptcha = "",
                                            )
                                        }
                                    }
                                },
                                onPickSemester = pick@{ sem ->
                                    val sid = state.eduSessionId ?: return@pick
                                    scope.launch {
                                        state = state.copy(
                                            progressText = "正在拉取课表…",
                                            eduSemester = sem,
                                        )
                                        // 换学期只重拉课表，不重新登录（52 §2.3）
                                        val pre = eduData.preview(sid, sem)
                                        state = applyEduPreviewTo(
                                            state.copy(progressText = null),
                                            pre,
                                        )
                                    }
                                },
                                onToggleOverwrite = {
                                    state = state.copy(
                                        eduOverwriteConflicts = !state.eduOverwriteConflicts,
                                    )
                                },
                                onPickMode = { mode ->
                                    state = state.copy(eduImportMode = mode)
                                },
                                onToggleNewTimetable = {
                                    state = state.copy(
                                        eduCreateNewTimetable = !state.eduCreateNewTimetable,
                                    )
                                },
                                onCommit = commit@{ ->
                                    val sid = state.eduSessionId ?: return@commit
                                    scope.launch {
                                        state = state.copy(progressText = "正在写入…")
                                        val outcome = eduData.commit(
                                            sessionId = sid,
                                            mode = state.eduImportMode,
                                            createNewTimetable = state.eduCreateNewTimetable,
                                            semesterWeeks = state.eduPreview?.semesterWeeks ?: 0,
                                            overwriteConflicts = state.eduOverwriteConflicts,
                                        )
                                        state = when (outcome) {
                                            is ImportOutcome.Done -> {
                                                val written = outcome.result.successCount
                                                val total = state.eduPreview?.candidates?.size ?: written
                                                state.copy(
                                                    eduStep = EduStep.Done,
                                                    progressText = null,
                                                    eduWritten = written,
                                                    eduSkipped = (total - written).coerceAtLeast(0),
                                                    eduError = null,
                                                )
                                            }
                                            is ImportOutcome.Failed -> state.copy(
                                                progressText = null,
                                                eduError = outcome.reason,
                                            )
                                            is ImportOutcome.PartialReady ->
                                                state.copy(progressText = null)
                                        }
                                    }
                                },
                                pass = eduPass,
                                onPass = { eduPass = it },
                            )

                            ImportSource.MANUAL -> Unit
                        }
                    }
                }
            }

            // 说明卡：与上方间距 24dp（`17 §2.1` L77）。
            //
            // 外层 Column 是 `spacedBy(space4 = 12dp)`，它会在**每一对相邻子项**之间
            // 插 12dp —— 包括插在 `Spacer` 两侧。所以「先 spacedBy 12dp、再放一个
            // 12dp 的 Spacer」实测是 **36dp**（12 + 12 + 12），不是 24dp。
            //
            // 用 `padding(top = 12dp)` 承担差额：padding 属于元素自身，不会再被
            // spacedBy 包一层，于是 12(spacedBy) + 12(padding) = 24dp 正好。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Tokens.Dim.space4)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusMd))
                    .background(Tokens.Color.bgSubtle)
                    .padding(Tokens.Dim.space5),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // D61：提示图标由字符 `"i"` 改成矢量 `Glyph.Info`。
                // 原工程用的是 Material `Icons.Filled.Info`（实心圆 + 白 i），
                // 字符 `"i"` 在小字号下就是一根竖线，看不出是「提示」。
                GlyphIcon(
                    glyph = Glyph.Info,
                    size = Tokens.Dim.iconSm,
                    tint = Tokens.Color.textSecondary,
                    contentDescription = null,
                )
                // 间距 4dp（`space2`）：原工程 `AdapterNoteCard` 用的是 `t.space2`，
                // 图标与文字贴得比较近；原来这里是 `space3`（8dp），宽了一倍。
                Spacer(Modifier.width(Tokens.Dim.space2))
                Text(
                    text = "其他高校暂不适配",
                    style = Tokens.Type.caption.copy(fontWeight = FontWeight.Medium),
                    color = Tokens.Color.textSecondary,
                )
            }

            Spacer(Modifier.height(Tokens.Dim.space8))
        }

        // 进度遮罩
        if (state.showProgress) {
            ProgressOverlay(
                main = state.progressText.orEmpty(),
                sub = state.progressSubText ?: "请勿关闭页面",
            )
        }

        SecToast(
            text = state.toast,
            durationMs = 3000L,
            onDismiss = { state = state.copy(toast = null) },
        )
    }

    // 离开确认（仅解析中/写库中）
    if (state.leaveConfirm) {
        SecDialog(
            title = "导入尚未完成，确定离开？",
            body = "已写入的课程会保留，未完成的部分会被丢弃。",
            leftText = "继续导入",
            onLeft = { state = state.copy(leaveConfirm = false) },
            rightText = "离开",
            onRight = {
                state = state.copy(leaveConfirm = false)
                onClose()
            },
            onDismiss = { state = state.copy(leaveConfirm = false) },
            danger = true,
        )
    }

    // ── D63：备份恢复确认框（三按钮：取消 → 合并 → 覆盖全部数据）──────────
    //
    // 为什么必须有这一步：覆盖式恢复会**清空**本机所有课表/计划/待办后写入备份内容，
    // 事后只有「恢复前快照」能救回来（且回滚本身也可能失败）。
    // 读到文件就直接恢复，等于把最不可逆的操作做成了零确认。
    //
    // 按钮顺序沿用原工程 `DataManageScreen.kt:979-991` 的口径：
    // 「取消」放最左（避免被当成默认安全项顺手点掉）、「合并」中间常规色
    // （合并不丢数据，上红字会让人不敢用）、「覆盖全部数据」最右危险色。
    if (state.restoreConfirm) {
        SecDialog(
            title = "将从备份恢复",
            body = "「合并」只新增、不删除本地数据；「覆盖全部数据」会先清空本机的" +
                "课表、计划与待办，再写入备份内容。这一步无法撤销。",
            leftText = "取消",
            onLeft = {
                pendingRestoreBytes = null
                state = state.copy(restoreConfirm = false)
            },
            thirdText = "合并",
            onThird = {
                val bytes = pendingRestoreBytes
                pendingRestoreBytes = null
                state = state.copy(restoreConfirm = false)
                if (bytes != null) {
                    scope.launch {
                        state = state.copy(progressText = "正在合并…", progressSubText = "请勿关闭页面")
                        state = applyOutcome(
                            state,
                            data.restoreBackup(
                                bytes = bytes,
                                mode = RestoreMode.MERGE,
                                backupBeforeRestore = true,
                            ),
                        )
                    }
                }
            },
            rightText = "覆盖全部数据",
            onRight = {
                val bytes = pendingRestoreBytes
                pendingRestoreBytes = null
                state = state.copy(restoreConfirm = false)
                if (bytes != null) {
                    scope.launch {
                        state = state.copy(progressText = "正在覆盖…", progressSubText = "请勿关闭页面")
                        state = applyOutcome(
                            state,
                            data.restoreBackup(
                                bytes = bytes,
                                mode = RestoreMode.OVERWRITE,
                                backupBeforeRestore = true,
                            ),
                        )
                    }
                }
            },
            onDismiss = {
                pendingRestoreBytes = null
                state = state.copy(restoreConfirm = false)
            },
            danger = true,
        )
    }
}

/** 把数据层结果写进页面状态。 */
private fun applyOutcome(state: ImportState, outcome: ImportOutcome): ImportState = when (outcome) {
    is ImportOutcome.PartialReady -> state.copy(
        filePhase = ImportFilePhase.Partial,
        partial = outcome.partial,
        result = null,
        progressText = null,
    )
    is ImportOutcome.Done -> state.copy(
        filePhase = ImportFilePhase.Done,
        result = outcome.result,
        partial = null,
        progressText = null,
    )
    is ImportOutcome.Failed -> state.copy(
        filePhase = ImportFilePhase.Idle,
        progressText = null,
        toast = outcome.reason,
    )
}

/** 把教务预览结果写进状态（成功填计数与列表，失败写错误行）。 */
private fun applyEduPreviewTo(
    state: ImportState,
    outcome: EduPreviewOutcome,
): ImportState = when (outcome) {
    is EduPreviewOutcome.Ready -> state.copy(
        eduPreview = outcome,
        eduError = if (outcome.candidates.isEmpty()) "这个学期没有课，换个学期看看" else null,
        eduSemester = outcome.semester,
        // 「课表里已有课」的判据是**本地课程数**，不是 `existing > 0`。
        //
        // 2026-12-19 真机踩到：库里 22 门种子课，但教务这 17 门与它们判重键
        // 一条都对不上 → `existing == 0` → 模式选择被隐藏，
        // 用户看着「已有一张完整课表」的界面却选不了覆盖/新建。
        eduHasExistingCourses = outcome.localCourseCount > 0,
    )
    is EduPreviewOutcome.Failed -> state.copy(
        eduStep = EduStep.Credentials,
        eduPreview = null,
        eduError = outcome.failure.reason,
    )
}

// ── 来源行 ──────────────────────────────────────────────────────────────────

@Composable
private fun ImportSourceRow(
    source: ImportSource,
    expanded: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Tokens.Dim.listrowHeight2line)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = Tokens.Dim.space5, vertical = Tokens.Dim.space3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // D61：图标 —— 每个来源**各不同**，且去掉 40dp 底座。
        //
        // 原来这里是「40dp 圆角底座 + 居中一个字符 「≡」」，四个来源长得一模一样，
        // 用户完全无法靠图标区分「手动 / CSV / 备份 / 教务」。
        //
        // 原工程（`ui/page/ImportScreen.kt:121-131`）的做法是每种来源一个 Material 图标、
        // **24dp、无底座、`colorIconSecondary` 着色**（`Icon(spec.icon, tint = …,
        // modifier = Modifier.size(t.iconMd))`），图标与文字在同一水平线上。
        // 现按同一口径：`Glyph.Pencil` / `Glyph.List` / `Glyph.Calendar` / `Glyph.Settings`。
        GlyphIcon(
            glyph = when (source) {
                ImportSource.MANUAL -> Glyph.Pencil
                ImportSource.FILE -> Glyph.List
                ImportSource.BACKUP -> Glyph.Calendar
                ImportSource.EDU -> Glyph.Settings
            },
            size = Tokens.Dim.iconMd,
            tint = Tokens.Color.iconSecondary,
            contentDescription = null,
        )
        Spacer(Modifier.width(Tokens.Dim.space4))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = source.title,
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Tokens.Dim.space1))
            Text(
                text = source.subtitle,
                style = Tokens.Type.caption,
                color = Tokens.Color.textTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (source.tag != null) {
            Box(
                modifier = Modifier
                    .heightIn(min = TAG_HEIGHT)
                    .clip(RoundedCornerShape(Tokens.Dim.radiusXs))
                    .border(Tokens.Dim.borderWidth, Tokens.Color.primary, RoundedCornerShape(Tokens.Dim.radiusXs))
                    .padding(horizontal = Tokens.Dim.space2),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = source.tag, style = Tokens.Type.captionXs, color = Tokens.Color.primary)
            }
            Spacer(Modifier.width(Tokens.Dim.space2))
        }
        // `17 §行程表` L240：来源行箭头「**恒显示**」—— 它是「点进去」的指示，
        // 不是折叠箭头，所以不随展开状态翻转。
        //
        // 原来写成 `if (expanded) "⌄" else "›"` 是**错的**：
        // - 原工程 `ImportScreen.kt:1054` 无条件 `WkChevronRight(size = 20.dp)`；
        // - 规范 L240 明写「恒显示」，L106 要求 20dp 二级图标色。
        // 用 `⌄` 会让用户以为这里是就地展开/收起，而实际是切换到下一页。
        GlyphIcon(
            glyph = Glyph.ChevronRight,
            tint = Tokens.Color.iconSecondary,
            contentDescription = null,
        )
    }
}

// ── CSV 展开区 ──────────────────────────────────────────────────────────────

@Composable
private fun CsvExpandArea(onPickFile: () -> Unit, onDownloadTemplate: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Tokens.Color.bgSubtle)
            .padding(Tokens.Dim.space5),
        // 内部元素纵向间距 12dp（`17 §2.4` L112）。原来是 `space3`（8dp），少 1/3 ——
        // 展开区里有 5 类元素，挤在一起与「四个来源行各 72dp、留白充足」的观感不协调。
        verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4),
    ) {
        Text(
            text = "第 1 行必须是表头，7 列逗号分隔，依次为：",
            style = Tokens.Type.caption,
            color = Tokens.Color.textSecondary,
        )
        // 7 行列说明表。
        //
        // **整张表算一个元素**：规范 L117 只给「每行高 24dp」，没给行间距。
        // 所以必须包在内层 `Column` 里 —— 若把 7 个 `Row` 直接铺在外层 `Column`，
        // 外层 `spacedBy(12dp)` 会给每两行之间都插 12dp，
        // 7 行凭空多出 6×12 = 72dp，整张表被拉散成「七段独立文字」。
        Column(modifier = Modifier.fillMaxWidth()) {
            CSV_COLUMN_HINTS.forEach { (no, name, sample) ->
                Row(modifier = Modifier.heightIn(min = COLUMN_ROW_HEIGHT)) {
                    Text(
                        text = "$no",
                        style = Tokens.Type.captionXs,
                        color = Tokens.Color.textTertiary,
                        modifier = Modifier.width(COLUMN_NO_WIDTH),
                    )
                    Text(
                        text = name,
                        style = Tokens.Type.captionXs,
                        color = Tokens.Color.textSecondary,
                        modifier = Modifier.width(COLUMN_NAME_WIDTH),
                    )
                    Text(
                        text = sample,
                        style = Tokens.Type.captionXs,
                        color = Tokens.Color.textTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Text(
            text = "前 5 列必填。周次可写 1-16 / 1,3,5 / 1-8,10；单双周另起一列写「单周」「双周」或「全周」。",
            style = Tokens.Type.captionXs,
            color = Tokens.Color.textTertiary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space4)) {
            SecPrimaryButton(text = "下载模板", onClick = onDownloadTemplate)
            SecOutlineButton(text = "选择 CSV 文件", onClick = onPickFile)
        }
        Text(
            text = "仅支持 .csv；保存模板后按表头填，再用左侧按钮导入。",
            style = Tokens.Type.captionXs,
            color = Tokens.Color.textTertiary,
        )
    }
}

// ── 备份展开区 ──────────────────────────────────────────────────────────────

@Composable
private fun BackupExpandArea(onPickFile: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Tokens.Color.bgSubtle)
            .padding(Tokens.Dim.space5),
        // 与 CSV 展开区同一套骨架：四周 16dp、纵向 12dp（`17 §2.4` L112）。
        verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4),
    ) {
        Text(
            text = "只从 .bak 备份恢复。注意：会覆盖当前的课表、计划与待办。",
            style = Tokens.Type.caption,
            color = Tokens.Color.textSecondary,
        )
        SecPrimaryButton(text = "选择备份文件", onClick = onPickFile)
    }
}

// ── 教务展开区（四步共用）──────────────────────────────────────────────────

/**
 * 教务展开区（四个步骤共用一区，`17 §2.6`）。
 *
 * ## 元素清单（与规范逐条对应）
 *
 * | 序 | 规范元素 | 本实现 |
 * |---|---|---|
 * | 1 | 已选学校行 + 「换一所」 | ✔ 左侧校名限单行，右侧主色文字 |
 * | 2 | 状态说明条（四句文案随步骤变） | ✔ [khiEduStatusText] |
 * | 3 | 无网络提示行 | 与错误行同位置（取码/登录失败都往这里写） |
 * | 4 | 学号输入框（高 56dp） | ✔ |
 * | 5 | 密码输入框（圆点遮蔽） | ✔ `SecTextField(masked = true)` |
 * | 6 | 验证码行（图 120x60 可点换码 + 输入 + 「换一张」） | ✔ 仅 `needCaptcha` 时 |
 * | 7 | 错误行（12sp 危险色，仅失败时） | ✔ |
 * | 8 | 主按钮（登录中/冷却中改文案并置灰） | ✔ |
 * | 9 | 学期切换行（仅预览/完成态） | ✔ |
 * | 10 | 学期胶囊（横向可滚，选中主色底 + 反色字） | ✔ 仅预览态可点 |
 * | 11 | 预览计数行「N 门课程 · 共 M 周」 | ✔ |
 * | 12 | 分类摘要行（为 0 的段不显示；有冲突警示色） | ✔ |
 * | 13 | 预览列表（最多 6 行，左 72dp 时段） | ✔ |
 * | 14 | 溢出提示「还有 N 门…」 | ✔ |
 * | 15 | 空学期 / 全部已存在提示 + 置灰按钮 | ✔ |
 * | 16 | 确认按钮「确认导入 N 门」 | ✔ N 为真正会写入的条数 |
 *
 * ## 密码为什么从外部传入
 *
 * 本函数收 [pass] / [onPass]，而不是从 [state] 读密码 ——
 * `03 §1061` 要求「只存 Cookie 不存密码」，所以密码不进 `ImportState`。
 * 调用方在登录请求发出后立刻把它置空。
 */
@Composable
private fun EduExpandArea(
    state: ImportState,
    schoolName: String?,
    needCaptcha: Boolean,
    onAccount: (String) -> Unit,
    onCaptcha: (String) -> Unit,
    onRefreshCaptcha: () -> Unit,
    onSwitchSchool: () -> Unit,
    onLogin: () -> Unit,
    onPickSemester: (String) -> Unit,
    onToggleOverwrite: () -> Unit,
    /** 选导入模式（2026-12-19：覆盖整表 / 增量跳过 / 增量替换）。 */
    onPickMode: (com.workspace.timetable.system.edu.EduImportMode) -> Unit,
    /** 切换「新建课表导入」。 */
    onToggleNewTimetable: () -> Unit,
    onCommit: () -> Unit,
    pass: String,
    onPass: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Tokens.Color.bgSubtle)
            .padding(Tokens.Dim.space5),
        // 与 CSV / 备份展开区同一套骨架：四周 16dp、纵向 12dp。
        //
        // 依据不是「三区应该长得一样」这种审美判断，而是原项目**只有一个**
        // `ExpandArea` 函数：`ImportScreen.kt:1102` 的
        // `verticalArrangement = Arrangement.spacedBy(t.space4)`，
        // `when (spec.key)` 在它**内部**分支。三个来源展开时走的是同一个 Column。
        // 所以「CSV 12dp、教务 8dp」在原项目里不存在。
        verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space4),
    ) {
        // ── 1) 已选学校行 ────────────────────────────────────────────
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = schoolName ?: "未选择学校",
                style = Tokens.Type.bodyMedium,
                color = Tokens.Color.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "换一所",
                style = Tokens.Type.caption.copy(fontWeight = FontWeight.Medium),
                color = Tokens.Color.primary,
                modifier = Modifier
                    .clickable(onClick = onSwitchSchool)
                    .padding(horizontal = Tokens.Dim.space2, vertical = Tokens.Dim.space1),
            )
        }

        // ── 2) 状态说明条 ────────────────────────────────────────────
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space4),
        ) {
            Text(
                text = khiEduStatusText(state),
                style = Tokens.Type.caption,
                color = Tokens.Color.textSecondary,
            )
        }

        // ── 7) 错误行（放在输入框上方：先看到原因，再改输入） ────────
        val err = state.eduError
        if (err != null) {
            Text(
                text = err,
                style = Tokens.Type.caption,
                color = Tokens.Color.danger,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Tokens.Dim.radiusSm))
                    .background(Tokens.Color.dangerSoft)
                    .padding(horizontal = Tokens.Dim.space3, vertical = Tokens.Dim.space2),
            )
        }

        // ── 4~8) 凭据态 ──────────────────────────────────────────────
        if (state.eduStep == EduStep.Credentials || state.eduStep == EduStep.None) {
            SecTextField(
                label = "学号",
                value = state.eduAccount,
                onValueChange = onAccount,
                placeholder = "教务系统的学号",
            )
            SecTextField(
                label = "密码",
                value = pass,
                onValueChange = onPass,
                placeholder = "登录密码",
                masked = true,
            )
            if (needCaptcha) {
                EduCaptchaRow(
                    image = state.eduCaptchaImage,
                    value = state.eduCaptcha,
                    onValue = onCaptcha,
                    onRefresh = onRefreshCaptcha,
                )
            }
            val cooling = state.eduCooldownSec > 0
            SecPrimaryButton(
                text = when {
                    state.eduStep == EduStep.Loading -> "正在登录…"
                    cooling -> "冷却中 ${state.eduCooldownSec} 秒"
                    else -> "登录并预览"
                },
                onClick = onLogin,
                enabled = state.eduStep != EduStep.Loading && !cooling,
            )
        }

        // ── 9~16) 预览态与完成态 ─────────────────────────────────────
        if (state.eduStep == EduStep.Preview || state.eduStep == EduStep.Done) {
            val p = state.eduPreview
            if (p != null) {
                if (state.eduSemesters.isNotEmpty()) {
                    EduSemesterRow(
                        semesters = state.eduSemesters,
                        selected = state.eduSemester,
                        // 仅预览态可点（`17 §2.6` 第 10 项）
                        onPick = if (state.eduStep == EduStep.Preview) onPickSemester else null,
                    )
                }
                // 11) 预览计数行
                Text(
                    text = "${p.candidates.size} 门课程 · 共 ${p.semesterWeeks} 周",
                    style = Tokens.Type.body,
                    color = Tokens.Color.textPrimary,
                )
                // 12) 分类摘要行
                EduSummaryLine(p)
                // 13) 预览列表：最多 6 行
                if (p.candidates.isNotEmpty()) {
                    p.candidates.take(6).forEach { EduPreviewRow(it) }
                    // 14) 溢出提示
                    if (p.candidates.size > 6) {
                        Text(
                            text = "还有 ${p.candidates.size - 6} 门…",
                            style = Tokens.Type.caption,
                            color = Tokens.Color.textTertiary,
                        )
                    }
                }

                if (state.eduStep == EduStep.Preview) {
                    // ── 导入模式（2026-12-19 用户需求）──────────────────────
                    //
                    // 用户原话：
                    // > 「是否能选择覆盖原课表还是新建课表导入？」
                    // > 「跳过原课表相同课程的课程不导入，但是原课表不相同的课程
                    // >  （包括地点，上课时间不相同也算）的才导入」
                    //
                    // 三个模式三行，用复选框而不是开关（同 `SecCheckRow` 的既有理由：
                    // 这是一次性选择，不是持久设置）。单选行为用「点了就换选中项」表达。
                    //
                    // 只在**已有课程**时显示模式选择：首次导入没有「旧课表」这个概念，
                    // 三个模式的结果完全一样（全都写进去），显示出来只会让人犹豫。
                    if (state.eduHasExistingCourses) {
                        Text(
                            text = "导入方式",
                            style = Tokens.Type.caption.copy(fontWeight = FontWeight.Medium),
                            color = Tokens.Color.textSecondary,
                        )
                        // ── 写在最前：它决定下面三档还有没有意义 ──────────
                        //
                        // 勾了「导入到一张新课表」之后，新表是空的，
                        // 三档模式管的是「遇到重复怎么办」—— 空表里没有重复，
                        // 三档的结果完全一样。所以下面三档要**禁用**，否则用户会以为
                        // 选了「覆盖整张课表」有意义，而它实际清的只是那张空新表。
                        SecCheckRow(
                            title = "导入到一张新课表",
                            desc = "原课表完全不动，新建一张放这次导入的课程",
                            checked = state.eduCreateNewTimetable,
                            onCheckedChange = { onToggleNewTimetable() },
                        )
                        // 三档在新建课表时禁用（新表为空，无重复可处理）
                        val modeEnabled = !state.eduCreateNewTimetable
                        SecCheckRow(
                            title = "增量导入 · 替换变化",
                            desc = if (modeEnabled) {
                                "同名的课若换了教室或老师就更新；完全一样的不重复导入"
                            } else {
                                "新表是空的，没有需要替换的旧课"
                            },
                            checked = state.eduImportMode ==
                                com.workspace.timetable.system.edu.EduImportMode.MERGE_REPLACE,
                            enabled = modeEnabled,
                            onCheckedChange = {
                                onPickMode(
                                    com.workspace.timetable.system.edu.EduImportMode.MERGE_REPLACE,
                                )
                            },
                        )
                        SecCheckRow(
                            title = "增量导入 · 只加新课程",
                            desc = if (modeEnabled) {
                                "已有的课一律不动（教室变了也不更新）"
                            } else {
                                "新表是空的，全部课程都会写入"
                            },
                            checked = state.eduImportMode ==
                                com.workspace.timetable.system.edu.EduImportMode.MERGE_SKIP,
                            enabled = modeEnabled,
                            onCheckedChange = {
                                onPickMode(
                                    com.workspace.timetable.system.edu.EduImportMode.MERGE_SKIP,
                                )
                            },
                        )
                        SecCheckRow(
                            title = "覆盖整张课表",
                            desc = if (modeEnabled) {
                                "先清空当前课表的全部课程，再按教务重建（手动改过的会没）"
                            } else {
                                "新表是空的，不需要覆盖"
                            },
                            checked = state.eduImportMode ==
                                com.workspace.timetable.system.edu.EduImportMode.OVERWRITE_ALL,
                            enabled = modeEnabled,
                            onCheckedChange = {
                                onPickMode(
                                    com.workspace.timetable.system.edu.EduImportMode.OVERWRITE_ALL,
                                )
                            },
                        )
                    }
                    if (p.conflicts > 0) {
                        SecCheckRow(
                            title = "覆盖这 ${p.conflicts} 处冲突",
                            desc = "勾选后先删掉占格的旧课再写入；不勾则跳过冲突",
                            checked = state.eduOverwriteConflicts,
                            onCheckedChange = { onToggleOverwrite() },
                        )
                    }
                    // ── 预计写入数 ─────────────────────────────────────
                    //
                    // 三种模式的「会写多少」完全不同，不能只显示 `importable`
                    // （详见 eduWillWrite 的 KDoc，那里记了两次真机修正）
                    val willWrite = eduWillWrite(
                        mode = state.eduImportMode,
                        createNewTimetable = state.eduCreateNewTimetable,
                        total = p.candidates.size,
                        importable = p.importable,
                        conflicts = p.conflicts,
                        overwriteConflicts = state.eduOverwriteConflicts,
                    )
                    if (willWrite == 0) {
                        // 15) 空学期 / 全部已存在
                        Text(
                            text = khiEduEmptyHint(p),
                            style = Tokens.Type.caption,
                            color = Tokens.Color.textTertiary,
                        )
                    }
                    // 16) 确认按钮
                    SecPrimaryButton(
                        text = if (state.eduCreateNewTimetable) {
                            "新建课表并导入 $willWrite 门"
                        } else {
                            "确认导入 $willWrite 门"
                        },
                        onClick = onCommit,
                        enabled = willWrite > 0,
                    )
                } else {
                    // 完成态：展示实际写入与跳过数
                    Text(
                        text = if (state.eduSkipped > 0) {
                            "已导入 ${state.eduWritten} 门，${state.eduSkipped} 门已存在已跳过"
                        } else {
                            "已导入 ${state.eduWritten} 门"
                        },
                        style = Tokens.Type.bodyMedium,
                        color = Tokens.Color.textPrimary,
                    )
                }
            }
        }
    }
}

/** 状态说明条文案（`17 §2.6` 四句 + 完成态两句）。 */
private fun khiEduStatusText(state: ImportState): String = when (state.eduStep) {
    EduStep.Loading -> "正在连接教务系统…"
    EduStep.Preview -> "以下是从教务拉到的课程，确认后才会写进课表。"
    EduStep.Done -> {
        // 覆盖整表是破坏性的：必须说明原课表被清空，否则用户以为旧课还在
        val prefix = when {
            state.eduCreateNewTimetable -> "已新建课表并导入"
            state.eduImportMode ==
                com.workspace.timetable.system.edu.EduImportMode.OVERWRITE_ALL ->
                "已清空原课表并重新导入"
            else -> "已导入"
        }
        if (state.eduSkipped > 0) {
            "$prefix ${state.eduWritten} 门课程，${state.eduSkipped} 门已存在已跳过。"
        } else {
            "$prefix ${state.eduWritten} 门课程。"
        }
    }
    else -> "用教务系统的学号和密码登录，登录后先预览、确认无误再写入课表。"
}

/** 空学期 / 全部已存在时的提示。 */
private fun khiEduEmptyHint(p: EduPreviewOutcome.Ready): String = when {
    p.candidates.isEmpty() -> "这个学期没有课，换个学期看看"
    p.importable == 0 && p.conflicts == 0 -> "这些课都已在课表里，无需重复导入"
    else -> "没有可导入的课程"
}


/**
 * 验证码行：图（120×60，可点换码）+ 输入框 + 「换一张」。
 *
 * 图片是 JPEG 字节（正方返回 `image/jpeg`，实测 80×40，约 2 KB），
 * 用 `BitmapFactory.decodeByteArray` 解码后交给 Compose 的 `Image`。
 * `remember(image)` 的键是字节数组引用 —— 每次换码都是新的 ByteArray 实例，
 * 所以会重新解码。
 */
@Composable
private fun EduCaptchaRow(
    image: ByteArray?,
    value: String,
    onValue: (String) -> Unit,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3),
    ) {
        Box(
            modifier = Modifier
                .width(120.dp)
                .height(60.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Tokens.Color.bgSurface)
                .clickable(onClick = onRefresh),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = remember(image) {
                image?.let {
                    runCatching {
                        android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size)
                    }.getOrNull()
                }
            }
            if (bmp != null) {
                androidx.compose.foundation.Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "验证码，点击换一张",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = "点击取码",
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            SecTextField(
                label = "验证码",
                value = value,
                onValueChange = onValue,
                placeholder = "图片里的 4 位",
                maxLength = 4,
            )
        }
        Text(
            text = "换一张",
            style = Tokens.Type.caption.copy(fontWeight = FontWeight.Medium),
            color = Tokens.Color.primary,
            modifier = Modifier
                .clickable(onClick = onRefresh)
                .padding(horizontal = Tokens.Dim.space2, vertical = Tokens.Dim.space1),
        )
    }
}

/** 学期切换行：标题 + 横向可滚的胶囊序列。 */
@Composable
private fun EduSemesterRow(
    semesters: List<EduSemesterOption>,
    selected: String,
    onPick: ((String) -> Unit)?,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Tokens.Dim.space2),
    ) {
        Text(
            text = "学期",
            style = Tokens.Type.body,
            color = Tokens.Color.textSecondary,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space2),
        ) {
            for (s in semesters) {
                val isSelected = s.value == selected
                Text(
                    text = s.label,
                    style = Tokens.Type.caption,
                    color = if (isSelected) Tokens.Color.onAccent else Tokens.Color.textTertiary,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (isSelected) Tokens.Color.primary else Tokens.Color.bgSurface)
                        .then(if (onPick != null) Modifier.clickable { onPick(s.value) } else Modifier)
                        .padding(horizontal = Tokens.Dim.space2, vertical = Tokens.Dim.space1),
                )
            }
        }
    }
}

/** 分类摘要行：为 0 的段不显示；有冲突时警示色。 */
@Composable
private fun EduSummaryLine(p: EduPreviewOutcome.Ready) {
    val parts = buildList {
        if (p.importable > 0) add("可导入 ${p.importable} 门")
        if (p.existing > 0) add("${p.existing} 门已存在")
        if (p.conflicts > 0) add("${p.conflicts} 处冲突")
    }
    if (parts.isEmpty()) return
    Text(
        text = parts.joinToString(" · "),
        style = Tokens.Type.caption,
        color = if (p.conflicts > 0) Tokens.Color.warning else Tokens.Color.textTertiary,
    )
}

/** 预览列表的一行：左侧时段（72dp）· 课名 · 右侧状态或地点。 */
@Composable
private fun EduPreviewRow(c: EduCandidate) {
    val dayName = when (c.dayOfWeek) {
        1 -> "周一"; 2 -> "周二"; 3 -> "周三"; 4 -> "周四"
        5 -> "周五"; 6 -> "周六"; 7 -> "周日"; else -> "周?"
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "$dayName ${c.startPeriod}-${c.endPeriod}",
            style = Tokens.Type.caption,
            color = Tokens.Color.textTertiary,
            maxLines = 1,
            modifier = Modifier.width(72.dp),
        )
        Text(
            text = c.name,
            style = Tokens.Type.caption,
            color = if (c.status == EduCandidateStatus.Existing) {
                Tokens.Color.textTertiary
            } else {
                Tokens.Color.textPrimary
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = when (c.status) {
                EduCandidateStatus.Existing -> "已存在"
                EduCandidateStatus.Conflict -> "冲突"
                EduCandidateStatus.New -> c.location
            },
            style = Tokens.Type.caption,
            color = Tokens.Color.textTertiary,
            maxLines = 1,
            modifier = Modifier.width(88.dp),
        )
    }
}

// ── 结果卡 / 部分失败卡 ────────────────────────────────────────────────────

@Composable
private fun ResultCard(
    title: String,
    body: String?,
    failures: List<ImportFailure>,
    totalFailures: Int,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    primaryText: String,
    onPrimary: () -> Unit,
    secondaryText: String,
    onSecondary: () -> Unit,
) {
    SecCard(padding = Tokens.Dim.space6) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                style = Tokens.Type.title.copy(fontWeight = FontWeight.SemiBold),
                color = Tokens.Color.textPrimary,
            )
            if (body != null) {
                Spacer(Modifier.height(Tokens.Dim.space2))
                Text(
                    text = body,
                    style = Tokens.Type.caption,
                    color = Tokens.Color.textTertiary,
                )
            }

            // 失败行明细
            if (failures.isNotEmpty()) {
                Spacer(Modifier.height(Tokens.Dim.space5))
                Text(
                    text = "失败行明细",
                    style = Tokens.Type.caption.copy(fontWeight = FontWeight.Medium),
                    color = Tokens.Color.textTertiary,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Tokens.Dim.space2))
                failures.forEach { failure ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = FAIL_ROW_HEIGHT),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = failure.lineNo?.toString() ?: "—",
                            style = Tokens.Type.caption.copy(fontWeight = FontWeight.Medium),
                            color = Tokens.Color.danger,
                            modifier = Modifier.width(FAIL_LINE_WIDTH),
                        )
                        Text(
                            text = failure.reason,
                            style = Tokens.Type.caption,
                            color = Tokens.Color.textTertiary,
                        )
                    }
                }
                // 超过 5 条时出现展开/收起
                if (totalFailures > CourseSecDefaults.FAIL_LIST_PREVIEW) {
                    Text(
                        text = if (expanded) "收起" else "展开全部 $totalFailures 条",
                        style = Tokens.Type.caption,
                        color = Tokens.Color.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = Tokens.Dim.touchMin)
                            .clickable(onClick = onToggleExpand)
                            .padding(vertical = Tokens.Dim.space3),
                    )
                }
            }

            Spacer(Modifier.height(Tokens.Dim.space4))
            Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Dim.space3)) {
                SecPrimaryButton(text = primaryText, onClick = onPrimary)
                SecOutlineButton(text = secondaryText, onClick = onSecondary)
            }
        }
    }
}

// ── 进度遮罩 ────────────────────────────────────────────────────────────────

@Composable
private fun ProgressOverlay(main: String, sub: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.Color.bgScrim),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(PROGRESS_CARD_WIDTH)
                .clip(RoundedCornerShape(Tokens.Dim.radiusLg))
                .background(Tokens.Color.bgSurface)
                .padding(Tokens.Dim.space6),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 环形进度位（不显示百分比，17 §4.3）
            //
            // ── D40：补「不定进度环」的旋转（原项目 `RingComponents.kt:257-266`）──
            //
            // 原项目：整环 1.0s 线性旋转（`infiniteRepeatable(tween(1000, LinearEasing),
            // RepeatMode.Restart)`，0 → 360）；导入页该位置传 `progress = null` 表示不定进度。
            // 修复前这里是**静态描边圆**（`Box.size(ringSize).border(...)`），
            // 既无旋转也无扫描 —— 用户会以为卡死。
            //
            // 实现：用 `rotate` 修饰符转一个「缺口环」——整环旋转在视觉上等于不动，
            // 所以必须画成有一段的弧才看得出在转（原项目也是画扫描弧，不是转整圆）。
            // 令牌是 @Composable 访问器；Canvas 的 DrawScope lambda 不是组合上下文，
            // 必须先在外层取成局部值再进绘图作用域。
            val trackRingColor = Tokens.Color.primary15
            val arcRingColor = Tokens.Color.primary
            val ringSizeDp = Tokens.Dim.ringSize
            val ringStrokeDp = Tokens.Dim.ringStroke
            val spin = rememberInfiniteTransition(label = "import-ring-spin")
            val angle by spin.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1000, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
                label = "import-ring-angle",
            )
            Canvas(
                modifier = Modifier
                    .size(ringSizeDp)
                    .rotate(angle),
            ) {
                val stroke = ringStrokeDp.toPx()
                // 轨道：整圈浅色
                drawArc(
                    color = trackRingColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                // 扫描弧：约 1/4 圈主色，随角度整体旋转
                drawArc(
                    color = arcRingColor,
                    startAngle = -90f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(stroke / 2f, stroke / 2f),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
            Spacer(Modifier.height(Tokens.Dim.space4))
            Text(text = main, style = Tokens.Type.body, color = Tokens.Color.textPrimary)
            Spacer(Modifier.height(Tokens.Dim.space1))
            Text(text = sub, style = Tokens.Type.caption, color = Tokens.Color.textTertiary)
        }
    }
}

/**
 * 「下载模板」写出的 CSV 正文（D62）。
 *
 * **必须以 BOM（`\uFEFF`）开头**：Excel 打开无 BOM 的 CSV 会按系统 ANSI 解中文，
 * 「课程名 / 星期 / 开始节次」这些表头会变成乱码。这与导出 CSV 的口径（TS-11）一致。
 *
 * 内容取原工程 `ui/page/ImportScreen.kt:1207-1210` 的同一份模板。
 */
private const val CSV_TEMPLATE_TEXT =
    "\uFEFF课程名,星期,开始节次,结束节次,周次,地点,教师\n" +
        "高等数学,周一,1,2,1-16,教三401,王老师\n" +
        "大学英语,周三,3,4,1-16,教二201,李老师\n"

/**
 * 从 `content://` URI 读文本（D62）。
 *
 * 读不到（文件被移走、权限失效、内容不是文本）返回 null，由调用点给用户一句人话。
 * 按 UTF-8 解：CSV 模板本身带 BOM，`String` 解码后 BOM 会变成首字符
 * `\uFEFF`，`CsvImport` 侧会自行跳过（`CsvParser` 已处理 BOM）。
 */
private fun readTextFromUri(context: Context, uri: android.net.Uri): String? = runCatching {
    context.contentResolver.openInputStream(uri)?.use { input: InputStream ->
        input.readBytes().toString(Charsets.UTF_8)
    }
}.getOrNull()

private val ICON_BASE = 40.dp
private val TAG_HEIGHT = 20.dp
private val COLUMN_ROW_HEIGHT = 24.dp
private val COLUMN_NO_WIDTH = 24.dp
private val COLUMN_NAME_WIDTH = 72.dp
private val FAIL_ROW_HEIGHT = 32.dp
private val FAIL_LINE_WIDTH = 72.dp
private val PROGRESS_CARD_WIDTH = 280.dp
