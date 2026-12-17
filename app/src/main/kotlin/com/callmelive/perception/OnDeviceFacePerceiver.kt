package com.callmelive.perception

import android.content.Context
import android.util.Log
import com.callmelive.camera.CameraFrame
import com.callmelive.performance.PerformanceMonitor
import com.callmelive.runtime.AccelerationMode
import com.callmelive.runtime.ModelRuntimeFact
import com.callmelive.runtime.ModelRuntimeFacts

/**
 * Production on-device perceiver: detection -> alignment -> landmarks ->
 * temporal tracking, all synchronous on the camera analyzer thread.
 *
 * If the model assets or the LiteRT runtime are unavailable, construction
 * degrades to an inactive perceiver that still flows metadata through the
 * pipeline and reports [PerceptionStatus.UNAVAILABLE] via diagnostics. No
 * placeholder results are ever emitted.
 */
class OnDeviceFacePerceiver(
    context: Context,
    private val monitor: PerformanceMonitor,
    override val name: String = "perception",
    numThreads: Int = 4,
    acceleration: AccelerationMode = AccelerationMode.CPU,
) : FacePerceiver {

    private val appContext = context.applicationContext
    private val requestedAcceleration = acceleration
    private val detector: BlazeFaceDetector?
    private val landmarker: FaceMeshLandmarker?
    private val tracker = FaceTracker()
    private val trackState = Any()

    @Volatile
    override var latestResult: FaceFrame? = null
        private set

    val status: PerceptionStatus
        get() = when {
            detector != null && landmarker != null -> PerceptionStatus.ACTIVE
            else -> PerceptionStatus.UNAVAILABLE
        }

    /**
     * Build 004 evidence block for the device-validation report: verified
     * model binaries and the acceleration genuinely in use. Null while the
     * runtime is UNAVAILABLE (nothing was initialized, so there is nothing
     * honest to report).
     */
    val modelFacts: ModelRuntimeFacts?
        get() {
            val d = detector ?: return null
            val l = landmarker ?: return null
            return ModelRuntimeFacts(
                requestedAcceleration = requestedAcceleration,
                models = listOf(
                    ModelRuntimeFact(
                        name = "face_detection_short_range",
                        assetPath = BlazeFaceDetector.MODEL_ASSET_PATH,
                        sha256 = d.modelSha256,
                        contractVerified = d.contractVerified,
                        effectiveAcceleration = d.effectiveAcceleration,
                    ),
                    ModelRuntimeFact(
                        name = "face_landmark",
                        assetPath = FaceMeshLandmarker.MODEL_ASSET_PATH,
                        sha256 = l.modelSha256,
                        contractVerified = l.contractVerified,
                        effectiveAcceleration = l.effectiveAcceleration,
                    ),
                ),
            )
        }

    init {
        var loadedDetector: BlazeFaceDetector? = null
        var loadedLandmarker: FaceMeshLandmarker? = null
        try {
            loadedDetector = BlazeFaceDetector.create(appContext, numThreads, acceleration)
            loadedLandmarker = FaceMeshLandmarker.create(appContext, numThreads, acceleration)
        } catch (t: Throwable) {
            Log.w(TAG, "Perception models unavailable: ${t.message}")
        }
        if (loadedDetector == null || loadedLandmarker == null) {
            loadedDetector?.close()
            loadedLandmarker?.close()
            loadedDetector = null
            loadedLandmarker = null
        }
        detector = loadedDetector
        landmarker = loadedLandmarker
    }

    override fun onFrame(frame: CameraFrame) {
        val pixels = frame.pixels
        if (detector == null || landmarker == null || pixels == null) {
            return
        }
        if (!pixels.isUsable()) {
            return
        }
        val upright = pixels.bitmap
        val frameWidth = upright.width
        val frameHeight = upright.height

        val totalStart = monitor.clockNanos()
        val detectionStart = totalStart
        val detections = try {
            detector.detect(upright, frame.rotationDegrees)
        } catch (t: Throwable) {
            Log.w(TAG, "Detection failed: ${t.message}")
            emptyList()
        }
        val detectionEnd = monitor.clockNanos()

        val tracked = tracker.update(detections)
        // Only a geometrically-matched detection (not a coasting placeholder,
        // not a jump-rejected far face) is a valid alignment/landmark source.
        val best = if (tracked != null && !tracked.coasting) tracker.lastMatchedDetection else null
        val trackEnd = monitor.clockNanos()

        var landmarks: FaceLandmarks? = null
        var alignmentRect: RotatedRect? = null
        if (tracked != null && !tracked.coasting && best != null) {
            val roi = FaceAligner.roiFromDetection(best, frameWidth, frameHeight)
            alignmentRect = roi
            val landmarkStart = trackEnd
            landmarks = try {
                landmarker.landmarks(upright, roi, frameWidth, frameHeight)?.landmarks
            } catch (t: Throwable) {
                Log.w(TAG, "Landmark inference failed: ${t.message}")
                null
            }
            val landmarkEnd = monitor.clockNanos()
            monitor.onPerceptionStage(PERCEPTION_STAGE_LANDMARKS, landmarkEnd - landmarkStart)
        }

        monitor.onPerceptionStage(PERCEPTION_STAGE_DETECTION, detectionEnd - detectionStart)
        monitor.onPerceptionStage(PERCEPTION_STAGE_TRACKING, trackEnd - detectionEnd)
        monitor.onPerceptionTotal(monitor.clockNanos() - totalStart)

        publishResult(frame, tracked, best, landmarks, alignmentRect)
    }

    private fun publishResult(
        frame: CameraFrame,
        tracked: FaceTracker.TrackState?,
        detection: DetectedFace?,
        landmarks: FaceLandmarks?,
        alignmentRect: RotatedRect?,
    ) {
        val previous = latestResult
        val faceTracked = tracked != null
        if (previous != null && previous.faceTracked && !faceTracked) {
            monitor.onFaceLost()
        }
        if (previous != null && !previous.faceTracked && faceTracked) {
            monitor.onFaceRecovered()
        }
        val result = FaceFrame(
            timestampNanos = frame.timestampNanos,
            status = PerceptionStatus.ACTIVE,
            faceTracked = faceTracked,
            faceId = tracked?.faceId ?: -1L,
            detection = detection,
            landmarks = landmarks,
            alignmentRect = alignmentRect,
            confidence = tracked?.confidence ?: 0f,
        )
        latestResult = result
        monitor.onPerceptionConfidence(result.confidence)
    }

    fun close() {
        detector?.close()
        landmarker?.close()
    }

    companion object {
        private const val TAG = "OnDeviceFacePerceiver"
        const val PERCEPTION_STAGE_DETECTION = "detection"
        const val PERCEPTION_STAGE_LANDMARKS = "landmarks"
        const val PERCEPTION_STAGE_TRACKING = "tracking"
    }
}
