package com.callmelive.transformation

/**
 * UI-facing holder of the transformation parameters.
 *
 * The UI writes from the main thread, the pipeline reads from the analyzer
 * thread; the immutable [WarpParameters] snapshot makes that exchange safe
 * without locks. Changes are reported through the constructor callback so
 * the application layer can propagate them to the pipeline provider.
 */
class WarpController(
    private val onParametersChanged: (WarpParameters) -> Unit = {},
) {
    @Volatile
    private var current: WarpParameters = WarpParameters.defaults()

    fun parameters(): WarpParameters = current

    fun setEnabled(enabled: Boolean) {
        update(current.copy(enabled = enabled))
    }

    fun setIntensity(intensity: Float) {
        update(current.withIntensity(intensity))
    }

    fun setEffect(effect: WarpEffectId) {
        update(current.copy(effect = effect))
    }

    /** Resets intensity to zero (original image), keeping enabled/effect. */
    fun resetIntensity() {
        update(current.copy(intensity = 0f))
    }

    /**
     * Cycles to the next registered effect order. With a single effect
     * available this toggles between that effect and NONE.
     */
    fun cycleEffect(): WarpEffectId {
        val next = when (current.effect) {
            WarpEffectId.NONE -> WarpEffectId.FACE_WIDTH
            WarpEffectId.FACE_WIDTH -> WarpEffectId.NONE
        }
        update(current.copy(effect = next))
        return next
    }

    private fun update(parameters: WarpParameters) {
        current = parameters
        onParametersChanged(parameters)
    }
}
