package com.callmelive.perception

import com.callmelive.camera.CameraFrame
import com.callmelive.pipeline.PipelineStage

/**
 * On-device face perception: detection, landmarks, alignment, temporal
 * tracking, confidence, and face-loss recovery. Implementations must run
 * entirely on-device and never retain, persist, or log pixel data.
 *
 * A perceiver consumes frames synchronously on the camera analyzer thread and
 * publishes the latest result; readers on other threads may only access the
 * published snapshot object, never frame pixels.
 */
interface FacePerceiver : PipelineStage {
    /** Latest perception output, or null when nothing has been produced yet. */
    val latestResult: FaceFrame?
}

enum class PerceptionStatus {
    /** Models loaded and running. */
    ACTIVE,

    /** Model assets or runtime unavailable; perception is inactive. */
    UNAVAILABLE,

    /** Perceiver has not observed any frame yet. */
    IDLE,
}

/** Face detected in one frame, in upright frame-normalized coordinates. */
data class DetectedFace(
    val boxXMin: Float,
    val boxYMin: Float,
    val boxXMax: Float,
    val boxYMax: Float,
    val score: Float,
    /** Detector keypoints (left eye, right eye, nose, mouth, tragions), frame-normalized. */
    val keypoints: FloatArray,
)

/** 468 mesh landmarks, frame-normalized x/y, model-space z. */
class FaceLandmarks(
    val xs: FloatArray,
    val ys: FloatArray,
    val zs: FloatArray,
    val count: Int,
    val presenceScore: Float,
)

/** Landmark indices used for alignment and region queries. */
object LandmarkIndices {
    const val LEFT_EYE_OUTER = 33
    const val RIGHT_EYE_OUTER = 263
    const val NOSE_TIP = 1
    const val MOUTH_CENTER = 13
    const val CONTOUR_START = 0
    const val CONTOUR_END = 367
    val LEFT_EYEBROW = intArrayOf(70, 63, 105, 66, 107, 46, 53, 52, 65, 55)
    val RIGHT_EYEBROW = intArrayOf(300, 293, 334, 296, 336, 276, 283, 282, 295, 285)
    val LEFT_EYE = intArrayOf(33, 7, 163, 144, 145, 153, 154, 155, 133, 173, 157, 158, 159, 160, 161, 246)
    val RIGHT_EYE = intArrayOf(263, 249, 390, 373, 374, 380, 381, 382, 362, 398, 384, 385, 386, 387, 388, 466)
    val OUTER_LIPS = intArrayOf(
        61, 146, 91, 181, 84, 17, 314, 405, 321, 375,
        291, 409, 270, 269, 267, 0, 37, 39, 40, 185,
    )
}

/**
 * Perception output for one processed frame. Immutable snapshot, safe to read
 * from any thread.
 */
data class FaceFrame(
    val timestampNanos: Long,
    val status: PerceptionStatus,
    /** True when the tracker currently holds a face identity. */
    val faceTracked: Boolean,
    val faceId: Long,
    val detection: DetectedFace?,
    val landmarks: FaceLandmarks?,
    /** Alignment crop the landmarks were computed in (frame pixel coordinates). */
    val alignmentRect: RotatedRect?,
    /** Smoothed tracking confidence in [0,1]. */
    val confidence: Float,
)

class NoopFacePerceiver(
    override val name: String = "perception",
) : FacePerceiver {
    override val latestResult: FaceFrame? = null
    override fun onFrame(frame: CameraFrame) = Unit
}
