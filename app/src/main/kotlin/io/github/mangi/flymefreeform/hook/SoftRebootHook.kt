/*
 * FlymeFreeform — 软重启：只重启 zygote / system_server，不重启内核。
 *
 * 执行位置在 system_server（我们本来就住在里面），写 `ctl.restart=zygote` 让 init 去拉 zygote。
 * 不用 `ksud soft-reboot`：Zygisk Next 下它会关掉模块注入，重启完所有 hook 都没了；
 * 走 init 的 ctl.restart 时 zygiskd / lspd 保持存活，重启后钩子照旧挂上。
 *
 * 触发方式不是广播，而是配置快照里的请求号（见 [SoftRebootRequest]）：
 * 广播谁都能发，等于给任何应用一个「重启前台系统」的按钮。
 */

package io.github.mangi.flymefreeform.hook

import android.util.Log
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.SoftRebootRequest
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @author bomo 监听快照里的请求号，变大一次就重启一次 zygote。
 */
internal class SoftRebootHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private var lastRequest = Long.MIN_VALUE
    private val running = AtomicBoolean(false)

    fun install() {
        // 首次观察只记基线：配置里可能留着上一次的值，照它执行就等于开机自动重启一次。
        lastRequest = configuration.snapshot.softRebootRequest
        configuration.observe { snapshot ->
            if (!SoftRebootRequest.isNewRequest(lastRequest, snapshot.softRebootRequest)) {
                lastRequest = snapshot.softRebootRequest
                return@observe
            }
            lastRequest = snapshot.softRebootRequest
            if (!snapshot.softRebootAvailable) {
                // 总闸关着：把请求吃掉（上面已记基线），不在关闸状态下执行不可逆动作。
                return@observe
            }
            run()
        }
    }

    private fun run() {
        if (!running.compareAndSet(false, true)) return
        Thread {
            val ok =
                runCatching {
                    // SystemProperties 是隐藏 API，编译期不可见，只能反射。
                    val type = Class.forName("android.os.SystemProperties")
                    val set = type.getMethod("set", String::class.java, String::class.java)
                    set.invoke(null, CTL_RESTART, ZYGOTE)
                    true
                }.onFailure { module.log(Log.WARN, TAG, "SOFT_REBOOT_FAILED", it) }
                    .getOrDefault(false)
            module.log(if (ok) Log.INFO else Log.WARN, TAG, "SOFT_REBOOT_issued=$ok", null)
            running.set(false)
        }.start()
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val CTL_RESTART = "ctl.restart"
        const val ZYGOTE = "zygote"
    }
}
