/*
 * FlymeFreeform — 通用页：日志中心（二级页）。
 *
 * 只显示 App 进程自己的记录：system_server / SystemUI 的日志在 logcat 里对普通应用不可见，
 * 那边的内容仍然只能在 LSPosed 面板的模块日志里看。这一点写在页面上，避免用户以为导出的就是全部。
 */

package io.github.mangi.flymefreeform.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.diagnostics.DiagnosticsLog
import io.github.mangi.flymefreeform.diagnostics.LogReport
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiIcon
import io.github.mangi.flymefreeform.ui.coui.CouiSection
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 预览行数：够看清一次操作前后的因果，又不至于让页面变成一墙文字。 */
private const val PREVIEW_LINES = 200

/**
 * @author bomo 日志中心。
 *
 * 刷新用「重新读一次文件」而不是观察某个流：日志由多个回调线程写入，这里只关心「现在文件里是什么」，
 * 用户点一下刷新就是最新的，省掉一套监听与失效通知。
 */
@Composable
internal fun LogCenterScreen(
    state: FrameworkConnectionState,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var revision by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    val lines = remember(revision) { DiagnosticsLog.tail(PREVIEW_LINES) }
    val sizeKb = remember(revision) { DiagnosticsLog.totalBytes() / 1024 }

    val exportLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("text/plain"),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val text = LogReport.build(context, state)
            val ok =
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(text.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
            status =
                context.getString(
                    if (ok) R.string.log_export_done else R.string.log_export_failed,
                )
        }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier.padding(top = 8.dp, start = 8.dp).size(48.dp).clip(CircleShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            CouiIcon(icon = Icons.AutoMirrored.Rounded.ArrowBack)
        }
        CouiSection(title = stringResource(R.string.log_center_title)) {
            CardListGroup {
                item {
                    CouiArrow(
                        icon = Icons.Rounded.FileUpload,
                        title = stringResource(R.string.log_export_title),
                        summary = stringResource(R.string.log_export_summary),
                        onClick = { exportLauncher.launch(defaultLogFileName()) },
                    )
                }
                item {
                    CouiArrow(
                        icon = Icons.Rounded.Refresh,
                        title = stringResource(R.string.log_refresh_title),
                        summary = stringResource(R.string.log_refresh_summary),
                        valueText = stringResource(R.string.log_size_value, sizeKb),
                        onClick = {
                            revision++
                            status = null
                        },
                    )
                }
                item {
                    CouiArrow(
                        icon = Icons.Rounded.DeleteOutline,
                        title = stringResource(R.string.log_clear_title),
                        summary = stringResource(R.string.log_clear_summary),
                        onClick = {
                            DiagnosticsLog.clear()
                            revision++
                            status = context.getString(R.string.log_clear_done)
                        },
                    )
                }
            }
        }
        CouiSection(title = stringResource(R.string.log_preview_title, PREVIEW_LINES)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text =
                        lines.ifEmpty { listOf(context.getString(R.string.log_empty)) }
                            .joinToString("\n"),
                    fontSize = 11.sp,
                    // 日志是对齐着读的：等宽字体能让时间戳与代码列成一条线。
                    fontFamily = FontFamily.Monospace,
                    color = COUITheme.colorScheme.labelSecondary,
                )
            }
        }
        status?.let { text ->
            CouiSection(title = stringResource(R.string.log_status_title)) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(text = text, color = COUITheme.colorScheme.labelSecondary)
                    Text(
                        text = stringResource(R.string.log_hook_hint),
                        fontSize = 11.sp,
                        color = COUITheme.colorScheme.labelSecondary,
                    )
                }
            }
        }
    }
}

/** 默认文件名：带日期时间，连着导几份也不会互相覆盖。 */
private fun defaultLogFileName(): String =
    "flymefreeform-log-${SimpleDateFormat("MMdd-HHmm", Locale.US).format(Date())}.txt"
