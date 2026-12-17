package com.callmelive.camera

import android.graphics.Bitmap

/**
 * Temporary, engine-owned pixel payload for a [CameraFrame].
 *
 * OWNERSHIP AND LIFETIME CONTRACT
 * -------------------------------
 * The bitmap inside this object is owned by the camera analyzer thread and is
 * REUSED for the next frame. A [PixelFrame] is valid only for the duration of
 * the synchronous pipeline dispatch that delivered it. Consumers must:
 *
 *  - read pixels only inside the pipeline stage call that received the frame,
 *  - never retain the bitmap, wrap it in a long-lived object, or hand it to
 *    another thread,
 *  - never persist, log, or transmit pixel data.
 *
 * After the pipeline dispatch completes, the engine invalidates the frame and
 * the same memory is overwritten by the next camera frame. This gives zero
 * per-frame allocation churn and zero risk of holding a closed ImageProxy:
 * pixel data is copied out of the ImageProxy planes BEFORE it is closed.
 */
class PixelFrame internal constructor(
    val bitmap: Bitmap,
    val width: Int,
    val height: Int,
) {
    @Volatile
    internal var valid: Boolean = true
        private set

    internal fun invalidate() {
        valid = false
    }

    fun isUsable(): Boolean = valid
}
