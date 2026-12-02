package io.github.mangi.flymefreeform.config

/**
 * @author bomo 游戏模式下要不要静默某个组件：配置与「此刻是不是游戏模式」的合流点。
 *
 * 只做一次与运算，但值得单独拎出来：
 * - 组件侧（气泡 / 建议）拿到的只是一个 Boolean，判定错了就会在游戏里弹东西，很难在真机上一眼发现；
 * - 这样它能被离线单测覆盖，不必为此装一台机器。
 *
 * 读不到游戏模式时按 **false**（当作不在游戏）处理：宁可多弹一次，也不要因为读失败而让通知永久沉默。
 */
internal object GameModeSilence {

    fun shouldSilence(configured: Boolean, inGameMode: Boolean): Boolean = configured && inGameMode
}
