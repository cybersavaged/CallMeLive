package com.callmelive.pipeline

import com.callmelive.camera.CameraFrame
import com.callmelive.performance.PerformanceMonitor

interface PipelineStage {
    val name: String
    fun onFrame(frame: CameraFrame)
}

class FramePipeline(
    stages: List<PipelineStage>,
    private val monitor: PerformanceMonitor,
    private val clock: () -> Long = System::nanoTime,
) {
    private val stages: List<PipelineStage> = stages.toList()

    fun onFrame(frame: CameraFrame) {
        val start = clock()
        monitor.onFrameDelivered(frame.timestampNanos)
        for (stage in stages) {
            stage.onFrame(frame)
        }
        monitor.onFrameProcessed(clock() - start)
    }

    fun stageNames(): List<String> = stages.map { it.name }
}

object PipelineContract {
    const val STAGE_ACQUISITION = "acquisition"
    const val STAGE_PERCEPTION = "perception"
    const val STAGE_TRANSFORMATION = "transformation"
    const val STAGE_COMPOSITING = "compositing"
    const val STAGE_RENDERING = "rendering"

    val STAGE_ORDER = listOf(
        STAGE_ACQUISITION,
        STAGE_PERCEPTION,
        STAGE_TRANSFORMATION,
        STAGE_COMPOSITING,
        STAGE_RENDERING,
    )
}
