package com.callmelive.transformation

import com.callmelive.perception.FaceLandmarks

/**
 * Orchestrates one frame of face warping:
 *
 *  1. Derive the [FaceFrame] from the landmarks and mesh topology.
 *  2. Compute the per-vertex displacement with the selected [FaceWarpEffect].
 *  3. Apply temporal smoothing (EMA on displaced positions, identity across
 *     face changes) to suppress landmark jitter.
 *  4. Validate triangle orientation; on any flipped or degenerate triangle,
 *     deterministically shrink the displacement (bisection) until valid; if
 *     even a minimal displacement is invalid, fall back to identity.
 *
 * The engine is reusable and allocation-bounded: buffers are reused across
 * frames; the returned [WarpMesh] exposes the internal arrays and is valid
 * only until the next [compute] call (single-threaded pipeline contract).
 */
class FaceWarpEngine(
    val topology: FaceMeshTopology,
    effects: Iterable<FaceWarpEffect>,
    private val config: Config = Config(),
) {
    data class Config(
        /** Bisection factor applied to the displacement when triangles break. */
        val validationShrink: Float = 0.5f,
        /** Minimum displacement scale before falling back to identity. */
        val minValidationScale: Float = 0.02f,
        /** Maximum bisection iterations per frame. */
        val maxValidationIterations: Int = 6,
    )

    /**
     * Warped mesh for one frame. `displacedXs/Ys` are frame-normalized
     * positions of the [FaceMeshTopology.MESH_VERTEX_COUNT] mesh vertices;
     * `sourceXs/Ys` are the undeformed landmark positions (used as texture
     * coordinates by the renderers).
     */
    class WarpMesh internal constructor(
        val sourceXs: FloatArray,
        val sourceYs: FloatArray,
        val displacedXs: FloatArray,
        val displacedYs: FloatArray,
        val vertexCount: Int,
        val isIdentity: Boolean,
        val faceId: Long,
    )

    private val effectById = effects.associateBy { it.id }
    private val displacementX = FloatArray(topology.meshVertexCount)
    private val displacementY = FloatArray(topology.meshVertexCount)
    private val displacedX = FloatArray(topology.meshVertexCount)
    private val displacedY = FloatArray(topology.meshVertexCount)
    private val sourceX = FloatArray(topology.meshVertexCount)
    private val sourceY = FloatArray(topology.meshVertexCount)

    private var previousFaceId = -1L
    private var previousX = FloatArray(0)
    private var previousY = FloatArray(0)

    /**
     * Computes the warped mesh, or null when the parameters are identity or
     * the effect is unknown (no face data needed in that case).
     */
    fun compute(
        landmarks: FaceLandmarks,
        params: WarpParameters,
        frameWidth: Int,
        frameHeight: Int,
        faceId: Long,
    ): WarpMesh? {
        if (params.isIdentity) {
            resetTemporalState()
            return null
        }
        val effect = effectById[params.effect] ?: return null
        val count = minOf(landmarks.count, topology.meshVertexCount)
        for (i in 0 until count) {
            sourceX[i] = landmarks.xs[i]
            sourceY[i] = landmarks.ys[i]
        }
        val frame = WarpGeometry.frameFromLandmarks(
            landmarks.xs, landmarks.ys, topology.faceOvalLoop, frameWidth, frameHeight,
        )
        val scale = validatedScale(landmarks, effect, frame, params, frameWidth, frameHeight, count)
        if (scale <= 0f) {
            resetTemporalState()
            return null
        }
        for (i in 0 until count) {
            displacedX[i] = sourceX[i] + displacementX[i]
            displacedY[i] = sourceY[i] + displacementY[i]
        }
        val identity = isZero(displacementX, displacementY, count)
        applyTemporalSmoothing(count, faceId, params)
        return WarpMesh(
            sourceXs = sourceX,
            sourceYs = sourceY,
            displacedXs = displacedX,
            displacedYs = displacedY,
            vertexCount = count,
            isIdentity = identity,
            faceId = faceId,
        )
    }

    /** Resets temporal state (face loss / disablement). */
    fun resetTemporalState() {
        previousFaceId = -1L
        previousX = FloatArray(0)
        previousY = FloatArray(0)
    }

    private fun validatedScale(
        landmarks: FaceLandmarks,
        effect: FaceWarpEffect,
        frame: FaceFrame,
        params: WarpParameters,
        frameWidth: Int,
        frameHeight: Int,
        count: Int,
    ): Float {
        var scale = 1f
        var iterations = 0
        while (true) {
            effect.computeDisplacement(landmarks, frame, params shrunk scale, frameWidth, frameHeight, displacementX, displacementY)
            for (i in 0 until count) {
                displacedX[i] = sourceX[i] + displacementX[i]
                displacedY[i] = sourceY[i] + displacementY[i]
            }
            val broken = WarpGeometry.countBrokenTriangles(
                sourceX, sourceY, displacedX, displacedY, topology.triangleIndices,
            )
            if (broken == 0) return scale
            iterations++
            if (iterations >= config.maxValidationIterations || scale * config.validationShrink < config.minValidationScale) {
                return 0f
            }
            scale *= config.validationShrink
        }
    }

    private infix fun WarpParameters.shrunk(scale: Float): WarpParameters = copy(
        intensity = intensity * scale,
    )

    private fun applyTemporalSmoothing(count: Int, faceId: Long, params: WarpParameters) {
        val alpha = params.temporalSmoothing
        if (alpha <= 0f || faceId != previousFaceId || previousX.size < count) {
            previousFaceId = faceId
            ensurePrevious(count)
            System.arraycopy(displacedX, 0, previousX, 0, count)
            System.arraycopy(displacedY, 0, previousY, 0, count)
            return
        }
        for (i in 0 until count) {
            displacedX[i] = alpha * previousX[i] + (1f - alpha) * displacedX[i]
            displacedY[i] = alpha * previousY[i] + (1f - alpha) * displacedY[i]
        }
        System.arraycopy(displacedX, 0, previousX, 0, count)
        System.arraycopy(displacedY, 0, previousY, 0, count)
    }

    private fun ensurePrevious(count: Int) {
        if (previousX.size < count) {
            previousX = FloatArray(count)
            previousY = FloatArray(count)
        }
    }

    private fun isZero(dx: FloatArray, dy: FloatArray, count: Int): Boolean {
        for (i in 0 until count) {
            if (dx[i] != 0f || dy[i] != 0f) return false
        }
        return true
    }
}
