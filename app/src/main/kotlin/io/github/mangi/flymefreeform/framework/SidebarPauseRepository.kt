package io.github.mangi.flymefreeform.framework

import io.github.mangi.flymefreeform.config.SidebarPauseSettings

/** SidebarPause 设置写入口（单独文件，不撑大仓库基线的行数）。 */
internal fun FrameworkConnectionRepository.setSidebarPause(settings: SidebarPauseSettings) =
    updateSettings { it.copy(sidebarPause = settings.coerced()) }