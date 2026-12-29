package com.aeronavis.core.fusion.alignment.motion

enum class MotionAlignmentState {
    UNRESOLVED,
    ALIGNED,
    INVALIDATED_SLIP,
    INVALIDATED_HANDLING
}

enum class InvalidationReason {
    NONE,
    MOUNT_SLIP,
    PHONE_HANDLING,
    HIGH_RESIDUAL,
    INVALID_SAMPLE,
    UNAVAILABLE_GNSS
}

data class MotionSample(
    val measurementTimeNs: Long,
    val accelHorizPhoneMps2: DoubleArray, // [ax, ay] in horizontal plane
    val gyroYawRateRadPerSec: Double,
    val gnssSpeedMps: Double?,
    val gnssSpeedDeltaMps: Double?,
    val isReversing: Boolean = false,
    val gravityTiltDeltaRad: Double = 0.0
)

data class MotionAlignmentResult(
    val state: MotionAlignmentState,
    val yawOffsetRad: Double? = null,
    val residualMps2: Double? = null,
    val constraintsEnabled: Boolean = false,
    val invalidationReason: InvalidationReason = InvalidationReason.NONE,
    val measurementTimeNs: Long
)
