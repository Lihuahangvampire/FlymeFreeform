/*
 * 启动时检查更新（P2 通用域）。
 *
 * 只做两件事：App 冷启时（在开关打开的前提下）打一次 GitHub releases 接口，
 * 把「有没有新版本」写进日志中心。**不弹窗、不打断冷启动、失败静默**：
 * 用户开这个开关的诉求是「别让我错过版本」，不是「每次打开都给我一个对话框」。
 *
 * 上游来源：Free `4f11d2d`（补上 `checkOnLaunch` 调用）。本仓没有该开关，
 * 按本仓「App 本地偏好 + 日志中心」的既有做法重写，不进 hook 配置快照
 * （hook 侧不需要这个字段，进了快照反而多一次跨进程下发）。
 *
 * 节流：6 小时内不重复请求 —— 冷启频率远高于版本发布频率，
 * 不节流等于每次打开都打一次 GitHub，既慢又不礼貌。
 */

package io.github.mangi.flymefreeform.update

import android.content.Context
import io.github.mangi.flymefreeform.diagnostics.DiagnosticsLog

internal object UpdateLaunchCheck {
    /** App 本地偏好文件名；与 hook 侧的 `ModulePreferences` 无关（那份是给 Xposed 进程读的）。 */
    private const val PREFS = "flymefreeform_app"
    private const val KEY_ENABLED = "update_check_on_launch_v1"
    private const val KEY_LAST_AT = "update_check_on_launch_last_at_v1"

    /** 两次启动检查的最小间隔。 */
    private const val MIN_INTERVAL_MS = 6L * 60L * 60L * 1000L

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /**
     * 冷启时调用；没开开关、或 6 小时内已查过就直接返回。
     *
     * 请求放在独立线程：`HttpURLConnection` 在冷启主线程上会直接卡住启动。
     */
    fun maybeCheck(context: Context, localVersion: String) {
        if (!isEnabled(context)) return
        val now = System.currentTimeMillis()
        val lastAt = prefs(context).getLong(KEY_LAST_AT, 0L)
        if (now - lastAt < MIN_INTERVAL_MS) return
        prefs(context).edit().putLong(KEY_LAST_AT, now).apply()
        Thread {
                val result = runCatching { UpdateCheck.fetch() }.getOrNull()
                if (result == null) {
                    DiagnosticsLog.warn("UPDATE_LAUNCH_CHECK_FAILED")
                    return@Thread
                }
                val newer = UpdateCheck.compare(result.tag, localVersion) > 0
                DiagnosticsLog.info(
                    if (newer) "UPDATE_LAUNCH_CHECK_NEWER" else "UPDATE_LAUNCH_CHECK_SAME",
                    "tag=" + result.tag + " local=" + localVersion,
                )
            }
            .apply { name = "update-launch-check"; isDaemon = true }
            .start()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
