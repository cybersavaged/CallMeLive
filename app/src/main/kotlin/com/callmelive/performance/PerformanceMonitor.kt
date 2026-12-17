package com.callmelive.performance

data class PerceptionSnapshot(
    val status: String,
    val detectionMedianMs: Double,
    val detectionP95Ms: Double,
    val landmarkMedianMs: Double,
    val landmarkP95Ms: Double,
    val trackingMedianMs: Double,
    val trackingP95Ms: Double,
    val perceptionTotalMedianMs: Double,
    val perceptionTotalP95Ms: Double,
    val confidence: Float,
    val faceLosses: Long,
    val faceRecoveries: Long,
)

data class WarpPerfSnapshot(
    val geometryMedianMs: Double,
    val geometryP95Ms: Double,
    val maskMedianMs: Double,
    val maskP95Ms: Double,
    val compositeMedianMs: Double,
    val compositeP95Ms: Double,
    val copyMedianMs: Double,
    val copyP95Ms: Double,
    /** Slot-owned mesh vertex-array copy at submission (Build 004 qualification). */
    val meshCopyMedianMs: Double = 0.0,
    val meshCopyP95Ms: Double = 0.0,
) {
    companion object {
        fun idle() = WarpPerfSnapshot(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
    }
}

data class PerformanceSnapshot(
    val cameraFps: Double,
    val framesDelivered: Long,
    val framesDropped: Long,
    val averageProcessingMs: Double,
    val maxProcessingMs: Double,
    val cameraInitMs: Long,
    val perception: PerceptionSnapshot,
    val warp: WarpPerfSnapshot = WarpPerfSnapshot.idle(),
    /** Full pipeline (acquisition → compositing) latency percentiles, p50/p95. */
    val pipelineMedianMs: Double = 0.0,
    val pipelineP95Ms: Double = 0.0,
    /** Samples behind [pipelineMedianMs]/[pipelineP95Ms]; bounded by the ring capacity. */
    val pipelineSampleCount: Int = 0,
    /** Seconds since the first delivered frame; 0 when no frame was processed yet. */
    val sessionSeconds: Double = 0.0,
    /** Adaptive-gate effective skip level (0 = full rate); a backpressure indicator. */
    val gateSkipLevel: Int = 0,
    /** PowerManager.THERMAL_STATUS_* last observed, or -1 when unknown/API < 29. */
    val thermalStatus: Int = -1,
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

    private val detectionLatency = LatencyHistogram()
    private val landmarkLatency = LatencyHistogram()
    private val trackingLatency = LatencyHistogram()
    private val perceptionTotalLatency = LatencyHistogram()
    private val warpGeometryLatency = LatencyHistogram()
    private val warpMaskLatency = LatencyHistogram()
    private val warpCompositeLatency = LatencyHistogram()
    private val warpCopyLatency = LatencyHistogram()
    private val warpMeshCopyLatency = LatencyHistogram()
    private var perceptionStatus = "idle"
    private var perceptionConfidence = 0f
    private var faceLosses = 0L
    private var faceRecoveries = 0L
    private val pipelineLatency = LatencyHistogram()
    private var thermalStatus = -1
    private var gateSkipLevel = 0
    private var firstFrameNanos = -1L

    fun onFrameDelivered(frameTimestampNanos: Long) {
        synchronized(lock) {
            if (firstFrameNanos < 0L) {
                firstFrameNanos = clock()
            }
            framesDelivered++
            fpsMeter.onFrame(frameTimestampNanos)
        }
    }

    /** Records the adaptive gate's effective skip level (0 = full rate). */
    fun onGateSkipLevel(level: Int) {
        synchronized(lock) {
            gateSkipLevel = level
        }
    }

    fun onFrameProcessed(durationNanos: Long) {
        synchronized(lock) {
            processingTotalNanos += durationNanos
            processingSamples++
            if (durationNanos > processingMaxNanos) {
                processingMaxNanos = durationNanos
            }
            pipelineLatency.add(durationNanos)
        }
    }

    /** Records the current PowerManager thermal status (API 29+; -1 otherwise). */
    fun onThermalStatus(status: Int) {
        synchronized(lock) {
            thermalStatus = status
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

    fun clockNanos(): Long = clock()

    fun onPerceptionStage(stage: String, durationNanos: Long) {
        synchronized(lock) {
            when (stage) {
                STAGE_DETECTION -> detectionLatency.add(durationNanos)
                STAGE_LANDMARKS -> landmarkLatency.add(durationNanos)
                STAGE_TRACKING -> trackingLatency.add(durationNanos)
            }
        }
    }

    fun onPerceptionTotal(durationNanos: Long) {
        synchronized(lock) {
            perceptionTotalLatency.add(durationNanos)
        }
    }

    /** Records a warp-stage duration (see [WarpStage] constants). */
    fun onWarpStage(stage: String, durationNanos: Long) {
        synchronized(lock) {
            when (stage) {
                WarpStage.GEOMETRY -> warpGeometryLatency.add(durationNanos)
                WarpStage.MASK -> warpMaskLatency.add(durationNanos)
                WarpStage.COMPOSITE -> warpCompositeLatency.add(durationNanos)
                WarpStage.COPY -> warpCopyLatency.add(durationNanos)
                WarpStage.MESH_COPY -> warpMeshCopyLatency.add(durationNanos)
            }
        }
    }

    fun onPerceptionStatus(status: String) {
        synchronized(lock) {
            perceptionStatus = status
        }
    }

    fun onPerceptionConfidence(confidence: Float) {
        synchronized(lock) {
            perceptionConfidence = confidence
        }
    }

    fun onFaceLost() {
        synchronized(lock) {
            faceLosses++
        }
    }

    fun onFaceRecovered() {
        synchronized(lock) {
            faceRecoveries++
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
            perception = PerceptionSnapshot(
                status = perceptionStatus,
                detectionMedianMs = detectionLatency.medianMs(),
                detectionP95Ms = detectionLatency.p95Ms(),
                landmarkMedianMs = landmarkLatency.medianMs(),
                landmarkP95Ms = landmarkLatency.p95Ms(),
                trackingMedianMs = trackingLatency.medianMs(),
                trackingP95Ms = trackingLatency.p95Ms(),
                perceptionTotalMedianMs = perceptionTotalLatency.medianMs(),
                perceptionTotalP95Ms = perceptionTotalLatency.p95Ms(),
                confidence = perceptionConfidence,
                faceLosses = faceLosses,
                faceRecoveries = faceRecoveries,
            ),
            warp = WarpPerfSnapshot(
                geometryMedianMs = warpGeometryLatency.medianMs(),
                geometryP95Ms = warpGeometryLatency.p95Ms(),
                maskMedianMs = warpMaskLatency.medianMs(),
                maskP95Ms = warpMaskLatency.p95Ms(),
                compositeMedianMs = warpCompositeLatency.medianMs(),
                compositeP95Ms = warpCompositeLatency.p95Ms(),
                copyMedianMs = warpCopyLatency.medianMs(),
                copyP95Ms = warpCopyLatency.p95Ms(),
                meshCopyMedianMs = warpMeshCopyLatency.medianMs(),
                meshCopyP95Ms = warpMeshCopyLatency.p95Ms(),
            ),
            pipelineMedianMs = pipelineLatency.medianMs(),
            pipelineP95Ms = pipelineLatency.p95Ms(),
            pipelineSampleCount = pipelineLatency.count(),
            sessionSeconds = sessionSeconds(),
            gateSkipLevel = gateSkipLevel,
            thermalStatus = thermalStatus,
        )
    }

    /** Seconds since the first delivered frame, measured on the monitor's monotonic clock. */
    private fun sessionSeconds(): Double =
        if (firstFrameNanos < 0L) 0.0 else (clock() - firstFrameNanos) / 1_000_000_000.0

    companion object {
        const val STAGE_DETECTION = "detection"
        const val STAGE_LANDMARKS = "landmarks"
        const val STAGE_TRACKING = "tracking"
    }
}

/** Warp measurement points reported through [PerformanceMonitor.onWarpStage]. */
object WarpStage {
    const val GEOMETRY = "warp_geometry"
    const val MASK = "warp_mask"
    const val COMPOSITE = "warp_composite"
    const val COPY = "warp_copy"

    /** Slot-owned mesh vertex-array copy at submission (Build 004 qualification). */
    const val MESH_COPY = "warp_mesh_copy"
}
