package io.github.mangi.flymefreeform

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.flymefreeform.ui.FlymeFreeformNavHost
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.ThemeController

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        window.isNavigationBarContrastEnforced = false

        val repository =
            (application as FlymeFreeformApplication).frameworkConnectionRepository
        val appRepository =
            (application as FlymeFreeformApplication).launcherAppRepository
        val couiController = ThemeController(colorSchemeMode = ColorSchemeMode.MonetSystem)
        setContent {
            val state = repository.state.collectAsStateWithLifecycle().value
            val apps = appRepository.apps.collectAsStateWithLifecycle().value
            // @author bomo COUI 17 重写：只留一层 COUITheme（跟随系统深浅色 + Monet 取色）。
            // ThemeController 不可变，参数（将来的 colorMode 设置）变化时必须重建，
            // 所以按参数 remember；现在项目没有持久化的外观设置，跟随系统即可。
            val controller = remember(couiController) { couiController }
            COUITheme(controller = controller) {
                FlymeFreeformNavHost(
                    state = state,
                    apps = apps,
                    onModuleEnabledChange = repository::setModuleEnabled,
                    onLeftCornerEnabledChange = repository::setLeftCornerEnabled,
                    onRightCornerEnabledChange = repository::setRightCornerEnabled,
                    onCornerTriggerRangeChange = repository::setCornerTriggerRangeDp,
                    onTriggerShapeChange = repository::setTriggerShape,
                    onTriggerHorizontalDpChange = repository::setTriggerHorizontalDp,
                    onTriggerVerticalDpChange = repository::setTriggerVerticalDp,
                    onPanelScaleChange = repository::setPanelScalePercent,
                    onMorePanelGeometryChange = repository::updateMorePanelGeometry,
                    onRadialRadiusChange = repository::setRadialRadiusPercent,
                    onSelectionRingWidthChange = repository::setSelectionRingWidthPercent,
                    onSelectionRingColorChange = repository::setSelectionRingColorArgb,
                    onHoverTimeoutChange = repository::setHoverTimeoutMs,
                    onInnerSpinDampingChange = repository::setInnerSpinDampingPercent,
                    onInnerSpinDepthEffectChange = repository::setInnerSpinDepthEffect,
                    onHoverDismissTimeoutChange = repository::setHoverDismissTimeoutMs,
                    onOutsideTapCloseModeChange = repository::setOutsideTapCloseMode,
                    onHandleSwipeUpToMiniEnabledChange =
                        repository::setHandleSwipeUpToMiniEnabled,
                    onMiniLongPressActionChange = repository::setMiniLongPressAction,
                    onAutoDockEnabledChange = repository::setAutoDockEnabled,
                    onAutoDockPackagesChange = repository::setAutoDockPackages,
                    onZoomMaxWindowsChange = repository::setZoomMaxWindows,
                    onCascadeStepDpChange = repository::setCascadeStepDp,
                    onZoomAllowAnyAppChange = repository::setZoomAllowAnyApp,
                    onEdgeDragFullScreenChange = repository::setEdgeDragFullScreen,
                    onParallelZoomChange = repository::setParallelZoomEnabled,
                    onNavHandleImmersiveChange = repository::setNavHandleImmersive,
                    onRecentsClearOnBootChange = repository::setRecentsClearOnBoot,
                    onRecentsHideMiniChange = repository::setRecentsHideMini,
                    onSideSwipeEnabledChange = repository::setSideSwipeEnabled,
                    onSideSwipeModeChange = repository::setSideSwipeMode,
                    onSideSwipeDistanceDpChange = repository::setSideSwipeDistanceDp,
                    onGameSilenceExtrasChange = repository::setGameSilenceExtras,
                    onGameSilenceBubbleChange = repository::setGameSilenceBubble,
                    onGameSilenceSuggestionChange = repository::setGameSilenceSuggestion,
                    onGameSilenceAicyChange = repository::setGameSilenceAicy,
                    onKeyguardSlideChange = repository::setKeyguardSlide,
                    onSoftRebootEnabledChange = repository::setSoftRebootEnabled,
                    onSoftRebootRequest = repository::requestSoftReboot,
                    onPayEnabledChange = repository::setPayEnabled,
                    onPayActionChange = repository::setPayAction,
                    onSettingsRestore = repository::restoreSettings,
                    onDragUnlockEnabledChange = repository::setDragUnlockEnabled,
                    onDragUnlockPackagesChange = repository::setDragUnlockPackages,
                    onZoomLaunchNoticeChange = repository::setZoomLaunchNotice,
                    onZoomLaunchControlCenterChange = repository::setZoomLaunchControlCenter,
                    onZoomLaunchInterAppChange = repository::setZoomLaunchInterApp,
                    onZoomLandscapeSideChange = repository::setZoomLandscapeSide,
                    onFloatHandleMaxChange = repository::setFloatHandleMax,
                    onStatusScrollEnabledChange = repository::setStatusScrollEnabled,
                    onStatusScrollRoundsChange = repository::setStatusScrollRounds,
                    onStatusScrollSpeedChange = repository::setStatusScrollSpeed,
                    onHeadsUpSilencedChange = repository::setHeadsUpSilenced,
                    onHeadsUpOnlyListedChange = repository::setHeadsUpOnlyListed,
                    onHeadsUpSilencePackagesChange = repository::setHeadsUpSilencePackages,
                    onBubbleEnabledChange = repository::setBubbleEnabled,
                    onBubblePackagesChange = repository::setBubblePackages,
                    onContactBarPackagesChange = repository::setContactBarPackages,
                    onContactBarShapeChange = repository::setContactBarShape,
                    onContactBarCornerDpChange = repository::setContactBarCornerDp,
                    onContactBarOpenInWindowChange = repository::setContactBarOpenInWindow,
                    onContactBarKeepAfterOpenChange = repository::setContactBarKeepAfterOpen,
                    onContactBarAutoHideSecondsChange = repository::setContactBarAutoHideSeconds,
                    onBubbleTimeoutSecondsChange = repository::setBubbleTimeoutSeconds,
                    onBubbleTimeoutActionChange = repository::setBubbleTimeoutAction,
                    onBubblePreviewEnabledChange = repository::setBubblePreviewEnabled,
                    onSuggestionEnabledChange = repository::setSuggestionEnabled,
                    onSuggestionChildChange = repository::setSuggestionChild,
                    onFillOuterWithRecentChange = repository::setFillOuterWithRecent,
                    onPauseInLandscapeChange = repository::setPauseInLandscape,
                    onPauseInGameModeChange = repository::setPauseInGameMode,
                    onCategoryEnabledChange = repository::setCategoryEnabled,
                    onRequestScopes = repository::requestMissingScopes,
                    onPinnedComponentsChange = repository::setPinnedComponents,
                    onInnerPinnedComponentsChange = repository::setInnerPinnedComponents,
                )
            }
        }
    }
}
