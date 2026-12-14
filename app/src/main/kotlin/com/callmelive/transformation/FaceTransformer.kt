package com.callmelive.transformation

import com.callmelive.camera.CameraFrame
import com.callmelive.pipeline.PipelineStage

/**
 * Future home of the on-device AI face transformation model. No model is
 * integrated in BUILD 001; implementations will be selected only after a
 * documented licensing and compatibility assessment.
 */
interface FaceTransformer : PipelineStage

class DisabledFaceTransformer(
    override val name: String = "transformation",
) : FaceTransformer {
    override fun onFrame(frame: CameraFrame) = Unit
}
