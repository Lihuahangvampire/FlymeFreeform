/*
 * FlymeFreeform — 通知域（p4.17）：小窗联系人条认哪些应用（二级页）。
 *
 * 本体是通用 [AppPickerScreen]；这里只接线，外加把内置聊天应用清单作为「推荐」传下去，
 * 让 QQ/微信/TIM 这类常用 IM 排在普通应用前面并带推荐标识。
 */

package io.github.mangi.flymefreeform.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.hook.notify.contacts.RecentContacts

/** @author bomo 名单为空时用内置聊天应用清单，不是「全都不认」。 */
@Composable
internal fun ContactBarAppsScreen(
    state: FrameworkConnectionState,
    apps: List<InstalledLauncherApp>,
    onBack: () -> Unit,
    onContactBarPackagesChange: (List<String>) -> Unit,
) {
    AppPickerScreen(
        title = stringResource(R.string.contact_bar_apps_title),
        apps = apps,
        selected = state.settings.contactBarPackages.toSet(),
        recommended = RecentContacts.CHAT_PACKAGES,
        canChange = state.canChangeSettings,
        onBack = onBack,
        onSelectedChange = {
            onContactBarPackagesChange(
                it.filterNot { pkg -> pkg == ModulePreferences.TOOL_PACKAGE }.toList(),
            )
        },
    )
}
