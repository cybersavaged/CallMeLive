package com.callmelive.rendering

import kotlin.math.max

/**
 * Pure display-transform math for the warp renderer.
 *
 * Produces the same visual registration the system preview uses
 * (PreviewView FILL_CENTER): the analysis bitmap is rotated upright by
 * [rotationDegrees] (clockwise, the CameraX `imageInfo.rotationDegrees`
 * convention), mirrored horizontally for the front lens, then scaled to FILL
 * the surface and center-cropped.
 *
 * Rotation constants (y-down pixel space, sensor image W x H -> upright
 * W' x H'):
 *  - 0°  : (ux, uy) = (W u,        H v)
 *  - 90° : (ux, uy) = (H - H v,    W u)        W'=H, H'=W
 *  - 180°: (ux, uy) = (W - W u,    H - H v)
 *  - 270°: (ux, uy) = (H v,        W - W u)    W'=H, H'=W
 *
 * All functions are pure and unit-tested; the renderer only consumes the
 * resulting matrix.
 */
object WarpViewport {

    /**
     * Immutable display transform for one frame/surface combination.
     */
    class Transform(
        /** Row-major 2x3 affine matrix mapping normalized (u, v) -> surface px. */
        val affine: FloatArray,
        /** Column-major 4x4 clip-space matrix for GLES. */
        val clipMatrix: FloatArray,
        val uprightWidth: Float,
        val uprightHeight: Float,
        val scale: Float,
    ) {
        /** Maps a frame-normalized point to surface pixel coordinates. */
        fun mapPoint(u: Float, v: Float): Pair<Float, Float> = Pair(
            affine[0] * u + affine[1] * v + affine[2],
            affine[3] * u + affine[4] * v + affine[5],
        )
    }

    /**
     * Computes the display transform.
     *
     * @param frameWidth analysis bitmap width (sensor orientation)
     * @param frameHeight analysis bitmap height (sensor orientation)
     * @param rotationDegrees CameraX rotation that makes the image upright
     * @param mirrored true for the front lens (preview is mirrored)
     * @param surfaceWidth render surface width in pixels
     * @param surfaceHeight render surface height in pixels
     */
    fun compute(
        frameWidth: Int,
        frameHeight: Int,
        rotationDegrees: Int,
        mirrored: Boolean,
        surfaceWidth: Int,
        surfaceHeight: Int,
    ): Transform {
        require(rotationDegrees % 90 == 0) { "rotation must be a multiple of 90: $rotationDegrees" }
        require(frameWidth > 0 && frameHeight > 0) { "frame must be non-empty" }
        require(surfaceWidth > 0 && surfaceHeight > 0) { "surface must be non-empty" }
        val r = ((rotationDegrees % 360) + 360) % 360
        val w = frameWidth.toFloat()
        val h = frameHeight.toFloat()
        var a00 = 0f; var a01 = 0f; var cx = 0f
        var a10 = 0f; var a11 = 0f; var cy = 0f
        var uprightWidth = w
        var uprightHeight = h
        when (r) {
            90 -> {
                a01 = -h; cx = h
                a10 = w
                uprightWidth = h; uprightHeight = w
            }
            180 -> {
                a00 = -w; cx = w
                a11 = -h; cy = h
            }
            270 -> {
                a01 = h
                a10 = -w; cy = w
                uprightWidth = h; uprightHeight = w
            }
            else -> {
                a00 = w
                a11 = h
            }
        }
        val scale = max(surfaceWidth / uprightWidth, surfaceHeight / uprightHeight)
        val m = if (mirrored) -1f else 1f
        val surfaceW = surfaceWidth.toFloat()
        val surfaceH = surfaceHeight.toFloat()

        val row0x = scale * m * a00
        val row0y = scale * m * a01
        val row0c = scale * m * cx + surfaceW / 2f - scale * m * uprightWidth / 2f
        val row1x = scale * a10
        val row1y = scale * a11
        val row1c = scale * cy + surfaceH / 2f - scale * uprightHeight / 2f

        val affine = floatArrayOf(row0x, row0y, row0c, row1x, row1y, row1c)
        val clipMatrix = floatArrayOf(
            2f * row0x / surfaceW,
            -2f * row1x / surfaceH,
            0f,
            0f,
            2f * row0y / surfaceW,
            -2f * row1y / surfaceH,
            0f,
            0f,
            0f,
            0f,
            1f,
            0f,
            2f * row0c / surfaceW - 1f,
            1f - 2f * row1c / surfaceH,
            0f,
            1f,
        )
        return Transform(affine, clipMatrix, uprightWidth, uprightHeight, scale)
    }
}
