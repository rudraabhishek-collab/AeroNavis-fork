package org.aeronavis.diagnostics

enum class SetupCalibrationState {
    STATIONARY_SETUP,
    MOTION_DETECTED,
    REST_CALIBRATION_SUCCEEDED,
    WAITING_FOR_ALIGNMENT,
    UNAVAILABLE_ASSISTANCE,
    SUPPRESSED_IN_MOTION
}

enum class ThermalCondition {
    NOMINAL,
    MODERATE,
    SEVERE,
    UNKNOWN
}

enum class EligibleGuidanceMode {
    MOUNTED_INERTIAL_ELIGIBLE,
    SATELLITE_ONLY,
    MANUAL_PLANNING
}

sealed class DiagnosticReading<out T> {
    data class Observed<T>(val value: T) : DiagnosticReading<T>()
    data object Unknown : DiagnosticReading<Nothing>()
    data object Unavailable : DiagnosticReading<Nothing>()
}

data class SensorDiagnosticsInput(
    val currentMeasurementTimeNs: Long,
    val lastFixMeasurementTimeNs: Long?,
    val lastImuMeasurementTimeNs: Long?,
    val imuRateHz: DiagnosticReading<Double>,
    val usedSatellites: DiagnosticReading<Int>,
    val navicObservedCount: DiagnosticReading<Int>,
    val dataGapCount: DiagnosticReading<Long>,
    val gyroAvailable: DiagnosticReading<Boolean>,
    val thermalCondition: ThermalCondition,
    val isMoving: Boolean,
    val motionBumpDuringRest: Boolean,
    val restCalibrationSucceeded: Boolean,
    val alignmentVerified: Boolean,
    val eligibleGuidanceMode: EligibleGuidanceMode
)

data class DiagnosticsUiState(
    val setupState: SetupCalibrationState,
    val statusHeadline: String,
    val statusDetail: String,
    val retryAllowed: Boolean,
    val showParkedDiagnostics: Boolean,
    val streamStalled: Boolean,
    val imuRateText: String,
    val lastFixAgeText: String,
    val usedSatellitesText: String,
    val navicCountText: String,
    val dataGapsText: String,
    val gyroStatusText: String,
    val thermalText: String,
    val eligibleGuidanceText: String
)
