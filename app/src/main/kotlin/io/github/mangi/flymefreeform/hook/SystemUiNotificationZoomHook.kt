package io.github.mangi.flymefreeform.hook

import android.app.KeyguardManager
import android.content.Context
import android.os.Bundle
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.launch.ZoomLaunchSpec
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @author bomo 轻量打开·通知路径（P3-A3）：在 **SystemUI 侧**给通知点击的启动参数补小窗钥匙。
 *
 * ## 为什么必须在这里改，而不是 system_server
 *
 * 通知点击走 PendingIntent，落到 `ActivityStarter` 时 `callingPackage` 已经是 `android`、
 * `originatingPendingIntent` 也读不到（Android 17 上实测：`cp=android_pi=false_uid=0`），
 * 于是 system_server 侧完全无法区分「通知点击」与「系统自己启动」。真正握有判断力的是
 * SystemUI —— ColorOS 把通知/横幅的启动组装集中在一个方法里（`setNotificationTypeStarterLog`），
 * 它在派发前会把 ActivityOptions 组装成一个 Bundle，这里补三项小窗参数即可。
 *
 * 落地后 system_server 那边会看到「已经带小窗参数」，按原样放行（native 通道），
 * 两处不需要互相知道对方存在。
 *
 * ## 只做通知（含横幅）
 *
 * 控制中心磁贴与应用间跳转不经过这个方法，它们由 system_server 侧的
 * `ActivityStarterZoomInjector` 处理。
 */
internal class SystemUiNotificationZoomHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val context: Context,
) {
    private val installed = AtomicBoolean(false)
    private val reported = AtomicBoolean(false)

    fun install(classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return
        for (name in CANDIDATES) {
            val target = runCatching { classLoader.loadClass(name) }.getOrNull() ?: continue
            // 两个派发入口都要挂：不同通知形态（普通 / 横幅 / 折叠后点击）走的方法不一样。
            // 这里只挂「派发前」的方法，不再依赖 `setNotificationTypeStarterLog` ——
            // 那个是事后日志，打在派发之后，时间戳来不及被 system_server 看到。
            var hooked = false
            for (spec in DISPATCH_METHODS) {
                val dispatch =
                    target.declaredMethods.firstOrNull { candidate ->
                        candidate.name == spec.first && candidate.parameterCount == spec.second
                    } ?: continue
                val ok = runCatching {
                    dispatch.isAccessible = true
                    module
                        .hook(dispatch)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .setId("flymefreeform.notif_zoom." + target.simpleName + "." + spec.first)
                        .intercept { chain ->
                            runCatching { stamp(chain.args) }
                                .onFailure { module.log(Log.WARN, TAG, "NOTIF_ZOOM_STAMP_FAILED", it) }
                            chain.proceed()
                        }
                }.isSuccess
                hooked = hooked || ok
            }
            if (hooked) {
                module.log(Log.INFO, TAG, "NOTIF_ZOOM_HOOKED_" + target.simpleName, null)
                return
            }
        }
        module.log(Log.WARN, TAG, "NOTIF_ZOOM_HOOK_UNAVAILABLE", null)
    }

    /**
     * 在读通知条目、但还没把它交给 PendingIntent 的那一刻打时间戳。
     *
     * 条目（NotificationEntry）在这几个方法里都在前两个参数中，按类型找出来读包名做排除。
     */
    private fun stamp(args: List<Any?>) {
        val settings = configuration.snapshot
        if (!settings.zoomLaunchNoticeActive) return
        // 锁屏时点通知要先进解锁流程，此时开小窗会表现为「小窗浮在全屏之上」。
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguard?.isKeyguardLocked == true) return
        val pkg = packageOf(args)
        if (pkg != null && (pkg in SKIP_PACKAGES || pkg == context.packageName)) return
        runCatching {
            android.provider.Settings.Global.putString(
                context.contentResolver,
                ZoomLaunchSpec.GLOBAL_NOTICE_CLICK,
                android.os.SystemClock.elapsedRealtime().toString(),
            )
        }
        if (reported.compareAndSet(false, true)) {
            val argTypes = args.joinToString(",") { it?.javaClass?.simpleName ?: "null" }
            module.log(Log.INFO, TAG, "NOTIF_ZOOM_FIRST_pkg=" + pkg + "_args=" + argTypes, null)
        }
    }

    private fun packageOf(args: List<Any?>): String? {
        for (arg in args) {
            if (arg == null) continue
            if (arg is android.service.notification.StatusBarNotification) return arg.packageName
            val className = arg.javaClass.name
            if (!className.contains("NotificationEntry") &&
                !className.contains("StatusBarNotification") &&
                !className.contains("NotificationRecord")
            ) {
                continue
            }
            val sbn =
                OemReflect.callNoArg(arg, "getSbn")
                    ?: OemReflect.readField(arg, "mSbn")
                    ?: OemReflect.readField(arg, "sbn")
            val pkg =
                when (sbn) {
                    is android.service.notification.StatusBarNotification -> sbn.packageName
                    null -> null
                    else -> OemReflect.callNoArg(sbn, "getPackageName") as? String
                } ?: (OemReflect.callNoArg(arg, "getPackageName") as? String)
            if (!pkg.isNullOrEmpty()) return pkg
        }
        return null
    }

    private companion object {
        const val TAG = "FlymeFreeform"

        /**
         * 派发入口（方法名 → 参数个数），全部在把通知交给 PendingIntent 之前：
         *
         * - `sendAndReturnResult(NotificationEntry, PendingIntent, Intent, Bundle)`
         * - `startNotificationIntent(Intent, Iterator, boolean, String, boolean)`
         * - `notificationStartWithTransitionAnim(ActivityOptions, Bundle)`：无缝转场那条
         * - `handleUbiquitousClickAfterPanelCollapsed(...)`：面板收起后再派发的那条
         * - `onNotiifcationClickEvent(...)`：ColorOS 的点击入口（方法名原文就是这个拼写）
         *
         * 只挂一个不够：实测第一次点击走 `sendAndReturnResult`，应用已在后台时改走
         * 转场那条，于是第二次点击就变成全屏了。
         */
        val DISPATCH_METHODS =
            listOf(
                "sendAndReturnResult" to 4,
                "startNotificationIntent" to 5,
                "notificationStartWithTransitionAnim" to 2,
                "handleUbiquitousClickAfterPanelCollapsed" to 3,
                "onNotiifcationClickEvent" to 3,
            )

        /** ColorOS 把通知/横幅的启动组装放在这几个实现的同名方法里。 */
        val CANDIDATES =
            listOf(
                "com.oplus.systemui.statusbar.phone.OplusStatusBarNotificationActivityStarterExImpl",
                "com.android.systemui.statusbar.phone.OplusStatusBarNotificationActivityStarterExImpl",
                "com.oplus.systemui.statusbar.phone.StatusBarNotificationActivityStarterExImpl",
            )

        /** 这些目标保持系统默认：设置、授权、系统选择器。 */
        val SKIP_PACKAGES =
            setOf(
                "com.android.settings",
                "com.android.permissioncontroller",
                "com.android.intentresolver",
                "com.android.systemui",
            )
    }
}
