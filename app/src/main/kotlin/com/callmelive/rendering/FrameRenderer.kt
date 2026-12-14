package com.callmelive.rendering

import com.callmelive.camera.CameraFrame

/**
 * Future preview renderer that will draw composited frames instead of the
 * raw CameraX preview stream. BUILD 001 uses PreviewView (GPU-composited by
 * the system) and this interface is intentionally minimal so an OpenGL ES
 * renderer can replace it in a later build without touching the pipeline.
 */
interface FrameRenderer {
    val name: String
    fun onFrame(frame: CameraFrame)
}
