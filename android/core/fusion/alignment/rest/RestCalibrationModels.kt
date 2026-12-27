package com.aeronavis.core.fusion.alignment.rest

enum class RestCalibrationStatus {
    SUCCESS,
    REJECTED_NOT_PARKED,
    REJECTED_MOTION_VARIANCE,
    REJECTED_INCOMPLETE_WINDOW
}

data class RestImuSample(
    val measurementTimeNs: Long,
    val accelMps2: DoubleArray,
    val gyroRadPerSec: DoubleArray
)

data class RestCalibrationResult(
    val status: RestCalibrationStatus,
    val gravityUnitVector: DoubleArray? = null,
    val gyroBiasRadPerSec: DoubleArray? = null,
    val pitchRad: Double? = null,
    val rollRad: Double? = null,
    val pitchUncertaintyRad: Double? = null,
    val rollUncertaintyRad: Double? = null,
    val yawResolved: Boolean = false,
    val sampleCount: Int = 0,
    val rejectionReason: String? = null
)
