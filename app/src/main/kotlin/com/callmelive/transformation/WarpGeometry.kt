package com.callmelive.transformation

import com.callmelive.perception.LandmarkIndices
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Face-local frame of reference for one analyzed frame, derived from the mesh
 * itself (never from assumptions about face pose):
 *
 *  - center: centroid of the face-oval contour vertices,
 *  - rotation: eye-line angle (outer eye corners), identical convention to
 *    `FaceAligner` (image space, y down, positive clockwise on screen),
 *  - radii: maximum extent of the oval contour along the face-local axes.
 *
 * All values are in analysis-bitmap pixel space.
 */
class FaceFrame(
    val centerX: Float,
    val centerY: Float,
    val rotationRadians: Float,
    val radiusX: Float,
    val radiusY: Float,
)

/**
 * Deterministic, allocation-free geometry helpers for the face-warp pipeline.
 *
 * Coordinate conventions:
 *  - Landmark coordinates arrive frame-normalized in the ANALYSIS bitmap
 *    space (x right, y down, [0,1]); they are NOT display coordinates.
 *  - Face space: origin at the face center, x along the eye line, y
 *    perpendicular (toward the chin positive), normalized by the oval radii
 *    so (u, v) lie roughly in [-1, 1] on the oval.
 *  - Rotation/mirroring for display happens exclusively in the renderer
 *    (WarpViewport); geometry here never applies display transforms.
 *
 * All conversions are exact inverses, asserted by unit tests.
 */
object WarpGeometry {

    /**
     * Builds the [FaceFrame] from the 468 landmarks.
     *
     * @param ovalLoop ordered face-oval loop from [FaceMeshTopology]
     */
    fun frameFromLandmarks(
        xs: FloatArray,
        ys: FloatArray,
        ovalLoop: IntArray,
        frameWidth: Int,
        frameHeight: Int,
    ): FaceFrame {
        var cx = 0f
        var cy = 0f
        for (index in ovalLoop) {
            cx += xs[index]
            cy += ys[index]
        }
        cx = cx / ovalLoop.size * frameWidth
        cy = cy / ovalLoop.size * frameHeight

        val lx = xs[LandmarkIndices.LEFT_EYE_OUTER] * frameWidth
        val ly = ys[LandmarkIndices.LEFT_EYE_OUTER] * frameHeight
        val rx = xs[LandmarkIndices.RIGHT_EYE_OUTER] * frameWidth
        val ry = ys[LandmarkIndices.RIGHT_EYE_OUTER] * frameHeight
        val rotation = atan2(ry - ly, rx - lx)

        val c = cos(-rotation)
        val s = sin(-rotation)
        var radiusX = 1f
        var radiusY = 1f
        for (index in ovalLoop) {
            val px = xs[index] * frameWidth - cx
            val py = ys[index] * frameHeight - cy
            val ux = c * px - s * py
            val uy = s * px + c * py
            radiusX = max(radiusX, kotlin.math.abs(ux))
            radiusY = max(radiusY, kotlin.math.abs(uy))
        }
        return FaceFrame(cx, cy, rotation, radiusX, radiusY)
    }

    /** Frame-normalized point -> face-normalized (u, v). */
    fun toFaceSpace(
        x: Float,
        y: Float,
        frame: FaceFrame,
        frameWidth: Int,
        frameHeight: Int,
    ): Pair<Float, Float> {
        val px = x * frameWidth - frame.centerX
        val py = y * frameHeight - frame.centerY
        val c = cos(-frame.rotationRadians)
        val s = sin(-frame.rotationRadians)
        val ux = (c * px - s * py) / frame.radiusX
        val uy = (s * px + c * py) / frame.radiusY
        return ux to uy
    }

    /** Face-normalized (u, v) -> frame-normalized point. Exact inverse of [toFaceSpace]. */
    fun fromFaceSpace(
        u: Float,
        v: Float,
        frame: FaceFrame,
        frameWidth: Int,
        frameHeight: Int,
    ): Pair<Float, Float> {
        val (px, py) = fromFaceSpaceOffset(u * frame.radiusX, v * frame.radiusY, frame)
        return ((frame.centerX + px) / frameWidth) to ((frame.centerY + py) / frameHeight)
    }

    /**
     * Face-space offset in PIXELS -> frame-space offset in pixels. Inverse of
     * rotating a pixel offset into face space; used to map displacement
     * vectors computed in face space back onto the analysis bitmap axes.
     */
    fun fromFaceSpaceOffset(
        duPixels: Float,
        dvPixels: Float,
        frame: FaceFrame,
    ): Pair<Float, Float> {
        val c = cos(frame.rotationRadians)
        val s = sin(frame.rotationRadians)
        return (c * duPixels - s * dvPixels) to (s * duPixels + c * dvPixels)
    }

    /** Twice the signed area of a triangle (positive = counter-clockwise in y-down space). */
    fun signedAreaTwice(
        x1: Float, y1: Float,
        x2: Float, y2: Float,
        x3: Float, y3: Float,
    ): Float = (x2 - x1) * (y3 - y1) - (x3 - x1) * (y2 - y1)

    /**
     * Counts triangles whose orientation flips between the source and
     * displaced positions, plus degenerate (zero-area) triangles. A valid
     * warp must return zero.
     *
     * @param triangles mesh indices, 3 per triangle
     */
    fun countBrokenTriangles(
        sourceX: FloatArray,
        sourceY: FloatArray,
        displacedX: FloatArray,
        displacedY: FloatArray,
        triangles: IntArray,
    ): Int {
        var broken = 0
        for (t in triangles.indices step 3) {
            val a = triangles[t]
            val b = triangles[t + 1]
            val c = triangles[t + 2]
            val sourceArea = signedAreaTwice(
                sourceX[a], sourceY[a],
                sourceX[b], sourceY[b],
                sourceX[c], sourceY[c],
            )
            val displacedArea = signedAreaTwice(
                displacedX[a], displacedY[a],
                displacedX[b], displacedY[b],
                displacedX[c], displacedY[c],
            )
            if (displacedArea == 0f || sourceArea * displacedArea <= 0f) {
                broken++
            }
        }
        return broken
    }
}
