package io.github.mangi.flymefreeform.hook

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * @author bomo 「现在是不是游戏模式」：读 `Settings.Global.debug_gamemode_value` 并持续监听。
 *
 * 为什么不用 ActivityManager 的游戏模式 API：ColorOS 的游戏模式开关就是这个 Global 键
 * （角区暂停呼出一直读它，实测有效），换一条通路只会多一个口径。键名很怪，但它是系统的真源。
 *
 * 读失败一律按「不在游戏里」：静默通知这种事，误判成「在游戏」会让通知永久不出声，
 * 比偶尔多弹一次代价大得多。
 */
internal class GameModeWatcher(
    private val context: Context,
    // 不能叫 onChange：ContentObserver 自带同签名方法，`onChange(read())` 会被解析成递归自调用，
    // 游戏模式切换时直接 StackOverflow 崩掉 SystemUI（表现为打开游戏后回到锁屏）。
    private val onGameModeChanged: (Boolean) -> Unit,
) {
    @Volatile private var registered = false

    private val observer =
        object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                onGameModeChanged(read())
            }
        }

    /** 当前值；读不到按 false。 */
    fun read(): Boolean =
        runCatching {
            Settings.Global.getInt(context.contentResolver, GAME_MODE_KEY, 0) == 1
        }.getOrDefault(false)

    fun start() {
        if (registered) return
        registered =
            runCatching {
                context.contentResolver
                    .registerContentObserver(
                        Settings.Global.getUriFor(GAME_MODE_KEY),
                        false,
                        observer,
                    )
                true
            }.getOrDefault(false)
        onGameModeChanged(read())
    }

    fun stop() {
        if (!registered) return
        registered = false
        runCatching { context.contentResolver.unregisterContentObserver(observer) }
    }

    private companion object {
        /** 与 ModuleEnvironmentState 同一个键（游戏模式开关的真源）。 */
        const val GAME_MODE_KEY = "debug_gamemode_value"
    }
}
