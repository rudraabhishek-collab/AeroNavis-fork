package com.aeronavis.core.sensors.capabilities

import org.junit.Assert.assertEquals
import org.junit.Test

class CapabilityEvaluatorTest {

    @Test
    fun `full device is eligible for mounted inertial assistance`() {
        val result = CapabilityEvaluator.evaluate(
            accelerometer = SignalAvailability.OBSERVED,
            gyroscope = SignalAvailability.OBSERVED,
            pressure = SignalAvailability.OBSERVED,
            gnssProvider = SignalAvailability.OBSERVED,
            rawGnssMeasurements = SignalAvailability.OBSERVED,
            irnss = IrnssObservation(SignalAvailability.OBSERVED, observedCount = 4, usedInFixCount = 3, measurementTimeNs = 1_000_000_000L),
            measurementTimeNs = 1_000_000_000L
        )
        assertEquals(GuidanceEligibility.MOUNTED_INERTIAL_ELIGIBLE, result.eligibility)
    }

    @Test
    fun `missing gyro keeps satellite guidance eligible and disables inertial assistance`() {
        val result = CapabilityEvaluator.evaluate(
            accelerometer = SignalAvailability.OBSERVED,
            gyroscope = SignalAvailability.UNAVAILABLE,
            pressure = SignalAvailability.UNAVAILABLE,
            gnssProvider = SignalAvailability.OBSERVED,
            rawGnssMeasurements = SignalAvailability.OBSERVED,
            irnss = IrnssObservation(SignalAvailability.OBSERVED, observedCount = 0, usedInFixCount = 0, measurementTimeNs = 2_000_000_000L),
            measurementTimeNs = 2_000_000_000L
        )
        assertEquals(GuidanceEligibility.SATELLITE_ONLY, result.eligibility)
        assertEquals(SignalAvailability.OBSERVED, result.irnss.status)
        assertEquals(0, result.irnss.observedCount)
    }

    @Test
    fun `no satellite callback reports unknown rather than unsupported`() {
        val result = CapabilityEvaluator.evaluate(
            accelerometer = SignalAvailability.OBSERVED,
            gyroscope = SignalAvailability.OBSERVED,
            pressure = SignalAvailability.UNAVAILABLE,
            gnssProvider = SignalAvailability.UNKNOWN,
            rawGnssMeasurements = SignalAvailability.UNKNOWN,
            irnss = IrnssObservation(SignalAvailability.UNKNOWN),
            measurementTimeNs = 3_000_000_000L
        )
        assertEquals(GuidanceEligibility.MANUAL_PLANNING, result.eligibility)
        assertEquals(SignalAvailability.UNKNOWN, result.irnss.status)
    }
}
