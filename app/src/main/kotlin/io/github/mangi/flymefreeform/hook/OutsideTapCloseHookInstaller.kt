package io.github.mangi.flymefreeform.hook

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.Region
import android.graphics.RegionIterator
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.OutsideTapCloseMode
import io.github.mangi.flymefreeform.config.WindowGestureAction
import io.github.mangi.flymefreeform.config.effectiveWindowGestureHandleDouble
import io.github.mangi.flymefreeform.config.effectiveWindowGestureHandleSingle
import io.github.mangi.flymefreeform.config.effectiveWindowGestureOutsideDouble
import io.github.mangi.flymefreeform.config.effectiveWindowGestureOutsideSingle
import io.github.mangi.flymefreeform.config.effectiveWindowGestureZoomHandleDouble
import io.github.mangi.flymefreeform.config.effectiveWindowGestureZoomHandleLong
import io.github.mangi.flymefreeform.config.effectiveWindowGestureZoomHandleSingle
import io.github.mangi.flymefreeform.config.effectiveWindowGestureZoomHandleSwipeUp
import io.github.mangi.flymefreeform.config.windowGestureNeedsOutsideRegion
import io.github.mangi.flymefreeform.gesture.NavHandleGestureEngine
import io.github.mangi.flymefreeform.gesture.OutsideTapGestureEngine
import io.github.mangi.flymefreeform.gesture.TapKind
import io.github.mangi.flymefreeform.hook.zoom.MiniDockWindow
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.IdentityHashMap
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.floor

/** 扩展 ColorOS 自有全局指针监听，只处理已验证的普通小窗窗外短点击。 */
@SuppressLint("PrivateApi")
internal class OutsideTapCloseHookInstaller(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val environment: ModuleEnvironmentState,
) {
    private var lastFailureLogAt = -FAILURE_LOG_INTERVAL_MS

    /** hook 建好之后的访问器；小白条点击的接收端要靠它执行动作。 */
    @Volatile
    private var access: ColorOsOutsideTapAccess? = null

    /**
     * @author bomo 小白条点击落地（2026-12-19）：SystemUI 判出点击后经广播回到这里，
     * 用当前还活着的小窗控制器执行「关闭 / 收迷你浮窗 / 收迷你气泡」。
     *
     * 回桌面不经过这里 —— SystemUI 自己能起 HOME intent。
     */
    fun onNavHandleTap(action: WindowGestureAction) {
        val target = access
        if (target == null) {
            logDiagnostic("NAV_TAP_NO_ACCESS")
            return
        }
        target.runGlobalAction(action, configuration.snapshot.closeIncludesMini)
    }

    fun install(classLoader: ClassLoader) {
        try {
            val listenerClass = classLoader.loadClass(TOUCH_LISTENER_CLASS)
            val controllerClass = classLoader.loadClass(FLEXIBLE_TASK_CONTROLLER_CLASS)
            val taskClass = classLoader.loadClass(TASK_CLASS)
            val displayContentClass = classLoader.loadClass(DISPLAY_CONTENT_CLASS)
            val windowStateClass = classLoader.loadClass(WINDOW_STATE_CLASS)
            val captionClass = classLoader.loadClass(FLEXIBLE_CAPTION_VIEW_CLASS)
            val onPointerEvent =
                listenerClass.getDeclaredMethod("onPointerEvent", MotionEvent::class.java)
            val updateTouchableRegion =
                captionClass.getDeclaredMethod("updateTouchableRegion", Region::class.java)
            val tapAccess =
                ColorOsOutsideTapAccess(
                    listenerClass = listenerClass,
                    controllerClass = controllerClass,
                    taskClass = taskClass,
                    displayContentClass = displayContentClass,
                    windowStateClass = windowStateClass,
                    captionClass = captionClass,
                    onFailure = ::logFailure,
                    onDiagnostic = ::logDiagnostic,
                    environmentAllowed = environment::isModuleAllowed,
                    multiWindowActive = {
                        val settings = configuration.snapshot
                        settings.categoryZoomEnabled && settings.zoomMaxWindows >= 2
                    },
                )
            access = tapAccess
            module
                .hook(updateTouchableRegion)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.system.outside_tap_input_region")
                .intercept { chain ->
                    val caption = chain.thisObject ?: return@intercept chain.proceed()
                    // 小白条点击不经过 onPointerEvent，控制器只能从这里顺手记住。
                    tapAccess.bindController(caption)
                    val originalRegion = chain.getArg(0) as? Region ?: return@intercept chain.proceed()
                    val protectedRegion =
                        try {
                            tapAccess.buildProtectedRegion(caption, originalRegion, configuration.snapshot)
                        } catch (exception: ReflectiveOperationException) {
                            tapAccess.clearProtection(caption)
                            logFailure("OUTSIDE_TAP_REGION_REFLECTION_FAILED", exception)
                            null
                        } catch (exception: RuntimeException) {
                            tapAccess.clearProtection(caption)
                            logFailure("OUTSIDE_TAP_REGION_FAILED", exception)
                            null
                        }
                    if (protectedRegion == null) {
                        return@intercept chain.proceed()
                    }
                    val result = chain.proceed(arrayOf(protectedRegion.region))
                    tapAccess.markProtected(caption, protectedRegion.task)
                    result
                }
            configuration.observe(tapAccess::onConfigurationChanged)
            environment.observe { tapAccess.onConfigurationChanged(configuration.snapshot) }
            module.log(Log.INFO, TAG, "HANDLE_TAP_READY", null)
            module
                .hook(onPointerEvent)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.system.outside_tap_close")
                .intercept { chain ->
                    val listener = chain.thisObject
                    val event = chain.getArg(0) as? MotionEvent
                    val hit =
                        if (listener != null && event != null) {
                            try {
                                tapAccess.beforeOriginal(listener, event, configuration.snapshot)
                            } catch (exception: ReflectiveOperationException) {
                                tapAccess.interrupt(listener)
                                logFailure("OUTSIDE_TAP_RUNTIME_REFLECTION_FAILED", exception)
                                null
                            } catch (exception: RuntimeException) {
                                tapAccess.interrupt(listener)
                                logFailure("OUTSIDE_TAP_RUNTIME_FAILED", exception)
                                null
                            }
                        } else {
                            null
                        }
                    val result = chain.proceed()
                    if (listener != null && hit != null) {
                        try {
                            // @author bomo 手势位模型：命中哪个位置由引擎给出，做什么由配置决定。
                            tapAccess.applyOutsideTap(listener, hit, configuration.snapshot)
                        } catch (exception: ReflectiveOperationException) {
                            logFailure("OUTSIDE_TAP_CLOSE_REFLECTION_FAILED", exception)
                        } catch (exception: RuntimeException) {
                            logFailure("OUTSIDE_TAP_CLOSE_FAILED", exception)
                        }
                    }
                    result
                }
            module.log(Log.INFO, TAG, "OUTSIDE_TAP_INPUT_REGION_HOOK_INSTALLED")
        } catch (exception: ReflectiveOperationException) {
            module.log(Log.WARN, TAG, "OUTSIDE_TAP_TARGET_UNAVAILABLE", exception)
        } catch (exception: LinkageError) {
            module.log(Log.WARN, TAG, "OUTSIDE_TAP_TARGET_LINKAGE_FAILED", exception)
        }
    }

    /** @param throwable 诊断码（状态类）传 null，异常类传具体异常。 */
    private fun logFailure(code: String, throwable: Throwable?) {
        val now = SystemClock.uptimeMillis()
        if (now - lastFailureLogAt < FAILURE_LOG_INTERVAL_MS) return
        lastFailureLogAt = now
        module.log(Log.WARN, TAG, code, throwable)
    }

    /** @author bomo 状态类诊断码（非异常），与 [logFailure] 共用限流窗口。 */
    private fun logDiagnostic(code: String) = logFailure(code, null)

    private class ColorOsOutsideTapAccess(
        listenerClass: Class<*>,
        controllerClass: Class<*>,
        private val taskClass: Class<*>,
        displayContentClass: Class<*>,
        windowStateClass: Class<*>,
        captionClass: Class<*>,
        private val onFailure: (String, Throwable) -> Unit,
        private val onDiagnostic: (String) -> Unit,
        private val environmentAllowed: () -> Boolean,
        private val multiWindowActive: () -> Boolean,
    ) {
        private val controllerField = listenerClass.requiredField("this$0")

        /**
         * @author bomo 最近一次见过的小窗控制器（2026-12-19）。
         *
         * 小白条点击由 SystemUI 发现、经广播回到 system_server，此时手上没有
         * `onPointerEvent` 的 listener 实例。窗口每次建/改触摸区都会经过
         * `FlexibleCaptionView#updateTouchableRegion`，从那里顺手记住控制器即可。
         */
        @Volatile
        private var boundController: Any? = null
        private var multiSkipLogged = false

        /**
         * @author bomo 控制器 → Context 的一次性缓存（2026-12-19）。
         *
         * 白条带判定要从 `mContext` 取 density，而这个字段跟着控制器实例不变；
         * 每次点击都反射一遍没有意义。只缓存「同一个实例」，控制器换了自动失效。
         */
        private var contextCacheOwner: Any? = null
        private var contextCache: Context? = null

        /** 收起动作的幂等时间窗终点（uptimeMillis）。见 collapseNow 注释。 */
        private var collapsingUntil = 0L
        private val mainHandler = Handler(Looper.getMainLooper())
        private val contextField = controllerClass.requiredField("mContext")
        private val flexibleTasksField = controllerClass.requiredField("mFlexibleTasks")
        private val captionTaskField = captionClass.requiredField("mTask")
        private val captionControllerField = captionClass.requiredField("mFlexibleTaskController")
        // ColorOS 17 起 DisplayContent 的输入法窗口字段由 mInputMethodWindow 更名为 mImeWindow。
        private val inputMethodWindowField =
            displayContentClass.optionalField("mImeWindow")
                ?: displayContentClass.requiredField("mInputMethodWindow")
        private val updateCaptionTouchRegion = captionClass.requiredMethod("updateTouchRegion", 0)
        private val getTopZoomTask = controllerClass.requiredMethod("getTopZoomTask", 0)
        private val isCanRespondEvent = controllerClass.requiredMethod("isCanRespondEvent", 0)
        private val isTaskInFlexibleState =
            controllerClass.requiredMethod("isTaskInFlexibleState", 2)
        private val getVisibleBounds =
            controllerClass.requiredMethod(
                name = "getFlexibleTaskVisibleBounds",
                parameterTypes = arrayOf(taskClass),
            )
        private val hasTouchableTask =
            controllerClass.requiredMethod("hasFlexibleTaskInTouchableRegion", 2)
        private val hasMenuShowing = controllerClass.requiredMethod("hasFlexibleTaskMenuShow", 0)
        private val updateTapExcludeRegion =
            controllerClass.requiredMethod(
                name = "updateWindowTapExcludeRegion",
                parameterTypes = arrayOf(displayContentClass, Region::class.java),
            )
        private val isIgnoreExpandRegion =
            controllerClass.requiredMethod("isIgnoreExpandRegion", 1)
        private val exitFlexibleTask =
            controllerClass.requiredMethod(
                name = "exitFlexibleTask",
                parameterTypes =
                    arrayOf(
                        taskClass,
                        Boolean::class.javaPrimitiveType!!,
                        Int::class.javaPrimitiveType!!,
                        Int::class.javaPrimitiveType!!,
                    ),
            )
        private val getDisplayContent = taskClass.requiredMethod("getDisplayContent", 0)
        private val getTaskBounds = taskClass.requiredMethod("getBounds", 0)
        private val getDisplayBounds = displayContentClass.requiredMethod("getBounds", 0)
        private val isWindowVisible = windowStateClass.requiredMethod("isVisible", 0)
        private val getTouchableRegion =
            windowStateClass.requiredMethod(
                name = "getTouchableRegion",
                parameterTypes = arrayOf(Region::class.java),
            )
        private val engines = IdentityHashMap<Any, OutsideTapGestureEngine>()
        private val captions = WeakHashMap<Any, Unit>()

        /** @author bomo 每个小窗一条小白条（标题条底部横条）的点击识别状态。 */
        private val captionEngines = IdentityHashMap<Any, NavHandleGestureEngine>()

        /**
         * @author bomo 小窗底部那条白条的点击识别状态（2026-12-19）。
         *
         * 实测这条白条不在 caption 的触摸树里：同一按只会进 `TouchListener#onPointerEvent`
         * （日志 `OUTSIDE_DOWN_r620_2046_l620_2046`），点标题条才进 caption。所以它走这条
         * 通道，按 listener 各存一份，和窗外点击共用同一个实例但完全分开的引擎。
         */
        private val handleEngines = IdentityHashMap<Any, NavHandleGestureEngine>()
        private val protectedTasks = WeakHashMap<Any, Unit>()

        fun onConfigurationChanged(
            settings: io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot,
        ) {
            interruptAll()
            val knownCaptions = synchronized(captions) { captions.keys.toList() }
            knownCaptions.forEach { caption ->
                try {
                    updateCaptionTouchRegion.invokeUnwrapped(caption)
                } catch (exception: ReflectiveOperationException) {
                    clearProtection(caption)
                    onFailure("OUTSIDE_TAP_REGION_REFRESH_REFLECTION_FAILED", exception)
                } catch (exception: RuntimeException) {
                    clearProtection(caption)
                    onFailure("OUTSIDE_TAP_REGION_REFRESH_FAILED", exception)
                }
            }
            if (!environmentAllowed() || !settings.enabled || !settings.windowGestureNeedsOutsideRegion) {
                synchronized(protectedTasks) { protectedTasks.clear() }
            }
        }

        fun buildProtectedRegion(
            caption: Any,
            originalRegion: Region,
            settings: io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot,
        ): ProtectedTouchableRegion? {
            synchronized(captions) { captions[caption] = Unit }
            val task = captionTaskField.get(caption) ?: return clearProtection(caption)
            val controller = captionControllerField.get(caption) ?: return clearProtection(caption)
            // @author bomo 手势位模型（2026-12-19）：两个窗外位置全选「无动作」时不扩区，
            // 窗外点击原样落到下方应用（等价于旧「穿透（可点）」档）。
            val needsRegion =
                settings.enabled && environmentAllowed() && settings.windowGestureNeedsOutsideRegion
            if (
                !needsRegion ||
                    !isOrdinaryZoom(controller, task) ||
                    hasMenuShowing.invokeUnwrapped(controller) == true
            ) {
                return clearProtection(caption)
            }
            val displayContent = getDisplayContent.invokeUnwrapped(task) ?: return clearProtection(caption)
            if (isIgnoreExpandRegion.invokeUnwrapped(controller, displayContent) == true) {
                return clearProtection(caption)
            }
            val captionView = caption as? View ?: return clearProtection(caption)
            val localWidth = captionView.width
            val localHeight = captionView.height
            val taskBounds = getTaskBounds.invokeUnwrapped(task) as? Rect ?: return clearProtection(caption)
            val visibleBounds = getVisibleBounds.invokeUnwrapped(controller, task) as? Rect
                ?: return clearProtection(caption)
            val displayBounds = getDisplayBounds.invokeUnwrapped(displayContent) as? Rect
                ?: return clearProtection(caption)
            if (
                localWidth <= 0 ||
                    localHeight <= 0 ||
                    taskBounds.isEmpty ||
                    visibleBounds.isEmpty ||
                    displayBounds.isEmpty
            ) {
                return clearProtection(caption)
            }
            val scaleX = visibleBounds.width().toFloat() / localWidth
            val scaleY = visibleBounds.height().toFloat() / localHeight
            if (
                !scaleX.isFinite() ||
                    !scaleY.isFinite() ||
                    scaleX <= 0f ||
                    scaleY <= 0f ||
                    kotlin.math.abs(scaleX - scaleY) > SCALE_TOLERANCE
            ) {
                return clearProtection(caption)
            }

            val outsideOnScreen = Region(displayBounds)
            outsideOnScreen.op(visibleBounds, Region.Op.DIFFERENCE)
            allFlexibleTaskBounds(controller).forEach { bounds ->
                outsideOnScreen.op(bounds, Region.Op.DIFFERENCE)
            }
            val context = contextField.get(controller) as? Context ?: return clearProtection(caption)
            val statusBarBottom = displayBounds.top + statusBarHeight(context)
            if (statusBarBottom > displayBounds.top) {
                outsideOnScreen.op(
                    Rect(displayBounds.left, displayBounds.top, displayBounds.right, statusBarBottom),
                    Region.Op.DIFFERENCE,
                )
            }
            val excludedRegion =
                updateTapExcludeRegion.invokeUnwrapped(controller, displayContent, null) as? Region
            if (excludedRegion != null && !excludedRegion.isEmpty) {
                outsideOnScreen.op(excludedRegion, Region.Op.DIFFERENCE)
            }
            visibleImeRegion(displayContent)?.let { imeRegion ->
                outsideOnScreen.op(imeRegion, Region.Op.DIFFERENCE)
            }
            if (outsideOnScreen.isEmpty) return clearProtection(caption)

            val localOutside =
                screenToCaptionRegion(
                    screenRegion = outsideOnScreen,
                    visibleBounds = visibleBounds,
                    scaleX = scaleX,
                    scaleY = scaleY,
                )
            if (localOutside.isEmpty) return clearProtection(caption)
            val protectedRegion = Region(originalRegion)
            protectedRegion.op(localOutside, Region.Op.UNION)
            return ProtectedTouchableRegion(task, protectedRegion)
        }

        fun markProtected(caption: Any, task: Any) {
            synchronized(captions) { captions[caption] = Unit }
            synchronized(protectedTasks) { protectedTasks[task] = Unit }
        }

        fun clearProtection(caption: Any): ProtectedTouchableRegion? {
            val task = captionTaskField.get(caption)
            if (task != null) synchronized(protectedTasks) { protectedTasks.remove(task) }
            return null
        }

        private fun isProtected(task: Any): Boolean =
            synchronized(protectedTasks) { protectedTasks.containsKey(task) }

        private fun allFlexibleTaskBounds(controller: Any): List<Rect> {
            val tasks = flexibleTasksField.get(controller) ?: return emptyList()
            val taskSnapshot =
                synchronized(tasks) {
                    (tasks as? Iterable<*>)?.filterNotNull()?.toList().orEmpty()
                }
            return taskSnapshot.mapNotNull { flexibleTask ->
                (getVisibleBounds.invokeUnwrapped(controller, flexibleTask) as? Rect)
                    ?.takeUnless { it.isEmpty }
                    ?.let(::Rect)
            }
        }

        private fun visibleImeRegion(displayContent: Any): Region? {
            val imeWindow = inputMethodWindowField.get(displayContent) ?: return null
            if (isWindowVisible.invokeUnwrapped(imeWindow) != true) return null
            return Region().also { getTouchableRegion.invokeUnwrapped(imeWindow, it) }
        }

        private fun screenToCaptionRegion(
            screenRegion: Region,
            visibleBounds: Rect,
            scaleX: Float,
            scaleY: Float,
        ): Region {
            val result = Region()
            val iterator = RegionIterator(screenRegion)
            val screenRect = Rect()
            while (iterator.next(screenRect)) {
                val localRect =
                    Rect(
                        floor((screenRect.left - visibleBounds.left) / scaleX).toInt(),
                        floor((screenRect.top - visibleBounds.top) / scaleY).toInt(),
                        ceil((screenRect.right - visibleBounds.left) / scaleX).toInt(),
                        ceil((screenRect.bottom - visibleBounds.top) / scaleY).toInt(),
                    )
                if (!localRect.isEmpty) result.op(localRect, Region.Op.UNION)
            }
            return result
        }

        fun beforeOriginal(
            listener: Any,
            event: MotionEvent,
            settings: io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot,
        ): OutsideTapHit? =
            synchronized(engines) {
                val engine = engines.getOrPut(listener) { OutsideTapGestureEngine() }
                val active = settings.enabled && environmentAllowed()
                val single =
                    if (active) {
                        settings.effectiveWindowGestureOutsideSingle
                    } else {
                        WindowGestureAction.None
                    }
                val double =
                    if (active) {
                        settings.effectiveWindowGestureOutsideDouble
                    } else {
                        WindowGestureAction.None
                    }
                val needsRegion = single.needsOutsideRegion || double.needsOutsideRegion
                engine.updateMode(needsRegion, double.needsOutsideRegion)
                // @author bomo 小窗底部白条（2026-12-19）：这条白条不在 caption 触摸树里，
                // 同一按只会送到这里。所以在这条通道上先判它，命中就不参与「窗外点击」。
                // 它和窗外两档互不依赖：窗外都选「无动作」时，白条照样要能用。
                val handleSingle =
                    if (active) settings.effectiveWindowGestureZoomHandleSingle else WindowGestureAction.None
                val handleDouble =
                    if (active) settings.effectiveWindowGestureZoomHandleDouble else WindowGestureAction.None
                val handleActive =
                    handleSingle != WindowGestureAction.None || handleDouble != WindowGestureAction.None
                if (!needsRegion && !handleActive) return@synchronized null
                val controller = controllerField.get(listener) ?: run {
                    engine.interrupt()
                    return@synchronized null
                }
                val handleEngine =
                    if (handleActive) {
                        synchronized(handleEngines) {
                            handleEngines.getOrPut(listener) { newHandleEngine(controller) }
                        }
                    } else {
                        null
                    }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        // @author bomo 2026-12-19 提速：白条带判定挪到 UP（只在真的点击时才判）。
                        // 原来每次按下都要 4 次反射（取顶层任务 / 判普通小窗 / 取可见区 / 取 context）
                        // 才决定这一按归谁，滑动手势也要白付这个成本。现在按下只记坐标，
                        // 两条引擎并行起跑，UP 时再用「是不是点击 + 落点在不在带上」裁决。
                        if (handleEngine != null && event.pointerCount == 1) {
                            handleEngine.begin(event.rawX, event.rawY, event.eventTime)
                        }
                        if (settings.debugGestureTrace) {
                            onDiagnostic(
                                "OUTSIDE_DOWN_r" + event.rawX.toInt() + "_" + event.rawY.toInt() +
                                    "_l" + event.x.toInt() + "_" + event.y.toInt() +
                                    "_hs" + handleSingle + "_hd" + handleDouble,
                            )
                        }
                        if (needsRegion) beginOutsideTap(engine, controller, event)
                        null
                    }

                    MotionEvent.ACTION_MOVE -> {
                        // 移动只管窗外那条；白条引擎留给 UP 自己按 slop 判，别在中途消费掉。
                        updateOutsideTap(engine, controller, event)
                    }

                    MotionEvent.ACTION_UP -> {
                        val kind = handleEngine?.finish(event.rawX, event.rawY, event.eventTime)
                        if (kind != null) {
                            val reject = handleBandReject(controller, event.rawX, event.rawY)
                            if (reject == null) {
                                // 这一按归白条：窗外那条作废（DOWN 时可能已经记了一笔）。
                                engine.interrupt()
                                applyHandleTap(controller, handleEngine, kind, settings, "HANDLE")
                                return@synchronized null
                            }
                            if (settings.debugGestureTrace) onDiagnostic("HANDLE_BAND_REJECT_" + reject)
                            handleEngine.interrupt()
                        }
                        if (needsRegion) {
                            finishOutsideTap(engine, listener, controller, event, settings, single)
                        } else {
                            engine.interrupt()
                            null
                        }
                    }

                    MotionEvent.ACTION_POINTER_DOWN,
                    MotionEvent.ACTION_CANCEL,
                    -> {
                        handleEngine?.interrupt()
                        engine.interrupt()
                        null
                    }
                    else -> null
                }
            }

        /** 从小窗标题条记住控制器，见 [boundController]。 */
        fun bindController(caption: Any) {
            runCatching { captionControllerField.get(caption) }
                .getOrNull()
                ?.let { boundController = it }
        }

        /**
         * @author bomo 两条小白条通道共用的落点（2026-12-19）。
         *
         * `tag` 只用来区分日志来源：`CAPTION` 是小窗标题条那条通道（真机上没走到），
         * `HANDLE` 是 `TouchListener` 这条（实测底部白条只走这里）。
         */
        private fun applyHandleTap(
            controller: Any,
            engine: NavHandleGestureEngine,
            kind: TapKind,
            settings: io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot,
            tag: String,
        ) {
            val single = settings.effectiveWindowGestureZoomHandleSingle
            val double = settings.effectiveWindowGestureZoomHandleDouble
            when (kind) {
                TapKind.Double -> {
                    onDiagnostic(tag + "_TAP_DOUBLE_" + double.name)
                    runGlobalActionOf(controller, double, settings.closeIncludesMini)
                }

                TapKind.Single ->
                    when {
                        double == WindowGestureAction.None -> {
                            onDiagnostic(tag + "_TAP_SINGLE_" + single.name)
                            runGlobalActionOf(controller, single, settings.closeIncludesMini)
                        }

                        single == WindowGestureAction.None -> Unit

                        else ->
                            mainHandler.postDelayed(
                                Runnable {
                                    if (!engine.consumePendingSingle(SystemClock.uptimeMillis())) return@Runnable
                                    onDiagnostic(tag + "_TAP_SINGLE_" + single.name)
                                    runGlobalActionOf(controller, single, settings.closeIncludesMini)
                                },
                                ViewConfiguration.getDoubleTapTimeout().toLong(),
                            )
                    }

                TapKind.Long -> {
                    // @author bomo 2026-12-19：浮窗底部手柄长按。系统在该区域只定义滑动与拖动缩放，
                    // 长按是空位，所以这里不需要抢事件，只需在原厂判定之后补一个动作。
                    val long = settings.effectiveWindowGestureZoomHandleLong
                    if (long != WindowGestureAction.None) {
                        onDiagnostic(tag + "_TAP_LONG_" + long.name)
                        runGlobalActionOf(controller, long, settings.closeIncludesMini)
                    }
                }

                TapKind.None -> Unit
            }
        }

        private fun newHandleEngine(controller: Any): NavHandleGestureEngine {
            val context =
                runCatching { contextField.get(controller) as? Context }.getOrNull()
                    ?: return NavHandleGestureEngine()
            val configuration = ViewConfiguration.get(context)
            return NavHandleGestureEngine(
                slopPx = NavHandleGestureEngine.slopOf(configuration),
                longPressMs = ViewConfiguration.getLongPressTimeout().toLong(),
                doubleTapMs = NavHandleGestureEngine.doubleTapOf(configuration),
            )
        }

        /**
         * 这一按是不是落在「当前小窗自己那条底部白条」的带上（屏幕坐标）。
         *
         * 带的位置只能由窗口可见区域的底边推：条浮在窗口下沿外侧一点，宽度约为窗口的
         * 两成，所以横向按中心 ±[HANDLE_BAND_WIDTH_RATIO] 收，纵向按 dp 上下留一点余量。
         *
         * 返回 null 表示命中；否则返回原因（连尺寸一起打出来），真机上照日志调参，不靠猜。
         */
        private fun handleBandReject(controller: Any, x: Float, y: Float): String? {
            val task = getTopZoomTask.invokeUnwrapped(controller) ?: return "NO_TASK"
            if (!isOrdinaryZoom(controller, task)) return "NOT_ORDINARY"
            val bounds = getVisibleBounds.invokeUnwrapped(controller, task) as? Rect ?: return "NO_BOUNDS"
            if (bounds.isEmpty) return "EMPTY_BOUNDS"
            val context = contextOf(controller) ?: return "NO_CONTEXT"
            val density = context.resources.displayMetrics.density
            val box = "_b" + bounds.left + "_" + bounds.top + "_" + bounds.right + "_" + bounds.bottom + "_d" + density
            if (kotlin.math.abs(x - bounds.exactCenterX()) > bounds.width() * HANDLE_BAND_WIDTH_RATIO) {
                return "X_OUT$box"
            }
            if (y < bounds.bottom - HANDLE_BAND_UP_DP * density) return "Y_UP$box"
            if (y > bounds.bottom + HANDLE_BAND_DOWN_DP * density) return "Y_DOWN$box"
            return null
        }

        /** 取控制器自带的 Context，同一个控制器只反射一次。 */
        private fun contextOf(controller: Any): Context? {
            if (contextCacheOwner === controller) {
                contextCache?.let { return it }
            }
            val context = contextField.get(controller) as? Context ?: return null
            contextCacheOwner = controller
            contextCache = context
            return context
        }

        fun runGlobalAction(action: WindowGestureAction, includeMini: Boolean) {
            if (!environmentAllowed()) {
                onDiagnostic("NAV_TAP_DISABLED")
                return
            }
            val controller = boundController
            if (controller == null) {
                onDiagnostic("NAV_TAP_NO_CONTROLLER")
                return
            }
            runGlobalActionOf(controller, action, includeMini)
        }

        /** @author bomo 对指定控制器执行一个手势动作（小白条两条通道共用的落点）。 */
        fun runGlobalActionOf(controller: Any, action: WindowGestureAction, includeMini: Boolean) {
            runCatching {
                when (action) {
                    WindowGestureAction.Close -> closeAll(controller, includeMini)
                    WindowGestureAction.MiniFloat -> collapseAllToMiniOf(controller)
                    WindowGestureAction.MiniBubble -> collapseAllToBubbleOf(controller)
                    WindowGestureAction.Home -> goHomeOf(controller)
                    WindowGestureAction.Exchange -> {
                        if (environmentAllowed()) {
                            io.github.mangi.flymefreeform.hook.zoom.WindowGestureExchange
                                .swap(controller, null) { code -> onDiagnostic(code) }
                        }
                    }
                    WindowGestureAction.None -> Unit
                }
            }.onFailure { onDiagnostic("NAV_TAP_ACTION_FAILED") }
        }

        /**
         * @author bomo 命中手势位之后的分派入口（在原厂 `onPointerEvent` 之后调用）。
         *
         * 一次抬手只做一个动作；动作取自该手势位当前配置，取快照而不是捕获值，
         * 这样设置页刚改完、这一次点击就用新值。
         */
        fun applyOutsideTap(
            listener: Any,
            hit: OutsideTapHit,
            settings: io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot,
        ) {
            val active = settings.enabled && environmentAllowed()
            val action =
                if (active) {
                    when (hit.kind) {
                        TapKind.Double -> settings.effectiveWindowGestureOutsideDouble
                        else -> settings.effectiveWindowGestureOutsideSingle
                    }
                } else {
                    WindowGestureAction.None
                }
            dispatch(listener, hit.task, action, settings.closeIncludesMini)
        }

        /** 执行一个手势位绑定的功能。 */
        private fun dispatch(
            listener: Any,
            task: Any,
            action: WindowGestureAction,
            includeMini: Boolean,
        ) {
            when (action) {
                WindowGestureAction.Close -> closeIfStillValid(listener, task, includeMini)
                WindowGestureAction.MiniFloat -> collapseAllToMini(listener)
                WindowGestureAction.MiniBubble -> collapseAllToBubble(listener)
                WindowGestureAction.Home -> goHome(listener)
                WindowGestureAction.Exchange ->
                    io.github.mangi.flymefreeform.hook.zoom.WindowGestureExchange
                        .swap(controllerField.get(listener), task) { code -> onDiagnostic(code) }
                WindowGestureAction.None -> Unit
            }
        }

        /**
         * @author bomo 收成迷你气泡（2026-12-19）。
         *
         * 走系统自己的菜单通道 `notifyFlexibleTaskEvent(taskId, 2002, null)` —— 反编译
         * `case 2002` 里是一条完整链路：`startMinimize(zoomInfo, "2")` → `exitFloatWindow(task, "7")`
         * → `ExitFlexibleTaskToFloatStrategy(source=2)`，逐扇补一个气泡，不动小窗位置。
         */
        private fun collapseAllToBubble(listener: Any) {
            val controller = controllerField.get(listener) ?: return
            collapseAllToBubbleOf(controller)
        }

        private fun collapseAllToBubbleOf(controller: Any) {
            if (!environmentAllowed()) return
            val targets = flexibleTasksByFlag(controller, FLAG_FULL_WINDOW)
            if (targets.isEmpty()) {
                onDiagnostic("OUTSIDE_BUBBLE_NO_TARGET")
                return
            }
            val notify =
                runCatching {
                    controller.javaClass
                        .getMethod(
                            "notifyFlexibleTaskEvent",
                            Int::class.javaPrimitiveType!!,
                            Int::class.javaPrimitiveType!!,
                            android.os.Bundle::class.java,
                        ).apply { isAccessible = true }
                }.getOrNull()
            if (notify == null) {
                onDiagnostic("OUTSIDE_BUBBLE_NO_METHOD")
                return
            }
            var done = 0
            targets.forEach { target ->
                val id = taskIdOf(target)
                if (id <= 0) {
                    onDiagnostic("OUTSIDE_BUBBLE_NO_ID")
                    return@forEach
                }
                runCatching { notify.invoke(controller, id, EVENT_TO_BUBBLE, null) }
                    .onSuccess { done++ }
                    .onFailure { failure ->
                        val root = (failure as? InvocationTargetException)?.targetException ?: failure
                        onDiagnostic("OUTSIDE_BUBBLE_FAIL_" + root.javaClass.simpleName)
                    }
            }
            onDiagnostic("OUTSIDE_BUBBLE_DONE_n" + done)
        }

        /** 回桌面（小白条功能之一）：直接起 HOME intent，与导航键同一条系统路径。 */
        private fun goHome(listener: Any) {
            val controller = controllerField.get(listener) ?: return
            goHomeOf(controller)
        }

        private fun goHomeOf(controller: Any) {
            val context =
                runCatching {
                    controller.javaClass
                        .getDeclaredField("mContext")
                        .apply { isAccessible = true }
                        .get(controller) as? Context
                }.getOrNull()
            if (context == null) {
                onDiagnostic("OUTSIDE_HOME_NO_CONTEXT")
                return
            }
            runCatching {
                context.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_MAIN)
                        .addCategory(android.content.Intent.CATEGORY_HOME)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                onDiagnostic("OUTSIDE_HOME_DONE")
            }.onFailure { onDiagnostic("OUTSIDE_HOME_FAILED") }
        }

        /** 取 Task 的 id；字段与方法两条路都试，取不到返回 -1。 */
        private fun taskIdOf(task: Any): Int =
            runCatching {
                // Task.mTaskId 是 private，getField 只找 public —— 得用 getDeclaredField。
                task.javaClass
                    .getDeclaredField("mTaskId")
                    .apply { isAccessible = true }
                    .getInt(task)
            }.recoverCatching {
                val info = task.javaClass.methods.first { it.name == "getTaskInfo" }.invoke(task)
                info.javaClass.getField("taskId").getInt(info)
            }.getOrDefault(-1)

        /** 单击延迟确认到点：取到挂起的点击才执行，被第二击吃掉就什么都不做。 */
        private fun runDeferredSingle(
            listener: Any,
            engine: OutsideTapGestureEngine,
            settings: io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot,
        ) {
            val task = engine.consumePendingSingle() ?: return
            runCatching {
                val action =
                    if (settings.enabled && environmentAllowed()) {
                        settings.effectiveWindowGestureOutsideSingle
                    } else {
                        WindowGestureAction.None
                    }
                dispatch(
                    listener,
                    task,
                    action,
                    settings.closeIncludesMini,
                )
            }.onFailure { onDiagnostic("OUTSIDE_TAP_DEFERRED_FAILED") }
        }

        fun interrupt(listener: Any) {
            synchronized(engines) { engines[listener]?.interrupt() }
        }

        fun interruptAll() {
            synchronized(engines) { engines.values.forEach(OutsideTapGestureEngine::interrupt) }
        }

        fun closeIfStillValid(listener: Any, task: Any, includeMini: Boolean) {
            if (!environmentAllowed()) return
            val controller = controllerField.get(listener) ?: return
            // 多开生效时，「点窗外」= 收起全部小窗（用户 2026-12-13 指定）。
            // 但开新窗那一下点击本身也在窗外，会先把旧窗收掉 —— 所以延迟 450ms 再动手，
            // 期间若小窗数量增加（说明这一下是去开新窗的），就撤回。
            if (multiWindowActive()) {
                val snapshot = flexibleTaskCount(controller)
                mainHandler.postDelayed(
                    Runnable {
                        runCatching {
                            val now = flexibleTaskCount(controller)
                            if (now > snapshot) {
                                if (!multiSkipLogged) {
                                    multiSkipLogged = true
                                    onDiagnostic("OUTSIDE_CLOSE_ALL_TREATED_AS_LAUNCH_n" + snapshot)
                                }
                            } else if (hasCloseTarget(controller, includeMini)) {
                                closeAll(controller, includeMini)
                            }
                        }.onFailure { onDiagnostic("OUTSIDE_CLOSE_ALL_FAILED") }
                    },
                    MULTI_CLOSE_DELAY_MS,
                )
                return
            }
            // @author bomo 原实现还要求「此刻该 task 仍是 getTopZoomTask」，但本方法是在原厂
            // `onPointerEvent` 执行**之后**才被调用的，而原厂处理这次窗外点击时可能已经改变了
            // 顶层小窗（焦点转移等）→ 校验失败 → 点窗外关不掉（用户 2026-09-22 反馈的
            // "会被系统的逻辑取代"即指此处）。改为只要求「仍是普通小窗态」；
            // task 取自本次手势 DOWN 时刻，不会误关别的小窗。
            if (!isOrdinaryZoom(controller, task)) return
            exitFlexibleTask.invokeUnwrapped(controller, task, true, 0, 0)
        }

        /** 把当前所有小窗收成框架迷你窗（`FlexibleTaskController.changeFullToMiniWindow`）。 */
        fun collapseAllToMini(listener: Any) {
            val controller = controllerField.get(listener) ?: return
            collapseAllToMiniOf(controller)
        }

        fun collapseAllToMiniOf(controller: Any) {
            if (!environmentAllowed()) return
            val expected = flexibleTaskCount(controller)
            if (expected <= 0) return
            // 开新窗那一下的点击同样落在窗外（用户 2026-12-17：开第二扇，第一扇当场就被收了）。
            // 与 closeIfStillValid 同一手法：延迟一拍，窗数变了就判为「这一下是去开新窗」，撤回。
            mainHandler.postDelayed(
                Runnable {
                    runCatching { collapseNow(controller, expected) }
                        .onFailure { onDiagnostic("OUTSIDE_MINI_FAILED") }
                },
                MULTI_CLOSE_DELAY_MS,
            )
        }

        private fun collapseNow(controller: Any, expected: Int) {
            val now = SystemClock.uptimeMillis()
            // @author bomo 幂等门禁（修「双击窗外，小窗变小变大来回两三次」，2026-12-19）：
            // 关闭手势关掉、快捷回收选了「收成迷你」时，`beforeOriginal` 会把识别模式强制成
            // SingleTap（见 tapMode 兜底），因此一次双击 = 两次 collapse 请求，各排一个 450ms
            // 的 collapseNow。第一刀把窗口收成 mini 后，第二刀进来时守卫是
            // `snapshot.size != expected`，而 snapshot 取自 `mFlexibleTasks` ——
            // **迷你窗也算柔性任务**，size 依旧相等，守卫放行，于是对已经 flag 1 的窗口再发
            // 一次 switchStateAll(2)，系统在「已经是迷你」的任务上重跑切换，视觉就是来回。
            if (now < collapsingUntil) {
                onDiagnostic("GESTURE_COLLAPSE_SKIP_DUPLICATE")
                return
            }
            // 第二道：已经没有全屏小窗时，收起请求本身就是过期的。
            // 取不到 API 返回 -1，此时保持旧行为不拦。
            val fullCount = flexibleTaskCountByFlag(controller, 0)
            if (fullCount == 0) {
                onDiagnostic("GESTURE_COLLAPSE_SKIP_NO_FULL")
                return
            }
            val tasks = flexibleTasksField.get(controller) ?: return
            val snapshot =
                synchronized(tasks) { (tasks as? Iterable<*>)?.filterNotNull()?.toList().orEmpty() }
            if (snapshot.size != expected) {
                onDiagnostic("OUTSIDE_MINI_SKIP_LAUNCH_n" + expected)
                return
            }
            if (snapshot.isEmpty()) return
            // 到这里才真正开始收：开门禁，窗口要覆盖 450ms 调度 + 600ms 位移补间 + resize 收尾。
            collapsingUntil = now + COLLAPSE_DEDUPE_WINDOW_MS
            // 让 MiniDockHook 接管这一批落点：原厂只给右上角一个位置，多扇会叠在一起。
            clearStuckSwitchFlag(snapshot)
            MiniDockWindow.arm(MINI_DOCK_WINDOW_MS)
            // @author bomo 优先走原厂「全部切到迷你」通道（switchStateAll(2)）：
            // 它按 FlexibleAnimationInfo 的 startRect→finishRect / startScale→finishScale
            // 由一个动画器统一做**位移 + 缩放**补间，视觉上是「从原位置缩小移动过去」。
            // 而逐扇 changeFullToMiniWindow 的入场动画只在目标点从 0.3 放大淡入
            // （FlexibleTaskController#createFlexibleStartEnterAnimation 纯 Scale+Alpha），
            // 多扇并发还会互相压着 —— 用户反馈「直接消失然后重排」「太突兀」就是它。
            //
            // **单扇也必须走这条**：早先只想让多扇走，单扇留给逐扇路径，结果单扇收起是
            // 「先 hide 掉、再从目标点 0.3 放大淡入」，用户 2026-12-17 描述为
            // 「消失然后右上角弹出来」。flag==19 的 resetFlexibleTaskAfterChangeAnim
            // 无条件先 setAlpha(0).hide()，所以逐扇路径给不出位移动画，只能整体绕开。
            if (switchAllToMini(controller, expected)) return
            collapseEachOne(controller, snapshot)
        }

        /**
         * 走原厂 `switchStateAll(2, reason)`。
         *
         * 该方法有几处会静默不动（`isAnimatingSwitchToZoom` / 屏幕方向变化中，
         * 以及 `initSwitchAnimationInfosIfNeed` 失败），所以调用后要校验一次。
         *
         * 判据必须是「**成功条件**」而不是「失败痕迹」：查 `getAllFlexibleTasksByFlag(1)`
         * 里已经就位的迷你窗数量，`>= expected` 才算成功。
         *
         * 早先查的是「flag 0 是否还有残留」，两个坑叠在一起就多出一次整体刷新：
         * 1) `switchStateAll` 的位移补间是 600ms（duration=300 × 2 段 + SurfaceAnimation 收尾），
         *    700ms 时 `onAnimationEnd` 里的 `task.resize` 才刚开始提交（实测 30.64–30.83 才算完），
         *    flag 0 仍非空；
         * 2) 于是误判成「没生效」，又补了一遍 `changeFullToMiniWindow`，
         *    而 `resetFlexibleTaskAfterChangeAnim(…,2,19)` 只有这一处调用（L4319），
         *    收尾必走 `moveToFront` → `startFlexibleChangeAnimation` 的 350ms 原地放大。
         *    表现就是「已经缩小滑过去了，落定后又整体再刷新一下」。
         */
        private fun switchAllToMini(controller: Any, expected: Int): Boolean {
            // @author bomo 前置静默（2026-12-19）：`switchStateAll` 自己就有
            // `isAnimatingSwitchToZoom || mInOrientationChanging` 的静默 return，
            // 上一批还没跑完时再下发只会得到一行 `init animation info fail` 和一地残标。
            // 已经在切了就直接认下这一刀 —— 正在跑的那次会把同样的窗口收好。
            if (isSwitchingToZoom(controller)) {
                onDiagnostic("OUTSIDE_MINI_SWITCH_BUSY")
                return true
            }
            val invoked =
                runCatching {
                    controller.javaClass
                        .getDeclaredMethod("switchStateAll", Int::class.javaPrimitiveType!!, String::class.java)
                        .apply { isAccessible = true }
                        .invoke(controller, 2, SWITCH_ALL_REASON)
                }.isSuccess
            if (!invoked) return false
            onDiagnostic("OUTSIDE_MINI_SWITCH_ALL_n" + expected)
            mainHandler.postDelayed(
                Runnable {
                    runCatching {
                        val docked = flexibleTaskCountByFlag(controller, 1)
                        if (docked >= 0 && docked >= expected) return@Runnable
                        onDiagnostic("OUTSIDE_MINI_SWITCH_ALL_FALLBACK_n" + docked)
                        val again = currentSnapshot(controller)
                        if (again.isEmpty()) return@Runnable
                        MiniDockWindow.arm(MINI_DOCK_WINDOW_MS)
                        collapseEachOne(controller, again)
                    }
                },
                SWITCH_ALL_VERIFY_DELAY_MS,
            )
            return true
        }

        /** `FlexibleWindowManagerService.isAnimatingSwitchToZoom()`；取不到按「没在动画」处理。 */
        private fun isSwitchingToZoom(controller: Any): Boolean =
            runCatching {
                val service =
                    controller.javaClass
                        .getDeclaredField("mFlexibleWindowManagerService")
                        .apply { isAccessible = true }
                        .get(controller) ?: return false
                service.javaClass.getMethod("isAnimatingSwitchToZoom").invoke(service) as Boolean
            }.getOrDefault(false)

        /**
         * 清掉残留的「正在切迷你」标记（flexibleCustomTransitionType 1024）。
         *
         * `switchStateAll` 在 onAnimationStart 里给每个 task 加上这个标记，本该在收尾时移除；
         * 但 MiniDockHook 让已就位的迷你窗不参与补间，中途被打断的那一扇就可能留下残标。
         * 下一次 `initSwitchAnimationInfosIfNeed` 一看到它就整批 return false
         * （日志 `switchStateAll current is switching to mini` + `init animation info fail`），
         * 后续收起全部退化成逐扇「原地放大」，正是用户嫌突兀的那种。
         * 只清这一位，不动其它标记。
         */
        private fun clearStuckSwitchFlag(snapshot: List<Any>) {
            var cleared = 0
            snapshot.forEach { task ->
                runCatching {
                    val wrapper = task.javaClass.getMethod("getWrapper").invoke(task) ?: return@forEach
                    val ext = wrapper.javaClass.getMethod("getExtImpl").invoke(wrapper) ?: return@forEach
                    val method =
                        ext.javaClass.methods.firstOrNull {
                            it.name == "removeFlexibleCustomTransitionType" && it.parameterCount == 1
                        } ?: return@forEach
                    method.isAccessible = true
                    if (method.parameterTypes[0] == Long::class.javaPrimitiveType) {
                        method.invoke(ext, 1024L)
                        method.invoke(ext, 2097152L)
                    } else {
                        method.invoke(ext, 1024)
                        method.invoke(ext, 2097152)
                    }
                    // 同一批里 `interruptZoomToMini` 也会残留：上一轮 init 失败时
                    // onAnimationEnd 整批没跑，清标记的收尾也被跳过，之后每次都被
                    // `switchStateAll interruptZoomToMini for Second switchStateAll` 挡回。
                    ext.javaClass.methods.firstOrNull {
                        it.name == "setInterruptZoomToMini" && it.parameterCount == 1
                    }?.let { setter ->
                        setter.isAccessible = true
                        if (setter.parameterTypes[0] == Boolean::class.javaPrimitiveType) {
                            setter.invoke(ext, false)
                        }
                    }
                    cleared++
                }
            }
            if (cleared > 0) onDiagnostic("OUTSIDE_MINI_CLEAR_SWITCH_FLAG_n$cleared")
        }

        private fun currentSnapshot(controller: Any): List<Any> {
            val tasks = flexibleTasksField.get(controller) ?: return emptyList()
            return synchronized(tasks) {
                (tasks as? Iterable<*>)?.filterNotNull()?.toList().orEmpty()
            }
        }

        /** 指定 flag 的柔性任务数；取不到 API 时返回 -1（未知，不据此回退）。 */
        private fun flexibleTaskCountByFlag(controller: Any, flag: Int): Int =
            runCatching {
                val method =
                    controller.javaClass.getDeclaredMethod(
                        "getAllFlexibleTasksByFlag",
                        Int::class.javaPrimitiveType!!,
                        Boolean::class.javaPrimitiveType!!,
                    )
                method.isAccessible = true
                (method.invoke(controller, flag, true) as? Collection<*>)?.size ?: 0
            }.getOrDefault(-1)

        /** 逐扇 `changeFullToMiniWindow`（单扇，或 switchStateAll 被挡时的回退）。 */
        private fun collapseEachOne(controller: Any, snapshot: List<Any>) {
            val method =
                runCatching {
                    controller.javaClass.getDeclaredMethod("changeFullToMiniWindow", taskClass)
                        .apply { isAccessible = true }
                }.getOrNull() ?: run {
                    onDiagnostic("OUTSIDE_MINI_NO_METHOD")
                    return
                }
            var done = 0
            snapshot.forEach { task ->
                runCatching { method.invoke(controller, task); done++ }
                    .onFailure { onDiagnostic("OUTSIDE_MINI_FAILED") }
            }
            onDiagnostic("OUTSIDE_MINI_DONE_n" + done)
        }

        /** 当前柔性小窗数量（读 controller 的小窗列表）。 */
        private fun flexibleTaskCount(controller: Any): Int {
            val tasks = flexibleTasksField.get(controller) ?: return 0
            return synchronized(tasks) {
                (tasks as? Iterable<*>)?.count { it != null } ?: 0
            }
        }

        /**
         * 逐扇 exitFlexibleTask 关闭。
         *
         * @param includeMini true = 按 `mFlexibleTasks` 全表关（含已收起的迷你浮窗）；
         *   false = 只关还开着的普通小窗，迷你浮窗留在原位（用户 2026-12-19 默认口径）。
         *   旧实现一律全表关，`getAllFlexibleTasksByFlag` 取不到时才回退到全表。
         */
        private fun closeAll(controller: Any, includeMini: Boolean) {
            val targets =
                if (includeMini) {
                    currentSnapshot(controller)
                } else {
                    // flag 语义（FlexibleTaskController.getAllFlexibleTasksByFlag）：
                    // 0 = 全表、1 = mini、2 = 全屏小窗。只关普通小窗必须取 2，取 0 会连迷你一起关。
                    flexibleTasksByFlag(controller, FLAG_FULL_WINDOW).takeIf { it.isNotEmpty() }
                        ?: return
                }
            var done = 0
            targets.forEach { target ->
                runCatching {
                    exitFlexibleTask.invokeUnwrapped(controller, target, true, 0, 0)
                    done++
                }
            }
            if (done > 0 && !multiSkipLogged) {
                multiSkipLogged = true
                onDiagnostic("OUTSIDE_CLOSE_ALL_DONE_n" + done)
            }
        }

        /** `getAllFlexibleTasksByFlag` 里「全屏小窗」对应的 flag（0=全表、1=mini、2=全屏）。 */
        private val FLAG_FULL_WINDOW = 2

        /** `notifyFlexibleTaskEvent` 的「收成迷你气泡」事件码（反编译 `case 2002`）。 */
        private val EVENT_TO_BUBBLE = 2002

        /** 这一次「关闭」是否有可关对象。 */
        private fun hasCloseTarget(controller: Any, includeMini: Boolean): Boolean =
            if (includeMini) {
                flexibleTaskCount(controller) > 0
            } else {
                flexibleTaskCountByFlag(controller, FLAG_FULL_WINDOW) > 0
            }

        /** 指定 flag 的柔性任务快照；反射失败返回空表（调用方据此判定「没有可关对象」）。 */
        private fun flexibleTasksByFlag(controller: Any, flag: Int): List<Any> =
            runCatching {
                val method =
                    controller.javaClass.getDeclaredMethod(
                        "getAllFlexibleTasksByFlag",
                        Int::class.javaPrimitiveType!!,
                        Boolean::class.javaPrimitiveType!!,
                    )
                method.isAccessible = true
                (method.invoke(controller, flag, true) as? Collection<*>)?.filterNotNull()?.toList()
                    .orEmpty()
            }.getOrDefault(emptyList())

        private fun beginOutsideTap(
            engine: OutsideTapGestureEngine,
            controller: Any,
            event: MotionEvent,
        ): OutsideTapHit? {
            if (
                isCanRespondEvent.invokeUnwrapped(controller) != true ||
                    event.pointerCount != 1 ||
                    event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER ||
                    !event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
            ) {
                engine.interrupt()
                return null
            }
            val task = getTopZoomTask.invokeUnwrapped(controller) ?: run {
                engine.interrupt()
                return null
            }
            if (!isOrdinaryZoom(controller, task) || !isOutsideEligibleRegion(controller, task, event)) {
                engine.interrupt()
                return null
            }
            // @author bomo 修「点击小窗外部偶尔关不掉」（用户 2026-09-22 反馈）：
            // 原先此处传 captured = isProtected(task)，把关闭能力绑死在「我们注入的
            // touchable region 仍生效」这个状态上。而该状态会被 clearProtection
            // （菜单展开、非普通小窗态、IME/排除区变化…）以及系统自身的 region 更新冲掉；
            // 一旦落到未保护态，用户的窗外点击就由原厂逻辑接管、我们的关闭判定不启用 ——
            // 表现正是「偶尔点外部无反应，只能走标题栏三个点 → 关闭」。
            // 坐标已由上面的 isOutsideEligibleRegion 把关（在窗外，且不在其他小窗 /
            // 状态栏 / 输入法 / 排除区内），事件能送到标题输入层本身就说明这次点击被标题层接管，
            // 因此不需要再依赖注入状态。引擎侧 captured 语义保留（单测覆盖），此处按「已接管」传。
            if (!isProtected(task)) {
                onDiagnostic("OUTSIDE_TAP_UNPROTECTED_REGION")
            }
            engine.begin(
                task = task,
                pointerId = event.getPointerId(0),
                x = event.rawX,
                y = event.rawY,
                eventTime = event.eventTime,
                captured = true,
            )
            return null
        }

        private fun updateOutsideTap(
            engine: OutsideTapGestureEngine,
            controller: Any,
            event: MotionEvent,
        ): OutsideTapHit? {
            val task = getTopZoomTask.invokeUnwrapped(controller) ?: run {
                engine.interrupt()
                return null
            }
            if (!isOrdinaryZoom(controller, task)) {
                engine.interrupt()
                return null
            }
            val pointerId = event.getPointerId(0)
            engine.move(
                task = task,
                pointerId = pointerId,
                pointerCount = event.pointerCount,
                x = event.getRawX(0),
                y = event.getRawY(0),
                touchSlop = viewConfiguration(controller).scaledTouchSlop.toFloat(),
            )
            return null
        }

        private fun finishOutsideTap(
            engine: OutsideTapGestureEngine,
            listener: Any,
            controller: Any,
            event: MotionEvent,
            settings: io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot,
            single: WindowGestureAction,
        ): OutsideTapHit? {
            if (event.pointerCount == 0) {
                engine.interrupt()
                return null
            }
            val task = getTopZoomTask.invokeUnwrapped(controller) ?: run {
                engine.interrupt()
                return null
            }
            if (!isOrdinaryZoom(controller, task)) {
                engine.interrupt()
                return null
            }
            val touch = viewConfiguration(controller)
            val pointerIndex = event.actionIndex
            val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong()
            val kind =
                engine.finish(
                    task = task,
                    pointerId = event.getPointerId(pointerIndex),
                    x = event.getRawX(pointerIndex),
                    y = event.getRawY(pointerIndex),
                    eventTime = event.eventTime,
                    longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong(),
                    touchSlop = touch.scaledTouchSlop.toFloat(),
                    doubleTapTimeout = doubleTapTimeout,
                    doubleTapSlop = touch.scaledDoubleTapSlop.toFloat(),
                )
            return when (kind) {
                TapKind.Double -> OutsideTapHit(TapKind.Double, task)
                TapKind.Single -> OutsideTapHit(TapKind.Single, task)
                // @author bomo 2026-12-19：长按只可能来自浮窗底部手势条（窗外引擎不判长按）。
                TapKind.Long -> OutsideTapHit(TapKind.Long, task)
                // 双击位有动作时单击被挂起：排一个双击超时的定时器，到点取走才算单击。
                TapKind.None -> {
                    if (single.needsOutsideRegion && engine.hasPendingSingle()) {
                        mainHandler.postDelayed(
                            Runnable {
                                synchronized(engines) { runDeferredSingle(listener, engine, settings) }
                            },
                            doubleTapTimeout,
                        )
                    }
                    null
                }
            }
        }

        private fun isOrdinaryZoom(controller: Any, task: Any): Boolean =
            isTaskInFlexibleState.invokeUnwrapped(controller, task, ORDINARY_ZOOM_STATE) == true

        private fun isOutsideEligibleRegion(controller: Any, task: Any, event: MotionEvent): Boolean {
            val pointX = event.rawX.toInt()
            val pointY = event.rawY.toInt()
            val context = contextField.get(controller) as? Context ?: return false
            if (pointY < statusBarHeight(context)) return false
            val displayContent = getDisplayContent.invokeUnwrapped(task) ?: return false
            if (isIgnoreExpandRegion.invokeUnwrapped(controller, displayContent) == true) return false
            if (hasMenuShowing.invokeUnwrapped(controller) == true) return false
            // 模块自己的角区浮层（扇形菜单）：环区之外的触摸会穿透下来，不能算「点窗外」。
            if (ModuleOverlayState.visible) return false
            if (isInsideVisibleIme(displayContent, pointX, pointY)) return false
            val excludedRegion =
                updateTapExcludeRegion.invokeUnwrapped(controller, displayContent, null) as? Region
            if (excludedRegion?.contains(pointX, pointY) == true) return false
            if (hasTouchableTask.invokeUnwrapped(controller, pointX, pointY) == true) return false
            val visibleBounds = getVisibleBounds.invokeUnwrapped(controller, task) as? Rect ?: return false
            return !visibleBounds.isEmpty && !visibleBounds.contains(pointX, pointY)
        }

        private fun isInsideVisibleIme(displayContent: Any, x: Int, y: Int): Boolean {
            val imeWindow = inputMethodWindowField.get(displayContent) ?: return false
            if (isWindowVisible.invokeUnwrapped(imeWindow) != true) return false
            val touchRegion = Region()
            getTouchableRegion.invokeUnwrapped(imeWindow, touchRegion)
            return touchRegion.contains(x, y)
        }

        private fun viewConfiguration(controller: Any): ViewConfiguration {
            val context = contextField.get(controller) as? Context
                ?: throw IllegalStateException("Flexible task context unavailable")
            return ViewConfiguration.get(context)
        }

        private fun statusBarHeight(context: Context): Int {
            val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
            return if (id != 0) context.resources.getDimensionPixelSize(id) else 0
        }
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val TOUCH_LISTENER_CLASS =
            "com.android.server.wm.FlexibleTaskController\$TouchListener"
        const val FLEXIBLE_TASK_CONTROLLER_CLASS = "com.android.server.wm.FlexibleTaskController"
        const val TASK_CLASS = "com.android.server.wm.Task"
        const val DISPLAY_CONTENT_CLASS = "com.android.server.wm.DisplayContent"
        const val WINDOW_STATE_CLASS = "com.android.server.wm.WindowState"
        const val FLEXIBLE_CAPTION_VIEW_CLASS = "com.android.server.wm.FlexibleCaptionView"
        const val ORDINARY_ZOOM_STATE = 1
        const val SCALE_TOLERANCE = 0.02f
        const val FAILURE_LOG_INTERVAL_MS = 10_000L

        /**
         * 底部白条带：横向取窗口宽度的这一比例（半宽），纵向按 dp 从窗口可见底边往上找。
         *
         * 真机实测（2026-12-19）：条并不在窗口下沿外侧，而是落在窗口内部、条心距底边约 15dp，
         * 所以上界要给到它上面，下界只留一点点余量。
         */
        const val HANDLE_BAND_WIDTH_RATIO = 0.20f
        const val HANDLE_BAND_UP_DP = 26f
        const val HANDLE_BAND_DOWN_DP = 8f
        const val MULTI_CLOSE_DELAY_MS = 450L

        /**
         * `switchStateAll(2, …)` 的生效校验延迟。
         *
         * 实测这条通道的完整时长：位移补间 600ms（29.920 → 30.579 onAnimationEnd），
         * 之后每扇 `task.resize` 提交到 30.83 才算完。留 200ms 余量取 1000ms。
         * 提前校验会把「正在动画」误判成「没动」，多补一遍逐扇收起，
         * 观感变成「滑过去落定后又整体刷新一次」。
         */
        const val SWITCH_ALL_VERIFY_DELAY_MS = 1000L

        /** 「小窗快捷回收 → 迷你浮窗」时给 MiniDockHook 的接管时间窗（覆盖逐扇 350ms 动画）。 */
        /** 收起时间窗：4 扇 mini 动画约 0.4s，900ms 足够，窗口越短越不容易误伤「恢复」路径。 */
        const val MINI_DOCK_WINDOW_MS = 900L

        /** 交给原厂 `switchStateAll` 的 reason（仅用于系统日志/DCS 归因，不参与判断）。 */
        const val SWITCH_ALL_REASON = "flymefreeform_collapse_all"

        /**
         * 收起幂等窗：450ms 调度 + 600ms 位移补间 + resize 收尾（实测到 830ms）+ 余量。
         * 取 900ms —— 双击两击上限 300ms，第二刀必然落在窗内；再长会误伤「连着两次有意收起」。
         */
        const val COLLAPSE_DEDUPE_WINDOW_MS = 900L
    }
}

private data class ProtectedTouchableRegion(
    val task: Any,
    val region: Region,
)

/**
 * @author bomo 一次抬手命中的手势位（2026-12-19 手势位模型）。
 *
 * 只承载「命中了哪个位置、对哪扇窗」，具体执行什么由调用方查配置决定 ——
 * 这样 `beforeOriginal` 不必知道动作细节，拦截点与原厂 `onPointerEvent` 的时序也不用改。
 */
private data class OutsideTapHit(
    val kind: TapKind,
    val task: Any,
)

/** 与 requiredField 相同的层次查找，但字段缺失时返回 null，便于兼容改名。 */
private fun Class<*>.optionalField(name: String): Field? =
    try {
        requiredField(name)
    } catch (_: NoSuchFieldException) {
        null
    }

/** 方法缺失时返回 null（用于兼容改名的可选反射点）。 */
private fun Class<*>.optionalMethod(name: String, parameterCount: Int): Method? =
    try {
        requiredMethod(name, parameterCount)
    } catch (_: NoSuchMethodException) {
        null
    }

private fun Class<*>.requiredField(name: String): Field {
    var current: Class<*>? = this
    while (current != null) {
        try {
            return current.getDeclaredField(name).apply { isAccessible = true }
        } catch (_: NoSuchFieldException) {
            current = current.superclass
        }
    }
    throw NoSuchFieldException(name)
}

private fun Class<*>.requiredMethod(name: String, parameterCount: Int): Method {
    var current: Class<*>? = this
    while (current != null) {
        current.declaredMethods.firstOrNull {
            it.name == name && it.parameterCount == parameterCount
        }?.let { return it.apply { isAccessible = true } }
        current = current.superclass
    }
    throw NoSuchMethodException("$name/$parameterCount")
}

private fun Class<*>.requiredMethod(name: String, parameterTypes: Array<Class<*>>): Method {
    var current: Class<*>? = this
    while (current != null) {
        try {
            return current.getDeclaredMethod(name, *parameterTypes).apply { isAccessible = true }
        } catch (_: NoSuchMethodException) {
            current = current.superclass
        }
    }
    throw NoSuchMethodException(name)
}

private fun Method.invokeUnwrapped(instance: Any?, vararg arguments: Any?): Any? =
    try {
        invoke(instance, *arguments)
    } catch (exception: InvocationTargetException) {
        throw exception.targetException
    }
