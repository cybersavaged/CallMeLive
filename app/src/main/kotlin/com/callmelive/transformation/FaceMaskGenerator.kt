package com.callmelive.transformation

/**
 * Generated face mask for one frame: the warped 468-vertex mesh extended by
 * an outward feather ring so the face region blends into the original frame
 * instead of producing a hard cutout at the contour.
 *
 * Structure:
 *  - vertices `0 until meshVertexCount`: the mesh vertices (interior and
 *    contour), alpha 1.
 *  - vertices `meshVertexCount until vertexCount`: one ring vertex per oval
 *    contour vertex, extrapolated outward from the face center by
 *    [featherFraction] of the face radius beyond the displaced contour,
 *    alpha 0.
 *  - `triangleIndices`: mesh triangles plus a quad strip (2 triangles per
 *    oval edge) joining the contour to the ring. This strip is what creates
 *    the feather: alpha interpolates linearly from 1 at the contour to 0 at
 *    the ring in both the CPU rasterizer and the GPU shader.
 *
 * The ring follows the DISPLACED contour, so the feather moves and rotates
 * with the face; ring texture coordinates sample the ORIGINAL frame along
 * the same outward ray (extrapolated), which keeps the border pixels
 * continuous with the untouched background.
 */
class MaskMesh(
    val positionsX: FloatArray,
    val positionsY: FloatArray,
    val textureXs: FloatArray,
    val textureYs: FloatArray,
    val alphas: FloatArray,
    val triangleIndices: IntArray,
    val meshVertexCount: Int,
    val vertexCount: Int,
) {
    val triangleCount: Int = triangleIndices.size / 3

    companion object {
        const val RING_VERTEX_COUNT = FaceMeshTopology.OVAL_LENGTH
    }
}

/**
 * Reusable, allocation-bounded mask builder (single-threaded, analyzer
 * thread). Produces a [MaskMesh] whose arrays are valid until the next
 * [generate] call.
 */
class FaceMaskGenerator(
    private val topology: FaceMeshTopology,
    private val config: Config = Config(),
) {
    data class Config(
        /** Ring distance beyond the displaced contour, as a fraction of the face radius. */
        val featherFraction: Float = DEFAULT_FEATHER_FRACTION,
    )

    private val vertexCount = topology.meshVertexCount + FaceMeshTopology.OVAL_LENGTH
    private val positionsX = FloatArray(vertexCount)
    private val positionsY = FloatArray(vertexCount)
    private val textureXs = FloatArray(vertexCount)
    private val textureYs = FloatArray(vertexCount)
    private val alphas = FloatArray(vertexCount)
    private val mesh = MaskMesh(
        positionsX, positionsY, textureXs, textureYs, alphas,
        meshPlusRingTriangles(topology),
        topology.meshVertexCount,
        vertexCount,
    )

    /**
     * Generates the feathered mask from the source and displaced mesh
     * positions (frame-normalized) and the per-frame [FaceFrame].
     */
    fun generate(
        meshWarp: FaceWarpEngine.WarpMesh,
        frame: FaceFrame,
        frameWidth: Int,
        frameHeight: Int,
    ): MaskMesh {
        val meshCount = meshWarp.vertexCount
        for (i in 0 until meshCount) {
            positionsX[i] = meshWarp.displacedXs[i]
            positionsY[i] = meshWarp.displacedYs[i]
            textureXs[i] = meshWarp.sourceXs[i]
            textureYs[i] = meshWarp.sourceYs[i]
            alphas[i] = 1f
        }
        val featherPx = config.featherFraction * maxOf(frame.radiusX, frame.radiusY)
        val oval = topology.faceOvalLoop
        for (r in oval.indices) {
            val index = meshCount + r
            val ovalIndex = oval[r]
            val ox = meshWarp.displacedXs[ovalIndex] * frameWidth
            val oy = meshWarp.displacedYs[ovalIndex] * frameHeight
            var dx = ox - frame.centerX
            var dy = oy - frame.centerY
            val distance = kotlin.math.hypot(dx, dy).coerceAtLeast(1e-3f)
            dx /= distance
            dy /= distance
            positionsX[index] = (frame.centerX + dx * (distance + featherPx)) / frameWidth
            positionsY[index] = (frame.centerY + dy * (distance + featherPx)) / frameHeight
            val sx = meshWarp.sourceXs[ovalIndex] * frameWidth
            val sy = meshWarp.sourceYs[ovalIndex] * frameHeight
            var sdx = sx - frame.centerX
            var sdy = sy - frame.centerY
            val sDistance = kotlin.math.hypot(sdx, sdy).coerceAtLeast(1e-3f)
            sdx /= sDistance
            sdy /= sDistance
            textureXs[index] = (frame.centerX + sdx * (sDistance + featherPx)) / frameWidth
            textureYs[index] = (frame.centerY + sdy * (sDistance + featherPx)) / frameHeight
            alphas[index] = 0f
        }
        return mesh
    }

    /**
     * Full mask triangulation: the warped mesh triangles (alpha 1 region)
     * followed by the ring quad strip (the feather). GPU buffer budgets and
     * the CPU rasterizer both consume this single index list.
     */
    private fun meshPlusRingTriangles(topology: FaceMeshTopology): IntArray {
        val ring = ringTriangles(topology.faceOvalLoop, topology.meshVertexCount)
        val all = IntArray(topology.triangleIndices.size + ring.size)
        topology.triangleIndices.copyInto(all, 0)
        ring.copyInto(all, topology.triangleIndices.size)
        return all
    }

    /**
     * Builds the immutable ring quad-strip triangles: for oval edge
     * (a, b) with ring vertices (ra, rb): (a, ra, rb) and (a, rb, b).
     */
    fun ringTriangles(ovalLoop: IntArray, meshVertexCount: Int): IntArray {
        val triangles = IntArray(ovalLoop.size * 6)
        var o = 0
        for (i in ovalLoop.indices) {
            val a = ovalLoop[i]
            val b = ovalLoop[(i + 1) % ovalLoop.size]
            val ra = meshVertexCount + i
            val rb = meshVertexCount + (i + 1) % ovalLoop.size
            triangles[o++] = a
            triangles[o++] = ra
            triangles[o++] = rb
            triangles[o++] = a
            triangles[o++] = rb
            triangles[o++] = b
        }
        return triangles
    }

    companion object {
        const val DEFAULT_FEATHER_FRACTION = 0.10f
    }
}
