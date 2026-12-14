package com.callmelive.transformation

import com.callmelive.camera.CameraFrame
import com.callmelive.performance.PerformanceMonitor
import com.callmelive.performance.WarpStage
import com.callmelive.perception.FacePerceiver

/**
 * Transformation output for one frame, valid ONLY during the synchronous
 * pipeline dispatch that produced it (same lifetime rules as [CameraFrame]
 * pixels: the referenced [MaskMesh] arrays are reused by the next frame).
 */
class WarpPlan(
    val timestampNanos: Long,
    val frameWidth: Int,
    val frameHeight: Int,
    val rotationDegrees: Int,
    /** True when the frame comes from the front lens and must be mirrored for display. */
    val mirrored: Boolean,
    val mesh: MaskMesh,
    val faceFrame: FaceFrame,
)

/**
 * Reads current parameters atomically; implemented by the UI-facing
 * controller so parameter changes never require pipeline re-wiring.
 */
fun interface WarpParametersProvider {
    fun get(): WarpParameters
}

/**
 * Face transformation pipeline stage (Build 003).
 *
 * Runs synchronously on the analyzer thread after perception. Uses the
 * perception result of the SAME dispatch (never a stale snapshot), computes
 * the warped mesh and feather mask, and publishes a [WarpPlan] for the
 * compositing/rendering stages.
 *
 * Safety rules:
 *  - identity parameters, missing face, missing landmarks, or a degenerate
 *    warp all produce NO plan (identity output);
 *  - frame pixels are only checked for validity, never retained;
 *  - all timing is reported to [PerformanceMonitor] (warp stages).
 */
class FaceWarpStage(
    private val perceiver: FacePerceiver,
    private val engine: FaceWarpEngine,
    private val maskGenerator: FaceMaskGenerator,
    private val parameters: WarpParametersProvider,
    private val monitor: PerformanceMonitor,
    override val name: String = "transformation",
) : FaceTransformer, WarpPlanSource {

    @Volatile
    override var latestPlan: WarpPlan? = null
        private set

    val isActive: Boolean
        get() = latestPlan != null

    override fun onFrame(frame: CameraFrame) {
        latestPlan = null
        val params = parameters.get()
        if (params.isIdentity) {
            engine.resetTemporalState()
            return
        }
        val pixels = frame.pixels
        if (pixels == null || !pixels.isUsable()) return
        val result = perceiver.latestResult ?: return
        val landmarks = result.landmarks ?: return
        if (!result.faceTracked) {
            engine.resetTemporalState()
            return
        }
        val start = monitor.clockNanos()
        val mesh = engine.compute(
            landmarks, params, pixels.width, pixels.height, result.faceId,
        ) ?: return
        val geometryEnd = monitor.clockNanos()
        val faceFrame = WarpGeometry.frameFromLandmarks(
            landmarks.xs, landmarks.ys, engine.topology.faceOvalLoop, pixels.width, pixels.height,
        )
        val plan = WarpPlan(
            timestampNanos = frame.timestampNanos,
            frameWidth = pixels.width,
            frameHeight = pixels.height,
            rotationDegrees = frame.rotationDegrees,
            mirrored = frame.isFrontLens,
            mesh = maskGenerator.generate(mesh, faceFrame, pixels.width, pixels.height),
            faceFrame = faceFrame,
        )
        val maskEnd = monitor.clockNanos()
        monitor.onWarpStage(WarpStage.GEOMETRY, geometryEnd - start)
        monitor.onWarpStage(WarpStage.MASK, maskEnd - geometryEnd)
        latestPlan = plan
    }
}
