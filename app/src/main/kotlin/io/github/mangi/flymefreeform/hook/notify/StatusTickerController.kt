package io.github.mangi.flymefreeform.hook.notify

import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.hook.ProcessConfiguration

/**
 * @author bomo 状态栏滚动通知控制器（P3-C1，移植自 Free 的 StatusTickerController）。
 *
 * 职责只有三件：把通知整理成一行、找到状态栏容器、把视图挂上去并排队。
 * 显示细节全在 [StatusTickerOverlay]。
 *
 * 与 Free 的差异：不需要气泡白名单（滚动默认对所有应用生效），过滤靠用户自己的名单；
 * 息屏/锁屏直接不滚 —— 状态栏看不见，滚了只是白耗电。
 */
internal class StatusTickerController(
    private val context: Context,
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val payloads = NotifyPayloadFactory(context)
    private var overlay: StatusTickerOverlay? = null
    private var root: ViewGroup? = null
    private var tickingKey: String? = null
    private var pending: PendingTicker? = null
    private var scannerAttempts = 0
    private val scanAction = Runnable { scanRoots() }
    private val reportedCodes = HashSet<String>()

    fun install(classLoader: ClassLoader) {
        runCatching { installFragmentHooks(classLoader) }
            .onFailure { log("STATUS_TICKER_FRAGMENT_HOOK_FAILED", it) }
        runCatching { installViewHooks(classLoader) }
            .onFailure { log("STATUS_TICKER_VIEW_HOOK_FAILED", it) }
        runCatching { installWindowHooks(classLoader) }
            .onFailure { log("STATUS_TICKER_WINDOW_HOOK_FAILED", it) }
        if (configuration.snapshot.statusScrollActive) ensureScanner()
    }

    /** 配置变化：开 → 找宿主并同步位置/字号微调；关 → 立刻收回正在滚的那条。 */
    fun applySettings(settings: ModuleSettingsSnapshot) {
        if (!settings.statusScrollActive) {
            handler.removeCallbacks(scanAction)
            removeAll()
            return
        }
        runCatching {
                overlay?.applyTuning(
                    settings.statusScrollPosition,
                    settings.statusScrollFontDp,
                )
            }
            .onFailure { log("STATUS_TICKER_TUNING_FAILED", it) }
        if (root == null) ensureScanner()
    }

    /** 收到一条通知：过滤 → 拼文案 → 排队或直接上屏。 */
    fun onPosted(sbn: StatusBarNotification) {
        val settings = configuration.snapshot
        if (!settings.statusScrollActive) return
        val packageName = sbn.packageName ?: return
        if (isIgnoredPackage(packageName)) return
        if (!payloads.isEligible(sbn.notification)) return
        if (!isEnvironmentReady()) return
        // 过滤名单：主应用写包名、分身写 `包名#userId`；判定放在拼文案之前。
        val identity = notifyIdentityKey(packageName, sbn.userId)
        if (identity in settings.statusScrollExcluded) {
            logOnce("STATUS_TICKER_SKIP_EXCLUDED_" + identity, null)
            return
        }
        val text = payloads.build(sbn).line()
        if (text.isBlank()) return
        // 同一条通知的更新不打断；正在滚另一条时排队，让当前这一轮先走完。
        if (overlay?.isShowing() == true) {
            if (sbn.key != null && sbn.key == tickingKey) return
            pending =
                PendingTicker(sbn.key, text, settings.statusScrollRounds, settings.statusScrollSpeed)
            runnerLogOnce("STATUS_TICKER_QUEUED_" + text.take(6))
            runCatching { overlay?.finishCurrentRoundSoon() }
            return
        }
        val target = root
        if (target == null) {
            pending =
                PendingTicker(sbn.key, text, settings.statusScrollRounds, settings.statusScrollSpeed)
            ensureScanner()
            return
        }
        show(target, sbn.key, text, settings.statusScrollRounds, settings.statusScrollSpeed)
    }

    /** 用户已点开/划掉这条通知：立刻停掉对应的滚动（只认同一个 key）。 */
    fun stopFor(key: String?) {
        if (key == null) return
        if (key == tickingKey) {
            tickingKey = null
            pending = null
            runCatching { overlay?.removeImmediately() }
            return
        }
        if (pending?.key == key) pending = null
    }

    fun removeAll() {
        tickingKey = null
        pending = null
        runCatching { overlay?.removeImmediately() }
    }

    private fun show(host: ViewGroup, key: String?, text: String, rounds: Int, speed: Int) {
        val view =
            overlay
                ?: StatusTickerOverlay(context) { priority, code -> module.log(priority, TAG, code, null) }
                    .also { created ->
                        created.setFinishedAction { onFinished() }
                        overlay = created
                    }
        runCatching { view.attachTo(host) }
            .onFailure { log("STATUS_TICKER_ATTACH_FAILED", it) }
        val snapshot = configuration.snapshot
        runCatching {
                view.applyTuning(snapshot.statusScrollPosition, snapshot.statusScrollFontDp)
            }
            .onFailure { log("STATUS_TICKER_TUNING_FAILED", it) }
        runCatching { view.show(text, rounds, speed) }
            .onFailure { log("STATUS_TICKER_SHOW_FAILED", it) }
        tickingKey = key
    }

    private fun onFinished() {
        tickingKey = null
        val next = pending
        if (next == null) {
            runnerLogOnce("STATUS_TICKER_DONE")
            return
        }
        pending = null
        val host = root ?: return
        runnerLogOnce("STATUS_TICKER_NEXT_" + next.text.take(6))
        show(host, next.key, next.text, next.rounds, next.speed)
    }

    private fun runnerLogOnce(code: String) {
        logOnce(code, null)
    }

    private fun ensureScanner() {
        if (root != null) return
        scannerAttempts = 0
        handler.removeCallbacks(scanAction)
        handler.post(scanAction)
    }

    // ---- 状态栏容器定位 -------------------------------------------------------

    private fun attach(view: View?) {
        if (view == null) return
        val host = runCatching { resolveHost(view) }.getOrNull() ?: return
        if (root !== host) {
            logOnce(
                "STATUS_TICKER_HOST_" + host.javaClass.simpleName + "_w" + host.measuredWidth,
                null,
            )
        }
        root = host
        val pendingNow = pending
        if (pendingNow != null) {
            pending = null
            show(host, pendingNow.key, pendingNow.text, pendingNow.rounds, pendingNow.speed)
        } else {
            runCatching { overlay?.attachTo(host) }
        }
    }

    /**
     * 把任意 `onViewCreated` / `onAttachedToWindow` 传进来的视图换成「真正装状态栏内容的那一层」。
     *
     * 必须严格校验：这两个钩子会给导航栏、通知栏面板、灵动胶囊等一堆窗口都回调，
     * 只要有一个被当成宿主，滚动条就会挂到几百像素宽的容器上（实测出现过可视宽 553px），
     * 文本宽度与右界全算错。认不出状态栏就返回 null，等下一次回调。
     */
    private fun resolveHost(view: View): ViewGroup? {
        val candidate = (view as? ViewGroup) ?: return null
        val screenWidth = context.resources.displayMetrics.widthPixels
        val startId = systemUiResourceId("status_bar_start_side_content")
        val contentId = systemUiResourceId("status_bar_contents")
        val start = startId.takeIf { it != 0 }?.let { candidate.findViewById<View>(it) }
        val content = contentId.takeIf { it != 0 }?.let { candidate.findViewById<View>(it) }
        // 只有「横跨整行」的容器才适合当宿主：start_side 那层只包着时钟，
        // 挂在它上面可视宽度只剩五六百像素，文本宽度与右界会全算错。
        // 优先整行容器 status_bar_contents，它天然包含时钟，隐藏时钟与图标照旧生效。
        val fullWidth = (screenWidth * 0.8f).toInt()
        (content as? ViewGroup)?.takeIf { it.measuredWidth >= fullWidth }?.let { return it }
        (start as? ViewGroup)?.takeIf { it.measuredWidth >= fullWidth }?.let { return it }
        // ROM 改名时按时钟视图反查父容器；连时钟都没有就不是状态栏。
        val clock = findClockView(candidate) ?: return null
        return (clock.parent as? ViewGroup)?.takeIf { it.measuredWidth >= fullWidth }
    }

    private fun findClockView(view: View): View? {
        runCatching {
            if (view.javaClass.simpleName == "ClockView") return view
        }
        if (view is TextView) {
            if (view.tag == "clock") return view
            val id = view.id
            if (id != View.NO_ID) {
                runCatching {
                    if (context.resources.getResourceEntryName(id) == "clock") return view
                }
            }
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findClockView(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun scanRoots() {
        if (root != null) return
        runCatching {
            val global = Class.forName("android.view.WindowManagerGlobal")
            val instance = global.getMethod("getInstance").invoke(null) ?: return
            val views = global.getMethod("getWindowViews").invoke(instance)
            val list = views as? List<*> ?: return
            for (item in list) {
                val windowRoot = item as? View ?: continue
                attach(findStatusBarContents(windowRoot) ?: windowRoot)
            }
        }.onFailure { log("STATUS_TICKER_SCAN_FAILED", it) }
        if (root == null && scannerAttempts < MAX_SCAN_ATTEMPTS) {
            scannerAttempts++
            handler.postDelayed(scanAction, SCAN_INTERVAL_MS)
        }
    }

    private fun findStatusBarContents(view: View): View? {
        val id = systemUiResourceId("status_bar_contents")
        if (id != 0) {
            runCatching { view.findViewById<View>(id) }.getOrNull()?.let { return it }
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findStatusBarContents(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun systemUiResourceId(name: String): Int =
        runCatching {
            context.resources.getIdentifier(name, "id", "com.android.systemui")
        }.getOrDefault(0)

    private fun dp(value: Float): Int = Math.round(value * context.resources.displayMetrics.density)

    /** 息屏、锁屏、模块总闸关闭时不滚 —— 状态栏根本看不见。 */
    private fun isEnvironmentReady(): Boolean {
        if (!configuration.snapshot.enabled) return false
        val power = runCatching { context.getSystemService(PowerManager::class.java) }.getOrNull()
        if (power != null && !power.isInteractive) return false
        val keyguard =
            runCatching { context.getSystemService(KeyguardManager::class.java) }.getOrNull()
        return keyguard == null || !keyguard.isKeyguardLocked
    }

    private fun isIgnoredPackage(packageName: String): Boolean =
        packageName == "android" ||
            packageName == "com.android.systemui" ||
            packageName == "com.oplus.systemui" ||
            packageName == context.packageName

    // ---- 钩子 -----------------------------------------------------------------

    private fun installFragmentHooks(classLoader: ClassLoader) {
        var hooked = false
        for (name in FRAGMENT_CLASSES) {
            val cls = runCatching { Class.forName(name, false, classLoader) }.getOrNull() ?: continue
            for (method in cls.declaredMethods) {
                val types = method.parameterTypes
                if (method.name != "onViewCreated" || types.isEmpty() ||
                    !View::class.java.isAssignableFrom(types[0])
                ) {
                    continue
                }
                method.isAccessible = true
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("flymefreeform.ticker.fragment." + name)
                    .intercept { chain ->
                        val result = chain.proceed()
                        (chain.args?.firstOrNull() as? View)?.let { view ->
                            handler.post { attach(view) }
                        }
                        result
                    }
                hooked = true
                break
            }
            if (hooked) break
        }
        // ColorOS 有些版本只走 onCreateView，没有 onViewCreated 回调。
        for (name in FRAGMENT_CLASSES) {
            val cls = runCatching { Class.forName(name, false, classLoader) }.getOrNull() ?: continue
            val method =
                cls.declaredMethods.firstOrNull {
                    it.name == "onCreateView" && View::class.java.isAssignableFrom(it.returnType)
                } ?: continue
            method.isAccessible = true
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.ticker.createview." + name)
                .intercept { chain ->
                    val result = chain.proceed()
                    (result as? View)?.let { view -> handler.post { attach(view) } }
                    result
                }
            break
        }
        module.log(Log.INFO, TAG, "STATUS_TICKER_FRAGMENT_n" + if (hooked) 1 else 0, null)
    }

    private fun installViewHooks(classLoader: ClassLoader) {
        var count = 0
        for (name in STATUS_BAR_VIEW_CLASSES) {
            val cls = runCatching { Class.forName(name, false, classLoader) }.getOrNull() ?: continue
            val method = runCatching { cls.getDeclaredMethod("onFinishInflate") }.getOrNull() ?: continue
            method.isAccessible = true
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.ticker.inflate." + name)
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? View)?.let { view -> handler.post { attach(view) } }
                    result
                }
            count++
        }
        module.log(Log.INFO, TAG, "STATUS_TICKER_INFLATE_n" + count, null)
    }

    private fun installWindowHooks(classLoader: ClassLoader) {
        var count = 0
        for (name in WINDOW_CLASSES) {
            val cls = runCatching { Class.forName(name, false, classLoader) }.getOrNull() ?: continue
            val method =
                cls.declaredMethods.firstOrNull {
                    it.name == "onAttachedToWindow" && it.parameterCount == 0
                } ?: continue
            method.isAccessible = true
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.ticker.window." + name)
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.thisObject as? View)?.let { view -> handler.post { attach(view) } }
                    result
                }
            count++
        }
        module.log(Log.INFO, TAG, "STATUS_TICKER_WINDOW_n" + count, null)
    }

    private fun log(code: String, throwable: Throwable?) {
        module.log(Log.WARN, TAG, code, throwable)
    }

    private fun logOnce(code: String, throwable: Throwable?) {
        if (reportedCodes.add(code)) module.log(Log.INFO, TAG, code, throwable)
    }

    private data class PendingTicker(
        val key: String?,
        val text: String,
        val rounds: Int,
        val speed: Int,
    )

    private companion object {
        const val TAG = "FlymeFreeform"
        const val SCAN_INTERVAL_MS = 500L
        const val MAX_SCAN_ATTEMPTS = 60

        val FRAGMENT_CLASSES =
            listOf(
                "com.android.systemui.statusbar.phone.fragment.CollapsedStatusBarFragment",
                "com.oplus.systemui.statusbar.phone.fragment.CollapsedStatusBarFragment",
                "com.oplus.systemui.statusbar.phone.fragment.CollapsedStatusBarFragmentEx",
                "com.oplus.systemui.statusbar.phone.fragment.CollapsedStatusBarFragmentExImpl",
            )

        val STATUS_BAR_VIEW_CLASSES =
            listOf(
                "com.android.systemui.statusbar.phone.PhoneStatusBarView",
                "com.oplus.systemui.statusbar.phone.PhoneStatusBarView",
                "com.oplus.systemui.statusbar.phone.OplusPhoneStatusBarView",
                "com.oplus.systemui.statusbar.phone.OplusPhoneStatusBarViewExImpl",
            )

        val WINDOW_CLASSES =
            listOf(
                "com.android.systemui.statusbar.window.StatusBarWindowView",
                "com.oplus.systemui.statusbar.window.StatusBarWindowView",
                "com.oplus.systemui.statusbar.phone.OplusStatusBarWindowView",
            )
    }
}
