package com.callmelive.perception

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic stress scenarios for temporal tracking under live conditions:
 * rapid head rotation, expression changes, occlusion, re-entry, multiple
 * faces, and spurious detections. Boxes are normalized [0,1] like the
 * detector output.
 */
class FaceTrackerStabilityTest {

    private fun box(cx: Float, cy: Float, w: Float = 0.3f, h: Float = 0.3f) =
        DetectedFace(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, 0.9f, FloatArray(12))

    private fun DetectedFace.copy(
        boxXMin: Float = this.boxXMin,
        boxYMin: Float = this.boxYMin,
        boxXMax: Float = this.boxXMax,
        boxYMax: Float = this.boxYMax,
        score: Float = this.score,
    ): DetectedFace = DetectedFace(boxXMin, boxYMin, boxXMax, boxYMax, score, keypoints)

    @Test
    fun `rapid head movement within the jump threshold keeps identity`() {
        val tracker = FaceTracker()
        val first = tracker.update(box(0.5f, 0.5f))!!
        // 0.1 frame-diag per frame ≈ 3 diag/s at 30 fps — fast but continuous.
        var state = tracker.update(box(0.6f, 0.5f))!!
        assertEquals(first.faceId, state.faceId)
        state = tracker.update(box(0.7f, 0.55f))!!
        assertEquals(first.faceId, state.faceId)
        assertFalse(state.coasting)
    }

    @Test
    fun `expression change resizing the box keeps identity`() {
        val tracker = FaceTracker()
        val first = tracker.update(box(0.5f, 0.5f))!!
        val state = tracker.update(box(0.5f, 0.5f, w = 0.42f, h = 0.38f))!!
        assertEquals(first.faceId, state.faceId)
        assertFalse(state.coasting)
    }

    @Test
    fun `brief occlusion coasts with decaying confidence then recovers`() {
        val tracker = FaceTracker()
        val first = tracker.update(box(0.5f, 0.5f))!!
        val coasting = tracker.update(null)!!
        assertEquals(first.faceId, coasting.faceId)
        assertTrue(coasting.coasting)
        assertTrue(coasting.confidence < first.confidence)
        val recovered = tracker.update(box(0.5f, 0.5f))!!
        assertEquals(first.faceId, recovered.faceId)
        assertFalse(recovered.coasting)
    }

    @Test
    fun `face leaving the frame ends the track and re-entry far away gets a new identity`() {
        val tracker = FaceTracker()
        val first = tracker.update(box(0.2f, 0.2f))!!
        repeat(6) { tracker.update(null) } // > grace period
        assertNull(tracker.update(null))
        val reEntry = tracker.update(box(0.8f, 0.8f))!!
        assertNotEquals(first.faceId, reEntry.faceId)
    }

    @Test
    fun `teleporting detection is rejected and cannot hijack the track`() {
        val tracker = FaceTracker()
        val first = tracker.update(box(0.5f, 0.5f))!!
        // A spurious far detection (beyond jump threshold, no IoU).
        val state = tracker.update(box(0.95f, 0.95f))!!
        assertEquals(first.faceId, state.faceId)
        assertTrue(state.coasting)
        // The tracked face reappears in place: identity continues.
        val recovered = tracker.update(box(0.5f, 0.5f))!!
        assertEquals(first.faceId, recovered.faceId)
    }

    @Test
    fun `with a live track a brighter second face cannot starve the tracked face`() {
        val tracker = FaceTracker()
        val first = tracker.update(box(0.5f, 0.5f, w = 0.2f, h = 0.2f))!!
        // Second face elsewhere, consistently higher confidence.
        repeat(10) {
            val state = tracker.update(
                listOf(
                    box(0.5f, 0.5f, w = 0.2f, h = 0.2f).copy(score = 0.6f),
                    box(0.9f, 0.1f, w = 0.2f, h = 0.2f).copy(score = 0.95f),
                ),
            )!!
            assertEquals("tracked face must keep identity despite a brighter rival", first.faceId, state.faceId)
            assertFalse(state.coasting)
        }
    }

    @Test
    fun `without a track the highest scoring detection acquires the primary face`() {
        val tracker = FaceTracker()
        val state = tracker.update(
            listOf(
                box(0.3f, 0.3f).copy(score = 0.6f),
                box(0.7f, 0.7f).copy(score = 0.95f),
            ),
        )!!
        assertEquals(0.95f, state.confidence, 1e-3f)
        // The 0.95-score face at (0.7, 0.7) must win acquisition.
        assertEquals(0.7f, (state.smoothedBoxXMin + state.smoothedBoxXMax) / 2f, 1e-3f)
    }

    @Test
    fun `matched detection is exposed for downstream alignment`() {
        val tracker = FaceTracker()
        val detected = box(0.4f, 0.4f)
        tracker.update(listOf(detected))
        assertEquals(detected, tracker.lastMatchedDetection)
        tracker.update(null)
        // Coasting keeps the last matched detection for diagnostics only.
        assertEquals(detected, tracker.lastMatchedDetection)
        repeat(6) { tracker.update(null) } // grace exceeded -> full reset
        assertNull(tracker.lastMatchedDetection)
    }
}
