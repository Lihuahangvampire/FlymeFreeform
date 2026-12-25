package io.github.mangi.flymefreeform.hook.sidebarpause

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.sidebarPauseActive
import io.github.mangi.flymefreeform.hook.ConfigPushReceiver
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

/**
 * SidebarPause 的 SystemUI 侧：边缘内滑到「最长滑动距离」才把返回箭头变为四宫格「更多」，
 * 松手呼出侧边栏；普通内滑保持系统原生返回。
 *
 * 触发判据：
 * - 原生 `gestureState == 2` 只是返回手势门槛（`getBackDistance()`，C16 仅约 54dp），太短，不能当「最长」；
 * - 使用原生 `SideGestureConfiguration.mPreBackDropBackDistance`（`getBackDistance() + 65dp`，
 *   C16 约 119dp / 416px，随屏幕宽度自适应）作为四宫格阈值：
 *   手指内滑距离达到该值才替换 `SideGestureNavView.backIcon` 为 2×2 四宫格并震动；
 *   回退到阈值以内立刻恢复原生箭头；
 * - ACTION_UP 只有确实到过四宫格状态才预置 SUPPRESSED 拦截原生 `triggerBack()`，
 *   经 `OplusSideBarHelper.startSideBarUI(emptyRect)` 呼出侧边栏（系统原生按浮标尺寸/位置做形变动画）；
 *   普通滑动不预置 SUPPRESSED，原生返回照常触发。
 *
 * 不再拦截原生 `cancelGesture`；手势被系统取消时只同步清理我们的图标/状态。
 */
internal class SidebarPauseSystemUiHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val appContext: Context,
) {
    private var barAlphaHiddenByUs = false
    private var triggerBackHookInstalled = false
    private var managerHookInstalled = false
    private var nativeSidebar: NativeSidebarChannel? = null
    private val cancelMethods = Collections.synchronizedMap(WeakHashMap<Class<*>, Method>())

    fun install(loader: ClassLoader) {
        try {
            ConfigPushReceiver.install(appContext, configuration) { p, c, e -> log(p, c, e) }
            configuration.observe { snapshot -> syncBarAlpha(snapshot) }
            nativeSidebar = NativeSidebarChannel(loader) { code -> logCode(code) }
            val detector =
                runCatching { loader.loadClass(DETECTOR_CLASS) }.getOrNull()
            if (detector == null) {
                log(Log.WARN, "SIDEBAR_PAUSE_DETECTOR_UNAVAILABLE", null)
                return
            }
            var hookedMotion = 0
            detector.declaredMethods
                .filter { it.name == "onMotionEventImpl" && it.parameterCount >= 1 && it.parameterTypes[0] == MotionEvent::class.java }
                .forEach { method ->
                    if (hookMotion(detector, method)) hookedMotion++
                }
            triggerBackHookInstalled = hookBackCallback(loader, detector)
            hookCancelGesture(detector)
            managerHookInstalled = hookManager(loader)
            hookSetBackIcon(loader)
            hookHoverDetector(loader)
            log(
                Log.INFO,
                "SIDEBAR_PAUSE_SYSTEMUI_INSTALLED motion=$hookedMotion " +
                    "manager=$managerHookInstalled triggerBack=$triggerBackHookInstalled",
                null,
            )
        } catch (t: Throwable) {
            log(Log.WARN, "SIDEBAR_PAUSE_SYSTEMUI_INSTALL_FAILED", t)
        }
    }

    private fun hookMotion(detector: Class<*>, method: Method): Boolean =
        runCatching {
            method.isAccessible = true
            module.hook(method)
                .setId("flymefreeform.sidebarpause.motion.${method.parameterCount}")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val owner = chain.thisObject
                    val event = chain.getArg(0) as? MotionEvent
                    if (owner == null || event == null) return@intercept chain.proceed()
                    val state = STATES.getOrPut(owner) { State() }
                    val action = event.actionMasked
                    if (action == MotionEvent.ACTION_DOWN) {
                        runCatching { prepareDown(owner, state, event) }
                            .onFailure { log(Log.WARN, "SIDEBAR_PAUSE_DOWN_FAILED", it) }
                        return@intercept chain.proceed()
                    }
                    if (state.triggered && action != MotionEvent.ACTION_DOWN) {
                        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                            runCatching { cleanup(owner, state) }
                        }
                        return@intercept null
                    }
                    if (!state.down) return@intercept chain.proceed()
                    when (action) {
                        MotionEvent.ACTION_POINTER_DOWN -> {
                            runCatching {
                                state.enabled = false
                                state.longReached = false
                                restoreIconIfMorphed(state)
                            }
                            chain.proceed()
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (!state.enabled) return@intercept chain.proceed()
                            runCatching { trackVelocity(state, event) }
                            val result = chain.proceed()
                            runCatching { observeState(owner, state, event) }
                                .onFailure { log(Log.WARN, "SIDEBAR_PAUSE_OBSERVE_FAILED", it) }
                            result
                        }
                        MotionEvent.ACTION_UP -> onActionUp(owner, state, event, chain)
                        MotionEvent.ACTION_CANCEL -> {
                            val result = chain.proceed()
                            runCatching { cleanup(owner, state) }
                            SUPPRESSED.remove(owner)
                            result
                        }
                        else -> chain.proceed()
                    }
                }
            true
        }.getOrElse {
            log(Log.WARN, "SIDEBAR_PAUSE_MOTION_HOOK_FAILED", it)
            false
        }

    private fun onActionUp(
        owner: Any,
        state: State,
        event: MotionEvent,
        chain: XposedInterface.Chain,
    ): Any? {
        state.lastX = event.rawX
        state.lastY = event.rawY
        // UP 事件本身可能刚好越过阈值：用最终坐标再判一次，同时同步四宫格图标。
        val longEnough = state.enabled && inwardDistance(state) >= state.longThresholdPx
        if (longEnough && state.nativeState != -1) {
            state.longReached = true
            if (!state.morphed) {
                val view = resolveView(owner, state)
                if (view != null) {
                    state.activeView = view
                    state.morphed = morphIcon(view)
                }
            }
        } else if (!longEnough) {
            state.longReached = false
            restoreIconIfMorphed(state)
        }
        val preArmed = isArmed(state)
        if (triggerBackHookInstalled) {
            // 只有确实滑到四宫格阈值才拦截原生 triggerBack()；普通返回不拦截，保证系统返回照常触发。
            if (preArmed) SUPPRESSED.add(owner)
            val result = chain.proceedSafe()
            runCatching {
                if (preArmed) trigger(owner, state, event)
                cleanup(owner, state)
            }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_UP_FAILED", it) }
            SUPPRESSED.remove(owner)
            return result
        }
        // 极端回退：C17 上找不到 triggerBack 内部类时，直接吞掉已确认的呼出 UP。
        if (preArmed) {
            runCatching {
                trigger(owner, state, event)
                cleanup(owner, state)
            }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_UP_TRIGGER_FAILED", it) }
            return null
        }
        val result = chain.proceedSafe()
        runCatching { cleanup(owner, state) }
        return result
    }

    private fun prepareDown(owner: Any, state: State, event: MotionEvent) {
        restoreIconIfMorphed(state)
        state.morphed = false
        state.activeView = null
        state.longReached = false
        state.nativeState = -1
        state.triggered = false
        state.down = true
        state.enabled = false
        state.downX = event.rawX
        state.downY = event.rawY
        state.lastX = state.downX
        state.lastY = state.downY
        state.lastMoveAt = SystemClock.uptimeMillis()
        state.velocityX = 0f
        state.handler = handlerOf(owner)
        state.context = contextOf(owner) ?: appContext
        val size = displaySize(owner, state.context!!)
        state.screenW = size.x
        state.screenH = size.y
        state.isLeft = state.downX < state.screenW / 2f
        state.longThresholdPx = longSwipeThresholdPx(owner, state.context!!, state)
        val manager = OemReflect.readField(owner, "mSideGestureViewManager")
        if (manager != null) MANAGER_STATES[manager] = state
        SUPPRESSED.remove(owner)
        val config = configuration.snapshot
        val pause = config.sidebarPause
        state.hideBar = pause.hideBar
        state.enabled = config.sidebarPauseActive && if (state.isLeft) pause.left else pause.right
        if (state.enabled && !pause.hideBar) {
            val tab = sceneRect(state.context!!)
            if (tab != null && tab.contains(state.downX.toInt(), state.downY.toInt())) {
                state.enabled = false
            }
        }
        if (config.sidebarPauseActive) applyBarHidden(state.context!!, pause.hideBar)
    }

    /** 原生「最长滑动距离」：SideGestureConfiguration.mPreBackDropBackDistance = 返回门槛 + 65dp。 */
    private fun longSwipeThresholdPx(owner: Any, context: Context, state: State): Float {
        val config = OemReflect.readField(owner, "mSideGestureConfiguration")
        val nativeDropBack =
            (OemReflect.readField(config, "mPreBackDropBackDistance") as? Number)?.toFloat()
        if (nativeDropBack != null && nativeDropBack > 0f) return nativeDropBack
        val back =
            (OemReflect.callNoArg(config, "getBackDistance") as? Number)?.toFloat()
                ?: (OemReflect.readField(config, "mPreBackMinCancelDistance") as? Number)?.toFloat()
        if (back != null && back > 0f) return back + SidebarPauseGestureMath.LONG_SWIPE_EXTRA_DP * density(context)
        return SidebarPauseGestureMath.longSwipeDistancePx(
            minOf(state.screenW, state.screenH),
            density(context),
        )
    }

    private fun trackVelocity(state: State, event: MotionEvent) {
        val now = SystemClock.uptimeMillis()
        val dt = (now - state.lastMoveAt).coerceAtLeast(1L)
        val dx = event.rawX - state.lastX
        state.velocityX = (dx / dt).coerceIn(-30f, 30f)
        state.lastX = event.rawX
        state.lastY = event.rawY
        state.lastMoveAt = now
    }

    /** 每帧推进后同步原生 state；原生 View / Manager 都不可用时才退回自适应距离公式。 */
    private fun observeState(owner: Any, state: State, event: MotionEvent) {
        if (!state.enabled || state.triggered) return
        val context = state.context ?: appContext
        val side = if (state.isLeft) 0 else 1
        val view = resolveView(owner, state)
        val nativeState = view?.let { readGestureState(it) }
        if (nativeState != null) {
            updateNativeState(state, nativeState, side, view, context)
            return
        }
        if (managerHookInstalled) return
        val distance = inwardDistance(state)
        val threshold = nativeBackDistance(owner, context, state)
        updateNativeState(state, if (distance >= threshold) 2 else 1, side, null, context)
    }

    private fun inwardDistance(state: State): Float =
        if (state.isLeft) state.lastX - state.downX else state.downX - state.lastX

    private fun updateNativeState(
        state: State,
        nativeState: Int,
        side: Int,
        view: Any?,
        context: Context,
    ) {
        state.nativeState = nativeState
        val config = configuration.snapshot
        val pause = config.sidebarPause
        val edgeOn = if (side == 0) pause.left else pause.right
        if (!config.sidebarPauseActive || !edgeOn || !state.enabled) {
            restoreIconIfMorphed(state)
            state.longReached = false
            return
        }
        // 原生 state 2 只是 ~54dp 的返回门槛；必须同时滑到 mPreBackDropBackDistance（~119dp）
        // 才进入四宫格「更多」状态，避免普通返回被误判成呼出侧边栏。
        val longEnough =
            nativeState == 2 && state.longThresholdPx > 0f &&
                inwardDistance(state) >= state.longThresholdPx
        if (!longEnough) {
            restoreIconIfMorphed(state)
            state.longReached = false
            return
        }
        if (view != null) state.activeView = view
        if (!state.longReached) {
            state.longReached = true
            if (shouldModuleHaptic(context)) haptic(context)
            logCode("SIDEBAR_PAUSE_LONG_SWIPE side=$side distance=${inwardDistance(state).toInt()} threshold=${state.longThresholdPx.toInt()}")
        }
        if (!state.morphed) {
            val target = view ?: state.activeView
            if (target != null) {
                state.morphed = morphIcon(target)
                if (state.morphed) logCode("SIDEBAR_PAUSE_MORE_ICON_SHOWN side=$side")
            }
        }
    }

    private fun isArmed(state: State): Boolean {
        val config = configuration.snapshot
        val pause = config.sidebarPause
        val edgeOn = if (state.isLeft) pause.left else pause.right
        return state.down && state.enabled && state.longReached &&
            !state.triggered && config.sidebarPauseActive && edgeOn
    }

    private fun cleanup(owner: Any, state: State) {
        restoreIconIfMorphed(state)
        state.down = false
        state.enabled = false
        state.longReached = false
        state.nativeState = -1
        SUPPRESSED.remove(owner)
    }

    private fun hookBackCallback(loader: ClassLoader, detector: Class<*>): Boolean {
        val callback = findBackCallbackClass(loader, detector)
        if (callback == null) {
            log(Log.WARN, "SIDEBAR_PAUSE_CALLBACK_UNAVAILABLE", null)
            return false
        }
        val triggerBack = runCatching { callback.getDeclaredMethod("triggerBack") }.getOrNull() ?: return false
        return runCatching {
            triggerBack.isAccessible = true
            module.hook(triggerBack)
                .setId("flymefreeform.sidebarpause.trigger_back")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val owner = OemReflect.readField(chain.thisObject, "this\$0")
                    if (owner != null && SUPPRESSED.contains(owner)) null else chain.proceed()
                }
            true
        }.getOrElse {
            log(Log.WARN, "SIDEBAR_PAUSE_TRIGGER_BACK_HOOK_FAILED", it)
            false
        }
    }

    private fun findBackCallbackClass(loader: ClassLoader, detector: Class<*>): Class<*>? {
        runCatching { loader.loadClass("$DETECTOR_CLASS\$3") }.getOrNull()?.let { candidate ->
            if (runCatching { candidate.getDeclaredMethod("triggerBack") }.isSuccess) return candidate
        }
        return runCatching {
            detector.declaredClasses.firstOrNull { inner ->
                runCatching { inner.getDeclaredMethod("triggerBack") }.isSuccess
            }
        }.getOrNull()
    }

    private fun hookCancelGesture(detector: Class<*>) {
        val method =
            runCatching {
                detector.getDeclaredMethod(
                    "cancelGesture",
                    MotionEvent::class.java,
                    java.lang.Boolean::class.java,
                    java.lang.Boolean::class.java,
                )
            }.getOrNull()
                ?: OemReflect.method(detector, "cancelGesture", 3)
                ?: return
        runCatching {
            method.isAccessible = true
            module.hook(method)
                .setId("flymefreeform.sidebarpause.cancel_gesture")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    // 不拦原生 cancel：回退取消动画/返回动画完全走系统原生；
                    // cancel 结束后只同步还原四宫格图标与状态。
                    val result = chain.proceed()
                    runCatching {
                        val owner = chain.thisObject
                        val state = STATES[owner] ?: return@runCatching
                        if (state.down && !state.triggered) {
                            // 原生已取消本次手势（例如回退超过原生取消距离），
                            // 本次抬手前不再重新进入四宫格/侧边栏，避免和系统状态不一致。
                            state.enabled = false
                            state.nativeState = -1
                            state.longReached = false
                            restoreIconIfMorphed(state)
                        }
                    }
                    result
                }
        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_CANCEL_HOOK_FAILED", it) }
    }

    private fun hookManager(loader: ClassLoader): Boolean {
        val managerClass =
            runCatching { loader.loadClass(MANAGER_CLASS) }.getOrNull() ?: return false
        val update = OemReflect.method(managerClass, "onUpdateGestureView", 1) ?: return false
        return runCatching {
            update.isAccessible = true
            module.hook(update)
                .setId("flymefreeform.sidebarpause.view_state")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val manager = chain.thisObject
                    val container = chain.getArg(0)
                    val result = chain.proceed()
                    runCatching {
                        if (manager != null && container != null) {
                            val state = MANAGER_STATES[manager] ?: findActiveState(manager)
                            if (state != null) {
                                val nativeState = OemReflect.callNoArg(container, "getState") as? Int
                                val side =
                                    OemReflect.callNoArg(container, "getSide") as? Int
                                        ?: if (state.isLeft) 0 else 1
                                if (nativeState != null) {
                                    val view = resolveViewFromManager(manager, side)
                                    updateNativeState(
                                        state,
                                        nativeState,
                                        side,
                                        view,
                                        state.context ?: appContext,
                                    )
                                }
                            }
                        }
                    }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_VIEW_STATE_FAILED", it) }
                    result
                }
            true
        }.getOrElse {
            log(Log.WARN, "SIDEBAR_PAUSE_MANAGER_HOOK_FAILED", it)
            false
        }
    }

    private fun findActiveState(manager: Any): State? =
        synchronized(STATES) {
            STATES.values.firstOrNull { it.down && !it.triggered }?.also { MANAGER_STATES[manager] = it }
        }

    private fun hookSetBackIcon(loader: ClassLoader) {
        val navClass = runCatching { loader.loadClass(NAV_VIEW_CLASS) }.getOrNull() ?: return
        val setBackIcon = OemReflect.method(navClass, "setBackIcon", Bitmap::class.java) ?: return
        runCatching {
            module.hook(setBackIcon)
                .setId("flymefreeform.sidebarpause.back_icon")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val view = chain.thisObject
                    val bitmap = chain.getArg(0) as? Bitmap
                    if (view != null && bitmap != null && MORE_ICONS[view] !== bitmap) {
                        NATIVE_ICONS[view] = bitmap
                    }
                    chain.proceed()
                }
        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_ICON_HOOK_FAILED", it) }
    }

    private fun hookHoverDetector(loader: ClassLoader) {
        val hoverClass = runCatching { loader.loadClass(HOVER_CLASS) }.getOrNull() ?: return
        val detect = OemReflect.method(hoverClass, "detectSideBarHover", 3) ?: return
        runCatching {
            detect.isAccessible = true
            module.hook(detect)
                .setId("flymefreeform.sidebarpause.hover")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (configuration.snapshot.sidebarPauseActive) {
                        // 原生 200ms+200ms hover / 1s 气泡会与四宫格方案冲突，启用时跳过。
                        runCatching { OemReflect.callNoArg(chain.thisObject, "resetState") }
                        null
                    } else {
                        chain.proceed()
                    }
                }
        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_HOVER_HOOK_FAILED", it) }
    }

    private fun morphIcon(view: Any): Boolean {
        val current = OemReflect.readField(view, "backIcon") as? Bitmap
        val cachedMore = MORE_ICONS[view]
        if (current != null && current !== cachedMore) NATIVE_ICONS[view] = current
        val native = NATIVE_ICONS[view] ?: current
        if (native == null || native.isRecycled) {
            log(Log.WARN, "SIDEBAR_PAUSE_NATIVE_ICON_MISSING", null)
            return false
        }
        val size = minOf(native.width, native.height).coerceAtLeast(8)
        val more =
            MORE_ICONS[view]?.takeIf { !it.isRecycled && it.width == size }
                ?: createMoreIcon(size).also { MORE_ICONS[view] = it }
        val applied = setBackIcon(view, more)
        if (applied) invalidate(view)
        return applied
    }

    private fun restoreIconIfMorphed(state: State) {
        val view = state.activeView
        if (view != null) restoreIcon(view)
        state.morphed = false
        state.activeView = null
    }

    private fun restoreIcon(view: Any) {
        val native = NATIVE_ICONS[view] ?: return
        if (native.isRecycled) {
            NATIVE_ICONS.remove(view)
            return
        }
        val current = OemReflect.readField(view, "backIcon") as? Bitmap
        if (current === native) return
        if (setBackIcon(view, native)) invalidate(view)
    }

    private fun setBackIcon(view: Any, bitmap: Bitmap): Boolean =
        runCatching {
            val method = OemReflect.method(view.javaClass, "setBackIcon", Bitmap::class.java)
            if (method != null) {
                method.invoke(view, bitmap)
                true
            } else {
                setField(view, "backIcon", bitmap)
            }
        }.getOrElse {
            log(Log.WARN, "SIDEBAR_PAUSE_SET_ICON_FAILED", it)
            false
        }

    private fun setField(target: Any, name: String, value: Any?): Boolean {
        var cursor: Class<*>? = target.javaClass
        while (cursor != null) {
            val ok =
                runCatching {
                    cursor!!.getDeclaredField(name).apply { isAccessible = true }.set(target, value)
                    true
                }.getOrDefault(false)
            if (ok) return true
            cursor = cursor.superclass
        }
        return false
    }

    private fun invalidate(view: Any) {
        runCatching { OemReflect.callNoArg(view, "invalidate") }
    }

    private fun createMoreIcon(size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.FILL
            }
        val cells = SidebarPauseGestureMath.gridCells(size.toFloat())
        val second = cells.inset + cells.cell + cells.gap
        for (x in floatArrayOf(cells.inset, second)) {
            for (y in floatArrayOf(cells.inset, second)) {
                canvas.drawRoundRect(
                    x,
                    y,
                    x + cells.cell,
                    y + cells.cell,
                    cells.radius,
                    cells.radius,
                    paint,
                )
            }
        }
        return bitmap
    }

    private fun resolveView(owner: Any, state: State): Any? {
        val manager = OemReflect.readField(owner, "mSideGestureViewManager") ?: return null
        return resolveViewFromManager(manager, if (state.isLeft) 0 else 1)
    }

    private fun resolveViewFromManager(manager: Any?, side: Int): Any? {
        if (manager == null) return null
        val names =
            if (side == 0) {
                arrayOf("navLeftView", "mLeftNavView", "leftView")
            } else {
                arrayOf("navRightView", "mRightNavView", "rightView")
            }
        for (name in names) {
            OemReflect.readField(manager, name)?.let { return it }
        }
        return null
    }

    private fun readGestureState(view: Any): Int? =
        (OemReflect.readField(view, "gestureState") as? Int)
            ?: (OemReflect.callNoArg(view, "getGestureState") as? Int)

    private fun nativeBackDistance(owner: Any, context: Context, state: State): Float {
        val config = OemReflect.readField(owner, "mSideGestureConfiguration")
        val configured =
            (OemReflect.callNoArg(config, "getBackDistance") as? Number)?.toFloat()
                ?: (OemReflect.callNoArg(config, "getPreBackMinCancelDistance") as? Number)?.toFloat()
        if (configured != null && configured > 0f) return configured
        return SidebarPauseGestureMath.fallbackBackDistancePx(
            minOf(state.screenW, state.screenH),
            density(context),
        )
    }

    private fun trigger(owner: Any, state: State, event: MotionEvent) {
        if (!configuration.snapshot.sidebarPauseActive) return
        val context = state.context ?: appContext
        state.triggered = true
        state.longReached = false
        cancelSystemBack(owner, event)
        hideSideGestureView(owner)
        scheduleGestureViewHides(owner, state, state.generation)
        val desired = if (state.isLeft) 1 else 0
        val current = currentPanelSide(context, state.screenW)
        val anchorY = state.lastY.toInt()
        val screenW = state.screenW
        val screenH = state.screenH
        val velocity = state.velocityX
        val handler = state.handler
        val now = SystemClock.uptimeMillis()
        if (desired == current) {
            setPanelSideRaw(context, desired)
            val anchor = anchorRect(context, state)
            markPanelShown(context)
            showPanel(context, anchor, velocity)
            lastPanelShownAt = now
            lastPanelSide = desired
            return
        }
        if (switching && now < switchingUntil) return
        switching = true
        switchingUntil = now + 2500L
        val likelyOpen = now - lastPanelShownAt < PANEL_OPEN_WINDOW_MS
        val side = desired
        val switchAndShow =
            Runnable {
                runCatching {
                    setPanelSideRaw(context, side)
                    invalidateSceneCache()
                    // 没有场景区域（C16/C17 常态）时只需给 SmartSidebar 设置观察者一点刷新时间，
                    // 不再白等 1200ms；有场景区域时仍等场景切到目标侧。
                    val settleMs = if (sceneRect(context) == null) SIDE_SWITCH_SETTLE_MS else 1200L
                    waitForSceneSide(context, handler, side, screenW, SystemClock.uptimeMillis() + settleMs) {
                        runCatching {
                            val anchor = sideAnchor(context, side, anchorY, screenW, screenH)
                            markPanelShown(context)
                            showPanel(context, anchor, velocity)
                            lastPanelShownAt = SystemClock.uptimeMillis()
                            lastPanelSide = side
                        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_DELAYED_SHOW_FAILED", it) }.also { switching = false }
                    }
                }.onFailure {
                    log(Log.WARN, "SIDEBAR_PAUSE_SIDE_SWITCH_FAILED", it)
                    switching = false
                }
            }
        if (likelyOpen) {
            PanelBridge.dismiss(context, sideAnchor(context, current, anchorY, screenW, screenH)) { code -> logCode(code) }
            handler.postDelayed(switchAndShow, 320L)
        } else {
            switchAndShow.run()
        }
    }

    private fun showPanel(context: Context, anchor: Rect, velocity: Float) {
        val channel = nativeSidebar
        if (channel != null && channel.show(context, anchor)) return
        PanelBridge.show(context, anchor, velocity) { code -> logCode(code) }
    }

    private fun cancelSystemBack(detector: Any, event: MotionEvent?) {
        runCatching {
            val type = detector.javaClass
            val cancel =
                cancelMethods[type]
                    ?: runCatching {
                            type.getDeclaredMethod(
                                "cancelGesture",
                                MotionEvent::class.java,
                                java.lang.Boolean::class.java,
                                java.lang.Boolean::class.java,
                            )
                        }.getOrNull()
                    ?: OemReflect.method(type, "cancelGesture", 3)
                    ?: return
            cancel.isAccessible = true
            cancelMethods[type] = cancel
            var argument = event
            if (argument == null) {
                val state = STATES[detector]
                val now = SystemClock.uptimeMillis()
                argument =
                    MotionEvent.obtain(
                        state?.downAt ?: now,
                        now,
                        MotionEvent.ACTION_MOVE,
                        state?.lastX ?: 0f,
                        state?.lastY ?: 0f,
                        0,
                    )
            }
            cancel.invoke(detector, argument, false, true)
            if (event == null) argument.recycle()
        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_CANCEL_BACK_FAILED", it) }
    }

    /**
     * 传空 Rect 给原生通道：SmartSidebar `PanelMainView.updateFloatBarRect` 对空 Rect
     * 会按自身资源 `coloros_ep_floatbar_width/gap/height` 与当前浮标位置计算 sourceRect，
     * 使呼出/收起的缩放形变与原生浮标完全一致（不再用自定义 18dp×300dp 矩形）。
     */
    private fun anchorRect(context: Context, state: State): Rect = Rect()

    private fun sideAnchor(context: Context, side: Int, anchorY: Int, screenW: Int, screenH: Int): Rect = Rect()

    private fun currentPanelSide(context: Context, screenW: Int): Int {
        val side =
            runCatching {
                Settings.Secure.getInt(context.contentResolver, FLOAT_BAR_SIDE_KEY, -1)
            }.getOrDefault(-1)
        if (side == 0 || side == 1) return side
        val scene = sceneRect(context)
        return if (scene != null && scene.centerX() < screenW / 2f) 1 else 0
    }

    private fun setPanelSideRaw(context: Context, side: Int) {
        runCatching {
            Settings.Secure.putInt(context.contentResolver, FLOAT_BAR_SIDE_KEY, side)
            invalidateSceneCache()
        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_SIDE_WRITE_FAILED", it) }
    }

    private fun waitForSceneSide(
        context: Context,
        handler: Handler,
        side: Int,
        screenW: Int,
        deadline: Long,
        ready: Runnable,
    ) {
        invalidateSceneCache()
        val scene = sceneRect(context)
        val matched = scene != null && (if (scene.centerX() < screenW / 2f) 1 else 0) == side
        if (matched || SystemClock.uptimeMillis() >= deadline) {
            ready.run()
            return
        }
        handler.postDelayed(
            { waitForSceneSide(context, handler, side, screenW, deadline, ready) },
            60L,
        )
    }

    private fun scheduleGestureViewHides(owner: Any, state: State, generation: Int) {
        val handler = state.handler
        for (delay in longArrayOf(150L, 400L, 900L, 1600L)) {
            handler.postDelayed(
                {
                    runCatching {
                        if (state.generation == generation && state.triggered) hideSideGestureView(owner)
                    }
                },
                delay,
            )
        }
    }

    private fun hideSideGestureView(detector: Any?) {
        runCatching {
            val manager = OemReflect.readField(detector, "mSideGestureViewManager") ?: return
            OemReflect.call(manager, "onUpEvent", 0)
            OemReflect.call(manager, "onUpEvent", 1)
            for (field in arrayOf("navLeftView", "navRightView")) {
                val nav = OemReflect.readField(manager, field) ?: continue
                OemReflect.callNoArg(nav, "resetState")
            }
        }
    }

    private fun shouldModuleHaptic(context: Context): Boolean =
        runCatching {
            Settings.System.getInt(context.contentResolver, SIDE_BACK_VIBRATE_KEY, 0) == 0
        }.getOrDefault(true)

    private fun haptic(context: Context) {
        runCatching {
            val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (vibrator.hasVibrator()) {
                val effect = VibrationEffect.createOneShot(10L, 80)
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect)
            }
        }
    }

    private fun syncBarAlpha(snapshot: ModuleSettingsSnapshot) {
        val pause = snapshot.sidebarPause
        if (!snapshot.sidebarPauseActive || !pause.hideBar) {
            if (barAlphaHiddenByUs) {
                writeBarAlpha(40)
                barAlphaHiddenByUs = false
            }
        }
    }

    private fun applyBarHidden(context: Context, hide: Boolean) {
        runCatching {
            Settings.Secure.putInt(context.contentResolver, FLOAT_BAR_ALPHA_KEY, if (hide) 0 else 40)
            barAlphaHiddenByUs = hide
        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_ALPHA_WRITE_FAILED", it) }
    }

    private fun writeBarAlpha(alpha: Int) {
        runCatching { Settings.Secure.putInt(appContext.contentResolver, FLOAT_BAR_ALPHA_KEY, alpha) }
    }

    private fun markPanelShown(context: Context) {
        runCatching {
            Settings.Secure.putLong(context.contentResolver, LAST_SHOW_KEY, SystemClock.uptimeMillis())
        }
    }

    private fun sceneRect(context: Context): Rect? {
        val now = SystemClock.uptimeMillis()
        if (now - cachedSceneAt < SCENE_TTL_MS) return cachedSceneRect
        var rect: Rect? = null
        runCatching {
            val value = Settings.Secure.getString(context.contentResolver, SCENE_REGION_KEY)
            val parts = value?.trim()?.split(Regex("\\s+"))
            if (parts?.size == 4) {
                val (l, t, r, b) = parts.map { it.toInt() }
                if (r > l && b > t) rect = Rect(l, t, r, b)
            }
        }
        cachedSceneRect = rect
        cachedSceneAt = now
        return rect
    }

    private fun invalidateSceneCache() {
        cachedSceneAt = 0L
        cachedSceneRect = null
    }

    private fun displaySize(owner: Any, context: Context): Point {
        val value = OemReflect.readField(owner, "mDisplaySize")
        if (value is Point && value.x > 0 && value.y > 0) return value
        val metrics = context.resources.displayMetrics
        return Point(metrics.widthPixels, metrics.heightPixels)
    }

    private fun handlerOf(owner: Any): Handler =
        (OemReflect.readField(owner, "mGestureUIHandler") as? Handler)
            ?: Handler(Looper.getMainLooper())

    private fun contextOf(owner: Any): Context? =
        OemReflect.readField(owner, "mContext") as? Context

    private fun density(context: Context): Float =
        runCatching { context.resources.displayMetrics.density }.getOrDefault(1f).coerceAtLeast(1f)

    private fun logCode(code: String) = module.log(Log.INFO, TAG, code, null)

    private fun log(priority: Int, code: String, throwable: Throwable?) =
        module.log(priority, TAG, code, throwable)

    private class State {
        var down = false
        var triggered = false
        var enabled = false
        var hideBar = true
        var isLeft = false
        var generation = 0
        var screenW = 0
        var screenH = 0
        var downAt = 0L
        var lastMoveAt = 0L
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var lastY = 0f
        var velocityX = 0f
        var nativeState = -1
        var longReached = false
        var longThresholdPx = 0f
        var morphed = false
        var activeView: Any? = null
        var context: Context? = null
        var handler: Handler = Handler(Looper.getMainLooper())
    }

    private companion object {
        const val TAG = "SidebarPause"
        const val DETECTOR_CLASS = "com.oplus.systemui.navigationbar.gesture.sidegesture.SideGestureDetector"
        const val MANAGER_CLASS = "com.oplus.systemui.navigationbar.gesture.sidegesture.view.SideGestureViewManager"
        const val NAV_VIEW_CLASS = "com.oplus.systemui.navigationbar.gesture.sidegesture.view.SideGestureNavView"
        const val HOVER_CLASS = "com.oplus.systemui.navigationbar.gesture.sidegesture.bubble.OplusGestureHoverDetector"
        const val SCENE_REGION_KEY = "sidebar_scene_region"
        const val FLOAT_BAR_SIDE_KEY = "key_float_bar_left_right"
        const val FLOAT_BAR_ALPHA_KEY = "edge_panel_os_float_bar_alpha"
        const val LAST_SHOW_KEY = "sidebarpause_last_show_at"
        const val SIDE_BACK_VIBRATE_KEY = "gesture_side_back_vibrate_enable"
        const val SCENE_TTL_MS = 1000L
        const val PANEL_OPEN_WINDOW_MS = 8000L
        const val SIDE_SWITCH_SETTLE_MS = 180L
        val STATES = Collections.synchronizedMap(WeakHashMap<Any, State>())
        val MANAGER_STATES = Collections.synchronizedMap(WeakHashMap<Any, State>())
        val SUPPRESSED: MutableSet<Any> =
            Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Any, Boolean>()))
        val NATIVE_ICONS = Collections.synchronizedMap(WeakHashMap<Any, Bitmap>())
        val MORE_ICONS = Collections.synchronizedMap(WeakHashMap<Any, Bitmap>())
        var cachedSceneRect: Rect? = null
        var cachedSceneAt = 0L
        var lastPanelShownAt = 0L
        var lastPanelSide = -1
        var switching = false
        var switchingUntil = 0L
    }
}

private fun XposedInterface.Chain.proceedSafe(): Any? = runCatching { proceed() }.getOrNull()