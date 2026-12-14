package com.callmelive.perception

import com.callmelive.camera.CameraFrame
import com.callmelive.pipeline.PipelineStage

/**
 * Future home of on-device face perception (BUILD 002): face detection,
 * landmarks, alignment, tracking, confidence estimation, and face-loss
 * recovery. Implementations must run entirely on-device.
 */
interface FacePerceiver : PipelineStage

class NoopFacePerceiver(
    override val name: String = "perception",
) : FacePerceiver {
    override fun onFrame(frame: CameraFrame) = Unit
}
