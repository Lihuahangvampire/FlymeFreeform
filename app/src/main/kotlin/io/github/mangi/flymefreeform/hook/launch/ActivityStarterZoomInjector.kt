package io.github.mangi.flymefreeform.hook.launch

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @author bomo 轻量打开（P3-A3）：把「通知点击 / 控制中心磁贴 / 应用间跳转」这三类启动
 * 补上小窗参数，让它们直接开成小窗而不是全屏。移植自 Free 的
 * `ActivityStarterZoomInjector`，只保留「补参数」这一条 lane。
 *
 * ## 为什么在 ActivityStarter 上做
 *
 * 这三类启动都不经过我们自己的窗口创建链路（发起方是 SystemUI 或别的应用），
 * 只能在系统真正派发之前把 ActivityOptions 换成小窗参数。系统随后会照常走它自己的
 * 窗口创建与超限裁决 —— 我们只改「形态」，不代劳创建，所以出问题也只是退回全屏。
 *
 * ## 没移植的部分（有意）
 *
 * - **抢占已有窗口**（把已打开的应用提到小窗）：那需要读窗口栈、判断实例与用户、
 *   还要处理气泡时间戳，属于另一条链路，风险与收益不成比例；
 * - **气泡启动的旧窗退迷你**：依赖 Free 的气泡模块与本模块共享时间戳；
 * - **场景排除 / 禁用浮窗名单**：留给 A3-b 的设置项，本批先只做三个总开关。
 *
 * ## 三条硬参数
 *
 * 见 [ZoomLaunchSpec]：少一项系统就退回全屏。因此这里只做两件事 ——
 * 判定是否命中场景、把参数写进 options；写入失败就原样放行。
 */
internal class ActivityStarterZoomInjector(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {
    private val installedHooks = java.util.concurrent.atomic.AtomicInteger(0)
    private val reportedReasons = java.util.concurrent.ConcurrentHashMap<String, AtomicBoolean>()

    /** ColorOS 17 的正规小窗通道；拿不到窗口服务时退回「只改 options」的老办法。 */
    private val zoomStarter = ZoomWindowStarter(module)

    /** 入口诊断日志的次数预算，见 [inject]。 */
    private val debugBudget = java.util.concurrent.atomic.AtomicInteger(5)

    /** 临时诊断（cp=android 的字段/键名）次数预算。 */
    private val debugDumps = java.util.concurrent.atomic.AtomicInteger(0)

    private val systemUiUid: Int by lazy {
        runCatching {
            systemContext()?.packageManager?.getApplicationInfo(SYSTEM_UI_PACKAGE, 0)?.uid ?: 0
        }.getOrDefault(0)
    }

    fun install(classLoader: ClassLoader) {
        val starter =
            runCatching { classLoader.loadClass(ACTIVITY_STARTER_CLASS) }.getOrNull()
        if (starter == null) {
            logger(Log.WARN, "ZOOM_LAUNCH_STARTER_UNAVAILABLE", null)
            return
        }
        val targets = starter.declaredMethods.filter { it.name == "execute" || it.name == "executeRequest" }
        if (targets.isEmpty()) {
            logger(Log.WARN, "ZOOM_LAUNCH_STARTER_METHODS_MISSING", null)
            return
        }
        var count = 0
        targets.forEach { method ->
            runCatching {
                method.isAccessible = true
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("flymefreeform.zoom_launch." + method.name + "." + method.parameterCount)
                    .intercept { chain ->
                        // 三条开关全关时一次配置都不读，等同模块不存在。
                        var taken = false
                        if (configuration.snapshot.zoomLaunchAnyActive) {
                            taken =
                                runCatching { inject(chain.thisObject) }
                                    .onFailure { logger(Log.WARN, "ZOOM_LAUNCH_INJECT_FAILED", it) }
                                    .getOrDefault(false)
                        }
                        // 交出小窗启动后必须掐掉原启动，否则会出现「小窗 + 全屏」两份。
                        if (taken) 0 else chain.proceed()
                    }
                count++
            }.onFailure { logger(Log.WARN, "ZOOM_LAUNCH_HOOK_FAILED_" + method.name, it) }
        }
        installedHooks.set(count)
        logger(Log.INFO, "ZOOM_LAUNCH_INSTALLED_n" + count, null)
    }

    /**
     * 主流程：命中场景先尝试「交给 ROM 小窗通道」，拿不到通道才退回改 options。
     *
     * @return true 表示本次启动已由小窗通道接管，调用方必须掐掉原启动。
     */
    private fun inject(starter: Any?): Boolean {
        if (starter == null) return false
        val request = OemReflect.readField(starter, "mRequest")
        val intent =
            OemReflect.readField(starter, "mIntent") as? Intent
                ?: (request?.let { OemReflect.readField(it, "intent") } as? Intent)
                ?: return false
        // 小窗通道内部还会再走一次 ActivityStarter，带标记的那次原样放行。
        if (intent.getIntExtra(ZoomLaunchSpec.EXTRA_STARTED, 0) == 1) return false
        // 锁屏/息屏期间不改写：窗口会建在锁屏之下，表现为「小窗浮在全屏之上」。
        if (isKeyguardLocked()) {
            reportOnce("keyguard", "ZOOM_LAUNCH_SKIP_KEYGUARD")
            return false
        }
        val original = optionsBundle(starter, request)
        val callingUid = (OemReflect.readField(starter, "mCallingUid") as? Int)?.takeIf { it > 0 }
            ?: (request?.let { OemReflect.readField(it, "callingUid") as? Int })?.takeIf { it > 0 }
            ?: 0
        val realCallingUid = (OemReflect.readField(starter, "mRealCallingUid") as? Int) ?: 0
        val requestRealUid = (request?.let { OemReflect.readField(it, "realCallingUid") as? Int }) ?: -1
        val callingPackage =
            (OemReflect.readField(starter, "mCallingPackage") as? String)?.takeIf { it.isNotEmpty() }
                ?: (request?.let { OemReflect.readField(it, "callingPackage") as? String })
        val fromSystemUi = isFromSystemUi(callingPackage, callingUid, realCallingUid, requestRealUid)
        val pendingIntent = request?.let { OemReflect.readField(it, "originatingPendingIntent") }
        val hasResultTo = request?.let { OemReflect.readField(it, "resultTo") } != null
        val target = resolveTarget(intent, request) ?: return false
        // @author bomo 只报前几次：这几类字段名（callingPackage / originatingPendingIntent）
        // 各版本位置不同，命中判定靠它们，出问题时没有这条日志根本无从判断是「没匹配」还是「没挂上」。
        if (debugBudget.getAndDecrement() > 0) {
            logger(
                Log.INFO,
                "ZOOM_LAUNCH_ENTRY_cp=" + callingPackage + "_pi=" + (pendingIntent != null) +
                    "_uid=" + callingUid + "_ru=" + realCallingUid + "_rr=" + requestRealUid +
                    "_su=" + fromSystemUi + "_ac=" + intent.action + "_tg=" + target +
                    "_rt=" + hasResultTo,
                null,
            )
        }
        val reason =
            scenarioFor(intent, target, callingPackage, pendingIntent, hasResultTo, fromSystemUi) ?: return false
        if (ZoomLaunchSpec.alreadyZoom(original)) {
            reportOnce("native_" + reason, "ZOOM_LAUNCH_NATIVE_CHANNEL_" + reason + "_tg" + target)
            return false
        }
        // 首选：ROM 自己的小窗启动通道（一次到位、尺寸正确、URI 授权不丢）。
        if (zoomStarter.available) {
            val userId =
                (request?.let { OemReflect.readField(it, "userId") as? Int })?.let { if (it < 0) 0 else it } ?: 0
            val grants =
                request?.let {
                    OemReflect.readField(it, "intentGrants") ?: OemReflect.readField(it, "mIntentGrants")
                }
            val started = runCatching {
                zoomStarter.start(intent, original, userId, callingPackage, grants)
            }.getOrDefault(false)
            if (started) {
                reportOnce(reason, "ZOOM_LAUNCH_TAKEOVER_" + reason + "_tg" + target + "_uid" + callingUid)
                return true
            }
            reportOnce("fallback_" + reason, "ZOOM_LAUNCH_FALLBACK_INJECT_" + reason)
        }
        // 退路：只改 options。老 ROM 上这条也能出小窗；17 上至少不会比不做好。
        intent.putExtra(ZoomLaunchSpec.EXTRA_APPLIED, 1)
        val bundle = ZoomLaunchSpec.bundle(original)
        val pid = (request?.let { OemReflect.readField(it, "callingPid") as? Int }) ?: 0
        val applied = runCatching { callSetActivityOptions(starter, bundle, pid, callingUid) }.getOrDefault(false)
        if (!applied) {
            runCatching { writeOptions(starter, bundle) }
                .onFailure { logger(Log.WARN, "ZOOM_LAUNCH_OPTIONS_WRITE_FAILED", it) }
        }
        reportOnce(reason, "ZOOM_LAUNCH_FIRST_" + reason + "_tg" + target + "_uid" + callingUid)
        return false
    }

    // ------------------------------------------------------------------ 场景

    /**
     * 命中返回场景名，未命中返回 null。
     *
     * 顺序不能随意调：通知点击与控制中心都携带 PendingIntent，控制中心必须先判，
     * 否则磁贴启动会被算到「通知」开关上；文件选择与分享页都携带 resultTo，
     * 必须早于「应用间跳转」，否则会被改成小窗。
     */
    private fun scenarioFor(
        intent: Intent,
        target: String,
        callingPackage: String?,
        pendingIntent: Any?,
        hasResultTo: Boolean,
        fromSystemUi: Boolean,
    ): String? {
        val settings = configuration.snapshot
        if (intent.action == ACTION_GLOBAL_SEARCH) return null
        // 桌面插件点击（intent 带 appWidgetId）按系统默认全屏：插件创建方同样是 PendingIntent
        // 的创建方，不排除会被误判成通知点击。
        if (intent.hasExtra(EXTRA_APP_WIDGET_ID)) return null
        // 锁屏相机 / 拍照流程不改成小窗。
        if (intent.action?.startsWith(ACTION_STILL_IMAGE_CAMERA) == true) return null
        if (target in SKIP_TARGETS) return null

        // 0. 通知点击（Android 17 握手）：只认 SystemUI 侧留下的时间戳握手（见 ZoomLaunchSpec.GLOBAL_NOTICE_CLICK）。
        //    17 上这里拿不到 callingPackage / originatingPendingIntent / caller，options 里
        //    写进去的标记也会被重打包丢掉，所以由看得见通知条目的 SystemUI 打时间戳。
        //    17 上 callingPackage 是 android；ColorOS 16 上则是通知所属应用自己的包名，
        //    两种形态都要消费，否则 16 上第三方通知点击永远命不中。
        if (settings.zoomLaunchNoticeActive &&
            (callingPackage == ANDROID_CALLER || callingPackage == target) &&
            consumeNoticeClick()
        ) {
            return "notification"
        }

        // 1. 控制中心：系统给磁贴启动带的标记；个别入口只有 action 形态。
        if (isControlCenterLaunch(intent)) {
            if (!settings.zoomLaunchControlCenterActive) return null
            return "control_center"
        }

        // 2. 通知点击（Android 16 / 老路径）：SystemUI 直接发出应用自己的 PendingIntent，
        //    ActivityStarter 里的 callingPackage 是通知所属应用的包名、originatingPendingIntent
        //    的创建方也是它。按「PendingIntent 创建方 == 目标应用」识别，避免把普通自启算进来。
        val systemUiPending = pendingIntent != null && (callingPackage == SYSTEM_UI_PACKAGE || fromSystemUi)
        val appPending = pendingIntent != null && pendingIntentCreator(pendingIntent) == target
        if (systemUiPending || appPending) {
            if (!settings.zoomLaunchNoticeActive) return null
            return "notification"
        }

        // 3. 控制中心（ColorOS 16）：磁贴直接由 SystemUI 发起、不带 PendingIntent，action 也不是
        //    quicksettings 形态（例如计算器是 oplus.intent.action.CALCULATOR）。只要发起方是
        //    SystemUI 且不是 PendingIntent 下发，就按磁贴/快捷入口处理。
        if (fromSystemUi) {
            if (!settings.zoomLaunchControlCenterActive) return null
            return "control_center"
        }

        // 4. 流程界面不改写：文件选择、分享中转、通话、授权/权限页。
        if (intent.action in PICKER_ACTIONS || intent.action == ACTION_CHOOSER) return null
        if (intent.action == ACTION_CALL || intent.action == ACTION_DIAL) return null

        // 5. 应用间跳转：双方都是第三方，且不是回到自己。
        if (callingPackage != null && callingPackage != target &&
            isThirdParty(callingPackage) && isThirdParty(target)
        ) {
            if (!settings.zoomLaunchInterAppActive) return null
            // 携带 resultTo 的跨包启动让给系统：目标完成后要回传结果，开成小窗会把
            // 回传流程留在另一个窗口里。ACTION_VIEW 的链接跳转即使带 resultTo 也接管
            // —— 浏览器点 App Link 是这条路径，系统官方并不会接手（见 Free 的实测）。
            val isLinkJump = intent.action == Intent.ACTION_VIEW && intent.data != null
            if (hasResultTo && !isLinkJump) return null
            return if (isLinkJump) "link_jump" else "inter_app"
        }
        return null
    }

    /**
     * 读并**消费** SystemUI 打的通知点击时间戳：命中就清空，保证一次点击只放行一次启动。
     *
     * 用 `elapsedRealtime` 比较（跨进程同一时钟），超过 TTL 视为残留。
     */
    private fun consumeNoticeClick(): Boolean {
        val resolver = systemContext()?.contentResolver ?: return false
        val raw =
            runCatching {
                android.provider.Settings.Global.getString(resolver, ZoomLaunchSpec.GLOBAL_NOTICE_CLICK)
            }.getOrNull() ?: return false
        if (raw.isEmpty()) return false
        runCatching {
            android.provider.Settings.Global.putString(resolver, ZoomLaunchSpec.GLOBAL_NOTICE_CLICK, "")
        }
        val stamp = raw.toLongOrNull() ?: return false
        val age = android.os.SystemClock.elapsedRealtime() - stamp
        return age in 0..ZoomLaunchSpec.NOTICE_CLICK_TTL_MS
    }

    private fun isControlCenterLaunch(intent: Intent): Boolean {
        if (intent.getBooleanExtra(EXTRA_QUICK_SETTINGS, false)) return true
        val action = intent.action.orEmpty()
        return action.contains("quicksettings", ignoreCase = true) ||
            action.contains("QS_TILE", ignoreCase = true)
    }

    /**
     * 是否来自 SystemUI：优先看包名；ColorOS 16 有些入口的 callingPackage 为 null 或
     * 指向代理包，再用 uid（callingUid / realCallingUid / request.realCallingUid）兜底。
     */
    private fun isFromSystemUi(
        callingPackage: String?,
        callingUid: Int,
        realCallingUid: Int,
        requestRealUid: Int,
    ): Boolean {
        if (callingPackage == SYSTEM_UI_PACKAGE || callingPackage == SMARTSIDEBAR_PACKAGE) return true
        val uid = systemUiUid
        return uid > 0 && (callingUid == uid || realCallingUid == uid || requestRealUid == uid)
    }

    /** 取 PendingIntent 的创建方包名（ColorOS 16 通知点击：创建方 == 通知所属应用）。 */
    private fun pendingIntentCreator(pendingIntent: Any?): String? {
        if (pendingIntent == null) return null
        (OemReflect.readField(pendingIntent, "packageName") as? String)
            ?.takeIf { it.isNotEmpty() }
            ?.let { return it }
        val key = OemReflect.readField(pendingIntent, "key")
        return (OemReflect.readField(key, "packageName") as? String)?.takeIf { it.isNotEmpty() }
    }

    private fun resolveTarget(intent: Intent, request: Any?): String? {
        intent.component?.packageName?.let { return it }
        (request?.let { OemReflect.readField(it, "resolveInfo") } as? android.content.pm.ResolveInfo)
            ?.activityInfo?.packageName?.let { return it }
        intent.getPackage()?.let { return it }
        return runCatching { systemContext()?.packageManager?.resolveActivity(intent, 0)?.activityInfo?.packageName }
            .getOrNull()
    }

    /** 非系统应用才算「第三方」；判定不出来时按系统应用处理（不接管）。 */
    private fun isThirdParty(packageName: String): Boolean =
        runCatching {
            val info = systemContext()?.packageManager?.getApplicationInfo(packageName, 0)
            info != null && (info.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0
        }.getOrDefault(false)

    // ------------------------------------------------------------------ 工具

    private fun optionsBundle(starter: Any, request: Any?): Bundle? {
        val options =
            OemReflect.readField(starter, "mOptions")
                ?: request?.let { OemReflect.readField(it, "activityOptions") }
                ?: return null
        return runCatching {
            options.javaClass.getMethod("toBundle").apply { isAccessible = true }.invoke(options) as? Bundle
        }.getOrNull()
    }

    private fun callSetActivityOptions(starter: Any, bundle: Bundle, callingPid: Int, callingUid: Int): Boolean {
        val method =
            starter.javaClass.declaredMethods.firstOrNull { candidate ->
                candidate.name == "setActivityOptions" &&
                    candidate.parameterCount == 3 &&
                    candidate.parameterTypes[0] == Bundle::class.java
            } ?: return false
        method.isAccessible = true
        method.invoke(starter, bundle, callingPid, callingUid)
        return true
    }

    /** `setActivityOptions` 不可用时，把 ActivityOptions 直接写回 ActivityStarter。 */
    private fun writeOptions(starter: Any, bundle: Bundle) {
        val fromBundle =
            Class.forName("android.app.ActivityOptions").getMethod("fromBundle", Bundle::class.java)
        fromBundle.isAccessible = true
        val options = fromBundle.invoke(null, bundle)
        var cursor: Class<*>? = starter.javaClass
        while (cursor != null) {
            val field = runCatching { cursor!!.getDeclaredField("mOptions") }.getOrNull()
            if (field != null) {
                field.isAccessible = true
                field.set(starter, options)
                return
            }
            cursor = cursor.superclass
        }
        throw NoSuchFieldException("mOptions")
    }

    private fun systemContext(): Context? =
        runCatching {
            val activityThread = Class.forName("android.app.ActivityThread")
            val current = activityThread.getMethod("currentActivityThread").invoke(null)
            activityThread.getMethod("getSystemContext").invoke(current) as Context
        }.getOrNull()

    private fun isKeyguardLocked(): Boolean =
        runCatching {
            val manager = systemContext()?.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
            manager?.isKeyguardLocked == true
        }.getOrDefault(false)

    /** 每个场景只报一次，避免刷爆日志（每次点通知都写一行，日志会滚掉真正的异常）。 */
    private fun reportOnce(key: String, code: String) {
        if (reportedReasons.getOrPut(key) { AtomicBoolean(false) }.compareAndSet(false, true)) {
            logger(Log.INFO, code, null)
        }
    }

    private companion object {
        const val ACTIVITY_STARTER_CLASS = "com.android.server.wm.ActivityStarter"
        const val SYSTEM_UI_PACKAGE = "com.android.systemui"

        /** ColorOS 16 分离式控制中心的代理包名。 */
        const val SMARTSIDEBAR_PACKAGE = "com.coloros.smartsidebar"

        /** 通知点击改写后的 callingPackage。 */
        const val ANDROID_CALLER = "android"
        const val EXTRA_QUICK_SETTINGS = "start_from_systemui_qs"
        const val EXTRA_APP_WIDGET_ID = "appWidgetId"
        const val ACTION_STILL_IMAGE_CAMERA = "android.media.action.STILL_IMAGE_CAMERA"
        const val ACTION_GLOBAL_SEARCH = "com.oplus.appplatform.globalsearch.action.SEARCH"
        const val ACTION_CHOOSER = "android.intent.action.CHOOSER"
        const val ACTION_CALL = "android.intent.action.CALL"
        const val ACTION_DIAL = "android.intent.action.DIAL"

        /** 这些目标的启动不该变成小窗：设置类、授权页、系统选择器、我们自己。 */
        val SKIP_TARGETS =
            setOf(
                "com.android.settings",
                "com.android.permissioncontroller",
                SYSTEM_UI_PACKAGE,
                "com.android.intentresolver",
                "io.github.mangi.flymefreeform",
            )

        /** 文件选择类 action：依赖完整列表布局，小窗里用不了。 */
        val PICKER_ACTIONS =
            setOf(
                "android.intent.action.GET_CONTENT",
                "android.intent.action.OPEN_DOCUMENT",
                "android.intent.action.OPEN_DOCUMENT_TREE",
                "android.intent.action.CREATE_DOCUMENT",
                "android.media.action.IMAGE_CAPTURE",
            )
    }
}
