package io.github.mangi.flymefreeform.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.SettingsBackup
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiInfo
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * @author bomo 通用页：配置备份与恢复。
 *
 * 用系统文件选择器（SAF）而不是自己建目录：用户想放哪就放哪，
 * 模块也不需要申请存储权限（Android 11 起 `WRITE_EXTERNAL_STORAGE` 已无意义）。
 *
 * 导出读的是 `state.settings`（就是界面上显示的这份），恢复只回调一个快照出去 ——
 * 落盘与下发仍由仓库唯一通路负责，这里不碰 SharedPreferences。
 */
@Composable
internal fun BackupCard(
    state: FrameworkConnectionState,
    onRestore: (ModuleSettingsSnapshot) -> Unit,
) {
    val context = LocalContext.current
    var status by remember { mutableStateOf<String?>(null) }
    val enabled = state.canChangeSettings

    val createLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("text/plain"),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val export =
                SettingsBackup.export(
                    settings = state.settings,
                    timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()),
                )
            val ok =
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(export.text.toByteArray(Charsets.UTF_8))
                    } != null
                }.getOrDefault(false)
            status =
                if (ok) {
                    context.getString(R.string.backup_export_done, export.keys)
                } else {
                    context.getString(R.string.backup_export_failed)
                }
        }
    val openLauncher =
        rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            val text =
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        stream.readBytes().toString(Charsets.UTF_8)
                    }
                }.getOrNull()
            val parsed = text?.let { runCatching { SettingsBackup.decode(it) }.getOrNull() }
            if (parsed == null) {
                status = context.getString(R.string.backup_import_failed)
                return@rememberLauncherForActivityResult
            }
            onRestore(parsed.settings)
            status = context.getString(R.string.backup_import_done, parsed.keys)
        }

    CouiCardGroup(title = stringResource(R.string.category_backup_title)) {
        item {
            CouiArrow(
                icon = Icons.Rounded.UploadFile,
                title = stringResource(R.string.backup_export_title),
                summary = stringResource(R.string.backup_export_summary),
                enabled = enabled,
                onClick = { createLauncher.launch(defaultBackupFileName()) },
            )
        }
        item {
            CouiArrow(
                icon = Icons.Rounded.FileDownload,
                title = stringResource(R.string.backup_import_title),
                summary = stringResource(R.string.backup_import_summary),
                enabled = enabled,
                onClick = { openLauncher.launch(arrayOf("text/plain", "*/*")) },
            )
        }
        status?.let { text ->
            item {
                CouiInfo(
                    icon = Icons.Rounded.Info,
                    title = stringResource(R.string.backup_status_title),
                    summary = text,
                    // 导出/导入结果就是这一行的正文，必须一直显示。
                    summaryPinned = true,
                )
            }
        }
    }
}

/** 默认文件名：带日期，导多份时不会互相覆盖。 */
private fun defaultBackupFileName(): String =
    "flymefreeform-settings-${SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())}.txt"
