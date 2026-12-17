package com.callmelive.transformation

import com.callmelive.perception.FaceLandmarks

/**
 * A face-warp effect: converts per-frame landmark geometry plus
 * [WarpParameters] into a per-vertex displacement field.
 *
 * Contract:
 *  - Displacements are returned in frame-normalized units (fractions of the
 *    analysis bitmap width/height) and are ADDED to the landmark positions.
 *  - At zero intensity every displacement must be exactly zero (identity).
 *  - The displacement field must be smooth across neighboring vertices; no
 *    implementation may produce discontinuous jumps between adjacent mesh
 *    vertices.
 *  - Implementations must be deterministic and pure: same inputs, same
 *    outputs, no allocation beyond the caller-provided output arrays.
 *
 * Single-threaded by contract: called from the pipeline (analyzer) thread.
 */
interface FaceWarpEffect {
    val id: WarpEffectId

    /**
     * Computes the displacement for all [FaceLandmarks.count] vertices.
     *
     * @param landmarks original mesh landmarks (frame-normalized)
     * @param frame face-local frame of reference for this frame
     * @param params validated transformation parameters
     * @param frameWidth analysis bitmap width in pixels
     * @param frameHeight analysis bitmap height in pixels
     * @param outDx output displacement per vertex, normalized frame-x units
     * @param outDy output displacement per vertex, normalized frame-y units
     */
    fun computeDisplacement(
        landmarks: FaceLandmarks,
        frame: FaceFrame,
        params: WarpParameters,
        frameWidth: Int,
        frameHeight: Int,
        outDx: FloatArray,
        outDy: FloatArray,
    )
}
