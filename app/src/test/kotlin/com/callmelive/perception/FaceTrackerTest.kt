package com.callmelive.perception

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceTrackerTest {

    private fun face(xMin: Float, yMin: Float, xMax: Float, yMax: Float, score: Float = 0.9f) = DetectedFace(
        boxXMin = xMin, boxYMin = yMin, boxXMax = xMax, boxYMax = yMax,
        score = score,
        keypoints = FloatArray(12),
    )

    @Test
    fun `keeps a stable identity across small motion`() {
        val tracker = FaceTracker()
        val first = tracker.update(face(0.4f, 0.4f, 0.6f, 0.6f))!!
        val second = tracker.update(face(0.41f, 0.4f, 0.61f, 0.6f))!!
        assertEquals(first.faceId, second.faceId)
        assertTrue(second.smoothedBoxXMin > first.smoothedBoxXMin)
    }

    @Test
    fun `smooths landmark box movement`() {
        val tracker = FaceTracker()
        tracker.update(face(0.4f, 0.4f, 0.6f, 0.6f))
        val state = tracker.update(face(0.5f, 0.5f, 0.7f, 0.7f))!!
        // EMA must land between the previous and new position, not jump to it.
        assertTrue(state.smoothedBoxXMin > 0.4f && state.smoothedBoxXMin < 0.5f)
    }

    @Test
    fun `coasts through a short occlusion and then loses the face`() {
        val tracker = FaceTracker()
        val acquired = tracker.update(face(0.4f, 0.4f, 0.6f, 0.6f))!!
        val coasting = tracker.update(null)!!
        assertTrue(coasting.coasting)
        assertEquals(acquired.faceId, coasting.faceId)
        var last: FaceTracker.TrackState? = coasting
        repeat(FaceTracker.Config().gracePeriodFrames) {
            last = tracker.update(null)
        }
        assertNull(last)
        assertFalse(tracker.isTracking)
    }

    @Test
    fun `recovers a new identity after loss`() {
        val tracker = FaceTracker()
        val first = tracker.update(face(0.4f, 0.4f, 0.6f, 0.6f))!!
        repeat(FaceTracker.Config().gracePeriodFrames + 1) {
            tracker.update(null)
        }
        val recovered = tracker.update(face(0.4f, 0.4f, 0.6f, 0.6f))!!
        assertTrue(recovered.faceId != first.faceId)
    }

    @Test
    fun `rejects sudden jumps to faraway detections`() {
        val tracker = FaceTracker()
        val first = tracker.update(face(0.4f, 0.4f, 0.6f, 0.6f))!!
        // Far-away match (IoU ~ 0 and jump beyond the gate): must not adopt it.
        val state = tracker.update(face(0.9f, 0.9f, 0.99f, 0.99f))!!
        assertEquals(first.faceId, state.faceId)
        assertTrue(state.coasting)
    }

    @Test
    fun `confidence decays while coasting`() {
        val tracker = FaceTracker()
        tracker.update(face(0.4f, 0.4f, 0.6f, 0.6f, score = 0.9f))
        val coasting = tracker.update(null)!!
        assertTrue(coasting.confidence < 0.9f)
        assertTrue(coasting.confidence > 0f)
    }

    @Test
    fun `returns null when no face was ever seen`() {
        val tracker = FaceTracker()
        assertNull(tracker.update(null))
    }
}
