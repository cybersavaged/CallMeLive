package com.callmelive.rendering

/**
 * Presentation contract for warped camera frames.
 *
 * Implementations receive one immutable submission per analyzed frame and
 * own all buffering between the analyzer thread and the display. A
 * submission must never be retained beyond its replacement by the next one
 * (frame-ownership rule), and implementations must release every resource
 * on [release].
 */
interface WarpRenderer {
    /**
     * Presents one frame.
     *
     * @param pixels source frame ARGB pixels (analyzer orientation)
     * @param frameWidth analysis bitmap width
     * @param frameHeight analysis bitmap height
     * @param rotationDegrees CameraX rotation to display upright
     * @param mirrored true when the frame must be mirrored (front lens)
     * @param mesh feathered warp mesh in frame-normalized coordinates, or
     *   null when the frame carries no warp
     * @param meshApplied true when [pixels] already contain the warp (CPU
     *   reference path); the renderer then draws only the background quad
     */
    fun submit(
        pixels: IntArray,
        frameWidth: Int,
        frameHeight: Int,
        rotationDegrees: Int,
        mirrored: Boolean,
        mesh: com.callmelive.transformation.MaskMesh?,
        meshApplied: Boolean,
    )

    /** Activates/deactivates the warp overlay (UI-thread safe). */
    fun setActive(active: Boolean)

    /** Releases all resources; the renderer is unusable afterwards. */
    fun release()
}

/**
 * Holds the renderer instance attached by the UI layer after the pipeline is
 * already running. Keeps Application wiring free of Activity/UI types.
 */
class WarpRendererSlot {
    @Volatile
    var renderer: WarpRenderer? = null

    fun clear() {
        renderer = null
    }
}
