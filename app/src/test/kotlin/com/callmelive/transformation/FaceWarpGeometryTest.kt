package com.callmelive.transformation

import com.callmelive.perception.LandmarkIndices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class WarpGeometryTest {

    private val frameWidth = 480
    private val frameHeight = 480

    private fun frameOf(xs: FloatArray, ys: FloatArray): FaceFrame =
        WarpGeometry.frameFromLandmarks(xs, ys, TestTopology.topology.faceOvalLoop, frameWidth, frameHeight)

    @Test
    fun `face frame center is near the face centroid`() {
        val frame = frameOf(CanonicalFace.xs, CanonicalFace.ys)
        assertEquals(0.438f, frame.centerX / frameWidth, 0.02f)
        assertEquals(0.5f, frame.centerY / frameHeight, 0.05f)
    }

    @Test
    fun `face frame radii cover the oval contour`() {
        val frame = frameOf(CanonicalFace.xs, CanonicalFace.ys)
        assertTrue(frame.radiusX > 0f)
        assertTrue(frame.radiusY > 0f)
        for (index in TestTopology.topology.faceOvalLoop) {
            val (u, v) = WarpGeometry.toFaceSpace(
                CanonicalFace.xs[index], CanonicalFace.ys[index], frame, frameWidth, frameHeight,
            )
            assertTrue("oval vertex $index outside normalized face space", abs(u) <= 1.001f)
            assertTrue("oval vertex $index outside normalized face space", abs(v) <= 1.001f)
        }
    }

    @Test
    fun `face space conversion is an exact inverse`() {
        val frame = frameOf(CanonicalFace.xs, CanonicalFace.ys)
        val samples = listOf(1, 13, 33, 263, 234, 454, 152, 10)
        for (index in samples) {
            val (u, v) = WarpGeometry.toFaceSpace(
                CanonicalFace.xs[index], CanonicalFace.ys[index], frame, frameWidth, frameHeight,
            )
            val (x, y) = WarpGeometry.fromFaceSpace(u, v, frame, frameWidth, frameHeight)
            assertEquals(CanonicalFace.xs[index], x, 1e-4f)
            assertEquals(CanonicalFace.ys[index], y, 1e-4f)
        }
    }

    @Test
    fun `face frame rotation follows the eye line`() {
        val radians = 0.35f
        val (rotatedX, rotatedY) = CanonicalFace.rotated(radians)
        val frame = frameOf(rotatedX, rotatedY)
        assertEquals(radians, frame.rotationRadians, 1e-3f)
    }

    @Test
    fun `rotation maps upright eye line to zero angle`() {
        val frame = frameOf(CanonicalFace.xs, CanonicalFace.ys)
        assertEquals(0f, frame.rotationRadians, 1e-4f)
    }

    @Test
    fun `broken triangle count is zero for identity positions`() {
        val topology = TestTopology.topology
        val broken = WarpGeometry.countBrokenTriangles(
            CanonicalFace.xs, CanonicalFace.ys, CanonicalFace.xs, CanonicalFace.ys, topology.triangleIndices,
        )
        assertEquals(0, broken)
    }

    @Test
    fun `broken triangle count detects a flipped triangle`() {
        val topology = TestTopology.topology
        val displacedX = CanonicalFace.xs.copyOf()
        val displacedY = CanonicalFace.ys.copyOf()
        val (a, b, c) = topology.triangle(0)
        displacedY[b] += 0.3f
        displacedY[c] += 0.3f
        val broken = WarpGeometry.countBrokenTriangles(
            CanonicalFace.xs, CanonicalFace.ys, displacedX, displacedY, topology.triangleIndices,
        )
        assertTrue(broken >= 1)
    }

    @Test
    fun `eye line indices match the documented landmarks`() {
        assertTrue(LandmarkIndices.LEFT_EYE_OUTER in 0 until FaceMeshTopology.MESH_VERTEX_COUNT)
        assertTrue(LandmarkIndices.RIGHT_EYE_OUTER in 0 until FaceMeshTopology.MESH_VERTEX_COUNT)
        assertEquals(33, LandmarkIndices.LEFT_EYE_OUTER)
        assertEquals(263, LandmarkIndices.RIGHT_EYE_OUTER)
    }
}
