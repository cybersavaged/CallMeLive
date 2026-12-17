package com.callmelive.perception

import kotlin.math.cos
import kotlin.math.sin

/**
 * A rotation rectangle in pixel coordinates (y grows downward, like Android
 * screen/image space). Used for face crops: the mesh model consumes an
 * axis-aligned crop of this rotated rectangle.
 */
data class RotatedRect(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
    /** Radians, image-space convention: positive rotates clockwise on screen. */
    val rotationRadians: Float,
)

/**
 * Pure geometry for mapping points between spaces. All conversions are exact
 * inverses, which is asserted by unit tests.
 */
object FrameGeometry {

    /**
     * Maps a point from normalized [0,1] tensor coordinates (after letterbox
     * fitting) back to normalized frame coordinates.
     *
     * Letterbox: the frame is scaled by [scale] so it fits a [tensorSize]^2
     * square and centered, so padding offsets are ([tensorSize] - frame*s)/2.
     */
    fun letterboxToFrame(
        tensorX: Float,
        tensorY: Float,
        frameWidth: Int,
        frameHeight: Int,
        tensorSize: Int,
        scale: Float,
    ): Pair<Float, Float> {
        val offsetX = (tensorSize - frameWidth * scale) / 2f
        val offsetY = (tensorSize - frameHeight * scale) / 2f
        val framePxX = (tensorX * tensorSize - offsetX) / scale
        val framePxY = (tensorY * tensorSize - offsetY) / scale
        return Pair(framePxX / frameWidth, framePxY / frameHeight)
    }

    /**
     * Maps a frame-normalized point into crop-normalized [0,1] coordinates of
     * an axis-aligned crop of [rect]. Inverse of [cropNormalizedToFrame].
     */
    fun frameToCropNormalized(
        frameX: Float,
        frameY: Float,
        rect: RotatedRect,
        frameWidth: Int,
        frameHeight: Int,
    ): Pair<Float, Float> {
        val px = frameX * frameWidth
        val py = frameY * frameHeight
        val dx = px - rect.centerX
        val dy = py - rect.centerY
        val c = cos(rect.rotationRadians)
        val s = sin(rect.rotationRadians)
        val rotatedX = c * dx + s * dy
        val rotatedY = -s * dx + c * dy
        return Pair(rotatedX / rect.width + 0.5f, rotatedY / rect.height + 0.5f)
    }

    /**
     * Maps a crop-normalized [0,1] point back to frame-normalized coordinates.
     */
    fun cropNormalizedToFrame(
        cropX: Float,
        cropY: Float,
        rect: RotatedRect,
        frameWidth: Int,
        frameHeight: Int,
    ): Pair<Float, Float> {
        val rotatedX = (cropX - 0.5f) * rect.width
        val rotatedY = (cropY - 0.5f) * rect.height
        val c = cos(rect.rotationRadians)
        val s = sin(rect.rotationRadians)
        val dx = c * rotatedX - s * rotatedY
        val dy = s * rotatedX + c * rotatedY
        val px = rect.centerX + dx
        val py = rect.centerY + dy
        return Pair(px / frameWidth, py / frameHeight)
    }
}
