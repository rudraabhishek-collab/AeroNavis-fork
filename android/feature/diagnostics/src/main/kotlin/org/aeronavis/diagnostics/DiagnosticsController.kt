package org.aeronavis.diagnostics

import java.util.Locale

/**
 * Maps sensor/calibration telemetry into parked setup & diagnostics UI state.
 * Suppresses setup prompts in motion and distinguishes Unknown from zero.
 */
object DiagnosticsController {

    private const val STALE_FIX_THRESHOLD_MS = 3_000L
    private const val STALLED_IMU_THRESHOLD_MS = 500L

    fun mapToUiState(input: SensorDiagnosticsInput): DiagnosticsUiState {
        val fixAgeMs: DiagnosticReading<Long> = when (val fixTs = input.lastFixMeasurementTimeNs) {
            null -> DiagnosticReading.Unknown
            else -> DiagnosticReading.Observed(
                ((input.currentMeasurementTimeNs - fixTs) / 1_000_000L).coerceAtLeast(0L)
            )
        }

        val imuStalled = when (val imuTs = input.lastImuMeasurementTimeNs) {
            null -> true
            else -> (input.currentMeasurementTimeNs - imuTs) / 1_000_000L > STALLED_IMU_THRESHOLD_MS
        }
        val fixStalled = fixAgeMs is DiagnosticReading.Observed && fixAgeMs.value > STALE_FIX_THRESHOLD_MS
        val streamStalled = imuStalled || fixStalled

        val gyroAbsent = input.gyroAvailable is DiagnosticReading.Unavailable ||
            (input.gyroAvailable is DiagnosticReading.Observed && !input.gyroAvailable.value)

        val setupState: SetupCalibrationState
        val headline: String
        val detail: String
        val retryAllowed: Boolean

        when {
            input.isMoving -> {
                setupState = SetupCalibrationState.SUPPRESSED_IN_MOTION
                headline = "Moving: setup suppressed"
                detail = "Continuing ${formatGuidanceMode(input.eligibleGuidanceMode)} without driver touch."
                retryAllowed = false
            }
            gyroAbsent -> {
                setupState = SetupCalibrationState.UNAVAILABLE_ASSISTANCE
                headline = "Inertial assistance unavailable"
                detail = "Gyroscope absent. Satellite-only guidance remains available."
                retryAllowed = false
            }
            input.motionBumpDuringRest -> {
                setupState = SetupCalibrationState.MOTION_DETECTED
                headline = "Motion detected during setup"
                detail = "Keep vehicle parked and steady for 5 seconds, then retry calibration."
                retryAllowed = true
            }
            input.restCalibrationSucceeded && !input.alignmentVerified -> {
                setupState = SetupCalibrationState.WAITING_FOR_ALIGNMENT
                headline = "Rest calibration complete"
                detail = "Waiting for straight driving alignment after trip start."
                retryAllowed = false
            }
            input.restCalibrationSucceeded && input.alignmentVerified -> {
                setupState = SetupCalibrationState.REST_CALIBRATION_SUCCEEDED
                headline = "Calibration and alignment ready"
                detail = "Inertial assistance is ready."
                retryAllowed = false
            }
            else -> {
                setupState = SetupCalibrationState.STATIONARY_SETUP
                headline = "Stationary setup"
                detail = if (streamStalled) {
                    "Sensor stream stalled. Check device sensors before starting."
                } else {
                    "Hold vehicle steady for 5 seconds to measure gyro bias."
                }
                retryAllowed = true
            }
        }

        return DiagnosticsUiState(
            setupState = setupState,
            statusHeadline = headline,
            statusDetail = detail,
            retryAllowed = retryAllowed,
            showParkedDiagnostics = !input.isMoving,
            streamStalled = streamStalled,
            imuRateText = formatDouble(input.imuRateHz, "%.1f Hz"),
            lastFixAgeText = formatLong(fixAgeMs, "%d ms") + if (fixStalled) " (Stale)" else "",
            usedSatellitesText = formatInt(input.usedSatellites),
            navicCountText = formatInt(input.navicObservedCount),
            dataGapsText = formatLong(input.dataGapCount, "%d"),
            gyroStatusText = when (input.gyroAvailable) {
                is DiagnosticReading.Observed -> if (input.gyroAvailable.value) "Observed" else "Unavailable"
                DiagnosticReading.Unavailable -> "Unavailable"
                DiagnosticReading.Unknown -> "Unknown"
            },
            thermalText = when (input.thermalCondition) {
                ThermalCondition.NOMINAL -> "Nominal"
                ThermalCondition.MODERATE -> "Moderate"
                ThermalCondition.SEVERE -> "Severe"
                ThermalCondition.UNKNOWN -> "Unknown"
            },
            eligibleGuidanceText = formatGuidanceMode(input.eligibleGuidanceMode)
        )
    }

    private fun formatGuidanceMode(mode: EligibleGuidanceMode): String = when (mode) {
        EligibleGuidanceMode.MOUNTED_INERTIAL_ELIGIBLE -> "Mounted inertial guidance"
        EligibleGuidanceMode.SATELLITE_ONLY -> "Satellite-only guidance"
        EligibleGuidanceMode.MANUAL_PLANNING -> "Manual planning"
    }

    private fun formatDouble(reading: DiagnosticReading<Double>, pattern: String): String = when (reading) {
        is DiagnosticReading.Observed -> String.format(Locale.US, pattern, reading.value)
        DiagnosticReading.Unavailable -> "Unavailable"
        DiagnosticReading.Unknown -> "Unknown"
    }

    private fun formatLong(reading: DiagnosticReading<Long>, pattern: String): String = when (reading) {
        is DiagnosticReading.Observed -> String.format(Locale.US, pattern, reading.value)
        DiagnosticReading.Unavailable -> "Unavailable"
        DiagnosticReading.Unknown -> "Unknown"
    }

    private fun formatInt(reading: DiagnosticReading<Int>): String = when (reading) {
        is DiagnosticReading.Observed -> reading.value.toString()
        DiagnosticReading.Unavailable -> "Unavailable"
        DiagnosticReading.Unknown -> "Unknown"
    }
}
