package com.callmelive.perception

import org.junit.Assert.assertEquals
import org.junit.Test

class SsdAnchorsTest {

    @Test
    fun `generates the expected 896 anchors for the short range graph`() {
        val anchors = SsdAnchors.generate()
        assertEquals(SsdAnchors.NUM_BOXES, anchors.size)
    }

    @Test
    fun `anchor centers come from a 16x16 grid and one distinct 8x8 grid`() {
        val anchors = SsdAnchors.generate()
        val distinctCenters = anchors.map { Pair(it.xCenter, it.yCenter) }.toSet()
        // The three stride-16 layers produce identical center grids.
        assertEquals(16 * 16 + 8 * 8, distinctCenters.size)
    }

    @Test
    fun `first anchor is centered in the first cell with fixed size`() {
        val anchors = SsdAnchors.generate()
        val first = anchors.first()
        assertEquals(0.5f / 16f, first.xCenter, 1e-6f)
        assertEquals(0.5f / 16f, first.yCenter, 1e-6f)
        assertEquals(1.0f, first.width, 1e-6f)
        assertEquals(1.0f, first.height, 1e-6f)
    }

    @Test
    fun `stride 16 layers contribute centers on the 8x8 grid`() {
        val anchors = SsdAnchors.generate()
        val stride16Center = anchors.first { it.xCenter == 0.5f / 8f && it.yCenter == 0.5f / 8f }
        assertEquals(1.0f, stride16Center.width, 1e-6f)
        assertEquals(1.0f, stride16Center.height, 1e-6f)
        // Two anchors per stride-16 grid position (two scales per layer).
        assertEquals(6, anchors.count { it.xCenter == 0.5f / 8f && it.yCenter == 0.5f / 8f })
    }
}
