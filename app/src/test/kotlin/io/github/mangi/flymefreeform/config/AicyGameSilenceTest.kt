package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * @author bomo Aicy 静默的决策：进游戏改开关、退出还原，且必须幂等。
 *
 * 这里守的是两条不能错的事：
 * 1) 反复进出事件不能覆盖备份 —— 否则第二次进游戏会把「已经是 1」当成原值，用户永远还回不去。
 * 2) 只要备份还在、且不该静默，就必须还原 —— 进程被游戏杀掉留下的脏值得有人收拾。
 */
class AicyGameSilenceTest {

    @Test
    fun `进游戏第一次要静默`() {
        assertEquals(
            AicyGameSilence.Action.Silence,
            AicyGameSilence.decide(inGame = true, enabled = true, backup = null),
        )
    }

    @Test
    fun `已在游戏里重复触发不再备份`() {
        assertEquals(
            AicyGameSilence.Action.None,
            AicyGameSilence.decide(inGame = true, enabled = true, backup = "0"),
        )
    }

    @Test
    fun `退出游戏还原原值`() {
        assertEquals(
            AicyGameSilence.Action.Restore("0"),
            AicyGameSilence.decide(inGame = false, enabled = true, backup = "0"),
        )
    }

    @Test
    fun `关掉开关也要还原`() {
        assertEquals(
            AicyGameSilence.Action.Restore("1"),
            AicyGameSilence.decide(inGame = true, enabled = false, backup = "1"),
        )
    }

    @Test
    fun `没备份且不该静默时什么都不做`() {
        assertEquals(
            AicyGameSilence.Action.None,
            AicyGameSilence.decide(inGame = false, enabled = true, backup = null),
        )
        assertEquals(
            AicyGameSilence.Action.None,
            AicyGameSilence.decide(inGame = true, enabled = false, backup = null),
        )
    }
}
