package com.callmelive.camera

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
) {
    val isLandscape: Boolean
        get() = width > height

    companion object {
        const val FORMAT_YUV_420_888 = "YUV_420_888"
        const val FORMAT_UNKNOWN = "UNKNOWN"
    }
}
