package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 游戏模式静默的合流：配置只管「愿不愿意静默」，环境只管「现在是不是游戏」。
 *
 * 两种误判的代价不对称：该静默没静默＝游戏里弹一下，用户能忍；
 * 不该静默却静默＝通知永久不出声，用户会以为通知坏了。所以读不到游戏模式时按 false 走。
 */
class GameModeSilenceTest {

    @Test
    fun `配置开且在游戏里才静默`() {
        assertTrue(GameModeSilence.shouldSilence(configured = true, inGameMode = true))
    }

    @Test
    fun `配置关不静默`() {
        assertFalse(GameModeSilence.shouldSilence(configured = false, inGameMode = true))
    }

    @Test
    fun `不在游戏里不静默`() {
        assertFalse(GameModeSilence.shouldSilence(configured = true, inGameMode = false))
        assertFalse(GameModeSilence.shouldSilence(configured = false, inGameMode = false))
    }
}
