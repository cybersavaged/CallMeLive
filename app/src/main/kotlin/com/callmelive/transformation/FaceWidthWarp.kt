package com.callmelive.transformation

import com.callmelive.perception.FaceLandmarks

/**
 * Face-width deformation (Build 003 first effect).
 *
 * Algorithm (documented in docs/ARCHITECTURE.md, "Face width warp"):
 *
 *  1. Every mesh vertex is expressed in face-normalized coordinates (u, v)
 *     of the [FaceFrame]: u along the eye line, v toward the chin, both
 *     normalized by the oval radii, so the oval contour lies near |u| = 1 or
 *     |v| = 1.
 *  2. The displacement is purely horizontal in face space:
 *         du = u * lateral(u) * band(v) * amount
 *     where
 *         amount = intensity * maxDisplacementFraction * radiusX
 *  3. lateral(u) ramps smoothly from 0 at the centerline (nose, mouth center
 *     and philtrum are preserved) to 1 toward the contour.
 *  4. band(v) weights the vertical profile: full strength across the cheeks,
 *     tapering to 0 at the top of the forehead and near the chin bottom, so
 *     the deformation reads as face width rather than whole-head scaling.
 *  5. The face-space displacement is rotated back into frame space, giving a
 *     smooth displacement field with no discontinuities between neighbors
 *     (all factors are C1-continuous analytic functions).
 *
 * Positive intensity widens the face; the field is odd-symmetric in u, so a
 * mirrored face produces a mirrored deformation (tested).
 */
class FaceWidthWarp : FaceWarpEffect {

    override val id = WarpEffectId.FACE_WIDTH

    override fun computeDisplacement(
        landmarks: FaceLandmarks,
        frame: FaceFrame,
        params: WarpParameters,
        frameWidth: Int,
        frameHeight: Int,
        outDx: FloatArray,
        outDy: FloatArray,
    ) {
        val amount = params.intensity * params.maxDisplacementFraction * frame.radiusX
        if (amount == 0f) {
            outDx.fill(0f, 0, landmarks.count)
            outDy.fill(0f, 0, landmarks.count)
            return
        }
        for (i in 0 until landmarks.count) {
            val (u, v) = WarpGeometry.toFaceSpace(landmarks.xs[i], landmarks.ys[i], frame, frameWidth, frameHeight)
            val lateral = lateralWeight(u)
            val band = verticalBand(v)
            val du = u * lateral * band * amount
            val dv = 0f
            val (dxNorm, dyNorm) = rotateToFrame(du, dv, frame, frameWidth, frameHeight)
            outDx[i] = dxNorm
            outDy[i] = dyNorm
        }
    }

    /** Smooth 0 -> 1 ramp from the facial centerline outward. */
    private fun lateralWeight(u: Float): Float {
        val a = kotlin.math.abs(u)
        return smoothstep(CENTER_KEEP_U, OUTER_FULL_U, a)
    }

    /** Vertical profile: 0 on the forehead top and chin bottom, 1 on the cheeks. */
    private fun verticalBand(v: Float): Float {
        val belowBrows = smoothstep(FOREHEAD_TOP_V, CHEEK_TOP_V, v)
        val aboveChin = 1f - smoothstep(CHEEK_BOTTOM_V, CHIN_BOTTOM_V, v)
        return belowBrows * aboveChin
    }

    private fun rotateToFrame(
        du: Float,
        dv: Float,
        frame: FaceFrame,
        frameWidth: Int,
        frameHeight: Int,
    ): Pair<Float, Float> {
        val (px, py) = WarpGeometry.fromFaceSpaceOffset(du, dv, frame)
        return (px / frameWidth) to (py / frameHeight)
    }

    internal fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    companion object {
        /** |u| below which central features are fully preserved. */
        const val CENTER_KEEP_U = 0.15f

        /** |u| at and beyond which the full displacement is applied. */
        const val OUTER_FULL_U = 0.55f

        /** v at the top of the forehead (band start). */
        const val FOREHEAD_TOP_V = -1.05f

        /** v below which the cheeks are at full strength. */
        const val CHEEK_TOP_V = -0.30f

        /** v where the jaw taper begins. */
        const val CHEEK_BOTTOM_V = 0.60f

        /** v where the band reaches zero (chin bottom). */
        const val CHIN_BOTTOM_V = 1.05f
    }
}
