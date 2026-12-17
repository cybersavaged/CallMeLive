package com.callmelive.runtime

import android.content.Context
import android.os.Build
import android.util.Log
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.nnapi.NnApiDelegate
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer

/**
 * How the LiteRT interpreter should be accelerated.
 *
 * CPU is the default and the guaranteed fallback: XNNPACK-accelerated,
 * predictable latency, no vendor-specific operator gaps.
 */
enum class AccelerationMode {
    /** Multi-threaded CPU (XNNPACK). Always available; the universal fallback. */
    CPU,

    /**
     * Android NNAPI (vendor accelerators) on API 27+. Correctness is verified
     * at creation via the model contract check; any initialization failure or
     * inference error falls back to CPU for the rest of the session.
     */
    NNAPI,
}

/**
 * Thin wrapper around a LiteRT (TensorFlow Lite) interpreter for one model.
 *
 * Runtime selection criteria (see docs/DECISIONS/0008-perception-runtime-litert.md):
 * Apache-2.0 license, first-class Android support, offline execution,
 * CPU (XNNPACK) and hardware delegate options, small binary size, stable
 * operator coverage for the selected models, and clear commercial
 * redistribution rights. The wrapper is intentionally narrow so a different
 * runtime (ONNX Runtime Mobile, ExecuTorch) can replace it without touching
 * perception code.
 *
 * Acceleration policy (docs/DECISIONS/0016-acceleration-policy.md): a
 * requested hardware delegate is only used when it initializes cleanly;
 * any inference failure under the delegate permanently downgrades the runner
 * to CPU and rethrows the original error so the perceiver's per-frame error
 * handling applies. Hardware acceleration stays opt-in (never the default)
 * until measured on the physical device matrix.
 */
class LiteRtModelRunner(
    private val model: MappedByteBuffer,
    numThreads: Int = 4,
    acceleration: AccelerationMode = AccelerationMode.CPU,
) : AutoCloseable {

    /** The acceleration actually in use after creation-time fallback logic. */
    val effectiveMode: AccelerationMode
        get() = synchronized(lock) { effective }

    private val lock = Any()
    private var effective: AccelerationMode
    private var nnApiDelegate: NnApiDelegate? = null
    private var interpreter: Interpreter

    init {
        var mode = AccelerationMode.CPU
        var delegate: NnApiDelegate? = null
        var created: Interpreter? = null
        if (acceleration == AccelerationMode.NNAPI) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
                Log.i(TAG, "NNAPI requires API 27+ (device API ${Build.VERSION.SDK_INT}); using CPU")
            } else {
                try {
                    delegate = NnApiDelegate(NnApiDelegate.Options().apply { allowFp16 = false })
                    created = Interpreter(model, Interpreter.Options().apply {
                        setNumThreads(numThreads)
                        addDelegate(delegate)
                    })
                    mode = AccelerationMode.NNAPI
                } catch (t: Throwable) {
                    Log.w(TAG, "NNAPI delegate unavailable (${t.message}); using CPU")
                    delegate?.close()
                    delegate = null
                    created = null
                }
            }
        }
        if (created == null) {
            created = Interpreter(model, Interpreter.Options().apply {
                setNumThreads(numThreads)
            })
        }
        interpreter = created
        nnApiDelegate = delegate
        effective = mode
    }

    val inputShape: IntArray
        get() = interpreter.getInputTensor(0).shape()

    /** Element type name of input tensor 0, e.g. "FLOAT32" (contract checks). */
    val inputDtypeName: String
        get() = interpreter.getInputTensor(0).dataType().name()

    val outputCount: Int
        get() = interpreter.outputTensorCount

    fun outputShape(index: Int): IntArray = interpreter.getOutputTensor(index).shape()

    /** Allocates a direct, native-order float buffer of [numElements] floats. */
    fun allocateFloatBuffer(numElements: Int): ByteBuffer =
        ByteBuffer.allocateDirect(numElements * 4).order(ByteOrder.nativeOrder())

    /**
     * Runs inference with preallocated output containers mapped by output
     * tensor index. Shapes must match the model's output tensors exactly.
     * A failure under a hardware delegate permanently downgrades the runner
     * to CPU (a failing delegate is not retried: it may leave unusable state)
     * and rethrows, so the perceiver's per-frame error handling applies.
     */
    fun run(input: ByteBuffer, outputs: Map<Int, Any>) {
        try {
            interpreter.runForMultipleInputsOutputs(arrayOf(input), outputs)
        } catch (t: Throwable) {
            val wasAccelerated = synchronized(lock) {
                val wasNnapi = effective == AccelerationMode.NNAPI
                if (wasNnapi) {
                    try {
                        interpreter.close()
                        nnApiDelegate?.close()
                    } catch (closeError: Throwable) {
                        Log.w(TAG, "Delegate teardown failed: ${closeError.message}")
                    }
                    nnApiDelegate = null
                    interpreter = Interpreter(model, Interpreter.Options())
                    effective = AccelerationMode.CPU
                }
                wasNnapi
            }
            if (wasAccelerated) {
                Log.w(TAG, "Inference failed under NNAPI (${t.message}); runner downgraded to CPU")
            }
            throw t
        }
    }

    override fun close() {
        synchronized(lock) {
            interpreter.close()
            nnApiDelegate?.close()
            nnApiDelegate = null
        }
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
