package io.github.mangi.flymefreeform.platform.coloros

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.ConfigSnapshotCodec
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.SharedSettings
import java.util.ArrayDeque
import io.github.mangi.flymefreeform.config.ToolCatalogCodec
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.longPressAnyActive
import io.github.mangi.flymefreeform.config.longPressMuteActive
import io.github.mangi.flymefreeform.config.PayActions
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import io.github.mangi.flymefreeform.gesture.AdaptiveCornerGestureConfig
import io.github.mangi.flymefreeform.gesture.CornerGestureConfig
import io.github.mangi.flymefreeform.gesture.CornerGestureEngine
import io.github.mangi.flymefreeform.gesture.CornerTriggerRegion
import io.github.mangi.flymefreeform.gesture.GestureAction
import io.github.mangi.flymefreeform.hook.CornerSuppressionProbe
import io.github.mangi.flymefreeform.hook.ModuleOverlayState
import io.github.mangi.flymefreeform.hook.ModuleEnvironmentState
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import io.github.mangi.flymefreeform.hook.zoom.MiniWindowMute
import io.github.mangi.flymefreeform.hook.zoom.PillTouchMuteHook
import io.github.mangi.flymefreeform.window.CornerRadialOverlayView
import io.github.mangi.flymefreeform.window.cornerOverlayParams
import java.lang.reflect.Proxy
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** system_server 中的唯一长期所有者：WMS 指针监听、Overlay、目录缓存与启动适配。 */
internal class ColorOsFreeformCoordinator(
    private val module: XposedModule,
    private val controller: Any,
    private val classLoader: ClassLoader,
    private val configuration: ProcessConfiguration,
    private val environmentState: ModuleEnvironmentState,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) : CornerRadialOverlayView.Listener {
    private val context = readField(controller, "mContext") as Context
    private val handler = Handler(Looper.getMainLooper())
    private val catalogExecutor =
        ThreadPoolExecutor(
            1,
            1,
            0L,
            TimeUnit.MILLISECONDS,
            ArrayBlockingQueue<Runnable>(1),
            { task -> Thread(task, CATALOG_THREAD_NAME) },
            ThreadPoolExecutor.DiscardOldestPolicy(),
        )
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val gestureEngine = CornerGestureEngine()
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val launcher = ColorOsFreeformLauncher(context)
    /** @author bomo 平行小窗：判定 + 另起 task 启动 + 顶回原全屏 task。 */
    private val parallelZoom = ParallelZoomLauncher(context, handler, logger)
    private val zoomSwitcher = ColorOsZoomSwitcher(controller, context, logger)
    private val sidebar = ColorOsSidebarClient(context, handler, logger)

    /**
     * @author bomo 长按迷你窗静音：走同一条指针流（浮动窗口手势），与角区手势共用输入但互不影响。
     * 在 [start] 里创建：构造期拿不到已初始化的控制器状态，且 `packageManager` 首次访问开销大。
     */
    private var miniWindowMute: MiniWindowMute? = null
    @Volatile
    private var latestToolCatalog: String? = null

    /** 最近小窗内存列表（头部最新）；跨重启由配置播种，跨进程由 Settings.Global 供读。 */
    private val recentFreeformEntries = ArrayDeque<ComponentName>()

    /** 最近一次指针位置；工具执行时作为 PageRout 点击坐标传给侧边栏。 */
    @Volatile
    private var latestPointerX = 0f

    @Volatile
    private var latestPointerY = 0f

    private val appCatalog =
        ColorOsAppCatalog(
            context,
            catalogExecutor,
            logger,
            toolCatalog = { latestToolCatalog ?: configuration.readToolCatalog() },
        ) { snapshot ->
            handler.post {
                // 后台任务完成时配置可能已再次变化，旧结果不得覆盖新外观。
                if (snapshot.matches(lastSettings)) {
                    catalogSnapshot = snapshot
                    // @author bomo 分侧：浮层只认「当前这一次呼出的是哪个角」的那套清单。
                    overlay?.updateRadialAppearance(snapshot.forSide(overlayLeftSide))
                    // 预览与真机同一份清单：把实际渲染目录下发到 Settings.Global。
                    publishRadialCatalog(context, snapshot, logger)
                }
            }
        }
    init {
        // 侧边栏直发 App 的广播会被 ColorOS 后台启动管控拦截，改经 system_server 转发。
        sidebar.onToolCatalog = ::publishToolCatalogToApp
        // 「最近小窗」点击：侧边栏无法自建小窗，转回 system_server 走既有启动链路。
        sidebar.onRecentComponent = { component ->
            handler.post { publishRecentFreeform(component) }
        }
        sidebar.onLaunchComponent = { component ->
            handler.post {
                if (isGestureEnvironmentAllowed()) {
                    launchCommittedApp(RadialAppEntry(component, component.className, EMPTY_ICON))
                }
            }
        }
    }

    private val packageReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (lastSettings.enabled) appCatalog.refresh(lastSettings)
            }
        }

    @Volatile
    private var catalogSnapshot = AppCatalogSnapshot()
    /** @author bomo 本次呼出的浮层属于哪个角（分侧清单取用 + 长按编辑入口定位）。 */
    private var overlayLeftSide = true
    private var pointerListener: Any? = null

    /** ColorOS 17 起的主链路：本进程 gesture monitor（可按需 pilfer 抢流）。 */
    private var gestureMonitor: SystemServerGestureMonitor? = null
    @Volatile
    private var pointerRegistered = false
    @Volatile
    private var pointerGeneration = 0L
    private var overlay: CornerRadialOverlayView? = null
    private var morePanelActive = false
    /** @author bomo 悬停态下是否正进行一段完整触摸手势（DOWN→…→UP 尚未结束）。 */
    private var hoverTouchActive = false
    private var lastSettings = ModuleSettingsSnapshot(enabled = false)
    private var activeEnvironmentApproved = false
    private var activeGestureConfig: CornerGestureConfig? = null
    private val pointerQueueLock = Any()
    private var pendingMove: QueuedPointerEvent? = null
    private var movePosted = false
    private var lastOverlayFailureLogAt = -OVERLAY_FAILURE_LOG_INTERVAL_MS

    /** 诊断用：每段手势只记前几次 MOVE，定位「事件没到」与「阈值没到」。 */
    private var diagMoveCount = 0

    /** @author bomo 侧滑扩展的接收端：懒初始化，关着开关的用户不为它付任何开销。 */
    private val sideSwipeBridge: ColorOsSideSwipeBridge by lazy {
        ColorOsSideSwipeBridge(context, handler, configuration, controller, logger, ::openMorePanelFromSide)
    }

    fun start() {
        // @author bomo 系统手势抑制侧（SystemGestureSuppressor）只负责在热区内吞事件，
        // 「哪里算热区、现在该不该接管」一律回到这里判定，避免两条链路口径漂移。
        CornerSuppressionProbe.bind(::isCornerHotZoneHit)
        handler.post {
            recentFreeformEntries.addAll(configuration.readRecentFreeform())
            miniWindowMute = MiniWindowMute(
                context = context,
                controller = controller,
                configuration = configuration,
                classLoader = classLoader,
                handler = handler,
                logger = logger,
            )
            // @author bomo 贴边浮标的触摸在 system_server 自己加的 View 上（窗口表实测），
            // 所以这条也要在本进程挂，直接走同一套静音台账，不用设置项中转。
            PillTouchMuteHook(module, configuration) { packageName, taskId ->
                miniWindowMute?.toggleFromPill(packageName, taskId)
            }.install(classLoader)
            // 迷你窗被点一下 → 通知 SystemUI 提前起气泡补间（终态矩形要等 800ms 才吐出来）。
            miniWindowMute?.onMiniTap = { rect -> broadcastMiniRestore(rect) }
            registerToolRequestReceiver()
            registerConfigPushReceiver()
            // @author bomo 侧滑扩展：SystemUI 判出「滑够了」之后从这里落地动作。
            sideSwipeBridge.register()
            // 开机主动拉目录：Settings 副本不再依赖"用户先开一次面板"。
            sidebar.requestToolCatalog()
            environmentState.start(context)
            environmentState.observe { applySettings(configuration.snapshot) }
            registerPackageObserver()
            configuration.observe {
                handler.post { applySettings(configuration.snapshot) }
            }
        }
        logger(Log.INFO, "SYSTEM_GESTURE_COORDINATOR_READY", null)
    }

    private fun registerPackageObserver() {
        try {
            val filter =
                IntentFilter().apply {
                    addAction(Intent.ACTION_PACKAGE_ADDED)
                    addAction(Intent.ACTION_PACKAGE_CHANGED)
                    addAction(Intent.ACTION_PACKAGE_REMOVED)
                    addAction(Intent.ACTION_PACKAGE_REPLACED)
                    addDataScheme("package")
                }
            // Coordinator 与 system_server 同生命周期；热重载被拒绝，因此只注册一次。
            context.registerReceiver(packageReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "PACKAGE_OBSERVER_UNAVAILABLE", exception)
        }
    }

    private fun applySettings(settings: ModuleSettingsSnapshot) {
        val selectionChanged =
            settings.pinsSaved != lastSettings.pinsSaved ||
                settings.pinnedComponents != lastSettings.pinnedComponents
        lastSettings = settings
        // @author bomo 长按静音被关掉（或模块整体停用 / 小窗大类关闸）时，把还静着的应用放回去：
        // per-uid 增益留在 AudioService 里不会自己恢复，不回收就是「这个应用永久没声音」。
        // 2026-12-19：迷你小窗与贴边浮标条是两个独立开关，两条都关才整体放回。
        if (!settings.enabled || !settings.longPressMuteActive) miniWindowMute?.releaseAll()
        // @author bomo 三级门禁第二级：呼出菜单大类关闭时整条链路撤销（撤钩 + 撤窗 + 取消手势），
        // 而不是留一个「判定为 false」的空转监听器继续占输入流。
        val radialActive =
            environmentState.isGestureAllowed(refreshKeyguard = true) &&
                settings.categoryRadialEnabled &&
                (settings.leftCornerEnabled || settings.rightCornerEnabled)
        // @author bomo 指针流是两条功能共用的：长按静音（小窗域）不依赖菜单大类，只要它开着，
        // 监听器就得留着；角区手势自己在 handlePointerEvent 里按大类总闸再判一次。
        val muteActive = settings.enabled && settings.longPressAnyActive
        if (radialActive || muteActive) {
            val resuming = !pointerRegistered
            registerPointerListener()
            if (radialActive &&
                (resuming || selectionChanged || !catalogSnapshot.matches(settings) || catalogSnapshot.radialApps.isEmpty())
            ) {
                appCatalog.refresh(settings, reloadApps = resuming || selectionChanged || catalogSnapshot.radialApps.isEmpty())
            }
        } else {
            sidebar.cancel()
            unregisterPointerListener()
            activeEnvironmentApproved = false
            activeGestureConfig = null
            gestureEngine.cancel()
            removeOverlay()
        }
    }

    private fun registerPointerListener() {
        if (pointerRegistered) return
        val generation = pointerGeneration
        if (registerGestureMonitor(generation)) return
        try {
            val listenerInterface =
                Class.forName(
                    "android.view.WindowManagerPolicyConstants\$PointerEventListener",
                    false,
                    classLoader,
                )
            val listener =
                Proxy.newProxyInstance(classLoader, arrayOf(listenerInterface)) { proxy, method, args ->
                    when (method.name) {
                        "onPointerEvent" -> {
                            val event = args?.firstOrNull() as? MotionEvent
                            if (event != null) enqueuePointerEvent(event, generation)
                            null
                        }
                        "hashCode" -> System.identityHashCode(proxy)
                        "equals" -> proxy === args?.firstOrNull()
                        "toString" -> "FlymeFreeformPointerListener"
                        else -> null
                    }
                }
            val windowManagerService = readWindowManagerService()
            val register = findMethod(windowManagerService.javaClass, "registerPointerEventListener", 2)
            register.invoke(windowManagerService, listener, Display.DEFAULT_DISPLAY)
            pointerListener = listener
            pointerRegistered = true
            logger(Log.INFO, "SYSTEM_POINTER_LISTENER_REGISTERED", null)
        } catch (exception: ReflectiveOperationException) {
            logger(Log.WARN, "SYSTEM_POINTER_LISTENER_UNAVAILABLE", exception)
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "SYSTEM_POINTER_LISTENER_FAILED", exception)
        }
    }

    private fun registerGestureMonitor(generation: Long): Boolean {
        val monitor =
            SystemServerGestureMonitor(
                context = context,
                onEvent = { event -> enqueuePointerEvent(event, generation) },
                logger = logger,
            )
        if (!monitor.start(MONITOR_NAME)) {
            monitor.stop()
            return false
        }
        gestureMonitor = monitor
        pointerRegistered = true
        logger(Log.INFO, "SYSTEM_GESTURE_MONITOR_REGISTERED", null)
        return true
    }

    /**
     * @author bomo 供系统手势抑制侧询问：这一点是否该由模块独占。
     *
     * 只做纯计算与状态读取，不碰窗口、不投递任务：调用方是 WMS 的输入线程，
     * 任何阻塞都会直接体现为整机输入迟滞。
     */
    private fun isCornerHotZoneHit(x: Float, y: Float): Boolean {
        if (!pointerRegistered) return false
        val settings = lastSettings
        if (!settings.enabled) return false
        // 呼出菜单大类关闭后，热区口径必须认为「没有角区」，抑制侧才不会继续吞边缘滑动。
        if (!settings.categoryRadialEnabled) return false
        if (!settings.leftCornerEnabled && !settings.rightCornerEnabled) return false
        if (!environmentState.isGestureAllowed()) return false
        val metrics = context.resources.displayMetrics
        return CornerTriggerRegion.detectSide(
            x = x,
            y = y,
            displayWidth = metrics.widthPixels.toFloat(),
            displayHeight = metrics.heightPixels.toFloat(),
            zone = CornerTriggerRegion.of(settings, metrics.density),
            leftEnabled = settings.leftCornerEnabled,
            rightEnabled = settings.rightCornerEnabled,
        ) != null
    }

    private fun enqueuePointerEvent(event: MotionEvent, generation: Long) {
        if (!pointerRegistered || generation != pointerGeneration) return
        val copy = QueuedPointerEvent(MotionEvent.obtain(event), generation)
        if (event.actionMasked != MotionEvent.ACTION_MOVE) {
            val precedingMove =
                synchronized(pointerQueueLock) {
                    pendingMove.also { pendingMove = null }
                }
            handler.post {
                precedingMove?.let(::processPointerEvent)
                processPointerEvent(copy)
            }
            return
        }
        var shouldPost = false
        synchronized(pointerQueueLock) {
            pendingMove?.event?.recycle()
            pendingMove = copy
            if (!movePosted) {
                movePosted = true
                shouldPost = true
            }
        }
        if (shouldPost) handler.post(::drainPendingMove)
    }

    private fun drainPendingMove() {
        val event =
            synchronized(pointerQueueLock) {
                movePosted = false
                pendingMove.also { pendingMove = null }
            } ?: return
        processPointerEvent(event)
    }

    private fun processPointerEvent(queued: QueuedPointerEvent) {
        latestPointerX = queued.event.x
        latestPointerY = queued.event.y
        val event = queued.event
        try {
            if (queued.generation != pointerGeneration || !pointerRegistered) return
            handlePointerEvent(event)
        } catch (exception: RuntimeException) {
            gestureEngine.cancel()
            removeOverlay()
            unregisterPointerListener()
            logger(Log.ERROR, "SYSTEM_POINTER_PROCESSING_FAILED", exception)
        } finally {
            event.recycle()
        }
    }

    private fun unregisterPointerListener() {
        pointerGeneration++
        clearPendingMove()
        pointerRegistered = false
        val monitor = gestureMonitor
        if (monitor != null) {
            gestureMonitor = null
            monitor.stop()
            pointerListener = null
            return
        }
        val listener = pointerListener ?: return
        try {
            val windowManagerService = readWindowManagerService()
            val unregister = findMethod(windowManagerService.javaClass, "unregisterPointerEventListener", 2)
            unregister.invoke(windowManagerService, listener, Display.DEFAULT_DISPLAY)
        } catch (exception: ReflectiveOperationException) {
            logger(Log.WARN, "SYSTEM_POINTER_LISTENER_REMOVE_FAILED", exception)
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "SYSTEM_POINTER_LISTENER_REMOVE_FAILED", exception)
        } finally {
            pointerListener = null
        }
    }

    private fun clearPendingMove() {
        synchronized(pointerQueueLock) {
            pendingMove?.event?.recycle()
            pendingMove = null
            movePosted = false
        }
    }

    private fun handlePointerEvent(event: MotionEvent) {
        if (morePanelActive) return
        // @author bomo 浮动窗口手势（长按迷你窗静音）：与角区手势共用一条指针流，先看它。
        // 它自己按「模块 + 小窗大类 + 开关」判定，不受角区门禁影响；命中过就继续往下走，
        // 系统那一侧本来也不会再收到这段长按（窗口在浮动形态里，点击由系统自己的触摸区处理）。
        if (miniWindowMute?.onEvent(event) == true) return
        val settings = lastSettings
        // @author bomo 菜单大类关闸时角区链路整条不工作（监听器可能因为长按静音还留着）。
        if (!settings.categoryRadialEnabled) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) cancelActiveGesture()
            return
        }
        if (!pointerRegistered || !environmentState.isGestureAllowed()) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                logger(Log.WARN, "POINTER_DROP_ENV_reg=$pointerRegistered " + environmentState.diagSnapshot(), null)
            }
            cancelActiveGesture()
            return
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            activeEnvironmentApproved = isGestureEnvironmentAllowed()
            if (!activeEnvironmentApproved) {
                logger(
                    Log.WARN,
                    "POINTER_DROP_FOREGROUND pak=" + (focusedWindowPackage() ?: "null") + " " +
                        environmentState.diagSnapshot(),
                    null,
                )
                activeGestureConfig = null
                return
            }
        } else if (!activeEnvironmentApproved) {
            return
        }
        // @author bomo 悬停态下的完整触摸手势：扇形已稳定悬停、手势引擎已 reset，DOWN/MOVE/UP
        // 都直接交给 overlay——滑动内圈转动（可多次）、tap 内外圈应用打开、tap 空白关闭。
        val hoverOverlay = overlay
        if (hoverTouchActive || (event.actionMasked == MotionEvent.ACTION_DOWN && hoverOverlay?.isHoverModeActive == true)) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    hoverTouchActive = true
                    hoverOverlay?.updateGesture(event.x, event.y)
                }
                MotionEvent.ACTION_MOVE -> {
                    val index = event.findPointerIndex(event.getPointerId(0)).coerceAtLeast(0)
                    hoverOverlay?.updateGesture(event.getX(index), event.getY(index))
                }
                MotionEvent.ACTION_UP -> {
                    hoverTouchActive = false
                    hoverOverlay?.finishGesture()
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    hoverTouchActive = false
                    hoverOverlay?.cancelGesture()
                }
            }
            return
        }
        if (overlay != null && !isDynamicEnvironmentAllowed()) {
            activeEnvironmentApproved = false
            cancelActiveGesture()
            return
        }
        val metrics = context.resources.displayMetrics
        val config =
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                AdaptiveCornerGestureConfig.create(
                    displayWidth = metrics.widthPixels.toFloat(),
                    displayHeight = metrics.heightPixels.toFloat(),
                    touchSlop = touchSlop,
                    density = metrics.density,
                    // @author bomo 热区由设置的形状 + 横/纵长度（三角形）与半径（扇形）决定。
                    triggerZone = CornerTriggerRegion.of(settings, metrics.density),
                    leftEnabled = settings.leftCornerEnabled,
                    rightEnabled = settings.rightCornerEnabled,
                ).also { activeGestureConfig = it }
            } else {
                activeGestureConfig ?: return
            }
        val action =
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN ->
                    gestureEngine.down(event.getPointerId(0), event.x, event.y, config).also {
                        diagMoveCount = 0
                        if (settings.debugGestureTrace) {
                            logger(
                                Log.INFO,
                                "GESTURE_DOWN_" + (if (activeGestureConfig != null) "cfgov" else "cfg?") +
                                    "_x=" + event.x.toInt() + "_y=" + event.y.toInt() + "_in=" +
                                    config.inwardThreshold.toInt() + "_up=" + config.upwardThreshold.toInt(),
                                null,
                            )
                        }
                    }
                MotionEvent.ACTION_MOVE -> {
                    val index = event.findPointerIndex(event.getPointerId(0)).coerceAtLeast(0)
                    val moveX = event.getX(index)
                    val moveY = event.getY(index)
                    gestureEngine
                        .move(
                            event.getPointerId(index),
                            event.pointerCount,
                            moveX,
                            moveY,
                            config,
                        )
                        .also { moveAction ->
                            if (settings.debugGestureTrace && diagMoveCount < 3) {
                                diagMoveCount++
                                logger(
                                    Log.INFO,
                                    "GESTURE_MOVE_" + moveAction.javaClass.simpleName +
                                        "_x=" + moveX.toInt() + "_y=" + moveY.toInt() + "_pc=" + event.pointerCount,
                                    null,
                                )
                            }
                        }
                }
                MotionEvent.ACTION_UP -> gestureEngine.up(event.getPointerId(event.actionIndex))
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> gestureEngine.cancel()
                else -> if (gestureEngine.isClaimed) gestureEngine.cancel() else GestureAction.Ignore
            }
        when (action) {
            is GestureAction.Activate -> {
                logger(Log.INFO, "GESTURE_ACTIVATE", null)
                // @author bomo 只有确认是角落斜推的这一帧才抢流：DOWN 就抢会把普通点击一并吞掉。
                gestureMonitor?.pilfer()
                showOverlay(
                    side = action.side,
                    x = action.x,
                    y = action.y,
                )
            }
            is GestureAction.Update -> {
                val selected = overlay?.updateGesture(action.x, action.y)
                gestureEngine.setSelection(selected)
            }
            is GestureAction.Commit -> overlay?.finishGesture()
            GestureAction.Cancel -> overlay?.cancelGesture()
            GestureAction.Ignore, GestureAction.PassThrough -> Unit
        }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            activeEnvironmentApproved = false
            activeGestureConfig = null
            gestureMonitor?.stopPilfer()
        }
    }

    private fun showOverlay(
        side: io.github.mangi.flymefreeform.gesture.CornerSide,
        x: Float,
        y: Float,
    ) {
        removeOverlay()
        morePanelActive = false
        overlayLeftSide = side == io.github.mangi.flymefreeform.gesture.CornerSide.Left
        // @author bomo 面板窗口可聚焦：搜索框需要连接系统输入法（IME）。
        val params = createOverlayParams(focusable = true)
        var view: CornerRadialOverlayView? = null
        try {
            view = CornerRadialOverlayView(context, this)
            // @author bomo 面板拖拽几何以 Settings.Global 为真源（拖拽松手写入），
            // 每次呼出读取覆盖本地设置值，保证「记住拖拽位置、下次直接显示」。
            val panelGeo = SharedSettings.readMorePanelGeometry(context)
            view.begin(
                side = side,
                // @author bomo 分侧：只把本次这个角的清单交给浮层，浮层内部逻辑完全不用改。
                catalog = catalogSnapshot.forSide(overlayLeftSide),
                x = x,
                y = y,
                radiusScale = lastSettings.radialRadiusPercent / 100f,
                selectionRingWidthScale = lastSettings.selectionRingWidthPercent / 100f,
                selectionRingColorArgb = lastSettings.selectionRingColorArgb,
                moreButtonStyle = lastSettings.moreButtonStyle,
                moreCustomImage = lastSettings.moreCustomImage,
                moreCustomScalePercent = lastSettings.moreCustomScalePercent,
                moreCustomCornerPercent = lastSettings.moreCustomCornerPercent,
                moreCustomAlphaPercent = lastSettings.moreCustomAlphaPercent,
                morePanelWidthPercent = panelGeo?.get(0) ?: lastSettings.morePanelWidthPercent,
                morePanelHeightPercent = panelGeo?.get(1) ?: lastSettings.morePanelHeightPercent,
                morePanelCornerRadiusDp = lastSettings.morePanelCornerRadiusDp,
                morePanelOffsetXDp = panelGeo?.get(2) ?: lastSettings.morePanelOffsetXDp,
                morePanelOffsetYDp = panelGeo?.get(3) ?: lastSettings.morePanelOffsetYDp,
                hoverTimeoutMs = lastSettings.hoverTimeoutMs,
                innerSpinDampingPercent = lastSettings.innerSpinDampingPercent,
                innerSpinDepthEffect = lastSettings.innerSpinDepthEffect,
                hoverDismissTimeoutMs = lastSettings.hoverDismissTimeoutMs,
            )
            overlay = view
            // @author bomo 聚合支付：把「该显示哪几格」在呼出时一次性交给面板（空列表＝功能关着）。
            view.payActions = lastSettings.enabledPayActions
            windowManager.addView(view, params)
            ModuleOverlayState.visible = true
        } catch (exception: RuntimeException) {
            handleOverlayFailure(view, "SYSTEM_OVERLAY_ADD_FAILED", exception)
        } catch (error: LinkageError) {
            handleOverlayFailure(view, "SYSTEM_OVERLAY_ADD_FAILED", error)
        }
    }

    private fun handleOverlayFailure(
        view: CornerRadialOverlayView?,
        diagnosticCode: String,
        throwable: Throwable,
    ) {
        gestureEngine.cancel()
        if (view != null) {
            overlay = view
            removeOverlay()
        } else {
            overlay = null
        }
        logOverlayFailure(diagnosticCode, throwable)
    }

    private fun logOverlayFailure(
        diagnosticCode: String,
        throwable: Throwable,
    ) {
        val now = SystemClock.uptimeMillis()
        if (now - lastOverlayFailureLogAt >= OVERLAY_FAILURE_LOG_INTERVAL_MS) {
            lastOverlayFailureLogAt = now
            logger(Log.WARN, diagnosticCode, throwable)
        }
    }

    override fun onAppCommitted(entry: RadialAppEntry) {
        val generation = pointerGeneration
        activeEnvironmentApproved = false
        gestureEngine.cancel()
        removeOverlay()
        handler.post {
            if (generation == pointerGeneration) launchCommittedApp(entry)
        }
    }

    /**
     * @author bomo 聚合支付二级页点了某一格。
     *
     * 与普通应用同一条路：先撤面板，再在下一帧启动（撤窗口与启动放在同一帧里，
     * 支付页会看到自己盖在「正在关闭的浮层」上）。窗口形态跟随小窗大类总闸：
     * 开着就落成小窗，关着就普通全屏启动 —— 点了必须有反应。
     */
    override fun onPayCommitted(action: String) {
        val generation = pointerGeneration
        activeEnvironmentApproved = false
        gestureEngine.cancel()
        removeOverlay()
        handler.post {
            if (generation != pointerGeneration) return@post
            if (!isGestureEnvironmentAllowed()) {
                logger(Log.WARN, "PAY_LAUNCH_ENV_BLOCKED $action", null)
                return@post
            }
            val intent = PayActions.intentOf(action)
            if (intent == null) {
                logger(Log.WARN, "PAY_LAUNCH_UNKNOWN_ACTION $action", null)
                return@post
            }
            val freeform = lastSettings.categoryZoomEnabled
            when (val result = launcher.launchIntent(intent, freeform)) {
                FreeformLaunchResult.Started ->
                    logger(Log.INFO, "PAY_LAUNCH_STARTED $action freeform=$freeform", null)
                FreeformLaunchResult.TargetUnavailable ->
                    logger(Log.WARN, "PAY_LAUNCH_TARGET_UNAVAILABLE $action", null)
                is FreeformLaunchResult.Failed -> logger(Log.WARN, result.diagnosticCode, result.cause)
            }
        }
    }

    private fun launchCommittedApp(entry: RadialAppEntry) {
        if (!isGestureEnvironmentAllowed()) return
        // 工具（小布识屏 / 屏幕翻译等）是侧边栏进程内的 AbsTool，不能当应用启动：
        // 转交侧边栏执行，不创建小窗，因此也不计入「最近小窗」。
        if (ModulePreferences.isToolComponent(entry.component)) {
            if (!isGestureEnvironmentAllowed()) {
                // 环境闸门（横屏/游戏模式/关键系统界面前台）拦截时不触发执行，之前是静默的。
                logger(Log.WARN, "TOOL_LAUNCH_ENV_BLOCKED ${entry.component.className}", null)
                return
            }
            logger(
                    Log.INFO,
                    "TOOL_LAUNCH_ATTEMPT ${entry.component.className} @${latestPointerX.toInt()},${latestPointerY.toInt()}",
                    null,
                )
            if (!sidebar.runTool(entry.component.className, latestPointerX, latestPointerY)) {
                logger(Log.WARN, "TOOL_LAUNCH_REJECTED ${entry.component.className}", null)
            }
            return
        }
        // @author bomo 三级门禁第二级：小窗大类关闭 → 不建小窗、不写「最近小窗」，
        // 只做一次普通全屏启动，保证点击仍有反馈。
        val zoomEnabled = lastSettings.categoryZoomEnabled
        if (!zoomEnabled) logger(Log.INFO, "ZOOM_CATEGORY_OFF_FULLSCREEN ${entry.component.className}", null)
        val launchResult =
            if (zoomEnabled) {
                // @author bomo 平行小窗（P4-F）：停在全屏二级页时另开「主界面」小窗，原页原地留着。
                if (parallelZoom.tryLaunch(entry.component, lastSettings.parallelZoomActive)) {
                    publishRecentFreeform(entry.component)
                    return
                }
                // 按窗口形态分流：焦点全屏→就地变小窗；可见小窗→迷你窗；迷你窗/贴边→恢复小窗。
                if (zoomSwitcher.cycleWindowForm(entry.component.packageName)) {
                    return publishRecentFreeform(entry.component)
                }
                launcher.launch(entry.component)
            } else {
                launcher.launchFullscreen(entry.component)
            }
        when (launchResult) {
            FreeformLaunchResult.Started ->
                if (zoomEnabled) publishRecentFreeform(entry.component)
            FreeformLaunchResult.TargetUnavailable ->
                // 打点带组件名：静默吞点击时也能从日志反查是哪个图标解析失败。
                logger(Log.WARN, "FREEFORM_LAUNCH_TARGET_UNAVAILABLE " + entry.component.flattenToShortString(), null)
            is FreeformLaunchResult.Failed ->
                logger(Log.WARN, launchResult.diagnosticCode, launchResult.cause)
        }
    }

    /** 迷你窗被点一下（抬手那一刻）→ 通知 SystemUI 提前起补间，见 [MiniRestoreSender]。 */
    private fun broadcastMiniRestore(rect: android.graphics.Rect) =
        MiniRestoreSender.send(context, rect, logger)

    /**
     * App 打开设置时会广播索要工具目录（被动中继可能赶上 App 冷启动被厂商启动策略延迟），
     * 这里注册接收器：收到请求就回发一次目录广播并刷新 Settings 文本副本。
     */
    private fun registerToolRequestReceiver() {
        try {
            context.registerReceiver(
                object : BroadcastReceiver() {
                    override fun onReceive(receiverContext: Context?, intent: Intent?) {
                        val cached = latestToolCatalog
                        if (cached == null) {
                            // 开机后还没拿到过目录：向侧边栏现拉一次，回包会再走本写入。
                            sidebar.requestToolCatalog()
                            return
                        }
                        SharedSettings.writeToolCatalog(context, stripIcons(cached))
                        broadcastToolCatalog(shrinkToolCatalogIcons(cached))
                        logger(Log.INFO, "TOOL_CATALOG_SERVED", null)
                    }
                },
                IntentFilter(SharedStateProtocol.ACTION_REQUEST_TOOLS),
            )
        } catch (exception: Exception) {
            logger(Log.WARN, "TOOL_REQUEST_RECEIVER_FAILED", exception)
        }
    }

    /**
     * @author bomo 接收模块 App 推来的**配置变更**（编解码见 `ConfigSnapshotCodec`）。
     *
     * 本进程读 RemotePreferences 是 `start()` 时的**进程内缓存**，无法自行感知设置改动
     * （见 `ProcessConfiguration.refreshNow()` 注释）；由 App 主动推送是唯一可靠的实时通道。
     * 解码失败时保持原配置不动，只留一条诊断码，不影响既有行为。
     */
    private fun registerConfigPushReceiver() {
        try {
            context.registerReceiver(
                object : BroadcastReceiver() {
                    override fun onReceive(receiverContext: Context?, intent: Intent?) {
                        val next =
                            ConfigSnapshotCodec.decode(
                                intent?.getStringExtra(SharedStateProtocol.EXTRA_CONFIG),
                            )
                        if (next == null) {
                            logger(Log.WARN, "CONFIG_PUSH_DECODE_FAILED", null)
                            return
                        }
                        if (configuration.applyExternal(next)) {
                            logger(Log.INFO, "CONFIG_PUSH_APPLIED", null)
                        }
                    }
                },
                IntentFilter(SharedStateProtocol.ACTION_CONFIG_CHANGED),
            )
        } catch (exception: Exception) {
            logger(Log.WARN, "CONFIG_PUSH_RECEIVER_FAILED", exception)
        }
    }

    /**
     * 收到侧边栏目录：内存留全量（含图标，供扇形渲染）。
     *
     * 下行分两路（Settings.Global 单值实测上限 32KB，带图标目录约 60-110KB 必被拒）：
     * - Settings 写**去图标文本版**（约 700B，稳定），作低配兜底；
     * - 定向广播**压缩图标版**（72px WEBP）给 App 落远端配置——system_server 发出的
     *   广播不受厂商后台启动管控拦截（实测侧边栏进程直发会被拦），App 端选择应用
     *   界面的图标从此读取。
     */
    private fun publishToolCatalogToApp(catalog: String) {
        latestToolCatalog = catalog
        SharedSettings.writeToolCatalog(context, stripIcons(catalog))
        broadcastToolCatalog(shrinkToolCatalogIcons(catalog))
        logger(Log.INFO, "TOOL_CATALOG_RELAYED", null)
    }

    /** Settings 侧目录副本：去图标纯文本（`Settings.Global` 单值上限 32KB，实测 60KB 被拒）。 */
    private fun stripIcons(catalog: String): String =
        ToolCatalogCodec.encode(
            ToolCatalogCodec.decode(catalog).map { record -> record.copy(iconPng = null) },
        )

    /** 定向广播目录给模块 App（setPackage 显式指定），App 收到后落远端配置。 */
    private fun broadcastToolCatalog(catalog: String) {
        runCatching {
            context.sendBroadcast(
                Intent(SharedStateProtocol.ACTION)
                    .setPackage(SharedStateProtocol.MODULE_PACKAGE)
                    .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                    .putExtra(SharedStateProtocol.EXTRA_KIND, SharedStateProtocol.KIND_TOOL_CATALOG)
                    .putExtra(SharedStateProtocol.EXTRA_CATALOG, catalog),
            )
        }.onSuccess {
            logger(Log.INFO, "TOOL_CATALOG_BROADCAST", null)
        }.onFailure { exception ->
            logger(Log.WARN, "TOOL_CATALOG_BROADCAST_FAILED", exception)
        }
    }

    /**
     * 记录「小窗打开」：内存列表即时更新，Settings.Global 供侧边栏面板实时读取
     * （跨进程广播在 ColorOS 上会被启动管控/延迟策略干扰，已弃用）。
     */
    private fun publishRecentFreeform(component: ComponentName) {
        recentFreeformEntries.remove(component)
        recentFreeformEntries.addFirst(component)
        while (recentFreeformEntries.size > ModulePreferences.MAX_RECENT_FREEFORM) {
            recentFreeformEntries.removeLast()
        }
        SharedSettings.writeRecentFreeform(context, recentFreeformEntries.toList())
    }

    /**
     * @author bomo 侧滑扩展「边缘内滑 + 下拉」的落点：打开自绘「更多」面板。
     *
     * 收尾复用 [onMorePanelRequested]：环境检查与背景保持都在那条路径上，绕开会漏判。
     */
    private fun openMorePanelFromSide(left: Boolean, x: Float, y: Float) {
        if (!lastSettings.enabled || !lastSettings.categoryRadialEnabled) {
            logger(Log.INFO, "SIDE_SWIPE_PANEL_BLOCKED_GATE", null)
            return
        }
        if (overlay == null) {
            val side =
                if (left) io.github.mangi.flymefreeform.gesture.CornerSide.Left
                else io.github.mangi.flymefreeform.gesture.CornerSide.Right
            showOverlay(side, x, y)
        }
        if (overlay == null) return
        onMorePanelRequested()
        logger(Log.INFO, "SIDE_SWIPE_PANEL_OPENED", null)
    }

    override fun onMorePanelRequested() {
        if (!isGestureEnvironmentAllowed()) {
            removeOverlay()
            return
        }
        val view = overlay ?: return
        morePanelActive = true
        activeEnvironmentApproved = false
        gestureEngine.cancel()
        // @author bomo 自绘「更多」面板（A-Z 分组 + 顶栏搜索 + 自定义几何）。
        // 系统原生侧边栏注入（手势模拟/自建窗口）均已弃用。
        if (overlay === view && lastSettings.enabled && isGestureEnvironmentAllowed()) {
            view.retainBackdropForPanel()
        }
        showBuiltInMorePanel(view)
    }

    /**
     * @author bomo 长按「全部」槽：收起浮层，直接拉起模块 App 的「扇形应用」编辑页。
     * 走显式组件 + `NEW_TASK`（system_server 起前台页不受后台启动管控拦）；
     * 已有实例时 `onNewIntent` 会再补一次导航，编辑页由 App 侧初始栈兜住。
     */
    override fun onRadialAppsEditorRequested() {
        removeOverlay()
        val intent =
            Intent()
                .setClassName(SharedStateProtocol.MODULE_PACKAGE, "io.github.mangi.flymefreeform.MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(SharedStateProtocol.EXTRA_OPEN_RADIAL_EDITOR, true)
                // @author bomo 从哪个角长按进来的，编辑页就直接停在哪一套上。
                .putExtra(SharedStateProtocol.EXTRA_RADIAL_EDITOR_SIDE, overlayLeftSide)
        runCatching { context.startActivity(intent) }
            .onFailure { logger(Log.WARN, "RADIAL_EDITOR_LAUNCH_FAILED", it) }
    }

    /**
     * @author bomo 自绘「更多」面板拖拽几何（宽/高百分比 + 偏移 dp）松手回调。
     * 写入 Settings.Global（跨进程实时通道），模块 App 侧监听后同步设置页滑条。
     */
    override fun onMorePanelGeometryChanged(
        widthPercent: Int,
        heightPercent: Int,
        offsetXDp: Int,
        offsetYDp: Int,
    ) {
        SharedSettings.writeMorePanelGeometry(context, widthPercent, heightPercent, offsetXDp, offsetYDp)
    }

    private fun showBuiltInMorePanel(view: CornerRadialOverlayView) {
        val params = createOverlayParams(focusable = true)
        try {
            // @author bomo 配置可能在面板开着时改过（设置页与面板同时可达），进来再同步一次。
            view.payActions = lastSettings.enabledPayActions
            windowManager.updateViewLayout(view, params)
            view.showBuiltInMorePanel()
            view.requestFocus()
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "SYSTEM_OVERLAY_FOCUS_FAILED", exception)
            removeOverlay()
        }
    }

    override fun onDismissRequested() {
        activeEnvironmentApproved = false
        gestureEngine.cancel()
        removeOverlay()
    }

    override fun onCleanupFailed(throwable: Throwable) {
        logOverlayFailure("SYSTEM_OVERLAY_DISPOSE_FAILED", throwable)
    }

    private fun createOverlayParams(focusable: Boolean): WindowManager.LayoutParams =
        cornerOverlayParams(focusable)

    private fun cancelActiveGesture() {
        activeGestureConfig = null
        hoverTouchActive = false
        gestureEngine.cancel()
        overlay?.cancelGesture()
    }

    private fun removeOverlay() {
        val view = overlay ?: return
        android.util.Log.i("FlymeFreeform", "OVERLAY_REMOVE path=" + Throwable().stackTrace.drop(1).take(4).joinToString("<-") { it.methodName })
        overlay = null
        ModuleOverlayState.visible = false
        hoverTouchActive = false
        if (sidebar.isPending) sidebar.cancel()
        morePanelActive = false
        val cleanupFailure = view.disposeOverlay()
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
            // 已被系统移除；本地所有权仍需清空。
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "SYSTEM_OVERLAY_REMOVE_FAILED", exception)
        }
        cleanupFailure?.let { throwable ->
            logOverlayFailure("SYSTEM_OVERLAY_DISPOSE_FAILED", throwable)
        }
    }

    private fun isGestureEnvironmentAllowed(): Boolean {
        if (!environmentState.isGestureAllowed(refreshKeyguard = true)) return false
        return !isCriticalSystemUiForeground()
    }

    private fun isDynamicEnvironmentAllowed(): Boolean = environmentState.isGestureAllowed()

    private fun isCriticalSystemUiForeground(): Boolean {
        focusedWindowPackage()?.let { packageName ->
            if (packageName in CRITICAL_PACKAGES) return true
        }
        return try {
            val atms = readField(controller, "mAtms") ?: return false
            val root = readField(atms, "mRootWindowContainer") ?: return false
            val task = findMethod(root.javaClass, "getTopDisplayFocusedRootTask", 0).invoke(root) ?: return false
            val activity =
                findMethod(task.javaClass, "topRunningActivity", 0).invoke(task) ?: return false
            val packageName = readField(activity, "packageName") as? String ?: return false
            packageName in CRITICAL_PACKAGES
        } catch (_: ReflectiveOperationException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun focusedWindowPackage(): String? =
        try {
            val windowManagerService = readWindowManagerService()
            val root = readField(windowManagerService, "mRoot") ?: return null
            val display =
                findMethod(root.javaClass, "getTopFocusedDisplayContent", 0).invoke(root) ?: return null
            val window = readField(display, "mCurrentFocus") ?: return null
            findMethod(window.javaClass, "getOwningPackage", 0).invoke(window) as? String
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: RuntimeException) {
            null
        }

    private fun readWindowManagerService(): Any {
        val atms = readField(controller, "mAtms") ?: throw NoSuchFieldException("mAtms")
        return readField(atms, "mWindowManager") ?: throw NoSuchFieldException("mWindowManager")
    }

    private fun readField(instance: Any, name: String): Any? {
        var current: Class<*>? = instance.javaClass
        while (current != null) {
            try {
                return current.getDeclaredField(name).also { it.isAccessible = true }.get(instance)
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }

    private fun findMethod(type: Class<*>, name: String, parameterCount: Int): java.lang.reflect.Method {
        var current: Class<*>? = type
        while (current != null) {
            current.declaredMethods.firstOrNull { method ->
                method.name == name && method.parameterCount == parameterCount
            }?.let { method ->
                method.isAccessible = true
                return method
            }
            current = current.superclass
        }
        throw NoSuchMethodException(name)
    }

    private data class QueuedPointerEvent(val event: MotionEvent, val generation: Long)

    private companion object {
        /** 小窗启动链路不使用图标，占位 1x1 即可。 */
        val EMPTY_ICON = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

        const val CATALOG_THREAD_NAME = "FlymeFreeform-Catalog"

        /** gesture monitor 通道名，仅用于输入系统侧的诊断识别。 */
        const val MONITOR_NAME = "FlymeFreeform-corner"

        /** 设置侧目录副本的图标边长（px）。 */
        const val TOOL_ICON_PX = 72
        const val OVERLAY_FAILURE_LOG_INTERVAL_MS = 10_000L

        val CRITICAL_PACKAGES =
            setOf(
                "com.android.systemui",
                "com.android.permissioncontroller",
                "com.google.android.permissioncontroller",
                "com.android.packageinstaller",
            )
    }
}
