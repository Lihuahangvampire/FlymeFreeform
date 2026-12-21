package io.github.mangi.flymefreeform.hook.zoom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeDragGeometryTest {

    @Test
    fun pkj110PortraitMatchesValidatedWindow() {
        val metrics = requireNotNull(
            EdgeDragGeometry.metrics(
                width = 1440,
                height = 2560,
                scale = 0.8f,
                density = 4f,
                toolbarBottom = 160,
            ),
        )
        // 4% * 1440 = 57.6 -> 57
        assertEquals(57, metrics.band)
        // max(160 + 56*4, 2560*0.12) = 384
        assertEquals(384, metrics.top)
        // 2560 - max((2560-384)*0.2, 64*4) = 2560 - 435 = 2125
        assertEquals(2125, metrics.bottom)
    }

    @Test
    fun bandClampsToPhysicalDpAtDifferentDensities() {
        val compact = requireNotNull(
            EdgeDragGeometry.metrics(
                width = 900,
                height = 1600,
                scale = 0.65f,
                density = 2f,
                toolbarBottom = 80,
            ),
        )
        // 900*0.04=36; physical 16dp -> 16*2/0.65=49; physical 8dp -> 24 -> band 36
        assertEquals(36, compact.band)

        val narrow = requireNotNull(
            EdgeDragGeometry.metrics(
                width = 720,
                height = 1280,
                scale = 0.6f,
                density = 2f,
                toolbarBottom = 80,
            ),
        )
        // 720*0.04=28; min 8*2/0.6=26 -> 28
        assertEquals(28, narrow.band)
        assertTrue(narrow.top > 0)
        assertTrue(narrow.bottom > narrow.top)
    }

    @Test
    fun landscapeUsesHeightFloorAndBottomMinimum() {
        val metrics = requireNotNull(
            EdgeDragGeometry.metrics(
                width = 1800,
                height = 1100,
                scale = 0.9f,
                density = 3f,
                toolbarBottom = 120,
            ),
        )
        // top = max(120 + 168, 132) = 288
        assertEquals(288, metrics.top)
        // bottomInset = max((1100-288)*0.2=162, 64*3=192) = 192
        assertEquals(908, metrics.bottom)
        // band = 1800*0.04=72, min=26, max=53 -> clamped to 53
        assertEquals(53, metrics.band)
    }

    @Test
    fun fallbackToolbarWhenSystemFrameHasNoHeight() {
        val metrics = requireNotNull(
            EdgeDragGeometry.metrics(
                width = 1440,
                height = 2560,
                scale = 0.8f,
                density = 4f,
                toolbarBottom = 0,
            ),
        )
        // 40dp fallback + 56dp app header = 96dp local -> 384
        assertEquals(384, metrics.top)
    }

    @Test
    fun invalidOrTooSmallWindowReturnsNull() {
        assertNull(EdgeDragGeometry.metrics(0, 1000, 1f, 3f, 120))
        assertNull(EdgeDragGeometry.metrics(1000, 0, 1f, 3f, 120))
        assertNull(EdgeDragGeometry.metrics(1000, 1000, 1f, 0f, 120))
        assertNull(EdgeDragGeometry.metrics(100, 100, 1f, 4f, 160))
    }
}