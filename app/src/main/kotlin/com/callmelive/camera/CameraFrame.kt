package com.callmelive.camera

import android.graphics.Bitmap
import androidx.camera.core.CameraSelector

data class CameraFrame(
    val timestampNanos: Long,
    val rotationDegrees: Int,
    val width: Int,
    val height: Int,
    val format: String,
    /**
     * Engine-owned pixel payload, present only when the analyzer is producing
     * pixels. Valid exclusively during the synchronous pipeline dispatch that
     * delivered this frame (see [PixelFrame] ownership contract).
     */
    val pixels: PixelFrame? = null,
    /** CameraX lens facing of the source camera, or [LENS_UNKNOWN]. */
    val lensFacing: Int = LENS_UNKNOWN,
) {
    val isLandscape: Boolean
        get() = width > height

    /** True when the frame needs horizontal mirroring to match the preview. */
    val isFrontLens: Boolean
        get() = lensFacing == CameraSelector.LENS_FACING_FRONT

    companion object {
        const val FORMAT_YUV_420_888 = "YUV_420_888"
        const val FORMAT_UNKNOWN = "UNKNOWN"
        const val LENS_UNKNOWN = -1
    }
}
