package io.github.mangi.flymefreeform.ui.nav

import io.github.suqi8.coui.kmp.nav.core.NavKey
import kotlinx.serialization.Serializable

/**
 * @author bomo COUI 17 重写：页面路由（coui-nav 的 `NavDisplay` + 系统返回手势）。
 *
 * 只有「设置主页 + 八个二级页」，与旧 [AppPage] 一一对应；页面顺序与返回行为不变，
 * 二级页返回一律 `backStack.removeLastOrNull()`（系统返回手势也走这一条）。
 */
@Serializable
internal sealed interface AppRoute : NavKey {
    @Serializable
    data object Settings : AppRoute

    @Serializable
    data object PinnedApps : AppRoute

    @Serializable
    data object AutoDockApps : AppRoute

    @Serializable
    data object DragUnlockApps : AppRoute

    @Serializable
    data object HeadsUpApps : AppRoute

    @Serializable
    data object BubbleApps : AppRoute

    @Serializable
    data object ContactBarApps : AppRoute

    @Serializable
    data object LogCenter : AppRoute

    @Serializable
    data object NotifBox : AppRoute
}
