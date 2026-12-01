package io.github.mangi.flymefreeform.hook.launch

import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.mangi.flymefreeform.hook.OemReflect

/**
 * @author bomo ColorOS 17 的「正规小窗启动通道」：直接调窗口服务，一次到位开成小窗。
 *
 * ## 为什么不能只改 ActivityOptions
 *
 * 往原启动的 options 里塞 `windowingMode=100 / mZoomLaunchFlags` 这套键，在本机（ColorOS 17）
 * 只会把 task 的 windowingMode 改成 100，**不会**走 ROM 自己的 zoom 初始化
 * （`OplusZoomStateManager.enterZoom` / `initZoomTaskState` 要求已有 top 活动）。
 * 结果要么是全屏，要么是「按柔性窗口算出来的大半屏」，还得靠延时兜底缩一次。
 *
 * ## ROM 自己的做法
 *
 * `OplusZoomWindowManagerService#startZoomWindow(intent, bundle, userId, callPkg, grants)`
 * 内部新开一个 `ActivityStarter`，把**原启动的 URI 授权**（intentGrants）一起带过去，
 * 所以既是一次到位的小窗，`content://` 也不会读不到。窗口服务把这件事做全了：
 * 建 task、置顶、resize 都在这条链里。
 *
 * 参数只加「这是小窗启动、不是柔性任务」三项（照抄 ROM 的
 * `FlexibleWindowManagerService.startZoomFromFlexibleWindow()`）：
 * `LaunchScenario=0`、`LaunchEmbedded=false`、`HasCaption=false`，外加 `extra_window_mode=100`。
 *
 * ## 谁负责取消原启动
 *
 * 这里只负责「另发一条小窗启动」，返回 true 时由调用方把原启动掐掉（`result=0` + 直接返回），
 * 否则会出现「小窗 + 全屏」两份。
 */
internal class ZoomWindowStarter(
    private val module: io.github.libxposed.api.XposedModule,
) {
    private val service: Any? by lazy { resolveService() }

    val available: Boolean
        get() = service != null

    /**
     * @param intent      原启动的 Intent（含 data 与 grant flags）
     * @param original    原启动的 options bundle，只作为底稿，不改它的键
     * @param userId      原启动的 userId
     * @param callingPackage 原启动的 callingPackage（ROM 内部也用它做判定）
     * @param grants      原启动的 NeededUriGrants，缺了会丢 `content://` 读权限
     * @return true 表示已提交给小窗通道，调用方应取消原启动
     */
    fun start(
        intent: Intent,
        original: Bundle?,
        userId: Int,
        callingPackage: String?,
        grants: Any?,
    ): Boolean {
        val target = service ?: return false
        val method =
            OemReflect.method(target.javaClass, "startZoomWindow", 5)
                ?: return false
        method.isAccessible = true
        val options = buildOptions(original)
        // 防递归：窗口服务内部还会再走一次 ActivityStarter，那次必须原样放行。
        intent.putExtra(EXTRA_STARTED, 1)
        val result =
            runCatching {
                method.invoke(target, intent, options, userId, callingPackage, grants) as? Int
            }.onFailure { module.log(android.util.Log.WARN, TAG, "ZOOM_WINDOW_START_FAILED", it) }
                .getOrNull()
        return result != null && result >= 0
    }

    /**
     * 照 ROM 的参数：保留原 options 里的内容（转场、bounds 等），
     * 只把「小窗 + 非柔性任务」写进 extraBundle。
     */
    private fun buildOptions(original: Bundle?): Bundle {
        val cls = ActivityOptions::class.java
        val options =
            runCatching {
                original?.let { cls.getMethod("fromBundle", Bundle::class.java).invoke(null, it) as? ActivityOptions }
            }.getOrNull() ?: ActivityOptions.makeBasic()
        runCatching {
            val extra = cls.getMethod("getExtraBundle").invoke(options) as? Bundle
            if (extra != null) {
                extra.putInt(KEY_LAUNCH_SCENARIO, 0)
                extra.putBoolean(KEY_LAUNCH_EMBEDDED, false)
                extra.putBoolean(KEY_HAS_CAPTION, false)
            }
        }
        val bundle = runCatching { options.toBundle() }.getOrNull() ?: Bundle()
        bundle.putInt(ZoomLaunchSpec.KEY_WINDOW_MODE, 100)
        return bundle
    }

    private fun resolveService(): Any? =
        runCatching {
            val loader = systemContext()?.classLoader ?: return@runCatching null
            val cls = Class.forName(SERVICE_CLASS, false, loader)
            val field = cls.getDeclaredField("sInstance")
            field.isAccessible = true
            field.get(null)
        }.getOrNull()

    private fun systemContext(): Context? =
        runCatching {
            val activityThread = Class.forName("android.app.ActivityThread")
            val current = activityThread.getMethod("currentActivityThread").invoke(null)
            activityThread.getMethod("getSystemContext").invoke(current) as Context
        }.getOrNull()

    private companion object {
        const val TAG = "FlymeFreeform"
        const val SERVICE_CLASS = "com.android.server.wm.OplusZoomWindowManagerService"

        /** 标记「这次启动是小窗通道自己发的」，ActivityStarter 侧见到就放行。 */
        const val EXTRA_STARTED = "flymefreeform_zoom_started"

        const val KEY_LAUNCH_SCENARIO = "androidx.activity.LaunchScenario"
        const val KEY_LAUNCH_EMBEDDED = "androidx.activity.LaunchEmbedded"
        const val KEY_HAS_CAPTION = "androidx.activity.HasCaption"
    }
}
