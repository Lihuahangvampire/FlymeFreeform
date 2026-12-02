/*
 * FlymeFreeform — 重启后清空最近任务（系统域）。
 *
 * 思路与 Oupao 的 `RecentsClearBoot` 一致，但省掉了「写 sys. 属性让桌面来清」那一跳：
 * 我们本来就在 system_server 里，开机解锁后自己清一次即可，不必依赖桌面进程的启动时序。
 *
 * 三个时序点都不能省：
 *   1. `sys.boot_completed=1` —— 早于此，RecentTasks 还没从磁盘恢复；
 *   2. `sys.user.0.ce_available=true` —— 早于此，用户的 recents 数据库还没解密；
 *   3. 再等几秒 —— 桌面/SystemUI 正在读列表，太早清会被随后写入的旧记录盖回来。
 *
 * 清法沿用 ROM 自己的路径 `ActivityTaskSupervisor#removeTask(task, true, true, reason)`：
 * `RecentTasks#removeAllVisibleTasks` 只处理 `isVisibleRecentTask` 为真的条目，
 * 从磁盘恢复的旧记录 `hasTask=false` 会被整体跳过（Oupao 实测过）。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.hook.recents

import android.os.SystemClock
import android.util.Log
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.util.concurrent.atomic.AtomicBoolean

internal class RecentsBootClear(
    private val configuration: ProcessConfiguration,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {
    private val scheduled = AtomicBoolean(false)

    /** 每个 system_server 进程只跑一次；软重启与开机都是新进程，各自会跑一次。 */
    fun schedule(classLoader: ClassLoader) {
        if (!scheduled.compareAndSet(false, true)) return
        val thread =
            Thread({ run(classLoader) }, "FlymeFreeform-RecentsClear").apply { isDaemon = true }
        thread.start()
    }

    private fun run(classLoader: ClassLoader) {
        runCatching {
            if (!awaitProperty("sys.boot_completed", "1", BOOT_TIMEOUT_MS)) {
                logger(Log.INFO, "RECENTS_CLEAR_SKIP_no_boot", null)
                return
            }
            if (!awaitProperty("sys.user.0.ce_available", "true", UNLOCK_TIMEOUT_MS)) {
                // 无锁屏/直接进桌面的机型没有这个属性，超时后仍然继续 —— 只记一行。
                logger(Log.INFO, "RECENTS_CLEAR_no_unlock_prop", null)
            }
            // 给桌面与 SystemUI 一点时间读完列表，否则清完又被旧记录盖回来。
            Thread.sleep(SETTLE_MS)
            if (!configuration.snapshot.recentsClearOnBootActive) {
                logger(Log.INFO, "RECENTS_CLEAR_off", null)
                return
            }
            val removed = clear(classLoader)
            logger(Log.INFO, "RECENTS_CLEAR_done_n$removed", null)
        }.onFailure { logger(Log.WARN, "RECENTS_CLEAR_FAILED", it) }
    }

    /**
     * 逐条把它从最近任务列表里去掉。
     *
     * 参数上有一个关键选择：`killProcess=false`、`removeFromRecents=true`。
     * 清列表不该杀应用 —— 开机时列表里还可能有正在恢复的前台任务，
     * `killProcess=true` 会把它们直接干掉（Oupao 清分身时用 true 是因为那些用户本来就不在用）。
     */
    private fun clear(classLoader: ClassLoader): Int {
        val atms =
            runCatching {
                val cls = Class.forName("android.app.ActivityTaskManager", false, classLoader)
                val getService = cls.getDeclaredMethod("getService").apply { isAccessible = true }
                getService.invoke(null)
            }.getOrNull() ?: return -1
        val recents = OemReflect.readField(atms, "mRecentTasks") ?: return -1
        val supervisor = OemReflect.readField(recents, "mSupervisor") ?: return -1
        val tasks = OemReflect.readField(recents, "mTasks") as? List<*> ?: return -1
        val taskClass =
            runCatching { Class.forName("com.android.server.wm.Task", false, classLoader) }
                .getOrNull() ?: return -1
        val removeTask =
            runCatching {
                supervisor.javaClass
                    .getDeclaredMethod(
                        "removeTask",
                        taskClass,
                        Boolean::class.javaPrimitiveType,
                        Boolean::class.javaPrimitiveType,
                        String::class.java,
                    )
                    .apply { isAccessible = true }
            }.getOrNull() ?: return -1

        val targets =
            tasks.filterNotNull().filter { task ->
                val userId = OemReflect.readField(task, "mUserId") as? Int
                // 桌面与多任务自己不进列表；拿不到字段时按「不动」处理，宁可少清。
                val home = OemReflect.callNoArg(task, "isActivityTypeHome") as? Boolean
                userId == 0 && home == false
            }
        var removed = 0
        for (task in targets) {
            // killProcess = false、removeFromRecents = true：只把它从列表里去掉，
            // 正在前台/小窗里跑的那一个不会被杀。
            runCatching { removeTask.invoke(supervisor, task, false, true, REASON) }
                .onSuccess { removed++ }
                .onFailure { logger(Log.WARN, "RECENTS_CLEAR_ONE_FAILED", it) }
        }
        return removed
    }

    /** 轮询系统属性，避免依赖 `SystemProperties` 的隐藏 API 反射（有的 ROM 会拦）。 */
    private fun awaitProperty(key: String, expected: String, timeoutMs: Long): Boolean {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            val value = runCatching { readProperty(key) }.getOrNull()
            if (value == expected || (expected == "true" && value == "1")) return true
            Thread.sleep(500L)
        }
        return false
    }

    private fun readProperty(key: String): String? =
        runCatching {
            val cls = Class.forName("android.os.SystemProperties")
            cls.getMethod("get", String::class.java, String::class.java)
                .invoke(null, key, "") as? String
        }.getOrNull()

    private companion object {
        const val REASON = "flymefreeform_recents_clear"
        const val BOOT_TIMEOUT_MS = 180_000L
        const val UNLOCK_TIMEOUT_MS = 60_000L
        const val SETTLE_MS = 6_000L
    }
}
