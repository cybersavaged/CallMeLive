package com.callmelive.perception

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Temporal face tracking on top of per-frame detections.
 *
 * Responsibilities:
 *  - stable identity for the primary face within a session,
 *  - exponential smoothing of box and confidence to suppress jitter,
 *  - jump protection against spurious detector matches far from the track,
 *  - coasting through short occlusions (grace period) with decayed confidence,
 *  - loss detection and recovery when the face reappears.
 *
 * Single-threaded by contract: called from the perception (analyzer) thread.
 */
class FaceTracker(
    private val config: Config = Config(),
) {
    data class Config(
        val iouMatchThreshold: Float = 0.25f,
        val maxJumpFraction: Float = 0.35f,
        val gracePeriodFrames: Int = 5,
        val smoothAlpha: Float = 0.4f,
        val confidenceAlpha: Float = 0.3f,
    )

    /** Public per-frame tracking result. */
    data class TrackState(
        val faceId: Long,
        val smoothedBoxXMin: Float,
        val smoothedBoxYMin: Float,
        val smoothedBoxXMax: Float,
        val smoothedBoxYMax: Float,
        val confidence: Float,
        val coasting: Boolean,
    )

    private var faceIdCounter = 0L
    private var activeId = -1L
    private var smoothed: FloatArray? = null
    private var confidence = 0f
    private var lostFrames = 0

    /** The detection matched in the most recent [update] call, if any. */
    var lastMatchedDetection: DetectedFace? = null
        private set

    val isTracking: Boolean
        get() = activeId >= 0

    /**
     * Updates the track with this frame's best detection (may be null).
     * Returns the current track state, or null when no face is held.
     */
    fun update(detection: DetectedFace?): TrackState? = update(if (detection == null) emptyList() else listOf(detection))

    /**
     * Updates the track from this frame's detections.
     *
     * Selection is geometrically consistent: while a track is held, the
     * detection that best overlaps the track (highest IoU) is followed, so a
     * second, brighter-scoring face entering the frame cannot starve the
     * tracked face (its own detection would otherwise be discarded every
     * frame until the grace period expired). Without a track, the
     * highest-scoring detection acquires the primary face (MVP: one face).
     */
    fun update(detections: List<DetectedFace>): TrackState? {
        val detection = selectDetection(detections)
        // The last genuinely matched detection survives coasting frames (a
        // null/empty update must not erase it); only reset() clears it.
        if (detection != null) {
            lastMatchedDetection = detection
        }
        if (detection == null) {
            return onMissingDetection()
        }
        val box = floatArrayOf(
            detection.boxXMin,
            detection.boxYMin,
            detection.boxXMax,
            detection.boxYMax,
        )
        val current = smoothed
        if (current == null) {
            return startTrack(box, detection.score)
        }
        val iou = iou(current, box)
        val jump = jumpDistance(current, box)
        if (iou < config.iouMatchThreshold && jump > config.maxJumpFraction) {
            // Sudden far-away detection: not the tracked face. Coast briefly,
            // then start a new identity if it keeps being there.
            return onMissingDetection()
        }
        lostFrames = 0
        for (i in current.indices) {
            current[i] = current[i] + config.smoothAlpha * (box[i] - current[i])
        }
        confidence += config.confidenceAlpha * (detection.score - confidence)
        return TrackState(activeId, current[0], current[1], current[2], current[3], confidence, coasting = false)
    }

    private fun selectDetection(detections: List<DetectedFace>): DetectedFace? {
        if (detections.isEmpty()) return null
        val current = smoothed ?: return detections.maxByOrNull { it.score }
        return detections.maxByOrNull { detection ->
            iou(
                current,
                floatArrayOf(detection.boxXMin, detection.boxYMin, detection.boxXMax, detection.boxYMax),
            )
        }
    }

    private fun onMissingDetection(): TrackState? {
        val current = smoothed ?: return null
        lostFrames++
        confidence *= 0.85f
        if (lostFrames > config.gracePeriodFrames) {
            reset()
            return null
        }
        return TrackState(activeId, current[0], current[1], current[2], current[3], confidence, coasting = true)
    }

    private fun startTrack(box: FloatArray, score: Float): TrackState {
        faceIdCounter++
        activeId = faceIdCounter
        smoothed = box.copyOf()
        confidence = score
        lostFrames = 0
        return TrackState(activeId, box[0], box[1], box[2], box[3], confidence, coasting = false)
    }

    fun reset() {
        activeId = -1L
        smoothed = null
        confidence = 0f
        lostFrames = 0
        lastMatchedDetection = null
    }

    private fun iou(a: FloatArray, b: FloatArray): Float {
        val xMin = maxOf(a[0], b[0])
        val yMin = maxOf(a[1], b[1])
        val xMax = minOf(a[2], b[2])
        val yMax = minOf(a[3], b[3])
        val intersection = maxOf(0f, xMax - xMin) * maxOf(0f, yMax - yMin)
        if (intersection <= 0f) return 0f
        val areaA = (a[2] - a[0]) * (a[3] - a[1])
        val areaB = (b[2] - b[0]) * (b[3] - b[1])
        return intersection / (areaA + areaB - intersection)
    }

    private fun jumpDistance(a: FloatArray, b: FloatArray): Float {
        val centerAx = (a[0] + a[2]) / 2f
        val centerAy = (a[1] + a[3]) / 2f
        val centerBx = (b[0] + b[2]) / 2f
        val centerBy = (b[1] + b[3]) / 2f
        return abs(hypot(centerBx - centerAx, centerBy - centerAy))
    }
}
