/*
 * FlymeFreeform — 通知域：「在哪些应用上冒气泡」名单（二级页）。
 *
 * 本体是通用 [AppPickerScreen]；这里只接线，列表与搜索的细节都复用同一份实现。
 */

package io.github.mangi.flymefreeform.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState

/** @author bomo 名单里的应用来通知会冒气泡；名单为空时功能整体不生效。 */
@Composable
internal fun BubbleAppsScreen(
    state: FrameworkConnectionState,
    apps: List<InstalledLauncherApp>,
    onBack: () -> Unit,
    onBubblePackagesChange: (List<String>) -> Unit,
) {
    AppPickerScreen(
        title = stringResource(R.string.bubble_apps_title),
        apps = apps,
        selected = state.settings.bubblePackages.toSet(),
        canChange = state.canChangeSettings,
        onBack = onBack,
        // 侧边栏工具的伪包名不可启动、也发不出通知，留着只会让计数虚高。
        onSelectedChange = {
            onBubblePackagesChange(
                it.filterNot { pkg -> pkg == ModulePreferences.TOOL_PACKAGE }.toList(),
            )
        },
    )
}
