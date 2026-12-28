package com.aeronavis.core.sensors.capabilities

/**
 * Strictly separates unknown (no callback/permission), unavailable (hardware absent),
 * and observed (hardware present and/or callback received).
 */
enum class SignalAvailability {
    UNKNOWN,
    UNAVAILABLE,
    OBSERVED
}

enum class GuidanceEligibility {
    MANUAL_PLANNING,
    SATELLITE_ONLY,
    MOUNTED_INERTIAL_ELIGIBLE
}

data class IrnssObservation(
    val status: SignalAvailability,
    val observedCount: Int = 0,
    val usedInFixCount: Int = 0,
    val measurementTimeNs: Long? = null
)

data class DeviceCapabilities(
    val accelerometer: SignalAvailability,
    val gyroscope: SignalAvailability,
    val pressure: SignalAvailability,
    val gnssProvider: SignalAvailability,
    val rawGnssMeasurements: SignalAvailability,
    val irnss: IrnssObservation,
    val eligibility: GuidanceEligibility,
    val measurementTimeNs: Long
)

object CapabilityEvaluator {
    fun evaluate(
        accelerometer: SignalAvailability,
        gyroscope: SignalAvailability,
        pressure: SignalAvailability,
        gnssProvider: SignalAvailability,
        rawGnssMeasurements: SignalAvailability,
        irnss: IrnssObservation,
        measurementTimeNs: Long
    ): DeviceCapabilities {
        val hasInertial = accelerometer == SignalAvailability.OBSERVED &&
            gyroscope == SignalAvailability.OBSERVED
        val hasGnss = gnssProvider == SignalAvailability.OBSERVED

        val eligibility = when {
            hasGnss && hasInertial -> GuidanceEligibility.MOUNTED_INERTIAL_ELIGIBLE
            hasGnss -> GuidanceEligibility.SATELLITE_ONLY
            else -> GuidanceEligibility.MANUAL_PLANNING
        }

        return DeviceCapabilities(
            accelerometer = accelerometer,
            gyroscope = gyroscope,
            pressure = pressure,
            gnssProvider = gnssProvider,
            rawGnssMeasurements = rawGnssMeasurements,
            irnss = irnss,
            eligibility = eligibility,
            measurementTimeNs = measurementTimeNs
        )
    }
}
