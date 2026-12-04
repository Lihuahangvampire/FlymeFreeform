package io.github.mangi.flymefreeform.ui.nav

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * @author bomo 极简页面栈：设置主页 ↔ 二级页（扇形应用；后续小窗/通知/系统各域的子页）。
 *
 * **为什么不用 navigation3**：它给每条 entry 挂一层全屏 `pointerInput` 过渡容器，动画结束后
 * 这层依旧在命中链上，从二级页返回后会出现"点哪都没反应/首次点击被吞"（本项目 2026-11 实测）。
 * 我们只有一层深、页面数量固定，自己用一个"当前页 + 返回键"就够，命中链干净、状态也更好控。
 *
 * 前进从右侧滑入、返回向右侧滑出，时长与 COUI 页面切换同量级（180ms）。
 */
internal enum class AppPage {
    Settings,
    PinnedApps,
    AutoDockApps,

    /** @author bomo 通知域：只屏蔽横幅的应用名单。 */
    HeadsUpApps,

    /** @author bomo 通知域：冒气泡的应用名单。 */
    BubbleApps,

    /** @author bomo 通知域（p4.17）：联系人条认哪些聊天应用。 */
    ContactBarApps,

    /** @author bomo 系统域：内容拖拽白名单。 */
    DragUnlockApps,

    /** @author bomo 通用页：日志中心。 */
    LogCenter,

    /** @author bomo 通知域：通知收纳箱（被按掉的横幅）。 */
    NotifBox,
}

@Composable
internal fun PageStackHost(
    current: AppPage,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (AppPage) -> Unit,
) {
    // 只在压栈时接管返回键：在主页按返回仍然退出应用。
    BackHandler(enabled = current != AppPage.Settings, onBack = onBack)
    AnimatedContent(
        targetState = current,
        modifier = modifier.fillMaxSize(),
        transitionSpec = {
            val forward = targetState.ordinal > initialState.ordinal
            val duration = 180
            if (forward) {
                slideInHorizontally(tween(duration)) { width -> width } togetherWith
                    slideOutHorizontally(tween(duration)) { width -> -width / 4 }
            } else {
                slideInHorizontally(tween(duration)) { width -> -width / 4 } togetherWith
                    slideOutHorizontally(tween(duration)) { width -> width }
            }
        },
        label = "PageStack",
    ) { page ->
        content(page)
    }
}
