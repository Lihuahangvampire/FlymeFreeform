package io.github.mangi.flymefreeform.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeController

/**
 * @author bomo COUI 17 重写：注入 SystemUI 的那套浮层（扇形 / 更多面板 / 面板键盘 / 支付页）也走 COUITheme。
 *
 * 这些 Compose 内容跑在 SystemUI 进程里，取系统深浅色即可，所以固定用 [ColorSchemeMode.System]：
 * 卡片、文字、主色全部由 COUI 色板给，和 App 内的设置页同一套视觉语言。
 * 这里不接应用内的外观设置——浮层属于系统宿主，应该跟系统深浅色走。
 */
@Composable
internal fun CornerOverlayTheme(content: @Composable () -> Unit) {
    val controller = remember { ThemeController(colorSchemeMode = ColorSchemeMode.System) }
    COUITheme(controller = controller, content = content)
}
