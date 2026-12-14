package com.callmelive.compositor

import com.callmelive.camera.CameraFrame
import com.callmelive.pipeline.PipelineStage

/**
 * Future compositor: blends the transformed face region with the original
 * frame and emits render-ready output. In BUILD 001 the camera preview is
 * rendered directly by PreviewView and this stage is a pass-through.
 */
interface FrameCompositor : PipelineStage

class PassThroughCompositor(
    override val name: String = "compositing",
) : FrameCompositor {
    override fun onFrame(frame: CameraFrame) = Unit
}
