package org.aeronavis.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsControllerTest {

    private fun baseInput() = SensorDiagnosticsInput(
        currentMeasurementTimeNs = 10_000_000_000L,
        lastFixMeasurementTimeNs = 9_500_000_000L,
        lastImuMeasurementTimeNs = 9_990_000_000L,
        imuRateHz = DiagnosticReading.Observed(99.5),
        usedSatellites = DiagnosticReading.Observed(12),
        navicObservedCount = DiagnosticReading.Observed(4),
        dataGapCount = DiagnosticReading.Observed(0L),
        gyroAvailable = DiagnosticReading.Observed(true),
        thermalCondition = ThermalCondition.NOMINAL,
        isMoving = false,
        motionBumpDuringRest = false,
        restCalibrationSucceeded = false,
        alignmentVerified = false,
        eligibleGuidanceMode = EligibleGuidanceMode.MOUNTED_INERTIAL_ELIGIBLE
    )

    @Test
    fun `absent gyro reports unavailable assistance and disables retry`() {
        val state = DiagnosticsController.mapToUiState(
            baseInput().copy(
                gyroAvailable = DiagnosticReading.Unavailable,
                eligibleGuidanceMode = EligibleGuidanceMode.SATELLITE_ONLY
            )
        )
        assertEquals(SetupCalibrationState.UNAVAILABLE_ASSISTANCE, state.setupState)
        assertEquals("Unavailable", state.gyroStatusText)
        assertFalse(state.retryAllowed)
    }

    @Test
    fun `unknown satellite status renders Unknown rather than zero`() {
        val state = DiagnosticsController.mapToUiState(
            baseInput().copy(
                lastFixMeasurementTimeNs = null,
                usedSatellites = DiagnosticReading.Unknown,
                navicObservedCount = DiagnosticReading.Unknown
            )
        )
        assertEquals("Unknown", state.usedSatellitesText)
        assertEquals("Unknown", state.navicCountText)
        assertEquals("Unknown", state.lastFixAgeText)
    }

    @Test
    fun `bump during calibration enters MOTION_DETECTED with safe retry`() {
        val state = DiagnosticsController.mapToUiState(
            baseInput().copy(motionBumpDuringRest = true)
        )
        assertEquals(SetupCalibrationState.MOTION_DETECTED, state.setupState)
        assertTrue(state.retryAllowed)
    }

    @Test
    fun `stalled stream computes exact fix age from measurementTimeNs`() {
        val state = DiagnosticsController.mapToUiState(
            baseInput().copy(
                currentMeasurementTimeNs = 15_000_000_000L,
                lastFixMeasurementTimeNs = 10_000_000_000L // 5000 ms age > 3000 ms
            )
        )
        assertTrue(state.streamStalled)
        assertEquals("5000 ms (Stale)", state.lastFixAgeText)
    }

    @Test
    fun `moving vehicle suppresses setup requests and hides parked diagnostics`() {
        val state = DiagnosticsController.mapToUiState(
            baseInput().copy(isMoving = true, motionBumpDuringRest = true)
        )
        assertEquals(SetupCalibrationState.SUPPRESSED_IN_MOTION, state.setupState)
        assertFalse(state.showParkedDiagnostics)
        assertFalse(state.retryAllowed)
    }
}
