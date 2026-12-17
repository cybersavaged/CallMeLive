package com.callmelive.performance

import com.callmelive.camera.AdaptiveFrameGate
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalGateIntegrationTest {

    @Test
    fun `thermal severe status forces skips even when the pipeline is fast`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onFrameProcessed(5_000_000L) // pipeline well within budget
        val gate = AdaptiveFrameGate(monitor, evaluationInterval = 10)
        gate.onThermalStatus(ThermalPolicy.STATUS_SEVERE)
        var passes = 0
        var total = 0
        repeat(30) {
            total++
            if (gate.shouldProcess()) passes++
        }
        // Bias 1 processes 1 of every 2 frames once the counter is running.
        assertTrue("expected thermal skips, passes=$passes of $total", passes < total)
    }

    @Test
    fun `thermal bias never loosens a load-driven skip level`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onFrameProcessed(80_000_000L) // over budget -> load skip 2
        val gate = AdaptiveFrameGate(monitor, frameBudgetMs = 33.0, evaluationInterval = 10)
        repeat(10) { gate.shouldProcess() } // evaluation with over-budget load
        gate.onThermalStatus(ThermalPolicy.STATUS_MODERATE) // bias 0 must not loosen
        var passes = 0
        repeat(6) {
            if (gate.shouldProcess()) passes++
        }
        assertTrue("expected load skips to persist, passes=$passes", passes < 6)
    }
}
