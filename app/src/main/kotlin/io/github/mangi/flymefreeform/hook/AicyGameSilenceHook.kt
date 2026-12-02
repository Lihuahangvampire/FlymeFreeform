/*
 * FlymeFreeform — 游戏模式：把系统的「语音助手游戏免打扰」开关跟着游戏模式走。
 *
 * 只做一件事：进游戏时把 `speech_assist_game_do_not_disturb` 改成 1、把原值备份到我们自己的键；
 * 退出游戏（或关掉开关、模块被停用）时把原值还回去、删掉备份。
 *
 * 三条硬规则：
 * 1) **键不存在就什么都不做**。ColorOS 各版本键名会漂（16 与 17 可能不同），
 *    读不到只记 `AICY_KEY_MISSING`，绝不猜一个键去写。
 * 2) **写失败不回滚、不重试**。写不进去说明这个进程没有该权限，重试只会刷日志；
 *    下一轮事件（进出游戏、改配置）还会再试一次。
 * 3) **宁可多还原**。只要发现备份还在、且当前不该静默，就还回去 —— 进程被杀留下的
 *    脏值会一直把用户的建议气泡关着，这比多写一次设置糟得多。
 */

package io.github.mangi.flymefreeform.hook

import android.content.ContentResolver
import android.content.Context
import android.provider.Settings
import android.util.Log
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.AicyGameSilence

/**
 * @author bomo 游戏模式下的 Aicy 建议气泡静默（system_server 侧，有 WRITE_SECURE_SETTINGS）。
 *
 * 挂在 [ModuleEnvironmentState] 的观察上：游戏模式、锁屏/显示、配置任一变化都重算一次决策。
 */
internal class AicyGameSilenceHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val environment: ModuleEnvironmentState,
) {
    private var resolver: ContentResolver? = null
    private var resolved = false

    fun install() {
        environment.observe { apply() }
        configuration.observe { apply() }
        // 进程刚起来时先跑一次：上一次进程可能是在游戏里被杀掉的，备份还在，得先还原。
        apply()
    }

    private fun apply() {
        val content = resolver()
        if (content == null) {
            logOnceMissing()
            return
        }
        val snapshot = configuration.snapshot
        val action =
            AicyGameSilence.decide(
                inGame = environment.inGameMode(),
                enabled = snapshot.aicySilencedInGameMode,
                backup = readSafely(content, AicyGameSilence.KEY_ORIGINAL),
            )
        when (action) {
            AicyGameSilence.Action.None -> Unit
            AicyGameSilence.Action.Silence -> silence(content)
            is AicyGameSilence.Action.Restore -> restore(content, action.original)
        }
    }

    private fun silence(content: ContentResolver) {
        val current = readSafely(content, AicyGameSilence.KEY_GAME_DND)
        if (current == null) {
            // 这台机的系统没有这个开关（或换了名字）：什么都不做，只留一条可查的记录。
            module.log(Log.INFO, TAG, "AICY_KEY_MISSING " + AicyGameSilence.KEY_GAME_DND, null)
            return
        }
        if (!writeSafely(content, AicyGameSilence.KEY_ORIGINAL, current)) return
        if (writeSafely(content, AicyGameSilence.KEY_GAME_DND, AicyGameSilence.SILENCED)) {
            module.log(Log.INFO, TAG, "AICY_SILENCED orig=$current", null)
            return
        }
        // 改不动就别把备份留着 —— 否则退出游戏时会「还原」一个从没改过的值。
        writeSafely(content, AicyGameSilence.KEY_ORIGINAL, null)
    }

    private fun restore(
        content: ContentResolver,
        original: String,
    ) {
        if (!writeSafely(content, AicyGameSilence.KEY_GAME_DND, original)) return
        writeSafely(content, AicyGameSilence.KEY_ORIGINAL, null)
        module.log(Log.INFO, TAG, "AICY_RESTORED orig=$original", null)
    }

    /** 读不到一律返回 null（键不存在与读异常同等对待：都不该被我们写）。 */
    private fun readSafely(
        content: ContentResolver,
        key: String,
    ): String? =
        runCatching { Settings.Secure.getString(content, key) }
            .onFailure { module.log(Log.WARN, TAG, "AICY_READ_FAILED $key", it) }
            .getOrNull()

    private fun writeSafely(
        content: ContentResolver,
        key: String,
        value: String?,
    ): Boolean {
        val ok =
            runCatching {
                if (value == null) {
                    Settings.Secure.putString(content, key, null)
                } else {
                    Settings.Secure.putString(content, key, value)
                }
            }.onFailure {
                module.log(Log.WARN, TAG, "AICY_WRITE_REJECTED $key", it)
            }.getOrDefault(false)
        return ok
    }

    /**
     * system_server 里拿 Context 只有这一条路（没有 Activity 可依附）。
     *
     * 用反射而不是直接 `ActivityThread.currentApplication()`：那是隐藏 API，编译期不可见。
     * 拿不到就永久放弃（`resolved` 只让试一次），免得每次事件都抛一次。
     */
    private fun resolver(): ContentResolver? {
        if (!resolved) {
            resolved = true
            resolver =
                runCatching {
                    val thread = Class.forName("android.app.ActivityThread")
                    val app = thread.getMethod("currentApplication").invoke(null) as? Context
                    (app?.applicationContext ?: app)?.contentResolver
                }.getOrNull()
        }
        return resolver
    }

    private fun logOnceMissing() {
        module.log(Log.WARN, TAG, "AICY_CONTEXT_UNAVAILABLE", null)
    }

    private companion object {
        const val TAG = "FlymeFreeform"
    }
}
