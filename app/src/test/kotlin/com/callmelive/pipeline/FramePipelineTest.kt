package com.callmelive.pipeline

import com.callmelive.camera.CameraFrame
import com.callmelive.performance.PerformanceMonitor
import org.junit.Assert.assertEquals
import org.junit.Test

class FramePipelineTest {

    private class RecordingStage(override val name: String) : PipelineStage {
        val frames = mutableListOf<CameraFrame>()
        override fun onFrame(frame: CameraFrame) {
            frames.add(frame)
        }
    }

    private fun testFrame() = CameraFrame(
        timestampNanos = 42L,
        rotationDegrees = 90,
        width = 640,
        height = 480,
        format = CameraFrame.FORMAT_YUV_420_888,
    )

    @Test
    fun `delivers frames to every stage in registration order`() {
        val first = RecordingStage("perception")
        val second = RecordingStage("transformation")
        val third = RecordingStage("compositing")
        val monitor = PerformanceMonitor(clock = { 0L })
        val pipeline = FramePipeline(listOf(first, second, third), monitor)

        pipeline.onFrame(testFrame())

        assertEquals(listOf("perception", "transformation", "compositing"), pipeline.stageNames())
        assertEquals(1, first.frames.size)
        assertEquals(1, second.frames.size)
        assertEquals(1, third.frames.size)
        assertEquals(1, monitor.snapshot().framesDelivered)
    }

    @Test
    fun `delivered frame metadata is preserved`() {
        val stage = RecordingStage("perception")
        val pipeline = FramePipeline(listOf(stage), PerformanceMonitor(clock = { 0L }))

        pipeline.onFrame(testFrame())

        val delivered = stage.frames.single()
        assertEquals(42L, delivered.timestampNanos)
        assertEquals(90, delivered.rotationDegrees)
        assertEquals(640, delivered.width)
        assertEquals(480, delivered.height)
        assertEquals(CameraFrame.FORMAT_YUV_420_888, delivered.format)
    }

    @Test
    fun `stage order constant matches the documented pipeline`() {
        assertEquals(
            listOf("acquisition", "perception", "transformation", "compositing", "rendering"),
            PipelineContract.STAGE_ORDER,
        )
    }
}
