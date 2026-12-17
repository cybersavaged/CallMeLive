package com.callmelive.perception

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectionDecoderTest {

    private val anchors = SsdAnchors.generate()

    /** Builds raw model output for one anchor as the real model would emit. */
    private fun rawFor(
        anchorIndex: Int,
        xCenterOffset: Float,
        yCenterOffset: Float,
        widthNorm: Float,
        heightNorm: Float,
        scoreLogit: Float,
        keypoints: List<Pair<Float, Float>> = emptyList(),
    ): Pair<FloatArray, FloatArray> {
        val rawBoxes = FloatArray(SsdAnchors.NUM_BOXES * DetectionDecoder.NUM_COORDS)
        // Unset anchors must look like real "no face" logits; a raw score of 0
        // decodes to sigmoid(0) = 0.5, which is not below the 0.5 threshold.
        val rawScores = FloatArray(SsdAnchors.NUM_BOXES) { -100f }
        val boxOffset = anchorIndex * DetectionDecoder.NUM_COORDS
        rawBoxes[boxOffset] = xCenterOffset * 128f
        rawBoxes[boxOffset + 1] = yCenterOffset * 128f
        rawBoxes[boxOffset + 2] = widthNorm * 128f
        rawBoxes[boxOffset + 3] = heightNorm * 128f
        keypoints.forEachIndexed { k, (x, y) ->
            rawBoxes[boxOffset + DetectionDecoder.KEYPOINT_OFFSET + k * 2] = x * 128f
            rawBoxes[boxOffset + DetectionDecoder.KEYPOINT_OFFSET + k * 2 + 1] = y * 128f
        }
        rawScores[anchorIndex] = scoreLogit
        return Pair(rawBoxes, rawScores)
    }

    @Test
    fun `decodes a box around its anchor center with raw offsets scaled by 128`() {
        val raw = rawFor(
            anchorIndex = 0,
            xCenterOffset = 0.0f,
            yCenterOffset = 0.0f,
            widthNorm = 0.4f,
            heightNorm = 0.4f,
            scoreLogit = 10f,
        )
        val faces = DetectionDecoder.decode(raw.first, raw.second, anchors)
        assertEquals(1, faces.size)
        val face = faces.single()
        val anchor = anchors[0]
        val expectedHalf = 0.4f / 2f
        assertEquals(anchor.xCenter - expectedHalf, face.boxXMin, 1e-4f)
        assertEquals(anchor.yCenter - expectedHalf, face.boxYMin, 1e-4f)
        assertEquals(anchor.xCenter + expectedHalf, face.boxXMax, 1e-4f)
        assertEquals(anchor.yCenter + expectedHalf, face.boxYMax, 1e-4f)
        assertTrue(face.score > 0.99f)
    }

    @Test
    fun `applies sigmoid to raw score logits`() {
        val raw = rawFor(0, 0f, 0f, 0.4f, 0.4f, scoreLogit = 0f)
        val faces = DetectionDecoder.decode(raw.first, raw.second, anchors)
        assertEquals(0.5f, faces.single().score, 1e-4f)
    }

    @Test
    fun `filters detections below the score threshold`() {
        val raw = rawFor(0, 0f, 0f, 0.4f, 0.4f, scoreLogit = -10f)
        val faces = DetectionDecoder.decode(raw.first, raw.second, anchors)
        assertTrue(faces.isEmpty())
    }

    @Test
    fun `decodes keypoints relative to the anchor`() {
        val raw = rawFor(
            anchorIndex = 100,
            xCenterOffset = 0.0f,
            yCenterOffset = 0.0f,
            widthNorm = 0.5f,
            heightNorm = 0.5f,
            scoreLogit = 5f,
            keypoints = listOf(Pair(0.01f, -0.02f), Pair(-0.01f, 0.02f)),
        )
        val faces = DetectionDecoder.decode(raw.first, raw.second, anchors)
        val face = faces.single()
        val anchor = anchors[100]
        assertEquals(anchor.xCenter + 0.01f, face.keypoints[0], 1e-4f)
        assertEquals(anchor.yCenter - 0.02f, face.keypoints[1], 1e-4f)
    }

    @Test
    fun `nms suppresses heavily overlapping lower score detections`() {
        val a = DetectionDecoder.DecodedFace(0.1f, 0.1f, 0.5f, 0.5f, 0.9f, FloatArray(12))
        val b = DetectionDecoder.DecodedFace(0.11f, 0.11f, 0.51f, 0.51f, 0.8f, FloatArray(12))
        val c = DetectionDecoder.DecodedFace(0.7f, 0.7f, 0.95f, 0.95f, 0.7f, FloatArray(12))
        val kept = DetectionDecoder.nonMaxSuppression(listOf(a, b, c), 0.3f)
        assertEquals(2, kept.size)
        assertEquals(0.9f, kept[0].score, 1e-6f)
    }

    @Test
    fun `nms keeps detections with low overlap`() {
        val a = DetectionDecoder.DecodedFace(0.1f, 0.1f, 0.5f, 0.5f, 0.9f, FloatArray(12))
        val c = DetectionDecoder.DecodedFace(0.7f, 0.7f, 0.95f, 0.95f, 0.7f, FloatArray(12))
        val kept = DetectionDecoder.nonMaxSuppression(listOf(a, c), 0.3f)
        assertEquals(2, kept.size)
    }
}
