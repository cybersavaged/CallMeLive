package com.callmelive.transformation

/**
 * Identifiers of the effects the transformation stage can apply to the face
 * mesh. The set is intentionally small; each id maps to exactly one
 * [FaceWarpEffect] implementation registered in the [FaceWarpEngine].
 */
enum class WarpEffectId {
    /** No deformation. Used when transformation is disabled. */
    NONE,

    /** Face-width deformation (narrow/widen) driven by the 468-point mesh. */
    FACE_WIDTH,
}

/**
 * Immutable, validated configuration for the face transformation stage.
 *
 * A [WarpParameters] instance fully determines the transformation output for
 * a given set of landmarks, so it can be published atomically between threads
 * (UI writes, analyzer thread reads) without further synchronization.
 *
 * Offline guarantee: parameters never select any remote or non-deterministic
 * processing; the whole stage is pure on-device geometry.
 */
data class WarpParameters(
    /** Master switch. When false the stage produces identity output. */
    val enabled: Boolean = false,
    /** Which effect to apply when enabled. */
    val effect: WarpEffectId = WarpEffectId.FACE_WIDTH,
    /** Effect strength in [0,1]. Zero produces an identity transformation. */
    val intensity: Float = 0f,
    /**
     * Maximum displacement of any mesh vertex, as a fraction of the face
     * width, at intensity 1. Caps the geometric distortion so triangle
     * orientation can always be preserved.
     */
    val maxDisplacementFraction: Float = DEFAULT_MAX_DISPLACEMENT_FRACTION,
    /**
     * Temporal smoothing factor in [0,1); 0 disables smoothing, higher
     * values blend more of the previous frame's geometry (jitter reduction).
     */
    val temporalSmoothing: Float = DEFAULT_TEMPORAL_SMOOTHING,
) {
    init {
        require(intensity in 0f..1f) { "intensity must be in [0,1]: $intensity" }
        require(maxDisplacementFraction in 0f..MAX_DISPLACEMENT_LIMIT) {
            "maxDisplacementFraction must be in [0,$MAX_DISPLACEMENT_LIMIT]: $maxDisplacementFraction"
        }
        require(temporalSmoothing in 0f..0.95f) {
            "temporalSmoothing must be in [0,0.95]: $temporalSmoothing"
        }
    }

    /** True when no pixel-visible deformation can be produced by these parameters. */
    val isIdentity: Boolean
        get() = !enabled || effect == WarpEffectId.NONE || intensity <= 0f || maxDisplacementFraction <= 0f

    /** Copy with a clamped intensity replacement. */
    fun withIntensity(value: Float): WarpParameters = copy(
        intensity = value.coerceIn(0f, 1f),
    )

    companion object {
        const val DEFAULT_MAX_DISPLACEMENT_FRACTION = 0.25f

        /** Hard geometric safety limit regardless of user-visible settings. */
        const val MAX_DISPLACEMENT_LIMIT = 0.5f
        const val DEFAULT_TEMPORAL_SMOOTHING = 0.5f

        /** Parameters that produce exactly the original frame. */
        fun identity() = WarpParameters(enabled = false, intensity = 0f)

        /** Default transformation parameters: face-width effect, disabled. */
        fun defaults() = WarpParameters()
    }
}
