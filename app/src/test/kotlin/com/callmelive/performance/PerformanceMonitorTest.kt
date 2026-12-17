package com.callmelive.performance

import org.junit.Assert.assertEquals
import org.junit.Test

class PerformanceMonitorTest {

    @Test
    fun `snapshot starts empty`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        val snapshot = monitor.snapshot()
        assertEquals(0, snapshot.framesDelivered)
        assertEquals(0, snapshot.framesDropped)
        assertEquals(-1L, snapshot.cameraInitMs)
        assertEquals(0.0, snapshot.cameraFps, 1e-9)
        assertEquals(0.0, snapshot.averageProcessingMs, 1e-9)
    }

    @Test
    fun `counts delivered frames`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onFrameDelivered(1_000_000L)
        monitor.onFrameDelivered(2_000_000L)
        monitor.onFrameDelivered(3_000_000L)
        assertEquals(3, monitor.snapshot().framesDelivered)
    }

    @Test
    fun `aggregates processing durations`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onFrameProcessed(5_000_000L)
        monitor.onFrameProcessed(15_000_000L)
        val snapshot = monitor.snapshot()
        assertEquals(10.0, snapshot.averageProcessingMs, 1e-9)
        assertEquals(15.0, snapshot.maxProcessingMs, 1e-9)
    }

    @Test
    fun `counts dropped frames`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onFrameDropped()
        monitor.onFrameDropped()
        assertEquals(2, monitor.snapshot().framesDropped)
    }

    @Test
    fun `records camera initialization duration`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onCameraInitialized(123L)
        assertEquals(123L, monitor.snapshot().cameraInitMs)
    }

    @Test
    fun `session duration grows on the monotonic clock after the first frame`() {
        var now = 1_000_000L
        val monitor = PerformanceMonitor(clock = { now })
        assertEquals(0.0, monitor.snapshot().sessionSeconds, 1e-9)
        monitor.onFrameDelivered(1L)
        now += 5_000_000_000L
        assertEquals(5.0, monitor.snapshot().sessionSeconds, 1e-6)
    }

    @Test
    fun `pipeline percentiles carry their sample count`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onFrameProcessed(10_000_000L)
        monitor.onFrameProcessed(20_000_000L)
        val snapshot = monitor.snapshot()
        assertEquals(2, snapshot.pipelineSampleCount)
        assertEquals(10.0, snapshot.pipelineMedianMs, 1e-9)
        assertEquals(10.0, snapshot.pipelineP95Ms, 1e-9)
    }

    @Test
    fun `gate skip level and mesh-copy stage are recorded`() {
        val monitor = PerformanceMonitor(clock = { 0L })
        monitor.onGateSkipLevel(2)
        monitor.onWarpStage(WarpStage.MESH_COPY, 250_000L)
        val snapshot = monitor.snapshot()
        assertEquals(2, snapshot.gateSkipLevel)
        assertEquals(0.25, snapshot.warp.meshCopyMedianMs, 1e-9)
    }
}
