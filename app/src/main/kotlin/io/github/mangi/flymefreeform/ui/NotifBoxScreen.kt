/*
 * FlymeFreeform — 通知域：通知收纳箱（COUI 17 重写）。
 *
 * 入口只报条数，「有没有东西」一眼就知道；真正的列表在二级页里。
 * 只读我们自己的那份 `Settings.Global` 值，不碰系统通知库：列表里能做的只有「点开应用」。
 * 外观换成 CouiPage（顶栏自带返回）+ 操作卡 + 列表卡，条目仍是原来的 Arrow 行（正文常驻）。
 */

package io.github.mangi.flymefreeform.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import io.github.mangi.flymefreeform.config.NotifBox
import io.github.mangi.flymefreeform.config.NotifBoxEntry
import io.github.mangi.flymefreeform.config.SharedSettings
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPage
import io.github.mangi.flymefreeform.ui.coui.CouiSection
import io.github.mangi.flymefreeform.ui.coui.isWideWindow
import io.github.suqi8.coui.kmp.basic.SnackbarDuration
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.SnackbarResult
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/** 清空后的撤销窗口：5 秒。 */
private const val UNDO_WINDOW_MS = 5_000L

/** 收纳箱里一行的图标：不给每个应用取图标，统一用收件箱，省得为一张缩略图去查包。 */
private val BOX_ICON = Icons.Rounded.Inbox

/**
 * @author bomo 通知收纳箱入口（P4-D）。
 */
@Composable
internal fun NotifBoxCard(onNavigateToNotifBox: () -> Unit) {
    val context = LocalContext.current
    val count = SharedSettings.readNotificationBox(context).size
    CouiCardGroup {
        item {
            CouiArrow(
                icon = BOX_ICON,
                title = stringResource(R.string.notif_box_row_title),
                summary = stringResource(R.string.notif_box_row_summary),
                valueText = stringResource(R.string.notif_box_count_value, count),
                onClick = onNavigateToNotifBox,
            )
        }
    }
}

/**
 * @author bomo 通知收纳箱（二级页）。
 *
 * 只读我们自己的那份 `Settings.Global` 值，不碰系统通知库：列表里能做的只有「点开应用」。
 * 清空要请 SystemUI 代写（模块 App 没有 `WRITE_SECURE_SETTINGS`），所以点完是异步的，
 * 用一次刷新收口。
 */
@Composable
internal fun NotifBoxScreen(
    apps: List<InstalledLauncherApp>,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var entries by remember { mutableStateOf(SharedSettings.readNotificationBox(context)) }
    var status by remember { mutableStateOf<String?>(null) }
    var undoPending by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val labels = remember(apps) { apps.associate { it.component.packageName to it.label } }

    CouiPage(
        title = stringResource(R.string.notif_box_title),
        onBack = onBack,
        wide = isWideWindow(),
        snackbarHostState = snackbarHostState,
    ) {
        item(key = "box_actions") {
            CouiCardGroup {
                item {
                    CouiArrow(
                        icon = Icons.Rounded.Refresh,
                        title = stringResource(R.string.notif_box_refresh_title),
                        summary = stringResource(R.string.notif_box_refresh_summary),
                        valueText = stringResource(R.string.notif_box_count_value, entries.size),
                        onClick = {
                            entries = SharedSettings.readNotificationBox(context)
                            status = null
                        },
                    )
                }
                item {
                    CouiArrow(
                        icon = Icons.Rounded.DeleteOutline,
                        title = stringResource(R.string.notif_box_clear_title),
                        summary = stringResource(R.string.notif_box_clear_summary),
                        onClick = {
                            if (!undoPending && entries.isNotEmpty()) {
                                val snapshot = entries
                                entries = emptyList()
                                status = context.getString(R.string.notif_box_clear_sent)
                                undoPending = true
                                context.sendBroadcast(
                                    Intent(SharedStateProtocol.ACTION_NOTIFICATION_BOX_CLEAR),
                                )
                                scope.launch {
                                    val result =
                                        runCatching {
                                            snackbarHostState.showSnackbar(
                                                message =
                                                    context.getString(R.string.notif_box_cleared_undo),
                                                actionLabel = context.getString(R.string.notif_box_undo),
                                                withDismissAction = false,
                                                duration = SnackbarDuration.Custom(UNDO_WINDOW_MS),
                                            )
                                        }.getOrDefault(SnackbarResult.Dismissed)
                                    if (result == SnackbarResult.ActionPerformed) {
                                        context.sendBroadcast(
                                            Intent(SharedStateProtocol.ACTION_NOTIFICATION_BOX_RESTORE).putExtra(
                                                SharedStateProtocol.EXTRA_NOTIFICATION_BOX,
                                                NotifBox.encode(snapshot),
                                            ),
                                        )
                                        entries = snapshot
                                        status =
                                            context.getString(R.string.notif_box_undo_done, snapshot.size)
                                    } else {
                                        entries = SharedSettings.readNotificationBox(context)
                                        status = context.getString(R.string.notif_box_clear_done)
                                    }
                                    undoPending = false
                                }
                            }
                        },
                    )
                }
            }
        }
        item(key = "box_list") {
            CouiCardGroup(
                title = stringResource(R.string.notif_box_list_title, NotifBox.MAX_ENTRIES),
            ) {
                if (entries.isEmpty()) {
                    item(key = "box_empty") {
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.notif_box_empty),
                                style = COUITheme.textStyles.bodyM,
                                color = COUITheme.colorScheme.labelSecondary,
                            )
                            Text(
                                text = stringResource(R.string.notif_box_empty_hint),
                                modifier = Modifier.padding(top = 4.dp),
                                style = COUITheme.textStyles.bodyS,
                                color = COUITheme.colorScheme.labelTertiary,
                            )
                        }
                    }
                } else {
                    entries.forEach { entry ->
                        item(key = entry.timeMs.toString() + entry.pkg + entry.title) {
                            CouiArrow(
                                icon = BOX_ICON,
                                title = entry.title.ifBlank { entry.pkg },
                                summary = entrySummary(entry, labels[entry.pkg]),
                                valueText = formatBoxTime(entry.timeMs),
                                onClick = { status = openApp(context, entry.pkg) },
                                // 这里是通知正文，属于内容，不能收进 `?`。
                                summaryPinned = true,
                            )
                        }
                    }
                }
            }
        }
        status?.let { text ->
            item(key = "box_status") {
                CouiSection(title = stringResource(R.string.notif_box_status_title)) {
                    Text(
                        text = text,
                        modifier =
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        style = COUITheme.textStyles.bodyM,
                        color = COUITheme.colorScheme.labelSecondary,
                    )
                }
            }
        }
    }
}

/** 一行说明：正文优先，没有正文就退回应用名（查不到就退回包名）——总不能一行空着。 */
private fun entrySummary(
    entry: NotifBoxEntry,
    label: String?,
): String = entry.text.ifBlank { label ?: entry.pkg }

private fun formatBoxTime(timeMs: Long): String = SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(timeMs))

/** 点一行 → 拉起应用；拉不起来就把包名写进状态区，不弹 Toast。 */
private fun openApp(
    context: Context,
    pkg: String,
): String {
    val intent =
        context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return context.getString(R.string.notif_box_open_failed, pkg)
    return runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        context.getString(R.string.notif_box_open_done, pkg)
    }.getOrElse { context.getString(R.string.notif_box_open_failed, pkg) }
}
