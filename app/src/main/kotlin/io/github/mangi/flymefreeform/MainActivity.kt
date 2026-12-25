package io.github.mangi.flymefreeform

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import io.github.mangi.flymefreeform.framework.setBubbleMaxExpanded
import io.github.mangi.flymefreeform.framework.setCloseIncludesMini
import io.github.mangi.flymefreeform.framework.setDebugGestureTrace
import io.github.mangi.flymefreeform.framework.setSidebarPause
import io.github.mangi.flymefreeform.framework.setWindowGestureHandleDouble
import io.github.mangi.flymefreeform.framework.setWindowGestureHandleSingle
import io.github.mangi.flymefreeform.framework.setWindowGestureZoomHandleDouble
import io.github.mangi.flymefreeform.framework.setWindowGestureZoomHandleLong
import io.github.mangi.flymefreeform.framework.setWindowGestureZoomHandleSwipeUp
import io.github.mangi.flymefreeform.framework.setWindowGestureZoomHandleSingle
import io.github.mangi.flymefreeform.framework.setWindowGestureOutsideDouble
import io.github.mangi.flymefreeform.framework.setWindowGestureOutsideSingle
import io.github.mangi.flymefreeform.ui.FlymeFreeformNavHost
import io.github.mangi.flymefreeform.ui.PendingNavigation
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ThemeController

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleRadialEditorDeepLink(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        window.isNavigationBarContrastEnforced = false

        val repository =
            (application as FlymeFreeformApplication).frameworkConnectionRepository
        val appRepository =
            (application as FlymeFreeformApplication).launcherAppRepository
        val appearanceRepository =
            (application as FlymeFreeformApplication).appAppearanceRepository
        setContent {
            val state = repository.state.collectAsStateWithLifecycle().value
            val apps = appRepository.apps.collectAsStateWithLifecycle().value
            val appearance = appearanceRepository.state.collectAsStateWithLifecycle().value
            // @author bomo COUI 17 重写：只留一层 COUITheme。
            // ThemeController 不可变，所以按外观参数重建：深色模式 / 主题色一变，整棵树立即换色，
            // 模糊预设（LocalMaterialBackdrop 的取色）也跟着变。参数本身落盘在 AppAppearanceRepository。
            val controller =
                remember(appearance.colorSchemeMode, appearance.themeColor) {
                    ThemeController(
                        colorSchemeMode = appearance.colorSchemeMode,
                        themeColor = appearance.themeColor,
                    )
                }
            COUITheme(controller = controller) {
                // 强制浅色 / 深色时系统栏图标要跟着翻，否则「深色系统 + 浅色应用」会出现白底白字。
                val darkTheme = COUITheme.colorScheme.isDark
                SideEffect {
                    enableEdgeToEdge(
                        statusBarStyle =
                            if (darkTheme) {
                                SystemBarStyle.dark(Color.TRANSPARENT)
                            } else {
                                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                            },
                        navigationBarStyle =
                            if (darkTheme) {
                                SystemBarStyle.dark(Color.TRANSPARENT)
                            } else {
                                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                            },
                    )
                }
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
                    onMoreButtonStyleChange = repository::setMoreButtonStyle,
                    onMoreCustomImageChange = repository::setMoreCustomImage,
                    onMoreCustomTuningChange = repository::setMoreCustomTuning,
                    onMorePreviewPinChange = repository::setMorePreviewPinned,
                    onHoverTimeoutChange = repository::setHoverTimeoutMs,
                    onInnerSpinDampingChange = repository::setInnerSpinDampingPercent,
                    onInnerSpinDepthEffectChange = repository::setInnerSpinDepthEffect,
                    onHoverDismissTimeoutChange = repository::setHoverDismissTimeoutMs,
                    onWindowGestureOutsideSingleChange = { action ->
                        repository.setWindowGestureOutsideSingle(action)
                    },
                    onWindowGestureOutsideDoubleChange = { action ->
                        repository.setWindowGestureOutsideDouble(action)
                    },
                    onWindowGestureHandleSingleChange = { action ->
                        repository.setWindowGestureHandleSingle(action)
                    },
                    onWindowGestureHandleDoubleChange = { action ->
                        repository.setWindowGestureHandleDouble(action)
                    },
                    onWindowGestureZoomHandleSingleChange = { action ->
                        repository.setWindowGestureZoomHandleSingle(action)
                    },
                    onWindowGestureZoomHandleDoubleChange = { action ->
                        repository.setWindowGestureZoomHandleDouble(action)
                    },
                    onWindowGestureZoomHandleLongChange = { action ->
                        repository.setWindowGestureZoomHandleLong(action)
                    },
                    onWindowGestureZoomHandleSwipeUpChange = { action ->
                        repository.setWindowGestureZoomHandleSwipeUp(action)
                    },
                    onCloseIncludesMiniChange = { enabled ->
                        repository.setCloseIncludesMini(enabled)
                    },
                    onMiniLongPressActionChange = repository::setMiniLongPressAction,
                onFloatStripLongPressActionChange = repository::setFloatStripLongPressAction,
                    onAutoDockEnabledChange = repository::setAutoDockEnabled,
                    onAutoDockPackagesChange = repository::setAutoDockPackages,
                    onZoomMaxWindowsChange = repository::setZoomMaxWindows,
                    onCascadeStepDpChange = repository::setCascadeStepDp,
                    onZoomAllowAnyAppChange = repository::setZoomAllowAnyApp,
                    onEdgeDragFullScreenChange = repository::setEdgeDragFullScreen,
                    onShowSystemGesturesChange = repository::setShowSystemGestures,
                    onParallelZoomChange = repository::setParallelZoomEnabled,
                    onNavHandleImmersiveChange = repository::setNavHandleImmersive,
                    onRecentsClearOnBootChange = repository::setRecentsClearOnBoot,
                    onRecentsHideMiniChange = repository::setRecentsHideMini,
                    onSideSwipeEnabledChange = repository::setSideSwipeEnabled,
                    onSideSwipeModeChange = repository::setSideSwipeMode,
                    onSideSwipeDistanceDpChange = repository::setSideSwipeDistanceDp,
                    onSidebarPauseChange = { settings -> repository.setSidebarPause(settings) },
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
                    onStatusScrollPositionChange = repository::setStatusScrollPosition,
                    onStatusScrollFontDpChange = repository::setStatusScrollFontDp,
                    onHeadsUpSilencedChange = repository::setHeadsUpSilenced,
                    onHeadsUpOnlyListedChange = repository::setHeadsUpOnlyListed,
                    onHeadsUpSilencePackagesChange = repository::setHeadsUpSilencePackages,
                    onBubbleEnabledChange = repository::setBubbleEnabled,
                    onBubblePackagesChange = repository::setBubblePackages,
                    onContactBarEnabledChange = repository::setContactBarEnabled,
                    onContactBarPackagesChange = repository::setContactBarPackages,
                    onContactBarShapeChange = repository::setContactBarShape,
                    onContactBarCornerDpChange = repository::setContactBarCornerDp,
                    onContactBarOpenInWindowChange = repository::setContactBarOpenInWindow,
                    onContactBarKeepAfterOpenChange = repository::setContactBarKeepAfterOpen,
                    onContactBarAutoHideSecondsChange = repository::setContactBarAutoHideSeconds,
                    onBubbleTimeoutSecondsChange = repository::setBubbleTimeoutSeconds,
                    onBubbleTimeoutActionChange = repository::setBubbleTimeoutAction,
                    onBubblePreviewEnabledChange = repository::setBubblePreviewEnabled,
                    onBubbleMaxExpandedChange = repository::setBubbleMaxExpanded,
                    onSuggestionEnabledChange = repository::setSuggestionEnabled,
                    onSuggestionChildChange = repository::setSuggestionChild,
                    onFillOuterWithRecentChange = repository::setFillOuterWithRecent,
                    onPauseInLandscapeChange = repository::setPauseInLandscape,
                    onPauseInGameModeChange = repository::setPauseInGameMode,
                    onDebugGestureTraceChange = repository::setDebugGestureTrace,
                    onCategoryEnabledChange = repository::setCategoryEnabled,
                    onRequestScopes = repository::requestMissingScopes,
                    onPinnedComponentsChange = repository::setPinnedComponents,
                    onInnerPinnedComponentsChange = repository::setInnerPinnedComponents,
                    onPerSidePinsEnabledChange = repository::setPerSidePinsEnabled,
                    onSidePinnedComponentsChange = repository::setSidePinnedComponents,
                    onSideInnerPinnedComponentsChange = repository::setSideInnerPinnedComponents,
                    appearance = appearance,
                    onThemeModeChange = appearanceRepository::setThemeMode,
                    onAccentChange = appearanceRepository::setAccent,
                    onLanguageChange = appearanceRepository::setLanguage,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleRadialEditorDeepLink(intent)
    }

    /**
     * @author bomo 长按浮层「全部」槽拉起的深链：请求导航到「扇形应用」编辑页。
     * 冷启与已在跑（`onNewIntent`）两条路径都走这里；消费后清掉 extra，避免返回后重进又跳一次。
     */
    private fun handleRadialEditorDeepLink(intent: Intent?) {
        if (intent?.getBooleanExtra(SharedStateProtocol.EXTRA_OPEN_RADIAL_EDITOR, false) != true) return
        val left = intent.getBooleanExtra(SharedStateProtocol.EXTRA_RADIAL_EDITOR_SIDE, true)
        intent.removeExtra(SharedStateProtocol.EXTRA_OPEN_RADIAL_EDITOR)
        intent.removeExtra(SharedStateProtocol.EXTRA_RADIAL_EDITOR_SIDE)
        android.util.Log.w("FlymeFreeform", "RADIAL_EDITOR_DEEP_LINK left=$left")
        PendingNavigation.requestRadialEditor(left)
    }
}
