package com.callmelive.camera

data class CameraFrame(
    val timestampNanos: Long,
    val rotationDegrees: Int,
    val width: Int,
    val height: Int,
    val format: String,
) {
    val isLandscape: Boolean
        get() = width > height

    companion object {
        const val FORMAT_YUV_420_888 = "YUV_420_888"
        const val FORMAT_UNKNOWN = "UNKNOWN"
    }
}
