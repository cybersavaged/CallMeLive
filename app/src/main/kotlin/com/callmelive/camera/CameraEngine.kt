package com.callmelive.camera

import android.content.Context
import android.graphics.ImageFormat
import android.os.Handler
import android.os.Looper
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

    val isRunning: Boolean
        get() = isBound

    fun currentLensFacing(): Int = lensFacing

    fun setStateListener(listener: StateListener?) {
        stateListener = listener
    }

    fun start(previewView: PreviewView) {
        if (isBound || startPending) return
        startPending = true
        notifyState(CameraEngineState.Starting)
        val startNanos = clock()
        val future = ProcessCameraProvider.getInstance(appContext)
        future.addListener({
            startPending = false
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
                analysis.setAnalyzer(mainExecutor, MetadataAnalyzer())
                val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                provider.bindToLifecycle(lifecycleOwner, selector, newPreview, analysis)
                preview = newPreview
                imageAnalysis = analysis
                isBound = true
                performanceMonitor.onCameraInitialized((clock() - startNanos) / 1_000_000L)
                notifyState(CameraEngineState.Running(lensFacing))
            } catch (e: Exception) {
                releaseUseCases()
                fail("Camera failed to start: ${e.message}", e)
            }
        }, mainExecutor)
    }

    fun stop() {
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

    private inner class MetadataAnalyzer : ImageAnalysis.Analyzer {
        override fun analyze(image: ImageProxy) {
            try {
                val frame = CameraFrame(
                    timestampNanos = image.imageInfo.timestamp,
                    rotationDegrees = image.imageInfo.rotationDegrees,
                    width = image.width,
                    height = image.height,
                    format = when (image.format) {
                        ImageFormat.YUV_420_888 -> CameraFrame.FORMAT_YUV_420_888
                        else -> CameraFrame.FORMAT_UNKNOWN
                    },
                )
                pipeline.onFrame(frame)
            } finally {
                image.close()
            }
        }
    }

    companion object {
        private const val TAG = "CameraEngine"
    }
}
