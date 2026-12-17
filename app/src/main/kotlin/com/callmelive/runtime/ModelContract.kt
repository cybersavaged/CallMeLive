package com.callmelive.runtime

import org.tensorflow.lite.DataType
import java.nio.ByteBuffer
import java.security.MessageDigest

/**
 * Verifies a [LiteRtModelRunner] against the model contract established by
 * docs/MODEL_LICENSE_REGISTER.md and the MediaPipe graph definitions.
 *
 * Two layers of genuine validation:
 *  1. Binary integrity — SHA-256 of the loaded model bytes must equal the
 *     recorded provenance pin, so a swapped or corrupted asset is rejected
 *     before inference rather than producing garbage.
 *  2. Interpreter contract — the actual input/output tensor shapes and
 *     element types reported by the LiteRT runtime must match the expected
 *     values, so a decode-math/runtime mismatch degrades to UNAVAILABLE
 *     instead of silently wrong results.
 *
 * Both checks run once at model creation (cheap: a 0.2/2.4 MB digest and a
 * few shape reads) and never per frame.
 */
object ModelContract {

    data class Expectation(
        val sha256: String,
        val inputShape: IntArray,
        /** At least one output tensor must match each of these shapes. */
        val requiredOutputShapes: List<IntArray>,
    )

    /** Returns null when the model satisfies the contract, else a reason string. */
    fun violation(model: ByteBuffer, runner: LiteRtModelRunner, expected: Expectation): String? {
        val digest = sha256(model)
        if (!digest.equals(expected.sha256, ignoreCase = true)) {
            return "model integrity mismatch: sha256 $digest != ${expected.sha256}"
        }
        val input = runner.interpreter.getInputTensor(0)
        if (!input.shape().contentEquals(expected.inputShape)) {
            return "input shape ${input.shape().contentToString()} != ${expected.inputShape.contentToString()}"
        }
        if (input.dataType() != DataType.FLOAT32) {
            return "input dtype ${input.dataType()} != FLOAT32"
        }
        val outputShapes = (0 until runner.outputCount).map { runner.outputShape(it).toList() }
        for (required in expected.requiredOutputShapes) {
            if (outputShapes.none { it == required.toList() }) {
                return "missing output tensor ${required.contentToString()}; found $outputShapes"
            }
        }
        return null
    }

    fun sha256(buffer: ByteBuffer): String {
        val duplicate = buffer.duplicate()
        duplicate.rewind()
        val digest = MessageDigest.getInstance("SHA-256")
        val chunk = ByteArray(64 * 1024)
        while (duplicate.hasRemaining()) {
            val toRead = minOf(chunk.size, duplicate.remaining())
            duplicate.get(chunk, 0, toRead)
            digest.update(chunk, 0, toRead)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
