package com.callmelive.transformation

import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Deterministic 2D embedding of the canonical 468-point face mesh, projected
 * from the same MediaPipe canonical model the topology asset was extracted
 * from (see docs/DECISIONS/0010). Upright layout: x right, y down,
 * normalized to the longer axis.
 */
object CanonicalFace {
    const val COUNT = 468

    val xs = FloatArray(COUNT)
    val ys = FloatArray(COUNT)

    init {
        val bytes = CanonicalFace::class.java
            .getResourceAsStream("/canonical_face_2d.bin")
            ?: error("canonical_face_2d.bin fixture missing from test resources")
        DataInputStream(bytes.buffered()).use { stream ->
            val raw = ByteArray(COUNT * 8)
            stream.readFully(raw)
            val buffer = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until COUNT) {
                xs[i] = buffer.float
                ys[i] = buffer.float
            }
        }
    }

    /** Face landmarks for the fixture with full presence. */
    fun landmarks() = com.callmelive.perception.FaceLandmarks(
        xs.copyOf(), ys.copyOf(), FloatArray(COUNT), COUNT, presenceScore = 1f,
    )

    /** Returns a copy of the fixture rotated by [radians] around its center (image space). */
    fun rotated(radians: Float): Pair<FloatArray, FloatArray> {
        val cx = xs.average().toFloat()
        val cy = ys.average().toFloat()
        val cos = kotlin.math.cos(radians)
        val sin = kotlin.math.sin(radians)
        val outX = FloatArray(COUNT)
        val outY = FloatArray(COUNT)
        for (i in 0 until COUNT) {
            val dx = xs[i] - cx
            val dy = ys[i] - cy
            outX[i] = cx + cos * dx - sin * dy
            outY[i] = cy + sin * dx + cos * dy
        }
        return outX to outY
    }
}
