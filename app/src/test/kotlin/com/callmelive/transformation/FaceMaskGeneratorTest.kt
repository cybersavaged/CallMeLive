package com.callmelive.transformation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceMaskGeneratorTest {

    private val frameWidth = 480
    private val frameHeight = 480
    private val topology = TestTopology.topology

    private fun warpMesh(): FaceWarpEngine.WarpMesh {
        val engine = FaceWarpEngine(topology, listOf(FaceWidthWarp()))
        val mesh = engine.compute(
            CanonicalFace.landmarks(),
            WarpParameters(enabled = true, intensity = 0.6f, temporalSmoothing = 0f),
            frameWidth,
            frameHeight,
            faceId = 7L,
        )
        return mesh ?: error("expected a warp mesh for intensity 0.6")
    }

    private fun generate(warp: FaceWarpEngine.WarpMesh = warpMesh()): MaskMesh {
        val frame = WarpGeometry.frameFromLandmarks(
            CanonicalFace.xs, CanonicalFace.ys, topology.faceOvalLoop, frameWidth, frameHeight,
        )
        return FaceMaskGenerator(topology).generate(warp, frame, frameWidth, frameHeight)
    }

    @Test
    fun `mask extends the mesh by one ring vertex per oval contour vertex`() {
        val mask = generate()
        assertEquals(topology.meshVertexCount + FaceMeshTopology.OVAL_LENGTH, mask.vertexCount)
        assertEquals(898 + 72, mask.triangleCount)
    }

    @Test
    fun `mesh vertices are opaque and ring vertices are transparent`() {
        val mask = generate()
        for (i in 0 until mask.meshVertexCount) {
            assertEquals(1f, mask.alphas[i], 0f)
        }
        for (i in mask.meshVertexCount until mask.vertexCount) {
            assertEquals(0f, mask.alphas[i], 0f)
        }
    }

    @Test
    fun `ring vertices lie outside their displaced contour counterparts`() {
        val mask = generate()
        val frame = WarpGeometry.frameFromLandmarks(
            CanonicalFace.xs, CanonicalFace.ys, topology.faceOvalLoop, frameWidth, frameHeight,
        )
        val loop = topology.faceOvalLoop
        for (r in loop.indices) {
            val ovalIndex = loop[r]
            val ringIndex = mask.meshVertexCount + r
            val ovalDistance = kotlin.math.hypot(
                mask.positionsX[ovalIndex] * frameWidth - frame.centerX,
                mask.positionsY[ovalIndex] * frameHeight - frame.centerY,
            )
            val ringDistance = kotlin.math.hypot(
                mask.positionsX[ringIndex] * frameWidth - frame.centerX,
                mask.positionsY[ringIndex] * frameHeight - frame.centerY,
            )
            assertTrue(ringDistance > ovalDistance)
        }
    }

    @Test
    fun `ring extrudes outward from the face center along the contour`() {
        val mask = generate()
        val frame = WarpGeometry.frameFromLandmarks(
            CanonicalFace.xs, CanonicalFace.ys, topology.faceOvalLoop, frameWidth, frameHeight,
        )
        val loop = topology.faceOvalLoop
        for (r in loop.indices) {
            val ovalIndex = loop[r]
            val ringIndex = mask.meshVertexCount + r
            val outwardX = mask.positionsX[ovalIndex] * frameWidth - frame.centerX
            val outwardY = mask.positionsY[ovalIndex] * frameHeight - frame.centerY
            val ringX = mask.positionsX[ringIndex] * frameWidth - mask.positionsX[ovalIndex] * frameWidth
            val ringY = mask.positionsY[ringIndex] * frameHeight - mask.positionsY[ovalIndex] * frameHeight
            assertTrue(
                "ring vertex $r must extrude outward",
                ringX * outwardX + ringY * outwardY > 0f,
            )
        }
    }

    @Test
    fun `mask positions match the warped mesh positions`() {
        val warp = warpMesh()
        val mask = generate(warp)
        for (i in 0 until mask.meshVertexCount) {
            assertEquals(warp.displacedXs[i], mask.positionsX[i], 0f)
            assertEquals(warp.displacedYs[i], mask.positionsY[i], 0f)
            assertEquals(warp.sourceXs[i], mask.textureXs[i], 0f)
            assertEquals(warp.sourceYs[i], mask.textureYs[i], 0f)
        }
    }

    @Test
    fun `ring triangles connect contour vertices to ring vertices`() {
        val mask = generate()
        val triangles = mask.triangleIndices
        val ringTriangles = triangles.drop(898 * 3)
        for (i in ringTriangles.indices step 3) {
            val a = ringTriangles[i]
            val b = ringTriangles[i + 1]
            val c = ringTriangles[i + 2]
            // Quad-strip triangles bridge the contour and the ring: one
            // contour vertex + two ring vertices, or two contour + one ring.
            val ringCount = listOf(a, b, c).count { it >= mask.meshVertexCount }
            assertTrue("skirt triangle must touch the ring", ringCount in 1..2)
            assertTrue(
                "skirt triangle must anchor on the contour",
                listOf(a, b, c).any { it < mask.meshVertexCount },
            )
        }
    }

    @Test
    fun `feather fraction configures the ring distance`() {
        val frame = WarpGeometry.frameFromLandmarks(
            CanonicalFace.xs, CanonicalFace.ys, topology.faceOvalLoop, frameWidth, frameHeight,
        )
        val warp = warpMesh()
        val narrow = FaceMaskGenerator(topology, FaceMaskGenerator.Config(featherFraction = 0.02f))
            .generate(warp, frame, frameWidth, frameHeight)
        val wide = FaceMaskGenerator(topology, FaceMaskGenerator.Config(featherFraction = 0.3f))
            .generate(warp, frame, frameWidth, frameHeight)
        val ringIndex = narrow.meshVertexCount
        fun ringRadius(mask: MaskMesh): Float = kotlin.math.hypot(
            mask.positionsX[ringIndex] * frameWidth - frame.centerX,
            mask.positionsY[ringIndex] * frameHeight - frame.centerY,
        )
        val contour = warp.displacedXs[topology.faceOvalLoop[0]] * frameWidth to
            warp.displacedYs[topology.faceOvalLoop[0]] * frameHeight
        val contourRadius = kotlin.math.hypot(
            contour.first - frame.centerX, contour.second - frame.centerY,
        )
        assertTrue(
            "wider feather must push the ring farther from the face center",
            ringRadius(wide) > ringRadius(narrow),
        )
        assertTrue(
            "the ring must sit beyond the displaced contour",
            ringRadius(narrow) > contourRadius,
        )
    }
}
