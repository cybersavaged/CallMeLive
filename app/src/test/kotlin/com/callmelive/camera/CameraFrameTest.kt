package com.callmelive.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraFrameTest {

    @Test
    fun `portrait frame is not landscape`() {
        val frame = CameraFrame(1L, 90, 480, 640, CameraFrame.FORMAT_YUV_420_888)
        assertFalse(frame.isLandscape)
    }

    @Test
    fun `landscape frame is landscape`() {
        val frame = CameraFrame(1L, 0, 640, 480, CameraFrame.FORMAT_YUV_420_888)
        assertTrue(frame.isLandscape)
    }
}
