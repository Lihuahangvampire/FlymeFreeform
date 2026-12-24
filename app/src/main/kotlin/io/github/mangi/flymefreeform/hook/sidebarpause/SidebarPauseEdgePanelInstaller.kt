package io.github.mangi.flymefreeform.hook.sidebarpause

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.ConfigPushReceiver
import io.github.mangi.flymefreeform.hook.ProcessConfiguration

/**
 * ColorOS 16/17 的全局浮标与侧滑面板不在同一个进程：
 * `com.coloros.smartsidebar:edgepanel` 负责 `OplusOSEdgeFloatBar` 浮标窗口，
 * `com.coloros.smartsidebar:ui` 负责 `ColorOSEdgePanel` 面板。
 *
 * 本安装器只装浮标侧（不含面板收起清理），并补上配置推送，使开关即时生效。
 */
internal class SidebarPauseEdgePanelInstaller(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    fun install(loader: ClassLoader) {
        SidebarPauseSidebarHook(module, configuration).install(
            loader = loader,
            includeFloatBar = true,
            includePanel = false,
        )
        installConfigPush()
    }

    private fun installConfigPush(attempt: Int = 0) {
        val context = currentApplication()
        if (context == null) {
            if (attempt < CONTEXT_RETRY_LIMIT) {
                Handler(Looper.getMainLooper()).postDelayed(
                    { installConfigPush(attempt + 1) },
                    CONTEXT_RETRY_INTERVAL_MS,
                )
            }
            return
        }
        if (ConfigPushReceiver.install(context, configuration, ::log)) return
        if (attempt < CONTEXT_RETRY_LIMIT) {
            Handler(Looper.getMainLooper()).postDelayed(
                { installConfigPush(attempt + 1) },
                CONTEXT_RETRY_INTERVAL_MS,
            )
        }
    }

    private fun currentApplication(): Context? =
        runCatching {
            Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? Context
        }.getOrNull()

    private fun log(priority: Int, code: String, throwable: Throwable?) =
        module.log(priority, "FlymeFreeform", code, throwable)

    private companion object {
        const val CONTEXT_RETRY_LIMIT = 8
        const val CONTEXT_RETRY_INTERVAL_MS = 1_000L
    }
}