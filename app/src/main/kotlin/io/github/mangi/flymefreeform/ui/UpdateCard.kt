/*
 * FlymeFreeform — 通用页：检查更新。
 *
 * 一次点击、一次请求，所以不引协程作用域，也不做后台轮询：
 * 用一条线程 + 主线程 Handler 回填结果即可（与仓库里其它一次性任务的写法一致）。
 */

package io.github.mangi.flymefreeform.ui

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiInfo
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch
import io.github.mangi.flymefreeform.update.ReleaseInfo
import io.github.mangi.flymefreeform.update.UpdateCheck
import io.github.mangi.flymefreeform.update.UpdateLaunchCheck

/**
 * @author bomo 检查更新。
 *
 * 状态机只有四态：未检查 / 检查中 / 已是最新 / 有新版本。
 * 有新版本时行本身的点击行为变成「打开发布页」，不再重复请求 —— 用户这时候想要的是下载。
 */
@Composable
internal fun UpdateCard() {
    val context = LocalContext.current
    val handler = remember { Handler(Looper.getMainLooper()) }
    var checking by remember { mutableStateOf(false) }
    var latest by remember { mutableStateOf<ReleaseInfo?>(null) }
    var failed by remember { mutableStateOf(false) }

    // buildConfig 未开启，版本号直接从包信息读，避免为一行版本号打开 buildConfig。
    val localVersion =
        remember {
            runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull() ?: "unknown"
        }
    val hasUpdate = latest?.let { UpdateCheck.compare(it.tag, localVersion) > 0 } == true
    // @author bomo 启动检查更新开关：写 App 本地偏好，冷启时由 Application 读。
    var launchCheck by remember { mutableStateOf(UpdateLaunchCheck.isEnabled(context)) }

    CouiCardGroup(title = stringResource(R.string.category_update_title)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.SystemUpdate,
                title = stringResource(R.string.update_launch_check_title),
                summary = stringResource(R.string.update_launch_check_summary),
                checked = launchCheck,
                onCheckedChange = {
                    launchCheck = it
                    UpdateLaunchCheck.setEnabled(context, it)
                },
            )
        }
        item {
            CouiInfo(
                icon = Icons.Rounded.SystemUpdate,
                title = stringResource(R.string.version_title),
                summary = stringResource(R.string.version_summary, localVersion),
                // 版本号是状态，必须一直看得见。
                summaryPinned = true,
            )
        }
        item {
            CouiArrow(
                icon = Icons.Rounded.SystemUpdate,
                title = stringResource(R.string.update_check_title),
                summary =
                    when {
                        checking -> stringResource(R.string.update_checking)
                        failed -> stringResource(R.string.update_check_failed)
                        latest == null -> stringResource(R.string.update_check_summary)
                        hasUpdate -> stringResource(R.string.update_available, latest!!.tag)
                        else -> stringResource(R.string.update_latest, localVersion)
                    },
                valueText =
                    when {
                        checking -> null
                        latest == null -> null
                        hasUpdate -> latest!!.tag
                        else -> null
                    },
                onClick = {
                    val release = latest
                    if (release != null && hasUpdate) {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(release.pageUrl))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                        return@CouiArrow
                    }
                    if (checking) return@CouiArrow
                    checking = true
                    failed = false
                    Thread {
                        val result = runCatching { UpdateCheck.fetch() }.getOrNull()
                        handler.post {
                            checking = false
                            if (result == null) {
                                failed = true
                            } else {
                                latest = result
                            }
                        }
                    }.start()
                },
                enabled = !checking,
                // 「检查中 / 已是最新 / 有新版本」是状态，钉在标题下。
                summaryPinned = true,
            )
        }
    }
}
