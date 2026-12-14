package com.callmelive.runtime

import android.content.Context
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer

/**
 * Thin wrapper around a LiteRT (TensorFlow Lite) interpreter for one model.
 *
 * Runtime selection criteria (see docs/DECISIONS/0007-litert-runtime.md):
 * Apache-2.0 license, first-class Android support, offline execution,
 * CPU (XNNPACK) and GPU delegate options, small binary size, stable operator
 * coverage for the selected models, and clear commercial redistribution
 * rights. The wrapper is intentionally narrow so a different runtime
 * (ONNX Runtime Mobile, ExecuTorch) can replace it without touching
 * perception code.
 */
class LiteRtModelRunner(
    private val model: MappedByteBuffer,
    numThreads: Int = 4,
) : AutoCloseable {

    val interpreter: Interpreter = Interpreter(model, Interpreter.Options().apply {
        setNumThreads(numThreads)
    })

    val inputShape: IntArray
        get() = interpreter.getInputTensor(0).shape()

    val outputCount: Int
        get() = interpreter.outputTensorCount

    fun outputShape(index: Int): IntArray = interpreter.getOutputTensor(index).shape()

    /** Allocates a direct, native-order float buffer of [numElements] floats. */
    fun allocateFloatBuffer(numElements: Int): ByteBuffer =
        ByteBuffer.allocateDirect(numElements * 4).order(ByteOrder.nativeOrder())

    /**
     * Runs inference with preallocated output containers mapped by output
     * tensor index. Shapes must match the model's output tensors exactly.
     */
    fun run(input: ByteBuffer, outputs: Map<Int, Any>) {
        interpreter.runForMultipleInputsOutputs(arrayOf(input), outputs)
    }

    override fun close() {
        interpreter.close()
    }

    companion object {
        private const val TAG = "LiteRtModelRunner"

        /** Loads a model asset; returns null when unavailable instead of crashing. */
        fun loadMappedAsset(assetPath: String, context: Context): MappedByteBuffer? {
            return try {
                context.assets.openFd(assetPath).use { fd ->
                    java.io.FileInputStream(fd.fileDescriptor).channel.map(
                        java.nio.channels.FileChannel.MapMode.READ_ONLY,
                        fd.startOffset,
                        fd.declaredLength,
                    )
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Model asset unavailable: $assetPath (${e.message})")
                null
            }
        }
    }
}
