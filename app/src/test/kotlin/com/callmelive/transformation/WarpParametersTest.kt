package com.callmelive.transformation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WarpParametersTest {

    @Test
    fun `default parameters are disabled with zero intensity`() {
        val parameters = WarpParameters.defaults()
        assertFalse(parameters.enabled)
        assertEquals(0f, parameters.intensity, 0f)
        assertEquals(WarpEffectId.FACE_WIDTH, parameters.effect)
        assertTrue(parameters.isIdentity)
    }

    @Test
    fun `identity parameters never deform`() {
        assertTrue(WarpParameters.identity().isIdentity)
        assertTrue(WarpParameters(enabled = true, intensity = 0f).isIdentity)
        assertTrue(WarpParameters(enabled = true, intensity = 1f, effect = WarpEffectId.NONE).isIdentity)
        assertFalse(WarpParameters(enabled = true, intensity = 0.01f).isIdentity)
    }

    @Test
    fun `intensity is clamped into the valid range`() {
        assertEquals(0f, WarpParameters.defaults().withIntensity(-1f).intensity, 0f)
        assertEquals(1f, WarpParameters.defaults().withIntensity(2f).intensity, 0f)
        assertEquals(0.5f, WarpParameters.defaults().withIntensity(0.5f).intensity, 0f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `negative intensity is rejected`() {
        WarpParameters(enabled = true, intensity = -0.1f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `displacement above the safety limit is rejected`() {
        WarpParameters(
            enabled = true,
            intensity = 1f,
            maxDisplacementFraction = WarpParameters.MAX_DISPLACEMENT_LIMIT + 0.1f,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `temporal smoothing above the stability limit is rejected`() {
        WarpParameters(enabled = true, intensity = 1f, temporalSmoothing = 0.99f)
    }
}

class WarpControllerTest {

    @Test
    fun `parameters updates are published to the listener`() {
        val updates = mutableListOf<WarpParameters>()
        val controller = WarpController { updates.add(it) }
        controller.setEnabled(true)
        controller.setIntensity(0.4f)
        assertTrue(controller.parameters().enabled)
        assertEquals(0.4f, controller.parameters().intensity, 1e-5f)
        assertEquals(2, updates.size)
        assertEquals(controller.parameters(), updates.last())
    }

    @Test
    fun `reset intensity returns to the original image`() {
        val controller = WarpController()
        controller.setEnabled(true)
        controller.setIntensity(0.9f)
        controller.resetIntensity()
        assertEquals(0f, controller.parameters().intensity, 0f)
        assertTrue(controller.parameters().isIdentity)
        assertTrue(controller.parameters().enabled)
    }

    @Test
    fun `effect cycling toggles between face width and off`() {
        val controller = WarpController()
        assertEquals(WarpEffectId.FACE_WIDTH, controller.parameters().effect)
        assertEquals(WarpEffectId.NONE, controller.cycleEffect())
        assertEquals(WarpEffectId.FACE_WIDTH, controller.cycleEffect())
    }
}
