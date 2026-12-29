package io.github.mangi.flymefreeform.framework

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import io.github.mangi.flymefreeform.config.BubblePosition
import io.github.mangi.flymefreeform.config.ConfigSnapshotCodec
import io.github.mangi.flymefreeform.config.MoreButtonStyle
import io.github.mangi.flymefreeform.diagnostics.DiagnosticsLog
import io.github.mangi.flymefreeform.config.BubbleTimeoutAction
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.ModuleCategory
import io.github.mangi.flymefreeform.config.SharedSettings
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import io.github.mangi.flymefreeform.config.SuggestionKind
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.OutsideTapAction
import io.github.mangi.flymefreeform.config.withOutsideTapAction
import io.github.mangi.flymefreeform.config.withOutsideTapCloseMode
import io.github.mangi.flymefreeform.config.OutsideTapCloseMode
import io.github.mangi.flymefreeform.config.WindowGestureAction
import io.github.mangi.flymefreeform.config.PayActions
import io.github.mangi.flymefreeform.config.PinnedComponentCodec
import io.github.mangi.flymefreeform.config.SidePinnedApps
import io.github.mangi.flymefreeform.config.TriggerShape
import java.util.IdentityHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Service 102 的进程级所有者；所有同步 Binder 调用都串行限制在单一后台线程。 */
internal class FrameworkConnectionRepository(
    /** @author bomo 仅用于把配置变更推给 Hook 进程（见 [pushConfigToHooks]）。 */
    private val context: Context,
) {
    private val started = AtomicBoolean(false)
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, WORKER_THREAD_NAME) }
    private val liveServices = IdentityHashMap<XposedService, Unit>()
    private val diedBeforeBind = IdentityHashMap<XposedService, Unit>()
    private val pendingServices = IdentityHashMap<XposedService, Unit>()
    private val unavailableServices = IdentityHashMap<XposedService, FrameworkConnectionState>()
    private var activeConnection: ActiveConnection? = null

    /** 连接建立前排队等待落盘的共享状态（单线程 worker 内访问）。 */
    private val pendingRecent = ArrayDeque<ComponentName>()
    private var pendingCatalog: String? = null
    private var pendingBubblePosition: BubblePosition? = null

    private val mutableState = MutableStateFlow(FrameworkConnectionState())
    val state: StateFlow<FrameworkConnectionState> = mutableState.asStateFlow()

    private val serviceListener =
        object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                worker.execute { handleServiceBind(service) }
            }

            override fun onServiceDied(service: XposedService) {
                worker.execute { handleServiceDied(service) }
            }
        }

    // @author bomo 监听「更多」面板拖拽几何（Settings.Global）变化 → 设置页滑条实时同步。
    private val morePanelGeometryObserver =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                worker.execute {
                    val current = mutableState.value
                    if (!current.canChangeSettings) return@execute
                    val geo = SharedSettings.readMorePanelGeometry(context) ?: return@execute
                    val next =
                        current.settings.copy(
                            morePanelWidthPercent = geo[0],
                            morePanelHeightPercent = geo[1],
                            morePanelOffsetXDp = geo[2],
                            morePanelOffsetYDp = geo[3],
                        )
                    if (next == current.settings) return@execute
                    mutableState.value = current.copy(settings = next, issue = null)
                }
            }
        }

    // @author bomo 监听气泡位置（Settings.Global）变化 → 拖动/换边后 App 若在运行就即时落盘并刷新设置页。
    // ColorOS 会拦截发往后台/未启动 App 的广播，所以 Settings.Global 才是真源，广播只算即时提醒。
    private val bubblePositionObserver =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                worker.execute {
                    val position = SharedSettings.readBubblePosition(context) ?: return@execute
                    applyBubblePosition(position)
                }
            }
        }

    fun start() {
        check(started.compareAndSet(false, true)) { "Xposed Service listener is already registered" }
        XposedServiceHelper.registerListener(serviceListener)
        runCatching {
            context.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(SharedSettings.KEY_MORE_PANEL_GEOMETRY),
                false,
                morePanelGeometryObserver,
            )
            context.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(SharedSettings.KEY_BUBBLE_POSITION),
                false,
                bubblePositionObserver,
            )
        }
    }

    fun setModuleEnabled(enabled: Boolean) =
        updateSettings { it.copy(enabled = enabled) }

    fun setLeftCornerEnabled(enabled: Boolean) =
        updateSettings { it.copy(leftCornerEnabled = enabled) }

    fun setRightCornerEnabled(enabled: Boolean) =
        updateSettings { it.copy(rightCornerEnabled = enabled) }

    fun setCornerTriggerRangeDp(rangeDp: Int) =
        updateSettings {
            it.copy(
                cornerTriggerRangeDp =
                    ModulePreferences.coerceCornerTriggerRangeDp(rangeDp),
            )
        }

    /**
     * @author bomo 设置角落触发热区的形状（扇形 / 三角形）。
     * 只写配置；热区在三个宿主进程（systemui 角落窗口、launcher 抢占、system_server 指针监听）
     * 读取设置时生效，改变形状不需要重装模块。
     */
    fun setTriggerShape(shape: TriggerShape) =
        updateSettings { it.copy(triggerShape = shape) }

    /** @author bomo 设置三角形触发热区的横向长度（沿屏幕底边，dp）；扇形不使用。 */
    fun setTriggerHorizontalDp(horizontalDp: Int) =
        updateSettings {
            it.copy(
                triggerHorizontalDp =
                    ModulePreferences.coerceTriggerExtentDp(horizontalDp),
            )
        }

    /** @author bomo 设置三角形触发热区的纵向高度（沿屏幕侧边，dp）；扇形不使用。 */
    fun setTriggerVerticalDp(verticalDp: Int) =
        updateSettings { it.copy(triggerVerticalDp = ModulePreferences.coerceTriggerExtentDp(verticalDp)) }

    /**
     * @author bomo 设置「全部」面板的整体缩放百分比。
     * 只写配置；面板在**下次打开**时读取，因此不需要重启或重装。
     */
    fun setPanelScalePercent(percent: Int) =
        updateSettings {
            it.copy(
                panelScalePercent = ModulePreferences.coercePanelScalePercent(percent),
            )
        }

    /**
     * @author bomo 设置「更多」槽的呈现方式（四档，见 `MoreButtonStyle`）。
     * 只写配置；system_server 下次呼出扇形时读取，无需重启。
     */
    fun setMoreButtonStyle(style: MoreButtonStyle) = updateSettings { it.copy(moreButtonStyle = style) }

    /** @author bomo 扇形预览是否固定在设置页顶部（纯 App 侧观感开关，不影响浮层）。 */
    fun setMorePreviewPinned(pinned: Boolean) = updateSettings { it.copy(morePreviewPinned = pinned) }

    /** @author bomo 写入自定义「更多」素材（Base64 PNG；空串 = 清除）。 */
    fun setMoreCustomImage(base64: String) = updateSettings { it.copy(moreCustomImage = base64) }

    /** @author bomo 自定义素材的缩放 / 圆角 / 不透明度（百分比）。 */
    fun setMoreCustomTuning(
        scalePercent: Int,
        cornerPercent: Int,
        alphaPercent: Int,
    ) = updateSettings {
        it.copy(
            moreCustomScalePercent = ModulePreferences.coerceMoreCustomScalePercent(scalePercent),
            moreCustomCornerPercent = ModulePreferences.coerceMoreCustomCornerPercent(cornerPercent),
            moreCustomAlphaPercent = ModulePreferences.coerceMoreCustomAlphaPercent(alphaPercent),
        )
    }

    /**
     * @author bomo 设置自绘「更多」面板自定义几何（宽度/高度百分比 + 圆角 dp + 水平/垂直偏移 dp）。
     * 只写配置；面板在**下次打开**时读取，因此不需要重启或重装。
     */
    fun updateMorePanelGeometry(
        widthPercent: Int,
        heightPercent: Int,
        cornerRadiusDp: Int,
        offsetXDp: Int,
        offsetYDp: Int,
    ) {
        // @author bomo 滑条调整也写 Settings.Global：与面板拖拽共用同一真源，双向同步。
        SharedSettings.writeMorePanelGeometry(context, widthPercent, heightPercent, offsetXDp, offsetYDp)
        updateSettings {
            it.copy(
                morePanelWidthPercent =
                    ModulePreferences.coerceMorePanelWidthPercent(widthPercent),
                morePanelHeightPercent =
                    ModulePreferences.coerceMorePanelHeightPercent(heightPercent),
                morePanelCornerRadiusDp =
                    ModulePreferences.coerceMorePanelCornerRadiusDp(cornerRadiusDp),
                morePanelOffsetXDp =
                    ModulePreferences.coerceMorePanelOffsetXDp(offsetXDp),
                morePanelOffsetYDp =
                    ModulePreferences.coerceMorePanelOffsetYDp(offsetYDp),
            )
        }
    }

    /**
     * @author bomo 设置扇形外圈 / 内圈半径缩放百分比。
     * 只写配置；扇形在**下次呼出**时读取，因此不需要重启或重装。
     */
    fun setRadialRadiusPercent(percent: Int) =
        updateSettings {
            it.copy(
                radialRadiusPercent = ModulePreferences.coerceRadialRadiusPercent(percent),
            )
        }

    /** @author bomo 设置扇形选中圈描边厚度缩放百分比（50 ~ 250）。 */
    fun setSelectionRingWidthPercent(percent: Int) =
        updateSettings {
            it.copy(
                selectionRingWidthPercent =
                    ModulePreferences.coerceSelectionRingWidthPercent(percent),            )
        }

    /** @author bomo 设置扇形选中圈颜色 ARGB（[ModulePreferences.SELECTION_RING_COLOR_SYSTEM] = 跟随系统）。 */
    fun setSelectionRingColorArgb(argb: Int) =
        updateSettings { it.copy(selectionRingColorArgb = argb) }

    /**
     * @author bomo 设置扇形悬停超时（毫秒；0 = 禁用自动悬停）。
     * 只写配置；扇形在**下次呼出**时读取，因此不需要重启或重装。
     */
    fun setHoverTimeoutMs(millis: Int) =
        updateSettings {
            it.copy(hoverTimeoutMs = ModulePreferences.coerceHoverTimeoutMs(millis))
        }

    /**
     * @author bomo 设置内圈惯性转动阻尼系数（百分比，85 ~ 98）。
     * 只写配置；扇形在**下次呼出**时读取，因此不需要重启或重装。
     */
    fun setInnerSpinDampingPercent(percent: Int) =
        updateSettings { it.copy(innerSpinDampingPercent = ModulePreferences.coerceInnerSpinDampingPercent(percent)) }

    /** @author bomo 设置内圈转动立体感开关。 */
    fun setInnerSpinDepthEffect(enabled: Boolean) =
        updateSettings { it.copy(innerSpinDepthEffect = enabled) }

    /** @author bomo 设置悬停消失超时（毫秒；0 = 不自动消失）。 */
    fun setHoverDismissTimeoutMs(millis: Int) =
        updateSettings { it.copy(hoverDismissTimeoutMs = ModulePreferences.coerceHoverDismissTimeoutMs(millis)) }

    /** 手势位模型的写入口见 `WindowGestureSettings.kt`（本文件已顶到行数门禁基线）。 */

    /** @author bomo 外圈固定应用未满（少于 6 个）时，用最近使用的应用补齐（排除已固定项）。 */
    fun setFillOuterWithRecent(enabled: Boolean) =
        updateSettings { it.copy(fillOuterWithRecent = enabled) }

    fun setPauseInLandscape(enabled: Boolean) =
        updateSettings { it.copy(pauseInLandscape = enabled) }

    fun setPauseInGameMode(enabled: Boolean) =
        updateSettings { it.copy(pauseInGameMode = enabled) }

    /** @author bomo 小窗数量上限（0 = 跟随系统；迷你窗不占额度）。 */
    fun setZoomMaxWindows(count: Int) =
        updateSettings { it.copy(zoomMaxWindows = ModulePreferences.coerceZoomMaxWindows(count)) }

    /** @author bomo 叠放错开幅度（dp，0 = 跟随推荐）。 */
    fun setCascadeStepDp(stepDp: Int) =
        updateSettings { it.copy(cascadeStepDp = ModulePreferences.coerceCascadeStepDp(stepDp)) }

    /** @author bomo 解除应用准入限制（原厂黑名单里的应用也能进小窗）。 */
    fun setZoomAllowAnyApp(enabled: Boolean) =
        updateSettings { it.copy(zoomAllowAnyApp = enabled) }

    /** @author bomo 横屏小窗落点：0 = 跟随系统、1 = 靠左、2 = 靠右。 */
    fun setZoomLandscapeSide(side: Int) =
        updateSettings { it.copy(zoomLandscapeSide = ModulePreferences.coerceZoomLandscapeSide(side)) }

    /** @author bomo 贴边浮标同时保留个数；0 = 跟随系统。 */
    fun setFloatHandleMax(count: Int) =
        updateSettings { it.copy(floatHandleMax = ModulePreferences.coerceFloatHandleMax(count)) }

    /** @author bomo 边缘拖动变全屏（把小窗拖到左右边缘即最大化）。 */
    fun setEdgeDragFullScreen(enabled: Boolean) =
        updateSettings { it.copy(edgeDragFullScreen = enabled) }

    /** @author bomo 小窗手势卡片里系统默认手势只读行的显示开关（纯界面观感）。 */
    fun setShowSystemGestures(enabled: Boolean) =
        updateSettings { it.copy(showSystemGestures = enabled) }

    /** @author bomo 通知域：状态栏滚动通知总开关。 */
    fun setStatusScrollEnabled(enabled: Boolean) =
        updateSettings { it.copy(statusScrollEnabled = enabled) }

    /** @author bomo 通知域：滚动轮数（1..5）。 */
    fun setStatusScrollRounds(rounds: Int) =
        updateSettings { it.copy(statusScrollRounds = ModulePreferences.coerceStatusScrollRounds(rounds)) }

    /** @author bomo 通知域：滚动速度（px/s，40..300）。 */
    fun setStatusScrollSpeed(speed: Int) =
        updateSettings { it.copy(statusScrollSpeed = ModulePreferences.coerceStatusScrollSpeed(speed)) }

    /** @author bomo 通知域：滚动文字垂直位置（0 底部 → 100 顶部，50 默认）。 */
    fun setStatusScrollPosition(percent: Int) =
        updateSettings {
            it.copy(statusScrollPosition = ModulePreferences.coerceStatusScrollPosition(percent))
        }

    /** @author bomo 通知域：滚动文字字号（dp，运行时按状态栏高度封顶）。 */
    fun setStatusScrollFontDp(fontDp: Int) =
        updateSettings {
            it.copy(statusScrollFontDp = ModulePreferences.coerceStatusScrollFontDp(fontDp))
        }

    /** @author bomo 通知域：屏蔽系统悬浮通知横幅。 */
    fun setHeadsUpSilenced(enabled: Boolean) =
        updateSettings { it.copy(headsUpSilenced = enabled) }

    /** @author bomo 通知域：屏蔽范围切到「只屏蔽名单里的应用」。 */
    fun setHeadsUpOnlyListed(onlyListed: Boolean) =
        updateSettings { it.copy(headsUpOnlyListed = onlyListed) }

    /** @author bomo 通知域：只屏蔽名单（包名）；首次从全量切到名单时它就是生效边界。 */
    fun setHeadsUpSilencePackages(packages: List<String>) =
        updateSettings { it.copy(headsUpSilencePackages = packages.distinct()) }

    /** @author bomo 小窗域：长按迷你窗静音 / 再长按恢复。 */
    fun setMiniLongPressMute(enabled: Boolean) =
        updateSettings { it.copy(miniLongPressMute = enabled, miniLongPressPause = false) }

    /** @author bomo 小窗域：长按动作三态（关闭 / 静音 / 暂停播放），两者互斥。 */
    fun setMiniLongPressAction(action: String) = updateSettings {
        it.copy(miniLongPressMute = ModulePreferences.isLongPressMute(action), miniLongPressPause = ModulePreferences.isLongPressPause(action))
    }

    /** @author bomo 小窗域：长按应用浮标条的三态（2026-12-19 与迷你小窗拆开，各管一条）。 */
    fun setFloatStripLongPressAction(action: String) = updateSettings {
        it.copy(floatStripLongPressMute = ModulePreferences.isLongPressMute(action), floatStripLongPressPause = ModulePreferences.isLongPressPause(action))
    }

    /** @author bomo 小窗域：自动贴边开关。 */
    fun setAutoDockEnabled(enabled: Boolean) = updateSettings { it.copy(autoDockEnabled = enabled) }

    /** @author bomo 平行小窗：应用停在全屏二级页时，另开一个主界面小窗。 */
    fun setParallelZoomEnabled(enabled: Boolean) = updateSettings { it.copy(parallelZoomEnabled = enabled) }

    /** @author bomo 小窗域：自动贴边的应用名单。 */
    fun setAutoDockPackages(packages: List<String>) =
        updateSettings { it.copy(autoDockPackages = packages.distinct()) }

    /** @author bomo 通知域：气泡通知开关（名单为空时开关本身不生效）。 */
    fun setBubbleEnabled(enabled: Boolean) = updateSettings { it.copy(bubbleEnabled = enabled) }

    /** @author bomo 通知域：气泡的应用白名单。 */
    fun setBubblePackages(packages: List<String>) = updateSettings { it.copy(bubblePackages = packages.distinct()) }

    /** @author bomo 通知域（p4.17）：小窗联系人条总开关。 */
    fun setContactBarEnabled(enabled: Boolean) = updateSettings { it.copy(contactBarEnabled = enabled) }

    /** @author bomo 通知域（p4.17）：联系人条认哪些聊天应用；空 = 内置清单。 */
    fun setContactBarPackages(packages: List<String>) = updateSettings { it.copy(contactBarPackages = packages.distinct()) }

    /** @author bomo 通知域（p4.17）：联系人条外观与行为，下发到 SystemUI 侧生效。 */
    fun setContactBarShape(shape: String) =
        updateSettings { it.copy(contactBarShape = shape.takeIf { s -> s in ModulePreferences.CONTACT_BAR_SHAPES } ?: ModulePreferences.DEFAULT_CONTACT_BAR_SHAPE) }

    fun setContactBarCornerDp(dp: Int) =
        updateSettings { it.copy(contactBarCornerDp = dp.coerceIn(0, 28)) }

    fun setContactBarOpenInWindow(window: Boolean) =
        updateSettings { it.copy(contactBarOpenInWindow = window) }

    fun setContactBarKeepAfterOpen(keep: Boolean) =
        updateSettings { it.copy(contactBarKeepAfterOpen = keep) }

    fun setContactBarAutoHideSeconds(seconds: Int) =
        updateSettings { it.copy(contactBarAutoHideMs = seconds.coerceIn(0, 120).toLong() * 1000L) }

    /** @author bomo 通知域：气泡停留秒数（0 = 不自动处理）。 */
    fun setBubbleTimeoutSeconds(seconds: Int) =
        updateSettings { it.copy(bubbleTimeoutSeconds = ModulePreferences.coerceBubbleTimeoutSeconds(seconds)) }

    /** @author bomo 通知域：到点三态（变暗 / 贴边收起 / 直接消失）。 */
    fun setBubbleTimeoutAction(action: Int) =
        updateSettings { it.copy(bubbleTimeoutAction = BubbleTimeoutAction.coerce(action)) }

    /** @author bomo 通知域：内容浮层（气泡旁展开内容卡）。 */
    fun setBubblePreviewEnabled(enabled: Boolean) =
        updateSettings { it.copy(bubblePreviewEnabled = enabled) }

    /** @author bomo 通知域：即时建议总闸。 */
    fun setSuggestionEnabled(enabled: Boolean) =
        updateSettings { it.copy(suggestionEnabled = enabled) }

    /** @author bomo 通知域：即时建议的四个子项（手电筒 / 音乐 / 新装 / 剪贴板）。 */
    fun setSuggestionChild(kind: SuggestionKind, enabled: Boolean) =
        updateSettings { snapshot ->
            when (kind) {
                SuggestionKind.TORCH -> snapshot.copy(suggestionTorch = enabled)
                SuggestionKind.MUSIC -> snapshot.copy(suggestionMusic = enabled)
                SuggestionKind.INSTALL -> snapshot.copy(suggestionInstall = enabled)
                SuggestionKind.CLIPBOARD -> snapshot.copy(suggestionClipboard = enabled)
            }
        }

    /** @author bomo 横条沉浸（空闲时不绘制底部手势条）。 */
    fun setNavHandleImmersive(enabled: Boolean) = updateSettings { it.copy(navHandleImmersive = enabled) }

    /** @author bomo 系统域：重启后清空最近任务。 */
    fun setRecentsClearOnBoot(enabled: Boolean) = updateSettings { it.copy(recentsClearOnBoot = enabled) }

    /** @author bomo 系统域：锁屏数字键盘滑动输入。 */
    fun setKeyguardSlide(enabled: Boolean) = updateSettings { it.copy(keyguardSlide = enabled) }

    /** @author bomo 系统域：内容拖拽白名单开关。 */
    fun setDragUnlockEnabled(enabled: Boolean) =
        updateSettings { it.copy(dragUnlockEnabled = enabled) }

    /** @author bomo 系统域：内容拖拽白名单。 */
    fun setDragUnlockPackages(packages: List<String>) =
        updateSettings { it.copy(dragUnlockPackages = packages.distinct()) }

    /** @author bomo 系统域：多任务隐藏迷你窗卡片。 */
    fun setRecentsHideMini(enabled: Boolean) = updateSettings { it.copy(recentsHideMini = enabled) }

    /** @author bomo 系统域：侧滑扩展总开关（边缘内滑后继续上/下拉）。 */
    fun setSideSwipeEnabled(enabled: Boolean) =
        updateSettings { it.copy(sideSwipeEnabled = enabled) }

    /** @author bomo 系统域：侧滑扩展的动作（切小窗 / 开更多面板）。 */
    fun setSideSwipeMode(mode: Int) =
        updateSettings { it.copy(sideSwipeMode = ModulePreferences.coerceSideSwipeMode(mode)) }

    /** @author bomo 系统域：侧滑扩展的触发距离（dp）。 */
    fun setSideSwipeDistanceDp(distanceDp: Int) =
        updateSettings {
            it.copy(sideSwipeDistanceDp = ModulePreferences.coerceSideSwipeDistanceDp(distanceDp))
        }

    /** @author bomo 系统域：游戏模式下额外静默（总闸 + 气泡 + 即时建议）。 */
    fun setGameSilenceExtras(enabled: Boolean) =
        updateSettings { it.copy(gameSilenceExtras = enabled) }

    fun setGameSilenceBubble(enabled: Boolean) =
        updateSettings { it.copy(gameSilenceBubble = enabled) }

    fun setGameSilenceSuggestion(enabled: Boolean) =
        updateSettings { it.copy(gameSilenceSuggestion = enabled) }

    fun setGameSilenceAicy(enabled: Boolean) =
        updateSettings { it.copy(gameSilenceAicy = enabled) }

    /** @author bomo 系统域：软重启（开关 + 请求）。请求只写一个新的毫秒值，钩子侧只认「变大」。 */
    fun setSoftRebootEnabled(enabled: Boolean) =
        updateSettings { it.copy(softRebootEnabled = enabled) }

    fun requestSoftReboot() =
        updateSettings { it.copy(softRebootRequest = System.currentTimeMillis()) }

    /** @author bomo 系统域：聚合支付（总闸 + 四个动作）。 */
    fun setPayEnabled(enabled: Boolean) = updateSettings { it.copy(payEnabled = enabled) }

    /**
     * 按动作名写开关：设置页四行共用一条通路，加动作时只改 [PayActions]。
     * 未知动作原样返回（`copy` 一次、内容不变则不会触发落盘）。
     */
    fun setPayAction(
        action: String,
        enabled: Boolean,
    ) = updateSettings {
        when (action) {
            PayActions.WECHAT_PAYCODE -> it.copy(payWechatPaycode = enabled)
            PayActions.WECHAT_SCAN -> it.copy(payWechatScan = enabled)
            PayActions.ALIPAY_PAYCODE -> it.copy(payAlipayPaycode = enabled)
            PayActions.ALIPAY_SCAN -> it.copy(payAlipayScan = enabled)
            else -> it
        }
    }

    /** @author bomo 通用页：用备份里解出的快照整体替换当前配置（复用 [updateSettings]，落盘 + 推送一步到位）。 */
    fun restoreSettings(settings: ModuleSettingsSnapshot) = updateSettings { settings }

    /** @author bomo 轻量打开：通知点击开成小窗。 */
    fun setZoomLaunchNotice(enabled: Boolean) = updateSettings { it.copy(zoomLaunchNotice = enabled) }

    /** @author bomo 轻量打开：控制中心磁贴开成小窗。 */
    fun setZoomLaunchControlCenter(enabled: Boolean) = updateSettings { it.copy(zoomLaunchControlCenter = enabled) }

    /** @author bomo 轻量打开：应用间跳转开成小窗。 */
    fun setZoomLaunchInterApp(enabled: Boolean) =
        updateSettings { it.copy(zoomLaunchInterApp = enabled) }

    /** @author bomo 四大类总闸（三级门禁第二级）：只负责持久化，撤钩由广播后 system_server 侧 `applySettings` 完成。 */
    fun setCategoryEnabled(category: ModuleCategory, enabled: Boolean) =
        updateSettings {
            when (category) {
                ModuleCategory.Radial -> it.copy(categoryRadialEnabled = enabled)
                ModuleCategory.Zoom -> it.copy(categoryZoomEnabled = enabled)
                ModuleCategory.Notify -> it.copy(categoryNotifyEnabled = enabled)
                ModuleCategory.System -> it.copy(categorySystemEnabled = enabled)
            }
        }

    /** 写入内圈固定应用（独立的第二圈，上限 MAX_INNER_APPS）。 */
    fun setInnerPinnedComponents(components: List<ComponentName>) =
        updateSettings { settings ->
            settings.copy(
                innerPinsSaved = true,
                innerPinnedComponents =
                    components.distinct().take(ModulePreferences.MAX_INNER_APPS),
            )
        }

    fun setPinnedComponents(components: List<ComponentName>) =        updateSettings {
            it.copy(
                pinsSaved = true,
                pinnedComponents =
                    components.distinct().take(ModulePreferences.MAX_PINNED_APPS),
            )
        }

    /**
     * @author bomo 打开「左右分别设置」时把共享列表原样复制成两份，
     * 保证开关一开两侧不会突然空掉；关闭则只是切回共享列表，四份数据都留着。
     */
    fun setPerSidePinsEnabled(enabled: Boolean) =
        updateSettings { settings ->
            if (!enabled) {
                settings.copy(perSidePinsEnabled = false)
            } else {
                settings.copy(
                    perSidePinsEnabled = true,
                    leftPinned = settings.leftPinned.seededFrom(settings),
                    rightPinned = settings.rightPinned.seededFrom(settings),
                )
            }
        }

    /** 把一个角的两份列表从共享列表复制过来（已经保存过的不覆盖）。 */
    private fun SidePinnedApps.seededFrom(settings: ModuleSettingsSnapshot): SidePinnedApps =
        SidePinnedApps(
            outerSaved = true,
            outer = if (outerSaved) outer else settings.pinnedComponents.take(ModulePreferences.MAX_PINNED_APPS),
            innerSaved = true,
            inner = if (innerSaved) inner else settings.innerPinnedComponents.take(ModulePreferences.MAX_INNER_APPS),
        )

    fun setSidePinnedComponents(
        left: Boolean,
        components: List<ComponentName>,
    ) = updateSettings { settings ->
        val side = settings.sidePins(left)
        val updated =
            SidePinnedApps(
                outerSaved = true,
                outer = components.distinct().take(ModulePreferences.MAX_PINNED_APPS),
                innerSaved = side.innerSaved,
                inner = side.inner,
            )
        if (left) settings.copy(leftPinned = updated) else settings.copy(rightPinned = updated)
    }

    fun setSideInnerPinnedComponents(
        left: Boolean,
        components: List<ComponentName>,
    ) = updateSettings { settings ->
        val side = settings.sidePins(left)
        val updated =
            SidePinnedApps(
                outerSaved = side.outerSaved,
                outer = side.outer,
                innerSaved = true,
                inner = components.distinct().take(ModulePreferences.MAX_INNER_APPS),
            )
        if (left) settings.copy(leftPinned = updated) else settings.copy(rightPinned = updated)
    }

    fun requestMissingScopes() {
        worker.execute {
            val connection = activeConnection ?: return@execute
            val current = mutableState.value
            if (!current.canRequestScope) return@execute
            val requested = current.missingScopes.toList()
            val requesting = current.copy(isRequestingScope = true, issue = null)
            activeConnection = connection.copy(confirmedState = requesting)
            mutableState.value = requesting
            try {
                connection.service.requestScope(
                    requested,
                    object : XposedService.OnScopeEventListener {
                        override fun onScopeRequestApproved(approved: List<String>) {
                            worker.execute { refreshAfterScopeRequest(connection) }
                        }

                        override fun onScopeRequestFailed(message: String) {
                            worker.execute { finishScopeRequestWithError(connection) }
                        }
                    },
                )
            } catch (exception: XposedService.ServiceException) {
                finishScopeRequestWithError(connection)
            } catch (exception: UnsupportedOperationException) {
                finishScopeRequestWithError(connection)
            } catch (exception: SecurityException) {
                finishScopeRequestWithError(connection)
            } catch (exception: RuntimeException) {
                finishScopeRequestWithError(connection)
            }
        }
    }

    /** 读取侧边栏工具目录（由侧边栏进程广播、App 落盘）；未连接或未发布时返回 null。 */
    fun readToolCatalog(): String? =
        activeConnection?.preferences?.let { preferences ->
            runCatching { preferences.getString(ModulePreferences.KEY_TOOL_CATALOG, null) }.getOrNull()
        }

    /**
     * 记录一次「小窗打开」：最近的在最前，去重后截断。广播可能唤醒刚启动的 App（此时连接未建立），
     * 所以先入队，连上后由 [flushPendingSharedState] 补写。
     */
    fun recordRecentFreeform(component: ComponentName) {
        worker.execute {
            val preferences = activeConnection?.preferences
            if (preferences == null) {
                pendingRecent.remove(component)
                pendingRecent.addFirst(component)
                while (pendingRecent.size > ModulePreferences.MAX_RECENT_FREEFORM) pendingRecent.removeLast()
                Log.i(TAG, "SHARED_STATE_RECENT_DEFERRED ${component.flattenToString()}")
                return@execute
            }
            writeRecent(component, preferences)
        }
    }

    /** 写入侧边栏工具目录；未连接时排队，内容未变化时不重复落盘。 */
    fun writeToolCatalog(catalog: String) {
        if (catalog.isEmpty()) return
        worker.execute {
            val preferences = activeConnection?.preferences
            if (preferences == null) {
                pendingCatalog = catalog
                Log.i(TAG, "SHARED_STATE_CATALOG_DEFERRED")
                return@execute
            }
            writeCatalog(catalog, preferences)
        }
    }

    /** 框架连接建立后补写等待中的共享状态；由 [activateService] 触发。 */
    private fun flushPendingSharedState() {
        worker.execute {
            val preferences = activeConnection?.preferences ?: return@execute
            val catalog = pendingCatalog
            if (catalog != null) {
                pendingCatalog = null
                writeCatalog(catalog, preferences)
            }
            val deferred = pendingRecent.toList()
            pendingRecent.clear()
            // 队列头部是最新的，倒序补写才能保持"最近的在最前"。
            deferred.reversed().forEach { component -> writeRecent(component, preferences) }
            val position = pendingBubblePosition
            pendingBubblePosition = null
            if (position != null) {
                applySettingsNow { snapshot ->
                    snapshot.copy(
                        bubbleV4 =
                            snapshot.bubbleV4
                                .copy(
                                    dockSide = position.dockSide,
                                    stackYPercent = position.stackYPercent,
                                    dockAnchorPercent = position.dockAnchorPercent,
                                )
                                .normalized(),
                    )
                }
            }
            if (catalog != null || deferred.isNotEmpty()) {
                Log.i(TAG, "SHARED_STATE_FLUSHED recent=${deferred.size} catalog=${catalog != null}")
            }
        }
    }

    private fun writeRecent(component: ComponentName, preferences: SharedPreferences) {
        val current =
            PinnedComponentCodec
                .decodeRaw(
                    preferences.getString(ModulePreferences.KEY_RECENT_FREEFORM, "") ?: "",
                    ModulePreferences.MAX_RECENT_FREEFORM,
                )
                .mapNotNull(ComponentName::unflattenFromString)
        val next =
            (listOf(component) + current.filterNot { it == component })
                .take(ModulePreferences.MAX_RECENT_FREEFORM)
        runCatching {
            preferences
                .edit()
                .putString(
                    ModulePreferences.KEY_RECENT_FREEFORM,
                    next.joinToString("\n", transform = ComponentName::flattenToString),
                )
                .apply()
        }.onFailure { exception ->
            Log.w(TAG, "SHARED_STATE_RECENT_WRITE_FAILED", exception)
        }
    }

    private fun writeCatalog(catalog: String, preferences: SharedPreferences) {
        if (preferences.getString(ModulePreferences.KEY_TOOL_CATALOG, null) == catalog) return
        runCatching {
            preferences.edit().putString(ModulePreferences.KEY_TOOL_CATALOG, catalog).apply()
        }.onSuccess {
            Log.i(TAG, "SHARED_STATE_CATALOG_WRITTEN")
        }.onFailure { exception ->
            Log.w(TAG, "SHARED_STATE_CATALOG_WRITE_FAILED", exception)
        }
    }

    internal fun updateSettings(transform: (ModuleSettingsSnapshot) -> ModuleSettingsSnapshot) {
        worker.execute { applySettingsNow(transform) }
    }

    /** 气泡拖动/换边后的位置记忆：App 没启动时广播会被 ColorOS 拦下，真正兜底的是 Settings.Global。 */
    fun setBubblePosition(position: BubblePosition) {
        worker.execute { applyBubblePosition(position) }
    }

    private fun applyBubblePosition(position: BubblePosition) {
        if (activeConnection == null) {
            pendingBubblePosition = position.normalized()
            Log.i(TAG, "SHARED_STATE_POSITION_DEFERRED")
            return
        }
        val normalized = position.normalized()
        val before = mutableState.value.settings.bubbleV4
        applySettingsNow { snapshot ->
            snapshot.copy(
                bubbleV4 =
                    snapshot.bubbleV4
                        .copy(
                            dockSide = normalized.dockSide,
                            stackYPercent = normalized.stackYPercent,
                            dockAnchorPercent = normalized.dockAnchorPercent,
                        )
                        .normalized(),
            )
        }
        if (before.dockSide != normalized.dockSide ||
            before.stackYPercent != normalized.stackYPercent ||
            before.dockAnchorPercent != normalized.dockAnchorPercent
        ) {
            Log.i(TAG, "SHARED_STATE_POSITION_APPLIED_${normalized.dockSide}_${normalized.dockAnchorPercent}")
        }
    }

    private fun applySettingsNow(transform: (ModuleSettingsSnapshot) -> ModuleSettingsSnapshot) {
        val connection = activeConnection ?: return
        val previous = mutableState.value
        if (!previous.canChangeSettings) return
        val next = transform(previous.settings)
        if (next == previous.settings) return
        mutableState.value = previous.copy(isUpdating = true, issue = null)
        val committed = commitSettings(connection.preferences, next)
        if (activeConnection?.service !== connection.service) return
        if (committed) {
            val confirmed = previous.copy(settings = next, isUpdating = false, issue = null)
            activeConnection = connection.copy(confirmedState = confirmed)
            mutableState.value = confirmed
            // @author bomo 落盘后立刻推给 Hook 进程：那边读远端偏好是进程内缓存，不推就得重启才生效。
            pushConfigToHooks(next)
            DiagnosticsLog.info("SETTINGS_COMMITTED")
        } else {
            DiagnosticsLog.warn("SETTINGS_COMMIT_FAILED")
            isolateFailedConnection(connection, previous)
        }
    }

    /**
     * @author bomo 把最新配置推给 Hook 进程（system_server）：`RemotePreferences` 在那边只读且进程内缓存，
     * 监听器不跨进程回调，不推就得重启才生效（曾因此被报「添加扇形应用无效」）。推失败只记日志，真源是落盘。
     */
    private fun pushConfigToHooks(settings: ModuleSettingsSnapshot) {
        runCatching {
            val payload = ConfigSnapshotCodec.encode(settings)
            context.sendBroadcast(
                Intent(SharedStateProtocol.ACTION_CONFIG_CHANGED)
                    .putExtra(SharedStateProtocol.EXTRA_CONFIG, payload),
            )
            Log.i(TAG, "CONFIG_PUSH_SENT")
            DiagnosticsLog.info("CONFIG_PUSH_SENT")
        }.onFailure { exception ->
            Log.w(TAG, "CONFIG_PUSH_SEND_FAILED", exception)
            DiagnosticsLog.warn("CONFIG_PUSH_SEND_FAILED", exception)
        }
    }

    private fun handleServiceBind(service: XposedService) {
        if (diedBeforeBind.remove(service) != null) return
        if (liveServices.put(service, Unit) != null) return
        pendingServices[service] = Unit
        reconcileServices()
    }

    private fun handleServiceDied(service: XposedService) {
        if (liveServices.remove(service) == null) {
            diedBeforeBind[service] = Unit
            return
        }
        pendingServices.remove(service)
        unavailableServices.remove(service)
        if (activeConnection?.service === service) activeConnection = null
        reconcileServices()
    }

    private fun reconcileServices() {
        if (liveServices.size > 1 && hasDistinctFrameworks()) {
            mutableState.value = multipleServicesState()
            return
        }
        val service = liveServices.keys.firstOrNull()
        if (service == null) {
            activeConnection = null
            mutableState.value = FrameworkConnectionState()
            return
        }
        activeConnection?.takeIf { it.service === service }?.let { connection ->
            mutableState.value = connection.confirmedState
            return
        }
        unavailableServices[service]?.let { state ->
            mutableState.value = state
            return
        }
        if (pendingServices.remove(service) != null) {
            activateService(service)
            return
        }
        mutableState.value =
            FrameworkConnectionState(
                status = FrameworkConnectionStatus.Error,
                issue = FrameworkConnectionIssue.ConnectionFailed,
            )
    }

    private fun activateService(service: XposedService) {
        val result = probeService(service)
        if (result.connection != null) {
            unavailableServices.remove(service)
            activeConnection = result.connection
            flushPendingSharedState()
            DiagnosticsLog.info("FRAMEWORK_CONNECTED", "${result.state.frameworkName} ${result.state.frameworkVersion}")
        } else {
            activeConnection = null
            unavailableServices[service] = result.state
            DiagnosticsLog.warn("FRAMEWORK_UNAVAILABLE", detail = "${result.state.status} ${result.state.issue}")
        }
        mutableState.value = result.state
    }

    private fun probeService(service: XposedService): ProbeResult {
        var frameworkName: String? = null
        var frameworkVersion: String? = null
        var apiVersion: Int? = null
        return try {
            apiVersion = service.apiVersion
            frameworkName = service.frameworkName.normalizedMetadata()
            frameworkVersion = service.frameworkVersion.normalizedMetadata()
            val properties = service.frameworkProperties
            when {
                apiVersion < XposedService.API_102 ->
                    ProbeResult.failure(frameworkName, frameworkVersion, apiVersion, FrameworkConnectionIssue.ServiceApiTooOld)
                properties and XposedService.PROP_CAP_REMOTE == 0L ->
                    ProbeResult.failure(frameworkName, frameworkVersion, apiVersion, FrameworkConnectionIssue.RemoteCapabilityMissing)
                properties and XposedService.PROP_CAP_SYSTEM == 0L ->
                    ProbeResult.failure(frameworkName, frameworkVersion, apiVersion, FrameworkConnectionIssue.SystemCapabilityMissing)
                else -> {
                    val preferences = service.getRemotePreferences(ModulePreferences.GROUP)
                    val settings = readOrRepairSettings(preferences) ?: return ProbeResult.error(
                        frameworkName,
                        frameworkVersion,
                        apiVersion,
                        FrameworkConnectionIssue.WriteFailed,
                    )
                    // @author bomo 合并「更多」面板拖拽几何：面板内拖拽以 Settings.Global 为真源，
                    // 连接建立时覆盖本地偏好，保证设置页滑条与面板拖拽结果同步。
                    val mergedGeometry =
                        SharedSettings.readMorePanelGeometry(context)?.let { geo ->
                            settings.copy(
                                morePanelWidthPercent = geo[0],
                                morePanelHeightPercent = geo[1],
                                morePanelOffsetXDp = geo[2],
                                morePanelOffsetYDp = geo[3],
                            )
                        } ?: settings
                    // @author bomo 合并气泡拖动位置：拖动落盘走 Settings.Global（ColorOS 会拦下唤醒
                    // 未启动 App 的广播），连接建立时覆盖本地偏好，并补写回远端偏好供下次 Hook 启动读取。
                    val sharedPosition = SharedSettings.readBubblePosition(context)
                    val mergedSettings =
                        sharedPosition?.let { position ->
                            mergedGeometry.copy(
                                bubbleV4 =
                                    mergedGeometry.bubbleV4
                                        .copy(
                                            dockSide = position.dockSide,
                                            stackYPercent = position.stackYPercent,
                                            dockAnchorPercent = position.dockAnchorPercent,
                                        )
                                        .normalized(),
                            )
                        } ?: mergedGeometry
                    if (mergedSettings != settings && !commitSettings(preferences, mergedSettings)) {
                        return ProbeResult.error(frameworkName, frameworkVersion, apiVersion)
                    }
                    val scopes = service.scope.filterTo(linkedSetOf()) { it in FrameworkConnectionState.REQUIRED_SCOPES }
                    ProbeResult.connected(service, preferences, frameworkName, frameworkVersion, apiVersion, mergedSettings, scopes)
                }
            }
        } catch (exception: XposedService.ServiceException) {
            ProbeResult.error(frameworkName, frameworkVersion, apiVersion)
        } catch (exception: UnsupportedOperationException) {
            ProbeResult.failure(frameworkName, frameworkVersion, apiVersion, FrameworkConnectionIssue.RemoteCapabilityMissing)
        } catch (exception: SecurityException) {
            ProbeResult.error(frameworkName, frameworkVersion, apiVersion)
        } catch (exception: RuntimeException) {
            ProbeResult.error(frameworkName, frameworkVersion, apiVersion)
        }
    }

    private fun readOrRepairSettings(preferences: SharedPreferences): ModuleSettingsSnapshot? =
        try {
            ModuleSettingsSnapshot.readFrom(preferences)
        } catch (exception: ClassCastException) {
            ModuleSettingsSnapshot().takeIf { defaults -> commitSettings(preferences, defaults) }
        }

    private fun commitSettings(preferences: SharedPreferences, settings: ModuleSettingsSnapshot): Boolean =
        try {
            settings.writeTo(preferences.edit()).commit()
        } catch (exception: XposedService.ServiceException) {
            false
        } catch (exception: UnsupportedOperationException) {
            false
        } catch (exception: SecurityException) {
            false
        } catch (exception: RuntimeException) {
            false
        }

    private fun isolateFailedConnection(connection: ActiveConnection, previous: FrameworkConnectionState) {
        activeConnection = null
        DiagnosticsLog.warn("CONNECTION_ISOLATED", detail = "issue=${FrameworkConnectionIssue.WriteFailed}")
        val failed =
            previous.copy(
                status = FrameworkConnectionStatus.Error,
                isUpdating = false,
                isRequestingScope = false,
                issue = FrameworkConnectionIssue.WriteFailed,
            )
        unavailableServices[connection.service] = failed
        mutableState.value = failed
    }

    private fun refreshAfterScopeRequest(connection: ActiveConnection) {
        if (activeConnection?.service !== connection.service) return
        pendingServices[connection.service] = Unit
        activeConnection = null
        reconcileServices()
    }

    private fun finishScopeRequestWithError(connection: ActiveConnection) {
        if (activeConnection?.service !== connection.service) return
        val failed =
            connection.confirmedState.copy(
                isRequestingScope = false,
                issue = FrameworkConnectionIssue.ScopeRequestFailed,
            )
        activeConnection = connection.copy(confirmedState = failed)
        mutableState.value = if (liveServices.size > 1) multipleServicesState() else failed
    }

    /**
     * @author bomo 多个服务实例是否来自**不同**框架。
     *
     * 覆盖安装（`adb install -r` / 应用内升级）时会短暂同时存在新旧两个服务 binder：旧进程的
     * binder 还没走完死亡回调，新进程又注册了一个，`liveServices.size` 就到 2。旧逻辑一见 2 个
     * 就判 `MultipleServices` 并回落成只读默认值 —— 表现为"更新完打开设置，所有开关滑条都不能动、
     * 数值还变成默认"（2026-12-01 真机复现，重启应用进程才恢复）。
     *
     * 这里按「框架名 + 框架版本」去重：完全同源的多实例只当一次，继续连第一个；只有真出现两套
     * 不同框架（会争抢同一份配置，才可能分叉）才拦下来。
     */
    private fun hasDistinctFrameworks(): Boolean {
        val identities =
            liveServices.keys.mapNotNull { service ->
                runCatching { service.frameworkName.normalizedMetadata() to service.frameworkVersion.normalizedMetadata() }
                    .getOrNull()
            }.toSet()
        // 全是同一框架的多实例（含只剩一个可读身份的退化情况）→ 不算分叉
        if (identities.size <= 1) {
            Log.i(TAG, "MULTI_SERVICE_SAME_FRAMEWORK count=${liveServices.size}")
            return false
        }
        return true
    }

    private fun multipleServicesState() =
        FrameworkConnectionState(
            status = FrameworkConnectionStatus.Incompatible,
            issue = FrameworkConnectionIssue.MultipleServices,
        )

    private fun String.normalizedMetadata(): String? = trim().take(MAX_METADATA_LENGTH).ifEmpty { null }

    private data class ActiveConnection(
        val service: XposedService,
        val preferences: SharedPreferences,
        val confirmedState: FrameworkConnectionState,
    )

    private data class ProbeResult(val connection: ActiveConnection?, val state: FrameworkConnectionState) {
        companion object {
            fun connected(
                service: XposedService,
                preferences: SharedPreferences,
                frameworkName: String?,
                frameworkVersion: String?,
                apiVersion: Int,
                settings: ModuleSettingsSnapshot,
                scopes: Set<String>,
            ): ProbeResult {
                val state =
                    FrameworkConnectionState(
                        status = FrameworkConnectionStatus.Connected,
                        frameworkName = frameworkName,
                        frameworkVersion = frameworkVersion,
                        apiVersion = apiVersion,
                        settings = settings,
                        grantedScopes = scopes,
                    )
                return ProbeResult(ActiveConnection(service, preferences, state), state)
            }

            fun failure(name: String?, version: String?, api: Int?, issue: FrameworkConnectionIssue) =
                ProbeResult(
                    null,
                    FrameworkConnectionState(
                        status = FrameworkConnectionStatus.Incompatible,
                        frameworkName = name,
                        frameworkVersion = version,
                        apiVersion = api,
                        issue = issue,
                    ),
                )

            fun error(
                name: String?,
                version: String?,
                api: Int?,
                issue: FrameworkConnectionIssue = FrameworkConnectionIssue.ConnectionFailed,
            ) =
                ProbeResult(
                    null,
                    FrameworkConnectionState(
                        status = FrameworkConnectionStatus.Error,
                        frameworkName = name,
                        frameworkVersion = version,
                        apiVersion = api,
                        issue = issue,
                    ),
                )
        }
    }

    private companion object {
        const val WORKER_THREAD_NAME = "FlymeFreeform-Service"
        const val MAX_METADATA_LENGTH = 80

        /** 共享状态写入失败的日志标签。 */
        const val TAG = "FlymeFreeform"
    }
}
