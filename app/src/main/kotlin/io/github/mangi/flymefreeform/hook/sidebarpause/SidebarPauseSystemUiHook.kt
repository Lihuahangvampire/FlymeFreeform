package io.github.mangi.flymefreeform.hook.sidebarpause

import android.content.Context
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
 * SidebarPause 的 SystemUI 侧：在侧边返回手势检测器上做「内滑后停顿」状态机。
 *
 * 兼容 ColorOS 16（onMotionEventImpl(MotionEvent)）与 ColorOS 17（带 Map 参数）。
 * 命中停顿后跳过原返回手势并调用侧边栏面板服务，从手指位置弹出面板；直接滑走仍走系统返回。
 */
internal class SidebarPauseSystemUiHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val appContext: Context,
) {
    private var barAlphaHiddenByUs = false
    private val cancelMethods = Collections.synchronizedMap(WeakHashMap<Class<*>, Method>())

    fun install(loader: ClassLoader) {
        try {
            ConfigPushReceiver.install(appContext, configuration) { p, c, e -> log(p, c, e) }
            configuration.observe { snapshot -> syncBarAlpha(snapshot) }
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
            hookBackCallback(loader)
            hookCancelGesture(detector)
            log(Log.INFO, "SIDEBAR_PAUSE_SYSTEMUI_INSTALLED motion=$hookedMotion", null)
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
                    val suppress = runCatching { onMotionEvent(owner, event) }.getOrDefault(false)
                    val result = if (suppress) null else chain.proceed()
                    val action = event?.actionMasked
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        runCatching {
                            SUPPRESSED.remove(owner)
                            STATES[owner]?.finishGesture()
                        }
                    }
                    result
                }
            true
        }.getOrElse {
            log(Log.WARN, "SIDEBAR_PAUSE_MOTION_HOOK_FAILED", it)
            false
        }

    private fun hookBackCallback(loader: ClassLoader) {
        val callback = runCatching { loader.loadClass("$DETECTOR_CLASS\$3") }.getOrNull()
        if (callback == null) {
            log(Log.WARN, "SIDEBAR_PAUSE_CALLBACK_UNAVAILABLE", null)
            return
        }
        val triggerBack = runCatching { callback.getDeclaredMethod("triggerBack") }.getOrNull() ?: return
        runCatching {
            module.hook(triggerBack)
                .setId("flymefreeform.sidebarpause.trigger_back")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val owner = OemReflect.readField(chain.thisObject, "this\$0")
                    if (owner != null && SUPPRESSED.contains(owner)) null else chain.proceed()
                }
        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_TRIGGER_BACK_HOOK_FAILED", it) }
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
            }.getOrNull() ?: return
        runCatching {
            method.isAccessible = true
            module.hook(method)
                .setId("flymefreeform.sidebarpause.cancel_gesture")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val keep =
                        runCatching {
                            shouldKeepBack(
                                chain.thisObject,
                                chain.getArg(0) as? MotionEvent,
                                chain.getArg(1),
                                chain.getArg(2),
                            )
                        }.getOrDefault(false)
                    if (keep) null else chain.proceed()
                }
        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_CANCEL_HOOK_FAILED", it) }
    }

    private fun shouldKeepBack(owner: Any?, event: MotionEvent?, flag1: Any?, flag2: Any?): Boolean {
        if (flag1 != false || flag2 != true) return false
        if (event == null || event.actionMasked != MotionEvent.ACTION_MOVE || event.pointerCount != 1) return false
        if (SUPPRESSED.contains(owner)) return false
        val state = STATES[owner] ?: return false
        return state.down && state.armed && state.enabled && !state.triggered
    }

    private fun onMotionEvent(owner: Any?, event: MotionEvent?): Boolean {
        if (owner == null || event == null) return false
        val context = contextOf(owner) ?: appContext
        val action = event.actionMasked
        val state = STATES.getOrPut(owner) { State() }
        if (state.triggered && action != MotionEvent.ACTION_DOWN) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                hideSideGestureView(owner)
                state.cancelTimer()
                state.armed = false
                state.down = false
                state.recycleEvent()
            }
            return true
        }
        if (action == MotionEvent.ACTION_DOWN) {
            state.cancelTimer()
            state.recycleEvent()
            SUPPRESSED.remove(owner)
            state.generation++
            state.handler = handlerOf(owner)
            state.down = true
            state.armed = false
            state.triggered = false
            state.downX = event.rawX
            state.downY = event.rawY
            state.lastX = state.downX
            state.lastY = state.downY
            state.downAt = event.downTime
            state.lastMoveAt = SystemClock.uptimeMillis()
            state.velocityX = 0f
            val size = displaySize(owner, context)
            state.screenW = size.x
            state.screenH = size.y
            state.isLeft = state.downX < state.screenW / 2f
            val config = configuration.snapshot
            val pause = config.sidebarPause
            state.holdMs = pause.holdMs.coerceIn(150, 1200).toLong()
            state.hideBar = pause.hideBar
            state.enabled =
                config.sidebarPauseActive && if (state.isLeft) pause.left else pause.right
                        if (state.enabled && !pause.hideBar) {
                val tab = sceneRect(context)
                if (tab != null && tab.contains(state.downX.toInt(), state.downY.toInt())) {
                    state.enabled = false
                }
            }
            if (config.sidebarPauseActive) applyBarHidden(context, pause.hideBar)
            return false
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            state.enabled = false
            state.cancelTimer()
            return false
        }
        if (!state.down) return false
        if (action == MotionEvent.ACTION_MOVE) {
            if (!state.enabled) return false
            trackMove(owner, state, event, context)
            return false
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            state.cancelTimer()
            state.armed = false
            state.down = false
            state.recycleEvent()
        }
        return false
    }

    private fun trackMove(owner: Any?, state: State, event: MotionEvent, context: Context) {
        val x = event.rawX
        val y = event.rawY
        val inward = if (state.isLeft) x - state.downX else state.downX - x
        val dx = kotlin.math.abs(x - state.downX)
        val dy = kotlin.math.abs(y - state.downY)
        val minInward = 14f * density(context)
        val maxInward = minOf(state.screenW * 0.30f, 220f * density(context))
                if (inward < minInward || inward > maxInward || dy > dx * 0.8f + 10f * density(context)) {
            state.armed = false
            state.cancelTimer()
            state.lastX = x
            state.lastY = y
            return
        }
        val moved = kotlin.math.hypot(x - state.lastX, y - state.lastY)
        if (moved > 1.2f * density(context)) {
            state.lastMoveAt = SystemClock.uptimeMillis()
            state.cancelTimer()
        }
        state.lastX = x
        state.lastY = y
        if (!state.armed) {
            state.armed = true
            state.cancelTimer()
        }
        if (state.armed && state.timer == null) scheduleTrigger(owner, state, event, context)
    }

    private fun scheduleTrigger(owner: Any?, state: State, event: MotionEvent, context: Context) {
        state.recycleEvent()
        state.timerEvent = MotionEvent.obtain(event)
        val generation = state.generation
        val timerEvent = state.timerEvent
        val runnable =
            Runnable {
                runCatching {
                    if (state.generation != generation || !state.down || !state.armed ||
                        state.triggered || !state.enabled
                    ) return@Runnable
                    if (SystemClock.uptimeMillis() - state.lastMoveAt < state.holdMs - 40L) return@Runnable
                    trigger(owner, state, context, timerEvent)
                }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_TRIGGER_FAILED", it) }
            }
        state.timer = runnable
        state.handler.postDelayed(runnable, maxOf(120L, state.holdMs))
    }

    private fun trigger(owner: Any?, state: State, context: Context, event: MotionEvent?) {
                if (!configuration.snapshot.sidebarPauseActive) return
        state.triggered = true
        state.armed = false
        state.timer = null
        SUPPRESSED.add(owner!!)
        cancelSystemBack(owner, event)
        hideSideGestureView(owner)
        scheduleGestureViewHides(owner, state, state.generation)
        haptic(context)
        val desired = if (state.isLeft) 1 else 0
        val current = currentPanelSide(context, state.screenW)
        val downY = state.downY.toInt()
        val screenW = state.screenW
        val screenH = state.screenH
        val now = SystemClock.uptimeMillis()
        if (desired == current) {
            setPanelSideRaw(context, desired)
            val anchor = anchorRect(context, state)
            markPanelShown(context)
            PanelBridge.show(context, anchor, state.velocityX) { code -> logCode(code) }
            lastPanelShownAt = now
            lastPanelSide = desired
            state.recycleEvent()
            return
        }
        if (switching && now < switchingUntil) {
            state.recycleEvent()
            return
        }
        switching = true
        switchingUntil = now + 2500L
        val side = desired
        val likelyOpen = now - lastPanelShownAt < PANEL_OPEN_WINDOW_MS
        val switchAndShow =
            Runnable {
                runCatching {
                    setPanelSideRaw(context, side)
                    waitForSceneSide(context, state.handler, side, screenW, SystemClock.uptimeMillis() + 1200L) {
                        runCatching {
                            val anchor = sideAnchor(context, side, downY, screenW, screenH)
                            markPanelShown(context)
                            PanelBridge.show(context, anchor, state.velocityX) { code -> logCode(code) }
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
            PanelBridge.dismiss(context, sideAnchor(context, current, downY, screenW, screenH)) { code -> logCode(code) }
            state.handler.postDelayed(switchAndShow, 320L)
        } else {
            switchAndShow.run()
        }
        state.recycleEvent()
    }

    private fun cancelSystemBack(detector: Any, event: MotionEvent?) {
        runCatching {
            val type = detector.javaClass
            val cancel =
                cancelMethods[type] ?: type.getDeclaredMethod(
                    "cancelGesture",
                    MotionEvent::class.java,
                    java.lang.Boolean::class.java,
                    java.lang.Boolean::class.java,
                ).apply {
                    isAccessible = true
                    cancelMethods[type] = this
                }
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

    private fun anchorRect(context: Context, state: State): Rect {
        val scene = sceneRect(context)
        if (scene != null && (scene.centerX() < state.screenW / 2f) == state.isLeft) return Rect(scene)
        return sideAnchor(context, if (state.isLeft) 1 else 0, state.downY.toInt(), state.screenW, state.screenH)
    }

    private fun sideAnchor(context: Context, side: Int, downY: Int, screenW: Int, screenH: Int): Rect {
        val scene = sceneRect(context)
        if (scene != null && (if (scene.centerX() < screenW / 2f) 1 else 0) == side) return Rect(scene)
        val width = maxOf(1, (18f * density(context)).toInt())
        val height = minOf(screenH, (300f * density(context)).toInt())
        val top = (downY - height / 2).coerceIn(0, maxOf(0, screenH - height))
        val left = if (side == 1) 0 else screenW - width
        return Rect(left, top, left + width, top + height)
    }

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
        var armed = false
        var triggered = false
        var enabled = false
        var hideBar = true
        var isLeft = false
        var generation = 0
        var screenW = 0
        var screenH = 0
        var holdMs = 200L
        var downAt = 0L
        var lastMoveAt = 0L
        var downX = 0f
        var downY = 0f
        var lastX = 0f
        var lastY = 0f
        var velocityX = 0f
        var handler: Handler = Handler(Looper.getMainLooper())
        var timer: Runnable? = null
        var timerEvent: MotionEvent? = null

        fun finishGesture() {
            down = false
            armed = false
            cancelTimer()
            recycleEvent()
        }

        fun cancelTimer() {
            timer?.let { handler.removeCallbacks(it) }
            timer = null
        }

        fun recycleEvent() {
            val event = timerEvent
            timerEvent = null
            runCatching { event?.recycle() }
        }
    }

    private companion object {
        const val TAG = "SidebarPause"
        const val DETECTOR_CLASS = "com.oplus.systemui.navigationbar.gesture.sidegesture.SideGestureDetector"
        const val SCENE_REGION_KEY = "sidebar_scene_region"
        const val FLOAT_BAR_SIDE_KEY = "key_float_bar_left_right"
        const val FLOAT_BAR_ALPHA_KEY = "edge_panel_os_float_bar_alpha"
        const val LAST_SHOW_KEY = "sidebarpause_last_show_at"
        const val SCENE_TTL_MS = 1000L
        const val PANEL_OPEN_WINDOW_MS = 8000L
        val STATES = Collections.synchronizedMap(WeakHashMap<Any, State>())
        val SUPPRESSED: MutableSet<Any> =
            Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Any, Boolean>()))
        var cachedSceneRect: Rect? = null
        var cachedSceneAt = 0L
        var lastPanelShownAt = 0L
        var lastPanelSide = -1
        var switching = false
        var switchingUntil = 0L
    }
}