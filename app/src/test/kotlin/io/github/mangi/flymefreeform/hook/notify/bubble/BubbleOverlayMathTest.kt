package io.github.mangi.flymefreeform.hook.notify.bubble

import io.github.mangi.flymefreeform.config.BubbleV4Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BubbleOverlayMathTest {
    private val screen = BubbleScreen(width = 1080, height = 2400, safeTop = 80f, safeBottom = 60f)

    private fun source(key: String): BubbleSource {
        val item =
            BubbleItem(
                identityKey = key,
                packageName = key,
                userId = 0,
                notificationKey = "n-$key",
                payload = BubblePayload(appName = key, title = "T", body = "B", icon = null),
                contentIntent = null,
            )
        return BubbleSource(key = key, packageName = key, userId = 0, appName = key, icon = null, items = listOf(item))
    }

    private fun metrics(
        iconDp: Int = BubbleV4Settings.DEFAULT_DOCK_ICON_SIZE_DP,
        spacing: Int = BubbleV4Settings.DEFAULT_ICON_SPACING_PERCENT,
        anchorPercent: Int = BubbleV4Settings.DEFAULT_DOCK_ANCHOR_PERCENT,
        onLeft: Boolean = false,
        density: Float = 3f,
    ): BubbleMetrics =
        BubbleOverlayMath.metrics(
            density = density,
            iconSizeDp = iconDp,
            spacingPercent = spacing,
            screen = screen,
            anchorPercent = anchorPercent,
            onLeft = onLeft,
            motion = true,
        )

    @Test
    fun metricsUses1Point2ContainerAndAnchorPercent() {
        val m = metrics(iconDp = 52, density = 3f, anchorPercent = 78)
        assertEquals(156f, m.iconSize, 0.01f)
        assertEquals(187.2f, m.container, 0.01f)
        assertEquals((m.container - m.iconSize) / 2f, m.pad, 0.01f)
        assertEquals(screen.height * 0.78f, m.anchorY, 0.01f)
        assertEquals(156f * 1.5f, m.step, 0.01f)
    }

    @Test
    fun metricsSpacingSignControlsStepAndNegativeAllowsOverlap() {
        val mBase = metrics(iconDp = 50, spacing = 0, density = 2f)
        assertEquals(mBase.iconSize, mBase.step, 0.01f)
        val mPlus = metrics(iconDp = 50, spacing = 50, density = 2f)
        assertEquals(mPlus.iconSize * 1.5f, mPlus.step, 0.01f)
        val mNeg = metrics(iconDp = 50, spacing = -50, density = 2f)
        assertEquals(mNeg.iconSize * 0.5f, mNeg.step, 0.01f)
        assertTrue(mNeg.step < mNeg.iconSize)
    }

    @Test
    fun anchorIsClampedIntoUsableScreen() {
        val low = metrics(anchorPercent = BubbleV4Settings.MIN_DOCK_ANCHOR_PERCENT)
        val high = metrics(anchorPercent = BubbleV4Settings.MAX_DOCK_ANCHOR_PERCENT)
        assertTrue(low.anchorY >= screen.safeTop + low.container / 2f - 0.01f)
        assertTrue(high.anchorY <= screen.height - screen.safeBottom - high.container / 2f + 0.01f)
    }

    @Test
    fun hintBarKeepsRightInsetAndIconOnRightForRightEdge() {
        val m = metrics(iconDp = 50, density = 2f)
        val bar = BubbleOverlayMath.barFrame(m, screen, "a")
        assertEquals(600f, bar.width, 0.01f)
        assertEquals(128f, bar.height, 0.01f)
        assertEquals(1080f - 36f, bar.right, 0.01f)
        assertEquals(m.anchorY, bar.centerY, 0.01f)
        val icon = bar.icons.getValue("a")
        assertEquals(bar.right - 28f - icon.size, icon.left, 0.01f)
        assertEquals(1f, icon.alpha, 0f)
        assertEquals(BubbleOverlayMath.BAR_RADIUS_DP * 2f, bar.radiusTR, 0.01f)
    }

    @Test
    fun hintEnterStartFrameIsSmallerBelowAnchorAndTransparent() {
        val m = metrics()
        val start = BubbleOverlayMath.hintEnterStartFrame(m, screen, "a")
        assertEquals(m.barHeight, start.width, 0.01f)
        assertEquals(m.barHeight, start.height, 0.01f)
        assertEquals(BubbleOverlayMath.HINT_ENTER_SCALE, start.scale, 0.001f)
        assertEquals(BubbleOverlayMath.HINT_ENTER_TRANSLATE_DP * m.density, start.translateY, 0.01f)
        assertEquals(0f, start.containerAlpha, 0f)
    }

    @Test
    fun edgeFrameRevealsExactlyOneThirdAtTheScreenEdge() {
        val m = metrics(onLeft = false)
        val right = BubbleOverlayMath.edgeFrame(m, screen, listOf(source("a")))
        assertEquals(m.container / 3f, 1080f - right.left, 0.01f)
        assertEquals(1080f, right.left + m.container / 3f, 0.01f)
        assertEquals(0f, right.radiusTR, 0.01f)
        assertEquals(0f, right.radiusBR, 0.01f)
        assertTrue(right.radiusTL > 0f && right.radiusBL > 0f)
        assertEquals(0f, right.edgeLayersAlpha, 0f)

        val left = BubbleOverlayMath.edgeFrame(m.copy(onLeft = true), screen, listOf(source("a")))
        assertEquals(m.container / 3f, left.right, 0.01f)
        assertEquals(0f, left.radiusTL, 0.01f)
        assertEquals(0f, left.radiusBL, 0.01f)
        assertTrue(left.radiusTR > 0f && left.radiusBR > 0f)
    }

    @Test
    fun edgeFrameOnlyShowsFirstIconAndAddsStackLayersForMoreSources() {
        val m = metrics()
        val edge = BubbleOverlayMath.edgeFrame(m, screen, listOf(source("a"), source("b"), source("c")))
        assertEquals(3, edge.icons.size)
        assertEquals(1f, edge.icons.getValue("a").alpha, 0f)
        assertEquals(0f, edge.icons.getValue("b").alpha, 0f)
        assertEquals(0f, edge.icons.getValue("c").alpha, 0f)
        val first = edge.icons.getValue("a")
        val second = edge.icons.getValue("b")
        assertEquals(first.left, second.left, 0.01f)
        assertEquals(first.top, second.top, 0.01f)
        assertEquals(1f, edge.edgeLayersAlpha, 0f)
    }

    @Test
    fun expandedFrameGrowsUpwardWithFixedBottomAndRightEdge() {
        val m = metrics(iconDp = 52, spacing = 50, density = 3f, anchorPercent = 78)
        val list = listOf(source("a"), source("b"), source("c"))
        val expanded = BubbleOverlayMath.expandedFrame(m, screen, list)
        assertEquals(1080f, expanded.right, 0.01f)
        assertEquals(screen.width - m.container, expanded.left, 0.01f)
        assertEquals(m.anchorY + m.container / 2f, expanded.bottom, 0.01f)
        val expectedHeight = m.container + 2 * m.step
        assertEquals(expectedHeight, expanded.height, 0.01f)
        assertEquals(expanded.bottom - expectedHeight, expanded.top, 0.01f)

        val ia = expanded.icons.getValue("a")
        val ib = expanded.icons.getValue("b")
        val ic = expanded.icons.getValue("c")
        assertEquals(m.iconSize, ia.size, 0.01f)
        assertEquals(m.iconSize, ib.size, 0.01f)
        assertEquals(expanded.right - m.pad, ia.right, 0.01f)
        assertEquals(ia.right, ib.right, 0.01f)
        assertTrue(ib.bottom <= ia.top)
        assertTrue(ic.bottom <= ib.top)
        assertEquals(m.step, ia.top - ib.top, 0.01f)
        assertEquals(m.step, ib.top - ic.top, 0.01f)
        assertEquals(m.anchorY - m.iconSize / 2f, ia.top, 0.01f)
    }

    @Test
    fun expandedFrameMirrorsToLeftEdgeWithoutChangingVerticalOrder() {
        val m = metrics(onLeft = true, density = 3f)
        val list = listOf(source("a"), source("b"))
        val e = BubbleOverlayMath.expandedFrame(m, screen, list)
        assertEquals(0f, e.left, 0.01f)
        assertEquals(m.container, e.right, 0.01f)
        assertEquals(0f, e.radiusTL, 0.01f)
        assertTrue(e.icons.getValue("b").top < e.icons.getValue("a").top)
    }

    @Test
    fun lerpFrameMovesAddedIconsTogetherWithDiffusion() {
        val m = metrics()
        val from = BubbleOverlayMath.edgeFrame(m, screen, listOf(source("a"), source("b")))
        val to = BubbleOverlayMath.expandedFrame(m, screen, listOf(source("a"), source("b")))
        val t0 = BubbleOverlayMath.lerpFrame(from, to, 0f)
        val mid = BubbleOverlayMath.lerpFrame(from, to, 0.5f)
        val t1 = BubbleOverlayMath.lerpFrame(from, to, 1f)

        assertEquals(from.left, t0.left, 0.01f)
        assertEquals(from.icons.getValue("a").left, t0.icons.getValue("b").left, 0.01f)
        assertEquals(0f, t0.icons.getValue("b").alpha, 0.01f)

        assertEquals(to.left, t1.left, 0.01f)
        assertEquals(to.icons.getValue("a").left, t1.icons.getValue("a").left, 0.01f)
        assertEquals(to.icons.getValue("b").top, t1.icons.getValue("b").top, 0.01f)
        assertEquals(1f, t1.icons.getValue("b").alpha, 0.01f)

        assertEquals(mid.icons.getValue("a").left, mid.icons.getValue("b").left, 0.01f)
        assertTrue(mid.icons.getValue("b").top < mid.icons.getValue("a").top)
        assertTrue(mid.icons.getValue("b").alpha > 0f)
        assertTrue(mid.left < from.left && mid.left > to.left)
        assertTrue(mid.top > to.top)
    }

    @Test
    fun lerpFrameFadesOutRemovedIconWhileKeepingRemainingOne() {
        val m = metrics()
        val a = source("a")
        val b = source("b")
        val three = BubbleOverlayMath.expandedFrame(m, screen, listOf(b, a, b.copy(key = "c", packageName = "c")))
        val one = BubbleOverlayMath.expandedFrame(m, screen, listOf(b))
        val mid = BubbleOverlayMath.lerpFrame(three, one, 0.5f)
        assertTrue(mid.icons.containsKey("a"))
        assertTrue(mid.icons.getValue("a").alpha < 1f)
        assertEquals(1f, mid.icons.getValue("b").alpha, 0.01f)
        val end = BubbleOverlayMath.lerpFrame(three, one, 1f)
        assertFalse(end.icons.getValue("a").alpha > 0.01f)
        assertEquals(one.top, end.top, 0.01f)
    }

    @Test
    fun growEaseHitsEndpointsAndIsMonotonic() {
        assertEquals(0f, BubbleOverlayMath.easeGrow(0f), 1e-4f)
        assertEquals(1f, BubbleOverlayMath.easeGrow(1f), 1e-4f)
        var last = 0f
        for (i in 1..20) {
            val v = BubbleOverlayMath.easeGrow(i / 20f)
            assertTrue(v + 1e-4f >= last)
            last = v
        }
        assertTrue(abs(BubbleOverlayMath.easeGrow(0.5f) - 0.5f) > 0.05f)
    }
}