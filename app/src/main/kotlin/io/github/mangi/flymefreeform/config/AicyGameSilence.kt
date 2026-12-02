/*
 * FlymeFreeform — 游戏模式下的「系统 Aicy 建议气泡」静默：只算「该做什么」，不碰 Android。
 *
 * 做法是**跟随系统自己的开关**，不是去 hook Aicy 的窗口：
 * 真机上这个开关是 `Settings.Secure` 的 `speech_assist_game_do_not_disturb`
 * （2026-12 在 PKJ110 / ColorOS 17 上用 `settings list secure` 直接读到，值为 0），
 * 语义就是「语音助手在游戏里免打扰」。我们只在进游戏时改它、退出时还原原值。
 *
 * 为什么不 hook：Aicy 气泡在 `com.coloros.floatassistant`（41MB 全混淆 + 插件式 dex），
 * 既要把那个包加进 LSPosed 作用域，又要每次开机重新适配混淆名；
 * 而系统自己就有一个「游戏里别打扰」的开关，改它可逆、可读回、不碰窗口层。
 */

package io.github.mangi.flymefreeform.config

internal object AicyGameSilence {
    /** 系统侧「语音助手游戏免打扰」（Settings.Secure）。 */
    const val KEY_GAME_DND = "speech_assist_game_do_not_disturb"

    /**
     * 我们自己记的原值（也在 Settings.Secure）。
     *
     * 放这里而不是写文件：进程被系统杀掉时文件可能写一半，而设置写入是原子的，
     * 下一次进程起来读到这份备份就能把用户原来的值还回去。
     */
    const val KEY_ORIGINAL = "flymefreeform_aicy_original_v1"

    /** 要写进 [KEY_GAME_DND] 的「静默」值。 */
    const val SILENCED = "1"

    /** 一次决策要做的动作。 */
    sealed interface Action {
        /** 什么都不用做（已经对上了）。 */
        data object None : Action

        /** 记下原值并改成静默。 */
        data object Silence : Action

        /** 把原值还回去，并清掉备份。 */
        data class Restore(
            val original: String,
        ) : Action
    }

    /**
     * @param inGame 现在是否在游戏模式。
     * @param enabled 配置是否要求静默（已含系统大类总闸）。
     * @param backup 上次记下的原值；null 表示没备份。
     *
     * 幂等：同一个状态反复调用只会得到同一个动作，不会把「静默」叠成两次备份。
     */
    fun decide(
        inGame: Boolean,
        enabled: Boolean,
        backup: String?,
    ): Action =
        when {
            enabled && inGame -> if (backup == null) Action.Silence else Action.None
            // 退出游戏、关掉开关、模块被停用：只要还留着备份就一律还原，不留脏值。
            backup != null -> Action.Restore(backup)
            else -> Action.None
        }
}
