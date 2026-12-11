package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.ui.appearance.AppAccent
import io.github.mangi.flymefreeform.ui.appearance.AppAppearance
import io.github.mangi.flymefreeform.ui.appearance.AppLanguage
import io.github.mangi.flymefreeform.ui.appearance.AppThemeMode
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPick

/**
 * @author bomo 通用页的「应用外观」卡：深色模式 + 主题色。
 *
 * 两行都是 COUI 的下拉偏好行，值直接读 [AppAppearance]，选择时回调写回仓库；
 * `ThemeController` 由 [io.github.mangi.flymefreeform.MainActivity] 按这里的值重建，
 * 所以改完立即生效，且写盘后杀进程重启仍保持。
 */
@Composable
internal fun AppearanceCard(
    appearance: AppAppearance,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onAccentChange: (AppAccent) -> Unit,
) {
    CouiCardGroup(title = stringResource(R.string.appearance_section_title)) {
        item {
            CouiPick(
                icon = Icons.Rounded.DarkMode,
                title = stringResource(R.string.appearance_mode_title),
                summary = stringResource(R.string.appearance_mode_summary),
                entries = AppThemeMode.entries.map { stringResource(it.labelRes) },
                selectedIndex = AppThemeMode.entries.indexOf(appearance.themeMode),
                enabled = true,
                onSelectedIndexChange = { index ->
                    AppThemeMode.entries.getOrNull(index)?.let(onThemeModeChange)
                },
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.Palette,
                title = stringResource(R.string.appearance_accent_title),
                summary = stringResource(R.string.appearance_accent_summary),
                entries = AppAccent.entries.map { stringResource(it.labelRes) },
                selectedIndex = AppAccent.entries.indexOf(appearance.accent),
                enabled = true,
                onSelectedIndexChange = { index ->
                    AppAccent.entries.getOrNull(index)?.let(onAccentChange)
                },
            )
        }
    }
}

/** @author bomo 通用页的「语言」卡：跟随系统 / 简体中文 / English。 */
@Composable
internal fun LanguageCard(
    appearance: AppAppearance,
    onLanguageChange: (AppLanguage) -> Unit,
) {
    CouiCardGroup(title = stringResource(R.string.language_section_title)) {
        item {
            CouiPick(
                icon = Icons.Rounded.Translate,
                title = stringResource(R.string.language_title),
                summary = stringResource(R.string.language_summary),
                entries = AppLanguage.entries.map { stringResource(it.labelRes) },
                selectedIndex = AppLanguage.entries.indexOf(appearance.language),
                enabled = true,
                onSelectedIndexChange = { index ->
                    AppLanguage.entries.getOrNull(index)?.let(onLanguageChange)
                },
            )
        }
    }
}
