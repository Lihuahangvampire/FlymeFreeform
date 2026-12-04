package io.github.mangi.flymefreeform.platform.coloros

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle

/** 每次提交都重新校验组件，并仅携带 ColorOS 自由窗参数启动，不退化为普通全屏启动。 */
internal class ColorOsFreeformLauncher(
    private val context: Context,
) {
    fun launch(component: ComponentName): FreeformLaunchResult {
        val intent = resolveIntent(component) ?: return FreeformLaunchResult.TargetUnavailable

        val options = createLaunchOptions()

        return try {
            context.startActivity(intent, options)
            FreeformLaunchResult.Started
        } catch (exception: SecurityException) {
            FreeformLaunchResult.Failed("FREEFORM_LAUNCH_SECURITY_REJECTED", exception)
        } catch (exception: RuntimeException) {
            FreeformLaunchResult.Failed("FREEFORM_LAUNCH_START_FAILED", exception)
        }
    }

    /**
     * @author bomo 平行小窗：**另起一个 task** 的小窗启动。
     *
     * 普通 [launch] 复用该应用已有的 task，于是一个停在全屏二级页的应用会被原地缩成小窗；
     * 这里加 `MULTIPLE_TASK`，让 singleTask 应用也新建一个 task，
     * 小窗里落的是它的启动 Activity（主界面），全屏那页留在原地。
     */
    fun launchParallel(component: ComponentName): FreeformLaunchResult {
        val intent = resolveIntent(component) ?: return FreeformLaunchResult.TargetUnavailable
        intent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        return try {
            context.startActivity(intent, createLaunchOptions())
            FreeformLaunchResult.Started
        } catch (exception: SecurityException) {
            FreeformLaunchResult.Failed("PARALLEL_LAUNCH_SECURITY_REJECTED", exception)
        } catch (exception: RuntimeException) {
            FreeformLaunchResult.Failed("PARALLEL_LAUNCH_START_FAILED", exception)
        }
    }

    /**
     * @author bomo 小窗大类总闸关闭时的退化路径：普通全屏启动。
     *
     * 用户点了图标就应当有反馈，所以不吞点击、只是不带小窗参数启动，
     * 等价于「这个模块不插手窗口形态」。
     */
    fun launchFullscreen(component: ComponentName): FreeformLaunchResult {
        val intent = resolveIntent(component) ?: return FreeformLaunchResult.TargetUnavailable
        return try {
            context.startActivity(intent)
            FreeformLaunchResult.Started
        } catch (exception: SecurityException) {
            FreeformLaunchResult.Failed("FULLSCREEN_LAUNCH_SECURITY_REJECTED", exception)
        } catch (exception: RuntimeException) {
            FreeformLaunchResult.Failed("FULLSCREEN_LAUNCH_START_FAILED", exception)
        }
    }

    /**
     * @author bomo 直接给 Intent 的启动（聚合支付用）。
     *
     * 支付动作不是「启动器图标」：微信是显式 Activity、支付宝是 `alipays://` 深链，
     * 用 [launch] 那套 `CATEGORY_LAUNCHER + setComponent` 拼不出来。
     * 窗口参数仍然是同一份 [createLaunchOptions]，所以「在小窗里开」与普通应用一致；
     * [freeform] 为 false 时退化成全屏启动（小窗大类总闸关闭）。
     */
    fun launchIntent(
        intent: Intent,
        freeform: Boolean,
    ): FreeformLaunchResult {
        val target = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            if (freeform) {
                context.startActivity(target, createLaunchOptions())
            } else {
                context.startActivity(target)
            }
            FreeformLaunchResult.Started
        } catch (exception: SecurityException) {
            FreeformLaunchResult.Failed("PAY_LAUNCH_SECURITY_REJECTED", exception)
        } catch (exception: RuntimeException) {
            FreeformLaunchResult.Failed("PAY_LAUNCH_START_FAILED", exception)
        }
    }

    /**
     * 拼出一个确实能启动的 Intent。
     *
     * 第一选择是扇形 / 侧边栏递过来的那个组件 —— 它通常就是启动器图标对应的 Activity。
     * 但这个组件是从桌面的图标清单里带出来的：可能是 `activity-alias`、可能在应用升级后失效、
     * 也可能指向一个不导出的内部 Activity。以前遇到这几种情况会被 [isLaunchable] 判死，
     * 点击变成「什么都不发生」，日志只有一行不带包名的 `FREEFORM_LAUNCH_TARGET_UNAVAILABLE`
     * （真机实测：GitHub 第一次扇形选中就是这条，重试才成功）。
     *
     * 所以兜底问系统要这个包的启动 Intent：只要包能起，就让它起，窗口参数照旧。
     * 两条路都拿不到才认「这个应用打不开」。
     */
    private fun resolveIntent(component: ComponentName): Intent? {
        if (isLaunchable(component)) {
            return Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallback =
            runCatching {
                context.packageManager.getLaunchIntentForPackage(component.packageName)
            }.getOrNull() ?: return null
        return Intent(fallback).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun isLaunchable(component: ComponentName): Boolean =
        try {
            context.packageManager
                .getActivityInfo(component, PackageManager.ComponentInfoFlags.of(0))
                .let { info -> info.enabled && info.applicationInfo.enabled && info.exported }
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: RuntimeException) {
            false
        }

    private fun createLaunchOptions(): Bundle =
        Bundle().apply {
            putInt(ZOOM_FLAGS_KEY, ZOOM_LAUNCH_FLAG)
            putInt(WINDOWING_MODE_KEY, FLEXIBLE_WINDOWING_MODE)
            createPlatformOptions()?.let(::putAll)
        }

    /** 隐藏 setter 只是补强；ColorOS 的两个 Bundle 参数才是不可缺少的启动协议。 */
    @SuppressLint("BlockedPrivateApi")
    private fun createPlatformOptions(): Bundle? =
        try {
            ActivityOptions.makeBasic().let { options ->
                ActivityOptions::class.java
                    .getDeclaredMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                    .also { it.isAccessible = true }
                    .invoke(options, FLEXIBLE_WINDOWING_MODE)
                options.toBundle()
            }
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: RuntimeException) {
            null
        }

    private companion object {
        const val FLEXIBLE_WINDOWING_MODE = 100
        const val ZOOM_LAUNCH_FLAG = 4
        const val WINDOWING_MODE_KEY = "android.activity.windowingMode"
        const val ZOOM_FLAGS_KEY = "android:activity.mZoomLaunchFlags"
    }
}

internal sealed interface FreeformLaunchResult {
    data object Started : FreeformLaunchResult

    data object TargetUnavailable : FreeformLaunchResult

    data class Failed(
        val diagnosticCode: String,
        val cause: Throwable,
    ) : FreeformLaunchResult
}
