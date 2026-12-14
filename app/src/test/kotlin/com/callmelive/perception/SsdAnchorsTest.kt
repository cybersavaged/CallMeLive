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
    fun `anchor centers come from a 16x16 grid and three 8x8 grids`() {
        val anchors = SsdAnchors.generate()
        val distinctCenters = anchors.map { Pair(it.xCenter, it.yCenter) }.toSet()
        assertEquals(16 * 16 + 3 * 8 * 8, distinctCenters.size)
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
    fun `stride 16 layer centers use 0_5 offsets in an 8x8 grid`() {
        val anchors = SsdAnchors.generate()
        val stride16Center = anchors.first { it.xCenter > 1f / 16f && it.yCenter > 1f / 16f && it.xCenter < 0.9f }
        assertEquals(0.5f / 8f, stride16Center.xCenter, 1e-6f)
    }
}
