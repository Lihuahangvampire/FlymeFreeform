package io.github.mangi.flymefreeform.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.appearance.AppAccent
import io.github.mangi.flymefreeform.ui.appearance.AppAppearance
import io.github.mangi.flymefreeform.ui.appearance.AppLanguage
import io.github.mangi.flymefreeform.ui.appearance.AppThemeMode
import io.github.mangi.flymefreeform.ui.coui.CouiSwitchRow

/**
 * @author bomo 通用域（底栏第五页）的卡片序列。
 *
 * 和 `ZoomTab` / `NotifyTab` 同样从 `ControlScreen` 抽出来：那个文件已顶到行数门禁基线。
 * 这一页除了原有的模块状态 / 备份 / 日志 / 运行 / 更新 / 关于，新增两项「应用自身」的设置：
 * 应用外观（深色模式 + 主题色）与语言——它们只改本 App 界面，不写模块配置。
 */
internal fun LazyListScope.generalTab(
    state: FrameworkConnectionState,
    appearance: AppAppearance,
    onModuleEnabledChange: (Boolean) -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onAccentChange: (AppAccent) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onRequestScopes: () -> Unit,
    onSettingsRestore: (ModuleSettingsSnapshot) -> Unit,
    onNavigateToLogCenter: () -> Unit,
    onDebugGestureTraceChange: (Boolean) -> Unit,
    onPauseInLandscapeChange: (Boolean) -> Unit,
    onPauseInGameModeChange: (Boolean) -> Unit,
) {
    item(key = "module_gate") {
        // 总闸的说明行就是运行状态，换一句文案的三种来源都在这里取。
        val summary =
            when {
                !state.canChangeSettings -> stringResource(R.string.module_enabled_summary_waiting)
                state.settings.enabled -> stringResource(R.string.module_enabled_summary_on)
                else -> stringResource(R.string.module_enabled_summary_off)
            }
        CouiSwitchRow(
            title = stringResource(R.string.module_enabled_title),
            summary = summary,
            checked = state.settings.enabled,
            enabled = state.canChangeSettings,
            onCheckedChange = onModuleEnabledChange,
            summaryPinned = true, // 运行状态不是说明。
        )
    }
    // @author bomo 应用自身的外观与语言（只影响本 App 界面，和模块配置无关）。
    item(key = "appearance") {
        AppearanceCard(
            appearance = appearance,
            onThemeModeChange = onThemeModeChange,
            onAccentChange = onAccentChange,
        )
    }
    item(key = "language") {
        LanguageCard(
            appearance = appearance,
            onLanguageChange = onLanguageChange,
        )
    }
    item(key = "runtime") { RuntimeCard(state, onRequestScopes) }
    item(key = "backup") {
        BackupCard(state = state, onRestore = onSettingsRestore)
    }
    item(key = "log_center") {
        LogCenterCard(
            state = state,
            onNavigateToLogCenter = onNavigateToLogCenter,
            onDebugGestureTraceChange = onDebugGestureTraceChange,
        )
    }
    item(key = "environment") {
        EnvironmentCard(
            state,
            onPauseInLandscapeChange,
            onPauseInGameModeChange,
        )
    }
    item(key = "update") { UpdateCard() }
    item(key = "about") { AboutCard() }
}
