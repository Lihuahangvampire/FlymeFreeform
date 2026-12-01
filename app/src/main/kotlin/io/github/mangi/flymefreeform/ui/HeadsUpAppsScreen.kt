/*
 * FlymeFreeform — 通知域：「只屏蔽这几个应用的横幅」名单（二级页）。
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

/** @author bomo 名单里的应用不再弹横幅；未进名单的照常弹。 */
@Composable
internal fun HeadsUpAppsScreen(
    state: FrameworkConnectionState,
    apps: List<InstalledLauncherApp>,
    onBack: () -> Unit,
    onHeadsUpSilencePackagesChange: (List<String>) -> Unit,
) {
    AppPickerScreen(
        title = stringResource(R.string.heads_up_apps_title),
        apps = apps,
        selected = state.settings.headsUpSilencePackages.toSet(),
        canChange = state.canChangeSettings,
        onBack = onBack,
        // @author bomo 顺手清掉历史上被勾进来的侧边栏工具伪包名：
        // 工具不是可启动应用、按包名永远命中不了，留着只会让「已选」计数对不上列表。
        onSelectedChange = {
            onHeadsUpSilencePackagesChange(
                it.filterNot { pkg -> pkg == ModulePreferences.TOOL_PACKAGE }.toList(),
            )
        },
    )
}
