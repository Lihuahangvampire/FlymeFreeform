/*
 * FlymeFreeform — 系统域：内容拖拽白名单（二级页）。
 *
 * 本体是通用 [AppPickerScreen]，这里只做接线。名单为空时上层会自动视为「未开启」，
 * 所以这一页也允许先勾应用、再去开开关。
 */

package io.github.mangi.flymefreeform.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState

/** @author bomo 内容拖拽白名单：勾上的应用可长按文本/图片直接拖出。 */
@Composable
internal fun DragUnlockAppsScreen(
    state: FrameworkConnectionState,
    apps: List<InstalledLauncherApp>,
    onBack: () -> Unit,
    onDragUnlockPackagesChange: (List<String>) -> Unit,
) {
    AppPickerScreen(
        title = stringResource(R.string.drag_unlock_apps_title),
        apps = apps,
        selected = state.settings.dragUnlockPackages.toSet(),
        canChange = state.canChangeSettings,
        onBack = onBack,
        // 与其它名单页一致：顺手清掉历史遗留的侧边栏工具伪包名（它与真实包共享前缀）。
        onSelectedChange = {
            onDragUnlockPackagesChange(
                it.filterNot { pkg -> pkg == ModulePreferences.TOOL_PACKAGE }.toList(),
            )
        },
    )
}
