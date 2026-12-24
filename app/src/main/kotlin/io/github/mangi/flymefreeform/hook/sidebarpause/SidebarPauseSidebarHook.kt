package io.github.mangi.flymefreeform.hook.sidebarpause

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.sidebarPauseActive
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/**
 * SidebarPause 的智能侧边栏进程侧：隐藏原生全局浮标、清理面板收起后的残留矩形。
 *
 * 兼容旧版命名（updateFloatBarVisibility / closeUserPanel / showOrDismissPanelByScale）
 * 与 ColorOS 16.15.2 / 17.13 的 R8 混淆签名（FloatBarMainView.R、PanelMainView.T / i0）。
 */
internal class SidebarPauseSidebarHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private var fadingPanel: View? = null
    private var closedFade: ValueAnimator? = null
    private var panelHiddenByUs = false
    private val hiddenFloatBars: MutableSet<View> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    private val mainHandler = Handler(Looper.getMainLooper())

    fun install(
        loader: ClassLoader,
        includeFloatBar: Boolean = true,
        includePanel: Boolean = true,
    ) {
        val handles = mutableListOf<XposedInterface.HookHandle>()
        try {
            if (includeFloatBar) installFloatBar(loader, handles)
            if (includePanel) installPanel(loader, handles)
            if (includeFloatBar) {
                // 浮标窗口可能在 Hook 安装前就已创建，配置变化时也要把当前视图一并同步。
                configuration.observe { scheduleEnforceFloatBar(loader, 0L) }
                scheduleEnforceFloatBar(loader, 300L)
                scheduleEnforceFloatBar(loader, 1200L)
            }
            log(
                Log.INFO,
                "SIDEBAR_PAUSE_SIDEBAR_INSTALLED hooks=${handles.size} float=$includeFloatBar panel=$includePanel",
                null,
            )
        } catch (t: Throwable) {
            handles.forEach { runCatching { it.unhook() } }
            log(Log.WARN, "SIDEBAR_PAUSE_SIDEBAR_INSTALL_FAILED", t)
        }
    }

    private fun scheduleEnforceFloatBar(loader: ClassLoader, delayMs: Long) {
        mainHandler.postDelayed({ runCatching { enforceExistingFloatBar(loader) } }, delayMs)
    }

    private fun hideBar(): Boolean {
        val snapshot = configuration.snapshot
        return snapshot.sidebarPauseActive && snapshot.sidebarPause.hideBar
    }

    private fun windowParamsMap(loader: ClassLoader): Map<*, *>? =
        runCatching {
            val util = loader.loadClass("com.oplus.smartsidebar.utils.WindowUtil")
            val field = util.getDeclaredField("d").apply { isAccessible = true }
            field.get(null) as? Map<*, *>
        }.getOrNull()

    private fun enforceExistingFloatBar(loader: ClassLoader) {
        val map = windowParamsMap(loader) ?: return
        val entries = runCatching { map.entries.toList() }.getOrNull() ?: return
        val hide = hideBar()
        for ((key, value) in entries) {
            val view = key as? View ?: continue
            val params = value as? WindowManager.LayoutParams
            if (!isFloatBar(view, params)) continue
            if (hide) hideFloatBarView(view, params, loader) else restoreFloatBarView(view, params)
        }
        if (!hide) restoreHiddenFloatBarsWithoutMap()
    }

    private fun restoreHiddenFloatBarsWithoutMap() {
        val pending = synchronized(hiddenFloatBars) { hiddenFloatBars.toList() }
        pending.forEach { view ->
            val params = view.layoutParams as? WindowManager.LayoutParams
            restoreFloatBarView(view, params)
        }
    }

    private fun hideFloatBarView(view: View, params: WindowManager.LayoutParams?, loader: ClassLoader? = null) {
        runCatching {
            hiddenFloatBars.add(view)
            view.visibility = View.INVISIBLE
            view.alpha = 0f
            val child = runCatching { OemReflect.callNoArg(view, "getMFloatBar") }.getOrNull() as? View
            child?.let {
                it.alpha = 0f
            }
            val actual =
                params ?: view.layoutParams as? WindowManager.LayoutParams
                    ?: loader?.let { windowParamsFromMap(it, view) }
            if (actual != null) {
                mute(actual)
                if (view.isAttachedToWindow) {
                    val wm = view.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                    wm?.updateViewLayout(view, actual)
                }
            }
        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_HIDE_BAR_FAILED", it) }
    }

    private fun restoreFloatBarView(view: View, params: WindowManager.LayoutParams?) {
        if (!hiddenFloatBars.remove(view)) return
        runCatching {
            view.visibility = View.VISIBLE
            view.alpha = 1f
            val child = runCatching { OemReflect.callNoArg(view, "getMFloatBar") }.getOrNull() as? View
            child?.let {
                it.alpha = 1f
            }
            val actual = params ?: view.layoutParams as? WindowManager.LayoutParams
            if (actual != null) {
                actual.alpha = 1f
                actual.flags = actual.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                if (view.isAttachedToWindow) {
                    val wm = view.context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                    wm?.updateViewLayout(view, actual)
                }
            }
        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_RESTORE_BAR_FAILED", it) }
    }

    // ------------------------------ 浮标隐藏 ------------------------------

    private fun installFloatBar(loader: ClassLoader, handles: MutableList<XposedInterface.HookHandle>) {
        val main = runCatching {
            loader.loadClass("com.oplus.smartsidebar.permanent.floatbar.FloatBarMainView")
        }.getOrNull()
        if (main != null) {
            main.declaredMethods
                .filter { m ->
                    (m.name == "updateFloatBarVisibility" && m.parameterCount == 4 &&
                        m.parameterTypes[0] == Boolean::class.javaPrimitiveType) ||
                        (m.name == "R" && m.parameterCount == 4 &&
                            m.parameterTypes[0] == Int::class.javaPrimitiveType &&
                            m.parameterTypes[1] == Boolean::class.javaPrimitiveType)
                }
                .forEach { method ->
                    addHook(handles, method, "floatbar.vis.${method.name}") { chain ->
                        if (!hideBar()) return@addHook chain.proceed()
                        val args = Array(4) { chain.getArg(it) }
                        args[if (method.name == "R") 1 else 0] = false
                        val result = chain.proceed(args)
                        scheduleEnforceFloatBar(loader, 0L)
                        result
                    }
                }
            main.declaredMethods
                .filter {
                    it.name == "updateFloatBarAlpha" && it.parameterCount == 1 &&
                        it.parameterTypes[0] == Float::class.javaPrimitiveType
                }
                .forEach { method ->
                    addHook(handles, method, "floatbar.alpha") { chain ->
                        if (hideBar()) chain.proceed(arrayOf<Any?>(0f)) else chain.proceed()
                    }
                }
        } else {
            log(Log.WARN, "SIDEBAR_PAUSE_FLOATBAR_MAIN_UNAVAILABLE", null)
        }

        val bar = runCatching {
            loader.loadClass("com.oplus.smartsidebar.permanent.floatbar.FloatBarView")
        }.getOrNull()
        if (bar != null) {
            runCatching { bar.getDeclaredMethod("onDraw", Canvas::class.java) }.getOrNull()?.let { method ->
                addHook(handles, method, "floatbar.draw") { chain ->
                    if (hideBar()) null else chain.proceed()
                }
            }
            bar.declaredMethods
                .filter {
                    it.name == "updateFloatBarAlpha" && it.parameterCount == 2 &&
                        it.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                        it.parameterTypes[1] == Float::class.javaPrimitiveType
                }
                .forEach { method ->
                    addHook(handles, method, "floatbar.alpha2") { chain ->
                        if (hideBar()) chain.proceed(arrayOf<Any?>(true, 0f)) else chain.proceed()
                    }
                }
        }

        val companion = runCatching {
            loader.loadClass("com.oplus.smartsidebar.utils.WindowUtil\$Companion")
        }.getOrNull()
        if (companion != null) installWindowUtil(loader, companion, handles)
    }

    private fun installWindowUtil(
        loader: ClassLoader,
        companion: Class<*>,
        handles: MutableList<XposedInterface.HookHandle>,
    ) {
        companion.declaredMethods
            .filter { m ->
                m.name == "a" && m.parameterCount >= 4 &&
                    m.parameterTypes[0] == View::class.java &&
                    m.parameterTypes[1] == Int::class.javaPrimitiveType &&
                    m.parameterTypes[2] == Int::class.javaPrimitiveType &&
                    m.parameterTypes[3] == WindowManager.LayoutParams::class.java
            }
            .forEach { method ->
                addHook(handles, method, "window.add.${method.parameterCount}") { chain ->
                    val view = chain.getArg(0) as? View
                    val params = chain.getArg(3) as? WindowManager.LayoutParams
                    if (!hideBar() || view == null || !isFloatBar(view, params)) return@addHook chain.proceed()
                    if (params != null) {
                        mute(params)
                        val result = chain.proceed()
                        hideFloatBarView(view, params, loader)
                        return@addHook result
                    }
                    val result = chain.proceed()
                    val applied =
                        view.layoutParams as? WindowManager.LayoutParams
                            ?: windowParamsFromMap(loader, view)
                    hideFloatBarView(view, applied, loader)
                    result
                }
            }
        companion.declaredMethods
            .filter {
                it.name == "g" && it.parameterCount == 6 &&
                    it.parameterTypes[3] == Boolean::class.javaPrimitiveType &&
                    it.parameterTypes[4] == Boolean::class.javaPrimitiveType
            }
            .forEach { method ->
                addHook(handles, method, "window.g") { chain ->
                    val view = chain.getArg(0) as? View
                    if (view == null || !hideBar() || !isFloatBar(view, null)) return@addHook chain.proceed()
                    var mask = (chain.getArg(5) as? Int) ?: 0
                    mask = mask and 8.inv() and 16.inv()
                    chain.proceed(arrayOf<Any?>(chain.getArg(0), chain.getArg(1), chain.getArg(2), false, false, mask))
                }
            }
        companion.declaredMethods
            .filter {
                it.name == "h" && it.parameterCount == 6 &&
                    it.parameterTypes[0] == View::class.java &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }
            .forEach { method ->
                addHook(handles, method, "window.h") { chain ->
                    val view = chain.getArg(0) as? View
                    if (view == null || !hideBar() || !isFloatBar(view, null)) return@addHook chain.proceed()
                    var mask = (chain.getArg(5) as? Int) ?: 0
                    mask = mask and 32.inv() and 64.inv()
                    chain.proceed(arrayOf<Any?>(view, false, chain.getArg(2), chain.getArg(3), chain.getArg(4), mask))
                }
            }
    }

    private fun mute(params: WindowManager.LayoutParams) {
        params.alpha = 0f
        params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    }

    private fun isFloatBar(view: View, params: WindowManager.LayoutParams?): Boolean {
        if (view.javaClass.name.contains("FloatBar")) return true
        val title = params?.title?.toString() ?: return false
        return title.contains("FLOAT_BAR", ignoreCase = true)
    }

    private fun windowParamsFromMap(loader: ClassLoader, view: View): WindowManager.LayoutParams? =
        runCatching { windowParamsMap(loader)?.get(view) as? WindowManager.LayoutParams }.getOrNull()

    // ------------------------------ 面板收起清理 ------------------------------

    private fun installPanel(loader: ClassLoader, handles: MutableList<XposedInterface.HookHandle>) {
        val panel = runCatching {
            loader.loadClass("com.oplus.smartsidebar.panelview.edgepanel.PanelMainView")
        }.getOrNull()
        if (panel == null) {
            log(Log.WARN, "SIDEBAR_PAUSE_PANEL_UNAVAILABLE", null)
            return
        }
        val stateClass =
            runCatching { loader.loadClass("${panel.name}\$State") }.getOrNull()
        if (stateClass != null) {
            val changeState =
                runCatching { panel.getDeclaredMethod("changeState", stateClass) }.getOrNull()
                    ?: panel.declaredMethods.firstOrNull { method ->
                        !Modifier.isStatic(method.modifiers) &&
                            method.returnType == Void.TYPE &&
                            method.parameterCount == 1 &&
                            method.parameterTypes[0] == stateClass &&
                            !method.isSynthetic &&
                            !method.name.contains("$")
                    }
            if (changeState != null) {
                addHook(handles, changeState, "panel.state") { chain ->
                    val result = chain.proceed()
                    runCatching { onPanelState(chain.thisObject as? View, enumName(chain.getArg(0))) }
                    result
                }
            }
        }

        panel.declaredMethods
            .filter {
                !Modifier.isStatic(it.modifiers) && it.name == "closeUserPanel" &&
                    it.parameterCount == 2 &&
                    it.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }
            .forEach { method ->
                addHook(handles, method, "panel.close") { chain ->
                    val result = chain.proceed()
                    if (result == true) {
                        runCatching {
                            (chain.thisObject as? View)?.let { startHideWatch(it, "close-user-panel") }
                        }
                    }
                    result
                }
            }

        // 16.15.2 / 17.13：closeUserPanel 被静态化为 T(PanelMainView, boolean, int)
        panel.declaredMethods
            .filter {
                Modifier.isStatic(it.modifiers) && it.name == "T" && it.returnType == Boolean::class.javaPrimitiveType &&
                    it.parameterCount == 3 && it.parameterTypes[0] == panel &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }
            .forEach { method ->
                addHook(handles, method, "panel.close_new") { chain ->
                    val result = chain.proceed()
                    if (result == true) {
                        runCatching {
                            (chain.getArg(0) as? View)?.let { startHideWatch(it, "close-user-panel") }
                        }
                    }
                    result
                }
            }

        // 旧版实例方法 showOrDismissPanelByScale(boolean, ...) 5 参数
        panel.declaredMethods
            .filter {
                !Modifier.isStatic(it.modifiers) && it.name == "showOrDismissPanelByScale" &&
                    it.parameterCount == 5 &&
                    it.parameterTypes[0] == Boolean::class.javaPrimitiveType
            }
            .forEach { method ->
                addHook(handles, method, "panel.dismiss_old") { chain ->
                    val result = chain.proceed()
                    if (chain.getArg(0) == false) {
                        runCatching {
                            (chain.thisObject as? View)?.let {
                                fadeOutClosedPanel(it, "dismiss", stateName(it))
                            }
                        }
                    }
                    result
                }
            }
        // 16.15.2 / 17.13：showOrDismissPanelByScale 静态化为 i0(PanelMainView, boolean, ...)
        panel.declaredMethods
            .filter {
                Modifier.isStatic(it.modifiers) && it.name == "i0" &&
                    it.parameterCount == 6 && it.parameterTypes[0] == panel &&
                    it.parameterTypes[1] == Boolean::class.javaPrimitiveType
            }
            .forEach { method ->
                addHook(handles, method, "panel.dismiss_new") { chain ->
                    val result = chain.proceed()
                    if (chain.getArg(1) == false) {
                        runCatching {
                            (chain.getArg(0) as? View)?.let {
                                fadeOutClosedPanel(it, "dismiss", stateName(it))
                            }
                        }
                    }
                    result
                }
            }
        // 旧版不可见延迟任务；新版被 R8 编译成独立 Runnable（靠 changeState 看护已覆盖）
        panel.declaredMethods
            .filter { it.name == "panelInvisibleDelayTask\$lambda\$3" }
            .forEach { method ->
                addHook(handles, method, "panel.invisible_task") { chain ->
                    runCatching {
                        val view =
                            (if (Modifier.isStatic(method.modifiers)) chain.getArg(0) else chain.thisObject) as? View
                        view?.let { startHideWatch(it, "invisible-task") }
                    }
                    chain.proceed()
                }
            }
    }

    private fun onPanelState(view: View?, name: String) {
        if (view == null) return
        if (name.endsWith("FLOAT_BAR_SHOWING")) {
            if (hideBar()) startHideWatch(view, "float-bar-state")
        } else {
            restorePanel(view, name)
        }
    }

    private fun stateName(panel: Any?): String = enumName(panel?.let { readPanelState(it) })

    private fun enumName(state: Any?): String =
        when (state) {
            is Enum<*> -> state.name
            else -> state?.toString() ?: "UNKNOWN"
        }

    private fun readPanelState(panel: Any): Any? =
        OemReflect.callNoArg(panel, "getMState")
            ?: OemReflect.readField(panel, "mState")
            ?: OemReflect.readField(panel, "e")

    private fun startHideWatch(view: View, why: String) {
        if (!hideBar()) return
        val start = android.os.SystemClock.uptimeMillis()
        val tick = object : Runnable {
            override fun run() {
                runCatching {
                    if (!hideBar()) return
                    val state = stateName(view)
                    if (!state.endsWith("FLOAT_BAR_SHOWING")) {
                        if (android.os.SystemClock.uptimeMillis() - start < 2200L) {
                            view.postDelayed(this, 120L)
                        }
                        return
                    }
                    hideClosedPanel(view, "$why/$state")
                    if (android.os.SystemClock.uptimeMillis() - start < 2200L) {
                        view.postDelayed(this, 120L)
                    }
                }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_HIDE_WATCH_FAILED", it) }
            }
        }
        view.postDelayed(tick, 450L)
    }

    private fun hideClosedPanel(view: View, why: String) {
        if (!hideBar() || fadingPanel === view || panelHiddenByUs) return
        if (view.visibility == View.INVISIBLE && view.alpha == 0f) return
        fadeOutClosedPanel(view, why, stateName(view))
    }

    private fun fadeOutClosedPanel(view: View, why: String, state: String) {
        if (!hideBar() || fadingPanel === view) return
        val animator = ValueAnimator.ofFloat(view.alpha, 0f)
        animator.duration = FADE_OUT_MS
        animator.interpolator = AccelerateDecelerateInterpolator()
        animator.addUpdateListener { animation ->
            runCatching { view.alpha = (animation.animatedValue as? Float) ?: 0f }
        }
        animator.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (closedFade !== animation) return
                    fadingPanel = null
                    closedFade = null
                    runCatching {
                        view.visibility = View.INVISIBLE
                        view.alpha = 0f
                    }
                }
            },
        )
        fadingPanel = view
        closedFade = animator
        panelHiddenByUs = true
        animator.start()
        log(Log.INFO, "SIDEBAR_PAUSE_PANEL_FADE state=$state why=$why", null)
    }

    private fun restorePanel(view: View, state: String) {
        if (!panelHiddenByUs) return
        runCatching {
            val fade = closedFade
            if (fade != null) {
                closedFade = null
                fadingPanel = null
                fade.cancel()
            }
            if (view.visibility != View.VISIBLE || view.alpha < 1f) {
                view.visibility = View.VISIBLE
                view.alpha = 1f
                log(Log.INFO, "SIDEBAR_PAUSE_PANEL_RESTORED state=$state", null)
            }
            panelHiddenByUs = false
        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_RESTORE_FAILED", it) }
    }

    private fun addHook(
        handles: MutableList<XposedInterface.HookHandle>,
        method: Method,
        suffix: String,
        block: (io.github.libxposed.api.XposedInterface.Chain) -> Any?,
    ) {
        runCatching {
            method.isAccessible = true
            val handle =
                module.hook(method)
                    .setId("flymefreeform.sidebarpause.$suffix")
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept { chain -> block(chain) }
            handles += handle
        }.onFailure { log(Log.WARN, "SIDEBAR_PAUSE_HOOK_FAILED $suffix", it) }
    }

    private fun log(priority: Int, code: String, throwable: Throwable?) =
        module.log(priority, TAG, code, throwable)

    private companion object {
        const val TAG = "SidebarPause"
        const val FADE_OUT_MS = 300L
    }
}