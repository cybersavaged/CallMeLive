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
}
