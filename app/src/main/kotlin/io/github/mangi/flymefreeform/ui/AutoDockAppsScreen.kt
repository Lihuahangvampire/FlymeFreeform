/*
 * FlymeFreeform — 小窗域：自动贴边的应用名单（二级页）。
 *
 * 只改名单，不动开关：用户点开这一页常常只是想加减一个应用，顺手改开关的副作用太大。
 * 勾选即刻生效（每次点击都推给 system_server），不需要「保存」。
 */

package io.github.mangi.flymefreeform.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiIcon
import io.github.mangi.flymefreeform.ui.coui.CouiSection
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.theme.COUITheme

/** @author bomo 自动贴边的应用名单：勾上的应用上滑回桌面会收成贴边浮标。 */
@Composable
internal fun AutoDockAppsScreen(
    state: FrameworkConnectionState,
    apps: List<InstalledLauncherApp>,
    onBack: () -> Unit,
    onAutoDockPackagesChange: (List<String>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val selected = state.settings.autoDockPackages
    val candidates =
        remember(apps, query) {
            if (query.isBlank()) {
                apps
            } else {
                apps.filter {
                    it.label.contains(query, ignoreCase = true) ||
                        it.component.packageName.contains(query, ignoreCase = true)
                }
            }
        }
    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        Box(
            modifier = Modifier.padding(top = 8.dp, start = 8.dp).size(48.dp).clip(CircleShape)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            CouiIcon(icon = Icons.AutoMirrored.Rounded.ArrowBack)
        }
        CouiSection(title = stringResource(R.string.auto_dock_apps_title)) {
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                label = stringResource(R.string.search_apps_placeholder),
                useLabelAsPlaceholder = true,
                showClearButton = true,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = COUITheme.colorScheme.labelSecondary,
                        modifier = Modifier.padding(start = 4.dp, end = 8.dp).size(20.dp),
                    )
                },
            )
        }
        // weight 而不是固定高度：键盘弹出时列表跟着缩短，不会有一截被键盘顶出屏幕。
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp)) {
            if (candidates.isEmpty()) {
                item(key = "auto_dock_no_match") {
                    BasicComponent(
                        title = stringResource(R.string.no_matching_apps),
                        enabled = false,
                    )
                }
            } else {
                items(candidates, key = { it.component.flattenToString() }) { app ->
                    val checked = app.component.packageName in selected
                    BasicComponent(
                        title = app.label,
                        summary = app.component.packageName,
                        startAction = { AutoDockAppIcon(app) },
                        endActions =
                            if (checked) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                        tint = COUITheme.colorScheme.primary,
                                    )
                                }
                            } else {
                                null
                            },
                        enabled = state.canChangeSettings,
                        onClick = {
                            val updated =
                                if (checked) {
                                    selected - app.component.packageName
                                } else {
                                    selected + app.component.packageName
                                }
                            onAutoDockPackagesChange(updated)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoDockAppIcon(app: InstalledLauncherApp) {
    Image(
        bitmap = app.icon.asImageBitmap(),
        contentDescription = null,
        modifier = Modifier.padding(end = 10.dp).size(44.dp).clip(RoundedCornerShape(12.dp)),
    )
}
