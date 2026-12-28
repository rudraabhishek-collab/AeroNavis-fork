package com.aeronavis.core.fusion.measurements

data class GnssCandidate(
    val observationTimeNs: Long,
    val posEnu: DoubleArray, // [E, N] in meters
    val horizAccuracyM: Double,
    val speedMps: Double? = null,
    val courseRad: Double? = null
)

data class GateDecision(
    val accepted: Boolean,
    val rejectionReason: String? = null,
    val ageNs: Long = 0L,
    val mahalanobisSq: Double? = null,
    val courseSuppressed: Boolean = false
)
