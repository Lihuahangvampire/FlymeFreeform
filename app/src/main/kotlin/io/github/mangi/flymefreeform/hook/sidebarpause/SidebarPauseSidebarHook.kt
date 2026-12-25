package io.github.mangi.flymefreeform.hook.sidebarpause

import android.content.Context
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowManager
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.sidebarPauseActive
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

/**
 * SidebarPause 的智能侧边栏进程侧：只负责隐藏原生全局浮标。
 *
 * 侧边栏面板的呼出/收起完全交给 SmartSidebar 原生 `PanelMainView` 动画：
 * 不再拦截 `PanelMainView.showOrDismissPanelByScale` / `changeState` 做二次淡出或隐藏，
 * 否则会在原生收起动画尚未结束时把面板直接设为 INVISIBLE，出现白屏后硬消失。
 * 原生 `refreshShowState()` 在面板回到 `FLOAT_BAR_SHOWING` 后会自行延迟淡出并隐藏。
 *
 * 兼容旧版命名（updateFloatBarVisibility / PanelMainView）与 ColorOS 16.15.2 / 17.13
 * 的 R8 混淆签名。
 */
internal class SidebarPauseSidebarHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private val hiddenFloatBars: MutableSet<View> =
        Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))
    private val mainHandler = Handler(Looper.getMainLooper())

    fun install(
        loader: ClassLoader,
        includeFloatBar: Boolean = true,
    ) {
        val handles = mutableListOf<XposedInterface.HookHandle>()
        try {
            if (includeFloatBar) installFloatBar(loader, handles)
            installSlideOutBlock(loader, handles)
            if (includeFloatBar) {
                // 浮标窗口可能在 Hook 安装前就已创建，配置变化时也要把当前视图一并同步。
                configuration.observe { scheduleEnforceFloatBar(loader, 0L) }
                scheduleEnforceFloatBar(loader, 300L)
                scheduleEnforceFloatBar(loader, 1200L)
            }
            log(
                Log.INFO,
                "SIDEBAR_PAUSE_SIDEBAR_INSTALLED hooks=${handles.size} float=$includeFloatBar",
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

    // ------------------------------ 手势滑出阻塞 ------------------------------

    /**
     * 原生 `toShowSideBar` 展示侧边栏时会调 `GestureSlideOutBlockManager.registerInputEvent()`，
     * 等手指抬起（输入回调收到 ACTION_UP）后把 `mBlockEnable` 置回 false；但本模块是在
     * 边缘手势 ACTION_UP 之后才调 `startSideBarUI`，SmartSidebar 永远收不到这次抬手，
     * `mBlockEnable` 残留 true，导致 `PanelMainView` 收起动画结束时 `changeState(FLOAT_BAR_SHOWING)`
     * 被跳过，面板停在缩放后的 sourceRect 小药丸不消失。
     *
     * 这里在 SidebarPause 启用时跳过 registerInputEvent，使收起动画结束直接走原生
     * `changeState(FLOAT_BAR_SHOWING)` → `refreshShowState()` → 原生淡出/隐藏链路。
     */
    private fun installSlideOutBlock(loader: ClassLoader, handles: MutableList<XposedInterface.HookHandle>) {
        val manager = runCatching {
            loader.loadClass("com.oplus.smartsidebar.panelview.edgepanel.custom.GestureSlideOutBlockManager")
        }.getOrNull() ?: return
        val register = runCatching { manager.getDeclaredMethod("registerInputEvent") }.getOrNull() ?: return
        addHook(handles, register, "slideout.register") { chain ->
            if (configuration.snapshot.sidebarPauseActive) null else chain.proceed()
        }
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
    }
}