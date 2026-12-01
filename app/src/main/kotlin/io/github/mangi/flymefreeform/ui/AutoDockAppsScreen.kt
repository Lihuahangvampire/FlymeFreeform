/*
 * FlymeFreeform — 小窗域：自动贴边的应用名单（二级页）。
 *
 * 本体是通用 [AppPickerScreen]，这里只做「读快照、写配置」的接线，不再重复列表逻辑。
 * 只改名单、不动开关：用户点开这一页常常只是想加减一个应用，顺手改开关的副作用太大。
 */

package io.github.mangi.flymefreeform.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState

/** @author bomo 自动贴边的应用名单：勾上的应用上滑回桌面会收成贴边浮标。 */
@Composable
internal fun AutoDockAppsScreen(
    state: FrameworkConnectionState,
    apps: List<InstalledLauncherApp>,
    onBack: () -> Unit,
    onAutoDockPackagesChange: (List<String>) -> Unit,
) {
    AppPickerScreen(
        title = stringResource(R.string.auto_dock_apps_title),
        apps = apps,
        selected = state.settings.autoDockPackages.toSet(),
        canChange = state.canChangeSettings,
        onBack = onBack,
        // @author bomo 同 HeadsUpAppsScreen：顺手清掉历史遗留的侧边栏工具伪包名。
        onSelectedChange = {
            onAutoDockPackagesChange(
                it.filterNot { pkg -> pkg == ModulePreferences.TOOL_PACKAGE }.toList(),
            )
        },
    )
}
