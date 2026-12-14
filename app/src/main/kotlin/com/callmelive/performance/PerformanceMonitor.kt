package com.callmelive.performance

data class PerformanceSnapshot(
    val cameraFps: Double,
    val framesDelivered: Long,
    val framesDropped: Long,
    val averageProcessingMs: Double,
    val maxProcessingMs: Double,
    val cameraInitMs: Long,
)

class PerformanceMonitor(
    private val clock: () -> Long = System::nanoTime,
    private val fpsWindowNanos: Long = FpsMeter.DEFAULT_WINDOW_NANOS,
) {
    private val lock = Any()
    private val fpsMeter = FpsMeter(fpsWindowNanos, clock)
    private var processingTotalNanos = 0L
    private var processingMaxNanos = 0L
    private var processingSamples = 0L
    private var framesDelivered = 0L
    private var framesDropped = 0L
    private var cameraInitMs = -1L

    fun onFrameDelivered(frameTimestampNanos: Long) {
        synchronized(lock) {
            framesDelivered++
            fpsMeter.onFrame(frameTimestampNanos)
        }
    }

    fun onFrameProcessed(durationNanos: Long) {
        synchronized(lock) {
            processingTotalNanos += durationNanos
            processingSamples++
            if (durationNanos > processingMaxNanos) {
                processingMaxNanos = durationNanos
            }
        }
    }

    fun onFrameDropped() {
        synchronized(lock) {
            framesDropped++
        }
    }

    fun onCameraInitialized(durationMs: Long) {
        synchronized(lock) {
            cameraInitMs = durationMs
        }
    }

    fun snapshot(): PerformanceSnapshot = synchronized(lock) {
        PerformanceSnapshot(
            cameraFps = fpsMeter.fps(),
            framesDelivered = framesDelivered,
            framesDropped = framesDropped,
            averageProcessingMs = if (processingSamples == 0L) {
                0.0
            } else {
                processingTotalNanos / processingSamples / 1_000_000.0
            },
            maxProcessingMs = processingMaxNanos / 1_000_000.0,
            cameraInitMs = cameraInitMs,
        )
    }
}
