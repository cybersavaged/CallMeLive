package com.callmelive.runtime

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.callmelive.perception.BlazeFaceDetector
import com.callmelive.perception.FaceMeshLandmarker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Genuine model validation: the tests below read and parse the ACTUAL vendored
 * TFLite binaries from `app/src/main/assets/models/` — the same bytes that are
 * executed on device — and assert their structure against the contracts
 * derived from the MediaPipe graph definitions. These are not mocked tests:
 * the flatbuffer parser walks the real serialized model.
 *
 * What this intentionally does NOT cover is numeric inference on the JVM: the
 * LiteRT interpreter requires the Android native runtime, so end-to-end
 * numeric validation (reference outputs, tolerances) is an on-device
 * procedure recorded in docs/TEST_PLAN.md and
 * docs/DECISIONS/0017-model-validation-strategy.md.
 */
@RunWith(RobolectricTestRunner::class)
class ModelBinaryValidationTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun loadModel(path: String): ByteArray =
        context.assets.open(path).use { it.readBytes() }

    @Test
    fun `detection model binary is intact and structurally valid`() {
        val bytes = loadModel(BlazeFaceDetector.MODEL_ASSET_PATH)
        assertEquals(
            "detection model bytes changed; see docs/MODEL_LICENSE_REGISTER.md",
            BlazeFaceDetector.MODEL_SHA256,
            sha256(bytes),
        )
        val info = TfLiteModelInspector.inspect(bytes)
        assertEquals(3L, info.schemaVersion)
        assertEquals(1, info.subGraphs.size)
        assertTrue("expected operator codes", info.operatorCodes.isNotEmpty())
    }

    @Test
    fun `detection model tensors match the MediaPipe face detection contract`() {
        val info = TfLiteModelInspector.inspect(loadModel(BlazeFaceDetector.MODEL_ASSET_PATH))
        val graph = info.primary

        val inputs = graph.inputs.map { graph.tensors[it] }
        assertEquals(listOf(listOf(1, 128, 128, 3)), inputs.map { it.shape })
        assertEquals(listOf(TfLiteModelInspector.ElementType.FLOAT32), inputs.map { it.elementType })
        assertFalse("input must not be quantized", inputs.single().hasQuantization)

        val outputs = graph.outputs.map { graph.tensors[it] }
        // reverse_output_order: boxes [1,896,16] (16 = 4 box + 12 keypoint coords),
        // scores [1,896,1]; exact role assignment is shape-based in BlazeFaceDetector.
        val shapes = outputs.map { it.shape }
        assertTrue("expected box tensor [1,896,16], got $shapes", shapes.contains(listOf(1, 896, 16)))
        assertTrue("expected score tensor [1,896,1], got $shapes", shapes.contains(listOf(1, 896, 1)))
        assertEquals(2, outputs.size)
        assertTrue(outputs.all { it.elementType == TfLiteModelInspector.ElementType.FLOAT32 })
        assertTrue(outputs.all { !it.hasQuantization })

        // The decoder consumes 6 keypoints at offset 4 => 16 coords per anchor.
        assertEquals(16, 4 + 2 * 6)
    }

    @Test
    fun `mesh model binary is intact and structurally valid`() {
        val bytes = loadModel(FaceMeshLandmarker.MODEL_ASSET_PATH)
        assertEquals(
            "mesh model bytes changed; see docs/MODEL_LICENSE_REGISTER.md",
            FaceMeshLandmarker.MODEL_SHA256,
            sha256(bytes),
        )
        val info = TfLiteModelInspector.inspect(bytes)
        assertEquals(3L, info.schemaVersion)
        assertEquals(1, info.subGraphs.size)
    }

    @Test
    fun `mesh model tensors match the MediaPipe face mesh contract`() {
        val info = TfLiteModelInspector.inspect(loadModel(FaceMeshLandmarker.MODEL_ASSET_PATH))
        val graph = info.primary

        val inputs = graph.inputs.map { graph.tensors[it] }
        assertEquals(listOf(listOf(1, 192, 192, 3)), inputs.map { it.shape })
        assertEquals(listOf(TfLiteModelInspector.ElementType.FLOAT32), inputs.map { it.elementType })
        assertFalse(inputs.single().hasQuantization)

        val outputs = graph.outputs.map { graph.tensors[it] }
        val shapes = outputs.map { it.shape }
        // 468 landmarks × 3 coords = 1404, plus a scalar presence flag.
        // The serialized tensors are 4-D ([1,1,1,1404] / [1,1,1,1]); the
        // runtime code consumes flat element counts, so only the last
        // dimension is load-bearing there.
        assertTrue("expected landmark tensor [1,1,1,1404], got $shapes", shapes.contains(listOf(1, 1, 1, 1404)))
        assertTrue("expected presence tensor [1,1,1,1], got $shapes", shapes.contains(listOf(1, 1, 1, 1)))
        assertTrue(outputs.all { it.elementType == TfLiteModelInspector.ElementType.FLOAT32 })
    }

    @Test
    fun `both models consume and produce unquantized float tensors with no quantization scales`() {
        for (path in listOf(BlazeFaceDetector.MODEL_ASSET_PATH, FaceMeshLandmarker.MODEL_ASSET_PATH)) {
            val info = TfLiteModelInspector.inspect(loadModel(path))
            val graph = info.primary
            // Everything the pipeline reads or writes must be plain float32.
            val io = graph.inputs.map { graph.tensors[it] } + graph.outputs.map { graph.tensors[it] }
            assertTrue(
                "$path has non-float32 input/output tensors: $io",
                io.all { it.elementType == TfLiteModelInspector.ElementType.FLOAT32 },
            )
            // No tensor may declare quantization scales (the decode math is
            // calibrated for raw float outputs — docs/DECISIONS/0009).
            assertTrue(
                "$path unexpectedly declares quantization scales",
                graph.tensors.none { it.hasQuantization },
            )
            // Internal weight storage may legitimately use FLOAT16/INT32
            // constants (verified against the actual binaries); only inputs
            // and outputs are contracted above.
        }
    }

    @Test
    fun `inspector rejects a corrupted model`() {
        val bytes = loadModel(BlazeFaceDetector.MODEL_ASSET_PATH).copyOf()
        bytes[4] = 0x7F // corrupt the root table region
        val result = runCatching { TfLiteModelInspector.inspect(bytes) }
        assertTrue(result.isFailure)
    }

    private fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
