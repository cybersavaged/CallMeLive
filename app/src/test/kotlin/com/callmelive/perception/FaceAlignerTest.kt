package com.callmelive.perception

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class FaceAlignerTest {

    @Test
    fun `roi is scaled by 1_5 and squared along the long side`() {
        val face = DetectedFace(
            boxXMin = 0.2f, boxYMin = 0.2f, boxXMax = 0.4f, boxYMax = 0.35f,
            score = 0.9f,
            keypoints = floatArrayOf(0.25f, 0.25f, 0.35f, 0.25f, 0.3f, 0.3f, 0f, 0f, 0f, 0f, 0f, 0f),
        )
        val roi = FaceAligner.roiFromDetection(face, 640, 480)
        val expectedWidth = 0.2f * 640 * FaceAligner.ROI_SCALE
        val expectedHeight = 0.15f * 480 * FaceAligner.ROI_SCALE
        val expectedSide = maxOf(expectedWidth, expectedHeight)
        assertEquals(expectedSide, roi.width, 1e-3f)
        assertEquals(expectedSide, roi.height, 1e-3f)
        assertEquals(0.3f * 640, roi.centerX, 1e-3f)
        assertEquals(0.275f * 480, roi.centerY, 1e-3f)
    }

    @Test
    fun `rotation equals the eye line angle in image space`() {
        val angle = 0.2f
        val leftEye = Pair(300f, 200f)
        val rightEye = Pair(
            leftEye.first + cos(angle) * 60f,
            leftEye.second + sin(angle) * 60f,
        )
        val face = DetectedFace(
            boxXMin = 0.3f, boxYMin = 0.3f, boxXMax = 0.7f, boxYMax = 0.7f,
            score = 0.9f,
            keypoints = floatArrayOf(
                leftEye.first / 640f, leftEye.second / 480f,
                rightEye.first / 640f, rightEye.second / 480f,
                0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f,
            ),
        )
        val roi = FaceAligner.roiFromDetection(face, 640, 480)
        assertEquals(angle, roi.rotationRadians, 1e-3f)
    }
}
