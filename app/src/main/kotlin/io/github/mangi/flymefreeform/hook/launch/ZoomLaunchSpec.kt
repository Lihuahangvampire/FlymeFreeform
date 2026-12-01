package io.github.mangi.flymefreeform.hook.launch

import android.os.Bundle

/**
 * @author bomo ColorOS 自由小窗的启动参数契约（系统侧的三项硬条件）。
 *
 * 一次启动要落成小窗，必须同时具备：
 *
 * - `android.activity.windowingMode` = 100
 * - `android:activity.mZoomLaunchFlags` = 5
 * - `androidx.activity.LaunchScenario` = 1
 *
 * 外加 `extra_window_mode` = 100（ColorOS 私有键，窗口服务据此判断形态）。
 * 任意一项缺失，`ActivityStarter` 会把这条请求退回窗口模式 0 —— 也就是全屏。
 * 这就是「参数漏一个就白干」的地方，所以集中放在一个对象里，别在调用点手拼。
 */
internal object ZoomLaunchSpec {

    /** 已改写标记：同一次启动可能被多个环节看到，避免重复注入。 */
    const val EXTRA_APPLIED = "flymefreeform_zoom_applied"

    /** 小窗通道自己发起的那次启动带的标记，ActivityStarter 侧见到必须原样放行。 */
    const val EXTRA_STARTED = "flymefreeform_zoom_started"

    /**
     * SystemUI 侧告诉 system_server「这次启动是哪种入口」的握手键。
     *
     * Android 17 上通知点击落到 `ActivityStarter` 时 `callingPackage` 是 `android`、
     * `originatingPendingIntent` 读不到，system_server 根本分不出「通知」与「系统自启」，
     * 所以由能看到通知条目的 SystemUI 在 options 里留一个标记，这边照着标记判定场景。
     */
    const val KEY_SCENE_MARKER = "flymefreeform_launch_scene"

    const val SCENE_NOTICE = "notice"

    /**
     * SystemUI → system_server 的握手键（写在 `Settings.Global` 里）。
     *
     * 为什么不用 ActivityOptions 传标记：实测通知点击在 SystemUI 里被组装成 options 之后
     * 还会被复制重打包，我们写进去的键到 `ActivityStarter` 已经不见了
     * （`_mk=null`）。Android 17 又把 `callingPackage` 改写成 `android`、
     * `originatingPendingIntent` 置空，`caller` / Intent 创建者 uid 也都是空的
     * （实测 `_cl=null_cu=-1`）—— 两条路都指不过去。
     *
     * 剩下的可靠通道只有系统设置：SystemUI 有 `WRITE_SECURE_SETTINGS`，
     * system_server 自己能读能写，时间戳用 `SystemClock.elapsedRealtime()`（全机同一时钟）。
     */
    const val GLOBAL_NOTICE_CLICK = "flymefreeform_notice_click"

    /**
     * 握手有效期。
     *
     * 实测冷启动点通知时，从 SystemUI 记时间戳到 `ActivityStarter` 真正收到启动
     * 会隔 2.7 秒（面板收起 + 转场 + 目标进程冷启），2 秒会直接过期，
     * 于是同一次点击变成全屏。留 5 秒的余量，同时只对 `callingPackage == android`
     * 的启动生效，避免把别的系统启动误判成通知。
     */
    const val NOTICE_CLICK_TTL_MS = 5000L

    const val KEY_WINDOW_MODE = "extra_window_mode"

    private const val KEY_WINDOWING_MODE = "android.activity.windowingMode"
    private const val KEY_ZOOM_FLAGS = "android:activity.mZoomLaunchFlags"
    private const val KEY_ADJUST_IME = "androidx.activity.AdjustInputMethod"
    private const val KEY_LAUNCH_SCENARIO = "androidx.activity.LaunchScenario"

    private const val WINDOW_MODE_ZOOM = 100
    private const val ZOOM_FLAGS = 5
    private const val LAUNCH_SCENARIO = 1

    /** 原始 options 是否已带系统写入的小窗参数；已带就不要覆盖。 */
    fun alreadyZoom(original: Bundle?): Boolean =
        original != null && original.getInt(KEY_WINDOW_MODE, 0) == WINDOW_MODE_ZOOM

    /** 在原始 options 之上补小窗参数，其余键原样保留。 */
    fun bundle(original: Bundle?): Bundle {
        val result = Bundle()
        if (original != null) result.putAll(original)
        result.putInt(KEY_WINDOW_MODE, WINDOW_MODE_ZOOM)
        result.putInt(KEY_WINDOWING_MODE, WINDOW_MODE_ZOOM)
        result.putInt(KEY_ZOOM_FLAGS, ZOOM_FLAGS)
        result.putBoolean(KEY_ADJUST_IME, true)
        result.putInt(KEY_LAUNCH_SCENARIO, LAUNCH_SCENARIO)
        return result
    }
}
