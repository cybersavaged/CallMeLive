package com.callmelive.performance

import org.junit.Assert.assertEquals
import org.junit.Test

class ThermalPolicyTest {

    @Test
    fun `statuses below severe carry no skip bias`() {
        assertEquals(0, ThermalPolicy.skipBias(ThermalPolicy.STATUS_NONE))
        assertEquals(0, ThermalPolicy.skipBias(ThermalPolicy.STATUS_LIGHT))
        assertEquals(0, ThermalPolicy.skipBias(ThermalPolicy.STATUS_MODERATE))
        assertEquals(0, ThermalPolicy.skipBias(-1)) // unknown (API < 29)
    }

    @Test
    fun `severe thermal status skips every other frame`() {
        assertEquals(1, ThermalPolicy.skipBias(ThermalPolicy.STATUS_SEVERE))
        assertEquals(1, ThermalPolicy.skipBias(ThermalPolicy.STATUS_CRITICAL))
    }

    @Test
    fun `emergency and shutdown skip two thirds of frames`() {
        assertEquals(2, ThermalPolicy.skipBias(ThermalPolicy.STATUS_EMERGENCY))
        assertEquals(2, ThermalPolicy.skipBias(ThermalPolicy.STATUS_SHUTDOWN))
    }

    @Test
    fun `status names cover every defined status and unknown values`() {
        assertEquals("none", ThermalPolicy.statusName(ThermalPolicy.STATUS_NONE))
        assertEquals("light", ThermalPolicy.statusName(ThermalPolicy.STATUS_LIGHT))
        assertEquals("moderate", ThermalPolicy.statusName(ThermalPolicy.STATUS_MODERATE))
        assertEquals("severe", ThermalPolicy.statusName(ThermalPolicy.STATUS_SEVERE))
        assertEquals("critical", ThermalPolicy.statusName(ThermalPolicy.STATUS_CRITICAL))
        assertEquals("emergency", ThermalPolicy.statusName(ThermalPolicy.STATUS_EMERGENCY))
        assertEquals("shutdown", ThermalPolicy.statusName(ThermalPolicy.STATUS_SHUTDOWN))
        assertEquals("unknown", ThermalPolicy.statusName(-1))
        assertEquals("unknown", ThermalPolicy.statusName(99))
    }
}
