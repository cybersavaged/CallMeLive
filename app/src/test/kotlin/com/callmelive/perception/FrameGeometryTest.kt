package com.callmelive.perception

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameGeometryTest {

    @Test
    fun `letterbox projection maps the tensor center back to the frame center`() {
        val (fx, fy) = FrameGeometry.letterboxToFrame(0.5f, 0.5f, 640, 480, 128, 128f / 640f)
        assertEquals(0.5f, fx, 1e-4f)
        assertEquals(0.5f, fy, 1e-4f)
    }

    @Test
    fun `letterbox projection inverts the forward letterbox placement`() {
        val frameWidth = 640
        val frameHeight = 480
        val scale = 128f / frameWidth
        val tensorX = (320 * scale + (128 - frameWidth * scale) / 2f) / 128f
        val tensorY = (240 * scale + (128 - frameHeight * scale) / 2f) / 128f
        val (fx, fy) = FrameGeometry.letterboxToFrame(tensorX, tensorY, frameWidth, frameHeight, 128, scale)
        assertEquals(0.5f, fx, 1e-4f)
        assertEquals(0.5f, fy, 1e-4f)
    }

    @Test
    fun `crop mapping is the exact inverse of the frame to crop mapping`() {
        val rect = RotatedRect(centerX = 320f, centerY = 240f, width = 200f, height = 200f, rotationRadians = 0.4f)
        val (cropX, cropY) = FrameGeometry.frameToCropNormalized(0.55f, 0.6f, rect, 640, 480)
        val (backX, backY) = FrameGeometry.cropNormalizedToFrame(cropX, cropY, rect, 640, 480)
        assertEquals(0.55f, backX, 1e-4f)
        assertEquals(0.6f, backY, 1e-4f)
    }

    @Test
    fun `eye line becomes horizontal in the aligned crop`() {
        val angle = 0.3f
        val leftEyeX = 300f
        val leftEyeY = 200f
        val rightEyeX = leftEyeX + kotlin.math.cos(angle) * 80f
        val rightEyeY = leftEyeY + kotlin.math.sin(angle) * 80f
        val rect = RotatedRect(
            centerX = (leftEyeX + rightEyeX) / 2f,
            centerY = (leftEyeY + rightEyeY) / 2f,
            width = 200f,
            height = 200f,
            rotationRadians = angle,
        )
        val (cropLx, cropLy) = FrameGeometry.frameToCropNormalized(
            leftEyeX / 640f, leftEyeY / 480f, rect, 640, 480,
        )
        val (cropRx, cropRy) = FrameGeometry.frameToCropNormalized(
            rightEyeX / 640f, rightEyeY / 480f, rect, 640, 480,
        )
        assertEquals(cropLy, cropRy, 1e-3f)
        assertEquals(0.5f, cropLy, 1e-3f)
        assertTrue(cropRx > cropLx)
    }
}
