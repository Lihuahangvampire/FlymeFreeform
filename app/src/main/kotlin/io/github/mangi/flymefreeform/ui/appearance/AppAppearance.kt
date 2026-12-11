package io.github.mangi.flymefreeform.ui.appearance

import android.app.LocaleManager
import android.content.Context
import android.os.LocaleList
import androidx.annotation.StringRes
import io.github.mangi.flymefreeform.R
import io.github.suqi8.coui.kmp.theme.COUIThemeColor
import io.github.suqi8.coui.kmp.theme.COUIThemeColors
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * @author bomo 应用自身的外观参数（深色模式 + 主题色 + 语言）。
 *
 * 这组参数只影响本 App 的界面（设置页与二级页），和模块写进框架的配置（[io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot]）
 * 无关：模块配置决定「被 Hook 的进程怎么画」，这里决定「设置页自己怎么画」。
 * 落盘在独立 SharedPreferences，语言走系统的 app-locale API（由系统持久化）。
 */

/** 深色模式：跟随系统 / 强制浅色 / 强制深色。 */
internal enum class AppThemeMode(
    @StringRes val labelRes: Int,
) {
    System(R.string.appearance_mode_system),
    Light(R.string.appearance_mode_light),
    Dark(R.string.appearance_mode_dark),
}

/** 主题色：跟随壁纸（Monet）或 COUI 自带色板。 */
internal enum class AppAccent(
    @StringRes val labelRes: Int,
    val themeColor: COUIThemeColor?,
) {
    Wallpaper(R.string.appearance_accent_wallpaper, null),
    Blue(R.string.appearance_accent_blue, COUIThemeColors.Blue),
    Green(R.string.appearance_accent_green, COUIThemeColors.Green),
    Red(R.string.appearance_accent_red, COUIThemeColors.Red),
    Orange(R.string.appearance_accent_orange, COUIThemeColors.Orange),
    Yellow(R.string.appearance_accent_yellow, COUIThemeColors.Yellow),
}

/** 应用语言；[System] 表示清空应用级语言、完全跟随系统。 */
internal enum class AppLanguage(
    @StringRes val labelRes: Int,
) {
    System(R.string.language_system),
    Chinese(R.string.language_zh),
    English(R.string.language_en),
}

internal data class AppAppearance(
    val themeMode: AppThemeMode = AppThemeMode.System,
    val accent: AppAccent = AppAccent.Wallpaper,
    val language: AppLanguage = AppLanguage.System,
) {
    /**
     * @author bomo Monet 模式下库忽略 `themeColor`（颜色直接从壁纸取），固定色板则用
     * System/Light/Dark 三档，深浅由 [themeMode] 决定。两种组合恰好各用一组枚举值。
     */
    val colorSchemeMode: ColorSchemeMode
        get() =
            if (accent == AppAccent.Wallpaper) {
                when (themeMode) {
                    AppThemeMode.System -> ColorSchemeMode.MonetSystem
                    AppThemeMode.Light -> ColorSchemeMode.MonetLight
                    AppThemeMode.Dark -> ColorSchemeMode.MonetDark
                }
            } else {
                when (themeMode) {
                    AppThemeMode.System -> ColorSchemeMode.System
                    AppThemeMode.Light -> ColorSchemeMode.Light
                    AppThemeMode.Dark -> ColorSchemeMode.Dark
                }
            }

    val themeColor: COUIThemeColor?
        get() = accent.themeColor
}

/**
 * @author bomo 外观与语言的读写点。
 *
 * [state] 是唯一事实来源：界面只读它、只经过 [setThemeMode] / [setAccent] / [setLanguage] 写回，
 * [MainActivity] 再按 [AppAppearance.colorSchemeMode] 重建 `ThemeController`。
 */
internal class AppAppearanceRepository(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val preferences =
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val localeManager: LocaleManager? =
        appContext.getSystemService(LocaleManager::class.java)

    private val mutableState =
        MutableStateFlow(
            AppAppearance(
                themeMode = readThemeMode(),
                accent = readAccent(),
                language = readLanguage(),
            ),
        )

    val state: StateFlow<AppAppearance> = mutableState.asStateFlow()

    fun setThemeMode(mode: AppThemeMode) {
        if (mutableState.value.themeMode == mode) return
        preferences.edit().putString(KEY_THEME_MODE, mode.name).apply()
        mutableState.value = mutableState.value.copy(themeMode = mode)
    }

    fun setAccent(accent: AppAccent) {
        if (mutableState.value.accent == accent) return
        preferences.edit().putString(KEY_ACCENT, accent.name).apply()
        mutableState.value = mutableState.value.copy(accent = accent)
    }

    /**
     * @author bomo 语言写进系统（Android 13+ 的 app-locale），由系统持久化并在配置变更时
     * 重建 Activity，所以 `values-zh` / `values` 里的文案会整体跟着变；[System] 传空列表即恢复跟随系统。
     */
    fun setLanguage(language: AppLanguage) {
        if (mutableState.value.language == language) return
        val locales =
            when (language) {
                AppLanguage.System -> LocaleList.getEmptyLocaleList()
                AppLanguage.Chinese -> LocaleList.forLanguageTags(LOCALE_ZH_CN)
                AppLanguage.English -> LocaleList.forLanguageTags(LOCALE_EN)
            }
        localeManager?.applicationLocales = locales
        mutableState.value = mutableState.value.copy(language = language)
    }

    private fun readThemeMode(): AppThemeMode =
        runCatching {
            AppThemeMode.valueOf(
                preferences.getString(KEY_THEME_MODE, null) ?: AppThemeMode.System.name,
            )
        }.getOrDefault(AppThemeMode.System)

    private fun readAccent(): AppAccent =
        runCatching {
            AppAccent.valueOf(
                preferences.getString(KEY_ACCENT, null) ?: AppAccent.Wallpaper.name,
            )
        }.getOrDefault(AppAccent.Wallpaper)

    private fun readLanguage(): AppLanguage {
        val tags = localeManager?.applicationLocales?.toLanguageTags().orEmpty()
        return when {
            tags.isEmpty() -> AppLanguage.System
            tags.startsWith("zh") -> AppLanguage.Chinese
            tags.startsWith("en") -> AppLanguage.English
            else -> AppLanguage.System
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "app_appearance"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_ACCENT = "accent"
        const val LOCALE_ZH_CN = "zh-CN"
        const val LOCALE_EN = "en"
    }
}
