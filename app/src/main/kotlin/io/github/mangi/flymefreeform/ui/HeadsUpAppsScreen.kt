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
        onSelectedChange = { onHeadsUpSilencePackagesChange(it.toList()) },
    )
}
