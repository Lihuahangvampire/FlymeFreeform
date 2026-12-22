package io.github.mangi.flymefreeform.hook.notify

import io.github.mangi.flymefreeform.config.ModulePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** @author bomo 状态栏滚动条位置/字号跨分辨率几何自测。 */
class TickerLayoutTest {

    private val barHeight = 139f // ColorOS 16 / 560dpi 实测状态栏高度
    private val ascent = -36.5f
    private val descent = 9f

    @Test
    fun defaultPercentCentersLineBoxInStatusBar() {
        val centered = barHeight / 2f - (ascent + descent) / 2f
        val actual =
            TickerLayout.baselineFor(
                barHeight = barHeight,
                ascent = ascent,
                descent = descent,
                positionPercent = ModulePreferences.DEFAULT_STATUS_SCROLL_POSITION,
            )
        assertEquals(centered, actual, 0.001f)
        // 行框中心 = 基线 + (ascent + descent) / 2，应居状态栏中线。
        assertEquals(barHeight / 2f, actual + (ascent + descent) / 2f, 0.001f)
    }

    @Test
    fun endpointsCoverBottomToTopOfStatusBar() {
        val bottom =
            TickerLayout.baselineFor(barHeight, ascent, descent, 0)
        val top =
            TickerLayout.baselineFor(barHeight, ascent, descent, 100)

        // 0%：字形底部正好贴状态栏底边；100%：字形顶部正好贴状态栏顶边。
        assertEquals(barHeight, bottom + descent, 0.001f)
        assertEquals(0f, top + ascent, 0.001f)
        assertTrue(bottom > top)
    }

    @Test
    fun positionIsMonotonicBottomToTop() {
        val samples =
            listOf(0, 25, 50, 75, 100).map {
                TickerLayout.baselineFor(barHeight, ascent, descent, it)
            }
        for (index in 1 until samples.size) {
            assertTrue("baseline should move upward", samples[index] < samples[index - 1])
        }
    }

    @Test
    fun differentBarHeightsKeepDefaultCentered() {
        // 不同分辨率/密度的状态栏：120px@3x、150px@3.5x、96px@2.75x。
        for (height in listOf(120f, 150f, 96f)) {
            val baseline = TickerLayout.baselineFor(height, ascent, descent, 50)
            assertEquals(height / 2f, baseline + (ascent + descent) / 2f, 0.001f)
        }
    }

    @Test
    fun oversizedFontDpDoesNotExceedStatusBarHeight() {
        // 与设置页一致：139px / 3.5x 约 40dp，字号到上限时按状态栏高度 139px 封顶。
        assertEquals(40, TickerLayout.maxFontDp(139, 3.5f))
        val defaultPx = TickerLayout.fontSizePx(12, 3.5f, 139)
        assertEquals(42f, defaultPx, 0.001f)

        val maxPx = TickerLayout.fontSizePx(999, 3.5f, 139)
        assertEquals(139f, maxPx, 0.001f)

        val tinyBarPx = TickerLayout.fontSizePx(20, 3.5f, 32)
        assertEquals(32f, tinyBarPx, 0.001f)
    }

    @Test
    fun fontSliderMaxAdaptsToDifferentStatusBarHeights() {
        // 不同分辨率/密度的常见状态栏高度：120px@3x=40dp，150px@3.5x≈43dp，96px@2.75x≈35dp。
        assertEquals(40, TickerLayout.maxFontDp(120, 3.0f))
        assertEquals(43, TickerLayout.maxFontDp(150, 3.5f))
        assertEquals(35, TickerLayout.maxFontDp(96, 2.75f))
    }

    @Test
    fun tooTallTextFallsBackToTopBaselineInsteadOfNegativeInfinity() {
        val baseline =
            TickerLayout.baselineFor(
                barHeight = 40f,
                ascent = -80f,
                descent = 20f,
                positionPercent = 50,
            )
        assertEquals(80f, baseline, 0.001f)
    }
}