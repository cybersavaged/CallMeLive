package com.callmelive.performance

import com.callmelive.camera.AdaptiveFrameGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PerceptionMonitorTest {

    @Test
    fun `records perception stage latencies with percentiles`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onPerceptionStage(PerformanceMonitor.STAGE_DETECTION, 10_000_000L)
        monitor.onPerceptionStage(PerformanceMonitor.STAGE_DETECTION, 20_000_000L)
        monitor.onPerceptionStage(PerformanceMonitor.STAGE_LANDMARKS, 30_000_000L)
        monitor.onPerceptionStage(PerformanceMonitor.STAGE_TRACKING, 1_000_000L)
        monitor.onPerceptionTotal(50_000_000L)

        val perception = monitor.snapshot().perception
        assertEquals(10.0, perception.detectionMedianMs, 0.01)
        assertEquals(10.0, perception.detectionP95Ms, 0.01)
        assertEquals(30.0, perception.landmarkMedianMs, 0.01)
        assertEquals(1.0, perception.trackingMedianMs, 0.01)
        assertEquals(50.0, perception.perceptionTotalMedianMs, 0.01)
    }

    @Test
    fun `records confidence and face loss and recovery events`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onPerceptionConfidence(0.87f)
        monitor.onFaceLost()
        monitor.onFaceLost()
        monitor.onFaceRecovered()

        val perception = monitor.snapshot().perception
        assertEquals(0.87f, perception.confidence, 1e-6f)
        assertEquals(2L, perception.faceLosses)
        assertEquals(1L, perception.faceRecoveries)
    }

    @Test
    fun `perception status is reported verbatim`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onPerceptionStatus("unavailable")
        assertEquals("unavailable", monitor.snapshot().perception.status)
    }

    @Test
    fun `snapshot starts with idle perception`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        val perception = monitor.snapshot().perception
        assertEquals("idle", perception.status)
        assertEquals(0.0, perception.detectionMedianMs, 0.0)
        assertEquals(0L, perception.faceLosses)
    }

    @Test
    fun `clock is exposed for stage timing`() {
        var now = 0L
        val monitor = PerformanceMonitor(clock = { now })
        now = 42L
        assertEquals(42L, monitor.clockNanos())
    }
}

class AdaptiveFrameGateTest {

    @Test
    fun `passes all frames while the pipeline is fast`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onFrameProcessed(5_000_000L)
        val gate = AdaptiveFrameGate(monitor, evaluationInterval = 10)
        repeat(20) {
            assertTrue(gate.shouldProcess())
        }
    }

    @Test
    fun `skips frames when the pipeline is over budget`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onFrameProcessed(50_000_000L)
        val gate = AdaptiveFrameGate(monitor, frameBudgetMs = 33.0, evaluationInterval = 10)
        repeat(10) {
            gate.shouldProcess()
        }
        var passes = 0
        var total = 0
        repeat(30) {
            total++
            if (gate.shouldProcess()) passes++
        }
        assertTrue("expected skips, passes=$passes of $total", passes < total)
    }
}
