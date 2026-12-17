package com.retail.shelf.domain.manager

import android.os.PowerManager
import com.retail.shelf.domain.manager.ThermalPolicy.ThermalLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalPolicyTest {

    @Test
    fun `ECO_GLASSES profile limits GPU, threads, FPS, and enforces strong cooldown`() {
        val eco = PowerProfile.ECO_GLASSES
        assertFalse(eco.useGpuDelegate)
        assertEquals(2, eco.cpuThreads)
        assertTrue(eco.targetFpsMax <= 15)
        assertTrue(eco.postInferenceCooldownMs >= 350L)
        assertTrue(eco.hudFrameDelayMs >= 33L)
    }

    @Test
    fun `ThermalPolicy scales cooldown and track TTL monotonically across thermal levels`() {
        assertEquals(ThermalLevel.NORMAL, ThermalPolicy.mapAndroidThermalStatus(PowerManager.THERMAL_STATUS_NONE))
        assertEquals(ThermalLevel.WARM, ThermalPolicy.mapAndroidThermalStatus(PowerManager.THERMAL_STATUS_LIGHT))
        assertEquals(ThermalLevel.HOT, ThermalPolicy.mapAndroidThermalStatus(PowerManager.THERMAL_STATUS_MODERATE))
        assertEquals(ThermalLevel.CRITICAL, ThermalPolicy.mapAndroidThermalStatus(PowerManager.THERMAL_STATUS_SEVERE))

        val baseProfile = PowerProfile.ECO_GLASSES
        val cNormal = ThermalPolicy.effectiveCooldownMs(baseProfile, ThermalLevel.NORMAL)
        val cWarm = ThermalPolicy.effectiveCooldownMs(baseProfile, ThermalLevel.WARM)
        val cHot = ThermalPolicy.effectiveCooldownMs(baseProfile, ThermalLevel.HOT)
        val cCrit = ThermalPolicy.effectiveCooldownMs(baseProfile, ThermalLevel.CRITICAL)
        assertTrue(cNormal < cWarm && cWarm < cHot && cHot < cCrit)

        val ttlNormal = ThermalPolicy.effectiveTrackTtlMs(baseProfile, ThermalLevel.NORMAL)
        val ttlCrit = ThermalPolicy.effectiveTrackTtlMs(baseProfile, ThermalLevel.CRITICAL)
        assertTrue(ttlCrit > ttlNormal)
    }
}
