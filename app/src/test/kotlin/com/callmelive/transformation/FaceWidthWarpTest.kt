package com.callmelive.transformation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceWidthWarpTest {

    private val frameWidth = 480
    private val frameHeight = 480

    private fun params(intensity: Float, displacement: Float = 0.25f) = WarpParameters(
        enabled = true,
        effect = WarpEffectId.FACE_WIDTH,
        intensity = intensity,
        maxDisplacementFraction = displacement,
        temporalSmoothing = 0f,
    )

    private fun compute(
        intensity: Float,
        xs: FloatArray = CanonicalFace.xs,
        ys: FloatArray = CanonicalFace.ys,
        displacement: Float = 0.25f,
    ): Pair<FloatArray, FloatArray> {
        val landmarks = com.callmelive.perception.FaceLandmarks(
            xs.copyOf(), ys.copyOf(), FloatArray(CanonicalFace.COUNT), CanonicalFace.COUNT, 1f,
        )
        val frame = WarpGeometry.frameFromLandmarks(
            xs, ys, TestTopology.topology.faceOvalLoop, frameWidth, frameHeight,
        )
        val dx = FloatArray(CanonicalFace.COUNT)
        val dy = FloatArray(CanonicalFace.COUNT)
        FaceWidthWarp().computeDisplacement(landmarks, frame, params(intensity, displacement), frameWidth, frameHeight, dx, dy)
        return dx to dy
    }

    @Test
    fun `zero intensity produces the identity displacement`() {
        val (dx, dy) = compute(intensity = 0f)
        for (i in 0 until CanonicalFace.COUNT) {
            assertEquals(0f, dx[i], 0f)
            assertEquals(0f, dy[i], 0f)
        }
    }

    @Test
    fun `displacement scales monotonically with intensity`() {
        val weak = compute(intensity = 0.25f).first
        val strong = compute(intensity = 0.75f).first
        for (i in listOf(234, 454, 127, 356)) {
            assertTrue(kotlin.math.abs(strong[i]) > kotlin.math.abs(weak[i]))
        }
    }

    @Test
    fun `displacement respects the configured maximum`() {
        val displacement = 0.2f
        val (dx, dy) = compute(intensity = 1f, displacement = displacement)
        val frame = WarpGeometry.frameFromLandmarks(
            CanonicalFace.xs, CanonicalFace.ys, TestTopology.topology.faceOvalLoop, frameWidth, frameHeight,
        )
        val maxPx = displacement * frame.radiusX
        for (i in 0 until CanonicalFace.COUNT) {
            val magnitudePx = kotlin.math.hypot(dx[i] * frameWidth, dy[i] * frameHeight)
            assertTrue("vertex $i exceeded max displacement", magnitudePx <= maxPx + 1e-3f)
        }
    }

    @Test
    fun `cheeks displace outward symmetrically`() {
        val (dx, dy) = compute(intensity = 0.6f)
        assertTrue("left cheek must move left", dx[234] < 0f)
        assertTrue("right cheek must move right", dx[454] > 0f)
        assertEquals(dx[234], -dx[454], 0.05f * kotlin.math.abs(dx[454]) + 1e-4f)
        assertEquals(dy[234], dy[454], 1e-3f)
    }

    @Test
    fun `central features move far less than the contour`() {
        val (dx, _) = compute(intensity = 0.6f)
        val centerMove = kotlin.math.abs(dx[1])
        val contourMove = kotlin.math.abs(dx[234])
        assertTrue("nose tip should stay near the centerline", centerMove < 0.3f * contourMove)
    }

    @Test
    fun `displacement field is smooth across neighboring vertices`() {
        val (dx, dy) = compute(intensity = 1f)
        val topology = TestTopology.topology
        var maxJump = 0f
        for (t in 0 until topology.triangleCount) {
            val (a, b, c) = topology.triangle(t)
            for ((p, q) in listOf(a to b, b to c, c to a)) {
                val jump = kotlin.math.hypot(dx[p] - dx[q], dy[p] - dy[q])
                if (jump > maxJump) maxJump = jump
            }
        }
        // The analytic field is C1, so neighbor differences stay far below the
        // displacement itself; a tear/flip would produce jumps on the order of
        // the maximum displacement. Bound: half the max displacement.
        var maxDisplacement = 0f
        for (i in 0 until CanonicalFace.COUNT) {
            maxDisplacement = maxOf(maxDisplacement, kotlin.math.hypot(dx[i], dy[i]))
        }
        assertTrue(
            "neighboring displacement jump too large: $maxJump (max displacement $maxDisplacement)",
            maxJump < 0.5f * maxDisplacement,
        )
    }

    @Test
    fun `warp preserves triangle orientation on the canonical face`() {
        val (dx, dy) = compute(intensity = 1f)
        val topology = TestTopology.topology
        val displacedX = FloatArray(CanonicalFace.COUNT) { CanonicalFace.xs[it] + dx[it] }
        val displacedY = FloatArray(CanonicalFace.COUNT) { CanonicalFace.ys[it] + dy[it] }
        assertEquals(
            0,
            WarpGeometry.countBrokenTriangles(
                CanonicalFace.xs, CanonicalFace.ys, displacedX, displacedY, topology.triangleIndices,
            ),
        )
    }

    @Test
    fun `displacement is horizontal in face space for a rotated face`() {
        val radians = 0.6f
        val (rotatedX, rotatedY) = CanonicalFace.rotated(radians)
        val (dx, dy) = compute(intensity = 0.8f, xs = rotatedX, ys = rotatedY)
        val faceAxisX = kotlin.math.cos(radians)
        val faceAxisY = kotlin.math.sin(radians)
        for (i in 0 until CanonicalFace.COUNT) {
            val dot = dx[i] * faceAxisX + dy[i] * faceAxisY
            val magnitude = kotlin.math.hypot(dx[i], dy[i])
            if (magnitude > 1e-6f) {
                // Collinear with the face axis on either side: outward
                // displacement points along +axis on the right half and
                // -axis on the left half.
                assertTrue(
                    "vertex $i not aligned with face axis",
                    kotlin.math.abs(dot / magnitude) > 0.999f,
                )
            }
        }
    }
}
