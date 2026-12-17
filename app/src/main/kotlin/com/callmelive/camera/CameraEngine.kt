package com.callmelive.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.callmelive.pipeline.FramePipeline
import com.callmelive.performance.PerformanceMonitor
import java.util.concurrent.Executor

sealed interface CameraEngineState {
    data object Idle : CameraEngineState
    data object Starting : CameraEngineState
    data class Running(val lensFacing: Int) : CameraEngineState
    data class Error(val message: String, val cause: Throwable? = null) : CameraEngineState
}

class CameraEngine(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val pipeline: FramePipeline,
    private val performanceMonitor: PerformanceMonitor,
    private val clock: () -> Long = System::nanoTime,
) {
    fun interface StateListener {
        fun onStateChanged(state: CameraEngineState)
    }

    private val appContext = context.applicationContext
    private val mainExecutor: Executor = ContextCompat.getMainExecutor(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var stateListener: StateListener? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var lensFacing = CameraSelector.LENS_FACING_FRONT
    private var isBound = false
    private var startPending = false
    private var analyzerThread: HandlerThread? = null
    private var released = false

    private val frameGate = AdaptiveFrameGate(performanceMonitor)
    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null

    /** Registers a thermal listener (API 29+) feeding the adaptive gate. */
    private fun registerThermalListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        if (thermalListener != null) return
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val listener = PowerManager.OnThermalStatusChangedListener { status ->
            frameGate.onThermalStatus(status)
        }
        try {
            powerManager.addThermalStatusListener(mainExecutor, listener)
            thermalListener = listener
            frameGate.onThermalStatus(powerManager.currentThermalStatus)
        } catch (e: Exception) {
            Log.w(TAG, "Thermal listener unavailable: ${e.message}")
        }
    }

    private fun unregisterThermalListener() {
        val listener = thermalListener ?: return
        thermalListener = null
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        try {
            (appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.removeThermalStatusListener(listener)
        } catch (e: Exception) {
            Log.w(TAG, "Thermal listener removal failed: ${e.message}")
        }
    }

    val isRunning: Boolean
        get() = isBound

    fun currentLensFacing(): Int = lensFacing

    fun setStateListener(listener: StateListener?) {
        stateListener = listener
    }

    fun start(previewView: PreviewView) {
        if (released || isBound || startPending) return
        startPending = true
        notifyState(CameraEngineState.Starting)
        val startNanos = clock()
        val future = ProcessCameraProvider.getInstance(appContext)
        future.addListener({
            startPending = false
            if (released) return@addListener
            val provider = try {
                future.get()
            } catch (e: Exception) {
                fail("Camera provider unavailable: ${e.message}", e)
                return@addListener
            }
            cameraProvider = provider
            try {
                provider.unbindAll()
                val newPreview = Preview.Builder().build()
                newPreview.setSurfaceProvider(previewView.surfaceProvider)
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()
                analysis.setAnalyzer(analysisExecutor(), FrameAnalyzer())
                val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                provider.bindToLifecycle(lifecycleOwner, selector, newPreview, analysis)
                preview = newPreview
                imageAnalysis = analysis
                isBound = true
                registerThermalListener()
                performanceMonitor.onCameraInitialized((clock() - startNanos) / 1_000_000L)
                notifyState(CameraEngineState.Running(lensFacing))
            } catch (e: Exception) {
                releaseUseCases()
                fail("Camera failed to start: ${e.message}", e)
            }
        }, mainExecutor)
    }

    fun stop() {
        unregisterThermalListener()
        releaseUseCases()
        notifyState(CameraEngineState.Idle)
    }

    fun switchCamera(previewView: PreviewView) {
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
            CameraSelector.LENS_FACING_BACK
        } else {
            CameraSelector.LENS_FACING_FRONT
        }
        if (!isBound) return
        releaseUseCases()
        start(previewView)
    }

    /**
     * Full teardown for activity destruction: unbinds use cases and stops the
     * analyzer thread. The engine is unusable afterwards.
     */
    fun release() {
        released = true
        unregisterThermalListener()
        releaseUseCases()
        analyzerThread?.quitSafely()
        analyzerThread = null
    }

    private fun analysisExecutor(): Executor {
        if (analyzerThread == null) {
            analyzerThread = HandlerThread("callmelive-analysis").apply { start() }
        }
        val handler = Handler(analyzerThread!!.looper)
        return HandlerExecutor(handler)
    }

    private fun releaseUseCases() {
        try {
            cameraProvider?.unbindAll()
        } catch (e: Exception) {
            Log.w(TAG, "unbindAll failed during release", e)
        }
        preview = null
        imageAnalysis = null
        cameraProvider = null
        isBound = false
    }

    private fun fail(message: String, cause: Throwable?) {
        Log.w(TAG, message, cause)
        notifyState(CameraEngineState.Error(message, cause))
    }

    private fun notifyState(state: CameraEngineState) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            stateListener?.onStateChanged(state)
        } else {
            mainHandler.post { stateListener?.onStateChanged(state) }
        }
    }

    /**
     * Converts the delivered YUV_420_888 ImageProxy into an owned, reusable
     * [PixelFrame] and dispatches it through the pipeline.
     *
     * Buffer ownership:
     *  - ImageProxy plane bytes are COPIED into thread-owned arrays first;
     *    the ImageProxy is closed in a finally block and never touched after.
     *  - The ARGB [Bitmap] is reused across frames and confined to this single
     *    analyzer thread. Pipeline dispatch is synchronous, so consumers never
     *    race the next frame overwrite (see [PixelFrame]).
     */
    private inner class FrameAnalyzer : ImageAnalysis.Analyzer {
        private var currentPixels: PixelFrame? = null
        private var reusedBitmap: Bitmap? = null
        private var argb: IntArray = IntArray(0)
        private val sourceArrays = arrayOfNulls<ByteArray>(3)
        private val compactArrays = arrayOfNulls<ByteArray>(3)

        override fun analyze(image: ImageProxy) {
            try {
                if (!frameGate.shouldProcess()) {
                    performanceMonitor.onFrameDropped()
                    return
                }
                if (image.format != ImageFormat.YUV_420_888) return
                val frameBitmap = copyToArgbBitmap(image) ?: return
                val pixelFrame = PixelFrame(frameBitmap, image.width, image.height)
                currentPixels = pixelFrame
                val frame = CameraFrame(
                    timestampNanos = image.imageInfo.timestamp,
                    rotationDegrees = image.imageInfo.rotationDegrees,
                    width = image.width,
                    height = image.height,
                    format = CameraFrame.FORMAT_YUV_420_888,
                    pixels = pixelFrame,
                    lensFacing = lensFacing,
                )
                pipeline.onFrame(frame)
            } finally {
                currentPixels?.invalidate()
                currentPixels = null
                image.close()
            }
        }

        private fun copyToArgbBitmap(image: ImageProxy): Bitmap? {
            val width = image.width
            val height = image.height
            if (image.planes.size < 3) return null
            return try {
                val y = compactPlane(image, 0, width, height)
                val chromaWidth = (width + 1) / 2
                val chromaHeight = (height + 1) / 2
                val u = compactPlane(image, 1, chromaWidth, chromaHeight)
                val v = compactPlane(image, 2, chromaWidth, chromaHeight)
                if (argb.size < width * height) argb = IntArray(width * height)
                YuvToRgbConverter.yuv420ToArgb(y, u, v, width, height, argb)
                var bitmap = reusedBitmap
                if (bitmap == null || bitmap.width != width || bitmap.height != height) {
                    bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    reusedBitmap = bitmap
                }
                bitmap.setPixels(argb, 0, width, 0, 0, width, height)
                bitmap
            } catch (e: Exception) {
                Log.w(TAG, "Frame conversion failed", e)
                null
            }
        }

        private fun compactPlane(image: ImageProxy, index: Int, planeWidth: Int, planeHeight: Int): YuvPlane {
            val plane = image.planes[index]
            val buffer = plane.buffer
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            var compact = compactArrays[index]
            if (compact == null || compact.size < planeWidth * planeHeight) {
                compact = ByteArray(planeWidth * planeHeight)
                compactArrays[index] = compact
            }
            var source = sourceArrays[index]
            val needed = rowStride * (planeHeight + 1)
            if (source == null || source.size < needed) {
                source = ByteArray(needed)
                sourceArrays[index] = source
            }
            val readable = minOf(buffer.remaining(), source.size)
            buffer.get(source, 0, readable)
            YuvToRgbConverter.copyPlane(source, rowStride, pixelStride, planeWidth, planeHeight, compact)
            return YuvPlane(compact, planeWidth, 1)
        }
    }

    private class HandlerExecutor(private val handler: Handler) : Executor {
        override fun execute(command: Runnable) {
            handler.post(command)
        }
    }

    companion object {
        private const val TAG = "CameraEngine"
    }
}
