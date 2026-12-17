package com.callmelive.performance

import org.junit.Assert.assertEquals
import org.junit.Test

class FpsMeterTest {

    @Test
    fun `reports zero fps before any frames`() {
        val meter = FpsMeter(clock = { 0L })
        assertEquals(0.0, meter.fps(), 1e-9)
    }

    @Test
    fun `reports zero fps after a single frame`() {
        val meter = FpsMeter(clock = { 0L })
        meter.onFrame(0L)
        assertEquals(0.0, meter.fps(), 1e-9)
    }

    @Test
    fun `computes fps from frame timestamps`() {
        val meter = FpsMeter(clock = { 0L })
        meter.onFrame(0L)
        meter.onFrame(33_333_333L)
        meter.onFrame(66_666_666L)
        assertEquals(30.0, meter.fps(), 0.5)
    }

    @Test
    fun `ignores samples older than the window`() {
        var now = 0L
        val meter = FpsMeter(windowNanos = 1_000_000_000L, clock = { now })
        meter.onFrame(0L)
        now = 2_000_000_000L
        meter.onFrame(now)
        assertEquals(0.0, meter.fps(), 1e-9)
    }

    @Test
    fun `reset clears samples`() {
        val meter = FpsMeter(clock = { 0L })
        meter.onFrame(0L)
        meter.onFrame(16_666_666L)
        meter.reset()
        assertEquals(0.0, meter.fps(), 1e-9)
    }
}
