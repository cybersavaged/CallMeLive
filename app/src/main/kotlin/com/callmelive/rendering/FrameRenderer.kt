package com.callmelive.rendering

import com.callmelive.camera.CameraFrame
import com.callmelive.pipeline.PipelineStage

/**
 * Preview renderer that draws composited frames instead of the raw CameraX
 * preview stream. BUILD 001 used PreviewView (GPU-composited by the system);
 * since BUILD 003 the pipeline's rendering stage implements this contract.
 */
interface FrameRenderer : PipelineStage {
    val name: String
    fun onFrame(frame: CameraFrame)
}
