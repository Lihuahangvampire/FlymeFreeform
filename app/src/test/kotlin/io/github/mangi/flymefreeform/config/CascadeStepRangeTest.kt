package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * @author bomo P4-E2 叠放错开幅度的量程与取值。
 *
 * 基准全部取本机真机尺寸（1440×3168、640dpi → density 4.0、屏高 **792dp**、可见高 517dp、
 * 首窗顶边 91dp、可用底边 748dp，余量 140dp）。守三件事：
 * 1. 数量越多，量程上限越低（否则「推荐值」会把窗推出屏幕）；
 * 2. `0` 永远等于推荐值，越界永远夹取，靠推荐点 3% 以内会吸附；
 * 3. 钩子侧拿真实 px 除 density 进来，算出来的 dp 乘回去必须还是推荐的那个 px 档。
 */
internal class CascadeStepRangeTest {

    private val screenHeightDp = 792

    private fun range(count: Int) = CascadeStepRange.estimate(screenHeightDp, count)

    @Test
    fun `两扇时量程由硬上限决定`() {
        // 余量 140dp 有富余，25% 硬上限（129dp）先到顶；推荐仍是可见高 12% 的 62dp。
        assertEquals(CascadeStepRange.Range(24, 129, 62), range(2))
    }

    @Test
    fun `三扇仍是推荐值`() {
        assertEquals(CascadeStepRange.Range(24, 70, 62), range(3))
    }

    @Test
    fun `四扇起量程被余量压下来`() {
        assertEquals(CascadeStepRange.Range(24, 46, 46), range(4))
    }

    @Test
    fun `五扇到十扇逐档收紧`() {
        assertEquals(35, range(5).max)
        assertEquals(28, range(6).max)
        assertEquals(24, range(7).max)
        assertEquals(24, range(10).max)
    }

    @Test
    fun `推荐数量是推荐步长还放得下的最大个数`() {
        assertEquals(3, CascadeStepRange.recommendedCount(screenHeightDp))
    }

    @Test
    fun `真实几何与估算口径一致`() {
        // 钩子侧：可见 2069px、首窗 366px、可用底边 923px、density 4.0 → 517/91/231。
        assertEquals(range(4), CascadeStepRange.of(517, 91, 231, 4))
        // 默认（0）在 4 扇下就是 46dp，乘回 density 是 184px。
        assertEquals(184, CascadeStepRange.resolve(0, range(4)) * 4)
    }

    @Test
    fun `C16 小屏按真实屏宽估算可见高`() {
        // 1240×2772 @3.5x => 354×792dp；可见高按屏宽 354*.808/.5627≈508dp。
        val range = CascadeStepRange.estimate(792, 2, displayWidthDp = 354)
        assertEquals(CascadeStepRange.Range(24, 127, 61), range)
        assertEquals(3, CascadeStepRange.recommendedCount(792, 354))
    }

    @Test
    fun `屏高未知时退化成最小档`() {
        val fallback = CascadeStepRange.estimate(0, 3)
        assertEquals(CascadeStepRange.Range(24, 24, 24), fallback)
        assertEquals(2, CascadeStepRange.recommendedCount(0))
    }

    @Test
    fun `零表示跟随推荐`() {
        assertEquals(62, CascadeStepRange.resolve(0, range(3)))
        assertEquals(46, CascadeStepRange.resolve(0, range(4)))
    }

    @Test
    fun `越界值夹到量程两端`() {
        assertEquals(70, CascadeStepRange.resolve(500, range(3)))
        assertEquals(24, CascadeStepRange.resolve(1, range(3)))
    }

    @Test
    fun `推荐点附近吸附`() {
        val range = range(3)
        // 量程 46dp → 吸附半径 max(1, 46/33) = 1dp。
        assertEquals(CascadeStepRange.snapTolerance(range), 1)
        assertEquals(62, CascadeStepRange.resolve(63, range))
        assertEquals(64, CascadeStepRange.resolve(64, range))
    }
}
